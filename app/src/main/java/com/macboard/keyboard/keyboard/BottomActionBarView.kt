// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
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
 * Optional utility action bar displayed below the main keyboard (Switch Keyboard on physical left,
 * Microphone / Voice Input on physical right). Always LTR so left/right positions stay fixed across
 * English and Arabic subtypes.
 */
class BottomActionBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class ActionSlot {
        SWITCH_KEYBOARD,
        VOICE_INPUT,
    }

    interface ActionListener {
        fun onBottomActionClicked(slot: ActionSlot)
    }

    companion object {
        const val BAR_HEIGHT_DP = 42f
        private const val BUTTON_WIDTH_DP = 48f
        private const val EDGE_MARGIN_DP = 16f
        private const val ICON_SIZE_DP = 23f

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
    private var actionListener: ActionListener? = null

    init {
        layoutDirection = LAYOUT_DIRECTION_LTR
        setBackgroundColor(Color.TRANSPARENT)

        val density = resources.displayMetrics.density
        val buttonWidthPx = (BUTTON_WIDTH_DP * density).toInt()
        val edgeMarginPx = (EDGE_MARGIN_DP * density).toInt()
        val iconSizePx = (ICON_SIZE_DP * density).toInt()
        val horizontalPad = ((buttonWidthPx - iconSizePx) / 2).coerceAtLeast(0)
        val verticalPad = (((BAR_HEIGHT_DP * density).toInt() - iconSizePx) / 2).coerceAtLeast(0)

        leftButton = createActionButton(
            slot = ActionSlot.SWITCH_KEYBOARD,
            contentDescriptionRes = R.string.spoken_description_language_switch,
            horizontalPad = horizontalPad,
            verticalPad = verticalPad,
        )
        addView(
            leftButton,
            LayoutParams(buttonWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START or Gravity.CENTER_VERTICAL).apply {
                marginStart = edgeMarginPx
            }
        )

        rightButton = createActionButton(
            slot = ActionSlot.VOICE_INPUT,
            contentDescriptionRes = R.string.spoken_description_mic,
            horizontalPad = horizontalPad,
            verticalPad = verticalPad,
        )
        addView(
            rightButton,
            LayoutParams(buttonWidthPx, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = edgeMarginPx
            }
        )
    }

    fun setActionListener(listener: ActionListener?) {
        actionListener = listener
    }

    fun applyTheme(colors: Colors) {
        val iconTint = colors.get(ColorType.KEY_ICON)
        val rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(iconTint, 0x33))

        val switchIcon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_LANGUAGE_SWITCH_KEY, context)
            ?: ContextCompat.getDrawable(context, R.drawable.sym_keyboard_language_switch_lxx)
        val voiceIcon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.VOICE.name, context)
            ?: ContextCompat.getDrawable(context, R.drawable.sym_keyboard_voice_rounded)

        applyButtonStyle(leftButton, switchIcon, iconTint, rippleColor)
        applyButtonStyle(rightButton, voiceIcon, iconTint, rippleColor)
    }

    private fun createActionButton(
        slot: ActionSlot,
        contentDescriptionRes: Int,
        horizontalPad: Int,
        verticalPad: Int,
    ): ImageButton = ImageButton(context).apply {
        setPadding(horizontalPad, verticalPad, horizontalPad, verticalPad)
        scaleType = ImageView.ScaleType.FIT_CENTER
        contentDescription = context.getString(contentDescriptionRes)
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
        rippleColor: ColorStateList,
    ) {
        button.background = RippleDrawable(rippleColor, null, null)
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
