package com.example.auraenglish.core.session

import android.content.Context
import com.example.auraenglish.core.model.UserProfile

class SessionManager(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun saveSession(uid: String, username: String, email: String, role: String) {
        prefs.edit()
            .putString(KEY_UID, uid)
            .putString(KEY_USERNAME, username)
            .putString(KEY_EMAIL, email)
            .putString(KEY_ROLE, role)
            .apply()
    }

    fun saveSession(profile: UserProfile) {
        prefs.edit()
            .putString(KEY_UID, profile.uid)
            .putString(KEY_USERNAME, profile.username)
            .putString(KEY_EMAIL, profile.email)
            .putString(KEY_FULL_NAME, profile.fullName)
            .putString(KEY_ROLE, profile.role)
            .putString(KEY_CEFR_LEVEL, profile.cefrLevel)
            .putBoolean(KEY_ONBOARDING_COMPLETED, profile.onboardingCompleted)
            .apply()
    }

    fun getUid(): String? = prefs.getString(KEY_UID, null)
    fun getUsername(): String = prefs.getString(KEY_USERNAME, "").orEmpty()
    fun getEmail(): String = prefs.getString(KEY_EMAIL, "").orEmpty()
    fun getFullName(): String = prefs.getString(KEY_FULL_NAME, "").orEmpty()
    fun getRole(): String = prefs.getString(KEY_ROLE, ROLE_USER).orEmpty()
    fun getCefrLevel(): String = prefs.getString(KEY_CEFR_LEVEL, "").orEmpty()
    fun isOnboardingCompleted(): Boolean = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)
    fun isLoggedIn(): Boolean = !getUid().isNullOrBlank()
    fun isAdmin(): Boolean = getRole().equals(ROLE_ADMIN, ignoreCase = true)

    fun saveCefrLevel(cefrLevel: String) {
        prefs.edit().putString(KEY_CEFR_LEVEL, cefrLevel).apply()
    }

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
    }

    fun clearSession() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val PREF_NAME = "aura_english_session"
        private const val KEY_UID = "uid"
        private const val KEY_USERNAME = "username"
        private const val KEY_EMAIL = "email"
        private const val KEY_FULL_NAME = "full_name"
        private const val KEY_ROLE = "role"
        private const val KEY_CEFR_LEVEL = "cefr_level"
        private const val KEY_ONBOARDING_COMPLETED = "onboarding_completed"
        const val ROLE_USER = "USER"
        const val ROLE_ADMIN = "ADMIN"
    }
}
