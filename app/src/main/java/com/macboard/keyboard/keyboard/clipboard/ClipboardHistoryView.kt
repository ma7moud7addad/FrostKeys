// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.macboard.keyboard.event.HapticEvent
import com.macboard.keyboard.keyboard.ExpandablePanel
import com.macboard.keyboard.keyboard.KeyboardActionListener
import com.macboard.keyboard.keyboard.KeyboardId
import com.macboard.keyboard.keyboard.KeyboardLayoutSet
import com.macboard.keyboard.keyboard.KeyboardTheme
import com.macboard.keyboard.keyboard.KeyboardTypeface
import com.macboard.keyboard.keyboard.MainKeyboardView
import com.macboard.keyboard.keyboard.PointerTracker
import com.macboard.keyboard.keyboard.emoji.EmojiBottomBarScrollTracker
import com.macboard.keyboard.keyboard.internal.KeyDrawParams
import com.macboard.keyboard.keyboard.internal.KeyVisualAttributes
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.latin.AudioAndHapticFeedbackManager
import com.macboard.keyboard.latin.ClipboardHistoryEntry
import com.macboard.keyboard.latin.ClipboardHistoryManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.Colors
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.common.Constants
import com.macboard.keyboard.latin.database.ClipboardDao
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.ResourceUtils
import com.macboard.keyboard.latin.utils.ToolbarKey
import com.macboard.keyboard.latin.utils.dpToPx
import com.macboard.keyboard.latin.utils.isDarkColor
import com.macboard.keyboard.latin.utils.prefs

