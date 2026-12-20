package com.chiku.ssccglpyq

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.chiku.ssccglpyq.databinding.ItemOmrRowBinding

/**
 * CheckState: 0 = Unchecked, 1 = Right (+marks), 2 = Wrong (-penalty)
 */
data class OmrRowState(
    var selected: Int = 0, // 0=none, 1..4
    var reviewed: Boolean = false,
    var checkState: Int = 0
)

class OmrAdapter(
    val totalQuestions: Int,
    private val onChanged: () -> Unit
) : RecyclerView.Adapter<OmrAdapter.Holder>() {

    val rows: MutableList<OmrRowState> = MutableList(totalQuestions) { OmrRowState() }
    var scoreMode: Boolean = false
        set(value) {
            field = value
            notifyDataSetChanged()
        }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val b = ItemOmrRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(b)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(position)
    }

    override fun getItemCount(): Int = rows.size

    fun resetAll() {
        for (r in rows) {
            r.selected = 0
            r.reviewed = false
            r.checkState = 0
        }
        notifyDataSetChanged()
        onChanged()
    }

    fun exportJson(): String {
        val arr = org.json.JSONArray()
        rows.forEachIndexed { idx, r ->
            if (r.selected != 0 || r.reviewed || r.checkState != 0) {
                arr.put(org.json.JSONObject().apply {
                    put("q", idx)
                    put("s", r.selected)
                    put("r", r.reviewed)
                    put("c", r.checkState)
                })
            }
        }
        return arr.toString()
    }

    fun importJson(raw: String?) {
        if (raw.isNullOrBlank()) return
        try {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val idx = o.optInt("q", -1)
                if (idx in rows.indices) {
                    rows[idx].selected = o.optInt("s", 0).coerceIn(0, 4)
                    rows[idx].reviewed = o.optBoolean("r", false)
                    rows[idx].checkState = o.optInt("c", 0).coerceIn(0, 2)
                }
            }
            notifyDataSetChanged()
        } catch (_: Exception) {
        }
    }

    inner class Holder(private val b: ItemOmrRowBinding) : RecyclerView.ViewHolder(b.root) {
        fun bind(pos: Int) {
            val ctx = b.root.context
            val row = rows[pos]
            b.tvQNum.text = "Q${pos + 1}"

            val optViews = listOf(b.opt1, b.opt2, b.opt3, b.opt4)
            optViews.forEachIndexed { idx, tv ->
                val optNum = idx + 1
                val isSel = row.selected == optNum
                applyBubbleStyle(tv, isSel, row.checkState)
                tv.setOnClickListener {
                    row.selected = if (row.selected == optNum) 0 else optNum
                    if (row.selected == 0) row.checkState = 0
                    notifyItemChanged(pos)
                    onChanged()
                }
            }

            if (row.reviewed) {
                b.btnReview.setBackgroundColor(ContextCompat.getColor(ctx, R.color.purple_review_bg))
                b.btnReview.setTextColor(ContextCompat.getColor(ctx, R.color.purple_review))
            } else {
                b.btnReview.setBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_muted))
                b.btnReview.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
            }
            b.btnReview.setOnClickListener {
                row.reviewed = !row.reviewed
                notifyItemChanged(pos)
                onChanged()
            }

            b.btnCheck.visibility = if (scoreMode && row.selected > 0) View.VISIBLE else View.GONE
            when (row.checkState) {
                1 -> {
                    b.btnCheck.text = "✓ Right"
                    b.btnCheck.setBackgroundColor(ContextCompat.getColor(ctx, R.color.ok_green_bg))
                    b.btnCheck.setTextColor(ContextCompat.getColor(ctx, R.color.ok_green))
                }
                2 -> {
                    b.btnCheck.text = "✗ Wrong"
                    b.btnCheck.setBackgroundColor(ContextCompat.getColor(ctx, R.color.red_wrong_bg))
                    b.btnCheck.setTextColor(ContextCompat.getColor(ctx, R.color.red_wrong))
                }
                else -> {
                    b.btnCheck.text = "Tap ✓/✗"
                    b.btnCheck.setBackgroundColor(ContextCompat.getColor(ctx, R.color.chip_bg))
                    b.btnCheck.setTextColor(ContextCompat.getColor(ctx, R.color.chip_text))
                }
            }
            b.btnCheck.setOnClickListener {
                row.checkState = (row.checkState + 1) % 3
                notifyItemChanged(pos)
                onChanged()
            }
        }

        private fun applyBubbleStyle(tv: TextView, selected: Boolean, checkState: Int) {
            val ctx = tv.context
            if (!selected) {
                tv.setBackgroundColor(ContextCompat.getColor(ctx, R.color.surface_muted))
                tv.setTextColor(ContextCompat.getColor(ctx, R.color.text_primary))
                return
            }
            val (bgRes, fgRes) = when (checkState) {
                1 -> Pair(R.color.ok_green, android.R.color.white)
                2 -> Pair(R.color.red_wrong, android.R.color.white)
                else -> Pair(R.color.primary, android.R.color.white)
            }
            tv.setBackgroundColor(ContextCompat.getColor(ctx, bgRes))
            tv.setTextColor(ContextCompat.getColor(ctx, fgRes))
        }
    }
}
