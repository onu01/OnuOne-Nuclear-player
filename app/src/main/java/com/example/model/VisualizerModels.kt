package com.example.model

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

enum class VisualizerMode(val label: String) {
    SPECTRUM("Spectrum"),
    WAVEFORM("Waveform"),
    DUAL("Studio Dual")
}

data class VisualizerFrame(
    val spectrumBands: List<Float> = List(BAND_COUNT) { 0f },
    val peakHoldBands: List<Float> = List(BAND_COUNT) { 0f },
    val waveformSamples: List<Float> = List(WAVEFORM_POINTS) { 0f },
    val rmsEnergy: Float = 0f,
    val bassEnergy: Float = 0f,
    val midEnergy: Float = 0f,
    val trebleEnergy: Float = 0f,
    val peakDb: Float = -60f,
    val sampleRateHz: Int = 44100,
    val channelCount: Int = 2,
    val isActive: Boolean = false
) {
    companion object {
        const val BAND_COUNT = 28
        const val WAVEFORM_POINTS = 48
    }
}

/**
 * In-process lock-free bridge publishing real-time PCM analysis frames from Media3's
 * [PlaybackService] audio pipeline to the Compose UI without Binder IPC overhead
 * or dangerous microphone permissions.
 */
object AudioVisualizerBus {
    private val _frames = MutableStateFlow(VisualizerFrame())
    val frames: StateFlow<VisualizerFrame> = _frames.asStateFlow()

    fun publish(frame: VisualizerFrame) {
        _frames.value = frame
    }

    fun clear() {
        _frames.value = VisualizerFrame(
            sampleRateHz = _frames.value.sampleRateHz,
            channelCount = _frames.value.channelCount,
            isActive = false
        )
    }
}

/**
 * Real-time Radix-2 Cooley-Tukey FFT & waveform analyzer operating on mono PCM samples in [-1, 1].
 */
