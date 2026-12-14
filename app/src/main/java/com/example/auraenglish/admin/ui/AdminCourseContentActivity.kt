package com.example.auraenglish.admin.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.Window
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.admin.adapter.AdminCourseContentAdapter
import com.example.auraenglish.admin.adapter.AdminCourseContentRow
import com.example.auraenglish.admin.data.AdminCourseJsonParser
import com.example.auraenglish.admin.data.AdminCourseSkill
import com.example.auraenglish.admin.data.AdminCourseWordItem
import com.example.auraenglish.admin.data.AdminGrammarQuestionItem
import com.example.auraenglish.admin.helper.AdminCourseContentDialogHelper
import com.example.auraenglish.admin.repository.AdminCourseRepository
import com.example.auraenglish.databinding.ActivityAdminCourseContentBinding
import com.example.auraenglish.databinding.DialogImportQuestionsJsonBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visibleIf
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

/**
 * Màn hình Admin quản lý nội dung bên trong khóa học:
 * - Khóa `VOCAB`: thêm / sửa / xóa từ vựng Flashcard trong `courses/{courseId}/words`.
 * - Khóa `GRAMMAR`: thêm / sửa / xóa câu hỏi ngữ pháp trong `grammar_exams/{courseId}/questions`.
 */
class AdminCourseContentActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminCourseContentBinding
    private lateinit var repository: AdminCourseRepository
    private lateinit var contentAdapter: AdminCourseContentAdapter

    private val courseId: String by lazy { intent.getStringExtra(EXTRA_COURSE_ID).orEmpty() }
    private val courseTitle: String by lazy { intent.getStringExtra(EXTRA_COURSE_TITLE).orEmpty() }
    private val skill: AdminCourseSkill by lazy {
        runCatching {
            AdminCourseSkill.valueOf(intent.getStringExtra(EXTRA_COURSE_SKILL).orEmpty())
        }.getOrDefault(AdminCourseSkill.VOCAB)
    }

    private var vocabWords: List<AdminCourseWordItem> = emptyList()
    private var grammarQuestions: List<AdminGrammarQuestionItem> = emptyList()
    private var contentListener: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminCourseContentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (courseId.isBlank()) {
            finish()
            return
        }

        repository = AdminCourseRepository(this)
        setupViews()
        setupListeners()
        observeContent()
    }

    override fun onDestroy() {
        contentListener?.remove()
        contentListener = null
        super.onDestroy()
    }

    private fun setupViews() = with(binding) {
        ViewCompat.setOnApplyWindowInsetsListener(rootAdminCourseContent) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        tvContentTitle.text = courseTitle.ifBlank {
            if (skill == AdminCourseSkill.GRAMMAR) "Câu hỏi ngữ pháp" else "Từ vựng khóa học"
        }
        btnAddContentItem.text = if (skill == AdminCourseSkill.GRAMMAR) "+ Câu hỏi" else "+ Từ mới"

        contentAdapter = AdminCourseContentAdapter(
            onEditClick = { row -> handleEditRow(row) },
            onDeleteClick = { row -> confirmDeleteRow(row) }
        )

        rvCourseContent.apply {
            layoutManager = LinearLayoutManager(this@AdminCourseContentActivity)
            setHasFixedSize(true)
            adapter = contentAdapter
        }
    }

    private fun setupListeners() = with(binding) {
        btnBackContent.setOnClickListener { finish() }

        btnAddContentItem.setOnClickDebounced {
            if (skill == AdminCourseSkill.GRAMMAR) {
                openGrammarDialog(editing = null)
            } else {
                openVocabDialog(editing = null)
            }
        }

        btnImportJson.setOnClickDebounced {
            showImportJsonDialog()
        }
    }

    private fun observeContent() {
        contentListener?.remove()
        if (skill == AdminCourseSkill.GRAMMAR) {
            contentListener = repository.observeGrammarQuestions(
                courseId = courseId,
                onUpdate = { list ->
                    grammarQuestions = list
                    val rows = list.mapIndexed { idx, q ->
                        val answerLetter = ('A' + q.correctIndex.coerceIn(0, 3)).toString()
                        val answerText = q.options.getOrNull(q.correctIndex).orEmpty()
                        AdminCourseContentRow(
                            id = q.id,
                            indexLabel = String.format("%02d", idx + 1),
                            title = q.content,
                            badge = "Đáp án $answerLetter",
                            subtitle = "Đúng: $answerLetter. $answerText"
                        )
                    }
                    bindRows(rows, "Danh sách câu hỏi ngữ pháp (${rows.size})")
                },
                onError = { message -> showToast(message) }
            )
        } else {
            contentListener = repository.observeCourseWords(
                courseId = courseId,
                onUpdate = { list ->
                    vocabWords = list
                    val rows = list.mapIndexed { idx, w ->
                        AdminCourseContentRow(
                            id = w.id,
                            indexLabel = String.format("%02d", idx + 1),
                            title = "${w.word} ${w.phonetic}".trim(),
                            badge = w.posTag,
                            subtitle = w.meaning
                        )
                    }
                    bindRows(rows, "Danh sách từ vựng Flashcard (${rows.size})")
                },
                onError = { message -> showToast(message) }
            )
        }
    }

    private fun bindRows(rows: List<AdminCourseContentRow>, summary: String) = with(binding) {
        tvContentSummary.text = summary
        contentAdapter.submitList(rows)
        tvContentEmpty.visibleIf(rows.isEmpty())
    }

    private fun handleEditRow(row: AdminCourseContentRow) {
        if (skill == AdminCourseSkill.GRAMMAR) {
            val target = grammarQuestions.firstOrNull { it.id == row.id } ?: return
            openGrammarDialog(editing = target)
        } else {
            val target = vocabWords.firstOrNull { it.id == row.id } ?: return
            openVocabDialog(editing = target)
        }
    }

    private fun confirmDeleteRow(row: AdminCourseContentRow) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.admin_course_action_delete)
            .setMessage("Bạn có chắc muốn xóa \"${row.title}\"?")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ ->
                lifecycleScope.launch {
                    val result = if (skill == AdminCourseSkill.GRAMMAR) {
                        repository.deleteGrammarQuestion(courseId, row.id)
                    } else {
                        repository.deleteCourseWord(courseId, row.id)
                    }
                    result.fold(
                        onSuccess = { showToast("Đã xóa thành công.") },
                        onFailure = { err -> showToast(err.message ?: "Không thể xóa.") }
                    )
                }
            }
            .show()
    }

    private fun openVocabDialog(editing: AdminCourseWordItem?) {
        AdminCourseContentDialogHelper.showVocabWordDialog(
            activity = this,
            editing = editing
        ) { word, meaning, phonetic, posTag, example ->
            lifecycleScope.launch {
                val result = repository.saveCourseWord(
                    courseId = courseId,
                    wordId = editing?.id,
                    word = word,
                    meaning = meaning,
                    phonetic = phonetic,
                    posTag = posTag,
                    example = example
                )
                result.fold(
                    onSuccess = {
                        showToast(if (editing == null) "Đã thêm từ \"$word\"" else "Đã cập nhật từ \"$word\"")
                    },
                    onFailure = { err ->
                        showToast(err.message ?: "Không thể lưu từ vựng.")
                    }
                )
            }
        }
    }

    private fun openGrammarDialog(editing: AdminGrammarQuestionItem?) {
        AdminCourseContentDialogHelper.showGrammarQuestionDialog(
            activity = this,
            editing = editing
        ) { content, options, correctIndex, rule, example ->
            lifecycleScope.launch {
                val result = repository.saveGrammarQuestion(
                    courseId = courseId,
                    questionId = editing?.id,
                    content = content,
                    options = options,
                    correctIndex = correctIndex,
                    explanationRule = rule,
                    explanationExample = example
                )
                result.fold(
                    onSuccess = {
                        showToast(if (editing == null) "Đã thêm câu hỏi ngữ pháp" else "Đã cập nhật câu hỏi ngữ pháp")
                    },
                    onFailure = { err ->
                        showToast(err.message ?: "Không thể lưu câu hỏi ngữ pháp.")
                    }
                )
            }
        }
    }

    private fun showImportJsonDialog() {
        val dlgBinding = DialogImportQuestionsJsonBinding.inflate(LayoutInflater.from(this))
        val dialog = Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(dlgBinding.root)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val isGrammar = skill == AdminCourseSkill.GRAMMAR
        val currentCount = if (isGrammar) grammarQuestions.size else vocabWords.size
        val displayTitle = courseTitle.ifBlank { if (isGrammar) "Khóa ngữ pháp" else "Khóa từ vựng" }

        dlgBinding.tvDialogTitle.text = if (isGrammar) {
            "Import câu hỏi ngữ pháp (JSON)"
        } else {
            "Import từ vựng (JSON)"
        }
        dlgBinding.tvExamTitle.text = if (isGrammar) {
            "$displayTitle (hiện có $currentCount câu)"
        } else {
            "$displayTitle (hiện có $currentCount từ)"
        }
        dlgBinding.tvJsonPrompt.text = if (isGrammar) {
            "Dán JSON danh sách câu hỏi (dạng { \"questions\": [...] } hoặc mảng [...]):"
        } else {
            "Dán JSON danh sách từ vựng (dạng { \"words\": [...] } hoặc mảng [...]):"
        }
        dlgBinding.etJsonInput.hint = if (isGrammar) {
            "{ \"questions\": [ { \"content\": \"If I ___ time...\", \"options\": [\"have\", \"had\", \"will have\", \"am having\"], \"correctAnswer\": \"B\" } ] }"
        } else {
            "{ \"words\": [ { \"word\": \"Negotiate\", \"meaning\": \"Đàm phán\", \"phonetic\": \"/nɪˈɡəʊʃieɪt/\", \"posTag\": \"(v) Động từ\" } ] }"
        }
        dlgBinding.btnPreview.text = if (isGrammar) "Xem trước câu hỏi" else "Xem trước từ vựng"

        var previewWords: List<AdminCourseWordItem>? = null
        var previewQuestions: List<AdminGrammarQuestionItem>? = null

        dlgBinding.etJsonInput.doAfterTextChanged {
            previewWords = null
            previewQuestions = null
        }

        fun showParseError(message: String?) {
            previewWords = null
            previewQuestions = null
            dlgBinding.tvPreviewSummary.text = "Lỗi JSON: ${message ?: "Không hợp lệ"}"
            dlgBinding.tvPreviewSummary.setTextColor(Color.parseColor("#D93025"))
            dlgBinding.tvPreviewSummary.isVisible = true
            dlgBinding.tvPreviewList.isVisible = false
        }

        dlgBinding.btnPreview.setOnClickListener {
            val raw = dlgBinding.etJsonInput.text?.toString()?.trim().orEmpty()
            if (raw.isEmpty()) {
                showToast("Vui lòng dán JSON trước khi xem trước")
                return@setOnClickListener
            }

            if (isGrammar) {
                AdminCourseJsonParser.parseGrammarQuestions(raw).fold(
                    onSuccess = { list ->
                        previewQuestions = list
                        dlgBinding.tvPreviewSummary.text = "Hợp lệ: ${list.size} câu hỏi ngữ pháp"
                        dlgBinding.tvPreviewSummary.setTextColor(ContextCompat.getColor(this, R.color.admin_success))
                        dlgBinding.tvPreviewSummary.isVisible = true
                        dlgBinding.tvPreviewList.text = AdminCourseJsonParser.formatGrammarPreview(list)
                        dlgBinding.tvPreviewList.isVisible = true
                    },
                    onFailure = { showParseError(it.message) }
                )
            } else {
                AdminCourseJsonParser.parseVocabWords(raw).fold(
                    onSuccess = { list ->
                        previewWords = list
                        dlgBinding.tvPreviewSummary.text = "Hợp lệ: ${list.size} từ vựng"
                        dlgBinding.tvPreviewSummary.setTextColor(ContextCompat.getColor(this, R.color.admin_success))
                        dlgBinding.tvPreviewSummary.isVisible = true
                        dlgBinding.tvPreviewList.text = AdminCourseJsonParser.formatVocabPreview(list)
                        dlgBinding.tvPreviewList.isVisible = true
                    },
                    onFailure = { showParseError(it.message) }
                )
            }
        }

        dlgBinding.btnCancel.setOnClickListener { dialog.dismiss() }
        dlgBinding.btnConfirm.setOnClickListener {
            val raw = dlgBinding.etJsonInput.text?.toString()?.trim().orEmpty()
            if (isGrammar) {
                val items = previewQuestions ?: run {
                    if (raw.isEmpty()) {
                        showToast("Vui lòng dán JSON trước khi import")
                        return@setOnClickListener
                    }
                    AdminCourseJsonParser.parseGrammarQuestions(raw).getOrElse { err ->
                        showParseError(err.message)
                        return@setOnClickListener
                    }
                }
                dialog.dismiss()
                lifecycleScope.launch {
                    val res = repository.importGrammarQuestions(courseId, items)
                    showToast(
                        res.fold(
                            onSuccess = { "Đã import $it câu hỏi vào \"$displayTitle\"" },
                            onFailure = { "Lỗi lưu Firestore: ${it.message}" }
                        )
                    )
                }
            } else {
                val items = previewWords ?: run {
                    if (raw.isEmpty()) {
                        showToast("Vui lòng dán JSON trước khi import")
                        return@setOnClickListener
                    }
                    AdminCourseJsonParser.parseVocabWords(raw).getOrElse { err ->
                        showParseError(err.message)
                        return@setOnClickListener
                    }
                }
                dialog.dismiss()
                lifecycleScope.launch {
                    val res = repository.importCourseWords(courseId, items)
                    showToast(
                        res.fold(
                            onSuccess = { "Đã import $it từ vựng vào \"$displayTitle\"" },
                            onFailure = { "Lỗi lưu Firestore: ${it.message}" }
                        )
                    )
                }
            }
        }
        dialog.show()
    }

    companion object {
        const val EXTRA_COURSE_ID = "extra_admin_course_id"
        const val EXTRA_COURSE_TITLE = "extra_admin_course_title"
        const val EXTRA_COURSE_SKILL = "extra_admin_course_skill"
    }
}
