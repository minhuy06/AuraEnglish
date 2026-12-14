package com.example.auraenglish.admin.data

enum class AdminStatisticsPeriod {
    DAY,
    WEEK,
    MONTH,
    YEAR
}

data class AdminActivityPoint(
    val label: String,
    val learners: Int,
    val attempts: Int = 0
)

data class AdminCoursePerformance(
    val title: String,
    val learnerCount: Int,
    val completionPercent: Int
)

data class AdminCefrDistribution(
    val level: String,
    val count: Int,
    val percent: Int
)

data class AdminStatisticsKpi(
    val totalStudents: Int,
    val totalStudentsChange: Double,
    val activeStudents: Int,
    val activeStudentsChange: Double,
    val totalAttempts: Int,
    val completionPercent: Int,
    val completionChange: Double,
    val revenueVnd: Long,
    val revenueChange: Double
)

data class AdminStatisticsUiModel(
    val period: AdminStatisticsPeriod = AdminStatisticsPeriod.WEEK,
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isAccessDenied: Boolean = false,
    val totalStudents: Int = 0,
    val totalStudentsChange: Double = 0.0,
    val activeStudents: Int = 0,
    val activeStudentsChange: Double = 0.0,
    val totalAttempts: Int = 0,
    val completionPercent: Int = 0,
    val completionChange: Double = 0.0,
    val revenueVnd: Long = 0L,
    val revenueChange: Double = 0.0,
    val activity: List<AdminActivityPoint> = emptyList(),
    val levelDistribution: List<AdminCefrDistribution> = emptyList(),
    val topCourses: List<AdminCoursePerformance> = emptyList()
)
