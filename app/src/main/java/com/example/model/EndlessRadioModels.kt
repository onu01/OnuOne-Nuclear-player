package com.example.model

import java.util.Locale

/**
 * Pure-Kotlin query builder, deduplicator, and similarity ranker for Endless Radio mode.
 */
object EndlessRadioPlanner {

    private val GENERIC_ARTIST_NAMES = setOf(
        "",
        "unknown",
        "unknown artist",
        "artist",
        "youtube music",
        "spotify artist",
        "audius artist",
        "internet archive",
        "live internet radio",
        "podcast"
    )

    private val TITLE_NOISE_REGEX = Regex(
        """\s*(\([^)]*(official|audio|video|lyric|lyrics|hd|hq|remaster|visualizer|live|feat\.?|ft\.?)[^)]*\)|\[[^\]]*(official|audio|video|lyric|lyrics|hd|hq|remaster|visualizer|live)[^\]]*\])""",
        RegexOption.IGNORE_CASE
    )

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "your", "you",
        "are", "into", "feat", "official", "audio", "video", "music", "mix",
        "version", "edit", "radio", "live", "remix", "song", "track"
    )

    fun cleanArtistName(artist: String): String {
        val withoutDashMeta = artist.substringBefore(" — ").trim()
        val primary = withoutDashMeta
            .split(Regex("\\s*(?:,|&|feat\\.|ft\\.|featuring|×|\\bx\\b|\\|)\\s*", RegexOption.IGNORE_CASE))
            .firstOrNull()
            .orEmpty()
            .replace(Regex("\\s*-\\s*Topic$", RegexOption.IGNORE_CASE), "")
            .trim()
        return primary.ifBlank { withoutDashMeta }
    }

    fun cleanTitleKeywords(title: String): String {
        return title
            .replace(TITLE_NOISE_REGEX, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun normalizeTokenText(raw: String): String {
        return raw.lowercase(Locale.US)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun normalizedSignature(track: Track): String {
        val cleanTitle = normalizeTokenText(cleanTitleKeywords(track.title))
        val cleanArtist = normalizeTokenText(cleanArtistName(track.artist))
        return "$cleanTitle|$cleanArtist"
    }

    fun isGenericArtist(artist: String): Boolean {
        val normalized = cleanArtistName(artist).lowercase(Locale.US)
        return normalized in GENERIC_ARTIST_NAMES
    }

    fun buildSimilarityQueries(seed: Track): List<String> {
        val queries = linkedSetOf<String>()
        val cleanArtist = cleanArtistName(seed.artist)
        val cleanTitle = cleanTitleKeywords(seed.title)
        val genreTokens = seed.genre
            .split(",", "•", "/", ";", "|")
            .map { it.trim() }
            .filter {
                it.length >= 3 &&
                    !it.equals("All", ignoreCase = true) &&
                    !it.equals("MP3", ignoreCase = true) &&
                    !it.equals("FLAC", ignoreCase = true)
            }

        if (seed.liveStream) {
            if (genreTokens.isNotEmpty()) {
                queries.add(genreTokens.take(2).joinToString(" "))
            }
            if (cleanTitle.isNotBlank()) {
                queries.add(cleanTitle)
            }
        } else {
            val hasRealArtist = !isGenericArtist(cleanArtist)
            if (hasRealArtist) {
                queries.add(cleanArtist)
            }
            if (hasRealArtist && genreTokens.isNotEmpty()) {
                queries.add("$cleanArtist ${genreTokens.first()}")
            }
            if (genreTokens.isNotEmpty()) {
                queries.add(genreTokens.take(2).joinToString(" "))
            }
            val meaningfulTitleWords = normalizeTokenText(cleanTitle)
                .split(" ")
                .filter { it.length >= 3 && it !in STOP_WORDS }
                .take(4)
            if (meaningfulTitleWords.isNotEmpty() && (!hasRealArtist || queries.size < 2)) {
                queries.add(meaningfulTitleWords.joinToString(" "))
            }
            if (queries.isEmpty() && cleanTitle.isNotBlank()) {
                queries.add(cleanTitle)
            }
        }

        return queries.filter { it.isNotBlank() }.take(3)
    }

    fun rankAndFilterCandidates(
        seed: Track,
        candidates: List<Track>,
        existingQueue: List<Track>,
        recentlyPlayedKeys: Set<String> = emptySet(),
        limit: Int = 10,
        maxPerArtist: Int = 3
    ): List<Track> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()

        val excludedKeys = HashSet<String>(existingQueue.size + recentlyPlayedKeys.size + 2)
        excludedKeys.add(seed.trackKey)
        recentlyPlayedKeys.forEach { excludedKeys.add(it) }
        existingQueue.forEach { excludedKeys.add(it.trackKey) }

        val excludedSignatures = HashSet<String>(existingQueue.size + 2)
        excludedSignatures.add(normalizedSignature(seed))
        existingQueue.forEach { excludedSignatures.add(normalizedSignature(it)) }

        val seedArtistNorm = normalizeTokenText(cleanArtistName(seed.artist))
        val seedArtistWords = seedArtistNorm.split(" ").filter { it.length >= 3 }.toSet()
        val seedGenreTokens = extractGenreTokens(seed.genre)
        val seedTitleTokens = extractMeaningfulTokens(cleanTitleKeywords(seed.title))

        val scored = mutableListOf<Pair<Track, Int>>()
        val seenKeys = HashSet<String>()
        val seenSignatures = HashSet<String>()

        for (candidate in candidates) {
            if (candidate.trackKey in excludedKeys) continue
            if (!seenKeys.add(candidate.trackKey)) continue

            val sig = normalizedSignature(candidate)
            if (sig in excludedSignatures) continue
            if (!seenSignatures.add(sig)) continue

            // Avoid pulling continuous live radio streams into an on-demand song queue
            if (!seed.liveStream && candidate.liveStream) continue
            // Keep podcast feeds out of music radio queues unless seeded by a podcast
            if (seed.source != MusicSource.PODCAST && candidate.source == MusicSource.PODCAST) continue

            var score = 0
            val candArtistNorm = normalizeTokenText(cleanArtistName(candidate.artist))
            val candArtistWords = candArtistNorm.split(" ").filter { it.length >= 3 }.toSet()

            if (!isGenericArtist(seed.artist) && seedArtistNorm.isNotBlank()) {
                if (candArtistNorm == seedArtistNorm) {
                    score += 48
                } else if (seedArtistWords.intersect(candArtistWords).isNotEmpty()) {
                    score += 28
                }
            }

            val candGenreTokens = extractGenreTokens(candidate.genre)
            val sharedGenres = seedGenreTokens.intersect(candGenreTokens).size
            score += sharedGenres * 26

            val candTitleTokens = extractMeaningfulTokens(cleanTitleKeywords(candidate.title))
            val sharedTitleTokens = seedTitleTokens.intersect(candTitleTokens).size
            score += (sharedTitleTokens.coerceAtMost(3)) * 10

            // Prefer full-length streams over 30s previews when available
            if (candidate.source in FULL_STREAM_SOURCES && (candidate.durationSec == 0 || candidate.durationSec >= 75)) {
                score += 22
            } else if (candidate.source == MusicSource.ITUNES) {
                score += 4
            }

            // Slight source affinity bonus when native related endpoints returned it
            if (candidate.source == seed.source) {
                score += 6
            }

            scored.add(candidate to score)
        }

        val sorted = scored.sortedByDescending { it.second }.map { it.first }
        if (maxPerArtist <= 0) return sorted.take(limit)

        val result = mutableListOf<Track>()
        val overflow = mutableListOf<Track>()
        val artistCounts = HashMap<String, Int>()

        for (track in sorted) {
            val artistKey = normalizeTokenText(cleanArtistName(track.artist))
                .ifBlank { track.source.id }
            val count = artistCounts[artistKey] ?: 0
            if (count < maxPerArtist) {
                artistCounts[artistKey] = count + 1
                result.add(track)
                if (result.size >= limit) break
            } else {
                overflow.add(track)
            }
        }

        if (result.size < limit && overflow.isNotEmpty()) {
            for (extra in overflow) {
                result.add(extra)
                if (result.size >= limit) break
            }
        }

        return result
    }

    private fun extractGenreTokens(raw: String): Set<String> {
        return raw.lowercase(Locale.US)
            .split(Regex("[,•/;|\\s]+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
    }

    private fun extractMeaningfulTokens(raw: String): Set<String> {
        return normalizeTokenText(raw)
            .split(" ")
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toSet()
    }

    private val FULL_STREAM_SOURCES = setOf(
        MusicSource.AUDIUS,
        MusicSource.YOUTUBE_MUSIC,
        MusicSource.SPOTIFY,
        MusicSource.ARCHIVE
    )
}
