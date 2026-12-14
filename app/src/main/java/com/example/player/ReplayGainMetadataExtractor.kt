package com.example.player

import androidx.annotation.OptIn
import androidx.media3.common.Metadata
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.container.MdtaMetadataEntry
import androidx.media3.extractor.metadata.id3.CommentFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.example.model.ReplayGainCalculator
import com.example.model.ReplayGainTagMetadata

/**
 * Extracts ReplayGain and EBU R128 metadata tags from Media3 [Tracks] (ID3v2, FLAC/Ogg VorbisComment, MP4 MDTA)
 * and timed [Metadata] frames emitted during streaming or local playback.
 */
@OptIn(UnstableApi::class)
object ReplayGainMetadataExtractor {

    fun extractFromTracks(tracks: Tracks): ReplayGainTagMetadata {
        val pairs = mutableListOf<Pair<String, String>>()
        for (group in tracks.groups) {
            for (i in 0 until group.length) {
                val metadata = group.getTrackFormat(i).metadata ?: continue
                collectEntries(metadata, pairs)
            }
        }
        return if (pairs.isEmpty()) ReplayGainTagMetadata() else ReplayGainCalculator.parseTagEntries(pairs)
    }

    fun extractFromMetadata(metadata: Metadata): ReplayGainTagMetadata {
        val pairs = mutableListOf<Pair<String, String>>()
        collectEntries(metadata, pairs)
        return if (pairs.isEmpty()) ReplayGainTagMetadata() else ReplayGainCalculator.parseTagEntries(pairs)
    }

    fun merge(base: ReplayGainTagMetadata, incoming: ReplayGainTagMetadata): ReplayGainTagMetadata {
        if (incoming.isEmpty) return base
        return ReplayGainTagMetadata(
            trackGainDb = incoming.trackGainDb ?: base.trackGainDb,
            trackPeak = incoming.trackPeak ?: base.trackPeak,
            albumGainDb = incoming.albumGainDb ?: base.albumGainDb,
            albumPeak = incoming.albumPeak ?: base.albumPeak
        )
    }

    private fun collectEntries(metadata: Metadata, out: MutableList<Pair<String, String>>) {
        for (i in 0 until metadata.length()) {
            when (val entry = metadata[i]) {
                is VorbisComment -> {
                    out.add(entry.key to entry.value)
                }
                is TextInformationFrame -> {
                    val value = entry.values.firstOrNull().orEmpty()
                    if (entry.id.equals("TXXX", ignoreCase = true) && !entry.description.isNullOrBlank()) {
                        out.add(entry.description!! to value)
                    } else if (entry.id.contains("REPLAYGAIN", ignoreCase = true) ||
                        entry.id.contains("R128", ignoreCase = true)
                    ) {
                        out.add(entry.id to value)
                    }
                }
                is MdtaMetadataEntry -> {
                    val strValue = entry.value.toString(Charsets.UTF_8)
                    out.add(entry.key to strValue)
                }
                is CommentFrame -> {
                    if (entry.description.contains("REPLAYGAIN", ignoreCase = true) ||
                        entry.description.contains("R128", ignoreCase = true)
                    ) {
                        out.add(entry.description to entry.text)
                    }
                }
            }
        }
    }
}
