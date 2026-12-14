package com.example.model

import java.util.Locale

enum class SleepTimerMode {
    OFF,
    DURATION,
    END_OF_TRACK
}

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
    val selectedMinutes: Int? = null,
    val mode: SleepTimerMode = if (isActive) SleepTimerMode.DURATION else SleepTimerMode.OFF,
    val targetTrackKey: String? = null,
    val targetTrackTitle: String? = null,
    val fadeOutEnabled: Boolean = true
) {
    val isEndOfTrack: Boolean
        get() = isActive && mode == SleepTimerMode.END_OF_TRACK

    val isDurationCountdown: Boolean
        get() = isActive && mode == SleepTimerMode.DURATION

    val progressFraction: Float
        get() = if (isDurationCountdown && totalDurationMs > 0L) {
            (remainingMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
}

object SleepTimerCalculator {

    const val DEFAULT_FADE_WINDOW_MS = 4_000L

    fun start(
        minutes: Int,
        nowElapsedMs: Long,
        fadeOutEnabled: Boolean = true
    ): SleepTimerState {
        val clampedMinutes = minutes.coerceIn(1, 240)
        val durationMs = clampedMinutes * 60_000L
        return SleepTimerState(
            isActive = true,
            totalDurationMs = durationMs,
            remainingMs = durationMs,
            endElapsedRealtimeMs = nowElapsedMs + durationMs,
            selectedMinutes = clampedMinutes,
            mode = SleepTimerMode.DURATION,
            targetTrackKey = null,
            targetTrackTitle = null,
            fadeOutEnabled = fadeOutEnabled
        )
    }

    fun startEndOfTrack(
        trackKey: String?,
        trackTitle: String?,
        fadeOutEnabled: Boolean = true
    ): SleepTimerState {
        return SleepTimerState(
            isActive = true,
            totalDurationMs = 0L,
            remainingMs = 0L,
            endElapsedRealtimeMs = 0L,
            selectedMinutes = null,
            mode = SleepTimerMode.END_OF_TRACK,
            targetTrackKey = trackKey?.takeIf { it.isNotBlank() },
            targetTrackTitle = trackTitle?.takeIf { it.isNotBlank() },
            fadeOutEnabled = fadeOutEnabled
        )
    }

    fun extend(
        current: SleepTimerState,
        extraMinutes: Int,
        nowElapsedMs: Long
    ): SleepTimerState {
        val addedMs = extraMinutes.coerceAtLeast(1) * 60_000L
        if (!current.isActive ||
            current.mode != SleepTimerMode.DURATION ||
            current.endElapsedRealtimeMs <= nowElapsedMs
        ) {
            return start(extraMinutes, nowElapsedMs, fadeOutEnabled = current.fadeOutEnabled)
        }
        val currentRemaining = (current.endElapsedRealtimeMs - nowElapsedMs).coerceAtLeast(0L)
        val newRemaining = currentRemaining + addedMs
        val newTotal = maxOf(current.totalDurationMs + addedMs, newRemaining)
        return current.copy(
            isActive = true,
            mode = SleepTimerMode.DURATION,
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
        if (current.mode == SleepTimerMode.END_OF_TRACK) return current to false
        val remaining = (current.endElapsedRealtimeMs - nowElapsedMs).coerceAtLeast(0L)
        return if (remaining <= 0L) {
            SleepTimerState(fadeOutEnabled = current.fadeOutEnabled) to true
        } else {
            current.copy(remainingMs = remaining) to false
        }
    }

    fun completeEndOfTrack(current: SleepTimerState): Pair<SleepTimerState, Boolean> {
        if (!current.isActive || current.mode != SleepTimerMode.END_OF_TRACK) {
            return current to false
        }
        return SleepTimerState(fadeOutEnabled = current.fadeOutEnabled) to true
    }

    fun fadeVolumeMultiplier(
        state: SleepTimerState,
        fadeWindowMs: Long = DEFAULT_FADE_WINDOW_MS
    ): Float {
        if (!state.isActive || !state.fadeOutEnabled || state.mode != SleepTimerMode.DURATION) {
            return 1f
        }
        if (fadeWindowMs <= 0L || state.remainingMs >= fadeWindowMs) {
            return 1f
        }
        return (state.remainingMs.toFloat() / fadeWindowMs.toFloat()).coerceIn(0.05f, 1f)
    }

    fun updateFadeOut(current: SleepTimerState, enabled: Boolean): SleepTimerState =
        current.copy(fadeOutEnabled = enabled)

    fun cancel(fadeOutEnabled: Boolean = true): SleepTimerState =
        SleepTimerState(fadeOutEnabled = fadeOutEnabled)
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

fun formatSleepBadgeLabel(
    state: SleepTimerState,
    trackPositionMs: Long = 0L,
    trackDurationMs: Long = 0L
): String {
    if (!state.isActive) return "Sleep"
    return if (state.isEndOfTrack) {
        if (trackDurationMs > 0L) {
            val remainingTrackMs = (trackDurationMs - trackPositionMs).coerceAtLeast(0L)
            "End • ${formatSleepCountdown(remainingTrackMs)}"
        } else {
            "End of track"
        }
    } else {
        formatSleepCountdown(state.remainingMs)
    }
}
