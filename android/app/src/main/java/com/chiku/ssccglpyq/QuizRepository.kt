package com.chiku.ssccglpyq

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class QuizQuestion(
    val id: String,
    val subject: String,
    val year: String,
    val source: String,
    val question: String,
    val options: List<String>,
    val answerIndex: Int,
    val explanation: String
)

object QuizRepository {
    private const val CACHE_NAME = "quiz_bank_cache.json"

    fun parseQuizJson(raw: String): List<QuizQuestion> {
        val trimmed = raw.trim()
        val arr: JSONArray = if (trimmed.startsWith("[")) {
            JSONArray(trimmed)
        } else {
            JSONObject(trimmed).getJSONArray("questions")
        }
        val out = ArrayList<QuizQuestion>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val optsArr = o.optJSONArray("options") ?: continue
            val opts = ArrayList<String>(optsArr.length())
            for (j in 0 until optsArr.length()) {
                opts.add(optsArr.optString(j, ""))
            }
            if (opts.size < 4) continue
            val ansIdx = o.optInt("answer_index", 0).coerceIn(0, 3)
            out.add(
                QuizQuestion(
                    id = o.optString("id", "q_$i"),
                    subject = o.optString("subject", "General Awareness"),
                    year = o.optString("year", "2025"),
                    source = o.optString("source", "SSC CGL PYQ"),
                    question = o.optString("question", ""),
                    options = opts.take(4),
                    answerIndex = ansIdx,
                    explanation = o.optString("explanation", "")
                )
            )
        }
        return out
    }

    fun loadLocalQuiz(context: Context): List<QuizQuestion> {
        val cache = File(context.filesDir, CACHE_NAME)
        if (cache.exists() && cache.length() > 50L) {
            try {
                val list = parseQuizJson(cache.readText(Charsets.UTF_8))
                if (list.isNotEmpty()) return list
            } catch (_: Exception) {
            }
        }
        return try {
            val bundled = context.assets.open("quiz_bank.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            parseQuizJson(bundled)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun fetchRemoteQuiz(context: Context): List<QuizQuestion>? {
        val urls = listOf(
            context.getString(R.string.quiz_url_primary),
            context.getString(R.string.quiz_url_fallback)
        )
        for (urlStr in urls) {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 15000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "SscCglPyqApp/2.0")
                }
                if (conn.responseCode in 200..299) {
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val parsed = parseQuizJson(body)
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
