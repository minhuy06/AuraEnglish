package com.example.auraenglish.room.ui

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.auraenglish.R
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.databinding.ActivityRoomExamBinding
import com.example.auraenglish.practice.helper.PracticeConfirmHelper
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.room.data.RoomSessionConfig
import com.example.auraenglish.room.viewmodel.RoomExamUiState
import com.example.auraenglish.room.viewmodel.RoomViewModel
import java.util.Locale

class RoomExamActivity : AppCompatActivity() {

    private lateinit var binding: ActivityRoomExamBinding
    private val viewModel: RoomViewModel by viewModels()

    private val roomCode: String by lazy {
        intent.getStringExtra(EXTRA_ROOM_CODE).orEmpty().trim().uppercase()
    }

    private var totalDurationMillis: Long = 5 * 60_000L
    private var remainingMillis: Long = -1L
    private var countDownTimer: CountDownTimer? = null
    private var hasStartedTimer: Boolean = false
    private var hasSubmitted: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityRoomExamBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (roomCode.isBlank()) {
            showToast("Thiếu mã phòng thi.")
            finish()
            return
        }

        remainingMillis = savedInstanceState?.getLong(KEY_REMAINING_MILLIS, -1L) ?: -1L

        setupViews()
        observeViewModel()
        setupListeners()

