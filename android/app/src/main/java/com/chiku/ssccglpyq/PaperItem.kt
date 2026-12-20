package com.chiku.ssccglpyq

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PaperItem(
    val id: String,
    val cycle: String,
    val tier: String,
    val title: String,
    val type: String,
    val source: String,
    val filename: String,
    val sizeMb: Double,
    val pages: Int,
    val serverUrl: String,
    val fallbackUrl: String
) {
    fun localFile(context: Context): File {
        val dir = File(context.filesDir, "pdfs")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$id.pdf")
    }

    fun isDownloaded(context: Context): Boolean {
        val f = localFile(context)
        return f.exists() && f.length() > 1024L
    }

    companion object {
        fun parseCatalogJson(rawJson: String): List<PaperItem> {
            val trimmed = rawJson.trim()
            val arr: JSONArray = if (trimmed.startsWith("[")) {
                JSONArray(trimmed)
            } else {
                JSONObject(trimmed).getJSONArray("papers")
            }
            val list = ArrayList<PaperItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val serverUrl = o.optString("server_url", o.optString("download_url", ""))
                val origUrl = o.optString("original_url", o.optString("download_url", serverUrl))
                val title = o.optString("title", o.optString("label", "Paper"))
                val cycle = o.optString("cycle", "")
                val tier = o.optString("tier", "Tier 1")
                val id = o.optString("id", "${cycle}_${tier}_$i".replace(Regex("[^A-Za-z0-9_-]"), "_"))
                list.add(
                    PaperItem(
                        id = id,
                        cycle = cycle,
                        tier = tier,
                        title = title,
                        type = o.optString("type", "Official Paper (Hindi)"),
                        source = o.optString("source", "Server"),
                        filename = o.optString("filename", "$id.pdf"),
                        sizeMb = o.optDouble("size_mb", 0.0),
                        pages = o.optInt("pages", 0),
                        serverUrl = serverUrl,
                        fallbackUrl = origUrl
                    )
                )
            }
            return list
        }
    }
}

object UserPrefs {
    private const val PREFS = "ssc_cgl_pyq_prefs"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isBookmarked(context: Context, id: String): Boolean =
        prefs(context).getBoolean("bm_$id", false)

    fun toggleBookmark(context: Context, id: String): Boolean {
        val next = !isBookmarked(context, id)
        prefs(context).edit().putBoolean("bm_$id", next).apply()
        return next
    }

    fun isSolved(context: Context, id: String): Boolean =
        prefs(context).getBoolean("done_$id", false)

    fun toggleSolved(context: Context, id: String): Boolean {
        val next = !isSolved(context, id)
        prefs(context).edit().putBoolean("done_$id", next).apply()
        return next
    }

    fun getLastPage(context: Context, id: String): Int =
        prefs(context).getInt("page_$id", 0)

    fun setLastPage(context: Context, id: String, page: Int) {
        prefs(context).edit().putInt("page_$id", page).apply()
    }
}
