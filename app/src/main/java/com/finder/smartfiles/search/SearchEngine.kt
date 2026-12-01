package com.finder.smartfiles.search

import com.finder.smartfiles.core.util.TextNormalizer
import com.finder.smartfiles.data.db.FinderDatabase
import com.finder.smartfiles.data.model.FileCategory
import com.finder.smartfiles.data.model.SearchRequest
import com.finder.smartfiles.data.model.SearchResponse
import com.finder.smartfiles.data.model.SearchResult
import com.finder.smartfiles.data.model.SearchScope

/**
 * Pure filename scoring (unit-testable). Handles exact / prefix / substring /
 * token-coverage / fuzzy (typo-tolerant) matching over normalized names.
 */
object NameMatcher {

    const val FUZZY_THRESHOLD = 0.72

    fun score(nameNormalized: String, queryNormalized: String, queryTokens: List<String>): Double {
        if (queryNormalized.isBlank()) return 0.0
        val bare = nameNormalized.substringBeforeLast('.')
        var best = 0.0

        when {
            nameNormalized == queryNormalized || bare == queryNormalized -> best = 3.0
            bare.startsWith(queryNormalized) -> best = 2.2
            nameNormalized.startsWith(queryNormalized) -> best = 2.1
            bare.contains(queryNormalized) -> best = 1.6
            nameNormalized.contains(queryNormalized) -> best = 1.5
        }

        // Token coverage: how much of the query appears somewhere in the name.
        if (queryTokens.isNotEmpty()) {
            val covered = queryTokens.count { nameNormalized.contains(it) }
            best = maxOf(best, 1.4 * covered / queryTokens.size)
        }

        // Fuzzy: typo-tolerant whole-name and per-word similarity.
        val wholeSim = TextNormalizer.similarity(queryNormalized, bare)
        if (wholeSim >= FUZZY_THRESHOLD) best = maxOf(best, wholeSim * 1.5)
        for (word in bare.split(Regex("[\\s_\\-\\.]+"))) {
            if (word.length < 3) continue
            val sim = TextNormalizer.similarity(queryNormalized, word)
            if (sim >= FUZZY_THRESHOLD) {
                best = maxOf(best, sim * 1.3)
                break
            }
        }
        return best
    }
}

private data class Hit(
    val fileId: Long,
    var nameScore: Double = 0.0,
    var ftsScore: Double = 0.0,
    var tfidfScore: Double = 0.0,
    var snippet: String = ""
) {
    fun total(): Double = 1.15 * nameScore + 1.0 * ftsScore + 0.85 * tfidfScore
}

/**
 * Multi-layer local search engine:
 *
 *  1. FULL-TEXT — SQLite FTS5 MATCH with BM25 ranking + snippets
 *     (PDF / Word / Excel / PowerPoint / TXT / OCR text … whatever the
 *     extraction pipeline indexed).
 *  2. FILE NAME — exact, prefix, substring and fuzzy (typo-tolerant) matching.
 *  3. SEMANTIC — local TF-IDF vector space over Arabic/Latin normalized tokens,
 *     for natural-language queries whose words are not literally in the name.
 *
 * Layer scores are max-normalized and merged with fixed weights; results are
 * category-filtered, paginated, and hydrated for direct UI display.
 */
class SearchEngine(db: FinderDatabase) {

    private val fileDao = db.fileDao()
    private val searchDao = db.searchDao()
    private val tfIdf = TfIdfIndex(searchDao)

