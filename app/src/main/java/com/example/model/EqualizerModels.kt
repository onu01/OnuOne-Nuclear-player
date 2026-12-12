package com.example.model

import java.util.Locale
import kotlin.math.roundToInt

enum class EqualizerPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val gains5BandDb: List<Float>
) {
    FLAT(
        id = "flat",
        label = "Flat",
        subtitle = "Neutral studio reference",
        gains5BandDb = listOf(0f, 0f, 0f, 0f, 0f)
    ),
    BASS_BOOST(
        id = "bass_boost",
        label = "Bass Boost",
        subtitle = "Deep sub-bass & warm punch",
        gains5BandDb = listOf(7.5f, 5.0f, 0.5f, -1.0f, 0.5f)
    ),
    TREBLE_SPARKLE(
        id = "treble_sparkle",
        label = "Treble",
        subtitle = "Crisp highs & air",
        gains5BandDb = listOf(-1.0f, 0f, 1.5f, 5.0f, 7.5f)
    ),
    VOCAL_CLARITY(
        id = "vocal_clarity",
        label = "Vocal / Podcast",
        subtitle = "Clear voice & spoken word",
        gains5BandDb = listOf(-4.0f, -1.0f, 4.5f, 5.5f, 2.0f)
    ),
    ELECTRONIC(
        id = "electronic",
        label = "Electronic",
        subtitle = "Tight low-end & synth shimmer",
        gains5BandDb = listOf(6.5f, 3.5f, -1.5f, 4.0f, 6.5f)
    ),
    ROCK(
        id = "rock",
        label = "Rock",
        subtitle = "Driving guitars & drums",
        gains5BandDb = listOf(5.0f, 2.5f, -2.0f, 3.5f, 5.5f)
    ),
    POP(
        id = "pop",
        label = "Pop",
        subtitle = "Polished mid presence",
        gains5BandDb = listOf(-1.5f, 2.5f, 4.5f, 2.5f, -1.0f)
    ),
    JAZZ(
        id = "jazz",
        label = "Jazz",
        subtitle = "Warm brass & upright bass",
        gains5BandDb = listOf(3.5f, 2.0f, -1.5f, 2.5f, 4.0f)
    ),
    CLASSICAL(
        id = "classical",
        label = "Classical",
        subtitle = "Wide orchestral dynamics",
        gains5BandDb = listOf(4.0f, 2.0f, -1.0f, 3.0f, 4.5f)
    ),
    ACOUSTIC(
        id = "acoustic",
        label = "Acoustic",
        subtitle = "Natural strings & resonance",
        gains5BandDb = listOf(3.5f, 1.5f, 2.5f, 3.5f, 2.0f)
    ),
    DESI_FOLK(
        id = "desi_folk",
        label = "Desi / Folk",
        subtitle = "Balanced dhol, tabla & vocals",
        gains5BandDb = listOf(5.5f, 2.0f, 3.0f, 4.0f, 3.5f)
    ),
    CUSTOM(
        id = "custom",
        label = "Custom",
        subtitle = "User-tuned frequency curve",
        gains5BandDb = listOf(0f, 0f, 0f, 0f, 0f)
    );

    fun gainsForBands(bandCount: Int, minDb: Float = -15f, maxDb: Float = 15f): List<Float> {
        if (bandCount <= 0) return emptyList()
        return interpolateGains(gains5BandDb, bandCount, minDb, maxDb)
    }

    companion object {
        val selectablePresets: List<EqualizerPreset>
            get() = entries.filter { it != CUSTOM }

        fun fromId(rawId: String?): EqualizerPreset =
            entries.firstOrNull { it.id == rawId } ?: FLAT
    }
}

data class EqualizerConfig(
    val enabled: Boolean = false,
    val presetId: String = EqualizerPreset.FLAT.id,
    val bandGainsDb: List<Float> = EqualizerPreset.FLAT.gains5BandDb
)

data class EqualizerHardwareInfo(
    val bandCenterFreqsHz: List<Int> = DEFAULT_EQ_BAND_FREQS_HZ,
    val minDb: Float = -15f,
    val maxDb: Float = 15f,
    val audioSessionId: Int = 0,
    val isEffectAttached: Boolean = false
)

data class EqualizerUiState(
    val enabled: Boolean = false,
    val selectedPresetId: String = EqualizerPreset.FLAT.id,
    val bandGainsDb: List<Float> = EqualizerPreset.FLAT.gains5BandDb,
    val bandCenterFreqsHz: List<Int> = DEFAULT_EQ_BAND_FREQS_HZ,
    val minDb: Float = -15f,
    val maxDb: Float = 15f,
    val audioSessionId: Int = 0,
    val isEffectAttached: Boolean = false
) {
    val activePreset: EqualizerPreset
        get() = EqualizerPreset.fromId(selectedPresetId)
}

val DEFAULT_EQ_BAND_FREQS_HZ: List<Int> = listOf(60, 230, 910, 3600, 14000)

fun interpolateGains(
    sourceGains: List<Float>,
    targetCount: Int,
    minDb: Float = -15f,
    maxDb: Float = 15f
): List<Float> {
    if (targetCount <= 0) return emptyList()
    if (sourceGains.isEmpty()) return List(targetCount) { 0f }
    if (sourceGains.size == targetCount) {
        return sourceGains.map { it.coerceIn(minDb, maxDb) }
    }
    if (targetCount == 1) {
        return listOf(sourceGains[sourceGains.size / 2].coerceIn(minDb, maxDb))
    }
    if (sourceGains.size == 1) {
        return List(targetCount) { sourceGains.first().coerceIn(minDb, maxDb) }
    }
    val srcLast = (sourceGains.size - 1).toFloat()
    val dstLast = (targetCount - 1).toFloat()
    return List(targetCount) { idx ->
        val pos = (idx / dstLast) * srcLast
        val low = pos.toInt().coerceIn(0, sourceGains.lastIndex)
        val high = (low + 1).coerceIn(0, sourceGains.lastIndex)
        val frac = pos - low
        val value = sourceGains[low] * (1f - frac) + sourceGains[high] * frac
        ((value * 10f).roundToInt() / 10f).coerceIn(minDb, maxDb)
    }
}

fun formatFrequencyLabel(freqHz: Int): String {
    return if (freqHz >= 1000) {
        if (freqHz % 1000 == 0) {
            "${freqHz / 1000} kHz"
        } else {
            val khz = freqHz / 1000f
            val rounded = (khz * 10f).roundToInt() / 10f
            if (rounded % 1f == 0f) {
                "${rounded.toInt()} kHz"
            } else {
                "${String.format(Locale.US, "%.1f", rounded)} kHz"
            }
        }
    } else {
        "$freqHz Hz"
    }
}

fun formatGainDb(gainDb: Float): String {
    val rounded = (gainDb * 10f).roundToInt() / 10f
    val normalized = if (rounded == -0.0f) 0.0f else rounded
    return if (normalized > 0f) {
        "+${String.format(Locale.US, "%.1f", normalized)}"
    } else {
        String.format(Locale.US, "%.1f", normalized)
    }
}
