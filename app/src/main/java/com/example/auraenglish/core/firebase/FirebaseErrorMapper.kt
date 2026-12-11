package com.example.auraenglish.core.firebase

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException

/**
 * Chuyển đổi exception từ Firebase Auth / Firestore sang thông báo tiếng Việt thân thiện.
 */
object FirebaseErrorMapper {
    fun toUserMessage(throwable: Throwable, fallback: String = "Đã có lỗi xảy ra. Vui lòng thử lại."): String {
        return when (throwable) {
            is FirebaseAuthUserCollisionException -> "Email này đã được đăng ký. Vui lòng đăng nhập hoặc dùng email khác."
            is FirebaseAuthWeakPasswordException -> "Mật khẩu quá yếu. Vui lòng chọn mật khẩu mạnh hơn."
            is FirebaseAuthInvalidUserException -> "Tài khoản không tồn tại hoặc đã bị vô hiệu hóa."
            is FirebaseAuthInvalidCredentialsException -> "Email hoặc mật khẩu không chính xác."
            is FirebaseNetworkException -> "Không có kết nối mạng. Vui lòng kiểm tra Internet và thử lại."
            is FirebaseAuthException -> when (throwable.errorCode) {
                "ERROR_TOO_MANY_REQUESTS" -> "Bạn thao tác quá nhanh. Vui lòng đợi ít phút rồi thử lại."
                "ERROR_USER_DISABLED" -> "Tài khoản này đã bị khóa."
                "ERROR_OPERATION_NOT_ALLOWED" -> "Phương thức đăng nhập này chưa được bật trên Firebase Console."
                else -> throwable.localizedMessage ?: fallback
            }
            else -> throwable.message?.takeIf { it.isNotBlank() } ?: fallback
        }
    }
}
