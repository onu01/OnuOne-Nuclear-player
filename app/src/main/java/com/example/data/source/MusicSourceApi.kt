package com.example.data.source

import android.util.Log
import com.example.model.EndlessRadioPlanner
import com.example.model.FeaturedMix
import com.example.model.LyricLine
import com.example.model.LyricsResult
import com.example.model.MusicSource
import com.example.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class MusicSourceApi {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @Volatile
    private var cachedAudiusHost: String? = null

    private val providerClients by lazy {
        StreamingProviderClients(client = client, getJsonString = ::getJsonString)
    }

    private val regionalClient by lazy {
        RegionalPodcastAndRadioClient(
            client = client,
            getJsonString = ::getJsonString,
            parseRadioStations = ::parseRadioStations
        )
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8")

    private fun getJsonString(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "NuclearAndroid/1.0 (https://github.com/nukeop/nuclear)")
            .header("Accept", "application/json")
            .build()
        return client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                Log.w(TAG, "HTTP ${response.code} for $url")
                return null
            }
            response.body?.string()
        }
    }

    private suspend fun resolveAudiusHost(): String = withContext(Dispatchers.IO) {
        cachedAudiusHost?.let { return@withContext it }
        try {
            val raw = getJsonString("https://api.audius.co")
            if (!raw.isNullOrBlank()) {
                val arr = JSONObject(raw).optJSONArray("data")
                if (arr != null && arr.length() > 0) {
                    val host = arr.optString(0).trimEnd('/')
                    if (host.startsWith("https://")) {
                        cachedAudiusHost = host
                        return@withContext host
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed resolving Audius discovery node", e)
        }
        "https://discoveryprovider.audius.co"
    }

    suspend fun fetchAudiusTrending(genre: String? = null, limit: Int = 25): List<Track> =
        withContext(Dispatchers.IO) {
            try {
                val host = resolveAudiusHost()
                val genreParam = if (!genre.isNullOrBlank() && genre != "All") {
                    "&genre=${encode(genre)}"
                } else {
                    ""
                }
                val url = "$host/v1/tracks/trending?app_name=$AUDIUS_APP_NAME&limit=$limit$genreParam"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                parseAudiusTrackList(JSONObject(raw).optJSONArray("data"), host)
            } catch (e: Exception) {
                Log.w(TAG, "Audius trending failed", e)
                emptyList()
            }
        }

    suspend fun fetchAudiusPlaylists(limit: Int = 6): List<FeaturedMix> =
        withContext(Dispatchers.IO) {
            try {
                val host = resolveAudiusHost()
                val url = "$host/v1/playlists/trending?app_name=$AUDIUS_APP_NAME&limit=$limit"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                val data = JSONObject(raw).optJSONArray("data") ?: return@withContext emptyList()
                val mixes = mutableListOf<FeaturedMix>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val name = item.optString("playlist_name").ifBlank { continue }
                    val creator = item.optJSONObject("user")?.optString("name").orEmpty()
                    val artObj = item.optJSONObject("artwork")
                    val artworkUrl = artObj?.optString("480x480")?.takeIf { it.isNotBlank() }
                        ?: artObj?.optString("150x150")?.takeIf { it.isNotBlank() }
                        ?: ""
                    val tracksJson = item.optJSONArray("tracks")
                    val tracks = if (tracksJson != null && tracksJson.length() > 0) {
                        parseAudiusTrackList(tracksJson, host)
                    } else {
                        fetchPlaylistTracks(host, id)
                    }
                    if (tracks.isNotEmpty()) {
                        mixes.add(
                            FeaturedMix(
                                id = id,
                                title = name,
                                subtitle = if (creator.isNotBlank()) "Curated by $creator" else "${tracks.size} tracks on Audius",
                                artworkUrl = artworkUrl.ifBlank { tracks.firstOrNull()?.artworkUrl.orEmpty() },
                                tracks = tracks,
                                source = MusicSource.AUDIUS
                            )
                        )
                    }
                }
                mixes
            } catch (e: Exception) {
                Log.w(TAG, "Audius playlists failed", e)
                emptyList()
            }
        }

    private fun fetchPlaylistTracks(host: String, playlistId: String): List<Track> {
        return try {
            val raw = getJsonString("$host/v1/playlists/$playlistId/tracks?app_name=$AUDIUS_APP_NAME")
                ?: return emptyList()
            parseAudiusTrackList(JSONObject(raw).optJSONArray("data"), host)
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchAudiusRelated(trackId: String, limit: Int = 14): List<Track> =
        withContext(Dispatchers.IO) {
            if (trackId.isBlank()) return@withContext emptyList()
            try {
                val host = resolveAudiusHost()
                val url = "$host/v1/tracks/${encode(trackId)}/related?app_name=$AUDIUS_APP_NAME&limit=$limit"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                parseAudiusTrackList(JSONObject(raw).optJSONArray("data"), host)
            } catch (e: Exception) {
                Log.w(TAG, "Audius related tracks failed", e)
                emptyList()
            }
        }

    suspend fun searchAudius(query: String, limit: Int = 20): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val host = resolveAudiusHost()
                val url = "$host/v1/tracks/search?query=${encode(query)}&app_name=$AUDIUS_APP_NAME&limit=$limit"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                parseAudiusTrackList(JSONObject(raw).optJSONArray("data"), host)
            } catch (e: Exception) {
                Log.w(TAG, "Audius search failed", e)
                emptyList()
            }
        }

    private fun parseAudiusTrackList(array: JSONArray?, host: String): List<Track> {
        if (array == null) return emptyList()
        val tracks = mutableListOf<Track>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val id = obj.optString("id").ifBlank { continue }
            val title = obj.optString("title").ifBlank { continue }
            val artist = obj.optJSONObject("user")?.optString("name")?.ifBlank { "Audius Artist" } ?: "Audius Artist"
            val artObj = obj.optJSONObject("artwork")
            val artwork = artObj?.optString("480x480")?.takeIf { it.isNotBlank() }
                ?: artObj?.optString("150x150")?.takeIf { it.isNotBlank() }
                ?: ""
            val duration = obj.optInt("duration", 0).coerceAtLeast(0)
            val genre = obj.optString("genre")
            val streamUrl = "$host/v1/tracks/$id/stream?app_name=$AUDIUS_APP_NAME"
            tracks.add(
                Track(
                    trackKey = Track.buildTrackKey(MusicSource.AUDIUS, id),
                    source = MusicSource.AUDIUS,
                    sourceTrackId = id,
                    title = title,
                    artist = artist,
                    album = genre.ifBlank { "Audius Stream" },
                    artworkUrl = artwork,
                    streamUrl = streamUrl,
                    durationSec = duration,
                    liveStream = false,
                    genre = genre,
                    bitrateLabel = "320 kbps"
                )
            )
        }
        return tracks
    }

    suspend fun fetchRadioStations(tag: String? = null, limit: Int = 20): List<Track> =
        withContext(Dispatchers.IO) {
            try {
                val tagParam = if (!tag.isNullOrBlank() && tag != "All") {
                    "&tag=${encode(tag.lowercase())}"
                } else {
                    ""
                }
                val path = "/json/stations/search?order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit$tagParam"
                val raw = getJsonString("https://de1.api.radio-browser.info$path")
                    ?: getJsonString("https://at1.api.radio-browser.info$path")
                    ?: return@withContext emptyList()
                parseRadioStations(JSONArray(raw))
            } catch (e: Exception) {
                Log.w(TAG, "Radio Browser fetch failed", e)
                emptyList()
            }
        }

    suspend fun searchRadioStations(query: String, limit: Int = 18): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val merged = LinkedHashMap<String, Track>()
                val namePath = "/json/stations/search?name=${encode(query)}&order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit"
                val raw = getJsonString("https://de1.api.radio-browser.info$namePath")
                    ?: getJsonString("https://at1.api.radio-browser.info$namePath")
                if (!raw.isNullOrBlank()) {
                    parseRadioStations(JSONArray(raw)).forEach { merged.putIfAbsent(it.trackKey, it) }
                }
                if (merged.size < limit) {
                    val lower = query.trim().lowercase()
                    val extraPath = when {
                        "bangla" in lower || "dhaka" in lower ->
                            "/json/stations/bycountrycodeexact/BD?order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit"
                        "india" in lower || "hindi" in lower || "mumbai" in lower || "delhi" in lower || "bollywood" in lower || "kolkata" in lower ->
                            "/json/stations/bycountrycodeexact/IN?order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit"
                        else ->
                            "/json/stations/search?tag=${encode(lower)}&order=votes&reverse=true&hidebroken=true&is_https=true&limit=$limit"
                    }
                    val extraRaw = getJsonString("https://de1.api.radio-browser.info$extraPath")
                        ?: getJsonString("https://at1.api.radio-browser.info$extraPath")
                    if (!extraRaw.isNullOrBlank()) {
                        parseRadioStations(JSONArray(extraRaw)).forEach { merged.putIfAbsent(it.trackKey, it) }
                    }
                }
                merged.values.take(limit)
            } catch (e: Exception) {
                Log.w(TAG, "Radio Browser search failed", e)
                emptyList()
            }
        }

    private fun parseRadioStations(array: JSONArray): List<Track> {
        val result = mutableListOf<Track>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val uuid = obj.optString("stationuuid").ifBlank { continue }
            val name = obj.optString("name").trim().ifBlank { continue }
            val streamUrl = obj.optString("url_resolved").ifBlank { obj.optString("url") }
            if (!streamUrl.startsWith("https://")) continue
            val country = obj.optString("country")
            val tags = obj.optString("tags")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .take(3)
                .joinToString(" • ")
            val favicon = obj.optString("favicon").takeIf { it.startsWith("https://") }.orEmpty()
            val bitrate = obj.optInt("bitrate", 0)
            val artistLabel = listOf(country, tags).filter { it.isNotBlank() }.joinToString(" — ")
                .ifBlank { "Live Internet Radio" }
            result.add(
                Track(
                    trackKey = Track.buildTrackKey(MusicSource.RADIO, uuid),
                    source = MusicSource.RADIO,
                    sourceTrackId = uuid,
                    title = name,
                    artist = artistLabel,
                    album = "Live Radio",
                    artworkUrl = favicon,
                    streamUrl = streamUrl,
                    durationSec = 0,
                    liveStream = true,
                    genre = tags,
                    bitrateLabel = if (bitrate > 0) "$bitrate kbps LIVE" else "LIVE"
                )
            )
        }
        return result
    }

    suspend fun searchInternetArchive(query: String, limit: Int = 12): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val q = "mediatype:(audio) AND ($query) AND format:(VBR MP3)"
                val url = "https://archive.org/advancedsearch.php?q=${encode(q)}&fl[]=identifier,title,creator&sort[]=downloads+desc&rows=$limit&page=1&output=json"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                val docs = JSONObject(raw).optJSONObject("response")?.optJSONArray("docs")
                    ?: return@withContext emptyList()
                val tracks = mutableListOf<Track>()
                for (i in 0 until docs.length()) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val identifier = doc.optString("identifier").ifBlank { continue }
                    val title = doc.optString("title").ifBlank { identifier }
                    val creator = doc.opt("creator")?.let { rawCreator ->
                        when (rawCreator) {
                            is JSONArray -> (0 until rawCreator.length()).mapNotNull { idx -> rawCreator.optString(idx).takeIf { it.isNotBlank() } }.joinToString(", ")
                            else -> rawCreator.toString()
                        }
                    }?.ifBlank { "Internet Archive" } ?: "Internet Archive"

                    tracks.add(
                        Track(
                            trackKey = Track.buildTrackKey(MusicSource.ARCHIVE, identifier),
                            source = MusicSource.ARCHIVE,
                            sourceTrackId = identifier,
                            title = title,
                            artist = creator,
                            album = "Internet Archive",
                            artworkUrl = "https://archive.org/services/img/$identifier",
                            streamUrl = "$ARCHIVE_META_SCHEME$identifier",
                            durationSec = 0,
                            liveStream = false,
                            bitrateLabel = "MP3 Archive"
                        )
                    )
                }
                tracks
            } catch (e: Exception) {
                Log.w(TAG, "Internet Archive search failed", e)
                emptyList()
            }
        }

    suspend fun fetchRegionalRadioStations(countryCode: String?, limit: Int = 18): List<Track> =
        regionalClient.fetchRegionalRadioStations(countryCode, limit)

    suspend fun fetchRegionalPodcasts(countryCode: String?, limit: Int = 18): List<Track> =
        regionalClient.fetchRegionalPodcasts(countryCode, limit)

    suspend fun searchPodcasts(query: String, limit: Int = 14): List<Track> =
        regionalClient.searchPodcasts(query, limit)

    suspend fun fetchPodcastEpisodes(showTrack: Track, limit: Int = 15): List<Track> =
        regionalClient.fetchPodcastEpisodes(showTrack, limit)

    suspend fun fetchYouTubeMusicTrending(genre: String? = null, limit: Int = 15): List<Track> =
        providerClients.fetchYouTubeMusicTrending(genre, limit)

    suspend fun searchYouTubeMusic(query: String, limit: Int = 15): List<Track> =
        providerClients.searchYouTubeMusic(query, limit)

    suspend fun searchSpotify(query: String, limit: Int = 15): List<Track> =
        providerClients.searchSpotify(query, limit)

    suspend fun resolvePlayableTrack(track: Track): Track = withContext(Dispatchers.IO) {
        when {
            track.streamUrl.startsWith(ARCHIVE_META_SCHEME) -> resolveArchiveTrack(track)
            track.streamUrl.startsWith(PODCAST_META_SCHEME) -> regionalClient.resolvePodcastTrack(track)
            track.streamUrl.startsWith(YTM_META_SCHEME) -> {
                val videoId = track.streamUrl.removePrefix(YTM_META_SCHEME)
                val resolved = providerClients.resolveYouTubeMusicStream(videoId)
                if (resolved != null && resolved.url.startsWith("http")) {
                    val formatLabel = when {
                        resolved.isHls -> "HLS Audio"
                        resolved.mimeType.contains("mp4", ignoreCase = true) ||
                            resolved.mimeType.contains("m4a", ignoreCase = true) -> "M4A Audio"
                        resolved.mimeType.contains("webm", ignoreCase = true) ||
                            resolved.mimeType.contains("opus", ignoreCase = true) -> "Opus Audio"
                        else -> track.bitrateLabel
                    }
                    track.copy(
                        streamUrl = resolved.url,
                        durationSec = track.durationSec.takeIf { it > 0 } ?: resolved.durationSec,
                        bitrateLabel = formatLabel
                    )
                } else {
                    track
                }
            }
            track.streamUrl.startsWith(SPOTIFY_META_SCHEME) -> {
                providerClients.resolveSpotifyTrack(track) { q, lim -> searchAudius(q, lim) }
            }
            else -> track
        }
    }

    private fun resolveArchiveTrack(track: Track): Track {
        val identifier = track.streamUrl.removePrefix(ARCHIVE_META_SCHEME)
        return try {
            val raw = getJsonString("https://archive.org/metadata/$identifier/files")
                ?: return track
            val result = JSONObject(raw).optJSONArray("result") ?: return track
            var bestFile: String? = null
            var bestDuration = 0
            for (i in 0 until result.length()) {
                val fileObj = result.optJSONObject(i) ?: continue
                val name = fileObj.optString("name")
                val format = fileObj.optString("format")
                val isAudio = name.endsWith(".mp3", ignoreCase = true) ||
                    format.contains("MP3", ignoreCase = true) ||
                    name.endsWith(".ogg", ignoreCase = true)
                if (isAudio && !name.contains("_64kb", ignoreCase = true)) {
                    bestFile = name
                    bestDuration = fileObj.optString("length").toDoubleOrNull()?.toInt() ?: 0
                    break
                } else if (isAudio && bestFile == null) {
                    bestFile = name
                    bestDuration = fileObj.optString("length").toDoubleOrNull()?.toInt() ?: 0
                }
            }
            if (bestFile != null) {
                val encodedPath = bestFile.split("/").joinToString("/") { segment ->
                    URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
                }
                val resolved = "https://archive.org/download/$identifier/$encodedPath"
                track.copy(streamUrl = resolved, durationSec = bestDuration)
            } else {
                track
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed resolving Internet Archive stream for $identifier", e)
            track
        }
    }

    suspend fun searchItunes(query: String, limit: Int = 18): List<Track> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext emptyList()
            try {
                val url = "https://itunes.apple.com/search?term=${encode(query)}&media=music&entity=song&limit=$limit"
                val raw = getJsonString(url) ?: return@withContext emptyList()
                val results = JSONObject(raw).optJSONArray("results") ?: return@withContext emptyList()
                val tracks = mutableListOf<Track>()
                for (i in 0 until results.length()) {
                    val obj = results.optJSONObject(i) ?: continue
                    val id = obj.optLong("trackId", 0L)
                    if (id == 0L) continue
                    val previewUrl = obj.optString("previewUrl")
                    if (!previewUrl.startsWith("https://")) continue
                    val title = obj.optString("trackName").ifBlank { continue }
                    val artist = obj.optString("artistName").ifBlank { "Artist" }
                    val album = obj.optString("collectionName")
                    val art = obj.optString("artworkUrl100")
                        .replace("100x100bb", "600x600bb")
                    val durationSec = (obj.optLong("trackTimeMillis", 30000L) / 1000L).toInt()
                    val genre = obj.optString("primaryGenreName")
                    tracks.add(
                        Track(
                            trackKey = Track.buildTrackKey(MusicSource.ITUNES, id.toString()),
                            source = MusicSource.ITUNES,
                            sourceTrackId = id.toString(),
                            title = title,
                            artist = artist,
                            album = album,
                            artworkUrl = art,
                            streamUrl = previewUrl,
                            durationSec = durationSec.coerceAtLeast(30),
                            liveStream = false,
                            genre = genre,
                            bitrateLabel = "30s Preview"
                        )
                    )
                }
                tracks
            } catch (e: Exception) {
                Log.w(TAG, "iTunes search failed", e)
                emptyList()
            }
        }

    suspend fun unifiedSearch(
        query: String,
        enabledSources: Set<MusicSource>
    ): List<Track> = coroutineScope {
        if (query.isBlank() || enabledSources.isEmpty()) return@coroutineScope emptyList()
        val configuredSources = enabledSources.filter { it.isConfigured() }
        if (configuredSources.isEmpty()) return@coroutineScope emptyList()
        val jobs = configuredSources.map { source ->
            async {
                when (source) {
                    MusicSource.AUDIUS -> searchAudius(query, 16)
                    MusicSource.YOUTUBE_MUSIC -> searchYouTubeMusic(query, 14)
                    MusicSource.SPOTIFY -> searchSpotify(query, 14)
                    MusicSource.ARCHIVE -> searchInternetArchive(query, 10)
                    MusicSource.RADIO -> searchRadioStations(query, 12)
                    MusicSource.ITUNES -> searchItunes(query, 12)
                    MusicSource.PODCAST -> searchPodcasts(query, 12)
                    MusicSource.LOCAL -> emptyList()
                }
            }
        }
        val lists = jobs.awaitAll()
        // Interleave results across sources so the user sees multi-source variety first
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        val merged = mutableListOf<Track>()
        for (idx in 0 until maxLen) {
            for (list in lists) {
                if (idx < list.size) {
                    merged.add(list[idx])
                }
            }
        }
        merged
    }

    suspend fun fetchSimilarTracks(
        seed: Track,
        enabledSources: Set<MusicSource>,
        existingQueue: List<Track>,
        recentlyPlayedKeys: Set<String>,
        limit: Int = 10
    ): List<Track> = coroutineScope {
        val configured = enabledSources.filter { it.isConfigured() }.toSet()
        if (configured.isEmpty()) return@coroutineScope emptyList()

        val searchSources = if (seed.source == MusicSource.PODCAST) {
            configured.filter { it != MusicSource.RADIO }.toSet()
        } else {
            configured.filter { it != MusicSource.RADIO && it != MusicSource.PODCAST }.toSet()
        }.ifEmpty {
            configured.filter { it != MusicSource.RADIO }.toSet()
        }

        val queries = EndlessRadioPlanner.buildSimilarityQueries(seed)
        val candidateJobs = mutableListOf<kotlinx.coroutines.Deferred<List<Track>>>()

        if (seed.source == MusicSource.AUDIUS && MusicSource.AUDIUS in configured) {
            candidateJobs.add(async { fetchAudiusRelated(seed.sourceTrackId, limit = 14) })
        }
        if (seed.source == MusicSource.YOUTUBE_MUSIC && MusicSource.YOUTUBE_MUSIC in configured) {
            candidateJobs.add(async { providerClients.fetchRelatedYouTubeMusic(seed.sourceTrackId, limit = 14) })
        }

        if (searchSources.isNotEmpty()) {
            queries.take(2).forEach { query ->
                candidateJobs.add(
                    async {
                        val perQueryJobs = searchSources.map { source ->
                            async {
                                when (source) {
                                    MusicSource.AUDIUS -> searchAudius(query, 10)
                                    MusicSource.YOUTUBE_MUSIC -> searchYouTubeMusic(query, 10)
                                    MusicSource.SPOTIFY -> searchSpotify(query, 8)
                                    MusicSource.ARCHIVE -> searchInternetArchive(query, 6)
                                    MusicSource.ITUNES -> searchItunes(query, 8)
                                    MusicSource.PODCAST -> searchPodcasts(query, 6)
                                    MusicSource.RADIO, MusicSource.LOCAL -> emptyList()
                                }
                            }
                        }
                        perQueryJobs.awaitAll().flatten()
                    }
                )
            }
        }

        val initialCandidates = candidateJobs.awaitAll().flatten()
        var ranked = EndlessRadioPlanner.rankAndFilterCandidates(
            seed = seed,
            candidates = initialCandidates,
            existingQueue = existingQueue,
            recentlyPlayedKeys = recentlyPlayedKeys,
            limit = limit
        )

        // Fallback to trending in active music sources if specific artist/genre queries returned few matches
        if (ranked.size < 3 && seed.source != MusicSource.PODCAST) {
            val genreHint = seed.genre.split(",", "•", "/").firstOrNull()?.trim()?.takeIf { it.length >= 3 }
            val fallbackJobs = buildList {
                if (MusicSource.AUDIUS in searchSources) {
                    add(async { fetchAudiusTrending(genre = genreHint, limit = 14) })
                }
                if (MusicSource.YOUTUBE_MUSIC in searchSources) {
                    add(async { fetchYouTubeMusicTrending(genre = genreHint, limit = 12) })
                }
            }
            val fallbackCandidates = initialCandidates + fallbackJobs.awaitAll().flatten()
            ranked = EndlessRadioPlanner.rankAndFilterCandidates(
                seed = seed,
                candidates = fallbackCandidates,
                existingQueue = existingQueue,
                recentlyPlayedKeys = recentlyPlayedKeys,
                limit = limit
            )
        }

        ranked
    }

    suspend fun fetchLyrics(track: Track): LyricsResult = withContext(Dispatchers.IO) {
        if (track.liveStream) return@withContext LyricsResult()
        try {
            val cleanTitle = track.title
                .replace(Regex("\\s*\\(.*?\\)|\\s*\\[.*?\\]"), "")
                .trim()
            val cleanArtist = track.artist.split(",", "&", "feat.", "ft.").firstOrNull()?.trim() ?: track.artist
            val exactUrl = "https://lrclib.net/api/get?artist_name=${encode(cleanArtist)}&track_name=${encode(cleanTitle)}"
            val exactRaw = getJsonString(exactUrl)
            if (!exactRaw.isNullOrBlank()) {
                val parsed = parseLyricsJson(JSONObject(exactRaw))
                if (parsed.syncedLines.isNotEmpty() || parsed.plainLyrics.isNotBlank() || parsed.instrumental) {
                    return@withContext parsed
                }
            }
            val searchUrl = "https://lrclib.net/api/search?q=${encode("$cleanArtist $cleanTitle")}"
            val searchRaw = getJsonString(searchUrl) ?: return@withContext LyricsResult()
            val arr = JSONArray(searchRaw)
            if (arr.length() > 0) {
                return@withContext parseLyricsJson(arr.getJSONObject(0))
            }
            LyricsResult()
        } catch (e: Exception) {
            Log.w(TAG, "LRCLIB lyrics lookup failed", e)
            LyricsResult()
        }
    }

    private fun parseLyricsJson(obj: JSONObject): LyricsResult {
        val instrumental = obj.optBoolean("instrumental", false)
        val syncedRaw = obj.optString("syncedLyrics")
        val plainRaw = obj.optString("plainLyrics")
        val synced = if (syncedRaw.isNotBlank() && syncedRaw != "null") {
            parseLrcLines(syncedRaw)
        } else {
            emptyList()
        }
        return LyricsResult(
            syncedLines = synced,
            plainLyrics = if (plainRaw == "null") "" else plainRaw,
            instrumental = instrumental
        )
    }

    private fun parseLrcLines(lrc: String): List<LyricLine> {
        val regex = Regex("""\[(\d{2}):(\d{2})\.(\d{2,3})\](.*)""")
        return lrc.lines().mapNotNull { line ->
            val match = regex.find(line.trim()) ?: return@mapNotNull null
            val min = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
            val sec = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            val fracStr = match.groupValues[3]
            val msPart = if (fracStr.length == 2) {
                (fracStr.toLongOrNull() ?: 0L) * 10L
            } else {
                fracStr.toLongOrNull() ?: 0L
            }
            val text = match.groupValues[4].trim()
            if (text.isEmpty()) return@mapNotNull null
            LyricLine(timeMs = min * 60_000L + sec * 1_000L + msPart, text = text)
        }.sortedBy { it.timeMs }
    }

    companion object {
        private const val TAG = "MusicSourceApi"
        private const val AUDIUS_APP_NAME = "NuclearAndroid"
        const val ARCHIVE_META_SCHEME = "archive_meta://"
        const val YTM_META_SCHEME = "ytm_meta://"
        const val SPOTIFY_META_SCHEME = "spotify_meta://"
        const val PODCAST_META_SCHEME = "podcast_meta://"
    }
}
