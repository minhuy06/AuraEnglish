package com.example.auraenglish.profile.repository

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.progress.StudyProgress
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.profile.data.LearningGoalConfigUiModel
import com.example.auraenglish.profile.data.UserProfileUiModel
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.text.NumberFormat
import java.util.Locale

data class ProfileBundle(
    val profile: UserProfileUiModel,
    val goalConfig: LearningGoalConfigUiModel
)

class WrongCurrentPasswordException(message: String) : IllegalArgumentException(message)

class ProfileRepository {

    private val usersCol
        get() = FirebaseProvider.db.collection(FirestoreCollections.USERS)

    private fun requireUid(): String =
        FirebaseProvider.currentUid()
            ?: throw IllegalStateException("Vui lòng đăng nhập tài khoản để đồng bộ dữ liệu")

    suspend fun fetchProfile(): ProfileBundle {
        val uid = requireUid()
        val authUser = FirebaseProvider.auth.currentUser
        val doc = usersCol.document(uid).get().await()

        val fullName = doc.getString("fullName")
            ?.takeIf { it.isNotBlank() }
            ?: authUser?.displayName?.takeIf { it.isNotBlank() }
            ?: "Học viên Aura"

        val email = doc.getString("email")
            ?.takeIf { it.isNotBlank() }
            ?: authUser?.email.orEmpty()

        val username = doc.getString("username")
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: email.substringBefore("@").lowercase(Locale.US)

        val phone = doc.getString("phone").orEmpty()
        val targetGoal = doc.getString("targetGoal")?.trim().orEmpty()
        val mappedGoalLabel = goalLabelFromId(targetGoal)
        val learningGoal = mappedGoalLabel
            ?: doc.getString("learningGoal")?.takeIf { it.isNotBlank() }
            ?: "Công việc / TOEIC"

        val cefrLevel = doc.getString("cefrLevel")
            ?.takeIf { it.isNotBlank() }
            ?.trim()
            ?.uppercase(Locale.US)
            ?: "B1"

        val storedStreak = (doc.getLong("streakDays") ?: 0L).toInt()
        val streakDays = StudyProgress.visibleStreak(
            storedStreak,
            doc.getString("lastStudyDate").orEmpty()
        )
        val totalPoints = (doc.getLong("totalPoints") ?: 0L).toInt()
        val avatarUrl = doc.getString("avatarUrl")?.takeIf { it.isNotBlank() }

        val formattedXp = NumberFormat.getNumberInstance(Locale.forLanguageTag("vi-VN"))
            .format(totalPoints)

        val profile = UserProfileUiModel(
            fullName = fullName,
            username = username,
            initials = buildInitials(fullName),
            cefrCode = cefrLevel,
            levelBadge = formatLevelBadge(cefrLevel),
            email = email,
            phone = phone,
            learningGoal = learningGoal,
            routeSummary = "$learningGoal ($cefrLevel)",
            streakXpSummary = "Chuỗi $streakDays ngày • $formattedXp XP",
            avatarUriString = avatarUrl
        )

        val goalConfig = LearningGoalConfigUiModel(
            dailyLessons = (doc.getLong("dailyLessons") ?: 5L).toInt(),
            reminderTime = doc.getString("reminderTime")
                ?.takeIf { it.isNotBlank() }
                ?: "20:00",
            streakProtectionEnabled = doc.getBoolean("streakProtectionEnabled") ?: true,
            autoPronounceFlashcard = doc.getBoolean("autoPronounceFlashcard") ?: true
        )

        return ProfileBundle(profile = profile, goalConfig = goalConfig)
    }

