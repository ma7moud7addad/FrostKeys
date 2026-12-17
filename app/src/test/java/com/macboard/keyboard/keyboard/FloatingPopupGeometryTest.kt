// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard

import android.view.Gravity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FloatingPopupGeometryTest {

    @Test
    fun topRowMultiRowPopupFloatsAboveKeyboardWithoutClampingToKeyboardTop() {
        // Keyboard top is at screen Y = 1520; MainKeyboardView top is at 1600;
        // 'u' key is on the top row (anchorScreenY = 1608) with a 2-row popup (height = 280).
        val keyboardTopScreenY = 1520
        val placement = FloatingPopupGeometry.computeFloatingPopupPlacement(
            anchorScreenX = 720,
            anchorScreenY = 1608,
            defaultCoordX = 150,
            panelWidth = 360,
            panelHeight = 280,
            containerWidth = 360,
            containerHeight = 280,
            containerPaddingLeft = 0,
            containerPaddingTop = 0,
            containerPaddingBottom = 0,
            panelPaddingLeft = 16,
            panelPaddingBottom = 12,
            panelTopInContainer = 0,
            mostCommonKeyWidth = 108,
            displayLeft = 0,
            displayTop = 84, // status bar height
            displayRight = 1080,
            displayBottom = 2400,
        )

        // Expected containerScreenY = 1608 - 280 + 12 = 1340, which is 180px ABOVE keyboard top!
        assertEquals(1340, placement.containerScreenY)
        assertTrue(
            placement.containerScreenY < keyboardTopScreenY,
            "Popup must extend freely above the keyboard top edge instead of being pushed down"
        )
        assertEquals(554, placement.containerScreenX) // 720 - 150 - 16
        assertEquals(0, placement.panelTranslationX)
    }

    @Test
    fun horizontalEdgesClampToDisplayBoundsAndTopClampsToStatusBar() {
        // Left-edge key (e.g. 'q' at x = 54) clamps to displayLeft (0).
        val leftPlacement = FloatingPopupGeometry.computeFloatingPopupPlacement(
            anchorScreenX = 54,
            anchorScreenY = 1600,
            defaultCoordX = 160,
            panelWidth = 340,
            panelHeight = 140,
            containerWidth = 340,
            containerHeight = 140,
            containerPaddingLeft = 0,
            containerPaddingTop = 0,
            containerPaddingBottom = 0,
            panelPaddingLeft = 16,
            panelPaddingBottom = 8,
            panelTopInContainer = 0,
            mostCommonKeyWidth = 108,
            displayLeft = 0,
            displayTop = 84,
            displayRight = 1080,
            displayBottom = 2400,
        )
        assertEquals(0, leftPlacement.containerScreenX)
        assertEquals(Gravity.LEFT, leftPlacement.layoutGravity)

        // Right-edge key (e.g. 'p' at x = 1026) clamps to displayRight - panelWidth (740).
        val rightPlacement = FloatingPopupGeometry.computeFloatingPopupPlacement(
            anchorScreenX = 1026,
            anchorScreenY = 1600,
            defaultCoordX = 160,
            panelWidth = 340,
            panelHeight = 140,
            containerWidth = 340,
            containerHeight = 140,
            containerPaddingLeft = 0,
            containerPaddingTop = 0,
            containerPaddingBottom = 0,
            panelPaddingLeft = 16,
            panelPaddingBottom = 8,
            panelTopInContainer = 0,
            mostCommonKeyWidth = 108,
            displayLeft = 0,
            displayTop = 84,
            displayRight = 1080,
            displayBottom = 2400,
        )
        assertEquals(740, rightPlacement.containerScreenX)
        assertEquals(Gravity.RIGHT, rightPlacement.layoutGravity)

        // Very tall popup near top of screen never goes behind status bar (displayTop = 84).
        val topClamped = FloatingPopupGeometry.computeFloatingPopupPlacement(
            anchorScreenX = 540,
            anchorScreenY = 200,
            defaultCoordX = 160,
            panelWidth = 340,
            panelHeight = 280,
            containerWidth = 340,
            containerHeight = 280,
            containerPaddingLeft = 0,
            containerPaddingTop = 0,
            containerPaddingBottom = 0,
            panelPaddingLeft = 16,
            panelPaddingBottom = 8,
            panelTopInContainer = 0,
            mostCommonKeyWidth = 108,
            displayLeft = 0,
            displayTop = 84,
            displayRight = 1080,
            displayBottom = 2400,
        )
        assertEquals(84, topClamped.containerScreenY)
    }

    @Test
    fun screenSpaceTouchTranslationMapsNegativeParentYToTopPopupRowAccurately() {
        // MainKeyboardView starts at screen Y = 1600.
        // Floating 2-row popup sits at screen X = 554, screen Y = 1340 (height = 280).
        // Top row of popup is around local Y = 0..140 (screen Y = 1340..1480).
        val parentScreenX = 0
        val parentScreenY = 1600
        val popupScreenX = 554
        val popupScreenY = 1340

        // User slides finger upward above MainKeyboardView (parentLocalY = -200 -> screenY = 1400).
        val localX = FloatingPopupGeometry.translateParentLocalToPopupLocal(
            parentLocalCoord = 610,
            parentScreenOrigin = parentScreenX,
            popupScreenOrigin = popupScreenX,
        )
        val localY = FloatingPopupGeometry.translateParentLocalToPopupLocal(
            parentLocalCoord = -200,
            parentScreenOrigin = parentScreenY,
            popupScreenOrigin = popupScreenY,
        )

        assertEquals(56, localX) // hits leftmost key in top row
        assertEquals(60, localY) // hits vertical center of top row (0..140)
    }

    @Test
    fun screenToWindowCoordinatesSubtractsImeWindowOriginForTopAndMiddleRowKeys() {
        // WRAP_CONTENT IME window starts at screen Y = 1480.
        // MainKeyboardView sits inside the IME window at parentInWindowY = 120 (screen Y = 1600).
        val parentOnScreenX = 0
        val parentOnScreenY = 1600
        val parentInWindowX = 0
        val parentInWindowY = 120

        // Top-row key ('u') 2-row popup wants to float at screen Y = 1340 (140px above IME top).
        // windowY MUST be -140 (negative), NOT +1340 (which would push it off the bottom!).
        val topRowWindowCoords = FloatingPopupGeometry.screenToWindowCoordinates(
            popupScreenX = 554,
            popupScreenY = 1340,
            parentOnScreenX = parentOnScreenX,
            parentOnScreenY = parentOnScreenY,
            parentInWindowX = parentInWindowX,
            parentInWindowY = parentInWindowY,
        )
        assertEquals(554, topRowWindowCoords.windowX)
        assertEquals(-140, topRowWindowCoords.windowY)

        // Middle-row key ('a') popup sits at screen Y = 1620 (inside IME window, 140px below IME top).
        val middleRowWindowCoords = FloatingPopupGeometry.screenToWindowCoordinates(
            popupScreenX = 24,
            popupScreenY = 1620,
            parentOnScreenX = parentOnScreenX,
            parentOnScreenY = parentOnScreenY,
            parentInWindowX = parentInWindowX,
            parentInWindowY = parentInWindowY,
        )
        assertEquals(24, middleRowWindowCoords.windowX)
        assertEquals(140, middleRowWindowCoords.windowY)
    }
}
