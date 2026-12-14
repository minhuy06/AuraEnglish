package com.example.auraenglish.admin.helper

import android.app.Activity
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import com.example.auraenglish.R
import com.example.auraenglish.admin.data.AdminCourseWordItem
import com.example.auraenglish.admin.data.AdminGrammarQuestionItem
import com.example.auraenglish.vocab.helper.VocabLookupHelper
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

object AdminCourseContentDialogHelper {

    private const val AUTO_TRANSLATE_DEBOUNCE_MS = 600L

    private val posTags = listOf(
        "(n) Danh từ",
        "(v) Động từ",
        "(adj) Tính từ",
        "(adv) Trạng từ"
    )

    private val answerLetters = listOf("Đáp án A", "Đáp án B", "Đáp án C", "Đáp án D")

    fun showVocabWordDialog(
        activity: Activity,
        editing: AdminCourseWordItem? = null,
        onSave: (word: String, meaning: String, phonetic: String, posTag: String, example: String) -> Unit
    ) {
        val container = createFormContainer(activity)
        val edtWord = addInputField(activity, container, "Từ tiếng Anh *", "VD: Negotiate", editing?.word)

        val meaningHintDefault = "VD: Đàm phán, thương lượng"
        val (tvTranslateStatus, edtMeaning) = addInputFieldWithAction(
            activity = activity,
            parent = container,
            label = "Nghĩa tiếng Việt *",
            actionLabel = activity.getString(R.string.vocab_auto_translate_action),
            hint = meaningHintDefault,
            initial = editing?.meaning
        )
        val edtPhonetic = addInputField(activity, container, "Phiên âm IPA", "VD: /nɪˈɡəʊʃieɪt/", editing?.phonetic)
        val spPosTag = addSpinnerField(
            activity,
            container,
            "Từ loại",
            posTags,
            posTags.indexOf(editing?.posTag).coerceAtLeast(0)
        )
        val edtExample = addInputField(
            activity,
            container,
            "Câu ví dụ",
            "VD: We will negotiate the contract tomorrow.",
            editing?.example
        )

        val scroll = ScrollView(activity).apply { addView(container) }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(if (editing == null) "Thêm từ vựng mới" else "Chỉnh sửa từ vựng")
            .setView(scroll)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", null)
            .create()

        val dialogScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var lookupJob: Job? = null
        var lastAutoMeaning = ""
        var lastAutoPhonetic = ""
        var userPickedPos = editing != null
        var isProgrammaticEdit = false

        fun setTextProgrammatically(editText: EditText, value: String) {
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
                edtMeaning.hint = meaningHintDefault
                tvTranslateStatus.text = activity.getString(R.string.vocab_auto_translate_action)
                if (clean.isBlank()) {
                    if (lastAutoMeaning.isNotBlank() &&
                        edtMeaning.text?.toString()?.trim() == lastAutoMeaning
                    ) {
                        setTextProgrammatically(edtMeaning, "")
                        lastAutoMeaning = ""
                    }
                    if (lastAutoPhonetic.isNotBlank() &&
                        edtPhonetic.text?.toString()?.trim() == lastAutoPhonetic
                    ) {
                        setTextProgrammatically(edtPhonetic, "")
                        lastAutoPhonetic = ""
                    }
                }
                return
            }

            lookupJob = dialogScope.launch {
                if (delayMs > 0L) delay(delayMs)
                if (!dialog.isShowing || activity.isFinishing) return@launch
                val currentWord = VocabLookupHelper.normalizeWord(edtWord.text?.toString().orEmpty())
                if (!currentWord.equals(clean, ignoreCase = true)) return@launch

                tvTranslateStatus.text = activity.getString(R.string.vocab_auto_translating_status)
                if (edtMeaning.text.isNullOrBlank()) {
                    edtMeaning.hint = activity.getString(R.string.vocab_auto_translating_hint)
                }

                val result = VocabLookupHelper.lookup(clean)
                if (!dialog.isShowing || activity.isFinishing) return@launch
                val latestWord = VocabLookupHelper.normalizeWord(edtWord.text?.toString().orEmpty())
                if (!latestWord.equals(clean, ignoreCase = true)) return@launch

                edtMeaning.hint = meaningHintDefault

                val currentMeaning = edtMeaning.text?.toString()?.trim().orEmpty()
                if (result.meaningVi.isNotBlank() &&
                    (forceOverwrite || currentMeaning.isBlank() || currentMeaning == lastAutoMeaning)
                ) {
                    setTextProgrammatically(edtMeaning, result.meaningVi)
                    lastAutoMeaning = result.meaningVi
                    edtMeaning.error = null
                }

                val currentPhonetic = edtPhonetic.text?.toString()?.trim().orEmpty()
                if (result.phonetic.isNotBlank() &&
                    (forceOverwrite || currentPhonetic.isBlank() || currentPhonetic == lastAutoPhonetic)
                ) {
                    setTextProgrammatically(edtPhonetic, result.phonetic)
                    lastAutoPhonetic = result.phonetic
                }

                if (result.posTag != null && (forceOverwrite || !userPickedPos)) {
                    val targetIdx = posTags.indexOf(result.posTag)
                    if (targetIdx >= 0) {
                        spPosTag.setSelection(targetIdx)
                    }
                }

                tvTranslateStatus.text = if (result.hasAnyData) {
                    activity.getString(R.string.vocab_auto_translated_status)
                } else {
                    activity.getString(R.string.vocab_auto_translate_not_found)
                }
            }
        }

