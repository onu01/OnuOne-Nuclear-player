package com.example.model

/**
 * Determines how music playback behaves when an incoming or active phone/VoIP call occurs.
 */
enum class PhoneCallFocusBehavior(
    val id: String,
    val label: String,
    val subtitle: String
) {
    DUCK_VOLUME(
        id = "DUCK_VOLUME",
        label = "Duck Volume",
        subtitle = "Lower music volume during calls instead of pausing"
    ),
    PAUSE_AND_RESUME(
        id = "PAUSE_AND_RESUME",
        label = "Pause & Resume",
        subtitle = "Pause during calls and auto-resume when the call ends"
    ),
    PAUSE_ONLY(
        id = "PAUSE_ONLY",
        label = "Pause Only",
        subtitle = "Pause for calls and wait for manual play afterward"
    );

    companion object {
        fun fromId(raw: String?): PhoneCallFocusBehavior =
            entries.firstOrNull { it.id == raw || it.name == raw } ?: DUCK_VOLUME
    }
}

/**
 * Determines how playback behaves on non-call transient interruptions
 * (e.g., navigation prompts, voice assistant, short notifications).
 */
enum class TransientFocusBehavior(
    val id: String,
    val label: String,
    val subtitle: String
) {
    DUCK_VOLUME(
        id = "DUCK_VOLUME",
        label = "Duck Volume",
        subtitle = "Briefly lower music volume for alerts and navigation"
    ),
    PAUSE_AND_RESUME(
        id = "PAUSE_AND_RESUME",
        label = "Pause & Resume",
        subtitle = "Pause temporarily and resume when interruption ends"
    ),
    KEEP_PLAYING(
        id = "KEEP_PLAYING",
        label = "Keep Playing",
        subtitle = "Continue at full volume on duckable alerts"
    );

    companion object {
        fun fromId(raw: String?): TransientFocusBehavior =
            entries.firstOrNull { it.id == raw || it.name == raw } ?: DUCK_VOLUME
    }
}

enum class AudioFocusActiveState(
    val id: String,
    val label: String
) {
    IDLE("IDLE", "Standby"),
    GAINED("GAINED", "Focus Active"),
    DUCKED_CALL("DUCKED_CALL", "Ducked for Call"),
    DUCKED_TRANSIENT("DUCKED_TRANSIENT", "Volume Ducked"),
    PAUSED_CALL("PAUSED_CALL", "Paused for Call"),
    PAUSED_TRANSIENT("PAUSED_TRANSIENT", "Paused (Interruption)"),
    PAUSED_LOST("PAUSED_LOST", "Focus Lost"),
    PREVIEW_DUCK("PREVIEW_DUCK", "Previewing Duck");

    val isDucked: Boolean
        get() = this == DUCKED_CALL || this == DUCKED_TRANSIENT || this == PREVIEW_DUCK

    companion object {
        fun fromId(raw: String?): AudioFocusActiveState =
            entries.firstOrNull { it.id == raw || it.name == raw } ?: IDLE
    }
}

data class AudioFocusSettings(
    val respectAudioFocus: Boolean = true,
    val phoneCallBehavior: PhoneCallFocusBehavior = PhoneCallFocusBehavior.DUCK_VOLUME,
    val duckVolumePercent: Int = 20,
    val transientBehavior: TransientFocusBehavior = TransientFocusBehavior.DUCK_VOLUME,
    val pauseOnBecomingNoisy: Boolean = true,
    val autoResumeAfterFocusGain: Boolean = true,
    val pauseOnPermanentLoss: Boolean = true
)

data class AudioFocusDecision(
    val shouldPause: Boolean = false,
    val shouldResume: Boolean = false,
    val targetVolume: Float = 1f,
    val activeState: AudioFocusActiveState = AudioFocusActiveState.IDLE,
    val nextPausedByFocus: Boolean = false
)

/**
 * Pure-Kotlin state decision engine for Android audio focus transitions, phone/VoIP call modes,
 * ducking levels, and noisy output disconnects.
 */
object AudioFocusPolicyEngine {

    // Mirrors android.media.AudioManager constants without Android framework dependency
    const val FOCUS_GAIN = 1
    const val FOCUS_LOSS = -1
    const val FOCUS_LOSS_TRANSIENT = -2
    const val FOCUS_LOSS_TRANSIENT_CAN_DUCK = -3

    const val MODE_NORMAL = 0
    const val MODE_RINGTONE = 1
    const val MODE_IN_CALL = 2
    const val MODE_IN_COMMUNICATION = 3

    const val MIN_DUCK_PERCENT = 5
    const val MAX_DUCK_PERCENT = 60

    fun normalizeDuckPercent(percent: Int): Int = percent.coerceIn(MIN_DUCK_PERCENT, MAX_DUCK_PERCENT)

    fun duckVolumeFloat(settings: AudioFocusSettings): Float =
        normalizeDuckPercent(settings.duckVolumePercent) / 100f

    fun isCallAudioMode(audioMode: Int): Boolean =
        audioMode == MODE_RINGTONE ||
            audioMode == MODE_IN_CALL ||
            audioMode == MODE_IN_COMMUNICATION

