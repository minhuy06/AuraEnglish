package com.example.auraenglish.profile.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.media.CloudinaryUploader
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.profile.data.LearningGoalConfigUiModel
import com.example.auraenglish.profile.data.UserProfileUiModel
import com.example.auraenglish.profile.repository.ProfileRepository
import com.example.auraenglish.profile.repository.WrongCurrentPasswordException
import kotlinx.coroutines.launch

object ProfileSessionStore {
    var currentProfile: UserProfileUiModel = UserProfileUiModel()
    var currentGoalConfig: LearningGoalConfigUiModel = LearningGoalConfigUiModel()

    fun reset() {
        currentProfile = UserProfileUiModel()
        currentGoalConfig = LearningGoalConfigUiModel()
    }
}

class ProfileViewModel(
    private val repository: ProfileRepository = ProfileRepository()
) : ViewModel() {

    private val _userProfile = MutableLiveData(ProfileSessionStore.currentProfile)
    val userProfile: LiveData<UserProfileUiModel> = _userProfile

    private val _goalConfig = MutableLiveData(ProfileSessionStore.currentGoalConfig)
    val goalConfig: LiveData<LearningGoalConfigUiModel> = _goalConfig

    private val _loadState = MutableLiveData<UiState<Unit>>(UiState.Idle)
    val loadState: LiveData<UiState<Unit>> = _loadState

    private val _actionState = MutableLiveData<UiState<String>>(UiState.Idle)
    val actionState: LiveData<UiState<String>> = _actionState

    private val _wrongCurrentPasswordError = MutableLiveData<String?>(null)
    val wrongCurrentPasswordError: LiveData<String?> = _wrongCurrentPasswordError

    private val _resetEmailState = MutableLiveData<UiState<String>>(UiState.Idle)
    val resetEmailState: LiveData<UiState<String>> = _resetEmailState

    fun refreshFromStore() {
        _userProfile.value = ProfileSessionStore.currentProfile
        _goalConfig.value = ProfileSessionStore.currentGoalConfig
    }

    fun loadProfileFromFirebase() {
        refreshFromStore()
        if (!FirebaseProvider.isLoggedIn()) {
            return
        }
        viewModelScope.launch {
            _loadState.value = UiState.Loading
            try {
                val bundle = repository.fetchProfile()
                ProfileSessionStore.currentProfile = bundle.profile
                ProfileSessionStore.currentGoalConfig = bundle.goalConfig
                _userProfile.value = bundle.profile
                _goalConfig.value = bundle.goalConfig
                _loadState.value = UiState.Success(Unit)
            } catch (e: Exception) {
                _loadState.value = UiState.Error(
                    e.localizedMessage ?: "Không thể tải dữ liệu hồ sơ từ máy chủ"
                )
            }
        }
    }

    fun updateProfile(
        appContext: Context,
        fullName: String,
        phone: String,
        learningGoal: String,
        selectedAvatarUri: Uri?
    ) {
        viewModelScope.launch {
            _actionState.value = UiState.Loading
            try {
                val uploadedAvatarUrl = if (selectedAvatarUri != null) {
                    CloudinaryUploader.uploadAvatar(appContext.applicationContext, selectedAvatarUri)
                } else {
                    null
                }

                repository.updateProfile(
                    fullName = fullName,
                    phone = phone,
                    learningGoal = learningGoal,
                    avatarUrl = uploadedAvatarUrl
                )

                val cleanName = fullName.trim()
                val cleanGoal = learningGoal.trim()
                val current = _userProfile.value ?: UserProfileUiModel()
                val updated = current.copy(
                    fullName = cleanName,
                    initials = ProfileRepository.buildInitials(cleanName),
                    phone = phone.replace(" ", "").trim(),
                    learningGoal = cleanGoal,
                    routeSummary = "$cleanGoal (${current.cefrCode})",
                    avatarUriString = uploadedAvatarUrl ?: current.avatarUriString
                )
                ProfileSessionStore.currentProfile = updated
                _userProfile.value = updated
                _actionState.value = UiState.Success("Đã lưu thay đổi hồ sơ")
            } catch (e: Exception) {
                _actionState.value = UiState.Error(
                    e.localizedMessage ?: "Cập nhật hồ sơ thất bại"
                )
            }
        }
    }

    fun setDailyLessons(lessons: Int) {
        val updated = (_goalConfig.value ?: LearningGoalConfigUiModel()).copy(dailyLessons = lessons)
        _goalConfig.value = updated
    }

    fun setReminderTime(timeText: String) {
        val updated = (_goalConfig.value ?: LearningGoalConfigUiModel()).copy(reminderTime = timeText)
        _goalConfig.value = updated
    }

    fun setStreakProtection(enabled: Boolean) {
        val updated = (_goalConfig.value ?: LearningGoalConfigUiModel()).copy(streakProtectionEnabled = enabled)
        _goalConfig.value = updated
    }

    fun setAutoPronounce(enabled: Boolean) {
        val previous = _goalConfig.value ?: LearningGoalConfigUiModel()
        val updated = previous.copy(autoPronounceFlashcard = enabled)
        ProfileSessionStore.currentGoalConfig = updated
        _goalConfig.value = updated

        if (!FirebaseProvider.isLoggedIn()) {
            return
        }
        viewModelScope.launch {
            try {
                repository.updateAutoPronounce(enabled)
            } catch (e: Exception) {
                ProfileSessionStore.currentGoalConfig = previous
                _goalConfig.value = previous
                _loadState.value = UiState.Error(
                    e.localizedMessage ?: "Không thể đồng bộ cài đặt phát âm"
                )
            }
        }
    }

    fun commitGoalConfig() {
        val currentConfig = _goalConfig.value ?: LearningGoalConfigUiModel()
        viewModelScope.launch {
            _actionState.value = UiState.Loading
            try {
                repository.updateGoalConfig(currentConfig)
                ProfileSessionStore.currentGoalConfig = currentConfig
                _actionState.value = UiState.Success("Đã lưu mục tiêu & nhắc nhở học tập")
            } catch (e: Exception) {
                _actionState.value = UiState.Error(
                    e.localizedMessage ?: "Lưu mục tiêu học tập thất bại"
                )
            }
        }
    }

    fun changePassword(currentPassword: String, newPassword: String) {
        _wrongCurrentPasswordError.value = null
        viewModelScope.launch {
            _actionState.value = UiState.Loading
            try {
                repository.changePassword(currentPassword, newPassword)
                _actionState.value = UiState.Success("Đã cập nhật mật khẩu thành công")
            } catch (e: WrongCurrentPasswordException) {
                _wrongCurrentPasswordError.value = e.message
                _actionState.value = UiState.Error(e.message ?: "Mật khẩu hiện tại không chính xác")
            } catch (e: Exception) {
                _actionState.value = UiState.Error(
                    e.localizedMessage ?: "Đổi mật khẩu thất bại"
                )
            }
        }
    }

    fun sendResetPasswordEmail() {
        viewModelScope.launch {
            _resetEmailState.value = UiState.Loading
            try {
                val email = repository.sendPasswordResetEmail()
                _resetEmailState.value = UiState.Success(
                    "Hướng dẫn đặt lại mật khẩu đã được gửi tới $email"
                )
            } catch (e: Exception) {
                _resetEmailState.value = UiState.Error(
                    e.localizedMessage ?: "Không thể gửi email đặt lại mật khẩu"
                )
            }
        }
    }

    fun logout(sessionManager: SessionManager) {
        repository.logout(sessionManager)
        ProfileSessionStore.reset()
        _userProfile.value = ProfileSessionStore.currentProfile
        _goalConfig.value = ProfileSessionStore.currentGoalConfig
    }

    fun resetLoadState() {
        _loadState.value = UiState.Idle
    }

    fun resetActionState() {
        _actionState.value = UiState.Idle
    }

    fun resetPasswordEmailState() {
        _resetEmailState.value = UiState.Idle
    }
}
