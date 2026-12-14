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

object AdminStatisticsSampleData {

    fun get(period: AdminStatisticsPeriod): AdminStatisticsUiModel = when (period) {
        AdminStatisticsPeriod.DAY -> AdminStatisticsUiModel(
            period = period,
            totalStudents = 1_248,
            totalStudentsChange = 2.1,
            activeStudents = 164,
            activeStudentsChange = 5.4,
            completionPercent = 76,
            completionChange = 1.8,
            revenueVnd = 3_250_000L,
            revenueChange = 4.2,
            activity = listOf(
                AdminActivityPoint("00-06", 18),
                AdminActivityPoint("06-12", 54),
                AdminActivityPoint("12-18", 49),
                AdminActivityPoint("18-24", 43)
            ),
            topCourses = defaultTopCourses()
        )

        AdminStatisticsPeriod.WEEK -> AdminStatisticsUiModel(
            period = period,
            totalStudents = 1_248,
            totalStudentsChange = 8.4,
            activeStudents = 386,
            activeStudentsChange = 12.6,
            completionPercent = 74,
            completionChange = 3.2,
            revenueVnd = 18_450_000L,
            revenueChange = 6.8,
            activity = listOf(
                AdminActivityPoint("T2", 214),
                AdminActivityPoint("T3", 286),
                AdminActivityPoint("T4", 263),
                AdminActivityPoint("T5", 342),
                AdminActivityPoint("T6", 318),
                AdminActivityPoint("T7", 271),
                AdminActivityPoint("CN", 229)
            ),
            topCourses = defaultTopCourses()
        )

        AdminStatisticsPeriod.MONTH -> AdminStatisticsUiModel(
            period = period,
            totalStudents = 1_248,
            totalStudentsChange = 12.1,
            activeStudents = 917,
            activeStudentsChange = 9.3,
            completionPercent = 71,
            completionChange = 4.7,
            revenueVnd = 72_800_000L,
            revenueChange = 11.5,
            activity = listOf(
                AdminActivityPoint("Tuần 1", 624),
                AdminActivityPoint("Tuần 2", 751),
                AdminActivityPoint("Tuần 3", 843),
                AdminActivityPoint("Tuần 4", 917)
            ),
            topCourses = defaultTopCourses()
        )

        AdminStatisticsPeriod.YEAR -> AdminStatisticsUiModel(
            period = period,
            totalStudents = 1_248,
            totalStudentsChange = 38.6,
            activeStudents = 1_106,
            activeStudentsChange = 24.8,
            completionPercent = 68,
            completionChange = 7.9,
            revenueVnd = 684_500_000L,
            revenueChange = 31.4,
            activity = listOf(
                AdminActivityPoint("T1", 438),
                AdminActivityPoint("T3", 562),
                AdminActivityPoint("T5", 704),
                AdminActivityPoint("T7", 815),
                AdminActivityPoint("T9", 926),
                AdminActivityPoint("T11", 1_038),
                AdminActivityPoint("T12", 1_106)
            ),
            topCourses = defaultTopCourses()
        )
    }

    private fun defaultTopCourses(): List<AdminCoursePerformance> = listOf(
        AdminCoursePerformance("Ngữ pháp trọng tâm", 680, 82),
        AdminCoursePerformance("Tiếng Anh công sở", 420, 78),
        AdminCoursePerformance("Luyện nghe & Phản xạ", 310, 73)
    )
}
