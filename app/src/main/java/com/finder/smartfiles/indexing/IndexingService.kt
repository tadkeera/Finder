package com.finder.smartfiles.indexing

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.core.util.HashUtils
import com.finder.smartfiles.core.util.TextNormalizer
import com.finder.smartfiles.data.db.DocumentEntity
import com.finder.smartfiles.data.db.FileEntity
import com.finder.smartfiles.data.db.FinderDatabase
import com.finder.smartfiles.data.db.IndexStateEntity
import com.finder.smartfiles.data.model.IndexProgress
import com.finder.smartfiles.indexing.extraction.ExtractionInput
import com.finder.smartfiles.indexing.extraction.ExtractionLimits
import com.finder.smartfiles.indexing.extraction.ExtractorRegistry
import com.finder.smartfiles.search.TfIdfIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Global, observable progress of background indexing. */
object IndexingProgressTracker {
    private val _state = MutableStateFlow(IndexProgress())
    val state: StateFlow<IndexProgress> = _state

    fun update(transform: (IndexProgress) -> IndexProgress) {
        _state.value = transform(_state.value)
    }

    fun reset() {
        _state.value = IndexProgress()
    }
}

/**
 * The indexing pipeline — heart of FINDER.
 *
 * Per file: upsert metadata → ensure parent dirs → extract content (bounded)
 * → write FTS5 row → rebuild TF-IDF postings → optional SHA-256 → mark seen.
 *
 * Properties:
 *  - Incremental: unchanged (path, size, dateModified) files skip re-parsing.
 *  - Resumable: running the pipeline again continues where data was lost.
 *  - Safe: missing files are pruned from the index only — never deleted on disk.
 *  - Cancellable: coroutine cancellation is honored between files.
 */
