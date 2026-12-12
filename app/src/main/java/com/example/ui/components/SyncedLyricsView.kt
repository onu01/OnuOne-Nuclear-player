package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.LyricLine
import com.example.ui.theme.MonoLabelStyle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Finds the active lyric line index for a given playback position in milliseconds.
 */
fun findActiveLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    if (lines.isEmpty()) return -1
    return lines.indexOfLast { it.timeMs <= positionMs }
}

@Composable
fun SyncedLyricsView(
    lines: List<LyricLine>,
    positionMs: Long,
    onSeekToLine: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var autoScrollPaused by remember(lines) { mutableStateOf(false) }

    val activeIndex by remember(lines, positionMs) {
        derivedStateOf { findActiveLyricIndex(lines, positionMs) }
    }

    suspend fun scrollToCenterIndex(index: Int, durationMs: Int = 520) {
        if (index !in lines.indices) return
        val layoutInfo = listState.layoutInfo
        val viewportH = layoutInfo.viewportSize.height
        val fallbackItemPx = with(density) { 64.dp.roundToPx() }
        val visibleItem = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }

        if (visibleItem != null && viewportH > 0) {
            val desiredTop = (viewportH * 0.34f - visibleItem.size / 2f).toInt()
            val delta = (visibleItem.offset - desiredTop).toFloat()
            if (kotlin.math.abs(delta) > 2f) {
                listState.animateScrollBy(
                    value = delta,
                    animationSpec = tween(
                        durationMillis = durationMs,
                        easing = FastOutSlowInEasing
                    )
                )
            }
        } else {
            val offsetAbove = if (viewportH > 0) {
                -((viewportH * 0.34f - fallbackItemPx / 2f).toInt().coerceAtLeast(0))
            } else {
                0
            }
            listState.animateScrollToItem(
                index = index,
                scrollOffset = offsetAbove
            )
        }
    }

    // Pause auto-scroll while user manually drags through lyrics, resume after brief idle
    LaunchedEffect(listState.interactionSource) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) {
                autoScrollPaused = true
            }
        }
    }

    LaunchedEffect(autoScrollPaused, listState.isScrollInProgress) {
        if (autoScrollPaused && !listState.isScrollInProgress) {
            delay(4000L)
            autoScrollPaused = false
        }
    }

    // Smoothly center the active lyric line whenever it advances
    LaunchedEffect(activeIndex, autoScrollPaused) {
        if (!autoScrollPaused && activeIndex >= 0) {
            scrollToCenterIndex(activeIndex)
        }
    }

    val edgeFadeBrush = remember {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.08f to Color.Black,
            0.88f to Color.Black,
            1.0f to Color.Transparent
        )
    }

    Column(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SYNCED LYRICS • TAP ANY LINE TO SEEK",
                style = MonoLabelStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (activeIndex in lines.indices) {
                Text(
                    text = "${activeIndex + 1}/${lines.size}",
                    style = MonoLabelStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = edgeFadeBrush,
                            blendMode = BlendMode.DstIn
                        )
                    }
                    .testTag("synced_lyrics_list"),
                contentPadding = PaddingValues(top = 28.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(
                    items = lines,
                    key = { idx, line -> "${idx}_${line.timeMs}" }
                ) { idx, line ->
                    val isActive = idx == activeIndex
                    val isPast = activeIndex >= 0 && idx < activeIndex
                    val nextLineTimeMs = lines.getOrNull(idx + 1)?.timeMs
                    val lineProgress = if (isActive && nextLineTimeMs != null && nextLineTimeMs > line.timeMs) {
                        ((positionMs - line.timeMs).toFloat() / (nextLineTimeMs - line.timeMs).toFloat())
                            .coerceIn(0f, 1f)
                    } else if (isActive) {
                        1f
                    } else {
                        0f
                    }

                    LyricLineItem(
                        index = idx,
                        line = line,
                        isActive = isActive,
                        isPast = isPast,
                        lineProgress = lineProgress,
                        onClick = {
                            autoScrollPaused = false
                            onSeekToLine(line.timeMs)
                            scope.launch {
                                scrollToCenterIndex(idx, durationMs = 420)
                            }
                        }
                    )
                }
            }

            // Floating resume auto-sync pill shown when user scrolls manually
            androidx.compose.animation.AnimatedVisibility(
                visible = autoScrollPaused && activeIndex >= 0,
                enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.9f),
                exit = fadeOut(tween(180)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    shape = CircleShape,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            autoScrollPaused = false
                            scope.launch {
                                scrollToCenterIndex(activeIndex, durationMs = 420)
                            }
                        }
                        .testTag("lyrics_resume_sync_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Sync to current line",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricLineItem(
    index: Int,
    line: LyricLine,
    isActive: Boolean,
    isPast: Boolean,
    lineProgress: Float,
    onClick: () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (isActive) 1.0f else 0.96f,
        animationSpec = spring(
            dampingRatio = 0.82f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "lyric_scale_$index"
    )

    val contentAlpha by animateFloatAsState(
        targetValue = when {
            isActive -> 1.0f
            isPast -> 0.44f
            else -> 0.68f
        },
        animationSpec = tween(durationMillis = 280),
        label = "lyric_alpha_$index"
    )

    val containerColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
        } else {
            Color.Transparent
        },
        animationSpec = tween(durationMillis = 260),
        label = "lyric_bg_$index"
    )

    val textColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 240),
        label = "lyric_text_$index"
    )

    val animatedProgress by animateFloatAsState(
        targetValue = lineProgress,
        animationSpec = tween(durationMillis = 160),
        label = "lyric_progress_$index"
    )

    val timestamp = formatTimeMs(line.timeMs)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0.5f)
            }
            .clip(RoundedCornerShape(14.dp))
            .background(containerColor)
            .clickable(
                role = Role.Button,
                onClickLabel = "Seek to $timestamp",
                onClick = onClick
            )
            .semantics {
                contentDescription = "Lyric at $timestamp: ${line.text}"
            }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag("lyric_line_$index")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .width(56.dp)
                    .padding(top = 4.dp)
            ) {
                if (isActive) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Text(
                    text = timestamp,
                    style = MonoLabelStyle,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha)
                    }
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            Text(
                text = line.text,
                style = if (isActive) {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                } else {
                    MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                },
                color = textColor.copy(alpha = contentAlpha),
                modifier = Modifier.weight(1f)
            )
        }

        if (isActive) {
            Spacer(modifier = Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceIn(0.04f, 1f))
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}
