/*
 * Copyright (C) 2011 The Android Open Source Project
 * modified
 * SPDX-License-Identifier: Apache-2.0 AND GPL-3.0-only
 */
package com.macboard.keyboard.latin.suggestions

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.SharedPreferences
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.util.AttributeSet
import android.util.TypedValue
import android.view.GestureDetector
import android.view.GestureDetector.SimpleOnGestureListener
import android.view.DragEvent
import android.view.View.DragShadowBuilder
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.View.OnLongClickListener
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.view.doOnNextLayout
import androidx.core.view.isVisible
import com.macboard.keyboard.event.HapticEvent
import com.macboard.keyboard.keyboard.KeyboardSwitcher
import com.macboard.keyboard.keyboard.KeyboardTheme
import com.macboard.keyboard.keyboard.KeyboardTypeface
import com.macboard.keyboard.keyboard.internal.KeyboardIconsSet
import com.macboard.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode
import com.macboard.keyboard.latin.AudioAndHapticFeedbackManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.SuggestedWords
import com.macboard.keyboard.latin.SuggestedWords.SuggestedWordInfo
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.common.Colors
import com.macboard.keyboard.latin.common.Constants
import com.macboard.keyboard.latin.common.KeyBackgroundUtils
import com.macboard.keyboard.latin.settings.DebugSettings
import com.macboard.keyboard.latin.settings.Defaults
import com.macboard.keyboard.latin.settings.Settings
import com.macboard.keyboard.latin.utils.Log
import com.macboard.keyboard.latin.utils.ResourceUtils
import com.macboard.keyboard.latin.utils.MAX_PINNED_TOOLBAR_KEYS
import com.macboard.keyboard.latin.utils.TOOLBAR_DRAG_CLIP_LABEL
import com.macboard.keyboard.latin.utils.ToolbarDragSource
import com.macboard.keyboard.latin.utils.ToolbarDragState
import com.macboard.keyboard.latin.utils.ToolbarKey
import com.macboard.keyboard.latin.utils.ToolbarMode
import com.macboard.keyboard.latin.utils.createToolbarKey
import com.macboard.keyboard.latin.utils.dpToPx
import com.macboard.keyboard.latin.utils.getCodeForToolbarKey
import com.macboard.keyboard.latin.utils.getCodeForToolbarKeyLongClick
import com.macboard.keyboard.latin.utils.getEnabledToolbarKeys
import com.macboard.keyboard.latin.utils.getPinnedToolbarKeys
import com.macboard.keyboard.latin.utils.getStringResourceOrName
import com.macboard.keyboard.latin.utils.getToolbarKeyFromDragData
import com.macboard.keyboard.latin.utils.pinToolbarKeyAt
import com.macboard.keyboard.latin.utils.prefs
import com.macboard.keyboard.latin.utils.removeFirst
import com.macboard.keyboard.latin.utils.setToolbarButtonsActivatedStateOnPrefChange
import com.macboard.keyboard.latin.utils.startDragAndDropCompat
import com.macboard.keyboard.latin.utils.updateToolbarButtonActivatedState
import kotlin.math.abs
import kotlin.math.min
import androidx.core.view.isGone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.ComposeView
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ButtonGroup
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.background
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import androidx.compose.ui.Alignment
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import java.util.Locale

