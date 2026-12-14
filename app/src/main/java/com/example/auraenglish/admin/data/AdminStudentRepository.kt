package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.model.UserProfile
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class StudentPageResult(
    val items: List<AdminStudentUiModel>,
    val lastDocument: DocumentSnapshot?,
    val hasMore: Boolean
)

/**
 * Helper thuần để chuyển đổi dữ liệu hồ sơ học viên và tính trạng thái ACTIVE / AT_RISK / SUSPENDED.
 */
object AdminStudentMapper {
    val vnZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val displayDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    fun isStudentAtRisk(
        isSuspended: Boolean,
        lastStudyDate: String,
        createdAtMillis: Long,
        today: LocalDate = LocalDate.now(vnZone)
    ): Boolean {
        if (isSuspended) return false
        val lastStudy = runCatching {
            if (lastStudyDate.isNotBlank()) LocalDate.parse(lastStudyDate) else null
        }.getOrNull()

        val referenceDate = lastStudy ?: Instant.ofEpochMilli(createdAtMillis).atZone(vnZone).toLocalDate()
        val inactiveDays = ChronoUnit.DAYS.between(referenceDate, today)
        return inactiveDays >= 7L
    }

    fun formatLastActive(lastStudyDate: String, today: LocalDate = LocalDate.now(vnZone)): String {
        if (lastStudyDate.isBlank()) return "Chưa có hoạt động"
        val date = runCatching { LocalDate.parse(lastStudyDate) }.getOrNull() ?: return lastStudyDate
        val days = ChronoUnit.DAYS.between(date, today)
        return when {
            days <= 0L -> "Hôm nay"
            days == 1L -> "Hôm qua"
            else -> "$days ngày trước"
        }
    }

    fun formatJoinedDate(createdAtMillis: Long): String {
        return Instant.ofEpochMilli(createdAtMillis).atZone(vnZone).toLocalDate().format(displayDateFmt)
    }

    fun buildInitials(fullName: String, email: String): String {
        val source = fullName.trim().ifBlank { email.substringBefore("@") }
        val parts = source.split(" ").filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
            parts.size == 1 -> parts.first().take(2).uppercase()
            else -> "HV"
        }
    }

    fun goalToCourseTitle(targetGoal: String, cefrLevel: String): String {
        val base = when (targetGoal.lowercase()) {
            "toeic" -> "Lộ trình TOEIC"
            "ielts" -> "Lộ trình IELTS"
            "school" -> "Tiếng Anh học đường"
            else -> "Giao tiếp hàng ngày"
        }
        return "$base (${cefrLevel.ifBlank { "A1" }})"
    }
}

/**
 * Repository Cloud Firestore cho phân hệ Quản lý học viên của Admin.
 * Toàn bộ thao tác đều kiểm tra quyền Admin và ghi Audit Log khi khóa/mở khóa.
 */
