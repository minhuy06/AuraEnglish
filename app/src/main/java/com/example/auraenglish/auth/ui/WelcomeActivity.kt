package com.example.auraenglish.auth.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.auraenglish.admin.ui.AdminCourseManageActivity
import com.example.auraenglish.auth.AuthContract
import com.example.auraenglish.auth.utils.AuthNavigator
import com.example.auraenglish.auth.utils.applyAuthInsets
import com.example.auraenglish.auth.viewmodel.AuthViewModel
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityAuthWelcomeBinding
import com.example.auraenglish.practice.utils.setOnClickDebounced
import com.example.auraenglish.practice.utils.showToast

class WelcomeActivity : AppCompatActivity() {
    private lateinit var binding: ActivityAuthWelcomeBinding
    private val viewModel: AuthViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAuthWelcomeBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootAuthWelcome)

        binding.btnWelcomeLogin.setOnClickDebounced {
            startActivity(Intent(this, LoginActivity::class.java))
        }
        binding.btnWelcomeRegister.setOnClickDebounced {
            startActivity(Intent(this, RegisterActivity::class.java))
        }

        checkExistingSession()
    }

    private fun checkExistingSession() {
        val sessionManager = SessionManager(this)
        if (sessionManager.isLoggedIn() && sessionManager.isAdmin()) {
            startActivity(
                Intent(this, AdminCourseManageActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            finish()
            return
        }

        if (!FirebaseProvider.isLoggedIn()) return

        observeSessionProfile()
        viewModel.checkExistingSession()
    }

    private fun observeSessionProfile() {
        viewModel.sessionProfileState.observe(this) { state ->
            when (state) {
                is UiState.Success -> {
                    val profile = state.data ?: return@observe
                    if (!profile.isVerified && !profile.isAdmin()) {
                        startActivity(
                            Intent(this, VerifyEmailActivity::class.java)
                                .putExtra(AuthContract.EXTRA_EMAIL, profile.email)
                        )
                        finish()
                    } else {
                        AuthNavigator.navigateAfterAuth(this, profile)
                    }
                }
                is UiState.Error -> {
                    SessionManager(this).clearSession()
                    showToast(state.message)
                }
                UiState.Idle, UiState.Loading -> Unit
            }
        }
    }
}
