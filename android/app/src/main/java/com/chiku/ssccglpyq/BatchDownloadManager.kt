package com.chiku.ssccglpyq

import android.content.Context
import android.os.Handler
import android.os.Looper
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class BatchState(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val totalInBatch: Int = 0,
    val completedInBatch: Int = 0,
    val failedInBatch: Int = 0,
    val currentTitle: String = "",
    val currentPercent: Int = 0,
    val statusLine: String = "Batch download idle — Year ya Tier chunein"
)

object BatchDownloadManager {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val listeners = CopyOnWriteArrayList<(BatchState) -> Unit>()

    private val pausedFlag = AtomicBoolean(false)
    private val cancelFlag = AtomicBoolean(false)
    @Volatile
    private var activeThreadRunning = false

    private val pendingQueue = ArrayDeque<PaperItem>()

    @Volatile
    var state = BatchState()
        private set

    fun addListener(listener: (BatchState) -> Unit) {
        listeners.addIfAbsent(listener)
        listener(state)
    }

    fun removeListener(listener: (BatchState) -> Unit) {
        listeners.remove(listener)
    }

    private fun updateState(next: BatchState) {
        state = next
        mainHandler.post {
            for (l in listeners) l(next)
        }
    }

    fun startBatch(context: Context, items: List<PaperItem>): Int {
        val appCtx = context.applicationContext
        val toDownload = items.filter { !it.isDownloaded(appCtx) }
        if (toDownload.isEmpty()) {
            updateState(
                BatchState(
                    isRunning = false,
                    statusLine = "Is filter ke saare ${items.size} PDFs pehle se offline saved hain!"
                )
            )
            return 0
        }

        synchronized(pendingQueue) {
            val existingIds = pendingQueue.map { it.id }.toSet()
            toDownload.filter { it.id !in existingIds }.forEach { pendingQueue.addLast(it) }
        }
        cancelFlag.set(false)
        pausedFlag.set(false)

        if (activeThreadRunning) {
            synchronized(pendingQueue) {
                updateState(
                    state.copy(
                        totalInBatch = state.completedInBatch + state.failedInBatch + pendingQueue.size,
                        isPaused = false,
                        statusLine = "Queue updated: ${pendingQueue.size} PDFs baaki"
                    )
                )
            }
            return toDownload.size
        }

        activeThreadRunning = true
        val initialTotal = synchronized(pendingQueue) { pendingQueue.size }
        updateState(
            BatchState(
                isRunning = true,
                isPaused = false,
                totalInBatch = initialTotal,
                completedInBatch = 0,
                failedInBatch = 0,
                statusLine = "Starting batch ($initialTotal PDFs)..."
            )
        )

        executor.execute {
            var done = 0
            var failed = 0
            try {
                while (true) {
                    if (cancelFlag.get()) {
                        synchronized(pendingQueue) { pendingQueue.clear() }
                        break
                    }
                    while (pausedFlag.get() && !cancelFlag.get()) {
                        try { Thread.sleep(250) } catch (_: InterruptedException) { break }
                    }
                    if (cancelFlag.get()) {
                        synchronized(pendingQueue) { pendingQueue.clear() }
                        break
                    }

                    val item = synchronized(pendingQueue) {
                        if (pendingQueue.isEmpty()) null else pendingQueue.removeFirst()
                    } ?: break

                    val totalNow = synchronized(pendingQueue) { done + failed + 1 + pendingQueue.size }
                    if (item.isDownloaded(appCtx)) {
                        done++
                        updateState(
                            BatchState(
                                isRunning = true,
                                totalInBatch = totalNow,
                                completedInBatch = done,
                                failedInBatch = failed,
                                currentTitle = item.title,
                                currentPercent = 100,
                                statusLine = "Skipped (already offline): ${item.title}"
                            )
                        )
                        continue
                    }

                    updateState(
                        BatchState(
                            isRunning = true,
                            isPaused = false,
                            totalInBatch = totalNow,
                            completedInBatch = done,
                            failedInBatch = failed,
                            currentTitle = item.title,
                            currentPercent = 0,
                            statusLine = "Downloading (${done + 1}/$totalNow): ${item.title}"
                        )
                    )

                    try {
                        PdfDownloader.downloadAtomic(
                            urls = listOf(item.serverUrl, item.fallbackUrl),
                            target = item.localFile(appCtx),
                            isCancelled = { cancelFlag.get() || pausedFlag.get() },
                            onProgress = { pct, _, _ ->
                                val totCur = synchronized(pendingQueue) { done + failed + 1 + pendingQueue.size }
                                updateState(
                                    state.copy(
                                        totalInBatch = totCur,
                                        currentPercent = pct,
                                        statusLine = "Downloading (${done + 1}/$totCur • $pct%): ${item.title}"
                                    )
                                )
                            }
                        )
                        done++
                    } catch (_: InterruptedException) {
                        if (pausedFlag.get() && !cancelFlag.get()) {
                            synchronized(pendingQueue) { pendingQueue.addFirst(item) }
                            updateState(
                                state.copy(
                                    isPaused = true,
                                    statusLine = "Paused at ${done}/$totalNow (${item.title})"
                                )
                            )
                        } else {
                            break
                        }
                    } catch (_: Exception) {
                        failed++
                    }
                }
            } finally {
                activeThreadRunning = false
                val msg = when {
                    cancelFlag.get() -> "Batch cancelled ($done downloaded, $failed failed)"
                    failed > 0 -> "Batch complete: $done saved offline, $failed failed"
                    else -> "Batch complete: sabhi $done PDFs offline save ho gaye ✓"
                }
                updateState(
                    BatchState(
                        isRunning = false,
                        isPaused = false,
                        totalInBatch = done + failed,
                        completedInBatch = done,
                        failedInBatch = failed,
                        currentTitle = "",
                        currentPercent = if (done > 0) 100 else 0,
                        statusLine = msg
                    )
                )
            }
        }
        return toDownload.size
    }

    fun togglePause() {
        if (!state.isRunning) return
        val next = !pausedFlag.get()
        pausedFlag.set(next)
        updateState(
            state.copy(
                isPaused = next,
                statusLine = if (next) "Download paused (${state.completedInBatch}/${state.totalInBatch})" else "Resuming batch..."
            )
        )
    }

    fun cancelAll() {
        cancelFlag.set(true)
        pausedFlag.set(false)
        synchronized(pendingQueue) { pendingQueue.clear() }
    }

    fun offlineStorageInfo(context: Context): Pair<Int, Double> {
        val dir = File(context.filesDir, "pdfs")
        if (!dir.exists()) return Pair(0, 0.0)
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".pdf") && f.length() > 1024L } ?: return Pair(0, 0.0)
        val bytes = files.sumOf { it.length() }
        return Pair(files.size, bytes / 1_000_000.0)
    }

    fun clearAllOffline(context: Context): Int {
        cancelAll()
        val dir = File(context.filesDir, "pdfs")
        if (!dir.exists()) return 0
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (f.delete()) removed++
        }
        return removed
    }
}
