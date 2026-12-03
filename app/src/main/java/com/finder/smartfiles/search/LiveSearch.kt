package com.finder.smartfiles.search

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.finder.smartfiles.core.util.StorageAccess
import com.finder.smartfiles.core.util.TextNormalizer
import com.finder.smartfiles.indexing.extraction.ExtractionInput
import com.finder.smartfiles.indexing.extraction.ExtractorRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class LiveHit(
    val path: String,
    val uri: String,
    val name: String,
    val size: Long,
    val dateModified: Long,
    val mimeType: String,
    val isDirectory: Boolean,
    val snippet: String,
    val score: Double
)

/**
 * DIRECT storage search — queries the phone's actual storage in real time,
 * without using (or requiring) the search index at all.
 *
 *  - [searchByName] hits MediaStore's own database (instant) plus a live
 *    filesystem walk for non-media files.
 *  - [searchContent] extracts text on the fly from documents — and OCRs
 *    images when [withOcr] is set — while walking, with strict file caps so
 *    it stays responsive.
 */
class LiveSearch(private val context: Context) {

    private val extractors = ExtractorRegistry(context)

    /** Instant name search straight from storage. */
    suspend fun searchByName(query: String, limit: Int = 1000): List<LiveHit> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isBlank()) return@withContext emptyList()
            val normalized = TextNormalizer.normalize(q)
            val hits = LinkedHashMap<String, LiveHit>()

            // 1) MediaStore selection — the phone's own media database, no index needed.
            runCatching {
                val collection = MediaStore.Files.getContentUri("external")
                val projection = arrayOf(
                    MediaStore.Files.FileColumns._ID,
                    MediaStore.Files.FileColumns.DISPLAY_NAME,
                    MediaStore.Files.FileColumns.SIZE,
                    MediaStore.Files.FileColumns.DATE_MODIFIED,
                    MediaStore.Files.FileColumns.DATA,
                    MediaStore.Files.FileColumns.MIME_TYPE
                )
                context.contentResolver.query(
                    collection, projection,
                    "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?",
                    arrayOf("%$q%"),
                    null
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                    val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                    val modCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                    val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
                    val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
                    while (cursor.moveToNext() && hits.size < limit) {
                        val name = cursor.getString(nameCol) ?: continue
                        val path = cursor.getString(dataCol) ?: continue
                        val id = cursor.getLong(idCol)
                        hits[path] = LiveHit(
                            path = path,
                            uri = Uri.withAppendedPath(MediaStore.Files.getContentUri("external"), id.toString()).toString(),
                            name = name,
                            size = cursor.getLong(sizeCol),
                            dateModified = cursor.getLong(modCol) * 1000,
                            mimeType = cursor.getString(mimeCol) ?: "application/octet-stream",
                            isDirectory = false,
                            snippet = "",
                            score = nameScore(name, normalized)
                        )
                    }
                }
            }

            // 2) Live filesystem walk for everything MediaStore may miss (needs all-files access).
            if (StorageAccess.hasAllFilesAccess()) {
                val root = Environment.getExternalStorageDirectory()
                val stack = ArrayDeque<File>()
                stack.addLast(root)
                var examined = 0
                while (stack.isNotEmpty() && hits.size < limit && examined < WALK_CAP) {
                    val dir = stack.removeLast()
                    val children = dir.listFiles() ?: continue
                    for (child in children) {
                        examined++
                        if (child.name.startsWith(".")) continue
                        if (child.isDirectory) {
                            val parent = child.parentFile?.name ?: ""
                            if (parent == "Android" && (child.name == "data" || child.name == "obb")) continue
                            stack.addLast(child)
                        }
                        if (!hits.containsKey(child.absolutePath) &&
                            TextNormalizer.normalize(child.name).contains(normalized)
                        ) {
                            hits[child.absolutePath] = LiveHit(
                                path = child.absolutePath,
                                uri = Uri.fromFile(child).toString(),
                                name = child.name,
                                size = child.length(),
                                dateModified = child.lastModified(),
                                mimeType = if (child.isDirectory) "vnd.android.document/directory"
                                else guessMime(child.name),
                                isDirectory = child.isDirectory,
                                snippet = "",
                                score = nameScore(child.name, normalized)
                            )
                            if (hits.size >= limit) break
                        }
                    }
                }
            }
            hits.values.sortedByDescending { it.score }.take(limit)
        }

    /**
     * On-the-fly content search: extracts document text and (optionally) OCRs
     * images while walking storage. Bounded by [maxDocs] / [maxOcrImages] so a
     * search never drains the battery or freezes the UI.
     */
    suspend fun searchContent(
        query: String,
        withOcr: Boolean,
        maxDocs: Int = 400,
        maxOcrImages: Int = 60
    ): List<LiveHit> = withContext(Dispatchers.IO) {
        val tokens = TextNormalizer.tokenize(query)
        if (tokens.isEmpty()) return@withContext emptyList()
        if (!StorageAccess.hasAllFilesAccess() && !withOcr) return@withContext emptyList()

        val hits = ArrayList<LiveHit>()
        var docsProcessed = 0
        var ocrProcessed = 0

        suspend fun consider(file: File, mime: String) {
            val isImage = mime.startsWith("image/")
            if (isImage && (!withOcr || ocrProcessed >= maxOcrImages)) return
            if (!isImage && docsProcessed >= maxDocs) return
            val ext = file.name.substringAfterLast('.', "").lowercase()
            if (!extractors.isDeepParseable(ext, mime)) return

            val result = runCatching {
                val input = ExtractionInput(
                    context = context,
                    resolver = context.contentResolver,
                    uri = Uri.fromFile(file),
                    file = file,
                    name = file.name,
                    mimeType = mime,
                    extension = ext,
                    size = file.length(),
                    allowOcr = withOcr
                )
                extractors.extract(input, includeOcr = withOcr)
            }.getOrNull()
            if (isImage) ocrProcessed++ else docsProcessed++

            val text = result?.text ?: return
            val normalizedContent = TextNormalizer.normalize(text)
            val matched = tokens.count { normalizedContent.contains(it) }
            val fullPhrase = TextNormalizer.normalize(query)
            if (matched > 0 || (fullPhrase.length > 3 && normalizedContent.contains(fullPhrase))) {
                val probe = tokens.firstOrNull { normalizedContent.contains(it) } ?: fullPhrase
                val idx = normalizedContent.indexOf(probe).coerceAtLeast(0)
                val phraseBonus = if (fullPhrase.length > 3 && normalizedContent.contains(fullPhrase)) 2.0 else 0.0
                val snippetRaw = text.substring(
                    (idx - 40).coerceAtLeast(0),
                    (idx + 120).coerceAtMost(text.length)
                ).replace(Regex("\\s+"), " ")
                hits += LiveHit(
                    path = file.absolutePath,
                    uri = Uri.fromFile(file).toString(),
                    name = file.name,
                    size = file.length(),
                    dateModified = file.lastModified(),
                    mimeType = mime,
                    isDirectory = false,
                    snippet = "…$snippetRaw…",
                    score = matched.toDouble() / tokens.size + phraseBonus
                )
            }
        }

        // Walk storage; documents first preference is impossible without sorting,
        // so we simply process in walk order with the caps above.
        val root = Environment.getExternalStorageDirectory()
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty() && (docsProcessed < maxDocs || (withOcr && ocrProcessed < maxOcrImages))) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    val parent = child.parentFile?.name ?: ""
                    if (parent == "Android" && (child.name == "data" || child.name == "obb")) continue
                    stack.addLast(child)
                } else {
                    val mime = guessMime(child.name)
                    if (!mime.startsWith("image/") && docsProcessed >= maxDocs) continue
                    if (mime.startsWith("image/") && (!withOcr || ocrProcessed >= maxOcrImages)) continue
                    runCatching { consider(child, mime) }
                }
            }
        }
        hits.sortedByDescending { it.score }
    }

    private fun nameScore(name: String, normalizedQuery: String): Double {
        val n = TextNormalizer.normalize(name)
        return when {
            n == normalizedQuery -> 5.0
            n.startsWith(normalizedQuery) -> 3.0
            n.contains(normalizedQuery) -> 2.0
            else -> 1.0
        }
    }

    private fun guessMime(name: String): String = StorageAccess.guessMime(name)

    companion object {
        private const val WALK_CAP = 120_000
    }
}
