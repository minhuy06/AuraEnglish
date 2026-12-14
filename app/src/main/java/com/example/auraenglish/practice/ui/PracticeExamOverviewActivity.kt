package com.example.auraenglish.practice.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.core.ui.UserFacingError
import com.example.auraenglish.databinding.ActivityPracticeExamOverviewBinding
import com.example.auraenglish.databinding.ItemPracticePartBinding
import com.example.auraenglish.practice.data.ExamStatus
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticePart
import com.example.auraenglish.practice.data.PracticeSession
import com.example.auraenglish.practice.helper.PracticeConfirmHelper
import com.example.auraenglish.practice.helper.PracticeSearchHelper
import kotlinx.coroutines.launch

// Tổng quan một đề con — tải câu hỏi + khôi phục draft
class PracticeExamOverviewActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPracticeExamOverviewBinding
    private var exam: PracticeExam? = null
    private val repository = PracticeFirestoreRepository()
    private var loading = false
    private var setId: String = ""
    private var subExamId: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPracticeExamOverviewBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        setId = intent.getStringExtra(PracticeSession.EXTRA_SET_ID)
            ?: intent.getStringExtra(PracticeSession.EXTRA_EXAM_ID)
            ?: PracticeSession.setId
        subExamId = intent.getStringExtra(PracticeSession.EXTRA_SUB_EXAM_ID)
            ?: PracticeSession.subExamId
        if (setId.isBlank()) {
            Toast.makeText(this, "Không có mã đề", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmLeave()
        })
        binding.btnBack.setOnClickListener { confirmLeave() }
        binding.btnSearch.setOnClickListener { openSearch() }
        binding.btnContinue.setOnClickListener { openFirstQuestion() }
        binding.btnFinishExam.setOnClickListener { confirmSubmit() }
        binding.btnContinue.isEnabled = false

        loadExam()
    }

    override fun onResume() {
        super.onResume()
        exam?.let { refreshParts(it) }
    }

    private fun loadExam() {
        if (loading) return
        loading = true
        Toast.makeText(this, "Đang tải đề từ kho đề…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val result = repository.loadSubExamForPractice(setId, subExamId)
            if (result.isFailure) {
                loading = false
                UserFacingError.toastIfUserAction(
                    this@PracticeExamOverviewActivity,
                    result.exceptionOrNull(),
                    "Không tải được đề",
                    showEvenIfTechnical = true
                )
                finish()
                return@launch
            }
            val uid = FirebaseProvider.currentUid() ?: SessionManager(this@PracticeExamOverviewActivity).getUid()
            val draft = repository.loadDraft(uid, setId, subExamId).getOrNull()
            if (draft != null) {
                PracticeSession.applyDraftAnswers(draft.first, draft.second)
            }
            loading = false
            val loaded = result.getOrThrow()
            exam = loaded
            bindExam(loaded)
            if (PracticeSession.questions.any { it.isAnswered }) {
                Toast.makeText(
                    this@PracticeExamOverviewActivity,
                    "Đã khôi phục bài làm dở",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun bindExam(loaded: PracticeExam) {
        val title = loaded.title.ifBlank {
            getString(R.string.practice_exam_detail_title, loaded.index)
        }
        binding.tvHeroTitle.text = title
        binding.tvHeroMeta.text = loaded.meta.ifBlank {
            repository.formatExamMeta(PracticeSession.questions.size, loaded.durationMinutes)
        }
        val hasProgress = PracticeSession.questions.any { it.isAnswered }
        binding.btnContinue.text = if (!hasProgress && loaded.status == ExamStatus.TODO) {
            getString(R.string.practice_start)
        } else {
            getString(R.string.practice_continue)
        }
        binding.btnContinue.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_practice_play, 0, 0, 0)
        binding.btnContinue.compoundDrawablePadding = (8 * resources.displayMetrics.density).toInt()
        binding.btnContinue.isEnabled = loaded.parts.any { it.total > 0 }
        refreshParts(loaded)
    }

    private fun refreshParts(loaded: PracticeExam) {
        val parts = PracticeSession.partsFromQuestions(PracticeSession.questions)
        val qCount = PracticeSession.questions.size
        val duration = loaded.durationMinutes.takeIf { it > 0 }
            ?: repository.estimateDurationMinutes(qCount)
        val skill = loaded.skillType
        val meta = repository.formatExamMeta(qCount, duration, skill)
        exam = loaded.copy(parts = parts, durationMinutes = duration, meta = meta, skillType = skill)
        PracticeSession.exam = exam
        PracticeSession.skillType = skill
        binding.tvHeroMeta.text = meta
        val partBindings = listOf(
            binding.part1, binding.part2, binding.part3, binding.part4,
            binding.part5, binding.part6, binding.part7
        )
        parts.forEachIndexed { index, part ->
            val show = skill.includesPart(part.number) && part.total > 0
            partBindings[index].root.isVisible = show
            if (show) bindPart(partBindings[index], part)
        }
    }

    private fun openSearch() {
        val current = exam ?: return
        PracticeSearchHelper.show(
            activity = this,
            hint = "Ví dụ: Part 5, đọc hiểu…",
            onApply = { query ->
                val matched = current.parts.filter {
                    it.title.contains(query, ignoreCase = true) ||
                        it.number.toString() == query.trim()
                }
                when {
                    query.isBlank() -> Toast.makeText(this, "Hiển thị tất cả Part", Toast.LENGTH_SHORT).show()
                    matched.isEmpty() -> Toast.makeText(this, R.string.practice_search_empty, Toast.LENGTH_SHORT).show()
                    else -> {
                        val names = matched.joinToString { "Part ${it.number}" }
                        Toast.makeText(this, "Tìm thấy: $names", Toast.LENGTH_LONG).show()
                        matched.firstOrNull { it.total > 0 }?.let { openPart(it.number) }
                    }
                }
            },
            onClear = {
                Toast.makeText(this, "Đã xóa tìm kiếm Part", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun confirmLeave() {
        if (PracticeSession.questions.any { it.isAnswered }) {
            PracticeConfirmHelper.showExitExam(this) {
                lifecycleScope.launch {
                    val uid = FirebaseProvider.currentUid()
                        ?: SessionManager(this@PracticeExamOverviewActivity).getUid()
                    repository.saveDraft(uid)
                    finish()
                }
            }
        } else {
            finish()
        }
    }

    private fun confirmSubmit() {
        val unanswered = PracticeSession.questions.count { !it.isAnswered }
        PracticeConfirmHelper.showSubmitExam(
            activity = this,
            unansweredCount = unanswered
        ) { goToResult() }
    }

    private fun goToResult() {
        val current = exam ?: return
        startActivity(
            Intent(this, PracticeResultActivity::class.java)
                .putExtra(PracticeSession.EXTRA_EXAM_ID, current.id)
                .putExtra(PracticeSession.EXTRA_SET_ID, setId)
                .putExtra(PracticeSession.EXTRA_SUB_EXAM_ID, subExamId)
        )
    }

    private fun bindPart(item: ItemPracticePartBinding, part: PracticePart) {
        item.tvPartIndex.text = part.number.toString()
        item.tvPartTitle.text = part.title
        item.tvPartProgress.text = getString(R.string.practice_part_progress, part.done, part.total)
        val colorId = resources.getIdentifier(part.colorResName, "color", packageName)
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * resources.displayMetrics.density
            setColor(getColor(if (colorId != 0) colorId else R.color.practice_primary))
        }
        item.tvPartIndex.background = bg
        item.progressFill.post {
            val parentWidth = (item.progressFill.parent as View).width
            val width = if (part.total <= 0) {
                0
            } else {
                (parentWidth * part.done / part.total.toFloat()).toInt()
            }
            item.progressFill.layoutParams = item.progressFill.layoutParams.apply {
                this.width = width.coerceAtLeast(0)
            }
            item.progressFill.requestLayout()
        }
        item.root.isClickable = part.total > 0
        item.root.isFocusable = part.total > 0
        item.root.alpha = if (part.total > 0) 1f else 0.45f
        item.root.setOnClickListener {
            if (part.total > 0) {
                openPart(part.number)
            } else {
                Toast.makeText(this, "Part ${part.number} chưa có câu hỏi", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun openFirstQuestion() {
        val firstUnanswered = PracticeSession.allQuestionsInOrder().firstOrNull { !it.isAnswered }
        val first = firstUnanswered ?: PracticeSession.allQuestionsInOrder().firstOrNull() ?: return
        openQuestion(first.part, first.number)
    }

    private fun openPart(partNumber: Int) {
        val firstQuestion = PracticeSession.questionsForPart(partNumber).firstOrNull()?.number ?: return
        openQuestion(partNumber, firstQuestion)
    }

    private fun openQuestion(partNumber: Int, questionNumber: Int) {
        val current = exam ?: return
        PracticeSession.activePart = partNumber
        startActivity(
            Intent(this, PracticePart5Activity::class.java)
                .putExtra(PracticeSession.EXTRA_EXAM_ID, current.id)
                .putExtra(PracticeSession.EXTRA_SET_ID, setId)
                .putExtra(PracticeSession.EXTRA_SUB_EXAM_ID, subExamId)
                .putExtra(PracticeSession.EXTRA_PART_NUMBER, partNumber)
                .putExtra(PracticeSession.EXTRA_QUESTION_NUMBER, questionNumber)
        )
    }
}
