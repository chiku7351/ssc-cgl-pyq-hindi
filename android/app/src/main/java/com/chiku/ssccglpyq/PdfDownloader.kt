package com.chiku.ssccglpyq

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object PdfDownloader {

    @Throws(Exception::class)
    fun downloadAtomic(
        urls: List<String>,
        target: File,
        isCancelled: () -> Boolean = { false },
        onProgress: (percent: Int, readBytes: Long, totalBytes: Long) -> Unit = { _, _, _ -> }
    ) {
        val candidates = urls.distinct().filter { it.isNotBlank() }
        if (candidates.isEmpty()) throw IllegalStateException("No download URL")

        var lastErr: Exception? = null
        for (u in candidates) {
            if (isCancelled()) throw InterruptedException("Cancelled")
            try {
                downloadSingleUrl(u, target, isCancelled, onProgress)
                return
            } catch (ie: InterruptedException) {
                throw ie
            } catch (e: Exception) {
                lastErr = e
            }
        }
        throw lastErr ?: IllegalStateException("Download failed")
    }

    private fun downloadSingleUrl(
        urlStr: String,
        target: File,
        isCancelled: () -> Boolean,
        onProgress: (percent: Int, readBytes: Long, totalBytes: Long) -> Unit
    ) {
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
        try {
            if (active.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${active.responseCode}")
            }
            val total = active.contentLength.toLong()
            target.parentFile?.let { if (!it.exists()) it.mkdirs() }
            val tmp = File(target.parentFile, "${target.name}.part")
            if (tmp.exists()) tmp.delete()

            active.inputStream.use { input ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16384)
                    var readSum = 0L
                    var firstChecked = false
                    var lastEmit = 0L
                    while (true) {
                        if (isCancelled()) {
                            tmp.delete()
                            throw InterruptedException("Cancelled")
                        }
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
                        val now = System.currentTimeMillis()
                        if (total > 0 && (now - lastEmit > 120 || readSum >= total)) {
                            lastEmit = now
                            val pct = ((readSum * 100L) / total).toInt().coerceIn(0, 100)
                            onProgress(pct, readSum, total)
                        }
                    }
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                throw IllegalStateException("Save failed")
            }
        } finally {
            try { active.disconnect() } catch (_: Exception) {}
        }
    }
}
