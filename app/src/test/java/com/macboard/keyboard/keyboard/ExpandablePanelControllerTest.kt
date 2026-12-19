// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard

import kotlin.test.Test
import kotlin.test.assertEquals

class ExpandablePanelControllerTest {

    @Test
    fun scrimAlphaInterpolatesLinearlyAndClamps() {
        assertEquals(0f, ExpandablePanelController.computeScrimAlpha(-0.5f), 0.0001f)
        assertEquals(0f, ExpandablePanelController.computeScrimAlpha(0f), 0.0001f)
        assertEquals(
            ExpandablePanelController.MAX_SCRIM_ALPHA * 0.5f,
            ExpandablePanelController.computeScrimAlpha(0.5f),
            0.0001f
        )
        assertEquals(
            ExpandablePanelController.MAX_SCRIM_ALPHA,
            ExpandablePanelController.computeScrimAlpha(1f),
            0.0001f
        )
        assertEquals(
            ExpandablePanelController.MAX_SCRIM_ALPHA,
            ExpandablePanelController.computeScrimAlpha(1.5f),
            0.0001f
        )
    }

    @Test
    fun settleTargetRespectsFlingVelocity() {
        // Fast upward fling (negative screen Y velocity) expands even from low drag progress.
        assertEquals(
            1f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.1f,
                dragStartFraction = 0f,
                screenVelocityYPxPerSec = -2000f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )
        // Fast downward fling (positive screen Y velocity) collapses even from high progress.
        assertEquals(
            0f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.9f,
                dragStartFraction = 1f,
                screenVelocityYPxPerSec = 2000f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )
    }

    @Test
    fun settleTargetAppliesHysteresisThresholdWithoutFling() {
        // Dragging up from collapsed: below threshold stays collapsed, at/above expands.
        assertEquals(
            0f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.25f,
                dragStartFraction = 0f,
                screenVelocityYPxPerSec = 0f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )
        assertEquals(
            1f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.35f,
                dragStartFraction = 0f,
                screenVelocityYPxPerSec = 0f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )

        // Dragging down from expanded: small pull stays expanded, >= 32% pull collapses.
        assertEquals(
            1f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.75f,
                dragStartFraction = 1f,
                screenVelocityYPxPerSec = 0f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )
        assertEquals(
            0f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.65f,
                dragStartFraction = 1f,
                screenVelocityYPxPerSec = 0f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )
    }

    @Test
    fun maxExpandDeltaUsesScreenRatioAndRespectsTopInsets() {
        // 2400px tall screen -> 82% = 1968px; collapsed = 850px -> delta = 1118px.
        assertEquals(
            1118,
            ExpandablePanelController.computeMaxExpandDeltaPx(
                availableHeightPx = 2400,
                statusBarTopInsetPx = 100,
                collapsedTotalHeightPx = 850,
                minTopStripPx = 72,
                minExpandableDeltaPx = 144,
            )
        )

        // Large top inset caps below 82% so status bar + top strip remain visible.
        assertEquals(
            650,
            ExpandablePanelController.computeMaxExpandDeltaPx(
                availableHeightPx = 1500,
                statusBarTopInsetPx = 350,
                collapsedTotalHeightPx = 400,
                minTopStripPx = 100,
                minExpandableDeltaPx = 100,
            )
        )

        // Tiny delta below minimum disables expansion cleanly.
        assertEquals(
            0,
            ExpandablePanelController.computeMaxExpandDeltaPx(
                availableHeightPx = 800,
                statusBarTopInsetPx = 80,
                collapsedTotalHeightPx = 600,
                minTopStripPx = 72,
                minExpandableDeltaPx = 144,
            )
        )
    }

    @Test
    fun availableHeightUsesDisplayFloorSoMaxExpandDeltaIsPositiveEvenBeforeFullscreenLayout() {
        // Even if InputView is still measured at collapsed keyboard height (850px),
        // display height (2400px) yields a positive maxExpandDeltaPx.
        val available = ExpandablePanelController.resolveAvailableHeightPx(
            inputViewHeightPx = 850,
            displayHeightPx = 2400,
        )
        assertEquals(2400, available)
        val delta = ExpandablePanelController.computeMaxExpandDeltaPx(
            availableHeightPx = available,
            statusBarTopInsetPx = 100,
            collapsedTotalHeightPx = 850,
            minTopStripPx = 72,
            minExpandableDeltaPx = 144,
        )
        assertEquals(1118, delta)
    }

