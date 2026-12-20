package com.chiku.ssccglpyq

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.chiku.ssccglpyq.databinding.ItemPaperBinding

class PaperAdapter(
    private val onOpen: (PaperItem) -> Unit,
    private val onBookmark: (PaperItem, Int) -> Unit,
    private val onSolved: (PaperItem, Int) -> Unit,
    private val onDeleteLocal: (PaperItem, Int) -> Unit
) : RecyclerView.Adapter<PaperAdapter.Holder>() {

    private var items: List<PaperItem> = emptyList()

    fun submitList(newItems: List<PaperItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemPaperBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(private val b: ItemPaperBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: PaperItem, pos: Int) {
            val ctx = b.root.context
            val downloaded = item.isDownloaded(ctx)
            val bookmarked = UserPrefs.isBookmarked(ctx, item.id)
            val solved = UserPrefs.isSolved(ctx, item.id)

            b.tvBadgeYear.text = item.cycle
            b.tvBadgeTier.text = item.tier
            if (item.tier.contains("2")) {
                b.tvBadgeTier.setBackgroundColor(ContextCompat.getColor(ctx, R.color.tier2_bg))
                b.tvBadgeTier.setTextColor(ContextCompat.getColor(ctx, R.color.tier2_text))
            } else {
                b.tvBadgeTier.setBackgroundColor(ContextCompat.getColor(ctx, R.color.chip_bg))
                b.tvBadgeTier.setTextColor(ContextCompat.getColor(ctx, R.color.chip_text))
            }

            b.tvBadgeStatus.visibility = if (downloaded) View.VISIBLE else View.GONE
            b.btnDeleteLocal.visibility = if (downloaded) View.VISIBLE else View.GONE

            val metaParts = mutableListOf<String>()
            if (item.pages > 0) metaParts.add("${item.pages}p")
            if (item.sizeMb > 0.0) metaParts.add(String.format("%.1f MB", item.sizeMb))
            b.tvMeta.text = metaParts.joinToString(" • ")

            b.tvTitle.text = item.title
            b.btnOpen.text = if (downloaded) "Open Offline" else "Download & Open"
            b.btnBookmark.text = if (bookmarked) "★ Saved" else "☆ Save"
            b.btnSolved.text = if (solved) "✓ Done" else "○ Done"

            b.root.setOnClickListener { onOpen(item) }
            b.btnOpen.setOnClickListener { onOpen(item) }
            b.btnBookmark.setOnClickListener { onBookmark(item, pos) }
            b.btnSolved.setOnClickListener { onSolved(item, pos) }
            b.btnDeleteLocal.setOnClickListener { onDeleteLocal(item, pos) }
        }
    }
}
