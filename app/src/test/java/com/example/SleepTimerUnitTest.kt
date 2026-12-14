package com.example

import com.example.model.SleepTimerCalculator
import com.example.model.SleepTimerMode
import com.example.model.SleepTimerPreset
import com.example.model.SleepTimerState
import com.example.model.formatSleepBadgeLabel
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
        assertTrue(started.isDurationCountdown)
        assertFalse(started.isEndOfTrack)
        assertEquals(SleepTimerMode.DURATION, started.mode)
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
        assertEquals(SleepTimerMode.OFF, doneState.mode)
        assertEquals(0L, doneState.remainingMs)
    }

    @Test
    fun `end of track mode stays armed across time ticks and finishes on track completion`() {
        val armed = SleepTimerCalculator.startEndOfTrack(
            trackKey = "audius_123",
            trackTitle = "Midnight Echo"
        )

        assertTrue(armed.isActive)
        assertTrue(armed.isEndOfTrack)
        assertFalse(armed.isDurationCountdown)
        assertEquals(SleepTimerMode.END_OF_TRACK, armed.mode)
        assertEquals("audius_123", armed.targetTrackKey)
        assertEquals("Midnight Echo", armed.targetTrackTitle)

        // Time ticking does NOT finish end-of-track mode
        val (stillArmed, tickedFinished) = SleepTimerCalculator.tick(armed, nowElapsedMs = 999_999L)
        assertFalse(tickedFinished)
        assertTrue(stillArmed.isEndOfTrack)

        // Natural track completion triggers finish and clears state
        val (completed, endedFinished) = SleepTimerCalculator.completeEndOfTrack(stillArmed)
        assertTrue(endedFinished)
        assertFalse(completed.isActive)
        assertEquals(SleepTimerMode.OFF, completed.mode)
    }

    @Test
    fun `fadeVolumeMultiplier gently attenuates only inside fade window when enabled`() {
        val outsideWindow = SleepTimerCalculator.start(minutes = 1, nowElapsedMs = 0L, fadeOutEnabled = true)
        assertEquals(1f, SleepTimerCalculator.fadeVolumeMultiplier(outsideWindow), 0.001f)

        val halfwayFade = outsideWindow.copy(remainingMs = 2_000L)
        assertEquals(0.5f, SleepTimerCalculator.fadeVolumeMultiplier(halfwayFade), 0.001f)

        val disabledFade = SleepTimerCalculator.updateFadeOut(halfwayFade, enabled = false)
        assertEquals(1f, SleepTimerCalculator.fadeVolumeMultiplier(disabledFade), 0.001f)
    }

    @Test
    fun `extend adds time to active timer and cancel resets state`() {
        val now = 5_000L
        val started = SleepTimerCalculator.start(minutes = 30, nowElapsedMs = now)
        val extended = SleepTimerCalculator.extend(started, extraMinutes = 5, nowElapsedMs = now + 60_000L)

        assertTrue(extended.isActive)
        assertEquals(SleepTimerMode.DURATION, extended.mode)
        assertEquals(34 * 60_000L, extended.remainingMs)
        assertEquals(now + 35 * 60_000L, extended.endElapsedRealtimeMs)
        assertNull(extended.selectedMinutes)

        val cancelled = SleepTimerCalculator.cancel()
        assertEquals(SleepTimerState(), cancelled)
        assertFalse(cancelled.isActive)
    }

    @Test
    fun `formatSleepCountdown and badge labels format duration and end of track cleanly`() {
        assertEquals("00:00", formatSleepCountdown(0L))
        assertEquals("00:01", formatSleepCountdown(1L))
        assertEquals("15:00", formatSleepCountdown(15 * 60_000L))
        assertEquals("45:00", formatSleepCountdown(45 * 60_000L))
        assertEquals("60:00", formatSleepCountdown(60 * 60_000L))
        assertEquals("1:40:00", formatSleepCountdown(100 * 60_000L))

        val endArmed = SleepTimerCalculator.startEndOfTrack("id_1", "Nocturne")
        assertEquals("End of track", formatSleepBadgeLabel(endArmed, trackPositionMs = 0L, trackDurationMs = 0L))
        assertEquals("End • 01:30", formatSleepBadgeLabel(endArmed, trackPositionMs = 90_000L, trackDurationMs = 180_000L))
        assertEquals("Sleep", formatSleepBadgeLabel(SleepTimerState()))
    }
}
