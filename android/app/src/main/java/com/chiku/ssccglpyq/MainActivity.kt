package com.chiku.ssccglpyq

import android.app.AlertDialog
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
    private var selectedSubject = "All"
    private var sortMode = 0 // 0=Newest, 1=Oldest, 2=Smallest MB, 3=Most Pages
    private var searchQuery = ""

    private lateinit var adapter: PaperAdapter
    private lateinit var quizController: QuizController
    private lateinit var downloadsController: DownloadsController
    private lateinit var dashboardController: DashboardController

    override fun onCreate(savedInstanceState: Bundle?) {
        UserPrefs.applyTheme(this)
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        setupHeaderActions()
        setupPapersTab()
        setupBottomTabs()

        quizController = QuizController(this, b, bgExecutor) {
            dashboardController.render(allPapers)
        }
        downloadsController = DownloadsController(
            context = this,
            b = b,
            onOpenPaper = { item -> launchViewer(item, openOmr = false) },
            onStorageChanged = {
                adapter.notifyDataSetChanged()
                updateStats()
                if (selectedFilter == "Offline") applyFilters()
                dashboardController.render(allPapers)
            }
        )
        dashboardController = DashboardController(this, b)

        quizController.init()
        downloadsController.init()
        loadInitial()
    }

    private fun setupHeaderActions() {
        updateThemeButtonText()
        b.btnTheme.setOnClickListener {
            UserPrefs.cycleThemeMode(this)
            updateThemeButtonText()
            recreate()
        }
        b.btnSort.setOnClickListener {
            val labels = arrayOf("Newest (2026→2018)", "Oldest (2018→2026)", "Smallest File (MB)", "Most Pages")
            AlertDialog.Builder(this)
                .setTitle("Sort Papers By")
                .setSingleChoiceItems(labels, sortMode) { dlg, which ->
                    sortMode = which
                    b.btnSort.text = when (which) {
                        1 -> "⇅ Oldest"
                        2 -> "⇅ Small"
                        3 -> "⇅ Pages"
                        else -> "⇅ Newest"
                    }
                    applyFilters()
                    dlg.dismiss()
                }
                .show()
        }
    }

    private fun updateThemeButtonText() {
        b.btnTheme.text = when (UserPrefs.getThemeMode(this)) {
            UserPrefs.THEME_LIGHT -> "☀ Light"
            UserPrefs.THEME_DARK -> "🌙 Dark"
            else -> "🌓 Auto"
        }
    }

    private fun setupPapersTab() {
        adapter = PaperAdapter(
            onOpen = { item, openOmr -> launchViewer(item, openOmr) },
            onBookmark = { item, pos ->
                UserPrefs.toggleBookmark(this, item.id)
                adapter.notifyItemChanged(pos)
                if (selectedFilter == "Bookmarked") applyFilters()
                downloadsController.refresh()
                dashboardController.render(allPapers)
            },
            onSolved = { item, pos ->
                UserPrefs.toggleSolved(this, item.id)
                adapter.notifyItemChanged(pos)
                updateStats()
                dashboardController.render(allPapers)
            },
            onDeleteLocal = { item, pos ->
                if (item.localFile(this).delete()) {
                    Toast.makeText(this, "Offline copy deleted", Toast.LENGTH_SHORT).show()
                    adapter.notifyItemChanged(pos)
                    updateStats()
                    downloadsController.refresh()
                    if (selectedFilter == "Offline") applyFilters()
                    dashboardController.render(allPapers)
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
            selectedFilter = when (checkedIds.firstOrNull()) {
                R.id.chipTier1 -> "Tier 1"
                R.id.chipTier2 -> "Tier 2"
                R.id.chipOfficial -> "Official"
                R.id.chipMemory -> "Memory-Based"
                R.id.chipPractice -> "Practice"
                R.id.chipOffline -> "Offline"
                R.id.chipBookmarks -> "Bookmarked"
                else -> "All"
            }
            applyFilters()
        }

        b.cgSubjects.setOnCheckedStateChangeListener { _, checkedIds ->
            selectedSubject = when (checkedIds.firstOrNull()) {
                R.id.subMaths -> "Maths Only"
                R.id.subStats -> "Statistics"
                R.id.subFinance -> "Finance & AAO"
                R.id.subMainsComputer -> "Mains Paper-I (+Computer)"
                else -> "All"
            }
            applyFilters()
        }

        b.swipeRefresh.setOnRefreshListener {
            syncFromServer(showToast = true)
            quizController.syncFromServer(showToast = false)
        }
    }

    private fun setupBottomTabs() {
        b.bottomNav.setOnItemSelectedListener { item ->
            b.panelPapers.visibility = if (item.itemId == R.id.nav_papers) View.VISIBLE else View.GONE
            b.panelQuiz.visibility = if (item.itemId == R.id.nav_quiz) View.VISIBLE else View.GONE
            b.panelDownloads.visibility = if (item.itemId == R.id.nav_downloads) View.VISIBLE else View.GONE
            b.panelDashboard.visibility = if (item.itemId == R.id.nav_dashboard) View.VISIBLE else View.GONE

            when (item.itemId) {
                R.id.nav_quiz -> quizController.refreshSetupInfo()
                R.id.nav_downloads -> downloadsController.refresh()
                R.id.nav_dashboard -> dashboardController.render(allPapers)
            }
            true
        }
    }

    private fun launchViewer(item: PaperItem, openOmr: Boolean) {
        val i = Intent(this, PdfViewerActivity::class.java).apply {
            putExtra(PdfViewerActivity.EXTRA_ID, item.id)
            putExtra(PdfViewerActivity.EXTRA_TITLE, "${item.cycle} • ${item.title}")
            putExtra(PdfViewerActivity.EXTRA_SERVER_URL, item.serverUrl)
            putExtra(PdfViewerActivity.EXTRA_FALLBACK_URL, item.fallbackUrl)
            putExtra(PdfViewerActivity.EXTRA_DEFAULT_MINUTES, item.defaultMinutes())
            putExtra(PdfViewerActivity.EXTRA_DEFAULT_QS, item.expectedQuestionCount())
            putExtra(PdfViewerActivity.EXTRA_TIER, item.tier)
            putExtra(PdfViewerActivity.EXTRA_OPEN_OMR, openOmr)
        }
        startActivity(i)
    }

    override fun onResume() {
        super.onResume()
        adapter.notifyDataSetChanged()
        updateStats()
        downloadsController.refresh()
        dashboardController.render(allPapers)
    }

    private fun loadInitial() {
        allPapers = CatalogRepository.loadLocalCatalog(this)
        buildYearChips()
        applyFilters()
        updateStats()
        downloadsController.setPapers(allPapers)
        dashboardController.render(allPapers)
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
                    downloadsController.setPapers(allPapers)
                    dashboardController.render(allPapers)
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
                "Official" -> p.category.equals("Official", ignoreCase = true)
                "Memory-Based" -> p.category.equals("Memory-Based", ignoreCase = true)
                "Practice" -> p.category.equals("Practice", ignoreCase = true)
                "Offline" -> p.isDownloaded(this)
                "Bookmarked" -> UserPrefs.isBookmarked(this, p.id)
                else -> true
            }
            val matchSub = selectedSubject == "All" || p.subject == selectedSubject
            val matchSearch = searchQuery.isEmpty() ||
                "${p.cycle} ${p.tier} ${p.category} ${p.subject} ${p.title} ${p.type} ${p.source}".lowercase().contains(searchQuery)
            matchYear && matchFilter && matchSub && matchSearch
        }

        val sorted = when (sortMode) {
            1 -> filtered.reversed()
            2 -> filtered.sortedBy { if (it.sizeMb > 0) it.sizeMb else 999.0 }
            3 -> filtered.sortedByDescending { it.pages }
            else -> filtered
        }

        adapter.submitList(sorted)
        b.tvEmpty.visibility = if (sorted.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun updateStats() {
        val offlineCount = allPapers.count { it.isDownloaded(this) }
        val solvedCount = allPapers.count { UserPrefs.isSolved(this, it.id) }
        b.tvStats.text = "${allPapers.size} Papers • $offlineCount Offline • $solvedCount Done"
    }

    override fun onDestroy() {
        super.onDestroy()
        downloadsController.destroy()
        bgExecutor.shutdownNow()
    }
}
