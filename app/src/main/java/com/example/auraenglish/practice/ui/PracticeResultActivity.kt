package com.example.auraenglish.practice.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.example.auraenglish.R
import com.example.auraenglish.admin.data.ExamSkillType
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.core.ui.UserFacingError
import com.example.auraenglish.databinding.ActivityPracticeResultBinding
import com.example.auraenglish.databinding.ItemPracticePartBinding
import com.example.auraenglish.practice.data.ExamAttemptReview
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticePart
import com.example.auraenglish.practice.data.PracticeResultSummary
import com.example.auraenglish.practice.data.PracticeSession
import com.example.auraenglish.ranking.data.ScoreRepository
import com.example.auraenglish.ranking.data.ScoreRules
import com.example.auraenglish.ranking.data.ScoreSource
import kotlinx.coroutines.launch

// Màn kết quả đề — chấm từ PracticeSession + lưu exam_attempts (kèm đáp án từng câu)
class PracticeResultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPracticeResultBinding
    private var exam: PracticeExam? = null
    private val repository = PracticeFirestoreRepository()
    private val scoreRepository = ScoreRepository()
    private var submitted = false
    private var attemptId: String = ""
    private var setId: String = ""
    private var subExamId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPracticeResultBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setId = intent.getStringExtra(PracticeSession.EXTRA_SET_ID) ?: PracticeSession.setId
        subExamId = intent.getStringExtra(PracticeSession.EXTRA_SUB_EXAM_ID) ?: PracticeSession.subExamId
        attemptId = intent.getStringExtra(PracticeSession.EXTRA_ATTEMPT_ID).orEmpty()

        val examId = intent.getStringExtra(PracticeSession.EXTRA_EXAM_ID)
            ?: PracticeSession.currentExamId
        exam = PracticeSession.exam?.takeIf { it.id == examId }

        if (exam != null && PracticeSession.questions.isNotEmpty()) {
            bindFromSession()
            submitAttemptOnce()
            wireActions()
            return
        }

        // Session mất (thoát app) — tải lại bài nộp từ Firestore
        lifecycleScope.launch {
            val uid = FirebaseProvider.currentUid() ?: SessionManager(this@PracticeResultActivity).getUid()
            val resolvedSet = setId.ifBlank { examId.substringBefore(':') }
            val review = repository.loadAttemptReview(
                uid = uid,
                setId = resolvedSet,
                subExamId = subExamId.ifBlank {
                    examId.substringAfter(':', missingDelimiterValue = "")
                },
                attemptId = attemptId
            ).getOrNull()
            if (review == null || review.questions.isEmpty()) {
                Toast.makeText(
                    this@PracticeResultActivity,
                    "Không có dữ liệu bài làm",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
                return@launch
            }
            applyReviewToSession(review)
            bindSummary(
                PracticeResultSummary(
                    score = review.score,
                    correct = review.correctCount,
                    wrong = review.wrongCount,
                    skipped = review.skippedCount,
                    total = review.totalCount,
                    listening = review.listening,
                    listeningTotal = review.listeningTotal,
                    reading = review.reading,
                    readingTotal = review.readingTotal,
                    timeText = review.timeText,
                    partResults = PracticeSession.partsFromQuestions(review.questions)
                        .map { it.done to it.total },
                    skillType = review.skillType
                )
            )
            wireActions()
        }
    }

    private fun bindFromSession() {
        val result = PracticeSession.buildResultSummary()
        bindSummary(result)
    }

    private fun bindSummary(result: PracticeResultSummary) {
        PracticeSession.result = result
        PracticeSession.skillType = result.skillType
        binding.tvScore.text = result.score.toString()
        binding.tvCorrectTotal.text = getString(
            R.string.practice_result_correct_total, result.correct, result.total
        )
        binding.tvTime.text = getString(R.string.practice_result_time, result.timeText)
        binding.tvListening.text = "${result.listening} / ${result.listeningTotal}"
        binding.tvReading.text = "${result.reading} / ${result.readingTotal}"
        binding.tvStatCorrect.text = "${getString(R.string.practice_stat_correct)}\n${result.correct}"
        binding.tvStatWrong.text = "${getString(R.string.practice_stat_wrong)}\n${result.wrong}"
        binding.tvStatSkip.text = "${getString(R.string.practice_stat_skip)}\n${result.skipped}"

        applySkillScoreVisibility(result.skillType)
        val parts = PracticeSession.partsFromQuestions(PracticeSession.questions)
        val partBindings = listOf(
            binding.resultPart1, binding.resultPart2, binding.resultPart3, binding.resultPart4,
            binding.resultPart5, binding.resultPart6, binding.resultPart7
        )
        parts.forEachIndexed { index, part ->
            val (done, total) = result.partResults.getOrElse(index) { part.done to part.total }
            val show = result.skillType.includesPart(part.number) && total > 0
            partBindings[index].root.isVisible = show
            if (show) bindPart(partBindings[index], part, done, total)
        }
    }

    private fun applySkillScoreVisibility(skillType: ExamSkillType) {
        val showListening = skillType.showsListening()
        val showReading = skillType.showsReading()
        binding.cardListening.isVisible = showListening
        binding.cardReading.isVisible = showReading
        binding.scoreSkillsRow.isVisible = showListening || showReading

        val gap = (6 * resources.displayMetrics.density).toInt()
        (binding.cardListening.layoutParams as? LinearLayout.LayoutParams)?.apply {
            marginEnd = if (showListening && showReading) gap else 0
            binding.cardListening.layoutParams = this
        }
        (binding.cardReading.layoutParams as? LinearLayout.LayoutParams)?.apply {
            marginStart = if (showListening && showReading) gap else 0
            binding.cardReading.layoutParams = this
        }
    }

    private fun applyReviewToSession(review: ExamAttemptReview) {
        attemptId = review.attemptId
        setId = review.setId.ifBlank { setId }
        subExamId = review.subExamId.ifBlank { subExamId }
        val title = review.examTitle.ifBlank { exam?.title.orEmpty() }
        val practiceExam = exam ?: PracticeExam(
            id = review.examId.ifBlank { setId },
            index = "01",
            title = title,
            status = com.example.auraenglish.practice.data.ExamStatus.DONE,
            parts = PracticeSession.partsFromQuestions(review.questions),
            skillType = review.skillType
        )
        exam = practiceExam.copy(skillType = review.skillType)
        PracticeSession.bindExam(
            practiceExam = exam!!,
            loaded = review.questions,
            examSetId = setId,
            examSubId = subExamId
        )
        // Giữ nguyên đáp án đã nộp (bindExam copy questions nhưng userAnswer đã có trong review)
        PracticeSession.questions = review.questions.map { it.copy() }.toMutableList()
    }

    private fun wireActions() {
        binding.btnClose.setOnClickListener {
            startActivity(
                Intent(this, PracticeExamListActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            )
            finish()
        }
        binding.btnShare.setOnClickListener {
            val text = getString(
                R.string.practice_share_result,
                PracticeSession.result.score,
                exam?.title.orEmpty()
            )
            startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    },
                    "Chia sẻ kết quả"
                )
            )
        }
        binding.btnRetry.setOnClickListener {
            val id = exam?.id.orEmpty().ifBlank { setId }
            PracticeSession.clear()
            startActivity(
                Intent(this, PracticeExamOverviewActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, id)
                    .putExtra(PracticeSession.EXTRA_SET_ID, setId.ifBlank { id })
                    .putExtra(PracticeSession.EXTRA_SUB_EXAM_ID, subExamId)
            )
            finish()
        }
        binding.btnViewAnswers.setOnClickListener {
            val first = PracticeSession.questions.firstOrNull()?.number ?: 1
            startActivity(
                Intent(this, PracticeAnswerReviewActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, exam?.id.orEmpty())
                    .putExtra(PracticeSession.EXTRA_SET_ID, setId)
                    .putExtra(PracticeSession.EXTRA_SUB_EXAM_ID, subExamId)
                    .putExtra(PracticeSession.EXTRA_ATTEMPT_ID, attemptId)
                    .putExtra(PracticeSession.EXTRA_QUESTION_NUMBER, first)
            )
        }
    }

    private fun submitAttemptOnce() {
        if (submitted) return
        submitted = true
        val current = exam ?: return
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        val resolvedSet = setId.ifBlank { current.id.substringBefore(':') }
        val resolvedSub = subExamId
        lifecycleScope.launch {
            val saved = repository.submitAttempt(
                uid = uid,
                setId = resolvedSet,
                subExamId = resolvedSub,
                examTitle = current.title,
                questions = PracticeSession.questions,
                timeText = PracticeSession.result.timeText
            )
            saved.onSuccess { result ->
                attemptId = result.attemptId
                val ref = if (resolvedSub.isBlank()) resolvedSet else "$resolvedSet:$resolvedSub"
                scoreRepository.awardPoints(
                    uid = uid,
                    source = ScoreSource.TOEIC,
                    refId = ref,
                    points = ScoreRules.TOEIC_EXAM
                )
            }
            saved.onFailure {
                UserFacingError.toastIfUserAction(
                    this@PracticeResultActivity,
                    it,
                    "Không lưu được kết quả"
                )
            }
            repository.clearDraft(uid, resolvedSet, resolvedSub)
        }
    }

    private fun bindPart(item: ItemPracticePartBinding, part: PracticePart, done: Int, total: Int) {
        item.tvPartIndex.text = part.number.toString()
        item.tvPartTitle.text = part.title
        item.tvPartProgress.text = getString(R.string.practice_part_progress, done, total)
        val colorId = resources.getIdentifier(part.colorResName, "color", packageName)
        item.tvPartIndex.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * resources.displayMetrics.density
            setColor(getColor(if (colorId != 0) colorId else R.color.practice_primary))
        }
        item.progressFill.post {
            val parentWidth = (item.progressFill.parent as View).width
            val width = if (total <= 0) 0 else (parentWidth * done / total.toFloat()).toInt()
            item.progressFill.layoutParams = item.progressFill.layoutParams.apply {
                this.width = width.coerceAtLeast(0)
            }
            item.progressFill.requestLayout()
        }
    }
}
