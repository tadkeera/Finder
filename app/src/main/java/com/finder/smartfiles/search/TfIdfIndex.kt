package com.finder.smartfiles.search

import com.finder.smartfiles.core.util.TextNormalizer
import com.finder.smartfiles.data.db.ContentTermEntity
import com.finder.smartfiles.data.db.SearchDao
import kotlin.math.ln

/**
 * Pure ranking math for the local semantic index (unit-testable, no Android deps).
 * TF-IDF with log-TF saturation and cosine-style accumulation.
 */
object TfIdfScorer {

    /** idf = ln(1 + N/df) — smooth, always positive. */
    fun idf(docCount: Int, documentFrequency: Int): Double {
        val n = docCount.coerceAtLeast(1).toDouble()
        val df = documentFrequency.coerceAtLeast(1).toDouble()
        return ln(1.0 + n / df)
    }

    /** Log-saturated term weight: 1 + ln(tf). */
    fun tfWeight(tf: Int): Double = 1.0 + ln(tf.coerceAtLeast(1).toDouble())

    /** Accumulate one (term, postings) list into per-document scores. */
    fun accumulate(
        scores: MutableMap<Long, Double>,
        idf: Double,
        postings: List<Pair<Long, Int>>
    ) {
        for ((fileId, tf) in postings) {
            scores[fileId] = (scores[fileId] ?: 0.0) + idf * tfWeight(tf)
        }
    }
}

/**
 * Local semantic search index: (fileId, term, tf) postings + corpus stats.
 * No network, no embeddings — a real TF-IDF vector space over normalized
 * Arabic/Latin tokens, enabling natural-language-ish retrieval ("تقارير معايرة
 * معدات المختبر") even when the exact phrase is absent from the filename.
 */
class TfIdfIndex(private val searchDao: SearchDao) {

    /** Rebuild term postings for one document (top-K terms by frequency). */
    suspend fun rebuildTerms(fileId: Long, text: String) {
        val tokens = TextNormalizer.tokenize(text)
        val top = tokens.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
            .take(MAX_TERMS_PER_DOC)
        searchDao.clearTerms(fileId)
        searchDao.insertTerms(top.map { ContentTermEntity(fileId, it.key, it.value) })
    }

    suspend fun refreshCorpusStats() {
        searchDao.upsertCorpusStats(
            com.finder.smartfiles.data.db.CorpusStatsEntity(docCount = searchDao.documentCount())
        )
    }

    /**
     * Score documents against query tokens. Returns fileId → score,
     * strongest [limit] documents only.
     */
    suspend fun score(queryTokens: List<String>, limit: Int): Map<Long, Double> {
        if (queryTokens.isEmpty()) return emptyMap()
        val n = searchDao.corpusDocCount() ?: 0
        val scores = HashMap<Long, Double>()
        for (token in queryTokens.distinct()) {
            val df = searchDao.documentFrequency(token)
            if (df == 0) continue
            val weight = TfIdfScorer.idf(n, df)
            val postings = searchDao.docsForTerm(token, POSTINGS_PER_TERM)
                .map { it.fileId to it.tf }
            TfIdfScorer.accumulate(scores, weight, postings)
        }
        // Normalize by query length for comparability across queries.
        val qLen = queryTokens.distinct().size.coerceAtLeast(1)
        return scores.entries
            .sortedByDescending { it.value }
            .take(limit)
            .associate { it.key to it.value / qLen }
    }

    companion object {
        const val MAX_TERMS_PER_DOC = 5_000
        const val POSTINGS_PER_TERM = 800
    }
}
