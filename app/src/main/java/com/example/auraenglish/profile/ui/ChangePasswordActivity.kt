package com.example.auraenglish.profile.ui

import android.os.Bundle
import android.view.View
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import com.example.auraenglish.R
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.databinding.ActivityChangePasswordBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.example.auraenglish.profile.validator.ProfileFormValidator
import com.example.auraenglish.profile.viewmodel.ProfileViewModel

class ChangePasswordActivity : AppCompatActivity() {

    private lateinit var binding: ActivityChangePasswordBinding
    private val viewModel: ProfileViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityChangePasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupViews()
        observeViewModel()
        setupRealtimeErrorClearing()
        setupListeners()
    }

    private fun setupViews() = with(binding) {
        ViewCompat.setOnApplyWindowInsetsListener(rootChangePassword) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
    }

    private fun observeViewModel() {
        viewModel.wrongCurrentPasswordError.observe(this) { errMsg ->
            if (!errMsg.isNullOrBlank()) {
                binding.tilCurrentPassword.error = errMsg
                binding.edtCurrentPassword.requestFocus()
            }
        }

        viewModel.actionState.observe(this) { state ->
            when (state) {
                is UiState.Idle -> Unit
                is UiState.Loading -> {
                    binding.btnUpdatePassword.isEnabled = false
                    binding.btnUpdatePassword.text = "Đang cập nhật..."
                }
                is UiState.Success -> {
                    binding.btnUpdatePassword.isEnabled = true
                    binding.btnUpdatePassword.setText(R.string.profile_btn_update_pwd)
                    showToast(R.string.profile_toast_pwd_updated)
                    viewModel.resetActionState()
                    finish()
                }
                is UiState.Error -> {
                    binding.btnUpdatePassword.isEnabled = true
                    binding.btnUpdatePassword.setText(R.string.profile_btn_update_pwd)
                    showToast(state.message)
                    viewModel.resetActionState()
                }
            }
        }

        viewModel.resetEmailState.observe(this) { state ->
            when (state) {
                is UiState.Idle -> Unit
                is UiState.Loading -> {
                    binding.tvForgotCurrentPassword.isEnabled = false
                }
                is UiState.Success -> {
                    binding.tvForgotCurrentPassword.isEnabled = true
                    showToast(state.data)
                    viewModel.resetPasswordEmailState()
                }
                is UiState.Error -> {
                    binding.tvForgotCurrentPassword.isEnabled = true
                    showToast(state.message)
                    viewModel.resetPasswordEmailState()
                }
            }
        }
    }

    private fun setupRealtimeErrorClearing() = with(binding) {
        edtCurrentPassword.doAfterTextChanged { tilCurrentPassword.error = null }
        edtNewPassword.doAfterTextChanged { tilNewPassword.error = null }
        edtConfirmPassword.doAfterTextChanged { tilConfirmPassword.error = null }
    }

    private fun setupListeners() = with(binding) {
        btnBackChangePassword.setOnClickListener { finish() }
        tvCancelChangePassword.setOnClickListener { finish() }

        tvForgotCurrentPassword.setOnClickDebounced {
            viewModel.sendResetPasswordEmail()
        }

        btnUpdatePassword.setOnClickDebounced {
            if (validatePasswordForm()) {
                viewModel.changePassword(
                    currentPassword = edtCurrentPassword.text?.toString().orEmpty(),
                    newPassword = edtNewPassword.text?.toString().orEmpty()
                )
            }
        }
    }

    private fun validatePasswordForm(): Boolean = with(binding) {
        var isValid = true
        var firstErrorView: View? = null

        val rawCurrent = edtCurrentPassword.text?.toString()
        val rawNew = edtNewPassword.text?.toString()
        val rawConfirm = edtConfirmPassword.text?.toString()

        val currentRes = ProfileFormValidator.validateCurrentPassword(rawCurrent)
        if (!currentRes.isValid) {
            tilCurrentPassword.error = currentRes.errorMessageRes?.let(::getString)
            isValid = false
            if (firstErrorView == null) firstErrorView = edtCurrentPassword
        }

        val newRes = ProfileFormValidator.validateNewPassword(rawCurrent, rawNew)
        if (!newRes.isValid) {
            tilNewPassword.error = newRes.errorMessageRes?.let(::getString)
            isValid = false
            if (firstErrorView == null) firstErrorView = edtNewPassword
        }

        val confirmRes = ProfileFormValidator.validateConfirmPassword(rawNew, rawConfirm)
        if (!confirmRes.isValid) {
            tilConfirmPassword.error = confirmRes.errorMessageRes?.let(::getString)
            isValid = false
            if (firstErrorView == null) firstErrorView = edtConfirmPassword
        }

        firstErrorView?.requestFocus()
        return isValid
    }
}
