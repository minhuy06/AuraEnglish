package com.example.auraenglish.dashboard.data

/**
 * Không còn dữ liệu mẫu cứng cho Home/Category/Store.
 * Giữ file để tránh import cũ vỡ build — dùng repository Firestore.
 */
@Deprecated("Dùng CourseCatalogRepository / StoreCatalogRepository / DashboardHomeRepository")
object DashboardSampleData