class AudioSpectrumAnalyzer(
    private val fftSize: Int = 256,
    private val bandCount: Int = VisualizerFrame.BAND_COUNT,
    private val waveformPoints: Int = VisualizerFrame.WAVEFORM_POINTS
) {
    init {
        require(fftSize > 0 && (fftSize and (fftSize - 1)) == 0) {
            "fftSize must be a power of 2"
        }
    }

    private val hannWindow = FloatArray(fftSize) { i ->
        (0.5 * (1.0 - cos(2.0 * PI * i / (fftSize - 1)))).toFloat()
    }
    private val real = FloatArray(fftSize)
    private val imag = FloatArray(fftSize)

    private val smoothedBands = FloatArray(bandCount)
    private val peakHoldBands = FloatArray(bandCount)
    private var smoothedRms = 0f

    fun analyze(
        monoSamples: FloatArray,
        sampleRateHz: Int = 44100,
        channelCount: Int = 2
    ): VisualizerFrame {
        if (monoSamples.isEmpty()) {
            return decayFrame(sampleRateHz, channelCount)
        }

        val count = minOf(monoSamples.size, fftSize)
        val offset = monoSamples.size - count

        // Compute DC mean to remove bias before windowing & RMS
        var mean = 0f
        for (i in 0 until count) {
            mean += monoSamples[offset + i]
        }
        mean /= count.toFloat()

        var sumSq = 0f
        var maxAbs = 0f
        for (i in 0 until fftSize) {
            val raw = if (i < count) monoSamples[offset + i] - mean else 0f
            val absVal = kotlin.math.abs(raw)
            if (absVal > maxAbs) maxAbs = absVal
            sumSq += raw * raw
            real[i] = raw * hannWindow[i]
            imag[i] = 0f
        }

        val rms = kotlin.math.sqrt(sumSq / count.toFloat()).coerceIn(0f, 1f)
        smoothedRms = if (rms >= smoothedRms) {
            smoothedRms * 0.25f + rms * 0.75f
        } else {
            smoothedRms * 0.68f + rms * 0.32f
        }
        val peakDb = if (maxAbs > 1e-4f) {
            (20f * log10(maxAbs.coerceAtMost(1f))).coerceIn(-60f, 0f)
        } else {
            -60f
        }

        fftInPlace(real, imag)

        val nyquistBins = fftSize / 2
        val safeRate = sampleRateHz.coerceIn(8000, 192000).toFloat()
        val binHz = safeRate / fftSize.toFloat()
        val minFreq = 50f
        val maxFreq = minOf(16000f, safeRate * 0.46f).coerceAtLeast(1000f)
        val logRatio = ln(maxFreq / minFreq)

        val nextBands = FloatArray(bandCount)
        for (b in 0 until bandCount) {
            val fLow = minFreq * kotlin.math.exp((b.toFloat() / bandCount) * logRatio)
            val fHigh = minFreq * kotlin.math.exp(((b + 1).toFloat() / bandCount) * logRatio)

            val idxLow = (fLow / binHz).toInt().coerceIn(1, nyquistBins - 1)
            val idxHigh = max(idxLow, (fHigh / binHz).toInt().coerceIn(idxLow, nyquistBins - 1))

            var peakMag = 0f
            var avgMag = 0f
            for (k in idxLow..idxHigh) {
                val mag = hypot(real[k], imag[k]) / (fftSize / 2f)
                avgMag += mag
                if (mag > peakMag) peakMag = mag
            }
            avgMag /= (idxHigh - idxLow + 1).toFloat()
            val combinedMag = peakMag * 0.7f + avgMag * 0.3f

            // Mild high-frequency perceptual boost so treble harmonics remain lively
            val tiltBoost = 1f + (b.toFloat() / bandCount) * 0.85f
            val db = 20f * log10((combinedMag * tiltBoost).coerceAtLeast(1e-5f))
            // Map [-54 dB .. -4 dB] to [0 .. 1]
            val normalized = ((db + 54f) / 50f).coerceIn(0f, 1f).pow(1.15f)

            val prev = smoothedBands[b]
            val smoothed = if (normalized >= prev) {
                prev * 0.25f + normalized * 0.75f
            } else {
                prev * 0.72f + normalized * 0.28f
            }
            smoothedBands[b] = smoothed
            peakHoldBands[b] = max(smoothed, peakHoldBands[b] - 0.022f).coerceIn(0f, 1f)
            nextBands[b] = smoothed
        }

        // Downsample waveform evenly across the latest window
        val waveform = List(waveformPoints) { i ->
            val srcIdx = ((i.toFloat() / (waveformPoints - 1).coerceAtLeast(1)) * (count - 1))
                .toInt()
                .coerceIn(0, count - 1)
            (monoSamples[offset + srcIdx] - mean).coerceIn(-1f, 1f)
        }

        val bassEnd = (bandCount * 0.25f).toInt().coerceAtLeast(1)
        val midEnd = (bandCount * 0.68f).toInt().coerceAtLeast(bassEnd + 1)
        val bass = nextBands.slice(0 until bassEnd).average().toFloat()
        val mid = nextBands.slice(bassEnd until midEnd).average().toFloat()
        val treble = nextBands.slice(midEnd until bandCount).average().toFloat()

        return VisualizerFrame(
            spectrumBands = nextBands.toList(),
            peakHoldBands = peakHoldBands.toList(),
            waveformSamples = waveform,
            rmsEnergy = smoothedRms,
            bassEnergy = bass,
            midEnergy = mid,
            trebleEnergy = treble,
            peakDb = peakDb,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            isActive = true
        )
    }

    fun decayFrame(sampleRateHz: Int = 44100, channelCount: Int = 2): VisualizerFrame {
        var anyNonZero = false
        for (b in 0 until bandCount) {
            smoothedBands[b] = (smoothedBands[b] * 0.78f).let { if (it < 0.005f) 0f else it }
            peakHoldBands[b] = (peakHoldBands[b] - 0.03f).coerceAtLeast(0f)
            if (smoothedBands[b] > 0f || peakHoldBands[b] > 0f) {
                anyNonZero = true
            }
        }
        smoothedRms = (smoothedRms * 0.75f).let { if (it < 0.005f) 0f else it }
        return VisualizerFrame(
            spectrumBands = smoothedBands.toList(),
            peakHoldBands = peakHoldBands.toList(),
            waveformSamples = List(waveformPoints) { 0f },
            rmsEnergy = smoothedRms,
            bassEnergy = 0f,
            midEnergy = 0f,
            trebleEnergy = 0f,
            peakDb = -60f,
            sampleRateHz = sampleRateHz,
            channelCount = channelCount,
            isActive = anyNonZero
        )
    }

    fun reset() {
        smoothedBands.fill(0f)
        peakHoldBands.fill(0f)
        smoothedRms = 0f
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = re[i]
                val ti = im[i]
                re[i] = re[j]
                im[i] = im[j]
                re[j] = tr
                im[j] = ti
            }
        }

        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = -2.0 * PI / len
            val wLenR = cos(angle).toFloat()
            val wLenI = sin(angle).toFloat()
            var start = 0
            while (start < n) {
                var wr = 1f
                var wi = 0f
                for (k in 0 until half) {
                    val evenIdx = start + k
                    val oddIdx = evenIdx + half
                    val ur = re[evenIdx]
                    val ui = im[evenIdx]
                    val vr = re[oddIdx] * wr - im[oddIdx] * wi
                    val vi = re[oddIdx] * wi + im[oddIdx] * wr
                    re[evenIdx] = ur + vr
                    im[evenIdx] = ui + vi
                    re[oddIdx] = ur - vr
                    im[oddIdx] = ui - vi
                    val nextWr = wr * wLenR - wi * wLenI
                    wi = wr * wLenI + wi * wLenR
                    wr = nextWr
                }
                start += len
            }
            len = len shl 1
        }
    }
}

