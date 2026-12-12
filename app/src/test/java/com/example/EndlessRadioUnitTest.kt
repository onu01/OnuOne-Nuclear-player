package com.example

import com.example.model.EndlessRadioPlanner
import com.example.model.MusicSource
import com.example.model.Track
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndlessRadioUnitTest {

    private fun track(
        id: String,
        title: String,
        artist: String,
        source: MusicSource = MusicSource.AUDIUS,
        genre: String = "Electronic",
        durationSec: Int = 210,
        liveStream: Boolean = false
    ): Track = Track(
        trackKey = Track.buildTrackKey(source, id),
        source = source,
        sourceTrackId = id,
        title = title,
        artist = artist,
        streamUrl = "https://stream.example.com/$id.mp3",
        durationSec = durationSec,
        liveStream = liveStream,
        genre = genre
    )

    @Test
    fun `cleanArtistName and cleanTitleKeywords strip featured artists and video tags`() {
        assertEquals("Arijit Singh", EndlessRadioPlanner.cleanArtistName("Arijit Singh feat. Shreya Ghoshal"))
        assertEquals("Tahsan", EndlessRadioPlanner.cleanArtistName("Tahsan - Topic"))
        assertEquals("Midnight City", EndlessRadioPlanner.cleanTitleKeywords("Midnight City (Official Video) [HD]"))
    }

    @Test
    fun `buildSimilarityQueries generates artist, artist-genre, and tag queries`() {
        val seed = track(
            id = "s1",
            title = "Neon Horizon (Official Audio)",
            artist = "Kavinsky, Chromeo",
            genre = "Synthwave, Electronic"
        )
        val queries = EndlessRadioPlanner.buildSimilarityQueries(seed)
        assertTrue(queries.contains("Kavinsky"))
        assertTrue(queries.any { it.contains("Synthwave", ignoreCase = true) })

        val genericSeed = track(
            id = "s2",
            title = "Dhaka Monsoon Lo-Fi Chill",
            artist = "YouTube Music",
            source = MusicSource.YOUTUBE_MUSIC,
            genre = ""
        )
        val genericQueries = EndlessRadioPlanner.buildSimilarityQueries(genericSeed)
        assertTrue(genericQueries.isNotEmpty())
        assertFalse(genericQueries.any { it.equals("YouTube Music", ignoreCase = true) })
    }

    @Test
    fun `rankAndFilterCandidates excludes seed, queue, history, live streams, and cross-source dupes`() {
        val seed = track(id = "seed", title = "Starlight", artist = "Muse", genre = "Rock")
        val inQueue = track(id = "q1", title = "Hysteria", artist = "Muse", genre = "Rock")
        val played = track(id = "p1", title = "Knights", artist = "Muse", genre = "Rock")

        val candidates = listOf(
            seed,
            track(
                id = "yt_dupe",
                title = "Starlight (Official Video)",
                artist = "Muse - Topic",
                source = MusicSource.YOUTUBE_MUSIC,
                genre = "Rock"
            ),
            inQueue,
            played,
            track(
                id = "live_fm",
                title = "Rock FM Live",
                artist = "UK",
                source = MusicSource.RADIO,
                genre = "Rock",
                durationSec = 0,
                liveStream = true
            ),
            track(
                id = "pod1",
                title = "Rock History Podcast",
                artist = "Host",
                source = MusicSource.PODCAST,
                genre = "Rock",
                durationSec = 1800
            ),
            track(
                id = "good1",
                title = "Uprising",
                artist = "Muse",
                source = MusicSource.AUDIUS,
                genre = "Rock",
                durationSec = 240
            ),
            track(
                id = "good2",
                title = "Time Is Running Out",
                artist = "Royal Blood",
                source = MusicSource.YOUTUBE_MUSIC,
                genre = "Rock",
                durationSec = 220
            )
        )

        val ranked = EndlessRadioPlanner.rankAndFilterCandidates(
            seed = seed,
            candidates = candidates,
            existingQueue = listOf(seed, inQueue),
            recentlyPlayedKeys = setOf(played.trackKey),
            limit = 10
        )

        val keys = ranked.map { it.trackKey }
        assertEquals(2, ranked.size)
        assertTrue(keys.contains("audius_good1"))
        assertTrue(keys.contains("youtube_music_good2"))
        assertEquals("audius_good1", ranked.first().trackKey)
    }

    @Test
    fun `rankAndFilterCandidates enforces artist diversity cap and prefers full tracks over previews`() {
        val seed = track(id = "seed", title = "Pulse", artist = "Artist A", genre = "Ambient")
        val candidates = listOf(
            track(id = "a1", title = "One", artist = "Artist A", genre = "Ambient", durationSec = 200),
            track(id = "a2", title = "Two", artist = "Artist A", genre = "Ambient", durationSec = 210),
            track(id = "a3", title = "Three", artist = "Artist A", genre = "Ambient", durationSec = 220),
            track(id = "a4", title = "Four", artist = "Artist A", genre = "Ambient", durationSec = 230),
            track(
                id = "b_preview",
                title = "Drift Preview",
                artist = "Artist B",
                source = MusicSource.ITUNES,
                genre = "Ambient",
                durationSec = 30
            ),
            track(
                id = "b_full",
                title = "Drift Full",
                artist = "Artist B",
                source = MusicSource.AUDIUS,
                genre = "Ambient",
                durationSec = 245
            )
        )

        val ranked = EndlessRadioPlanner.rankAndFilterCandidates(
            seed = seed,
            candidates = candidates,
            existingQueue = listOf(seed),
            limit = 4,
            maxPerArtist = 2
        )

        assertEquals(4, ranked.size)
        val artistACount = ranked.count { it.artist == "Artist A" }
        assertEquals(2, artistACount)
        val idxFull = ranked.indexOfFirst { it.sourceTrackId == "b_full" }
        val idxPreview = ranked.indexOfFirst { it.sourceTrackId == "b_preview" }
        assertTrue(idxFull in 0 until idxPreview)
    }
}
