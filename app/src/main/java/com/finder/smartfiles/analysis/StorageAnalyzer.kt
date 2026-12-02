package com.finder.smartfiles.analysis

import com.finder.smartfiles.core.util.HashUtils
import com.finder.smartfiles.data.db.FileEntity
import com.finder.smartfiles.data.db.FinderDatabase
import java.io.File

/** Group of files sharing one content hash (exact duplicates). */
data class DuplicateGroup(
    val hash: String,
    val totalSize: Long,
    val files: List<FileEntity>
)

/** Pair of visually similar images (perceptual hash close). */
data class SimilarImagePair(
    val a: FileEntity,
    val b: FileEntity,
    val distance: Int
)

data class StorageOverview(
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val fileCount: Int,
    val folderCount: Int,
    val totalIndexedBytes: Long
)

/**
 * Storage analysis: largest files/folders, duplicates, empty & old files,
 * per-category distribution and a conservative recoverable-space estimate.
 * NEVER deletes anything — the UI must require explicit user confirmation.
 */
class StorageAnalyzer(private val db: FinderDatabase) {

    private val fileDao = db.fileDao()

    suspend fun largestFiles(limit: Int = 50): List<FileEntity> = fileDao.largestFiles(limit)

    suspend fun oldestFiles(limit: Int = 50): List<FileEntity> = fileDao.oldestFiles(limit)

    suspend fun emptyFiles(limit: Int = 200): List<FileEntity> = fileDao.emptyFiles(limit)

    suspend fun categoryDistribution() = fileDao.categoryCounts()

    suspend fun totals(): Pair<Int, Int> = fileDao.fileCount() to fileDao.folderCount()

    /** Exact duplicates: same SHA-256, two or more files. */
    suspend fun duplicateGroups(maxGroups: Int = 100): List<DuplicateGroup> {
        // Hashing runs ON DEMAND (not during indexing) and only for files that
        // share the same size — the only possible duplicate candidates.
        val sizes = fileDao.sizesWithDuplicates()
        for (size in sizes) {
            val files = fileDao.bySize(size)
            for (f in files) {
                if (f.contentHash != null) continue
                val hash = if (f.size == 0L) EMPTY_SHA256 else runCatching {
                    val file = File(f.path)
                    if (file.canRead()) file.inputStream().use { HashUtils.sha256(it) } else null
                }.getOrNull()
                if (hash != null) fileDao.setHash(f.id, hash)
            }
        }
        val hashes = fileDao.duplicateHashes().take(maxGroups)
        return hashes.map { group ->
            val files = fileDao.byHash(group.contentHash)
            DuplicateGroup(
                hash = group.contentHash,
                totalSize = files.sumOf { it.size },
                files = files
            )
        }
    }

    /**
     * Similar images: compare dHash values of indexed images.
     * Hamming distance <= [threshold] bits (of 64) counts as visually similar.
     */
    suspend fun similarImages(
        hashes: Map<Long, Long>,
        threshold: Int = 8,
        maxPairs: Int = 200
    ): List<SimilarImagePair> {
        val ids = hashes.keys.toList()
        val pairs = ArrayList<SimilarImagePair>()
        outer@ for (i in ids.indices) {
            for (j in i + 1 until ids.size) {
                val d = PerceptualHash.hammingDistance(hashes[ids[i]]!!, hashes[ids[j]]!!)
                if (d <= threshold) {
                    val a = fileDao.byId(ids[i]) ?: continue
                    val b = fileDao.byId(ids[j]) ?: continue
                    pairs += SimilarImagePair(a, b, d)
                    if (pairs.size >= maxPairs) break@outer
                }
            }
        }
        return pairs
    }

    /**
     * Conservative "potentially recoverable" estimate:
     *   sum(sizes of duplicate copies beyond the first per group) + empty files.
     * Never labels files as unnecessary merely for being old or large.
     */
    suspend fun recoverableEstimateBytes(): Long {
        val duplicates = duplicateGroups().sumOf { group ->
            group.totalSize - (group.files.maxOfOrNull { it.size } ?: 0)
        }
        val empty = emptyFiles(limit = Int.MAX_VALUE).sumOf { it.size }
        return duplicates + empty
    }

    companion object {
        /** SHA-256 of an empty input — all zero-byte files share it. */
        private const val EMPTY_SHA256 =
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
    }
}
