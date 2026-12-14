package com.example.auraenglish.admin.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

/**
 * Bộ tổng hợp logic thống kê thuần (pure Kotlin) cho KPI, biểu đồ tăng trưởng,
 * phân bố trình độ CEFR và top khóa học/bộ đề phổ biến.
 */
object AdminStatisticsAggregator {

    val vnZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val cefrLevels = listOf("A1", "A2", "B1", "B2", "C1", "C2")

    data class StudentRecord(
        val uid: String,
        val cefrLevel: String,
        val createdAtMillis: Long,
        val lastStudyEpochDay: Long? = null
    )

    data class AttemptRecord(
        val uid: String,
        val targetId: String,
        val targetTitle: String,
        val scorePercent: Int,
        val isCompleted: Boolean,
        val timestampMillis: Long
    )

    data class OrderRecord(
        val amountVnd: Long,
        val timestampMillis: Long
    )

    data class CourseRecord(
        val id: String,
        val title: String,
        val fallbackLearnerCount: Int = 0
    )

    data class RawSnapshot(
        val students: List<StudentRecord>,
        val attempts: List<AttemptRecord>,
        val orders: List<OrderRecord>,
        val courses: List<CourseRecord>
    )

    fun aggregateAll(
        snapshot: RawSnapshot,
        period: AdminStatisticsPeriod,
        nowMillis: Long = System.currentTimeMillis()
    ): AdminStatisticsUiModel {
        val kpi = computeKpi(snapshot, period, nowMillis)
        val activity = computeActivitySeries(snapshot, period, nowMillis)
        val levels = computeCefrDistribution(snapshot.students)
        val topCourses = computeTopCourses(snapshot.courses, snapshot.attempts)

        return AdminStatisticsUiModel(
            period = period,
            isLoading = false,
            errorMessage = null,
            isAccessDenied = false,
            totalStudents = kpi.totalStudents,
            totalStudentsChange = kpi.totalStudentsChange,
            activeStudents = kpi.activeStudents,
            activeStudentsChange = kpi.activeStudentsChange,
            totalAttempts = kpi.totalAttempts,
            completionPercent = kpi.completionPercent,
            completionChange = kpi.completionChange,
            revenueVnd = kpi.revenueVnd,
            revenueChange = kpi.revenueChange,
            activity = activity,
            levelDistribution = levels,
            topCourses = topCourses
        )
    }

    fun computeKpi(
        snapshot: RawSnapshot,
        period: AdminStatisticsPeriod,
        nowMillis: Long = System.currentTimeMillis()
    ): AdminStatisticsKpi {
        val (currentStart, currentEnd, prevStart, prevEnd) = periodBoundsMillis(period, nowMillis)

        val totalStudents = snapshot.students.size
        val newStudentsCurrent = snapshot.students.count { it.createdAtMillis in currentStart..currentEnd }
        val newStudentsPrev = snapshot.students.count { it.createdAtMillis in prevStart..prevEnd }
        val totalStudentsChange = percentChange(newStudentsCurrent.toDouble(), newStudentsPrev.toDouble())

        val currentAttempts = snapshot.attempts.filter { it.timestampMillis in currentStart..currentEnd }
        val prevAttempts = snapshot.attempts.filter { it.timestampMillis in prevStart..prevEnd }

        val activeUidsCurrent = collectActiveUids(snapshot.students, currentAttempts, currentStart, currentEnd)
        val activeUidsPrev = collectActiveUids(snapshot.students, prevAttempts, prevStart, prevEnd)
        val activeStudents = activeUidsCurrent.size
        val activeStudentsChange = percentChange(activeStudents.toDouble(), activeUidsPrev.size.toDouble())

        val completionCurrent = computeCompletionRate(currentAttempts)
        val completionPrev = computeCompletionRate(prevAttempts)
        val completionChange = (completionCurrent - completionPrev).toDouble()

        val revenueCurrent = snapshot.orders
            .filter { it.timestampMillis in currentStart..currentEnd }
            .sumOf { it.amountVnd }
        val revenuePrev = snapshot.orders
            .filter { it.timestampMillis in prevStart..prevEnd }
            .sumOf { it.amountVnd }
        val revenueChange = percentChange(revenueCurrent.toDouble(), revenuePrev.toDouble())

        return AdminStatisticsKpi(
            totalStudents = totalStudents,
            totalStudentsChange = totalStudentsChange,
            activeStudents = activeStudents,
            activeStudentsChange = activeStudentsChange,
            totalAttempts = currentAttempts.size,
            completionPercent = completionCurrent,
            completionChange = completionChange,
            revenueVnd = revenueCurrent,
            revenueChange = revenueChange
        )
    }

