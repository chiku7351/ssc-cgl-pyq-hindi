package com.chiku.ssccglpyq

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.text.InputType
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chiku.ssccglpyq.databinding.ActivityPdfViewerBinding
import com.chiku.ssccglpyq.databinding.ItemPdfPageBinding
import java.io.File
import java.util.concurrent.Executors

class PdfViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_FALLBACK_URL = "fallback_url"
        const val EXTRA_DEFAULT_MINUTES = "default_minutes"
        const val EXTRA_DEFAULT_QS = "default_qs"
        const val EXTRA_OPEN_OMR = "open_omr"
        const val EXTRA_TIER = "tier"

        private val NIGHT_INVERT_FILTER = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    private lateinit var b: ActivityPdfViewerBinding
    private lateinit var paperId: String
    private lateinit var paperTitle: String
    private lateinit var serverUrl: String
    private lateinit var fallbackUrl: String
    private lateinit var localFile: File
    private var defaultMinutes = 60
    private var defaultQuestions = 100
    private var tierLabel = "Tier 1"

    private val netExecutor = Executors.newSingleThreadExecutor()
    private val renderExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private var fileDescriptor: ParcelFileDescriptor? = null
    private var pdfRenderer: PdfRenderer? = null
    private val renderLock = Any()

    private val bitmapCache = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.byteCount
    }

    private var totalPages = 0
    private var currentPageZero = 0
    private var isSeeking = false
    private var pdfNightMode = false
    private var layoutManager: LinearLayoutManager? = null
    private var pageAdapter: PdfPageAdapter? = null

    private lateinit var omrAdapter: OmrAdapter
    private var omrVisible = false

    private var timerTotalMillis = 60L * 60L * 1000L
    private var timerRemainingMillis = timerTotalMillis
    private var timerRunning = false
    private var countDownTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        UserPrefs.applyTheme(this)
        super.onCreate(savedInstanceState)
        b = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(b.root)

        paperId = intent.getStringExtra(EXTRA_ID) ?: "paper"
        paperTitle = intent.getStringExtra(EXTRA_TITLE) ?: "SSC CGL Paper"
        serverUrl = intent.getStringExtra(EXTRA_SERVER_URL) ?: ""
        fallbackUrl = intent.getStringExtra(EXTRA_FALLBACK_URL) ?: serverUrl
        defaultMinutes = intent.getIntExtra(EXTRA_DEFAULT_MINUTES, 60).coerceAtLeast(15)
        defaultQuestions = intent.getIntExtra(EXTRA_DEFAULT_QS, 100).coerceIn(25, 200)
        tierLabel = intent.getStringExtra(EXTRA_TIER) ?: "Tier 1"
        omrVisible = intent.getBooleanExtra(EXTRA_OPEN_OMR, false)

        timerTotalMillis = defaultMinutes * 60L * 1000L
        timerRemainingMillis = timerTotalMillis

        val dir = File(filesDir, "pdfs")
        if (!dir.exists()) dir.mkdirs()
        localFile = File(dir, "$paperId.pdf")

        pdfNightMode = UserPrefs.isPdfNightMode(this)

        b.tvPdfTitle.text = paperTitle
        b.btnBack.setOnClickListener { finish() }
        b.btnExternal.setOnClickListener { openExternal() }
        b.btnSharePdf.setOnClickListener { sharePdf() }
        b.btnRetry.setOnClickListener { startLoad() }
        b.btnJumpPage.setOnClickListener { showPageJumpDialog() }
        b.boxTitleJump.setOnClickListener { showPageJumpDialog() }
        b.btnNightPdf.setOnClickListener { toggleNightPdf() }
        b.btnMarkSolved.setOnClickListener { toggleSolvedButton() }
        b.tvTimerPill.setOnClickListener { showTimerDialog() }
        b.btnOmrToggle.setOnClickListener { toggleOmrPanel() }

        setupOmr()
        refreshNightButton()
        refreshSolvedButton()
        updateTimerLabel()

        if (omrVisible) {
            b.omrPanel.visibility = View.VISIBLE
            startTimer()
        }

        startLoad()
    }

    private fun setupOmr() {
        omrAdapter = OmrAdapter(defaultQuestions) {
            updateOmrSummary()
            UserPrefs.saveOmrDraft(this, paperId, omrAdapter.exportJson())
        }
        omrAdapter.importJson(UserPrefs.getOmrDraft(this, paperId))
        b.rvOmr.layoutManager = LinearLayoutManager(this)
        b.rvOmr.adapter = omrAdapter
        updateOmrSummary()

        b.btnOmrEval.setOnClickListener {
            omrAdapter.scoreMode = !omrAdapter.scoreMode
            b.btnOmrEval.text = if (omrAdapter.scoreMode) "Bubble Mode" else "Score Mode"
            updateOmrSummary()
        }
        b.btnOmrReset.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear OMR Sheet?")
                .setMessage("Sabhi marked bubbles aur review flags clear ho jayenge.")
                .setPositiveButton("Clear") { _, _ ->
                    omrAdapter.resetAll()
                    UserPrefs.clearOmrDraft(this, paperId)
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        b.btnOmrSave.setOnClickListener { saveOmrAttemptDialog() }
    }

    private fun updateOmrSummary() {
        val rows = omrAdapter.rows
        val attempted = rows.count { it.selected > 0 }
        val reviewed = rows.count { it.reviewed }
        if (omrAdapter.scoreMode) {
            val right = rows.count { it.checkState == 1 }
            val wrong = rows.count { it.checkState == 2 }
            val posMark = if (tierLabel.contains("2")) 3.0 else 2.0
            val negMark = if (tierLabel.contains("2")) 1.0 else 0.5
            val score = right * posMark - wrong * negMark
            b.tvOmrSummary.text = String.format("✓%d  ✗%d  • Score: %.1f", right, wrong, score)
        } else {
            b.tvOmrSummary.text = "Attempted: $attempted/${omrAdapter.totalQuestions} • ★ $reviewed"
        }
    }

    private fun saveOmrAttemptDialog() {
        val rows = omrAdapter.rows
        val attempted = rows.count { it.selected > 0 }
        val right = rows.count { it.checkState == 1 }
        val wrong = rows.count { it.checkState == 2 }
        val elapsedSec = ((timerTotalMillis - timerRemainingMillis).coerceAtLeast(0L) / 1000L).toInt()
        val mins = elapsedSec / 60
        val secs = elapsedSec % 60
        val posMark = if (tierLabel.contains("2")) 3.0 else 2.0
        val negMark = if (tierLabel.contains("2")) 1.0 else 0.5
        val score = right * posMark - wrong * negMark

        val msg = "Attempted: $attempted / ${omrAdapter.totalQuestions}\n" +
            "Verified Right: $right • Wrong: $wrong\n" +
            "Estimated Score: ${String.format("%.1f", score)}\n" +
            "Time Used: ${mins}m ${secs}s\n\n" +
            (if (right == 0 && wrong == 0 && attempted > 0) "Tip: Pehle 'Score Mode' se answer check kar sakte hain, ya seedhe Save kar dein." else "Ise Dashboard Attempt History me save karein?")

        AlertDialog.Builder(this)
            .setTitle("Save OMR Mock Result")
            .setMessage(msg)
            .setPositiveButton("Save Attempt") { _, _ ->
                UserPrefs.saveOmrAttempt(
                    this,
                    OmrAttempt(
                        paperId = paperId,
                        paperTitle = paperTitle,
                        totalQuestions = omrAdapter.totalQuestions,
                        attempted = attempted,
                        markedCorrect = right,
                        markedWrong = wrong,
                        elapsedSeconds = elapsedSec,
                        timestampLabel = UserPrefs.nowLabel()
                    )
                )
                UserPrefs.markSolved(this, paperId)
                refreshSolvedButton()
                pauseTimer()
                Toast.makeText(this, "Mock attempt Dashboard me save ho gaya ✓", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun toggleOmrPanel() {
        omrVisible = !omrVisible
        b.omrPanel.visibility = if (omrVisible) View.VISIBLE else View.GONE
        b.btnOmrToggle.text = if (omrVisible) "Hide OMR" else "OMR"
        if (omrVisible && !timerRunning && timerRemainingMillis == timerTotalMillis) {
            startTimer()
        }
    }

    private fun showTimerDialog() {
        val opts = if (timerRunning) {
            arrayOf("Pause Timer", "Reset (${defaultMinutes} min)", "Tier 1 Preset (60 min)", "Tier 2 Preset (135 min)")
        } else {
            arrayOf("Start / Resume Timer", "Reset (${defaultMinutes} min)", "Tier 1 Preset (60 min)", "Tier 2 Preset (135 min)")
        }
        AlertDialog.Builder(this)
            .setTitle("Exam Countdown Timer")
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> if (timerRunning) pauseTimer() else startTimer()
                    1 -> resetTimer(defaultMinutes)
                    2 -> resetTimer(60)
                    3 -> resetTimer(135)
                }
            }
            .show()
    }

    private fun startTimer() {
        if (timerRunning || timerRemainingMillis <= 0L) return
        timerRunning = true
        countDownTimer?.cancel()
        countDownTimer = object : CountDownTimer(timerRemainingMillis, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                timerRemainingMillis = millisUntilFinished
                updateTimerLabel()
            }

            override fun onFinish() {
                timerRemainingMillis = 0L
                timerRunning = false
                updateTimerLabel()
                Toast.makeText(this@PdfViewerActivity, "Time Up! OMR submit / evaluate karein.", Toast.LENGTH_LONG).show()
            }
        }.start()
    }

    private fun pauseTimer() {
        timerRunning = false
        countDownTimer?.cancel()
        updateTimerLabel()
    }

    private fun resetTimer(minutes: Int) {
        pauseTimer()
        timerTotalMillis = minutes * 60L * 1000L
        timerRemainingMillis = timerTotalMillis
        updateTimerLabel()
    }

    private fun updateTimerLabel() {
        val totalSec = (timerRemainingMillis / 1000L).toInt()
        val m = totalSec / 60
        val s = totalSec % 60
        val icon = if (timerRunning) "⏱" else "⏸"
        b.tvTimerPill.text = String.format("%s %02d:%02d", icon, m, s)
        val color = if (m < 5) R.color.red_wrong else R.color.primary
        b.tvTimerPill.setTextColor(ContextCompat.getColor(this, color))
    }

    private fun toggleNightPdf() {
        pdfNightMode = !pdfNightMode
        UserPrefs.setPdfNightMode(this, pdfNightMode)
        refreshNightButton()
        pageAdapter?.notifyDataSetChanged()
    }

    private fun refreshNightButton() {
        b.btnNightPdf.text = if (pdfNightMode) "☀ Day PDF" else "🌒 Night"
        b.rvPages.setBackgroundColor(if (pdfNightMode) Color.BLACK else Color.parseColor("#CBD5E1"))
    }

    private fun toggleSolvedButton() {
        UserPrefs.toggleSolved(this, paperId)
        refreshSolvedButton()
    }

    private fun refreshSolvedButton() {
        val done = UserPrefs.isSolved(this, paperId)
        b.btnMarkSolved.text = if (done) "✓ Done" else "○ Mark Done"
    }

    private fun showPageJumpDialog() {
        if (totalPages <= 1) return
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            hint = "1 se $totalPages"
            setText((currentPageZero + 1).toString())
            selectAll()
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("Go to Page (1 - $totalPages)")
            .setView(input)
            .setPositiveButton("Go") { _, _ ->
                val p = input.text.toString().toIntOrNull()
                if (p != null && p in 1..totalPages) {
                    val zero = p - 1
                    layoutManager?.scrollToPositionWithOffset(zero, 0)
                    b.seekPages.progress = zero
                    updatePageIndicator(zero)
                } else {
                    Toast.makeText(this, "Valid page number daalein (1-$totalPages)", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startLoad() {
        if (localFile.exists() && localFile.length() > 1024L) {
            openRenderer()
            return
        }
        b.loadingBox.visibility = View.VISIBLE
        b.rvPages.visibility = View.GONE
        b.bottomBar.visibility = View.GONE
        b.btnRetry.visibility = View.GONE
        b.progressBar.progress = 0
        b.tvDownloadMsg.text = "Server se PDF download ho raha hai..."

        netExecutor.execute {
            try {
                PdfDownloader.downloadAtomic(
                    urls = listOf(serverUrl, fallbackUrl),
                    target = localFile,
                    onProgress = { pct, readBytes, totalBytes ->
                        val mbDone = readBytes / 1_000_000.0
                        val mbTot = totalBytes / 1_000_000.0
                        mainHandler.post {
                            if (!isFinishing && !isDestroyed) {
                                b.progressBar.progress = pct
                                b.tvDownloadMsg.text = String.format("Downloading... %.1f / %.1f MB (%d%%)", mbDone, mbTot, pct)
                            }
                        }
                    }
                )
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) openRenderer()
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (!isFinishing && !isDestroyed) {
                        b.tvDownloadMsg.text = "Download nahi ho paya: ${e.message ?: "Network error"}"
                        b.tvPageStatus.text = "Failed"
                        b.btnRetry.visibility = View.VISIBLE
                    }
                }
            }
        }
    }

    private fun openRenderer() {
        try {
            synchronized(renderLock) {
                fileDescriptor = ParcelFileDescriptor.open(localFile, ParcelFileDescriptor.MODE_READ_ONLY)
                pdfRenderer = PdfRenderer(fileDescriptor!!)
                totalPages = pdfRenderer!!.pageCount
            }
        } catch (e: Exception) {
            b.loadingBox.visibility = View.VISIBLE
            b.tvDownloadMsg.text = "Built-in viewer mein khul nahi saka (${e.message}). Upar 'External ↗' button dabayein."
            b.btnRetry.visibility = View.VISIBLE
            return
        }

        b.loadingBox.visibility = View.GONE
        b.rvPages.visibility = View.VISIBLE
        b.bottomBar.visibility = if (totalPages > 1) View.VISIBLE else View.GONE

        val lm = LinearLayoutManager(this)
        layoutManager = lm
        val pa = PdfPageAdapter()
        pageAdapter = pa
        b.rvPages.layoutManager = lm
        b.rvPages.adapter = pa

        val savedPage = UserPrefs.getLastPage(this, paperId).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        if (savedPage > 0) lm.scrollToPosition(savedPage)
        updatePageIndicator(savedPage)

        b.seekPages.max = (totalPages - 1).coerceAtLeast(0)
        b.seekPages.progress = savedPage
        b.seekPages.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    lm.scrollToPositionWithOffset(progress, 0)
                    updatePageIndicator(progress)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { isSeeking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) { isSeeking = false }
        })

        b.rvPages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val first = lm.findFirstVisibleItemPosition()
                if (first >= 0) {
                    updatePageIndicator(first)
                    if (!isSeeking) b.seekPages.progress = first
                    UserPrefs.setLastPage(this@PdfViewerActivity, paperId, first)
                }
            }
        })
    }

    private fun updatePageIndicator(zeroBased: Int) {
        currentPageZero = zeroBased
        b.tvPageStatus.text = "Page ${zeroBased + 1} / $totalPages (tap to jump)"
    }

    private fun sharePdf() {
        if (!localFile.exists()) {
            Toast.makeText(this, "Pehle PDF download hone dein", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", localFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, paperTitle)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Share PDF"))
        } catch (_: Exception) {
            Toast.makeText(this, "Share sheet open nahi ho saki", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openExternal() {
        if (!localFile.exists()) {
            Toast.makeText(this, "Pehle PDF download hone dein", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val uri = FileProvider.getUriForFile(this, "${packageName}.fileprovider", localFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Open PDF with"))
        } catch (_: Exception) {
            Toast.makeText(this, "Koi external PDF viewer app nahi mila", Toast.LENGTH_SHORT).show()
        }
    }

    inner class PdfPageAdapter : RecyclerView.Adapter<PdfPageAdapter.PageHolder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PageHolder {
            val binding = ItemPdfPageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
            return PageHolder(binding)
        }

        override fun onBindViewHolder(holder: PageHolder, position: Int) {
            holder.bind(position)
        }

        override fun getItemCount(): Int = totalPages

        inner class PageHolder(private val pb: ItemPdfPageBinding) : RecyclerView.ViewHolder(pb.root) {
            var boundPos = -1

            fun bind(position: Int) {
                boundPos = position
                pb.tvPageLabel.text = "Page ${position + 1} of $totalPages"
                pb.ivPage.colorFilter = if (pdfNightMode) NIGHT_INVERT_FILTER else null
                val cached = bitmapCache.get(position)
                if (cached != null && !cached.isRecycled) {
                    pb.ivPage.minimumHeight = 0
                    pb.ivPage.setImageBitmap(cached)
                    return
                }
                pb.ivPage.setImageDrawable(null)
                val targetW = (resources.displayMetrics.widthPixels * 1.9f).toInt().coerceIn(1080, 2200)
                pb.ivPage.minimumHeight = (resources.displayMetrics.widthPixels * 1.35f).toInt()

                renderExecutor.execute {
                    val bmp = renderPage(position, targetW)
                    if (bmp != null) {
                        bitmapCache.put(position, bmp)
                        mainHandler.post {
                            if (boundPos == position && !isFinishing && !isDestroyed) {
                                pb.ivPage.minimumHeight = 0
                                pb.ivPage.colorFilter = if (pdfNightMode) NIGHT_INVERT_FILTER else null
                                pb.ivPage.setImageBitmap(bmp)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun renderPage(index: Int, targetWidth: Int): Bitmap? {
        synchronized(renderLock) {
            val renderer = pdfRenderer ?: return null
            if (index < 0 || index >= renderer.pageCount) return null
            return try {
                val page = renderer.openPage(index)
                try {
                    val ratio = page.height.toFloat() / page.width.toFloat().coerceAtLeast(1f)
                    val w = targetWidth
                    val h = (w * ratio).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                } finally {
                    page.close()
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        countDownTimer?.cancel()
        netExecutor.shutdownNow()
        renderExecutor.shutdownNow()
        synchronized(renderLock) {
            try { pdfRenderer?.close() } catch (_: Exception) {}
            try { fileDescriptor?.close() } catch (_: Exception) {}
        }
        bitmapCache.evictAll()
    }
}
