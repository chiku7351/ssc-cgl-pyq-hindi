package com.chiku.ssccglpyq

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.chiku.ssccglpyq.databinding.ActivityMainBinding
import com.google.android.material.chip.Chip
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var b: ActivityMainBinding
    private val bgExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var allPapers: List<PaperItem> = emptyList()
    private var selectedYear = "All"
    private var selectedFilter = "All"
    private var searchQuery = ""

    private lateinit var adapter: PaperAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        adapter = PaperAdapter(
            onOpen = { item ->
                val i = Intent(this, PdfViewerActivity::class.java).apply {
                    putExtra(PdfViewerActivity.EXTRA_ID, item.id)
                    putExtra(PdfViewerActivity.EXTRA_TITLE, "${item.cycle} • ${item.title}")
                    putExtra(PdfViewerActivity.EXTRA_SERVER_URL, item.serverUrl)
                    putExtra(PdfViewerActivity.EXTRA_FALLBACK_URL, item.fallbackUrl)
                }
                startActivity(i)
            },
            onBookmark = { item, pos ->
                UserPrefs.toggleBookmark(this, item.id)
                adapter.notifyItemChanged(pos)
                if (selectedFilter == "Bookmarked") applyFilters()
            },
            onSolved = { item, pos ->
                UserPrefs.toggleSolved(this, item.id)
                adapter.notifyItemChanged(pos)
                updateStats()
            },
            onDeleteLocal = { item, pos ->
                if (item.localFile(this).delete()) {
                    Toast.makeText(this, "Offline copy deleted", Toast.LENGTH_SHORT).show()
                    adapter.notifyItemChanged(pos)
                    updateStats()
                    if (selectedFilter == "Offline") applyFilters()
                }
            }
        )

        b.rvPapers.layoutManager = LinearLayoutManager(this)
        b.rvPapers.adapter = adapter

        b.etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim()?.lowercase() ?: ""
                applyFilters()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        b.cgFilters.setOnCheckedStateChangeListener { _, checkedIds ->
            val cid = checkedIds.firstOrNull()
            selectedFilter = when (cid) {
                R.id.chipTier1 -> "Tier 1"
                R.id.chipTier2 -> "Tier 2"
                R.id.chipOffline -> "Offline"
                R.id.chipBookmarks -> "Bookmarked"
                else -> "All"
            }
            applyFilters()
        }

        b.swipeRefresh.setOnRefreshListener { syncFromServer(showToast = true) }

        loadInitial()
    }

    override fun onResume() {
        super.onResume()
        adapter.notifyDataSetChanged()
        updateStats()
    }

    private fun loadInitial() {
        allPapers = CatalogRepository.loadLocalCatalog(this)
        buildYearChips()
        applyFilters()
        updateStats()
        syncFromServer(showToast = false)
    }

    private fun syncFromServer(showToast: Boolean) {
        bgExecutor.execute {
            val remote = CatalogRepository.fetchRemoteCatalog(this)
            mainHandler.post {
                b.swipeRefresh.isRefreshing = false
                if (remote != null) {
                    allPapers = remote
                    buildYearChips()
                    applyFilters()
                    updateStats()
                    if (showToast) {
                        Toast.makeText(this, "Server synced: ${remote.size} PDFs", Toast.LENGTH_SHORT).show()
                    }
                } else if (showToast) {
                    Toast.makeText(this, "Offline mode (server unreachable)", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun buildYearChips() {
        val years = listOf("All") + allPapers.map { it.cycle }.distinct()
        b.cgYears.removeAllViews()
        years.forEachIndexed { idx, year ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = if (year == "All") "Sabhi" else year
                isCheckable = true
                isChecked = (year == selectedYear) || (idx == 0 && selectedYear == "All")
                setOnClickListener {
                    selectedYear = year
                    applyFilters()
                }
            }
            b.cgYears.addView(chip)
        }
    }

    private fun applyFilters() {
        val filtered = allPapers.filter { p ->
            val matchYear = selectedYear == "All" || p.cycle == selectedYear
            val matchFilter = when (selectedFilter) {
                "Tier 1" -> p.tier.equals("Tier 1", ignoreCase = true)
                "Tier 2" -> p.tier.equals("Tier 2", ignoreCase = true)
                "Offline" -> p.isDownloaded(this)
                "Bookmarked" -> UserPrefs.isBookmarked(this, p.id)
                else -> true
            }
            val matchSearch = searchQuery.isEmpty() ||
                "${p.cycle} ${p.tier} ${p.title} ${p.type}".lowercase().contains(searchQuery)
            matchYear && matchFilter && matchSearch
        }
        adapter.submitList(filtered)
        b.tvEmpty.visibility = if (filtered.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateStats() {
        val offlineCount = allPapers.count { it.isDownloaded(this) }
        val solvedCount = allPapers.count { UserPrefs.isSolved(this, it.id) }
        b.tvStats.text = "${allPapers.size} Papers • $offlineCount Offline • $solvedCount Done"
    }

    override fun onDestroy() {
        super.onDestroy()
        bgExecutor.shutdownNow()
    }
}
