package com.finder.smartfiles.data.model

/** Automatic file classification categories. */
enum class FileCategory {
    IMAGE, VIDEO, AUDIO, PDF, WORD, EXCEL, POWERPOINT, TEXT,
    ARCHIVE, APK, MEDICAL, BUSINESS, EDUCATIONAL, FINANCIAL,
    PERSONAL, TECHNICAL, OTHER
}

/** One indexed file or directory. */
data class FileEntry(
    val id: Long = 0,
    val path: String,
    val uri: String,
    val name: String,
    val nameNormalized: String,
    val extension: String,
    val mimeType: String,
    val size: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val parentPath: String,
    val category: String,
    val isDirectory: Boolean,
    val contentIndexed: Boolean = false,
    val contentHash: String? = null,
    val mediaStoreId: Long? = null,
    val lastSeenAt: Long = 0L
)

/** Extracted, searchable text of one document (feeds FTS5 + TF-IDF). */
data class DocumentContent(
    val fileId: Long,
    val content: String,
    val truncated: Boolean,
    val extractedAt: Long
)

/** (fileId, term, tf) rows powering the local semantic (TF-IDF) index. */
data class ContentTerm(
    val fileId: Long,
    val term: String,
    val tf: Int
)

/** Corpus-wide statistics for IDF computation. */
data class CorpusStats(
    val id: Int = 1,
    val docCount: Int
)

/** Generic key/value state store (scan checkpoints, settings snapshots). */
data class IndexState(
    val key: String,
    val value: String
)

/** Recently used search queries for suggestions. */
data class RecentQuery(
    val id: Long = 0,
    val query: String,
    val usedAt: Long
)

/** Which layers of the search engine to run. */
enum class SearchScope { ALL, FILE_NAME, CONTENT }

/** Immutable description of a search request. */
data class SearchRequest(
    val query: String,
    val scope: SearchScope = SearchScope.ALL,
    val category: FileCategory? = null,
    val limit: Int = 50,
    val offset: Int = 0
)

/** One ranked search hit, ready for UI display. */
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

/** Paged search response. */
data class SearchResponse(
    val results: List<SearchResult>,
    val totalMatched: Int,
    val tookMs: Long
)

/** Live progress of a background indexing run. */
data class IndexProgress(
    val isRunning: Boolean = false,
    val phase: String = "",
    val filesScanned: Int = 0,
    val filesIndexed: Int = 0,
    val documentsParsed: Int = 0,
    val totalFound: Int = 0,
    val currentPath: String = "",
    val errorCount: Int = 0
)
