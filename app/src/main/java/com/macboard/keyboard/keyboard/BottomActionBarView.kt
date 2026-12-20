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

/**
 * Optional utility action bar displayed below the main keyboard (Access Point Menu on physical left,
 * Microphone / Voice Input on physical right). Always LTR so left/right positions stay fixed across
 * English and Arabic subtypes.
 */
class BottomActionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class ActionSlot {
        ACCESS_POINT_MENU,
        VOICE_INPUT,
    }

    enum class TopLeftStripRole {
        BACK_FROM_ACCESS_POINT,
        EMOJI,
        ACCESS_POINT_MENU,
    }

    interface ActionListener {
        fun onBottomActionClicked(slot: ActionSlot)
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

        @JvmStatic
        fun resolveTopLeftStripRole(
            bottomActionBarEnabled: Boolean,
            isAccessPointMenuOpen: Boolean,
        ): TopLeftStripRole = when {
            isAccessPointMenuOpen -> TopLeftStripRole.BACK_FROM_ACCESS_POINT
            bottomActionBarEnabled -> TopLeftStripRole.EMOJI
            else -> TopLeftStripRole.ACCESS_POINT_MENU
        }
    }

    private val leftButton: ImageButton
    private val rightButton: ImageButton
    private val statusTextView: android.widget.TextView
    private var actionListener: ActionListener? = null
    private var voiceTouchListener: VoiceTouchListener? = null
    private var isVoiceActive: Boolean = false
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
            slot = ActionSlot.ACCESS_POINT_MENU,
            contentDescriptionText = "Access Point Menu",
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
            slot = ActionSlot.VOICE_INPUT,
            contentDescriptionText = context.getString(R.string.spoken_description_mic),
            horizontalPad = horizontalPad,
            verticalPad = verticalPad,
        )
        installVoiceTouchHandling(rightButton)
        addView(
            rightButton,
            LayoutParams(buttonWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = edgeMarginPx
            }
        )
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
        val voiceTint = if (isVoiceActive) ACTIVE_VOICE_TINT else iconTint

        val bgLuminance = androidx.core.graphics.ColorUtils.calculateLuminance(colors.get(ColorType.MAIN_BACKGROUND))
        val statusColor = if (bgLuminance < 0.5) STATUS_ERROR_DARK_BG else STATUS_ERROR_LIGHT_BG
        statusTextView.setTextColor(statusColor)

        val accessPointIcon = ContextCompat.getDrawable(context, R.drawable.ic_access_point_grid)
        val voiceIcon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.VOICE.name, context)
            ?: ContextCompat.getDrawable(context, R.drawable.sym_keyboard_voice_rounded)

        applyButtonStyle(leftButton, accessPointIcon, iconTint)
        applyButtonStyle(rightButton, voiceIcon, voiceTint)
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
        slot: ActionSlot,
        contentDescriptionText: CharSequence,
        horizontalPad: Int,
        verticalPad: Int,
    ): ImageButton = ImageButton(context).apply {
        background = null
        foreground = null
        setPadding(horizontalPad, verticalPad, horizontalPad, verticalPad)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = contentDescriptionText
        setOnClickListener { view ->
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                KeyCode.NOT_SPECIFIED,
                view,
                HapticEvent.KEY_PRESS
            )
            actionListener?.onBottomActionClicked(slot)
        }
    }

    private fun applyButtonStyle(
        button: ImageButton,
        icon: Drawable?,
        iconTint: Int,
    ) {
        button.background = null
        button.foreground = null
        if (icon == null) {
            button.setImageDrawable(null)
            return
        }
        val wrapped = DrawableCompat.wrap(icon.mutate())
        DrawableCompat.setTint(wrapped, iconTint)
        DrawableCompat.setTintMode(wrapped, PorterDuff.Mode.SRC_IN)
        button.imageTintList = ColorStateList.valueOf(iconTint)
        button.imageTintMode = PorterDuff.Mode.SRC_IN
        button.setImageDrawable(wrapped)
    }
}
