package com.chiku.ssccglpyq

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

object CatalogRepository {
    private const val CACHE_NAME = "catalog_cache.json"

    fun loadLocalCatalog(context: Context): List<PaperItem> {
        val cacheFile = File(context.filesDir, CACHE_NAME)
        if (cacheFile.exists() && cacheFile.length() > 100L) {
            try {
                return PaperItem.parseCatalogJson(cacheFile.readText(Charsets.UTF_8))
            } catch (_: Exception) {
            }
        }
        return try {
            val bundled = context.assets.open("catalog.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            PaperItem.parseCatalogJson(bundled)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun fetchRemoteCatalog(context: Context): List<PaperItem>? {
        val urls = listOf(
            context.getString(R.string.sync_url_primary),
            context.getString(R.string.sync_url_fallback)
        )
        for (urlStr in urls) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "SscCglPyqApp/1.0")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val parsed = PaperItem.parseCatalogJson(body)
                    if (parsed.isNotEmpty()) {
                        File(context.filesDir, CACHE_NAME).writeText(body, Charsets.UTF_8)
                        return parsed
                    }
                }
            } catch (_: Exception) {
            }
        }
        return null
    }
}
