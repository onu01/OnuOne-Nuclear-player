package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.firestore.CloudSyncStatus
import com.example.model.FavoriteTrackDoc
import com.example.model.HistoryTrackDoc
import com.example.model.LocalAudioFormat
import com.example.model.LocalAudioMetadataHelper
import com.example.model.LocalMusicUiState
import com.example.model.PlaylistTrackDoc
import com.example.model.Track
import com.example.model.UserPlaylistDoc
import com.example.player.PlaybackUiState
import com.example.ui.UiState
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.TrackArtwork
import com.example.ui.components.TrackRowItem
import com.example.ui.theme.MonoLabelStyle

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    favoritesState: UiState<List<FavoriteTrackDoc>>,
    playlistsState: UiState<List<UserPlaylistDoc>>,
    historyState: UiState<List<HistoryTrackDoc>>,
    localMusicState: LocalMusicUiState = LocalMusicUiState(),
    playlistSyncStatus: CloudSyncStatus,
    selectedPlaylist: UserPlaylistDoc?,
    selectedPlaylistTracks: UiState<List<PlaylistTrackDoc>>,
    playbackState: PlaybackUiState,
    favoriteKeys: Set<String>,
    onOpenPlaylist: (String?) -> Unit,
    onCreatePlaylistClicked: () -> Unit,
    onEditPlaylist: (UserPlaylistDoc) -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onRemovePlaylistTrack: (playlistId: String, entryId: String) -> Unit,
    onMovePlaylistTrack: (playlistId: String, index: Int, moveUp: Boolean) -> Unit,
    onSyncPlaylistsNow: () -> Unit,
    onScanLocalDevice: () -> Unit = {},
    onPickLocalFolder: () -> Unit = {},
    onRemoveLocalFolder: (String) -> Unit = {},
    onSelectLocalFormatFilter: (LocalAudioFormat?) -> Unit = {},
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onPlayQueueShuffled: (List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onStartEndlessRadio: (Track) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (selectedPlaylist != null) {
        BackHandler { onOpenPlaylist(null) }
        PlaylistDetailView(
            playlist = selectedPlaylist,
            tracksState = selectedPlaylistTracks,
            syncStatus = playlistSyncStatus,
            playbackState = playbackState,
            favoriteKeys = favoriteKeys,
            onBack = { onOpenPlaylist(null) },
            onEditPlaylist = { onEditPlaylist(selectedPlaylist) },
            onDeletePlaylist = { onDeletePlaylist(selectedPlaylist.id) },
            onSyncPlaylistsNow = onSyncPlaylistsNow,
            onPlayTrack = onPlayTrack,
            onPlayShuffled = onPlayQueueShuffled,
            onToggleFavorite = onToggleFavorite,
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onAddToPlaylist = onAddToPlaylist,
            onStartEndlessRadio = onStartEndlessRadio,
            onRemoveTrack = { entryId -> onRemovePlaylistTrack(selectedPlaylist.id, entryId) },
            onMoveTrack = { index, moveUp -> onMovePlaylistTrack(selectedPlaylist.id, index, moveUp) },
            modifier = modifier
        )
        return
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Favorites", "Playlists", "History", stringResource(R.string.local_tab))

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.nav_library),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            if (selectedTab == 1) {
                FilledTonalButton(
                    onClick = onCreatePlaylistClicked,
                    modifier = Modifier.testTag("create_playlist_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Playlist")
                }
            }
        }

        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        ) {
            tabs.forEachIndexed { index, title ->
                SegmentedButton(
                    selected = selectedTab == index,
                    onClick = { selectedTab = index },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = tabs.size),
                    label = {
                        Text(
                            text = title,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("library_tab_${title.lowercase()}")
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        when (selectedTab) {
            0 -> FavoritesTab(
                state = favoritesState,
                playbackState = playbackState,
                onPlayTrack = onPlayTrack,
                onPlayShuffled = onPlayQueueShuffled,
                onToggleFavorite = onToggleFavorite,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onAddToPlaylist = onAddToPlaylist,
                onStartEndlessRadio = onStartEndlessRadio
            )
            1 -> PlaylistsTab(
                state = playlistsState,
                syncStatus = playlistSyncStatus,
                onSyncNow = onSyncPlaylistsNow,
                onOpenPlaylist = { onOpenPlaylist(it.id) },
                onCreatePlaylist = onCreatePlaylistClicked,
                onEditPlaylist = onEditPlaylist,
                onDeletePlaylist = { onDeletePlaylist(it.id) }
            )
            2 -> HistoryTab(
                state = historyState,
                playbackState = playbackState,
                favoriteKeys = favoriteKeys,
                onPlayTrack = onPlayTrack,
                onToggleFavorite = onToggleFavorite,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onAddToPlaylist = onAddToPlaylist,
                onStartEndlessRadio = onStartEndlessRadio
            )
            else -> LocalMusicTab(
                localState = localMusicState,
                playbackState = playbackState,
                favoriteKeys = favoriteKeys,
                onScanDevice = onScanLocalDevice,
                onPickFolder = onPickLocalFolder,
                onRemoveFolder = onRemoveLocalFolder,
                onSelectFormat = onSelectLocalFormatFilter,
                onPlayTrack = onPlayTrack,
                onPlayShuffled = onPlayQueueShuffled,
                onToggleFavorite = onToggleFavorite,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onAddToPlaylist = onAddToPlaylist,
                onStartEndlessRadio = onStartEndlessRadio
            )
        }
    }
}

@Composable
private fun PlaylistSyncStatusBanner(
    syncStatus: CloudSyncStatus,
    onSyncNow: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (icon, label, tint) = when (syncStatus) {
        CloudSyncStatus.SYNCED -> Triple(
            Icons.Rounded.CloudDone,
            "Cloud Synced Across Devices",
            MaterialTheme.colorScheme.primary
        )
        CloudSyncStatus.SYNCING -> Triple(
            Icons.Rounded.CloudSync,
            "Syncing Playlists to Cloud...",
            MaterialTheme.colorScheme.secondary
        )
        CloudSyncStatus.OFFLINE_CACHE -> Triple(
            Icons.Rounded.CloudOff,
            "Offline Cache • Queued for Auto-Sync",
            MaterialTheme.colorScheme.tertiary
        )
    }

    Surface(
        color = tint.copy(alpha = 0.12f),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onSyncNow)
            .testTag("playlist_sync_banner")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                style = MonoLabelStyle,
                color = tint,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "SYNC NOW",
                style = MonoLabelStyle,
                color = tint
            )
        }
    }
}

