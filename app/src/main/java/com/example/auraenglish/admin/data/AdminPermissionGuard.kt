package com.example.auraenglish.admin.data

import android.content.Context
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.session.SessionManager
import kotlinx.coroutines.tasks.await

// Kiểm tra quyền Admin qua SessionManager và xác thực lại với Firestore `users/{uid}`
class AdminPermissionGuard(context: Context) {

    private val sessionManager = SessionManager(context.applicationContext)

    fun isLocalAdmin(): Boolean = sessionManager.isAdmin()

    suspend fun verifyAdminAccess(): Result<Unit> {
        val uid = FirebaseProvider.currentUid() ?: sessionManager.getUid()
        if (uid.isNullOrBlank()) {
            return if (sessionManager.isAdmin()) {
                Result.success(Unit)
            } else {
                Result.failure(SecurityException("Bạn cần đăng nhập bằng tài khoản Admin để thực hiện thao tác này."))
            }
        }

        return try {
            val snapshot = FirebaseProvider.db
                .collection(FirestoreCollections.USERS)
                .document(uid)
                .get()
                .await()

            val remoteRole = snapshot.getString("role")
            val isAdmin = when {
                !remoteRole.isNullOrBlank() -> remoteRole.equals(SessionManager.ROLE_ADMIN, ignoreCase = true)
                else -> sessionManager.isAdmin()
            }

            if (isAdmin) {
                Result.success(Unit)
            } else {
                Result.failure(SecurityException("Tài khoản không có quyền Admin."))
            }
        } catch (_: Exception) {
            if (sessionManager.isAdmin()) {
                Result.success(Unit)
            } else {
                Result.failure(SecurityException("Không thể xác thực quyền Admin."))
            }
        }
    }
}
