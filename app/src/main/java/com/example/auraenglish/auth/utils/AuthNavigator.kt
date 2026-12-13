package com.example.auraenglish.auth.utils

import android.app.Activity
import android.content.Intent
import com.example.auraenglish.admin.ui.AdminCourseManageActivity
import com.example.auraenglish.auth.ui.WelcomeActivity
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.model.UserProfile
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.dashboard.ui.DashboardHomeActivity
import com.example.auraenglish.goal.ui.GoalSelectionActivity

/**
 * Điều hướng thống nhất sau khi xác thực thành công dựa vào role và trạng thái onboarding.
 */
object AuthNavigator {
    fun navigateAfterAuth(activity: Activity, profile: UserProfile) {
        SessionManager(activity).saveSession(profile)
        val destination = when {
            profile.isAdmin() -> AdminCourseManageActivity::class.java
            !profile.onboardingCompleted -> GoalSelectionActivity::class.java
            else -> DashboardHomeActivity::class.java
        }
        activity.startActivity(
            Intent(activity, destination)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        activity.finish()
    }

    fun logoutAndNavigateToWelcome(activity: Activity) {
        FirebaseProvider.auth.signOut()
        SessionManager(activity).clearSession()
        activity.startActivity(
            Intent(activity, WelcomeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        activity.finish()
    }
}
