package com.chiku.ssccglpyq

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import com.chiku.ssccglpyq.databinding.ActivityMainBinding
import com.google.android.material.chip.Chip

class DownloadsController(
    private val context: Context,
    private val b: ActivityMainBinding,
    private val onOpenPaper: (PaperItem) -> Unit,
    private val onStorageChanged: () -> Unit
) {
    private var allPapers: List<PaperItem> = emptyList()
    private var selectedTarget = "2026"
    private lateinit var offlineAdapter: OfflineFileAdapter

    private val batchListener: (BatchState) -> Unit = { st ->
        renderBatchState(st)
        refreshStorageAndList()
        onStorageChanged()
    }

    fun init() {
        offlineAdapter = OfflineFileAdapter(
            onOpen = onOpenPaper,
            onDelete = { item ->
                if (item.localFile(context).delete()) {
                    Toast.makeText(context, "Deleted: ${item.title}", Toast.LENGTH_SHORT).show()
                    refreshStorageAndList()
                    updateTargetPreview()
                    onStorageChanged()
                }
            }
        )
        b.rvOfflineFiles.layoutManager = LinearLayoutManager(context)
        b.rvOfflineFiles.adapter = offlineAdapter

        b.btnBatchStart.setOnClickListener {
            val pool = papersForSelectedTarget()
            val added = BatchDownloadManager.startBatch(context, pool)
            if (added > 0) {
                Toast.makeText(context, "$added PDFs download queue me add kiye gaye", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Sabhi PDFs pehle se offline hain ✓", Toast.LENGTH_SHORT).show()
            }
        }
        b.btnBatchPause.setOnClickListener { BatchDownloadManager.togglePause() }
        b.btnBatchCancel.setOnClickListener { BatchDownloadManager.cancelAll() }
        b.btnClearAllCache.setOnClickListener { confirmClearAll() }

        BatchDownloadManager.addListener(batchListener)
    }

    fun setPapers(papers: List<PaperItem>) {
        allPapers = papers
        buildTargetChips()
        refreshStorageAndList()
        updateTargetPreview()
    }

    fun refresh() {
        refreshStorageAndList()
        updateTargetPreview()
    }

    private fun buildTargetChips() {
        val years = allPapers.map { it.cycle }.distinct()
        val targets = years + listOf("ALL_TIER_2", "BOOKMARKED")
        if (selectedTarget !in targets && years.isNotEmpty()) {
            selectedTarget = years.first()
        }
        b.cgBatchTarget.removeAllViews()
        targets.forEach { tgt ->
            val label = when (tgt) {
                "ALL_TIER_2" -> "All Tier 2"
                "BOOKMARKED" -> "Bookmarked"
                else -> "CGL $tgt"
            }
            val chip = Chip(context).apply {
                id = View.generateViewId()
                text = label
                isCheckable = true
                isChecked = tgt == selectedTarget
                setOnClickListener {
                    selectedTarget = tgt
                    updateTargetPreview()
                }
            }
            b.cgBatchTarget.addView(chip)
        }
    }

    private fun papersForSelectedTarget(): List<PaperItem> = when (selectedTarget) {
        "ALL_TIER_2" -> allPapers.filter { it.tier.contains("2") }
        "BOOKMARKED" -> allPapers.filter { UserPrefs.isBookmarked(context, it.id) }
        else -> allPapers.filter { it.cycle == selectedTarget }
    }

    private fun updateTargetPreview() {
        val pool = papersForSelectedTarget()
        val pending = pool.filter { !it.isDownloaded(context) }
        val pendingMb = pending.sumOf { it.sizeMb }
        b.tvBatchPreview.text = if (pool.isEmpty()) {
            "Is target me koi paper nahi hai."
        } else if (pending.isEmpty()) {
            "✓ All ${pool.size} PDFs pehle se offline saved hain!"
        } else {
            String.format("%d total • %d pending download (~%.1f MB)", pool.size, pending.size, pendingMb)
        }
    }

    private fun renderBatchState(st: BatchState) {
        b.tvBatchStatus.text = st.statusLine
        b.pbBatch.progress = if (st.totalInBatch > 0) {
            val base = (st.completedInBatch * 100) / st.totalInBatch
            val curSlice = st.currentPercent / st.totalInBatch
            (base + curSlice).coerceIn(0, 100)
        } else {
            0
        }
        b.btnBatchPause.visibility = if (st.isRunning) View.VISIBLE else View.GONE
        b.btnBatchCancel.visibility = if (st.isRunning) View.VISIBLE else View.GONE
        b.btnBatchPause.text = if (st.isPaused) "▶ Resume" else "⏸ Pause"
    }

    private fun refreshStorageAndList() {
        val (cnt, mb) = BatchDownloadManager.offlineStorageInfo(context)
        b.tvStorageSummary.text = String.format("Offline Storage: %d PDFs • %.1f MB used", cnt, mb)
        val offlineList = allPapers.filter { it.isDownloaded(context) }
        offlineAdapter.submitList(offlineList)
        b.tvNoOffline.visibility = if (offlineList.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun confirmClearAll() {
        val (cnt, mb) = BatchDownloadManager.offlineStorageInfo(context)
        if (cnt == 0) {
            Toast.makeText(context, "Koi offline PDF saved nahi hai", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(context)
            .setTitle("Clear All Offline PDFs?")
            .setMessage(String.format("%d offline PDFs (%.1f MB) delete ho jayenge. Server par sab safe rahega.", cnt, mb))
            .setPositiveButton("Delete All") { _, _ ->
                val deleted = BatchDownloadManager.clearAllOffline(context)
                Toast.makeText(context, "$deleted offline files cleared", Toast.LENGTH_SHORT).show()
                refresh()
                onStorageChanged()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun destroy() {
        BatchDownloadManager.removeListener(batchListener)
    }
}
