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
import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityPracticeResultBinding
import com.example.auraenglish.databinding.ItemPracticePartBinding
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticePart
import com.example.auraenglish.practice.data.PracticeSession
import kotlinx.coroutines.launch

// Màn kết quả đề — chấm từ PracticeSession + lưu exam_attempts
class PracticeResultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPracticeResultBinding
    private var exam: PracticeExam? = null
    private val repository = PracticeFirestoreRepository()
    private var submitted = false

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

        val examId = intent.getStringExtra(PracticeSession.EXTRA_EXAM_ID)
            ?: PracticeSession.currentExamId
        exam = PracticeSession.exam?.takeIf { it.id == examId }
        if (exam == null || PracticeSession.questions.isEmpty()) {
            Toast.makeText(this, "Không có dữ liệu bài làm", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val result = PracticeSession.buildResultSummary()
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

        val parts = PracticeSession.partsFromQuestions(PracticeSession.questions)
        val partBindings = listOf(
            binding.resultPart1, binding.resultPart2, binding.resultPart3, binding.resultPart4,
            binding.resultPart5, binding.resultPart6, binding.resultPart7
        )
        parts.forEachIndexed { index, part ->
            val (done, total) = result.partResults.getOrElse(index) { part.done to part.total }
            bindPart(partBindings[index], part, done, total)
        }

        submitAttemptOnce()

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
            val id = exam?.id.orEmpty()
            PracticeSession.clear()
            startActivity(
                Intent(this, PracticeExamOverviewActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, id)
            )
            finish()
        }
        binding.btnViewAnswers.setOnClickListener {
            val first = PracticeSession.questions.firstOrNull()?.number ?: 1
            startActivity(
                Intent(this, PracticeAnswerReviewActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, exam?.id.orEmpty())
                    .putExtra(PracticeSession.EXTRA_QUESTION_NUMBER, first)
            )
        }
    }

    private fun submitAttemptOnce() {
        if (submitted) return
        submitted = true
        val current = exam ?: return
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        val setId = intent.getStringExtra(PracticeSession.EXTRA_SET_ID) ?: PracticeSession.setId
        val subId = intent.getStringExtra(PracticeSession.EXTRA_SUB_EXAM_ID) ?: PracticeSession.subExamId
        lifecycleScope.launch {
            val saved = repository.submitAttempt(
                uid = uid,
                setId = setId.ifBlank { current.id.substringBefore(':') },
                subExamId = subId,
                examTitle = current.title,
                questions = PracticeSession.questions
            )
            saved.onFailure {
                Toast.makeText(
                    this@PracticeResultActivity,
                    it.message ?: "Không lưu được kết quả",
                    Toast.LENGTH_SHORT
                ).show()
            }
            repository.clearDraft(uid, setId, subId)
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
