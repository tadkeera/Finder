package com.finder.smartfiles.core.util

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import android.webkit.MimeTypeMap
import java.io.File

/**
 * Storage access helpers — NO scanner, NO index, NO database.
 */
object StorageAccess {

    fun hasAllFilesAccess(): Boolean = Environment.isExternalStorageManager()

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

    /** Tell the system (MediaStore/Gallery) that files changed or vanished. */
    fun notifyStorageChange(context: Context, paths: Array<String>) {
        runCatching {
            MediaScannerConnection.scanFile(context, paths, null, null)
        }
    }

    /** Directories that must never be walked (system caches, Android data). */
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
