package com.example.auraenglish.auth.ui

import android.os.Bundle
import android.view.View
import androidx.activity.viewModels
import com.example.auraenglish.R
import com.example.auraenglish.auth.utils.AuthNavigator
import com.example.auraenglish.auth.viewmodel.AuthViewModel
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.practice.utils.showToast

class VerifyEmailActivity : BaseOtpActivity() {
    private val viewModel: AuthViewModel by viewModels()
    private var isManualCheck = false

    override val logo = "M"
    override val titleRes = R.string.auth_verify_title
    override val subtitleRes = R.string.auth_verify_subtitle
    override val primaryActionRes = R.string.auth_verify_button
    override val secondaryActionRes = R.string.auth_resend_link
    override val secondaryResendsCode = true
    override val useEmailLinkMode = true

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        // Tự động kiểm tra lại mỗi khi người dùng bấm link trong email và quay lại app
        isManualCheck = false
        viewModel.checkEmailVerification()
    }

    override fun onPrimaryLinkAction() {
        binding.tvOtpError.visibility = View.GONE
        isManualCheck = true
        viewModel.checkEmailVerification()
    }

    override fun resendCode() {
        viewModel.resendVerificationEmail()
    }

    override fun onCodeAccepted(email: String) = Unit

    private fun observeViewModel() {
        viewModel.verificationState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> {
                    binding.btnOtpPrimary.isEnabled = false
                }
                is UiState.Success -> {
                    binding.btnOtpPrimary.isEnabled = true
                    val profile = state.data
                    if (profile != null) {
                        showToast(getString(R.string.auth_verify_success))
                        AuthNavigator.navigateAfterAuth(this, profile)
                    } else if (isManualCheck) {
                        binding.tvOtpError.setText(R.string.auth_verify_not_yet)
                        binding.tvOtpError.visibility = View.VISIBLE
                    }
                }
                is UiState.Error -> {
                    binding.btnOtpPrimary.isEnabled = true
                    if (isManualCheck) {
                        binding.tvOtpError.text = state.message
                        binding.tvOtpError.visibility = View.VISIBLE
                    }
                }
                UiState.Idle -> Unit
            }
        }

        viewModel.resendState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> {
                    binding.tvOtpSecondary.isEnabled = false
                }
                is UiState.Success -> {
                    showToast(getString(R.string.auth_email_resent))
                    restartCountdown()
                }
                is UiState.Error -> {
                    binding.tvOtpSecondary.isEnabled = true
                    showToast(state.message)
                }
                UiState.Idle -> Unit
            }
        }
    }
}
