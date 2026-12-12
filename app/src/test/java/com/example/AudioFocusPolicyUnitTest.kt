package com.example

import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusPolicyEngine
import com.example.model.AudioFocusSettings
import com.example.model.PhoneCallFocusBehavior
import com.example.model.TransientFocusBehavior
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioFocusPolicyUnitTest {

    @Test
    fun `call audio mode detection recognizes ringtone in call and communication modes`() {
        assertFalse(AudioFocusPolicyEngine.isCallAudioMode(AudioFocusPolicyEngine.MODE_NORMAL))
        assertTrue(AudioFocusPolicyEngine.isCallAudioMode(AudioFocusPolicyEngine.MODE_RINGTONE))
        assertTrue(AudioFocusPolicyEngine.isCallAudioMode(AudioFocusPolicyEngine.MODE_IN_CALL))
        assertTrue(AudioFocusPolicyEngine.isCallAudioMode(AudioFocusPolicyEngine.MODE_IN_COMMUNICATION))
    }

    @Test
    fun `duck volume percent clamps between min and max bounds`() {
        assertEquals(AudioFocusPolicyEngine.MIN_DUCK_PERCENT, AudioFocusPolicyEngine.normalizeDuckPercent(0))
        assertEquals(AudioFocusPolicyEngine.MAX_DUCK_PERCENT, AudioFocusPolicyEngine.normalizeDuckPercent(95))
        assertEquals(25, AudioFocusPolicyEngine.normalizeDuckPercent(25))
        assertEquals(0.25f, AudioFocusPolicyEngine.duckVolumeFloat(AudioFocusSettings(duckVolumePercent = 25)), 0.0001f)
    }

    @Test
    fun `duck volume during phone call lowers volume without pausing`() {
        val settings = AudioFocusSettings(
            respectAudioFocus = true,
            phoneCallBehavior = PhoneCallFocusBehavior.DUCK_VOLUME,
            duckVolumePercent = 18
        )

        val transientDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS_TRANSIENT,
            isCallMode = true,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = settings
        )
        assertFalse(transientDecision.shouldPause)
        assertFalse(transientDecision.shouldResume)
        assertEquals(0.18f, transientDecision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.DUCKED_CALL, transientDecision.activeState)
        assertFalse(transientDecision.nextPausedByFocus)

        // Even FOCUS_LOSS while actively in call mode ducks instead of pausing when configured to DUCK_VOLUME
        val callLossDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS,
            isCallMode = true,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = settings
        )
        assertFalse(callLossDecision.shouldPause)
        assertEquals(0.18f, callLossDecision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.DUCKED_CALL, callLossDecision.activeState)

        // Focus regain restores full volume
        val regainDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_GAIN,
            isCallMode = false,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = settings
        )
        assertEquals(1.0f, regainDecision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.GAINED, regainDecision.activeState)
    }

    @Test
    fun `pause and resume call behavior pauses on call and auto-resumes on gain`() {
        val settings = AudioFocusSettings(
            respectAudioFocus = true,
            phoneCallBehavior = PhoneCallFocusBehavior.PAUSE_AND_RESUME,
            autoResumeAfterFocusGain = true
        )

        val pauseDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS_TRANSIENT,
            isCallMode = true,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = settings
        )
        assertTrue(pauseDecision.shouldPause)
        assertEquals(AudioFocusActiveState.PAUSED_CALL, pauseDecision.activeState)
        assertTrue(pauseDecision.nextPausedByFocus)

        val resumeDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_GAIN,
            isCallMode = false,
            isCurrentlyPlaying = false,
            pausedByFocus = true,
            settings = settings
        )
        assertTrue(resumeDecision.shouldResume)
        assertEquals(1.0f, resumeDecision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.GAINED, resumeDecision.activeState)
        assertFalse(resumeDecision.nextPausedByFocus)
    }

    @Test
    fun `pause only call behavior does not auto-resume when focus returns`() {
        val settings = AudioFocusSettings(
            respectAudioFocus = true,
            phoneCallBehavior = PhoneCallFocusBehavior.PAUSE_ONLY,
            autoResumeAfterFocusGain = true
        )

        val pauseDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS_TRANSIENT,
            isCallMode = true,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = settings
        )
        assertTrue(pauseDecision.shouldPause)
        assertEquals(AudioFocusActiveState.PAUSED_CALL, pauseDecision.activeState)
        assertFalse(pauseDecision.nextPausedByFocus)

        val gainDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_GAIN,
            isCallMode = false,
            isCurrentlyPlaying = false,
            pausedByFocus = pauseDecision.nextPausedByFocus,
            settings = settings
        )
        assertFalse(gainDecision.shouldResume)
    }

    @Test
    fun `transient non-call behaviors handle duck pause and keep playing`() {
        val duckSettings = AudioFocusSettings(
            transientBehavior = TransientFocusBehavior.DUCK_VOLUME,
            duckVolumePercent = 30
        )
        val duckDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS_TRANSIENT_CAN_DUCK,
            isCallMode = false,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = duckSettings
        )
        assertFalse(duckDecision.shouldPause)
        assertEquals(0.30f, duckDecision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.DUCKED_TRANSIENT, duckDecision.activeState)

        val keepSettings = duckSettings.copy(transientBehavior = TransientFocusBehavior.KEEP_PLAYING)
        val keepDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS_TRANSIENT_CAN_DUCK,
            isCallMode = false,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = keepSettings
        )
        assertFalse(keepDecision.shouldPause)
        assertEquals(1.0f, keepDecision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.GAINED, keepDecision.activeState)

        val pauseSettings = duckSettings.copy(transientBehavior = TransientFocusBehavior.PAUSE_AND_RESUME)
        val pauseDecision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS_TRANSIENT,
            isCallMode = false,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = pauseSettings
        )
        assertTrue(pauseDecision.shouldPause)
        assertTrue(pauseDecision.nextPausedByFocus)
        assertEquals(AudioFocusActiveState.PAUSED_TRANSIENT, pauseDecision.activeState)
    }

    @Test
    fun `bypassing respectAudioFocus keeps full volume and ignores interruptions`() {
        val disabled = AudioFocusSettings(respectAudioFocus = false, duckVolumePercent = 15)
        val decision = AudioFocusPolicyEngine.evaluateFocusChange(
            focusChange = AudioFocusPolicyEngine.FOCUS_LOSS,
            isCallMode = true,
            isCurrentlyPlaying = true,
            pausedByFocus = false,
            settings = disabled
        )
        assertFalse(decision.shouldPause)
        assertFalse(decision.shouldResume)
        assertEquals(1.0f, decision.targetVolume, 0.0001f)
        assertEquals(AudioFocusActiveState.IDLE, decision.activeState)
    }

    @Test
    fun `call mode transitions enter ducking and restore volume when call ends`() {
        val settings = AudioFocusSettings(
            respectAudioFocus = true,
            phoneCallBehavior = PhoneCallFocusBehavior.DUCK_VOLUME,
            duckVolumePercent = 22
        )

        val enterCall = AudioFocusPolicyEngine.evaluateCallModeTransition(
            isCallMode = true,
            isCurrentlyPlaying = true,
            currentActiveState = AudioFocusActiveState.GAINED,
            pausedByFocus = false,
            settings = settings
        )
        assertEquals(AudioFocusActiveState.DUCKED_CALL, enterCall?.activeState)
        assertEquals(0.22f, enterCall?.targetVolume ?: 0f, 0.0001f)

        val exitCall = AudioFocusPolicyEngine.evaluateCallModeTransition(
            isCallMode = false,
            isCurrentlyPlaying = true,
            currentActiveState = AudioFocusActiveState.DUCKED_CALL,
            pausedByFocus = false,
            settings = settings
        )
        assertEquals(AudioFocusActiveState.GAINED, exitCall?.activeState)
        assertEquals(1.0f, exitCall?.targetVolume ?: 0f, 0.0001f)

        assertNull(
            AudioFocusPolicyEngine.evaluateCallModeTransition(
                isCallMode = false,
                isCurrentlyPlaying = true,
                currentActiveState = AudioFocusActiveState.GAINED,
                pausedByFocus = false,
                settings = settings
            )
        )
    }

    @Test
    fun `noisy output safeguard respects playback and setting`() {
        assertTrue(
            AudioFocusPolicyEngine.shouldPauseOnBecomingNoisy(
                isPlaying = true,
                settings = AudioFocusSettings(pauseOnBecomingNoisy = true)
            )
        )
        assertFalse(
            AudioFocusPolicyEngine.shouldPauseOnBecomingNoisy(
                isPlaying = true,
                settings = AudioFocusSettings(pauseOnBecomingNoisy = false)
            )
        )
        assertFalse(
            AudioFocusPolicyEngine.shouldPauseOnBecomingNoisy(
                isPlaying = false,
                settings = AudioFocusSettings(pauseOnBecomingNoisy = true)
            )
        )
    }
}
