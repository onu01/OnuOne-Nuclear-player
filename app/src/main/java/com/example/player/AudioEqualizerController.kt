package com.example.player

import android.media.audiofx.Equalizer
import android.os.Bundle
import android.util.Log
import androidx.media3.common.C
import com.example.model.DEFAULT_EQ_BAND_FREQS_HZ
import com.example.model.EqualizerConfig
import com.example.model.EqualizerHardwareInfo
import com.example.model.EqualizerPreset
import com.example.model.interpolateGains
import kotlin.math.roundToInt

/**
 * Shared Media3 MediaSession custom command contract between [PlaybackService] and [PlayerManager].
 */
object EqualizerSessionContract {
    const val CMD_APPLY_EQUALIZER = "com.example.player.APPLY_EQUALIZER"
    const val CMD_GET_EQUALIZER_INFO = "com.example.player.GET_EQUALIZER_INFO"

    private const val KEY_ENABLED = "eq_enabled"
    private const val KEY_PRESET_ID = "eq_preset_id"
    private const val KEY_BAND_GAINS = "eq_band_gains"

    private const val KEY_HW_FREQS = "eq_hw_freqs"
    private const val KEY_HW_MIN_DB = "eq_hw_min_db"
    private const val KEY_HW_MAX_DB = "eq_hw_max_db"
    private const val KEY_HW_SESSION_ID = "eq_hw_session_id"
    private const val KEY_HW_ATTACHED = "eq_hw_attached"

    fun EqualizerConfig.toBundle(): Bundle = Bundle().apply {
        putBoolean(KEY_ENABLED, enabled)
        putString(KEY_PRESET_ID, presetId)
        putFloatArray(KEY_BAND_GAINS, bandGainsDb.toFloatArray())
    }

    fun configFromBundle(bundle: Bundle?): EqualizerConfig? {
        if (bundle == null || !bundle.containsKey(KEY_ENABLED)) return null
        val enabled = bundle.getBoolean(KEY_ENABLED, false)
        val presetId = bundle.getString(KEY_PRESET_ID) ?: EqualizerPreset.FLAT.id
        val gains = bundle.getFloatArray(KEY_BAND_GAINS)?.toList() ?: EqualizerPreset.FLAT.gains5BandDb
        return EqualizerConfig(
            enabled = enabled,
            presetId = presetId,
            bandGainsDb = gains
        )
    }

    fun EqualizerHardwareInfo.toBundle(): Bundle = Bundle().apply {
        putIntArray(KEY_HW_FREQS, bandCenterFreqsHz.toIntArray())
        putFloat(KEY_HW_MIN_DB, minDb)
        putFloat(KEY_HW_MAX_DB, maxDb)
        putInt(KEY_HW_SESSION_ID, audioSessionId)
        putBoolean(KEY_HW_ATTACHED, isEffectAttached)
    }

    fun hardwareInfoFromBundle(bundle: Bundle?): EqualizerHardwareInfo? {
        if (bundle == null || !bundle.containsKey(KEY_HW_FREQS)) return null
        val freqs = bundle.getIntArray(KEY_HW_FREQS)?.toList()?.takeIf { it.isNotEmpty() }
            ?: DEFAULT_EQ_BAND_FREQS_HZ
        return EqualizerHardwareInfo(
            bandCenterFreqsHz = freqs,
            minDb = bundle.getFloat(KEY_HW_MIN_DB, -15f),
            maxDb = bundle.getFloat(KEY_HW_MAX_DB, 15f),
            audioSessionId = bundle.getInt(KEY_HW_SESSION_ID, 0),
            isEffectAttached = bundle.getBoolean(KEY_HW_ATTACHED, false)
        )
    }
}

/**
 * Manages the Android [Equalizer] DSP effect bound to Media3 ExoPlayer's audio session ID.
 * Safely degrades on devices or test environments where AudioEffect hardware creation is unavailable.
 */
class AudioEqualizerController {

