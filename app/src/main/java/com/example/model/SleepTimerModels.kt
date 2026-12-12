package com.example.model

import java.util.Locale

enum class SleepTimerPreset(
    val minutes: Int,
    val shortLabel: String,
    val fullLabel: String,
    val tagline: String
) {
    FIFTEEN_MIN(15, "15m", "15 minutes", "Quick wind-down"),
    THIRTY_MIN(30, "30m", "30 minutes", "Half-hour session"),
    FORTY_FIVE_MIN(45, "45m", "45 minutes", "Deep rest"),
    SIXTY_MIN(60, "60m", "60 minutes", "Full hour")
}

data class SleepTimerState(
    val isActive: Boolean = false,
    val totalDurationMs: Long = 0L,
    val remainingMs: Long = 0L,
    val endElapsedRealtimeMs: Long = 0L,
    val selectedMinutes: Int? = null
) {
    val progressFraction: Float
        get() = if (isActive && totalDurationMs > 0L) {
            (remainingMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

object SleepTimerCalculator {

    fun start(minutes: Int, nowElapsedMs: Long): SleepTimerState {
        val clampedMinutes = minutes.coerceIn(1, 240)
        val durationMs = clampedMinutes * 60_000L
        return SleepTimerState(
            isActive = true,
            totalDurationMs = durationMs,
            remainingMs = durationMs,
            endElapsedRealtimeMs = nowElapsedMs + durationMs,
            selectedMinutes = clampedMinutes
        )
    }

    fun extend(
        current: SleepTimerState,
        extraMinutes: Int,
        nowElapsedMs: Long
    ): SleepTimerState {
        val addedMs = extraMinutes.coerceAtLeast(1) * 60_000L
        if (!current.isActive || current.endElapsedRealtimeMs <= nowElapsedMs) {
            return start(extraMinutes, nowElapsedMs)
        }
        val currentRemaining = (current.endElapsedRealtimeMs - nowElapsedMs).coerceAtLeast(0L)
        val newRemaining = currentRemaining + addedMs
        val newTotal = maxOf(current.totalDurationMs + addedMs, newRemaining)
        return current.copy(
            isActive = true,
            totalDurationMs = newTotal,
            remainingMs = newRemaining,
            endElapsedRealtimeMs = current.endElapsedRealtimeMs + addedMs,
            selectedMinutes = null
        )
    }

    fun tick(
        current: SleepTimerState,
        nowElapsedMs: Long
    ): Pair<SleepTimerState, Boolean> {
        if (!current.isActive) return current to false
        val remaining = (current.endElapsedRealtimeMs - nowElapsedMs).coerceAtLeast(0L)
        return if (remaining <= 0L) {
            SleepTimerState() to true
        } else {
            current.copy(remainingMs = remaining) to false
        }
    }

    fun cancel(): SleepTimerState = SleepTimerState()
}

fun formatSleepCountdown(remainingMs: Long): String {
    val totalSeconds = ((remainingMs.coerceAtLeast(0L) + 999L) / 1000L)
    val totalMinutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return if (totalMinutes >= 100L) {
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        String.format(Locale.US, "%d:%02d:%02d", hours, mins, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", totalMinutes, seconds)
    }
}
