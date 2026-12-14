package com.example.auraenglish.admin

import com.example.auraenglish.admin.data.AdminStatisticsAggregator
import com.example.auraenglish.admin.data.AdminStatisticsPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AdminStatisticsAggregatorTest {

    @Test
    fun aggregateAll_computesKpiActivityCefrAndTopCourses() {
        val now = LocalDateTime.of(2026, 12, 14, 14, 0)
            .atZone(AdminStatisticsAggregator.vnZone)
            .toInstant()
            .toEpochMilli()

        val snapshot = AdminStatisticsAggregator.RawSnapshot(
            students = listOf(
                AdminStatisticsAggregator.StudentRecord("u1", "B1", now - 3_600_000L),
                AdminStatisticsAggregator.StudentRecord("u2", "A2", now - 7_200_000L),
                AdminStatisticsAggregator.StudentRecord("u3", "B1", now - 86_400_000L * 10)
            ),
            attempts = listOf(
                AdminStatisticsAggregator.AttemptRecord("u1", "c1", "Ngữ pháp trọng tâm", 80, true, now - 1_800_000L),
                AdminStatisticsAggregator.AttemptRecord("u2", "c1", "Ngữ pháp trọng tâm", 40, false, now - 1_200_000L),
                AdminStatisticsAggregator.AttemptRecord("u1", "c2", "Tiếng Anh công sở", 90, true, now - 900_000L)
            ),
            orders = listOf(
                AdminStatisticsAggregator.OrderRecord(299_000L, now - 600_000L),
                AdminStatisticsAggregator.OrderRecord(199_000L, now - 300_000L)
            ),
            courses = listOf(
                AdminStatisticsAggregator.CourseRecord("c1", "Ngữ pháp trọng tâm"),
                AdminStatisticsAggregator.CourseRecord("c2", "Tiếng Anh công sở")
            )
        )

        val result = AdminStatisticsAggregator.aggregateAll(snapshot, AdminStatisticsPeriod.WEEK, now)

        assertEquals(3, result.totalStudents)
        assertEquals(2, result.activeStudents)
        assertEquals(3, result.totalAttempts)
        assertEquals(67, result.completionPercent)
        assertEquals(498_000L, result.revenueVnd)
        assertEquals(7, result.activity.size)
        assertEquals(6, result.levelDistribution.size)
        assertEquals("B1", result.levelDistribution.first { it.level == "B1" }.level)
        assertEquals(2, result.levelDistribution.first { it.level == "B1" }.count)
        assertTrue(result.topCourses.isNotEmpty())
        assertEquals("Ngữ pháp trọng tâm", result.topCourses.first().title)
    }
}