    private var equalizer: Equalizer? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET
    private var cachedInfo: EqualizerHardwareInfo = EqualizerHardwareInfo()

    private var desiredConfig: EqualizerConfig = EqualizerConfig()

    fun attachToAudioSession(audioSessionId: Int): EqualizerHardwareInfo {
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId <= 0) {
            releaseEffectOnly()
            attachedSessionId = C.AUDIO_SESSION_ID_UNSET
            cachedInfo = cachedInfo.copy(audioSessionId = 0, isEffectAttached = false)
            return cachedInfo
        }
        if (attachedSessionId == audioSessionId && equalizer != null) {
            applyToActiveEffect()
            return cachedInfo
        }

        releaseEffectOnly()
        attachedSessionId = audioSessionId

        return try {
            val eq = Equalizer(0, audioSessionId)
            equalizer = eq

            val numBands = eq.numberOfBands.toInt().coerceAtLeast(1)
            val range = eq.bandLevelRange
            val minMb = range.getOrElse(0) { -1500 }
            val maxMb = range.getOrElse(1) { 1500 }
            val freqsHz = List(numBands) { bandIdx ->
                (eq.getCenterFreq(bandIdx.toShort()) / 1000).coerceAtLeast(20)
            }

            cachedInfo = EqualizerHardwareInfo(
                bandCenterFreqsHz = freqsHz.ifEmpty { DEFAULT_EQ_BAND_FREQS_HZ },
                minDb = (minMb / 100f).coerceAtMost(0f),
                maxDb = (maxMb / 100f).coerceAtLeast(1f),
                audioSessionId = audioSessionId,
                isEffectAttached = true
            )

            applyToActiveEffect()
            cachedInfo
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to attach Equalizer to session $audioSessionId: ${t.message}")
            releaseEffectOnly()
            attachedSessionId = audioSessionId
            cachedInfo = cachedInfo.copy(
                audioSessionId = audioSessionId,
                isEffectAttached = false
            )
            cachedInfo
        }
    }

    fun applyConfig(config: EqualizerConfig): EqualizerHardwareInfo {
        desiredConfig = config
        applyToActiveEffect()
        return cachedInfo
    }

    fun getHardwareInfo(): EqualizerHardwareInfo = cachedInfo

    fun getCurrentConfig(): EqualizerConfig = desiredConfig

    private fun applyToActiveEffect() {
        val eq = equalizer ?: return
        try {
            val numBands = eq.numberOfBands.toInt().coerceAtLeast(1)
            val range = eq.bandLevelRange
            val minMb = range.getOrElse(0) { -1500 }.toInt()
            val maxMb = range.getOrElse(1) { 1500 }.toInt()
            val minDb = minMb / 100f
            val maxDb = maxMb / 100f

            val resolvedGains = if (desiredConfig.presetId != EqualizerPreset.CUSTOM.id) {
                EqualizerPreset.fromId(desiredConfig.presetId)
                    .gainsForBands(numBands, minDb, maxDb)
            } else {
                interpolateGains(desiredConfig.bandGainsDb, numBands, minDb, maxDb)
            }

            eq.enabled = desiredConfig.enabled
            for (band in 0 until numBands) {
                val targetDb = resolvedGains.getOrElse(band) { 0f }
                val targetMb = (targetDb * 100f).roundToInt().coerceIn(minMb, maxMb).toShort()
                eq.setBandLevel(band.toShort(), targetMb)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed updating Equalizer parameters: ${t.message}")
        }
    }

    private fun releaseEffectOnly() {
        try {
            equalizer?.release()
        } catch (t: Throwable) {
            Log.w(TAG, "Error releasing Equalizer: ${t.message}")
        } finally {
            equalizer = null
        }
    }

    fun release() {
        releaseEffectOnly()
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
        cachedInfo = cachedInfo.copy(audioSessionId = 0, isEffectAttached = false)
    }

    companion object {
        private const val TAG = "AudioEqualizerCtrl"
    }
}
