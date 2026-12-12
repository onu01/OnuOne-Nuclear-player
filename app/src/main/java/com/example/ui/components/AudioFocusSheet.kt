package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.HeadsetOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AudioFocusActiveState
import com.example.model.AudioFocusPolicyEngine
import com.example.model.AudioFocusSettings
import com.example.model.PhoneCallFocusBehavior
import com.example.model.TransientFocusBehavior
import com.example.ui.theme.MonoLabelStyle
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioFocusSheet(
    settings: AudioFocusSettings,
    activeState: AudioFocusActiveState,
    onDismiss: () -> Unit,
    onUpdateSettings: (AudioFocusSettings) -> Unit,
    onPreviewDuckVolume: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val enabled = settings.respectAudioFocus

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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .testTag("audio_focus_sheet")
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (activeState.isDucked) {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f)
                            } else if (enabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = null,
                        tint = if (activeState.isDucked) {
                            MaterialTheme.colorScheme.tertiary
                        } else if (enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.audio_focus_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (!enabled) {
                            "FOCUS BYPASSED • UNINTERRUPTED PLAYBACK"
                        } else {
                            "STATUS • ${activeState.label.uppercase()}"
                        },
                        style = MonoLabelStyle,
                        color = if (activeState.isDucked) {
                            MaterialTheme.colorScheme.tertiary
                        } else if (enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("audio_focus_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close audio focus settings"
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.audio_focus_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Master Respect Audio Focus toggle
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Respect System Audio Focus",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Coordinate volume and pausing with calls and other apps",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings(settings.copy(respectAudioFocus = checked))
                        },
                        modifier = Modifier.testTag("audio_focus_master_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (enabled) 1f else 0.5f)
            ) {
                // Phone & VoIP Call Behavior
                Text(
                    text = stringResource(R.string.audio_focus_call_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PhoneCallFocusBehavior.entries.forEach { behavior ->
                        val selected = settings.phoneCallBehavior == behavior
                        val icon = when (behavior) {
                            PhoneCallFocusBehavior.DUCK_VOLUME -> Icons.Rounded.VolumeDown
                            PhoneCallFocusBehavior.PAUSE_AND_RESUME -> Icons.Rounded.PauseCircle
                            PhoneCallFocusBehavior.PAUSE_ONLY -> Icons.Rounded.StopCircle
                        }
                        FocusPolicyOptionCard(
                            title = behavior.label,
                            subtitle = behavior.subtitle,
                            icon = icon,
                            selected = selected,
                            enabled = enabled,
                            onClick = {
                                onUpdateSettings(settings.copy(phoneCallBehavior = behavior))
                            },
                            modifier = Modifier.testTag("call_behavior_${behavior.id.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Duck Volume Level Slider + Audition
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (activeState.isDucked) {
                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                        }
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.audio_focus_duck_level),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Target playback volume when ducked during calls or alerts",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "${settings.duckVolumePercent}%",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        Slider(
                            value = settings.duckVolumePercent.toFloat(),
                            onValueChange = { value ->
                                val normalized = AudioFocusPolicyEngine.normalizeDuckPercent(value.roundToInt())
                                onUpdateSettings(settings.copy(duckVolumePercent = normalized))
                            },
                            enabled = enabled,
                            valueRange = AudioFocusPolicyEngine.MIN_DUCK_PERCENT.toFloat()..
                                AudioFocusPolicyEngine.MAX_DUCK_PERCENT.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("duck_volume_slider")
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Quiet (${AudioFocusPolicyEngine.MIN_DUCK_PERCENT}%)",
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FilledTonalButton(
                                onClick = onPreviewDuckVolume,
                                enabled = enabled,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("preview_duck_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VolumeDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    if (activeState == AudioFocusActiveState.PREVIEW_DUCK) {
                                        "Ducking..."
                                    } else {
                                        "Preview 2.5s"
                                    }
                                )
                            }
                            Text(
                                text = "Audible (${AudioFocusPolicyEngine.MAX_DUCK_PERCENT}%)",
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Other Transient Audio Interruptions
                Text(
                    text = stringResource(R.string.audio_focus_transient_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TransientFocusBehavior.entries.forEach { behavior ->
                        val selected = settings.transientBehavior == behavior
                        val icon = when (behavior) {
                            TransientFocusBehavior.DUCK_VOLUME -> Icons.Rounded.NotificationsActive
                            TransientFocusBehavior.PAUSE_AND_RESUME -> Icons.Rounded.PauseCircle
                            TransientFocusBehavior.KEEP_PLAYING -> Icons.Rounded.PlayCircle
                        }
                        FocusPolicyOptionCard(
                            title = behavior.label,
                            subtitle = behavior.subtitle,
                            icon = icon,
                            selected = selected,
                            enabled = enabled,
                            onClick = {
                                onUpdateSettings(settings.copy(transientBehavior = behavior))
                            },
                            modifier = Modifier.testTag("transient_behavior_${behavior.id.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Playback Safeguards
                Text(
                    text = stringResource(R.string.audio_focus_safeguards_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        SafeguardSwitchRow(
                            title = "Auto-resume after interruption",
                            subtitle = "Resume automatically when a call or voice prompt finishes",
                            icon = Icons.Rounded.PlayArrow,
                            checked = settings.autoResumeAfterFocusGain,
                            enabled = enabled,
                            onCheckedChange = { checked ->
                                onUpdateSettings(settings.copy(autoResumeAfterFocusGain = checked))
                            },
                            switchModifier = Modifier.testTag("audio_focus_auto_resume_switch")
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )

                        SafeguardSwitchRow(
                            title = "Pause on headphone disconnect",
                            subtitle = "Prevent speaker playback when wired or Bluetooth audio drops",
                            icon = Icons.Rounded.HeadsetOff,
                            checked = settings.pauseOnBecomingNoisy,
                            enabled = true,
                            onCheckedChange = { checked ->
                                onUpdateSettings(settings.copy(pauseOnBecomingNoisy = checked))
                            },
                            switchModifier = Modifier.testTag("audio_focus_noisy_switch")
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )

                        SafeguardSwitchRow(
                            title = "Yield to other media apps",
                            subtitle = "Pause when YouTube, video players, or podcasts start playing",
                            icon = Icons.Rounded.StopCircle,
                            checked = settings.pauseOnPermanentLoss,
                            enabled = enabled,
                            onCheckedChange = { checked ->
                                onUpdateSettings(settings.copy(pauseOnPermanentLoss = checked))
                            },
                            switchModifier = Modifier.testTag("audio_focus_permanent_loss_switch")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun FocusPolicyOptionCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (selected) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun SafeguardSwitchRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    switchModifier: Modifier = Modifier
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            modifier = switchModifier
        )
    }
}
