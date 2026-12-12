package com.example.auraenglish.practice.ui

import android.content.Intent
import android.media.MediaPlayer
import android.os.Bundle
import android.view.LayoutInflater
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
import com.example.auraenglish.core.media.ExamMediaHelper
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityPracticePart5Binding
import com.example.auraenglish.databinding.ItemPracticeOptionBinding
import com.example.auraenglish.databinding.ItemPracticeQuestionNavBinding
import com.example.auraenglish.practice.data.PracticeExam
import com.example.auraenglish.practice.data.PracticeFirestoreRepository
import com.example.auraenglish.practice.data.PracticeQuestion
import com.example.auraenglish.practice.data.PracticeSession
import com.example.auraenglish.practice.helper.PracticeConfirmHelper
import com.example.auraenglish.practice.helper.PracticeWordHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Màn làm bài theo Part — dữ liệu từ PracticeSession (kho đề)
class PracticePart5Activity : AppCompatActivity() {

    private lateinit var binding: ActivityPracticePart5Binding
    private var exam: PracticeExam? = null
    private var currentNumber = 1
    private var player: MediaPlayer? = null
    private var audioReady = false
    private val revealedNumbers = mutableSetOf<Int>()
    private val repository = PracticeFirestoreRepository()
    private val optionBindings: List<ItemPracticeOptionBinding> by lazy {
        listOf(binding.optionA, binding.optionB, binding.optionC, binding.optionD)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityPracticePart5Binding.inflate(layoutInflater)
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
            finish()
            return
        }

        intent.getStringExtra(PracticeSession.EXTRA_SET_ID)?.takeIf { it.isNotBlank() }?.let {
            PracticeSession.setId = it
        }
        intent.getStringExtra(PracticeSession.EXTRA_SUB_EXAM_ID)?.let {
            PracticeSession.subExamId = it
        }
        PracticeSession.activePart = intent.getIntExtra(
            PracticeSession.EXTRA_PART_NUMBER,
            PracticeSession.activePart
        )
        val allQuestions = PracticeSession.allQuestionsInOrder()
        currentNumber = intent.getIntExtra(
            PracticeSession.EXTRA_QUESTION_NUMBER,
            allQuestions.firstOrNull()?.number ?: 1
        )

        binding.tvExamTitle.text = exam?.title.orEmpty()
        binding.progressBar.max = allQuestions.size.coerceAtLeast(1)
        binding.progressBar.progressDrawable = getDrawable(R.drawable.bg_practice_progress_bar)