/**
 * Computes compact, normalized bar amplitudes [0.08..1.0] for the mini-player audio wave
 * embedded in the bottom navigation bar, blending real Media3 FFT spectrum bands with smooth
 * phase-driven motion when playing or buffering.
 */
object CompactWaveCalculator {

    const val DEFAULT_BAR_COUNT = 22

    fun computeWaveAmplitudes(
        frame: VisualizerFrame,
        isPlaying: Boolean,
        isBuffering: Boolean,
        phaseRad: Float,
        barCount: Int = DEFAULT_BAR_COUNT
    ): List<Float> {
        if (barCount <= 0) return emptyList()

        if (!isPlaying && !isBuffering && !frame.isActive) {
            return List(barCount) { idx ->
                val centerDist = kotlin.math.abs(idx - (barCount - 1) / 2f) / ((barCount - 1) / 2f).coerceAtLeast(1f)
                (0.14f - centerDist * 0.05f).coerceIn(0.08f, 0.18f)
            }
        }

        if (isBuffering && !isPlaying) {
            return List(barCount) { idx ->
                val t = idx.toFloat() / barCount.toFloat()
                val pulse = 0.5f + 0.5f * sin((phaseRad * 1.6f - t * (2f * PI)).toDouble()).toFloat()
                (0.14f + pulse * 0.46f).coerceIn(0.10f, 0.72f)
            }
        }

        val bands = frame.spectrumBands
        val hasLiveSpectrum = frame.isActive && bands.isNotEmpty() && bands.any { it > 0.015f }

        return List(barCount) { idx ->
            val normPos = idx.toFloat() / (barCount - 1).coerceAtLeast(1)
            val centerEnvelope = 1f - 0.35f * kotlin.math.abs(normPos * 2f - 1f)

            val organicWave = (
                0.50f +
                    0.28f * sin((phaseRad + idx * 0.55f).toDouble()).toFloat() +
                    0.22f * cos((phaseRad * 1.45f - idx * 0.85f).toDouble()).toFloat()
                ).coerceIn(0.12f, 1f)

            if (hasLiveSpectrum) {
                // Mirror across center for a balanced mini-player wave silhouette
                val halfSpan = kotlin.math.abs(normPos * 2f - 1f)
                val bandIdx = ((1f - halfSpan) * (bands.lastIndex)).toInt().coerceIn(0, bands.lastIndex)
                val bandEnergy = bands[bandIdx].coerceIn(0f, 1f)
                val blended = bandEnergy * 0.80f + (organicWave * (0.25f + frame.rmsEnergy * 0.75f)) * 0.20f
                (0.12f + blended * 0.88f * centerEnvelope).coerceIn(0.10f, 1f)
            } else {
                (0.16f + organicWave * 0.74f * centerEnvelope).coerceIn(0.12f, 0.96f)
            }
        }
    }
}