    fun evaluateFocusChange(
        focusChange: Int,
        isCallMode: Boolean,
        isCurrentlyPlaying: Boolean,
        pausedByFocus: Boolean,
        settings: AudioFocusSettings
    ): AudioFocusDecision {
        if (!settings.respectAudioFocus) {
            return AudioFocusDecision(
                shouldPause = false,
                shouldResume = false,
                targetVolume = 1f,
                activeState = AudioFocusActiveState.IDLE,
                nextPausedByFocus = false
            )
        }

        val duckFloat = duckVolumeFloat(settings)

        return when (focusChange) {
            FOCUS_GAIN -> {
                AudioFocusDecision(
                    shouldPause = false,
                    shouldResume = pausedByFocus && settings.autoResumeAfterFocusGain,
                    targetVolume = 1f,
                    activeState = AudioFocusActiveState.GAINED,
                    nextPausedByFocus = false
                )
            }

            FOCUS_LOSS_TRANSIENT,
            FOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (isCallMode) {
                    applyCallPolicy(
                        isCurrentlyPlaying = isCurrentlyPlaying,
                        pausedByFocus = pausedByFocus,
                        duckFloat = duckFloat,
                        behavior = settings.phoneCallBehavior
                    )
                } else {
                    when (settings.transientBehavior) {
                        TransientFocusBehavior.DUCK_VOLUME -> AudioFocusDecision(
                            shouldPause = false,
                            shouldResume = false,
                            targetVolume = duckFloat,
                            activeState = AudioFocusActiveState.DUCKED_TRANSIENT,
                            nextPausedByFocus = false
                        )
                        TransientFocusBehavior.PAUSE_AND_RESUME -> AudioFocusDecision(
                            shouldPause = isCurrentlyPlaying,
                            shouldResume = false,
                            targetVolume = 1f,
                            activeState = AudioFocusActiveState.PAUSED_TRANSIENT,
                            nextPausedByFocus = isCurrentlyPlaying || pausedByFocus
                        )
                        TransientFocusBehavior.KEEP_PLAYING -> AudioFocusDecision(
                            shouldPause = false,
                            shouldResume = false,
                            targetVolume = 1f,
                            activeState = AudioFocusActiveState.GAINED,
                            nextPausedByFocus = pausedByFocus
                        )
                    }
                }
            }

            FOCUS_LOSS -> {
                if (isCallMode) {
                    applyCallPolicy(
                        isCurrentlyPlaying = isCurrentlyPlaying,
                        pausedByFocus = pausedByFocus,
                        duckFloat = duckFloat,
                        behavior = settings.phoneCallBehavior
                    )
                } else if (settings.pauseOnPermanentLoss) {
                    AudioFocusDecision(
                        shouldPause = isCurrentlyPlaying,
                        shouldResume = false,
                        targetVolume = 1f,
                        activeState = AudioFocusActiveState.PAUSED_LOST,
                        nextPausedByFocus = false
                    )
                } else {
                    AudioFocusDecision(
                        shouldPause = false,
                        shouldResume = false,
                        targetVolume = 1f,
                        activeState = AudioFocusActiveState.IDLE,
                        nextPausedByFocus = false
                    )
                }
            }

            else -> AudioFocusDecision(
                shouldPause = false,
                shouldResume = false,
                targetVolume = 1f,
                activeState = AudioFocusActiveState.GAINED,
                nextPausedByFocus = pausedByFocus
            )
        }
    }

    fun evaluateCallModeTransition(
        isCallMode: Boolean,
        isCurrentlyPlaying: Boolean,
        currentActiveState: AudioFocusActiveState,
        pausedByFocus: Boolean,
        settings: AudioFocusSettings
    ): AudioFocusDecision? {
        if (!settings.respectAudioFocus) return null

        if (isCallMode) {
            if (!isCurrentlyPlaying && !pausedByFocus && currentActiveState != AudioFocusActiveState.DUCKED_CALL) {
                return null
            }
            return applyCallPolicy(
                isCurrentlyPlaying = isCurrentlyPlaying,
                pausedByFocus = pausedByFocus,
                duckFloat = duckVolumeFloat(settings),
                behavior = settings.phoneCallBehavior
            )
        } else {
            if (currentActiveState == AudioFocusActiveState.DUCKED_CALL ||
                currentActiveState == AudioFocusActiveState.PAUSED_CALL
            ) {
                return AudioFocusDecision(
                    shouldPause = false,
                    shouldResume = pausedByFocus &&
                        settings.autoResumeAfterFocusGain &&
                        settings.phoneCallBehavior == PhoneCallFocusBehavior.PAUSE_AND_RESUME,
                    targetVolume = 1f,
                    activeState = AudioFocusActiveState.GAINED,
                    nextPausedByFocus = false
                )
            }
            return null
        }
    }

    fun shouldPauseOnBecomingNoisy(
        isPlaying: Boolean,
        settings: AudioFocusSettings
    ): Boolean = isPlaying && settings.pauseOnBecomingNoisy

    private fun applyCallPolicy(
        isCurrentlyPlaying: Boolean,
        pausedByFocus: Boolean,
        duckFloat: Float,
        behavior: PhoneCallFocusBehavior
    ): AudioFocusDecision {
        return when (behavior) {
            PhoneCallFocusBehavior.DUCK_VOLUME -> AudioFocusDecision(
                shouldPause = false,
                shouldResume = false,
                targetVolume = duckFloat,
                activeState = AudioFocusActiveState.DUCKED_CALL,
                nextPausedByFocus = false
            )
            PhoneCallFocusBehavior.PAUSE_AND_RESUME -> AudioFocusDecision(
                shouldPause = isCurrentlyPlaying,
                shouldResume = false,
                targetVolume = 1f,
                activeState = AudioFocusActiveState.PAUSED_CALL,
                nextPausedByFocus = isCurrentlyPlaying || pausedByFocus
            )
            PhoneCallFocusBehavior.PAUSE_ONLY -> AudioFocusDecision(
                shouldPause = isCurrentlyPlaying,
                shouldResume = false,
                targetVolume = 1f,
                activeState = AudioFocusActiveState.PAUSED_CALL,
                nextPausedByFocus = false
            )
        }
    }
}
