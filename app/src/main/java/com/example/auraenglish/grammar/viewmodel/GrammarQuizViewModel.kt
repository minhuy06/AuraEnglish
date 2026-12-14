package com.example.auraenglish.grammar.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.grammar.data.GrammarAttemptUiModel
import com.example.auraenglish.grammar.data.GrammarExamUiModel
import com.example.auraenglish.grammar.data.GrammarQuestionUiModel
import com.example.auraenglish.grammar.data.GrammarSessionStore
import com.example.auraenglish.grammar.repository.GrammarRepository
import kotlinx.coroutines.launch

data class GrammarQuizUiState(
    val examTitle: String,
    val currentIndex: Int,
    val totalCount: Int,
    val question: GrammarQuestionUiModel,
    val selectedOptionIndex: Int? = null
) {
    val isFirst: Boolean get() = currentIndex == 0
    val isLast: Boolean get() = currentIndex == totalCount - 1
}

class GrammarQuizViewModel(
    private val repository: GrammarRepository = GrammarRepository()
) : ViewModel() {

    private val _loadState = MutableLiveData<UiState<Unit>>(UiState.Idle)
    val loadState: LiveData<UiState<Unit>> = _loadState

    private val _quizState = MutableLiveData<GrammarQuizUiState>()
    val quizState: LiveData<GrammarQuizUiState> = _quizState

    private val _submitState = MutableLiveData<UiState<GrammarAttemptUiModel>>(UiState.Idle)
    val submitState: LiveData<UiState<GrammarAttemptUiModel>> = _submitState

    private val _reviewState = MutableLiveData<UiState<GrammarAttemptUiModel>>(UiState.Idle)
    val reviewState: LiveData<UiState<GrammarAttemptUiModel>> = _reviewState

    private var currentExam: GrammarExamUiModel? = null
    private var currentIndex: Int = 0
    private val userAnswers: MutableMap<Int, Int> = mutableMapOf()

    fun loadExam(examId: String? = null) {
        if (currentExam != null) {
            emitQuizState()
            return
        }

        _loadState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.loadExam(examId)
            result.fold(
                onSuccess = { exam ->
                    if (exam.questions.isEmpty()) {
                        _loadState.value = UiState.Error("Đề ngữ pháp này chưa có câu hỏi.")
                    } else {
                        currentExam = exam
                        currentIndex = 0
                        userAnswers.clear()
                        emitQuizState()
                        _loadState.value = UiState.Success(Unit)
                    }
                },
                onFailure = { err ->
                    _loadState.value = UiState.Error(err.message ?: "Không thể tải đề ngữ pháp.")
                }
            )
        }
    }

    fun selectOption(optionIndex: Int) {
        val exam = currentExam ?: return
        val question = exam.questions.getOrNull(currentIndex) ?: return
        if (optionIndex !in question.options.indices) return

        userAnswers[question.id] = optionIndex
        emitQuizState()
    }

    fun goNext() {
        val exam = currentExam ?: return
        if (currentIndex < exam.questions.lastIndex) {
            currentIndex++
            emitQuizState()
        }
    }

    fun goPrevious() {
        if (currentIndex > 0) {
            currentIndex--
            emitQuizState()
        }
    }

    fun getUnansweredCount(): Int {
        val exam = currentExam ?: return 0
        return exam.questions.count { !userAnswers.containsKey(it.id) }
    }

    fun submitExam() {
        val exam = currentExam ?: return
        if (_submitState.value is UiState.Loading) return

        _submitState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.submitAttempt(exam, userAnswers)
            result.fold(
                onSuccess = { attempt ->
                    _submitState.value = UiState.Success(attempt)
                },
                onFailure = { err ->
                    _submitState.value = UiState.Error(
                        err.message ?: "Không thể nộp bài ngữ pháp. Vui lòng thử lại."
                    )
                }
            )
        }
    }

    fun loadAttemptForReview(attemptId: String) {
        val cached = GrammarSessionStore.lastAttempt
        if (cached != null && (attemptId.isBlank() || cached.attemptId == attemptId)) {
            _reviewState.value = UiState.Success(cached)
            return
        }

        if (attemptId.isBlank()) {
            val fallback = GrammarSessionStore.createDefaultExam()
            _reviewState.value = UiState.Success(
                GrammarAttemptUiModel(
                    attemptId = "",
                    examId = fallback.id,
                    examTitle = fallback.title,
                    questions = fallback.questions,
                    userAnswers = emptyMap(),
                    score = 0,
                    total = fallback.questions.size
                )
            )
            return
        }

        _reviewState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.loadAttempt(attemptId)
            result.fold(
                onSuccess = { attempt ->
                    if (attempt != null) {
                        GrammarSessionStore.lastAttempt = attempt
                        _reviewState.value = UiState.Success(attempt)
                    } else {
                        _reviewState.value = UiState.Error("Không tìm thấy lịch sử bài làm.")
                    }
                },
                onFailure = { err ->
                    _reviewState.value = UiState.Error(
                        err.message ?: "Không thể tải chi tiết kết quả bài làm."
                    )
                }
            )
        }
    }

    fun resetLoadState() {
        _loadState.value = UiState.Idle
    }

    fun resetSubmitState() {
        _submitState.value = UiState.Idle
    }

    private fun emitQuizState() {
        val exam = currentExam ?: return
        val q = exam.questions.getOrNull(currentIndex) ?: return
        _quizState.value = GrammarQuizUiState(
            examTitle = exam.title,
            currentIndex = currentIndex,
            totalCount = exam.questions.size,
            question = q,
            selectedOptionIndex = userAnswers[q.id]
        )
    }
}