@SuppressLint("CustomViewStyleable")
class ClipboardHistoryView @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet?,
        defStyle: Int = R.attr.clipboardHistoryViewStyle
) : LinearLayout(context, attrs, defStyle), View.OnClickListener,
    ClipboardDao.Listener, OnKeyEventListener,
    ClipboardHistoryRecyclerView.OnClipDismissListener,
    SharedPreferences.OnSharedPreferenceChangeListener,
    ExpandablePanel {

    private val clipboardLayoutParams = ClipboardLayoutParams(context)
    private val pinIconId: Int
    private val keyBackgroundId: Int

    private lateinit var clipboardRecyclerView: ClipboardHistoryRecyclerView
    private lateinit var placeholderView: TextView
    private lateinit var backButton: ImageButton
    private lateinit var clearButton: ImageButton
    private var filterButton: ImageButton? = null
    private var filterOverlay: View? = null
    private var filterMenu: LinearLayout? = null
    private var activeFilter: ClipboardFilter = ClipboardFilter.ALL
    private var defaultEmptyTextSizePx: Float = 0f
    private lateinit var titleView: TextView
    private lateinit var clipboardAdapter: ClipboardAdapter
    private var toolbarView: View? = null
    private var bottomRowKeyboard: MainKeyboardView? = null
    private var bottomBarScrollTracker: EmojiBottomBarScrollTracker? = null
    private var bottomBarHiding: Boolean = false
    private var undoBar: View? = null
    private var undoText: TextView? = null
    private var undoButton: TextView? = null
    private var expandedExtraHeightPx: Int = 0
    private var lastDismissedEntry: ClipboardHistoryEntry? = null
    private var lastDismissedPosition: Int = -1
    private var pendingBulkClearUndo: ClipboardHistoryManager.ClearHistoryUndoState? = null
    private val hideUndoBarRunnable = Runnable {
        finalizePendingBulkClearUndo()
        lastDismissedEntry = null
        lastDismissedPosition = -1
        hideUndoBar()
    }

    lateinit var keyboardActionListener: KeyboardActionListener
    private lateinit var clipboardHistoryManager: ClipboardHistoryManager

    init {
        val clipboardViewAttr = context.obtainStyledAttributes(attrs,
                R.styleable.ClipboardHistoryView, defStyle, R.style.ClipboardHistoryView)
        pinIconId = clipboardViewAttr.getResourceId(R.styleable.ClipboardHistoryView_iconPinnedClip, 0)
        clipboardViewAttr.recycle()
        @SuppressLint("UseKtx") // suggestion does not work
        val keyboardViewAttr = context.obtainStyledAttributes(attrs, R.styleable.KeyboardView, defStyle, R.style.KeyboardView)
        keyBackgroundId = keyboardViewAttr.getResourceId(R.styleable.KeyboardView_keyBackground, 0)
        keyboardViewAttr.recycle()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val settings = Settings.getValues()
        val abcHeight = ResourceUtils.getKeyboardHeight(resources, settings)
        val persistentEmojiEnabled = context.prefs().getBoolean(Settings.PREF_PERSISTENT_EMOJI_ROW, com.macboard.keyboard.latin.settings.Defaults.PREF_PERSISTENT_EMOJI_ROW)
        val emojiRowHeight = if (persistentEmojiEnabled) (41 * resources.displayMetrics.density).toInt() else 0
        val toolbarHeight = resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_height)
        val collapsedHeight = abcHeight + emojiRowHeight + toolbarHeight + paddingTop + paddingBottom - (6 * resources.displayMetrics.density).toInt() + 1
        val requestedHeight = collapsedHeight + expandedExtraHeightPx
        val availableHeight = when (MeasureSpec.getMode(heightMeasureSpec)) {
            MeasureSpec.AT_MOST, MeasureSpec.EXACTLY -> MeasureSpec.getSize(heightMeasureSpec)
            else -> Int.MAX_VALUE
        }
        val finalHeight = minOf(requestedHeight, availableHeight)
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(finalHeight, MeasureSpec.EXACTLY))
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), finalHeight)
    }

    override fun setExpandedExtraHeight(extraHeightPx: Int) {
        val clamped = extraHeightPx.coerceAtLeast(0)
        if (expandedExtraHeightPx == clamped) return
        dismissFilterDropdown(animate = false)
        expandedExtraHeightPx = clamped
        requestLayout()
    }

    override fun getExpandedExtraHeight(): Int = expandedExtraHeightPx

    override fun getExpandableHeaderView(): View? = toolbarView ?: findViewById(R.id.clipboard_toolbar)

    override fun getExpandableScrollableView(): View? =
        if (this::clipboardRecyclerView.isInitialized && clipboardRecyclerView.visibility == View.VISIBLE) {
            clipboardRecyclerView
        } else {
            null
        }

    override fun getExpandableExcludedView(): View? =
        bottomRowKeyboard?.takeIf { !bottomBarHiding && it.visibility == View.VISIBLE }
            ?: undoBar?.takeIf { it.visibility == View.VISIBLE }

    override fun canExpandSheet(): Boolean = visibility == View.VISIBLE

    override fun isBlockingSheetGesture(): Boolean = filterOverlay?.visibility == View.VISIBLE

    @SuppressLint("ClickableViewAccessibility")
    private fun initialize() { // needs to be delayed for access to ClipboardStrip, which is not a child of this view
        if (this::clipboardAdapter.isInitialized) return
        val colors = Settings.getValues().mColors
        clipboardAdapter = ClipboardAdapter(clipboardLayoutParams, this).apply {
            itemBackgroundId = keyBackgroundId
            pinnedIconResId = pinIconId
        }
        placeholderView = findViewById(R.id.clipboard_empty_view)
        val thresholdPx = EmojiBottomBarScrollTracker.DEFAULT_SCROLL_THRESHOLD_DP * resources.displayMetrics.density
        bottomBarScrollTracker = EmojiBottomBarScrollTracker(thresholdPx)
        clipboardRecyclerView = findViewById<ClipboardHistoryRecyclerView>(R.id.clipboard_list).apply {
            val colCount = resources.getInteger(R.integer.config_clipboard_keyboard_col_count)
            layoutManager = StaggeredGridLayoutManager(colCount, StaggeredGridLayoutManager.VERTICAL)
            @Suppress("deprecation") // "no cache" should be fine according to warning in https://developer.android.com/reference/android/view/ViewGroup#setPersistentDrawingCache(int)
            persistentDrawingCache = PERSISTENT_NO_CACHE
            clipToPadding = false
            clipboardLayoutParams.setListProperties(this)
            placeholderView = this@ClipboardHistoryView.placeholderView
            clipDismissListener = this@ClipboardHistoryView
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                    val tracker = bottomBarScrollTracker ?: return
                    applyBottomBarScrollAction(
                        tracker.onScrollStateChanged(
                            isDragging = newState == RecyclerView.SCROLL_STATE_DRAGGING,
                            isSettling = newState == RecyclerView.SCROLL_STATE_SETTLING,
                            isIdle = newState == RecyclerView.SCROLL_STATE_IDLE,
                            canScrollUp = recyclerView.canScrollVertically(-1),
                        )
                    )
                }

                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    val tracker = bottomBarScrollTracker ?: return
                    applyBottomBarScrollAction(
                        tracker.onScrolled(dy, recyclerView.canScrollVertically(-1))
                    )
                }
            })
        }
        bottomRowKeyboard = findViewById<MainKeyboardView>(R.id.bottom_row_keyboard)?.apply {
            applyBottomRowBackground()
            addOnLayoutChangeListener { _, _, top, _, bottom, _, _, _, _ ->
                val height = bottom - top
                if (height > 0) {
                    updateListBottomPadding(height)
                    updateUndoBarOffset(animate = false)
                }
            }
        }
        updateListBottomPadding(clipboardLayoutParams.bottomRowKeyboardHeight)
        toolbarView = findViewById(R.id.clipboard_toolbar)
        backButton = findViewById(R.id.clipboard_back_button)
        clearButton = findViewById(R.id.clipboard_clear_button)
        filterButton = findViewById(R.id.clipboard_filter_button)
        filterOverlay = findViewById<View>(R.id.clipboard_filter_overlay)?.apply {
            setOnClickListener { dismissFilterDropdown(animate = true) }
        }
        filterMenu = findViewById(R.id.clipboard_filter_menu)
        titleView = findViewById(R.id.clipboard_title)
        undoBar = findViewById(R.id.clipboard_undo_bar)
        undoText = findViewById(R.id.clipboard_undo_text)
        undoButton = findViewById(R.id.clipboard_undo_button)
    }

    private fun setupUndoBar(colors: Colors) {
        val bar = undoBar ?: return
        val text = undoText
        val button = undoButton

        val isDark = ResourceUtils.isNight(context.resources)
        val pillRadius = 24.dpToPx(resources).toFloat()

        // Clip strictly to pill shape outline
        bar.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.height / 2f)
            }
        }
        bar.clipToOutline = true

        // Consume touches inside the pill bounds so clicks never fall through to clipboard items beneath
        bar.setOnClickListener { /* Consume click */ }

        // Solid pill-shaped toast background without outline stroke
        val toastBgColor = if (isDark) {
            val funcBg = colors.get(ColorType.FUNCTIONAL_KEY_BACKGROUND)
            if (isDarkColor(funcBg)) ColorUtils.blendARGB(funcBg, Color.WHITE, 0.12f) else 0xFF2C2D30.toInt()
        } else {
            val funcBg = colors.get(ColorType.FUNCTIONAL_KEY_BACKGROUND)
            if (!isDarkColor(funcBg)) ColorUtils.blendARGB(funcBg, Color.BLACK, 0.08f) else 0xFFE9EAEC.toInt()
        }
        val bgDrawable = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = pillRadius
            setColor(toastBgColor)
        }
        bar.background = bgDrawable

        // Text styling: pure white in dark mode, pure black in light mode
        text?.setTextColor(if (isDark) Color.WHITE else Color.BLACK)

        // Solid accent pill button matching keyboard special keys
        val accentColor = colors.get(ColorType.SPECIAL_KEY_BACKGROUND)
        val buttonPill = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 1000f
            setColor(accentColor)
        }
        val rippleColor = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(if (isDark) Color.WHITE else Color.BLACK, 0x40)
        )
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 1000f
            setColor(Color.BLACK)
        }
        button?.background = RippleDrawable(rippleColor, buttonPill, mask)

        // Pure white text in dark mode, pure black in light mode
        button?.setTextColor(if (isDark) Color.WHITE else Color.BLACK)

        if (text != null) KeyboardTypeface.applyToTextView(text)
        if (button != null) KeyboardTypeface.applyToTextView(button)
    }

    private fun setupHeader(colors: Colors) {
        val stripColor = colors.get(ColorType.STRIP_BACKGROUND)
        findViewById<LinearLayout>(R.id.clipboard_toolbar).setBackgroundColor(stripColor)

        setupHeaderButton(backButton, colors)
        // Keep the back button in its existing toolbar position, but point it toward the RTL back direction.
        setupHeaderButton(clearButton, colors)

        val clearIcon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.CLEAR_CLIPBOARD.name, context)
        clearButton.setImageDrawable(clearIcon)

        KeyboardTypeface.applyToTextView(
            titleView,
            titleView.text,
            android.graphics.Typeface.defaultFromStyle(android.graphics.Typeface.BOLD)
        )
        titleView.setTextColor(colors.get(ColorType.KEY_TEXT))
        titleView.setOnClickListener { /* Consume clicks */ }

        backButton.setOnClickListener(this)
        clearButton.setOnClickListener(this)
        filterButton?.let { btn ->
            btn.setOnClickListener(this)
            updateFilterButtonStyle(colors)
        }
    }

    private fun updateFilterButtonStyle(colors: Colors = Settings.getValues().mColors) {
        val btn = filterButton ?: return
        val isFiltered = activeFilter != ClipboardFilter.ALL
        if (!isFiltered) {
            setupHeaderButton(btn, colors)
            return
        }
        val accentBg = colors.get(ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND)
        val iconColor = if (isDarkColor(accentBg)) Color.WHITE else Color.BLACK
        btn.imageTintList = ColorStateList.valueOf(iconColor)
        btn.background = createHeaderButtonBackground(colors, overrideFillColor = accentBg)
        btn.scaleType = ImageView.ScaleType.CENTER
        btn.setPadding(0, 0, 0, 0)
    }

    private fun setupHeaderButton(button: ImageButton, colors: Colors) {
        button.imageTintList = ColorStateList.valueOf(colors.get(ColorType.KEY_TEXT))
        button.background = createHeaderButtonBackground(colors)
        button.scaleType = ImageView.ScaleType.CENTER
        button.setPadding(0, 0, 0, 0)
    }

    private fun createHeaderButtonBackground(colors: Colors, overrideFillColor: Int? = null): RippleDrawable {
        val circle = GradientDrawable().apply {
            this.shape = GradientDrawable.OVAL
            if (overrideFillColor != null) {
                setColor(overrideFillColor)
            } else {
                setColor(Color.WHITE)
                colors.setColor(this, ColorType.SPECIAL_KEY_BACKGROUND)
            }
        }
        val rippleColor = ColorStateList.valueOf(
            ColorUtils.setAlphaComponent(colors.get(ColorType.FUNCTIONAL_KEY_TEXT), 0x33)
        )
        val inset = 3.dpToPx(resources)
        val content = InsetDrawable(circle, inset, inset, inset, inset)

        val maskCircle = GradientDrawable().apply {
            this.shape = GradientDrawable.OVAL
            setColor(Color.BLACK)
        }
        val mask = InsetDrawable(maskCircle, inset, inset, inset, inset)

        return RippleDrawable(
            rippleColor,
            content,
            mask
        )
    }

    private fun toggleFilterDropdown() {
        val overlay = filterOverlay ?: return
        if (overlay.visibility == View.VISIBLE) {
            dismissFilterDropdown(animate = true)
        } else {
            showFilterDropdown()
        }
    }

    private fun showFilterDropdown() {
        val overlay = filterOverlay ?: return
        val menu = filterMenu ?: return
        val colors = Settings.getValues().mColors
        populateFilterMenu(menu, colors)

        overlay.animate().cancel()
        menu.animate().cancel()
        overlay.visibility = View.VISIBLE
        overlay.alpha = 0f
        menu.scaleX = 0.94f
        menu.scaleY = 0.94f
        menu.pivotX = menu.layoutParams.width.toFloat().coerceAtLeast(1f)
        menu.pivotY = 0f
        overlay.animate()
            .alpha(1f)
            .setDuration(120L)
            .start()
        menu.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(120L)
            .setInterpolator(PathInterpolator(0.2f, 0f, 0f, 1f))
            .start()
    }

    private fun dismissFilterDropdown(animate: Boolean) {
        val overlay = filterOverlay ?: return
        if (overlay.visibility != View.VISIBLE) return
        overlay.animate().cancel()
        filterMenu?.animate()?.cancel()
        if (!animate) {
            overlay.alpha = 1f
            overlay.visibility = View.GONE
            return
        }
        overlay.animate()
            .alpha(0f)
            .setDuration(100L)
            .withEndAction {
                overlay.visibility = View.GONE
                overlay.alpha = 1f
            }
            .start()
    }

    private fun populateFilterMenu(menu: LinearLayout, colors: Colors) {
        val density = resources.displayMetrics.density
        val isDark = ResourceUtils.isNight(resources)
        val baseSurface = colors.get(ColorType.KEY_BACKGROUND)
        val surfaceColor = if (isDark) {
            if (isDarkColor(baseSurface)) ColorUtils.blendARGB(baseSurface, Color.WHITE, 0.10f) else 0xFF2C2D30.toInt()
        } else {
            if (!isDarkColor(baseSurface)) ColorUtils.blendARGB(baseSurface, Color.WHITE, 0.35f) else 0xFFFFFFFF.toInt()
        }
        val textColor = colors.get(ColorType.KEY_TEXT)
        val accentColor = colors.get(ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND)

        menu.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 15f * density
            setColor(surfaceColor)
            setStroke((1f * density).toInt().coerceAtLeast(1), ColorUtils.setAlphaComponent(textColor, 0x1F))
        }
        menu.clipToOutline = true
        menu.removeAllViews()

        val options = listOf(
            ClipboardFilter.TEXT to R.string.clipboard_filter_text,
            ClipboardFilter.IMAGES to R.string.clipboard_filter_images,
            ClipboardFilter.ALL to R.string.clipboard_filter_all,
        )
        val hPad = (14f * density).toInt()
        val vPad = (10f * density).toInt()
        val radioSize = (18f * density).toInt()
        val radioEndMargin = (10f * density).toInt()
        val rippleColor = ColorStateList.valueOf(ColorUtils.setAlphaComponent(textColor, 0x22))

        for ((option, labelRes) in options) {
            val isSelected = option == activeFilter
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPaddingRelative(hPad, vPad, hPad, vPad)
                isClickable = true
                isFocusable = false
                background = RippleDrawable(rippleColor, null, GradientDrawable().apply { setColor(Color.BLACK) })
                setOnClickListener {
                    AudioAndHapticFeedbackManager.getInstance()
                        .performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
                    selectFilter(option)
                }
            }
            val radioView = View(context).apply {
                layoutParams = LayoutParams(radioSize, radioSize).apply {
                    marginEnd = radioEndMargin
                }
                background = createRadioIndicatorDrawable(
                    selected = isSelected,
                    accentColor = accentColor,
                    unselectedRingColor = ColorUtils.setAlphaComponent(textColor, 0x66),
                    density = density,
                )
            }
            val labelView = TextView(context).apply {
                text = context.getString(labelRes)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(textColor)
                KeyboardTypeface.applyToTextView(
                    this,
                    text.toString(),
                    if (isSelected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                )
            }
            row.addView(radioView)
            row.addView(labelView)
            menu.addView(row)
        }
    }

    private fun createRadioIndicatorDrawable(
        selected: Boolean,
        accentColor: Int,
        unselectedRingColor: Int,
        density: Float,
    ): android.graphics.drawable.Drawable {
        val strokePx = (1.8f * density).toInt().coerceAtLeast(2)
        val outerRing = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(strokePx, if (selected) accentColor else unselectedRingColor)
        }
        if (!selected) return outerRing
        val innerDot = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(accentColor)
        }
        val dotInset = (4.5f * density).toInt()
        return android.graphics.drawable.LayerDrawable(arrayOf(outerRing, innerDot)).apply {
            setLayerInset(1, dotInset, dotInset, dotInset, dotInset)
        }
    }

    private fun selectFilter(filter: ClipboardFilter) {
        dismissFilterDropdown(animate = true)
        if (activeFilter == filter) return
        activeFilter = filter
        updateFilterButtonStyle()
        if (this::clipboardAdapter.isInitialized) {
            clipboardAdapter.activeFilter = filter
            clipboardAdapter.rebuildItems(context)
            updateEmptyPlaceholder()
            if (clipboardAdapter.itemCount > 0) {
                bottomBarScrollTracker?.onProgrammaticScrollStarted()
                clipboardRecyclerView.scrollToPosition(0)
            }
            resetBottomRowVisibility()
        }
    }

    private fun updateEmptyPlaceholder() {
        if (!this::placeholderView.isInitialized || !this::clipboardHistoryManager.isInitialized) return
        val hasAnyEntries = clipboardHistoryManager.getHistorySize() > 0
        if (!hasAnyEntries || activeFilter == ClipboardFilter.ALL) {
            placeholderView.text = "¯\\_(ツ)_/¯"
            if (defaultEmptyTextSizePx > 0f) {
                placeholderView.setTextSize(TypedValue.COMPLEX_UNIT_PX, defaultEmptyTextSizePx)
            }
        } else {
            placeholderView.text = when (activeFilter) {
                ClipboardFilter.IMAGES -> context.getString(R.string.clipboard_filter_empty_images)
                ClipboardFilter.TEXT -> context.getString(R.string.clipboard_filter_empty_text)
                ClipboardFilter.ALL -> "¯\\_(ツ)_/¯"
            }
            placeholderView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        }
    }

    private fun setupClipKey(params: KeyDrawParams) {
        clipboardAdapter.apply {
            itemBackgroundId = keyBackgroundId
            itemTypeFace = params.mTypeface
            itemTextColor = params.mTextColor
            itemTextSize = params.mLabelSize.toFloat()
        }
    }



    private fun setupBottomRowKeyboard(editorInfo: EditorInfo, listener: KeyboardActionListener) {
        val keyboardView = bottomRowKeyboard ?: findViewById<MainKeyboardView>(R.id.bottom_row_keyboard)?.also {
            bottomRowKeyboard = it
        } ?: return
        keyboardView.setKeyboardActionListener(listener)
        PointerTracker.switchTo(keyboardView)
        val kls = KeyboardLayoutSet.Builder.buildEmojiClipBottomRow(context, editorInfo)
        val keyboard = kls.getKeyboard(KeyboardId.ELEMENT_CLIPBOARD_BOTTOM_ROW)
        keyboardView.setKeyboard(keyboard)
        applyBottomRowBackground()
    }

    private fun applyBottomRowBackground() {
        val bar = bottomRowKeyboard ?: return
        val bg = EmojiBottomBarScrollTracker.opaqueBackgroundColor(
            Settings.getValues().mColors.get(ColorType.MAIN_BACKGROUND)
        )
        bar.setBackgroundColor(bg)
    }

    private fun effectiveBottomRowHeight(): Int {
        val bar = bottomRowKeyboard
        val measured = bar?.height ?: 0
        return if (measured > 0) measured else clipboardLayoutParams.bottomRowKeyboardHeight
    }

    private fun updateListBottomPadding(bottomPaddingPx: Int) {
        if (this::clipboardRecyclerView.isInitialized && clipboardRecyclerView.paddingBottom != bottomPaddingPx) {
            clipboardRecyclerView.setPadding(
                clipboardRecyclerView.paddingLeft,
                clipboardRecyclerView.paddingTop,
                clipboardRecyclerView.paddingRight,
                bottomPaddingPx
            )
        }
    }

    private fun updateUndoBarOffset(animate: Boolean) {
        val bar = undoBar ?: return
        val targetY = if (bottomBarHiding) 0f else -effectiveBottomRowHeight().toFloat()
        if (animate && bar.visibility == View.VISIBLE) {
            bar.animate()
                .translationY(targetY)
                .setDuration(EmojiBottomBarScrollTracker.DEFAULT_ANIM_DURATION_MS)
                .setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
                .start()
        } else {
            bar.translationY = targetY
        }
    }

    private fun applyBottomBarScrollAction(action: EmojiBottomBarScrollTracker.Action) {
        when (action) {
            EmojiBottomBarScrollTracker.Action.HIDE -> setBottomRowVisible(visible = false, animate = true)
            EmojiBottomBarScrollTracker.Action.SHOW -> setBottomRowVisible(visible = true, animate = true)
            EmojiBottomBarScrollTracker.Action.NONE -> Unit
        }
    }

    private fun setBottomRowVisible(visible: Boolean, animate: Boolean) {
        val bar = bottomRowKeyboard ?: return
        bar.animate().cancel()
        if (visible) {
            bottomBarHiding = false
            bar.isEnabled = true
            if (bar.visibility != View.VISIBLE) {
                bar.visibility = View.VISIBLE
            }
            if (animate && bar.height > 0) {
                bar.animate()
                    .translationY(0f)
                    .setDuration(EmojiBottomBarScrollTracker.DEFAULT_ANIM_DURATION_MS)
                    .setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
                    .start()
            } else {
                bar.translationY = 0f
            }
            updateUndoBarOffset(animate)
        } else {
            val height = effectiveBottomRowHeight()
            if (height <= 0) return
            bottomBarHiding = true
            bar.isEnabled = false
            if (animate) {
                bar.animate()
                    .translationY(height.toFloat())
                    .setDuration(EmojiBottomBarScrollTracker.DEFAULT_ANIM_DURATION_MS)
                    .setInterpolator(PathInterpolator(0.4f, 0f, 0.2f, 1f))
                    .withEndAction {
                        if (bottomBarHiding) {
                            bar.visibility = View.INVISIBLE
                        }
                    }
                    .start()
            } else {
                bar.translationY = height.toFloat()
                bar.visibility = View.INVISIBLE
            }
            updateUndoBarOffset(animate)
        }
    }

    private fun resetBottomRowVisibility() {
        bottomBarScrollTracker?.reset()
        bottomBarHiding = false
        bottomRowKeyboard?.let { bar ->
            bar.animate().cancel()
            bar.translationY = 0f
            bar.alpha = 1f
            bar.isEnabled = true
            bar.visibility = View.VISIBLE
        }
        updateUndoBarOffset(animate = false)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val bar = bottomRowKeyboard
        if (ev.actionMasked == MotionEvent.ACTION_DOWN && bottomBarHiding && bar != null && bar.visibility == View.VISIBLE) {
            bar.visibility = View.INVISIBLE
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility != View.VISIBLE) {
            dismissFilterDropdown(animate = false)
            if (activeFilter != ClipboardFilter.ALL) {
                activeFilter = ClipboardFilter.ALL
                if (this::clipboardAdapter.isInitialized) {
                    clipboardAdapter.activeFilter = ClipboardFilter.ALL
                }
                updateFilterButtonStyle()
            }
            resetBottomRowVisibility()
        }
    }

    fun setHardwareAcceleratedDrawingEnabled(enabled: Boolean) {
        if (!enabled) return
        // TODO: Should use LAYER_TYPE_SOFTWARE when hardware acceleration is off?
        setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    fun startClipboardHistory(
            historyManager: ClipboardHistoryManager,
            keyVisualAttr: KeyVisualAttributes?,
            editorInfo: EditorInfo,
            keyboardActionListener: KeyboardActionListener
    ) {
        clipboardHistoryManager = historyManager
        initialize()
        dismissFilterDropdown(animate = false)
        activeFilter = ClipboardFilter.ALL
        clipboardAdapter.activeFilter = ClipboardFilter.ALL
        val settings = Settings.getInstance()
        setupHeader(settings.current.mColors)
        setupUndoBar(settings.current.mColors)
        historyManager.prepareClipboardHistory()
        historyManager.setHistoryChangeListener(this)
        clipboardAdapter.clipboardHistoryManager = historyManager
        clipboardAdapter.rebuildItems(context, useDiff = false)

        val params = KeyDrawParams()
        params.updateParams(clipboardLayoutParams.clipboardItemHeight, keyVisualAttr)
        KeyboardTypeface.customTypeface()?.let { params.mTypeface = it }
        setupClipKey(params)
        setupBottomRowKeyboard(editorInfo, keyboardActionListener)
        resetBottomRowVisibility()

        defaultEmptyTextSizePx = params.mLabelSize.toFloat() * 2
        placeholderView.apply {
            KeyboardTypeface.applyToTextView(this)
            setTextColor(params.mTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_PX, defaultEmptyTextSizePx)
        }
        updateEmptyPlaceholder()
        clipboardRecyclerView.apply {
            adapter = clipboardAdapter
            val keyboardWidth = ResourceUtils.getKeyboardWidth(context, settings.current)
            layoutParams.width = keyboardWidth

            // set side padding
            val keyboardAttr = context.obtainStyledAttributes(
                null, R.styleable.Keyboard, R.attr.keyboardStyle, R.style.Keyboard)
            val leftPadding = (keyboardAttr.getFraction(R.styleable.Keyboard_keyboardLeftPadding,
                keyboardWidth, keyboardWidth, 0f)
                    * settings.current.mSidePaddingScale).toInt()
            val rightPadding =  (keyboardAttr.getFraction(R.styleable.Keyboard_keyboardRightPadding,
                keyboardWidth, keyboardWidth, 0f)
                    * settings.current.mSidePaddingScale).toInt()
            keyboardAttr.recycle()
            setPadding(leftPadding, paddingTop, rightPadding, effectiveBottomRowHeight())
        }
    }

    fun stopClipboardHistory() {
        expandedExtraHeightPx = 0
        dismissFilterDropdown(animate = false)
        activeFilter = ClipboardFilter.ALL
        removeCallbacks(hideUndoBarRunnable)
        undoBar?.removeCallbacks(hideUndoBarRunnable)
        finalizePendingBulkClearUndo()
        lastDismissedEntry = null
        lastDismissedPosition = -1
        hideUndoBar()
        resetBottomRowVisibility()
        if (!this::clipboardAdapter.isInitialized) return
        clipboardAdapter.activeFilter = ClipboardFilter.ALL
        clipboardRecyclerView.adapter = null
        clipboardHistoryManager.setHistoryChangeListener(null)
        clipboardAdapter.clipboardHistoryManager = null
        clipboardAdapter.clearItems()
    }

    override fun onClipDismissed(entry: ClipboardHistoryEntry, originalPosition: Int) {
        updateEmptyPlaceholder()
        showUndoBar(entry, originalPosition)
    }

    private fun showUndoBar(entry: ClipboardHistoryEntry, position: Int) {
        finalizePendingBulkClearUndo()
        lastDismissedEntry = entry
        lastDismissedPosition = position

        displayUndoBar(R.string.clipboard_clip_deleted) {
            val clipToRestore = lastDismissedEntry
            val targetPos = lastDismissedPosition
            if (clipToRestore != null) {
                val restoredPos = clipboardHistoryManager.restoreEntry(clipToRestore, targetPos)
                if (restoredPos >= 0) {
                    clipboardAdapter.rebuildItems(context)
                    val adapterPos = clipboardAdapter.findAdapterPositionForEntryId(clipToRestore.id)
                    if (adapterPos >= 0) {
                        clipboardRecyclerView.smoothScrollToPosition(adapterPos)
                    }
                }
                lastDismissedEntry = null
                lastDismissedPosition = -1
            }
        }
    }

    private fun showBulkClearUndo(state: ClipboardHistoryManager.ClearHistoryUndoState) {
        finalizePendingBulkClearUndo()
        lastDismissedEntry = null
        lastDismissedPosition = -1
        pendingBulkClearUndo = state

        displayUndoBar(R.string.clipboard_history_cleared) {
            val stateToRestore = pendingBulkClearUndo
            if (stateToRestore != null) {
                clipboardHistoryManager.restoreClearedHistory(stateToRestore)
                pendingBulkClearUndo = null
                clipboardAdapter.rebuildItems(context)
                if (stateToRestore.removedEntries.isNotEmpty()) {
                    bottomBarScrollTracker?.onProgrammaticScrollStarted()
                    clipboardRecyclerView.smoothScrollToPosition(0)
                }
            }
        }
        resetBottomRowVisibility()
    }

    private fun displayUndoBar(messageResId: Int, onUndo: () -> Unit) {
        val bar = undoBar ?: return
        val text = undoText
        val button = undoButton

        removeCallbacks(hideUndoBarRunnable)
        bar.removeCallbacks(hideUndoBarRunnable)

        text?.setText(messageResId)
        button?.setOnClickListener {
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, it, HapticEvent.KEY_PRESS)
            onUndo()
            hideUndoBar()
        }

        updateUndoBarOffset(animate = false)
        if (bar.visibility != View.VISIBLE) {
            bar.alpha = 0f
            bar.visibility = View.VISIBLE
            bar.animate().alpha(1f).setDuration(180).start()
        }
        bar.postDelayed(hideUndoBarRunnable, 10000)
    }

    private fun finalizePendingBulkClearUndo() {
        val pendingUndo = pendingBulkClearUndo ?: return
        pendingBulkClearUndo = null
        clipboardHistoryManager.discardClearedHistory(pendingUndo)
    }

    private fun hideUndoBar() {
        val bar = undoBar ?: return
        if (bar.visibility == View.VISIBLE) {
            bar.animate().alpha(0f).setDuration(180).withEndAction {
                bar.visibility = View.GONE
            }.start()
        }
    }

    override fun onClick(view: View) {
        if (view === backButton) {
            dismissFilterDropdown(animate = false)
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
            keyboardActionListener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
        } else if (view === clearButton) {
            dismissFilterDropdown(animate = false)
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
            val undoState = clipboardHistoryManager.clearHistoryForUndo()
            if (undoState.hasUndoableContent) showBulkClearUndo(undoState)
        } else if (view === filterButton) {
            AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
            toggleFilterDropdown()
        }
    }

    override fun onKeyDown(clipId: Long) {
        // Clipboard entries retain haptic feedback but intentionally do not play a key-click sound.
        keyboardActionListener.onPressKey(KeyCode.NOT_SPECIFIED, 0, true, HapticEvent.KEY_PRESS_NO_AUDIO)
    }

    override fun onKeyUp(clipId: Long) {
        val clipContent = clipboardHistoryManager.getHistoryEntryContent(clipId)
        if (clipContent != null) {
            val isImage = clipboardHistoryManager.isImageHistoryEntry(clipContent)
            if (!clipboardHistoryManager.pasteHistoryEntry(clipContent) && !isImage) {
                keyboardActionListener.onTextInput(clipContent.text)
            }
        }
        keyboardActionListener.onReleaseKey(KeyCode.NOT_SPECIFIED, false)
        if (Settings.getValues().mAlphaAfterClipHistoryEntry)
            keyboardActionListener.onCodeInput(KeyCode.ALPHA, Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false)
    }

    override fun onClipInserted(position: Int) {
        clipboardAdapter.rebuildItems(context)
        updateEmptyPlaceholder()
        val adapterPos = clipboardAdapter.findAdapterPositionForManagerIndex(position)
        if (adapterPos >= 0) {
            clipboardRecyclerView.smoothScrollToPosition(adapterPos)
        }
    }

    override fun onClipsRemoved(position: Int, count: Int) {
        clipboardAdapter.rebuildItems(context)
        updateEmptyPlaceholder()
        if (clipboardAdapter.itemCount == 0) {
            resetBottomRowVisibility()
        }
    }

    override fun onClipMoved(oldPosition: Int, newPosition: Int) {
        clipboardAdapter.rebuildItems(context)
        updateEmptyPlaceholder()
        if (newPosition < oldPosition) {
            val adapterPos = clipboardAdapter.findAdapterPositionForManagerIndex(newPosition)
            if (adapterPos >= 0) {
                clipboardRecyclerView.smoothScrollToPosition(adapterPos)
            }
        }
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences?, key: String?) {
        // The setting can only be changed from a settings screen, but adding it to this listener seems necessary: https://github.com/HeliBorg/HeliBoard/pull/1903#issuecomment-3478424606
        if (::clipboardHistoryManager.isInitialized && key == Settings.PREF_CLIPBOARD_HISTORY_PINNED_FIRST) {
            // Ensure settings are reloaded first
            Settings.getInstance().onSharedPreferenceChanged(prefs, key)
            clipboardHistoryManager.sortHistoryEntries()
            clipboardAdapter.rebuildItems(context)
        }
    }
}
