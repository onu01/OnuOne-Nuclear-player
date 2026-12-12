package com.example

import com.example.model.LyricLine
import com.example.ui.components.findActiveLyricIndex
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsSyncUnitTest {

    @Test
    fun `findActiveLyricIndex returns expected line for timestamps`() {
        val lines = listOf(
            LyricLine(timeMs = 5_000L, text = "First line"),
            LyricLine(timeMs = 12_500L, text = "Second line"),
            LyricLine(timeMs = 20_000L, text = "Third line")
        )

        assertEquals(-1, findActiveLyricIndex(lines, 1_000L))
        assertEquals(0, findActiveLyricIndex(lines, 5_000L))
        assertEquals(0, findActiveLyricIndex(lines, 10_000L))
        assertEquals(1, findActiveLyricIndex(lines, 12_500L))
        assertEquals(2, findActiveLyricIndex(lines, 45_000L))
        assertEquals(-1, findActiveLyricIndex(emptyList(), 5_000L))
    }
}
