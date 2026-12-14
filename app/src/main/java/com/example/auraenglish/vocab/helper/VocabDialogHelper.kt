package com.example.auraenglish.vocab.helper

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.example.auraenglish.R
import com.example.auraenglish.databinding.DialogPracticeCreateTopicBinding
import com.example.auraenglish.databinding.DialogVocabAddWordBinding
import com.example.auraenglish.practice.utils.gone
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.visible
import com.example.auraenglish.vocab.data.CustomTopicUiModel
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object VocabDialogHelper {

    private const val AUTO_TRANSLATE_DEBOUNCE_MS = 600L

    fun showCreateTopicDialog(
        activity: Activity,
        initialName: String = "",
        onSave: (String) -> Unit
    ) {
        val binding = DialogPracticeCreateTopicBinding.inflate(LayoutInflater.from(activity))
        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(binding.root)
            .setCancelable(false)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        with(binding) {
            if (initialName.isNotBlank()) {
                etTopicName.setText(initialName)
                etTopicName.setSelection(initialName.length)
            }
            etTopicName.doAfterTextChanged { tvTopicError.gone() }
            btnCloseTopic.setOnClickListener { dialog.dismiss() }
            btnSaveTopic.setOnClickDebounced {
                val name = etTopicName.text?.toString()?.trim().orEmpty()
                if (name.isBlank()) {
                    tvTopicError.visible()
                    etTopicName.requestFocus()
                    return@setOnClickDebounced
                }
                dialog.dismiss()
                onSave(name)
            }
        }
        dialog.show()
    }

    fun showAddWordDialog(
        activity: Activity,
        defaultTopic: CustomTopicUiModel,
        availableTopicsProvider: () -> List<CustomTopicUiModel>,
        onCreateNewTopic: (name: String, onCreated: (CustomTopicUiModel) -> Unit) -> Unit,
        onSaveWord: (topicId: String, word: String, meaning: String, phonetic: String, posTag: String) -> Unit
    ) {
        val binding = DialogVocabAddWordBinding.inflate(LayoutInflater.from(activity))
        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(binding.root)
            .setCancelable(false)
            .create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        var selectedTopic = defaultTopic
        var selectedPosTag = VocabLookupHelper.POS_NOUN
        var userSelectedPos = false
        var lastAutoMeaning = ""
        var lastAutoPhonetic = ""
        var isProgrammaticEdit = false

        val dialogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var lookupJob: Job? = null
        val originalMeaningHint = activity.getString(R.string.vocab_word_meaning_hint)

        val posChips = listOf(
            binding.chipPosNoun to VocabLookupHelper.POS_NOUN,
            binding.chipPosVerb to VocabLookupHelper.POS_VERB,
            binding.chipPosAdj to VocabLookupHelper.POS_ADJ,
            binding.chipPosAdv to VocabLookupHelper.POS_ADV
        )

        fun updatePosSelection(activeChip: TextView) {
            posChips.forEach { (chip, _) ->
                val isActive = chip == activeChip
                chip.setBackgroundResource(
                    if (isActive) R.drawable.bg_vocab_tab_active else R.drawable.bg_vocab_tab_inactive
                )
                chip.setTextColor(
                    ContextCompat.getColor(
                        activity,
                        if (isActive) R.color.white else R.color.vocab_text_secondary
                    )
                )
            }
        }

        fun setTextProgrammatically(editText: android.widget.EditText, value: String) {
            isProgrammaticEdit = true
            editText.setText(value)
            if (editText.hasFocus()) {
                editText.setSelection(value.length)
            }
            isProgrammaticEdit = false
        }

        fun triggerLookup(rawWord: String, forceOverwrite: Boolean, delayMs: Long) {
            lookupJob?.cancel()
            val clean = VocabLookupHelper.normalizeWord(rawWord)
            if (!VocabLookupHelper.shouldLookup(clean)) {
                binding.etVocabMeaning.hint = originalMeaningHint
                binding.tvAutoTranslateStatus.text = activity.getString(R.string.vocab_auto_translate_action)
                if (clean.isBlank()) {
                    if (lastAutoMeaning.isNotBlank() &&
                        binding.etVocabMeaning.text?.toString()?.trim() == lastAutoMeaning
                    ) {
                        setTextProgrammatically(binding.etVocabMeaning, "")
                        lastAutoMeaning = ""
                    }
                    if (lastAutoPhonetic.isNotBlank() &&
                        binding.etVocabPhonetic.text?.toString()?.trim() == lastAutoPhonetic
                    ) {
                        setTextProgrammatically(binding.etVocabPhonetic, "")
                        lastAutoPhonetic = ""
                    }
                }
                return
            }

            lookupJob = dialogScope.launch {
                if (delayMs > 0L) delay(delayMs)
                if (!dialog.isShowing || activity.isFinishing) return@launch
                val currentWord = VocabLookupHelper.normalizeWord(
                    binding.etVocabEnglish.text?.toString().orEmpty()
                )
                if (!currentWord.equals(clean, ignoreCase = true)) return@launch

                binding.tvAutoTranslateStatus.text = activity.getString(R.string.vocab_auto_translating_status)
                if (binding.etVocabMeaning.text.isNullOrBlank()) {
                    binding.etVocabMeaning.hint = activity.getString(R.string.vocab_auto_translating_hint)
                }

                val result = VocabLookupHelper.lookup(clean)
                if (!dialog.isShowing || activity.isFinishing) return@launch
                val latestWord = VocabLookupHelper.normalizeWord(
                    binding.etVocabEnglish.text?.toString().orEmpty()
                )
                if (!latestWord.equals(clean, ignoreCase = true)) return@launch

                binding.etVocabMeaning.hint = originalMeaningHint

                val currentMeaning = binding.etVocabMeaning.text?.toString()?.trim().orEmpty()
                if (result.meaningVi.isNotBlank() &&
                    (forceOverwrite || currentMeaning.isBlank() || currentMeaning == lastAutoMeaning)
                ) {
                    setTextProgrammatically(binding.etVocabMeaning, result.meaningVi)
                    lastAutoMeaning = result.meaningVi
                    binding.tvAddWordError.gone()
                }

                val currentPhonetic = binding.etVocabPhonetic.text?.toString()?.trim().orEmpty()
                if (result.phonetic.isNotBlank() &&
                    (forceOverwrite || currentPhonetic.isBlank() || currentPhonetic == lastAutoPhonetic)
                ) {
                    setTextProgrammatically(binding.etVocabPhonetic, result.phonetic)
                    lastAutoPhonetic = result.phonetic
                }

                if (result.posTag != null && (forceOverwrite || !userSelectedPos)) {
                    posChips.firstOrNull { it.second == result.posTag }?.let { (chip, tag) ->
                        selectedPosTag = tag
                        updatePosSelection(chip)
                    }
                }

                binding.tvAutoTranslateStatus.text = if (result.hasAnyData) {
                    activity.getString(R.string.vocab_auto_translated_status)
                } else {
                    activity.getString(R.string.vocab_auto_translate_not_found)
                }
            }
        }

        dialog.setOnDismissListener { dialogScope.cancel() }

        with(binding) {
            tvSelectedTopicDropdown.text = selectedTopic.name
            etVocabEnglish.doAfterTextChanged { editable ->
                tvAddWordError.gone()
                triggerLookup(
                    rawWord = editable?.toString().orEmpty(),
                    forceOverwrite = false,
                    delayMs = AUTO_TRANSLATE_DEBOUNCE_MS
                )
            }
            etVocabMeaning.doAfterTextChanged {
                tvAddWordError.gone()
                if (!isProgrammaticEdit) {
                    lastAutoMeaning = ""
                }
            }
            etVocabPhonetic.doAfterTextChanged {
                if (!isProgrammaticEdit) {
                    lastAutoPhonetic = ""
                }
            }
            tvAutoTranslateStatus.setOnClickDebounced {
                val word = etVocabEnglish.text?.toString().orEmpty()
                if (VocabLookupHelper.shouldLookup(word)) {
                    triggerLookup(rawWord = word, forceOverwrite = true, delayMs = 0L)
                } else {
                    tvAddWordError.text = activity.getString(R.string.vocab_err_word_empty)
                    tvAddWordError.visible()
                    etVocabEnglish.requestFocus()
                }
            }
            btnCloseAddWord.setOnClickListener { dialog.dismiss() }

            posChips.forEach { (chip, posTag) ->
                chip.setOnClickListener {
                    userSelectedPos = true
                    selectedPosTag = posTag
                    updatePosSelection(chip)
                }
            }

            tvSelectedTopicDropdown.setOnClickListener {
                val topics = availableTopicsProvider().ifEmpty { listOf(selectedTopic) }
                val names = topics.map { it.name }.toTypedArray()
                MaterialAlertDialogBuilder(activity)
                    .setItems(names) { _, which ->
                        selectedTopic = topics[which]
                        tvSelectedTopicDropdown.text = selectedTopic.name
                    }
                    .show()
            }

            btnInlineCreateTopic.setOnClickDebounced {
                showCreateTopicDialog(activity) { newTopicName ->
                    onCreateNewTopic(newTopicName) { created ->
                        if (dialog.isShowing && !activity.isFinishing) {
                            selectedTopic = created
                            tvSelectedTopicDropdown.text = created.name
                        }
                    }
                }
            }

            btnConfirmAddWord.setOnClickDebounced {
                val english = etVocabEnglish.text?.toString()?.trim().orEmpty()
                val meaning = etVocabMeaning.text?.toString()?.trim().orEmpty()
                val phonetic = etVocabPhonetic.text?.toString()?.trim().orEmpty()

                when {
                    english.isBlank() -> {
                        tvAddWordError.text = activity.getString(R.string.vocab_err_word_empty)
                        tvAddWordError.visible()
                        etVocabEnglish.requestFocus()
                    }
                    meaning.isBlank() -> {
                        tvAddWordError.text = activity.getString(R.string.vocab_err_meaning_empty)
                        tvAddWordError.visible()
                        etVocabMeaning.requestFocus()
                    }
                    else -> {
                        dialog.dismiss()
                        onSaveWord(selectedTopic.id, english, meaning, phonetic, selectedPosTag)
                    }
                }
            }
        }
        dialog.show()
    }
}
