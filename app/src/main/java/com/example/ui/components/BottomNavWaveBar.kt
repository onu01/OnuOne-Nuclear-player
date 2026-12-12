package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import com.example.model.CompactWaveCalculator
import com.example.model.VisualizerFrame
import com.example.player.PlaybackUiState
import com.example.ui.theme.MonoLabelStyle
import kotlin.math.PI

/**
 * Compact mini-player audio wave animation embedded directly inside the top edge of the
 * bottom NavigationBar when a track is loaded or playing.
 */
@Composable
fun BottomNavMiniWaveStrip(
    playbackState: PlaybackUiState,
    visualizerFrame: VisualizerFrame,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = playbackState.currentTrack
    AnimatedVisibility(
        visible = track != null,
        enter = fadeIn(tween(180)) + expandVertically(),
        exit = fadeOut(tween(150)) + shrinkVertically(),
        modifier = modifier
    ) {
        val currentTrack = track ?: return@AnimatedVisibility
        val isActivePlayback = playbackState.isPlaying || playbackState.isBuffering

        val phase = if (isActivePlayback) {
            val infinite = rememberInfiniteTransition(label = "bottom_nav_wave_phase")
            val animated by infinite.animateFloat(
                initialValue = 0f,
                targetValue = (2f * PI).toFloat(),
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1500, easing = LinearEasing),
                    repeatMode = RepeatMode.Restart
                ),
                label = "wave_rad"
            )
            animated
        } else {
            0f
        }

        val amplitudes = CompactWaveCalculator.computeWaveAmplitudes(
            frame = visualizerFrame,
            isPlaying = playbackState.isPlaying,
            isBuffering = playbackState.isBuffering,
            phaseRad = phase,
            barCount = 24
        )

        val primary = MaterialTheme.colorScheme.primary
        val secondary = MaterialTheme.colorScheme.secondary
        val muted = MaterialTheme.colorScheme.onSurfaceVariant

        val statusLabel = when {
            playbackState.isBuffering -> "SYNC"
            currentTrack.liveStream -> "LIVE"
            playbackState.positionMs > 0L -> formatMiniWaveTimestamp(playbackState.positionMs)
            playbackState.isPlaying -> "WAVE"
            else -> "PAUSED"
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .semantics {
                    contentDescription = "Mini-player audio wave for ${currentTrack.title}, tap to open player"
                }
                .testTag("bottom_nav_wave_strip")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isActivePlayback) primary else muted.copy(alpha = 0.45f))
                )

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(16.dp)
                        .testTag("bottom_nav_wave_canvas")
                ) {
                    val count = amplitudes.size
                    if (count == 0) return@Canvas
                    val w = size.width
                    val h = size.height
                    val centerY = h / 2f
                    val gap = 3.dp.toPx()
                    val barW = ((w - gap * (count - 1)) / count.toFloat()).coerceAtLeast(2.dp.toPx())
                    val brush = if (isActivePlayback) {
                        Brush.horizontalGradient(listOf(primary, secondary, primary))
                    } else {
                        Brush.horizontalGradient(listOf(muted.copy(alpha = 0.42f), muted.copy(alpha = 0.42f)))
                    }

                    // Draw symmetric rounded capsule bars
                    for (i in 0 until count) {
                        val amp = amplitudes[i].coerceIn(0.08f, 1f)
                        val barH = (amp * h).coerceAtLeast(2.dp.toPx())
                        val x = i * (barW + gap)
                        val topY = centerY - barH / 2f
                        drawRoundRect(
                            brush = brush,
                            topLeft = Offset(x, topY),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }

                    // Subtle glowing harmonic ribbon crest over the bars when playing
                    if (isActivePlayback && count > 2) {
                        val ribbon = Path().apply {
                            for (i in 0 until count) {
                                val x = i * (barW + gap) + barW / 2f
                                val sign = if (i % 2 == 0) -1f else 1f
                                val y = centerY + sign * amplitudes[i] * (h * 0.36f)
                                if (i == 0) moveTo(x, y) else {
                                    val prevX = (i - 1) * (barW + gap) + barW / 2f
                                    val prevSign = if ((i - 1) % 2 == 0) -1f else 1f
                                    val prevY = centerY + prevSign * amplitudes[i - 1] * (h * 0.36f)
                                    val midX = (prevX + x) / 2f
                                    cubicTo(midX, prevY, midX, y, x, y)
                                }
                            }
                        }
                        drawPath(
                            path = ribbon,
                            brush = Brush.horizontalGradient(
                                listOf(
                                    primary.copy(alpha = 0.55f),
                                    secondary.copy(alpha = 0.65f),
                                    primary.copy(alpha = 0.55f)
                                )
                            ),
                            style = Stroke(
                                width = 1.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }

                Text(
                    text = statusLabel,
                    style = MonoLabelStyle,
                    color = if (isActivePlayback) primary else muted
                )
            }

            HorizontalDivider(
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
            )
        }
    }
}

/**
 * Matching compact audio wave pill for the NavigationRail header on medium/expanded screens.
 */
@Composable
fun RailMiniWaveBadge(
    playbackState: PlaybackUiState,
    visualizerFrame: VisualizerFrame,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val track = playbackState.currentTrack ?: return
    val isActivePlayback = playbackState.isPlaying || playbackState.isBuffering

    val phase = if (isActivePlayback) {
        val infinite = rememberInfiniteTransition(label = "rail_wave_phase")
        val animated by infinite.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "rail_wave_rad"
        )
        animated
    } else {
        0f
    }

    val amplitudes = CompactWaveCalculator.computeWaveAmplitudes(
        frame = visualizerFrame,
        isPlaying = playbackState.isPlaying,
        isBuffering = playbackState.isBuffering,
        phaseRad = phase,
        barCount = 9
    )

    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        color = if (isActivePlayback) {
            primary.copy(alpha = 0.14f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .padding(top = 8.dp, bottom = 6.dp)
            .width(56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = "Mini-player audio wave for ${track.title}"
            }
            .testTag("rail_nav_wave_badge")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .padding(horizontal = 8.dp, vertical = 6.dp)
        ) {
            val count = amplitudes.size
            if (count == 0) return@Canvas
            val w = size.width
            val h = size.height
            val centerY = h / 2f
            val gap = 2.dp.toPx()
            val barW = ((w - gap * (count - 1)) / count.toFloat()).coerceAtLeast(1.8.dp.toPx())
            val brush = if (isActivePlayback) {
                Brush.horizontalGradient(listOf(primary, secondary))
            } else {
                Brush.horizontalGradient(listOf(muted.copy(alpha = 0.45f), muted.copy(alpha = 0.45f)))
            }

            for (i in 0 until count) {
                val barH = (amplitudes[i] * h).coerceAtLeast(2.dp.toPx())
                val x = i * (barW + gap)
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(x, centerY - barH / 2f),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
            }
        }
    }
}

private fun formatMiniWaveTimestamp(positionMs: Long): String {
    val totalSec = (positionMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}