        viewModel.loadExamRoom(roomCode)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (remainingMillis >= 0L) {
            outState.putLong(KEY_REMAINING_MILLIS, remainingMillis)
        }
    }

    override fun onDestroy() {
        countDownTimer?.cancel()
        countDownTimer = null
        super.onDestroy()
    }

    private fun setupViews() = with(binding) {
        val basePadding = resources.getDimensionPixelSize(R.dimen.room_screen_padding)
        ViewCompat.setOnApplyWindowInsetsListener(rootRoomExam) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(
                basePadding + bars.left,
                basePadding + bars.top,
                basePadding + bars.right,
                basePadding + bars.bottom
            )
            insets
        }
        setExamControlsEnabled(false)
    }

    private fun observeViewModel() {
        viewModel.examRoomState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> setExamControlsEnabled(false)
                is UiState.Success -> bindRoomConfig(state.data)
                is UiState.Error -> {
                    showToast(state.message)
                    finish()
                }
                UiState.Idle -> Unit
            }
        }

        viewModel.memberCount.observe(this) { count ->
            binding.tvRoomExamLiveStatus.text = getString(
                R.string.room_exam_live_status_fmt,
                count.coerceAtLeast(1)
            )
        }

        viewModel.examState.observe(this) { state ->
            bindExamState(state)
        }

        viewModel.submitState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> setExamControlsEnabled(false)
                is UiState.Success -> {
                    val xpBonus = state.data
                    viewModel.resetSubmitState()
                    startActivity(
                        Intent(this, RoomRankingActivity::class.java)
                            .putExtra(RoomRankingActivity.EXTRA_ROOM_CODE, roomCode)
                            .putExtra(RoomRankingActivity.EXTRA_XP_BONUS, xpBonus)
                    )
                    finish()
                }
                is UiState.Error -> {
                    hasSubmitted = false
                    setExamControlsEnabled(true)
                    showToast(state.message)
                    viewModel.resetSubmitState()
                }
                UiState.Idle -> Unit
            }
        }
    }

    private fun bindRoomConfig(room: RoomSessionConfig) = with(binding) {
        totalDurationMillis = room.durationMinutes.coerceAtLeast(1) * 60_000L
        if (remainingMillis < 0L) {
            remainingMillis = totalDurationMillis
        }

        tvRoomExamHeader.text = getString(R.string.room_exam_header_fmt, room.code, room.topic.label)
        tvRoomExamTimer.text = formatTimer(remainingMillis)
        setExamControlsEnabled(true)

        if (!hasStartedTimer) {
            hasStartedTimer = true
            startTimer(remainingMillis)
        }
    }

    private fun setExamControlsEnabled(enabled: Boolean) = with(binding) {
        roomOptA.isEnabled = enabled
        roomOptB.isEnabled = enabled
        roomOptC.isEnabled = enabled
        roomOptD.isEnabled = enabled
        btnRoomNextOrSubmit.isEnabled = enabled
        val isFirst = viewModel.examState.value?.isFirst ?: true
        btnRoomPrevQuestion.isEnabled = enabled && !isFirst
        btnRoomPrevQuestion.alpha = if (enabled && !isFirst) 1f else 0.5f
    }

    private fun bindExamState(state: RoomExamUiState) = with(binding) {
        val currentNumber = state.currentIndex + 1
        pbRoomExam.progress = if (state.totalCount > 0) {
            (currentNumber * 100) / state.totalCount
        } else {
            0
        }
        tvRoomExamCounter.text = getString(
            R.string.room_exam_progress_fmt,
            currentNumber,
            state.totalCount
        )

        val question = state.question
        tvRoomQuestionLabel.text = getString(R.string.grammar_question_label_format, question.number)
        tvRoomQuestionText.text = question.question

        val optionViews = listOf(
            Triple(roomOptA, tvRoomOptALetter, tvRoomOptAText),
            Triple(roomOptB, tvRoomOptBLetter, tvRoomOptBText),
            Triple(roomOptC, tvRoomOptCLetter, tvRoomOptCText),
            Triple(roomOptD, tvRoomOptDLetter, tvRoomOptDText)
        )

        optionViews.forEachIndexed { index, (container, letter, textView) ->
            textView.text = question.options.getOrElse(index) { "" }
            styleOption(container, letter, isSelected = state.selectedOptionIndex == index)
        }

        btnRoomNextOrSubmit.setText(
            if (state.isLast) R.string.grammar_btn_submit else R.string.grammar_btn_next
        )
        val isBusy = viewModel.submitState.value is UiState.Loading
        btnRoomPrevQuestion.isEnabled = !isBusy && !state.isFirst
        btnRoomPrevQuestion.alpha = if (!isBusy && !state.isFirst) 1f else 0.5f
    }

    private fun styleOption(container: LinearLayout, letter: TextView, isSelected: Boolean) {
        container.setBackgroundResource(
            if (isSelected) R.drawable.bg_grammar_option_selected
            else R.drawable.bg_grammar_option_default
        )
        letter.setBackgroundResource(
            if (isSelected) R.drawable.bg_grammar_circle_selected
            else R.drawable.bg_grammar_circle_default
        )
        letter.setTextColor(
            ContextCompat.getColor(
                this,
                if (isSelected) R.color.white else R.color.room_text_primary
            )
        )
    }

    private fun setupListeners() = with(binding) {
        btnExitRoomExam.setOnClickDebounced {
            confirmExitExam()
        }

        onBackPressedDispatcher.addCallback(this@RoomExamActivity) {
            confirmExitExam()
        }

        roomOptA.setOnClickListener { viewModel.selectOption(0) }
        roomOptB.setOnClickListener { viewModel.selectOption(1) }
        roomOptC.setOnClickListener { viewModel.selectOption(2) }
        roomOptD.setOnClickListener { viewModel.selectOption(3) }

        btnRoomPrevQuestion.setOnClickListener {
            viewModel.goPrevious()
            scrollRoomExam.smoothScrollTo(0, 0)
        }

        btnRoomNextOrSubmit.setOnClickDebounced(350L) {
            val state = viewModel.examState.value ?: return@setOnClickDebounced
            if (state.isLast) {
                PracticeConfirmHelper.showSubmitExam(
                    activity = this@RoomExamActivity,
                    unansweredCount = viewModel.getUnansweredCount()
                ) {
                    submitExam()
                }
            } else {
                viewModel.goNext()
                scrollRoomExam.smoothScrollTo(0, 0)
            }
        }
    }

    private fun confirmExitExam() {
        PracticeConfirmHelper.showExitExam(this) {
            countDownTimer?.cancel()
            countDownTimer = null
            viewModel.leaveRoom {
                if (!isFinishing && !isDestroyed) {
                    finish()
                }
            }
        }
    }

    private fun startTimer(durationMillis: Long) {
        countDownTimer?.cancel()
        if (durationMillis <= 0L) {
            remainingMillis = 0L
            binding.tvRoomExamTimer.text = formatTimer(0L)
            showToast(R.string.room_exam_time_up)
            submitExam()
            return
        }

        countDownTimer = object : CountDownTimer(durationMillis, TIMER_INTERVAL_MS) {
            override fun onTick(millisUntilFinished: Long) {
                remainingMillis = millisUntilFinished
                binding.tvRoomExamTimer.text = formatTimer(millisUntilFinished)
            }

            override fun onFinish() {
                remainingMillis = 0L
                binding.tvRoomExamTimer.text = formatTimer(0L)
                if (!hasSubmitted && !isFinishing && !isDestroyed) {
                    showToast(R.string.room_exam_time_up)
                    submitExam()
                }
            }
        }.start()
    }

    private fun submitExam() {
        if (hasSubmitted) return
        hasSubmitted = true
        countDownTimer?.cancel()
        countDownTimer = null

        val elapsedSeconds = ((totalDurationMillis - remainingMillis.coerceAtLeast(0L)) / 1000L)
            .toInt()
            .coerceAtLeast(1)
        viewModel.submitRoomExam(elapsedSeconds)
    }

    private fun formatTimer(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(Locale.US, "⏱ %02d:%02d", minutes, seconds)
    }

    companion object {
        const val EXTRA_ROOM_CODE = "extra_room_code"
        private const val KEY_REMAINING_MILLIS = "room_exam_remaining_millis"
        private const val TIMER_INTERVAL_MS = 1000L
    }
}
