package com.barberflow.app.messaging

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class NextGenerationTest {
    @Test
    fun `normal clock advances to now or one past the current generation`() {
        assertEquals(5_000L, nextGeneration(current = 1_000L, now = 5_000L))
        assertEquals(5_001L, nextGeneration(current = 5_000L, now = 5_000L))
    }

    @Test
    fun `small backward clock step still increases the generation`() {
        assertEquals(21L, nextGeneration(current = 20L, now = 15L))
    }

    @Test
    fun `generation recorded while the clock was ahead comes back to now and still changes`() {
        val now = 1_000L
        val fromFuture = 86_400_000L
        val next = nextGeneration(current = fromFuture, now = now)
        assertEquals(now, next)
        assertNotEquals(fromFuture, next)
    }
}
