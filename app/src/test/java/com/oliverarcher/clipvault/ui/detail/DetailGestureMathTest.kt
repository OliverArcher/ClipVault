package com.oliverarcher.clipvault.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailGestureMathTest {

    @Test
    fun decideDragAxis_acceptsNaturalThumbArcAsHorizontal() {
        // ~35 degree diagonal swipe (dx=40, dy=28) should cleanly lock horizontal
        assertEquals(
            DragAxis.HORIZONTAL_PAGE,
            DetailGestureMath.decideDragAxis(dx = 40f, dy = 28f, touchSlop = 16f, panelProgress = 0f)
        )
        assertEquals(
            DragAxis.HORIZONTAL_PAGE,
            DetailGestureMath.decideDragAxis(dx = -40f, dy = -25f, touchSlop = 16f, panelProgress = 0f)
        )
    }

    @Test
    fun decideDragAxis_locksVerticalUpWhenClosedAndDownWhenOpen() {
        assertEquals(
            DragAxis.VERTICAL_PANEL,
            DetailGestureMath.decideDragAxis(dx = 8f, dy = -30f, touchSlop = 16f, panelProgress = 0f)
        )
        assertEquals(
            DragAxis.VERTICAL_PANEL,
            DetailGestureMath.decideDragAxis(dx = 10f, dy = 35f, touchSlop = 16f, panelProgress = 1f)
        )
    }

    @Test
    fun decideDragAxis_ignoresDeadDownwardSwipeWhenPanelHidden() {
        assertEquals(
            DragAxis.NONE,
            DetailGestureMath.decideDragAxis(dx = 5f, dy = 40f, touchSlop = 16f, panelProgress = 0f)
        )
    }

    @Test
    fun resolveTargetPage_handlesFlingAndDistanceThresholds() {
        assertEquals(
            2,
            DetailGestureMath.resolveTargetPage(
                startPage = 1,
                currentPage = 1,
                currentPageOffsetFraction = 0.08f,
                pageCount = 5,
                velocityX = -900f,
                flingVelocityThreshold = 600f
            )
        )
        assertEquals(
            0,
            DetailGestureMath.resolveTargetPage(
                startPage = 1,
                currentPage = 1,
                currentPageOffsetFraction = -0.32f,
                pageCount = 5,
                velocityX = 0f,
                flingVelocityThreshold = 600f
            )
        )
        assertEquals(
            1,
            DetailGestureMath.resolveTargetPage(
                startPage = 1,
                currentPage = 1,
                currentPageOffsetFraction = 0.15f,
                pageCount = 5,
                velocityX = 0f,
                flingVelocityThreshold = 600f
            )
        )
    }

    @Test
    fun resolvePanelOpenTarget_usesFlingAndHysteresis() {
        assertTrue(
            DetailGestureMath.resolvePanelOpenTarget(
                startProgress = 0f,
                currentProgress = 0.1f,
                velocityY = -900f,
                flingVelocityThreshold = 600f
            )
        )
        assertFalse(
            DetailGestureMath.resolvePanelOpenTarget(
                startProgress = 1f,
                currentProgress = 0.9f,
                velocityY = 900f,
                flingVelocityThreshold = 600f
            )
        )
        assertTrue(
            DetailGestureMath.resolvePanelOpenTarget(
                startProgress = 0f,
                currentProgress = 0.25f,
                velocityY = 0f,
                flingVelocityThreshold = 600f
            )
        )
        assertFalse(
            DetailGestureMath.resolvePanelOpenTarget(
                startProgress = 1f,
                currentProgress = 0.72f,
                velocityY = 0f,
                flingVelocityThreshold = 600f
            )
        )
    }
}
