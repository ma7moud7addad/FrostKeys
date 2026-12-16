// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.latin.suggestions

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.macboard.keyboard.event.HapticEvent
import com.macboard.keyboard.keyboard.KeyboardTypeface
import com.macboard.keyboard.latin.AudioAndHapticFeedbackManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.ResourceUtils
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Pure geometry and hit-detection helpers for Gboard-style Drag-to-Remove suggestion interaction.
 * Separated from Android Views so all hit-zone and positioning math can be unit-tested on the JVM.
 */
object SuggestionDragRemoveGeometry {
    /**
     * Returns true when either the dragged word pill center or the user's finger is inside the
     * expanded circular trash drop-target hit zone.
     */
    @JvmStatic
    fun isInsideTrashDropZone(
        fingerX: Float,
        fingerY: Float,
        pillCenterX: Float,
        pillCenterY: Float,
        targetCenterX: Float,
        targetCenterY: Float,
        targetRadiusPx: Float,
        hitSlopPx: Float,
    ): Boolean {
        if (targetRadiusPx <= 0f) return false
        val effectiveRadius = targetRadiusPx + max(0f, hitSlopPx)
        val fingerDist = hypot((fingerX - targetCenterX).toDouble(), (fingerY - targetCenterY).toDouble())
        if (fingerDist <= effectiveRadius) return true
        val pillDist = hypot((pillCenterX - targetCenterX).toDouble(), (pillCenterY - targetCenterY).toDouble())
        return pillDist <= effectiveRadius
    }

    /**
     * Computes the floating pill's center coordinates slightly above the user's finger so the
     * finger does not obscure the dragged suggestion word.
     */
    @JvmStatic
    fun computeFloatingPillCenter(
        fingerLocalX: Float,
        fingerLocalY: Float,
        pillWidthPx: Float,
        pillHeightPx: Float,
        verticalOffsetAboveFingerPx: Float,
        overlayWidthPx: Float,
        overlayHeightPx: Float,
        horizontalMarginPx: Float,
        topMarginPx: Float,
    ): Pair<Float, Float> {
        val halfW = pillWidthPx / 2f
        val halfH = pillHeightPx / 2f
        val minCenterX = horizontalMarginPx + halfW
        val maxCenterX = max(minCenterX, overlayWidthPx - horizontalMarginPx - halfW)
        val clampedX = fingerLocalX.coerceIn(minCenterX, maxCenterX)

        val minCenterY = topMarginPx + halfH
        val maxCenterY = max(minCenterY, overlayHeightPx - halfH)
        val desiredY = fingerLocalY - verticalOffsetAboveFingerPx
        val clampedY = desiredY.coerceIn(minCenterY, maxCenterY)
        return clampedX to clampedY
    }
}

/**
 * Full-screen IME overlay rendered inside InputView during Gboard-style Drag-to-Remove.
 *
 * - Draws a semi-transparent dark scrim strictly ABOVE the keyboard frame (never resizing or
 *   dimming the keyboard).
 * - Centers the "Remove suggestion" label and circular trash-bin drop target horizontally inside
 *   the scrim above the keyboard.
 * - Renders an elevated floating word pill slightly above the user's finger and tracks 2D pointer
 *   movement in screen coordinates (`rawX`, `rawY`) with zero clipping.
 */
class SuggestionDragRemoveOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    interface Callback {
        fun onDragStateChanged(active: Boolean)
        fun onDropConfirmed(word: String, indexInSuggestedWords: Int)
        fun onDragCancelled()
    }

    private val density = resources.displayMetrics.density
    private val trashSizePx = (64f * density).roundToInt()
    private val trashIconSizePx = (28f * density).roundToInt()
    private val trashHitSlopPx = 28f * density
    private val pillVerticalOffsetPx = 58f * density
    private val pillHorizontalMarginPx = 12f * density
    private val pillTopMarginPx = 16f * density
    private val targetBottomGapAboveKeyboardPx = (52f * density).roundToInt()

    private val scrimView: View
    private val targetGroup: LinearLayout
    private val removeLabel: TextView
    private val trashCircleContainer: FrameLayout
    private val trashCircleBackground: GradientDrawable
    private val trashIconView: ImageView
    private val floatingPill: TextView
    private val floatingPillBackground: GradientDrawable

    private val overlayLocationOnScreen = IntArray(2)
    private val keyboardFrameLocationOnScreen = IntArray(2)
    private val trashLocationOnScreen = IntArray(2)

    private var callback: Callback? = null
    private var keyboardFrameProvider: (() -> View?)? = null

    private var isDragActive = false
    private var isHoveringTrash = false
    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var draggedWord: String = ""
    private var draggedIndex: Int = -1
    private var lastRawX = 0f
    private var lastRawY = 0f

    init {
        visibility = GONE
        isClickable = false
        isFocusable = false
        clipChildren = false
        clipToPadding = false

        // Semi-transparent dark scrim covering only the area above the keyboard frame.
        scrimView = View(context).apply {
            setBackgroundColor(SCRIM_COLOR)
            alpha = 0f
            isClickable = false
            isFocusable = false
        }
        addView(scrimView, LayoutParams(LayoutParams.MATCH_PARENT, 0, Gravity.TOP))

        // Centered target container (label + circular trash target).
        targetGroup = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0f
            clipChildren = false
            clipToPadding = false
        }

        removeLabel = TextView(context).apply {
            setText(R.string.remove_suggestion_label)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            KeyboardTypeface.applyToTextView(this)
            gravity = Gravity.CENTER
            setShadowLayer(4f * density, 0f, 1f * density, 0x66000000)
        }
        val labelParams = LinearLayout.LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT
        ).apply {
            bottomMargin = (14f * density).roundToInt()
        }
        targetGroup.addView(removeLabel, labelParams)

        trashCircleBackground = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(TRASH_BG_RESTING)
        }
        trashCircleContainer = FrameLayout(context).apply {
            background = trashCircleBackground
            elevation = 6f * density
        }
        trashIconView = ImageView(context).apply {
            val drawable = ContextCompat.getDrawable(context, R.drawable.ic_bin_rounded)?.mutate()
            drawable?.setTint(Color.WHITE)
            setImageDrawable(drawable)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = resources.getString(R.string.remove_suggestion_label)
        }
        trashCircleContainer.addView(
            trashIconView,
            LayoutParams(trashIconSizePx, trashIconSizePx, Gravity.CENTER)
        )
        targetGroup.addView(
            trashCircleContainer,
            LinearLayout.LayoutParams(trashSizePx, trashSizePx)
        )

        addView(
            targetGroup,
            LayoutParams(
                LayoutParams.WRAP_CONTENT,
                LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL or Gravity.TOP
            )
        )

        // Elevated floating word pill/chip.
        floatingPillBackground = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 18f * density
            setColor(Color.WHITE)
        }
        floatingPill = TextView(context).apply {
            background = floatingPillBackground
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setSingleLine(true)
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = (240f * density).roundToInt()
            val hPad = (20f * density).roundToInt()
            val vPad = (10f * density).roundToInt()
            setPadding(hPad, vPad, hPad, vPad)
            gravity = Gravity.CENTER
            elevation = 10f * density
            KeyboardTypeface.applyToTextView(this)
            alpha = 0f
        }
        addView(
            floatingPill,
            LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START)
        )
    }

    fun setCallback(newCallback: Callback?) {
        callback = newCallback
    }

    fun setKeyboardFrameProvider(provider: (() -> View?)?) {
        keyboardFrameProvider = provider
    }

    fun isDragActive(): Boolean = isDragActive

    /**
     * Records the most recent screen-space touch coordinate from InputView.dispatchTouchEvent
     * so when onLongClick fires we immediately know the exact pointer position and ID.
     */
    fun recordTouchEvent(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                lastRawX = event.rawX
                lastRawY = event.rawY
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    event.findPointerIndex(activePointerId)
                } else {
                    0
                }
                if (idx >= 0) {
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!isDragActive) {
                    activePointerId = MotionEvent.INVALID_POINTER_ID
                }
            }
        }
    }

    fun startDrag(
        word: String,
        displayLabel: CharSequence,
        indexInSuggestedWords: Int,
        fallbackRawX: Float,
        fallbackRawY: Float,
    ) {
        if (isDragActive) {
            cancelDragImmediate()
        }
        draggedWord = word
        draggedIndex = indexInSuggestedWords
        isDragActive = true
        isHoveringTrash = false

        if (lastRawX == 0f && lastRawY == 0f) {
            lastRawX = fallbackRawX
            lastRawY = fallbackRawY
        }

        styleFloatingPillForCurrentTheme()
        removeLabel.setText(R.string.remove_suggestion_label)
        floatingPill.text = displayLabel
        floatingPill.measure(
            MeasureSpec.makeMeasureSpec(resources.displayMetrics.widthPixels, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(resources.displayMetrics.heightPixels, MeasureSpec.AT_MOST)
        )

        scrimView.animate().cancel()
        targetGroup.animate().cancel()
        floatingPill.animate().cancel()
        trashCircleContainer.animate().cancel()

        trashCircleContainer.scaleX = 1f
        trashCircleContainer.scaleY = 1f
        trashCircleBackground.setColor(TRASH_BG_RESTING)
        floatingPill.scaleX = 0.92f
        floatingPill.scaleY = 0.92f

        visibility = VISIBLE
        bringToFront()
        callback?.onDragStateChanged(true)

        updateScrimAndTargetLayout()
        updateFloatingPillPosition(lastRawX, lastRawY)

        scrimView.alpha = 0f
        scrimView.animate().alpha(1f).setDuration(140L).setInterpolator(DecelerateInterpolator()).start()

        targetGroup.alpha = 0f
        targetGroup.translationY = 12f * density
        targetGroup.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(160L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        floatingPill.alpha = 0f
        floatingPill.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(120L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        // Re-sync layout once the IME window finishes expanding to MATCH_PARENT.
        post {
            if (isDragActive) {
                updateScrimAndTargetLayout()
                updateFloatingPillPosition(lastRawX, lastRawY)
                evaluateTrashHover(lastRawX, lastRawY)
            }
        }
    }

    /**
     * Handles active drag touch events forwarded from InputView.dispatchTouchEvent.
     * Returns true if the event was consumed by drag-to-remove.
     */
    fun handleDragTouchEvent(event: MotionEvent): Boolean {
        if (!isDragActive) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                lastRawX = event.rawX
                lastRawY = event.rawY
                updateScrimAndTargetLayout()
                updateFloatingPillPosition(lastRawX, lastRawY)
                evaluateTrashHover(lastRawX, lastRawY)
                return true
            }
            MotionEvent.ACTION_UP -> {
                lastRawX = event.rawX
                lastRawY = event.rawY
                updateFloatingPillPosition(lastRawX, lastRawY)
                val shouldRemove = evaluateTrashHover(lastRawX, lastRawY)
                finishDrag(confirmedRemoval = shouldRemove)
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val pointerId = event.getPointerId(event.actionIndex)
                if (pointerId == activePointerId) {
                    val shouldRemove = isHoveringTrash
                    finishDrag(confirmedRemoval = shouldRemove)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                finishDrag(confirmedRemoval = false)
                return true
            }
            else -> return true
        }
    }

    fun cancelDragImmediate() {
        if (!isDragActive && visibility != VISIBLE) return
        val wasActive = isDragActive
        isDragActive = false
        isHoveringTrash = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        draggedWord = ""
        draggedIndex = -1

        scrimView.animate().cancel()
        targetGroup.animate().cancel()
        floatingPill.animate().cancel()
        trashCircleContainer.animate().cancel()

        scrimView.alpha = 0f
        targetGroup.alpha = 0f
        floatingPill.alpha = 0f
        visibility = GONE

        if (wasActive) {
            callback?.onDragCancelled()
            callback?.onDragStateChanged(false)
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (isDragActive) {
            updateScrimAndTargetLayout()
            updateFloatingPillPosition(lastRawX, lastRawY)
        }
    }

    private fun finishDrag(confirmedRemoval: Boolean) {
        if (!isDragActive) return
        val wordToRemove = draggedWord
        val indexToRemove = draggedIndex
        isDragActive = false
        isHoveringTrash = false
        activePointerId = MotionEvent.INVALID_POINTER_ID
        draggedWord = ""
        draggedIndex = -1

        if (confirmedRemoval && wordToRemove.isNotEmpty()) {
            callback?.onDropConfirmed(wordToRemove, indexToRemove)
        } else {
            callback?.onDragCancelled()
        }

        scrimView.animate().cancel()
        targetGroup.animate().cancel()
        floatingPill.animate().cancel()
        trashCircleContainer.animate().cancel()

        val dismissDuration = 130L
        floatingPill.animate()
            .alpha(0f)
            .scaleX(if (confirmedRemoval) 0.55f else 0.92f)
            .scaleY(if (confirmedRemoval) 0.55f else 0.92f)
            .setDuration(dismissDuration)
            .start()

        targetGroup.animate()
            .alpha(0f)
            .setDuration(dismissDuration)
            .start()

        scrimView.animate()
            .alpha(0f)
            .setDuration(dismissDuration)
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    scrimView.animate().setListener(null)
                    if (!isDragActive) {
                        visibility = GONE
                        callback?.onDragStateChanged(false)
                    }
                }
            })
            .start()
    }

    private fun styleFloatingPillForCurrentTheme() {
        val isNight = ResourceUtils.isNight(resources)
        val colors = Settings.getValues().mColors
        val pillBg = if (isNight) 0xFF33353A.toInt() else 0xFFFFFFFF.toInt()
        val pillText = if (isNight) Color.WHITE else colors.get(ColorType.KEY_TEXT)
        floatingPillBackground.setColor(pillBg)
        floatingPill.setTextColor(pillText)
        KeyboardTypeface.applyToTextView(floatingPill)
    }

    private fun updateScrimAndTargetLayout() {
        val overlayHeight = height
        if (overlayHeight <= 0) return

        val scrimHeight = computeScrimHeightAboveKeyboard(overlayHeight)
        val scrimLp = scrimView.layoutParams as LayoutParams
        if (scrimLp.height != scrimHeight) {
            scrimLp.height = scrimHeight
            scrimView.layoutParams = scrimLp
        }

        val targetHeight = targetGroup.measuredHeight.takeIf { it > 0 }
            ?: (trashSizePx + (38f * density).roundToInt())
        val minTop = (20f * density).roundToInt()
        val desiredTop = (scrimHeight - targetBottomGapAboveKeyboardPx - targetHeight)
            .coerceAtMost((scrimHeight - targetHeight) / 2 + (scrimHeight / 5))
            .coerceAtLeast(minTop)
        val clampedTop = desiredTop.coerceAtMost(max(minTop, scrimHeight - targetHeight - (12f * density).roundToInt()))
        val targetLp = targetGroup.layoutParams as LayoutParams
        if (targetLp.topMargin != clampedTop) {
            targetLp.topMargin = clampedTop
            targetGroup.layoutParams = targetLp
        }
    }

    private fun computeScrimHeightAboveKeyboard(overlayHeight: Int): Int {
        val frame = keyboardFrameProvider?.invoke()
        if (frame != null && frame.isShown && frame.height > 0) {
            getLocationOnScreen(overlayLocationOnScreen)
            frame.getLocationOnScreen(keyboardFrameLocationOnScreen)
            val frameTopInOverlay = keyboardFrameLocationOnScreen[1] - overlayLocationOnScreen[1]
            if (frameTopInOverlay > 0) {
                return frameTopInOverlay.coerceIn(0, overlayHeight)
            }
            return (overlayHeight - frame.height).coerceIn(0, overlayHeight)
        }
        return overlayHeight
    }

    private fun updateFloatingPillPosition(rawX: Float, rawY: Float) {
        val overlayW = width.toFloat().takeIf { it > 0f } ?: resources.displayMetrics.widthPixels.toFloat()
        val overlayH = height.toFloat().takeIf { it > 0f } ?: resources.displayMetrics.heightPixels.toFloat()
        getLocationOnScreen(overlayLocationOnScreen)
        val localFingerX = rawX - overlayLocationOnScreen[0]
        val localFingerY = rawY - overlayLocationOnScreen[1]

        val pillW = floatingPill.measuredWidth.toFloat().coerceAtLeast(1f)
        val pillH = floatingPill.measuredHeight.toFloat().coerceAtLeast(1f)

        val (centerX, centerY) = SuggestionDragRemoveGeometry.computeFloatingPillCenter(
            fingerLocalX = localFingerX,
            fingerLocalY = localFingerY,
            pillWidthPx = pillW,
            pillHeightPx = pillH,
            verticalOffsetAboveFingerPx = pillVerticalOffsetPx,
            overlayWidthPx = overlayW,
            overlayHeightPx = overlayH,
            horizontalMarginPx = pillHorizontalMarginPx,
            topMarginPx = pillTopMarginPx,
        )

        floatingPill.x = centerX - pillW / 2f
        floatingPill.y = centerY - pillH / 2f
    }

    private fun evaluateTrashHover(rawX: Float, rawY: Float): Boolean {
        if (trashCircleContainer.width <= 0 || trashCircleContainer.height <= 0) {
            setTrashHoverState(false)
            return false
        }
        trashCircleContainer.getLocationOnScreen(trashLocationOnScreen)
        val targetCenterX = trashLocationOnScreen[0] + trashCircleContainer.width / 2f
        val targetCenterY = trashLocationOnScreen[1] + trashCircleContainer.height / 2f
        val targetRadius = minOf(trashCircleContainer.width, trashCircleContainer.height) / 2f

        getLocationOnScreen(overlayLocationOnScreen)
        val pillCenterScreenX = overlayLocationOnScreen[0] + floatingPill.x + floatingPill.width / 2f
        val pillCenterScreenY = overlayLocationOnScreen[1] + floatingPill.y + floatingPill.height / 2f

        val inside = SuggestionDragRemoveGeometry.isInsideTrashDropZone(
            fingerX = rawX,
            fingerY = rawY,
            pillCenterX = pillCenterScreenX,
            pillCenterY = pillCenterScreenY,
            targetCenterX = targetCenterX,
            targetCenterY = targetCenterY,
            targetRadiusPx = targetRadius,
            hitSlopPx = trashHitSlopPx,
        )
        setTrashHoverState(inside)
        return inside
    }

    private fun setTrashHoverState(hovering: Boolean) {
        if (isHoveringTrash == hovering) return
        isHoveringTrash = hovering
        if (hovering) {
            AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_PRESS)
        }
        trashCircleBackground.setColor(if (hovering) TRASH_BG_ACTIVE else TRASH_BG_RESTING)
        trashCircleContainer.animate()
            .scaleX(if (hovering) 1.18f else 1f)
            .scaleY(if (hovering) 1.18f else 1f)
            .setDuration(120L)
            .setInterpolator(DecelerateInterpolator())
            .start()
        floatingPill.animate()
            .scaleX(if (hovering) 0.90f else 1f)
            .scaleY(if (hovering) 0.90f else 1f)
            .alpha(if (hovering) 0.88f else 1f)
            .setDuration(120L)
            .start()
    }

    companion object {
        private const val SCRIM_COLOR = 0x8C000000.toInt() // ~55% semi-transparent dark scrim
        private const val TRASH_BG_RESTING = 0xCC2B2D30.toInt()
        private const val TRASH_BG_ACTIVE = 0xFFE53935.toInt()
    }
}
