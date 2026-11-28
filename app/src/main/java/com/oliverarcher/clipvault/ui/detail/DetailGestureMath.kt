package com.oliverarcher.clipvault.ui.detail

import kotlin.math.abs
import kotlin.math.hypot

internal enum class DragAxis { NONE, HORIZONTAL_PAGE, VERTICAL_PANEL }

internal object DetailGestureMath {

    /**
     * 单指越过 touchSlop 时做一次方向锁定：
     * - 放宽横向夹角至 ±45°，贴合单手大拇指划图弧线
     * - 卡片已完全隐藏时向下划不锁定纵向（避免吞掉略微偏下的左右切图）
     * - 卡片已完全展开时向上划不锁定纵向
     */
    fun decideDragAxis(
        dx: Float,
        dy: Float,
        touchSlop: Float,
        panelProgress: Float
    ): DragAxis {
        if (hypot(dx, dy) < touchSlop) return DragAxis.NONE
        val adx = abs(dx)
        val ady = abs(dy)

        if (panelProgress <= 0.01f && dy > 0f) {
            return if (adx >= ady * 0.8f) DragAxis.HORIZONTAL_PAGE else DragAxis.NONE
        }
        if (panelProgress >= 0.99f && dy < 0f) {
            return if (adx >= ady * 0.8f) DragAxis.HORIZONTAL_PAGE else DragAxis.NONE
        }
        return if (adx >= ady) DragAxis.HORIZONTAL_PAGE else DragAxis.VERTICAL_PANEL
    }

    /**
     * 左右跟手切图松手判定：快速轻甩或拖动超过约 28% 屏宽即切页，否则弹回原页。
     */
    fun resolveTargetPage(
        startPage: Int,
        currentPage: Int,
        currentPageOffsetFraction: Float,
        pageCount: Int,
        velocityX: Float,
        flingVelocityThreshold: Float,
        distanceThreshold: Float = 0.28f
    ): Int {
        if (pageCount <= 1) return 0
        val movedFraction = (currentPage - startPage) + currentPageOffsetFraction
        val rawTarget = when {
            velocityX <= -flingVelocityThreshold -> startPage + 1
            velocityX >= flingVelocityThreshold -> startPage - 1
            movedFraction >= distanceThreshold -> startPage + 1
            movedFraction <= -distanceThreshold -> startPage - 1
            else -> startPage
        }
        return rawTarget.coerceIn(0, pageCount - 1)
    }

    /**
     * 上滑出卡片 / 下滑隐藏卡片的松手吸附判定（带方向滞回）：
     * - 快速上甩即展开，快速下甩即隐藏
     * - 慢速拖动时，从收起态拉过 22% 即展开，从展开态下拉超过 22% 即隐藏
     */
    fun resolvePanelOpenTarget(
        startProgress: Float,
        currentProgress: Float,
        velocityY: Float,
        flingVelocityThreshold: Float,
        dragThreshold: Float = 0.22f
    ): Boolean {
        if (velocityY <= -flingVelocityThreshold) return true
        if (velocityY >= flingVelocityThreshold) return false
        return if (startProgress < 0.5f) {
            currentProgress >= dragThreshold
        } else {
            currentProgress > (1f - dragThreshold)
        }
    }
}
