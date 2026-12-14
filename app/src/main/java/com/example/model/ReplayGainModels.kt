package com.example.model

import kotlin.math.log10
import kotlin.math.pow

enum class ReplayGainMode(
    val id: String,
    val label: String,
    val subtitle: String
) {
    TRACK(
        id = "TRACK",
        label = "Track Gain",
        subtitle = "Normalize every song individually to the same target loudness"
    ),
    ALBUM(
        id = "ALBUM",
        label = "Album Gain",
        subtitle = "Preserve relative loudness differences intended within an album"
    ),
    SMART_AUTO(
        id = "SMART_AUTO",
        label = "Smart Hybrid",
        subtitle = "Use ReplayGain tags when present, adaptive loudness for streams"
    );

    companion object {
        fun fromId(raw: String?): ReplayGainMode =
            entries.firstOrNull { it.id == raw || it.name == raw } ?: TRACK
    }
}

enum class ReplayGainSourceKind(
    val id: String,
    val label: String
) {
    BYPASSED("BYPASSED", "Off"),
    TRACK_TAG("TRACK_TAG", "Track Tag"),
    ALBUM_TAG("ALBUM_TAG", "Album Tag"),
    CACHED_MEASURED("CACHED_MEASURED", "Learned Profile"),
    ADAPTIVE_LIVE("ADAPTIVE_LIVE", "Smart Auto"),
    FALLBACK_PREAMP("FALLBACK_PREAMP", "Preamp Only");

    companion object {
        fun fromId(raw: String?): ReplayGainSourceKind =
            entries.firstOrNull { it.id == raw || it.name == raw } ?: BYPASSED
    }
}

data class ReplayGainTagMetadata(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null
) {
    val isEmpty: Boolean
        get() = trackGainDb == null && albumGainDb == null
}

data class ReplayGainSettings(
    val enabled: Boolean = true,
    val mode: ReplayGainMode = ReplayGainMode.TRACK,
    val targetLoudnessLufs: Float = -16.0f,
    val preampWithTagsDb: Float = 0.0f,
    val preampWithoutTagsDb: Float = 0.0f,
    val preventClipping: Boolean = true,
    val adaptiveLoudnessEnabled: Boolean = true
)

data class ReplayGainActiveState(
    val enabled: Boolean = true,
    val sourceKind: ReplayGainSourceKind = ReplayGainSourceKind.BYPASSED,
    val rawTagGainDb: Float? = null,
    val trackGainDb: Float? = null,
    val albumGainDb: Float? = null,
    val peakLinear: Float? = null,
    val appliedGainDb: Float = 0f,
    val estimatedLoudnessLufs: Float? = null,
    val limiterAttenuationDb: Float = 0f,
    val clippingPrevented: Boolean = false,
    val currentTrackKey: String = ""
)

data class ReplayGainCalculationResult(
    val appliedGainDb: Float,
    val gainLinear: Float,
    val sourceKind: ReplayGainSourceKind,
    val rawTagGainDb: Float?,
    val peakLinear: Float?,
    val clippingPrevented: Boolean
)

/**
 * Pure-Kotlin ReplayGain tag parser and loudness normalization calculator.
 * Supports ID3v2 TXXX, Vorbis/FLAC comments, EBU R128 Q7.8 tags, and adaptive stream loudness.
 */
object ReplayGainCalculator {

    const val REFERENCE_LUFS = -18.0f
    const val MIN_TARGET_LUFS = -23.0f
    const val MAX_TARGET_LUFS = -11.0f
    const val MIN_PREAMP_DB = -12.0f
    const val MAX_PREAMP_DB = 12.0f
    const val MIN_GAIN_DB = -24.0f
    const val MAX_GAIN_DB = 15.0f
    private const val CLIP_CEILING_LINEAR = 0.985f

    private val GAIN_REGEX = Regex("([+-]?\\d+(?:[.,]\\d+)?)")

    fun normalizeTargetLufs(lufs: Float): Float =
        lufs.coerceIn(MIN_TARGET_LUFS, MAX_TARGET_LUFS)

    fun normalizePreampDb(db: Float): Float =
        db.coerceIn(MIN_PREAMP_DB, MAX_PREAMP_DB)

    fun dbToLinear(db: Float): Float =
        10.0.pow(db.toDouble() / 20.0).toFloat()

    fun linearToDb(linear: Float): Float =
        (20.0 * log10(linear.coerceAtLeast(1e-6f).toDouble())).toFloat()

