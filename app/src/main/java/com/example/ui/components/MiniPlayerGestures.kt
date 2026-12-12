package com.example.ui.components

import kotlin.math.abs
import kotlin.math.sign

enum class MiniPlayerSwipeAxis {
    HORIZONTAL,
    VERTICAL
}

enum class MiniPlayerGestureAction {
    NONE,
    SKIP_NEXT,
    SKIP_PREVIOUS,
    DISMISS_PLAYBACK,
    EXPAND_NOW_PLAYING
}

object MiniPlayerGestureMath {

    fun lockAxis(dx: Float, dy: Float): MiniPlayerSwipeAxis {
        return if (abs(dx) >= abs(dy)) {
            MiniPlayerSwipeAxis.HORIZONTAL
        } else {
            MiniPlayerSwipeAxis.VERTICAL
        }
    }

    fun dampOffset(rawOffset: Float, canMoveFreely: Boolean, maxDistance: Float): Float {
        if (maxDistance <= 0f) return 0f
        if (!canMoveFreely) {
            return (rawOffset * 0.28f).coerceIn(-maxDistance * 0.35f, maxDistance * 0.35f)
        }
        val softKnee = maxDistance * 0.72f
        val magnitude = abs(rawOffset)
        if (magnitude <= softKnee) return rawOffset
        val extra = (magnitude - softKnee) * 0.38f
        return sign(rawOffset) * (softKnee + extra).coerceAtMost(maxDistance)
    }

    fun resolveGesture(
        axis: MiniPlayerSwipeAxis,
        offsetX: Float,
        offsetY: Float,
        velocityX: Float,
        velocityY: Float,
        skipThresholdPx: Float,
        dismissThresholdPx: Float,
        expandThresholdPx: Float,
        velocityThresholdPxPerSec: Float,
        canSkipNext: Boolean,
        canSkipPrevious: Boolean
    ): MiniPlayerGestureAction {
        return when (axis) {
            MiniPlayerSwipeAxis.HORIZONTAL -> {
                val quickLeftFling = velocityX <= -velocityThresholdPxPerSec && offsetX < -skipThresholdPx * 0.35f
                val quickRightFling = velocityX >= velocityThresholdPxPerSec && offsetX > skipThresholdPx * 0.35f
                when {
                    (offsetX <= -skipThresholdPx || quickLeftFling) && canSkipNext ->
                        MiniPlayerGestureAction.SKIP_NEXT
                    (offsetX >= skipThresholdPx || quickRightFling) && canSkipPrevious ->
                        MiniPlayerGestureAction.SKIP_PREVIOUS
                    else -> MiniPlayerGestureAction.NONE
                }
            }
            MiniPlayerSwipeAxis.VERTICAL -> {
                val quickDownFling = velocityY >= velocityThresholdPxPerSec && offsetY > dismissThresholdPx * 0.35f
                val quickUpFling = velocityY <= -velocityThresholdPxPerSec && offsetY < -expandThresholdPx * 0.35f
                when {
                    offsetY >= dismissThresholdPx || quickDownFling ->
                        MiniPlayerGestureAction.DISMISS_PLAYBACK
                    offsetY <= -expandThresholdPx || quickUpFling ->
                        MiniPlayerGestureAction.EXPAND_NOW_PLAYING
                    else -> MiniPlayerGestureAction.NONE
                }
            }
        }
    }
}
