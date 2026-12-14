package com.example.auraenglish.core.ui

import android.content.Context
import android.util.Log
import android.widget.Toast

/**
 * Lỗi kỹ thuật (query/index/permission/…) không hiện raw message trên UI học viên.
 */
object UserFacingError {

    private const val TAG = "AuraEnglish"

    fun isTechnical(error: Throwable?): Boolean {
        val msg = error?.message.orEmpty()
        if (msg.length > 140) return true
        val lower = msg.lowercase()
        return lower.contains("firestore") ||
            lower.contains("firebase") ||
            lower.contains("failed_precondition") ||
            lower.contains("requires an index") ||
            lower.contains("create_composite") ||
            lower.contains("permission_denied") ||
            lower.contains("permission denied") ||
            lower.contains("unauthenticated") ||
            lower.contains("unavailable") ||
            lower.contains("deadline") ||
            lower.contains("grpc") ||
            lower.contains("http") ||
            lower.contains("ssl") ||
            lower.contains("network") ||
            lower.contains("timeout") ||
            lower.contains("status{") ||
            lower.contains("com.google")
    }

    /** Ghi log nội bộ; không Toast message kỹ thuật. */
    fun log(scope: String, error: Throwable?) {
        if (error == null) return
        Log.w(TAG, "$scope: ${error.message}", error)
    }

    /**
     * Chỉ Toast [friendly] khi lỗi không phải kỹ thuật.
     * Lỗi query/index/... → im lặng trên UI.
     */
    fun toastIfUserAction(
        context: Context,
        error: Throwable?,
        friendly: String,
        showEvenIfTechnical: Boolean = false
    ) {
        log("ui", error)
        if (!showEvenIfTechnical && isTechnical(error)) return
        Toast.makeText(context, friendly, Toast.LENGTH_SHORT).show()
    }

    /** Không Toast gì cả — chỉ log. */
    fun silent(scope: String, error: Throwable?) {
        log(scope, error)
    }
}
