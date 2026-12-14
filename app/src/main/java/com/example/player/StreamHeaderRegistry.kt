package com.example.player

import java.util.Collections

/**
 * Stores per-stream HTTP headers (such as the matching YouTube InnerTube User-Agent)
 * so [PlaybackService]'s ExoPlayer [androidx.media3.datasource.DataSource] sends the exact
 * headers used during stream resolution.
 */
object StreamHeaderRegistry {
    private const val MAX_ENTRIES = 64

    private val headersByUrl: MutableMap<String, Map<String, String>> = Collections.synchronizedMap(
        object : LinkedHashMap<String, Map<String, String>>(MAX_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Map<String, String>>?): Boolean =
                size > MAX_ENTRIES
        }
    )

    fun register(url: String, headers: Map<String, String>) {
        if (url.isBlank() || headers.isEmpty()) return
        synchronized(headersByUrl) {
            headersByUrl[url] = headers
        }
    }

    fun getHeaders(url: String?): Map<String, String> {
        if (url.isNullOrBlank()) return emptyMap()
        synchronized(headersByUrl) {
            headersByUrl[url]?.let { return it }
            // HLS playlist/segment requests share the same origin or googlevideo.com domain
            val hostPrefix = url.substringBefore("?").substringBefore("/videoplayback")
            headersByUrl.entries.firstOrNull { (key, _) ->
                key.startsWith(hostPrefix)
            }?.value?.let { return it }

            if (url.contains("googlevideo.com", ignoreCase = true)) {
                headersByUrl.entries.lastOrNull { (key, _) ->
                    key.contains("googlevideo.com", ignoreCase = true)
                }?.value?.let { return it }
            }
            return emptyMap()
        }
    }
}