class IndexingService(
    private val context: Context,
    private val db: FinderDatabase,
    private val ocrEnabled: () -> Boolean = { true }
) {
    private val fileDao = db.fileDao()
    private val searchDao = db.searchDao()
    private val stateDao = db.indexStateDao()
    private val scanner = FileScanner(context)
    private val extractors = ExtractorRegistry(context)
    private val tfIdf = TfIdfIndex(searchDao)

    suspend fun run(fullScan: Boolean = true) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        IndexingProgressTracker.update {
            it.copy(isRunning = true, phase = "scanning", filesScanned = 0, filesIndexed = 0, errorCount = 0)
        }
        try {
            val handle: suspend (List<ScannedFile>) -> Unit = { batch ->
                for (sf in batch) indexOne(sf, now)
                IndexingProgressTracker.update { p -> p.copy(filesScanned = p.filesScanned + batch.size) }
            }

            // Source 1: MediaStore (fast, scoped-storage friendly)
            scanner.scanMediaStore(handle)
            // Source 2: full file tree when MANAGE_EXTERNAL_STORAGE was granted
            if (scanner.hasAllFilesAccess()) scanner.scanFileTree(onBatch = handle)
            // Source 3: SAF trees the user explicitly authorized
            for (perm in context.contentResolver.persistedUriPermissions) {
                if (perm.isReadPermission) {
                    runCatching { scanner.scanSafTree(perm.uri, handle) }
                }
            }

            IndexingProgressTracker.update { it.copy(phase = "finalizing") }
            if (fullScan) pruneMissing(now)
            tfIdf.refreshCorpusStats()
            stateDao.set(IndexStateEntity(KEY_LAST_SCAN, now.toString()))
            IndexingProgressTracker.update { it.copy(isRunning = false, phase = "done", currentPath = "") }
        } catch (c: CancellationException) {
            IndexingProgressTracker.update { it.copy(isRunning = false, phase = "cancelled") }
            throw c
        } catch (t: Throwable) {
            IndexingProgressTracker.update {
                it.copy(isRunning = false, phase = "error", errorCount = it.errorCount + 1)
            }
        }
    }

    private suspend fun indexOne(sf: ScannedFile, seenAt: Long) {
        val ext = sf.name.substringAfterLast('.', "").lowercase()
        val nameNorm = TextNormalizer.normalize(sf.name)
        val category = FileClassifier.classify(sf.name, sf.mimeType, ext)
        val parentPath = File(sf.path).parent ?: ""

        val existing = fileDao.byPath(sf.path)
        val changed = existing == null ||
            existing.size != sf.size ||
            existing.dateModified != sf.dateModified ||
            existing.name != sf.name

        val id: Long
        if (existing != null) {
            id = existing.id
            fileDao.update(
                existing.copy(
                    uri = sf.uri.toString(), name = sf.name, nameNormalized = nameNorm,
                    extension = ext, mimeType = sf.mimeType, size = sf.size,
                    dateAdded = sf.dateAdded, dateModified = sf.dateModified,
                    parentPath = parentPath, category = category.name, isDirectory = sf.isDirectory,
                    mediaStoreId = sf.mediaStoreId, lastSeenAt = seenAt
                )
            )
        } else {
            id = fileDao.upsert(
                FileEntity(
                    path = sf.path, uri = sf.uri.toString(), name = sf.name,
                    nameNormalized = nameNorm, extension = ext, mimeType = sf.mimeType,
                    size = sf.size, dateAdded = sf.dateAdded, dateModified = sf.dateModified,
                    parentPath = parentPath, category = category.name, isDirectory = sf.isDirectory,
                    contentIndexed = false, contentHash = null,
                    mediaStoreId = sf.mediaStoreId, lastSeenAt = seenAt
                )
            )
            ensureParentDirs(sf.path, seenAt)
        }

        if (sf.isDirectory) return

        val needsParse = changed || existing?.contentIndexed != true
        val isTextLike = extractors.isDeepParseable(ext, sf.mimeType)
        val isImage = sf.mimeType.startsWith("image/")
        val shouldParse = needsParse && isTextLike && (!isImage || ocrEnabled()) &&
            sf.size in 1..ExtractionLimits.MAX_DEEP_PARSE_BYTES

        if (shouldParse) {
            val result = runCatching {
                val input = toInput(sf, ext)
                extractors.extract(input, includeOcr = ocrEnabled())
            }.getOrNull()
            val text = result?.text.orEmpty()

            db.withTransaction {
                searchDao.ftsDelete(id)
                searchDao.ftsInsert(id, sf.name, sf.path, text)
                if (text.isNotBlank()) {
                    searchDao.insertDocument(DocumentEntity(id, text, result?.truncated == true, seenAt))
                }
            }
            if (text.isNotBlank()) tfIdf.rebuildTerms(id, "$nameNorm $text")

            fileDao.setContentIndexed(id, true)
            IndexingProgressTracker.update {
                it.copy(
                    documentsParsed = it.documentsParsed + 1,
                    filesIndexed = it.filesIndexed + 1,
                    currentPath = sf.name
                )
            }
        }

        // Streaming SHA-256 for exact-duplicate detection (bounded file size).
        if (sf.size in 1..HASH_MAX_BYTES && existing?.contentHash == null) {
            runCatching {
                toInput(sf, ext).openStream().use { stream ->
                    fileDao.setHash(id, HashUtils.sha256(stream))
                }
            }
        }
    }

    private fun toInput(sf: ScannedFile, ext: String) = ExtractionInput(
        context = context,
        resolver = context.contentResolver,
        uri = sf.uri,
        file = File(sf.path).takeIf { it.canRead() },
        name = sf.name,
        mimeType = sf.mimeType,
        extension = ext,
        size = sf.size
    )

    /** Create directory rows for each parent path so browsing/stats work. */
    private suspend fun ensureParentDirs(path: String, seenAt: Long) {
        var parent = File(path).parentFile
        var depth = 0
        while (parent != null && depth < 30) {
            val p = parent.absolutePath
            if (fileDao.byPath(p) == null) {
                fileDao.upsert(
                    FileEntity(
                        path = p, uri = Uri.fromFile(parent).toString(), name = parent.name,
                        nameNormalized = TextNormalizer.normalize(parent.name), extension = "",
                        mimeType = "vnd.android.document/directory", size = 0,
                        dateAdded = parent.lastModified(), dateModified = parent.lastModified(),
                        parentPath = parent.parent ?: "", category = "OTHER",
                        isDirectory = true, contentIndexed = true,
                        contentHash = null, mediaStoreId = null, lastSeenAt = seenAt
                    )
                )
            } else {
                fileDao.markSeen(p, seenAt)
            }
            parent = parent.parentFile
            depth++
        }
    }

    /** Drop index rows for files not seen in this scan. Disk is never touched. */
    private suspend fun pruneMissing(seenAt: Long) {
        val staleIds = fileDao.staleIds(seenAt)
        if (staleIds.isEmpty()) return
        db.withTransaction {
            for (id in staleIds) {
                searchDao.ftsDelete(id)
                searchDao.clearTerms(id)
                searchDao.deleteDocument(id)
                fileDao.delete(id)
            }
        }
    }

    companion object {
        const val KEY_LAST_SCAN = "last_scan_at"
        const val HASH_MAX_BYTES = 30L * 1024 * 1024
    }
}
