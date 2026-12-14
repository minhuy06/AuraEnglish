package com.example.auraenglish.goal.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.lifecycle.lifecycleScope
import com.example.auraenglish.R
import com.example.auraenglish.auth.utils.applyAuthInsets
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.databinding.ActivityGoalSelectionBinding
import com.example.auraenglish.goal.data.AssessmentGoalInput
import com.example.auraenglish.goal.data.AssessmentSessionStore
import com.example.auraenglish.goal.repository.GoalRepository
import com.example.auraenglish.practice.utils.setOnClickDebounced
import kotlinx.coroutines.launch

class GoalSelectionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityGoalSelectionBinding
    private val goalRepository = GoalRepository()
    private lateinit var sessionManager: SessionManager

    private var selectedGoalId: String = "daily"
    private var selectedScoreIndex: Int = 1
    private var selectedDailyMinutes: Int = 15

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        binding = ActivityGoalSelectionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyAuthInsets(binding.rootGoalSelection)

        sessionManager = SessionManager(this)
        setupOptionListeners()
        setupActionButtons()
        updateSelectionUi()
    }

    private fun setupOptionListeners() = with(binding) {
        cardGoalDaily.setOnClickListener {
            selectedGoalId = "daily"
            updateSelectionUi()
        }
        cardGoalToeic.setOnClickListener {
            selectedGoalId = "toeic"
            updateSelectionUi()
        }
        cardGoalIelts.setOnClickListener {
            selectedGoalId = "ielts"
            updateSelectionUi()
        }
        cardGoalSchool.setOnClickListener {
            selectedGoalId = "school"
            updateSelectionUi()
        }

        listOf(btnScoreOpt1, btnScoreOpt2, btnScoreOpt3, btnScoreOpt4, btnScoreOpt5, btnScoreOpt6)
            .forEachIndexed { index, button ->
                button.setOnClickListener {
                    selectedScoreIndex = index
                    updateScoreAndDurationUi()
                }
            }

        btnDuration10.setOnClickListener {
            selectedDailyMinutes = 10
            updateScoreAndDurationUi()
        }
        btnDuration15.setOnClickListener {
            selectedDailyMinutes = 15
            updateScoreAndDurationUi()
        }
        btnDuration30.setOnClickListener {
            selectedDailyMinutes = 30
            updateScoreAndDurationUi()
        }
    }

    private fun updateSelectionUi() = with(binding) {
        val selectedTitleColor = ContextCompat.getColor(this@GoalSelectionActivity, R.color.goal_primary_dark)
        val defaultTitleColor = ContextCompat.getColor(this@GoalSelectionActivity, R.color.goal_text_primary)

        val options = listOf(
            GoalOptionViews("daily", cardGoalDaily, tvTitleDaily, ivCheckDaily),
            GoalOptionViews("toeic", cardGoalToeic, tvTitleToeic, ivCheckToeic),
            GoalOptionViews("ielts", cardGoalIelts, tvTitleIelts, ivCheckIelts),
            GoalOptionViews("school", cardGoalSchool, tvTitleSchool, ivCheckSchool)
        )

        options.forEach { option ->
            val isSelected = option.id == selectedGoalId
            option.card.setBackgroundResource(
                if (isSelected) R.drawable.bg_goal_option_selected
                else R.drawable.bg_goal_card
            )
            option.title.setTextColor(if (isSelected) selectedTitleColor else defaultTitleColor)
            option.check.visibility = if (isSelected) View.VISIBLE else View.GONE
        }

        updateScoreAndDurationUi()
    }

    private fun scorePresetsForGoal(goalId: String): List<Pair<String, Int>> = when (goalId) {
        "toeic" -> listOf(
            "A1 (120+)" to 30,
            "A2 (225+)" to 40,
            "B1 (550+)" to 55,
            "B2 (785+)" to 70,
            "C1 (945+)" to 85,
            "C2 (990)" to 95
        )
        "ielts" -> listOf(
            "A1 (3.0)" to 30,
            "A2 (3.5)" to 40,
            "B1 (4.5+)" to 55,
            "B2 (5.5+)" to 70,
            "C1 (7.0+)" to 85,
            "C2 (8.5+)" to 95
        )
        else -> listOf(
            "A1 (<40)" to 30,
            "A2 (40+)" to 40,
            "B1 (55+)" to 55,
            "B2 (70+)" to 70,
            "C1 (85+)" to 85,
            "C2 (95+)" to 95
        )
    }

    private fun updateScoreAndDurationUi() = with(binding) {
        val scorePresets = scorePresetsForGoal(selectedGoalId)
        val scoreViews = listOf(btnScoreOpt1, btnScoreOpt2, btnScoreOpt3, btnScoreOpt4, btnScoreOpt5, btnScoreOpt6)
        scoreViews.forEachIndexed { index, tv ->
            tv.text = scorePresets[index].first
            styleChip(tv, index == selectedScoreIndex)
        }

        val durationViews = listOf(10 to btnDuration10, 15 to btnDuration15, 30 to btnDuration30)
        durationViews.forEach { (mins, tv) ->
            styleChip(tv, mins == selectedDailyMinutes)
        }
    }

    private fun styleChip(tv: TextView, isSelected: Boolean) {
        tv.setBackgroundResource(
            if (isSelected) R.drawable.bg_goal_option_selected
            else R.drawable.bg_goal_card
        )
        tv.setTextColor(
            ContextCompat.getColor(
                this,
                if (isSelected) R.color.goal_primary_dark else R.color.goal_text_primary
            )
        )
        tv.typeface = ResourcesCompat.getFont(
            this,
            if (isSelected) R.font.be_vietnam_pro_bold else R.font.be_vietnam_pro_medium
        )
    }

    private fun setupActionButtons() = with(binding) {
        btnGoalContinue.setOnClickDebounced {
            val targetScore = scorePresetsForGoal(selectedGoalId)[selectedScoreIndex].second
            val goalInput = AssessmentGoalInput(
                goalId = selectedGoalId,
                targetScore = targetScore,
                dailyGoalMinutes = selectedDailyMinutes
            )

            btnGoalContinue.isEnabled = false
            lifecycleScope.launch {
                val result = goalRepository.saveLearningGoal(goalInput, sessionManager)
                btnGoalContinue.isEnabled = true
                result.onFailure {
                    Toast.makeText(
                        this@GoalSelectionActivity,
                        it.message ?: "Lưu mục tiêu thất bại, tiếp tục với cấu hình tạm.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                startActivity(Intent(this@GoalSelectionActivity, AssessmentIntroActivity::class.java))
            }
        }

        tvGoalSkip.setOnClickListener {
            AssessmentSessionStore.selectedGoalId = selectedGoalId
            AssessmentSessionStore.targetScore = scorePresetsForGoal(selectedGoalId)[selectedScoreIndex].second
            AssessmentSessionStore.dailyGoalMinutes = selectedDailyMinutes
            startActivity(Intent(this@GoalSelectionActivity, AssessmentIntroActivity::class.java))
        }
    }

    private data class GoalOptionViews(
        val id: String,
        val card: View,
        val title: TextView,
        val check: View
    )
}
