// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard

import android.content.Context
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.macboard.keyboard.latin.InputAttributes
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsValues
import com.macboard.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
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

    @Test
    fun initialTargetHeightComputesAndClampsOutOfRangeInputs() {
        val maxDelta = 1000
        assertEquals(0f, ExpandablePanelController.computeInitialTargetExtraHeightPx(maxDelta, 0), 0.001f)
        assertEquals(500f, ExpandablePanelController.computeInitialTargetExtraHeightPx(maxDelta, 50), 0.001f)
        assertEquals(1000f, ExpandablePanelController.computeInitialTargetExtraHeightPx(maxDelta, 100), 0.001f)
        assertEquals(0f, ExpandablePanelController.computeInitialTargetExtraHeightPx(maxDelta, -25), 0.001f)
        assertEquals(1000f, ExpandablePanelController.computeInitialTargetExtraHeightPx(maxDelta, 150), 0.001f)
        assertEquals(0f, ExpandablePanelController.computeInitialTargetExtraHeightPx(0, 100), 0.001f)
        assertEquals(0f, ExpandablePanelController.computeInitialTargetExtraHeightPx(-100, 50), 0.001f)
    }

    @Test
    fun initialExpandDurationScalesWithDistanceAndUsesSymmetricEaseInOutCurve() {
        assertEquals(240L, ExpandablePanelController.computeInitialExpandDurationMs(0f))
        assertEquals(265L, ExpandablePanelController.computeInitialExpandDurationMs(0.25f))
        assertEquals(290L, ExpandablePanelController.computeInitialExpandDurationMs(0.5f))
        assertEquals(340L, ExpandablePanelController.computeInitialExpandDurationMs(1f))
        assertEquals(240L, ExpandablePanelController.computeInitialExpandDurationMs(-0.5f))
        assertEquals(340L, ExpandablePanelController.computeInitialExpandDurationMs(1.5f))

        val interpolator = ExpandablePanelController.createInitialExpandInterpolator()
        assertEquals(0f, interpolator.getInterpolation(0f), 0.001f)
        assertEquals(0.5f, interpolator.getInterpolation(0.5f), 0.01f)
        assertEquals(1f, interpolator.getInterpolation(1f), 0.001f)

        val q1 = interpolator.getInterpolation(0.25f)
        val q3 = interpolator.getInterpolation(0.75f)
        // Ease-in-out starts slower than linear, ends slower than linear, and is symmetric around 0.5.
        assertTrue(q1 < 0.25f, "Expected slow ease-in start at t=0.25, got $q1")
        assertTrue(q3 > 0.75f, "Expected gentle ease-out landing at t=0.75, got $q3")
        assertEquals(1f, q1 + q3, 0.01f)
    }

    @Test
    fun independentClipboardAndEmojiScalesAndTwoStepCollapseFromIntermediateScale() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        prefs.edit {
            remove(Settings.PREF_INITIAL_CLIPBOARD_WINDOW_SCALE)
            remove(Settings.PREF_INITIAL_EMOJI_WINDOW_SCALE)
        }
        val attrs = InputAttributes(EditorInfo(), false, context.packageName)
        val defaults = SettingsValues(context, prefs, context.resources, attrs)
        assertEquals(Defaults.PREF_INITIAL_CLIPBOARD_WINDOW_SCALE, defaults.mInitialClipboardWindowScale)
        assertEquals(0, defaults.mInitialClipboardWindowScale)
        assertEquals(Defaults.PREF_INITIAL_EMOJI_WINDOW_SCALE, defaults.mInitialEmojiWindowScale)
        assertEquals(0, defaults.mInitialEmojiWindowScale)

        // Independent settings: Clipboard = 100%, Emoji = 0%
        prefs.edit {
            putInt(Settings.PREF_INITIAL_CLIPBOARD_WINDOW_SCALE, 100)
            putInt(Settings.PREF_INITIAL_EMOJI_WINDOW_SCALE, 0)
        }
        val custom = SettingsValues(context, prefs, context.resources, attrs)
        assertEquals(100, custom.mInitialClipboardWindowScale)
        assertEquals(0, custom.mInitialEmojiWindowScale)

        // Parked at 50% intermediate scale: dragging up expands to 100%, dragging down collapses to 0%.
        assertEquals(
            1f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.65f,
                dragStartFraction = 0.5f,
                screenVelocityYPxPerSec = 0f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )
        assertEquals(
            0f,
            ExpandablePanelController.resolveSettleTargetFraction(
                currentFraction = 0.35f,
                dragStartFraction = 0.5f,
                screenVelocityYPxPerSec = 0f,
                flingVelocityThresholdPxPerSec = 1000f,
            )
        )

        // 2-step Hide keyboard by swipe rule: swiping down from parked 50% (startedCollapsed = false)
        // collapses to 0% and MUST NOT hide the keyboard.
        assertFalse(
            ExpandablePanelController.shouldTriggerSwipeDownToHide(
                settingEnabled = true,
                startedInHeader = true,
                startedCollapsed = false,
                didEnterExpansionDuringGesture = false,
                didTriggerHideDuringGesture = false,
                totalDx = 0f,
                totalDy = 220f,
                thresholdPx = 150f,
            )
        )
    }
}
