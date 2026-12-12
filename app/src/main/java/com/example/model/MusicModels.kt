package com.example.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.MessageDigest

import com.example.BuildConfig

enum class MusicSource(
    val id: String,
    val displayName: String,
    val tagline: String,
    val streamBadge: String,
    val requiresSecretKey: Boolean = false,
    val requiredSecretsLabel: String = ""
) {
    AUDIUS(
        id = "AUDIUS",
        displayName = "Audius",
        tagline = "Decentralized independent & electronic artists (full tracks)",
        streamBadge = "Full Stream"
    ),
    YOUTUBE_MUSIC(
        id = "YOUTUBE_MUSIC",
        displayName = "YouTube Music",
        tagline = "Open Piped & Invidious audio relay (full tracks)",
        streamBadge = "Full Audio"
    ),
    SPOTIFY(
        id = "SPOTIFY",
        displayName = "Spotify",
        tagline = "Spotify catalog search matched to full open audio streams",
        streamBadge = "Catalog + Match",
        requiresSecretKey = true,
        requiredSecretsLabel = "SPOTIFY_CLIENT_ID & SPOTIFY_CLIENT_SECRET"
    ),
    ARCHIVE(
        id = "ARCHIVE",
        displayName = "Internet Archive",
        tagline = "Open-license concerts, netlabels & public domain audio",
        streamBadge = "Open Archive"
    ),
    RADIO(
        id = "RADIO",
        displayName = "Radio Browser",
        tagline = "Community-curated live global internet radio stations",
        streamBadge = "Live Radio"
    ),
    ITUNES(
        id = "ITUNES",
        displayName = "iTunes Catalog",
        tagline = "Mainstream catalog metadata with 30-second AAC previews",
        streamBadge = "30s Preview"
    ),
    PODCAST(
        id = "PODCAST",
        displayName = "Podcasts",
        tagline = "Popular Bangladeshi, Indian & global podcasts via RSS",
        streamBadge = "Podcast"
    ),
    LOCAL(
        id = "LOCAL",
        displayName = "Local Files",
        tagline = "On-device MP3 & FLAC audio files indexed from storage",
        streamBadge = "MP3 / FLAC"
    );

    fun isConfigured(): Boolean = when (this) {
        SPOTIFY -> BuildConfig.SPOTIFY_CLIENT_ID.let { id ->
            id.isNotBlank() && id != "MY_SPOTIFY_CLIENT_ID"
        } && BuildConfig.SPOTIFY_CLIENT_SECRET.let { secret ->
            secret.isNotBlank() && secret != "MY_SPOTIFY_CLIENT_SECRET"
        }
        else -> true
    }

    companion object {
        fun fromId(raw: String?): MusicSource =
            entries.firstOrNull { it.id == raw || it.name == raw } ?: AUDIUS
    }
}

enum class RegionalFocus(val label: String, val countryCode: String?) {
    ALL("BD + India", null),
    BANGLADESH("Bangladesh", "BD"),
    INDIA("India", "IN")
}

data class Track(
    val trackKey: String,
    val source: MusicSource,
    val sourceTrackId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val artworkUrl: String = "",
    val streamUrl: String,
    val durationSec: Int = 0,
    val liveStream: Boolean = false,
    val genre: String = "",
    val bitrateLabel: String = ""
) {
    companion object {
        fun buildTrackKey(source: MusicSource, rawId: String): String {
            val cleaned = rawId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                .trim('_')
            val candidate = "${source.id.lowercase()}_$cleaned"
            return if (candidate.length <= 120 && candidate.matches(Regex("^[a-zA-Z0-9_\\-]+$"))) {
                candidate
            } else {
                val digest = MessageDigest.getInstance("SHA-256")
                    .digest("${source.id}:$rawId".toByteArray())
                    .joinToString("") { "%02x".format(it) }
                    .take(32)
                "${source.id.lowercase()}_$digest"
            }
        }
    }
}

data class FeaturedMix(
    val id: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String,
    val tracks: List<Track>,
    val source: MusicSource
)

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class LyricsResult(
    val syncedLines: List<LyricLine> = emptyList(),
    val plainLyrics: String = "",
    val instrumental: Boolean = false
)

@Keep
@IgnoreExtraProperties
data class FavoriteTrackDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val trackKey: String = "",
    val sourceId: String = MusicSource.AUDIUS.id,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val artworkUrl: String? = null,
    val streamUrl: String = "",
    val durationSec: Long = 0L,
    val liveStream: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toTrack(): Track = Track(
        trackKey = trackKey.ifBlank { id },
        source = MusicSource.fromId(sourceId),
        sourceTrackId = trackKey.ifBlank { id },
        title = title.ifBlank { "Untitled Track" },
        artist = artist.ifBlank { "Unknown Artist" },
        album = album.orEmpty(),
        artworkUrl = artworkUrl.orEmpty(),
        streamUrl = streamUrl,
        durationSec = durationSec.toInt().coerceAtLeast(0),
        liveStream = liveStream,
        bitrateLabel = if (liveStream) "LIVE" else MusicSource.fromId(sourceId).streamBadge
    )
}

@Keep
@IgnoreExtraProperties
data class HistoryTrackDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val trackKey: String = "",
    val sourceId: String = MusicSource.AUDIUS.id,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val artworkUrl: String? = null,
    val streamUrl: String = "",
    val durationSec: Long = 0L,
    val liveStream: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toTrack(): Track = Track(
        trackKey = trackKey.ifBlank { id },
        source = MusicSource.fromId(sourceId),
        sourceTrackId = trackKey.ifBlank { id },
        title = title.ifBlank { "Untitled Track" },
        artist = artist.ifBlank { "Unknown Artist" },
        album = album.orEmpty(),
        artworkUrl = artworkUrl.orEmpty(),
        streamUrl = streamUrl,
        durationSec = durationSec.toInt().coerceAtLeast(0),
        liveStream = liveStream,
        bitrateLabel = if (liveStream) "LIVE" else MusicSource.fromId(sourceId).streamBadge
    )
}

@Keep
@IgnoreExtraProperties
data class UserPlaylistDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String? = null,
    val coverUrl: String? = null,
    val trackCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class PlaylistTrackDoc(
    @DocumentId val id: String = "",
    val userId: String = "",
    val playlistId: String = "",
    val trackKey: String = "",
    val sourceId: String = MusicSource.AUDIUS.id,
    val title: String = "",
    val artist: String = "",
    val album: String? = null,
    val artworkUrl: String? = null,
    val streamUrl: String = "",
    val durationSec: Long = 0L,
    val liveStream: Boolean = false,
    val position: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun toTrack(): Track = Track(
        trackKey = trackKey.ifBlank { id },
        source = MusicSource.fromId(sourceId),
        sourceTrackId = trackKey.ifBlank { id },
        title = title.ifBlank { "Untitled Track" },
        artist = artist.ifBlank { "Unknown Artist" },
        album = album.orEmpty(),
        artworkUrl = artworkUrl.orEmpty(),
        streamUrl = streamUrl,
        durationSec = durationSec.toInt().coerceAtLeast(0),
        liveStream = liveStream,
        bitrateLabel = if (liveStream) "LIVE" else MusicSource.fromId(sourceId).streamBadge
    )
}
