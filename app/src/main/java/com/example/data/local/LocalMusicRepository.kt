package com.example.data.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.util.Size
import androidx.core.content.ContextCompat
import com.example.model.LocalAudioFormat
import com.example.model.LocalAudioMetadataHelper
import com.example.model.LocalFolderEntry
import com.example.model.MusicSource
import com.example.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class LocalScanResult(
    val tracks: List<Track>,
    val mp3Count: Int,
    val flacCount: Int,
    val hasAudioPermission: Boolean,
    val scannedAtMs: Long
)

class LocalMusicRepository(context: Context) {

    private val appContext = context.applicationContext
    private val indexFile = File(appContext.filesDir, "local_music_index.json")
    private val artworkCacheDir = File(appContext.cacheDir, "local_art").apply { mkdirs() }

    fun hasAudioPermission(): Boolean {
        val perm = requiredAudioPermission()
        return ContextCompat.checkSelfPermission(appContext, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun requiredAudioPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    fun resolveFolderEntries(folderUris: Set<String>): List<LocalFolderEntry> {
        return folderUris.sorted().map { uriStr ->
            val label = runCatching {
                val uri = Uri.parse(uriStr)
                val docId = DocumentsContract.getTreeDocumentId(uri)
                val clean = docId.substringAfter(':', docId).trimEnd('/')
                clean.substringAfterLast('/').ifBlank { clean.ifBlank { "Music Folder" } }
            }.getOrDefault("Music Folder")
            LocalFolderEntry(uriString = uriStr, displayName = label)
        }
    }

    suspend fun loadCachedIndex(): Pair<List<Track>, Long?> = withContext(Dispatchers.IO) {
        if (!indexFile.exists()) return@withContext emptyList<Track>() to null
        try {
            val raw = indexFile.readText()
            if (raw.isBlank()) return@withContext emptyList<Track>() to null
            val root = JSONObject(raw)
            val scannedAt = root.optLong("scannedAtMs", 0L).takeIf { it > 0L }
            val arr = root.optJSONArray("tracks") ?: return@withContext emptyList<Track>() to scannedAt
            val tracks = ArrayList<Track>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val trackKey = obj.optString("trackKey").ifBlank { continue }
                val streamUrl = obj.optString("streamUrl").ifBlank { continue }
                tracks.add(
                    Track(
                        trackKey = trackKey,
                        source = MusicSource.LOCAL,
                        sourceTrackId = obj.optString("sourceTrackId", trackKey),
                        title = obj.optString("title", "Untitled Audio"),
                        artist = obj.optString("artist", "Unknown Artist"),
                        album = obj.optString("album"),
                        artworkUrl = obj.optString("artworkUrl"),
                        streamUrl = streamUrl,
                        durationSec = obj.optInt("durationSec", 0).coerceAtLeast(0),
                        liveStream = false,
                        genre = obj.optString("genre"),
                        bitrateLabel = obj.optString("bitrateLabel", "MP3")
                    )
                )
            }
            tracks to scannedAt
        } catch (e: Exception) {
            Log.w(TAG, "Failed reading cached local music index", e)
            emptyList<Track>() to null
        }
    }

    suspend fun scanAllLocalMusic(folderUris: Set<String>): LocalScanResult = withContext(Dispatchers.IO) {
        val granted = hasAudioPermission()
        val collected = mutableListOf<Track>()

        if (granted) {
            collected.addAll(scanMediaStoreMp3AndFlac())
        }

        for (uriStr in folderUris) {
            val treeUri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: continue
            collected.addAll(scanSafTreeMp3AndFlac(treeUri))
        }

        val deduped = LocalAudioMetadataHelper.deduplicateLocalTracks(collected)
        val (mp3Count, flacCount) = LocalAudioMetadataHelper.countFormats(deduped)
        val now = System.currentTimeMillis()
        saveCachedIndex(deduped, now)

        LocalScanResult(
            tracks = deduped,
            mp3Count = mp3Count,
            flacCount = flacCount,
            hasAudioPermission = granted,
            scannedAtMs = now
        )
    }

    private fun scanMediaStoreMp3AndFlac(): List<Track> {
        val tracks = mutableListOf<Track>()
        val projection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.SIZE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.Audio.Media.BITRATE)
            }
        }.toTypedArray()

        val sortOrder = "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"

        try {
            appContext.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val bitrateCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.BITRATE)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(nameCol)
                    val mimeType = cursor.getString(mimeCol)
                    val format = LocalAudioMetadataHelper.detectAudioFormat(displayName, mimeType)
                        ?: continue

                    val sizeBytes = cursor.getLong(sizeCol)
                    val durationMs = cursor.getLong(durationCol)
                    // Skip tiny notification/UI sounds when duration or size clearly indicates non-music
                    if (sizeBytes in 1L..32_767L) continue
                    if (durationMs in 1L..4_999L) continue

                    val mediaId = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        mediaId
                    )
                    val rawTitle = cursor.getString(titleCol)
                    val rawArtist = cursor.getString(artistCol)
                    val rawAlbum = cursor.getString(albumCol)
                    val albumId = cursor.getLong(albumIdCol)
                    val bitrateBps = if (bitrateCol >= 0) cursor.getInt(bitrateCol) else 0

                    val trackKey = Track.buildTrackKey(MusicSource.LOCAL, "ms_$mediaId")
                    val artworkUrl = resolveMediaStoreArtworkUrl(
                        trackKey = trackKey,
                        audioUri = contentUri,
                        albumId = albumId
                    )

                    tracks.add(
                        Track(
                            trackKey = trackKey,
                            source = MusicSource.LOCAL,
                            sourceTrackId = "ms_$mediaId",
                            title = LocalAudioMetadataHelper.cleanFallbackTitle(displayName, rawTitle),
                            artist = LocalAudioMetadataHelper.cleanArtist(rawArtist),
                            album = rawAlbum?.takeIf {
                                it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true)
                            } ?: format.label,
                            artworkUrl = artworkUrl,
                            streamUrl = contentUri.toString(),
                            durationSec = (durationMs / 1000L).toInt().coerceAtLeast(0),
                            liveStream = false,
                            genre = format.label,
                            bitrateLabel = LocalAudioMetadataHelper.formatBitrateBadge(format, bitrateBps)
                        )
                    )
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Audio permission revoked during MediaStore scan", e)
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore audio scan failed", e)
        }
        return tracks
    }

    private fun scanSafTreeMp3AndFlac(treeUri: Uri): List<Track> {
        val tracks = mutableListOf<Track>()
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return emptyList()

        val visitedDirs = HashSet<String>()
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.add(rootDocId to 0)

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )

        while (queue.isNotEmpty() && tracks.size < MAX_SAF_FILES) {
            val (dirDocId, depth) = queue.removeFirst()
            if (!visitedDirs.add(dirDocId) || depth > MAX_SAF_DEPTH) continue

            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, dirDocId)
            try {
                appContext.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                    val docIdCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val sizeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)

                    while (cursor.moveToNext() && tracks.size < MAX_SAF_FILES) {
                        val childDocId = cursor.getString(docIdCol) ?: continue
                        val displayName = cursor.getString(nameCol)
                        val mimeType = cursor.getString(mimeCol)
                        val sizeBytes = cursor.getLong(sizeCol)

                        if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth + 1 <= MAX_SAF_DEPTH) {
                                queue.addLast(childDocId to (depth + 1))
                            }
                            continue
                        }

                        val format = LocalAudioMetadataHelper.detectAudioFormat(displayName, mimeType)
                            ?: continue
                        if (sizeBytes in 1L..32_767L) continue

                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childDocId)
                        val track = extractSafTrackMetadata(docUri, displayName, format)
                        if (track != null) {
                            tracks.add(track)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed scanning SAF directory $dirDocId", e)
            }
        }
        return tracks
    }

    private fun extractSafTrackMetadata(
        docUri: Uri,
        displayName: String?,
        format: LocalAudioFormat
    ): Track? {
        val trackKey = Track.buildTrackKey(MusicSource.LOCAL, docUri.toString())
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(appContext, docUri)
            val rawTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val rawArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            val rawAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val rawGenre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0

            val artworkUrl = cacheEmbeddedArtwork(trackKey) { retriever.embeddedPicture }

            Track(
                trackKey = trackKey,
                source = MusicSource.LOCAL,
                sourceTrackId = docUri.toString(),
                title = LocalAudioMetadataHelper.cleanFallbackTitle(displayName, rawTitle),
                artist = LocalAudioMetadataHelper.cleanArtist(rawArtist),
                album = rawAlbum?.takeIf { it.isNotBlank() } ?: format.label,
                artworkUrl = artworkUrl,
                streamUrl = docUri.toString(),
                durationSec = (durationMs / 1000L).toInt().coerceAtLeast(0),
                liveStream = false,
                genre = rawGenre?.takeIf { it.isNotBlank() } ?: format.label,
                bitrateLabel = LocalAudioMetadataHelper.formatBitrateBadge(format, bitrateBps)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Metadata extraction failed for $docUri, using filename fallback", e)
            Track(
                trackKey = trackKey,
                source = MusicSource.LOCAL,
                sourceTrackId = docUri.toString(),
                title = LocalAudioMetadataHelper.cleanFallbackTitle(displayName, null),
                artist = "Unknown Artist",
                album = format.label,
                artworkUrl = "",
                streamUrl = docUri.toString(),
                durationSec = 0,
                liveStream = false,
                genre = format.label,
                bitrateLabel = format.label
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun resolveMediaStoreArtworkUrl(
        trackKey: String,
        audioUri: Uri,
        albumId: Long
    ): String {
        val cached = File(artworkCacheDir, "$trackKey.jpg")
        if (cached.exists() && cached.length() > 0L) {
            return Uri.fromFile(cached).toString()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val bitmap = runCatching {
                appContext.contentResolver.loadThumbnail(audioUri, Size(400, 400), null)
            }.getOrNull()
            if (bitmap != null) {
                val saved = writeBitmapToCache(cached, bitmap)
                bitmap.recycle()
                if (saved != null) return saved
            }
        }

        if (albumId > 0L) {
            val albumArtUri = ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"),
                albumId
            )
            val hasStream = runCatching {
                appContext.contentResolver.openInputStream(albumArtUri)?.use { true } ?: false
            }.getOrDefault(false)
            if (hasStream) {
                return albumArtUri.toString()
            }
        }

        return cacheEmbeddedArtwork(trackKey) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(appContext, audioUri)
                retriever.embeddedPicture
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }
    }

    private fun cacheEmbeddedArtwork(
        trackKey: String,
        bytesProvider: () -> ByteArray?
    ): String {
        val cached = File(artworkCacheDir, "$trackKey.jpg")
        if (cached.exists() && cached.length() > 0L) {
            return Uri.fromFile(cached).toString()
        }
        val bytes = bytesProvider() ?: return ""
        if (bytes.isEmpty()) return ""
        return runCatching {
            FileOutputStream(cached).use { out ->
                out.write(bytes)
            }
            Uri.fromFile(cached).toString()
        }.getOrDefault("")
    }

    private fun writeBitmapToCache(file: File, bitmap: Bitmap): String? {
        return runCatching {
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
            }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    private fun saveCachedIndex(tracks: List<Track>, scannedAtMs: Long) {
        try {
            val arr = JSONArray()
            for (track in tracks) {
                arr.put(
                    JSONObject().apply {
                        put("trackKey", track.trackKey)
                        put("sourceTrackId", track.sourceTrackId)
                        put("title", track.title)
                        put("artist", track.artist)
                        put("album", track.album)
                        put("artworkUrl", track.artworkUrl)
                        put("streamUrl", track.streamUrl)
                        put("durationSec", track.durationSec)
                        put("genre", track.genre)
                        put("bitrateLabel", track.bitrateLabel)
                    }
                )
            }
            val root = JSONObject().apply {
                put("scannedAtMs", scannedAtMs)
                put("tracks", arr)
            }
            indexFile.writeText(root.toString())
        } catch (e: Exception) {
            Log.w(TAG, "Failed saving cached local music index", e)
        }
    }

    companion object {
        private const val TAG = "LocalMusicRepo"
        private const val MAX_SAF_DEPTH = 8
        private const val MAX_SAF_FILES = 1500
    }
}
