package com.example.player

import android.os.Bundle
import com.example.model.SleepTimerMode
import com.example.model.SleepTimerState

/**
 * Shared Media3 MediaSession custom command contract for the Sleep Timer between
 * [PlaybackService] and [PlayerManager].
 */
object SleepTimerSessionContract {
    const val CMD_SET_SLEEP_TIMER = "com.example.player.SET_SLEEP_TIMER"
    const val CMD_SET_END_OF_TRACK_SLEEP_TIMER = "com.example.player.SET_END_OF_TRACK_SLEEP_TIMER"
    const val CMD_EXTEND_SLEEP_TIMER = "com.example.player.EXTEND_SLEEP_TIMER"
    const val CMD_CANCEL_SLEEP_TIMER = "com.example.player.CANCEL_SLEEP_TIMER"
    const val CMD_SET_SLEEP_FADE_OUT = "com.example.player.SET_SLEEP_FADE_OUT"
    const val CMD_GET_SLEEP_TIMER = "com.example.player.GET_SLEEP_TIMER"

    const val ARG_MINUTES = "sleep_arg_minutes"
    const val ARG_TRACK_KEY = "sleep_arg_track_key"
    const val ARG_TRACK_TITLE = "sleep_arg_track_title"
    const val ARG_FADE_OUT = "sleep_arg_fade_out"

    private const val KEY_ACTIVE = "sleep_active"
    private const val KEY_MODE = "sleep_mode"
    private const val KEY_TOTAL_MS = "sleep_total_ms"
    private const val KEY_REMAINING_MS = "sleep_remaining_ms"
    private const val KEY_END_ELAPSED_MS = "sleep_end_elapsed_ms"
    private const val KEY_SELECTED_MINUTES = "sleep_selected_minutes"
    private const val KEY_TARGET_TRACK_KEY = "sleep_target_track_key"
    private const val KEY_TARGET_TRACK_TITLE = "sleep_target_track_title"
    private const val KEY_FADE_OUT = "sleep_fade_out"
    private const val KEY_FINISHED_SEQ = "sleep_finished_seq"
    private const val KEY_FINISHED_MODE = "sleep_finished_mode"

    fun writeToBundle(
        target: Bundle,
        state: SleepTimerState,
        finishedSeq: Long,
        finishedMode: SleepTimerMode = SleepTimerMode.DURATION
    ): Bundle = target.apply {
        putBoolean(KEY_ACTIVE, state.isActive)
        putString(KEY_MODE, state.mode.name)
        putLong(KEY_TOTAL_MS, state.totalDurationMs)
        putLong(KEY_REMAINING_MS, state.remainingMs)
        putLong(KEY_END_ELAPSED_MS, state.endElapsedRealtimeMs)
        putInt(KEY_SELECTED_MINUTES, state.selectedMinutes ?: -1)
        putString(KEY_TARGET_TRACK_KEY, state.targetTrackKey.orEmpty())
        putString(KEY_TARGET_TRACK_TITLE, state.targetTrackTitle.orEmpty())
        putBoolean(KEY_FADE_OUT, state.fadeOutEnabled)
        putLong(KEY_FINISHED_SEQ, finishedSeq)
        putString(KEY_FINISHED_MODE, finishedMode.name)
    }

    fun readFromBundle(bundle: Bundle?): Triple<SleepTimerState, Long, SleepTimerMode>? {
        if (bundle == null || !bundle.containsKey(KEY_ACTIVE)) return null
        val isActive = bundle.getBoolean(KEY_ACTIVE, false)
        val rawMode = bundle.getString(KEY_MODE)
        val mode = rawMode
            ?.let { runCatching { SleepTimerMode.valueOf(it) }.getOrNull() }
            ?: if (isActive) SleepTimerMode.DURATION else SleepTimerMode.OFF
        val selected = bundle.getInt(KEY_SELECTED_MINUTES, -1).takeIf { it > 0 }
        val state = SleepTimerState(
            isActive = isActive,
            totalDurationMs = bundle.getLong(KEY_TOTAL_MS, 0L).coerceAtLeast(0L),
            remainingMs = bundle.getLong(KEY_REMAINING_MS, 0L).coerceAtLeast(0L),
            endElapsedRealtimeMs = bundle.getLong(KEY_END_ELAPSED_MS, 0L).coerceAtLeast(0L),
            selectedMinutes = selected,
            mode = mode,
            targetTrackKey = bundle.getString(KEY_TARGET_TRACK_KEY)?.takeIf { it.isNotBlank() },
            targetTrackTitle = bundle.getString(KEY_TARGET_TRACK_TITLE)?.takeIf { it.isNotBlank() },
            fadeOutEnabled = bundle.getBoolean(KEY_FADE_OUT, true)
        )
        val finishedSeq = bundle.getLong(KEY_FINISHED_SEQ, 0L)
        val finishedMode = bundle.getString(KEY_FINISHED_MODE)
            ?.let { runCatching { SleepTimerMode.valueOf(it) }.getOrNull() }
            ?: SleepTimerMode.DURATION
        return Triple(state, finishedSeq, finishedMode)
    }
}
