package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.ReplayGainActiveState
import com.example.model.ReplayGainCalculator
import com.example.model.ReplayGainMode
import com.example.model.ReplayGainSettings
import com.example.model.ReplayGainSourceKind
import com.example.ui.theme.MonoLabelStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReplayGainSheet(
    settings: ReplayGainSettings,
    activeState: ReplayGainActiveState,
    onDismiss: () -> Unit,
    onUpdateSettings: (ReplayGainSettings) -> Unit,
    onResetDefaults: () -> Unit,
    onClearLearnedCache: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val enabled = settings.enabled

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
                .testTag("replay_gain_sheet")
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
                            if (enabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Equalizer,
                        contentDescription = null,
                        tint = if (enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.replay_gain_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (!enabled) {
                            "BYPASSED • UNITY GAIN (0.0 dB)"
                        } else {
                            "${activeState.sourceKind.label.uppercase()} • ${formatSignedDb(activeState.appliedGainDb)}"
                        },
                        style = MonoLabelStyle,
                        color = if (enabled) {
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
                        .testTag("replay_gain_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close ReplayGain settings"
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.replay_gain_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(14.dp))

            // Live Gain Meter Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "APPLIED GAIN",
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatSignedDb(if (enabled) activeState.appliedGainDb else 0f),
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                color = when {
                                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                                    activeState.appliedGainDb < -0.5f -> MaterialTheme.colorScheme.tertiary
                                    activeState.appliedGainDb > 0.5f -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.onSurface
                                },
                                modifier = Modifier.testTag("rg_applied_gain_text")
                            )
                        }

                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = activeState.sourceKind.label.uppercase(),
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                            val lufsLabel = activeState.estimatedLoudnessLufs?.let {
                                String.format(Locale.US, "Est. %.1f LUFS", it)
                            } ?: "Awaiting audio stream"
                            Text(
                                text = lufsLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Bidirectional Gain Bar (-15 dB .. 0 .. +15 dB)
                    val trackBg = MaterialTheme.colorScheme.surfaceContainerHigh
                    val centerTick = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    val barColor = when {
                        !enabled -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        activeState.appliedGainDb < 0f -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                    ) {
                        val h = size.height
                        val w = size.width
                        val mid = w / 2f
                        drawRoundRect(
                            color = trackBg,
                            topLeft = Offset.Zero,
                            size = size,
                            cornerRadius = CornerRadius(h / 2f, h / 2f)
                        )
                        val clamped = (if (enabled) activeState.appliedGainDb else 0f)
                            .coerceIn(-15f, 15f)
                        val frac = abs(clamped) / 15f
                        val barWidth = (mid * frac).coerceAtLeast(if (abs(clamped) > 0.05f) 4.dp.toPx() else 0f)
                        if (barWidth > 0f) {
                            val left = if (clamped >= 0f) mid else (mid - barWidth)
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(left, 0f),
                                size = Size(barWidth, h),
                                cornerRadius = CornerRadius(h / 2f, h / 2f)
                            )
                        }
                        drawLine(
                            color = centerTick,
                            start = Offset(mid, 0f),
                            end = Offset(mid, h),
                            strokeWidth = 2.dp.toPx()
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "-15 dB (Attenuate)",
                            style = MonoLabelStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val peakInfo = when {
                            activeState.clippingPrevented && activeState.limiterAttenuationDb > 0.1f ->
                                String.format(Locale.US, "Limiting -%.1f dB", activeState.limiterAttenuationDb)
                            activeState.clippingPrevented -> "Peak Clamped"
                            activeState.peakLinear != null ->
                                String.format(Locale.US, "Peak %.2f", activeState.peakLinear)
                            else -> "0 dB"
                        }
                        Text(
                            text = peakInfo,
                            style = MonoLabelStyle,
                            color = if (activeState.clippingPrevented) {
                                MaterialTheme.colorScheme.tertiary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                        Text(
                            text = "+15 dB (Boost)",
                            style = MonoLabelStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Master Switch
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
                            text = "Enable ReplayGain Normalization",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Match loudness across local MP3/FLAC and online streams",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = enabled,
                        onCheckedChange = { checked ->
                            onUpdateSettings(settings.copy(enabled = checked))
                        },
                        modifier = Modifier.testTag("replay_gain_master_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (enabled) 1f else 0.5f)
            ) {
                // Mode Selection
                Text(
                    text = stringResource(R.string.replay_gain_mode_section),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(10.dp))

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplayGainMode.entries.forEach { mode ->
                        val selected = settings.mode == mode
                        val icon = when (mode) {
                            ReplayGainMode.TRACK -> Icons.Rounded.MusicNote
                            ReplayGainMode.ALBUM -> Icons.Rounded.Album
                            ReplayGainMode.SMART_AUTO -> Icons.Rounded.AutoAwesome
                        }
                        ReplayGainModeCard(
                            title = mode.label,
                            subtitle = mode.subtitle,
                            icon = icon,
                            selected = selected,
                            enabled = enabled,
                            onClick = { onUpdateSettings(settings.copy(mode = mode)) },
                            modifier = Modifier.testTag("rg_mode_${mode.id.lowercase()}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                // Target Loudness (LUFS)
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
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
                                    text = stringResource(R.string.replay_gain_target_lufs),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "-18 LUFS is ReplayGain 2.0 standard; -14 LUFS matches modern streams",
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
                                    text = String.format(Locale.US, "%.1f LUFS", settings.targetLoudnessLufs),
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                -18.0f to "-18 RG2",
                                -16.0f to "-16 Balanced",
                                -14.0f to "-14 Stream"
                            ).forEach { (presetLufs, label) ->
                                val selected = abs(settings.targetLoudnessLufs - presetLufs) < 0.26f
                                FilterChip(
                                    selected = selected,
                                    enabled = enabled,
                                    onClick = {
                                        onUpdateSettings(settings.copy(targetLoudnessLufs = presetLufs))
                                    },
                                    label = { Text(label) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary
                                    ),
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                )
                            }
                        }

                        Slider(
                            value = settings.targetLoudnessLufs,
                            onValueChange = { raw ->
                                val snapped = (raw * 2f).roundToInt() / 2f
                                onUpdateSettings(
                                    settings.copy(
                                        targetLoudnessLufs = ReplayGainCalculator.normalizeTargetLufs(snapped)
                                    )
                                )
                            },
                            enabled = enabled,
                            valueRange = ReplayGainCalculator.MIN_TARGET_LUFS..ReplayGainCalculator.MAX_TARGET_LUFS,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rg_target_lufs_slider")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Preamp Sliders
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.replay_gain_preamp_section),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "With ReplayGain Tags",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatSignedDb(settings.preampWithTagsDb),
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.preampWithTagsDb,
                            onValueChange = { raw ->
                                val snapped = (raw * 2f).roundToInt() / 2f
                                onUpdateSettings(
                                    settings.copy(
                                        preampWithTagsDb = ReplayGainCalculator.normalizePreampDb(snapped)
                                    )
                                )
                            },
                            enabled = enabled,
                            valueRange = ReplayGainCalculator.MIN_PREAMP_DB..ReplayGainCalculator.MAX_PREAMP_DB,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rg_preamp_tags_slider")
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Untagged Streams & Files",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = formatSignedDb(settings.preampWithoutTagsDb),
                                style = MonoLabelStyle,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = settings.preampWithoutTagsDb,
                            onValueChange = { raw ->
                                val snapped = (raw * 2f).roundToInt() / 2f
                                onUpdateSettings(
                                    settings.copy(
                                        preampWithoutTagsDb = ReplayGainCalculator.normalizePreampDb(snapped)
                                    )
                                )
                            },
                            enabled = enabled,
                            valueRange = ReplayGainCalculator.MIN_PREAMP_DB..ReplayGainCalculator.MAX_PREAMP_DB,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("rg_preamp_untagged_slider")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Protection & Adaptive Streaming Switches
                Text(
                    text = stringResource(R.string.replay_gain_safeguards_section),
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
                        ReplayGainSwitchRow(
                            title = "Adaptive Stream & Radio Leveling",
                            subtitle = "Measure live PCM loudness when tracks lack ReplayGain tags",
                            icon = Icons.Rounded.AutoAwesome,
                            checked = settings.adaptiveLoudnessEnabled,
                            enabled = enabled,
                            onCheckedChange = { checked ->
                                onUpdateSettings(settings.copy(adaptiveLoudnessEnabled = checked))
                            },
                            switchModifier = Modifier.testTag("rg_adaptive_switch")
                        )

                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                            modifier = Modifier.padding(vertical = 4.dp)
                        )

                        ReplayGainSwitchRow(
                            title = "Prevent Digital Clipping",
                            subtitle = "Cap gain using peak tags & engage soft-knee ceiling limiter",
                            icon = Icons.Rounded.Shield,
                            checked = settings.preventClipping,
                            enabled = enabled,
                            onCheckedChange = { checked ->
                                onUpdateSettings(settings.copy(preventClipping = checked))
                            },
                            switchModifier = Modifier.testTag("rg_prevent_clipping_switch")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onClearLearnedCache,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("rg_clear_cache_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Clear Learned")
                    }

                    OutlinedButton(
                        onClick = onResetDefaults,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("rg_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Reset")
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ReplayGainModeCard(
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
private fun ReplayGainSwitchRow(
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

fun formatSignedDb(db: Float): String {
    val clean = if (abs(db) < 0.05f) 0f else db
    return if (clean > 0f) {
        String.format(Locale.US, "+%.1f dB", clean)
    } else {
        String.format(Locale.US, "%.1f dB", clean)
    }
}
