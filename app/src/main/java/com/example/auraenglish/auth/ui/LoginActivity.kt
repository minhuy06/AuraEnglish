package com.example.auraenglish.auth.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.auraenglish.R
import com.example.auraenglish.admin.ui.AdminCourseManageActivity
import com.example.auraenglish.auth.AuthContract
import com.example.auraenglish.auth.data.AuthAccountData
import com.example.auraenglish.auth.utils.AuthNavigator
import com.example.auraenglish.auth.utils.applyAuthInsets
import com.example.auraenglish.auth.utils.bind
import com.example.auraenglish.auth.utils.clearErrorWhenTyping
import com.example.auraenglish.auth.utils.inputValue
import com.example.auraenglish.auth.utils.showValidationError
import com.example.auraenglish.auth.validator.AuthFormValidator
import com.example.auraenglish.auth.validator.AuthValidationError
import com.example.auraenglish.auth.viewmodel.AuthViewModel
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityAuthLoginBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException

@Suppress("DEPRECATION")
class LoginActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAuthLoginBinding
    private val viewModel: AuthViewModel by viewModels()

    private val googleSignInLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            val account = task.getResult(ApiException::class.java)
            val idToken = account.idToken
            if (idToken.isNullOrBlank()) {
                showToast("Không lấy được Google ID Token. Kiểm tra lại Web Client ID trong Firebase.")
            } else {
                viewModel.loginWithGoogle(idToken)
            }
        } catch (e: ApiException) {
            if (e.statusCode != 12501) { // 12501 = người dùng tự bấm hủy chọn tài khoản
                showToast("Đăng nhập Google thất bại (mã ${e.statusCode}).")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAuthLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootAuthLogin, includeIme = true)
        binding.authHeader.bind(this, "A", R.string.auth_login_title, R.string.auth_login_subtitle)
        setupInputs()
        setupActions()
        observeViewModel()
    }

    private fun setupInputs() = with(binding) {
        tilLoginEmail.clearErrorWhenTyping(edtLoginEmail)
        tilLoginPassword.clearErrorWhenTyping(edtLoginPassword)
    }

    private fun setupActions() = with(binding) {
        btnLogin.setOnClickDebounced { submitLogin() }
        btnGoogle.setOnClickDebounced { launchGoogleSignIn() }
        tvForgotPassword.setOnClickListener {
            startActivity(Intent(this@LoginActivity, ForgotPasswordActivity::class.java))
        }
        tvOpenRegister.setOnClickListener {
            startActivity(Intent(this@LoginActivity, RegisterActivity::class.java))
        }
        tvAdminQuickFill.setOnClickListener { fillAdminAccount() }
        layoutAdminHint.setOnClickListener { fillAdminAccount() }
    }

    private fun launchGoogleSignIn() {
        val webClientIdRes = resources.getIdentifier("default_web_client_id", "string", packageName)
        if (webClientIdRes == 0) {
            showToast("Chưa cấu hình Google Sign-In trong google-services.json. Xem docs/GOOGLE_SIGNIN_AND_AUTH_GUIDE.md.")
            return
        }
        val webClientId = getString(webClientIdRes)
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestIdToken(webClientId)
            .requestEmail()
            .build()
        val client = GoogleSignIn.getClient(this, gso)
        client.signOut().addOnCompleteListener {
            googleSignInLauncher.launch(client.signInIntent)
        }
    }

    private fun fillAdminAccount() = with(binding) {
        edtLoginEmail.setText(AuthAccountData.ADMIN_ACCOUNT.email)
        edtLoginPassword.setText(AuthAccountData.ADMIN_ACCOUNT.password)
        tilLoginEmail.error = null
        tilLoginPassword.error = null
        edtLoginEmail.setSelection(edtLoginEmail.text?.length ?: 0)
    }

    private fun submitLogin() = with(binding) {
        val email = edtLoginEmail.inputValue().trim()
        val password = edtLoginPassword.inputValue().trim()

        // Giữ nguyên luồng Admin tạm thời theo yêu cầu nhóm
        if (AuthAccountData.isAdmin(email, password)) {
            SessionManager(this@LoginActivity).saveSession(
                uid = "local_admin",
                username = "admin",
                email = AuthAccountData.ADMIN_ACCOUNT.email,
                role = SessionManager.ROLE_ADMIN
            )
            showToast(getString(R.string.auth_admin_login_success))
            startActivity(
                Intent(this@LoginActivity, AdminCourseManageActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return@with
        }

        if (AuthAccountData.isAdminEmail(email)) {
            tilLoginEmail.error = null
            if (password.isBlank()) {
                tilLoginPassword.showValidationError(AuthValidationError.PASSWORD_REQUIRED)
            } else {
                tilLoginPassword.error = getString(R.string.auth_admin_wrong_password)
            }
            edtLoginPassword.requestFocus()
            return@with
        }

        val emailError = AuthFormValidator.validateEmail(email)
        val passwordError = AuthFormValidator.validateRequiredPassword(password)
        tilLoginEmail.showValidationError(emailError)
        tilLoginPassword.showValidationError(passwordError)
        when {
            emailError != null -> edtLoginEmail.requestFocus()
            passwordError != null -> edtLoginPassword.requestFocus()
            else -> viewModel.login(email, password)
        }
    }

    private fun observeViewModel() {
        viewModel.loginState.observe(this) { state ->
            when (state) {
                is UiState.Loading -> {
                    binding.btnLogin.isEnabled = false
                    binding.btnGoogle.isEnabled = false
                }
                is UiState.Success -> {
                    binding.btnLogin.isEnabled = true
                    binding.btnGoogle.isEnabled = true
                    AuthNavigator.navigateAfterAuth(this, state.data)
                }
                is UiState.Error -> {
                    binding.btnLogin.isEnabled = true
                    binding.btnGoogle.isEnabled = true
                    showToast(state.message)
                }
                UiState.Idle -> {
                    binding.btnLogin.isEnabled = true
                    binding.btnGoogle.isEnabled = true
                }
            }
        }

        viewModel.unverifiedEmailEvent.observe(this) { unverifiedEmail ->
            if (!unverifiedEmail.isNullOrBlank()) {
                viewModel.consumeUnverifiedEmailEvent()
                showToast("Tài khoản chưa xác minh email. Vui lòng kiểm tra hộp thư.")
                startActivity(
                    Intent(this, VerifyEmailActivity::class.java)
                        .putExtra(AuthContract.EXTRA_EMAIL, unverifiedEmail)
                )
            }
        }
    }
}
