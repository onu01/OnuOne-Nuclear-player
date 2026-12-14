package com.example

import com.example.data.source.YouTubeStreamParser
import com.example.model.MusicSource
import com.example.player.StreamHeaderRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeStreamResolverUnitTest {

    @Test
    fun `extractVideoId and parseDurationTextToSec handle all common YouTube formats`() {
        assertEquals("dQw4w9WgXcQ", YouTubeStreamParser.extractVideoId("dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", YouTubeStreamParser.extractVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ&list=RD1"))
        assertEquals("dQw4w9WgXcQ", YouTubeStreamParser.extractVideoId("https://youtu.be/dQw4w9WgXcQ?t=12"))
        assertEquals("dQw4w9WgXcQ", YouTubeStreamParser.extractVideoId("https://youtube.com/shorts/dQw4w9WgXcQ?feature=share"))

        assertEquals(215, YouTubeStreamParser.parseDurationTextToSec("3:35"))
        assertEquals(3725, YouTubeStreamParser.parseDurationTextToSec("1:02:05"))
        assertEquals(0, YouTubeStreamParser.parseDurationTextToSec("invalid"))
    }

    @Test
    fun `isHlsStreamUrl detects both m3u8 and extensionless googlevideo HLS manifests`() {
        assertTrue(YouTubeStreamParser.isHlsStreamUrl("https://cdn.example.com/live/master.m3u8"))
        assertTrue(
            YouTubeStreamParser.isHlsStreamUrl(
                "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/12345/id/abc"
            )
        )
        assertTrue(
            YouTubeStreamParser.isHlsStreamUrl(
                "https://example.com/audio",
                mimeType = "application/x-mpegURL"
            )
        )
        assertFalse(YouTubeStreamParser.isHlsStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=140", "audio/mp4"))
    }

    @Test
    fun `parseInnerTubePlayerResponse extracts direct audio, skips ciphered entries, and preserves UA`() {
        val raw = """
            {
              "playabilityStatus": { "status": "OK" },
              "videoDetails": { "lengthSeconds": "240" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "itag": 251,
                    "mimeType": "audio/webm; codecs=\"opus\"",
                    "averageBitrate": 160000,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=251"
                  },
                  {
                    "itag": 140,
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "averageBitrate": 128000,
                    "url": "https://rr1.googlevideo.com/videoplayback?itag=140"
                  },
                  {
                    "itag": 141,
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 256000,
                    "signatureCipher": "s=abc&url=https://blocked"
                  }
                ],
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/xyz"
              }
            }
        """.trimIndent()

        val candidates = YouTubeStreamParser.parseInnerTubePlayerResponse(raw, clientUserAgent = "VR-UA/1.60")
        assertEquals(3, candidates.size)
        // Highest tier should be audio/mp4 (M4A) even vs 160kbps opus for universal ExoPlayer codec safety
        assertTrue(candidates.first().url.contains("itag=140"))
        assertEquals(240, candidates.first().durationSec)
        assertEquals("VR-UA/1.60", candidates.first().userAgent)
        assertTrue(candidates.any { it.isHls && it.url.contains("hls_playlist") })
        assertFalse(candidates.any { it.url.contains("blocked") })
    }

    @Test
    fun `parseInnerTubePlayerResponse rejects non-OK playabilityStatus`() {
        val raw = """
            {
              "playabilityStatus": { "status": "LOGIN_REQUIRED" },
              "streamingData": {
                "hlsManifestUrl": "https://manifest.googlevideo.com/api/manifest/hls_playlist/id/xyz"
              }
            }
        """.trimIndent()
        assertTrue(YouTubeStreamParser.parseInnerTubePlayerResponse(raw, "UA").isEmpty())
    }

    @Test
    fun `parsePipedStreamsResponse resolves relative paths and includes HLS fallback`() {
        val raw = """
            {
              "duration": 195,
              "audioStreams": [
                { "url": "/proxy/audio_opus", "mimeType": "audio/webm", "bitrate": 160000, "videoOnly": false },
                { "url": "https://cdn.piped.example/m4a", "mimeType": "audio/mp4", "bitrate": 128000, "videoOnly": false },
                { "url": "https://cdn.piped.example/video", "mimeType": "video/mp4", "bitrate": 900000, "videoOnly": true }
              ],
              "hls": "/hls/master.m3u8"
            }
        """.trimIndent()

        val candidates = YouTubeStreamParser.parsePipedStreamsResponse(raw, "https://piped.test")
        assertEquals(3, candidates.size)
        assertEquals("https://cdn.piped.example/m4a", candidates[0].url)
        assertEquals("https://piped.test/proxy/audio_opus", candidates[1].url)
        assertEquals("https://piped.test/hls/master.m3u8", candidates[2].url)
        assertTrue(candidates[2].isHls)
    }

    @Test
    fun `parseInvidiousVideoResponse resolves relative latest_version and appends local proxy fallback`() {
        val raw = """
            {
              "lengthSeconds": 205,
              "adaptiveFormats": [
                { "url": "/latest_version?id=abc123&itag=140", "type": "audio/mp4; codecs=\"mp4a.40.2\"", "bitrate": "129000" }
              ],
              "formatStreams": [
                { "url": "/latest_version?id=abc123&itag=18", "type": "video/mp4", "bitrate": "400000" }
              ],
              "hlsUrl": "https://invidious.test/api/manifest/hls_playlist/abc123"
            }
        """.trimIndent()

        val candidates = YouTubeStreamParser.parseInvidiousVideoResponse(
            rawJson = raw,
            baseHost = "https://invidious.test",
            videoId = "abc123"
        )
        assertTrue(candidates.any { it.url == "https://invidious.test/latest_version?id=abc123&itag=140" })
        assertTrue(candidates.any { it.url == "https://invidious.test/latest_version?id=abc123&itag=140&local=true" })
        assertTrue(candidates.any { it.isHls && it.url.contains("hls_playlist") })
    }

    @Test
    fun `parseYouTubeMusicSearchResponse parses WEB_REMIX and playlistPanel renderers`() {
        val raw = """
            {
              "contents": {
                "sections": [
                  {
                    "musicResponsiveListItemRenderer": {
                      "playlistItemData": { "videoId": "vid12345678" },
                      "flexColumns": [
                        {
                          "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [ { "text": "Midnight Sun" } ] }
                          }
                        },
                        {
                          "musicResponsiveListItemFlexColumnRenderer": {
                            "text": { "runs": [ { "text": "Song" }, { "text": " • " }, { "text": "M83" }, { "text": " • " }, { "text": "4:05" } ] }
                          }
                        }
                      ]
                    }
                  },
                  {
                    "playlistPanelVideoRenderer": {
                      "videoId": "vid87654321",
                      "title": { "runs": [ { "text": "Wait" } ] },
                      "longBylineText": { "runs": [ { "text": "M83 • Hurry Up" } ] },
                      "lengthText": { "runs": [ { "text": "5:43" } ] }
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val tracks = YouTubeStreamParser.parseYouTubeMusicSearchResponse(raw, limit = 10)
        assertEquals(2, tracks.size)
        assertEquals(MusicSource.YOUTUBE_MUSIC, tracks[0].source)
        assertEquals("Midnight Sun", tracks[0].title)
        assertEquals("M83", tracks[0].artist)
        assertEquals(245, tracks[0].durationSec)
        assertEquals("ytm_meta://vid12345678", tracks[0].streamUrl)

        assertEquals("Wait", tracks[1].title)
        assertEquals("M83", tracks[1].artist)
        assertEquals(343, tracks[1].durationSec)
    }

    @Test
    fun `StreamHeaderRegistry returns headers for exact stream and googlevideo HLS segments`() {
        val manifestUrl = "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/999/id/abc"
        StreamHeaderRegistry.register(manifestUrl, mapOf("User-Agent" to "TestVR/1.0"))

        assertEquals("TestVR/1.0", StreamHeaderRegistry.getHeaders(manifestUrl)["User-Agent"])
        val segmentUrl = "https://rr2---sn.googlevideo.com/videoplayback?expire=999&id=abc"
        assertEquals("TestVR/1.0", StreamHeaderRegistry.getHeaders(segmentUrl)["User-Agent"])
        assertTrue(StreamHeaderRegistry.getHeaders("https://audius.co/stream/1").isEmpty())
    }
}
