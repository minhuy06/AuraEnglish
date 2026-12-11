package com.example.auraenglish.admin.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.admin.data.AdminExamShopRepository
import com.example.auraenglish.admin.data.AdminPermissionGuard
import com.example.auraenglish.admin.data.ExamSetUiModel
import com.example.auraenglish.admin.data.ExamShopFilter
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

data class AdminExamShopUiState(
    val items: List<ExamSetUiModel> = emptyList(),
    val totalCount: Int = 0,
    val filter: ExamShopFilter = ExamShopFilter.ALL,
    val query: String = "",
    val isLoading: Boolean = true,
    val isAdminAuthorized: Boolean = true,
    val errorMessage: String? = null
)

class AdminExamShopViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = AdminExamShopRepository()
    private val permissionGuard = AdminPermissionGuard(application)

    private var allItems: List<ExamSetUiModel> = emptyList()
    private var currentFilter: ExamShopFilter = ExamShopFilter.ALL
    private var currentQuery: String = ""
    private var listenerRegistration: ListenerRegistration? = null

    private val _uiState = MutableLiveData(AdminExamShopUiState())
    val uiState: LiveData<AdminExamShopUiState> = _uiState

    private val _toastEvent = MutableLiveData<String?>()
    val toastEvent: LiveData<String?> = _toastEvent

    init {
        verifyAndObserve()
    }

    private fun verifyAndObserve() {
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _uiState.value = AdminExamShopUiState(
                    isLoading = false,
                    isAdminAuthorized = false,
                    errorMessage = authResult.exceptionOrNull()?.message
                )
                return@launch
            }
            startObserving()
        }
    }

    private fun startObserving() {
        listenerRegistration?.remove()
        listenerRegistration = repository.observeExamSets(
            onUpdate = { items ->
                allItems = items
                publishFilteredState(isLoading = false, error = null)
            },
            onError = { error ->
                publishFilteredState(isLoading = false, error = error.message ?: "Lỗi tải dữ liệu")
            }
        )
    }

    fun setFilter(filter: ExamShopFilter) {
        currentFilter = filter
        publishFilteredState(isLoading = false, error = null)
    }

    fun setSearchQuery(query: String) {
        currentQuery = query
        publishFilteredState(isLoading = false, error = null)
    }

    fun createExamSet(
        title: String,
        isPaid: Boolean,
        price: Long,
        examCount: Int,
        description: String
    ) {
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _toastEvent.value = authResult.exceptionOrNull()?.message
                return@launch
            }
            val result = repository.createExamSet(
                title = title,
                isPaid = isPaid,
                price = price,
                examCount = examCount,
                questionCount = examCount,
                description = description
            )
            _toastEvent.value = if (result.isSuccess) {
                "Đã tạo bộ đề \"$title\""
            } else {
                result.exceptionOrNull()?.message ?: "Không thể tạo bộ đề"
            }
        }
    }

    fun updatePriceAndInfo(examId: String, price: Long, description: String) {
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _toastEvent.value = authResult.exceptionOrNull()?.message
                return@launch
            }
            val result = repository.updatePriceAndInfo(examId, price, description)
            _toastEvent.value = if (result.isSuccess) {
                "Đã cập nhật giá bán & thông tin"
            } else {
                result.exceptionOrNull()?.message ?: "Cập nhật thất bại"
            }
        }
    }

    fun updateFreeExam(examId: String, title: String, examCount: Int, description: String) {
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _toastEvent.value = authResult.exceptionOrNull()?.message
                return@launch
            }
            val result = repository.updateExamSet(examId, title, examCount, examCount, description)
            _toastEvent.value = if (result.isSuccess) {
                "Đã cập nhật bộ đề \"$title\""
            } else {
                result.exceptionOrNull()?.message ?: "Cập nhật thất bại"
            }
        }
    }

    fun toggleSellingStatus(item: ExamSetUiModel) {
        val nextSelling = !item.isSelling
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _toastEvent.value = authResult.exceptionOrNull()?.message
                return@launch
            }
            val result = repository.updateSellingStatus(item.id, nextSelling)
            _toastEvent.value = if (result.isSuccess) {
                if (nextSelling) "Đã mở bán lại \"${item.title}\""
                else "Đã ngừng bán \"${item.title}\""
            } else {
                result.exceptionOrNull()?.message ?: "Cập nhật trạng thái thất bại"
            }
        }
    }

    fun deleteExamSet(item: ExamSetUiModel) {
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _toastEvent.value = authResult.exceptionOrNull()?.message
                return@launch
            }
            val result = repository.deleteExamSetSafely(item.id)
            _toastEvent.value = result.fold(
                onSuccess = { softDeleted ->
                    if (softDeleted) "Đã ẩn \"${item.title}\" (giữ quyền truy cập cho học viên đã mua)"
                    else "Đã xóa bộ đề \"${item.title}\""
                },
                onFailure = { it.message ?: "Xóa bộ đề thất bại" }
            )
        }
    }

    fun importQuestionsJson(examId: String, title: String, rawJson: String) {
        viewModelScope.launch {
            val authResult = permissionGuard.verifyAdminAccess()
            if (authResult.isFailure) {
                _toastEvent.value = authResult.exceptionOrNull()?.message
                return@launch
            }
            val result = repository.importQuestionsFromJson(examId, rawJson)
            _toastEvent.value = result.fold(
                onSuccess = { count -> "Đã import $count câu hỏi vào \"$title\"" },
                onFailure = { "Lỗi JSON: ${it.message}" }
            )
        }
    }

    fun clearToast() {
        _toastEvent.value = null
    }

    private fun publishFilteredState(isLoading: Boolean, error: String?) {
        val filtered = repository.applyFilterAndSearch(allItems, currentQuery, currentFilter)
        _uiState.value = AdminExamShopUiState(
            items = filtered,
            totalCount = allItems.size,
            filter = currentFilter,
            query = currentQuery,
            isLoading = isLoading,
            isAdminAuthorized = true,
            errorMessage = error
        )
    }

    override fun onCleared() {
        super.onCleared()
        listenerRegistration?.remove()
    }
}
