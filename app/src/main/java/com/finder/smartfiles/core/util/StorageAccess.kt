package com.finder.smartfiles.core.util

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import com.finder.smartfiles.data.model.FileItem
import java.io.File

/**
 * Storage access helpers — direct filesystem access like a real file manager.
 * NO MediaStore dependency for listing/search, NO scanner, NO index, NO database.
 */
object StorageAccess {

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

    /** Broad read access: All-Files on API 30+, legacy READ_EXTERNAL_STORAGE below. */
    fun hasStorageAccess(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) return hasAllFilesAccess()
        return ContextCompat.checkSelfPermission(
            context, Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** Extra media-read permission (helps previews; not required for file access). */
    fun hasMediaRead(context: Context): Boolean {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        return perms.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun manageAllFilesIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun storageRoot(): File = Environment.getExternalStorageDirectory()

    fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    fun toItem(file: File): FileItem = FileItem(
        path = file.absolutePath,
        uri = Uri.fromFile(file).toString(),
        name = file.name,
        size = file.length(),
        dateModified = file.lastModified(),
        mimeType = if (file.isDirectory) "vnd.android.document/directory" else guessMime(file.name),
        isDirectory = file.isDirectory
    )

    /**
     * Walk ALL of shared storage like a file manager (needs All-Files access on
     * API 30+). Skips hidden items and system/cache dirs. Bounded by [maxFiles].
     */
    fun walkStorage(maxFiles: Int = 200_000, onFile: (File) -> Unit) {
        val root = storageRoot()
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
                    if (!isSkippedDir(child)) stack.addLast(child)
                } else {
                    onFile(child)
                }
                if (examined >= maxFiles) break
            }
        }
    }

    /** Tell the system (MediaStore/Gallery) that files changed or vanished. */
    fun notifyStorageChange(context: Context, paths: Array<String>) {
        runCatching {
            MediaScannerConnection.scanFile(context, paths, null, null)
        }
    }

    /** Directories that must never be walked (system caches, app data). */
    fun isSkippedDir(dir: File): Boolean {
        if (dir.name.startsWith(".")) return true
        val path = dir.path
        return path.contains("/Android/data") ||
            path.contains("/Android/obb") ||
            path.contains("/LOST.DIR")
    }

    val textExtensions = setOf(
        "txt", "log", "md", "json", "xml", "csv", "html", "htm", "ini", "conf",
        "yml", "yaml", "kt", "java", "py", "js", "css", "sh", "bat", "properties"
    )

    fun isTextEditable(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in textExtensions
}