        PracticeWordHelper.enableSelection(
            activity = this,
            textView = binding.tvQuestion,
            questionNumber = { currentNumber },
            onWordAdded = { refreshQuestionText() }
        )

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmExit()
        })
        binding.btnClose.setOnClickListener { confirmExit() }
        binding.btnViewFlagged.setOnClickListener {
            startActivity(
                Intent(this, PracticeBookmarkedActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, examId)
            )
        }
        binding.btnBookmark.setOnClickListener { toggleBookmark() }
        binding.btnPrev.setOnClickListener { moveQuestion(-1) }
        binding.btnNext.setOnClickListener { moveQuestion(1) }
        binding.btnPlayAudio.setOnClickListener { toggleAudio() }
        binding.btnRevealAnswer.setOnClickListener {
            revealedNumbers.add(currentNumber)
            showQuestion(currentNumber)
        }

        showQuestion(currentNumber)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // Mở lại từ danh sách đánh dấu: nhảy tới câu được chọn, không tạo thêm Activity
        intent.getStringExtra(PracticeSession.EXTRA_SET_ID)?.takeIf { it.isNotBlank() }?.let {
            PracticeSession.setId = it
        }
        intent.getStringExtra(PracticeSession.EXTRA_SUB_EXAM_ID)?.let {
            PracticeSession.subExamId = it
        }
        val number = intent.getIntExtra(
            PracticeSession.EXTRA_QUESTION_NUMBER,
            currentNumber
        )
        PracticeSession.activePart = intent.getIntExtra(
            PracticeSession.EXTRA_PART_NUMBER,
            PracticeSession.questionByNumber(number)?.part ?: PracticeSession.activePart
        )
        showQuestion(number)
    }

    override fun onPause() {
        persistDraft()
        super.onPause()
    }

    override fun onDestroy() {
        releasePlayer()
        super.onDestroy()
    }

    private fun moveQuestion(delta: Int) {
        val numbers = PracticeSession.allQuestionsInOrder().map { it.number }
        val index = numbers.indexOf(currentNumber)
        val next = numbers.getOrNull(index + delta)
        if (next == null) {
            if (delta > 0) confirmSubmit()
            return
        }
        showQuestion(next)
    }

    private fun confirmExit() {
        PracticeConfirmHelper.showExitExam(this) {
            persistDraft {
                finish()
            }
        }
    }

    private fun persistDraft(onDone: (() -> Unit)? = null) {
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            repository.saveDraft(uid)
            onDone?.invoke()
        }
    }

    private fun confirmSubmit() {
        val unanswered = PracticeSession.questions.count { !it.isAnswered }
        PracticeConfirmHelper.showSubmitExam(
            activity = this,
            unansweredCount = unanswered
        ) {
            startActivity(
                Intent(this, PracticeResultActivity::class.java)
                    .putExtra(PracticeSession.EXTRA_EXAM_ID, exam?.id.orEmpty())
                    .putExtra(PracticeSession.EXTRA_SET_ID, PracticeSession.setId)
                    .putExtra(PracticeSession.EXTRA_SUB_EXAM_ID, PracticeSession.subExamId)
            )
        }
    }

    private fun toggleBookmark() {
        val question = PracticeSession.questionByNumber(currentNumber) ?: return
        val flagged = PracticeSession.toggleFlag(currentNumber)
        binding.btnBookmark.alpha = if (flagged) 1f else 0.4f
        refreshFlagBanner()
        renderQuestionNav()
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            repository.setBookmark(uid, exam?.id.orEmpty(), question.copy(flagged = flagged), flagged)
        }
    }

    private fun showQuestion(number: Int) {
        val question = PracticeSession.questionByNumber(number) ?: return
        currentNumber = number
        PracticeSession.activePart = question.part

        val list = PracticeSession.allQuestionsInOrder()
        val pos = list.indexOfFirst { it.number == number }.coerceAtLeast(0)
        binding.tvTimer.text = "Part ${question.part}"
        binding.tvQuestionProgress.text = getString(R.string.practice_question_progress, pos + 1, list.size)
        binding.tvAnsweredCount.text = getString(
            R.string.practice_answered_count,
            list.count { it.isAnswered }
        )
        binding.progressBar.max = list.size.coerceAtLeast(1)
        binding.progressBar.progress = list.count { it.isAnswered }
        binding.tvTag.text = question.tag
        refreshQuestionText()
        binding.btnBookmark.alpha = if (question.flagged) 1f else 0.4f
        bindQuestionMedia(question)

        val revealed = number in revealedNumbers
        optionBindings.forEachIndexed { index, item ->
            val text = question.options.getOrNull(index)
            if (text == null) {
                item.root.visibility = View.GONE
            } else {
                item.root.visibility = View.VISIBLE
                bindOption(item, index, ('A' + index).toString(), text, question, revealed)
            }
        }
        binding.btnRevealAnswer.isVisible = !revealed
        binding.tvRevealExplanation.isVisible = revealed
        if (revealed) {
            val letter = ('A' + question.correctIndex).toString()
            val explain = question.explanation.trim().ifBlank { "Chưa có giải thích." }
            binding.tvRevealExplanation.text = "Đáp án $letter. $explain"
        }

        refreshFlagBanner()
        renderQuestionNav()

        val isLast = pos == list.lastIndex
        binding.btnNext.text = getString(
            if (isLast) R.string.practice_submit_next else R.string.practice_next_question
        )
    }

    private fun refreshQuestionText() {
        val question = PracticeSession.questionByNumber(currentNumber) ?: return
        val stem = question.stem
        binding.tvQuestion.isVisible = stem.isNotBlank() && stem != "[Part ${question.part}]"
        if (binding.tvQuestion.isVisible) {
            PracticeWordHelper.highlightSavedWords(binding.tvQuestion, stem)
        }
    }

    private fun bindQuestionMedia(question: PracticeQuestion) {
        releasePlayer()
        audioReady = false
        binding.btnPlayAudio.setImageResource(R.drawable.ic_listen_play)

        val hasImage = question.imageUrl.isNotBlank()
        binding.ivQuestionImage.isVisible = hasImage
        if (hasImage) {
            binding.ivQuestionImage.setImageDrawable(null)
            lifecycleScope.launch {
                val bitmap = withContext(Dispatchers.IO) {
                    ExamMediaHelper.loadBitmap(this@PracticePart5Activity, question.imageUrl)
                }
                if (currentNumber != question.number) return@launch
                if (bitmap != null) {
                    binding.ivQuestionImage.setImageBitmap(bitmap)
                    binding.ivQuestionImage.isVisible = true
                } else {
                    binding.ivQuestionImage.isVisible = false
                    Toast.makeText(this@PracticePart5Activity, "Không tải được ảnh câu hỏi", Toast.LENGTH_SHORT).show()
                }
            }
        }

        val hasAudio = question.audioUrl.isNotBlank()
        binding.audioBar.isVisible = hasAudio
        if (!hasAudio) return

        binding.tvAudioHint.text = "Đang tải audio…"
        player = ExamMediaHelper.preparePlayer(
            context = this,
            raw = question.audioUrl,
            onReady = { p ->
                if (currentNumber != question.number) {
                    p.release()
                    return@preparePlayer
                }
                audioReady = true
                binding.tvAudioHint.text = "Chạm để nghe audio"
                p.setOnCompletionListener {
                    binding.btnPlayAudio.setImageResource(R.drawable.ic_listen_play)
                }
            },
            onError = {
                if (currentNumber != question.number) return@preparePlayer
                audioReady = false
                binding.tvAudioHint.text = "Không phát được audio"
                Toast.makeText(this, "Không phát được audio câu hỏi", Toast.LENGTH_SHORT).show()
            }
        )
    }

    private fun toggleAudio() {
        val p = player
        if (p == null || !audioReady) {
            Toast.makeText(this, "Audio chưa sẵn sàng", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            if (p.isPlaying) {
                p.pause()
                binding.btnPlayAudio.setImageResource(R.drawable.ic_listen_play)
            } else {
                p.start()
                binding.btnPlayAudio.setImageResource(R.drawable.ic_listen_pause)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Không phát được audio", Toast.LENGTH_SHORT).show()
        }
    }

    private fun releasePlayer() {
        player?.run {
            runCatching {
                if (isPlaying) stop()
                release()
            }
        }
        player = null
        audioReady = false
    }

    private fun refreshFlagBanner() {
        val count = PracticeSession.questions.count { it.flagged }
        binding.flagBanner.isVisible = count > 0
        binding.tvFlagBanner.text = getString(R.string.practice_flagged_banner, count)
    }

    private fun renderQuestionNav() {
        binding.questionNav.removeAllViews()
        PracticeSession.allQuestionsInOrder().forEach { q ->
            val item = ItemPracticeQuestionNavBinding.inflate(
                LayoutInflater.from(this), binding.questionNav, false
            )
            item.tvNumber.text = q.number.toString()
            when {
                q.number == currentNumber -> {
                    item.tvNumber.setBackgroundResource(R.drawable.bg_practice_q_current)
                    item.tvNumber.setTextColor(getColor(R.color.white))
                }
                q.isAnswered -> {
                    item.tvNumber.setBackgroundResource(R.drawable.bg_practice_q_done)
                    item.tvNumber.setTextColor(getColor(R.color.practice_primary))
                }
                else -> {
                    item.tvNumber.setBackgroundResource(R.drawable.bg_practice_q_todo)
                    item.tvNumber.setTextColor(getColor(R.color.practice_text_secondary))
                }
            }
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
        question: PracticeQuestion,
        revealed: Boolean
    ) {
        item.tvLetter.text = letter
        val showText = revealed || !question.hideOptions
        item.tvOption.text = if (showText) text else ""
        item.tvOption.isVisible = showText && text.isNotBlank()
        val selected = question.userAnswerIndex == index
        val isCorrect = revealed && index == question.correctIndex
        item.root.setBackgroundResource(
            when {
                isCorrect -> R.drawable.bg_practice_option_correct
                selected -> R.drawable.bg_practice_option_selected
                else -> R.drawable.bg_practice_option
            }
        )
        item.tvLetter.setBackgroundResource(
            if (selected && !isCorrect) R.drawable.bg_practice_letter_selected else R.drawable.bg_practice_letter_default
        )
        item.tvLetter.setTextColor(
            getColor(
                when {
                    isCorrect -> R.color.practice_correct
                    selected -> R.color.white
                    else -> R.color.practice_text_secondary
                }
            )
        )
        item.ivCheck.isVisible = selected || isCorrect
        item.tvOptionLabel.isVisible = isCorrect
        if (isCorrect) {
            item.tvOptionLabel.text = getString(R.string.practice_correct_label)
            item.tvOptionLabel.setTextColor(getColor(R.color.practice_correct))
        }
        item.root.setOnClickListener {
            PracticeSession.setAnswer(question.number, index)
            persistDraft()
            showQuestion(currentNumber)
        }
    }
}
