package com.finder.smartfiles.core.util

import android.content.Context
import java.io.File

/**
 * Recycle bin stored in the app's external files dir
 * (Android/data/…/files/trash) — same volume as shared storage, so
 * moving is a fast rename. A tiny ".meta" sidecar remembers where the
 * file came from. Items older than 30 days are purged on access.
 */
object Trash {

    data class TrashItem(
        val file: File,
        val originalPath: String,
        val deletedAt: Long
    )

    private fun root(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "trash")

    /** Move a file/directory into the bin. Never loses data silently. */
    fun moveToTrash(context: Context, target: File): Boolean = runCatching {
        if (!target.exists()) return false
        val dir = root(context).apply { mkdirs() }
        val dest = File(dir, "${System.currentTimeMillis()}_${target.name}")
        val moved = target.renameTo(dest) || run {
            if (target.isDirectory) {
                dest.mkdirs()
                target.copyRecursively(dest, overwrite = true)
            } else {
                target.copyTo(dest, overwrite = true)
            }
            target.deleteRecursively()
            true
        }
        if (moved) {
            File(dir, dest.name + ".meta")
                .writeText("${target.absolutePath}\n${System.currentTimeMillis()}\n")
        }
        moved
    }.getOrDefault(false)

    /** List bin contents (purging expired items first). */
    fun list(context: Context): List<TrashItem> {
        purgeOld(context)
        return rawList(context)
    }

    private fun rawList(context: Context): List<TrashItem> {
        val dir = root(context)
        return dir.listFiles().orEmpty()
            .filter { !it.name.endsWith(".meta") }
            .mapNotNull { f ->
                val meta = File(dir, f.name + ".meta")
                val lines = runCatching { meta.readLines() }.getOrDefault(emptyList())
                TrashItem(
                    file = f,
                    originalPath = lines.getOrNull(0) ?: f.name,
                    deletedAt = lines.getOrNull(1)?.toLongOrNull() ?: f.lastModified()
                )
            }
            .sortedByDescending { it.deletedAt }
    }

    /** Put a file back where it came from (renames on conflict). */
    fun restore(context: Context, item: TrashItem): Boolean = runCatching {
        var dest = File(item.originalPath)
        if (dest.exists()) {
            val parent = dest.parentFile ?: return false
            dest = uniqueDest(parent, dest.name)
        }
        dest.parentFile?.mkdirs()
        val moved = item.file.renameTo(dest) || run {
            if (item.file.isDirectory) {
                dest.mkdirs()
                item.file.copyRecursively(dest, overwrite = true)
            } else {
                item.file.copyTo(dest, overwrite = true)
            }
            item.file.deleteRecursively()
            true
        }
        if (moved) File(item.file.parentFile, item.file.name + ".meta").delete()
        moved
    }.getOrDefault(false)

    /** Permanent removal from the bin. */
    fun deleteForever(item: TrashItem): Boolean = runCatching {
        File(item.file.parentFile, item.file.name + ".meta").delete()
        item.file.deleteRecursively()
        true
    }.getOrDefault(true)

    /** Empty the whole bin (explicit user action only). */
    fun empty(context: Context): Boolean = runCatching {
        root(context).deleteRecursively()
        true
    }.getOrDefault(false)

    /** Auto-purge items older than [days] — runs only when the bin is opened. */
    fun purgeOld(context: Context, days: Int = 30) {
        val cutoff = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        for (item in rawList(context)) {
            if (item.deletedAt < cutoff) deleteForever(item)
        }
    }

    private fun uniqueDest(parent: File, name: String): File {
        var candidate = File(parent, name)
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(parent, "$base ($i)$ext")
            i++
        }
        return candidate
    }
}