    suspend fun updateProfile(
        fullName: String,
        phone: String,
        learningGoal: String,
        avatarUrl: String?
    ) {
        val uid = requireUid()
        val authUser = FirebaseProvider.auth.currentUser
        val cleanName = fullName.trim()
        val cleanPhone = phone.replace(" ", "").trim()
        val cleanGoal = learningGoal.trim()

        val payload = mutableMapOf<String, Any>(
            "uid" to uid,
            "fullName" to cleanName,
            "phone" to cleanPhone,
            "learningGoal" to cleanGoal,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        goalIdFromLabel(cleanGoal)?.let { mappedId ->
            payload["targetGoal"] = mappedId
        }
        authUser?.email?.takeIf { it.isNotBlank() }?.let {
            payload["email"] = it
        }
        if (!avatarUrl.isNullOrBlank()) {
            payload["avatarUrl"] = avatarUrl
        }

        usersCol.document(uid).set(payload, SetOptions.merge()).await()

        authUser?.let { user ->
            val profileUpdates = UserProfileChangeRequest.Builder()
                .setDisplayName(cleanName)
                .build()
            runCatching { user.updateProfile(profileUpdates).await() }
        }
    }

    suspend fun updateGoalConfig(config: LearningGoalConfigUiModel) {
        val uid = requireUid()
        val payload = mapOf(
            "dailyLessons" to config.dailyLessons,
            "reminderTime" to config.reminderTime,
            "streakProtectionEnabled" to config.streakProtectionEnabled,
            "autoPronounceFlashcard" to config.autoPronounceFlashcard,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        usersCol.document(uid).set(payload, SetOptions.merge()).await()
    }

    suspend fun updateAutoPronounce(enabled: Boolean) {
        val uid = requireUid()
        val payload = mapOf(
            "autoPronounceFlashcard" to enabled,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        usersCol.document(uid).set(payload, SetOptions.merge()).await()
    }

    suspend fun changePassword(currentPassword: String, newPassword: String) {
        val user = FirebaseProvider.auth.currentUser
            ?: throw IllegalStateException("Vui lòng đăng nhập tài khoản để đổi mật khẩu")
        val email = user.email
            ?: throw IllegalStateException("Tài khoản hiện tại không có email xác thực")

        val credential = EmailAuthProvider.getCredential(email, currentPassword)
        try {
            user.reauthenticate(credential).await()
            user.updatePassword(newPassword).await()
        } catch (_: FirebaseAuthInvalidCredentialsException) {
            throw WrongCurrentPasswordException("Mật khẩu hiện tại không chính xác")
        } catch (_: FirebaseAuthWeakPasswordException) {
            throw IllegalArgumentException("Mật khẩu mới chưa đủ mạnh (tối thiểu 8 ký tự gồm chữ và số)")
        } catch (_: FirebaseAuthRecentLoginRequiredException) {
            throw IllegalStateException("Phiên đăng nhập đã cũ, vui lòng đăng xuất và đăng nhập lại")
        }
    }

    suspend fun sendPasswordResetEmail(): String {
        val email = FirebaseProvider.auth.currentUser?.email
            ?: throw IllegalStateException("Không tìm thấy email tài khoản đang đăng nhập")
        FirebaseProvider.auth.sendPasswordResetEmail(email).await()
        return email
    }

    fun logout(sessionManager: SessionManager) {
        FirebaseProvider.auth.signOut()
        sessionManager.clearSession()
    }

    companion object {
        fun buildInitials(name: String): String =
            name.trim()
                .split(" ")
                .filter { it.isNotBlank() }
                .takeLast(2)
                .joinToString("") { it.first().uppercase() }
                .ifBlank { "AE" }

        fun formatLevelBadge(cefr: String): String {
            val normalized = cefr.trim().uppercase(Locale.US)
            val label = when (normalized) {
                "A1" -> "Mới bắt đầu"
                "A2" -> "Sơ cấp"
                "B1" -> "Trung cấp"
                "B2" -> "Trung cao cấp"
                "C1" -> "Cao cấp"
                "C2" -> "Thành thạo"
                else -> "Học viên"
            }
            return "$normalized • $label"
        }

        fun goalLabelFromId(goalId: String?): String? = when (goalId?.trim()?.lowercase(Locale.US)) {
            "daily" -> "Giao tiếp hàng ngày"
            "toeic" -> "Công việc / TOEIC"
            "ielts" -> "Du học / IELTS"
            "school" -> "Thi cử ở trường"
            else -> null
        }

        fun goalIdFromLabel(label: String?): String? {
            val lower = label?.trim()?.lowercase(Locale.US).orEmpty()
            return when {
                lower.contains("giao tiếp") || lower.contains("daily") -> "daily"
                lower.contains("toeic") || lower.contains("công việc") || lower.contains("công sở") -> "toeic"
                lower.contains("ielts") || lower.contains("du học") -> "ielts"
                lower.contains("trường") || lower.contains("thi cử") || lower.contains("school") -> "school"
                else -> null
            }
        }
    }
}