        dialog.setOnDismissListener { dialogScope.cancel() }

        edtWord.doAfterTextChanged { editable ->
            edtWord.error = null
            triggerLookup(
                rawWord = editable?.toString().orEmpty(),
                forceOverwrite = false,
                delayMs = AUTO_TRANSLATE_DEBOUNCE_MS
            )
        }
        edtMeaning.doAfterTextChanged {
            edtMeaning.error = null
            if (!isProgrammaticEdit) {
                lastAutoMeaning = ""
            }
        }
        edtPhonetic.doAfterTextChanged {
            if (!isProgrammaticEdit) {
                lastAutoPhonetic = ""
            }
        }
        spPosTag.setOnTouchListener { _, _ ->
            userPickedPos = true
            false
        }
        tvTranslateStatus.setOnClickListener {
            val word = edtWord.text?.toString().orEmpty()
            if (VocabLookupHelper.shouldLookup(word)) {
                triggerLookup(rawWord = word, forceOverwrite = true, delayMs = 0L)
            } else {
                edtWord.error = "Vui lòng nhập từ tiếng Anh"
                edtWord.requestFocus()
            }
        }

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val word = edtWord.text?.toString()?.trim().orEmpty()
                val meaning = edtMeaning.text?.toString()?.trim().orEmpty()
                if (word.isBlank()) {
                    edtWord.error = "Vui lòng nhập từ tiếng Anh"
                    edtWord.requestFocus()
                    return@setOnClickListener
                }
                if (meaning.isBlank()) {
                    edtMeaning.error = "Vui lòng nhập nghĩa tiếng Việt"
                    edtMeaning.requestFocus()
                    return@setOnClickListener
                }
                val phonetic = edtPhonetic.text?.toString()?.trim().orEmpty()
                val posTag = posTags.getOrElse(spPosTag.selectedItemPosition) { posTags.first() }
                val example = edtExample.text?.toString()?.trim().orEmpty()
                dialog.dismiss()
                onSave(word, meaning, phonetic, posTag, example)
            }
        }
        dialog.show()
    }

    fun showGrammarQuestionDialog(
        activity: Activity,
        editing: AdminGrammarQuestionItem? = null,
        onSave: (
            content: String,
            options: List<String>,
            correctIndex: Int,
            explanationRule: String,
            explanationExample: String
        ) -> Unit
    ) {
        val container = createFormContainer(activity)
        val edtContent = addInputField(
            activity,
            container,
            "Nội dung câu hỏi *",
            "VD: If I ___ more time, I would travel around the world.",
            editing?.content,
            minLines = 2
        )
        val edtOptA = addInputField(activity, container, "Đáp án A *", "Nhập đáp án A", editing?.options?.getOrNull(0))
        val edtOptB = addInputField(activity, container, "Đáp án B *", "Nhập đáp án B", editing?.options?.getOrNull(1))
        val edtOptC = addInputField(activity, container, "Đáp án C *", "Nhập đáp án C", editing?.options?.getOrNull(2))
        val edtOptD = addInputField(activity, container, "Đáp án D *", "Nhập đáp án D", editing?.options?.getOrNull(3))
        val spCorrect = addSpinnerField(
            activity,
            container,
            "Đáp án đúng *",
            answerLetters,
            (editing?.correctIndex ?: 0).coerceIn(0, 3)
        )
        val edtRule = addInputField(
            activity,
            container,
            "Giải thích quy tắc ngữ pháp",
            "VD: Câu điều kiện loại 2: If + S + V2/ed...",
            editing?.explanationRule,
            minLines = 2
        )
        val edtExample = addInputField(
            activity,
            container,
            "Ví dụ minh họa",
            "VD: If I had enough money, I would buy a new laptop.",
            editing?.explanationExample
        )

        val scroll = ScrollView(activity).apply { addView(container) }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(if (editing == null) "Thêm câu hỏi ngữ pháp" else "Chỉnh sửa câu hỏi ngữ pháp")
            .setView(scroll)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Lưu", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val content = edtContent.text?.toString()?.trim().orEmpty()
                val optA = edtOptA.text?.toString()?.trim().orEmpty()
                val optB = edtOptB.text?.toString()?.trim().orEmpty()
                val optC = edtOptC.text?.toString()?.trim().orEmpty()
                val optD = edtOptD.text?.toString()?.trim().orEmpty()

                when {
                    content.isBlank() -> {
                        edtContent.error = "Vui lòng nhập nội dung câu hỏi"
                        edtContent.requestFocus()
                        return@setOnClickListener
                    }
                    optA.isBlank() -> {
                        edtOptA.error = "Vui lòng nhập đáp án A"
                        edtOptA.requestFocus()
                        return@setOnClickListener
                    }
                    optB.isBlank() -> {
                        edtOptB.error = "Vui lòng nhập đáp án B"
                        edtOptB.requestFocus()
                        return@setOnClickListener
                    }
                    optC.isBlank() -> {
                        edtOptC.error = "Vui lòng nhập đáp án C"
                        edtOptC.requestFocus()
                        return@setOnClickListener
                    }
                    optD.isBlank() -> {
                        edtOptD.error = "Vui lòng nhập đáp án D"
                        edtOptD.requestFocus()
                        return@setOnClickListener
                    }
                }

                val correctIdx = spCorrect.selectedItemPosition.coerceIn(0, 3)
                val rule = edtRule.text?.toString()?.trim().orEmpty()
                val example = edtExample.text?.toString()?.trim().orEmpty()
                dialog.dismiss()
                onSave(content, listOf(optA, optB, optC, optD), correctIdx, rule, example)
            }
        }
        dialog.show()
    }

    private fun createFormContainer(activity: Activity): LinearLayout {
        val padH = dp(activity, 20)
        val padV = dp(activity, 12)
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH, padV, padH, padV)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    private fun addInputField(
        activity: Activity,
        parent: LinearLayout,
        label: String,
        hint: String,
        initial: String?,
        minLines: Int = 1
    ): EditText {
        val tvLabel = TextView(activity).apply {
            text = label
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.admin_text_muted))
            setPadding(0, dp(activity, 8), 0, dp(activity, 4))
        }
        parent.addView(tvLabel)

        val editText = EditText(activity).apply {
            this.hint = hint
            setText(initial.orEmpty())
            setBackgroundResource(R.drawable.bg_admin_input)
            setTextColor(ContextCompat.getColor(activity, R.color.admin_text_primary))
            setHintTextColor(ContextCompat.getColor(activity, R.color.admin_text_placeholder))
            textSize = 14f
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
            if (minLines > 1) {
                this.minLines = minLines
            }
        }
        parent.addView(
            editText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return editText
    }

    private fun addInputFieldWithAction(
        activity: Activity,
        parent: LinearLayout,
        label: String,
        actionLabel: String,
        hint: String,
        initial: String?
    ): Pair<TextView, EditText> {
        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(activity, 8), 0, dp(activity, 4))
        }
        val tvLabel = TextView(activity).apply {
            text = label
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.admin_text_muted))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val tvAction = TextView(activity).apply {
            text = actionLabel
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.vocab_primary_royal))
            setPadding(dp(activity, 8), dp(activity, 2), 0, dp(activity, 2))
        }
        headerRow.addView(tvLabel)
        headerRow.addView(tvAction)
        parent.addView(
            headerRow,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )

        val editText = EditText(activity).apply {
            this.hint = hint
            setText(initial.orEmpty())
            setBackgroundResource(R.drawable.bg_admin_input)
            setTextColor(ContextCompat.getColor(activity, R.color.admin_text_primary))
            setHintTextColor(ContextCompat.getColor(activity, R.color.admin_text_placeholder))
            textSize = 14f
            setPadding(dp(activity, 12), dp(activity, 10), dp(activity, 12), dp(activity, 10))
        }
        parent.addView(
            editText,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return tvAction to editText
    }

    private fun addSpinnerField(
        activity: Activity,
        parent: LinearLayout,
        label: String,
        items: List<String>,
        initialIndex: Int
    ): Spinner {
        val tvLabel = TextView(activity).apply {
            text = label
            textSize = 12f
            setTextColor(ContextCompat.getColor(activity, R.color.admin_text_muted))
            setPadding(0, dp(activity, 8), 0, dp(activity, 4))
        }
        parent.addView(tvLabel)

        val spinner = Spinner(activity).apply {
            setBackgroundResource(R.drawable.bg_admin_input)
            adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, items)
            setSelection(initialIndex.coerceIn(0, items.lastIndex))
        }
        parent.addView(
            spinner,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        return spinner
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
