package com.example.auraenglish.core.model

import com.google.firebase.Timestamp
import com.google.firebase.firestore.Exclude
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

/**
 * Mô hình dữ liệu người dùng khớp với collection `users/{uid}` trên Cloud Firestore.
 */
@IgnoreExtraProperties
data class UserProfile(
    val uid: String = "",
    val username: String = "",
    val email: String = "",
    val fullName: String = "",
    val avatarUrl: String = "",
    val role: String = ROLE_USER,
    val status: String = STATUS_ACTIVE,
    @get:PropertyName("isVerified")
    @set:PropertyName("isVerified")
    var isVerified: Boolean = false,
    val onboardingCompleted: Boolean = false,
    val targetGoal: String = "",
    val targetScore: Int = 0,
    val cefrLevel: String = "A1",
    val dailyGoalMinutes: Int = 15,
    val reminderTime: String = "20:00",
    val streakDays: Int = 0,
    val totalPoints: Long = 0L,
    val lastStudyDate: String = "",
    val createdAt: Timestamp? = null
) {
    @Exclude
    fun isAdmin(): Boolean = role.equals(ROLE_ADMIN, ignoreCase = true)

    @Exclude
    fun isLocked(): Boolean = status.equals(STATUS_LOCKED, ignoreCase = true)

    fun toMap(): Map<String, Any?> = hashMapOf(
        "uid" to uid,
        "username" to username,
        "email" to email,
        "fullName" to fullName,
        "avatarUrl" to avatarUrl,
        "role" to role,
        "status" to status,
        "isVerified" to isVerified,
        "onboardingCompleted" to onboardingCompleted,
        "targetGoal" to targetGoal,
        "targetScore" to targetScore,
        "cefrLevel" to cefrLevel,
        "dailyGoalMinutes" to dailyGoalMinutes,
        "reminderTime" to reminderTime,
        "streakDays" to streakDays,
        "totalPoints" to totalPoints,
        "lastStudyDate" to lastStudyDate,
        "createdAt" to (createdAt ?: Timestamp.now())
    )

    companion object {
        const val ROLE_USER = "USER"
        const val ROLE_ADMIN = "ADMIN"
        const val STATUS_ACTIVE = "ACTIVE"
        const val STATUS_LOCKED = "LOCKED"
    }
}
