package com.finder.smartfiles.analysis

import com.finder.smartfiles.core.util.HashUtils
import com.finder.smartfiles.core.util.StorageAccess
import com.finder.smartfiles.data.model.FileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Group of files sharing one content hash (exact duplicates). */
data class DuplicateGroup(
    val hash: String,
    val totalSize: Long,
    val files: List<FileItem>
)

/**
 * DIRECT storage analysis — walks storage on demand. No index, no database,
 * no background work. Nothing is ever deleted by this class.
 */
class StorageAnalyzer {

    private suspend fun walk(
        maxFiles: Int = 40_000,
        filter: (File) -> Boolean = { true },
        onFile: (File) -> Unit
    ): Unit = withContext(Dispatchers.IO) {
        val root = StorageAccess.storageRoot()
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        var examined = 0
        while (stack.isNotEmpty() && examined < maxFiles) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                examined++
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (!StorageAccess.isSkippedDir(child)) stack.addLast(child)
                } else if (filter(child)) {
                    onFile(child)
                }
                if (examined >= maxFiles) break
            }
        }
    }

    suspend fun largestFiles(limit: Int = 100): List<FileItem> {
        val all = ArrayList<FileItem>()
        walk { all += it.toItem() }
        return all.sortedByDescending { it.size }.take(limit)
    }

    suspend fun oldestFiles(limit: Int = 100): List<FileItem> {
        val all = ArrayList<FileItem>()
        walk { all += it.toItem() }
        return all.sortedBy { it.dateModified }.take(limit)
    }

    suspend fun emptyFiles(limit: Int = 200): List<FileItem> {
        val all = ArrayList<FileItem>()
        walk(filter = { it.length() == 0L }) { all += it.toItem() }
        return all.take(limit)
    }

    /** Exact duplicates: same-size candidates first, then SHA-256 grouping. */
    suspend fun duplicateGroups(maxGroups: Int = 100): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        val bySize = HashMap<Long, ArrayList<File>>()
        walk { f -> bySize.getOrPut(f.length()) { ArrayList() }.add(f) }
        val byHash = HashMap<String, ArrayList<FileItem>>()
        for ((_, files) in bySize) {
            if (files.size < 2) continue
            for (f in files) {
                val hash = if (f.length() == 0L) EMPTY_SHA256 else runCatching {
                    f.inputStream().use { HashUtils.sha256(it) }
                }.getOrNull() ?: continue
                byHash.getOrPut(hash) { ArrayList() }.add(f.toItem())
            }
        }
        byHash.entries
            .filter { it.value.size > 1 }
            .sortedByDescending { g -> g.value.sumOf { it.size } }
            .take(maxGroups)
            .map { (hash, files) -> DuplicateGroup(hash, files.sumOf { it.size }, files) }
    }

    companion object {
        private const val EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }
}

internal fun File.toItem(): FileItem = FileItem(
    path = absolutePath,
    uri = android.net.Uri.fromFile(this).toString(),
    name = name,
    size = length(),
    dateModified = lastModified(),
    mimeType = StorageAccess.guessMime(name),
    isDirectory = isDirectory
)
