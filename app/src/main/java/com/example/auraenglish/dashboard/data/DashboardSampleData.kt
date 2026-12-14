package com.example.auraenglish.dashboard.data

enum class CourseFilter { ALL, VOCAB, GRAMMAR, EXAM, LISTEN }

enum class StoreFilter { ALL, OWNED, NOT_OWNED }

data class DashCourse(
    val title: String,
    val topics: Int,
    val lessons: Int,
    val done: Int,
    val total: Int,
    val filter: CourseFilter,
    val accentRes: Int,
    val iconRes: Int,
    val doneLabel: Boolean = false,
    val id: String = "",
    val cefrLevel: String = ""
)

data class DashStoreItem(
    val index: String,
    val title: String,
    val meta: String,
    val owned: Boolean,
    val price: String = "",
    val id: String = ""
)

/**
 * Không còn dữ liệu mẫu cứng cho Home/Category/Store.
 * Giữ file để tránh import cũ vỡ build — dùng repository Firestore.
 */
@Deprecated("Dùng CourseCatalogRepository / StoreCatalogRepository / DashboardHomeRepository")
object DashboardSampleData
