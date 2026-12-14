package com.example.auraenglish.auth.viewmodel

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auraenglish.auth.data.AuthRepository
import com.example.auraenglish.auth.data.EmailNotVerifiedException
import com.example.auraenglish.core.model.UiState
import com.example.auraenglish.core.model.UserProfile
import kotlinx.coroutines.launch

/**
 * ViewModel quản lý trạng thái cho toàn bộ phân hệ Xác thực (Auth).
 */
class AuthViewModel(
    private val repository: AuthRepository = AuthRepository()
) : ViewModel() {

    private val _registerState = MutableLiveData<UiState<UserProfile>>(UiState.Idle)
    val registerState: LiveData<UiState<UserProfile>> = _registerState

    private val _loginState = MutableLiveData<UiState<UserProfile>>(UiState.Idle)
    val loginState: LiveData<UiState<UserProfile>> = _loginState

    private val _verificationState = MutableLiveData<UiState<UserProfile?>>(UiState.Idle)
    val verificationState: LiveData<UiState<UserProfile?>> = _verificationState

    private val _resendState = MutableLiveData<UiState<Unit>>(UiState.Idle)
    val resendState: LiveData<UiState<Unit>> = _resendState

    private val _resetPasswordState = MutableLiveData<UiState<Unit>>(UiState.Idle)
    val resetPasswordState: LiveData<UiState<Unit>> = _resetPasswordState

    private val _sessionProfileState = MutableLiveData<UiState<UserProfile?>>(UiState.Idle)
    val sessionProfileState: LiveData<UiState<UserProfile?>> = _sessionProfileState

    private val _unverifiedEmailEvent = MutableLiveData<String?>()
    val unverifiedEmailEvent: LiveData<String?> = _unverifiedEmailEvent

    fun register(fullName: String, email: String, password: String) {
        _registerState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.registerWithEmail(fullName, email, password)
            _registerState.value = result.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message ?: "Đăng ký thất bại.") }
            )
        }
    }

    fun login(email: String, password: String) {
        _loginState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.loginWithEmail(email, password)
            result.fold(
                onSuccess = { _loginState.value = UiState.Success(it) },
                onFailure = { error ->
                    if (error is EmailNotVerifiedException) {
                        _loginState.value = UiState.Idle
                        _unverifiedEmailEvent.value = error.email
                    } else {
                        _loginState.value = UiState.Error(error.message ?: "Đăng nhập thất bại.")
                    }
                }
            )
        }
    }

    fun loginWithGoogle(idToken: String) {
        _loginState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.loginWithGoogle(idToken)
            _loginState.value = result.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message ?: "Đăng nhập Google thất bại.") }
            )
        }
    }

    fun loginDefaultAdmin() {
        _loginState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.loginOrSeedDefaultAdmin()
            _loginState.value = result.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message ?: "Đăng nhập Admin thất bại.") }
            )
        }
    }

    fun checkEmailVerification() {
        _verificationState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.checkAndSyncEmailVerification()
            _verificationState.value = result.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message ?: "Không thể kiểm tra xác minh email.") }
            )
        }
    }

    fun resendVerificationEmail() {
        _resendState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.resendVerificationEmail()
            _resendState.value = result.fold(
                onSuccess = { UiState.Success(Unit) },
                onFailure = { UiState.Error(it.message ?: "Không thể gửi lại email.") }
            )
        }
    }

    fun sendPasswordResetEmail(email: String) {
        _resetPasswordState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.sendPasswordResetEmail(email)
            _resetPasswordState.value = result.fold(
                onSuccess = { UiState.Success(Unit) },
                onFailure = { UiState.Error(it.message ?: "Không thể gửi email đặt lại mật khẩu.") }
            )
        }
    }

    fun checkExistingSession() {
        _sessionProfileState.value = UiState.Loading
        viewModelScope.launch {
            val result = repository.fetchCurrentUserProfile()
            _sessionProfileState.value = result.fold(
                onSuccess = { UiState.Success(it) },
                onFailure = { UiState.Error(it.message ?: "Phiên đăng nhập không hợp lệ.") }
            )
        }
    }

    fun consumeUnverifiedEmailEvent() {
        _unverifiedEmailEvent.value = null
    }
}
