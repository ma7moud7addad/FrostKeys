// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.animation.PathInterpolator
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.macboard.keyboard.latin.InputView
import com.macboard.keyboard.latin.RoundedKeyboardFrameView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Contract implemented by secondary keyboard panels (e.g., Clipboard, Emoji) that support
 * Samsung-style expandable bottom-sheet interaction.
 */
interface ExpandablePanel {
    fun setExpandedExtraHeight(extraHeightPx: Int)
    fun getExpandedExtraHeight(): Int
    fun getExpandableHeaderView(): View?
    fun getExpandableScrollableView(): View?
    fun getExpandableExcludedView(): View? = null
    fun canExpandSheet(): Boolean = true
    fun isBlockingSheetGesture(): Boolean = false
}

/**
 * Reusable bottom-sheet gesture, physics, scrim, and inset coordinator shared by expandable
 * secondary keyboard panels (Clipboard and Emoji).
 */
@SuppressLint("ClickableViewAccessibility")
class ExpandablePanelController(
    private val inputView: InputView,
    private val scrimView: View,
    private val frameView: RoundedKeyboardFrameView,
    private val onTouchRegionInvalidated: () -> Unit,
    private val isSwipeDownToHideEnabled: () -> Boolean = { false },
    private val onSwipeDownToHide: () -> Unit = {},
) {
    companion object {
        const val MAX_SCRIM_ALPHA = 0.45f
        const val EXPANDED_HEIGHT_SCREEN_RATIO = 0.82f
        const val SETTLE_DRAG_THRESHOLD = 0.32f
        const val SWIPE_DOWN_TO_HIDE_THRESHOLD_DP = 50f
        const val INITIAL_SCALE_MIN_PERCENT = 0
        const val INITIAL_SCALE_MAX_PERCENT = 100
        const val INITIAL_EXPAND_BASE_DURATION_MS = 240L
        const val INITIAL_EXPAND_EXTRA_DURATION_MS = 100L
        private const val INTERMEDIATE_DRAG_COMMIT_DELTA = 0.08f
        private const val MIN_TOP_VISIBLE_APP_STRIP_DP = 24f
        private const val MIN_EXPANDABLE_DELTA_DP = 48f
        private const val FLING_VELOCITY_MULTIPLIER = 3.5f
        private const val SPRING_STIFFNESS = 480f
        private const val SPRING_DAMPING = SpringForce.DAMPING_RATIO_NO_BOUNCY

        @JvmStatic
        fun clampInitialScalePercent(scalePercent: Int): Int =
            scalePercent.coerceIn(INITIAL_SCALE_MIN_PERCENT, INITIAL_SCALE_MAX_PERCENT)

        internal fun computeInitialTargetExtraHeightPx(
            maxExpandDeltaPx: Int,
            scalePercent: Int,
        ): Float {
            if (maxExpandDeltaPx <= 0) return 0f
            val fraction = clampInitialScalePercent(scalePercent) / 100f
            return maxExpandDeltaPx * fraction
        }

        internal fun computeInitialExpandDurationMs(targetFraction: Float): Long {
            val clamped = targetFraction.coerceIn(0f, 1f)
            return INITIAL_EXPAND_BASE_DURATION_MS +
                (INITIAL_EXPAND_EXTRA_DURATION_MS * clamped).roundToInt().toLong()
        }

        internal fun createInitialExpandInterpolator(): PathInterpolator =
            PathInterpolator(0.45f, 0f, 0.55f, 1f)

        internal fun resolveSettleTargetFraction(
            currentFraction: Float,
            dragStartFraction: Float,
            screenVelocityYPxPerSec: Float,
            flingVelocityThresholdPxPerSec: Float,
        ): Float {
            if (screenVelocityYPxPerSec < -flingVelocityThresholdPxPerSec) {
                return 1f
            }
            if (screenVelocityYPxPerSec > flingVelocityThresholdPxPerSec) {
                return 0f
            }
            if (dragStartFraction <= 0.05f) {
                return if (currentFraction >= SETTLE_DRAG_THRESHOLD) 1f else 0f
            }
            if (dragStartFraction >= 0.95f) {
                return if (currentFraction <= 1f - SETTLE_DRAG_THRESHOLD) 0f else 1f
            }
            val delta = currentFraction - dragStartFraction
            return when {
                delta >= INTERMEDIATE_DRAG_COMMIT_DELTA -> 1f
                delta <= -INTERMEDIATE_DRAG_COMMIT_DELTA -> 0f
                else -> dragStartFraction.coerceIn(0f, 1f)
            }
        }

        internal fun computeScrimAlpha(fraction: Float): Float =
            fraction.coerceIn(0f, 1f) * MAX_SCRIM_ALPHA

        internal fun resolveAvailableHeightPx(
            inputViewHeightPx: Int,
            displayHeightPx: Int,
        ): Int = max(inputViewHeightPx, displayHeightPx)

        internal fun shouldTriggerSwipeDownToHide(
            settingEnabled: Boolean,
            startedInHeader: Boolean,
            startedCollapsed: Boolean,
            didEnterExpansionDuringGesture: Boolean,
            didTriggerHideDuringGesture: Boolean,
            totalDx: Float,
            totalDy: Float,
            thresholdPx: Float,
        ): Boolean = settingEnabled &&
            startedInHeader &&
            startedCollapsed &&
            !didEnterExpansionDuringGesture &&
            !didTriggerHideDuringGesture &&
            totalDy > thresholdPx &&
            abs(totalDy) > abs(totalDx)

        internal fun isAlreadyCollapsedAtRest(
            currentExtraHeightPx: Float,
            isDragging: Boolean,
            isAnimating: Boolean,
            scrimVisible: Boolean,
            lastInterceptingOutsideTouches: Boolean,
        ): Boolean = currentExtraHeightPx <= 0.5f &&
            !isDragging &&
            !isAnimating &&
            !scrimVisible &&
            !lastInterceptingOutsideTouches

        internal fun shouldBeginHeaderContinuationDrag(
            totalDy: Float,
            stepDy: Float,
            fraction: Float,
            touchSlopPx: Float,
        ): Boolean = (totalDy < -touchSlopPx && stepDy < 0f && fraction < 1f) ||
            (stepDy > 0f && fraction > 0f)

        internal fun shouldInterceptVerticalDrag(
            startedInHeader: Boolean,
            startedInEmptyBody: Boolean,
            startedInScrollable: Boolean,
            totalDy: Float,
            fraction: Float,
            canScrollableScrollUp: Boolean,
        ): Boolean {
            val draggingUp = totalDy < 0f
            val draggingDown = totalDy > 0f
            if (startedInHeader) {
                return (draggingUp && fraction < 1f) || (draggingDown && fraction > 0f)
            }
            if (startedInEmptyBody) {
                return draggingDown && fraction > 0f
            }
            if (startedInScrollable) {
                return draggingDown && fraction > 0f && !canScrollableScrollUp
            }
            return false
        }

        internal fun computeMaxExpandDeltaPx(
            availableHeightPx: Int,
            statusBarTopInsetPx: Int,
            collapsedTotalHeightPx: Int,
            minTopStripPx: Int,
            minExpandableDeltaPx: Int,
        ): Int {
            if (availableHeightPx <= 0 || collapsedTotalHeightPx <= 0) return 0
            val ratioTarget = (availableHeightPx * EXPANDED_HEIGHT_SCREEN_RATIO).roundToInt()
            val insetCap = availableHeightPx - statusBarTopInsetPx - minTopStripPx
            val targetHeight = min(ratioTarget, insetCap)
            val delta = targetHeight - collapsedTotalHeightPx
            return if (delta >= minExpandableDeltaPx) delta else 0
        }
    }

    private val viewConfig = ViewConfiguration.get(inputView.context)
    private val touchSlop = viewConfig.scaledTouchSlop.toFloat()
    private val minFlingVelocity = max(
        viewConfig.scaledMinimumFlingVelocity * FLING_VELOCITY_MULTIPLIER,
        400f * inputView.resources.displayMetrics.density
    )
    private val maxFlingVelocity = viewConfig.scaledMaximumFlingVelocity.toFloat()
    private val swipeDownToHideThresholdPx =
        SWIPE_DOWN_TO_HIDE_THRESHOLD_DP * inputView.resources.displayMetrics.density

    private val tmpLocation = IntArray(2)

    private var activePanel: ExpandablePanel? = null
    private var currentExtraHeightPx = 0f
    private var maxExpandDeltaPx = 0
    private var isDragging = false
    private var isAnimating = false
    private var lastInterceptingOutsideTouches = false

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var dragStartFraction = 0f
    private var startedInHeader = false
    private var startedInScrollable = false
    private var startedInExcluded = false
    private var startedInEmptyBody = false
    private var startedCollapsed = false
    private var didEnterExpansionDuringGesture = false
    private var didTriggerHideDuringGesture = false
    private var didInterruptAnimationOnDown = false
    private var hasExceededSlop = false
    private var gestureLockedToChild = false
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var velocityTracker: VelocityTracker? = null

    private var springAnimation: SpringAnimation? = null
    private var initialExpandAnimator: ValueAnimator? = null
    private var pendingInitialExpandRunnable: Runnable? = null

    init {
        scrimView.setOnClickListener {
            if (isExpandedOrDragging()) {
                collapseAnimated()
            }
        }
    }

    @JvmOverloads
    fun attachPanel(panel: ExpandablePanel?, initialScalePercent: Int = 0) {
        cancelPendingInitialExpand()
        if (activePanel === panel) {
            if (panel == null) {
                resetToCollapsedImmediate()
            } else {
                refreshMaxExpandDeltaIfCollapsed()
            }
            return
        }
        // Step 1: Always switch & render the panel first at collapsed height (0%).
        resetToCollapsedImmediate()
        activePanel = panel
        if (panel != null) {
            val clampedScale = clampInitialScalePercent(initialScalePercent)
            val runnable = Runnable {
                pendingInitialExpandRunnable = null
                if (activePanel !== panel) return@Runnable
                refreshMaxExpandDeltaIfCollapsed()
                if (!panel.canExpandSheet() || isDragging) return@Runnable
                // Step 2: Gracefully animate from 0f to configured initial target height.
                val targetExtra = computeInitialTargetExtraHeightPx(maxExpandDeltaPx, clampedScale)
                if (targetExtra > 0.5f) {
                    animateInitialExpansionTo(targetExtra)
                }
            }
            pendingInitialExpandRunnable = runnable
            frameView.post(runnable)
        }
    }

    fun getActivePanel(): ExpandablePanel? = activePanel

    fun isPanelAttached(): Boolean = activePanel != null

    fun getCurrentExtraHeightPx(): Int = currentExtraHeightPx.roundToInt()

    fun getExpansionFraction(): Float =
        if (maxExpandDeltaPx > 0) (currentExtraHeightPx / maxExpandDeltaPx).coerceIn(0f, 1f) else 0f

    fun isExpandedOrDragging(): Boolean =
        activePanel != null && (currentExtraHeightPx > 0.5f || isDragging || isAnimating)

    fun isInterceptingOutsideTouches(): Boolean = isExpandedOrDragging()

    fun collapseAnimated() {
        if (activePanel == null) return
        if (currentExtraHeightPx <= 0.5f && !isDragging && !isAnimating) {
            cancelPendingInitialExpand()
            applyExpansion(0f)
            return
        }
        isDragging = false
        clearVelocityTracker()
        animateToExtraHeight(0f, startVelocityPxPerSec = 0f)
    }

    fun resetToCollapsedImmediate() {
        cancelPendingInitialExpand()
        val alreadyCollapsed = isAlreadyCollapsedAtRest(
            currentExtraHeightPx = currentExtraHeightPx,
            isDragging = isDragging,
            isAnimating = isAnimating,
            scrimVisible = scrimView.visibility != View.GONE,
            lastInterceptingOutsideTouches = lastInterceptingOutsideTouches,
        )
        resetGestureState()
        clearVelocityTracker()
        if (alreadyCollapsed) {
            return
        }
        cancelAnimation()
        isDragging = false
        isAnimating = false
        activePanel?.setExpandedExtraHeight(0)
        currentExtraHeightPx = 0f
        maxExpandDeltaPx = 0
        scrimView.alpha = 0f
        if (scrimView.visibility != View.GONE) {
            scrimView.visibility = View.GONE
        }
        frameView.setSheetExpansionFraction(0f)
        notifyTouchRegionIfChanged(force = lastInterceptingOutsideTouches)
    }

    fun handleBackPress(): Boolean {
        if (!isExpandedOrDragging()) return false
        collapseAnimated()
        return true
    }

    fun onConfigurationOrSizeChanged() {
        if (activePanel != null) {
            resetToCollapsedImmediate()
        }
    }

    /**
     * Intercepts and coordinates vertical sheet drag gestures from [RoundedKeyboardFrameView].
     */
    fun dispatchFrameTouchEvent(
        ev: MotionEvent,
        dispatchToSuper: (MotionEvent) -> Boolean,
    ): Boolean {
        val panel = activePanel
        if (panel == null || !panel.canExpandSheet()) {
            if (isDragging) {
                isDragging = false
                clearVelocityTracker()
                settleSheet(0f)
            }
            return dispatchToSuper(ev)
        }

        val action = ev.actionMasked
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                val wasAnimating = isAnimating
                val wasCollapsed = currentExtraHeightPx <= 0.5f && !wasAnimating
                cancelAnimation()
                resetGestureState()
                startedCollapsed = wasCollapsed
                didInterruptAnimationOnDown = wasAnimating
                activePointerId = ev.getPointerId(0)
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawY = ev.rawY
                refreshMaxExpandDeltaIfCollapsed()
                dragStartFraction = getExpansionFraction()

                val excludedView = panel.getExpandableExcludedView()
                val headerView = panel.getExpandableHeaderView()
                val scrollableView = panel.getExpandableScrollableView()

                startedInExcluded = isPointInsideView(excludedView, ev.rawX, ev.rawY)
                startedInHeader = !startedInExcluded && isPointInsideView(headerView, ev.rawX, ev.rawY)
                startedInScrollable = !startedInExcluded && !startedInHeader &&
                    isPointInsideView(scrollableView, ev.rawX, ev.rawY)
                startedInEmptyBody = !startedInExcluded && !startedInHeader && !startedInScrollable

                initVelocityTracker()
                addScreenMovementToVelocityTracker(ev)

                val handledByChild = dispatchToSuper(ev)
                // Keep receiving MOVE events even if user starts dragging on a non-clickable header gap.
                return handledByChild || !startedInExcluded
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (didTriggerHideDuringGesture || isDragging) return true
                return dispatchToSuper(ev)
            }

            MotionEvent.ACTION_POINTER_UP -> {
                if (didTriggerHideDuringGesture) return true
                if (isDragging) {
                    val pointerIndex = ev.actionIndex
                    if (ev.getPointerId(pointerIndex) == activePointerId) {
                        val newIndex = if (pointerIndex == 0) 1 else 0
                        if (newIndex < ev.pointerCount) {
                            activePointerId = ev.getPointerId(newIndex)
                            lastRawY = getPointerRawY(ev, newIndex)
                        }
                    }
                    return true
                }
                return dispatchToSuper(ev)
            }

            MotionEvent.ACTION_MOVE -> {
                if (didTriggerHideDuringGesture) return true
                val pointerIndex = ev.findPointerIndex(activePointerId)
                if (pointerIndex < 0) {
                    return if (isDragging) true else dispatchToSuper(ev)
                }
                val pointerRawX = getPointerRawX(ev, pointerIndex)
                val pointerRawY = getPointerRawY(ev, pointerIndex)
                addScreenMovementToVelocityTracker(ev, pointerRawX, pointerRawY)

                if (isDragging) {
                    val deltaY = lastRawY - pointerRawY
                    lastRawY = pointerRawY
                    applyExpansion(currentExtraHeightPx + deltaY)
                    return true
                }

                if (startedInExcluded || gestureLockedToChild || panel.isBlockingSheetGesture()) {
                    lastRawY = pointerRawY
                    return dispatchToSuper(ev)
                }

                val totalDx = pointerRawX - downRawX
                val totalDy = pointerRawY - downRawY
                if (shouldTriggerSwipeDownToHide(
                        settingEnabled = isSwipeDownToHideEnabled(),
                        startedInHeader = startedInHeader,
                        startedCollapsed = startedCollapsed,
                        didEnterExpansionDuringGesture = didEnterExpansionDuringGesture,
                        didTriggerHideDuringGesture = didTriggerHideDuringGesture,
                        totalDx = totalDx,
                        totalDy = totalDy,
                        thresholdPx = swipeDownToHideThresholdPx,
                    )
                ) {
                    dispatchCancelToChildren(ev, dispatchToSuper)
                    resetToCollapsedImmediate()
                    didTriggerHideDuringGesture = true
                    onSwipeDownToHide()
                    return true
                }

                if (maxExpandDeltaPx <= 0) {
                    refreshMaxExpandDeltaIfCollapsed()
                    if (maxExpandDeltaPx <= 0) {
                        lastRawY = pointerRawY
                        return dispatchToSuper(ev)
                    }
                }

                val stepDy = pointerRawY - lastRawY
                val fraction = getExpansionFraction()

                if (!hasExceededSlop) {
                    if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                        hasExceededSlop = true
                        if (abs(totalDx) >= abs(totalDy)) {
                            // Horizontal swipe (e.g. clipboard swipe-to-dismiss): never hijack.
                            gestureLockedToChild = true
                            lastRawY = pointerRawY
                            return dispatchToSuper(ev)
                        }

                        if (shouldInterceptVerticalDrag(panel, totalDy, fraction)) {
                            return beginSheetDrag(ev, pointerRawY, -stepDy, dispatchToSuper)
                        }
                    }
                } else {
                    // Already moving vertically inside child (e.g. RecyclerView scrolling).
                    // Check continuous overscroll-to-collapse handoff when list reaches top,
                    // or reverse drag on header/empty body.
                    if (startedInScrollable) {
                        if (stepDy > 0f && fraction > 0f && !canScrollableScrollUp(panel)) {
                            return beginSheetDrag(ev, pointerRawY, -stepDy, dispatchToSuper)
                        }
                    } else if (startedInHeader) {
                        if (shouldBeginHeaderContinuationDrag(totalDy, stepDy, fraction, touchSlop)) {
                            return beginSheetDrag(ev, pointerRawY, -stepDy, dispatchToSuper)
                        }
                    } else if (startedInEmptyBody) {
                        if (stepDy > 0f && fraction > 0f) {
                            return beginSheetDrag(ev, pointerRawY, -stepDy, dispatchToSuper)
                        }
                    }
                }

                lastRawY = pointerRawY
                return dispatchToSuper(ev)
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (didTriggerHideDuringGesture) {
                    resetGestureState()
                    clearVelocityTracker()
                    return true
                }
                val velocityY = if (action == MotionEvent.ACTION_UP) computeScreenVelocityY() else 0f
                val wasDragging = isDragging
                val interruptedAnimation = didInterruptAnimationOnDown
                isDragging = false
                resetGestureState()
                clearVelocityTracker()

                if (wasDragging) {
                    settleSheet(velocityY)
                    return true
                }

                val handled = dispatchToSuper(ev)
                if (interruptedAnimation && maxExpandDeltaPx > 0 && currentExtraHeightPx > 0.5f &&
                    currentExtraHeightPx < maxExpandDeltaPx - 0.5f
                ) {
                    settleSheet(0f)
                }
                return handled
            }
        }

        return dispatchToSuper(ev)
    }

    private fun shouldInterceptVerticalDrag(
        panel: ExpandablePanel,
        totalDy: Float,
        fraction: Float,
    ): Boolean = shouldInterceptVerticalDrag(
        startedInHeader = startedInHeader,
        startedInEmptyBody = startedInEmptyBody,
        startedInScrollable = startedInScrollable,
        totalDy = totalDy,
        fraction = fraction,
        canScrollableScrollUp = canScrollableScrollUp(panel),
    )

    private fun beginSheetDrag(
        ev: MotionEvent,
        pointerRawY: Float,
        initialExtraDelta: Float,
        dispatchToSuper: (MotionEvent) -> Boolean,
    ): Boolean {
        isDragging = true
        if (currentExtraHeightPx > 0.5f || initialExtraDelta > 0f) {
            didEnterExpansionDuringGesture = true
        }
        lastRawY = pointerRawY
        dispatchCancelToChildren(ev, dispatchToSuper)
        applyExpansion(currentExtraHeightPx + initialExtraDelta)
        return true
    }

    private fun dispatchCancelToChildren(
        sourceEvent: MotionEvent,
        dispatchToSuper: (MotionEvent) -> Boolean,
    ) {
        val now = SystemClock.uptimeMillis()
        val cancelEvent = MotionEvent.obtain(
            sourceEvent.downTime,
            now,
            MotionEvent.ACTION_CANCEL,
            sourceEvent.x,
            sourceEvent.y,
            0
        )
        try {
            dispatchToSuper(cancelEvent)
        } finally {
            cancelEvent.recycle()
        }
    }

    private fun canScrollableScrollUp(panel: ExpandablePanel): Boolean {
        val scrollable = panel.getExpandableScrollableView() ?: return false
        if (!scrollable.isShown) return false
        return scrollable.canScrollVertically(-1)
    }

    private fun settleSheet(screenVelocityYPxPerSec: Float) {
        if (maxExpandDeltaPx <= 0) {
            applyExpansion(0f)
            return
        }
        val targetFraction = resolveSettleTargetFraction(
            currentFraction = getExpansionFraction(),
            dragStartFraction = dragStartFraction,
            screenVelocityYPxPerSec = screenVelocityYPxPerSec,
            flingVelocityThresholdPxPerSec = minFlingVelocity,
        )
        val targetHeight = targetFraction * maxExpandDeltaPx
        // Screen Y velocity is negative when moving UP, while extraHeight increases UP.
        animateToExtraHeight(targetHeight, startVelocityPxPerSec = -screenVelocityYPxPerSec)
    }

    private fun animateInitialExpansionTo(targetExtraHeightPx: Float) {
        cancelAnimation()
        if (maxExpandDeltaPx <= 0) return
        val clampedTarget = targetExtraHeightPx.coerceIn(0f, maxExpandDeltaPx.toFloat())
        if (clampedTarget <= 0.5f) return

        val targetFraction = (clampedTarget / maxExpandDeltaPx.toFloat()).coerceIn(0f, 1f)
        isAnimating = true
        notifyTouchRegionIfChanged(force = false)

        val animator = ValueAnimator.ofFloat(0f, clampedTarget).apply {
            duration = computeInitialExpandDurationMs(targetFraction)
            interpolator = createInitialExpandInterpolator()
            addUpdateListener { anim ->
                applyExpansion(anim.animatedValue as Float)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var wasCanceled = false

                override fun onAnimationCancel(animation: Animator) {
                    wasCanceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (initialExpandAnimator === animation) {
                        initialExpandAnimator = null
                    }
                    if (!wasCanceled) {
                        isAnimating = false
                        applyExpansion(clampedTarget)
                    }
                }
            })
        }
        initialExpandAnimator = animator
        animator.start()
    }

    private fun animateToExtraHeight(targetExtraHeightPx: Float, startVelocityPxPerSec: Float) {
        cancelAnimation()
        val clampedTarget = targetExtraHeightPx.coerceIn(0f, maxExpandDeltaPx.toFloat())
        if (abs(currentExtraHeightPx - clampedTarget) < 1f) {
            isAnimating = false
            applyExpansion(clampedTarget)
            return
        }
        isAnimating = true
        notifyTouchRegionIfChanged(force = false)

        val valueHolder = FloatValueHolder(currentExtraHeightPx)
        val spring = SpringForce(clampedTarget).apply {
            stiffness = SPRING_STIFFNESS
            dampingRatio = SPRING_DAMPING
        }
        springAnimation = SpringAnimation(valueHolder).apply {
            this.spring = spring
            setMinValue(0f)
            setMaxValue(max(1f, maxExpandDeltaPx.toFloat()))
            setStartVelocity(startVelocityPxPerSec.coerceIn(-maxFlingVelocity, maxFlingVelocity))
            addUpdateListener { _, value, _ ->
                applyExpansion(value)
            }
            addEndListener { _, canceled, _, _ ->
                if (!canceled) {
                    isAnimating = false
                    applyExpansion(clampedTarget)
                }
                springAnimation = null
            }
            start()
        }
    }

    private fun cancelPendingInitialExpand() {
        pendingInitialExpandRunnable?.let { frameView.removeCallbacks(it) }
        pendingInitialExpandRunnable = null
    }

    private fun cancelAnimation() {
        cancelPendingInitialExpand()
        initialExpandAnimator?.cancel()
        initialExpandAnimator = null
        springAnimation?.cancel()
        springAnimation = null
        isAnimating = false
    }

    private fun applyExpansion(rawExtraHeightPx: Float) {
        val panel = activePanel ?: return
        val maxDelta = max(0, maxExpandDeltaPx).toFloat()
        val clamped = rawExtraHeightPx.coerceIn(0f, maxDelta)
        if (clamped > 0.5f) {
            didEnterExpansionDuringGesture = true
        }
        currentExtraHeightPx = clamped

        val roundedExtra = clamped.roundToInt()
        if (panel.getExpandedExtraHeight() != roundedExtra) {
            panel.setExpandedExtraHeight(roundedExtra)
        }

        val fraction = if (maxDelta > 0f) (clamped / maxDelta).coerceIn(0f, 1f) else 0f
        val scrimAlpha = computeScrimAlpha(fraction)
        if (scrimAlpha > 0.001f || isDragging || isAnimating) {
            if (scrimView.visibility != View.VISIBLE) {
                scrimView.visibility = View.VISIBLE
            }
            scrimView.alpha = scrimAlpha
        } else {
            scrimView.alpha = 0f
            if (scrimView.visibility != View.GONE) {
                scrimView.visibility = View.GONE
            }
        }

        frameView.setSheetExpansionFraction(fraction)
        notifyTouchRegionIfChanged(force = false)
    }

    private fun notifyTouchRegionIfChanged(force: Boolean) {
        val nowIntercepting = isInterceptingOutsideTouches()
        if (force || nowIntercepting != lastInterceptingOutsideTouches) {
            lastInterceptingOutsideTouches = nowIntercepting
            onTouchRegionInvalidated()
        }
    }

    private fun refreshMaxExpandDeltaIfCollapsed() {
        if (currentExtraHeightPx > 0.5f && maxExpandDeltaPx > 0) return

        val density = inputView.resources.displayMetrics.density
        val availableHeight = resolveAvailableHeightPx(
            inputViewHeightPx = inputView.height,
            displayHeightPx = inputView.resources.displayMetrics.heightPixels,
        )
        val statusBarInset = resolveTopSystemInsetPx()
        val collapsedTotalHeight = max(frameView.height, frameView.measuredHeight) -
            currentExtraHeightPx.roundToInt()

        maxExpandDeltaPx = computeMaxExpandDeltaPx(
            availableHeightPx = availableHeight,
            statusBarTopInsetPx = statusBarInset,
            collapsedTotalHeightPx = collapsedTotalHeight,
            minTopStripPx = (MIN_TOP_VISIBLE_APP_STRIP_DP * density).roundToInt(),
            minExpandableDeltaPx = (MIN_EXPANDABLE_DELTA_DP * density).roundToInt(),
        )
    }

    @Suppress("DEPRECATION")
    private fun resolveTopSystemInsetPx(): Int {
        val rootInsets = inputView.rootWindowInsets
        if (rootInsets != null) {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                rootInsets.getInsets(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.displayCutout()
                ).top
            } else {
                rootInsets.systemWindowInsetTop
            }
        }
        val res = inputView.resources
        val resId = res.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) res.getDimensionPixelSize(resId) else 0
    }

    private fun isPointInsideView(view: View?, rawX: Float, rawY: Float): Boolean {
        if (view == null || !view.isShown || view.width <= 0 || view.height <= 0) return false
        view.getLocationOnScreen(tmpLocation)
        val left = tmpLocation[0].toFloat()
        val top = tmpLocation[1].toFloat()
        return rawX >= left && rawX <= left + view.width && rawY >= top && rawY <= top + view.height
    }

    private fun getPointerRawX(ev: MotionEvent, pointerIndex: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ev.getRawX(pointerIndex)
        } else {
            ev.getX(pointerIndex) + (ev.rawX - ev.x)
        }

    private fun getPointerRawY(ev: MotionEvent, pointerIndex: Int): Float =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ev.getRawY(pointerIndex)
        } else {
            ev.getY(pointerIndex) + (ev.rawY - ev.y)
        }

    private fun initVelocityTracker() {
        clearVelocityTracker()
        velocityTracker = VelocityTracker.obtain()
    }

    private fun addScreenMovementToVelocityTracker(
        ev: MotionEvent,
        rawX: Float = ev.rawX,
        rawY: Float = ev.rawY,
    ) {
        val tracker = velocityTracker ?: return
        val copy = MotionEvent.obtain(ev)
        copy.setLocation(rawX, rawY)
        try {
            tracker.addMovement(copy)
        } finally {
            copy.recycle()
        }
    }

    private fun computeScreenVelocityY(): Float {
        val tracker = velocityTracker ?: return 0f
        tracker.computeCurrentVelocity(1000, maxFlingVelocity)
        return tracker.yVelocity
    }

    private fun clearVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun resetGestureState() {
        startedInHeader = false
        startedInScrollable = false
        startedInExcluded = false
        startedInEmptyBody = false
        startedCollapsed = false
        didEnterExpansionDuringGesture = false
        didTriggerHideDuringGesture = false
        didInterruptAnimationOnDown = false
        hasExceededSlop = false
        gestureLockedToChild = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
    }
}
