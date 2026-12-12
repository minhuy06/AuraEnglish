package com.example.auraenglish.practice.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityPracticeAnswerReviewBinding
import com.example.auraenglish.databinding.ItemPracticeOptionBinding
import com.example.auraenglish.databinding.ItemPracticeQuestionNavBinding
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeQuestion
import com.example.auraenglish.practice.data.PracticeSession
import kotlinx.coroutines.launch

// Xem lại đáp án (chỉ đọc) — từ PracticeSession hoặc bài nộp trên Firestore
class PracticeAnswerReviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPracticeAnswerReviewBinding
    private val repository = PracticeFirestoreRepository()
    private var currentNumber = 1
    private var reviewQuestions: List<PracticeQuestion> = emptyList()
    private val optionBindings: List<ItemPracticeOptionBinding> by lazy {
        listOf(binding.optionA, binding.optionB, binding.optionC, binding.optionD)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPracticeAnswerReviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        binding.btnBack.setOnClickListener { finish() }
        binding.btnPrev.setOnClickListener { move(-1) }
        binding.btnNext.setOnClickListener { move(1) }

        if (PracticeSession.questions.isNotEmpty()) {
            reviewQuestions = PracticeSession.questions.toList()
            startReview()
            return
        }

        lifecycleScope.launch {
            val uid = FirebaseProvider.currentUid()
                ?: SessionManager(this@PracticeAnswerReviewActivity).getUid()
            val examId = intent.getStringExtra(PracticeSession.EXTRA_EXAM_ID).orEmpty()
            val setId = intent.getStringExtra(PracticeSession.EXTRA_SET_ID)
                ?.takeIf { it.isNotBlank() }
                ?: examId.substringBefore(':')
            val subId = intent.getStringExtra(PracticeSession.EXTRA_SUB_EXAM_ID)
                ?.takeIf { it.isNotBlank() }
                ?: examId.substringAfter(':', missingDelimiterValue = "")
            val attemptId = intent.getStringExtra(PracticeSession.EXTRA_ATTEMPT_ID).orEmpty()
            val review = repository.loadAttemptReview(
                uid = uid,
                setId = setId,
                subExamId = subId,
                attemptId = attemptId
            ).getOrNull()
            if (review == null || review.questions.isEmpty()) {
                Toast.makeText(
                    this@PracticeAnswerReviewActivity,
                    "Không có đáp án để xem lại",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
                return@launch
            }
            reviewQuestions = review.questions
            PracticeSession.questions = review.questions.map { it.copy() }.toMutableList()
            PracticeSession.setId = review.setId.ifBlank { setId }
            PracticeSession.subExamId = review.subExamId.ifBlank { subId }
            PracticeSession.currentExamId = review.examId.ifBlank { examId }
            startReview()
        }
    }

    private fun startReview() {
        if (reviewQuestions.isEmpty()) {
            Toast.makeText(this, "Không có đáp án để xem lại", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        currentNumber = intent.getIntExtra(
            PracticeSession.EXTRA_QUESTION_NUMBER,
            reviewQuestions.first().number
        )
        showQuestion(currentNumber)
    }

    private fun move(delta: Int) {
        val numbers = reviewQuestions.map { it.number }
        val index = numbers.indexOf(currentNumber)
        val next = numbers.getOrNull(index + delta) ?: return
        showQuestion(next)
    }

    private fun showQuestion(number: Int) {
        val question = reviewQuestions.firstOrNull { it.number == number } ?: return
        currentNumber = number
        val list = reviewQuestions
        val pos = list.indexOfFirst { it.number == number }.coerceAtLeast(0)
        binding.tvProgress.text = "${pos + 1} / ${list.size}"
        binding.tvTag.text = question.tag
        binding.tvQuestion.text = question.stem
        binding.tvTranslation.text = question.translation.ifBlank { "—" }
        binding.tvExplanation.text = question.explanation.ifBlank { "Chưa có giải thích." }

        val user = question.userAnswerIndex
        val correct = question.correctIndex
        val isWrong = user != null && user != correct
        binding.tvResultBadge.text = when {
            user == null -> "Chưa làm"
            isWrong -> getString(R.string.practice_wrong_label)
            else -> "Làm đúng"
        }
        binding.tvResultBadge.setTextColor(
            getColor(
                when {
                    user == null -> R.color.practice_pending_text
                    isWrong -> R.color.practice_wrong
                    else -> R.color.practice_correct
                }
            )
        )

        optionBindings.forEachIndexed { index, item ->
            val text = question.options.getOrNull(index)
            if (text == null) {
                item.root.visibility = View.GONE
            } else {
                item.root.visibility = View.VISIBLE
                bindOption(item, index, ('A' + index).toString(), text, question)
            }
        }
        renderNav()
    }

    private fun renderNav() {
        binding.questionNav.removeAllViews()
        reviewQuestions.forEach { q ->
            val item = ItemPracticeQuestionNavBinding.inflate(
                LayoutInflater.from(this), binding.questionNav, false
            )
            item.tvNumber.text = q.number.toString()
            val user = q.userAnswerIndex
            val bg = when {
                q.number == currentNumber -> R.drawable.bg_practice_q_current
                user == null -> R.drawable.bg_practice_q_todo
                user == q.correctIndex -> R.drawable.bg_practice_q_correct
                else -> R.drawable.bg_practice_q_wrong
            }
            item.tvNumber.setBackgroundResource(bg)
            item.tvNumber.setTextColor(
                getColor(
                    if (bg == R.drawable.bg_practice_q_todo) R.color.practice_text_secondary
                    else R.color.white
                )
            )
            item.flagDot.isVisible = q.flagged
            item.root.isClickable = true
            item.root.setOnClickListener { showQuestion(q.number) }
            binding.questionNav.addView(item.root)
        }
    }

    private fun bindOption(
        item: ItemPracticeOptionBinding,
        index: Int,
        letter: String,
        text: String,
        question: PracticeQuestion
    ) {
        item.tvLetter.text = letter
        item.tvOption.text = text
        item.tvOptionLabel.isVisible = false
        item.ivCheck.isVisible = false
        item.root.setBackgroundResource(R.drawable.bg_practice_option)
        item.tvLetter.setBackgroundResource(R.drawable.bg_practice_letter_default)
        item.tvLetter.setTextColor(getColor(R.color.practice_text_secondary))

        when {
            index == question.correctIndex -> {
                item.root.setBackgroundResource(R.drawable.bg_practice_option_correct)
                item.tvLetter.setBackgroundResource(R.drawable.bg_practice_letter_selected)
                item.tvLetter.setTextColor(getColor(R.color.white))
                item.tvOptionLabel.isVisible = true
                item.tvOptionLabel.text = getString(R.string.practice_correct_label)
                item.tvOptionLabel.setTextColor(getColor(R.color.practice_correct))
                item.ivCheck.isVisible = true
                item.ivCheck.setColorFilter(getColor(R.color.practice_correct))
            }
            question.userAnswerIndex == index && index != question.correctIndex -> {
                item.root.setBackgroundResource(R.drawable.bg_practice_option_wrong)
                item.tvOptionLabel.isVisible = true
                item.tvOptionLabel.text = getString(R.string.practice_your_choice)
                item.tvOptionLabel.setTextColor(getColor(R.color.practice_wrong))
            }
        }
    }
}
