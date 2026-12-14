package com.example.player

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.model.ReplayGainActiveState
import com.example.model.ReplayGainCalculator
import com.example.model.ReplayGainSettings
import com.example.model.ReplayGainSourceKind
import com.example.model.ReplayGainTagMetadata
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Collections
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Real-time Media3 [BaseAudioProcessor] applying ReplayGain normalization and smooth adaptive
 * loudness leveling across both local MP3/FLAC files and online audio streams.
 *
 * Operates in the PCM pipeline prior to [AudioVisualizerSink] and [android.media.audiofx.Equalizer],
 * keeping `player.volume` completely free for phone call & notification ducking.
 */
@OptIn(UnstableApi::class)
class ReplayGainAudioProcessor(
    private val onStateUpdated: (ReplayGainActiveState) -> Unit
) : BaseAudioProcessor() {

    private val lock = Any()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var settings = ReplayGainSettings()
    private var currentTrackKey: String = ""
    private var tagMetadata = ReplayGainTagMetadata()

    // Bounded in-memory LRU cache of learned loudness offsets (in dB relative to -18 LUFS)
    private val learnedTrackGainCache: MutableMap<String, Float> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Float>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Float>?): Boolean =
                size > MAX_CACHED_TRACKS
        }
    )

    private var sampleRateHz = 44100
    private var channelCount = 2

    private var currentLinearGain = 1f
    private var targetLinearGain = 1f
    private var smoothedAdaptiveDb = 0f

    // Adaptive RMS integrator state
    private var activeSampleCount = 0L
    private var integratedSumSq = 0.0
    private var windowSampleCount = 0L
    private var windowSumSq = 0.0
    private var lastEstimatedLufs: Float? = null
    private var lastLimiterAttenuationDb = 0f
    private var lastNotifyElapsedMs = 0L

    @Volatile
    var activeState: ReplayGainActiveState = ReplayGainActiveState()
        private set

    fun updateSettings(newSettings: ReplayGainSettings) {
        synchronized(lock) {
            settings = newSettings
            recalculateTargetLocked(forceImmediateNotify = true)
        }
    }

    fun onTrackChanged(trackKey: String) {
        synchronized(lock) {
            if (currentTrackKey == trackKey && trackKey.isNotBlank()) return
            currentTrackKey = trackKey
            tagMetadata = ReplayGainTagMetadata()
            smoothedAdaptiveDb = 0f
            activeSampleCount = 0L
            integratedSumSq = 0.0
            windowSampleCount = 0L
            windowSumSq = 0.0
            lastEstimatedLufs = null
            lastLimiterAttenuationDb = 0f
            recalculateTargetLocked(forceImmediateNotify = true)
        }
    }

    fun updateTagMetadata(incoming: ReplayGainTagMetadata) {
        if (incoming.isEmpty) return
        synchronized(lock) {
            tagMetadata = ReplayGainMetadataExtractor.merge(tagMetadata, incoming)
            recalculateTargetLocked(forceImmediateNotify = true)
        }
    }

    fun clearLearnedCache() {
        learnedTrackGainCache.clear()
        synchronized(lock) {
            recalculateTargetLocked(forceImmediateNotify = true)
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        synchronized(lock) {
            sampleRateHz = inputAudioFormat.sampleRate.coerceAtLeast(8000)
            channelCount = inputAudioFormat.channelCount.coerceAtLeast(1)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        synchronized(lock) {
            windowSampleCount = 0L
            windowSumSq = 0.0
        }
    }

    override fun onReset() {
        synchronized(lock) {
            currentLinearGain = 1f
            targetLinearGain = 1f
            windowSampleCount = 0L
            windowSumSq = 0.0
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining)
        outputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        val src = inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)

        val localSettings: ReplayGainSettings
        val localTargetGain: Float
        var localGain: Float
        val channels: Int
        val sr: Int
        synchronized(lock) {
            localSettings = settings
            localTargetGain = targetLinearGain
            localGain = currentLinearGain
            channels = channelCount.coerceAtLeast(1)
            sr = sampleRateHz.coerceAtLeast(8000)
        }

        // Smooth 40ms gain ramp to prevent clicks or pops
        val rampStep = (1f / (sr * 0.04f)).coerceIn(0.0001f, 0.01f)
        val softLimit = localSettings.preventClipping && localSettings.enabled
        val bypassGain = !localSettings.enabled ||
            (abs(localTargetGain - 1f) < 0.002f && abs(localGain - 1f) < 0.002f)

        var bufSumSq = 0.0
        var bufSamples = 0L
        var maxPreLimitAbs = 0f
        var maxPostLimitAbs = 0f

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val totalShorts = remaining / 2
                for (idx in 0 until totalShorts) {
                    val sampleNorm = src.short / 32768f
                    bufSumSq += (sampleNorm * sampleNorm).toDouble()
                    bufSamples++

                    localGain = stepGain(localGain, localTargetGain, rampStep)
                    val gained = if (bypassGain) sampleNorm else sampleNorm * localGain
                    val absGained = abs(gained)
                    if (absGained > maxPreLimitAbs) maxPreLimitAbs = absGained

                    val limited = if (softLimit) applySoftLimiter(gained) else gained.coerceIn(-1f, 1f)
                    val absLimited = abs(limited)
                    if (absLimited > maxPostLimitAbs) maxPostLimitAbs = absLimited

                    val outShort = (limited * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                    outputBuffer.putShort(outShort)
                }
            }

            C.ENCODING_PCM_FLOAT -> {
                val totalFloats = remaining / 4
                for (idx in 0 until totalFloats) {
                    val sampleNorm = src.float.let { if (it.isFinite()) it else 0f }
                    bufSumSq += (sampleNorm * sampleNorm).toDouble()
                    bufSamples++

                    localGain = stepGain(localGain, localTargetGain, rampStep)
                    val gained = if (bypassGain) sampleNorm else sampleNorm * localGain
                    val absGained = abs(gained)
                    if (absGained > maxPreLimitAbs) maxPreLimitAbs = absGained

                    val limited = if (softLimit) applySoftLimiter(gained) else gained.coerceIn(-1f, 1f)
                    val absLimited = abs(limited)
                    if (absLimited > maxPostLimitAbs) maxPostLimitAbs = absLimited

                    outputBuffer.putFloat(limited)
                }
            }
        }

        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()

        val bufferAttenDb = if (maxPreLimitAbs > maxPostLimitAbs && maxPostLimitAbs > 0.01f) {
            ReplayGainCalculator.linearToDb(maxPreLimitAbs / maxPostLimitAbs).coerceAtLeast(0f)
        } else {
            0f
        }

        synchronized(lock) {
            currentLinearGain = localGain
            lastLimiterAttenuationDb = lastLimiterAttenuationDb * 0.7f + bufferAttenDb * 0.3f
            if (bufSamples > 0L) {
                updateAdaptiveLoudnessLocked(bufSumSq, bufSamples, channels, sr)
            }
        }
    }

    private fun updateAdaptiveLoudnessLocked(
        bufSumSq: Double,
        bufSamples: Long,
        channels: Int,
        sr: Int
    ) {
        windowSumSq += bufSumSq
        windowSampleCount += bufSamples

        val samplesPerWindow = (sr.toLong() * channels.toLong()) / 5L // ~200ms analysis window
        if (windowSampleCount < samplesPerWindow) return

        val rms = sqrt((windowSumSq / windowSampleCount.toDouble()).coerceAtLeast(0.0)).toFloat()
        windowSumSq = 0.0
        windowSampleCount = 0L

        val windowLufs = ReplayGainCalculator.rmsToApproxLufs(rms)
        // Gate out silence / quiet fade-ins below -52 dBFS
        if (windowLufs > -52f) {
            val framesAdded = samplesPerWindow
            integratedSumSq += (rms.toDouble() * rms.toDouble()) * framesAdded
            activeSampleCount += framesAdded
            val integratedRms = sqrt((integratedSumSq / activeSampleCount.toDouble()).coerceAtLeast(0.0)).toFloat()
            val integratedLufs = ReplayGainCalculator.rmsToApproxLufs(integratedRms)
            lastEstimatedLufs = integratedLufs

            val activeSeconds = activeSampleCount.toFloat() / (sr * channels).toFloat()
            if (settings.enabled && settings.adaptiveLoudnessEnabled) {
                val targetLufs = ReplayGainCalculator.normalizeTargetLufs(settings.targetLoudnessLufs)
                val rawCorrection = (targetLufs - integratedLufs).coerceIn(-12f, 9f)
                // Settle smoothly: faster during first 3 seconds, gentler afterwards
                val alpha = if (activeSeconds < 3f) 0.25f else 0.08f
                smoothedAdaptiveDb += (rawCorrection - smoothedAdaptiveDb) * alpha

                if (activeSeconds >= 5f && currentTrackKey.isNotBlank() && tagMetadata.isEmpty) {
                    val learnedRgDb = (ReplayGainCalculator.REFERENCE_LUFS - integratedLufs)
                        .coerceIn(-12f, 10f)
                    learnedTrackGainCache[currentTrackKey] = learnedRgDb
                }
            }
        }

        recalculateTargetLocked(forceImmediateNotify = false)
    }

    private fun recalculateTargetLocked(forceImmediateNotify: Boolean) {
        val cachedGainDb = if (currentTrackKey.isNotBlank()) {
            learnedTrackGainCache[currentTrackKey]
        } else {
            null
        }
        val result = ReplayGainCalculator.computeEffectiveGain(
            settings = settings,
            tags = tagMetadata,
            cachedMeasuredGainDb = cachedGainDb,
            adaptiveCorrectionDb = smoothedAdaptiveDb
        )
        targetLinearGain = result.gainLinear

        val nextState = ReplayGainActiveState(
            enabled = settings.enabled,
            sourceKind = result.sourceKind,
            rawTagGainDb = result.rawTagGainDb,
            trackGainDb = tagMetadata.trackGainDb,
            albumGainDb = tagMetadata.albumGainDb,
            peakLinear = result.peakLinear,
            appliedGainDb = result.appliedGainDb,
            estimatedLoudnessLufs = lastEstimatedLufs,
            limiterAttenuationDb = lastLimiterAttenuationDb,
            clippingPrevented = result.clippingPrevented || lastLimiterAttenuationDb > 0.15f,
            currentTrackKey = currentTrackKey
        )

        val now = SystemClock.elapsedRealtime()
        val sourceChanged = nextState.sourceKind != activeState.sourceKind ||
            nextState.enabled != activeState.enabled ||
            nextState.currentTrackKey != activeState.currentTrackKey
        if (forceImmediateNotify || sourceChanged || now - lastNotifyElapsedMs >= NOTIFY_INTERVAL_MS) {
            lastNotifyElapsedMs = now
            activeState = nextState
            mainHandler.post {
                onStateUpdated(nextState)
            }
        } else {
            activeState = nextState
        }
    }

    private fun stepGain(current: Float, target: Float, step: Float): Float {
        val diff = target - current
        return when {
            abs(diff) <= step -> target
            diff > 0f -> current + step
            else -> current - step
        }
    }

    private fun applySoftLimiter(sample: Float): Float {
        val absVal = abs(sample)
        if (absVal <= LIMITER_THRESHOLD) return sample
        val sign = if (sample >= 0f) 1f else -1f
        val excess = (absVal - LIMITER_THRESHOLD) / (1f - LIMITER_THRESHOLD)
        val compressed = LIMITER_THRESHOLD + (LIMITER_CEILING - LIMITER_THRESHOLD) * tanh(excess.toDouble()).toFloat()
        return sign * compressed.coerceAtMost(LIMITER_CEILING)
    }

    companion object {
        private const val MAX_CACHED_TRACKS = 500
        private const val NOTIFY_INTERVAL_MS = 280L
        private const val LIMITER_THRESHOLD = 0.88f
        private const val LIMITER_CEILING = 0.985f
    }
}
