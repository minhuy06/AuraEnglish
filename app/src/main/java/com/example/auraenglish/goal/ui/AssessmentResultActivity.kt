package com.example.auraenglish.goal.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.auth.utils.applyAuthInsets
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.ui.DashboardHomeActivity
import com.example.auraenglish.databinding.ActivityAssessmentResultBinding
import com.example.auraenglish.goal.data.AssessmentResultSummary
import com.example.auraenglish.goal.data.AssessmentSessionStore
import com.example.auraenglish.goal.repository.GoalRepository
import com.example.auraenglish.practice.utils.setOnClickDebounced
import kotlinx.coroutines.launch

class AssessmentResultActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAssessmentResultBinding
    private val goalRepository = GoalRepository()
    private lateinit var sessionManager: SessionManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityAssessmentResultBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootAssessmentResult)

        sessionManager = SessionManager(this)
        bindData(AssessmentSessionStore.getResultSummary())
        refreshLatestFromFirestoreIfNeeded()
        setupListeners()
    }

    private fun refreshLatestFromFirestoreIfNeeded() {
        if (AssessmentSessionStore.latestResultSummary != null) return
        val uid = FirebaseProvider.currentUid() ?: sessionManager.getUid() ?: return
        lifecycleScope.launch {
            goalRepository.fetchLatestAssessment(uid).onSuccess { latest ->
                if (latest != null) {
                    bindData(latest)
                }
            }
        }
    }

    private fun bindData(summary: AssessmentResultSummary) = with(binding) {
        tvResultLevelPill.text = summary.level

        tvVocabScore.text = "${summary.vocabScore}%"
        pbVocab.progress = summary.vocabScore

        tvGrammarScore.text = "${summary.grammarScore}%"
        pbGrammar.progress = summary.grammarScore

        tvListeningScore.text = "${summary.listeningScore}%"
        pbListening.progress = summary.listeningScore

        tvReadingScore.text = "${summary.readingScore}%"
        pbReading.progress = summary.readingScore

        tvResultRoadmapTitle.text = "Lộ trình đề xuất: ${summary.recommendedRoadmap}"
        val topLesson = summary.recommendedLessons.firstOrNull()?.title
        tvResultRoadmapDuration.text = if (!topLesson.isNullOrBlank()) {
            "${summary.recommendedDuration}\nƯu tiên đầu tiên: $topLesson"
        } else {
            summary.recommendedDuration
        }
    }

    private fun setupListeners() = with(binding) {
        btnResultDetail.setOnClickDebounced {
            startActivity(Intent(this@AssessmentResultActivity, AssessmentDetailActivity::class.java))
        }

        btnResultStartLearning.setOnClickDebounced {
            btnResultStartLearning.isEnabled = false
            val cefrCode = AssessmentSessionStore.getResultSummary().cefrCode
            lifecycleScope.launch {
                goalRepository.markOnboardingCompleted(sessionManager, cefrCode)
                val intent = Intent(this@AssessmentResultActivity, DashboardHomeActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                startActivity(intent)
                finish()
            }
        }
    }
}