@SuppressLint("InflateParams")
class SuggestionStripView(context: Context, attrs: AttributeSet?, defStyle: Int) :
    RelativeLayout(context, attrs, defStyle), View.OnClickListener, OnLongClickListener, OnSharedPreferenceChangeListener {

    /** Construct a [SuggestionStripView] for showing suggestions to be picked by the user. */
    constructor(context: Context, attrs: AttributeSet?) : this(context, attrs, R.attr.suggestionStripViewStyle)

    interface Listener {
        fun pickSuggestionManually(word: SuggestedWordInfo?)
        fun onCodeInput(primaryCode: Int, x: Int, y: Int, isKeyRepeat: Boolean)
        fun removeSuggestion(word: String?)
        fun removeExternalSuggestions()
        fun onSwipeDownOnToolbar()
    }

    private val wordViews = ArrayList<TextView>()
    private val debugInfoViews = ArrayList<TextView>()
    private val dividerViews = ArrayList<View>()

    init {
        val inflater = LayoutInflater.from(context)
        inflater.inflate(R.layout.suggestions_strip, this)

        val colors = Settings.getValues().mColors
        colors.setBackground(this, ColorType.STRIP_BACKGROUND)
        repeat(SuggestedWords.MAX_SUGGESTIONS) {
            val word = TextView(context, null, R.attr.suggestionWordStyle)
            word.contentDescription = resources.getString(R.string.spoken_empty_suggestion)
            word.setOnClickListener(this)
            word.setOnLongClickListener(this)
            KeyboardTypeface.applyToTextView(word)
            colors.setBackground(word, ColorType.STRIP_BACKGROUND)
            wordViews.add(word)
            val divider = inflater.inflate(R.layout.suggestion_divider, null)
            dividerViews.add(divider)
            val info = TextView(context, null, R.attr.suggestionWordStyle)
            info.setTextColor(colors.get(ColorType.KEY_TEXT))
            info.setTextSize(TypedValue.COMPLEX_UNIT_DIP, DEBUG_INFO_TEXT_SIZE_IN_DIP)
            KeyboardTypeface.applyToTextView(info)
            debugInfoViews.add(info)
        }

        DEBUG_SUGGESTIONS = context.prefs().getBoolean(DebugSettings.PREF_SHOW_SUGGESTION_INFOS, Defaults.PREF_SHOW_SUGGESTION_INFOS)
    }

    // toolbar views, drawables and setup
    private val toolbar: ViewGroup = findViewById(R.id.toolbar)
    private val toolbarContainer: View = findViewById(R.id.toolbar_container)
    private val suggestionsMiddleContainer: ViewGroup = findViewById(R.id.suggestions_middle_container)
    private val voiceStatusOverlay: LinearLayout = findViewById(R.id.voice_input_status_overlay)
    private val voiceStatusText: TextView = findViewById(R.id.voice_input_status_text)
    private val voiceWaveform: AudioWaveformView = findViewById(R.id.voice_input_waveform)
    private val voiceRecordingDot: View = findViewById(R.id.voice_input_recording_dot)
    private val voiceTranscribingProgress: android.widget.ProgressBar = findViewById(R.id.voice_input_transcribing_progress)
    private val voiceCancelBtn: ImageButton = findViewById(R.id.voice_input_cancel_btn)
    private val voiceSendBtn: ImageButton = findViewById(R.id.voice_input_send_btn)
    private var voiceDotPulseAnimator: android.animation.ObjectAnimator? = null
    private val pinnedKeys: ComposeView = findViewById(R.id.pinned_keys_container)
    private val suggestionsStrip: ViewGroup = findViewById(R.id.suggestions_strip)
    private val persistentToolbarKey: ImageButton = findViewById(R.id.persistent_toolbar_key)
    private val leftOuterDivider: View = findViewById(R.id.suggestion_strip_left_divider)
    private val rightOuterDivider: View = findViewById(R.id.suggestion_strip_right_divider)

    private var composeLifecycleOwner: ComposeLifecycleOwner? = null
    private val slotsState = mutableStateOf<List<Any>>(emptyList())
    private val colorsState = mutableStateOf<Colors?>(null)
    private val activatedStateVersion = mutableStateOf(0)
    private val draggingKeyInComposeState = mutableStateOf<ToolbarKey?>(null)

    private data class PinnedSlotBounds(val tag: Any, val left: Float, val right: Float)
    private val pinnedSlotBounds = HashMap<Int, PinnedSlotBounds>()
    private val accessPointTriggerBtn: ImageButton = findViewById(R.id.access_point_trigger_btn)
    private val toolbarExpandKey: ImageButton? = null
    private val incognitoIcon = KeyboardIconsSet.instance.getNewDrawable(ToolbarKey.INCOGNITO.name, context)
    private val toolbarArrowIcon = KeyboardIconsSet.instance.getNewDrawable(KeyboardIconsSet.NAME_TOOLBAR_KEY, context)
    private val enabledToolKeyBackground = GradientDrawable()
    private var direction = 1 // 1 if LTR, -1 if RTL

    private val toolbarKeyLayoutParams = LinearLayout.LayoutParams(
        resources.getDimensionPixelSize(R.dimen.config_suggestions_strip_edge_key_width),
        LinearLayout.LayoutParams.MATCH_PARENT
    )

    private var suggestedWords = SuggestedWords.getEmptyInstance()
    private var isExternalSuggestionVisible = false // Required to disable the more suggestions if other suggestions are visible
    private var isVoiceInputStatusActive = false
    private var isPinnedToolbarDragActive = false
    private var isVoiceActive = false
    private var pinnedDropPreviewKey: ToolbarKey? = null
    private var pinnedDropPreviewSource: ToolbarDragSource? = null
    private var pinnedDropPreviewRequestedIndex = -1
    private var pinnedDropPreviewIndex = -1
    private val dragTargetScreenLocation = IntArray(2)
    private val pinnedScreenLocation = IntArray(2)
    private val pinnedSlotViewScratch = ArrayList<View>(MAX_PINNED_TOOLBAR_KEYS)
    private var lastPinnedKeysWidth = 0

    init {
        val colors = Settings.getValues().mColors
        colors.setBackground(voiceStatusOverlay, ColorType.STRIP_BACKGROUND)
        voiceStatusText.setTextColor(colors.get(ColorType.KEY_TEXT))

        // expand key
        toolbarExpandKey?.let {
            val toolbarHeight = min(it.layoutParams.height, resources.getDimension(R.dimen.config_main_suggestion_strip_height).toInt())
            it.layoutParams.height = toolbarHeight
            it.layoutParams.width = toolbarHeight // we want it square
            colors.setBackground(it, ColorType.STRIP_BACKGROUND) // necessary because background is re-used for defaultToolbarBackground
            colors.setColor(it, ColorType.TOOL_BAR_EXPAND_KEY)
            colors.setColor(it.background, ColorType.TOOL_BAR_EXPAND_KEY_BACKGROUND)
            it.isVisible = false
        }

        // background indicator for pinned keys
        val color = colors.get(ColorType.TOOL_BAR_KEY_ENABLED_BACKGROUND) or -0x1000000 // ignore alpha (in Java this is more readable 0xFF000000)
        enabledToolKeyBackground.colors = intArrayOf(color, Color.TRANSPARENT)
        enabledToolKeyBackground.gradientType = GradientDrawable.RADIAL_GRADIENT
        enabledToolKeyBackground.gradientRadius = resources.getDimensionPixelSize(R.dimen.config_main_suggestion_strip_height) / 2.1f

        // toolbar keys setup
        findViewById<ImageButton>(R.id.access_point_trigger_btn)?.let {
            setupKey(it, colors)
            applyOuterStripButtonStyle(it, colors)
        }
        toolbarContainer.doOnNextLayout {
            toolbar.minimumWidth = toolbarContainer.width
        }
        updateOuterDividers(colors)
        val pinnedDropListener = View.OnDragListener { target, event -> onPinnedToolbarDrag(target, event) }
        suggestionsMiddleContainer.setOnDragListener(pinnedDropListener)
        suggestionsStrip.setOnDragListener(pinnedDropListener)
        pinnedKeys.setOnDragListener(pinnedDropListener)

        setupComposePinnedKeys()
        updateKeys()
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)
    private fun setupComposePinnedKeys() {
        val owner = ComposeLifecycleOwner()
        owner.start()
        composeLifecycleOwner = owner
        pinnedKeys.setViewTreeLifecycleOwner(owner)
        pinnedKeys.setViewTreeSavedStateRegistryOwner(owner)
        pinnedKeys.setViewTreeViewModelStoreOwner(owner)
        pinnedKeys.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnLifecycleDestroyed(owner))
        pinnedKeys.setContent {
            val slots by slotsState
            val draggingKey by draggingKeyInComposeState
            val keyboardColors = colorsState.value ?: Settings.getValues().mColors
            val isNight = ResourceUtils.isNight(context.resources)
            val version by activatedStateVersion

            val primaryVal = ComposeColor(keyboardColors.get(ColorType.SPECIAL_KEY_BACKGROUND))
            val onPrimaryVal = ComposeColor(keyboardColors.get(if (isNight) ColorType.ACTION_KEY_ICON else ColorType.KEY_TEXT))
            val surfaceVal = ComposeColor(keyboardColors.get(ColorType.KEY_BACKGROUND))
            val onSurfaceVal = ComposeColor(keyboardColors.get(ColorType.KEY_TEXT))

            val themeStyle = keyboardColors.themeStyle
            val isSquareStyle = false

            val baseShape = RoundedCornerShape(percent = 50)

            val colorScheme = if (isNight) {
                androidx.compose.material3.darkColorScheme(
                    primary = primaryVal,
                    onPrimary = onPrimaryVal,
                    surface = surfaceVal,
                    onSurface = onSurfaceVal,
                    secondaryContainer = surfaceVal,
                    onSecondaryContainer = onSurfaceVal,
                    surfaceVariant = surfaceVal,
                    onSurfaceVariant = onSurfaceVal,
                    outline = ComposeColor.Transparent,
                    outlineVariant = ComposeColor.Transparent
                )
            } else {
                androidx.compose.material3.lightColorScheme(
                    primary = primaryVal,
                    onPrimary = onPrimaryVal,
                    surface = surfaceVal,
                    onSurface = onSurfaceVal,
                    secondaryContainer = surfaceVal,
                    onSecondaryContainer = onSurfaceVal,
                    surfaceVariant = surfaceVal,
                    onSurfaceVariant = onSurfaceVal,
                    outline = ComposeColor.Transparent,
                    outlineVariant = ComposeColor.Transparent
                )
            }

            val customFontFamily = KeyboardTypeface.customFontFamily()

            MaterialTheme(colorScheme = colorScheme) {
                CompositionLocalProvider(
                    LocalTextStyle provides LocalTextStyle.current.copy(
                        fontFamily = customFontFamily,
                        fontSize = 14.sp
                    )
                ) {
                    val density = LocalDensity.current
                    BoxWithConstraints(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (constraints.maxWidth > 0) {
                            val availableWidthPx = constraints.maxWidth
                            val widthDp = remember(slots.size, availableWidthPx) {
                                with(density) { pinnedButtonWidth(slots.size, availableWidthPx).toDp() }
                            }
                            val totalGaps = if (slots.size > 1) slots.size - 1 else 0
                            val minNeededWidth = (8.dp * totalGaps) + 8.dp

                            if (maxWidth >= minNeededWidth) {
                                ButtonGroup(
                                    overflowIndicator = {},
                                    expandedRatio = 0.25f,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp)
                                        .layout { measurable, constraints ->
                                            val relaxedConstraints = constraints.copy(minWidth = 0, minHeight = 0)
                                            val placeable = measurable.measure(relaxedConstraints)
                                            layout(placeable.width, placeable.height) {
                                                placeable.placeRelative(0, 0)
                                            }
                                        },
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                slots.forEachIndexed { index, slot ->
                                    if (slot == ToolbarKey.VOICE && !Settings.getValues().mShowsVoiceInputKey) {
                                        return@forEachIndexed
                                    }
                                    if (slot === PinnedDropPlaceholder) {
                                        customItem(
                                            buttonGroupContent = {
                                                Box(
                                                    modifier = Modifier
                                                        .size(width = widthDp, height = 32.dp)
                                                        .background(
                                                            color = surfaceVal.copy(alpha = 0.45f),
                                                            shape = baseShape
                                                        )
                                                        .onGloballyPositioned { coordinates ->
                                                            val bounds = coordinates.boundsInRoot()
                                                            pinnedSlotBounds[index] = PinnedSlotBounds(slot, bounds.left, bounds.right)
                                                        }
                                                )
                                            },
                                            menuContent = {}
                                        )
                                    } else if (slot is ToolbarKey) {
                                        val isSelected = isToolbarKeyActivated(slot)
                                        val isDragging = draggingKey == slot
                                        val resId = KeyboardIconsSet.instance.iconIds[slot.name.lowercase(Locale.US)]
                                        val containerColor = if (isSelected) primaryVal else surfaceVal
                                        val contentColor = if (isSelected) onPrimaryVal else onSurfaceVal

                                        customItem(
                                            buttonGroupContent = {
                                                val interactionSource = remember { MutableInteractionSource() }
                                                val isPressed by interactionSource.collectIsPressedAsState()

                                                val buttonShape = if (isPressed) {
                                                    RoundedCornerShape(8.dp)
                                                } else {
                                                    baseShape
                                                }

                                                Box(
                                                    contentAlignment = Alignment.Center,
                                                    modifier = Modifier
                                                        .size(width = widthDp, height = 32.dp)
                                                        .background(color = containerColor, shape = buttonShape)
                                                        .onGloballyPositioned { coordinates ->
                                                            val bounds = coordinates.boundsInRoot()
                                                            pinnedSlotBounds[index] = PinnedSlotBounds(slot, bounds.left, bounds.right)
                                                        }
                                                        .animateWidth(interactionSource)
                                                        .graphicsLayer {
                                                            alpha = if (isDragging) 0f else 1f
                                                        }
                                                        .combinedClickable(
                                                            interactionSource = interactionSource,
                                                            indication = LocalIndication.current,
                                                            onClick = {
                                                                AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                                                                    KeyCode.NOT_SPECIFIED,
                                                                    this@SuggestionStripView,
                                                                    HapticEvent.KEY_PRESS
                                                                )
                                                                val code = getCodeForToolbarKey(slot)
                                                                if (code != KeyCode.UNSPECIFIED) {
                                                                    listener.onCodeInput(code, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false)
                                                                }
                                                            },
                                                            onLongClick = {
                                                                AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(
                                                                    this@SuggestionStripView,
                                                                    HapticEvent.KEY_LONG_PRESS
                                                                )
                                                                startPinnedToolbarDragFromCompose(slot)
                                                            }
                                                        )
                                                ) {
                                                    if (resId != null) {
                                                        Icon(
                                                            painter = painterResource(resId),
                                                            contentDescription = slot.name,
                                                            tint = contentColor,
                                                            modifier = Modifier.size(OUTER_STRIP_ICON_SIZE_DP.dp)
                                                        )
                                                    }
                                                }
                                            },
                                            menuContent = {}
                                        )
                                    }
                                }
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    private fun isToolbarKeyActivated(key: ToolbarKey): Boolean {
        val prefs = context.prefs()
        return when (key) {
            ToolbarKey.INCOGNITO -> prefs.getBoolean(Settings.PREF_ALWAYS_INCOGNITO_MODE, Defaults.PREF_ALWAYS_INCOGNITO_MODE)
            ToolbarKey.ONE_HANDED -> Settings.getValues().mOneHandedModeEnabled
            ToolbarKey.SPLIT -> Settings.getValues().mIsSplitKeyboardEnabled
            ToolbarKey.AUTOCORRECT -> Settings.getValues().mAutoCorrectionEnabledPerUserSettings
            else -> true
        }
    }

    private fun startPinnedToolbarDragFromCompose(key: ToolbarKey) {
        draggingKeyInComposeState.value = key
        isPinnedToolbarDragActive = true
        val clipData = ClipData.newPlainText(TOOLBAR_DRAG_CLIP_LABEL, key.name)
        val shadowBuilder = ButtonDragShadowBuilder(context, key)
        pinnedKeys.startDragAndDropCompat(
            clipData,
            shadowBuilder,
            ToolbarDragState(key, ToolbarDragSource.PINNED_ROW, pinnedKeys)
        )
    }

    private lateinit var listener: Listener
    private val layoutHelper = SuggestionStripLayoutHelper(context, attrs, defStyle, wordViews, dividerViews, debugInfoViews)
    private var dragRemoveOverlay: SuggestionDragRemoveOverlayView? = null
    private var draggedWordView: TextView? = null
    private var draggedWordOriginalTextColor: ColorStateList? = null
    private var draggedWordOriginalBackground: Drawable? = null
    private val wordViewScreenLocation = IntArray(2)
    private val swipeDownGestureDetector = GestureDetector(context, object : SimpleOnGestureListener() {
        override fun onScroll(down: MotionEvent?, me: MotionEvent, deltaX: Float, deltaY: Float): Boolean {
            if (down == null) return false
            val dy = me.y - down.y
            val dx = me.x - down.x
            if (Settings.getValues().mToolbarSwipeDownToHide && dy > 50.dpToPx(resources) && abs(dy) > abs(dx)) {
                listener.onSwipeDownOnToolbar()
                return true
            }
            return false
        }
    })

    // public stuff

    /** A connection back to the input method. */
    fun setListener(newListener: Listener, inputView: View) {
        listener = newListener
        dragRemoveOverlay = inputView.findViewById<SuggestionDragRemoveOverlayView>(R.id.suggestion_drag_remove_overlay)?.apply {
            setCallback(object : SuggestionDragRemoveOverlayView.Callback {
                override fun onDragStateChanged(active: Boolean) {
                    KeyboardSwitcher.getInstance().setSuggestionDragRemoveActive(active)
                }

                override fun onDropConfirmed(word: String, indexInSuggestedWords: Int) {
                    restoreDraggedWordView()
                    removeSuggestionWord(word)
                }

                override fun onDragCancelled() {
                    restoreDraggedWordView()
                }
            })
        }
    }

    fun cancelDragToRemove() {
        dragRemoveOverlay?.cancelDragImmediate()
        restoreDraggedWordView()
    }

    fun setRtl(isRtlLanguage: Boolean) {
        val newLayoutDirection: Int
        if (!Settings.getValues().mVarToolbarDirection)
            newLayoutDirection = LAYOUT_DIRECTION_LOCALE
        else {
            newLayoutDirection = if (isRtlLanguage) LAYOUT_DIRECTION_RTL else LAYOUT_DIRECTION_LTR
            direction = if (isRtlLanguage) -1 else 1
            toolbarExpandKey?.scaleX = (if (toolbarContainer.visibility != VISIBLE) 1f else -1f) * direction
        }
        layoutDirection = newLayoutDirection
        suggestionsStrip.layoutDirection = newLayoutDirection
        pinnedKeys.layoutDirection = newLayoutDirection
    }

    fun isToolbarExpanded(): Boolean = toolbarContainer.isVisible

    fun toggleToolbarVisibility() {
        setToolbarVisibility(!isToolbarExpanded())
    }

    @JvmOverloads
    fun setToolbarVisibility(toolbarVisible: Boolean, animateArrow: Boolean = true) {
        val toolbarMode = Settings.getValues().mToolbarMode
        val effectiveVisible = toolbarVisible &&
            toolbarMode != ToolbarMode.HIDDEN &&
            !isVoiceInputStatusActive
        toolbarContainer.isVisible = effectiveVisible
        updateSuggestionContainersVisibility(!effectiveVisible)
        updateExpandArrowRotations(effectiveVisible, animateArrow)
        runCatching { KeyboardSwitcher.getInstance().setToolbarExpandedState(effectiveVisible) }

        if (DEBUG_SUGGESTIONS) {
            for (view in debugInfoViews) {
                view.visibility = if (suggestionsStrip.isVisible) VISIBLE else GONE
            }
        }
    }

    fun setSuggestions(suggestions: SuggestedWords, isRtlLanguage: Boolean) {
        isExternalSuggestionVisible = false
        clear()
        setRtl(isRtlLanguage)
        suggestedWords = suggestions
        val hasSuggestions = shouldShowSuggestionContent(suggestedWords)
        if (hasSuggestions && Settings.getValues().mToolbarMode == ToolbarMode.EXPANDABLE && toolbarContainer.isVisible) {
            setToolbarVisibility(false)
        } else {
            updateSuggestionContainersVisibility(!toolbarContainer.isVisible)
        }
        if (hasSuggestions) {
            layoutHelper.layoutSuggestions(
                context, suggestedWords, suggestionsStrip, this
            )
        }
        updateKeys()
    }

    fun setExternalSuggestionView(view: View?, addCloseButton: Boolean) {
        clear()
        if (view == null) {
            isExternalSuggestionVisible = false
            updateSuggestionContainersVisibility(!toolbarContainer.isVisible)
            return
        }
        isExternalSuggestionVisible = true
        if (toolbarContainer.isVisible) {
            setToolbarVisibility(false)
        } else {
            updateSuggestionContainersVisibility(true)
        }
        view.animate().cancel()
        view.translationX = 0f
        view.translationY = 0f
        view.alpha = 1f
        view.scaleX = 1f
        view.scaleY = 1f

        if (addCloseButton) {
            val wrapper = LinearLayout(context)
            suggestionsStrip.doOnNextLayout {
                wrapper.layoutParams = LinearLayout.LayoutParams(suggestionsStrip.width - 30.dpToPx(resources), LayoutParams.MATCH_PARENT)
            }
            wrapper.addView(view)
            suggestionsStrip.addView(wrapper)

            val closeButton = createToolbarKey(context, ToolbarKey.CLOSE_HISTORY)
            closeButton.layoutParams = toolbarKeyLayoutParams
            setupKey(closeButton, Settings.getValues().mColors)
            closeButton.setOnClickListener {
                listener.removeExternalSuggestions()
            }
            suggestionsStrip.addView(closeButton)
        } else {
            suggestionsStrip.doOnNextLayout {
                val maxPillWidth = suggestionsStrip.width
                if (maxPillWidth > 0 && view.width > maxPillWidth) {
                    view.layoutParams = LinearLayout.LayoutParams(maxPillWidth, LayoutParams.MATCH_PARENT)
                }
            }
            suggestionsStrip.addView(view)
        }

        if (Settings.getValues().mAutoHideToolbar) setToolbarVisibility(false)
    }

    // overrides: necessarily public, but not used from outside

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        activatedStateVersion.value++
        setToolbarButtonsActivatedStateOnPrefChange(toolbar, key)
        if (key == Settings.PREF_ALWAYS_INCOGNITO_MODE
            || key == Settings.PREF_TOOLBAR_KEYS
            || key == Settings.PREF_PINNED_TOOLBAR_KEYS
            || key == Settings.PREF_LEFT_TOOLBAR_KEY
            || key == Settings.PREF_PERSISTENT_TOOLBAR_KEY) {
            GlobalScope.launch {
                delay(10)
                withContext(Dispatchers.Main) {
                    updateKeys()
                }
            }
        } else if (key == Settings.PREF_BOTTOM_ACTION_BAR
            || key == Settings.PREF_BOTTOM_ACTION_BAR_HEIGHT
            || key == Settings.PREF_BOTTOM_LEFT_TOOLBAR_KEY
            || key == Settings.PREF_BOTTOM_RIGHT_TOOLBAR_KEY) {
            GlobalScope.launch {
                delay(10)
                withContext(Dispatchers.Main) {
                    KeyboardSwitcher.getInstance().updateBottomActionBar()
                }
            }
        }
    }

    override fun onVisibilityChanged(view: View, visibility: Int) {
        super.onVisibilityChanged(view, visibility)
        // workaround for a bug with inline suggestions views that just keep showing up otherwise, https://github.com/HeliBorg/HeliBoard/pull/386
        if (view === this)
            updateSuggestionContainersVisibility(visibility == VISIBLE && !toolbarContainer.isVisible)
    }

    private fun getLatinIME(): com.macboard.keyboard.latin.LatinIME? {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is com.macboard.keyboard.latin.LatinIME) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? com.macboard.keyboard.latin.LatinIME
    }

    override fun onAttachedToWindow() {
        val latinIME = getLatinIME()
        if (latinIME != null) {
            val root = rootView
            if (root != null) {
                root.setViewTreeLifecycleOwner(latinIME)
                root.setViewTreeSavedStateRegistryOwner(latinIME)
                root.setViewTreeViewModelStoreOwner(latinIME)
            }
            setViewTreeLifecycleOwner(latinIME)
            setViewTreeSavedStateRegistryOwner(latinIME)
            setViewTreeViewModelStoreOwner(latinIME)
        }
        super.onAttachedToWindow()
        if (composeLifecycleOwner == null) {
            setupComposePinnedKeys()
        } else {
            composeLifecycleOwner?.start()
        }
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        composeLifecycleOwner?.stop()
        cancelDragToRemove()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        // Called by the framework when the size is known. Show the important notice if applicable.
        // This may be overridden by showing suggestions later, if applicable.
        pinnedKeys.post {
            val width = pinnedKeys.width
            if (width > 0 && width != lastPinnedKeysWidth && !isPinnedToolbarDragActive) {
                lastPinnedKeysWidth = width
                populatePinnedKeys()
                updateSuggestionContainersVisibility(!toolbarContainer.isVisible)
            }
        }
    }

    override fun dispatchPopulateAccessibilityEvent(event: AccessibilityEvent): Boolean {
        // Don't populate accessibility event with suggested words and voice key.
        return true
    }

    override fun onInterceptTouchEvent(motionEvent: MotionEvent): Boolean {
        if (dragRemoveOverlay?.isDragActive() == true) {
            return true
        }
        return swipeDownGestureDetector.onTouchEvent(motionEvent)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(motionEvent: MotionEvent): Boolean {
        if (dragRemoveOverlay?.isDragActive() == true) {
            return true
        }
        swipeDownGestureDetector.onTouchEvent(motionEvent)
        return true
    }

    override fun onClick(view: View) {
        if (dragRemoveOverlay?.isDragActive() == true) return
        AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(KeyCode.NOT_SPECIFIED, this, HapticEvent.KEY_PRESS)
        val tag = view.tag
        if (tag is ToolbarKey) {
            val code = getCodeForToolbarKey(tag)
            if (code != KeyCode.UNSPECIFIED) {
                Log.d(TAG, "click toolbar key $tag")
                listener.onCodeInput(code, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false)
                return
            }
        }

        // tag for word views is set in SuggestionStripLayoutHelper (setupWordViews, layoutPunctuations)
        if (tag is Int) {
            if (tag >= suggestedWords.size()) {
                return
            }
            val wordInfo = suggestedWords.getInfo(tag)
            listener.pickSuggestionManually(wordInfo)
        }
    }

    override fun onLongClick(view: View): Boolean {
        val tag = view.tag
        if (tag is ToolbarKey) {
            if (tag == ToolbarKey.VOICE) return false
            if (view.parent === pinnedKeys) {
                AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
                startPinnedToolbarDrag(view, tag)
                return true
            }
            val longClickCode = getCodeForToolbarKeyLongClick(tag)
            if (longClickCode != KeyCode.UNSPECIFIED) {
                AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
                listener.onCodeInput(longClickCode, Constants.SUGGESTION_STRIP_COORDINATE, Constants.SUGGESTION_STRIP_COORDINATE, false)
                return true
            }
            return false
        }
        if (view is TextView && wordViews.contains(view)) {
            return startDragToRemoveSuggestion(view)
        }
        return false
    }

    // actually private stuff

    private fun startDragToRemoveSuggestion(wordView: TextView): Boolean {
        if (suggestedWords.isPunctuationSuggestions) return false
        val index = wordView.tag as? Int ?: return false
        if (index < 0 || index >= suggestedWords.size()) return false
        val wordInfo = suggestedWords.getInfo(index)
        val word = wordInfo.mWord
        if (word.isBlank()) return false

        val overlay = dragRemoveOverlay ?: return false

        AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_LONG_PRESS)
        wordView.isPressed = false
        wordView.cancelLongPress()

        restoreDraggedWordView()
        draggedWordView = wordView
        draggedWordOriginalTextColor = wordView.textColors
        draggedWordOriginalBackground = wordView.background

        wordView.setTextColor(Color.TRANSPARENT)
        wordView.background = createDraggedPlaceholderBackground()

        wordView.getLocationOnScreen(wordViewScreenLocation)
        val fallbackRawX = wordViewScreenLocation[0] + wordView.width / 2f
        val fallbackRawY = wordViewScreenLocation[1] + wordView.height / 2f

        overlay.startDrag(
            word = word,
            displayLabel = word,
            indexInSuggestedWords = index,
            fallbackRawX = fallbackRawX,
            fallbackRawY = fallbackRawY,
        )
        return true
    }

    private fun createDraggedPlaceholderBackground(): Drawable {
        val isNight = ResourceUtils.isNight(resources)
        val placeholderColor = if (isNight) 0x33FFFFFF else 0x1F000000
        val pill = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 10.dpToPx(resources).toFloat()
            setColor(placeholderColor)
        }
        val hInset = 4.dpToPx(resources)
        val vInset = 6.dpToPx(resources)
        return InsetDrawable(pill, hInset, vInset, hInset, vInset)
    }

    private fun restoreDraggedWordView() {
        val view = draggedWordView ?: return
        draggedWordOriginalTextColor?.let { view.setTextColor(it) }
        view.background = draggedWordOriginalBackground
        draggedWordView = null
        draggedWordOriginalTextColor = null
        draggedWordOriginalBackground = null
    }

    private fun removeSuggestionWord(word: String) {
        listener.removeSuggestion(word)
        // Show suggestions immediately without the removed word so remaining slots refill smoothly.
        val suggestedWordInfos = ArrayList<SuggestedWordInfo>()
        var removedAutoCorrection = false
        for (i in 0..<suggestedWords.size()) {
            val info = suggestedWords.getInfo(i)
            if (info.mWord == word) {
                if (i == SuggestedWords.INDEX_OF_AUTO_CORRECTION && suggestedWords.mWillAutoCorrect) {
                    removedAutoCorrection = true
                }
            } else {
                suggestedWordInfos.add(info)
            }
        }
        suggestedWords.mRawSuggestions?.removeFirst { it.mWord == word }

        val newSuggestedWords = SuggestedWords(
            suggestedWordInfos,
            suggestedWords.mRawSuggestions,
            suggestedWords.typedWordInfo,
            suggestedWords.mTypedWordValid,
            suggestedWords.mWillAutoCorrect && !removedAutoCorrection,
            suggestedWords.mIsObsoleteSuggestions,
            suggestedWords.mInputStyle,
            suggestedWords.mSequenceNumber
        )
        setSuggestions(newSuggestedWords, direction != 1)
        updateSuggestionContainersVisibility(true)

        // Show the toolbar if no suggestions are left and the "Auto show toolbar" setting is enabled
        if (this.suggestedWords.isEmpty && Settings.getValues().mAutoShowToolbar) {
            setToolbarVisibility(true)
        }
    }

    private fun clear() {
        cancelDragToRemove()
        suggestionsStrip.removeAllViews()
        if (DEBUG_SUGGESTIONS) removeAllDebugInfoViews()
        if (!toolbarContainer.isVisible)
            updateSuggestionContainersVisibility(true)
        for (word in wordViews) {
            word.setOnTouchListener(null)
        }
    }

    private fun removeAllDebugInfoViews() {
        for (debugInfoView in debugInfoViews) {
            val parent = debugInfoView.parent
            if (parent is ViewGroup) {
                parent.removeView(debugInfoView)
            }
        }
    }

    fun updateVoiceKey() {
        val show = Settings.getValues().mShowsVoiceInputKey
        toolbar.findViewWithTag<View>(ToolbarKey.VOICE)?.isVisible = show
        activatedStateVersion.value++
        var cornerChanged = false
        if (accessPointTriggerBtn.tag == ToolbarKey.VOICE) {
            accessPointTriggerBtn.isVisible = show
            cornerChanged = true
        }
        if (persistentToolbarKey.tag == ToolbarKey.VOICE) {
            persistentToolbarKey.isVisible = show
            cornerChanged = true
        }
        if (cornerChanged) {
            updateOuterDividers()
        }
    }

    fun setVoiceActive(active: Boolean) {
        if (isVoiceActive == active) return
        isVoiceActive = active
        val colors = Settings.getValues().mColors
        if (accessPointTriggerBtn.tag == ToolbarKey.VOICE) {
            applyOuterStripButtonStyle(accessPointTriggerBtn, colors, isActiveVoice = active)
        }
        if (persistentToolbarKey.tag == ToolbarKey.VOICE) {
            applyOuterStripButtonStyle(persistentToolbarKey, colors, isActiveVoice = active)
        }
    }

    fun setVoiceInputStatus(text: String?, level: Float, listening: Boolean) {
        stopVoiceDotPulse()
        voiceRecordingDot.isVisible = false
        voiceTranscribingProgress.isVisible = false
        voiceCancelBtn.isVisible = false
        voiceSendBtn.isVisible = false
        voiceCancelBtn.setOnClickListener(null)
        voiceSendBtn.setOnClickListener(null)
        voiceWaveform.isVisible = true
        if (text.isNullOrEmpty()) {
            val wasActive = isVoiceInputStatusActive
            isVoiceInputStatusActive = false
            voiceStatusOverlay.isVisible = false
            voiceWaveform.setAudioLevel(0f)
            voiceWaveform.setListening(false)
            if (wasActive) updateSuggestionContainersVisibility(!toolbarContainer.isVisible)
            return
        }
        val justActivated = !isVoiceInputStatusActive
        isVoiceInputStatusActive = true
        voiceStatusText.text = text
        voiceStatusText.contentDescription = text
        voiceStatusOverlay.isVisible = true
        if (justActivated) {
            setToolbarVisibility(false)
            toolbarExpandKey?.isVisible = false
        }
        voiceWaveform.setAudioLevel(level)
        voiceWaveform.setListening(listening)
    }

    fun setAiVoiceStatus(
        state: com.macboard.keyboard.latin.voice.VoiceGestureStateMachine.State,
        elapsedText: String,
        level: Float,
        transcribingLabel: String,
        onCancel: Runnable?,
        onSend: Runnable?,
    ) {
        if (state == com.macboard.keyboard.latin.voice.VoiceGestureStateMachine.State.IDLE) {
            setVoiceInputStatus(null, 0f, false)
            return
        }
        val justActivated = !isVoiceInputStatusActive
        isVoiceInputStatusActive = true
        voiceStatusOverlay.isVisible = true

        val colors = Settings.getValues().mColors
        val iconTint = colors.get(ColorType.KEY_ICON)
        val textColor = colors.get(ColorType.KEY_TEXT)
        voiceStatusText.setTextColor(textColor)
        voiceCancelBtn.imageTintList = android.content.res.ColorStateList.valueOf(iconTint)
        voiceSendBtn.imageTintList = android.content.res.ColorStateList.valueOf(iconTint)
        voiceTranscribingProgress.indeterminateTintList = android.content.res.ColorStateList.valueOf(iconTint)

        voiceCancelBtn.isVisible = true
        voiceCancelBtn.setOnClickListener { onCancel?.run() }

        val isRecording = state == com.macboard.keyboard.latin.voice.VoiceGestureStateMachine.State.RECORDING_PRESSING ||
            state == com.macboard.keyboard.latin.voice.VoiceGestureStateMachine.State.RECORDING_LOCKED
        if (isRecording) {
            voiceTranscribingProgress.isVisible = false
            voiceRecordingDot.isVisible = true
            startVoiceDotPulse()
            voiceStatusText.text = elapsedText
            voiceStatusText.contentDescription = elapsedText
            voiceWaveform.isVisible = true
            voiceWaveform.setAudioLevel(level)
            voiceWaveform.setListening(true)
            voiceSendBtn.isVisible = true
            voiceSendBtn.setOnClickListener { onSend?.run() }
        } else {
            // TRANSCRIBING
            stopVoiceDotPulse()
            voiceRecordingDot.isVisible = false
            voiceTranscribingProgress.isVisible = true
            voiceStatusText.text = transcribingLabel
            voiceStatusText.contentDescription = transcribingLabel
            voiceWaveform.isVisible = false
            voiceWaveform.setAudioLevel(0f)
            voiceWaveform.setListening(false)
            voiceSendBtn.isVisible = false
            voiceSendBtn.setOnClickListener(null)
        }

        if (justActivated) {
            setToolbarVisibility(false)
            toolbarExpandKey?.isVisible = false
        }
    }

    private fun startVoiceDotPulse() {
        if (voiceRecordingDot.background == null) {
            voiceRecordingDot.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFFE53935.toInt())
            }
        }
        if (voiceDotPulseAnimator?.isRunning == true) return
        voiceDotPulseAnimator = android.animation.ObjectAnimator.ofFloat(voiceRecordingDot, View.ALPHA, 1f, 0.25f).apply {
            duration = 600L
            repeatMode = android.animation.ValueAnimator.REVERSE
            repeatCount = android.animation.ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopVoiceDotPulse() {
        voiceDotPulseAnimator?.cancel()
        voiceDotPulseAnimator = null
        voiceRecordingDot.alpha = 1f
    }

    private fun populateToolbarKeys() {
        val colors = Settings.getValues().mColors
        val showsVoice = Settings.getValues().mShowsVoiceInputKey
        toolbar.removeAllViews()
        for (key in getEnabledToolbarKeys(context.prefs())) {
            val button = createToolbarKey(context, key)
            button.layoutParams = LinearLayout.LayoutParams(
                toolbarKeyLayoutParams.width,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            setupKey(button, colors)
            button.background = null
            button.foreground = null
            applyAlphabetIconTint(button, colors, isActiveVoice = key == ToolbarKey.VOICE && isVoiceActive)
            applySuggestionStripButtonIconSizing(button, iconSizeDp = INLINE_TOOLBAR_ICON_SIZE_DP)
            installVoiceTouchHandlingIfNeeded(button, key)
            updateToolbarButtonActivatedState(button)
            if (key == ToolbarKey.VOICE) {
                button.isVisible = showsVoice
            }
            toolbar.addView(button)
        }
    }

    private fun updateKeys() {
        val settingsValues = Settings.getValues()
        val shouldKeepExpanded = when (settingsValues.mToolbarMode) {
            ToolbarMode.TOOLBAR_KEYS -> !isVoiceInputStatusActive
            ToolbarMode.HIDDEN -> false
            else -> toolbarContainer.isVisible && !isVoiceInputStatusActive
        }
        toolbarExpandKey?.isVisible = false
        toolbarExpandKey?.setOnClickListener(null)
        populateToolbarKeys()
        updateLeftToolbarKey()
        updatePersistentToolbarKey()
        populatePinnedKeys()
        updateVoiceKey()
        toolbarContainer.isVisible = shouldKeepExpanded
        updateExpandArrowRotations(shouldKeepExpanded, animate = false)
        runCatching { KeyboardSwitcher.getInstance().setToolbarExpandedState(shouldKeepExpanded) }
        updateSuggestionContainersVisibility(!toolbarContainer.isVisible)
    }

    private fun shouldShowSuggestionContent(words: SuggestedWords = suggestedWords): Boolean {
        return !words.isEmpty && words.getWordCountToShow() > 0
    }

    private fun shouldPreferPinnedKeysOverPredictions(words: SuggestedWords = suggestedWords): Boolean {
        return words.mInputStyle == SuggestedWords.INPUT_STYLE_BEGINNING_OF_SENTENCE_PREDICTION
    }

    private fun updateSuggestionContainersVisibility(showSuggestions: Boolean) {
        updateOuterDividers()
        if (isVoiceInputStatusActive) {
            toolbarContainer.isVisible = false
            suggestionsStrip.isVisible = false
            pinnedKeys.isVisible = false
            return
        }
        if (toolbarContainer.isVisible) {
            suggestionsStrip.isVisible = false
            pinnedKeys.isVisible = false
            return
        }
        if (isPinnedToolbarDragActive) {
            suggestionsStrip.isVisible = false
            pinnedKeys.isVisible = true
            return
        }
        val hasPinnedKeys = slotsState.value.isNotEmpty()
        val toolbarMode = Settings.getValues().mToolbarMode
        val allowPinnedKeys = toolbarMode == ToolbarMode.EXPANDABLE || toolbarMode == ToolbarMode.TOOLBAR_KEYS
        val allowSuggestions = toolbarMode == ToolbarMode.EXPANDABLE || toolbarMode == ToolbarMode.SUGGESTION_STRIP
        val preferPinnedKeys = showSuggestions &&
                allowPinnedKeys &&
                hasPinnedKeys &&
                !isExternalSuggestionVisible &&
                shouldPreferPinnedKeysOverPredictions()
        val showSuggestionContent = showSuggestions && allowSuggestions &&
                !preferPinnedKeys &&
                (isExternalSuggestionVisible || shouldShowSuggestionContent())
        suggestionsStrip.isVisible = showSuggestionContent
        pinnedKeys.isVisible = showSuggestions && allowPinnedKeys && !showSuggestionContent && hasPinnedKeys
    }

    private fun populatePinnedKeys(
        previewSlots: List<Any>? = null,
    ) {
        val persistentKey = Settings.getValues().mPersistentToolbarKey
        val slots = previewSlots ?: getPinnedToolbarKeys(context.prefs(), persistentKey)
        slotsState.value = slots
    }

    private fun updatePersistentToolbarKey() {
        val settingsValues = Settings.getValues()
        val colors = settingsValues.mColors
        val key = settingsValues.mPersistentToolbarKey
        if (key == null) {
            persistentToolbarKey.tag = null
            persistentToolbarKey.contentDescription = null
            persistentToolbarKey.setImageDrawable(null)
            persistentToolbarKey.setOnTouchListener(null)
            persistentToolbarKey.isLongClickable = false
            persistentToolbarKey.rotation = 0f
            persistentToolbarKey.isVisible = false
            updateOuterDividers(colors)
            return
        }
        persistentToolbarKey.tag = key
        persistentToolbarKey.contentDescription = key.name.lowercase().getStringResourceOrName("", context)
        persistentToolbarKey.setImageDrawable(resolveToolbarKeyDrawable(key))
        setupKey(persistentToolbarKey, colors)
        applyOuterStripButtonStyle(persistentToolbarKey, colors, isActiveVoice = key == ToolbarKey.VOICE && isVoiceActive)
        installVoiceTouchHandlingIfNeeded(persistentToolbarKey, key)
        updateToolbarButtonActivatedState(persistentToolbarKey)
        applyExpandArrowRotation(persistentToolbarKey, key, isToolbarExpanded(), animate = false)
        persistentToolbarKey.isVisible = key != ToolbarKey.VOICE || settingsValues.mShowsVoiceInputKey
        updateOuterDividers(colors)
    }

    fun updateThemeColors(colors: Colors) {
        colors.setBackground(this, ColorType.STRIP_BACKGROUND)
        populateToolbarKeys()
        updateLeftToolbarKey()
        updatePersistentToolbarKey()
        updateOuterDividers(colors)
        colorsState.value = colors
        invalidate()
    }

    private fun onPinnedToolbarDrag(target: View, event: DragEvent): Boolean {
        val key = getToolbarKeyFromDragData(event.localState, event.clipData) ?: return false
        val dragState = event.localState as? ToolbarDragState
        val dragSource = dragState?.source ?: ToolbarDragSource.PINNED_ROW
        if (!canDropToolbarKeyInPinnedRow(key)) return false

        return when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                true
            }
            DragEvent.ACTION_DRAG_ENTERED, DragEvent.ACTION_DRAG_LOCATION -> {
                val index = pinnedDropIndexFromEvent(target, event, dragSource)
                if (index == null) {
                    clearPinnedDropPreview()
                } else {
                    showPinnedDropPreview(key, index, dragSource)
                }
                true
            }
            DragEvent.ACTION_DROP -> {
                if (pinnedDropPreviewIndex >= 0) {
                    val pinned = pinToolbarKeyAt(context.prefs(), key, pinnedDropPreviewIndex)
                    populatePinnedKeys(pinned)
                    AudioAndHapticFeedbackManager.getInstance().performHapticFeedback(this, HapticEvent.KEY_PRESS)
                }
                true
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                dragState?.sourceView?.visibility = VISIBLE
                clearPinnedDropPreview()
                true
            }
            else -> true
        }
    }

    private fun canDropToolbarKeyInPinnedRow(key: ToolbarKey): Boolean {
        val toolbarMode = Settings.getValues().mToolbarMode
        val pinnedRowEnabled = toolbarMode == ToolbarMode.EXPANDABLE || toolbarMode == ToolbarMode.TOOLBAR_KEYS
        return pinnedRowEnabled && key != ToolbarKey.CLOSE_HISTORY && key != Settings.getValues().mPersistentToolbarKey
    }

    private fun getSortedSlotBounds(): List<PinnedSlotBounds> {
        return pinnedSlotBounds.values.sortedBy { it.left }
    }

    private fun pinnedDropIndexFromEvent(target: View, event: DragEvent, source: ToolbarDragSource): Int? {
        val slots = getSortedSlotBounds()
        if (slots.isEmpty()) return if (source == ToolbarDragSource.ACCESS_POINT_MENU) 0 else null

        target.getLocationOnScreen(dragTargetScreenLocation)
        pinnedKeys.getLocationOnScreen(pinnedScreenLocation)
        val xInPinned = event.x + dragTargetScreenLocation[0] - pinnedScreenLocation[0]

        for (i in slots.indices) {
            val child = slots[i]
            if (xInPinned >= child.left && xInPinned <= child.right) {
                return visualIndexToPinnedIndex(i, slots.size)
            }
        }

        val physicalIndex = when {
            xInPinned < slots.first().left -> 0
            xInPinned > slots.last().right -> {
                if (slots.size >= MAX_PINNED_TOOLBAR_KEYS && source == ToolbarDragSource.ACCESS_POINT_MENU) return null
                slots.size
            }
            else -> {
                val gapIndex = slots.indexOfFirst { xInPinned < it.left }
                if (gapIndex >= 0) gapIndex else slots.size
            }
        }
        return visualIndexToPinnedIndex(physicalIndex, slots.size)
    }

    private fun showPinnedDropPreview(key: ToolbarKey, requestedIndex: Int, source: ToolbarDragSource) {
        if (pinnedDropPreviewKey == key
            && pinnedDropPreviewSource == source
            && pinnedDropPreviewRequestedIndex == requestedIndex
            && slotsState.value.isNotEmpty()
        ) {
            return
        }
        val current = getPinnedToolbarKeys(context.prefs(), Settings.getValues().mPersistentToolbarKey).toMutableList()
        val previewSlots = if (source == ToolbarDragSource.PINNED_ROW) {
            current.remove(key)
            current.toMutableList<Any>().apply {
                add(requestedIndex.coerceIn(0, size), PinnedDropPlaceholder)
            }.take(MAX_PINNED_TOOLBAR_KEYS)
        } else {
            current.remove(key)
            val slots = current.toMutableList<Any>()
            slots.add(requestedIndex.coerceIn(0, slots.size), PinnedDropPlaceholder)
            slots.take(MAX_PINNED_TOOLBAR_KEYS)
        }
        val previewIndex = previewSlots.indexOf(PinnedDropPlaceholder).coerceAtLeast(0)
        if (pinnedDropPreviewKey == key && pinnedDropPreviewIndex == previewIndex && slotsState.value.isNotEmpty()) {
            return
        }
        isPinnedToolbarDragActive = true
        pinnedDropPreviewKey = key
        pinnedDropPreviewSource = source
        pinnedDropPreviewRequestedIndex = requestedIndex
        pinnedDropPreviewIndex = previewIndex
        populatePinnedKeys(previewSlots)
        updateSuggestionContainersVisibility(true)
    }

    private fun pinnedSlotLayoutParams(width: Int): LinearLayout.LayoutParams {
        val stripHeight = resources.getDimensionPixelSize(R.dimen.config_main_suggestion_strip_height)
        val circleVisualSize = 36.dpToPx(resources) - 2 * 2.dpToPx(resources) // matches circle buttons: 36dp - 2dp inset each side = 32dp
        return LinearLayout.LayoutParams(width, circleVisualSize).apply {
            val verticalMargin = ((stripHeight - circleVisualSize) / 2).coerceAtLeast(0)
            topMargin = verticalMargin
            bottomMargin = verticalMargin
        }
    }

    private fun pinnedButtonWidth(slotCount: Int, availableWidthOverride: Int = 0): Int {
        val circleVisualSize = 36.dpToPx(resources) - 2 * 2.dpToPx(resources) // 32dp to match circle buttons
        val desiredWidth = (circleVisualSize * 1.58f).toInt()
        val availableWidth = availableWidthOverride.takeIf { it > 0 } ?: pinnedKeys.width.takeIf { it > 0 } ?: suggestionsMiddleContainer.width
        if (availableWidth <= 0) return desiredWidth
        val visibleSlotCount = slotCount.coerceIn(1, MAX_PINNED_TOOLBAR_KEYS)
        // Horizontal padding (4dp on each side) = 8dp. Spacing between visibleSlotCount items = (visibleSlotCount - 1) * 8dp.
        // Total spacing + padding = visibleSlotCount * 8dp!
        val spacingAndPadding = 8.dpToPx(resources) * visibleSlotCount
        val maxWidthForSlots = ((availableWidth - spacingAndPadding) / visibleSlotCount).coerceAtLeast(1)
        val minimumWidth = 32.dpToPx(resources).coerceAtMost(maxWidthForSlots)
        return desiredWidth.coerceAtMost(maxWidthForSlots).coerceAtLeast(minimumWidth)
    }

    private fun pinnedSpacerLayoutParams() =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)

    private fun createPinnedDropPlaceholder(colors: Colors): View {
        return View(context).apply {
            tag = PinnedDropPlaceholder
            background = createToolbarPillBackground(colors)
            alpha = 0.45f
        }
    }

    private fun pinnedSlotViews(): List<View> {
        pinnedSlotViewScratch.clear()
        for (i in 0 until pinnedKeys.childCount) {
            val child = pinnedKeys.getChildAt(i)
            if (child.tag is ToolbarKey || child.tag === PinnedDropPlaceholder) pinnedSlotViewScratch.add(child)
        }
        return pinnedSlotViewScratch
    }

    private fun visualIndexToPinnedIndex(physicalIndex: Int, slotCount: Int): Int {
        return if (pinnedKeys.layoutDirection == LAYOUT_DIRECTION_RTL) {
            (slotCount - physicalIndex).coerceIn(0, slotCount)
        } else {
            physicalIndex.coerceIn(0, slotCount)
        }
    }

    private fun clearPinnedDropPreview() {
        draggingKeyInComposeState.value = null
        if (!isPinnedToolbarDragActive && pinnedDropPreviewKey == null) {
            updateKeys()
            return
        }
        isPinnedToolbarDragActive = false
        pinnedDropPreviewKey = null
        pinnedDropPreviewSource = null
        pinnedDropPreviewRequestedIndex = -1
        pinnedDropPreviewIndex = -1
        updateKeys()
    }

    private fun startPinnedToolbarDrag(view: View, key: ToolbarKey) {
        val clipData = ClipData.newPlainText(TOOLBAR_DRAG_CLIP_LABEL, key.name)
        view.visibility = INVISIBLE
        view.startDragAndDropCompat(clipData, DragShadowBuilder(view), ToolbarDragState(key, ToolbarDragSource.PINNED_ROW, view))
    }

    private fun applyToolbarPillBackground(view: ImageButton, colors: Colors) {
        applySuggestionStripButtonIconSizing(view)
        view.background = createToolbarPillBackground(colors)
    }

    private fun applyOuterStripButtonStyle(view: ImageButton, colors: Colors, isActiveVoice: Boolean = false) {
        view.background = null
        view.foreground = null
        applyAlphabetIconTint(view, colors, isActiveVoice)
        applySuggestionStripButtonIconSizing(view, iconSizeDp = OUTER_STRIP_ICON_SIZE_DP)
    }

    private fun updateOuterDividers(colors: Colors = Settings.getValues().mColors) {
        val dividerColor = androidx.core.graphics.ColorUtils.setAlphaComponent(
            colors.get(ColorType.KEY_TEXT),
            OUTER_DIVIDER_ALPHA
        )
        val leftDrawable = (leftOuterDivider.background as? TaperedVerticalDividerDrawable)
            ?: TaperedVerticalDividerDrawable().also { leftOuterDivider.background = it }
        val rightDrawable = (rightOuterDivider.background as? TaperedVerticalDividerDrawable)
            ?: TaperedVerticalDividerDrawable().also { rightOuterDivider.background = it }
        leftDrawable.setColor(dividerColor)
        rightDrawable.setColor(dividerColor)
        leftOuterDivider.isVisible = !isVoiceInputStatusActive && accessPointTriggerBtn.isVisible
        rightOuterDivider.isVisible = !isVoiceInputStatusActive && persistentToolbarKey.isVisible
    }

    private fun applyAlphabetIconTint(view: ImageButton, colors: Colors, isActiveVoice: Boolean = false) {
        view.clearColorFilter()
        view.imageTintMode = PorterDuff.Mode.SRC_IN
        val tintColor = if (isActiveVoice) ACTIVE_VOICE_TINT else colors.get(ColorType.KEY_TEXT)
        view.imageTintList = ColorStateList.valueOf(tintColor)
    }

    private fun applySuggestionStripButtonIconSizing(view: ImageButton, iconSizeDp: Int = 20) {
        view.setMinimumWidth(0)
        view.setMinimumHeight(0)
        view.setPadding(0, 0, 0, 0)
        view.scaleType = android.widget.ImageView.ScaleType.CENTER
        val drawable = view.drawable ?: return
        val targetSizePx = iconSizeDp.dpToPx(resources)
        if (drawable is FixedSizeDrawable && drawable.intrinsicWidth == targetSizePx) return
        val baseDrawable = if (drawable is FixedSizeDrawable) drawable.wrapped else drawable
        val tint = view.imageTintList
        view.setImageDrawable(FixedSizeDrawable(baseDrawable.mutate(), targetSizePx))
        view.imageTintList = tint
    }

    private fun createToolbarPillBackground(colors: Colors): Drawable {
        val circleVisualSize = 36.dpToPx(resources) - 2 * 2.dpToPx(resources) // 32dp to match circle buttons
        val horizontalInset = 2.dpToPx(resources)
        val verticalInset = 0 // height is now controlled by layout params, no extra inset needed
        val cornerRadius = circleVisualSize / 2f
        val background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(KeyBackgroundUtils.fillColorFor(colors, ColorType.KEY_BACKGROUND))
            setCornerRadius(cornerRadius)
        }
        return InsetDrawable(background, horizontalInset, verticalInset, horizontalInset, verticalInset)
    }

    private fun setupKey(view: ImageButton, colors: Colors) {
        view.setOnClickListener(this)
        view.setOnLongClickListener(this)
        colors.setColor(view, ColorType.TOOL_BAR_KEY)
        colors.setBackground(view, ColorType.STRIP_BACKGROUND)
    }

    private fun resolveToolbarKeyDrawable(key: ToolbarKey): Drawable? =
        (KeyboardIconsSet.instance.getNewDrawable(key.name, context)
            ?: when (key) {
                ToolbarKey.TOOLBAR_EXPAND -> androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_toolbar_expand_arrow)
                ToolbarKey.VOICE -> androidx.core.content.ContextCompat.getDrawable(context, R.drawable.sym_keyboard_voice_rounded)
                ToolbarKey.EMOJI -> androidx.core.content.ContextCompat.getDrawable(context, R.drawable.sym_keyboard_smiley_rounded)
                else -> null
            })?.mutate()

    @SuppressLint("ClickableViewAccessibility")
    private fun installVoiceTouchHandlingIfNeeded(button: ImageButton, key: ToolbarKey?) {
        if (key != ToolbarKey.VOICE) {
            button.setOnTouchListener(null)
            button.isLongClickable = key != null
            return
        }
        button.isLongClickable = false
        var handledByDualMode = false
        button.setOnTouchListener { view, event ->
            val ime = getLatinIME() ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handledByDualMode = ime.onAiVoiceButtonDown()
                    if (handledByDualMode) {
                        AudioAndHapticFeedbackManager.getInstance()
                            .performHapticFeedback(view, HapticEvent.KEY_PRESS)
                    }
                    handledByDualMode
                }
                MotionEvent.ACTION_UP -> {
                    if (!handledByDualMode) return@setOnTouchListener false
                    handledByDualMode = false
                    ime.onAiVoiceButtonUp()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (!handledByDualMode) return@setOnTouchListener false
                    handledByDualMode = false
                    ime.onAiVoiceButtonCancel()
                    true
                }
                else -> handledByDualMode
            }
        }
    }

    private fun updateLeftToolbarKey() {
        val values = Settings.getValues()
        val colors = values.mColors
        val key = values.mLeftToolbarKey
        if (key == null) {
            accessPointTriggerBtn.tag = null
            accessPointTriggerBtn.contentDescription = null
            accessPointTriggerBtn.setImageDrawable(null)
            accessPointTriggerBtn.setOnTouchListener(null)
            accessPointTriggerBtn.isLongClickable = false
            accessPointTriggerBtn.rotation = 0f
            accessPointTriggerBtn.isVisible = false
            updateOuterDividers(colors)
            return
        }
        accessPointTriggerBtn.tag = key
        accessPointTriggerBtn.contentDescription = key.name.lowercase().getStringResourceOrName("", context)
        accessPointTriggerBtn.setImageDrawable(resolveToolbarKeyDrawable(key))
        setupKey(accessPointTriggerBtn, colors)
        applyOuterStripButtonStyle(accessPointTriggerBtn, colors, isActiveVoice = key == ToolbarKey.VOICE && isVoiceActive)
        installVoiceTouchHandlingIfNeeded(accessPointTriggerBtn, key)
        updateToolbarButtonActivatedState(accessPointTriggerBtn)
        applyExpandArrowRotation(accessPointTriggerBtn, key, isToolbarExpanded(), animate = false)
        accessPointTriggerBtn.isVisible = key != ToolbarKey.VOICE || values.mShowsVoiceInputKey
        updateOuterDividers(colors)
    }

    private fun updateExpandArrowRotations(expanded: Boolean, animate: Boolean) {
        applyExpandArrowRotation(accessPointTriggerBtn, accessPointTriggerBtn.tag as? ToolbarKey, expanded, animate)
        applyExpandArrowRotation(persistentToolbarKey, persistentToolbarKey.tag as? ToolbarKey, expanded, animate)
    }

    private fun applyExpandArrowRotation(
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
        val targetRotation = computeExpandArrowRotation(expanded)
        if (animate) {
            button.animate()
                .rotation(targetRotation)
                .setDuration(EXPAND_ARROW_FLIP_DURATION_MS)
                .setInterpolator(androidx.interpolator.view.animation.FastOutSlowInInterpolator())
                .start()
        } else {
            button.rotation = targetRotation
        }
    }

    companion object {
        @JvmField
        var DEBUG_SUGGESTIONS = false
        private const val DEBUG_INFO_TEXT_SIZE_IN_DIP = 6.5f
        private const val OUTER_STRIP_ICON_SIZE_DP = 25
        private const val INLINE_TOOLBAR_ICON_SIZE_DP = OUTER_STRIP_ICON_SIZE_DP
        private const val OUTER_DIVIDER_ALPHA = 72 // ~28% peak center opacity
        private const val ACTIVE_VOICE_TINT = 0xFFE53935.toInt()
        private const val EXPAND_ARROW_FLIP_DURATION_MS = 200L
        private val TAG = SuggestionStripView::class.java.simpleName
        private val PinnedDropPlaceholder = Any()

        @JvmStatic
        fun computeExpandArrowRotation(isExpanded: Boolean): Float = if (isExpanded) 180f else 0f
    }

    /**
     * Lightweight anti-aliased spindle divider: sharp 0px tips at top/bottom, reaching full
     * view width (~2dp) at vertical center with a subtle vertical alpha gradient into the strip.
     */
    private class TaperedVerticalDividerDrawable : Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            style = android.graphics.Paint.Style.FILL
        }
        private val path = android.graphics.Path()
        private var peakColor: Int = Color.TRANSPARENT

        fun setColor(color: Int) {
            if (peakColor == color) return
            peakColor = color
            updateGeometryAndShader(bounds)
            invalidateSelf()
        }

        override fun onBoundsChange(bounds: android.graphics.Rect) {
            super.onBoundsChange(bounds)
            updateGeometryAndShader(bounds)
        }

        private fun updateGeometryAndShader(b: android.graphics.Rect) {
            path.reset()
            val w = b.width().toFloat()
            val h = b.height().toFloat()
            if (w <= 0f || h <= 0f) {
                paint.shader = null
                return
            }
            val top = b.top.toFloat()
            val bottom = b.bottom.toFloat()
            val cx = b.exactCenterX()
            val cy = b.exactCenterY()

            // Quadratic Bezier with control points at cx ± w hits exact x = cx ± w/2 at t = 0.5 (y = cy),
            // giving full width w at the middle and smooth pointed 0px tips at top and bottom.
            path.moveTo(cx, top)
            path.quadTo(cx + w, cy, cx, bottom)
            path.quadTo(cx - w, cy, cx, top)
            path.close()

            val transparent = androidx.core.graphics.ColorUtils.setAlphaComponent(peakColor, 0)
            paint.shader = android.graphics.LinearGradient(
                cx, top, cx, bottom,
                intArrayOf(transparent, peakColor, peakColor, transparent),
                floatArrayOf(0f, 0.28f, 0.72f, 1f),
                android.graphics.Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            if (path.isEmpty) return
            canvas.drawPath(path, paint)
        }

        override fun setAlpha(alpha: Int) {
            paint.alpha = alpha
            invalidateSelf()
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            paint.colorFilter = colorFilter
            invalidateSelf()
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }

    private class FixedSizeDrawable(
        val wrapped: Drawable,
        private val size: Int
    ) : Drawable() {
        override fun draw(canvas: Canvas) {
            val currentBounds = bounds
            val left = currentBounds.left + (currentBounds.width() - size) / 2
            val top = currentBounds.top + (currentBounds.height() - size) / 2
            wrapped.setBounds(left, top, left + size, top + size)
            wrapped.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {
            wrapped.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            wrapped.colorFilter = colorFilter
        }

        override fun setTint(tintColor: Int) {
            wrapped.setTint(tintColor)
        }

        override fun setTintList(tint: ColorStateList?) {
            wrapped.setTintList(tint)
        }

        override fun setTintMode(tintMode: PorterDuff.Mode?) {
            wrapped.setTintMode(tintMode)
        }

        override fun isStateful(): Boolean = wrapped.isStateful

        override fun onStateChange(state: IntArray): Boolean = wrapped.setState(state)

        override fun getIntrinsicWidth(): Int = size

        override fun getIntrinsicHeight(): Int = size

        override fun mutate(): Drawable {
            wrapped.mutate()
            return this
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = wrapped.opacity
    }

    private class ButtonDragShadowBuilder(
        context: Context,
        val key: ToolbarKey
    ) : View.DragShadowBuilder() {
        private val icon = KeyboardIconsSet.instance.getNewDrawable(key.name, context)
        private val size = 34.dpToPx(context.resources)

        init {
            val colors = Settings.getValues().mColors
            icon?.mutate()?.setTint(colors.get(ColorType.KEY_TEXT))
        }

        override fun onProvideShadowMetrics(outShadowSize: android.graphics.Point, outShadowTouchPoint: android.graphics.Point) {
            outShadowSize.set(size, size)
            outShadowTouchPoint.set(size / 2, size / 2)
        }

        override fun onDrawShadow(canvas: android.graphics.Canvas) {
            icon?.let {
                it.setBounds(0, 0, size, size)
                it.draw(canvas)
            }
        }
    }

    private class ComposeLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateRegistryController = SavedStateRegistryController.create(this)
        private val store = ViewModelStore()

        init {
            savedStateRegistryController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }

        fun start() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun stop() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }

        fun destroy() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            store.clear()
        }

        override val lifecycle: Lifecycle
            get() = lifecycleRegistry

        override val savedStateRegistry: SavedStateRegistry
            get() = savedStateRegistryController.savedStateRegistry

        override val viewModelStore: ViewModelStore
            get() = store
    }
}