class AdminStudentRepository(
    private val permissionGuard: AdminPermissionGuard
) {
    private val db get() = FirebaseProvider.db
    private val usersCol get() = db.collection(FirestoreCollections.USERS)
    private val auditLogsCol get() = db.collection(FirestoreCollections.ADMIN_AUDIT_LOGS)
    private val examAttemptsCol get() = db.collection(FirestoreCollections.EXAM_ATTEMPTS)
    private val grammarAttemptsCol get() = db.collection(FirestoreCollections.GRAMMAR_ATTEMPTS)
    private val assessmentsCol get() = db.collection(FirestoreCollections.USER_ASSESSMENTS)

    /**
     * Lấy danh sách học viên theo trang (phân trang cursor Firestore).
     */
    suspend fun fetchStudentsPage(
        lastDoc: DocumentSnapshot? = null,
        pageSize: Int = 20
    ): Result<StudentPageResult> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }

        return try {
            var query: Query = usersCol
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(pageSize.toLong())

            if (lastDoc != null) {
                query = query.startAfter(lastDoc)
            }

            val snapshot = query.get().await()
            val docs = snapshot.documents
            val items = docs.mapNotNull { mapStudentDoc(it) }

            Result.success(
                StudentPageResult(
                    items = items,
                    lastDocument = docs.lastOrNull(),
                    hasMore = docs.size >= pageSize
                )
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải danh sách học viên."))
            )
        }
    }

    /**
     * Lấy chi tiết hồ sơ, tiến độ học tập và lịch sử thi gần nhất của một học viên.
     */
    suspend fun fetchStudentDetail(uid: String): Result<AdminStudentDetail> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }

        return try {
            coroutineScope {
                val userDeferred = async { usersCol.document(uid).get().await() }
                val examDeferred = async { examAttemptsCol.whereEqualTo("uid", uid).get().await().documents }
                val grammarDeferred = async { grammarAttemptsCol.whereEqualTo("uid", uid).get().await().documents }
                val assessDeferred = async { assessmentsCol.whereEqualTo("uid", uid).get().await().documents }

                val userDoc = userDeferred.await()
                val baseStudent = mapStudentDoc(userDoc)
                    ?: return@coroutineScope Result.failure(IllegalStateException("Không tìm thấy hồ sơ học viên."))

                val rawAttempts = mutableListOf<Pair<Long, AdminStudentAttemptItem>>()

                examDeferred.await().forEach { doc ->
                    val ts = extractTimestampMillis(doc, "completedAt", "createdAt")
                    val title = doc.getString("examTitle") ?: doc.getString("title") ?: "Đề thi TOEIC"
                    val score = (doc.get("score") as? Number)?.toInt() ?: (doc.get("scorePercent") as? Number)?.toInt() ?: 0
                    rawAttempts.add(
                        ts to AdminStudentAttemptItem(
                            title = title,
                            scoreText = "$score điểm",
                            dateText = AdminStudentMapper.formatJoinedDate(ts)
                        )
                    )
                }

                grammarDeferred.await().forEach { doc ->
                    val ts = extractTimestampMillis(doc, "completedAt", "createdAt")
                    val title = doc.getString("examTitle") ?: doc.getString("title") ?: "Bài tập Ngữ pháp"
                    val score = (doc.get("scorePercent") as? Number)?.toInt() ?: (doc.get("score") as? Number)?.toInt() ?: 0
                    rawAttempts.add(
                        ts to AdminStudentAttemptItem(
                            title = title,
                            scoreText = "$score%",
                            dateText = AdminStudentMapper.formatJoinedDate(ts)
                        )
                    )
                }

                assessDeferred.await().forEach { doc ->
                    val ts = extractTimestampMillis(doc, "completedAt", "createdAt")
                    val cefr = doc.getString("cefrCode") ?: "A1"
                    val score = (doc.get("score") as? Number)?.toInt() ?: 0
                    rawAttempts.add(
                        ts to AdminStudentAttemptItem(
                            title = "Kiểm tra đầu vào ($cefr)",
                            scoreText = "$score%",
                            dateText = AdminStudentMapper.formatJoinedDate(ts)
                        )
                    )
                }

                val sortedRecent = rawAttempts
                    .sortedByDescending { it.first }
                    .take(5)
                    .map { it.second }

                val enrichedStudent = baseStudent.copy(
                    completedLessons = rawAttempts.size.coerceAtMost(baseStudent.totalLessons)
                )

                val targetGoal = userDoc.getString("targetGoal").orEmpty().ifBlank { "daily" }
                val dailyGoalMinutes = (userDoc.getLong("dailyGoalMinutes") ?: 15L).toInt()

                Result.success(
                    AdminStudentDetail(
                        student = enrichedStudent,
                        targetGoal = targetGoal,
                        dailyGoalMinutes = dailyGoalMinutes,
                        totalAttempts = rawAttempts.size,
                        recentAttempts = sortedRecent
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải chi tiết học viên."))
            )
        }
    }

    /**
     * Khóa hoặc mở khóa tài khoản học viên (`LOCKED` / `ACTIVE`),
     * gắn `sessionRevokedAt` để thu hồi phiên ngay khi khóa và ghi Audit Log.
     */
    suspend fun setStudentLockStatus(
        uid: String,
        studentEmail: String,
        locked: Boolean,
        reason: String = ""
    ): Result<Unit> {
        permissionGuard.verifyAdminAccess().onFailure { return Result.failure(it) }

        return try {
            val now = Timestamp.now()
            val newStatus = if (locked) UserProfile.STATUS_LOCKED else UserProfile.STATUS_ACTIVE
            val userUpdates = hashMapOf<String, Any>(
                "status" to newStatus
            )
            if (locked) {
                userUpdates["sessionRevokedAt"] = now
            }

            val auditRef = auditLogsCol.document()
            val auditPayload = hashMapOf(
                "id" to auditRef.id,
                "adminUid" to (FirebaseProvider.currentUid() ?: "unknown_admin"),
                "action" to if (locked) "LOCK_STUDENT" else "UNLOCK_STUDENT",
                "targetUid" to uid,
                "targetEmail" to studentEmail,
                "newStatus" to newStatus,
                "reason" to reason.ifBlank {
                    if (locked) "Admin khóa tài khoản" else "Admin mở khóa tài khoản"
                },
                "createdAt" to now
            )

            val batch = db.batch()
            batch.set(usersCol.document(uid), userUpdates, SetOptions.merge())
            batch.set(auditRef, auditPayload)
            batch.commit().await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể cập nhật trạng thái tài khoản."))
            )
        }
    }

    private fun mapStudentDoc(doc: DocumentSnapshot): AdminStudentUiModel? {
        if (!doc.exists()) return null
        val role = doc.getString("role") ?: UserProfile.ROLE_USER
        if (role.equals(UserProfile.ROLE_ADMIN, ignoreCase = true)) return null

        val email = doc.getString("email").orEmpty()
        val fullName = doc.getString("fullName").orEmpty().ifBlank {
            doc.getString("username").orEmpty().ifBlank { email.substringBefore("@").ifBlank { "Học viên" } }
        }
        val statusStr = doc.getString("status") ?: UserProfile.STATUS_ACTIVE
        val isSuspended = statusStr.equals(UserProfile.STATUS_LOCKED, ignoreCase = true)

        val cefrLevel = doc.getString("cefrLevel") ?: "A1"
        val targetGoal = doc.getString("targetGoal") ?: "daily"
        val streakDays = (doc.getLong("streakDays") ?: 0L).toInt()
        val totalPoints = doc.getLong("totalPoints") ?: 0L
        val lastStudyDate = doc.getString("lastStudyDate").orEmpty()
        val createdAtMillis = extractTimestampMillis(doc, "createdAt")

        val isAtRisk = AdminStudentMapper.isStudentAtRisk(
            isSuspended = isSuspended,
            lastStudyDate = lastStudyDate,
            createdAtMillis = createdAtMillis
        )

        val totalLessons = 20
        val estimatedCompleted = ((totalPoints / 50L).toInt()).coerceIn(0, totalLessons)

        return AdminStudentUiModel(
            id = doc.id,
            fullName = fullName,
            email = email,
            initials = AdminStudentMapper.buildInitials(fullName, email),
            currentCourse = AdminStudentMapper.goalToCourseTitle(targetGoal, cefrLevel),
            completedLessons = estimatedCompleted,
            totalLessons = totalLessons,
            streakDays = streakDays,
            lastActive = AdminStudentMapper.formatLastActive(lastStudyDate),
            joinedDate = AdminStudentMapper.formatJoinedDate(createdAtMillis),
            cefrLevel = cefrLevel,
            totalPoints = totalPoints,
            isAtRisk = isAtRisk,
            isSuspended = isSuspended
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
