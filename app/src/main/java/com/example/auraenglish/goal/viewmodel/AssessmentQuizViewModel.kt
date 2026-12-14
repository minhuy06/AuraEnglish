package com.example.auraenglish.goal.viewmodel

import android.os.CountDownTimer
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.goal.data.AssessmentGoalInput
import com.example.auraenglish.goal.data.AssessmentQuestion
import com.example.auraenglish.goal.data.AssessmentSessionStore
import com.example.auraenglish.goal.data.PlacementSeedData
import com.example.auraenglish.goal.repository.GoalRepository
import kotlinx.coroutines.launch

data class AssessmentQuizUiState(
    val isLoading: Boolean = true,
    val isSubmitting: Boolean = false,
    val isTimeUp: Boolean = false,
    val currentIndex: Int = 0,
    val totalCount: Int = PlacementSeedData.defaultQuestions.size,
    val question: AssessmentQuestion = PlacementSeedData.defaultQuestions.first(),
    val selectedOptionIndex: Int? = null,
    val formattedTime: String = "15:00",
    val errorMessage: String? = null
) {
    val isFirst: Boolean get() = currentIndex == 0
    val isLast: Boolean get() = currentIndex == totalCount - 1
    val progress: Int get() = currentIndex + 1
}

class AssessmentQuizViewModel : ViewModel() {

    private val goalRepository = GoalRepository()
    private var questions: List<AssessmentQuestion> = PlacementSeedData.defaultQuestions

    private val _uiState = MutableLiveData<AssessmentQuizUiState>()
    val uiState: LiveData<AssessmentQuizUiState> = _uiState

    private var currentIndex: Int = 0
    private var remainingSeconds: Long = 15 * 60L
    private var timer: CountDownTimer? = null

    init {
        AssessmentSessionStore.resetSession()
        loadQuestions()
    }

    private fun loadQuestions() {
        _uiState.value = AssessmentQuizUiState(isLoading = true)
        viewModelScope.launch {
            val result = goalRepository.loadPlacementQuestions()
            val errorMsg = result.exceptionOrNull()?.message
            questions = result.getOrElse { PlacementSeedData.defaultQuestions }
            AssessmentSessionStore.questions = questions
            currentIndex = 0
            remainingSeconds = 15 * 60L
            startTimer()
            emitState(isLoading = false, errorMessage = errorMsg)
        }
    }

    private fun startTimer() {
        timer?.cancel()
        timer = object : CountDownTimer(remainingSeconds * 1000, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                remainingSeconds = millisUntilFinished / 1000
                val mins = remainingSeconds / 60
                val secs = remainingSeconds % 60
                val formatted = String.format("%02d:%02d", mins, secs)
                _uiState.value = _uiState.value?.copy(formattedTime = formatted)
            }

            override fun onFinish() {
                _uiState.value = _uiState.value?.copy(formattedTime = "00:00", isTimeUp = true)
            }
        }.start()
    }

    fun selectOption(optionIndex: Int) {
        val q = questions.getOrNull(currentIndex) ?: return
        AssessmentSessionStore.userAnswers[q.id] = optionIndex
        emitState(isLoading = false)
    }

    fun goNext() {
        if (currentIndex < questions.lastIndex) {
            currentIndex++
            emitState(isLoading = false)
        }
    }

    fun goPrevious() {
        if (currentIndex > 0) {
            currentIndex--
            emitState(isLoading = false)
        }
    }

    fun jumpToQuestion(index: Int) {
        if (index in questions.indices) {
            currentIndex = index
            emitState(isLoading = false)
        }
    }

    fun getAnsweredCount(): Int =
        questions.count { AssessmentSessionStore.userAnswers.containsKey(it.id) }

    fun getSkippedCount(): Int =
        questions.count { !AssessmentSessionStore.userAnswers.containsKey(it.id) }

    fun submitAssessment(
        sessionManager: SessionManager,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (_uiState.value?.isSubmitting == true) return
        timer?.cancel()
        _uiState.value = _uiState.value?.copy(isSubmitting = true)

        val goalInput = AssessmentGoalInput(
            goalId = AssessmentSessionStore.selectedGoalId,
            targetScore = AssessmentSessionStore.targetScore,
            dailyGoalMinutes = AssessmentSessionStore.dailyGoalMinutes
        )

        viewModelScope.launch {
            val result = goalRepository.submitAssessmentAndSyncOnboarding(
                questions = questions,
                userAnswers = AssessmentSessionStore.userAnswers.toMap(),
                goalInput = goalInput,
                sessionManager = sessionManager
            )
            _uiState.value = _uiState.value?.copy(isSubmitting = false)
            result.onSuccess {
                onSuccess()
            }.onFailure { err ->
                onError(err.message ?: "Không thể lưu kết quả đánh giá.")
            }
        }
    }

    private fun emitState(isLoading: Boolean, errorMessage: String? = null) {
        val q = questions.getOrNull(currentIndex) ?: return
        val mins = remainingSeconds / 60
        val secs = remainingSeconds % 60
        _uiState.value = AssessmentQuizUiState(
            isLoading = isLoading,
            isSubmitting = false,
            isTimeUp = false,
            currentIndex = currentIndex,
            totalCount = questions.size,
            question = q,
            selectedOptionIndex = AssessmentSessionStore.userAnswers[q.id],
            formattedTime = String.format("%02d:%02d", mins, secs),
            errorMessage = errorMessage
        )
    }

    override fun onCleared() {
        super.onCleared()
        timer?.cancel()
    }
}
