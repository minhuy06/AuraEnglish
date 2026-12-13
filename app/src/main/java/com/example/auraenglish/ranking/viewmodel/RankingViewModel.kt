package com.example.auraenglish.ranking.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.ui.UserFacingError
import com.example.auraenglish.ranking.data.RankEntry
import com.example.auraenglish.ranking.data.RankPeriod
import com.example.auraenglish.ranking.data.ScoreRepository
import kotlinx.coroutines.launch

data class RankUiState(
    val period: RankPeriod = RankPeriod.DAY,
    val podium: List<RankEntry> = emptyList(),
    val listRows: List<RankEntry> = emptyList(),
    val me: RankEntry? = null,
    val aboveMe: RankEntry? = null,
    val loading: Boolean = false
)

class RankingViewModel : ViewModel() {

    private val scores = ScoreRepository()
    private val _uiState = MutableLiveData(RankUiState(loading = true))
    val uiState: LiveData<RankUiState> = _uiState

    init {
        setPeriod(RankPeriod.DAY)
    }

    fun setPeriod(period: RankPeriod) {
        _uiState.value = (_uiState.value ?: RankUiState()).copy(period = period, loading = true)
        viewModelScope.launch {
            val uid = FirebaseProvider.currentUid()
            val result = scores.loadLeaderboard(uid, period)
            result.onSuccess { board ->
                _uiState.value = RankUiState(
                    period = period,
                    podium = board.podium,
                    listRows = board.listRows,
                    me = board.me,
                    aboveMe = board.aboveMe,
                    loading = false
                )
            }.onFailure {
                // Query/index lỗi → UI trống, không hiện message kỹ thuật
                UserFacingError.silent("ranking", it)
                _uiState.value = RankUiState(period = period, loading = false)
            }
        }
    }

    fun refresh() {
        setPeriod(_uiState.value?.period ?: RankPeriod.DAY)
    }
}
