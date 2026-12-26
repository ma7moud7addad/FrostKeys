// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.macboard.keyboard.event.HapticEvent
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.latin.AudioAndHapticFeedbackManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.common.Colors
import com.macboard.keyboard.latin.utils.ToolbarKey
import com.macboard.keyboard.latin.utils.getCodeForToolbarKeyLongClick
import com.macboard.keyboard.latin.utils.getStringResourceOrName

/**
 * Optional utility action bar displayed below the main keyboard with independently configurable
 * physical-left and physical-right [ToolbarKey] slots (or empty when set to None). Always LTR so
 * left/right positions stay fixed across English and Arabic subtypes.
 */
class BottomActionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    interface ActionListener {
        fun onBottomKeyClicked(key: ToolbarKey)
        fun onBottomKeyLongClicked(key: ToolbarKey)
    }

    interface VoiceTouchListener {
        /** Returns true if handled by dual-mode AI Voice (suppressing normal onClick). */
        fun onVoiceButtonDown(): Boolean
        fun onVoiceButtonUp()
        fun onVoiceButtonCancel()
    }

    companion object {
        const val BAR_HEIGHT_DP = 44f
        const val MIN_BAR_HEIGHT_DP = 24
        const val MAX_BAR_HEIGHT_DP = 64
        const val STATUS_AUTO_HIDE_MS = 3500L
        private const val BUTTON_WIDTH_DP = 48f
        private const val EDGE_MARGIN_DP = 16f
        private const val STATUS_SIDE_MARGIN_DP = 72f
        private const val ICON_SIZE_DP = 21f
        private const val ACTIVE_VOICE_TINT = 0xFFE53935.toInt()
        private const val STATUS_ERROR_LIGHT_BG = 0xFFC62828.toInt()
        private const val STATUS_ERROR_DARK_BG = 0xFFEF9A9A.toInt()

        @JvmStatic
        fun clampHeightDp(heightDp: Int): Int =
            heightDp.coerceIn(MIN_BAR_HEIGHT_DP, MAX_BAR_HEIGHT_DP)

        @JvmStatic
        fun computeIconSizeDp(barHeightDp: Int): Float {
            val clamped = clampHeightDp(barHeightDp)
            return minOf(ICON_SIZE_DP, (clamped - 6).coerceAtLeast(14).toFloat())
        }

        @JvmStatic
        fun shouldShow(
            settingEnabled: Boolean,
            isMainFrameVisible: Boolean,
            isMainKeyboardVisible: Boolean,
            isInSecondaryPanel: Boolean,
        ): Boolean = settingEnabled && isMainFrameVisible && isMainKeyboardVisible && !isInSecondaryPanel
    }

    private val leftButton: ImageButton
    private val rightButton: ImageButton
    private val statusTextView: android.widget.TextView
    private var actionListener: ActionListener? = null
    private var voiceTouchListener: VoiceTouchListener? = null
    private var leftKey: ToolbarKey? = ToolbarKey.TOOLBAR_EXPAND
    private var rightKey: ToolbarKey? = ToolbarKey.VOICE
    private var showsVoiceInputKey: Boolean = true
    private var isVoiceActive: Boolean = false
    private var isToolbarExpanded: Boolean = false
    private var lastColors: Colors? = null
    private var currentHeightDp: Int = BAR_HEIGHT_DP.toInt()
    private val hideStatusRunnable = Runnable {
        statusTextView.animate().cancel()
        statusTextView.animate()
            .alpha(0f)
            .setDuration(220L)
            .withEndAction {
                statusTextView.visibility = GONE
            }
            .start()
    }

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(Color.TRANSPARENT)

        val density = resources.displayMetrics.density
        val buttonWidthPx = (BUTTON_WIDTH_DP * density).toInt()
        val edgeMarginPx = (EDGE_MARGIN_DP * density).toInt()
        val statusSideMarginPx = (STATUS_SIDE_MARGIN_DP * density).toInt()
        val iconSizePx = (computeIconSizeDp(currentHeightDp) * density).toInt()
        val horizontalPad = ((buttonWidthPx - iconSizePx) / 2).coerceAtLeast(0)
        val verticalPad = (((currentHeightDp * density).toInt() - iconSizePx) / 2).coerceAtLeast(0)

        leftButton = createActionButton(
            horizontalPad = horizontalPad,
            verticalPad = verticalPad,
        )
        addView(
            leftButton,
            LayoutParams(buttonWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = edgeMarginPx
            }
        )

        statusTextView = android.widget.TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            textSize = 13f
            alpha = 0f
            visibility = GONE
            isClickable = false
            isFocusable = false
        }
        addView(
            statusTextView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
                marginStart = statusSideMarginPx
                marginEnd = statusSideMarginPx
            }
        )

        rightButton = createActionButton(
            horizontalPad = horizontalPad,
            verticalPad = verticalPad,
        )
        addView(
            rightButton,
            LayoutParams(buttonWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = edgeMarginPx
            }
        )

        bindSlotButton(leftButton, leftKey)
        bindSlotButton(rightButton, rightKey)
    }

    fun applySlots(
        leftKey: ToolbarKey?,
        rightKey: ToolbarKey?,
        showsVoiceInputKey: Boolean = true,
    ) {
        this.leftKey = leftKey
        this.rightKey = rightKey
        this.showsVoiceInputKey = showsVoiceInputKey
        bindSlotButton(leftButton, leftKey)
        bindSlotButton(rightButton, rightKey)
        lastColors?.let { applyTheme(it) }
    }

    fun setToolbarExpanded(expanded: Boolean, animate: Boolean = true) {
        isToolbarExpanded = expanded
        updateExpandArrowRotation(leftButton, leftKey, expanded, animate)
        updateExpandArrowRotation(rightButton, rightKey, expanded, animate)
    }

    private fun updateExpandArrowRotation(
        button: ImageButton,
        key: ToolbarKey?,
        expanded: Boolean,
        animate: Boolean,
    ) {
        button.animate().cancel()
        if (key != ToolbarKey.TOOLBAR_EXPAND) {
            button.rotation = 0f
            return
        }
        val targetRotation = if (expanded) 180f else 0f
        if (animate) {
            button.animate()
                .rotation(targetRotation)
                .setDuration(200L)
                .setInterpolator(androidx.interpolator.view.animation.FastOutSlowInInterpolator())
                .start()
        } else {
            button.rotation = targetRotation
        }
    }

    fun applyHeightDp(heightDp: Int) {
        val clamped = clampHeightDp(heightDp)
        val density = resources.displayMetrics.density
        val heightPx = (clamped * density).toInt()
        val lp = layoutParams
        if (lp != null && lp.height != heightPx) {
            lp.height = heightPx
            layoutParams = lp
        }
        if (currentHeightDp != clamped) {
            currentHeightDp = clamped
            val buttonWidthPx = (BUTTON_WIDTH_DP * density).toInt()
            val iconSizePx = (computeIconSizeDp(clamped) * density).toInt()
            val horizontalPad = ((buttonWidthPx - iconSizePx) / 2).coerceAtLeast(0)
            val verticalPad = ((heightPx - iconSizePx) / 2).coerceAtLeast(0)
            leftButton.setPadding(horizontalPad, verticalPad, horizontalPad, verticalPad)
            rightButton.setPadding(horizontalPad, verticalPad, horizontalPad, verticalPad)
            statusTextView.textSize = if (clamped < 30) 11.5f else 13f
            requestLayout()
        }
    }

    fun setActionListener(listener: ActionListener?) {
        actionListener = listener
    }

    fun setVoiceTouchListener(listener: VoiceTouchListener?) {
        voiceTouchListener = listener
    }

    fun setVoiceActive(active: Boolean) {
        if (active) {
            clearStatusMessage()
        }
        if (isVoiceActive == active) return
        isVoiceActive = active
        lastColors?.let { applyTheme(it) }
    }

    fun showStatusMessage(message: CharSequence, durationMs: Long = STATUS_AUTO_HIDE_MS) {
        removeCallbacks(hideStatusRunnable)
        statusTextView.animate().cancel()
        statusTextView.text = message
        statusTextView.alpha = 0f
        statusTextView.visibility = VISIBLE
        statusTextView.animate()
            .alpha(1f)
            .setDuration(160L)
            .start()
        postDelayed(hideStatusRunnable, durationMs)
    }

    fun clearStatusMessage() {
        removeCallbacks(hideStatusRunnable)
        statusTextView.animate().cancel()
        statusTextView.alpha = 0f
        statusTextView.visibility = GONE
    }

    override fun onDetachedFromWindow() {
        clearStatusMessage()
        super.onDetachedFromWindow()
    }

    fun applyTheme(colors: Colors) {
        lastColors = colors
        val iconTint = colors.get(ColorType.KEY_ICON)

        val bgLuminance = androidx.core.graphics.ColorUtils.calculateLuminance(colors.get(ColorType.MAIN_BACKGROUND))
        val statusColor = if (bgLuminance < 0.5) STATUS_ERROR_DARK_BG else STATUS_ERROR_LIGHT_BG
        statusTextView.setTextColor(statusColor)

        applyButtonStyle(leftButton, leftKey, iconTint)
        applyButtonStyle(rightButton, rightKey, iconTint)
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun bindSlotButton(button: ImageButton, key: ToolbarKey?) {
        button.tag = key
        val visible = key != null && (key != ToolbarKey.VOICE || showsVoiceInputKey)
        button.visibility = if (visible) VISIBLE else GONE
        if (key == null) {
            button.contentDescription = null
            button.setOnTouchListener(null)
            button.isLongClickable = false
            button.rotation = 0f
            return
        }
        button.contentDescription = key.name.lowercase().getStringResourceOrName("", context)
        updateExpandArrowRotation(button, key, isToolbarExpanded, animate = false)
        if (key == ToolbarKey.VOICE) {
            installVoiceTouchHandling(button)
            button.isLongClickable = false
        } else {
            button.setOnTouchListener(null)
            button.isLongClickable = true
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun installVoiceTouchHandling(button: ImageButton) {
        var handledByDualMode = false
        button.setOnTouchListener { view, event ->
            val listener = voiceTouchListener ?: return@setOnTouchListener false
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    handledByDualMode = listener.onVoiceButtonDown()
                    if (handledByDualMode) {
                        AudioAndHapticFeedbackManager.getInstance()
                            .performHapticFeedback(view, HapticEvent.KEY_PRESS)
                    }
                    handledByDualMode
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!handledByDualMode) return@setOnTouchListener false
                    handledByDualMode = false
                    listener.onVoiceButtonUp()
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> {
                    if (!handledByDualMode) return@setOnTouchListener false
                    handledByDualMode = false
                    listener.onVoiceButtonCancel()
                    true
                }
                else -> handledByDualMode
            }
        }
    }

    private fun createActionButton(
        horizontalPad: Int,
        verticalPad: Int,
    ): ImageButton = ImageButton(context).apply {
        background = null
        foreground = null
        setPadding(horizontalPad, verticalPad, horizontalPad, verticalPad)
        scaleType = ImageView.ScaleType.FIT_CENTER
        setOnClickListener { view ->
            val key = view.tag as? ToolbarKey ?: return@setOnClickListener
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                KeyCode.NOT_SPECIFIED,
                view,
                HapticEvent.KEY_PRESS
            )
            actionListener?.onBottomKeyClicked(key)
        }
        setOnLongClickListener { view ->
            val key = view.tag as? ToolbarKey ?: return@setOnLongClickListener false
            if (key == ToolbarKey.VOICE) return@setOnLongClickListener false
            val longCode = getCodeForToolbarKeyLongClick(key)
            if (longCode == KeyCode.UNSPECIFIED) return@setOnLongClickListener false
            AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(view, HapticEvent.KEY_LONG_PRESS)
            actionListener?.onBottomKeyLongClicked(key)
            true
        }
    }

    private fun resolveIcon(key: ToolbarKey): Drawable? =
        KeyboardIconsSet.instance.getNewDrawable(key.name, context)
            ?: when (key) {
                ToolbarKey.TOOLBAR_EXPAND -> ContextCompat.getDrawable(context, R.drawable.ic_toolbar_expand_arrow)
                ToolbarKey.VOICE -> ContextCompat.getDrawable(context, R.drawable.sym_keyboard_voice_rounded)
                else -> null
            }

    private fun applyButtonStyle(
        button: ImageButton,
        key: ToolbarKey?,
        defaultTint: Int,
    ) {
        button.background = null
        button.foreground = null
        if (key == null) {
            button.setImageDrawable(null)
            return
        }
        val icon = resolveIcon(key)
        if (icon == null) {
            button.setImageDrawable(null)
            return
        }
        val iconTint = if (key == ToolbarKey.VOICE && isVoiceActive) ACTIVE_VOICE_TINT else defaultTint
        val wrapped = DrawableCompat.wrap(icon.mutate())
        DrawableCompat.setTint(wrapped, iconTint)
        DrawableCompat.setTintMode(wrapped, PorterDuff.Mode.SRC_IN)
        button.imageTintList = ColorStateList.valueOf(iconTint)
        button.imageTintMode = PorterDuff.Mode.SRC_IN
        button.setImageDrawable(wrapped)
    }
}
