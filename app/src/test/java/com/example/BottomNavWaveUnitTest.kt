package com.example

import com.example.model.CompactWaveCalculator
import com.example.model.VisualizerFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BottomNavWaveUnitTest {

    @Test
    fun `idle paused state returns calm bounded baseline`() {
        val bars = CompactWaveCalculator.computeWaveAmplitudes(
            frame = VisualizerFrame(isActive = false),
            isPlaying = false,
            isBuffering = false,
            phaseRad = 1.2f,
            barCount = 24
        )
        assertEquals(24, bars.size)
        assertTrue(bars.all { it in 0.08f..0.18f })
    }

    @Test
    fun `buffering state animates smoothly across phase updates`() {
        val phaseA = CompactWaveCalculator.computeWaveAmplitudes(
            frame = VisualizerFrame(isActive = false),
            isPlaying = false,
            isBuffering = true,
            phaseRad = 0f,
            barCount = 16
        )
        val phaseB = CompactWaveCalculator.computeWaveAmplitudes(
            frame = VisualizerFrame(isActive = false),
            isPlaying = false,
            isBuffering = true,
            phaseRad = 1.8f,
            barCount = 16
        )
        assertEquals(16, phaseA.size)
        assertNotEquals(phaseA, phaseB)
        assertTrue(phaseA.all { it in 0.10f..0.72f })
    }

    @Test
    fun `playing with live spectrum reflects FFT energy above baseline`() {
        val highFftFrame = VisualizerFrame(
            spectrumBands = List(VisualizerFrame.BAND_COUNT) { idx ->
                if (idx < 10) 0.92f else 0.45f
            },
            rmsEnergy = 0.72f,
            isActive = true
        )
        val quietFrame = VisualizerFrame(
            spectrumBands = List(VisualizerFrame.BAND_COUNT) { 0f },
            rmsEnergy = 0f,
            isActive = false
        )
        val activeBars = CompactWaveCalculator.computeWaveAmplitudes(
            frame = highFftFrame,
            isPlaying = true,
            isBuffering = false,
            phaseRad = 0.9f,
            barCount = 24
        )
        val idleBars = CompactWaveCalculator.computeWaveAmplitudes(
            frame = quietFrame,
            isPlaying = false,
            isBuffering = false,
            phaseRad = 0f,
            barCount = 24
        )
        assertTrue(activeBars.average() > idleBars.average() * 2.0)
        assertTrue(activeBars.all { it in 0.10f..1f })
    }

    @Test
    fun `playing without active PCM frames still produces animated organic wave`() {
        val bars1 = CompactWaveCalculator.computeWaveAmplitudes(
            frame = VisualizerFrame(isActive = false),
            isPlaying = true,
            isBuffering = false,
            phaseRad = 0.2f,
            barCount = 20
        )
        val bars2 = CompactWaveCalculator.computeWaveAmplitudes(
            frame = VisualizerFrame(isActive = false),
            isPlaying = true,
            isBuffering = false,
            phaseRad = 2.4f,
            barCount = 20
        )
        assertNotEquals(bars1, bars2)
        assertTrue(bars1.any { it > 0.35f })
    }
}
