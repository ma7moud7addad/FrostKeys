// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard

import android.annotation.SuppressLint
import android.view.Gravity
import kotlin.math.max
import kotlin.math.min

/**
 * Computed screen-space placement for a floating long-press key popup window.
 */
data class FloatingPopupPlacement(
    val containerScreenX: Int,
    val containerScreenY: Int,
    val panelScreenX: Int,
    val panelScreenY: Int,
    val panelTranslationX: Int,
    val layoutGravity: Int,
)

/**
 * Pure geometry helpers for positioning a floating {@link PopupKeysKeyboardView} in display
 * screen coordinates (extending freely above the keyboard frame) and translating pointer
 * coordinates via screen space.
 */
object FloatingPopupGeometry {

    @SuppressLint("RtlHardcoded")
    @JvmStatic
    fun computeFloatingPopupPlacement(
        anchorScreenX: Int,
        anchorScreenY: Int,
        defaultCoordX: Int,
        panelWidth: Int,
        panelHeight: Int,
        containerWidth: Int,
        containerHeight: Int,
        containerPaddingLeft: Int,
        containerPaddingTop: Int,
        containerPaddingBottom: Int,
        panelPaddingLeft: Int,
        panelPaddingBottom: Int,
        panelTopInContainer: Int,
        mostCommonKeyWidth: Int,
        displayLeft: Int,
        displayTop: Int,
        displayRight: Int,
        displayBottom: Int,
    ): FloatingPopupPlacement {
        val rawPanelX = anchorScreenX - defaultCoordX - containerPaddingLeft - panelPaddingLeft
        val rawContainerY = anchorScreenY - containerHeight + containerPaddingBottom + panelPaddingBottom

        val panelMaxX = max(displayLeft, displayRight - panelWidth)
        val panelFinalX = max(displayLeft, min(panelMaxX, rawPanelX))

        val center = panelFinalX + panelWidth / 2
        val halfKeyWidth = mostCommonKeyWidth / 2
        val layoutGravity = when {
            center < anchorScreenX - halfKeyWidth -> Gravity.RIGHT
            center > anchorScreenX + halfKeyWidth -> Gravity.LEFT
            else -> Gravity.CENTER_HORIZONTAL
        }

        val containerAdjustedX = if (panelWidth < containerWidth) {
            when (layoutGravity) {
                Gravity.LEFT -> panelFinalX
                Gravity.RIGHT -> panelFinalX + panelWidth - containerWidth
                else -> panelFinalX + (panelWidth - containerWidth) / 2
            }
        } else {
            rawPanelX
        }

        val containerMaxX = max(displayLeft, displayRight - containerWidth)
        val containerFinalX = max(displayLeft, min(containerMaxX, containerAdjustedX))

        // Clamp vertically ONLY to the display bounds (e.g. below status bar), never to the
        // keyboard/IME window top edge so multi-row popups float freely above the keyboard.
        val containerMaxY = max(displayTop, displayBottom - containerHeight)
        val containerFinalY = max(displayTop, min(containerMaxY, rawContainerY))

        val panelTranslationX = panelFinalX - containerFinalX
        val panelScreenX = containerFinalX + containerPaddingLeft + panelTranslationX
        val panelScreenY = containerFinalY + containerPaddingTop + panelTopInContainer

        return FloatingPopupPlacement(
            containerScreenX = containerFinalX,
            containerScreenY = containerFinalY,
            panelScreenX = panelScreenX,
            panelScreenY = panelScreenY,
            panelTranslationX = panelTranslationX,
            layoutGravity = layoutGravity,
        )
    }

    /**
     * Translates a touch coordinate in the host view's local space (e.g., MainKeyboardView where
     * dragging above the keyboard produces negative y) into the floating popup view's local space
     * using screen-space coordinates.
     */
    @JvmStatic
    fun translateParentLocalToPopupLocal(
        parentLocalCoord: Int,
        parentScreenOrigin: Int,
        popupScreenOrigin: Int,
    ): Int {
        val touchScreenCoord = parentScreenOrigin + parentLocalCoord
        return translateScreenToPopupLocal(touchScreenCoord, popupScreenOrigin)
    }

    @JvmStatic
    fun translateScreenToPopupLocal(
        touchScreenCoord: Int,
        popupScreenOrigin: Int,
    ): Int = touchScreenCoord - popupScreenOrigin

    /**
     * Converts desired absolute display-screen coordinates into parent-window-relative coordinates
     * suitable for {@link android.widget.PopupWindow#showAtLocation} (which offsets relative to
     * the parent window's origin on screen, not absolute screen (0, 0)).
     *
     * When the popup floats above a WRAP_CONTENT IME window, [windowY] is intentionally negative
     * and requires `PopupWindow.setClippingEnabled(false)` so WindowManager does not clamp it
     * down into the IME window.
     */
    @JvmStatic
    fun screenToWindowCoordinates(
        popupScreenX: Int,
        popupScreenY: Int,
        parentOnScreenX: Int,
        parentOnScreenY: Int,
        parentInWindowX: Int,
        parentInWindowY: Int,
    ): WindowPopupCoords {
        val parentWindowOriginX = parentOnScreenX - parentInWindowX
        val parentWindowOriginY = parentOnScreenY - parentInWindowY
        return WindowPopupCoords(
            windowX = popupScreenX - parentWindowOriginX,
            windowY = popupScreenY - parentWindowOriginY,
        )
    }
}

data class WindowPopupCoords(
    val windowX: Int,
    val windowY: Int,
)
