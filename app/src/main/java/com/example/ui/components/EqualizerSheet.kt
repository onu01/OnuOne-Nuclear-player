package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.EqualizerPreset
import com.example.model.EqualizerUiState
import com.example.model.formatFrequencyLabel
import com.example.model.formatGainDb
import com.example.ui.theme.MonoLabelStyle
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    equalizerState: EqualizerUiState,
    onDismiss: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectPreset: (EqualizerPreset) -> Unit,
    onBandGainChange: (bandIndex: Int, gainDb: Float) -> Unit,
    onReset: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val activePreset = equalizerState.activePreset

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
                            if (equalizerState.enabled) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = if (equalizerState.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.equalizer_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val statusLabel = when {
                        !equalizerState.enabled -> "BYPASSED • FLAT OUTPUT"
                        equalizerState.isEffectAttached -> "DSP ACTIVE • ${activePreset.label.uppercase()}"
                        else -> "ARMED • ${activePreset.label.uppercase()}"
                    }
                    Text(
                        text = statusLabel,
                        style = MonoLabelStyle,
                        color = if (equalizerState.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                IconButton(
                    onClick = onReset,
                    modifier = Modifier.testTag("eq_reset_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = stringResource(R.string.equalizer_reset),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Switch(
                    checked = equalizerState.enabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("eq_enable_switch")
                )

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("eq_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close equalizer"
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Frequency Response Curve Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activePreset.label} Profile",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${equalizerState.minDb.toInt()}..+${equalizerState.maxDb.toInt()} dB",
                            style = MonoLabelStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    EqualizerFrequencyCurve(
                        gainsDb = equalizerState.bandGainsDb,
                        minDb = equalizerState.minDb,
                        maxDb = equalizerState.maxDb,
                        enabled = equalizerState.enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(112.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Preset Sound Profiles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.equalizer_presets_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = activePreset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (activePreset == EqualizerPreset.CUSTOM) {
                    item(key = "preset_custom") {
                        FilterChip(
                            selected = true,
                            onClick = {},
                            label = { Text(EqualizerPreset.CUSTOM.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f),
                                selectedLabelColor = MaterialTheme.colorScheme.tertiary
                            ),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("eq_preset_custom")
                        )
                    }
                }
                items(EqualizerPreset.selectablePresets, key = { it.id }) { preset ->
                    val selected = equalizerState.selectedPresetId == preset.id
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectPreset(preset) },
                        label = {
                            Text(
                                text = preset.label,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                            selectedLabelColor = MaterialTheme.colorScheme.primary
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("eq_preset_${preset.id}")
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Custom Frequency Sliders
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.equalizer_bands_label),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Drag or tap bands",
                    style = MonoLabelStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    equalizerState.bandGainsDb.forEachIndexed { index, gainDb ->
                        val freqHz = equalizerState.bandCenterFreqsHz.getOrElse(index) { 1000 }
                        EqualizerBandFader(
                            bandIndex = index,
                            frequencyHz = freqHz,
                            gainDb = gainDb,
                            minDb = equalizerState.minDb,
                            maxDb = equalizerState.maxDb,
                            enabled = equalizerState.enabled,
                            onGainChange = { newGain -> onBandGainChange(index, newGain) },
                            modifier = Modifier
                                .weight(1f)
                                .widthIn(min = 48.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val sessionFootnote = if (equalizerState.isEffectAttached && equalizerState.audioSessionId > 0) {
                "Bound to Media3 ExoPlayer audio session #${equalizerState.audioSessionId}"
            } else {
                "Saved automatically • Engages live when Media3 starts audio playback"
            }
            Text(
                text = sessionFootnote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun EqualizerFrequencyCurve(
    gainsDb: List<Float>,
    minDb: Float,
    maxDb: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val mutedColor = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)

    val animatedGains = gainsDb.mapIndexed { idx, gain ->
        val target = if (enabled) gain else 0f
        animateFloatAsState(
            targetValue = target,
            animationSpec = tween(durationMillis = 180),
            label = "eq_curve_band_$idx"
        ).value
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val topPad = 12.dp.toPx()
        val bottomPad = 12.dp.toPx()
        val usableHeight = (h - topPad - bottomPad).coerceAtLeast(1f)
        val midY = topPad + usableHeight / 2f
        val range = (maxDb - minDb).coerceAtLeast(1f)

        fun gainToY(db: Float): Float {
            val normalized = ((db - minDb) / range).coerceIn(0f, 1f)
            return topPad + usableHeight * (1f - normalized)
        }

        // Grid lines: +max, 0dB, -max
        drawLine(
            color = gridColor,
            start = Offset(0f, topPad),
            end = Offset(w, topPad),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
        )
        drawLine(
            color = gridColor.copy(alpha = 0.55f),
            start = Offset(0f, midY),
            end = Offset(w, midY),
            strokeWidth = 1.2.dp.toPx()
        )
        drawLine(
            color = gridColor,
            start = Offset(0f, h - bottomPad),
            end = Offset(w, h - bottomPad),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
        )

        if (animatedGains.isEmpty()) return@Canvas

        val sideMargin = 14.dp.toPx()
        val usableWidth = (w - sideMargin * 2f).coerceAtLeast(1f)
        val points = animatedGains.mapIndexed { index, db ->
            val x = if (animatedGains.size == 1) {
                w / 2f
            } else {
                sideMargin + usableWidth * (index.toFloat() / (animatedGains.size - 1).toFloat())
            }
            Offset(x, gainToY(db))
        }

        val strokePath = Path().apply {
            moveTo(points.first().x, points.first().y)
            for (i in 0 until points.lastIndex) {
                val p0 = points[i]
                val p1 = points[i + 1]
                val ctrlX = (p0.x + p1.x) / 2f
                cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
            }
        }

        val fillPath = Path().apply {
            addPath(strokePath)
            lineTo(points.last().x, midY)
            lineTo(points.first().x, midY)
            close()
        }

        val lineBrush = if (enabled) {
            Brush.horizontalGradient(listOf(primaryColor, secondaryColor))
        } else {
            Brush.horizontalGradient(listOf(mutedColor.copy(alpha = 0.45f), mutedColor.copy(alpha = 0.45f)))
        }

        val fillBrush = if (enabled) {
            Brush.verticalGradient(
                colors = listOf(
                    primaryColor.copy(alpha = 0.28f),
                    secondaryColor.copy(alpha = 0.08f)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(mutedColor.copy(alpha = 0.08f), Color.Transparent)
            )
        }

        drawPath(path = fillPath, brush = fillBrush)
        drawPath(
            path = strokePath,
            brush = lineBrush,
            style = Stroke(
                width = 3.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
        )

        points.forEach { pt ->
            drawCircle(
                color = if (enabled) primaryColor.copy(alpha = 0.24f) else mutedColor.copy(alpha = 0.15f),
                radius = 7.dp.toPx(),
                center = pt
            )
            drawCircle(
                color = if (enabled) primaryColor else mutedColor,
                radius = 3.5.dp.toPx(),
                center = pt
            )
        }
    }
}

@Composable
private fun EqualizerBandFader(
    bandIndex: Int,
    frequencyHz: Int,
    gainDb: Float,
    minDb: Float,
    maxDb: Float,
    enabled: Boolean,
    onGainChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val freqLabel = formatFrequencyLabel(frequencyHz)
    val gainLabel = formatGainDb(gainDb)
    val latestOnChange by rememberUpdatedState(onGainChange)
    val range = (maxDb - minDb).coerceAtLeast(1f)

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val trackBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val thumbBg = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = gainLabel,
            style = MonoLabelStyle,
            color = when {
                !enabled -> muted.copy(alpha = 0.6f)
                abs(gainDb) >= 0.2f -> primary
                else -> muted
            },
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(176.dp)
                .semantics {
                    contentDescription = "$freqLabel equalizer band"
                    stateDescription = "$gainLabel dB"
                }
                .testTag("eq_band_slider_$bandIndex")
                .pointerInput(minDb, maxDb) {
                    detectTapGestures { offset ->
                        val padPx = 12.dp.toPx()
                        val usable = (size.height - padPx * 2f).coerceAtLeast(1f)
                        val frac = (1f - ((offset.y - padPx) / usable)).coerceIn(0f, 1f)
                        latestOnChange(minDb + frac * range)
                    }
                }
                .pointerInput(minDb, maxDb) {
                    detectVerticalDragGestures { change, _ ->
                        change.consume()
                        val padPx = 12.dp.toPx()
                        val usable = (size.height - padPx * 2f).coerceAtLeast(1f)
                        val frac = (1f - ((change.position.y - padPx) / usable)).coerceIn(0f, 1f)
                        latestOnChange(minDb + frac * range)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val padPx = 12.dp.toPx()
                val usable = (size.height - padPx * 2f).coerceAtLeast(1f)
                val centerX = size.width / 2f
                val trackWidth = 6.dp.toPx()

                val fraction = ((gainDb - minDb) / range).coerceIn(0f, 1f)
                val zeroFraction = ((0f - minDb) / range).coerceIn(0f, 1f)
                val thumbY = padPx + usable * (1f - fraction)
                val zeroY = padPx + usable * (1f - zeroFraction)

                // Subtle tick marks
                for (step in 0..4) {
                    val tickY = padPx + usable * (step / 4f)
                    val tickHalfW = if (step == 2) 13.dp.toPx() else 9.dp.toPx()
                    drawLine(
                        color = muted.copy(alpha = if (step == 2) 0.45f else 0.2f),
                        start = Offset(centerX - tickHalfW, tickY),
                        end = Offset(centerX + tickHalfW, tickY),
                        strokeWidth = 1.dp.toPx()
                    )
                }

                // Track background
                drawRoundRect(
                    color = trackBg,
                    topLeft = Offset(centerX - trackWidth / 2f, padPx),
                    size = Size(trackWidth, usable),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                )

                // Active fill from 0 dB center line to thumbY
                val fillTop = minOf(zeroY, thumbY)
                val fillHeight = abs(zeroY - thumbY).coerceAtLeast(2.dp.toPx())
                drawRoundRect(
                    brush = if (enabled) {
                        Brush.verticalGradient(listOf(primary, secondary))
                    } else {
                        Brush.verticalGradient(listOf(muted.copy(alpha = 0.4f), muted.copy(alpha = 0.4f)))
                    },
                    topLeft = Offset(centerX - trackWidth / 2f, fillTop),
                    size = Size(trackWidth, fillHeight),
                    cornerRadius = CornerRadius(trackWidth / 2f, trackWidth / 2f)
                )

                // Studio fader knob
                val knobW = 24.dp.toPx()
                val knobH = 14.dp.toPx()
                drawRoundRect(
                    color = if (enabled) primary.copy(alpha = 0.28f) else Color.Transparent,
                    topLeft = Offset(centerX - knobW / 2f - 2.dp.toPx(), thumbY - knobH / 2f - 2.dp.toPx()),
                    size = Size(knobW + 4.dp.toPx(), knobH + 4.dp.toPx()),
                    cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                )
                drawRoundRect(
                    color = thumbBg,
                    topLeft = Offset(centerX - knobW / 2f, thumbY - knobH / 2f),
                    size = Size(knobW, knobH),
                    cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                )
                // Center grip stripe on knob
                drawLine(
                    color = if (enabled) primary else muted,
                    start = Offset(centerX - 6.dp.toPx(), thumbY),
                    end = Offset(centerX + 6.dp.toPx(), thumbY),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Text(
            text = freqLabel,
            style = MonoLabelStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
fun EqualizerMiniBarsPreview(
    gainsDb: List<Float>,
    minDb: Float,
    maxDb: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val range = (maxDb - minDb).coerceAtLeast(1f)
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        gainsDb.take(5).forEach { gain ->
            val norm = if (enabled) ((gain - minDb) / range).coerceIn(0.15f, 1f) else 0.35f
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height((22f * norm).dp)
                    .clip(CircleShape)
                    .background(if (enabled) primary else muted.copy(alpha = 0.45f))
            )
        }
    }
}
