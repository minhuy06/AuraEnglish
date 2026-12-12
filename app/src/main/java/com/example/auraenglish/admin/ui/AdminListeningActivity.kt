package com.example.auraenglish.admin.ui

import android.app.Dialog
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Window
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.auraenglish.R
import com.example.auraenglish.admin.adapter.AdminListeningExamAdapter
import com.example.auraenglish.admin.data.AdminListeningExam
import com.example.auraenglish.admin.viewmodel.AdminListeningViewModel
import com.example.auraenglish.databinding.ActivityAdminListeningBinding
import com.example.auraenglish.databinding.DialogAdminListeningFormBinding
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class AdminListeningActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminListeningBinding
    private val viewModel: AdminListeningViewModel by viewModels()
    private lateinit var adapter: AdminListeningExamAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAdminListeningBinding.inflate(layoutInflater)
        setContentView(binding.root)

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        adapter = AdminListeningExamAdapter(
            onOpen = { exam -> openDetail(exam.id) },
            onDelete = { exam -> confirmDelete(exam) }
        )
        binding.rvExams.layoutManager = LinearLayoutManager(this)
        binding.rvExams.adapter = adapter

        binding.btnBack.setOnClickListener { finish() }
        binding.btnAdd.setOnClickListener { showCreateDialog() }
        binding.etSearch.doAfterTextChanged { viewModel.setQuery(it?.toString().orEmpty()) }

        viewModel.state.observe(this) { state ->
            if (!state.isAdminAuthorized) {
                Toast.makeText(this, state.errorMessage ?: "Không có quyền Admin", Toast.LENGTH_LONG).show()
                finish()
                return@observe
            }
            adapter.submitList(state.items)
            binding.tvEmpty.isVisible = !state.isLoading && state.items.isEmpty()
            state.errorMessage?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        }
        viewModel.toast.observe(this) { message ->
            if (!message.isNullOrBlank()) {
                Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                viewModel.clearToast()
            }
        }
        viewModel.createdExamId.observe(this) { id ->
            if (!id.isNullOrBlank()) {
                viewModel.clearCreatedExam()
                openDetail(id)
            }
        }
    }

    private fun openDetail(examId: String) {
        startActivity(
            Intent(this, AdminListeningDetailActivity::class.java)
                .putExtra(AdminListeningDetailActivity.EXTRA_EXAM_ID, examId)
        )
    }

    private fun confirmDelete(exam: AdminListeningExam) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Xóa bài nghe?")
            .setMessage(getString(R.string.popup_delete_message, exam.title))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton("Xóa") { _, _ -> viewModel.deleteExam(exam) }
            .show()
    }

    private fun showCreateDialog() {
        val form = DialogAdminListeningFormBinding.inflate(LayoutInflater.from(this))
        val dialog = dialog(form.root)
        form.tvDialogTitle.text = "Thêm bài nghe"
        form.etTitle.hint = "Tên bài nghe"
        form.etJson.hint = "{ \"questions\": [ { \"audioUrl\": \"assets/exams/nghe_01/cau_01.mp3\", \"answerText\": \"The meeting starts at nine.\" } ] }"
        form.btnCancel.setOnClickListener { dialog.dismiss() }
        form.btnConfirm.setOnClickListener {
            val title = form.etTitle.text?.toString()?.trim().orEmpty()
            if (title.isEmpty()) {
                Toast.makeText(this, "Nhập tên bài nghe", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val raw = form.etJson.text?.toString()?.trim().orEmpty()
            if (raw.isNotEmpty()) {
                val preview = viewModel.preview(raw)
                if (preview.isFailure) {
                    Toast.makeText(this, preview.exceptionOrNull()?.message, Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
            }
            viewModel.createExam(title, raw)
            dialog.dismiss()
        }
        dialog.show()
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
}
