package com.example.player

import android.os.Bundle
import com.example.model.ReplayGainActiveState
import com.example.model.ReplayGainCalculator
import com.example.model.ReplayGainMode
import com.example.model.ReplayGainSettings
import com.example.model.ReplayGainSourceKind

object ReplayGainSessionContract {
    const val CMD_APPLY_REPLAY_GAIN = "com.example.player.APPLY_REPLAY_GAIN"
    const val CMD_CLEAR_REPLAY_GAIN_CACHE = "com.example.player.CLEAR_REPLAY_GAIN_CACHE"

    private const val KEY_ENABLED = "rg_enabled"
    private const val KEY_MODE = "rg_mode"
    private const val KEY_TARGET_LUFS = "rg_target_lufs"
    private const val KEY_PREAMP_TAGS = "rg_preamp_tags_db"
    private const val KEY_PREAMP_UNTAGGED = "rg_preamp_untagged_db"
    private const val KEY_PREVENT_CLIPPING = "rg_prevent_clipping"
    private const val KEY_ADAPTIVE = "rg_adaptive_enabled"

    private const val KEY_STATE_ENABLED = "rg_state_enabled"
    private const val KEY_STATE_SOURCE = "rg_state_source"
    private const val KEY_STATE_RAW_TAG_DB = "rg_state_raw_tag_db"
    private const val KEY_STATE_TRACK_DB = "rg_state_track_db"
    private const val KEY_STATE_ALBUM_DB = "rg_state_album_db"
    private const val KEY_STATE_PEAK = "rg_state_peak"
    private const val KEY_STATE_APPLIED_DB = "rg_state_applied_db"
    private const val KEY_STATE_EST_LUFS = "rg_state_est_lufs"
    private const val KEY_STATE_LIMITER_DB = "rg_state_limiter_db"
    private const val KEY_STATE_CLIP_PREVENTED = "rg_state_clip_prevented"
    private const val KEY_STATE_TRACK_KEY = "rg_state_track_key"

    fun ReplayGainSettings.toBundle(): Bundle = Bundle().apply {
        putBoolean(KEY_ENABLED, enabled)
        putString(KEY_MODE, mode.id)
        putFloat(KEY_TARGET_LUFS, ReplayGainCalculator.normalizeTargetLufs(targetLoudnessLufs))
        putFloat(KEY_PREAMP_TAGS, ReplayGainCalculator.normalizePreampDb(preampWithTagsDb))
        putFloat(KEY_PREAMP_UNTAGGED, ReplayGainCalculator.normalizePreampDb(preampWithoutTagsDb))
        putBoolean(KEY_PREVENT_CLIPPING, preventClipping)
        putBoolean(KEY_ADAPTIVE, adaptiveLoudnessEnabled)
    }

    fun settingsFromBundle(bundle: Bundle?): ReplayGainSettings? {
        if (bundle == null || !bundle.containsKey(KEY_ENABLED)) return null
        return ReplayGainSettings(
            enabled = bundle.getBoolean(KEY_ENABLED, true),
            mode = ReplayGainMode.fromId(bundle.getString(KEY_MODE)),
            targetLoudnessLufs = ReplayGainCalculator.normalizeTargetLufs(
                bundle.getFloat(KEY_TARGET_LUFS, -16.0f)
            ),
            preampWithTagsDb = ReplayGainCalculator.normalizePreampDb(
                bundle.getFloat(KEY_PREAMP_TAGS, 0f)
            ),
            preampWithoutTagsDb = ReplayGainCalculator.normalizePreampDb(
                bundle.getFloat(KEY_PREAMP_UNTAGGED, 0f)
            ),
            preventClipping = bundle.getBoolean(KEY_PREVENT_CLIPPING, true),
            adaptiveLoudnessEnabled = bundle.getBoolean(KEY_ADAPTIVE, true)
        )
    }

    fun writeActiveStateToBundle(bundle: Bundle, state: ReplayGainActiveState) {
        bundle.putBoolean(KEY_STATE_ENABLED, state.enabled)
        bundle.putString(KEY_STATE_SOURCE, state.sourceKind.id)
        if (state.rawTagGainDb != null) {
            bundle.putFloat(KEY_STATE_RAW_TAG_DB, state.rawTagGainDb)
        } else {
            bundle.remove(KEY_STATE_RAW_TAG_DB)
        }
        if (state.trackGainDb != null) {
            bundle.putFloat(KEY_STATE_TRACK_DB, state.trackGainDb)
        } else {
            bundle.remove(KEY_STATE_TRACK_DB)
        }
        if (state.albumGainDb != null) {
            bundle.putFloat(KEY_STATE_ALBUM_DB, state.albumGainDb)
        } else {
            bundle.remove(KEY_STATE_ALBUM_DB)
        }
        if (state.peakLinear != null) {
            bundle.putFloat(KEY_STATE_PEAK, state.peakLinear)
        } else {
            bundle.remove(KEY_STATE_PEAK)
        }
        bundle.putFloat(KEY_STATE_APPLIED_DB, state.appliedGainDb)
        if (state.estimatedLoudnessLufs != null) {
            bundle.putFloat(KEY_STATE_EST_LUFS, state.estimatedLoudnessLufs)
        } else {
            bundle.remove(KEY_STATE_EST_LUFS)
        }
        bundle.putFloat(KEY_STATE_LIMITER_DB, state.limiterAttenuationDb)
        bundle.putBoolean(KEY_STATE_CLIP_PREVENTED, state.clippingPrevented)
        bundle.putString(KEY_STATE_TRACK_KEY, state.currentTrackKey)
    }

    fun activeStateFromBundle(bundle: Bundle?): ReplayGainActiveState? {
        if (bundle == null || !bundle.containsKey(KEY_STATE_SOURCE)) return null
        return ReplayGainActiveState(
            enabled = bundle.getBoolean(KEY_STATE_ENABLED, true),
            sourceKind = ReplayGainSourceKind.fromId(bundle.getString(KEY_STATE_SOURCE)),
            rawTagGainDb = if (bundle.containsKey(KEY_STATE_RAW_TAG_DB)) bundle.getFloat(KEY_STATE_RAW_TAG_DB) else null,
            trackGainDb = if (bundle.containsKey(KEY_STATE_TRACK_DB)) bundle.getFloat(KEY_STATE_TRACK_DB) else null,
            albumGainDb = if (bundle.containsKey(KEY_STATE_ALBUM_DB)) bundle.getFloat(KEY_STATE_ALBUM_DB) else null,
            peakLinear = if (bundle.containsKey(KEY_STATE_PEAK)) bundle.getFloat(KEY_STATE_PEAK) else null,
            appliedGainDb = bundle.getFloat(KEY_STATE_APPLIED_DB, 0f),
            estimatedLoudnessLufs = if (bundle.containsKey(KEY_STATE_EST_LUFS)) bundle.getFloat(KEY_STATE_EST_LUFS) else null,
            limiterAttenuationDb = bundle.getFloat(KEY_STATE_LIMITER_DB, 0f),
            clippingPrevented = bundle.getBoolean(KEY_STATE_CLIP_PREVENTED, false),
            currentTrackKey = bundle.getString(KEY_STATE_TRACK_KEY).orEmpty()
        )
    }
}
