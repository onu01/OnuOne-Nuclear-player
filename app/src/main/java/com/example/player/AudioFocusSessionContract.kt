package com.example.player

import android.os.Bundle
import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusPolicyEngine
import com.example.model.AudioFocusSettings
import com.example.model.PhoneCallFocusBehavior
import com.example.model.TransientFocusBehavior

object AudioFocusSessionContract {
    const val CMD_APPLY_AUDIO_FOCUS = "com.example.nuclear.APPLY_AUDIO_FOCUS"
    const val CMD_PREVIEW_DUCK_VOLUME = "com.example.nuclear.PREVIEW_DUCK_VOLUME"

    private const val KEY_RESPECT = "af_respect"
    private const val KEY_CALL_BEHAVIOR = "af_call_behavior"
    private const val KEY_DUCK_PERCENT = "af_duck_percent"
    private const val KEY_TRANSIENT_BEHAVIOR = "af_transient_behavior"
    private const val KEY_BECOMING_NOISY = "af_becoming_noisy"
    private const val KEY_AUTO_RESUME = "af_auto_resume"
    private const val KEY_PERMANENT_PAUSE = "af_permanent_pause"
    private const val KEY_ACTIVE_STATE = "af_active_state"

    fun AudioFocusSettings.toBundle(): Bundle = Bundle().apply {
        putBoolean(KEY_RESPECT, respectAudioFocus)
        putString(KEY_CALL_BEHAVIOR, phoneCallBehavior.id)
        putInt(KEY_DUCK_PERCENT, AudioFocusPolicyEngine.normalizeDuckPercent(duckVolumePercent))
        putString(KEY_TRANSIENT_BEHAVIOR, transientBehavior.id)
        putBoolean(KEY_BECOMING_NOISY, pauseOnBecomingNoisy)
        putBoolean(KEY_AUTO_RESUME, autoResumeAfterFocusGain)
        putBoolean(KEY_PERMANENT_PAUSE, pauseOnPermanentLoss)
    }

    fun settingsFromBundle(bundle: Bundle?): AudioFocusSettings? {
        if (bundle == null || !bundle.containsKey(KEY_RESPECT)) return null
        return AudioFocusSettings(
            respectAudioFocus = bundle.getBoolean(KEY_RESPECT, true),
            phoneCallBehavior = PhoneCallFocusBehavior.fromId(bundle.getString(KEY_CALL_BEHAVIOR)),
            duckVolumePercent = AudioFocusPolicyEngine.normalizeDuckPercent(bundle.getInt(KEY_DUCK_PERCENT, 20)),
            transientBehavior = TransientFocusBehavior.fromId(bundle.getString(KEY_TRANSIENT_BEHAVIOR)),
            pauseOnBecomingNoisy = bundle.getBoolean(KEY_BECOMING_NOISY, true),
            autoResumeAfterFocusGain = bundle.getBoolean(KEY_AUTO_RESUME, true),
            pauseOnPermanentLoss = bundle.getBoolean(KEY_PERMANENT_PAUSE, true)
        )
    }

    fun writeActiveStateToBundle(bundle: Bundle, state: AudioFocusActiveState) {
        bundle.putString(KEY_ACTIVE_STATE, state.id)
    }

    fun activeStateFromBundle(bundle: Bundle?): AudioFocusActiveState? {
        val raw = bundle?.getString(KEY_ACTIVE_STATE) ?: return null
        return AudioFocusActiveState.fromId(raw)
    }
}
