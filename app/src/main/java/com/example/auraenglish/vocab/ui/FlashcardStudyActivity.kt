package com.example.auraenglish.vocab.ui

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.auraenglish.R
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.databinding.ActivityFlashcardStudyBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visibleIf
import com.example.auraenglish.vocab.data.VocabWordUiModel
import com.example.auraenglish.vocab.helper.VocabTtsHelper
import com.example.auraenglish.vocab.viewmodel.FlashcardSessionState
import com.example.auraenglish.vocab.viewmodel.VocabViewModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class FlashcardStudyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityFlashcardStudyBinding
    private val viewModel: VocabViewModel by viewModels()
    private lateinit var ttsHelper: VocabTtsHelper

    private val topicId: String by lazy { intent.getStringExtra(EXTRA_TOPIC_ID).orEmpty() }
    private val extraTitle: String by lazy { intent.getStringExtra(EXTRA_TITLE).orEmpty() }

    private var studyList: List<VocabWordUiModel> = emptyList()
    private var isRemoteTopic: Boolean = false
    private var autoPronounceEnabled: Boolean = true
    private var currentIndex: Int = 0
    private var isFlipped: Boolean = false
    private var hasBoundInitialCard: Boolean = false
    private var isFinishingSession: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityFlashcardStudyBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (topicId.isBlank()) {
            showToast(R.string.vocab_toast_no_words_to_study)
            finish()
            return
        }

        currentIndex = savedInstanceState?.getInt(KEY_INDEX, 0) ?: 0
        isFlipped = savedInstanceState?.getBoolean(KEY_FLIPPED, false) ?: false

        ttsHelper = VocabTtsHelper(this) {
            showToast("Thiết bị chưa hỗ trợ phát âm tiếng Anh.")
        }

        setupViews()
        setupListeners()
        observeViewModel()

        if (viewModel.flashcardSession.value is UiState.Idle) {
            viewModel.loadFlashcardSession(topicId, extraTitle)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_INDEX, currentIndex)
        outState.putBoolean(KEY_FLIPPED, isFlipped)
    }

    override fun onPause() {
        super.onPause()
        if (::ttsHelper.isInitialized) {
            ttsHelper.stop()
        }
    }

    override fun onDestroy() {
        if (::ttsHelper.isInitialized) {
            ttsHelper.release()
        }
        super.onDestroy()
    }

    private fun setupViews() = with(binding) {
        ViewCompat.setOnApplyWindowInsetsListener(rootFlashcardStudy) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        if (extraTitle.isNotBlank()) {
            tvFlashcardTopicTitle.text = extraTitle
        }
        setStudyControlsEnabled(false)
    }

    private fun observeViewModel() {
        viewModel.flashcardSession.observe(this) { state ->
            when (state) {
                is UiState.Loading -> setStudyControlsEnabled(false)
                is UiState.Success -> bindSession(state.data)
                is UiState.Error -> {
                    showToast(state.message)
                    finish()
                }
                UiState.Idle -> Unit
            }
        }

        viewModel.actionState.observe(this) { state ->
            if (state is UiState.Error) {
                showToast(state.message)
                viewModel.resetActionState()
            }
        }
    }

    private fun bindSession(session: FlashcardSessionState) {
        studyList = session.words
        isRemoteTopic = session.isRemoteTopic
        autoPronounceEnabled = session.autoPronounce
        binding.tvFlashcardTopicTitle.text = session.topicTitle

        if (studyList.isEmpty()) {
            showToast(R.string.vocab_toast_no_words_to_study)
            finish()
            return
        }

        currentIndex = currentIndex.coerceIn(0, studyList.lastIndex)
        setStudyControlsEnabled(true)

        val shouldAutoSpeak = !hasBoundInitialCard
        hasBoundInitialCard = true
        bindCurrentCard(autoSpeak = shouldAutoSpeak)
    }

    private fun setStudyControlsEnabled(enabled: Boolean) = with(binding) {
        cardFlashcardMain.isEnabled = enabled
        btnFlashcardSpeak.isEnabled = enabled
        btnSrsUnlearned.isEnabled = enabled
        btnSrsLearned.isEnabled = enabled
    }

    private fun bindCurrentCard(autoSpeak: Boolean) = with(binding) {
        val word = studyList.getOrNull(currentIndex) ?: return@with
        val step = currentIndex + 1
        val total = studyList.size

        tvFlashcardCounter.text = getString(R.string.vocab_flashcard_progress_format, step, total)
        pbFlashcardProgress.progress = ((step * 100f) / total).toInt()

        tvFlashcardWord.text = word.word
        tvFlashcardPhonetic.text = word.phonetic
        tvFlashcardPosTag.text = word.posTag
        tvIllustrationEmoji.text = word.emoji
        tvIllustrationCaption.text = word.word
        tvFlashcardMeaning.text = word.meaning
        tvFlashcardExample.text = word.example

        updateFlipState()

        if (autoSpeak && autoPronounceEnabled) {
            ttsHelper.speak(word.word)
        }
    }

    private fun updateFlipState() = with(binding) {
        layoutFrontIllustration.visibleIf(!isFlipped)
        layoutBackMeaning.visibleIf(isFlipped)
        tvFlipHint.setText(
            if (isFlipped) R.string.vocab_flashcard_tap_to_front
            else R.string.vocab_flashcard_tap_to_flip
        )
    }

    private fun setupListeners() = with(binding) {
        btnBackFlashcard.setOnClickListener { finish() }

        btnFlashcardSpeak.setOnClickListener {
            val currentWord = studyList.getOrNull(currentIndex)?.word ?: return@setOnClickListener
            if (!ttsHelper.speak(currentWord)) {
                showToast(getString(R.string.vocab_toast_speaking_format, currentWord))
            }
        }

        cardFlashcardMain.setOnClickListener {
            if (studyList.isEmpty()) return@setOnClickListener
            isFlipped = !isFlipped
            updateFlipState()
        }

        btnSrsUnlearned.setOnClickDebounced(300L) { handleSrsDecision(learned = false) }
        btnSrsLearned.setOnClickDebounced(300L) { handleSrsDecision(learned = true) }
    }

    private fun handleSrsDecision(learned: Boolean) {
        val current = studyList.getOrNull(currentIndex) ?: return
        if (isFinishingSession) return

        ttsHelper.stop()
        viewModel.submitFlashcardDecision(current, learned, isRemoteTopic)

        if (currentIndex + 1 < studyList.size) {
            currentIndex++
            isFlipped = false
            bindCurrentCard(autoSpeak = true)
        } else {
            isFinishingSession = true
            setStudyControlsEnabled(false)
            viewModel.completeFlashcardSession(topicId) { awardedPoints ->
                if (!isFinishing && !isDestroyed) {
                    showCompletedDialog(awardedPoints)
                }
            }
        }
    }

    private fun showCompletedDialog(awardedPoints: Int) {
        val message = if (awardedPoints > 0) {
            "${getString(R.string.vocab_flashcard_completed_msg)}\n\n+$awardedPoints XP đã được cộng vào hồ sơ và bảng xếp hạng!"
        } else {
            getString(R.string.vocab_flashcard_completed_msg)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vocab_flashcard_completed_title)
            .setMessage(message)
            .setCancelable(false)
            .setNegativeButton(R.string.vocab_flashcard_btn_restart) { dialog, _ ->
                dialog.dismiss()
                isFinishingSession = false
                currentIndex = 0
                isFlipped = false
                setStudyControlsEnabled(true)
                bindCurrentCard(autoSpeak = true)
            }
            .setPositiveButton(R.string.vocab_flashcard_btn_finish) { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .show()
    }

    companion object {
        const val EXTRA_TOPIC_ID = "extra_flashcard_topic_id"
        const val EXTRA_TITLE = "extra_flashcard_title"
        private const val KEY_INDEX = "key_flashcard_index"
        private const val KEY_FLIPPED = "key_flashcard_flipped"
    }
}
