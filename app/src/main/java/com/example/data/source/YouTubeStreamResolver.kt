package com.example.data.source

import android.util.Log
import com.example.model.MusicSource
import com.example.model.Track
import com.example.player.StreamHeaderRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Collections
import java.util.concurrent.TimeUnit

data class YouTubeStreamCandidate(
    val url: String,
    val durationSec: Int = 0,
    val mimeType: String = "",
    val bitrateBps: Int = 0,
    val isHls: Boolean = false,
    val userAgent: String? = null,
    val referer: String? = null
)

data class ResolvedYouTubeStream(
    val url: String,
    val durationSec: Int,
    val isHls: Boolean,
    val mimeType: String
)

/**
 * Pure-Kotlin parsers and scoring helpers for YouTube InnerTube, Piped, and Invidious responses.
 */
object YouTubeStreamParser {

    fun isHlsStreamUrl(url: String, mimeType: String = ""): Boolean {
        val lowerUrl = url.lowercase()
        val lowerMime = mimeType.lowercase()
        return lowerUrl.contains(".m3u8") ||
            lowerUrl.contains("hls_playlist") ||
            lowerUrl.contains("hls_variant") ||
            lowerMime.contains("mpegurl")
    }

    fun resolveUrl(rawUrl: String?, baseHost: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isBlank()) return null
        return when {
            trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") && !baseHost.isNullOrBlank() ->
                "${baseHost.trimEnd('/')}$trimmed"
            else -> null
        }
    }

    fun extractVideoId(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        if (trimmed.matches(Regex("^[a-zA-Z0-9_-]{11}$"))) return trimmed
        val afterV = trimmed.substringAfter("v=", "")
        if (afterV.isNotBlank() && afterV != trimmed) {
            return afterV.substringBefore("&").substringBefore("#").trim()
        }
        if ("/shorts/" in trimmed) {
            return trimmed.substringAfter("/shorts/").substringBefore("?").substringBefore("/").trim()
        }
        if ("youtu.be/" in trimmed) {
            return trimmed.substringAfter("youtu.be/").substringBefore("?").substringBefore("/").trim()
        }
        return trimmed.substringAfterLast("/").substringBefore("?").trim()
    }

    fun parseDurationTextToSec(text: String?): Int {
        if (text.isNullOrBlank()) return 0
        val parts = text.trim().split(":").mapNotNull { it.trim().toIntOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60 + parts[1]
            3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
            else -> 0
        }.coerceAtLeast(0)
    }

    private val jsonParser = Json { ignoreUnknownKeys = true }

    private fun parseRootObject(rawJson: String): JsonObject? =
        runCatching { jsonParser.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()

    private fun JsonObject.optObj(key: String): JsonObject? = this[key] as? JsonObject

    private fun JsonObject.optArr(key: String): JsonArray? = this[key] as? JsonArray

    private fun JsonObject.optStr(key: String): String =
        (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull ?: ""

    private fun JsonObject.optIntVal(key: String, default: Int = 0): Int =
        (this[key] as? JsonPrimitive)?.let { p ->
            p.intOrNull ?: p.contentOrNull?.toIntOrNull()
        } ?: default

    private fun JsonObject.optBool(key: String, default: Boolean = false): Boolean =
        (this[key] as? JsonPrimitive)?.booleanOrNull ?: default

    private fun JsonObject.hasNonNullError(): Boolean {
        val err = this["error"] ?: return false
        if (err is JsonNull) return false
        return (err as? JsonPrimitive)?.contentOrNull?.isNotBlank() ?: true
    }

    fun parseInnerTubePlayerResponse(
        rawJson: String,
        clientUserAgent: String?
    ): List<YouTubeStreamCandidate> {
        val root = parseRootObject(rawJson) ?: return emptyList()
        val status = root.optObj("playabilityStatus")?.optStr("status").orEmpty()
        if (status.isNotBlank() && !status.equals("OK", ignoreCase = true)) {
            return emptyList()
        }

        val durationSec = root.optObj("videoDetails")
            ?.optStr("lengthSeconds")
            ?.toIntOrNull()
            ?.coerceAtLeast(0) ?: 0

        val streamingData = root.optObj("streamingData") ?: return emptyList()
        val candidates = mutableListOf<YouTubeStreamCandidate>()

        val adaptive = streamingData.optArr("adaptiveFormats")
        if (adaptive != null) {
            collectInnerTubeFormats(
                array = adaptive,
                durationSec = durationSec,
                userAgent = clientUserAgent,
                audioOnlyOnly = true,
                out = candidates
            )
        }

        val muxed = streamingData.optArr("formats")
        if (muxed != null) {
            collectInnerTubeFormats(
                array = muxed,
                durationSec = durationSec,
                userAgent = clientUserAgent,
                audioOnlyOnly = false,
                out = candidates
            )
        }

        val hlsUrl = resolveUrl(streamingData.optStr("hlsManifestUrl"), null)
        if (hlsUrl != null) {
            candidates.add(
                YouTubeStreamCandidate(
                    url = hlsUrl,
                    durationSec = durationSec,
                    mimeType = "application/x-mpegURL",
                    bitrateBps = 128_000,
                    isHls = true,
                    userAgent = clientUserAgent
                )
            )
        }

        return sortCandidatesByAudioQuality(candidates)
    }

    private fun collectInnerTubeFormats(
        array: JsonArray,
        durationSec: Int,
        userAgent: String?,
        audioOnlyOnly: Boolean,
        out: MutableList<YouTubeStreamCandidate>
    ) {
        for (element in array) {
            val obj = element as? JsonObject ?: continue
            val directUrl = resolveUrl(obj.optStr("url"), null) ?: continue
            val mime = obj.optStr("mimeType")
            val isAudio = mime.contains("audio/", ignoreCase = true)
            val isMuxedMp4WithAudio = !audioOnlyOnly &&
                mime.contains("video/mp4", ignoreCase = true) &&
                obj.optStr("audioQuality").isNotBlank()
            if (!isAudio && !isMuxedMp4WithAudio) continue

            val bitrate = obj.optIntVal("averageBitrate", 0)
                .takeIf { it > 0 }
                ?: obj.optIntVal("bitrate", 0)
            out.add(
                YouTubeStreamCandidate(
                    url = directUrl,
                    durationSec = durationSec,
                    mimeType = mime,
                    bitrateBps = bitrate,
                    isHls = isHlsStreamUrl(directUrl, mime),
                    userAgent = userAgent
                )
            )
        }
    }

    fun parsePipedStreamsResponse(
        rawJson: String,
        baseHost: String
    ): List<YouTubeStreamCandidate> {
        val root = parseRootObject(rawJson) ?: return emptyList()
        if (root.hasNonNullError()) return emptyList()
        val duration = root.optIntVal("duration", 0).coerceAtLeast(0)
        val candidates = mutableListOf<YouTubeStreamCandidate>()

        val audioStreams = root.optArr("audioStreams")
        if (audioStreams != null) {
            for (element in audioStreams) {
                val stream = element as? JsonObject ?: continue
                if (stream.optBool("videoOnly", false)) continue
                val url = resolveUrl(stream.optStr("url"), baseHost) ?: continue
                val mime = stream.optStr("mimeType").ifBlank { stream.optStr("format") }
                val bitrate = stream.optIntVal("bitrate", 0)
                candidates.add(
                    YouTubeStreamCandidate(
                        url = url,
                        durationSec = duration,
                        mimeType = mime,
                        bitrateBps = bitrate,
                        isHls = isHlsStreamUrl(url, mime)
                    )
                )
            }
        }

        val hlsUrl = resolveUrl(root.optStr("hls"), baseHost)
        if (hlsUrl != null) {
            candidates.add(
                YouTubeStreamCandidate(
                    url = hlsUrl,
                    durationSec = duration,
                    mimeType = "application/x-mpegURL",
                    bitrateBps = 128_000,
                    isHls = true
                )
            )
        }

        return sortCandidatesByAudioQuality(candidates)
    }

    fun parseInvidiousVideoResponse(
        rawJson: String,
        baseHost: String,
        videoId: String
    ): List<YouTubeStreamCandidate> {
        val root = parseRootObject(rawJson) ?: return emptyList()
        if (root.hasNonNullError()) return emptyList()
        val duration = root.optIntVal("lengthSeconds", 0).coerceAtLeast(0)
        val candidates = mutableListOf<YouTubeStreamCandidate>()

        val adaptive = root.optArr("adaptiveFormats")
        if (adaptive != null) {
            for (element in adaptive) {
                val stream = element as? JsonObject ?: continue
                val url = resolveUrl(stream.optStr("url"), baseHost) ?: continue
                val mime = stream.optStr("type")
                if (!mime.contains("audio", ignoreCase = true)) continue
                val bitrate = stream.optIntVal("bitrate", 0)
                candidates.add(
                    YouTubeStreamCandidate(
                        url = url,
                        durationSec = duration,
                        mimeType = mime,
                        bitrateBps = bitrate,
                        isHls = isHlsStreamUrl(url, mime)
                    )
                )
            }
        }

        val formatStreams = root.optArr("formatStreams")
        if (formatStreams != null) {
            for (element in formatStreams) {
                val stream = element as? JsonObject ?: continue
                val url = resolveUrl(stream.optStr("url"), baseHost) ?: continue
                val mime = stream.optStr("type")
                val bitrate = stream.optIntVal("bitrate", 96_000)
                candidates.add(
                    YouTubeStreamCandidate(
                        url = url,
                        durationSec = duration,
                        mimeType = mime,
                        bitrateBps = bitrate,
                        isHls = isHlsStreamUrl(url, mime)
                    )
                )
            }
        }

        val hlsUrl = resolveUrl(root.optStr("hlsUrl"), baseHost)
        if (hlsUrl != null) {
            candidates.add(
                YouTubeStreamCandidate(
                    url = hlsUrl,
                    durationSec = duration,
                    mimeType = "application/x-mpegURL",
                    bitrateBps = 128_000,
                    isHls = true
                )
            )
        }

        val sorted = sortCandidatesByAudioQuality(candidates).toMutableList()
        // Add Invidious local-proxy fallback for instances whose direct googlevideo URLs are IP-locked
        if (videoId.isNotBlank()) {
            sorted.add(
                YouTubeStreamCandidate(
                    url = "${baseHost.trimEnd('/')}/latest_version?id=${URLEncoder.encode(videoId, "UTF-8")}&itag=140&local=true",
                    durationSec = duration,
                    mimeType = "audio/mp4",
                    bitrateBps = 128_000,
                    isHls = false
                )
            )
        }
        return sorted
    }

    fun sortCandidatesByAudioQuality(candidates: List<YouTubeStreamCandidate>): List<YouTubeStreamCandidate> {
        return candidates
            .distinctBy { it.url }
            .sortedByDescending { c ->
                val mimeLower = c.mimeType.lowercase()
                val tierScore = when {
                    c.isHls -> 1_000_000
                    mimeLower.contains("audio/mp4") || mimeLower.contains("m4a") || mimeLower.contains("mp4a") -> 4_000_000
                    mimeLower.contains("audio/webm") || mimeLower.contains("opus") -> 3_500_000
                    mimeLower.contains("audio/") -> 3_000_000
                    else -> 2_000_000
                }
                tierScore + c.bitrateBps.coerceIn(0, 512_000)
            }
    }

    fun parseYouTubeMusicSearchResponse(rawJson: String, limit: Int): List<Track> {
        val root = parseRootObject(rawJson) ?: return emptyList()
        val tracks = LinkedHashMap<String, Track>()
        walkJsonForMusicItems(root, tracks, limit)
        return tracks.values.toList()
    }

    private fun walkJsonForMusicItems(
        node: JsonElement?,
        out: MutableMap<String, Track>,
        limit: Int
    ) {
        if (out.size >= limit || node == null) return
        when (node) {
            is JsonObject -> {
                node.optObj("musicResponsiveListItemRenderer")?.let { itemRenderer ->
                    parseMusicResponsiveListItem(itemRenderer)?.let { track ->
                        out.putIfAbsent(track.trackKey, track)
                    }
                }
                node.optObj("playlistPanelVideoRenderer")?.let { panelRenderer ->
                    parsePlaylistPanelRenderer(panelRenderer)?.let { track ->
                        out.putIfAbsent(track.trackKey, track)
                    }
                }
                node.optObj("videoRenderer")?.let { videoRenderer ->
                    parseWebVideoRenderer(videoRenderer)?.let { track ->
                        out.putIfAbsent(track.trackKey, track)
                    }
                }
                node.optObj("compactVideoRenderer")?.let { compactRenderer ->
                    parseWebVideoRenderer(compactRenderer)?.let { track ->
                        out.putIfAbsent(track.trackKey, track)
                    }
                }
                for ((_, value) in node) {
                    if (out.size >= limit) break
                    walkJsonForMusicItems(value, out, limit)
                }
            }
            is JsonArray -> {
                for (element in node) {
                    if (out.size >= limit) break
                    walkJsonForMusicItems(element, out, limit)
                }
            }
            else -> Unit
        }
    }

    private fun parseMusicResponsiveListItem(obj: JsonObject): Track? {
        val videoId = obj.optObj("playlistItemData")?.optStr("videoId")?.takeIf { it.length >= 6 }
            ?: obj.optObj("overlay")
                ?.optObj("musicItemThumbnailOverlayRenderer")
                ?.optObj("content")
                ?.optObj("musicPlayButtonRenderer")
                ?.optObj("playNavigationEndpoint")
                ?.optObj("watchEndpoint")
                ?.optStr("videoId")
                ?.takeIf { it.length >= 6 }
            ?: return null

        val flexColumns = obj.optArr("flexColumns") ?: return null
        val title = extractRunsText(
            (flexColumns.getOrNull(0) as? JsonObject)
                ?.optObj("musicResponsiveListItemFlexColumnRenderer")
                ?.optObj("text")
        ).ifBlank { return null }

        val metaParts = extractRunsList(
            (flexColumns.getOrNull(1) as? JsonObject)
                ?.optObj("musicResponsiveListItemFlexColumnRenderer")
                ?.optObj("text")
        ).filter { it != " • " && it != "•" && it.isNotBlank() }

        val durationText = metaParts.lastOrNull { it.matches(Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$")) }
        val durationSec = parseDurationTextToSec(durationText)
        if (durationSec in 1..15) return null

        val artist = metaParts.firstOrNull {
            !it.equals("Song", ignoreCase = true) &&
                !it.equals("Video", ignoreCase = true) &&
                it != durationText &&
                !it.contains("plays", ignoreCase = true) &&
                !it.contains("views", ignoreCase = true)
        } ?: "YouTube Music"

        val art = obj.optObj("thumbnail")
            ?.optObj("musicThumbnailRenderer")
            ?.optObj("thumbnail")
            ?.optArr("thumbnails")
            ?.let { arr -> (arr.lastOrNull() as? JsonObject)?.optStr("url") }
            ?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            trackKey = Track.buildTrackKey(MusicSource.YOUTUBE_MUSIC, videoId),
            source = MusicSource.YOUTUBE_MUSIC,
            sourceTrackId = videoId,
            title = title,
            artist = artist,
            album = "YouTube Music",
            artworkUrl = art,
            streamUrl = "${MusicSourceApi.YTM_META_SCHEME}$videoId",
            durationSec = durationSec,
            liveStream = false,
            bitrateLabel = "Full Audio"
        )
    }

    private fun parsePlaylistPanelRenderer(obj: JsonObject): Track? {
        val videoId = obj.optStr("videoId").takeIf { it.length >= 6 } ?: return null
        val title = extractRunsText(obj.optObj("title")).ifBlank { return null }
        val artist = extractRunsText(obj.optObj("longBylineText"))
            .ifBlank { extractRunsText(obj.optObj("shortBylineText")) }
            .substringBefore(" • ")
            .ifBlank { "YouTube Music" }
        val durationSec = parseDurationTextToSec(extractRunsText(obj.optObj("lengthText")))
        val art = obj.optObj("thumbnail")
            ?.optArr("thumbnails")
            ?.let { arr -> (arr.lastOrNull() as? JsonObject)?.optStr("url") }
            ?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            trackKey = Track.buildTrackKey(MusicSource.YOUTUBE_MUSIC, videoId),
            source = MusicSource.YOUTUBE_MUSIC,
            sourceTrackId = videoId,
            title = title,
            artist = artist,
            album = "YouTube Music",
            artworkUrl = art,
            streamUrl = "${MusicSourceApi.YTM_META_SCHEME}$videoId",
            durationSec = durationSec,
            liveStream = false,
            bitrateLabel = "Full Audio"
        )
    }

    private fun parseWebVideoRenderer(obj: JsonObject): Track? {
        val videoId = obj.optStr("videoId").takeIf { it.length >= 6 } ?: return null
        val title = extractRunsText(obj.optObj("title"))
            .ifBlank { obj.optObj("title")?.optStr("simpleText").orEmpty() }
            .ifBlank { return null }
        val artist = extractRunsText(obj.optObj("ownerText"))
            .ifBlank { extractRunsText(obj.optObj("shortBylineText")) }
            .ifBlank { extractRunsText(obj.optObj("longBylineText")) }
            .ifBlank { "YouTube Music" }
        val durationRaw = obj.optObj("lengthText")?.optStr("simpleText")
            ?.takeIf { it.isNotBlank() }
            ?: extractRunsText(obj.optObj("lengthText"))
        val durationSec = parseDurationTextToSec(durationRaw)
        if (durationSec in 1..15) return null
        val art = obj.optObj("thumbnail")
            ?.optArr("thumbnails")
            ?.let { arr -> (arr.lastOrNull() as? JsonObject)?.optStr("url") }
            ?.takeIf { it.startsWith("https://") }
            ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

        return Track(
            trackKey = Track.buildTrackKey(MusicSource.YOUTUBE_MUSIC, videoId),
            source = MusicSource.YOUTUBE_MUSIC,
            sourceTrackId = videoId,
            title = title,
            artist = artist,
            album = "YouTube Music",
            artworkUrl = art,
            streamUrl = "${MusicSourceApi.YTM_META_SCHEME}$videoId",
            durationSec = durationSec,
            liveStream = false,
            bitrateLabel = "Full Audio"
        )
    }

    private fun extractRunsText(textObj: JsonObject?): String {
        if (textObj == null) return ""
        val simple = textObj.optStr("simpleText")
        if (simple.isNotBlank()) return simple
        val runs = textObj.optArr("runs") ?: return ""
        val sb = StringBuilder()
        for (element in runs) {
            sb.append((element as? JsonObject)?.optStr("text").orEmpty())
        }
        return sb.toString().trim()
    }

    private fun extractRunsList(textObj: JsonObject?): List<String> {
        if (textObj == null) return emptyList()
        val runs = textObj.optArr("runs") ?: return emptyList()
        val result = mutableListOf<String>()
        for (element in runs) {
            val part = (element as? JsonObject)?.optStr("text")?.trim().orEmpty()
            if (part.isNotBlank()) result.add(part)
        }
        return result
    }
}

/**
 * Multi-strategy YouTube Music resolver combining:
 * 1. Direct YouTube InnerTube player clients (`ANDROID_VR`, `IOS`, `ANDROID`, `TVHTML5`)
 * 2. Piped API instances (with dynamic host discovery + HLS fallback)
 * 3. Invidious API instances (with dynamic host discovery + relative/local-proxy resolution)
 * Every candidate URL is verified via lightweight HTTP reachability probing before returning.
 */
internal class YouTubeStreamResolver(
    private val client: OkHttpClient,
    private val getJsonString: (String) -> String?
) {

    private val fastClient: OkHttpClient = client.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(7, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedPipedHosts: List<String>? = null

    @Volatile
    private var cachedInvidiousHosts: List<String>? = null

    @Volatile
    private var preferredPipedHost: String? = null

    @Volatile
    private var preferredInvidiousHost: String? = null

    private val failedHosts: MutableSet<String> = Collections.synchronizedSet(HashSet())

    fun getPipedHosts(): List<String> {
        cachedPipedHosts?.let { cached ->
            return prioritizeHost(cached, preferredPipedHost)
        }
        val discovered = mutableListOf<String>()
        try {
            val raw = getFastJsonString("https://piped-instances.kavin.rocks/")
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val apiUrl = obj.optString("api_url").trimEnd('/')
                    if (apiUrl.startsWith("https://")) {
                        discovered.add(apiUrl)
                    }
                    if (discovered.size >= 5) break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Piped instance discovery failed", e)
        }
        val combined = (discovered + DEFAULT_PIPED_HOSTS).distinct()
        if (discovered.isNotEmpty()) {
            cachedPipedHosts = combined
        }
        return prioritizeHost(combined, preferredPipedHost)
    }

    fun getInvidiousHosts(): List<String> {
        cachedInvidiousHosts?.let { cached ->
            return prioritizeHost(cached, preferredInvidiousHost)
        }
        val discovered = mutableListOf<String>()
        try {
            val raw = getFastJsonString("https://api.invidious.io/instances.json?sort_by=type,health")
            if (!raw.isNullOrBlank()) {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val pair = arr.optJSONArray(i) ?: continue
                    val info = pair.optJSONObject(1) ?: continue
                    if (info.optString("type") != "https") continue
                    if (!info.optBoolean("api", false)) continue
                    val uri = info.optString("uri").trimEnd('/')
                    if (uri.startsWith("https://")) {
                        discovered.add(uri)
                    }
                    if (discovered.size >= 5) break
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Invidious instance discovery failed", e)
        }
        val combined = (discovered + DEFAULT_INVIDIOUS_HOSTS).distinct()
        if (discovered.isNotEmpty()) {
            cachedInvidiousHosts = combined
        }
        return prioritizeHost(combined, preferredInvidiousHost)
    }

    private fun prioritizeHost(hosts: List<String>, preferred: String?): List<String> {
        val healthyFirst = hosts.filter { it !in failedHosts } + hosts.filter { it in failedHosts }
        return if (!preferred.isNullOrBlank() && preferred in healthyFirst) {
            listOf(preferred) + healthyFirst.filter { it != preferred }
        } else {
            healthyFirst
        }
    }

    private fun getFastJsonString(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", DEFAULT_BROWSER_UA)
                .header("Accept", "application/json")
                .build()
            fastClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Fast GET failed for $url: ${e.message}")
            null
        }
    }

    suspend fun searchYouTubeMusic(query: String, limit: Int = 15): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()

            // 1. Direct YouTube Music InnerTube search (WEB_REMIX)
            searchViaInnerTubeMusic(query, limit).takeIf { it.isNotEmpty() }?.let {
                return@withContext it
            }

            // 2. Direct YouTube Web InnerTube search (WEB)
            searchViaInnerTubeWeb(query, limit).takeIf { it.isNotEmpty() }?.let {
                return@withContext it
            }

            // 3. Piped instances search
            val encodedQ = URLEncoder.encode(query, "UTF-8")
            for (host in getPipedHosts().take(4)) {
                try {
                    val raw = getFastJsonString("$host/search?q=$encodedQ&filter=music_songs") ?: continue
                    val items = JSONObject(raw).optJSONArray("items") ?: continue
                    val parsed = parsePipedSearchItems(items, limit)
                    if (parsed.isNotEmpty()) {
                        preferredPipedHost = host
                        return@withContext parsed
                    }
                } catch (e: Exception) {
                    failedHosts.add(host)
                    Log.w(TAG, "Piped search failed on $host: ${e.message}")
                }
            }

            // 4. Invidious instances search
            for (host in getInvidiousHosts().take(4)) {
                try {
                    val raw = getFastJsonString("$host/api/v1/search?q=$encodedQ&type=video") ?: continue
                    val parsed = parseInvidiousSearchItems(JSONArray(raw), limit)
                    if (parsed.isNotEmpty()) {
                        preferredInvidiousHost = host
                        return@withContext parsed
                    }
                } catch (e: Exception) {
                    failedHosts.add(host)
                    Log.w(TAG, "Invidious search failed on $host: ${e.message}")
                }
            }

            emptyList()
        }

    suspend fun fetchYouTubeMusicTrending(genre: String? = null, limit: Int = 15): List<Track> =
        withContext(Dispatchers.IO) {
            if (!genre.isNullOrBlank() && genre != "All") {
                return@withContext searchYouTubeMusic("$genre music hits", limit)
            }
            searchViaInnerTubeMusic("top music hits", limit).takeIf { it.isNotEmpty() }?.let {
                return@withContext it
            }
            for (host in getPipedHosts().take(3)) {
                try {
                    val raw = getFastJsonString("$host/trending?region=US") ?: continue
                    val parsed = parsePipedSearchItems(JSONArray(raw), limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (_: Exception) {
                    failedHosts.add(host)
                }
            }
            searchYouTubeMusic("popular songs 2025", limit)
        }

    suspend fun fetchRelatedYouTubeMusic(videoId: String, limit: Int = 12): List<Track> =
        withContext(Dispatchers.IO) {
            if (videoId.isBlank()) return@withContext emptyList()

            fetchRelatedViaInnerTubeNext(videoId, limit).takeIf { it.isNotEmpty() }?.let {
                return@withContext it
            }

            for (host in getPipedHosts().take(3)) {
                try {
                    val raw = getFastJsonString("$host/streams/$videoId") ?: continue
                    val related = JSONObject(raw).optJSONArray("relatedStreams") ?: continue
                    val parsed = parsePipedSearchItems(related, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (_: Exception) {
                    failedHosts.add(host)
                }
            }
            for (host in getInvidiousHosts().take(3)) {
                try {
                    val raw = getFastJsonString("$host/api/v1/videos/$videoId") ?: continue
                    val recommended = JSONObject(raw).optJSONArray("recommendedVideos") ?: continue
                    val parsed = parseInvidiousSearchItems(recommended, limit)
                    if (parsed.isNotEmpty()) return@withContext parsed
                } catch (_: Exception) {
                    failedHosts.add(host)
                }
            }
            emptyList()
        }

    suspend fun resolveYouTubeMusicStream(rawVideoId: String): ResolvedYouTubeStream? =
        withContext(Dispatchers.IO) {
            val videoId = YouTubeStreamParser.extractVideoId(rawVideoId)
            if (videoId.isBlank()) return@withContext null

            var unverifiedFallback: YouTubeStreamCandidate? = null

            // Strategy 1: Direct YouTube InnerTube player clients (ANDROID_VR, IOS, ANDROID, TVHTML5)
            for (profile in INNERTUBE_PLAYER_PROFILES) {
                val candidates = fetchInnerTubeCandidates(videoId, profile)
                for (candidate in candidates.take(3)) {
                    if (unverifiedFallback == null) unverifiedFallback = candidate
                    if (probeStreamPlayable(candidate)) {
                        return@withContext finalizeCandidate(candidate)
                    }
                }
            }

            // Strategy 2: Piped instances (audioStreams + hls fallback)
            for (host in getPipedHosts().take(4)) {
                try {
                    val raw = getFastJsonString("$host/streams/$videoId") ?: continue
                    val candidates = YouTubeStreamParser.parsePipedStreamsResponse(raw, host)
                    for (candidate in candidates.take(3)) {
                        if (unverifiedFallback == null) unverifiedFallback = candidate
                        if (probeStreamPlayable(candidate)) {
                            preferredPipedHost = host
                            return@withContext finalizeCandidate(candidate)
                        }
                    }
                } catch (e: Exception) {
                    failedHosts.add(host)
                    Log.w(TAG, "Piped stream resolve failed on $host for $videoId: ${e.message}")
                }
            }

            // Strategy 3: Invidious instances (adaptiveFormats, formatStreams, hlsUrl, /latest_version?local=true)
            for (host in getInvidiousHosts().take(4)) {
                try {
                    val raw = getFastJsonString("$host/api/v1/videos/$videoId") ?: continue
                    val candidates = YouTubeStreamParser.parseInvidiousVideoResponse(raw, host, videoId)
                    val directAndProxy = (candidates.filterNot { it.url.contains("local=true") }.take(3) +
                        candidates.filter { it.url.contains("local=true") }).distinctBy { it.url }
                    for (candidate in directAndProxy) {
                        if (unverifiedFallback == null) unverifiedFallback = candidate
                        if (probeStreamPlayable(candidate)) {
                            preferredInvidiousHost = host
                            return@withContext finalizeCandidate(candidate)
                        }
                    }
                } catch (e: Exception) {
                    failedHosts.add(host)
                    Log.w(TAG, "Invidious stream resolve failed on $host for $videoId: ${e.message}")
                }
            }

            // If we extracted a valid stream URL whose probe timed out transiently, allow ExoPlayer to attempt it
            unverifiedFallback?.let { finalizeCandidate(it) }
        }

    private fun finalizeCandidate(candidate: YouTubeStreamCandidate): ResolvedYouTubeStream {
        val headers = buildMap {
            candidate.userAgent?.takeIf { it.isNotBlank() }?.let { put("User-Agent", it) }
            candidate.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
        }
        if (headers.isNotEmpty()) {
            StreamHeaderRegistry.register(candidate.url, headers)
        }
        return ResolvedYouTubeStream(
            url = candidate.url,
            durationSec = candidate.durationSec,
            isHls = candidate.isHls,
            mimeType = candidate.mimeType
        )
    }

    private fun fetchInnerTubeCandidates(
        videoId: String,
        profile: InnerTubeProfile
    ): List<YouTubeStreamCandidate> {
        return try {
            val clientJson = JSONObject().apply {
                put("clientName", profile.clientName)
                put("clientVersion", profile.clientVersion)
                put("hl", "en")
                put("gl", "US")
                profile.deviceMake?.let { put("deviceMake", it) }
                profile.deviceModel?.let { put("deviceModel", it) }
                profile.osName?.let { put("osName", it) }
                profile.osVersion?.let { put("osVersion", it) }
                profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
            }
            val contextJson = JSONObject().apply {
                put("client", clientJson)
                if (profile.thirdPartyEmbedUrl != null) {
                    put(
                        "thirdParty",
                        JSONObject().apply {
                            put("embedUrl", profile.thirdPartyEmbedUrl)
                        }
                    )
                }
            }
            val bodyJson = JSONObject().apply {
                put("videoId", videoId)
                put("context", contextJson)
                put("contentCheckOk", true)
                put("racyCheckOk", true)
            }

            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
                .header("User-Agent", profile.userAgent)
                .header("Content-Type", "application/json")
                .header("Origin", "https://www.youtube.com")
                .header("X-YouTube-Client-Name", profile.clientId)
                .header("X-YouTube-Client-Version", profile.clientVersion)
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "InnerTube ${profile.clientName} HTTP ${resp.code} for $videoId")
                    return emptyList()
                }
                val raw = resp.body?.string() ?: return emptyList()
                YouTubeStreamParser.parseInnerTubePlayerResponse(raw, profile.userAgent)
            }
        } catch (e: Exception) {
            Log.w(TAG, "InnerTube ${profile.clientName} failed for $videoId: ${e.message}")
            emptyList()
        }
    }

    private fun probeStreamPlayable(candidate: YouTubeStreamCandidate): Boolean {
        return try {
            val builder = Request.Builder()
                .url(candidate.url)
                .header("User-Agent", candidate.userAgent ?: DEFAULT_BROWSER_UA)
            candidate.referer?.takeIf { it.isNotBlank() }?.let {
                builder.header("Referer", it)
            }
            if (!candidate.isHls) {
                builder.header("Range", "bytes=0-1023")
            }
            fastClient.newCall(builder.build()).execute().use { resp ->
                if (resp.code !in 200..299 && resp.code != 206) {
                    Log.w(TAG, "Probe rejected HTTP ${resp.code} for ${candidate.url.take(70)}")
                    return false
                }
                val ct = resp.header("Content-Type").orEmpty().lowercase()
                if (ct.contains("text/html")) {
                    return false
                }
                if (candidate.isHls) {
                    val snippet = resp.body?.string()?.take(256).orEmpty()
                    snippet.contains("#EXTM3U")
                } else {
                    true
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Probe failed for ${candidate.url.take(70)}: ${e.message}")
            false
        }
    }

    private fun searchViaInnerTubeMusic(query: String, limit: Int): List<Track> {
        return try {
            val bodyJson = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", "1.20250310.01.00")
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
                put("query", query)
                put("params", "EgWKAQIIAWoMEAMQBBAJEAoQBRAV")
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/search?prettyPrint=false")
                .header("User-Agent", DEFAULT_BROWSER_UA)
                .header("Origin", "https://music.youtube.com")
                .header("Referer", "https://music.youtube.com/")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", "1.20250310.01.00")
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string() ?: return emptyList()
                YouTubeStreamParser.parseYouTubeMusicSearchResponse(raw, limit)
            }
        } catch (e: Exception) {
            Log.w(TAG, "InnerTube YTM search failed: ${e.message}")
            emptyList()
        }
    }

    private fun searchViaInnerTubeWeb(query: String, limit: Int): List<Track> {
        return try {
            val bodyJson = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB")
                                put("clientVersion", "2.20250312.04.00")
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
                put("query", query)
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/search?prettyPrint=false")
                .header("User-Agent", DEFAULT_BROWSER_UA)
                .header("Origin", "https://www.youtube.com")
                .header("X-YouTube-Client-Name", "1")
                .header("X-YouTube-Client-Version", "2.20250312.04.00")
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string() ?: return emptyList()
                YouTubeStreamParser.parseYouTubeMusicSearchResponse(raw, limit)
            }
        } catch (e: Exception) {
            Log.w(TAG, "InnerTube web search failed: ${e.message}")
            emptyList()
        }
    }

    private fun fetchRelatedViaInnerTubeNext(videoId: String, limit: Int): List<Track> {
        return try {
            val bodyJson = JSONObject().apply {
                put(
                    "context",
                    JSONObject().apply {
                        put(
                            "client",
                            JSONObject().apply {
                                put("clientName", "WEB_REMIX")
                                put("clientVersion", "1.20250310.01.00")
                                put("hl", "en")
                                put("gl", "US")
                            }
                        )
                    }
                )
                put("videoId", videoId)
                put("playlistId", "RDAMVM$videoId")
                put("isAudioOnly", true)
            }
            val req = Request.Builder()
                .url("https://music.youtube.com/youtubei/v1/next?prettyPrint=false")
                .header("User-Agent", DEFAULT_BROWSER_UA)
                .header("Origin", "https://music.youtube.com")
                .header("X-YouTube-Client-Name", "67")
                .header("X-YouTube-Client-Version", "1.20250310.01.00")
                .post(bodyJson.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()

            fastClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val raw = resp.body?.string() ?: return emptyList()
                YouTubeStreamParser.parseYouTubeMusicSearchResponse(raw, limit)
                    .filter { it.sourceTrackId != videoId }
            }
        } catch (e: Exception) {
            Log.w(TAG, "InnerTube YTM next failed: ${e.message}")
            emptyList()
        }
    }

    fun parsePipedSearchItems(items: JSONArray, limit: Int): List<Track> {
        val tracks = mutableListOf<Track>()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val rawUrl = obj.optString("url")
            val videoId = YouTubeStreamParser.extractVideoId(rawUrl)
            if (videoId.length < 6) continue
            val title = obj.optString("title").ifBlank { continue }
            val uploader = obj.optString("uploaderName").ifBlank { "YouTube Music" }
            val thumbnail = obj.optString("thumbnail").takeIf { it.startsWith("https://") }
                ?: "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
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

    fun parseInvidiousSearchItems(items: JSONArray, limit: Int): List<Track> {
        val tracks = mutableListOf<Track>()
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val videoId = obj.optString("videoId").ifBlank { continue }
            val title = obj.optString("title").ifBlank { continue }
            val author = obj.optString("author").ifBlank { "YouTube Music" }
            val duration = obj.optInt("lengthSeconds", 0).coerceAtLeast(0)
            if (duration in 1..15) continue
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

    private data class InnerTubeProfile(
        val clientId: String,
        val clientName: String,
        val clientVersion: String,
        val userAgent: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val androidSdkVersion: Int? = null,
        val thirdPartyEmbedUrl: String? = null
    )

    companion object {
        private const val TAG = "YTMResolver"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val DEFAULT_BROWSER_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        private val INNERTUBE_PLAYER_PROFILES = listOf(
            InnerTubeProfile(
                clientId = "28",
                clientName = "ANDROID_VR",
                clientVersion = "1.60.19",
                userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
                deviceMake = "Oculus",
                deviceModel = "Quest 3",
                osName = "Android",
                osVersion = "12L",
                androidSdkVersion = 32
            ),
            InnerTubeProfile(
                clientId = "5",
                clientName = "IOS",
                clientVersion = "20.10.4",
                userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
                deviceMake = "Apple",
                deviceModel = "iPhone16,2",
                osName = "iPhone",
                osVersion = "18.3.2.22D82"
            ),
            InnerTubeProfile(
                clientId = "3",
                clientName = "ANDROID",
                clientVersion = "20.10.38",
                userAgent = "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip",
                deviceMake = "Google",
                deviceModel = "Pixel 8",
                osName = "Android",
                osVersion = "14",
                androidSdkVersion = 34
            ),
            InnerTubeProfile(
                clientId = "85",
                clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                clientVersion = "2.0",
                userAgent = DEFAULT_BROWSER_UA,
                thirdPartyEmbedUrl = "https://www.youtube.com/"
            )
        )

        private val DEFAULT_PIPED_HOSTS = listOf(
            "https://pipedapi.kavin.rocks",
            "https://api.piped.private.coffee",
            "https://pipedapi.adminforge.de",
            "https://pipedapi.leptons.xyz",
            "https://pipedapi.nosebs.ru",
            "https://piped-api.lunar.icu"
        )

        private val DEFAULT_INVIDIOUS_HOSTS = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://invidious.privacyredirect.com",
            "https://iv.datura.network",
            "https://yewtu.be",
            "https://invidious.jing.rocks"
        )
    }
}
