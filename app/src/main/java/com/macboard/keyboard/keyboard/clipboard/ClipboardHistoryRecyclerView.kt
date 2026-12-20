// SPDX-License-Identifier: GPL-3.0-only

package com.macboard.keyboard.keyboard.clipboard

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.macboard.keyboard.latin.ClipboardHistoryEntry
import com.macboard.keyboard.latin.ClipboardHistoryManager
import androidx.core.view.isVisible
import androidx.core.view.isInvisible

class ClipboardHistoryRecyclerView @JvmOverloads constructor(
        context: Context,
        attrs: AttributeSet? = null,
        defStyleAttr: Int = 0
) : RecyclerView(context, attrs, defStyleAttr) {

    interface OnClipDismissListener {
        fun onClipDismissed(entry: ClipboardHistoryEntry, originalPosition: Int)
    }

    var clipDismissListener: OnClipDismissListener? = null
    var placeholderView: View? = null
    val historyManager: ClipboardHistoryManager? get() = (adapter as? ClipboardAdapter?)?.clipboardHistoryManager
    @Suppress("unused")
    private val touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT) {
        override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: ViewHolder): Int {
            if (viewHolder.itemViewType == ClipboardAdapter.VIEW_TYPE_HEADER) {
                return makeMovementFlags(0, 0)
            }
            return super.getMovementFlags(recyclerView, viewHolder)
        }

        override fun onMove(recyclerView: RecyclerView, viewHolder: ViewHolder, target: ViewHolder) = false

        override fun getSwipeDirs(recyclerView: RecyclerView, viewHolder: ViewHolder): Int {
            if (viewHolder.itemViewType == ClipboardAdapter.VIEW_TYPE_HEADER) return 0
            val clipboardAdapter = adapter as? ClipboardAdapter ?: return 0
            val item = clipboardAdapter.getDisplayItem(viewHolder.absoluteAdapterPosition)
                as? ClipboardListItem.Entry ?: return 0
            if (item.entry.isPinned || historyManager?.canRemove(item.managerIndex) == false) {
                return 0 // block swipe for pinned items
            }
            return super.getSwipeDirs(recyclerView, viewHolder)
        }

        override fun onSwiped(viewHolder: ViewHolder, dir: Int) {
            val clipboardAdapter = adapter as? ClipboardAdapter ?: return
            val item = clipboardAdapter.getDisplayItem(viewHolder.absoluteAdapterPosition)
                as? ClipboardListItem.Entry ?: return
            historyManager?.removeEntry(item.managerIndex)
            clipboardAdapter.rebuildItems(context)
            clipDismissListener?.onClipDismissed(item.entry, item.managerIndex)
        }
    }).attachToRecyclerView(this)

    private val adapterDataObserver: AdapterDataObserver = object : AdapterDataObserver() {
        override fun onChanged() {
            checkAdapterContentChange()
        }

        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) {
            checkAdapterContentChange()
        }

        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) {
            checkAdapterContentChange()
        }

        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) {
            checkAdapterContentChange()
        }
    }

    private fun checkAdapterContentChange() {
        if (placeholderView == null) return
        val adapterIsEmpty = adapter == null || adapter?.itemCount == 0
        if (isVisible && adapterIsEmpty) {
            placeholderView!!.visibility = VISIBLE
            visibility = INVISIBLE
        } else if (isInvisible && !adapterIsEmpty) {
            placeholderView!!.visibility = INVISIBLE
            visibility = VISIBLE
        }
    }

    override fun setAdapter(adapter: Adapter<*>?) {
        this.adapter?.unregisterAdapterDataObserver(adapterDataObserver)
        super.setAdapter(adapter)
        checkAdapterContentChange()
        adapter?.registerAdapterDataObserver(adapterDataObserver)
    }

}
