package com.finder.smartfiles.indexing

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import java.io.File

/** One discovered file (or directory) ready to be indexed. */
data class ScannedFile(
    val path: String,
    val uri: Uri,
    val name: String,
    val size: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val mimeType: String,
    val isDirectory: Boolean,
    val mediaStoreId: Long? = null
)

/**
 * Storage discovery across three sources:
 *  1. MediaStore (fast, works under scoped storage without extra grants)
 *  2. Direct File-tree walk (only when the user granted MANAGE_EXTERNAL_STORAGE)
 *  3. SAF trees the user explicitly authorized
 * The indexer deduplicates by normalized absolute path.
 */
class FileScanner(private val context: Context) {

    private val resolver: ContentResolver get() = context.contentResolver

    fun hasAllFilesAccess(): Boolean =
        runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)

    // ---------- MediaStore ----------

    suspend fun scanMediaStore(onBatch: suspend (List<ScannedFile>) -> Unit) {
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.DATA,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        val seenPaths = HashSet<String>()
        val batch = ArrayList<ScannedFile>(BATCH)
        resolver.query(collection, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
            val modifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
            val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATA)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: continue
                val path = cursor.getString(dataCol) ?: continue
                if (!seenPaths.add(path)) continue
                val mime = cursor.getString(mimeCol) ?: guessMime(name)
                batch += ScannedFile(
                    path = path,
                    uri = ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id),
                    name = name,
                    size = cursor.getLong(sizeCol),
                    dateAdded = cursor.getLong(addedCol) * 1000,
                    dateModified = cursor.getLong(modifiedCol) * 1000,
                    mimeType = mime,
                    isDirectory = false,
                    mediaStoreId = id
                )
                if (batch.size >= BATCH) { onBatch(batch.toList()); batch.clear() }
            }
        }
        if (batch.isNotEmpty()) onBatch(batch.toList())
    }

    // ---------- Direct file walk (MANAGE_EXTERNAL_STORAGE) ----------

    suspend fun scanFileTree(root: File = Environment.getExternalStorageDirectory(), onBatch: suspend (List<ScannedFile>) -> Unit) {
        if (!hasAllFilesAccess()) return
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        val batch = ArrayList<ScannedFile>(BATCH)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.name.startsWith(".")) continue
                // Skip protected / always-inaccessible heavy directories (platform policy).
                if (child.isDirectory && isSkippedDir(child)) continue
                if (child.isDirectory) {
                    batch += ScannedFile(
                        path = child.absolutePath,
                        uri = Uri.fromFile(child),
                        name = child.name,
                        size = 0,
                        dateAdded = child.lastModified(),
                        dateModified = child.lastModified(),
                        mimeType = android.provider.DocumentsContract.Document.MIME_TYPE_DIR,
                        isDirectory = true
                    )
                    if (batch.size >= BATCH) { onBatch(batch.toList()); batch.clear() }
                    stack.addLast(child)
                } else {
                    batch += ScannedFile(
                        path = child.absolutePath,
                        uri = Uri.fromFile(child),
                        name = child.name,
                        size = child.length(),
                        dateAdded = child.lastModified(),
                        dateModified = child.lastModified(),
                        mimeType = guessMime(child.name),
                        isDirectory = false
                    )
                    if (batch.size >= BATCH) { onBatch(batch.toList()); batch.clear() }
                }
            }
        }
        if (batch.isNotEmpty()) onBatch(batch.toList())
    }

    // ---------- SAF trees ----------

    suspend fun scanSafTree(treeUri: Uri, onBatch: suspend (List<ScannedFile>) -> Unit) {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return
        val batch = ArrayList<ScannedFile>(BATCH)
        walkSaf(root, batch, onBatch)
        if (batch.isNotEmpty()) onBatch(batch.toList())
    }

    private suspend fun walkSaf(dir: DocumentFile, batch: MutableList<ScannedFile>, onBatch: suspend (List<ScannedFile>) -> Unit) {
        val children = runCatching { dir.listFiles() }.getOrDefault(emptyArray())
        for (child in children) {
            val name = child.name ?: continue
            val mime = child.type ?: guessMime(name)
            if (child.isDirectory) {
                batch += ScannedFile(
                    path = safPath(child), uri = child.uri, name = name, size = 0,
                    dateAdded = child.lastModified(), dateModified = child.lastModified(),
                    mimeType = android.provider.DocumentsContract.Document.MIME_TYPE_DIR, isDirectory = true
                )
                if (batch.size >= BATCH) { onBatch(batch.toList()); batch.clear() }
                walkSaf(child, batch, onBatch)
            } else {
                batch += ScannedFile(
                    path = safPath(child), uri = child.uri, name = name,
                    size = child.length(),
                    dateAdded = child.lastModified(), dateModified = child.lastModified(),
                    mimeType = mime, isDirectory = false
                )
                if (batch.size >= BATCH) { onBatch(batch.toList()); batch.clear() }
            }
        }
    }

    /** Best-effort absolute path for a SAF document ("primary:Download/x.pdf"). */
    private fun safPath(doc: DocumentFile): String {
        val id = runCatching {
            android.provider.DocumentsContract.getDocumentId(doc.uri)
        }.getOrNull() ?: return doc.uri.toString()
        return when {
            id.startsWith("primary:") ->
                Environment.getExternalStorageDirectory().absolutePath + "/" + id.removePrefix("primary:")
            id.startsWith("raw:") -> id.removePrefix("raw:")
            else -> doc.uri.toString()
        }
    }

    private fun isSkippedDir(dir: File): Boolean {
        val parent = dir.parentFile?.name ?: ""
        return (parent == "Android" && (dir.name == "data" || dir.name == "obb")) ||
            dir.name == ".thumbnails" || dir.name == ".cache"
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    companion object { private const val BATCH = 500 }
}
