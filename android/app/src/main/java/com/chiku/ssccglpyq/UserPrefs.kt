package com.chiku.ssccglpyq

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class OmrAttempt(
    val paperId: String,
    val paperTitle: String,
    val totalQuestions: Int,
    val attempted: Int,
    val markedCorrect: Int,
    val markedWrong: Int,
    val elapsedSeconds: Int,
    val timestampLabel: String
)

data class QuizSubjectStat(
    val answered: Int,
    val correct: Int
)

object UserPrefs {
    private const val PREFS = "ssc_cgl_pyq_prefs"
    const val THEME_SYSTEM = 0
    const val THEME_LIGHT = 1
    const val THEME_DARK = 2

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

    fun markSolved(context: Context, id: String) {
        prefs(context).edit().putBoolean("done_$id", true).apply()
    }

    fun getLastPage(context: Context, id: String): Int =
        prefs(context).getInt("page_$id", 0)

    fun setLastPage(context: Context, id: String, page: Int) {
        prefs(context).edit().putInt("page_$id", page).apply()
    }

    fun getThemeMode(context: Context): Int =
        prefs(context).getInt("theme_mode", THEME_SYSTEM)

    fun setThemeMode(context: Context, mode: Int) {
        prefs(context).edit().putInt("theme_mode", mode).apply()
        applyTheme(context)
    }

    fun cycleThemeMode(context: Context): Int {
        val next = (getThemeMode(context) + 1) % 3
        setThemeMode(context, next)
        return next
    }

    fun applyTheme(context: Context) {
        val nightMode = when (getThemeMode(context)) {
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    fun isPdfNightMode(context: Context): Boolean =
        prefs(context).getBoolean("pdf_night_mode", false)

    fun setPdfNightMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("pdf_night_mode", enabled).apply()
    }

    fun recordQuizAnswer(context: Context, questionId: String, subject: String, isCorrect: Boolean) {
        val p = prefs(context)
        val totalA = p.getInt("quiz_total_answered", 0) + 1
        val totalC = p.getInt("quiz_total_correct", 0) + if (isCorrect) 1 else 0
        val subKey = subject.trim().ifEmpty { "General" }
        val subA = p.getInt("quiz_sub_a_$subKey", 0) + 1
        val subC = p.getInt("quiz_sub_c_$subKey", 0) + if (isCorrect) 1 else 0

        val wrongSet = p.getStringSet("quiz_wrong_ids", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (isCorrect) {
            wrongSet.remove(questionId)
        } else {
            wrongSet.add(questionId)
        }

        p.edit()
            .putInt("quiz_total_answered", totalA)
            .putInt("quiz_total_correct", totalC)
            .putInt("quiz_sub_a_$subKey", subA)
            .putInt("quiz_sub_c_$subKey", subC)
            .putStringSet("quiz_wrong_ids", wrongSet)
            .apply()
    }

    fun getWrongQuestionIds(context: Context): Set<String> =
        prefs(context).getStringSet("quiz_wrong_ids", emptySet())?.toSet() ?: emptySet()

    fun getQuizTotals(context: Context): Pair<Int, Int> {
        val p = prefs(context)
        return Pair(p.getInt("quiz_total_answered", 0), p.getInt("quiz_total_correct", 0))
    }

    fun getSubjectQuizStats(context: Context): Map<String, QuizSubjectStat> {
        val p = prefs(context)
        val out = linkedMapOf<String, QuizSubjectStat>()
        for ((k, _) in p.all) {
            if (k.startsWith("quiz_sub_a_")) {
                val sub = k.removePrefix("quiz_sub_a_")
                val a = p.getInt(k, 0)
                val c = p.getInt("quiz_sub_c_$sub", 0)
                if (a > 0) out[sub] = QuizSubjectStat(a, c)
            }
        }
        return out
    }

    fun saveOmrDraft(context: Context, paperId: String, stateJson: String) {
        prefs(context).edit().putString("omr_draft_$paperId", stateJson).apply()
    }

    fun getOmrDraft(context: Context, paperId: String): String? =
        prefs(context).getString("omr_draft_$paperId", null)

    fun clearOmrDraft(context: Context, paperId: String) {
        prefs(context).edit().remove("omr_draft_$paperId").apply()
    }

    fun saveOmrAttempt(context: Context, attempt: OmrAttempt) {
        val arr = try {
            JSONArray(prefs(context).getString("omr_history", "[]") ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val obj = JSONObject().apply {
            put("paperId", attempt.paperId)
            put("paperTitle", attempt.paperTitle)
            put("totalQuestions", attempt.totalQuestions)
            put("attempted", attempt.attempted)
            put("markedCorrect", attempt.markedCorrect)
            put("markedWrong", attempt.markedWrong)
            put("elapsedSeconds", attempt.elapsedSeconds)
            put("timestampLabel", attempt.timestampLabel)
        }
        val next = JSONArray()
        next.put(obj)
        for (i in 0 until minOf(arr.length(), 29)) {
            next.put(arr.getJSONObject(i))
        }
        prefs(context).edit().putString("omr_history", next.toString()).apply()
    }

    fun getOmrHistory(context: Context): List<OmrAttempt> {
        val raw = prefs(context).getString("omr_history", "[]") ?: "[]"
        val out = mutableListOf<OmrAttempt>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    OmrAttempt(
                        paperId = o.optString("paperId", ""),
                        paperTitle = o.optString("paperTitle", "SSC CGL Paper"),
                        totalQuestions = o.optInt("totalQuestions", 100),
                        attempted = o.optInt("attempted", 0),
                        markedCorrect = o.optInt("markedCorrect", 0),
                        markedWrong = o.optInt("markedWrong", 0),
                        elapsedSeconds = o.optInt("elapsedSeconds", 0),
                        timestampLabel = o.optString("timestampLabel", "")
                    )
                )
            }
        } catch (_: Exception) {
        }
        return out
    }

    fun nowLabel(): String =
        SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault()).format(Date())
}
