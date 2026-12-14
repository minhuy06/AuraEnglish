package com.example.auraenglish.room.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.room.data.InviteResult
import com.example.auraenglish.room.data.RoomMemberUiModel
import com.example.auraenglish.room.data.RoomQuestionUiModel
import com.example.auraenglish.room.data.RoomRankEntryUiModel
import com.example.auraenglish.room.data.RoomSessionConfig
import com.example.auraenglish.room.data.RoomSlotItem
import com.example.auraenglish.room.data.RoomStatus
import com.example.auraenglish.room.data.RoomTopic
import com.example.auraenglish.room.repository.RoomRepository
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch

data class RoomExamUiState(
    val currentIndex: Int,
    val totalCount: Int,
    val question: RoomQuestionUiModel,
    val selectedOptionIndex: Int? = null
) {
    val isFirst: Boolean get() = currentIndex == 0
    val isLast: Boolean get() = currentIndex == totalCount - 1
}

sealed class RoomLobbyEvent {
    data class NavigateToExam(val roomCode: String) : RoomLobbyEvent()
    data class RoomClosedOrKicked(val message: String) : RoomLobbyEvent()
}

class RoomViewModel(
    private val repository: RoomRepository = RoomRepository()
) : ViewModel() {

    // --- Hub state (Tạo / Vào phòng) ---
    private val _hubState = MutableLiveData<UiState<RoomSessionConfig>>(UiState.Idle)
    val hubState: LiveData<UiState<RoomSessionConfig>> = _hubState

    // --- Lobby & Shared Realtime state ---
    private val _roomConfig = MutableLiveData<RoomSessionConfig>()
    val roomConfig: LiveData<RoomSessionConfig> = _roomConfig

    private val _lobbySlots = MutableLiveData<List<RoomSlotItem>>()
    val lobbySlots: LiveData<List<RoomSlotItem>> = _lobbySlots

    private val _memberCount = MutableLiveData<Int>(0)
    val memberCount: LiveData<Int> = _memberCount

    private val _isRoomFull = MutableLiveData<Boolean>(false)
    val isRoomFull: LiveData<Boolean> = _isRoomFull

    private val _isCurrentUserHost = MutableLiveData<Boolean>(false)
    val isCurrentUserHost: LiveData<Boolean> = _isCurrentUserHost

    private val _isCurrentUserReady = MutableLiveData<Boolean>(false)
    val isCurrentUserReady: LiveData<Boolean> = _isCurrentUserReady

    private val _lobbyEvent = MutableLiveData<RoomLobbyEvent?>()
    val lobbyEvent: LiveData<RoomLobbyEvent?> = _lobbyEvent

    private val _actionState = MutableLiveData<UiState<String>>(UiState.Idle)
    val actionState: LiveData<UiState<String>> = _actionState

    // --- Exam state ---
    private val _examRoomState = MutableLiveData<UiState<RoomSessionConfig>>(UiState.Idle)
    val examRoomState: LiveData<UiState<RoomSessionConfig>> = _examRoomState

    private val _examState = MutableLiveData<RoomExamUiState>()
    val examState: LiveData<RoomExamUiState> = _examState

    private val _submitState = MutableLiveData<UiState<Int>>(UiState.Idle)
    val submitState: LiveData<UiState<Int>> = _submitState

    // --- Ranking Realtime state ---
    private val _rankingEntries = MutableLiveData<List<RoomRankEntryUiModel>>(emptyList())
    val rankingEntries: LiveData<List<RoomRankEntryUiModel>> = _rankingEntries

    private val _rematchState = MutableLiveData<UiState<String>>(UiState.Idle)
    val rematchState: LiveData<UiState<String>> = _rematchState

    private var activeRoomCode: String = ""
    private var latestRoom: RoomSessionConfig? = null
    private var latestMembers: List<RoomMemberUiModel> = emptyList()
    private var hasSeenSelfInMembers: Boolean = false
    private var isLeavingIntentionally: Boolean = false
    private var hasTriggeredExamNav: Boolean = false

    private var examQuestions: List<RoomQuestionUiModel> = emptyList()
    private val examAnswers: MutableMap<Int, Int> = mutableMapOf()
    private var currentIndex: Int = 0

    private var roomListener: ListenerRegistration? = null
    private var membersListener: ListenerRegistration? = null

    // ==================== HUB ====================

    fun createRoom(
        roomName: String,
        topic: RoomTopic,
        questionCount: Int,
        durationMinutes: Int
    ) {
        if (_hubState.value is UiState.Loading) return
        _hubState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.createRoom(roomName, topic, questionCount, durationMinutes)
            result.fold(
                onSuccess = { config -> _hubState.value = UiState.Success(config) },
                onFailure = { err ->
                    _hubState.value = UiState.Error(err.message ?: "Không thể tạo phòng thi.")
                }
            )
        }
    }

    fun joinRoomByCode(code: String) {
        if (_hubState.value is UiState.Loading) return
        _hubState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.joinRoomByCode(code)
            result.fold(
                onSuccess = { config -> _hubState.value = UiState.Success(config) },
                onFailure = { err ->
                    _hubState.value = UiState.Error(err.message ?: "Không thể tham gia phòng thi.")
                }
            )
        }
    }

    fun resetHubState() {
        _hubState.value = UiState.Idle
    }

    // ==================== LOBBY (REALTIME) ====================

    fun startObservingLobby(roomCode: String) {
        val normalized = roomCode.trim().uppercase()
        if (normalized.isBlank()) return
        if (activeRoomCode == normalized && roomListener != null && membersListener != null) {
            return
        }

        clearListeners()
        activeRoomCode = normalized
        hasSeenSelfInMembers = false
        isLeavingIntentionally = false
        hasTriggeredExamNav = false

        roomListener = repository.observeRoom(
            roomCode = normalized,
            onUpdate = { config ->
                latestRoom = config
                _roomConfig.value = config
                evaluateLobbyTransition()
            },
            onDeleted = {
                if (!isLeavingIntentionally) {
                    _lobbyEvent.value = RoomLobbyEvent.RoomClosedOrKicked("Phòng thi đã đóng.")
                }
            },
            onError = { message ->
                _actionState.value = UiState.Error(message)
            }
        )

        membersListener = repository.observeMembers(
            roomCode = normalized,
            onUpdate = { members ->
                latestMembers = members
                emitLobbyMembers(members)
                evaluateLobbyTransition()
            },
            onError = { message ->
                _actionState.value = UiState.Error(message)
            }
        )
    }

    fun canHostStartExam(): Boolean {
        val isHost = _isCurrentUserHost.value == true
        if (!isHost) return false
        return latestMembers.filterNot { it.isHost }.all { it.isReady }
    }

    fun toggleCurrentUserReady() {
        if (activeRoomCode.isBlank()) return
        val nextReady = !(_isCurrentUserReady.value == true)
        viewModelScope.launch {
            val result = repository.toggleReady(activeRoomCode, nextReady)
            result.fold(
                onSuccess = { nowReady ->
                    _actionState.value = UiState.Success(
                        if (nowReady) "Bạn đã sẵn sàng! Đang chờ chủ phòng bắt đầu"
                        else "Đã hủy trạng thái sẵn sàng"
                    )
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể cập nhật trạng thái.")
                }
            )
        }
    }

    fun inviteMember(rawUsername: String, onResult: (InviteResult) -> Unit) {
        if (activeRoomCode.isBlank()) return
        viewModelScope.launch {
            val result = repository.inviteMemberByUsername(activeRoomCode, rawUsername)
            onResult(result)
        }
    }

    fun removeMember(member: RoomMemberUiModel) {
        if (activeRoomCode.isBlank()) return
        viewModelScope.launch {
            val result = repository.kickMember(activeRoomCode, member.id)
            result.fold(
                onSuccess = {
                    _actionState.value = UiState.Success("Đã mời \"${member.name}\" ra khỏi phòng")
                },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể mời thành viên ra khỏi phòng.")
                }
            )
        }
    }

    fun startExamAsHost() {
        if (activeRoomCode.isBlank()) return
        if (_actionState.value is UiState.Loading) return
        _actionState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.startExam(activeRoomCode)
            result.fold(
                onSuccess = { _actionState.value = UiState.Idle },
                onFailure = { err ->
                    _actionState.value = UiState.Error(err.message ?: "Không thể bắt đầu bài thi.")
                }
            )
        }
    }

    fun leaveRoom(onComplete: () -> Unit) {
        val code = activeRoomCode
        isLeavingIntentionally = true
        clearListeners()
        if (code.isBlank()) {
            onComplete()
            return
        }
        viewModelScope.launch {
            repository.leaveRoom(code)
            onComplete()
        }
    }

    fun consumeLobbyEvent() {
        _lobbyEvent.value = null
    }

    // ==================== EXAM ====================

    fun loadExamRoom(roomCode: String) {
        val normalized = roomCode.trim().uppercase()
        if (normalized.isBlank()) {
            _examRoomState.value = UiState.Error("Thiếu mã phòng thi.")
            return
        }
        if (examQuestions.isNotEmpty() && activeRoomCode == normalized) {
            emitExamState()
            return
        }

        activeRoomCode = normalized
        _examRoomState.value = UiState.Loading

        membersListener?.remove()
        membersListener = repository.observeMembers(
            roomCode = normalized,
            onUpdate = { members ->
                latestMembers = members
                _memberCount.value = members.size
            },
            onError = { }
        )

        viewModelScope.launch {
            val result = repository.loadRoom(normalized)
            result.fold(
                onSuccess = { config ->
                    if (config.questions.isEmpty()) {
                        _examRoomState.value = UiState.Error("Phòng thi chưa có câu hỏi.")
                    } else {
                        latestRoom = config
                        examQuestions = config.questions
                        examAnswers.clear()
                        currentIndex = 0
                        _roomConfig.value = config
                        _examRoomState.value = UiState.Success(config)
                        emitExamState()
                    }
                },
                onFailure = { err ->
                    _examRoomState.value = UiState.Error(err.message ?: "Không thể tải đề thi phòng nhóm.")
                }
            )
        }
    }

    fun selectOption(optionIndex: Int) {
        val question = examQuestions.getOrNull(currentIndex) ?: return
        if (optionIndex !in question.options.indices) return
        examAnswers[question.id] = optionIndex
        emitExamState()
    }

    fun goNext() {
        if (currentIndex < examQuestions.lastIndex) {
            currentIndex++
            emitExamState()
        }
    }

    fun goPrevious() {
        if (currentIndex > 0) {
            currentIndex--
            emitExamState()
        }
    }

    fun getUnansweredCount(): Int =
        examQuestions.count { !examAnswers.containsKey(it.id) }

    fun submitRoomExam(elapsedSeconds: Int) {
        if (_submitState.value is UiState.Loading) return
        val room = latestRoom ?: return
        if (examQuestions.isEmpty()) return

        _submitState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.submitExam(
                roomCode = room.code,
                startedAtMillis = room.startedAtMillis,
                questions = examQuestions,
                userAnswers = examAnswers,
                elapsedSeconds = elapsedSeconds
            )
            result.fold(
                onSuccess = { xp -> _submitState.value = UiState.Success(xp) },
                onFailure = { err ->
                    _submitState.value = UiState.Error(err.message ?: "Không thể nộp bài thi.")
                }
            )
        }
    }

    fun resetSubmitState() {
        _submitState.value = UiState.Idle
    }

    // ==================== RANKING (REALTIME) ====================

    fun startObservingRanking(roomCode: String) {
        val normalized = roomCode.trim().uppercase()
        if (normalized.isBlank()) return
        if (activeRoomCode == normalized && membersListener != null) return

        clearListeners()
        activeRoomCode = normalized

        roomListener = repository.observeRoom(
            roomCode = normalized,
            onUpdate = { config ->
                latestRoom = config
                _roomConfig.value = config
            },
            onDeleted = { },
            onError = { message ->
                _actionState.value = UiState.Error(message)
            }
        )

        membersListener = repository.observeMembers(
            roomCode = normalized,
            onUpdate = { members ->
                latestMembers = members
                val fallbackTotal = latestRoom?.questionCount ?: 0
                val submitted = members
                    .filter { it.hasSubmitted }
                    .sortedWith(
                        compareByDescending<RoomMemberUiModel> { it.score }
                            .thenBy { it.elapsedSeconds }
                    )
                    .mapIndexed { idx, m ->
                        RoomRankEntryUiModel(
                            rank = idx + 1,
                            member = m,
                            correctCount = m.correctCount,
                            totalQuestions = m.totalQuestions.takeIf { it > 0 } ?: fallbackTotal,
                            score = m.score,
                            elapsedSeconds = m.elapsedSeconds,
                            hasSubmitted = true
                        )
                    }

                val pending = members
                    .filterNot { it.hasSubmitted }
                    .map { m ->
                        RoomRankEntryUiModel(
                            rank = 0,
                            member = m,
                            correctCount = 0,
                            totalQuestions = m.totalQuestions.takeIf { it > 0 } ?: fallbackTotal,
                            score = 0,
                            elapsedSeconds = 0,
                            hasSubmitted = false
                        )
                    }

                _rankingEntries.value = submitted + pending
            },
            onError = { message ->
                _actionState.value = UiState.Error(message)
            }
        )
    }

    fun requestRematch(roomCode: String) {
        if (_rematchState.value is UiState.Loading) return
        val normalized = roomCode.trim().uppercase()
        if (normalized.isBlank()) return

        _rematchState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.resetRoomForRematch(normalized)
            result.fold(
                onSuccess = { _rematchState.value = UiState.Success(normalized) },
                onFailure = { err ->
                    _rematchState.value = UiState.Error(err.message ?: "Không thể quay lại phòng chờ.")
                }
            )
        }
    }

    fun resetRematchState() {
        _rematchState.value = UiState.Idle
    }

    fun resetActionState() {
        _actionState.value = UiState.Idle
    }

    // ==================== INTERNAL HELPERS ====================

    private fun emitLobbyMembers(members: List<RoomMemberUiModel>) {
        val slots = mutableListOf<RoomSlotItem>()
        val filled = members.take(RoomRepository.MAX_MEMBERS)
        filled.forEach { slots.add(RoomSlotItem.Filled(it)) }
        for (idx in filled.size until RoomRepository.MAX_MEMBERS) {
            slots.add(RoomSlotItem.Empty(slotIndex = idx))
        }

        val currentMember = members.firstOrNull { it.isCurrentUser }
        if (currentMember != null) {
            hasSeenSelfInMembers = true
        } else if (hasSeenSelfInMembers && !isLeavingIntentionally) {
            _lobbyEvent.value = RoomLobbyEvent.RoomClosedOrKicked("Bạn đã được mời ra khỏi phòng.")
        }

        _lobbySlots.value = slots
        _memberCount.value = members.size
        _isRoomFull.value = members.size >= RoomRepository.MAX_MEMBERS
        _isCurrentUserHost.value = currentMember?.isHost == true
        _isCurrentUserReady.value = currentMember?.isReady == true
    }

    private fun evaluateLobbyTransition() {
        val room = latestRoom ?: return
        val currentMember = latestMembers.firstOrNull { it.isCurrentUser } ?: return

        if (room.status == RoomStatus.IN_PROGRESS && !currentMember.hasSubmitted && !hasTriggeredExamNav) {
            hasTriggeredExamNav = true
            _lobbyEvent.value = RoomLobbyEvent.NavigateToExam(room.code)
        }
    }

    private fun emitExamState() {
        val question = examQuestions.getOrNull(currentIndex) ?: return
        _examState.value = RoomExamUiState(
            currentIndex = currentIndex,
            totalCount = examQuestions.size,
            question = question,
            selectedOptionIndex = examAnswers[question.id]
        )
    }

    private fun clearListeners() {
        roomListener?.remove()
        roomListener = null
        membersListener?.remove()
        membersListener = null
    }

    override fun onCleared() {
        clearListeners()
        super.onCleared()
    }
}
