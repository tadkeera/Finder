package com.finder.smartfiles.data.db

import androidx.room.*
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

@Dao
interface FileDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: FileEntity): Long

    @Update
    suspend fun update(entity: FileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<FileEntity>)

    @Query("SELECT * FROM files WHERE path = :path LIMIT 1")
    suspend fun byPath(path: String): FileEntity?

    @Query("SELECT * FROM files WHERE id = :id LIMIT 1")
    suspend fun byId(id: Long): FileEntity?

    @Query("SELECT * FROM files WHERE path = :path LIMIT 1")
    fun byPathFlow(path: String): kotlinx.coroutines.flow.Flow<FileEntity?>

    @Query("SELECT * FROM files WHERE id IN (:ids)")
    suspend fun byIds(ids: List<Long>): List<FileEntity>

    @Query("SELECT path, size, dateModified FROM files WHERE isDirectory = 0")
    suspend fun allFileMeta(): List<FileMetaRow>

    /** Lightweight preload for the fast incremental diff. */
    @Query("SELECT id, path, name, size, dateModified, contentIndexed FROM files")
    suspend fun allFileMetaLite(): List<FileMetaLite>

    /** Batched "seen" marker for unchanged files (one query per chunk). */
    @Query("UPDATE files SET lastSeenAt = :now WHERE path IN (:paths)")
    suspend fun markSeenBatch(paths: List<String>, now: Long)

    @Query("SELECT fileId FROM documents WHERE fileId IN (:ids)")
    suspend fun documentIdsAmong(ids: List<Long>): List<Long>

    @Query("SELECT size FROM files WHERE isDirectory = 0 GROUP BY size HAVING COUNT(*) > 1")
    suspend fun sizesWithDuplicates(): List<Long>

    @Query("SELECT * FROM files WHERE size = :size AND isDirectory = 0")
    suspend fun bySize(size: Long): List<FileEntity>

    @Query("SELECT COUNT(*) FROM files WHERE isDirectory = 0")
    suspend fun fileCount(): Int

    @Query("SELECT COUNT(*) FROM files WHERE isDirectory = 1")
    suspend fun folderCount(): Int

    @Query("SELECT category, COUNT(*) AS count, SUM(size) AS totalSize FROM files WHERE isDirectory = 0 GROUP BY category")
    suspend fun categoryCounts(): List<CategoryCount>

    @Query("SELECT SUM(size) FROM files WHERE isDirectory = 0")
    suspend fun totalFileBytes(): Long?

    @Query("SELECT * FROM files WHERE isDirectory = 0 ORDER BY size DESC LIMIT :limit")
    suspend fun largestFiles(limit: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE isDirectory = 0 ORDER BY dateModified ASC LIMIT :limit")
    suspend fun oldestFiles(limit: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE isDirectory = 0 AND size = 0 LIMIT :limit")
    suspend fun emptyFiles(limit: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE isDirectory = 0 AND category = :category ORDER BY dateModified DESC LIMIT :limit")
    suspend fun byCategory(category: String, limit: Int): List<FileEntity>

    @Query("SELECT * FROM files WHERE parentPath = :parent AND isDirectory = 1 ORDER BY name COLLATE NOCASE")
    suspend fun subFolders(parent: String): List<FileEntity>

    @Query("SELECT * FROM files WHERE parentPath = :parent AND isDirectory = 0 ORDER BY name COLLATE NOCASE LIMIT :limit OFFSET :offset")
    suspend fun filesIn(parent: String, limit: Int, offset: Int): List<FileEntity>

    @Query("SELECT contentHash, COUNT(*) AS c FROM files WHERE contentHash IS NOT NULL AND isDirectory = 0 GROUP BY contentHash HAVING c > 1")
    suspend fun duplicateHashes(): List<HashGroup>

    @Query("SELECT * FROM files WHERE contentHash = :hash AND isDirectory = 0")
    suspend fun byHash(hash: String): List<FileEntity>

    @Query("UPDATE files SET contentHash = :hash WHERE id = :id")
    suspend fun setHash(id: Long, hash: String)

    @Query("UPDATE files SET contentIndexed = :indexed WHERE id = :id")
    suspend fun setContentIndexed(id: Long, indexed: Boolean)

    @Query("UPDATE files SET lastSeenAt = :now WHERE path = :path")
    suspend fun markSeen(path: String, now: Long)

    @Query("DELETE FROM files WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM files WHERE lastSeenAt < :cutoff")
    suspend fun pruneMissing(cutoff: Long): Int

    @Query("SELECT id FROM files WHERE lastSeenAt < :cutoff")
    suspend fun staleIds(cutoff: Long): List<Long>

    /** Cheap candidate fetch for fuzzy name matching (capped). */
    @Query("SELECT * FROM files WHERE nameNormalized LIKE '%' || :needle || '%' LIMIT :limit")
    suspend fun nameLike(needle: String, limit: Int): List<FileEntity>
}

data class FileMetaRow(val path: String, val size: Long, val dateModified: Long)
data class FileMetaLite(
    val id: Long,
    val path: String,
    val name: String,
    val size: Long,
    val dateModified: Long,
    val contentIndexed: Boolean
)
data class HashGroup(val contentHash: String, val c: Int)

@Dao
interface SearchDao {

    // ---- FTS5 (virtual table `search_fts` created in FinderDatabase.Callback) ----

    @RawQuery
    suspend fun raw(query: SupportSQLiteQuery): List<FtsHit>

    suspend fun ftsSearch(match: String, limit: Int, offset: Int): List<FtsHit> {
        val sql = """
            SELECT fileId AS fileId,
                   -bm25(search_fts, 1.0, 10.0, 4.0, 1.0) AS rank,
                   snippet(search_fts, 3, '[', ']', '…', 14) AS snippet
            FROM search_fts
            WHERE search_fts MATCH ?
            ORDER BY rank DESC
            LIMIT ? OFFSET ?
        """.trimIndent()
        return raw(SimpleSQLiteQuery(sql, arrayOf(match, limit, offset)))
    }

    suspend fun ftsCount(match: String): Int {
        val sql = "SELECT COUNT(*) AS fileId, 0.0 AS rank, '' AS snippet FROM search_fts WHERE search_fts MATCH ?"
        return raw(SimpleSQLiteQuery(sql, arrayOf(match))).firstOrNull()?.fileId?.toInt() ?: 0
    }

    suspend fun ftsInsert(fileId: Long, name: String, path: String, content: String) {
        raw(
            SimpleSQLiteQuery(
                "INSERT INTO search_fts(fileId, name, path, content) VALUES (?,?,?,?)",
                arrayOf(fileId, name, path, content)
            )
        )
    }

    suspend fun ftsDelete(fileId: Long) {
        raw(SimpleSQLiteQuery("DELETE FROM search_fts WHERE fileId = ?", arrayOf(fileId)))
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDocument(doc: DocumentEntity)

    @Query("DELETE FROM documents WHERE fileId = :fileId")
    suspend fun deleteDocument(fileId: Long)

    // ---- TF-IDF local semantic index ----

    @Query("SELECT docCount FROM corpus_stats WHERE id = 1")
    suspend fun corpusDocCount(): Int?

    @Query("SELECT COUNT(*) FROM documents")
    suspend fun documentCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCorpusStats(stats: CorpusStatsEntity)

    @Query("DELETE FROM content_terms WHERE fileId = :fileId")
    suspend fun clearTerms(fileId: Long)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTerms(terms: List<ContentTermEntity>)

    @Query("SELECT COUNT(*) FROM content_terms WHERE term = :term")
    suspend fun documentFrequency(term: String): Int

    /** Candidate docs for one query term, strongest term frequencies first. */
    @Query("SELECT fileId, tf FROM content_terms WHERE term = :term ORDER BY tf DESC LIMIT :limit")
    suspend fun docsForTerm(term: String, limit: Int): List<TermDocRow>

    // ---- Recent queries ----

    @Insert
    suspend fun insertRecent(recent: RecentQueryEntity)

    @Query("DELETE FROM recent_queries WHERE query = :q")
    suspend fun removeRecent(q: String)

    @Query("SELECT DISTINCT query FROM recent_queries ORDER BY usedAt DESC LIMIT :limit")
    suspend fun recentQueries(limit: Int): List<String>

    @Query("DELETE FROM recent_queries WHERE id NOT IN (SELECT id FROM recent_queries ORDER BY usedAt DESC LIMIT :keep)")
    suspend fun trimRecent(keep: Int)
}

data class TermDocRow(val fileId: Long, val tf: Int)

@Dao
interface IndexStateDao {
    @Query("SELECT value FROM index_state WHERE key = :key")
    suspend fun get(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun set(state: IndexStateEntity)

    @Query("DELETE FROM index_state WHERE key = :key")
    suspend fun clear(key: String)
}
