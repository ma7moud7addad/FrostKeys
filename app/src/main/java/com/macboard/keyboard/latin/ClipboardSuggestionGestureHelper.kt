// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.latin

import kotlin.math.abs
import kotlin.math.sign

/**
 * Pure-Kotlin gesture classifier, drag visual state calculator, and release physics
 * for dismissing clipboard suggestion chips (both text and image/screenshot pills).
 *
 * Left, right, and upward swipes translate the chip 1:1 with the finger and dismiss on
 * release past threshold or fling velocity; downward swipes are intentionally never
 * consumed so SuggestionStripView's Hide-keyboard-by-swipe continues working seamlessly.
 */
object ClipboardSuggestionGestureHelper {
    const val SWIPE_DISMISS_THRESHOLD_DP = 28f
    const val FLING_DISMISS_VELOCITY_DP_PER_SEC = 300f
    const val MIN_DRAG_ALPHA = 0.35f
    const val MIN_DRAG_SCALE = 0.96f
    const val EXIT_SCALE = 0.92f
    const val LONG_PRESS_EXIT_SCALE = 0.85f
    const val SWIPE_EXIT_DURATION_MS = 170L
    const val SNAP_BACK_DURATION_MS = 180L
    const val LONG_PRESS_EXIT_DURATION_MS = 160L
    const val HORIZONTAL_EXIT_WIDTH_FACTOR = 0.7f
    const val DISMISS_PLAYS_AUDIO = false

    enum class DragAxis {
        NONE,
        HORIZONTAL,
        UP,
        DOWN_PASSTHROUGH
    }

    data class DragVisualState(
        val translationX: Float,
        val translationY: Float,
        val alpha: Float,
        val scale: Float,
        val progress: Float
    )

    data class ExitTarget(
        val translationX: Float,
        val translationY: Float
    )

    fun classifyDragAxis(dx: Float, dy: Float, touchSlopPx: Float): DragAxis {
        val absDx = abs(dx)
        val absDy = abs(dy)
        if (absDx <= touchSlopPx && absDy <= touchSlopPx) return DragAxis.NONE
        if (absDx >= absDy) return DragAxis.HORIZONTAL
        return if (dy < 0f) DragAxis.UP else DragAxis.DOWN_PASSTHROUGH
    }

    fun computeDragVisualState(
        axis: DragAxis,
        dx: Float,
        dy: Float,
        dismissThresholdPx: Float
    ): DragVisualState {
        val safeThreshold = dismissThresholdPx.coerceAtLeast(1f)
        return when (axis) {
            DragAxis.HORIZONTAL -> {
                val progress = (abs(dx) / safeThreshold).coerceIn(0f, 1f)
                DragVisualState(
                    translationX = dx,
                    translationY = 0f,
                    alpha = 1f - (1f - MIN_DRAG_ALPHA) * progress,
                    scale = 1f - (1f - MIN_DRAG_SCALE) * progress,
                    progress = progress
                )
            }
            DragAxis.UP -> {
                val clampedDy = dy.coerceAtMost(0f)
                val progress = (abs(clampedDy) / safeThreshold).coerceIn(0f, 1f)
                DragVisualState(
                    translationX = 0f,
                    translationY = clampedDy,
                    alpha = 1f - (1f - MIN_DRAG_ALPHA) * progress,
                    scale = 1f - (1f - MIN_DRAG_SCALE) * progress,
                    progress = progress
                )
            }
            DragAxis.NONE, DragAxis.DOWN_PASSTHROUGH -> DragVisualState(
                translationX = 0f,
                translationY = 0f,
                alpha = 1f,
                scale = 1f,
                progress = 0f
            )
        }
    }

    fun shouldCommitDismiss(
        axis: DragAxis,
        dx: Float,
        dy: Float,
        velocityX: Float,
        velocityY: Float,
        thresholdPx: Float,
        minFlingVelocityPxPerSec: Float
    ): Boolean {
        if (thresholdPx <= 0f) return false
        return when (axis) {
            DragAxis.HORIZONTAL -> {
                val pastDistance = abs(dx) >= thresholdPx
                val fastFlingOutward = abs(velocityX) >= minFlingVelocityPxPerSec &&
                    (dx == 0f || dx * velocityX >= 0f)
                pastDistance || fastFlingOutward
            }
            DragAxis.UP -> {
                val pastDistance = dy <= -thresholdPx
                val fastFlingUp = velocityY <= -minFlingVelocityPxPerSec && dy <= 0f
                pastDistance || fastFlingUp
            }
            DragAxis.NONE, DragAxis.DOWN_PASSTHROUGH -> false
        }
    }

    fun computeExitTarget(
        axis: DragAxis,
        dx: Float,
        velocityX: Float,
        chipWidthPx: Float,
        stripHeightPx: Float
    ): ExitTarget {
        return when (axis) {
            DragAxis.HORIZONTAL -> {
                val dir = when {
                    dx != 0f -> sign(dx)
                    velocityX != 0f -> sign(velocityX)
                    else -> 1f
                }
                ExitTarget(
                    translationX = dir * chipWidthPx * HORIZONTAL_EXIT_WIDTH_FACTOR,
                    translationY = 0f
                )
            }
            DragAxis.UP -> ExitTarget(
                translationX = 0f,
                translationY = -stripHeightPx
            )
            DragAxis.NONE, DragAxis.DOWN_PASSTHROUGH -> ExitTarget(0f, 0f)
        }
    }

    fun shouldDismissOnSwipe(dx: Float, dy: Float, thresholdPx: Float): Boolean {
        if (thresholdPx <= 0f) return false
        val absDx = abs(dx)
        val absDy = abs(dy)
        if (absDx >= thresholdPx && absDx >= absDy) return true
        if (dy <= -thresholdPx && absDy > absDx) return true
        return false
    }

    fun isDownwardSwipePastSlop(dx: Float, dy: Float, touchSlopPx: Float): Boolean =
        dy > touchSlopPx && abs(dy) > abs(dx)
}
