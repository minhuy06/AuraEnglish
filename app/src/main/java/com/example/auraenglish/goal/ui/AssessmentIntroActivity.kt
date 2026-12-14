package com.example.auraenglish.goal.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.auth.utils.applyAuthInsets
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.ui.DashboardHomeActivity
import com.example.auraenglish.databinding.ActivityAssessmentIntroBinding
import com.example.auraenglish.goal.repository.GoalRepository
import com.example.auraenglish.practice.utils.setOnClickDebounced
import kotlinx.coroutines.launch

class AssessmentIntroActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_FROM_PROFILE = "extra_from_profile"
    }

    private lateinit var binding: ActivityAssessmentIntroBinding
    private val goalRepository = GoalRepository()
    private lateinit var sessionManager: SessionManager
    private var isFromProfile: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAssessmentIntroBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootAssessmentIntro)

        sessionManager = SessionManager(this)
        isFromProfile = intent.getBooleanExtra(EXTRA_FROM_PROFILE, false)
        setupListeners()
    }

    private fun setupListeners() = with(binding) {
        btnIntroBack.setOnClickListener { finish() }

        btnStartQuiz.setOnClickDebounced {
            startActivity(Intent(this@AssessmentIntroActivity, AssessmentQuizActivity::class.java))
        }

        tvIntroSkip.setOnClickListener {
            if (isFromProfile) {
                finish()
                return@setOnClickListener
            }
            tvIntroSkip.isEnabled = false
            lifecycleScope.launch {
                goalRepository.markOnboardingCompleted(sessionManager, "A1")
                val intent = Intent(this@AssessmentIntroActivity, DashboardHomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                finish()
            }
        }
    }
}
