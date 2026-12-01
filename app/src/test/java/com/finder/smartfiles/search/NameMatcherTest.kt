package com.finder.smartfiles.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NameMatcherTest {

    private val tokens = listOf("lab", "calibration", "report")

    @Test
    fun `exact match scores highest`() {
        val exact = NameMatcher.score("lab calibration report", "lab calibration report", tokens)
        val prefix = NameMatcher.score("lab calibration report 2024", "lab calibration report", tokens)
        assertTrue(exact > prefix)
        assertEquals(3.0, exact, 1e-9)
    }

    @Test
    fun `substring match beats token coverage`() {
        val sub = NameMatcher.score("x lab calibration report y", "lab calibration report", tokens)
        assertTrue(sub >= 1.5)
    }

    @Test
    fun `fuzzy matching tolerates typos`() {
        val typo = NameMatcher.score("calibration report", "calibraton repot", listOf("calibraton", "repot"))
        assertTrue("typo score was $typo", typo > 1.0)
    }

    @Test
    fun `unrelated name scores near zero`() {
        val unrelated = NameMatcher.score("vacation photo beach", "lab calibration report", tokens)
        assertTrue(unrelated < 0.7)
    }

    @Test
    fun `name without extension compares against bare name`() {
        val score = NameMatcher.score("invoice.pdf", "invoice", listOf("invoice"))
        assertTrue(score >= 3.0)
    }
}
