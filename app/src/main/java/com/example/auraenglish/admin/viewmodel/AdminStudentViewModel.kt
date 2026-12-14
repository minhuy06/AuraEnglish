package com.example.auraenglish.admin.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.admin.data.AdminPermissionGuard
import com.example.auraenglish.admin.data.AdminStudentDetail
import com.example.auraenglish.admin.data.AdminStudentFilter
import com.example.auraenglish.admin.data.AdminStudentRepository
import com.example.auraenglish.admin.data.AdminStudentStatus
import com.example.auraenglish.admin.data.AdminStudentUiModel
import com.example.auraenglish.admin.data.filterAdminStudents
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.launch

data class AdminStudentListState(
    val filter: AdminStudentFilter = AdminStudentFilter.ALL,
    val students: List<AdminStudentUiModel> = emptyList(),
    val allCount: Int = 0,
    val activeCount: Int = 0,
    val atRiskCount: Int = 0,
    val suspendedCount: Int = 0,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val errorMessage: String? = null,
    val isAccessDenied: Boolean = false
)

class AdminStudentViewModel(application: Application) : AndroidViewModel(application) {

    private val permissionGuard = AdminPermissionGuard(application)
    private val repository = AdminStudentRepository(permissionGuard)

    private val _state = MutableLiveData<AdminStudentListState>()
    val state: LiveData<AdminStudentListState> = _state

    private var allStudents: List<AdminStudentUiModel> = emptyList()
    private var lastDocument: DocumentSnapshot? = null
    private var hasMore: Boolean = false
    private var isLoading: Boolean = false
    private var isLoadingMore: Boolean = false
    private var activeFilter = AdminStudentFilter.ALL
    private var query = ""

    init {
        loadInitial()
    }

    fun loadInitial() {
        if (isLoading) return
        isLoading = true
        lastDocument = null
        emitState(errorMessage = null, isAccessDenied = false)

        viewModelScope.launch {
            val result = repository.fetchStudentsPage(lastDoc = null, pageSize = PAGE_SIZE)
            isLoading = false
            result.onSuccess { page ->
                allStudents = page.items
                lastDocument = page.lastDocument
                hasMore = page.hasMore
                emitState(errorMessage = null, isAccessDenied = false)
            }.onFailure { err ->
                emitState(
                    errorMessage = err.message ?: "Không thể tải danh sách học viên.",
                    isAccessDenied = err is SecurityException
                )
            }
        }
    }

    fun loadMore() {
        if (isLoading || isLoadingMore || !hasMore) return
        isLoadingMore = true
        emitState(errorMessage = null, isAccessDenied = false)

        viewModelScope.launch {
            val result = repository.fetchStudentsPage(lastDoc = lastDocument, pageSize = PAGE_SIZE)
            isLoadingMore = false
            result.onSuccess { page ->
                val existingIds = allStudents.mapTo(HashSet()) { it.id }
                val merged = allStudents + page.items.filter { it.id !in existingIds }
                allStudents = merged
                lastDocument = page.lastDocument
                hasMore = page.hasMore
                emitState(errorMessage = null, isAccessDenied = false)
            }.onFailure { err ->
                emitState(
                    errorMessage = err.message ?: "Không thể tải thêm học viên.",
                    isAccessDenied = err is SecurityException
                )
            }
        }
    }

    fun setFilter(filter: AdminStudentFilter) {
        if (activeFilter == filter) return
        activeFilter = filter
        emitState()
    }

    fun setSearchQuery(text: String) {
        if (query == text) return
        query = text
        emitState()
    }

    fun loadStudentDetail(uid: String, onResult: (Result<AdminStudentDetail>) -> Unit) {
        viewModelScope.launch {
            onResult(repository.fetchStudentDetail(uid))
        }
    }

    fun setSuspended(
        student: AdminStudentUiModel,
        suspended: Boolean,
        onComplete: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val result = repository.setStudentLockStatus(
                uid = student.id,
                studentEmail = student.email,
                locked = suspended
            )
            result.onSuccess {
                allStudents = allStudents.map { item ->
                    if (item.id == student.id) {
                        item.copy(isSuspended = suspended)
                    } else {
                        item
                    }
                }
                emitState()
            }
            onComplete(result)
        }
    }

    private fun emitState(
        errorMessage: String? = null,
        isAccessDenied: Boolean = false
    ) {
        _state.value = AdminStudentListState(
            filter = activeFilter,
            students = filterAdminStudents(allStudents, activeFilter, query),
            allCount = allStudents.size,
            activeCount = allStudents.count { it.status == AdminStudentStatus.ACTIVE },
            atRiskCount = allStudents.count { it.status == AdminStudentStatus.AT_RISK },
            suspendedCount = allStudents.count { it.status == AdminStudentStatus.SUSPENDED },
            isLoading = isLoading,
            isLoadingMore = isLoadingMore,
            hasMore = hasMore,
            errorMessage = errorMessage,
            isAccessDenied = isAccessDenied
        )
    }

    companion object {
        private const val PAGE_SIZE = 20
    }
}
