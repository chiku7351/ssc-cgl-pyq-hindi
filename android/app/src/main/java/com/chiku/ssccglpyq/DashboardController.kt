package com.chiku.ssccglpyq

import android.content.Context
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.chiku.ssccglpyq.databinding.ActivityMainBinding

class DashboardController(
    private val context: Context,
    private val b: ActivityMainBinding
) {
    fun render(allPapers: List<PaperItem>) {
        val total = allPapers.size
        val solved = allPapers.count { UserPrefs.isSolved(context, it.id) }
        val offline = allPapers.count { it.isDownloaded(context) }
        val bookmarked = allPapers.count { UserPrefs.isBookmarked(context, it.id) }
        val (_, storageMb) = BatchDownloadManager.offlineStorageInfo(context)
        val (quizAns, quizRight) = UserPrefs.getQuizTotals(context)
        val quizAcc = if (quizAns > 0) (quizRight * 100) / quizAns else 0

        b.tvDashOverview.text = String.format(
            "• Total Papers on Server: %d (Tier 1 + Tier 2)\n" +
                "• Papers Completed: %d / %d\n" +
                "• Offline Cached PDFs: %d (%.1f MB)\n" +
                "• Bookmarked Papers: %d\n" +
                "• PYQ Quiz Progress: %d/%d Right (%d%% accuracy)",
            total, solved, total, offline, storageMb, bookmarked, quizRight, quizAns, quizAcc
        )

        renderYearProgress(allPapers)
        renderQuizSubjects()
        renderOmrHistory()
    }

    private fun renderYearProgress(allPapers: List<PaperItem>) {
        b.boxYearProgress.removeAllViews()
        val byYear = allPapers.groupBy { it.cycle }
        for ((year, list) in byYear) {
            val done = list.count { UserPrefs.isSolved(context, it.id) }
            val pct = if (list.isNotEmpty()) (done * 100) / list.size else 0

            val label = TextView(context).apply {
                text = "SSC CGL $year — $done / ${list.size} Solved ($pct%)"
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.text_primary))
                setPadding(0, 6, 0, 2)
            }
            val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = pct
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = 6 }
            }
            b.boxYearProgress.addView(label)
            b.boxYearProgress.addView(bar)
        }
    }

    private fun renderQuizSubjects() {
        val stats = UserPrefs.getSubjectQuizStats(context)
        if (stats.isEmpty()) {
            b.tvDashQuizSubjects.text = "Abhi koi PYQ quiz question attempt nahi hua.\nPYQ Quiz tab me jaakar practice shuru karein!"
            return
        }
        val lines = stats.entries.map { (sub, st) ->
            val pct = if (st.answered > 0) (st.correct * 100) / st.answered else 0
            "• $sub: ${st.correct}/${st.answered} Correct ($pct%)"
        }
        b.tvDashQuizSubjects.text = lines.joinToString("\n")
    }

    private fun renderOmrHistory() {
        val history = UserPrefs.getOmrHistory(context)
        if (history.isEmpty()) {
            b.tvDashOmrHistory.text = "Abhi koi OMR mock attempt save nahi hua.\nKisi bhi paper par '📝 OMR' dabakar timed mock test dein!"
            return
        }
        val lines = history.take(10).map { h ->
            val mins = h.elapsedSeconds / 60
            val secs = h.elapsedSeconds % 60
            val scoreStr = if (h.markedCorrect > 0 || h.markedWrong > 0) {
                " • ✓${h.markedCorrect} ✗${h.markedWrong}"
            } else {
                ""
            }
            "• ${h.paperTitle}\n  ${h.timestampLabel} • ${h.attempted}/${h.totalQuestions} Qs$scoreStr • ${mins}m ${secs}s"
        }
        b.tvDashOmrHistory.text = lines.joinToString("\n\n")
    }
}
