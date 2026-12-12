package com.example

import com.example.model.EqualizerConfig
import com.example.model.EqualizerPreset
import com.example.model.formatFrequencyLabel
import com.example.model.formatGainDb
import com.example.model.interpolateGains
import com.example.player.AudioEqualizerController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerUnitTest {

    @Test
    fun `selectable presets exclude custom and return 5 bands`() {
        val selectable = EqualizerPreset.selectablePresets
        assertFalse(selectable.contains(EqualizerPreset.CUSTOM))
        assertTrue(selectable.contains(EqualizerPreset.FLAT))
        assertTrue(selectable.contains(EqualizerPreset.BASS_BOOST))
        assertTrue(selectable.contains(EqualizerPreset.DESI_FOLK))

        selectable.forEach { preset ->
            val gains = preset.gainsForBands(5, -15f, 15f)
            assertEquals(5, gains.size)
            assertTrue(gains.all { it in -15f..15f })
        }
    }

    @Test
    fun `interpolateGains scales 5-band preset to 3 or 9 bands`() {
        val bass5 = EqualizerPreset.BASS_BOOST.gains5BandDb
        val bass3 = interpolateGains(bass5, 3, -15f, 15f)
        val bass9 = interpolateGains(bass5, 9, -15f, 15f)

        assertEquals(3, bass3.size)
        assertEquals(7.5f, bass3.first(), 0.01f)
        assertEquals(0.5f, bass3.last(), 0.01f)

        assertEquals(9, bass9.size)
        assertEquals(7.5f, bass9.first(), 0.01f)
        assertEquals(0.5f, bass9.last(), 0.01f)
    }

    @Test
    fun `formatFrequencyLabel and formatGainDb render readable units`() {
        assertEquals("60 Hz", formatFrequencyLabel(60))
        assertEquals("910 Hz", formatFrequencyLabel(910))
        assertEquals("3.6 kHz", formatFrequencyLabel(3600))
        assertEquals("14 kHz", formatFrequencyLabel(14000))

        assertEquals("+6.5", formatGainDb(6.5f))
        assertEquals("0.0", formatGainDb(-0.0f))
        assertEquals("-4.0", formatGainDb(-4f))
    }

    @Test
    fun `AudioEqualizerController safely handles invalid audio session`() {
        val controller = AudioEqualizerController()
        val info = controller.attachToAudioSession(0)
        assertFalse(info.isEffectAttached)
        assertEquals(0, info.audioSessionId)

        val updated = controller.applyConfig(
            EqualizerConfig(
                enabled = true,
                presetId = EqualizerPreset.ROCK.id,
                bandGainsDb = EqualizerPreset.ROCK.gains5BandDb
            )
        )
        assertEquals(EqualizerPreset.ROCK.id, controller.getCurrentConfig().presetId)
        assertFalse(updated.isEffectAttached)
        controller.release()
    }
}