    @Test
    fun verticalDragInterceptsOnHeaderOnlyForExpandAndHeaderOrTopOverscrollForCollapse() {
        // Header bar: upward drag when collapsed expands; downward drag when expanded collapses regardless of scroll.
        assertEquals(
            true,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = true,
                startedInEmptyBody = false,
                startedInScrollable = false,
                totalDy = -40f,
                fraction = 0f,
                canScrollableScrollUp = false,
            )
        )
        assertEquals(
            true,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = true,
                startedInEmptyBody = false,
                startedInScrollable = false,
                totalDy = 40f,
                fraction = 1f,
                canScrollableScrollUp = true,
            )
        )

        // Empty Clipboard body: never expands while collapsed; collapses downward when expanded.
        assertEquals(
            false,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = false,
                startedInEmptyBody = true,
                startedInScrollable = false,
                totalDy = -40f,
                fraction = 0f,
                canScrollableScrollUp = false,
            )
        )
        assertEquals(
            true,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = false,
                startedInEmptyBody = true,
                startedInScrollable = false,
                totalDy = 40f,
                fraction = 1f,
                canScrollableScrollUp = false,
            )
        )

        // Emoji / Clipboard scrollable grid: upward drag while collapsed MUST NOT expand (scrolls normally);
        // downward drag while expanded collapses ONLY when scrolled to the very top.
        assertEquals(
            false,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = false,
                startedInEmptyBody = false,
                startedInScrollable = true,
                totalDy = -40f,
                fraction = 0f,
                canScrollableScrollUp = false,
            )
        )
        assertEquals(
            false,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = false,
                startedInEmptyBody = false,
                startedInScrollable = true,
                totalDy = 40f,
                fraction = 1f,
                canScrollableScrollUp = true,
            )
        )
        assertEquals(
            true,
            ExpandablePanelController.shouldInterceptVerticalDrag(
                startedInHeader = false,
                startedInEmptyBody = false,
                startedInScrollable = true,
                totalDy = 40f,
                fraction = 1f,
                canScrollableScrollUp = false,
            )
        )
    }

    @Test
    fun swipeDownToHideTriggersOnlyFromCollapsedHeaderWhenEnabled() {
        val threshold = 150f

        // 1. Collapsed + header swipe down + setting ON -> triggers hide keyboard.
        assertEquals(
            true,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 12f,
                totalDy = 151f,
                thresholdPx = threshold,
            )
        )
        // Below threshold, mostly horizontal, or already triggered -> does NOT hide.
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 0f,
                totalDy = 150f,
                thresholdPx = threshold,
            )
        )
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 200f,
                totalDy = 160f,
                thresholdPx = threshold,
            )
        )
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = true,
                totalDx = 0f,
                totalDy = 200f,
                thresholdPx = threshold,
            )
        )

        // 2. Collapsed + header swipe down + setting OFF -> does NOT hide keyboard.
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = false,
                startedInHeader = true,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 0f,
                totalDy = 200f,
                thresholdPx = threshold,
            )
        )

        // 3. Expanded + header swipe down -> collapses ONLY, does NOT hide keyboard.
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = false,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 0f,
                totalDy = 200f,
                thresholdPx = threshold,
            )
        )

        // 4. Collapsed + drag up then back down in same gesture -> stays collapsed, does NOT hide.
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = true,
                didTriggerHideDuringGesture = false,
                totalDx = 0f,
                totalDy = 200f,
                thresholdPx = threshold,
            )
        )

        // 5. Collapsed + content area swipe down -> does NOT hide keyboard.
        assertEquals(
            false,
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = false,
                startedCollapsed = true,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 0f,
                totalDy = 200f,
                thresholdPx = threshold,
            )
        )
    }

    @Test
    fun alreadyCollapsedAtRestSkipsRelayoutBeforeHide() {
        assertEquals(
            true,
            ExpandablePanelController.isAlreadyCollapsedAtRest(
                currentExtraHeightPx = 0f,
                isDragging = false,
                isAnimating = false,
                scrimVisible = false,
                lastInterceptingOutsideTouches = false,
            )
        )
        assertEquals(
            false,
            ExpandablePanelController.isAlreadyCollapsedAtRest(
                currentExtraHeightPx = 12f,
                isDragging = false,
                isAnimating = false,
                scrimVisible = false,
                lastInterceptingOutsideTouches = false,
            )
        )
        assertEquals(
            false,
            ExpandablePanelController.isAlreadyCollapsedAtRest(
                currentExtraHeightPx = 0f,
                isDragging = true,
                isAnimating = false,
                scrimVisible = false,
                lastInterceptingOutsideTouches = false,
            )
        )
        assertEquals(
            false,
            ExpandablePanelController.isAlreadyCollapsedAtRest(
                currentExtraHeightPx = 0f,
                isDragging = false,
                isAnimating = false,
                scrimVisible = true,
                lastInterceptingOutsideTouches = false,
            )
        )
    }

    @Test
    fun headerDownwardSwipeWithUpwardJitterNeverEntersExpansion() {
        val slop = 24f
        assertEquals(
            false,
            ExpandablePanelController.shouldBeginHeaderContinuationDrag(
                totalDy = 35f,
                stepDy = -2f,
                fraction = 0f,
                touchSlopPx = slop,
            )
        )
        assertEquals(
            true,
            ExpandablePanelController.shouldBeginHeaderContinuationDrag(
                totalDy = -40f,
                stepDy = -8f,
                fraction = 0f,
                touchSlopPx = slop,
            )
        )
        assertEquals(
            true,
            ExpandablePanelController.shouldBeginHeaderContinuationDrag(
                totalDy = 20f,
                stepDy = 6f,
                fraction = 0.8f,
                touchSlopPx = slop,
            )
        )
    }
}