    fun computeActivitySeries(
        snapshot: RawSnapshot,
        period: AdminStatisticsPeriod,
        nowMillis: Long = System.currentTimeMillis()
    ): List<AdminActivityPoint> {
        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(vnZone)
        val today = nowZoned.toLocalDate()

        return when (period) {
            AdminStatisticsPeriod.DAY -> {
                val buckets = listOf(
                    "00-06" to (0..5),
                    "06-12" to (6..11),
                    "12-18" to (12..17),
                    "18-24" to (18..23)
                )
                val todayAttempts = snapshot.attempts.filter {
                    Instant.ofEpochMilli(it.timestampMillis).atZone(vnZone).toLocalDate() == today
                }
                val todayStudents = snapshot.students.filter {
                    Instant.ofEpochMilli(it.createdAtMillis).atZone(vnZone).toLocalDate() == today
                }
                buckets.map { (label, hours) ->
                    val bucketAttempts = todayAttempts.filter {
                        Instant.ofEpochMilli(it.timestampMillis).atZone(vnZone).hour in hours
                    }
                    val bucketNewUsers = todayStudents.count {
                        Instant.ofEpochMilli(it.createdAtMillis).atZone(vnZone).hour in hours
                    }
                    val uniqueLearners = (bucketAttempts.map { it.uid }.toSet().size + bucketNewUsers)
                    AdminActivityPoint(label = label, learners = uniqueLearners, attempts = bucketAttempts.size)
                }
            }

            AdminStatisticsPeriod.WEEK -> {
                val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val labels = listOf("T2", "T3", "T4", "T5", "T6", "T7", "CN")
                labels.mapIndexed { index, label ->
                    val day = monday.plusDays(index.toLong())
                    val dayStart = day.atStartOfDay(vnZone).toInstant().toEpochMilli()
                    val dayEnd = day.plusDays(1).atStartOfDay(vnZone).toInstant().toEpochMilli() - 1
                    val dayAttempts = snapshot.attempts.filter { it.timestampMillis in dayStart..dayEnd }
                    val activeSet = collectActiveUids(snapshot.students, dayAttempts, dayStart, dayEnd)
                    val newCount = snapshot.students.count { it.createdAtMillis in dayStart..dayEnd }
                    AdminActivityPoint(
                        label = label,
                        learners = maxOf(activeSet.size, newCount),
                        attempts = dayAttempts.size
                    )
                }
            }

            AdminStatisticsPeriod.MONTH -> {
                val firstDay = today.withDayOfMonth(1)
                val lastDay = today.withDayOfMonth(today.lengthOfMonth())
                val ranges = listOf(
                    "Tuần 1" to (1..7),
                    "Tuần 2" to (8..14),
                    "Tuần 3" to (15..21),
                    "Tuần 4" to (22..lastDay.dayOfMonth)
                )
                ranges.map { (label, dayRange) ->
                    val startDate = firstDay.withDayOfMonth(dayRange.first)
                    val endDate = firstDay.withDayOfMonth(dayRange.last)
                    val startMs = startDate.atStartOfDay(vnZone).toInstant().toEpochMilli()
                    val endMs = endDate.plusDays(1).atStartOfDay(vnZone).toInstant().toEpochMilli() - 1
                    val rangeAttempts = snapshot.attempts.filter { it.timestampMillis in startMs..endMs }
                    val activeSet = collectActiveUids(snapshot.students, rangeAttempts, startMs, endMs)
                    val newCount = snapshot.students.count { it.createdAtMillis in startMs..endMs }
                    AdminActivityPoint(
                        label = label,
                        learners = maxOf(activeSet.size, newCount),
                        attempts = rangeAttempts.size
                    )
                }
            }

            AdminStatisticsPeriod.YEAR -> {
                // Hiển thị 7 tháng gần nhất trong năm (khớp 7 thanh biểu đồ UI)
                val monthsBack = (6 downTo 0).map { today.minusMonths(it.toLong()).withDayOfMonth(1) }
                monthsBack.map { monthStart ->
                    val monthEnd = monthStart.plusMonths(1)
                    val startMs = monthStart.atStartOfDay(vnZone).toInstant().toEpochMilli()
                    val endMs = monthEnd.atStartOfDay(vnZone).toInstant().toEpochMilli() - 1
                    val monthAttempts = snapshot.attempts.filter { it.timestampMillis in startMs..endMs }
                    val activeSet = collectActiveUids(snapshot.students, monthAttempts, startMs, endMs)
                    val newCount = snapshot.students.count { it.createdAtMillis in startMs..endMs }
                    AdminActivityPoint(
                        label = "T${monthStart.monthValue}",
                        learners = maxOf(activeSet.size, newCount),
                        attempts = monthAttempts.size
                    )
                }
            }
        }
    }

    fun computeCefrDistribution(students: List<StudentRecord>): List<AdminCefrDistribution> {
        val total = students.size
        val grouped = students.groupingBy { normalizeCefr(it.cefrLevel) }.eachCount()
        return cefrLevels.map { level ->
            val count = grouped[level] ?: 0
            val percent = if (total > 0) ((count * 100.0) / total).roundToInt() else 0
            AdminCefrDistribution(level = level, count = count, percent = percent)
        }
    }

