// SPDX-License-Identifier: GPL-3.0-only
package com.macboard.keyboard.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.macboard.keyboard.latin.InputAttributes
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.settings.SettingsValues
import com.macboard.keyboard.latin.suggestions.SuggestionStripView
import com.macboard.keyboard.latin.utils.TOOLBAR_KEY_NONE
import com.macboard.keyboard.latin.utils.ToolbarKey
import com.macboard.keyboard.latin.utils.prefs
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class BottomActionBarTest {

    @Test
    fun defaultSettingIsOff() {
        assertFalse(Defaults.PREF_BOTTOM_ACTION_BAR)
    }

    @Test
    fun shouldShowOnlyWhenEnabledAndOnMainKeyboardOutsideSecondaryPanels() {
        assertTrue(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = false,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = true,
            )
        )
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = true,
                isMainKeyboardVisible = false,
                isInSecondaryPanel = false,
            )
        )
        assertFalse(
            BottomActionBarView.shouldShow(
                settingEnabled = true,
                isMainFrameVisible = false,
                isMainKeyboardVisible = true,
                isInSecondaryPanel = false,
            )
        )
    }

    @Test
    fun togglingBottomActionBarNeverMutatesTopLeftOrTopRightToolbarKeys() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, ToolbarKey.EMOJI.name)
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.CLIPBOARD.name)
            putBoolean(Settings.PREF_BOTTOM_ACTION_BAR, false)
        }
        val attrs = InputAttributes(EditorInfo(), false, context.packageName)
        val offValues = SettingsValues(context, prefs, context.resources, attrs)
        assertEquals(ToolbarKey.EMOJI, offValues.mLeftToolbarKey)
        assertEquals(ToolbarKey.CLIPBOARD, offValues.mPersistentToolbarKey)

        prefs.edit { putBoolean(Settings.PREF_BOTTOM_ACTION_BAR, true) }
        val onValues = SettingsValues(context, prefs, context.resources, attrs)
        assertEquals(ToolbarKey.EMOJI, onValues.mLeftToolbarKey)
        assertEquals(ToolbarKey.CLIPBOARD, onValues.mPersistentToolbarKey)
    }

    @Test
    fun settingTopLeftOrTopRightToNoneHidesButtonAndAdjacentTaperedDivider() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        val attrs = InputAttributes(EditorInfo(), false, context.packageName)

        // Both set -> both buttons and both dividers visible
        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, ToolbarKey.EMOJI.name)
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.CLIPBOARD.name)
        }
        Settings.getInstance().loadSettings(context, context.resources.configuration.locale, attrs)
        val stripBoth = SuggestionStripView(context, null)
        assertEquals(View.VISIBLE, stripBoth.findViewById<View>(R.id.access_point_trigger_btn).visibility)
        assertEquals(View.VISIBLE, stripBoth.findViewById<View>(R.id.suggestion_strip_left_divider).visibility)
        assertEquals(View.VISIBLE, stripBoth.findViewById<View>(R.id.persistent_toolbar_key).visibility)
        assertEquals(View.VISIBLE, stripBoth.findViewById<View>(R.id.suggestion_strip_right_divider).visibility)

        // Top-Left = None -> left button and left divider hidden; right stays visible
        prefs.edit { putString(Settings.PREF_LEFT_TOOLBAR_KEY, TOOLBAR_KEY_NONE) }
        Settings.getInstance().loadSettings(context, context.resources.configuration.locale, attrs)
        val stripLeftNone = SuggestionStripView(context, null)
        assertEquals(View.GONE, stripLeftNone.findViewById<View>(R.id.access_point_trigger_btn).visibility)
        assertEquals(View.GONE, stripLeftNone.findViewById<View>(R.id.suggestion_strip_left_divider).visibility)
        assertEquals(View.VISIBLE, stripLeftNone.findViewById<View>(R.id.persistent_toolbar_key).visibility)
        assertEquals(View.VISIBLE, stripLeftNone.findViewById<View>(R.id.suggestion_strip_right_divider).visibility)

        // Top-Right = None -> right button and right divider hidden; left stays visible
        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, ToolbarKey.TOOLBAR_EXPAND.name)
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, TOOLBAR_KEY_NONE)
        }
        Settings.getInstance().loadSettings(context, context.resources.configuration.locale, attrs)
        val stripRightNone = SuggestionStripView(context, null)
        assertEquals(View.VISIBLE, stripRightNone.findViewById<View>(R.id.access_point_trigger_btn).visibility)
        assertEquals(View.VISIBLE, stripRightNone.findViewById<View>(R.id.suggestion_strip_left_divider).visibility)
        assertEquals(View.GONE, stripRightNone.findViewById<View>(R.id.persistent_toolbar_key).visibility)
        assertEquals(View.GONE, stripRightNone.findViewById<View>(R.id.suggestion_strip_right_divider).visibility)
    }

    @Test
    fun expandingInlineToolbarKeepsOuterButtonsFixedAndFlipsExpandArrowInAnyCorner() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.prefs()
        val attrs = InputAttributes(EditorInfo(), false, context.packageName)

        prefs.edit {
            putString(Settings.PREF_LEFT_TOOLBAR_KEY, ToolbarKey.TOOLBAR_EXPAND.name)
            putString(Settings.PREF_PERSISTENT_TOOLBAR_KEY, ToolbarKey.CLIPBOARD.name)
        }
        Settings.getInstance().loadSettings(context, context.resources.configuration.locale, attrs)
        val strip = SuggestionStripView(context, null)
        val leftBtn = strip.findViewById<View>(R.id.access_point_trigger_btn)
        val rightBtn = strip.findViewById<View>(R.id.persistent_toolbar_key)
        val leftDiv = strip.findViewById<View>(R.id.suggestion_strip_left_divider)
        val rightDiv = strip.findViewById<View>(R.id.suggestion_strip_right_divider)
        val toolbarContainer = strip.findViewById<View>(R.id.toolbar_container)
        val toolbar = strip.findViewById<android.view.ViewGroup>(R.id.toolbar)

        // Initially collapsed: center toolbar hidden, arrow at 0°, outer buttons & dividers fixed
        assertFalse(strip.isToolbarExpanded())
        assertEquals(View.GONE, toolbarContainer.visibility)
        assertTrue(toolbar.childCount > 0, "Inline toolbar should be populated with enabled toolbar keys")
        assertEquals(0f, leftBtn.rotation, 0.01f)
        assertEquals(View.VISIBLE, leftBtn.visibility)
        assertEquals(View.VISIBLE, rightBtn.visibility)
        assertEquals(View.VISIBLE, leftDiv.visibility)
        assertEquals(View.VISIBLE, rightDiv.visibility)

        // Expand inline toolbar: center toolbar visible, outer buttons & dividers STILL visible, arrow at 180°
        strip.setToolbarVisibility(true, animateArrow = false)
        assertTrue(strip.isToolbarExpanded())
        assertEquals(View.VISIBLE, toolbarContainer.visibility)
        assertEquals(180f, leftBtn.rotation, 0.01f)
        assertEquals(0f, rightBtn.rotation, 0.01f)
        assertEquals(View.VISIBLE, leftBtn.visibility)
        assertEquals(View.VISIBLE, rightBtn.visibility)
        assertEquals(View.VISIBLE, leftDiv.visibility)
        assertEquals(View.VISIBLE, rightDiv.visibility)

        // Collapse again: arrow returns to 0°
        strip.setToolbarVisibility(false, animateArrow = false)
        assertFalse(strip.isToolbarExpanded())
        assertEquals(View.GONE, toolbarContainer.visibility)
        assertEquals(0f, leftBtn.rotation, 0.01f)

        // BottomActionBarView also flips whichever corner holds TOOLBAR_EXPAND (0° <-> 180°)
        val bar = BottomActionBarView(context)
        val bottomLeft = bar.getChildAt(0)
        val bottomRight = bar.getChildAt(2)
        bar.applySlots(leftKey = ToolbarKey.EMOJI, rightKey = ToolbarKey.TOOLBAR_EXPAND, showsVoiceInputKey = true)
        assertEquals(0f, bottomLeft.rotation, 0.01f)
        assertEquals(0f, bottomRight.rotation, 0.01f)
        bar.setToolbarExpanded(true, animate = false)
        assertEquals(0f, bottomLeft.rotation, 0.01f)
        assertEquals(180f, bottomRight.rotation, 0.01f)
        bar.setToolbarExpanded(false, animate = false)
        assertEquals(0f, bottomRight.rotation, 0.01f)

        assertEquals(0f, SuggestionStripView.computeExpandArrowRotation(false))
        assertEquals(180f, SuggestionStripView.computeExpandArrowRotation(true))
    }

    @Test
    fun bottomActionBarSupportsAnyCornerKeyNoneAndUniversalVoiceTouch() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val bar = BottomActionBarView(context)
        val leftBtn = bar.getChildAt(0)
        val rightBtn = bar.getChildAt(2)

        var voiceDownCount = 0
        var voiceUpCount = 0
        bar.setVoiceTouchListener(object : BottomActionBarView.VoiceTouchListener {
            override fun onVoiceButtonDown(): Boolean {
                voiceDownCount++
                return true
            }
            override fun onVoiceButtonUp() {
                voiceUpCount++
            }
            override fun onVoiceButtonCancel() {}
        })

        // Place VOICE on bottom-left and NONE on bottom-right
        bar.applySlots(leftKey = ToolbarKey.VOICE, rightKey = null, showsVoiceInputKey = true)
        assertEquals(View.VISIBLE, leftBtn.visibility)
        assertEquals(View.GONE, rightBtn.visibility)

        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
        val up = MotionEvent.obtain(0, 100, MotionEvent.ACTION_UP, 10f, 10f, 0)
        assertTrue(leftBtn.dispatchTouchEvent(down))
        assertTrue(leftBtn.dispatchTouchEvent(up))
        down.recycle()
        up.recycle()
        assertEquals(1, voiceDownCount)
        assertEquals(1, voiceUpCount)
    }
}
