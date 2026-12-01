package com.finder.smartfiles.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TfIdfScorerTest {

    @Test
    fun `idf decreases with document frequency`() {
        val rare = TfIdfScorer.idf(docCount = 1000, documentFrequency = 2)
        val common = TfIdfScorer.idf(docCount = 1000, documentFrequency = 500)
        assertTrue(rare > common)
    }

    @Test
    fun `tf weight saturates`() {
        assertEquals(1.0, TfIdfScorer.tfWeight(1), 1e-9)
        assertTrue(TfIdfScorer.tfWeight(100) < TfIdfScorer.tfWeight(101))
        assertTrue(TfIdfScorer.tfWeight(2) - TfIdfScorer.tfWeight(1) >
            TfIdfScorer.tfWeight(101) - TfIdfScorer.tfWeight(100))
    }

    @Test
    fun `accumulate sums across terms`() {
        val scores = HashMap<Long, Double>()
        TfIdfScorer.accumulate(scores, 1.0, listOf(1L to 2, 2L to 1))
        TfIdfScorer.accumulate(scores, 2.0, listOf(1L to 1))
        assertEquals(1.0 * TfIdfScorer.tfWeight(2) + 2.0 * TfIdfScorer.tfWeight(1), scores[1L]!!, 1e-9)
        assertEquals(1.0 * TfIdfScorer.tfWeight(1), scores[2L]!!, 1e-9)
    }

    @Test
    fun `document matching more query terms ranks higher`() {
        val scores = HashMap<Long, Double>()
        // doc 1 matches both query terms, doc 2 only one
        TfIdfScorer.accumulate(scores, 1.0, listOf(1L to 3, 2L to 5))
        TfIdfScorer.accumulate(scores, 1.0, listOf(1L to 3))
        assertTrue(scores[1L]!! > scores[2L]!!)
    }
}
