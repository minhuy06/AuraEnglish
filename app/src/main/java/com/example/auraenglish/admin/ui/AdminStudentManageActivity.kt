package com.example.auraenglish.admin.ui

import android.graphics.Typeface
import android.os.Bundle
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.auraenglish.R
import com.example.auraenglish.admin.adapter.AdminStudentAdapter
import com.example.auraenglish.admin.data.AdminPermissionGuard
import com.example.auraenglish.admin.data.AdminStudentDetail
import com.example.auraenglish.admin.data.AdminStudentFilter
import com.example.auraenglish.admin.data.AdminStudentUiModel
import com.example.auraenglish.admin.helper.AdminNavHelper
import com.example.auraenglish.admin.helper.AdminTab
import com.example.auraenglish.admin.viewmodel.AdminStudentListState
import com.example.auraenglish.admin.viewmodel.AdminStudentViewModel
import com.example.auraenglish.databinding.ActivityAdminStudentManageBinding
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.practice.utils.visibleIf
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class AdminStudentManageActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAdminStudentManageBinding
    private val viewModel: AdminStudentViewModel by viewModels()
    private lateinit var studentAdapter: AdminStudentAdapter
    private var lastShownError: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AdminPermissionGuard(this).isLocalAdmin()) {
            showToast("Bạn không có quyền truy cập trang Quản lý học viên.")
            finish()
            return
        }

        enableEdgeToEdge()
        binding = ActivityAdminStudentManageBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupWindowInsets()
        setupStudentList()
        AdminNavHelper.bind(this, binding.includeAdminBottomNav, AdminTab.STUDENTS)
        setupListeners()
        observeViewModel()
    }

    private fun setupWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAdminStudentManage) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun setupStudentList() {
        studentAdapter = AdminStudentAdapter(
            onProfileClick = ::showStudentProfile,
            onStatusAction = ::confirmStatusChange
        )
        val linearLayoutManager = LinearLayoutManager(this@AdminStudentManageActivity)
        binding.rvAdminStudents.apply {
            layoutManager = linearLayoutManager
            setHasFixedSize(true)
            adapter = studentAdapter
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy <= 0) return
                    val totalItemCount = linearLayoutManager.itemCount
                    val lastVisible = linearLayoutManager.findLastVisibleItemPosition()
                    if (totalItemCount > 0 && lastVisible >= totalItemCount - 3) {
                        viewModel.loadMore()
                    }
                }
            })
        }
    }

    private fun setupListeners() = with(binding) {
        edtSearchStudent.doAfterTextChanged { text ->
            viewModel.setSearchQuery(text?.toString().orEmpty())
        }

        chipStudentAll.setOnClickListener {
            viewModel.setFilter(AdminStudentFilter.ALL)
        }
        chipStudentActive.setOnClickListener {
            viewModel.setFilter(AdminStudentFilter.ACTIVE)
        }
        chipStudentRisk.setOnClickListener {
            viewModel.setFilter(AdminStudentFilter.AT_RISK)
        }
        chipStudentSuspended.setOnClickListener {
            viewModel.setFilter(AdminStudentFilter.SUSPENDED)
        }
    }

    private fun observeViewModel() {
        viewModel.state.observe(this) { state ->
            if (state.isAccessDenied) {
                showToast(state.errorMessage ?: "Tài khoản không có quyền Admin.")
                finish()
                return@observe
            }
            if (!state.errorMessage.isNullOrBlank() && state.errorMessage != lastShownError) {
                lastShownError = state.errorMessage
                showToast(state.errorMessage)
            } else if (state.errorMessage == null) {
                lastShownError = null
            }
            bindState(state)
        }
    }

    private fun bindState(state: AdminStudentListState) = with(binding) {
        tvStudentsSummary.text = if (state.isLoading && state.allCount == 0) {
            "Đang tải danh sách học viên..."
        } else {
            getString(
                R.string.admin_students_summary_fmt,
                state.allCount,
                state.atRiskCount
            )
        }
        chipStudentAll.text = getString(
            R.string.admin_students_filter_all_fmt,
            state.allCount
        )
        chipStudentActive.text = getString(
            R.string.admin_students_filter_active_fmt,
            state.activeCount
        )
        chipStudentRisk.text = getString(
            R.string.admin_students_filter_risk_fmt,
            state.atRiskCount
        )
        chipStudentSuspended.text = getString(
            R.string.admin_students_filter_suspended_fmt,
            state.suspendedCount
        )

        styleFilterChip(chipStudentAll, state.filter == AdminStudentFilter.ALL)
        styleFilterChip(chipStudentActive, state.filter == AdminStudentFilter.ACTIVE)
        styleFilterChip(chipStudentRisk, state.filter == AdminStudentFilter.AT_RISK)
        styleFilterChip(chipStudentSuspended, state.filter == AdminStudentFilter.SUSPENDED)

        studentAdapter.submitList(state.students)
        rvAdminStudents.visibleIf(state.students.isNotEmpty())
        tvEmptyAdminStudents.visibleIf(!state.isLoading && state.students.isEmpty())
    }

    private fun styleFilterChip(chip: TextView, active: Boolean) {
        chip.setBackgroundResource(
            if (active) R.drawable.bg_admin_chip_active else R.drawable.bg_admin_chip_inactive
        )
        chip.setTextColor(
            ContextCompat.getColor(
                this,
                if (active) R.color.white else R.color.admin_text_secondary
            )
        )
        chip.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun showStudentProfile(student: AdminStudentUiModel) {
        viewModel.loadStudentDetail(student.id) { result ->
            if (isFinishing || isDestroyed) return@loadStudentDetail
            result.onSuccess { detail ->
                showDetailDialog(detail)
            }.onFailure { err ->
                showToast(err.message ?: "Không thể tải chi tiết học viên.")
                showFallbackProfileDialog(student)
            }
        }
    }

    private fun showDetailDialog(detail: AdminStudentDetail) {
        val student = detail.student
        val attemptsSection = if (detail.recentAttempts.isEmpty()) {
            "\n• Lịch sử thi: Chưa có lượt làm bài nào"
        } else {
            val lines = detail.recentAttempts.joinToString("\n") {
                "  - ${it.title}: ${it.scoreText} (${it.dateText})"
            }
            "\n• Lịch sử thi gần nhất (${detail.totalAttempts} lượt):\n$lines"
        }

        val message = buildString {
            append(
                getString(
                    R.string.admin_student_profile_message_fmt,
                    student.email,
                    student.currentCourse,
                    student.joinedDate,
                    student.completedLessons,
                    student.totalLessons,
                    student.progressPercent,
                    student.streakDays,
                    student.lastActive
                )
            )
            append("\n• Trình độ CEFR: ${student.cefrLevel} · Điểm: ${student.totalPoints}")
            append("\n• Mục tiêu: ${detail.dailyGoalMinutes} phút/ngày")
            append(attemptsSection)
        }

        MaterialAlertDialogBuilder(this)
            .setTitle("${student.fullName} — Hồ sơ chi tiết")
            .setMessage(message)
            .setPositiveButton(R.string.action_close) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun showFallbackProfileDialog(student: AdminStudentUiModel) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.admin_student_profile_title)
            .setMessage(
                getString(
                    R.string.admin_student_profile_message_fmt,
                    student.email,
                    student.currentCourse,
                    student.joinedDate,
                    student.completedLessons,
                    student.totalLessons,
                    student.progressPercent,
                    student.streakDays,
                    student.lastActive
                )
            )
            .setPositiveButton(R.string.action_close) { dialog, _ -> dialog.dismiss() }
            .show()
    }

    private fun confirmStatusChange(student: AdminStudentUiModel) {
        val willSuspend = !student.isSuspended
        val titleRes = if (willSuspend) {
            R.string.admin_student_suspend_title
        } else {
            R.string.admin_student_reactivate_title
        }
        val messageRes = if (willSuspend) {
            R.string.admin_student_suspend_message_fmt
        } else {
            R.string.admin_student_reactivate_message_fmt
        }
        val actionRes = if (willSuspend) {
            R.string.admin_student_action_suspend
        } else {
            R.string.admin_student_action_reactivate
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(titleRes)
            .setMessage(getString(messageRes, student.fullName))
            .setCancelable(false)
            .setNegativeButton(R.string.action_cancel) { dialog, _ -> dialog.dismiss() }
            .setPositiveButton(actionRes) { dialog, _ ->
                dialog.dismiss()
                viewModel.setSuspended(student, willSuspend) { result ->
                    result.onSuccess {
                        showToast(
                            getString(
                                if (willSuspend) {
                                    R.string.admin_student_toast_suspended_fmt
                                } else {
                                    R.string.admin_student_toast_reactivated_fmt
                                },
                                student.fullName
                            )
                        )
                    }.onFailure { err ->
                        showToast(err.message ?: "Không thể cập nhật trạng thái tài khoản.")
                    }
                }
            }
            .show()
    }
}
