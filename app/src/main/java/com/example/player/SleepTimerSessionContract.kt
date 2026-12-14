package com.example.player

import android.os.Bundle
import com.example.model.SleepTimerState

/**
 * Shared Media3 MediaSession custom command contract for the Sleep Timer between
 * [PlaybackService] and [PlayerManager].
 */
object SleepTimerSessionContract {
    const val CMD_SET_SLEEP_TIMER = "com.example.player.SET_SLEEP_TIMER"
    const val CMD_EXTEND_SLEEP_TIMER = "com.example.player.EXTEND_SLEEP_TIMER"
    const val CMD_CANCEL_SLEEP_TIMER = "com.example.player.CANCEL_SLEEP_TIMER"
    const val CMD_GET_SLEEP_TIMER = "com.example.player.GET_SLEEP_TIMER"

    const val ARG_MINUTES = "sleep_arg_minutes"

    private const val KEY_ACTIVE = "sleep_active"
    private const val KEY_TOTAL_MS = "sleep_total_ms"
    private const val KEY_REMAINING_MS = "sleep_remaining_ms"
    private const val KEY_END_ELAPSED_MS = "sleep_end_elapsed_ms"
    private const val KEY_SELECTED_MINUTES = "sleep_selected_minutes"
    private const val KEY_FINISHED_SEQ = "sleep_finished_seq"

    fun writeToBundle(
        target: Bundle,
        state: SleepTimerState,
        finishedSeq: Long
    ): Bundle = target.apply {
        putBoolean(KEY_ACTIVE, state.isActive)
        putLong(KEY_TOTAL_MS, state.totalDurationMs)
        putLong(KEY_REMAINING_MS, state.remainingMs)
        putLong(KEY_END_ELAPSED_MS, state.endElapsedRealtimeMs)
        putInt(KEY_SELECTED_MINUTES, state.selectedMinutes ?: -1)
        putLong(KEY_FINISHED_SEQ, finishedSeq)
    }

    fun readFromBundle(bundle: Bundle?): Pair<SleepTimerState, Long>? {
        if (bundle == null || !bundle.containsKey(KEY_ACTIVE)) return null
        val selected = bundle.getInt(KEY_SELECTED_MINUTES, -1).takeIf { it > 0 }
        val state = SleepTimerState(
            isActive = bundle.getBoolean(KEY_ACTIVE, false),
            totalDurationMs = bundle.getLong(KEY_TOTAL_MS, 0L).coerceAtLeast(0L),
            remainingMs = bundle.getLong(KEY_REMAINING_MS, 0L).coerceAtLeast(0L),
            endElapsedRealtimeMs = bundle.getLong(KEY_END_ELAPSED_MS, 0L).coerceAtLeast(0L),
            selectedMinutes = selected
        )
        val finishedSeq = bundle.getLong(KEY_FINISHED_SEQ, 0L)
        return state to finishedSeq
    }
}
