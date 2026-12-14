package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import com.example.R
import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusSettings
import com.example.model.EqualizerUiState
import com.example.model.PhoneCallFocusBehavior
import com.example.model.ReplayGainActiveState
import com.example.model.ReplayGainSettings
import com.example.model.SleepTimerState
import com.example.model.Track
import com.example.model.VisualizerFrame
import com.example.model.VisualizerMode
import com.example.model.formatSleepBadgeLabel
import com.example.player.PlaybackUiState
import com.example.ui.components.CompactVisualizerStrip
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.LivePulseDot
import com.example.ui.components.SourceBadge
import com.example.ui.components.StudioVisualizerStage
import com.example.ui.components.SyncedLyricsView
import com.example.ui.components.TrackArtwork
import com.example.ui.components.formatSignedDb
import com.example.ui.components.formatTimeMs
import com.example.ui.theme.MonoLabelStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    playbackState: PlaybackUiState,
    equalizerState: EqualizerUiState,
    sleepTimerState: SleepTimerState,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onJumpToQueueIndex: (Int) -> Unit,
    onRemoveFromQueue: (Int) -> Unit,
    onToggleEndlessRadio: (Boolean) -> Unit = {},
    onRefreshEndlessRadio: () -> Unit = {},
    visualizerFrame: VisualizerFrame = VisualizerFrame(),
    audioFocusSettings: AudioFocusSettings = AudioFocusSettings(),
    audioFocusState: AudioFocusActiveState = AudioFocusActiveState.IDLE,
    onOpenAudioFocus: () -> Unit = {},
    replayGainSettings: ReplayGainSettings = ReplayGainSettings(),
    replayGainState: ReplayGainActiveState = ReplayGainActiveState(),
    onOpenReplayGain: () -> Unit = {}
) {
    val track = playbackState.currentTrack ?: return
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedSection by remember { mutableIntStateOf(0) }
    val sections = listOf("Player", stringResource(R.string.lyrics_tab), stringResource(R.string.queue_tab))

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            MaterialTheme.colorScheme.surface,
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        modifier = Modifier.size(30.dp)
                    )
                }
                Text(
                    text = stringResource(R.string.now_playing),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenSleepTimer,
                        modifier = Modifier.testTag("now_playing_sleep_timer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bedtime,
                            contentDescription = "Sleep Timer",
                            tint = if (sleepTimerState.isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    IconButton(
                        onClick = onOpenEqualizer,
                        modifier = Modifier.testTag("now_playing_eq_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Audio Equalizer",
                            tint = if (equalizerState.enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    IconButton(onClick = { onAddToPlaylist(track) }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = "Add to Playlist"
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                sections.forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = selectedSection == index,
                        onClick = { selectedSection = index },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = sections.size),
                        label = { Text(label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            when (selectedSection) {
                0 -> PlayerControlsSection(
                    track = track,
                    playbackState = playbackState,
                    equalizerState = equalizerState,
                    sleepTimerState = sleepTimerState,
                    visualizerFrame = visualizerFrame,
                    isFavorite = isFavorite,
                    onOpenEqualizer = onOpenEqualizer,
                    onOpenSleepTimer = onOpenSleepTimer,
                    onTogglePlayPause = onTogglePlayPause,
                    onSkipNext = onSkipNext,
                    onSkipPrevious = onSkipPrevious,
                    onSeekTo = onSeekTo,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onToggleFavorite = { onToggleFavorite(track) },
                    onToggleEndlessRadio = { onToggleEndlessRadio(!playbackState.endlessRadioEnabled) },
                    audioFocusSettings = audioFocusSettings,
                    audioFocusState = audioFocusState,
                    onOpenAudioFocus = onOpenAudioFocus,
                    replayGainSettings = replayGainSettings,
                    replayGainState = replayGainState,
                    onOpenReplayGain = onOpenReplayGain
                )
                1 -> LyricsSection(
                    playbackState = playbackState,
                    onSeekTo = onSeekTo
                )
                else -> QueueSection(
                    playbackState = playbackState,
                    onJumpToIndex = onJumpToQueueIndex,
                    onRemoveAt = onRemoveFromQueue,
                    onToggleEndlessRadio = onToggleEndlessRadio,
                    onRefreshEndlessRadio = onRefreshEndlessRadio
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerControlsSection(
    track: Track,
    playbackState: PlaybackUiState,
    equalizerState: EqualizerUiState,
    sleepTimerState: SleepTimerState,
    visualizerFrame: VisualizerFrame,
    isFavorite: Boolean,
    onOpenEqualizer: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleEndlessRadio: () -> Unit,
    audioFocusSettings: AudioFocusSettings = AudioFocusSettings(),
    audioFocusState: AudioFocusActiveState = AudioFocusActiveState.IDLE,
    onOpenAudioFocus: () -> Unit = {},
    replayGainSettings: ReplayGainSettings = ReplayGainSettings(),
    replayGainState: ReplayGainActiveState = ReplayGainActiveState(),
    onOpenReplayGain: () -> Unit = {}
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var showVisualizerStage by remember { mutableStateOf(false) }
    var visualizerMode by remember { mutableStateOf(VisualizerMode.SPECTRUM) }

    val durationMs = playbackState.durationMs.coerceAtLeast(1L)
    val liveFraction = (playbackState.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val sliderValue = if (isDragging) dragFraction else liveFraction

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AnimatedContent(
            targetState = showVisualizerStage,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "now_playing_hero_stage",
            modifier = Modifier.fillMaxWidth()
        ) { visualizerActive ->
            if (visualizerActive) {
                StudioVisualizerStage(
                    frame = visualizerFrame,
                    mode = visualizerMode,
                    isPlaying = playbackState.isPlaying,
                    onSelectMode = { visualizerMode = it },
                    onShowArtwork = { showVisualizerStage = false },
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(236.dp)
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val auraAlpha = if (playbackState.isPlaying && visualizerFrame.isActive) {
                        (0.18f + visualizerFrame.rmsEnergy * 0.45f).coerceIn(0.18f, 0.65f)
                    } else {
                        0f
                    }
                    if (auraAlpha > 0f) {
                        Box(
                            modifier = Modifier
                                .size(234.dp)
                                .clip(RoundedCornerShape(28.dp))
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = auraAlpha),
                                            MaterialTheme.colorScheme.secondary.copy(alpha = auraAlpha * 0.5f),
                                            androidx.compose.ui.graphics.Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                    TrackArtwork(
                        artworkUrl = track.artworkUrl,
                        contentDescription = track.title,
                        size = 224.dp,
                        cornerRadius = 24.dp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = "Favorite",
                    tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SourceBadge(source = track.source)
            if (track.bitrateLabel.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = track.bitrateLabel,
                        style = MonoLabelStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            if (!track.liveStream) {
                Surface(
                    color = if (playbackState.endlessRadioEnabled) {
                        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onToggleEndlessRadio)
                        .testTag("now_playing_endless_radio_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (playbackState.isLoadingEndlessRadio) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.6.dp,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AllInclusive,
                                contentDescription = null,
                                tint = if (playbackState.endlessRadioEnabled) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = if (playbackState.endlessRadioEnabled) "Radio: On" else "Radio: Off",
                            style = MonoLabelStyle,
                            color = if (playbackState.endlessRadioEnabled) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
            Surface(
                color = if (sleepTimerState.isActive) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenSleepTimer)
                    .testTag("now_playing_sleep_timer_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Bedtime,
                        contentDescription = null,
                        tint = if (sleepTimerState.isActive) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = formatSleepBadgeLabel(
                            state = sleepTimerState,
                            trackPositionMs = playbackState.positionMs,
                            trackDurationMs = playbackState.durationMs
                        ),
                        style = MonoLabelStyle,
                        color = if (sleepTimerState.isActive) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Surface(
                color = if (equalizerState.enabled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenEqualizer)
                    .testTag("now_playing_eq_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (equalizerState.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (equalizerState.enabled) {
                            "EQ: ${equalizerState.activePreset.label}"
                        } else {
                            "EQ: Off"
                        },
                        style = MonoLabelStyle,
                        color = if (equalizerState.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            val focusHighlight = audioFocusState.isDucked ||
                audioFocusState == AudioFocusActiveState.PAUSED_CALL ||
                (audioFocusSettings.respectAudioFocus &&
                    audioFocusSettings.phoneCallBehavior == PhoneCallFocusBehavior.DUCK_VOLUME)
            Surface(
                color = if (audioFocusState.isDucked) {
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.2f)
                } else if (focusHighlight) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenAudioFocus)
                    .testTag("now_playing_audio_focus_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = if (audioFocusState.isDucked) {
                            MaterialTheme.colorScheme.tertiary
                        } else if (focusHighlight) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = when {
                            !audioFocusSettings.respectAudioFocus -> "Focus: Off"
                            audioFocusState.isDucked -> "Ducked ${audioFocusSettings.duckVolumePercent}%"
                            audioFocusState == AudioFocusActiveState.PAUSED_CALL -> "Paused (Call)"
                            audioFocusSettings.phoneCallBehavior == PhoneCallFocusBehavior.DUCK_VOLUME ->
                                "Call: Duck ${audioFocusSettings.duckVolumePercent}%"
                            else -> "Call: ${audioFocusSettings.phoneCallBehavior.label}"
                        },
                        style = MonoLabelStyle,
                        color = if (audioFocusState.isDucked) {
                            MaterialTheme.colorScheme.tertiary
                        } else if (focusHighlight) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
            Surface(
                color = if (replayGainSettings.enabled) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onOpenReplayGain)
                    .testTag("now_playing_replay_gain_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = null,
                        tint = if (replayGainSettings.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (replayGainSettings.enabled) {
                            "RG: ${formatSignedDb(replayGainState.appliedGainDb)}"
                        } else {
                            "RG: Off"
                        },
                        style = MonoLabelStyle,
                        color = if (replayGainSettings.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        CompactVisualizerStrip(
            frame = visualizerFrame,
            mode = visualizerMode,
            isPlaying = playbackState.isPlaying,
            isExpanded = showVisualizerStage,
            onCycleMode = {
                val modes = VisualizerMode.entries
                visualizerMode = modes[(modes.indexOf(visualizerMode) + 1) % modes.size]
            },
            onToggleExpand = { showVisualizerStage = !showVisualizerStage }
        )

        Spacer(modifier = Modifier.height(12.dp))

        if (track.liveStream) {
            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    LivePulseDot()
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "LIVE INTERNET RADIO STREAM",
                        style = MonoLabelStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        } else {
            Slider(
                value = sliderValue,
                onValueChange = { frac ->
                    isDragging = true
                    dragFraction = frac
                },
                onValueChangeFinished = {
                    val targetMs = (dragFraction * durationMs).toLong()
                    onSeekTo(targetMs)
                    isDragging = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val displayPos = if (isDragging) (dragFraction * durationMs).toLong() else playbackState.positionMs
                Text(
                    text = formatTimeMs(displayPos),
                    style = MonoLabelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatTimeMs(playbackState.durationMs),
                    style = MonoLabelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Transport Controls
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            IconButton(onClick = onToggleShuffle) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (playbackState.shuffleEnabled) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
            IconButton(
                onClick = onSkipPrevious,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipPrevious,
                    contentDescription = "Previous",
                    modifier = Modifier.size(34.dp)
                )
            }
            FloatingActionButton(
                onClick = onTogglePlayPause,
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(4.dp),
                modifier = Modifier
                    .size(68.dp)
                    .testTag("full_player_play_pause")
            ) {
                if (playbackState.isBuffering) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp
                    )
                } else {
                    Icon(
                        imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playbackState.isPlaying) "Pause" else "Play",
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
            IconButton(
                onClick = onSkipNext,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    modifier = Modifier.size(34.dp)
                )
            }
            IconButton(onClick = onCycleRepeat) {
                val icon = if (playbackState.repeatMode == Player.REPEAT_MODE_ONE) {
                    Icons.Rounded.RepeatOne
                } else {
                    Icons.Rounded.Repeat
                }
                val active = playbackState.repeatMode != Player.REPEAT_MODE_OFF
                Icon(
                    imageVector = icon,
                    contentDescription = "Repeat Mode",
                    tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (playbackState.errorMessage != null) {
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = playbackState.errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun LyricsSection(
    playbackState: PlaybackUiState,
    onSeekTo: (Long) -> Unit
) {
    val lyrics = playbackState.lyrics

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(430.dp)
    ) {
        when {
            playbackState.isLoadingLyrics -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(10.dp))
                        Text("Fetching synchronized lyrics...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            lyrics.instrumental -> {
                EmptyStateCard(
                    icon = Icons.Rounded.MusicNote,
                    title = "Instrumental Track",
                    subtitle = "No vocals detected for this track."
                )
            }
            lyrics.syncedLines.isNotEmpty() -> {
                SyncedLyricsView(
                    lines = lyrics.syncedLines,
                    positionMs = playbackState.positionMs,
                    onSeekToLine = onSeekTo,
                    modifier = Modifier.fillMaxSize()
                )
            }
            lyrics.plainLyrics.isNotBlank() -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp)
                ) {
                    Text(
                        text = lyrics.plainLyrics,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            else -> {
                EmptyStateCard(
                    icon = Icons.Rounded.Lyrics,
                    title = "Lyrics Unavailable",
                    subtitle = if (playbackState.currentTrack?.liveStream == true) {
                        "Live radio broadcasts do not provide static track lyrics."
                    } else {
                        "No synchronized lyrics were found for this track on LRCLIB."
                    }
                )
            }
        }
    }
}

@Composable
private fun QueueSection(
    playbackState: PlaybackUiState,
    onJumpToIndex: (Int) -> Unit,
    onRemoveAt: (Int) -> Unit,
    onToggleEndlessRadio: (Boolean) -> Unit,
    onRefreshEndlessRadio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(430.dp)
    ) {
        Surface(
            color = if (playbackState.endlessRadioEnabled) {
                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.12f)
            } else {
                MaterialTheme.colorScheme.surfaceContainer
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.AllInclusive,
                    contentDescription = null,
                    tint = if (playbackState.endlessRadioEnabled) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.endless_radio_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (playbackState.isLoadingEndlessRadio) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.8.dp,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }
                    val seedLabel = playbackState.endlessRadioSeedLabel
                        ?: playbackState.currentTrack?.artist
                        ?: "Current Track"
                    Text(
                        text = when {
                            playbackState.isLoadingEndlessRadio -> "Finding similar tracks for $seedLabel..."
                            playbackState.endlessRadioEnabled -> "Auto-queuing tracks similar to $seedLabel"
                            else -> "Off • Enable to auto-queue similar tracks"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (playbackState.endlessRadioEnabled && playbackState.currentTrack != null) {
                    IconButton(
                        onClick = onRefreshEndlessRadio,
                        enabled = !playbackState.isLoadingEndlessRadio,
                        modifier = Modifier.testTag("queue_refresh_endless_radio")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh radio suggestions",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
                Switch(
                    checked = playbackState.endlessRadioEnabled,
                    onCheckedChange = onToggleEndlessRadio,
                    modifier = Modifier.testTag("queue_endless_radio_switch")
                )
            }
        }

        if (playbackState.queue.isEmpty()) {
            EmptyStateCard(
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                title = stringResource(R.string.empty_queue_title),
                subtitle = stringResource(R.string.empty_queue_subtitle)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                itemsIndexed(playbackState.queue) { index, item ->
                    val isCurrent = index == playbackState.currentIndex
                    val isRadioPick = item.trackKey in playbackState.endlessRadioAddedKeys
                    Surface(
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { onJumpToIndex(index) }
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TrackArtwork(
                                artworkUrl = item.artworkUrl,
                                contentDescription = item.title,
                                size = 44.dp,
                                cornerRadius = 10.dp
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "${item.artist} • ${item.source.displayName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isRadioPick) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.radio_pick_badge),
                                                style = MonoLabelStyle,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                            }
                            IconButton(onClick = { onRemoveAt(index) }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Remove from queue",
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
