package com.finder.smartfiles.core.util

import java.io.File
import java.io.IOException

/**
 * Direct filesystem operations for the built-in file explorer.
 * Works on real storage paths — completely independent from the search index.
 * Every destructive call is explicit and preceded by UI confirmation.
 */
object FileOps {

    /** Dirs first, then names — with unreadable entries filtered out. */
    fun listEntries(dir: File): List<File> =
        (dir.listFiles() ?: emptyArray())
            .filter { it.exists() }
            .sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })

    fun createFolder(parent: File, name: String): Boolean {
        val target = File(parent, name.trim())
        if (target.exists()) return false
        return target.mkdirs()
    }

    fun createFile(parent: File, name: String): Boolean {
        val target = File(parent, name.trim())
        if (target.exists()) return false
        return runCatching { target.createNewFile() }.getOrDefault(false)
    }

    /** Rename with automatic " (1)" suffix on collision. */
    fun rename(target: File, newName: String): Boolean {
        val clean = newName.trim().removeSuffix("/")
        if (clean.isEmpty() || clean.contains('/')) return false
        val dest = uniqueDest(File(target.parentFile, clean))
        return target.renameTo(dest)
    }

    /** Recursive delete for folders — explicit, never automatic. */
    fun delete(target: File): Boolean =
        if (target.isDirectory) target.deleteRecursively() else target.delete()

    /** Move files/folders into [destDir]; falls back to copy+delete across volumes. */
    fun move(sources: List<File>, destDir: File): Boolean {
        for (src in sources) {
            if (src.parentFile?.canonicalPath == destDir.canonicalPath) continue
            val dest = uniqueDest(File(destDir, src.name))
            val ok = src.renameTo(dest) || runCatching {
                src.copyRecursively(dest, overwrite = false)
                delete(src)
            }.getOrDefault(false)
            if (!ok) return false
        }
        return true
    }

    fun copy(sources: List<File>, destDir: File): Boolean {
        for (src in sources) {
            val dest = uniqueDest(File(destDir, src.name))
            val ok = runCatching { src.copyRecursively(dest, overwrite = false) }.getOrDefault(false)
            if (!ok) return false
        }
        return true
    }

    /** "name.ext" → "name (1).ext" when needed. */
    private fun uniqueDest(dest: File): File {
        if (!dest.exists()) return dest
        val name = dest.name
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        var candidate = File(dest.parentFile, "$base ($i)$ext")
        while (candidate.exists()) {
            i++
            candidate = File(dest.parentFile, "$base ($i)$ext")
        }
        return candidate
    }

    fun totalSize(file: File): Long {
        if (!file.isDirectory) return file.length()
        return runCatching { file.walkTopDown().filter { it.isFile }.sumOf { it.length() } }
            .getOrDefault(0L)
    }
}

/** Cut/copy session shared between explorer folders. */
data class MoveSession(
    val sources: List<File>,
    val cut: Boolean
)
