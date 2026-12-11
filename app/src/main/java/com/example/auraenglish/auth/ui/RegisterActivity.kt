package com.example.auraenglish.auth.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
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
import com.example.auraenglish.databinding.ActivityAuthRegisterBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast

class RegisterActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAuthRegisterBinding
    private val viewModel: AuthViewModel by viewModels()
    private var pendingEmail: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAuthRegisterBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootAuthRegister)
        binding.authHeader.bind(this, "+", R.string.auth_register_title, R.string.auth_register_subtitle)
        setupInputs()
        setupActions()
        observeViewModel()
    }

    private fun setupInputs() = with(binding) {
        tilRegisterName.clearErrorWhenTyping(edtRegisterName)
        tilRegisterEmail.clearErrorWhenTyping(edtRegisterEmail)
        tilRegisterPassword.clearErrorWhenTyping(edtRegisterPassword)
        tilRegisterConfirmation.clearErrorWhenTyping(edtRegisterConfirmation)
        cbAcceptTerms.setOnCheckedChangeListener { _, checked ->
            if (checked) tvTermsError.visibility = View.GONE
        }
    }

    private fun setupActions() = with(binding) {
        btnRegister.setOnClickDebounced { submitRegistration() }
        tvRegisterLogin.setOnClickListener {
            startActivity(Intent(this@RegisterActivity, LoginActivity::class.java))
            finish()
        }
    }

    private fun submitRegistration() = with(binding) {
        val fullName = edtRegisterName.inputValue().trim()
        val email = edtRegisterEmail.inputValue().trim()
        val password = edtRegisterPassword.inputValue()

        val nameError = AuthFormValidator.validateName(fullName)
        val emailError = AuthFormValidator.validateEmail(email)
        val passwordError = AuthFormValidator.validateStrongPassword(password)
        val confirmationError = AuthFormValidator.validateConfirmation(
            password,
            edtRegisterConfirmation.inputValue()
        )
        val termsError = AuthFormValidator.validateTerms(cbAcceptTerms.isChecked)

        tilRegisterName.showValidationError(nameError)
        tilRegisterEmail.showValidationError(emailError)
        tilRegisterPassword.showValidationError(passwordError)
        tilRegisterConfirmation.showValidationError(confirmationError)
        tvTermsError.visibility = if (termsError == null) View.GONE else View.VISIBLE

        val firstInvalidInput = when {
            nameError != null -> edtRegisterName
            emailError != null -> edtRegisterEmail
            passwordError != null -> edtRegisterPassword
            confirmationError != null -> edtRegisterConfirmation
            else -> null
        }
        if (firstInvalidInput != null || termsError != null) {
            firstInvalidInput?.requestFocus()
            return@with
        }

        pendingEmail = email
        viewModel.register(fullName, email, password)
    }

    private fun observeViewModel() {
        viewModel.registerState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> {
                    binding.btnRegister.isEnabled = false
                }
                is UiState.Success -> {
                    binding.btnRegister.isEnabled = true
                    startActivity(
                        Intent(this, VerifyEmailActivity::class.java)
                            .putExtra(AuthContract.EXTRA_EMAIL, state.data.email.ifBlank { pendingEmail })
                    )
                    finish()
                }
                is UiState.Error -> {
                    binding.btnRegister.isEnabled = true
                    showToast(state.message)
                }
                UiState.Idle -> Unit
            }
        }
    }
}
