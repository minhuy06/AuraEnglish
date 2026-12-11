package com.example.auraenglish.auth.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.auraenglish.R
import com.example.auraenglish.auth.AuthContract
import com.example.auraenglish.auth.utils.applyAuthInsets
import com.example.auraenglish.auth.utils.bind
import com.example.auraenglish.auth.utils.clearErrorWhenTyping
import com.example.auraenglish.auth.utils.inputValue
import com.example.auraenglish.auth.utils.showValidationError
import com.example.auraenglish.auth.validator.AuthFormValidator
import com.example.auraenglish.auth.viewmodel.AuthViewModel
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.databinding.ActivityAuthForgotPasswordBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast

class ForgotPasswordActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAuthForgotPasswordBinding
    private val viewModel: AuthViewModel by viewModels()
    private var pendingEmail: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAuthForgotPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootAuthForgotPassword)
        binding.authHeader.bind(this, "L", R.string.auth_forgot_title, R.string.auth_forgot_subtitle)
        binding.tilForgotEmail.clearErrorWhenTyping(binding.edtForgotEmail)
        binding.btnSendResetCode.setOnClickDebounced { submitEmail() }
        binding.tvBackToLogin.setOnClickListener { finish() }
        observeViewModel()
    }

    private fun submitEmail() = with(binding) {
        val email = edtForgotEmail.inputValue().trim()
        val error = AuthFormValidator.validateEmail(email)
        tilForgotEmail.showValidationError(error)
        if (error != null) {
            edtForgotEmail.requestFocus()
            return@with
        }
        pendingEmail = email
        viewModel.sendPasswordResetEmail(email)
    }

    private fun observeViewModel() {
        viewModel.resetPasswordState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> {
                    binding.btnSendResetCode.isEnabled = false
                }
                is UiState.Success -> {
                    binding.btnSendResetCode.isEnabled = true
                    startActivity(
                        Intent(this, ResetSuccessActivity::class.java)
                            .putExtra(AuthContract.EXTRA_EMAIL, pendingEmail)
                    )
                    finish()
                }
                is UiState.Error -> {
                    binding.btnSendResetCode.isEnabled = true
                    showToast(state.message)
                }
                UiState.Idle -> Unit
            }
        }
    }
}
