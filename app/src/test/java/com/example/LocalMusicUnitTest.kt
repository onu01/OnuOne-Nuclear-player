package com.example

import com.example.model.EndlessRadioPlanner
import com.example.model.LocalAudioFormat
import com.example.model.LocalAudioMetadataHelper
import com.example.model.MusicSource
import com.example.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMusicUnitTest {

    private fun localTrack(
        id: String,
        title: String,
        artist: String = "Local Artist",
        album: String = "Local Album",
        durationSec: Int = 215,
        bitrateLabel: String = "MP3 • 320 kbps",
        genre: String = "Electronic"
    ): Track = Track(
        trackKey = Track.buildTrackKey(MusicSource.LOCAL, id),
        source = MusicSource.LOCAL,
        sourceTrackId = id,
        title = title,
        artist = artist,
        album = album,
        streamUrl = "content://media/external/audio/media/$id",
        durationSec = durationSec,
        liveStream = false,
        genre = genre,
        bitrateLabel = bitrateLabel
    )

    @Test
    fun `detectAudioFormat accepts mp3 and flac and rejects non-target extensions`() {
        assertEquals(LocalAudioFormat.MP3, LocalAudioMetadataHelper.detectAudioFormat("song.mp3", null))
        assertEquals(LocalAudioFormat.MP3, LocalAudioMetadataHelper.detectAudioFormat("SONG.MP3", "application/octet-stream"))
        assertEquals(LocalAudioFormat.MP3, LocalAudioMetadataHelper.detectAudioFormat("audio_stream", "audio/mpeg; charset=utf-8"))

        assertEquals(LocalAudioFormat.FLAC, LocalAudioMetadataHelper.detectAudioFormat("lossless_master.flac", null))
        assertEquals(LocalAudioFormat.FLAC, LocalAudioMetadataHelper.detectAudioFormat("track", "audio/x-flac"))

        assertNull(LocalAudioMetadataHelper.detectAudioFormat("voice_note.m4a", "audio/mp4"))
        assertNull(LocalAudioMetadataHelper.detectAudioFormat("sfx.wav", "audio/wav"))
        assertNull(LocalAudioMetadataHelper.detectAudioFormat("ringtone.ogg", "audio/ogg"))
        assertNull(LocalAudioMetadataHelper.detectAudioFormat("clip.aac", "audio/aac"))
    }

    @Test
    fun `cleanFallbackTitle and cleanArtist handle missing or unknown metadata`() {
        assertEquals("Midnight Skyline", LocalAudioMetadataHelper.cleanFallbackTitle("midnight_file.mp3", "Midnight Skyline"))
        assertEquals("midnight skyline", LocalAudioMetadataHelper.cleanFallbackTitle("midnight_skyline.flac", "<unknown>"))
        assertEquals("Untitled Audio", LocalAudioMetadataHelper.cleanFallbackTitle("", null))

        assertEquals("Unknown Artist", LocalAudioMetadataHelper.cleanArtist(null))
        assertEquals("Unknown Artist", LocalAudioMetadataHelper.cleanArtist("<unknown>"))
        assertEquals("Miles Davis", LocalAudioMetadataHelper.cleanArtist("  Miles Davis  "))
    }

    @Test
    fun `formatBitrateBadge displays format and kbps`() {
        assertEquals("MP3 • 320 kbps", LocalAudioMetadataHelper.formatBitrateBadge(LocalAudioFormat.MP3, 320_000))
        assertEquals("FLAC • 980 kbps", LocalAudioMetadataHelper.formatBitrateBadge(LocalAudioFormat.FLAC, 980_000))
        assertEquals("FLAC", LocalAudioMetadataHelper.formatBitrateBadge(LocalAudioFormat.FLAC, 0))
        assertEquals("MP3", LocalAudioMetadataHelper.formatBitrateBadge(LocalAudioFormat.MP3, null))
    }

    @Test
    fun `filterLocalTracks supports query matching and format filters`() {
        val t1 = localTrack("1", "Dhaka Midnight", "Artcell", "Oniket", bitrateLabel = "FLAC • 1020 kbps", genre = "Rock")
        val t2 = localTrack("2", "Neon Highway", "Kavinsky", "OutRun", bitrateLabel = "MP3 • 320 kbps", genre = "Synthwave")
        val t3 = localTrack("3", "Acoustic Morning", "Tahsan", "Ichchhe", bitrateLabel = "MP3 • 192 kbps", genre = "Acoustic")
        val all = listOf(t1, t2, t3)

        assertEquals(listOf(t1), LocalAudioMetadataHelper.filterLocalTracks(all, "", LocalAudioFormat.FLAC))
        assertEquals(listOf(t2, t3), LocalAudioMetadataHelper.filterLocalTracks(all, "", LocalAudioFormat.MP3))
        assertEquals(listOf(t1), LocalAudioMetadataHelper.filterLocalTracks(all, "artcell", null))
        assertEquals(listOf(t2), LocalAudioMetadataHelper.filterLocalTracks(all, "synthwave", LocalAudioFormat.MP3))
        assertTrue(LocalAudioMetadataHelper.filterLocalTracks(all, "synthwave", LocalAudioFormat.FLAC).isEmpty())
    }

    @Test
    fun `deduplicateLocalTracks merges identical MediaStore and SAF entries while keeping distinct formats`() {
        val msMp3 = localTrack("ms_10", "Aurora Drift", "M83", durationSec = 240, bitrateLabel = "MP3 • 320 kbps")
        val safMp3 = localTrack("saf_10", "Aurora Drift ", "m83", durationSec = 240, bitrateLabel = "MP3")
        val safFlac = localTrack("saf_11", "Aurora Drift", "M83", durationSec = 240, bitrateLabel = "FLAC • 960 kbps")
        val other = localTrack("ms_12", "Boreal", "Tycho", durationSec = 190, bitrateLabel = "FLAC • 880 kbps")

        val deduped = LocalAudioMetadataHelper.deduplicateLocalTracks(listOf(other, msMp3, safMp3, safFlac))
        assertEquals(3, deduped.size)
        assertEquals(listOf("Aurora Drift", "Aurora Drift", "Boreal"), deduped.map { it.title })

        val (mp3Count, flacCount) = LocalAudioMetadataHelper.countFormats(deduped)
        assertEquals(1, mp3Count)
        assertEquals(2, flacCount)
    }

    @Test
    fun `MusicSource LOCAL is configured and EndlessRadio ignores format genre fallback`() {
        assertEquals(MusicSource.LOCAL, MusicSource.fromId("LOCAL"))
        assertTrue(MusicSource.LOCAL.isConfigured())

        val seed = localTrack(
            id = "99",
            title = "Clair de Lune",
            artist = "Claude Debussy",
            bitrateLabel = "FLAC • 920 kbps",
            genre = "FLAC"
        )
        val queries = EndlessRadioPlanner.buildSimilarityQueries(seed)
        assertTrue(queries.contains("Claude Debussy"))
        assertFalse(queries.any { it.equals("FLAC", ignoreCase = true) })
    }
}
