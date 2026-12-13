package com.example.auraenglish.admin.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.admin.data.AdminListeningExam
import com.example.auraenglish.admin.data.AdminListeningQuestion
import com.example.auraenglish.admin.data.AdminListeningRepository
import com.example.auraenglish.admin.data.AdminPermissionGuard
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

data class AdminListeningListState(
    val items: List<AdminListeningExam> = emptyList(),
    val isLoading: Boolean = true,
    val isAdminAuthorized: Boolean = true,
    val errorMessage: String? = null
)

class AdminListeningViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AdminListeningRepository()
    private val permissionGuard = AdminPermissionGuard(application)
    private var listener: ListenerRegistration? = null
    private var allItems: List<AdminListeningExam> = emptyList()
    private var query: String = ""

    private val _state = MutableLiveData(AdminListeningListState())
    val state: LiveData<AdminListeningListState> = _state

    private val _toast = MutableLiveData<String?>()
    val toast: LiveData<String?> = _toast

    private val _createdExamId = MutableLiveData<String?>()
    val createdExamId: LiveData<String?> = _createdExamId

    init {
        viewModelScope.launch {
            val auth = permissionGuard.verifyAdminAccess()
            if (auth.isFailure) {
                _state.value = AdminListeningListState(
                    isLoading = false,
                    isAdminAuthorized = false,
                    errorMessage = auth.exceptionOrNull()?.message
                )
                return@launch
            }
            listener = repository.observeExams(
                onUpdate = { exams ->
                    allItems = exams
                    publish()
                },
                onError = { error ->
                    _state.value = AdminListeningListState(
                        isLoading = false,
                        errorMessage = error.message ?: "Không tải được danh sách bài nghe"
                    )
                }
            )
        }
    }

    fun setQuery(text: String) {
        query = text
        publish()
    }

    fun preview(raw: String) = repository.parseQuestions(raw)

    fun createExam(title: String, rawJson: String) {
        viewModelScope.launch {
            if (!ensureAdmin()) return@launch
            val questions = if (rawJson.isBlank()) {
                emptyList()
            } else {
                val parsed = repository.parseQuestions(rawJson)
                if (parsed.isFailure) {
                    _toast.value = parsed.exceptionOrNull()?.message ?: "JSON không hợp lệ"
                    return@launch
                }
                parsed.getOrThrow()
            }
            val result = repository.createExam(title, questions)
            result.onSuccess { id ->
                _toast.value = "Đã thêm \"${title.trim()}\""
                _createdExamId.value = id
            }.onFailure { err ->
                _toast.value = err.message ?: "Không thêm được bài nghe"
            }
        }
    }

    fun deleteExam(exam: AdminListeningExam) {
        viewModelScope.launch {
            if (!ensureAdmin()) return@launch
            val result = repository.deleteExam(exam.id)
            _toast.value = if (result.isSuccess) {
                "Đã xóa \"${exam.title}\""
            } else {
                result.exceptionOrNull()?.message ?: "Không xóa được bài nghe"
            }
        }
    }

    fun clearToast() {
        _toast.value = null
    }

    fun clearCreatedExam() {
        _createdExamId.value = null
    }

    private suspend fun ensureAdmin(): Boolean {
        val auth = permissionGuard.verifyAdminAccess()
        if (auth.isFailure) {
            _toast.value = auth.exceptionOrNull()?.message ?: "Không có quyền Admin"
            return false
        }
        return true
    }

    private fun publish() {
        val q = query.trim()
        val shown = if (q.isEmpty()) {
            allItems
        } else {
            allItems.filter { it.title.contains(q, ignoreCase = true) }
        }
        _state.value = AdminListeningListState(items = shown, isLoading = false)
    }

    override fun onCleared() {
        listener?.remove()
        super.onCleared()
    }
}

data class AdminListeningDetailState(
    val exam: AdminListeningExam? = null,
    val missing: Boolean = false,
    val isAdminAuthorized: Boolean = true,
    val errorMessage: String? = null
)

class AdminListeningDetailViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AdminListeningRepository()
    private val permissionGuard = AdminPermissionGuard(application)
    private var listener: ListenerRegistration? = null
    private var examId: String = ""
    private var started = false

    private val _state = MutableLiveData(AdminListeningDetailState())
    val state: LiveData<AdminListeningDetailState> = _state

    private val _toast = MutableLiveData<String?>()
    val toast: LiveData<String?> = _toast

    fun start(id: String) {
        if (started) return
        started = true
        examId = id
        if (examId.isBlank()) {
            _state.value = AdminListeningDetailState(missing = true, errorMessage = "Không tìm thấy bài nghe.")
            return
        }
        viewModelScope.launch {
            val auth = permissionGuard.verifyAdminAccess()
            if (auth.isFailure) {
                _state.value = AdminListeningDetailState(
                    isAdminAuthorized = false,
                    errorMessage = auth.exceptionOrNull()?.message
                )
                return@launch
            }
            listener = repository.observeExam(
                examId = examId,
                onUpdate = { exam ->
                    _state.value = if (exam == null) {
                        AdminListeningDetailState(missing = true)
                    } else {
                        AdminListeningDetailState(exam = exam)
                    }
                },
                onError = { error ->
                    _toast.value = error.message ?: "Không tải được bài nghe"
                }
            )
        }
    }

    fun updateTitle(title: String) {
        viewModelScope.launch {
            if (!ensureAdmin()) return@launch
            val result = repository.updateTitle(examId, title)
            _toast.value = if (result.isSuccess) {
                "Đã đổi tên bài nghe"
            } else {
                result.exceptionOrNull()?.message ?: "Không đổi được tên"
            }
        }
    }

    fun addQuestion(audioUrl: String, answerText: String) {
        val current = _state.value?.exam ?: return
        if (answerText.isBlank()) {
            _toast.value = "Nhập câu đúng."
            return
        }
        val next = current.questions + AdminListeningQuestion(
            number = current.questions.size + 1,
            audioUrl = audioUrl.trim(),
            answerText = answerText.trim()
        )
        saveQuestions(current, next, "Đã thêm câu")
    }

    fun updateQuestion(index: Int, audioUrl: String, answerText: String) {
        val current = _state.value?.exam ?: return
        if (answerText.isBlank()) {
            _toast.value = "Nhập câu đúng."
            return
        }
        if (index !in current.questions.indices) return
        val next = current.questions.toMutableList()
        next[index] = next[index].copy(
            audioUrl = audioUrl.trim(),
            answerText = answerText.trim()
        )
        saveQuestions(current, next, "Đã cập nhật câu")
    }

    fun deleteQuestion(index: Int) {
        val current = _state.value?.exam ?: return
        if (index !in current.questions.indices) return
        val next = current.questions.filterIndexed { i, _ -> i != index }
        saveQuestions(current, next, "Đã xóa câu")
    }

    fun importJson(raw: String) {
        val current = _state.value?.exam ?: return
        val parsed = repository.parseQuestions(raw)
        if (parsed.isFailure) {
            _toast.value = parsed.exceptionOrNull()?.message ?: "JSON không hợp lệ"
            return
        }
        saveQuestions(current, parsed.getOrThrow(), "Đã nhập ${parsed.getOrThrow().size} câu")
    }

    fun preview(raw: String): Result<List<AdminListeningQuestion>> = repository.parseQuestions(raw)

    fun clearToast() {
        _toast.value = null
    }

    private fun saveQuestions(
        current: AdminListeningExam,
        questions: List<AdminListeningQuestion>,
        success: String
    ) {
        viewModelScope.launch {
            if (!ensureAdmin()) return@launch
            val result = repository.replaceQuestions(current.id, current.title, questions)
            _toast.value = if (result.isSuccess) {
                success
            } else {
                result.exceptionOrNull()?.message ?: "Không lưu được câu hỏi"
            }
        }
    }

    private suspend fun ensureAdmin(): Boolean {
        val auth = permissionGuard.verifyAdminAccess()
        if (auth.isFailure) {
            _toast.value = auth.exceptionOrNull()?.message ?: "Không có quyền Admin"
            return false
        }
        return true
    }

    override fun onCleared() {
        listener?.remove()
        super.onCleared()
    }
}
