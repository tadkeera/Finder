package com.finder.smartfiles.core.util

import java.security.MessageDigest
import java.text.Normalizer
import kotlin.math.min

/**
 * Text normalization + tokenization shared by the search engine.
 * Arabic-aware: strips diacritics (tashkeel), unifies alef/ya/ta-marbuta forms,
 * removes tatweel — so "مُحَمَّد" matches "محمد" and "أحمد" matches "احمد".
 */
object TextNormalizer {

    private val ARABIC_DIACRITICS = Regex("[\\u0610-\\u061A\\u064B-\\u065F\\u0670\\u06D6-\\u06ED\\u08D4-\\u08E1\\u08E3-\\u08FF]")
    private val TATWEEL = Regex("\\u0640")
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    /** Normalize a string for matching/indexing purposes. */
    fun normalize(input: String): String {
        var s = Normalizer.normalize(input, Normalizer.Form.NFKC).lowercase()
        s = ARABIC_DIACRITICS.replace(s, "")
        s = TATWEEL.replace(s, "")
        // Unify Arabic letter variants.
        s = s.replace('\u0622', '\u0627') // آ -> ا
            .replace('\u0623', '\u0627') // أ -> ا
            .replace('\u0625', '\u0627') // إ -> ا
            .replace('\u0671', '\u0627') // ٱ -> ا
            .replace('\u0649', '\u064A') // ى -> ي
            .replace('\u0629', '\u0647') // ة -> ه
            .replace('\u06CC', '\u064A') // ی -> ي
            .replace('\u06A9', '\u0643') // ک -> ك
        return s.replace(Regex("\\s+"), " ").trim()
    }

    /** Split normalized text into searchable tokens (Arabic + Latin + digits). */
    fun tokenize(input: String): List<String> =
        NON_ALNUM.split(normalize(input))
            .filter { it.length >= 2 || it.all(Char::isDigit) }
            .filter { it.isNotBlank() }

    /** Escape a token for an FTS5 MATCH expression (quoted literal). */
    fun ftsQuote(token: String): String = "\"" + token.replace("\"", "\"\"") + "\""

    /**
     * Damerau–Levenshtein distance with an early-exit bound.
     * Supports one transposition ("teh" ~ "the").
     */
    fun editDistance(a: String, b: String, maxDistance: Int = Int.MAX_VALUE): Int {
        if (a == b) return 0
        if (kotlin.math.abs(a.length - b.length) > maxDistance) return maxDistance + 1
        val prevPrev = IntArray(b.length + 1)
        val prev = IntArray(b.length + 1)
        val cur = IntArray(b.length + 1)
        for (j in 0..b.length) prev[j] = j
        for (i in 1..a.length) {
            cur[0] = i
            var rowMin = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var v = min(min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) {
                    v = min(v, prevPrev[j - 2] + 1)
                }
                cur[j] = v
                if (v < rowMin) rowMin = v
            }
            if (rowMin > maxDistance) return maxDistance + 1
            prevPrev.indices.forEach { prevPrev[it] = prev[it] }
            prev.indices.forEach { prev[it] = cur[it] }
        }
        return prev[b.length]
    }

    /** Similarity ratio in [0,1] derived from edit distance. */
    fun similarity(a: String, b: String): Double {
        if (a.isEmpty() && b.isEmpty()) return 1.0
        val maxLen = maxOf(a.length, b.length)
        if (maxLen == 0) return 1.0
        val dist = editDistance(a, b, maxLen)
        return 1.0 - dist.toDouble() / maxLen
    }
}

/** Streaming SHA-256 (used for exact duplicate detection). */
object HashUtils {
    private const val BUFFER = 64 * 1024

    fun sha256(stream: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(BUFFER)
        while (true) {
            val read = stream.read(buf)
            if (read < 0) break
            digest.update(buf, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
