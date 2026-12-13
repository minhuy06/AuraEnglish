package com.example.auraenglish.admin.ui

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Window
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.admin.adapter.AdminListeningQuestionAdapter
import com.example.auraenglish.admin.data.AdminListeningQuestion
import com.example.auraenglish.admin.viewmodel.AdminListeningDetailViewModel
import com.example.auraenglish.core.media.CloudinaryUploader
import com.example.auraenglish.databinding.ActivityAdminListeningDetailBinding
import com.example.auraenglish.databinding.DialogAdminListeningFormBinding
import com.example.auraenglish.databinding.DialogAdminListeningQuestionBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

class AdminListeningDetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminListeningDetailBinding
    private val viewModel: AdminListeningDetailViewModel by viewModels()
    private lateinit var adapter: AdminListeningQuestionAdapter
    private var activeQuestionForm: DialogAdminListeningQuestionBinding? = null

    private val pickAudioLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val form = activeQuestionForm ?: return@registerForActivityResult
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            form.btnPickAudio.isEnabled = false
            form.btnConfirm.isEnabled = false
            form.btnPickAudio.text = "Đang tải audio lên Cloudinary..."
            try {
                val folder = CloudinaryUploader.examFolder(viewModel.state.value?.exam?.title)
                val url = CloudinaryUploader.uploadAudio(applicationContext, uri, folder)
                form.etAudio.setText(url)
                Toast.makeText(this@AdminListeningDetailActivity, "Đã tải audio lên Cloudinary", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@AdminListeningDetailActivity,
                    e.localizedMessage ?: "Upload audio thất bại",
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                form.btnPickAudio.isEnabled = true
                form.btnConfirm.isEnabled = true
                form.btnPickAudio.text = "Chọn file Audio tải lên Cloudinary"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminListeningDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        adapter = AdminListeningQuestionAdapter(
            onEdit = { index, question -> showQuestionDialog(index, question) },
            onDelete = { index, question -> confirmDeleteQuestion(index, question) }
        )
        binding.rvQuestions.layoutManager = LinearLayoutManager(this)
        binding.rvQuestions.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnRename.setOnClickListener { showRenameDialog() }
        binding.btnImport.setOnClickListener { showImportDialog() }
        binding.btnAddQuestion.setOnClickListener { showQuestionDialog(null, null) }

        viewModel.start(intent.getStringExtra(EXTRA_EXAM_ID).orEmpty())
        viewModel.state.observe(this) { state ->
            if (!state.isAdminAuthorized || state.missing) {
                Toast.makeText(
                    this,
                    state.errorMessage ?: "Bài nghe không còn trên hệ thống",
                    Toast.LENGTH_SHORT
                ).show()
                finish()
                return@observe
            }
            val exam = state.exam ?: return@observe
            binding.tvTitle.text = exam.title
            binding.tvCount.text = exam.meta
            adapter.submitList(exam.questions)
            binding.tvEmpty.isVisible = exam.questions.isEmpty()
        }
        viewModel.toast.observe(this) { message ->
            if (!message.isNullOrBlank()) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                viewModel.clearToast()
            }
        }
    }

    private fun showRenameDialog() {
        val current = viewModel.state.value?.exam ?: return
        val form = DialogAdminListeningFormBinding.inflate(LayoutInflater.from(this))
        val dialog = dialog(form.root)
        form.tvDialogTitle.text = "Đổi tên bài nghe"
        form.etTitle.setText(current.title)
        form.jsonBlock.isVisible = false
        form.btnCancel.setOnClickListener { dialog.dismiss() }
        form.btnConfirm.text = "Lưu"
        form.btnConfirm.setOnClickListener {
            val title = form.etTitle.text?.toString()?.trim().orEmpty()
            if (title.isEmpty()) {
                Toast.makeText(this, "Nhập tên bài nghe", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            viewModel.updateTitle(title)
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showQuestionDialog(index: Int?, question: AdminListeningQuestion?) {
        val form = DialogAdminListeningQuestionBinding.inflate(LayoutInflater.from(this))
        val dialog = dialog(form.root)
        activeQuestionForm = form
        dialog.setOnDismissListener {
            if (activeQuestionForm === form) activeQuestionForm = null
        }

        form.tvDialogTitle.text = if (question == null) "Thêm câu" else "Sửa câu ${question.number}"
        form.etAudio.setText(question?.audioUrl.orEmpty())
        form.etAnswer.setText(question?.answerText.orEmpty())
        form.btnPickAudio.setOnClickListener {
            pickAudioLauncher.launch("audio/*")
        }
        form.btnCancel.setOnClickListener { dialog.dismiss() }
        form.btnConfirm.setOnClickListener {
            val answer = form.etAnswer.text?.toString()?.trim().orEmpty()
            val audio = form.etAudio.text?.toString()?.trim().orEmpty()
            if (answer.isEmpty()) {
                Toast.makeText(this, "Nhập câu đúng", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (index == null) {
                viewModel.addQuestion(audio, answer)
            } else {
                viewModel.updateQuestion(index, audio, answer)
            }
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun showImportDialog() {
        val form = DialogAdminListeningFormBinding.inflate(LayoutInflater.from(this))
        val dialog = dialog(form.root)
        form.tvDialogTitle.text = "Nhập câu từ JSON"
        form.titleBlock.isVisible = false
        form.tvJsonHint.text = "JSON thay toàn bộ câu hiện có. Mỗi câu cần answerText và audioUrl (URL Cloudinary)."
        form.etJson.hint = "[ { \"audioUrl\": \"https://res.cloudinary.com/.../cau_01.mp3\", \"answerText\": \"Please close the door.\" } ]"
        form.btnConfirm.text = "Nhập"
        form.btnCancel.setOnClickListener { dialog.dismiss() }
        form.btnConfirm.setOnClickListener {
            val raw = form.etJson.text?.toString().orEmpty()
            val preview = viewModel.preview(raw)
            if (preview.isFailure) {
                Toast.makeText(this, preview.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val count = preview.getOrThrow().size
            MaterialAlertDialogBuilder(this)
                .setTitle("Thay câu hỏi?")
                .setMessage("Bài sẽ có $count câu. Các câu đang có sẽ bị thay.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Nhập") { _, _ ->
                    viewModel.importJson(raw)
                    dialog.dismiss()
                }
                .show()
        }
        dialog.show()
    }

    private fun confirmDeleteQuestion(index: Int, question: AdminListeningQuestion) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Xóa câu ${question.number}?")
            .setMessage(question.answerText)
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Xóa") { _, _ -> viewModel.deleteQuestion(index) }
            .show()
    }

    private fun dialog(content: android.view.View): Dialog {
        return Dialog(this).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(content)
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            window?.setLayout(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
    }

    companion object {
        const val EXTRA_EXAM_ID = "extra_admin_listening_id"
    }
}
