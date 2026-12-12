package com.example.data.firestore

import android.content.Context
import com.example.R
import com.example.model.FavoriteTrackDoc
import com.example.model.HistoryTrackDoc
import com.example.model.PlaylistTrackDoc
import com.example.model.Track
import com.example.model.UserPlaylistDoc
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SnapshotMetadata
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

enum class CloudSyncStatus {
    SYNCED,
    SYNCING,
    OFFLINE_CACHE
}

data class SyncedItems<T>(
    val items: List<T>,
    val syncStatus: CloudSyncStatus = CloudSyncStatus.SYNCED
)

class LibraryRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(createConfiguredFirestore(context))

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing library.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user access." }
        }
        return uid
    }

    private fun SnapshotMetadata.toCloudSyncStatus(): CloudSyncStatus = when {
        hasPendingWrites() -> CloudSyncStatus.SYNCING
        isFromCache() -> CloudSyncStatus.OFFLINE_CACHE
        else -> CloudSyncStatus.SYNCED
    }

    fun observeFavorites(userId: String): Flow<List<FavoriteTrackDoc>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/favorites"
        emitAll(
            db.collection("users").document(uid).collection("favorites")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FavoriteTrackDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeHistory(userId: String): Flow<List<HistoryTrackDoc>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/history"
        emitAll(
            db.collection("users").document(uid).collection("history")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(40)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        HistoryTrackDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePlaylists(userId: String): Flow<SyncedItems<UserPlaylistDoc>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/playlists"
        emitAll(
            db.collection("users").document(uid).collection("playlists")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val docs = snapshot.toObjects(
                        UserPlaylistDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    SyncedItems(
                        items = docs,
                        syncStatus = snapshot.metadata.toCloudSyncStatus()
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observePlaylistTracks(userId: String, playlistId: String): Flow<SyncedItems<PlaylistTrackDoc>> = flow {
        val uid = requireUserId(userId)
        require(playlistId.isNotBlank()) { "Playlist ID must not be blank" }
        val path = "users/$uid/playlists/$playlistId/tracks"
        emitAll(
            db.collection("users").document(uid)
                .collection("playlists").document(playlistId)
                .collection("tracks")
                .orderBy("position", Query.Direction.ASCENDING)
                .snapshots(MetadataChanges.INCLUDE)
                .map { snapshot ->
                    val docs = snapshot.toObjects(
                        PlaylistTrackDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    SyncedItems(
                        items = docs,
                        syncStatus = snapshot.metadata.toCloudSyncStatus()
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun syncPendingWrites(userId: String): Result<Unit> {
        val path = "users/$userId/playlists"
        return try {
            requireUserId(userId)
            withTimeoutOrNull(8000L) {
                db.waitForPendingWrites().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    suspend fun toggleFavorite(userId: String, track: Track, currentlyFavorite: Boolean): Result<Boolean> {
        val docId = sanitizeDocId(track.trackKey)
        var docPath = "users/$userId/favorites/$docId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("favorites").document(docId)
            docPath = docRef.path
            if (currentlyFavorite) {
                docRef.delete().await()
                Result.success(false)
            } else {
                val payload = buildTrackPayload(uid, docId, track)
                docRef.set(payload).await()
                Result.success(true)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(
                e,
                if (currentlyFavorite) OperationType.DELETE else OperationType.CREATE,
                docPath
            )
            Result.failure(e)
        }
    }

    suspend fun recordHistory(userId: String, track: Track): Result<Unit> {
        val docId = sanitizeDocId(track.trackKey)
        var docPath = "users/$userId/history/$docId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("history").document(docId)
            docPath = docRef.path
            val existing = runCatching { docRef.get().await() }.getOrNull()
            if (existing != null && existing.exists()) {
                val updateMap = mutableMapOf<String, Any>(
                    "title" to track.title.trim().ifBlank { "Untitled Track" }.take(200),
                    "artist" to track.artist.trim().ifBlank { "Unknown Artist" }.take(200),
                    "streamUrl" to track.streamUrl.take(1500),
                    "durationSec" to track.durationSec.coerceIn(0, 86400).toLong(),
                    "liveStream" to track.liveStream,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (track.album.isNotBlank()) updateMap["album"] = track.album.take(200)
                if (track.artworkUrl.isNotBlank()) updateMap["artworkUrl"] = track.artworkUrl.take(1000)
                docRef.update(updateMap).await()
            } else {
                docRef.set(buildTrackPayload(uid, docId, track)).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createPlaylist(userId: String, name: String, description: String): Result<String> {
        var docPath = "users/$userId/playlists"
        return try {
            val uid = requireUserId(userId)
            val cleanName = name.trim().take(80)
            require(cleanName.isNotEmpty()) { "Playlist name cannot be empty." }
            val cleanDesc = description.trim().take(300)
            val docRef = db.collection("users").document(uid).collection("playlists").document()
            docPath = docRef.path
            val payload = mutableMapOf<String, Any>(
                "userId" to uid,
                "name" to cleanName,
                "trackCount" to 0L,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (cleanDesc.isNotEmpty()) {
                payload["description"] = cleanDesc
            }
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updatePlaylist(
        userId: String,
        playlistId: String,
        name: String,
        description: String
    ): Result<Unit> {
        var docPath = "users/$userId/playlists/$playlistId"
        return try {
            val uid = requireUserId(userId)
            require(playlistId.isNotBlank()) { "Playlist ID cannot be blank" }
            val cleanName = name.trim().take(80)
            require(cleanName.isNotEmpty()) { "Playlist name cannot be empty." }
            val cleanDesc = description.trim().take(300)

            val playlistRef = db.collection("users").document(uid).collection("playlists").document(playlistId)
            docPath = playlistRef.path
            playlistRef.update(
                mapOf(
                    "name" to cleanName,
                    "description" to cleanDesc,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deletePlaylist(userId: String, playlistId: String): Result<Unit> {
        var docPath = "users/$userId/playlists/$playlistId"
        return try {
            val uid = requireUserId(userId)
            require(playlistId.isNotBlank()) { "Playlist ID cannot be blank" }
            val playlistRef = db.collection("users").document(uid).collection("playlists").document(playlistId)
            docPath = playlistRef.path
            val tracksSnap = playlistRef.collection("tracks").get().await()
            val trackChunks = tracksSnap.documents.chunked(450)
            if (trackChunks.isEmpty()) {
                val batch = db.batch()
                batch.delete(playlistRef)
                batch.commit().await()
            } else {
                trackChunks.forEachIndexed { idx, chunk ->
                    val batch = db.batch()
                    for (doc in chunk) {
                        batch.delete(doc.reference)
                    }
                    if (idx == trackChunks.lastIndex) {
                        batch.delete(playlistRef)
                    }
                    batch.commit().await()
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun addTrackToPlaylist(
        userId: String,
        playlistId: String,
        track: Track,
        currentCount: Long,
        nextPosition: Long = currentCount
    ): Result<Unit> {
        var docPath = "users/$userId/playlists/$playlistId/tracks"
        return try {
            val uid = requireUserId(userId)
            require(playlistId.isNotBlank()) { "Playlist ID cannot be blank" }
            val docId = sanitizeDocId(track.trackKey)
            val playlistRef = db.collection("users").document(uid).collection("playlists").document(playlistId)
            val entryRef = playlistRef.collection("tracks").document(docId)
            docPath = entryRef.path

            val existing = runCatching { entryRef.get().await() }.getOrNull()
            if (existing != null && existing.exists()) {
                return Result.success(Unit)
            }

            val payload = buildTrackPayload(uid, docId, track).toMutableMap()
            payload["playlistId"] = playlistId
            payload["position"] = nextPosition.coerceIn(0L, 10000L)

            val playlistUpdates = mutableMapOf<String, Any>(
                "trackCount" to FieldValue.increment(1L),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (track.artworkUrl.isNotBlank()) {
                playlistUpdates["coverUrl"] = track.artworkUrl.take(1000)
            }

            val batch = db.batch()
            batch.set(entryRef, payload)
            batch.update(playlistRef, playlistUpdates)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeTrackFromPlaylist(
        userId: String,
        playlistId: String,
        entryId: String,
        knownTrackCount: Long = 1L
    ): Result<Unit> {
        var docPath = "users/$userId/playlists/$playlistId/tracks/$entryId"
        return try {
            val uid = requireUserId(userId)
            require(playlistId.isNotBlank() && entryId.isNotBlank()) { "IDs must not be blank" }
            val playlistRef = db.collection("users").document(uid).collection("playlists").document(playlistId)
            val entryRef = playlistRef.collection("tracks").document(entryId)
            docPath = entryRef.path

            val countUpdate: Any = if (knownTrackCount <= 0L) 0L else FieldValue.increment(-1L)
            val batch = db.batch()
            batch.delete(entryRef)
            batch.update(
                playlistRef,
                mapOf(
                    "trackCount" to countUpdate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun swapPlaylistTrackOrder(
        userId: String,
        playlistId: String,
        tracks: List<PlaylistTrackDoc>,
        firstIndex: Int,
        secondIndex: Int
    ): Result<Unit> {
        var docPath = "users/$userId/playlists/$playlistId/tracks"
        return try {
            val uid = requireUserId(userId)
            require(playlistId.isNotBlank()) { "Playlist ID cannot be blank" }
            if (firstIndex !in tracks.indices || secondIndex !in tracks.indices || firstIndex == secondIndex) {
                return Result.success(Unit)
            }

            val reordered = tracks.toMutableList()
            val moved = reordered.removeAt(firstIndex)
            reordered.add(secondIndex, moved)

            val playlistRef = db.collection("users").document(uid).collection("playlists").document(playlistId)
            val batch = db.batch()
            reordered.forEachIndexed { idx, doc ->
                val targetPos = idx.toLong().coerceIn(0L, 10000L)
                if (doc.position != targetPos) {
                    val entryRef = playlistRef.collection("tracks").document(doc.id)
                    batch.update(
                        entryRef,
                        mapOf(
                            "position" to targetPos,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }

            val playlistUpdates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val firstCover = reordered.firstOrNull()?.artworkUrl?.takeIf { it.isNotBlank() }
            if (firstCover != null) {
                playlistUpdates["coverUrl"] = firstCover.take(1000)
            }
            batch.update(playlistRef, playlistUpdates)
            batch.commit().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").trim('_')
        return cleaned.ifBlank { "track_${System.currentTimeMillis()}" }.take(128)
    }

    private fun buildTrackPayload(uid: String, trackKey: String, track: Track): Map<String, Any> {
        val cleanTitle = track.title.trim().ifBlank { "Untitled Track" }.take(200)
        val cleanArtist = track.artist.trim().ifBlank { "Unknown Artist" }.take(200)
        val cleanStreamUrl = track.streamUrl.trim().take(1500)
        require(cleanStreamUrl.isNotEmpty()) { "Stream URL cannot be empty" }
        return mapOf(
            "userId" to uid,
            "trackKey" to trackKey,
            "sourceId" to track.source.id,
            "title" to cleanTitle,
            "artist" to cleanArtist,
            "album" to track.album.trim().take(200).ifBlank { null },
            "artworkUrl" to track.artworkUrl.trim().take(1000).ifBlank { null },
            "streamUrl" to cleanStreamUrl,
            "durationSec" to track.durationSec.coerceIn(0, 86400).toLong(),
            "liveStream" to track.liveStream,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null } as Map<String, Any>
    }

    companion object {
        fun createConfiguredFirestore(context: Context): FirebaseFirestore {
            val databaseId = context.applicationContext.getString(R.string.firestore_database_id)
            val db = FirebaseFirestore.getInstance(databaseId)
            runCatching {
                val settings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(PersistentCacheSettings.newBuilder().build())
                    .build()
                db.firestoreSettings = settings
            }
            return db
        }
    }
}
