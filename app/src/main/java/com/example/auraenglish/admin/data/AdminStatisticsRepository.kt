package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.model.UserProfile
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.time.LocalDate

/**
 * Repository tổng hợp thống kê hệ thống dành riêng cho Admin.
 * Toàn bộ endpoint đều được bảo vệ bởi [AdminPermissionGuard] (role = ADMIN).
 */
class AdminStatisticsRepository(
    private val permissionGuard: AdminPermissionGuard
) {
    private val db get() = FirebaseProvider.db

    @Volatile
    private var cachedSnapshot: AdminStatisticsAggregator.RawSnapshot? = null
    @Volatile
    private var cachedAtMillis: Long = 0L

    companion object {
        private const val CACHE_TTL_MS = 30_000L
    }

    fun invalidateCache() {
        cachedSnapshot = null
        cachedAtMillis = 0L
    }

    /**
     * Endpoint tổng hợp toàn bộ thống kê theo bộ lọc thời gian,
     * sử dụng truy vấn song song và cache ngắn 30s để tối ưu tốc độ chuyển tab.
     */
    suspend fun loadAllStatistics(
        period: AdminStatisticsPeriod,
        forceRefresh: Boolean = false
    ): Result<AdminStatisticsUiModel> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }

        return try {
            val snapshot = getOrFetchSnapshot(forceRefresh)
            Result.success(AdminStatisticsAggregator.aggregateAll(snapshot, period))
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải dữ liệu thống kê hệ thống."))
            )
        }
    }

    /**
     * Endpoint lấy riêng các chỉ số KPI tổng quan (tổng học viên, hoạt động, lượt thi, doanh thu).
     */
    suspend fun getOverviewKpi(period: AdminStatisticsPeriod): Result<AdminStatisticsKpi> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }
        return try {
            val snapshot = getOrFetchSnapshot(forceRefresh = false)
            Result.success(AdminStatisticsAggregator.computeKpi(snapshot, period))
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải KPI tổng quan.")))
        }
    }

    /**
     * Endpoint lấy riêng chuỗi biểu đồ tăng trưởng người dùng & lượt làm bài theo kỳ.
     */
    suspend fun getActivityGrowth(period: AdminStatisticsPeriod): Result<List<AdminActivityPoint>> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }
        return try {
            val snapshot = getOrFetchSnapshot(forceRefresh = false)
            Result.success(AdminStatisticsAggregator.computeActivitySeries(snapshot, period))
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải biểu đồ tăng trưởng.")))
        }
    }

    /**
     * Endpoint lấy riêng phân bố trình độ học viên (A1-C2) & top khóa học / bộ đề phổ biến nhất.
     */
    suspend fun getLevelDistributionAndTopCourses(): Result<Pair<List<AdminCefrDistribution>, List<AdminCoursePerformance>>> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }
        return try {
            val snapshot = getOrFetchSnapshot(forceRefresh = false)
            val levels = AdminStatisticsAggregator.computeCefrDistribution(snapshot.students)
            val topCourses = AdminStatisticsAggregator.computeTopCourses(snapshot.courses, snapshot.attempts)
            Result.success(levels to topCourses)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải phân bố trình độ & khóa học.")))
        }
    }

    private suspend fun getOrFetchSnapshot(forceRefresh: Boolean): AdminStatisticsAggregator.RawSnapshot {
        val now = System.currentTimeMillis()
        val existing = cachedSnapshot
        if (!forceRefresh && existing != null && (now - cachedAtMillis) < CACHE_TTL_MS) {
            return existing
        }

        val fresh = fetchRawSnapshotInParallel()
        cachedSnapshot = fresh
        cachedAtMillis = System.currentTimeMillis()
        return fresh
    }

    private suspend fun fetchRawSnapshotInParallel(): AdminStatisticsAggregator.RawSnapshot = coroutineScope {
        val usersDeferred = async { db.collection(FirestoreCollections.USERS).get().await().documents }
        val ordersDeferred = async { db.collection(FirestoreCollections.ORDERS).get().await().documents }
        val examAttemptsDeferred = async { db.collection(FirestoreCollections.EXAM_ATTEMPTS).get().await().documents }
        val grammarAttemptsDeferred = async { db.collection(FirestoreCollections.GRAMMAR_ATTEMPTS).get().await().documents }
        val assessmentsDeferred = async { db.collection(FirestoreCollections.USER_ASSESSMENTS).get().await().documents }
        val coursesDeferred = async { db.collection(FirestoreCollections.COURSES).get().await().documents }
        val toeicExamsDeferred = async { db.collection(FirestoreCollections.TOEIC_EXAMS).get().await().documents }

        val students = usersDeferred.await().mapNotNull { mapStudentDoc(it) }
        val orders = ordersDeferred.await().mapNotNull { mapOrderDoc(it) }

        val attempts = buildList {
            examAttemptsDeferred.await().mapNotNullTo(this) { mapAttemptDoc(it, defaultTitle = "Đề thi TOEIC") }
            grammarAttemptsDeferred.await().mapNotNullTo(this) { mapAttemptDoc(it, defaultTitle = "Bài tập Ngữ pháp") }
            assessmentsDeferred.await().mapNotNullTo(this) { mapAssessmentAttemptDoc(it) }
        }

        val courses = buildList {
            coursesDeferred.await().mapNotNullTo(this) { mapCourseDoc(it) }
            toeicExamsDeferred.await().mapNotNullTo(this) { mapExamSetDoc(it) }
        }

        AdminStatisticsAggregator.RawSnapshot(
            students = students,
            attempts = attempts,
            orders = orders,
            courses = courses
        )
    }

    private fun mapStudentDoc(doc: DocumentSnapshot): AdminStatisticsAggregator.StudentRecord? {
        val role = doc.getString("role") ?: UserProfile.ROLE_USER
        if (role.equals(UserProfile.ROLE_ADMIN, ignoreCase = true)) return null

        val lastStudyStr = doc.getString("lastStudyDate").orEmpty()
        val lastStudyEpochDay = runCatching {
            if (lastStudyStr.isNotBlank()) LocalDate.parse(lastStudyStr).toEpochDay() else null
        }.getOrNull()

        return AdminStatisticsAggregator.StudentRecord(
            uid = doc.id,
            cefrLevel = doc.getString("cefrLevel") ?: "A1",
            createdAtMillis = extractTimestampMillis(doc, "createdAt"),
            lastStudyEpochDay = lastStudyEpochDay
        )
    }

    private fun mapOrderDoc(doc: DocumentSnapshot): AdminStatisticsAggregator.OrderRecord? {
        val status = doc.getString("status").orEmpty()
        if (status.equals("CANCELLED", ignoreCase = true) || status.equals("FAILED", ignoreCase = true)) {
            return null
        }
        val amount = (doc.get("amount") as? Number)?.toLong()
            ?: (doc.get("totalAmount") as? Number)?.toLong()
            ?: (doc.get("price") as? Number)?.toLong()
            ?: 0L
        return AdminStatisticsAggregator.OrderRecord(
            amountVnd = amount.coerceAtLeast(0L),
            timestampMillis = extractTimestampMillis(doc, "createdAt", "paidAt")
        )
    }

    private fun mapAttemptDoc(doc: DocumentSnapshot, defaultTitle: String): AdminStatisticsAggregator.AttemptRecord? {
        val uid = doc.getString("uid") ?: doc.getString("userId") ?: return null
        val targetId = doc.getString("examId") ?: doc.getString("courseId") ?: doc.id
        val title = doc.getString("examTitle") ?: doc.getString("title") ?: defaultTitle
        val score = (doc.get("scorePercent") as? Number)?.toInt()
            ?: (doc.get("score") as? Number)?.toInt()
            ?: 0
        val completed = doc.getBoolean("isCompleted") ?: (doc.getString("status")?.equals("COMPLETED", true) ?: true)
        return AdminStatisticsAggregator.AttemptRecord(
            uid = uid,
            targetId = targetId,
            targetTitle = title,
            scorePercent = score.coerceIn(0, 100),
            isCompleted = completed,
            timestampMillis = extractTimestampMillis(doc, "completedAt", "createdAt")
        )
    }

    private fun mapAssessmentAttemptDoc(doc: DocumentSnapshot): AdminStatisticsAggregator.AttemptRecord? {
        val uid = doc.getString("uid") ?: return null
        val score = (doc.get("score") as? Number)?.toInt() ?: 0
        return AdminStatisticsAggregator.AttemptRecord(
            uid = uid,
            targetId = "placement_test",
            targetTitle = "Kiểm tra năng lực đầu vào",
            scorePercent = score.coerceIn(0, 100),
            isCompleted = true,
            timestampMillis = extractTimestampMillis(doc, "completedAt", "createdAt")
        )
    }

    private fun mapCourseDoc(doc: DocumentSnapshot): AdminStatisticsAggregator.CourseRecord? {
        val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: return null
        val learners = (doc.get("learnerCount") as? Number)?.toInt() ?: 0
        return AdminStatisticsAggregator.CourseRecord(
            id = doc.id,
            title = title,
            fallbackLearnerCount = learners
        )
    }

    private fun mapExamSetDoc(doc: DocumentSnapshot): AdminStatisticsAggregator.CourseRecord? {
        if (doc.getBoolean("isDeleted") == true) return null
        val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: return null
        val learners = (doc.get("attemptCount") as? Number)?.toInt()
            ?: (doc.get("learnerCount") as? Number)?.toInt()
            ?: 0
        return AdminStatisticsAggregator.CourseRecord(
            id = doc.id,
            title = title,
            fallbackLearnerCount = learners
        )
    }

    private fun extractTimestampMillis(doc: DocumentSnapshot, vararg fields: String): Long {
        for (field in fields) {
            val raw = doc.get(field)
            when (raw) {
                is Timestamp -> return raw.toDate().time
                is Number -> return raw.toLong()
            }
        }
        return System.currentTimeMillis()
    }
}
