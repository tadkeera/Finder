package com.finder.smartfiles.indexing

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.finder.smartfiles.core.util.FileClassifier
import com.finder.smartfiles.core.util.TextNormalizer
import com.finder.smartfiles.data.db.DocumentEntity
import com.finder.smartfiles.data.db.FileEntity
import com.finder.smartfiles.data.db.FileMetaLite
import com.finder.smartfiles.data.db.FinderDatabase
import com.finder.smartfiles.data.db.IndexStateEntity
import com.finder.smartfiles.data.model.IndexProgress
import com.finder.smartfiles.indexing.extraction.ExtractionInput
import com.finder.smartfiles.indexing.extraction.ExtractionLimits
import com.finder.smartfiles.indexing.extraction.ExtractorRegistry
import com.finder.smartfiles.search.TfIdfIndex
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
 * FAST indexing pipeline — heart of FINDER.
 *
 * Speed design:
 *  1. One metadata preload query → in-memory diff. Unchanged files
 *     (same path+size+dateModified+name) cost ZERO per-file queries.
 *  2. Batched writes: one Room transaction per scan batch (500 files).
 *  3. Content extraction runs AFTER the metadata pass, in parallel
 *     (3 workers) — the file index is usable for name search almost
 *     immediately while text is indexed progressively.
 *  4. OCR (slow) only during [deepScan]; quick scans index documents'
 *     text but images are name-only until a deep scan.
 *  5. No hashing during indexing — duplicate hashes are computed
 *     on demand by the analyzer, only for same-size candidate groups.
 *  6. Parent-directory cache avoids repeated lookups.
 *
 * Safety: files missing after a scan are pruned from the INDEX only,
 * never touched on disk. Cancellable; resumable (interrupted runs
 * continue on the next scan via contentIndexed flags).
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

    suspend fun run(fullScan: Boolean = true, deepScan: Boolean = false) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        IndexingProgressTracker.update {
            it.copy(isRunning = true, phase = "scanning", filesScanned = 0, filesIndexed = 0, documentsParsed = 0, errorCount = 0)
        }
        try {
            // ---- 1. Preload diff base: ONE query for the whole library ----
            val known = HashMap<String, FileMetaLite>(8192)
            for (row in fileDao.allFileMetaLite()) known[row.path] = row

            val pendingNew = ArrayList<FileEntity>()
            val pendingUpdate = ArrayList<FileEntity>()
            val unchanged = ArrayList<String>()
            val contentJobs = ArrayList<ScannedFile>()
            val seenParents = HashSet<String>()
            val existingImageJobs = ArrayList<Pair<Long, ScannedFile>>()

            suspend fun flushBatch() {
                if (pendingNew.isEmpty() && pendingUpdate.isEmpty() && unchanged.isEmpty()) return
                db.withTransaction {
                    for (entity in pendingNew) {
                        val id = fileDao.upsert(entity)
                        if (entity.isDirectory) {
                            known[entity.path] = FileMetaLite(id, entity.path, entity.name, entity.size, entity.dateModified, true)
                        } else {
                            known[entity.path] = FileMetaLite(id, entity.path, entity.name, entity.size, entity.dateModified, entity.contentIndexed)
                        }
                    }
                    for (entity in pendingUpdate) fileDao.upsert(entity) // id preserved via PK
                    unchanged.chunked(400).forEach { fileDao.markSeenBatch(it, now) }
                }
                pendingNew.clear(); pendingUpdate.clear(); unchanged.clear()
            }

            suspend fun ensureParentDirs(path: String) {
                var parent = File(path).parentFile
                var depth = 0
                while (parent != null && depth < 30) {
                    val p = parent.absolutePath
                    if (!seenParents.add(p)) break
                    if (!known.containsKey(p)) {
                        pendingNew += FileEntity(
                            path = p, uri = Uri.fromFile(parent).toString(), name = parent.name,
                            nameNormalized = TextNormalizer.normalize(parent.name), extension = "",
                            mimeType = "vnd.android.document/directory", size = 0,
                            dateAdded = parent.lastModified(), dateModified = parent.lastModified(),
                            parentPath = parent.parent ?: "", category = "OTHER",
                            isDirectory = true, contentIndexed = true,
                            contentHash = null, mediaStoreId = null, lastSeenAt = now
                        )
                    } else {
                        unchanged += p
                    }
                    parent = parent.parentFile
                    depth++
                }
            }

            suspend fun handle(batch: List<ScannedFile>) {
                for (sf in batch) {
                    val ext = sf.name.substringAfterLast('.', "").lowercase()
                    val nameNorm = TextNormalizer.normalize(sf.name)
                    val category = FileClassifier.classify(sf.name, sf.mimeType, ext)
                    val parentPath = File(sf.path).parent ?: ""
                    val isImage = sf.mimeType.startsWith("image/")
                    val k = known[sf.path]
                    val changed = k == null ||
                        k.size != sf.size ||
                        k.dateModified != sf.dateModified ||
                        k.name != sf.name

                    if (!changed) {
                        unchanged += sf.path
                        // Resume support: a document whose text was never extracted.
                        if (sf.isDirectory.not() && !isImage && k!!.contentIndexed.not()) {
                            contentJobs += sf
                        }
                        if (deepScan && isImage && k!!.id != 0L) {
                            existingImageJobs += k.id to sf
                        }
                    } else {
                        val entity = FileEntity(
                            id = k?.id ?: 0,
                            path = sf.path, uri = sf.uri.toString(), name = sf.name,
                            nameNormalized = nameNorm, extension = ext, mimeType = sf.mimeType,
                            size = sf.size, dateAdded = sf.dateAdded, dateModified = sf.dateModified,
                            parentPath = parentPath, category = category.name,
                            isDirectory = sf.isDirectory,
                            contentIndexed = sf.isDirectory,
                            contentHash = null,
                            mediaStoreId = sf.mediaStoreId,
                            lastSeenAt = now
                        )
                        if (k == null) pendingNew += entity else pendingUpdate += entity
                        if (!sf.isDirectory) {
                            if (!isImage) contentJobs += sf
                            else if (deepScan) contentJobs += sf
                        }
                        if (!sf.isDirectory) ensureParentDirs(sf.path) else ensureParentDirs(sf.path)
                    }
                    IndexingProgressTracker.update { it.copy(filesScanned = it.filesScanned + 1) }
                }
                flushBatch()
            }

            // ---- 2. Discovery (three sources, deduplicated via `known`) ----
            scanner.scanMediaStore(::handle)
            if (scanner.hasAllFilesAccess()) scanner.scanFileTree(onBatch = ::handle)
            for (perm in context.contentResolver.persistedUriPermissions) {
                if (perm.isReadPermission) {
                    runCatching { scanner.scanSafTree(perm.uri, ::handle) }
                }
            }
            flushBatch()

            // ---- 3. Deep scan: OCR images that have no extracted text yet ----
            if (deepScan && existingImageJobs.isNotEmpty()) {
                val haveDocs = existingImageJobs.map { it.first }
                    .chunked(400)
                    .flatMap { fileDao.documentIdsAmong(it) }
                    .toHashSet()
                for ((id, sf) in existingImageJobs) {
                    if (id !in haveDocs) contentJobs += sf
                }
            }

            // ---- 4. Content extraction: parallel, progressive ----
            if (contentJobs.isNotEmpty()) {
                IndexingProgressTracker.update { it.copy(phase = "content") }
                val gate = Semaphore(CONTENT_WORKERS)
                coroutineScope {
                    for (sf in contentJobs) {
                        launch {
                            gate.withPermit {
                                runCatching { extractAndIndexContent(sf, deepScan) }
                                IndexingProgressTracker.update {
                                    it.copy(
                                        documentsParsed = it.documentsParsed + 1,
                                        filesIndexed = it.filesIndexed + 1,
                                        currentPath = sf.name
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ---- 5. Finalize ----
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

    private suspend fun extractAndIndexContent(sf: ScannedFile, deepScan: Boolean) {
        val id = fileDao.byPath(sf.path)?.id ?: return
        val ext = sf.name.substringAfterLast('.', "").lowercase()
        val nameNorm = TextNormalizer.normalize(sf.name)

        val result = runCatching {
            val input = ExtractionInput(
                context = context,
                resolver = context.contentResolver,
                uri = sf.uri,
                file = File(sf.path).takeIf { it.canRead() },
                name = sf.name,
                mimeType = sf.mimeType,
                extension = ext,
                size = sf.size,
                allowOcr = deepScan && ocrEnabled()
            )
            extractors.extract(input, includeOcr = deepScan && ocrEnabled())
        }.getOrNull()
        val text = result?.text.orEmpty()

        db.withTransaction {
            searchDao.ftsDelete(id)
            searchDao.ftsInsert(id, sf.name, sf.path, text)
            if (text.isNotBlank()) {
                searchDao.insertDocument(DocumentEntity(id, text, result?.truncated == true, System.currentTimeMillis()))
            }
        }
        if (text.isNotBlank()) tfIdf.rebuildTerms(id, "$nameNorm $text")

        // Text-like files are done even when empty (avoid endless retries).
        // Images keep contentIndexed=true too — deep scans find them via the
        // documents table instead of this flag.
        fileDao.setContentIndexed(id, true)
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
        private const val CONTENT_WORKERS = 3
    }
}
