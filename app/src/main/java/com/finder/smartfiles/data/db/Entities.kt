package com.finder.smartfiles.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.finder.smartfiles.data.model.*

@Entity(tableName = "files", indices = [Index("path", unique = true), Index("category"), Index("dateModified")])
data class FileEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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
) {
    fun toModel(): FileEntry = FileEntry(
        id, path, uri, name, nameNormalized, extension, mimeType, size,
        dateAdded, dateModified, parentPath, category, isDirectory,
        contentIndexed, contentHash, mediaStoreId, lastSeenAt
    )

    companion object {
        fun from(m: FileEntry): FileEntity = FileEntity(
            m.id, m.path, m.uri, m.name, m.nameNormalized, m.extension, m.mimeType, m.size,
            m.dateAdded, m.dateModified, m.parentPath, m.category, m.isDirectory,
            m.contentIndexed, m.contentHash, m.mediaStoreId, m.lastSeenAt
        )
    }
}

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val fileId: Long,
    val content: String,
    val truncated: Boolean,
    val extractedAt: Long
)

@Entity(tableName = "content_terms", primaryKeys = ["fileId", "term"], indices = [Index("term")])
data class ContentTermEntity(
    val fileId: Long,
    val term: String,
    val tf: Int
)

@Entity(tableName = "corpus_stats")
data class CorpusStatsEntity(
    @PrimaryKey val id: Int = 1,
    val docCount: Int
)

@Entity(tableName = "index_state")
data class IndexStateEntity(
    @PrimaryKey val key: String,
    val value: String
)

@Entity(tableName = "recent_queries")
data class RecentQueryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val query: String,
    val usedAt: Long
)

/** Raw row returned from FTS5 MATCH queries. */
data class FtsHit(
    val fileId: Long,
    val rank: Double,
    val snippet: String
)

/** Aggregate counter row for the dashboard. */
data class CategoryCount(
    val category: String,
    val count: Int,
    val totalSize: Long
)
