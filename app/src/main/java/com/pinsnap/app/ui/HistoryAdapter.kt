package com.pinsnap.app.ui

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.pinsnap.app.data.HistoryItem
import com.pinsnap.app.databinding.ItemHistoryBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HistoryAdapter(
    private val onItemClick: (HistoryItem) -> Unit,
    private val onSelectionChanged: (selectionMode: Boolean, selectedCount: Int) -> Unit
) : RecyclerView.Adapter<HistoryAdapter.VH>() {

    private var items: List<HistoryItem> = emptyList()
    private val selectedPaths = LinkedHashSet<String>()
    var isSelectionMode: Boolean = false
        private set

    private val timeFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    fun submitList(newItems: List<HistoryItem>) {
        items = newItems
        val validPaths = items.mapTo(HashSet()) { it.file.absolutePath }
        selectedPaths.retainAll(validPaths)
        if (items.isEmpty() && isSelectionMode) {
            isSelectionMode = false
        }
        notifyDataSetChanged()
        onSelectionChanged(isSelectionMode, selectedPaths.size)
    }

    fun enterSelectionMode(initialSelect: HistoryItem? = null) {
        if (items.isEmpty()) return
        isSelectionMode = true
        if (initialSelect != null) {
            selectedPaths.add(initialSelect.file.absolutePath)
        }
        notifyDataSetChanged()
        onSelectionChanged(isSelectionMode, selectedPaths.size)
    }

    fun exitSelectionMode() {
        isSelectionMode = false
        selectedPaths.clear()
        notifyDataSetChanged()
        onSelectionChanged(false, 0)
    }

    fun toggleSelectAll() {
        if (items.isEmpty()) return
        if (selectedPaths.size == items.size) {
            selectedPaths.clear()
        } else {
            selectedPaths.clear()
            items.forEach { selectedPaths.add(it.file.absolutePath) }
        }
        notifyDataSetChanged()
        onSelectionChanged(isSelectionMode, selectedPaths.size)
    }

    fun isAllSelected(): Boolean = items.isNotEmpty() && selectedPaths.size == items.size

    fun getSelectedFiles(): List<File> =
        items.filter { selectedPaths.contains(it.file.absolutePath) }.map { it.file }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemHistoryBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val density = holder.binding.root.resources.displayMetrics.density
        holder.binding.tvTime.text = timeFmt.format(Date(item.lastModified))

        // Downsampled thumbnail decode so scrolling 100 items stays buttery smooth
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(item.file.absolutePath, opts)
        val maxDim = maxOf(opts.outWidth, opts.outHeight).coerceAtLeast(1)
        val sample = (maxDim / 320).coerceAtLeast(1)
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val thumb = BitmapFactory.decodeFile(item.file.absolutePath, decodeOpts)
        holder.binding.ivThumb.setImageBitmap(thumb)

        val isSelected = isSelectionMode && selectedPaths.contains(item.file.absolutePath)
        holder.binding.vSelectedScrim.visibility = if (isSelected) View.VISIBLE else View.GONE
        holder.binding.tvSelectBadge.visibility = if (isSelectionMode) View.VISIBLE else View.GONE

        if (isSelectionMode) {
            holder.binding.tvSelectBadge.text = if (isSelected) "✓" else ""
            holder.binding.tvSelectBadge.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (isSelected) {
                    setColor(Color.parseColor("#2563EB"))
                    setStroke((1.5f * density).toInt(), Color.WHITE)
                } else {
                    setColor(Color.argb(120, 15, 23, 42))
                    setStroke((1.5f * density).toInt(), Color.argb(220, 255, 255, 255))
                }
            }
        }

        holder.binding.cardThumb.strokeWidth = ((if (isSelected) 2.6f else 1f) * density).toInt()
        holder.binding.cardThumb.strokeColor = if (isSelected) {
            Color.parseColor("#2563EB")
        } else {
            Color.parseColor("#E5EAF2")
        }

        holder.binding.root.setOnClickListener {
            if (isSelectionMode) {
                val path = item.file.absolutePath
                if (selectedPaths.contains(path)) {
                    selectedPaths.remove(path)
                } else {
                    selectedPaths.add(path)
                }
                notifyItemChanged(holder.bindingAdapterPosition)
                onSelectionChanged(isSelectionMode, selectedPaths.size)
            } else {
                onItemClick(item)
            }
        }

        holder.binding.root.setOnLongClickListener {
            if (!isSelectionMode) {
                enterSelectionMode(initialSelect = item)
                true
            } else {
                false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(val binding: ItemHistoryBinding) : RecyclerView.ViewHolder(binding.root)
}
