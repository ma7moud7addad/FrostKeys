// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard.clipboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import androidx.core.view.isGone
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import coil.load
import com.macboard.keyboard.keyboard.KeyboardTheme
import com.macboard.keyboard.keyboard.KeyboardTypeface
import com.macboard.keyboard.latin.ClipboardHistoryEntry
import com.macboard.keyboard.latin.ClipboardHistoryManager
import com.macboard.keyboard.latin.R
import com.macboard.keyboard.latin.common.ColorType
import com.macboard.keyboard.latin.common.KeyBackgroundUtils
import com.macboard.keyboard.latin.settings.Settings
import java.util.Locale

class ClipboardAdapter(
    val clipboardLayoutParams: ClipboardLayoutParams,
    val keyEventListener: OnKeyEventListener,
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    var clipboardHistoryManager: ClipboardHistoryManager? = null

    var pinnedIconResId = 0
    var itemBackgroundId = 0
    var itemTypeFace: Typeface? = null
    var itemTextColor = 0
    var itemTextSize = 0f
    var activeFilter: ClipboardFilter = ClipboardFilter.ALL

    private var displayItems: List<ClipboardListItem> = emptyList()

    companion object {
        const val VIEW_TYPE_TEXT = 0
        const val VIEW_TYPE_IMAGE = 1
        const val VIEW_TYPE_HEADER = 2
        private const val ROUNDED_ENTRY_RADIUS_DP = 18f
        private const val DEFAULT_IMAGE_RADIUS_DP = 8f
        private const val HEADER_TEXT_SIZE_SP = 14.5f
        private const val HEADER_HORIZONTAL_PADDING_DP = 10f
        private const val HEADER_FIRST_TOP_PADDING_DP = 5f
        private const val HEADER_SECTION_TOP_PADDING_DP = 12f
        private const val HEADER_BOTTOM_PADDING_DP = 5f
    }

    @SuppressLint("NotifyDataSetChanged")
    fun rebuildItems(context: Context, useDiff: Boolean = true) {
        val manager = clipboardHistoryManager
        val rawEntries = if (manager == null) {
            emptyList()
        } else {
            val count = manager.getHistorySize()
            ArrayList<ClipboardHistoryEntry>(count).apply {
                for (i in 0 until count) {
                    manager.getHistoryEntry(i)?.let { add(it) }
                }
            }
        }
        val labels = ClipboardSectionLabels(
            pinned = context.getString(R.string.clipboard_section_pinned),
            today = context.getString(R.string.clipboard_section_today),
            yesterday = context.getString(R.string.clipboard_section_yesterday),
        )
        val locale = context.resources.configuration.locales.let { locales ->
            if (!locales.isEmpty) locales[0] else Locale.getDefault()
        }
        val newItems = ClipboardSectionGrouper.buildItems(
            entries = rawEntries,
            labels = labels,
            filter = activeFilter,
            locale = locale,
        )
        if (!useDiff || displayItems.isEmpty() && newItems.isEmpty()) {
            displayItems = newItems
            notifyDataSetChanged()
            return
        }
        val oldItems = displayItems
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size
            override fun getNewListSize(): Int = newItems.size

            override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean =
                oldItems[oldItemPosition].stableId == newItems[newItemPosition].stableId

            override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
                val oldItem = oldItems[oldItemPosition]
                val newItem = newItems[newItemPosition]
                return when {
                    oldItem is ClipboardListItem.Header && newItem is ClipboardListItem.Header ->
                        oldItem.title == newItem.title && oldItem.isFirst == newItem.isFirst
                    oldItem is ClipboardListItem.Entry && newItem is ClipboardListItem.Entry ->
                        oldItem.entry.id == newItem.entry.id &&
                            oldItem.entry.isPinned == newItem.entry.isPinned &&
                            oldItem.entry.timeStamp == newItem.entry.timeStamp &&
                            oldItem.entry.text == newItem.entry.text
                    else -> false
                }
            }
        })
        displayItems = newItems
        diff.dispatchUpdatesTo(this)
    }

    fun clearItems() {
        displayItems = emptyList()
    }

    fun getDisplayItem(adapterPosition: Int): ClipboardListItem? =
        displayItems.getOrNull(adapterPosition)

    fun findAdapterPositionForEntryId(entryId: Long): Int =
        displayItems.indexOfFirst { it is ClipboardListItem.Entry && it.entry.id == entryId }

    fun findAdapterPositionForManagerIndex(managerIndex: Int): Int =
        displayItems.indexOfFirst { it is ClipboardListItem.Entry && it.managerIndex == managerIndex }

    override fun getItemViewType(position: Int): Int {
        return when (val item = displayItems.getOrNull(position)) {
            is ClipboardListItem.Header -> VIEW_TYPE_HEADER
            is ClipboardListItem.Entry -> {
                val imageClip = ClipboardHistoryManager.decodeImageHistoryClip(item.entry.text)
                if (imageClip != null) VIEW_TYPE_IMAGE else VIEW_TYPE_TEXT
            }
            null -> VIEW_TYPE_TEXT
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        if (viewType == VIEW_TYPE_HEADER) {
            val headerView = TextView(parent.context).apply {
                layoutParams = StaggeredGridLayoutManager.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    isFullSpan = true
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, HEADER_TEXT_SIZE_SP)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                maxLines = 1
                background = null
                isClickable = false
                isFocusable = false
                isLongClickable = false
                isHapticFeedbackEnabled = false
                isSoundEffectsEnabled = false
            }
            return HeaderViewHolder(headerView)
        }
        val layoutId = if (viewType == VIEW_TYPE_IMAGE) {
            R.layout.clipboard_entry_image_key
        } else {
            R.layout.clipboard_entry_key
        }
        val view = LayoutInflater.from(parent.context)
            .inflate(layoutId, parent, false)
        return ViewHolder(parent, view)
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = displayItems.getOrNull(position)) {
            is ClipboardListItem.Header -> (holder as? HeaderViewHolder)?.bind(item)
            is ClipboardListItem.Entry -> (holder as? ViewHolder)?.setContent(item.entry)
            null -> Unit
        }
    }

    override fun getItemCount(): Int = displayItems.size

    inner class HeaderViewHolder(
        private val headerView: TextView,
    ) : RecyclerView.ViewHolder(headerView) {

        fun bind(item: ClipboardListItem.Header) {
            val lp = headerView.layoutParams
            if (lp is StaggeredGridLayoutManager.LayoutParams) {
                lp.isFullSpan = true
                lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                headerView.layoutParams = lp
            }
            val density = headerView.resources.displayMetrics.density
            val hPad = (HEADER_HORIZONTAL_PADDING_DP * density).toInt()
            val topPad = ((if (item.isFirst) HEADER_FIRST_TOP_PADDING_DP else HEADER_SECTION_TOP_PADDING_DP) * density).toInt()
            val bottomPad = (HEADER_BOTTOM_PADDING_DP * density).toInt()
            headerView.setPaddingRelative(hPad, topPad, hPad, bottomPad)

            val colors = Settings.getValues().mColors
            headerView.setTextColor(colors.get(ColorType.KEY_TEXT))
            headerView.text = item.title
            KeyboardTypeface.applyToTextView(headerView, item.title, Typeface.DEFAULT_BOLD)
        }
    }

    inner class ViewHolder(
        val parent: ViewGroup,
        view: View,
    ) : RecyclerView.ViewHolder(view), View.OnClickListener, View.OnTouchListener, View.OnLongClickListener {

        private val pinnedIconView: ImageView
        private val imageView: ImageView
        private val contentView: TextView?

        init {
            view.apply {
                setOnClickListener(this@ViewHolder)
                setOnTouchListener(this@ViewHolder)
                setOnLongClickListener(this@ViewHolder)
                setBackgroundResource(itemBackgroundId)
                isHapticFeedbackEnabled = false
            }
            val colors = Settings.getValues().mColors
            val usesRoundedCards = colors.themeStyle == KeyboardTheme.STYLE_ROUNDED
            if (usesRoundedCards) {
                view.background = createRoundedClipboardEntryBackground(view)
            } else {
                colors.setBackground(view, ColorType.KEY_BACKGROUND)
            }
            pinnedIconView = view.findViewById<ImageView>(R.id.clipboard_entry_pinned_icon).apply {
                visibility = View.GONE
                setImageResource(pinnedIconResId)
            }
            imageView = view.findViewById(R.id.clipboard_entry_image)
            configureImagePreviewCorners(usesRoundedCards)
            contentView = view.findViewById<TextView>(R.id.clipboard_entry_content)?.apply {
                KeyboardTypeface.applyToTextView(this, null, itemTypeFace ?: Typeface.DEFAULT)
                setTextColor(itemTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, itemTextSize)
            }
            clipboardLayoutParams.setItemProperties(view)
            colors.setColor(pinnedIconView, ColorType.CLIPBOARD_PIN)
        }

        private fun createRoundedClipboardEntryBackground(view: View): StateListDrawable {
            val colors = Settings.getValues().mColors
            val normalColor = KeyBackgroundUtils.fillColorFor(colors, ColorType.KEY_BACKGROUND)
            val pressedColor = pressedEntryColor(colors.get(ColorType.KEY_BACKGROUND))
            val radius = ROUNDED_ENTRY_RADIUS_DP * view.resources.displayMetrics.density
            return StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), roundedRectDrawable(pressedColor, radius))
                addState(intArrayOf(android.R.attr.state_selected), roundedRectDrawable(pressedColor, radius))
                addState(intArrayOf(), roundedRectDrawable(normalColor, radius))
            }
        }

        private fun roundedRectDrawable(color: Int, radius: Float) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radius
            setColor(color)
        }

        private fun pressedEntryColor(normalColor: Int): Int {
            val base = if (ColorUtils.calculateLuminance(normalColor) < 0.5) Color.WHITE else Color.BLACK
            return ColorUtils.blendARGB(normalColor, base, 0.10f)
        }

        private fun configureImagePreviewCorners(usesRoundedCards: Boolean) {
            val density = imageView.resources.displayMetrics.density
            val radius = if (usesRoundedCards) {
                val margin = (imageView.layoutParams as? ViewGroup.MarginLayoutParams)?.leftMargin ?: 0
                ROUNDED_ENTRY_RADIUS_DP * density - margin
            } else {
                DEFAULT_IMAGE_RADIUS_DP * density
            }.coerceAtLeast(0f)
            imageView.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radius)
                }
            }
            imageView.clipToOutline = true
        }

        fun setContent(historyEntry: ClipboardHistoryEntry?) {
            itemView.tag = historyEntry?.id
            val imageClip = historyEntry?.text?.let { ClipboardHistoryManager.decodeImageHistoryClip(it) }

            // Adjust StaggeredGridLayoutManager parameters so entry cards stay in one column.
            val lp = itemView.layoutParams
            if (lp is StaggeredGridLayoutManager.LayoutParams) {
                lp.isFullSpan = false
            }

            if (imageClip != null) {
                imageView.isGone = false
                imageView.load(imageClip.uri)
                contentView?.text = imageClip.label
                contentView?.let { KeyboardTypeface.applyToTextView(it, imageClip.label, itemTypeFace ?: Typeface.DEFAULT) }

                // Enforce perfectly square dimension
                if (parent.width > 0) {
                    val layoutManager = (parent as? RecyclerView)?.layoutManager
                    val spanCount = when (layoutManager) {
                        is StaggeredGridLayoutManager -> layoutManager.spanCount
                        else -> 2
                    }
                    val itemWidth = (parent.width - parent.paddingLeft - parent.paddingRight) / spanCount
                    if (lp != null) {
                        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                        lp.height = itemWidth
                        itemView.layoutParams = lp
                    }
                } else {
                    if (lp != null) {
                        lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                        lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                        itemView.layoutParams = lp
                    }
                }
            } else {
                imageView.isGone = true
                imageView.setImageDrawable(null)
                val text = historyEntry?.text?.take(1000) // truncate displayed text for performance reasons
                contentView?.text = text
                contentView?.let { KeyboardTypeface.applyToTextView(it, text, itemTypeFace ?: Typeface.DEFAULT) }

                // Reset text items back to standard wrap_content height
                if (lp != null) {
                    lp.width = ViewGroup.LayoutParams.MATCH_PARENT
                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    itemView.layoutParams = lp
                }
            }
            pinnedIconView.visibility = if (historyEntry?.isPinned == true) View.VISIBLE else View.GONE
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(view: View, event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                (view.tag as? Long)?.let { keyEventListener.onKeyDown(it) }
            }
            return false
        }

        override fun onClick(view: View) {
            (view.tag as? Long)?.let { keyEventListener.onKeyUp(it) }
        }

        override fun onLongClick(view: View): Boolean {
            (view.tag as? Long)?.let { clipboardHistoryManager?.toggleClipPinned(it) }
            return true
        }
    }
}
