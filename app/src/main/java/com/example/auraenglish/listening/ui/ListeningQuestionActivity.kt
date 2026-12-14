package com.example.auraenglish.listening.ui

import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.widget.SeekBar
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
import com.example.auraenglish.databinding.ActivityListeningQuestionBinding
import com.example.auraenglish.listening.data.ListeningExam
import com.example.auraenglish.listening.data.ListeningFirestoreRepository
import com.example.auraenglish.listening.data.ListeningQuestion
import com.example.auraenglish.listening.data.ListeningSession
import com.example.auraenglish.practice.helper.PracticeConfirmHelper
import com.example.auraenglish.ranking.data.ScoreRepository
import com.example.auraenglish.ranking.data.ScoreRules
import com.example.auraenglish.ranking.data.ScoreSource
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.TimeUnit

// Làm từng câu nghe: play URL/raw + dictation + check từ
class ListeningQuestionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityListeningQuestionBinding
    private lateinit var exam: ListeningExam
    private var questionIndex = 0
    private var player: MediaPlayer? = null
    private var userSeeking = false
    private val revealedIndexes = mutableSetOf<Int>()
    private val repository = ListeningFirestoreRepository()
    private val scoreRepository = ScoreRepository()
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val p = player ?: return
            if (!userSeeking && p.isPlaying) {
                val dur = p.duration.coerceAtLeast(1)
                binding.seekBar.progress = (p.currentPosition * 1000L / dur).toInt()
                binding.tvTime.text = getString(
                    R.string.listen_time_fmt,
                    formatMs(p.currentPosition),
                    formatMs(dur)
                )
            }
            handler.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityListeningQuestionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val examId = intent.getStringExtra(ListeningSession.EXTRA_EXAM_ID).orEmpty()
        val loaded = ListeningSession.examById(examId) ?: ListeningSession.currentExam
        if (loaded == null || loaded.questions.isEmpty()) {
            Toast.makeText(this, "Không có bài nghe", Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        exam = loaded
        questionIndex = intent.getIntExtra(ListeningSession.EXTRA_QUESTION, 0)
            .coerceIn(0, exam.questions.lastIndex)

        binding.tvExamTitle.text = exam.title
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmLeave()
        })
        binding.btnClose.setOnClickListener { confirmLeave() }
        binding.btnPlay.setOnClickListener { togglePlay() }
        binding.btnSubmit.setOnClickListener { submitCurrent() }
        binding.btnRevealAnswer.setOnClickListener { revealAnswer() }
        binding.btnPrev.setOnClickListener { moveQuestion(-1) }
        binding.btnNext.setOnClickListener { moveQuestion(1) }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val p = player ?: return
                val pos = (progress / 1000f * p.duration).toInt()
                binding.tvTime.text = getString(
                    R.string.listen_time_fmt,
                    formatMs(pos),
                    formatMs(p.duration)
                )
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val p = player ?: return
                val pos = ((seekBar?.progress ?: 0) / 1000f * p.duration).toInt()
                p.seekTo(pos)
                userSeeking = false
            }
        })

        showQuestion(questionIndex)
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        releasePlayer()
        super.onDestroy()
    }

    private fun confirmLeave() {
        PracticeConfirmHelper.showExitExam(this) {
            persistAttemptIfDone {
                finish()
            }
        }
    }

    private fun current(): ListeningQuestion = exam.questions[questionIndex]

    private fun showQuestion(index: Int) {
        questionIndex = index
        val q = current()
        binding.tvQuestionProgress.text = getString(
            R.string.listen_question_progress,
            index + 1,
            exam.questions.size
        )
        binding.tvBlankPattern.text = q.blankPattern
        binding.etAnswer.setText(q.userAnswer)
        binding.btnPrev.isEnabled = index > 0
        binding.btnPrev.alpha = if (index > 0) 1f else 0.4f
        binding.btnNext.isEnabled = index < exam.questions.lastIndex
        binding.btnNext.alpha = if (index < exam.questions.lastIndex) 1f else 0.4f
        binding.btnSubmit.text = getString(
            if (q.submitted) R.string.listen_resubmit else R.string.listen_submit
        )
        renderWordResult(q)
        renderReveal(q)
        preparePlayer(q)
    }

    private fun revealAnswer() {
        revealedIndexes.add(questionIndex)
        renderReveal(current())
    }

    private fun renderReveal(q: ListeningQuestion) {
        val revealed = questionIndex in revealedIndexes
        binding.btnRevealAnswer.isVisible = !revealed
        binding.tvRevealAnswer.isVisible = revealed
        if (revealed) {
            binding.tvRevealAnswer.text = getString(R.string.listen_answer_label) + ": " + q.answerText
            binding.tvBlankPattern.text = q.answerText
            binding.tvBlankPattern.setTextColor(getColor(R.color.listen_correct))
        }
    }

    private fun renderWordResult(q: ListeningQuestion) {
        if (!q.submitted || q.wordResults.isEmpty()) {
            if (questionIndex !in revealedIndexes) {
                binding.tvBlankPattern.text = q.blankPattern
                binding.tvBlankPattern.setTextColor(getColor(R.color.listen_blank))
            }
            binding.tvResultLabel.isVisible = false
            binding.tvWordResult.isVisible = false
            return
        }
        val green = getColor(R.color.listen_correct)
        val red = getColor(R.color.listen_wrong)
        val sb = SpannableStringBuilder()
        q.answerWords.forEachIndexed { i, word ->
            if (i > 0) sb.append(' ')
            val start = sb.length
            val ok = q.wordResults.getOrNull(i) == true
            if (ok) {
                sb.append(word)
                sb.setSpan(
                    ForegroundColorSpan(green),
                    start,
                    sb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            } else {
                val letters = word.count { it.isLetterOrDigit() }.coerceAtLeast(1)
                val punct = word.filterNot { it.isLetterOrDigit() }
                sb.append("*".repeat(letters))
                sb.append(punct)
                sb.setSpan(
                    ForegroundColorSpan(red),
                    start,
                    sb.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
            }
        }
        binding.tvBlankPattern.text = sb
        binding.tvResultLabel.isVisible = true
        binding.tvWordResult.isVisible = true
        binding.tvWordResult.text = sb
    }

    private fun submitCurrent() {
        val q = current()
        val input = binding.etAnswer.text?.toString().orEmpty().trim()
        if (input.isBlank()) {
            Toast.makeText(this, R.string.listen_empty_answer, Toast.LENGTH_SHORT).show()
            return
        }
        q.userAnswer = input
        q.wordResults = ListeningSession.checkAnswer(q, input)
        q.submitted = true
        ListeningSession.refreshProgress(exam)
        binding.btnSubmit.text = getString(R.string.listen_resubmit)
        renderWordResult(q)
        if (exam.answeredCount >= exam.questions.size) {
            persistAttemptIfDone()
        }
    }

    private fun persistAttemptIfDone(onComplete: (() -> Unit)? = null) {
        ListeningSession.refreshProgress(exam)
        if (exam.answeredCount <= 0) {
            onComplete?.invoke()
            return
        }
        val uid = FirebaseProvider.currentUid() ?: SessionManager(this).getUid()
        lifecycleScope.launch {
            runCatching {
                repository.saveListeningAttempt(
                    uid = uid,
                    examId = exam.id,
                    examTitle = exam.title,
                    correctCount = exam.correctCount,
                    totalCount = exam.questions.size
                )
            }
            scoreRepository.awardPoints(
                uid = uid,
                source = ScoreSource.LISTENING,
                refId = exam.id,
                points = ScoreRules.LISTENING_LESSON
            )
            onComplete?.invoke()
        }
    }

    private fun moveQuestion(delta: Int) {
        val next = questionIndex + delta
        if (next !in exam.questions.indices) return
        current().userAnswer = binding.etAnswer.text?.toString().orEmpty()
        showQuestion(next)
    }

    private fun preparePlayer(q: ListeningQuestion) {
        handler.removeCallbacks(tick)
        releasePlayer()
        when {
            q.audioUrl.isNotBlank() -> {
                player = ExamMediaHelper.preparePlayer(
                    context = this,
                    raw = q.audioUrl,
                    onReady = { p -> onPlayerReady(p) },
                    onError = {
                        Toast.makeText(this, "Không phát được audio", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            q.audioRes != 0 -> {
                try {
                    player = MediaPlayer.create(this, q.audioRes)?.also { onPlayerReady(it) }
                } catch (_: Exception) {
                    Toast.makeText(this, "Không phát được audio", Toast.LENGTH_SHORT).show()
                }
            }
            else -> {
                binding.seekBar.progress = 0
                binding.tvTime.text = getString(R.string.listen_time_fmt, "0:00", "0:00")
                Toast.makeText(this, "Câu này chưa có audio", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun onPlayerReady(p: MediaPlayer) {
        p.setOnCompletionListener {
            binding.btnPlay.setImageResource(R.drawable.ic_listen_play)
            binding.seekBar.progress = 1000
            binding.tvTime.text = getString(
                R.string.listen_time_fmt,
                formatMs(p.duration),
                formatMs(p.duration)
            )
        }
        binding.seekBar.progress = 0
        binding.tvTime.text = getString(
            R.string.listen_time_fmt,
            formatMs(0),
            formatMs(p.duration)
        )
        binding.btnPlay.setImageResource(R.drawable.ic_listen_play)
        handler.post(tick)
    }

    private fun togglePlay() {
        val p = player ?: return
        try {
            if (p.isPlaying) {
                p.pause()
                binding.btnPlay.setImageResource(R.drawable.ic_listen_play)
            } else {
                p.start()
                binding.btnPlay.setImageResource(R.drawable.ic_listen_pause)
            }
        } catch (_: Exception) {
            Toast.makeText(this, "Audio chưa sẵn sàng", Toast.LENGTH_SHORT).show()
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
    }

    private fun formatMs(ms: Int): String {
        val m = TimeUnit.MILLISECONDS.toMinutes(ms.toLong())
        val s = TimeUnit.MILLISECONDS.toSeconds(ms.toLong()) % 60
        return String.format(Locale.US, "%d:%02d", m, s)
    }
}
