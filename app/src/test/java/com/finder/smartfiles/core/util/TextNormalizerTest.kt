package com.finder.smartfiles.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextNormalizerTest {

    @Test
    fun `arabic diacritics are stripped`() {
        assertEquals("محمد", TextNormalizer.normalize("مُحَمَّد"))
    }

    @Test
    fun `arabic letter variants are unified`() {
        assertEquals("احمد", TextNormalizer.normalize("أحمد"))
        assertEquals("ايمان", TextNormalizer.normalize("إيمان"))
        // ى -> ي and ة -> ه so variant spellings match each other
        assertEquals("مصطفي", TextNormalizer.normalize("مُصطفى"))
        assertEquals("ملفه", TextNormalizer.normalize("ملفة"))
    }

    @Test
    fun `case and whitespace are normalized`() {
        assertEquals("hello world", TextNormalizer.normalize("  Hello   WORLD  "))
    }

    @Test
    fun `tokenize splits on punctuation and keeps digits`() {
        val tokens = TextNormalizer.tokenize("report-2024.pdf; نسخة نهائية!")
        assertTrue("report" in tokens)
        assertTrue("2024" in tokens)
        assertTrue("pdf" in tokens)
        // ة normalizes to ه for matching
        assertTrue("نهائيه" in tokens)
    }

    @Test
    fun `edit distance handles transposition`() {
        assertEquals(0, TextNormalizer.editDistance("the", "the"))
        assertEquals(1, TextNormalizer.editDistance("the", "teh")) // transposition = 1
        assertEquals(1, TextNormalizer.editDistance("cat", "cut"))
        assertEquals(1, TextNormalizer.editDistance("cat", "cats"))
        assertEquals(3, TextNormalizer.editDistance("kitten", "sitting"))
    }

    @Test
    fun `edit distance respects early-exit bound`() {
        assertTrue(TextNormalizer.editDistance("abcdefgh", "zzzzzzzz", maxDistance = 2) > 2)
    }

    @Test
    fun `similarity is symmetric and bounded`() {
        val s1 = TextNormalizer.similarity("report", "repotr")
        val s2 = TextNormalizer.similarity("repotr", "report")
        assertEquals(s1, s2, 1e-9)
        assertTrue(s1 in 0.0..1.0)
        assertTrue(s1 > 0.8)
    }

    @Test
    fun `fts quoting escapes embedded quotes`() {
        assertEquals("\"a\"\"b\"", TextNormalizer.ftsQuote("a\"b"))
    }
}