    fun computeTopCourses(
        courses: List<CourseRecord>,
        attempts: List<AttemptRecord>
    ): List<AdminCoursePerformance> {
        val attemptsByTarget = attempts.groupBy { it.targetId.ifBlank { it.targetTitle } }
        val courseMap = courses.associateBy { it.id }

        val merged = mutableMapOf<String, AdminCoursePerformance>()

        courses.forEach { course ->
            val related = attemptsByTarget[course.id].orEmpty()
            val learnerCount = if (related.isNotEmpty()) {
                related.map { it.uid }.toSet().size
            } else {
                course.fallbackLearnerCount
            }
            val completion = if (related.isNotEmpty()) computeCompletionRate(related) else 0
            merged[course.id] = AdminCoursePerformance(
                title = course.title,
                learnerCount = learnerCount,
                completionPercent = completion
            )
        }

        attemptsByTarget.forEach { (key, list) ->
            if (!merged.containsKey(key) && list.isNotEmpty()) {
                val title = courseMap[key]?.title ?: list.first().targetTitle.ifBlank { "Bộ đề luyện tập" }
                merged[key] = AdminCoursePerformance(
                    title = title,
                    learnerCount = list.map { it.uid }.toSet().size,
                    completionPercent = computeCompletionRate(list)
                )
            }
        }

        return merged.values
            .sortedWith(
                compareByDescending<AdminCoursePerformance> { it.learnerCount }
                    .thenByDescending { it.completionPercent }
            )
            .take(3)
    }

    private fun normalizeCefr(raw: String): String {
        val upper = raw.trim().uppercase()
        return if (upper in cefrLevels) upper else "A1"
    }

    private fun computeCompletionRate(attempts: List<AttemptRecord>): Int {
        if (attempts.isEmpty()) return 0
        val completed = attempts.count { it.isCompleted || it.scorePercent >= 50 }
        return ((completed * 100.0) / attempts.size).roundToInt().coerceIn(0, 100)
    }

    private fun collectActiveUids(
        students: List<StudentRecord>,
        attempts: List<AttemptRecord>,
        startMs: Long,
        endMs: Long
    ): Set<String> {
        val active = attempts.mapNotNull { it.uid.takeIf { id -> id.isNotBlank() } }.toMutableSet()
        val startEpochDay = Instant.ofEpochMilli(startMs).atZone(vnZone).toLocalDate().toEpochDay()
        val endEpochDay = Instant.ofEpochMilli(endMs).atZone(vnZone).toLocalDate().toEpochDay()
        students.forEach { student ->
            val studyDay = student.lastStudyEpochDay
            if (studyDay != null && studyDay in startEpochDay..endEpochDay) {
                active.add(student.uid)
            }
        }
        return active
    }

    private data class PeriodBounds(
        val currentStart: Long,
        val currentEnd: Long,
        val prevStart: Long,
        val prevEnd: Long
    )

    private fun periodBoundsMillis(period: AdminStatisticsPeriod, nowMillis: Long): PeriodBounds {
        val now = LocalDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), vnZone)
        val today = now.toLocalDate()

        val (curStartDate, curEndDate, prevStartDate, prevEndDate) = when (period) {
            AdminStatisticsPeriod.DAY -> listOf(
                today,
                today.plusDays(1),
                today.minusDays(1),
                today
            )
            AdminStatisticsPeriod.WEEK -> {
                val mon = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                listOf(mon, mon.plusWeeks(1), mon.minusWeeks(1), mon)
            }
            AdminStatisticsPeriod.MONTH -> {
                val first = today.withDayOfMonth(1)
                listOf(first, first.plusMonths(1), first.minusMonths(1), first)
            }
            AdminStatisticsPeriod.YEAR -> {
                val jan1 = LocalDate.of(today.year, 1, 1)
                listOf(jan1, jan1.plusYears(1), jan1.minusYears(1), jan1)
            }
        }

        return PeriodBounds(
            currentStart = curStartDate.atStartOfDay(vnZone).toInstant().toEpochMilli(),
            currentEnd = curEndDate.atStartOfDay(vnZone).toInstant().toEpochMilli() - 1,
            prevStart = prevStartDate.atStartOfDay(vnZone).toInstant().toEpochMilli(),
            prevEnd = prevEndDate.atStartOfDay(vnZone).toInstant().toEpochMilli() - 1
        )
    }

    private fun percentChange(current: Double, previous: Double): Double {
        if (previous <= 0.0) {
            return if (current > 0.0) 100.0 else 0.0
        }
        val raw = ((current - previous) / previous) * 100.0
        return (raw * 10.0).roundToInt() / 10.0
    }
}