    suspend fun search(request: SearchRequest): SearchResponse {
        val started = System.currentTimeMillis()
        val raw = request.query.trim()
        if (raw.isBlank()) return SearchResponse(emptyList(), 0, 0)

        val normalized = TextNormalizer.normalize(raw)
        val tokens = TextNormalizer.tokenize(raw)
        val hits = HashMap<Long, Hit>()

        // ---- Layer 1: full-text (FTS5 / BM25) ----
        if (request.scope != SearchScope.FILE_NAME) {
            val match = buildFtsMatch(raw, tokens)
            if (match != null) {
                runCatching {
                    val ftsHits = searchDao.ftsSearch(match, request.limit * 3 + 50, 0)
                    val maxRank = ftsHits.maxOfOrNull { it.rank }?.takeIf { it > 0 } ?: 1.0
                    for (h in ftsHits) {
                        val hit = hits.getOrPut(h.fileId) { Hit(h.fileId) }
                        hit.ftsScore = maxOf(hit.ftsScore, h.rank / maxRank * 3.0)
                        if (hit.snippet.isBlank()) hit.snippet = h.snippet
                    }
                }
            }
        }

        // ---- Layer 2: filename (exact / partial / fuzzy) ----
        if (request.scope != SearchScope.CONTENT) {
            val candidates = LinkedHashMap<Long, com.finder.smartfiles.data.db.FileEntity>()
            fileDao.nameLike(normalized, CANDIDATES_PER_KEY).forEach { candidates[it.id] = it }
            for (t in tokens.take(6)) {
                fileDao.nameLike(t, CANDIDATES_PER_KEY).forEach { candidates[it.id] = it }
            }
            for (entity in candidates.values) {
                val s = NameMatcher.score(entity.nameNormalized, normalized, tokens)
                if (s > 0) {
                    val hit = hits.getOrPut(entity.id) { Hit(entity.id) }
                    hit.nameScore = maxOf(hit.nameScore, s)
                }
            }
        }

        // ---- Layer 3: local semantic (TF-IDF cosine-style) ----
        if (request.scope != SearchScope.FILE_NAME && tokens.isNotEmpty()) {
            runCatching {
                val semantic = tfIdf.score(tokens, request.limit * 3 + 50)
                val maxScore = semantic.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
                for ((fileId, score) in semantic) {
                    val hit = hits.getOrPut(fileId) { Hit(fileId) }
                    hit.tfidfScore = maxOf(hit.tfidfScore, score / maxScore * 3.0)
                }
            }
        }

        if (hits.isEmpty()) return SearchResponse(emptyList(), 0, System.currentTimeMillis() - started)

        // ---- Merge, hydrate, filter, paginate ----
        val ordered = hits.values.sortedByDescending { it.total() }
        val allIds = ordered.map { it.fileId }
        val entitiesById = fileDao.byIds(allIds).associateBy { it.id }

        val filtered = ordered.filter { hit ->
            val e = entitiesById[hit.fileId] ?: return@filter false
            if (e.isDirectory) return@filter false
            request.category == null || e.category == request.category.name
        }

        val page = filtered.drop(request.offset).take(request.limit)
        val results = page.mapNotNull { hit ->
            val e = entitiesById[hit.fileId] ?: return@mapNotNull null
            SearchResult(
                fileId = e.id,
                name = e.name,
                extension = e.extension,
                mimeType = e.mimeType,
                size = e.size,
                dateModified = e.dateModified,
                snippet = hit.snippet.replace(Regex("\\s+"), " ").trim(),
                score = hit.total(),
                path = e.path,
                parentPath = e.parentPath,
                category = runCatching { FileCategory.valueOf(e.category) }.getOrDefault(FileCategory.OTHER),
                uri = e.uri
            )
        }

        return SearchResponse(
            results = results,
            totalMatched = filtered.size,
            tookMs = System.currentTimeMillis() - started
        )
    }

    /** Query suggestions: recent queries + filename completions. */
    suspend fun suggest(prefix: String, limit: Int = 8): List<String> {
        val normalized = TextNormalizer.normalize(prefix)
        if (normalized.isBlank()) return emptyList()
        val recent = searchDao.recentQueries(limit)
        val names = fileDao.nameLike(normalized, limit).map { it.name }
        return (recent + names).distinct().take(limit)
    }

    suspend fun recordQuery(query: String) {
        val q = query.trim()
        if (q.isBlank()) return
        searchDao.removeRecent(q)
        searchDao.insertRecent(com.finder.smartfiles.data.db.RecentQueryEntity(query = q, usedAt = System.currentTimeMillis()))
        searchDao.trimRecent(50)
    }

    /**
     * Build an FTS5 MATCH expression: quoted phrases are preserved as phrases,
     * remaining tokens become OR-ed prefix terms (recall-friendly).
     */
    private fun buildFtsMatch(raw: String, tokens: List<String>): String? {
        val phrases = PHRASE_REGEX.findAll(raw).map { it.groupValues[1] }.toList()
        val parts = buildList {
            phrases.forEach { add(TextNormalizer.ftsQuote(it)) }
            if (phrases.isEmpty()) tokens.take(12).forEach { add("${TextNormalizer.ftsQuote(it)}*") }
        }
        return parts.distinct().joinToString(" OR ").ifBlank { null }
    }

    companion object {
        private val PHRASE_REGEX = Regex("\"([^\"]+)\"")
        private const val CANDIDATES_PER_KEY = 600
    }
}
