package com.finder.smartfiles.data.model

/** Automatic file classification categories. */
enum class FileCategory {
    IMAGE, VIDEO, AUDIO, PDF, WORD, EXCEL, POWERPOINT, TEXT,
    ARCHIVE, APK, MEDICAL, BUSINESS, EDUCATIONAL, FINANCIAL,
    PERSONAL, TECHNICAL, OTHER
}

/** Lightweight file/directory entry used across the UI (no database). */
data class FileItem(
    val id: Long = 0,
    val path: String,
    val uri: String,
    val name: String,
    val size: Long,
    val dateModified: Long,
    val mimeType: String,
    val isDirectory: Boolean = false
)

/** Search scope selector. */
enum class SearchScope { ALL, FILE_NAME, CONTENT }

/** One search hit (name match and/or content/OCR snippet). */
data class SearchResult(
    val fileId: Long,
    val name: String,
    val extension: String,
    val mimeType: String,
    val size: Long,
    val dateModified: Long,
    val snippet: String,
    val score: Double,
    val path: String,
    val parentPath: String,
    val category: FileCategory,
    val uri: String
)

/** Category counter row for dashboards. */
data class CategoryCount(
    val category: String,
    val count: Int,
    val totalSize: Long
)