@Composable
private fun FavoritesTab(
    state: UiState<List<FavoriteTrackDoc>>,
    playbackState: PlaybackUiState,
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onPlayShuffled: (List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onStartEndlessRadio: (Track) -> Unit
) {
    when (state) {
        UiState.Loading -> LoadingCentered()
        is UiState.Error -> Box(Modifier.padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Rounded.FavoriteBorder,
                title = "Could Not Load Favorites",
                subtitle = state.message
            )
        }
        is UiState.Success -> {
            val tracks = remember(state.data) { state.data.map { it.toTrack() } }
            if (tracks.isEmpty()) {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.FavoriteBorder,
                        title = stringResource(R.string.empty_favorites_title),
                        subtitle = stringResource(R.string.empty_favorites_subtitle)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { onPlayTrack(tracks.first(), tracks) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Play All (${tracks.size})")
                            }
                            OutlinedButton(
                                onClick = { onPlayShuffled(tracks) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Shuffle")
                            }
                        }
                    }
                    items(tracks, key = { it.trackKey }) { track ->
                        val isCurrent = playbackState.currentTrack?.trackKey == track.trackKey
                        TrackRowItem(
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && playbackState.isPlaying,
                            isFavorite = true,
                            onPlay = { onPlayTrack(track, tracks) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onStartEndlessRadio = { onStartEndlessRadio(track) },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistsTab(
    state: UiState<List<UserPlaylistDoc>>,
    syncStatus: CloudSyncStatus,
    onSyncNow: () -> Unit,
    onOpenPlaylist: (UserPlaylistDoc) -> Unit,
    onCreatePlaylist: () -> Unit,
    onEditPlaylist: (UserPlaylistDoc) -> Unit,
    onDeletePlaylist: (UserPlaylistDoc) -> Unit
) {
    when (state) {
        UiState.Loading -> LoadingCentered()
        is UiState.Error -> Box(Modifier.padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Rounded.LibraryMusic,
                title = "Could Not Load Playlists",
                subtitle = state.message
            )
        }
        is UiState.Success -> {
            Column(modifier = Modifier.fillMaxSize()) {
                PlaylistSyncStatusBanner(
                    syncStatus = syncStatus,
                    onSyncNow = onSyncNow,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                if (state.data.isEmpty()) {
                    Box(Modifier.padding(16.dp)) {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Rounded.QueueMusic,
                            title = stringResource(R.string.empty_playlists_title),
                            subtitle = stringResource(R.string.empty_playlists_subtitle),
                            actionLabel = "Create Playlist",
                            onAction = onCreatePlaylist
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(state.data, key = { it.id }) { playlist ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onOpenPlaylist(playlist) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TrackArtwork(
                                        artworkUrl = playlist.coverUrl.orEmpty(),
                                        contentDescription = playlist.name,
                                        size = 56.dp,
                                        cornerRadius = 12.dp
                                    )
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = playlist.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${playlist.trackCount.coerceAtLeast(0L)} tracks" +
                                                (playlist.description?.takeIf { it.isNotBlank() }?.let { " • $it" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onEditPlaylist(playlist) },
                                        modifier = Modifier.testTag("edit_playlist_button_${playlist.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "Edit Playlist",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onDeletePlaylist(playlist) }) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete Playlist",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryTab(
    state: UiState<List<HistoryTrackDoc>>,
    playbackState: PlaybackUiState,
    favoriteKeys: Set<String>,
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onStartEndlessRadio: (Track) -> Unit
) {
    when (state) {
        UiState.Loading -> LoadingCentered()
        is UiState.Error -> Box(Modifier.padding(16.dp)) {
            EmptyStateCard(
                icon = Icons.Rounded.History,
                title = "Could Not Load History",
                subtitle = state.message
            )
        }
        is UiState.Success -> {
            val tracks = remember(state.data) { state.data.map { it.toTrack() } }
            if (tracks.isEmpty()) {
                Box(Modifier.padding(16.dp)) {
                    EmptyStateCard(
                        icon = Icons.Rounded.History,
                        title = stringResource(R.string.empty_history_title),
                        subtitle = stringResource(R.string.empty_history_subtitle)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(tracks, key = { it.trackKey }) { track ->
                        val isCurrent = playbackState.currentTrack?.trackKey == track.trackKey
                        TrackRowItem(
                            track = track,
                            isCurrent = isCurrent,
                            isPlaying = isCurrent && playbackState.isPlaying,
                            isFavorite = track.trackKey in favoriteKeys,
                            onPlay = { onPlayTrack(track, tracks) },
                            onToggleFavorite = { onToggleFavorite(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onAddToPlaylist = { onAddToPlaylist(track) },
                            onStartEndlessRadio = { onStartEndlessRadio(track) },
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailView(
    playlist: UserPlaylistDoc,
    tracksState: UiState<List<PlaylistTrackDoc>>,
    syncStatus: CloudSyncStatus,
    playbackState: PlaybackUiState,
    favoriteKeys: Set<String>,
    onBack: () -> Unit,
    onEditPlaylist: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onSyncPlaylistsNow: () -> Unit,
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onPlayShuffled: (List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onStartEndlessRadio: (Track) -> Unit,
    onRemoveTrack: (String) -> Unit,
    onMoveTrack: (index: Int, moveUp: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back to Playlists"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlist.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!playlist.description.isNullOrBlank()) {
                    Text(
                        text = playlist.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            IconButton(
                onClick = onEditPlaylist,
                modifier = Modifier.testTag("detail_edit_playlist_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Edit,
                    contentDescription = "Edit Playlist"
                )
            }
            IconButton(onClick = onDeletePlaylist) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Delete Playlist",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }

        PlaylistSyncStatusBanner(
            syncStatus = syncStatus,
            onSyncNow = onSyncPlaylistsNow,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        when (tracksState) {
            UiState.Loading -> LoadingCentered()
            is UiState.Error -> Box(Modifier.padding(16.dp)) {
                EmptyStateCard(
                    icon = Icons.Rounded.LibraryMusic,
                    title = "Could Not Load Tracks",
                    subtitle = tracksState.message
                )
            }
            is UiState.Success -> {
                val docs = tracksState.data
                val tracks = remember(docs) { docs.map { it.toTrack() } }
                if (tracks.isEmpty()) {
                    Box(Modifier.padding(16.dp)) {
                        EmptyStateCard(
                            icon = Icons.Rounded.LibraryMusic,
                            title = "Playlist Is Empty",
                            subtitle = "Use the overflow menu on any track in Discover or Search to add songs here."
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { onPlayTrack(tracks.first(), tracks) },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Play (${tracks.size})")
                                }
                                OutlinedButton(
                                    onClick = { onPlayShuffled(tracks) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Shuffle")
                                }
                            }
                        }
                        itemsIndexed(docs, key = { _, doc -> doc.id }) { index, doc ->
                            val track = doc.toTrack()
                            val isCurrent = playbackState.currentTrack?.trackKey == track.trackKey
                            TrackRowItem(
                                track = track,
                                isCurrent = isCurrent,
                                isPlaying = isCurrent && playbackState.isPlaying,
                                isFavorite = track.trackKey in favoriteKeys,
                                onPlay = { onPlayTrack(track, tracks) },
                                onToggleFavorite = { onToggleFavorite(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onAddToPlaylist = { onAddToPlaylist(track) },
                                onStartEndlessRadio = { onStartEndlessRadio(track) },
                                onRemove = { onRemoveTrack(doc.id) },
                                onMoveUp = if (index > 0) ({ onMoveTrack(index, true) }) else null,
                                onMoveDown = if (index < docs.lastIndex) ({ onMoveTrack(index, false) }) else null,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalMusicTab(
    localState: LocalMusicUiState,
    playbackState: PlaybackUiState,
    favoriteKeys: Set<String>,
    onScanDevice: () -> Unit,
    onPickFolder: () -> Unit,
    onRemoveFolder: (String) -> Unit,
    onSelectFormat: (LocalAudioFormat?) -> Unit,
    onPlayTrack: (Track, List<Track>?) -> Unit,
    onPlayShuffled: (List<Track>) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onStartEndlessRadio: (Track) -> Unit
) {
    val filteredTracks = remember(localState.tracks, localState.selectedFormat) {
        LocalAudioMetadataHelper.filterLocalTracks(
            tracks = localState.tracks,
            query = "",
            formatFilter = localState.selectedFormat
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.local_music_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = when {
                                    localState.isScanning -> stringResource(R.string.local_scanning_status)
                                    localState.tracks.isNotEmpty() ->
                                        "${localState.tracks.size} indexed • ${localState.mp3Count} MP3 • ${localState.flacCount} FLAC"
                                    localState.hasAudioPermission ->
                                        "Audio permission granted • Ready to scan MP3 & FLAC"
                                    else ->
                                        "Scan whole device storage or add a music folder"
                                },
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onScanDevice,
                            enabled = !localState.isScanning,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("local_scan_device_button")
                        ) {
                            if (localState.isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (localState.hasAudioPermission) {
                                    stringResource(R.string.local_rescan)
                                } else {
                                    stringResource(R.string.local_scan_device)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onPickFolder,
                            enabled = !localState.isScanning,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("local_add_folder_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.local_add_folder),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (localState.folders.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            localState.folders.forEach { folder ->
                                InputChip(
                                    selected = true,
                                    onClick = { onRemoveFolder(folder.uriString) },
                                    label = {
                                        Text(
                                            text = folder.displayName,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    trailingIcon = {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Remove folder ${folder.displayName}",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        if (localState.tracks.isNotEmpty()) {
            item {
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        FilterChip(
                            selected = localState.selectedFormat == null,
                            onClick = { onSelectFormat(null) },
                            label = { Text("All (${localState.tracks.size})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("local_filter_all")
                        )
                    }
                    item {
                        FilterChip(
                            selected = localState.selectedFormat == LocalAudioFormat.MP3,
                            onClick = { onSelectFormat(LocalAudioFormat.MP3) },
                            label = { Text("MP3 (${localState.mp3Count})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("local_filter_mp3")
                        )
                    }
                    item {
                        FilterChip(
                            selected = localState.selectedFormat == LocalAudioFormat.FLAC,
                            onClick = { onSelectFormat(LocalAudioFormat.FLAC) },
                            label = { Text("FLAC (${localState.flacCount})") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("local_filter_flac")
                        )
                    }
                }
            }

            if (filteredTracks.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onPlayTrack(filteredTracks.first(), filteredTracks) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play All (${filteredTracks.size})")
                        }
                        OutlinedButton(
                            onClick = { onPlayShuffled(filteredTracks) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle")
                        }
                    }
                }
            }
        }

        when {
            localState.isScanning && localState.tracks.isEmpty() -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.local_scanning_status),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            filteredTracks.isEmpty() -> {
                item {
                    Box(modifier = Modifier.padding(16.dp)) {
                        EmptyStateCard(
                            icon = Icons.Rounded.MusicNote,
                            title = if (localState.tracks.isNotEmpty() && localState.selectedFormat != null) {
                                "No ${localState.selectedFormat.label} Files Found"
                            } else {
                                stringResource(R.string.empty_local_title)
                            },
                            subtitle = if (localState.tracks.isNotEmpty() && localState.selectedFormat != null) {
                                "Switch back to All formats or add a folder containing ${localState.selectedFormat.label} audio."
                            } else {
                                localState.errorMessage ?: stringResource(R.string.empty_local_subtitle)
                            },
                            actionLabel = if (localState.tracks.isEmpty()) {
                                if (localState.hasAudioPermission) {
                                    stringResource(R.string.local_rescan)
                                } else {
                                    stringResource(R.string.local_scan_device)
                                }
                            } else {
                                null
                            },
                            onAction = if (localState.tracks.isEmpty()) onScanDevice else null
                        )
                    }
                }
            }
            else -> {
                items(filteredTracks, key = { it.trackKey }) { track ->
                    val isCurrent = playbackState.currentTrack?.trackKey == track.trackKey
                    TrackRowItem(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && playbackState.isPlaying,
                        isFavorite = track.trackKey in favoriteKeys,
                        onPlay = { onPlayTrack(track, filteredTracks) },
                        onToggleFavorite = { onToggleFavorite(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onAddToPlaylist = { onAddToPlaylist(track) },
                        onStartEndlessRadio = { onStartEndlessRadio(track) },
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LoadingCentered() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
    }
}
