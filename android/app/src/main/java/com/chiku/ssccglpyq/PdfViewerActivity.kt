package com.chiku.ssccglpyq

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.chiku.ssccglpyq.databinding.ActivityPdfViewerBinding
import com.chiku.ssccglpyq.databinding.ItemPdfPageBinding
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class PdfViewerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_TITLE = "title"
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_FALLBACK_URL = "fallback_url"
    }

    private lateinit var b: ActivityPdfViewerBinding
    private lateinit var paperId: String
    private lateinit var paperTitle: String
    private lateinit var serverUrl: String
    private lateinit var fallbackUrl: String
    private lateinit var localFile: File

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
    private var isSeeking = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityPdfViewerBinding.inflate(layoutInflater)
        setContentView(b.root)

        paperId = intent.getStringExtra(EXTRA_ID) ?: "paper"
        paperTitle = intent.getStringExtra(EXTRA_TITLE) ?: "SSC CGL Paper"
        serverUrl = intent.getStringExtra(EXTRA_SERVER_URL) ?: ""
        fallbackUrl = intent.getStringExtra(EXTRA_FALLBACK_URL) ?: serverUrl

        val dir = File(filesDir, "pdfs")
        if (!dir.exists()) dir.mkdirs()
        localFile = File(dir, "$paperId.pdf")

        b.tvPdfTitle.text = paperTitle
        b.btnBack.setOnClickListener { finish() }
        b.btnExternal.setOnClickListener { openExternal() }
        b.btnRetry.setOnClickListener { startLoad() }

        startLoad()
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
            val urls = listOf(serverUrl, fallbackUrl).distinct().filter { it.isNotBlank() }
            var lastError = "Download failed"
            var success = false

            for (u in urls) {
                try {
                    downloadToFile(u, localFile)
                    success = true
                    break
                } catch (e: Exception) {
                    lastError = e.message ?: "Network error"
                }
            }

            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                if (success) {
                    openRenderer()
                } else {
                    b.tvDownloadMsg.text = "Download nahi ho paya: $lastError"
                    b.tvPageStatus.text = "Failed"
                    b.btnRetry.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun downloadToFile(urlStr: String, target: File) {
        var curUrl = urlStr
        var conn: HttpURLConnection? = null
        for (hop in 0..5) {
            conn = (URL(curUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13)")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location") ?: break
                curUrl = URL(URL(curUrl), loc).toString()
                conn.disconnect()
                continue
            }
            break
        }
        val active = conn ?: throw IllegalStateException("No connection")
        if (active.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${active.responseCode}")
        }
        val total = active.contentLength.toLong()
        val tmp = File(target.parentFile, "${target.name}.part")
        active.inputStream.use { input ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(16384)
                var readSum = 0L
                var firstChecked = false
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    if (!firstChecked) {
                        firstChecked = true
                        val head = String(buf, 0, minOf(n, 4), Charsets.US_ASCII)
                        if (head != "%PDF") {
                            throw IllegalStateException("Valid PDF nahi mila")
                        }
                    }
                    out.write(buf, 0, n)
                    readSum += n
                    if (total > 0) {
                        val pct = ((readSum * 100L) / total).toInt().coerceIn(0, 100)
                        val mbDone = readSum / 1_000_000.0
                        val mbTot = total / 1_000_000.0
                        mainHandler.post {
                            if (!isFinishing) {
                                b.progressBar.progress = pct
                                b.tvDownloadMsg.text = String.format("Downloading... %.1f / %.1f MB (%d%%)", mbDone, mbTot, pct)
                            }
                        }
                    }
                }
            }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            throw IllegalStateException("Save failed")
        }
        try { active.disconnect() } catch (_: Exception) {}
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
        b.rvPages.layoutManager = lm
        b.rvPages.adapter = PdfPageAdapter()

        val savedPage = UserPrefs.getLastPage(this, paperId).coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        if (savedPage > 0) {
            lm.scrollToPosition(savedPage)
        }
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
        b.tvPageStatus.text = "Page ${zeroBased + 1} / $totalPages"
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
                val cached = bitmapCache.get(position)
                if (cached != null && !cached.isRecycled) {
                    pb.ivPage.setImageBitmap(cached)
                    return
                }
                pb.ivPage.setImageDrawable(null)
                val targetW = (resources.displayMetrics.widthPixels * 1.6f).toInt().coerceIn(900, 1800)
                pb.ivPage.minimumHeight = (resources.displayMetrics.widthPixels * 1.35f).toInt()

                renderExecutor.execute {
                    val bmp = renderPage(position, targetW)
                    if (bmp != null) {
                        bitmapCache.put(position, bmp)
                        mainHandler.post {
                            if (boundPos == position && !isFinishing) {
                                pb.ivPage.minimumHeight = 0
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
        netExecutor.shutdownNow()
        renderExecutor.shutdownNow()
        synchronized(renderLock) {
            try { pdfRenderer?.close() } catch (_: Exception) {}
            try { fileDescriptor?.close() } catch (_: Exception) {}
        }
        bitmapCache.evictAll()
    }
}
