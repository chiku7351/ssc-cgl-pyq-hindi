package com.chiku.ssccglpyq

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.chiku.ssccglpyq.databinding.ItemOfflineFileBinding

class OfflineFileAdapter(
    private val onOpen: (PaperItem) -> Unit,
    private val onDelete: (PaperItem) -> Unit
) : RecyclerView.Adapter<OfflineFileAdapter.Holder>() {

    private var items: List<PaperItem> = emptyList()

    fun submitList(newItems: List<PaperItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val b = ItemOfflineFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(b)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(private val b: ItemOfflineFileBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(item: PaperItem) {
            val f = item.localFile(b.root.context)
            val mb = if (f.exists()) f.length() / 1_000_000.0 else item.sizeMb
            b.tvOfflineTitle.text = "${item.cycle} ${item.tier} • ${item.title}"
            b.tvOfflineMeta.text = String.format("Offline ✓ • %.1f MB • %s", mb, item.subject)
            b.btnOfflineOpen.setOnClickListener { onOpen(item) }
            b.root.setOnClickListener { onOpen(item) }
            b.btnOfflineDel.setOnClickListener { onDelete(item) }
        }
    }
}
