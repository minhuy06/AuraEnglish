package com.example.auraenglish.admin.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.admin.data.AdminPermissionGuard
import com.example.auraenglish.admin.data.AdminStatisticsPeriod
import com.example.auraenglish.admin.data.AdminStatisticsRepository
import com.example.auraenglish.admin.data.AdminStatisticsUiModel
import kotlinx.coroutines.launch

class AdminStatisticsViewModel(application: Application) : AndroidViewModel(application) {

    private val permissionGuard = AdminPermissionGuard(application)
    private val repository = AdminStatisticsRepository(permissionGuard)

    private val _state = MutableLiveData(
        AdminStatisticsUiModel(
            period = AdminStatisticsPeriod.WEEK,
            isLoading = true
        )
    )
    val state: LiveData<AdminStatisticsUiModel> = _state

    init {
        loadStatistics(AdminStatisticsPeriod.WEEK, forceRefresh = true)
    }

    fun setPeriod(period: AdminStatisticsPeriod) {
        if (_state.value?.period == period && _state.value?.isLoading == false) return
        loadStatistics(period, forceRefresh = false)
    }

    fun refresh() {
        val currentPeriod = _state.value?.period ?: AdminStatisticsPeriod.WEEK
        loadStatistics(currentPeriod, forceRefresh = true)
    }

    private fun loadStatistics(period: AdminStatisticsPeriod, forceRefresh: Boolean) {
        val prev = _state.value ?: AdminStatisticsUiModel(period = period)
        _state.value = prev.copy(
            period = period,
            isLoading = true,
            errorMessage = null,
            isAccessDenied = false
        )

        viewModelScope.launch {
            val result = repository.loadAllStatistics(period, forceRefresh = forceRefresh)
            result.onSuccess { model ->
                _state.value = model
            }.onFailure { err ->
                val isDenied = err is SecurityException
                _state.value = prev.copy(
                    period = period,
                    isLoading = false,
                    errorMessage = err.message ?: "Không thể tải thống kê hệ thống.",
                    isAccessDenied = isDenied
                )
            }
        }
    }
}
