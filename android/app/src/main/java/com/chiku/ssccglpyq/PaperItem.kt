package com.chiku.ssccglpyq

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PaperItem(
    val id: String,
    val cycle: String,
    val tier: String,
    val category: String,
    val subject: String,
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

    fun expectedQuestionCount(): Int = when {
        subject.contains("Maths Only", ignoreCase = true) -> 100
        subject.contains("Statistics", ignoreCase = true) -> 100
        subject.contains("Finance", ignoreCase = true) -> 100
        tier.contains("2") -> 150
        else -> 100
    }

    fun defaultMinutes(): Int = when {
        subject.contains("Maths Only", ignoreCase = true) -> 120
        subject.contains("Statistics", ignoreCase = true) -> 120
        subject.contains("Finance", ignoreCase = true) -> 120
        tier.contains("2") -> 135
        else -> 60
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
                val type = o.optString("type", "Official Paper (Hindi)")
                val category = o.optString("category", inferCategory(type))
                val subject = o.optString("subject", inferSubject(title, tier))
                val id = o.optString("id", "${cycle}_${tier}_$i".replace(Regex("[^A-Za-z0-9_-]"), "_"))
                list.add(
                    PaperItem(
                        id = id,
                        cycle = cycle,
                        tier = tier,
                        category = category,
                        subject = subject,
                        title = title,
                        type = type,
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

        private fun inferCategory(type: String): String = when {
            type.contains("Exam-Day", ignoreCase = true) -> "Memory-Based"
            type.contains("Similar", ignoreCase = true) || type.contains("Practice", ignoreCase = true) -> "Practice"
            else -> "Official"
        }

        private fun inferSubject(title: String, tier: String): String {
            val tl = title.lowercase()
            return when {
                "quantitative" in tl -> "Maths Only"
                "statistics" in tl -> "Statistics"
                "finance" in tl || "aao" in tl -> "Finance & AAO"
                tier.contains("2") -> "Mains Paper-I (+Computer)"
                else -> "All Subjects (Maths•Reas•GK•Eng)"
            }
        }
    }
}
