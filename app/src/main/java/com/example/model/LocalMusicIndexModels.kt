package com.example.model

import java.util.Locale

enum class LocalAudioFormat(val label: String, val extension: String) {
    MP3("MP3", "mp3"),
    FLAC("FLAC", "flac")
}

data class LocalFolderEntry(
    val uriString: String,
    val displayName: String
)

data class LocalMusicUiState(
    val tracks: List<Track> = emptyList(),
    val mp3Count: Int = 0,
    val flacCount: Int = 0,
    val folders: List<LocalFolderEntry> = emptyList(),
    val selectedFormat: LocalAudioFormat? = null,
    val isScanning: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val lastScannedAtMs: Long? = null,
    val errorMessage: String? = null
)

object LocalAudioMetadataHelper {

    private val MP3_MIME_TYPES = setOf(
        "audio/mpeg",
        "audio/mp3",
        "audio/x-mpeg",
        "audio/x-mp3",
        "audio/mpeg3"
    )

    private val FLAC_MIME_TYPES = setOf(
        "audio/flac",
        "audio/x-flac",
        "application/flac",
        "application/x-flac"
    )

    fun detectAudioFormat(displayName: String?, mimeType: String?): LocalAudioFormat? {
        val ext = displayName
            ?.substringAfterLast('.', "")
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()
        val mime = mimeType
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.US)
            .orEmpty()

        return when {
            ext == "flac" || mime in FLAC_MIME_TYPES -> LocalAudioFormat.FLAC
            ext == "mp3" || mime in MP3_MIME_TYPES -> LocalAudioFormat.MP3
            else -> null
        }
    }

    fun cleanFallbackTitle(displayName: String?, rawTitle: String?): String {
        val trimmedTitle = rawTitle?.trim().orEmpty()
        if (trimmedTitle.isNotBlank() && !trimmedTitle.equals("<unknown>", ignoreCase = true)) {
            return trimmedTitle
        }
        val base = displayName
            ?.substringBeforeLast('.')
            ?.replace('_', ' ')
            ?.replace(Regex("\\s+"), " ")
            ?.trim()
            .orEmpty()
        return base.ifBlank { "Untitled Audio" }
    }

    fun cleanArtist(rawArtist: String?): String {
        val trimmed = rawArtist?.trim().orEmpty()
        return if (trimmed.isBlank() || trimmed.equals("<unknown>", ignoreCase = true)) {
            "Unknown Artist"
        } else {
            trimmed
        }
    }

    fun formatBitrateBadge(format: LocalAudioFormat, bitrateBps: Int? = null): String {
        val kbps = if (bitrateBps != null && bitrateBps > 0) bitrateBps / 1000 else 0
        return if (kbps > 0) {
            "${format.label} • $kbps kbps"
        } else {
            format.label
        }
    }

    fun filterLocalTracks(
        tracks: List<Track>,
        query: String,
        formatFilter: LocalAudioFormat? = null
    ): List<Track> {
        val trimmed = query.trim().lowercase(Locale.US)
        return tracks.filter { track ->
            val matchesFormat = when (formatFilter) {
                null -> true
                LocalAudioFormat.MP3 -> track.bitrateLabel.startsWith("MP3", ignoreCase = true) ||
                    track.album.equals("MP3", ignoreCase = true)
                LocalAudioFormat.FLAC -> track.bitrateLabel.startsWith("FLAC", ignoreCase = true) ||
                    track.album.equals("FLAC", ignoreCase = true)
            }
            if (!matchesFormat) return@filter false
            if (trimmed.isBlank()) return@filter true
            track.title.lowercase(Locale.US).contains(trimmed) ||
                track.artist.lowercase(Locale.US).contains(trimmed) ||
                track.album.lowercase(Locale.US).contains(trimmed) ||
                track.genre.lowercase(Locale.US).contains(trimmed) ||
                track.bitrateLabel.lowercase(Locale.US).contains(trimmed)
        }
    }

    fun deduplicateLocalTracks(tracks: List<Track>): List<Track> {
        if (tracks.isEmpty()) return emptyList()
        val seenKeys = HashSet<String>(tracks.size)
        val seenSignatures = HashSet<String>(tracks.size)
        val result = ArrayList<Track>(tracks.size)

        for (track in tracks) {
            if (!seenKeys.add(track.trackKey)) continue
            val sig = buildString {
                append(track.title.trim().lowercase(Locale.US))
                append('|')
                append(track.artist.trim().lowercase(Locale.US))
                append('|')
                append(track.durationSec)
                append('|')
                append(track.bitrateLabel.substringBefore('•').trim().lowercase(Locale.US))
            }
            if (!seenSignatures.add(sig)) continue
            result.add(track)
        }
        return result.sortedBy { it.title.lowercase(Locale.US) }
    }

    fun countFormats(tracks: List<Track>): Pair<Int, Int> {
        var mp3 = 0
        var flac = 0
        for (track in tracks) {
            when {
                track.bitrateLabel.startsWith("FLAC", ignoreCase = true) -> flac++
                track.bitrateLabel.startsWith("MP3", ignoreCase = true) -> mp3++
            }
        }
        return mp3 to flac
    }
}
