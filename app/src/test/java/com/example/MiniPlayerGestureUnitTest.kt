package com.example

import com.example.ui.components.MiniPlayerGestureAction
import com.example.ui.components.MiniPlayerGestureMath
import com.example.ui.components.MiniPlayerSwipeAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MiniPlayerGestureUnitTest {

    @Test
    fun `lockAxis chooses dominant drag direction`() {
        assertEquals(MiniPlayerSwipeAxis.HORIZONTAL, MiniPlayerGestureMath.lockAxis(24f, 10f))
        assertEquals(MiniPlayerSwipeAxis.HORIZONTAL, MiniPlayerGestureMath.lockAxis(-20f, 20f))
        assertEquals(MiniPlayerSwipeAxis.VERTICAL, MiniPlayerGestureMath.lockAxis(8f, 25f))
        assertEquals(MiniPlayerSwipeAxis.VERTICAL, MiniPlayerGestureMath.lockAxis(-5f, -30f))
    }

    @Test
    fun `dampOffset resists movement when direction is unavailable and clamps overdrag`() {
        val blocked = MiniPlayerGestureMath.dampOffset(-150f, canMoveFreely = false, maxDistance = 200f)
        assertTrue(abs(blocked) <= 70f)

        val clamped = MiniPlayerGestureMath.dampOffset(500f, canMoveFreely = true, maxDistance = 200f)
        assertEquals(200f, clamped, 0.01f)
    }

    @Test
    fun `horizontal swipe resolves skip next and skip previous respecting availability`() {
        val skipNext = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.HORIZONTAL,
            offsetX = -190f,
            offsetY = 0f,
            velocityX = -100f,
            velocityY = 0f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = true,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.SKIP_NEXT, skipNext)

        val blockedNext = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.HORIZONTAL,
            offsetX = -190f,
            offsetY = 0f,
            velocityX = -1400f,
            velocityY = 0f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = false,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.NONE, blockedNext)

        val quickFlingPrev = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.HORIZONTAL,
            offsetX = 75f,
            offsetY = 0f,
            velocityX = 1250f,
            velocityY = 0f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = true,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.SKIP_PREVIOUS, quickFlingPrev)
    }

    @Test
    fun `vertical swipe resolves dismiss playback downward and expand upward`() {
        val dismissByDistance = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.VERTICAL,
            offsetX = 0f,
            offsetY = 92f,
            velocityX = 0f,
            velocityY = 200f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = false,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.DISMISS_PLAYBACK, dismissByDistance)

        val dismissByFling = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.VERTICAL,
            offsetX = 0f,
            offsetY = 40f,
            velocityX = 0f,
            velocityY = 1200f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = false,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.DISMISS_PLAYBACK, dismissByFling)

        val expandUp = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.VERTICAL,
            offsetX = 0f,
            offsetY = -88f,
            velocityX = 0f,
            velocityY = -300f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = true,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.EXPAND_NOW_PLAYING, expandUp)

        val shortDrag = MiniPlayerGestureMath.resolveGesture(
            axis = MiniPlayerSwipeAxis.VERTICAL,
            offsetX = 0f,
            offsetY = 20f,
            velocityX = 0f,
            velocityY = 100f,
            skipThresholdPx = 160f,
            dismissThresholdPx = 80f,
            expandThresholdPx = 80f,
            velocityThresholdPxPerSec = 1000f,
            canSkipNext = true,
            canSkipPrevious = true
        )
        assertEquals(MiniPlayerGestureAction.NONE, shortDrag)
    }
}