    fun parseGainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = GAIN_REGEX.find(raw.trim()) ?: return null
        val value = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return null
        if (!value.isFinite() || value < -40f || value > 40f) return null
        return value
    }

    fun parsePeakLinear(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = GAIN_REGEX.find(raw.trim()) ?: return null
        val value = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return null
        if (!value.isFinite() || value <= 0f || value > 8f) return null
        return value
    }

    /**
     * Parses EBU R128 gain stored as Q7.8 fixed-point integer (relative to -23 LUFS)
     * and converts to ReplayGain 2.0 reference (-18 LUFS).
     */
    fun parseR128GainQ78ToRgDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val q78 = raw.trim().toIntOrNull() ?: return null
        val dbRelativeMinus23 = q78 / 256f
        val rgDb = dbRelativeMinus23 + 5.0f
        if (!rgDb.isFinite() || rgDb < -40f || rgDb > 40f) return null
        return rgDb
    }

    fun parseTagEntries(entries: Iterable<Pair<String, String>>): ReplayGainTagMetadata {
        var trackGain: Float? = null
        var trackPeak: Float? = null
        var albumGain: Float? = null
        var albumPeak: Float? = null

        for ((rawKey, rawValue) in entries) {
            val key = rawKey.trim()
                .substringAfterLast(':')
                .uppercase()
            when (key) {
                "REPLAYGAIN_TRACK_GAIN" -> parseGainDb(rawValue)?.let { trackGain = it }
                "REPLAYGAIN_TRACK_PEAK" -> parsePeakLinear(rawValue)?.let { trackPeak = it }
                "REPLAYGAIN_ALBUM_GAIN" -> parseGainDb(rawValue)?.let { albumGain = it }
                "REPLAYGAIN_ALBUM_PEAK" -> parsePeakLinear(rawValue)?.let { albumPeak = it }
                "R128_TRACK_GAIN" -> if (trackGain == null) {
                    parseR128GainQ78ToRgDb(rawValue)?.let { trackGain = it }
                }
                "R128_ALBUM_GAIN" -> if (albumGain == null) {
                    parseR128GainQ78ToRgDb(rawValue)?.let { albumGain = it }
                }
            }
        }

        return ReplayGainTagMetadata(
            trackGainDb = trackGain,
            trackPeak = trackPeak,
            albumGainDb = albumGain,
            albumPeak = albumPeak
        )
    }

    fun computeEffectiveGain(
        settings: ReplayGainSettings,
        tags: ReplayGainTagMetadata,
        cachedMeasuredGainDb: Float? = null,
        adaptiveCorrectionDb: Float = 0f
    ): ReplayGainCalculationResult {
        if (!settings.enabled) {
            return ReplayGainCalculationResult(
                appliedGainDb = 0f,
                gainLinear = 1f,
                sourceKind = ReplayGainSourceKind.BYPASSED,
                rawTagGainDb = null,
                peakLinear = tags.trackPeak ?: tags.albumPeak,
                clippingPrevented = false
            )
        }

        val targetLufs = normalizeTargetLufs(settings.targetLoudnessLufs)
        val referenceShiftDb = targetLufs - REFERENCE_LUFS
        val preampWithTags = normalizePreampDb(settings.preampWithTagsDb)
        val preampWithoutTags = normalizePreampDb(settings.preampWithoutTagsDb)

        val (selectedTagDb, selectedPeak, tagKind) = when (settings.mode) {
            ReplayGainMode.ALBUM -> {
                if (tags.albumGainDb != null) {
                    Triple(tags.albumGainDb, tags.albumPeak ?: tags.trackPeak, ReplayGainSourceKind.ALBUM_TAG)
                } else if (tags.trackGainDb != null) {
                    Triple(tags.trackGainDb, tags.trackPeak ?: tags.albumPeak, ReplayGainSourceKind.TRACK_TAG)
                } else {
                    Triple(null, null, ReplayGainSourceKind.ADAPTIVE_LIVE)
                }
            }
            ReplayGainMode.TRACK,
            ReplayGainMode.SMART_AUTO -> {
                if (tags.trackGainDb != null) {
                    Triple(tags.trackGainDb, tags.trackPeak ?: tags.albumPeak, ReplayGainSourceKind.TRACK_TAG)
                } else if (tags.albumGainDb != null) {
                    Triple(tags.albumGainDb, tags.albumPeak ?: tags.trackPeak, ReplayGainSourceKind.ALBUM_TAG)
                } else {
                    Triple(null, null, ReplayGainSourceKind.ADAPTIVE_LIVE)
                }
            }
        }

        val sourceKind: ReplayGainSourceKind
        var gainDb: Float

        if (selectedTagDb != null) {
            sourceKind = tagKind
            gainDb = selectedTagDb + referenceShiftDb + preampWithTags
        } else if (settings.adaptiveLoudnessEnabled && cachedMeasuredGainDb != null) {
            sourceKind = ReplayGainSourceKind.CACHED_MEASURED
            gainDb = cachedMeasuredGainDb + referenceShiftDb + preampWithoutTags
        } else if (settings.adaptiveLoudnessEnabled) {
            sourceKind = ReplayGainSourceKind.ADAPTIVE_LIVE
            gainDb = adaptiveCorrectionDb + preampWithoutTags
        } else {
            sourceKind = ReplayGainSourceKind.FALLBACK_PREAMP
            gainDb = preampWithoutTags
        }

        gainDb = gainDb.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)

        var clippingPrevented = false
        if (settings.preventClipping && selectedPeak != null && selectedPeak > 0f) {
            val maxSafeGainDb = linearToDb(CLIP_CEILING_LINEAR / selectedPeak)
            if (gainDb > maxSafeGainDb) {
                gainDb = maxSafeGainDb.coerceAtLeast(MIN_GAIN_DB)
                clippingPrevented = true
            }
        }

        return ReplayGainCalculationResult(
            appliedGainDb = gainDb,
            gainLinear = dbToLinear(gainDb),
            sourceKind = sourceKind,
            rawTagGainDb = selectedTagDb ?: cachedMeasuredGainDb,
            peakLinear = selectedPeak,
            clippingPrevented = clippingPrevented
        )
    }

    /**
     * Converts RMS energy (0..1) into approximate LUFS-compatible dBFS for adaptive leveling.
     */
    fun rmsToApproxLufs(rms: Float): Float {
        if (rms <= 1e-5f) return -70f
        // Sine-to-LUFS alignment: full-scale sine has RMS -3.01 dBFS; approximate program loudness
        return linearToDb(rms).coerceIn(-70f, 0f)
    }
}
