package com.example

import com.example.model.AudioSpectrumAnalyzer
import com.example.model.VisualizerFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class VisualizerUnitTest {

    private fun generateSineWave(
        freqHz: Float,
        sampleRateHz: Int = 44100,
        sampleCount: Int = 256,
        amplitude: Float = 0.8f
    ): FloatArray {
        return FloatArray(sampleCount) { i ->
            (amplitude * sin(2.0 * PI * freqHz * i / sampleRateHz)).toFloat()
        }
    }

    @Test
    fun `low frequency tone peaks in bass bands and produces valid waveform`() {
        val analyzer = AudioSpectrumAnalyzer(fftSize = 256)
        val bassSamples = generateSineWave(freqHz = 180f)

        val frame = analyzer.analyze(bassSamples, sampleRateHz = 44100, channelCount = 2)

        assertTrue(frame.isActive)
        assertEquals(VisualizerFrame.BAND_COUNT, frame.spectrumBands.size)
        assertEquals(VisualizerFrame.BAND_COUNT, frame.peakHoldBands.size)
        assertEquals(VisualizerFrame.WAVEFORM_POINTS, frame.waveformSamples.size)
        assertTrue(frame.bassEnergy > frame.trebleEnergy)
        assertTrue(frame.rmsEnergy > 0.4f)
        assertTrue(frame.waveformSamples.all { it in -1f..1f })
    }

    @Test
    fun `high frequency tone peaks in treble bands`() {
        val analyzer = AudioSpectrumAnalyzer(fftSize = 256)
        val trebleSamples = generateSineWave(freqHz = 6500f)

        val frame = analyzer.analyze(trebleSamples, sampleRateHz = 44100, channelCount = 2)

        assertTrue(frame.isActive)
        assertTrue(frame.trebleEnergy > frame.bassEnergy)
        assertTrue(frame.peakDb > -10f)
    }

    @Test
    fun `decayFrame smoothly drops spectrum and peak holds to zero`() {
        val analyzer = AudioSpectrumAnalyzer(fftSize = 256)
        val activeFrame = analyzer.analyze(generateSineWave(freqHz = 1000f))
        assertTrue(activeFrame.spectrumBands.max() > 0.2f)

        var current = activeFrame
        repeat(40) {
            current = analyzer.decayFrame()
        }

        assertFalse(current.isActive)
        assertTrue(current.spectrumBands.all { it == 0f })
        assertTrue(current.peakHoldBands.all { it == 0f })
        assertEquals(0f, current.rmsEnergy, 0.0001f)
    }
}
