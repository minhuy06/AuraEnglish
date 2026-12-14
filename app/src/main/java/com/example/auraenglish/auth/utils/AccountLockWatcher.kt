package com.example.auraenglish.auth.utils

import android.app.Activity
import android.widget.Toast
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.model.UserProfile
import com.google.firebase.firestore.ListenerRegistration

/**
 * Lắng nghe realtime trạng thái tài khoản trên `users/{uid}`.
 * Nếu Admin khóa tài khoản (`status == LOCKED`), tự động thu hồi phiên và điều hướng về WelcomeActivity.
 */
class AccountLockWatcher(private val activity: Activity) {

    private var registration: ListenerRegistration? = null
    private var hasRevoked: Boolean = false

    fun start() {
        val uid = FirebaseProvider.currentUid() ?: return
        if (registration != null) return

        registration = FirebaseProvider.db
            .collection(FirestoreCollections.USERS)
            .document(uid)
            .addSnapshotListener { snapshot, _ ->
                if (hasRevoked || snapshot == null || !snapshot.exists()) return@addSnapshotListener
                val status = snapshot.getString("status").orEmpty()
                if (status.equals(UserProfile.STATUS_LOCKED, ignoreCase = true)) {
                    hasRevoked = true
                    Toast.makeText(
                        activity,
                        "Tài khoản của bạn đã bị khóa bởi Quản trị viên.",
                        Toast.LENGTH_LONG
                    ).show()
                    AuthNavigator.logoutAndNavigateToWelcome(activity)
                }
            }
    }

    fun stop() {
        registration?.remove()
        registration = null
    }
}
