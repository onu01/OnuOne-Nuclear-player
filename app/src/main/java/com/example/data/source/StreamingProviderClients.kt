package com.example.data.source

import android.util.Base64
import android.util.Log
import com.example.BuildConfig
import com.example.model.MusicSource
import com.example.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

internal class StreamingProviderClients(
    private val client: OkHttpClient,
    private val getJsonString: (String) -> String?
) {

    private val ytmResolver by lazy {
        YouTubeStreamResolver(client = client, getJsonString = getJsonString)
    }

    @Volatile
    private var spotifyAccessToken: String? = null

    @Volatile
    private var spotifyTokenExpiresAtMs: Long = 0L

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun decode(value: String): String =
        try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }

    // region YouTube Music (InnerTube + Piped + Invidious)

    suspend fun searchYouTubeMusic(query: String, limit: Int = 15): List<Track> =
        ytmResolver.searchYouTubeMusic(query, limit)

    suspend fun fetchYouTubeMusicTrending(genre: String? = null, limit: Int = 15): List<Track> =
        ytmResolver.fetchYouTubeMusicTrending(genre, limit)

    suspend fun resolveYouTubeMusicStream(videoId: String): ResolvedYouTubeStream? =
        ytmResolver.resolveYouTubeMusicStream(videoId)

    suspend fun fetchRelatedYouTubeMusic(videoId: String, limit: Int = 12): List<Track> =
        ytmResolver.fetchRelatedYouTubeMusic(videoId, limit)

    // endregion

    // region Spotify Web API + Multi-Source Stream Matching

    private fun getSpotifyAccessToken(): String? {
        if (!MusicSource.SPOTIFY.isConfigured()) return null
        val now = System.currentTimeMillis()
        spotifyAccessToken?.let { token ->
            if (now < spotifyTokenExpiresAtMs - 30_000L) return token
        }
        return try {
            val credentials = "${BuildConfig.SPOTIFY_CLIENT_ID}:${BuildConfig.SPOTIFY_CLIENT_SECRET}"
            val basicAuth = Base64.encodeToString(credentials.toByteArray(), Base64.NO_WRAP)
            val body = FormBody.Builder()
                .add("grant_type", "client_credentials")
                .build()
            val request = Request.Builder()
                .url("https://accounts.spotify.com/api/token")
                .header("Authorization", "Basic $basicAuth")
                .post(body)
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Spotify token HTTP ${response.code}")
                    return null
                }
                val raw = response.body?.string() ?: return null
                val json = JSONObject(raw)
                val token = json.optString("access_token").ifBlank { return null }
                val expiresInSec = json.optLong("expires_in", 3600L)
                spotifyAccessToken = token
                spotifyTokenExpiresAtMs = now + expiresInSec * 1000L
                token
            }
        } catch (e: Exception) {
            Log.w(TAG, "Spotify token acquisition failed", e)
            null
        }
    }

    suspend fun searchSpotify(query: String, limit: Int = 15): List<Track> =
        withContext(Dispatchers.IO) {
            if (!MusicSource.SPOTIFY.isConfigured() || query.isBlank()) {
                return@withContext emptyList()
            }
            val token = getSpotifyAccessToken() ?: return@withContext emptyList()
            try {
                val url = "https://api.spotify.com/v1/search?q=${encode(query)}&type=track&limit=$limit"
                val request = Request.Builder()
                    .url(url)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .build()
                val raw = client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        Log.w(TAG, "Spotify search HTTP ${response.code}")
                        return@withContext emptyList()
                    }
                    response.body?.string()
                } ?: return@withContext emptyList()

                val items = JSONObject(raw)
                    .optJSONObject("tracks")
                    ?.optJSONArray("items")
                    ?: return@withContext emptyList()

                val tracks = mutableListOf<Track>()
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val id = item.optString("id").ifBlank { continue }
                    val title = item.optString("name").ifBlank { continue }
                    val artistsArr = item.optJSONArray("artists")
                    val artist = if (artistsArr != null && artistsArr.length() > 0) {
                        (0 until artistsArr.length())
                            .mapNotNull { idx -> artistsArr.optJSONObject(idx)?.optString("name")?.takeIf { it.isNotBlank() } }
                            .joinToString(", ")
                            .ifBlank { "Spotify Artist" }
                    } else {
                        "Spotify Artist"
                    }
                    val albumObj = item.optJSONObject("album")
                    val albumName = albumObj?.optString("name").orEmpty()
                    val artwork = albumObj?.optJSONArray("images")
                        ?.optJSONObject(0)
                        ?.optString("url")
                        ?.takeIf { it.startsWith("https://") }
                        .orEmpty()
                    val durationSec = (item.optLong("duration_ms", 0L) / 1000L).toInt().coerceAtLeast(0)
                    val previewUrl = item.optString("preview_url")
                        .takeIf { it.startsWith("https://") }
                        .orEmpty()
                    val matchQuery = "$title $artist"
                    tracks.add(
                        Track(
                            trackKey = Track.buildTrackKey(MusicSource.SPOTIFY, id),
                            source = MusicSource.SPOTIFY,
                            sourceTrackId = id,
                            title = title,
                            artist = artist,
                            album = albumName.ifBlank { "Spotify" },
                            artworkUrl = artwork,
                            streamUrl = "${MusicSourceApi.SPOTIFY_META_SCHEME}${encode(matchQuery)}|${encode(previewUrl)}",
                            durationSec = durationSec,
                            liveStream = false,
                            bitrateLabel = "Catalog + Match"
                        )
                    )
                }
                tracks
            } catch (e: Exception) {
                Log.w(TAG, "Spotify search failed", e)
                emptyList()
            }
        }

    suspend fun resolveSpotifyTrack(
        track: Track,
        searchAudiusFallback: suspend (String, Int) -> List<Track>
    ): Track = withContext(Dispatchers.IO) {
        val rawPayload = track.streamUrl.removePrefix(MusicSourceApi.SPOTIFY_META_SCHEME)
        val parts = rawPayload.split("|", limit = 2)
        val matchQuery = decode(parts.getOrNull(0).orEmpty()).ifBlank {
            "${track.title} ${track.artist}"
        }
        val previewUrl = decode(parts.getOrNull(1).orEmpty())

        // Match full audio via YouTube Music relay first (Nuclear-style multi-source resolution)
        val ytmMatches = searchYouTubeMusic(matchQuery, limit = 3)
        for (candidate in ytmMatches) {
            val videoId = candidate.sourceTrackId
            val resolved = resolveYouTubeMusicStream(videoId)
            if (resolved != null && resolved.url.startsWith("http")) {
                return@withContext track.copy(
                    streamUrl = resolved.url,
                    durationSec = track.durationSec.takeIf { it > 0 } ?: resolved.durationSec,
                    bitrateLabel = if (resolved.isHls) "Matched HLS Audio" else "Matched Full Stream"
                )
            }
        }

        // Secondary fallback: Audius match
        val audiusMatch = searchAudiusFallback(matchQuery, 2).firstOrNull()
        if (audiusMatch != null && audiusMatch.streamUrl.startsWith("https://")) {
            return@withContext track.copy(
                streamUrl = audiusMatch.streamUrl,
                bitrateLabel = "Audius Match"
            )
        }

        // Tertiary fallback: Spotify 30s preview URL if provided
        if (previewUrl.startsWith("https://")) {
            return@withContext track.copy(
                streamUrl = previewUrl,
                durationSec = 30,
                bitrateLabel = "30s Preview"
            )
        }

        track
    }

    // endregion

    companion object {
        private const val TAG = "StreamingClients"
    }
}
