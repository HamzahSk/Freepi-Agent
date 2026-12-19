package com.moviro.app.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class MiniPlayerBoundsTest {
    @Test fun docksAboveNavigationAndClampsEveryEdge() {
        val area = miniPlayerSafeArea(IntSize(400, 800), IntRect(12, 26, 18, 22), bottomBarHeight = 86, margin = 8)
        assertEquals(IntRect(20, 34, 374, 706), area)
        val bounds = MiniPlayerBounds(area, IntSize(196, 117))
        val docked = Offset(1f, 1f)
        assertEquals(IntOffset(178, 589), bounds.position(docked))
        assertEquals(IntOffset(20, 589), bounds.position(bounds.drag(docked, Offset(-900f, 900f))))
        assertEquals(IntOffset(178, 34), bounds.position(bounds.drag(docked, Offset(900f, -900f))))
        assertEquals(IntOffset(20, 34), bounds.position(bounds.drag(docked, Offset(-900f, -900f))))
        assertEquals(IntOffset(178, 589), bounds.position(bounds.drag(Offset.Zero, Offset(900f, 900f))))
    }

    @Test fun recomputesPositionForResizeAndBottomNavigationChanges() {
        val portrait = miniPlayerSafeArea(IntSize(400, 800), IntRect(0, 30, 0, 20), bottomBarHeight = 0, margin = 8)
        val dockedWithBar = miniPlayerSafeArea(IntSize(400, 800), IntRect(0, 30, 0, 20), bottomBarHeight = 96, margin = 8)
        val landscape = miniPlayerSafeArea(IntSize(800, 400), IntRect(30, 0, 20, 20), bottomBarHeight = 0, margin = 8)
        val popup = IntSize(196, 117)
        val position = Offset(0.25f, 1f)
        assertEquals(IntOffset(55, 655), MiniPlayerBounds(portrait, popup).position(position))
        assertEquals(IntOffset(55, 579), MiniPlayerBounds(dockedWithBar, popup).position(position))
        assertEquals(IntOffset(173, 255), MiniPlayerBounds(landscape, popup).position(position))
    }

    @Test fun enlargedVideoFitsSmallLandscapeAndSplitWindowAfterResize() {
        val portrait = miniPlayerSafeArea(IntSize(320, 640), IntRect(0, 24, 0, 24), 96, 8)
        val landscape = miniPlayerSafeArea(IntSize(640, 240), IntRect(24, 0, 24, 24), 96, 8)
        val split = miniPlayerSafeArea(IntSize(220, 300), IntRect(0, 24, 0, 24), 96, 8)
        assertEquals(234, miniPlayerVideoWidth(portrait, 234, 8))
        listOf(portrait, landscape, split).forEach { area ->
            val width = miniPlayerVideoWidth(area, 234, 8)
            val size = IntSize(width + 16, (width / (16f / 9f)).toInt() + 16)
            val bounds = MiniPlayerBounds(area, size)
            val position = bounds.position(bounds.drag(Offset(0.9f, 0.8f), Offset(900f, 900f)))
            org.junit.Assert.assertTrue(position.x >= area.left && position.y >= area.top)
            org.junit.Assert.assertTrue(position.x + size.width <= area.right)
            org.junit.Assert.assertTrue(position.y + size.height <= area.bottom)
        }
    }

    @Test fun shrinksOnlyToFitWidthOrHeightAndHandlesNoRoom() {
        assertEquals(180, miniPlayerVideoWidth(IntRect(0, 0, 400, 800), 180, 8))
        assertEquals(124, miniPlayerVideoWidth(IntRect(0, 0, 140, 800), 180, 8))
        assertEquals(96, miniPlayerVideoWidth(IntRect(0, 0, 400, 70), 180, 8))
        val squeezed = miniPlayerSafeArea(IntSize(30, 40), IntRect(20, 30, 20, 10), bottomBarHeight = 100, margin = 8)
        assertEquals(0, miniPlayerVideoWidth(squeezed, 180, 8))
        val position = Offset(0.4f, 0.7f)
        val bounds = MiniPlayerBounds(squeezed, IntSize.Zero)
        assertEquals(position, bounds.drag(position, Offset(80f, -90f)))
    }
}
