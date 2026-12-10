package com.example.data.source

import android.util.Log
import android.util.Xml
import com.example.model.MusicSource
import com.example.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader
import java.net.URLDecoder
import java.net.URLEncoder

internal class RegionalPodcastAndRadioClient(
    private val client: OkHttpClient,
    private val getJsonString: (String) -> String?,
    private val parseRadioStations: (JSONArray) -> List<Track>
) {

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun decode(value: String): String =
        try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }

    private fun ensureHttps(url: String): String {
        val trimmed = url.trim()
        return if (trimmed.startsWith("http://")) {
            "https://" + trimmed.removePrefix("http://")
        } else {
            trimmed
        }
    }

    private fun getText(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NuclearAndroid/1.0 (https://github.com/nukeop/nuclear)")
            .header("Accept", "application/rss+xml, application/xml, text/xml, */*")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "HTTP ${response.code} for $url")
                return null
            }
            response.body?.string()
        }
    }

    // region Bangladeshi & Indian Radio Stations

    suspend fun fetchRegionalRadioStations(countryCode: String?, limit: Int = 18): List<Track> =
        coroutineScope {
            when (countryCode?.uppercase()) {
                "BD" -> fetchCountryRadio("BD", "Bangladesh", limit)
                "IN" -> fetchCountryRadio("IN", "India", limit)
                else -> {
                    val bdJob = async { fetchCountryRadio("BD", "Bangladesh", (limit / 2).coerceAtLeast(8)) }
                    val inJob = async { fetchCountryRadio("IN", "India", (limit / 2).coerceAtLeast(10)) }
                    interleave(bdJob.await(), inJob.await())
                }
            }
        }

    private suspend fun fetchCountryRadio(
        code: String,
        countryName: String,
        limit: Int
    ): List<Track> = withContext(Dispatchers.IO) {
        val primaryPath = "/json/stations/bycountrycodeexact/$code?order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit"
        val fallbackPath = "/json/stations/search?country=${encode(countryName)}&order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit"
        val raw = getJsonString("https://de1.api.radio-browser.info$primaryPath")
            ?: getJsonString("https://at1.api.radio-browser.info$primaryPath")
            ?: getJsonString("https://de1.api.radio-browser.info$fallbackPath")
            ?: getJsonString("https://at1.api.radio-browser.info$fallbackPath")
            ?: return@withContext emptyList()
        try {
            val parsed = parseRadioStations(JSONArray(raw))
            if (parsed.isNotEmpty()) {
                return@withContext parsed.map { station ->
                    station.copy(album = "$countryName Radio")
                }
            }
            // Fallback search by country name if bycountrycodeexact returned 0
            val fbRaw = getJsonString("https://de1.api.radio-browser.info$fallbackPath")
                ?: return@withContext emptyList()
            parseRadioStations(JSONArray(fbRaw)).map { it.copy(album = "$countryName Radio") }
        } catch (e: Exception) {
            Log.w(TAG, "Failed parsing $countryName radio stations", e)
            emptyList()
        }
    }

    // endregion

    // region Bangladeshi & Indian Podcasts (Apple Podcasts / iTunes + RSS)

    suspend fun fetchRegionalPodcasts(countryCode: String?, limit: Int = 18): List<Track> =
        coroutineScope {
            when (countryCode?.uppercase()) {
                "BD" -> fetchCountryPodcasts("BD", "Bangladesh", limit)
                "IN" -> fetchCountryPodcasts("IN", "India", limit)
                else -> {
                    val bdJob = async { fetchCountryPodcasts("BD", "Bangladesh", (limit / 2).coerceAtLeast(8)) }
                    val inJob = async { fetchCountryPodcasts("IN", "India", (limit / 2).coerceAtLeast(10)) }
                    interleave(bdJob.await(), inJob.await())
                }
            }
        }

    private suspend fun fetchCountryPodcasts(
        code: String,
        countryLabel: String,
        limit: Int
    ): List<Track> = withContext(Dispatchers.IO) {
        val collected = LinkedHashMap<String, Track>()

        // 1. Official Apple Top Podcasts chart for the country
        try {
            val chartUrl = "https://itunes.apple.com/${code.lowercase()}/rss/toppodcasts/limit=$limit/json"
            val chartRaw = getJsonString(chartUrl)
            if (!chartRaw.isNullOrBlank()) {
                val entries = JSONObject(chartRaw).optJSONObject("feed")?.optJSONArray("entry")
                val ids = mutableListOf<String>()
                if (entries != null) {
                    for (i in 0 until entries.length()) {
                        val id = entries.optJSONObject(i)
                            ?.optJSONObject("id")
                            ?.optJSONObject("attributes")
                            ?.optString("im:id")
                            ?.takeIf { it.isNotBlank() }
                        if (id != null) ids.add(id)
                    }
                }
                if (ids.isNotEmpty()) {
                    val lookupRaw = getJsonString("https://itunes.apple.com/lookup?id=${ids.joinToString(",")}&entity=podcast")
                    if (!lookupRaw.isNullOrBlank()) {
                        parsePodcastResults(
                            JSONObject(lookupRaw).optJSONArray("results"),
                            regionBadge = countryLabel
                        ).forEach { track ->
                            collected.putIfAbsent(track.sourceTrackId, track)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Podcast chart lookup failed for $code", e)
        }

        // 2. Supplement with regional language/topic podcast search so Bangla & Indian shows are always rich
        val supplementTerms = when (code.uppercase()) {
            "BD" -> listOf("bangla podcast", "bangladesh", "bengali story")
            else -> listOf("hindi podcast", "indian podcast")
        }
        if (collected.size < limit) {
            for (term in supplementTerms) {
                if (collected.size >= limit) break
                try {
                    val url = "https://itunes.apple.com/search?term=${encode(term)}&country=${code.lowercase()}&media=podcast&entity=podcast&limit=12"
                    val raw = getJsonString(url) ?: continue
                    val parsed = parsePodcastResults(
                        JSONObject(raw).optJSONArray("results"),
                        regionBadge = countryLabel
                    )
                    for (track in parsed) {
                        collected.putIfAbsent(track.sourceTrackId, track)
                        if (collected.size >= limit) break
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Podcast supplement search failed for '$term'", e)
                }
            }
        }

        collected.values.take(limit)
    }

    suspend fun searchPodcasts(query: String, limit: Int = 14): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val url = "https://itunes.apple.com/search?term=${encode(query)}&media=podcast&entity=podcast&limit=$limit"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                parsePodcastResults(JSONObject(raw).optJSONArray("results"), regionBadge = "Podcast")
            } catch (e: Exception) {
                Log.w(TAG, "Podcast search failed", e)
                emptyList()
            }
        }

    private fun parsePodcastResults(results: JSONArray?, regionBadge: String): List<Track> {
        if (results == null) return emptyList()
        val list = mutableListOf<Track>()
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val wrapperType = obj.optString("wrapperType")
            if (wrapperType.isNotBlank() && wrapperType != "collection" && wrapperType != "track") continue
            val id = obj.optLong("collectionId", 0L)
            if (id == 0L) continue
            val feedUrl = obj.optString("feedUrl")
            if (!feedUrl.startsWith("http")) continue
            val safeFeedUrl = ensureHttps(feedUrl)
            val title = obj.optString("collectionName").ifBlank { continue }
            val artist = obj.optString("artistName").ifBlank { "Podcast Creator" }
            val genre = obj.optString("primaryGenreName").ifBlank { "Podcast" }
            val artwork = obj.optString("artworkUrl600")
                .ifBlank { obj.optString("artworkUrl100").replace("100x100bb", "600x600bb") }
                .let(::ensureHttps)

            list.add(
                Track(
                    trackKey = Track.buildTrackKey(MusicSource.PODCAST, "show_$id"),
                    source = MusicSource.PODCAST,
                    sourceTrackId = id.toString(),
                    title = title,
                    artist = artist,
                    album = "$regionBadge • $genre",
                    artworkUrl = artwork,
                    streamUrl = "${MusicSourceApi.PODCAST_META_SCHEME}${encode(safeFeedUrl)}",
                    durationSec = 0,
                    liveStream = false,
                    genre = genre,
                    bitrateLabel = regionBadge
                )
            )
        }
        return list
    }

    suspend fun fetchPodcastEpisodes(showTrack: Track, limit: Int = 15): List<Track> =
        withContext(Dispatchers.IO) {
            if (!showTrack.streamUrl.startsWith(MusicSourceApi.PODCAST_META_SCHEME)) {
                return@withContext listOf(showTrack)
            }
            val feedUrl = ensureHttps(
                decode(showTrack.streamUrl.removePrefix(MusicSourceApi.PODCAST_META_SCHEME))
            )
            if (!feedUrl.startsWith("https://")) return@withContext emptyList()
            try {
                val xml = getText(feedUrl) ?: return@withContext emptyList()
                parseRssEpisodes(xml, showTrack, limit)
            } catch (e: Exception) {
                Log.w(TAG, "Failed fetching RSS episodes from $feedUrl", e)
                emptyList()
            }
        }

    suspend fun resolvePodcastTrack(track: Track): Track = withContext(Dispatchers.IO) {
        if (!track.streamUrl.startsWith(MusicSourceApi.PODCAST_META_SCHEME)) {
            return@withContext track
        }
        val episodes = fetchPodcastEpisodes(track, limit = 1)
        val latest = episodes.firstOrNull() ?: return@withContext track
        latest.copy(trackKey = track.trackKey)
    }

    private fun parseRssEpisodes(xml: String, showTrack: Track, limit: Int): List<Track> {
        val episodes = mutableListOf<Track>()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(StringReader(xml))

        var inItem = false
        var epTitle = ""
        var epAudioUrl = ""
        var epDurationSec = 0
        var epArt = ""
        var epPubDate = ""
        var currentTag = ""

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT && episodes.size < limit) {
            when (eventType) {
                XmlPullParser.START_TAG -> {
                    currentTag = parser.name.orEmpty().lowercase()
                    if (currentTag == "item") {
                        inItem = true
                        epTitle = ""
                        epAudioUrl = ""
                        epDurationSec = 0
                        epArt = ""
                        epPubDate = ""
                    } else if (inItem && currentTag == "enclosure") {
                        val urlAttr = parser.getAttributeValue(null, "url").orEmpty()
                        val typeAttr = parser.getAttributeValue(null, "type").orEmpty()
                        if (urlAttr.startsWith("http") &&
                            (typeAttr.isBlank() || typeAttr.startsWith("audio") || urlAttr.contains(".mp3", true) || urlAttr.contains(".m4a", true))
                        ) {
                            epAudioUrl = ensureHttps(urlAttr)
                        }
                    } else if (inItem && (currentTag == "itunes:image" || currentTag == "media:thumbnail")) {
                        val href = parser.getAttributeValue(null, "href")
                            ?: parser.getAttributeValue(null, "url")
                        if (!href.isNullOrBlank() && href.startsWith("http")) {
                            epArt = ensureHttps(href)
                        }
                    }
                }

                XmlPullParser.TEXT -> {
                    if (inItem) {
                        val text = parser.text.orEmpty().trim()
                        if (text.isNotEmpty()) {
                            when (currentTag) {
                                "title" -> if (epTitle.isBlank()) epTitle = text
                                "itunes:duration" -> epDurationSec = parseRssDuration(text)
                                "pubdate" -> if (epPubDate.isBlank()) epPubDate = text.take(16)
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> {
                    val tag = parser.name.orEmpty().lowercase()
                    if (tag == "item" && inItem) {
                        inItem = false
                        if (epAudioUrl.startsWith("https://")) {
                            val idx = episodes.size
                            episodes.add(
                                Track(
                                    trackKey = Track.buildTrackKey(
                                        MusicSource.PODCAST,
                                        "${showTrack.sourceTrackId}_ep_$idx"
                                    ),
                                    source = MusicSource.PODCAST,
                                    sourceTrackId = "${showTrack.sourceTrackId}_ep_$idx",
                                    title = epTitle.ifBlank { "${showTrack.title} • Ep ${idx + 1}" },
                                    artist = showTrack.artist,
                                    album = showTrack.title,
                                    artworkUrl = epArt.ifBlank { showTrack.artworkUrl },
                                    streamUrl = epAudioUrl,
                                    durationSec = epDurationSec,
                                    liveStream = false,
                                    genre = showTrack.genre,
                                    bitrateLabel = epPubDate.ifBlank { "Episode" }
                                )
                            )
                        }
                    }
                    currentTag = ""
                }
            }
            eventType = parser.next()
        }
        return episodes
    }

    private fun parseRssDuration(raw: String): Int {
        val clean = raw.trim()
        clean.toIntOrNull()?.let { return it.coerceAtLeast(0) }
        val parts = clean.split(":").mapNotNull { it.toIntOrNull() }
        return when (parts.size) {
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]).coerceAtLeast(0)
            2 -> (parts[0] * 60 + parts[1]).coerceAtLeast(0)
            else -> 0
        }
    }

    // endregion

    private fun interleave(first: List<Track>, second: List<Track>): List<Track> {
        val maxLen = maxOf(first.size, second.size)
        val merged = mutableListOf<Track>()
        for (i in 0 until maxLen) {
            if (i < first.size) merged.add(first[i])
            if (i < second.size) merged.add(second[i])
        }
        return merged
    }

    companion object {
        private const val TAG = "RegionalPodcastRadio"
    }
}
