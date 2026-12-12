package com.example.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.VisualizerFrame
import com.example.model.VisualizerMode
import com.example.ui.theme.MonoLabelStyle
import kotlin.math.roundToInt

/**
 * Full-stage Media3 Spectrum & Oscilloscope Waveform Analyzer displayed in the Now Playing hero stage.
 */
@Composable
fun StudioVisualizerStage(
    frame: VisualizerFrame,
    mode: VisualizerMode,
    isPlaying: Boolean,
    onSelectMode: (VisualizerMode) -> Unit,
    onShowArtwork: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.24f)

    val bassAnim by animateFloatAsState(
        targetValue = if (isPlaying) frame.bassEnergy else 0f,
        animationSpec = tween(durationMillis = 80),
        label = "vis_bass"
    )
    val midAnim by animateFloatAsState(
        targetValue = if (isPlaying) frame.midEnergy else 0f,
        animationSpec = tween(durationMillis = 80),
        label = "vis_mid"
    )
    val trebleAnim by animateFloatAsState(
        targetValue = if (isPlaying) frame.trebleEnergy else 0f,
        animationSpec = tween(durationMillis = 80),
        label = "vis_treble"
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (frame.isActive) {
                primary.copy(alpha = 0.42f)
            } else {
                MaterialTheme.colorScheme.outline.copy(alpha = 0.30f)
            }
        ),
        modifier = modifier
            .fillMaxWidth()
            .height(228.dp)
            .testTag("player_visualizer_expanded_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            primary.copy(alpha = 0.08f),
                            Color.Transparent,
                            secondary.copy(alpha = 0.06f)
                        )
                    )
                )
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            // Top bar: Mode selector pills + Artwork switch
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VisualizerMode.entries.forEach { option ->
                        val selected = option == mode
                        Surface(
                            color = if (selected) {
                                primary.copy(alpha = 0.20f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = if (selected) {
                                BorderStroke(1.dp, primary.copy(alpha = 0.6f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onSelectMode(option) }
                                .testTag("visualizer_mode_${option.name.lowercase()}")
                        ) {
                            Text(
                                text = option.label,
                                style = MonoLabelStyle,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                color = if (selected) primary else muted,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            )
                        }
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onShowArtwork)
                        .testTag("visualizer_show_artwork_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Album,
                            contentDescription = "Show Album Artwork",
                            tint = muted,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Cover",
                            style = MonoLabelStyle,
                            color = muted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Main Analyzer Canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawAnalyzerGrid(gridColor = gridColor)
                    when (mode) {
                        VisualizerMode.SPECTRUM -> {
                            drawSpectrumBars(
                                bands = frame.spectrumBands,
                                peaks = frame.peakHoldBands,
                                primary = primary,
                                secondary = secondary,
                                muted = muted,
                                mirrored = true
                            )
                        }
                        VisualizerMode.WAVEFORM -> {
                            drawWaveformOscilloscope(
                                samples = frame.waveformSamples,
                                primary = primary,
                                secondary = secondary,
                                muted = muted,
                                fillArea = true
                            )
                        }
                        VisualizerMode.DUAL -> {
                            drawSpectrumBars(
                                bands = frame.spectrumBands,
                                peaks = frame.peakHoldBands,
                                primary = primary.copy(alpha = 0.55f),
                                secondary = secondary.copy(alpha = 0.55f),
                                muted = muted,
                                mirrored = false
                            )
                            drawWaveformOscilloscope(
                                samples = frame.waveformSamples,
                                primary = tertiary,
                                secondary = primary,
                                muted = muted,
                                fillArea = false
                            )
                        }
                    }
                }

                if (!isPlaying && !frame.isActive) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.visualizer_idle_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = muted,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // Frequency axis labels when showing spectrum
            if (mode != VisualizerMode.WAVEFORM) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf("60Hz", "250Hz", "1kHz", "4kHz", "14kHz").forEach { freq ->
                        Text(
                            text = freq,
                            style = MonoLabelStyle,
                            color = muted.copy(alpha = 0.72f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Footer Telemetry: Bass/Mid/Treble energy + sample rate / peak dBFS
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EnergyMiniPill(label = "LOW", level = bassAnim, color = primary)
                    EnergyMiniPill(label = "MID", level = midAnim, color = secondary)
                    EnergyMiniPill(label = "HIGH", level = trebleAnim, color = tertiary)
                }

                val sampleRateKhz = (frame.sampleRateHz / 100f).roundToInt() / 10f
                val peakText = if (frame.isActive) "${frame.peakDb.roundToInt()}dB" else "IDLE"
                Text(
                    text = "${sampleRateKhz}kHz • $peakText",
                    style = MonoLabelStyle,
                    color = if (frame.isActive) primary else muted
                )
            }
        }
    }
}

/**
 * Compact live spectrum/waveform strip always accessible directly inside the Now Playing screen.
 */
@Composable
fun CompactVisualizerStrip(
    frame: VisualizerFrame,
    mode: VisualizerMode,
    isPlaying: Boolean,
    isExpanded: Boolean,
    onCycleMode: () -> Unit,
    onToggleExpand: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (frame.isActive) primary.copy(alpha = 0.30f) else Color.Transparent
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onToggleExpand)
            .testTag("player_visualizer_compact_card")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Mode toggle pill
            Surface(
                color = primary.copy(alpha = 0.14f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onCycleMode)
                    .testTag("compact_visualizer_mode_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = "Switch visualizer mode",
                        tint = primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = when (mode) {
                            VisualizerMode.SPECTRUM -> "SPEC"
                            VisualizerMode.WAVEFORM -> "WAVE"
                            VisualizerMode.DUAL -> "DUAL"
                        },
                        style = MonoLabelStyle,
                        color = primary
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
            ) {
                when (mode) {
                    VisualizerMode.SPECTRUM -> drawSpectrumBars(
                        bands = frame.spectrumBands,
                        peaks = frame.peakHoldBands,
                        primary = primary,
                        secondary = secondary,
                        muted = muted,
                        mirrored = false
                    )
                    VisualizerMode.WAVEFORM -> drawWaveformOscilloscope(
                        samples = frame.waveformSamples,
                        primary = primary,
                        secondary = secondary,
                        muted = muted,
                        fillArea = true
                    )
                    VisualizerMode.DUAL -> {
                        drawSpectrumBars(
                            bands = frame.spectrumBands,
                            peaks = frame.peakHoldBands,
                            primary = primary.copy(alpha = 0.45f),
                            secondary = secondary.copy(alpha = 0.45f),
                            muted = muted,
                            mirrored = false
                        )
                        drawWaveformOscilloscope(
                            samples = frame.waveformSamples,
                            primary = primary,
                            secondary = secondary,
                            muted = muted,
                            fillArea = false
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(
                onClick = onToggleExpand,
                modifier = Modifier
                    .size(36.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("compact_visualizer_expand_button")
            ) {
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                    contentDescription = if (isExpanded) "Show Album Artwork" else "Expand Audio Analyzer",
                    tint = if (isPlaying || isExpanded) primary else muted,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun EnergyMiniPill(
    label: String,
    level: Float,
    color: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = label,
            style = MonoLabelStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .width(26.dp)
                .height(5.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(level.coerceIn(0.08f, 1f))
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

private fun DrawScope.drawAnalyzerGrid(gridColor: Color) {
    val rows = 4
    for (r in 1 until rows) {
        val y = size.height * (r / rows.toFloat())
        drawLine(
            color = gridColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = 0.8.dp.toPx()
        )
    }
}

private fun DrawScope.drawSpectrumBars(
    bands: List<Float>,
    peaks: List<Float>,
    primary: Color,
    secondary: Color,
    muted: Color,
    mirrored: Boolean
) {
    if (bands.isEmpty()) return
    val count = bands.size
    val totalW = size.width
    val totalH = size.height
    val gap = 3.dp.toPx()
    val barWidth = ((totalW - gap * (count - 1)) / count.toFloat()).coerceAtLeast(2.dp.toPx())
    val baseLineY = if (mirrored) totalH * 0.78f else totalH
    val maxUpH = (baseLineY - 4.dp.toPx()).coerceAtLeast(4f)
    val maxReflectH = (totalH - baseLineY - 2.dp.toPx()).coerceAtLeast(0f)

    val barBrush = Brush.horizontalGradient(listOf(primary, secondary))

    for (i in 0 until count) {
        val level = bands[i].coerceIn(0f, 1f)
        val peak = peaks.getOrElse(i) { level }.coerceIn(0f, 1f)
        val x = i * (barWidth + gap)
        val idleH = 2.5.dp.toPx()
        val barH = maxOf(idleH, level * maxUpH)
        val topY = (baseLineY - barH).coerceAtLeast(2f)

        drawRoundRect(
            brush = if (level > 0.01f) barBrush else Brush.horizontalGradient(
                listOf(muted.copy(alpha = 0.25f), muted.copy(alpha = 0.25f))
            ),
            topLeft = Offset(x, topY),
            size = Size(barWidth, barH),
            cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
        )

        if (peak > 0.04f) {
            val peakY = (baseLineY - peak * maxUpH - 2.dp.toPx()).coerceIn(1f, baseLineY - 2.dp.toPx())
            drawRoundRect(
                color = primary,
                topLeft = Offset(x, peakY),
                size = Size(barWidth, 2.dp.toPx()),
                cornerRadius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
            )
        }

        if (mirrored && maxReflectH > 2f && level > 0.02f) {
            val refH = (level * maxReflectH * 0.85f).coerceAtLeast(1.5.dp.toPx())
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(primary.copy(alpha = 0.28f), Color.Transparent),
                    startY = baseLineY + 2.dp.toPx(),
                    endY = baseLineY + 2.dp.toPx() + refH
                ),
                topLeft = Offset(x, baseLineY + 2.dp.toPx()),
                size = Size(barWidth, refH),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
            )
        }
    }
}

private fun DrawScope.drawWaveformOscilloscope(
    samples: List<Float>,
    primary: Color,
    secondary: Color,
    muted: Color,
    fillArea: Boolean
) {
    val w = size.width
    val h = size.height
    val midY = h / 2f

    // Center zero-axis line
    drawLine(
        color = muted.copy(alpha = 0.22f),
        start = Offset(0f, midY),
        end = Offset(w, midY),
        strokeWidth = 1.dp.toPx()
    )

    if (samples.size < 2) return
    val hasSignal = samples.any { kotlin.math.abs(it) > 0.005f }
    val ampScale = (h * 0.44f).coerceAtLeast(4f)

    val points = samples.mapIndexed { idx, s ->
        val x = (idx.toFloat() / (samples.size - 1)) * w
        val y = midY - (s.coerceIn(-1f, 1f) * ampScale)
        Offset(x, y)
    }

    val wavePath = Path().apply {
        moveTo(points.first().x, points.first().y)
        for (i in 0 until points.lastIndex) {
            val p0 = points[i]
            val p1 = points[i + 1]
            val ctrlX = (p0.x + p1.x) / 2f
            cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
        }
    }

    if (fillArea && hasSignal) {
        val fillPath = Path().apply {
            addPath(wavePath)
            lineTo(points.last().x, midY)
            lineTo(points.first().x, midY)
            close()
        }
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(
                    primary.copy(alpha = 0.30f),
                    secondary.copy(alpha = 0.05f)
                )
            )
        )
    }

    if (hasSignal) {
        // Soft outer glow stroke
        drawPath(
            path = wavePath,
            brush = Brush.horizontalGradient(listOf(primary.copy(alpha = 0.32f), secondary.copy(alpha = 0.32f))),
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }

    drawPath(
        path = wavePath,
        brush = if (hasSignal) {
            Brush.horizontalGradient(listOf(primary, secondary))
        } else {
            Brush.horizontalGradient(listOf(muted.copy(alpha = 0.35f), muted.copy(alpha = 0.35f)))
        },
        style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}
