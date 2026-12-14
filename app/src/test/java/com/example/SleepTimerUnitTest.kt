package com.example

import com.example.model.SleepTimerCalculator
import com.example.model.SleepTimerPreset
import com.example.model.SleepTimerState
import com.example.model.formatSleepCountdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerUnitTest {

    @Test
    fun `presets provide 15m 30m 45m and 60m countdown options`() {
        assertEquals(
            listOf(15, 30, 45, 60),
            SleepTimerPreset.entries.map { it.minutes }
        )
        assertEquals(
            listOf("15m", "30m", "45m", "60m"),
            SleepTimerPreset.entries.map { it.shortLabel }
        )
    }

    @Test
    fun `start tick and finish transitions update state cleanly`() {
        val now = 10_000L
        val started = SleepTimerCalculator.start(minutes = 15, nowElapsedMs = now)

        assertTrue(started.isActive)
        assertEquals(15 * 60_000L, started.totalDurationMs)
        assertEquals(15 * 60_000L, started.remainingMs)
        assertEquals(now + 15 * 60_000L, started.endElapsedRealtimeMs)
        assertEquals(15, started.selectedMinutes)
        assertEquals(1f, started.progressFraction, 0.001f)

        // Halfway tick
        val (midState, midFinished) = SleepTimerCalculator.tick(started, now + 7 * 60_000L + 30_000L)
        assertFalse(midFinished)
        assertTrue(midState.isActive)
        assertEquals(7 * 60_000L + 30_000L, midState.remainingMs)
        assertEquals(0.5f, midState.progressFraction, 0.001f)

        // Exact expiration tick
        val (doneState, didFinish) = SleepTimerCalculator.tick(midState, started.endElapsedRealtimeMs)
        assertTrue(didFinish)
        assertFalse(doneState.isActive)
        assertEquals(0L, doneState.remainingMs)
    }

    @Test
    fun `extend adds time to active timer and cancel resets state`() {
        val now = 5_000L
        val started = SleepTimerCalculator.start(minutes = 30, nowElapsedMs = now)
        val extended = SleepTimerCalculator.extend(started, extraMinutes = 5, nowElapsedMs = now + 60_000L)

        assertTrue(extended.isActive)
        assertEquals(34 * 60_000L, extended.remainingMs)
        assertEquals(now + 35 * 60_000L, extended.endElapsedRealtimeMs)
        assertNull(extended.selectedMinutes)

        val cancelled = SleepTimerCalculator.cancel()
        assertEquals(SleepTimerState(), cancelled)
        assertFalse(cancelled.isActive)
    }

    @Test
    fun `formatSleepCountdown formats MM_SS and H_MM_SS cleanly`() {
        assertEquals("00:00", formatSleepCountdown(0L))
        assertEquals("00:01", formatSleepCountdown(1L))
        assertEquals("15:00", formatSleepCountdown(15 * 60_000L))
        assertEquals("45:00", formatSleepCountdown(45 * 60_000L))
        assertEquals("60:00", formatSleepCountdown(60 * 60_000L))
        assertEquals("1:40:00", formatSleepCountdown(100 * 60_000L))
    }
}
