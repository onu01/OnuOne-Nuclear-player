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
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

internal class StreamingProviderClients(
    private val client: OkHttpClient,
    private val getJsonString: (String) -> String?
) {

    @Volatile
    private var cachedPipedHosts: List<String>? = null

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

    // region YouTube Music (Piped + Invidious)

    private fun getPipedHosts(): List<String> {
        cachedPipedHosts?.let { return it }
        val discovered = mutableListOf<String>()
        try {
            val raw = getJsonString("https://piped-instances.kavin.rocks/")
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val apiUrl = obj.optString("api_url").trimEnd('/')
                    if (apiUrl.startsWith("https://")) {
                        discovered.add(apiUrl)
                    }
                    if (discovered.size >= 4) break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Piped instance discovery failed, using fallbacks", e)
        }
        val combined = (discovered + DEFAULT_PIPED_HOSTS).distinct()
        if (discovered.isNotEmpty()) {
            cachedPipedHosts = combined
        }
        return combined
    }

    suspend fun searchYouTubeMusic(query: String, limit: Int = 15): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            for (host in getPipedHosts()) {
                try {
                    val url = "$host/search?q=${encode(query)}&filter=music_songs"
                    val raw = getJsonString(url) ?: continue
                    val items = JSONObject(raw).optJSONArray("items") ?: continue
                    val parsed = parsePipedSearchItems(items, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (e: Exception) {
                    Log.w(TAG, "Piped search failed on $host", e)
                }
            }
            for (host in DEFAULT_INVIDIOUS_HOSTS) {
                try {
                    val url = "$host/api/v1/search?q=${encode(query)}&type=video"
                    val raw = getJsonString(url) ?: continue
                    val arr = JSONArray(raw)
                    val parsed = parseInvidiousItems(arr, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (e: Exception) {
                    Log.w(TAG, "Invidious search failed on $host", e)
                }
            }
            emptyList()
        }

    suspend fun fetchYouTubeMusicTrending(genre: String? = null, limit: Int = 15): List<Track> =
        withContext(Dispatchers.IO) {
            if (!genre.isNullOrBlank() && genre != "All") {
                return@withContext searchYouTubeMusic("$genre music", limit)
            }
            for (host in getPipedHosts()) {
                try {
                    val raw = getJsonString("$host/trending?region=US") ?: continue
                    val arr = JSONArray(raw)
                    val parsed = parsePipedSearchItems(arr, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (e: Exception) {
                    Log.w(TAG, "Piped trending failed on $host", e)
                }
            }
            searchYouTubeMusic("top hits electronic indie", limit)
        }

    private fun parsePipedSearchItems(items: JSONArray, limit: Int): List<Track> {
        val tracks = mutableListOf<Track>()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val rawUrl = obj.optString("url")
            val videoId = rawUrl.substringAfter("v=", "").substringBefore("&").ifBlank {
                rawUrl.substringAfterLast("/").substringBefore("?").ifBlank { continue }
            }
            if (videoId.length < 6) continue
            val title = obj.optString("title").ifBlank { continue }
            val uploader = obj.optString("uploaderName").ifBlank { "YouTube Music" }
            val thumbnail = obj.optString("thumbnail").takeIf { it.startsWith("https://") }.orEmpty()
            val duration = obj.optInt("duration", 0).coerceAtLeast(0)
            if (duration in 1..15) continue
            tracks.add(
                Track(
                    trackKey = Track.buildTrackKey(MusicSource.YOUTUBE_MUSIC, videoId),
                    source = MusicSource.YOUTUBE_MUSIC,
                    sourceTrackId = videoId,
                    title = title,
                    artist = uploader,
                    album = "YouTube Music",
                    artworkUrl = thumbnail,
                    streamUrl = "${MusicSourceApi.YTM_META_SCHEME}$videoId",
                    durationSec = duration,
                    liveStream = false,
                    bitrateLabel = "Full Audio"
                )
            )
            if (tracks.size >= limit) break
        }
        return tracks
    }

    private fun parseInvidiousItems(items: JSONArray, limit: Int): List<Track> {
        val tracks = mutableListOf<Track>()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val videoId = obj.optString("videoId").ifBlank { continue }
            val title = obj.optString("title").ifBlank { continue }
            val author = obj.optString("author").ifBlank { "YouTube Music" }
            val duration = obj.optInt("lengthSeconds", 0).coerceAtLeast(0)
            val thumbs = obj.optJSONArray("videoThumbnails")
            val art = thumbs?.optJSONObject(0)?.optString("url")
                ?.takeIf { it.startsWith("https://") }
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
            tracks.add(
                Track(
                    trackKey = Track.buildTrackKey(MusicSource.YOUTUBE_MUSIC, videoId),
                    source = MusicSource.YOUTUBE_MUSIC,
                    sourceTrackId = videoId,
                    title = title,
                    artist = author,
                    album = "YouTube Music",
                    artworkUrl = art,
                    streamUrl = "${MusicSourceApi.YTM_META_SCHEME}$videoId",
                    durationSec = duration,
                    liveStream = false,
                    bitrateLabel = "Full Audio"
                )
            )
            if (tracks.size >= limit) break
        }
        return tracks
    }

    suspend fun resolveYouTubeMusicStream(videoId: String): Pair<String, Int>? =
        withContext(Dispatchers.IO) {
            for (host in getPipedHosts()) {
                try {
                    val raw = getJsonString("$host/streams/$videoId") ?: continue
                    val root = JSONObject(raw)
                    val duration = root.optInt("duration", 0).coerceAtLeast(0)
                    val audioStreams = root.optJSONArray("audioStreams") ?: continue
                    val bestUrl = pickBestAudioStreamUrl(audioStreams, urlKey = "url", mimeKey = "mimeType")
                    if (bestUrl != null) return@withContext bestUrl to duration
                } catch (e: Exception) {
                    Log.w(TAG, "Piped stream resolve failed on $host for $videoId", e)
                }
            }
            for (host in DEFAULT_INVIDIOUS_HOSTS) {
                try {
                    val raw = getJsonString("$host/api/v1/videos/$videoId") ?: continue
                    val root = JSONObject(raw)
                    val duration = root.optInt("lengthSeconds", 0).coerceAtLeast(0)
                    val formats = root.optJSONArray("adaptiveFormats") ?: continue
                    val bestUrl = pickBestAudioStreamUrl(formats, urlKey = "url", mimeKey = "type")
                    if (bestUrl != null) return@withContext bestUrl to duration
                } catch (e: Exception) {
                    Log.w(TAG, "Invidious stream resolve failed on $host for $videoId", e)
                }
            }
            null
        }

    suspend fun fetchRelatedYouTubeMusic(videoId: String, limit: Int = 12): List<Track> =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank()) return@withContext emptyList()
            for (host in getPipedHosts()) {
                try {
                    val raw = getJsonString("$host/streams/$videoId") ?: continue
                    val related = JSONObject(raw).optJSONArray("relatedStreams") ?: continue
                    val parsed = parsePipedSearchItems(related, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (e: Exception) {
                    Log.w(TAG, "Piped relatedStreams failed on $host for $videoId", e)
                }
            }
            for (host in DEFAULT_INVIDIOUS_HOSTS) {
                try {
                    val raw = getJsonString("$host/api/v1/videos/$videoId") ?: continue
                    val recommended = JSONObject(raw).optJSONArray("recommendedVideos") ?: continue
                    val parsed = parseInvidiousItems(recommended, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (e: Exception) {
                    Log.w(TAG, "Invidious recommendedVideos failed on $host for $videoId", e)
                }
            }
            emptyList()
        }

    private fun pickBestAudioStreamUrl(
        array: JSONArray,
        urlKey: String,
        mimeKey: String
    ): String? {
        var bestMp4Url: String? = null
        var bestMp4Bitrate = -1
        var fallbackUrl: String? = null
        var fallbackBitrate = -1
        for (i in 0 until array.length()) {
            val stream = array.optJSONObject(i) ?: continue
            val url = stream.optString(urlKey)
            if (!url.startsWith("https://")) continue
            val mime = stream.optString(mimeKey)
            if (!mime.contains("audio", ignoreCase = true)) continue
            val bitrate = stream.optInt("bitrate", 0)
            if (mime.contains("mp4", ignoreCase = true) || mime.contains("m4a", ignoreCase = true)) {
                if (bitrate >= bestMp4Bitrate) {
                    bestMp4Bitrate = bitrate
                    bestMp4Url = url
                }
            } else if (bitrate >= fallbackBitrate) {
                fallbackBitrate = bitrate
                fallbackUrl = url
            }
        }
        return bestMp4Url ?: fallbackUrl
    }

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
            if (resolved != null && resolved.first.startsWith("https://")) {
                return@withContext track.copy(
                    streamUrl = resolved.first,
                    durationSec = track.durationSec.takeIf { it > 0 } ?: resolved.second,
                    bitrateLabel = "Matched Full Stream"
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

        private val DEFAULT_PIPED_HOSTS = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.tokhmi.xyz",
            "https://api.piped.private.coffee",
            "https://pipedapi.adminforge.de"
        )

        private val DEFAULT_INVIDIOUS_HOSTS = listOf(
            "https://invidious.nerdvpn.de",
            "https://yewtu.be",
            "https://invidious.privacyredirect.com"
        )
    }
}
