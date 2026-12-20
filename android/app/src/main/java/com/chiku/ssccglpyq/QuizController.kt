package com.chiku.ssccglpyq

import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.chiku.ssccglpyq.databinding.ActivityMainBinding
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import java.util.concurrent.ExecutorService

class QuizController(
    private val context: Context,
    private val b: ActivityMainBinding,
    private val bgExecutor: ExecutorService,
    private val onStatsChanged: () -> Unit
) {
    private var allQuestions: List<QuizQuestion> = emptyList()
    private var selectedSubject = "All"
    private var selectedYear = "All"

    private var activeList: List<QuizQuestion> = emptyList()
    private var currentIdx = 0
    private val pickedAnswers = mutableMapOf<Int, Int>() // questionPos -> pickedOptIdx (0..3)

    private val optionButtons by lazy { listOf(b.btnOpt0, b.btnOpt1, b.btnOpt2, b.btnOpt3) }

    fun init() {
        allQuestions = QuizRepository.loadLocalQuiz(context)
        buildFilterChips()
        refreshSetupInfo()

        b.btnStartQuiz.setOnClickListener { startQuiz() }
        b.btnSyncQuiz.setOnClickListener { syncFromServer(showToast = true) }
        b.btnQuizQuit.setOnClickListener { finishQuiz() }
        b.btnQuizPrev.setOnClickListener {
            if (currentIdx > 0) {
                currentIdx--
                renderQuestion()
            }
        }
        b.btnQuizNext.setOnClickListener {
            if (currentIdx + 1 < activeList.size) {
                currentIdx++
                renderQuestion()
            } else {
                finishQuiz()
            }
        }
        b.btnQuizBackSetup.setOnClickListener {
            b.quizSummaryBox.visibility = View.GONE
            b.quizActiveBox.visibility = View.GONE
            b.quizSetupBox.visibility = View.VISIBLE
            refreshSetupInfo()
        }

        optionButtons.forEachIndexed { optIdx, btn ->
            btn.setOnClickListener { onOptionClicked(optIdx) }
        }

        syncFromServer(showToast = false)
    }

    fun syncFromServer(showToast: Boolean) {
        bgExecutor.execute {
            val remote = QuizRepository.fetchRemoteQuiz(context)
            b.root.post {
                if (remote != null) {
                    allQuestions = remote
                    buildFilterChips()
                    refreshSetupInfo()
                    if (showToast) {
                        Toast.makeText(context, "Quiz synced: ${remote.size} PYQs", Toast.LENGTH_SHORT).show()
                    }
                } else if (showToast) {
                    Toast.makeText(context, "Offline Quiz Bank active (${allQuestions.size} PYQs)", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun refreshSetupInfo() {
        val (ans, right) = UserPrefs.getQuizTotals(context)
        val wrongCount = UserPrefs.getWrongQuestionIds(context).size
        val acc = if (ans > 0) (right * 100) / ans else 0
        val matching = filteredQuestions().size
        b.tvQuizBankInfo.text = "${allQuestions.size} Verified PYQs (All Subjects) • Matching: $matching\n" +
            "Your Stats: $right/$ans Right ($acc%) • Wrong Review Pool: $wrongCount"
    }

    private fun buildFilterChips() {
        val subjects = listOf("All") + allQuestions.map { it.subject }.distinct()
        b.cgQuizSubject.removeAllViews()
        subjects.forEachIndexed { idx, sub ->
            val chip = Chip(context).apply {
                id = View.generateViewId()
                text = if (sub == "All") "Sabhi Subjects" else sub
                isCheckable = true
                isChecked = (sub == selectedSubject) || (idx == 0 && selectedSubject == "All")
                setOnClickListener {
                    selectedSubject = sub
                    refreshSetupInfo()
                }
            }
            b.cgQuizSubject.addView(chip)
        }

        val years = listOf("All") + allQuestions.map { it.year }.distinct().sortedDescending()
        b.cgQuizYear.removeAllViews()
        years.forEachIndexed { idx, yr ->
            val chip = Chip(context).apply {
                id = View.generateViewId()
                text = if (yr == "All") "Sabhi Years" else yr
                isCheckable = true
                isChecked = (yr == selectedYear) || (idx == 0 && selectedYear == "All")
                setOnClickListener {
                    selectedYear = yr
                    refreshSetupInfo()
                }
            }
            b.cgQuizYear.addView(chip)
        }
    }

    private fun filteredQuestions(): List<QuizQuestion> {
        val wrongOnly = b.cgQuizCount.checkedChipId == R.id.qCntWrong
        val wrongIds = UserPrefs.getWrongQuestionIds(context)
        return allQuestions.filter { q ->
            val subOk = selectedSubject == "All" || q.subject == selectedSubject
            val yrOk = selectedYear == "All" || q.year == selectedYear
            val wrongOk = !wrongOnly || q.id in wrongIds
            subOk && yrOk && wrongOk
        }
    }

    private fun startQuiz() {
        val pool = filteredQuestions().shuffled()
        if (pool.isEmpty()) {
            Toast.makeText(context, "Is filter/mode me abhi koi question nahi mila", Toast.LENGTH_SHORT).show()
            return
        }
        val limit = when (b.cgQuizCount.checkedChipId) {
            R.id.qCnt10 -> 10
            R.id.qCnt20 -> 20
            else -> pool.size
        }
        activeList = pool.take(limit)
        currentIdx = 0
        pickedAnswers.clear()

        b.quizSetupBox.visibility = View.GONE
        b.quizSummaryBox.visibility = View.GONE
        b.quizActiveBox.visibility = View.VISIBLE
        renderQuestion()
    }

    private fun renderQuestion() {
        val q = activeList[currentIdx]
        val total = activeList.size
        b.tvQuizProgress.text = "Q ${currentIdx + 1} / $total"
        b.pbQuiz.progress = (((currentIdx + 1) * 100) / total).coerceIn(1, 100)
        b.tvQuizMeta.text = "${q.subject} • ${q.source}"
        b.tvQuizQuestion.text = q.question

        val labels = listOf("A", "B", "C", "D")
        val picked = pickedAnswers[currentIdx]

        optionButtons.forEachIndexed { idx, btn ->
            btn.text = "(${labels[idx]}) ${q.options[idx]}"
            styleOptionButton(btn, idx, picked, q.answerIndex)
        }

        if (picked != null) {
            b.explanationBox.visibility = View.VISIBLE
            val isRight = picked == q.answerIndex
            if (isRight) {
                b.explanationBox.setCardBackgroundColor(ContextCompat.getColor(context, R.color.ok_green_bg))
                b.tvAnsBanner.text = "✓ Sahi Jawab! (+2.0 Marks)"
                b.tvAnsBanner.setTextColor(ContextCompat.getColor(context, R.color.ok_green))
            } else {
                b.explanationBox.setCardBackgroundColor(ContextCompat.getColor(context, R.color.red_wrong_bg))
                b.tvAnsBanner.text = "✗ Galat! Sahi Option: (${labels[q.answerIndex]})"
                b.tvAnsBanner.setTextColor(ContextCompat.getColor(context, R.color.red_wrong))
            }
            b.tvExplanation.text = q.explanation.ifBlank { "Verified answer: Option (${labels[q.answerIndex]}) — ${q.options[q.answerIndex]}" }
        } else {
            b.explanationBox.visibility = View.GONE
        }

        updateLiveScore()
        b.btnQuizPrev.isEnabled = currentIdx > 0
        b.btnQuizNext.text = if (currentIdx + 1 >= total) "Finish ✓" else "Next →"
    }

    private fun onOptionClicked(optIdx: Int) {
        if (pickedAnswers.containsKey(currentIdx)) return // already answered
        pickedAnswers[currentIdx] = optIdx
        val q = activeList[currentIdx]
        val isCorrect = optIdx == q.answerIndex
        UserPrefs.recordQuizAnswer(context, q.id, q.subject, isCorrect)
        onStatsChanged()
        renderQuestion()
    }

    private fun styleOptionButton(btn: MaterialButton, idx: Int, picked: Int?, correctIdx: Int) {
        if (picked == null) {
            btn.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.card_bg))
            btn.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.card_stroke))
            btn.setTextColor(ContextCompat.getColor(context, R.color.text_primary))
            return
        }
        when {
            idx == correctIdx -> {
                btn.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.ok_green_bg))
                btn.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.ok_green))
                btn.setTextColor(ContextCompat.getColor(context, R.color.ok_green))
            }
            idx == picked -> {
                btn.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.red_wrong_bg))
                btn.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.red_wrong))
                btn.setTextColor(ContextCompat.getColor(context, R.color.red_wrong))
            }
            else -> {
                btn.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.surface_muted))
                btn.strokeColor = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.card_stroke))
                btn.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            }
        }
    }

    private fun updateLiveScore() {
        var right = 0
        var wrong = 0
        for ((idx, picked) in pickedAnswers) {
            if (picked == activeList[idx].answerIndex) right++ else wrong++
        }
        val net = right * 2.0 - wrong * 0.5
        b.tvQuizScore.text = String.format("Score: %.1f", net)
    }

    private fun finishQuiz() {
        val total = activeList.size
        var right = 0
        var wrong = 0
        for ((idx, picked) in pickedAnswers) {
            if (picked == activeList[idx].answerIndex) right++ else wrong++
        }
        val skipped = (total - pickedAnswers.size).coerceAtLeast(0)
        val attempted = pickedAnswers.size
        val acc = if (attempted > 0) (right * 100) / attempted else 0
        val netScore = right * 2.0 - wrong * 0.5

        b.tvQuizSummaryBody.text = "Subject: ${if (selectedSubject == "All") "All Subjects" else selectedSubject}\n" +
            "Total Questions: $total\n" +
            "Correct (+2): $right\n" +
            "Wrong (-0.5): $wrong\n" +
            "Skipped: $skipped\n" +
            "Accuracy: $acc%\n" +
            "SSC Net Score: ${String.format("%.1f / %.1f", netScore, total * 2.0)}"

        b.quizActiveBox.visibility = View.GONE
        b.quizSetupBox.visibility = View.GONE
        b.quizSummaryBox.visibility = View.VISIBLE
        onStatsChanged()
    }
}
