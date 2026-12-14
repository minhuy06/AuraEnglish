package com.example.auraenglish.dashboard.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Tiến độ học: streak, mục tiêu ngày (dailyLessons từ settings), tiến độ khóa học.
 * Streak tăng khi hoàn thành ≥1 bài trong ngày (luyện đề / nghe / bài khóa).
 */
class StudyProgressRepository {

    private val db = FirebaseProvider.db
    private val dayFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun todayKey(now: Date = Date()): String = dayFormat.format(now)

    suspend fun recordLessonCompleted(
        uid: String?,
        courseId: String? = null,
        lessonId: String? = null,
        studyMinutes: Int = 1
    ): Result<Unit> {
        if (uid.isNullOrBlank()) return Result.success(Unit)
        return try {
            val userRef = db.collection(FirestoreCollections.USERS).document(uid)
            val today = todayKey()
            val dailyRef = userRef.collection(FirestoreCollections.DAILY_PROGRESS).document(today)
            db.runTransaction { tx ->
                val userSnap = tx.get(userRef)
                val dailySnap = tx.get(dailyRef)
                val dailyGoal = (userSnap.getLong("dailyLessons") ?: 5L).toInt().coerceAtLeast(1)
                val prevCompleted = (dailySnap.getLong("completedLessons") ?: 0L).toInt()
                val prevMinutes = (dailySnap.getLong("studyMinutes") ?: 0L).toInt()
                val firstToday = prevCompleted == 0

                tx.set(
                    dailyRef,
                    mapOf(
                        "date" to today,
                        "completedLessons" to prevCompleted + 1,
                        "studyMinutes" to prevMinutes + studyMinutes.coerceAtLeast(0),
                        "dailyGoal" to dailyGoal,
                        "updatedAt" to Timestamp.now()
                    ),
                    SetOptions.merge()
                )

                if (firstToday) {
                    val lastStudyDate = userSnap.getString("lastStudyDate").orEmpty()
                    val streakDays = (userSnap.getLong("streakDays") ?: 0L).toInt()
                    val yesterday = dayFormat.format(Date(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)))
                    val protection = userSnap.getBoolean("streakProtectionEnabled") ?: true
                    val nextStreak = when {
                        lastStudyDate == today -> streakDays
                        lastStudyDate == yesterday -> streakDays + 1
                        lastStudyDate.isBlank() -> 1
                        protection && streakDays > 0 -> streakDays // giữ chuỗi nếu bật bảo vệ
                        else -> 1
                    }
                    tx.set(
                        userRef,
                        mapOf(
                            "streakDays" to nextStreak.coerceAtLeast(1),
                            "lastStudyDate" to today,
                            "updatedAt" to FieldValue.serverTimestamp()
                        ),
                        SetOptions.merge()
                    )
                }

                if (!courseId.isNullOrBlank()) {
                    val progressRef = userRef.collection(FirestoreCollections.COURSE_PROGRESS)
                        .document(courseId)
                    val progressSnap = tx.get(progressRef)
                    val completed = (progressSnap.get("completedLessonIds") as? List<*>)
                        ?.mapNotNull { it?.toString() }
                        ?.toMutableSet()
                        ?: mutableSetOf()
                    if (!lessonId.isNullOrBlank()) completed.add(lessonId)
                    val lessonTotal = (progressSnap.getLong("lessonTotal") ?: 0L).toInt()
                    val done = completed.size
                    val fullyDone = lessonTotal > 0 && done >= lessonTotal
                    tx.set(
                        progressRef,
                        mapOf(
                            "courseId" to courseId,
                            "completedLessonIds" to completed.toList(),
                            "completedCount" to done,
                            "lessonTotal" to lessonTotal,
                            "fullyCompleted" to fullyDone,
                            "lastOpenedAt" to Timestamp.now(),
                            "updatedAt" to Timestamp.now()
                        ),
                        SetOptions.merge()
                    )
                }
                null
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markCourseOpened(
        uid: String?,
        courseId: String,
        lessonTotal: Int
    ): Result<Unit> {
        if (uid.isNullOrBlank() || courseId.isBlank()) return Result.success(Unit)
        return try {
            db.collection(FirestoreCollections.USERS).document(uid)
                .collection(FirestoreCollections.COURSE_PROGRESS)
                .document(courseId)
                .set(
                    mapOf(
                        "courseId" to courseId,
                        "lessonTotal" to lessonTotal.coerceAtLeast(0),
                        "lastOpenedAt" to Timestamp.now(),
                        "updatedAt" to Timestamp.now()
                    ),
                    SetOptions.merge()
                )
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadDailyProgress(uid: String?, dateKey: String = todayKey()): Pair<Int, Int> {
        if (uid.isNullOrBlank()) return 0 to 5
        return try {
            val user = db.collection(FirestoreCollections.USERS).document(uid).get().await()
            val goal = (user.getLong("dailyLessons") ?: 5L).toInt().coerceAtLeast(1)
            val daily = user.reference.collection(FirestoreCollections.DAILY_PROGRESS)
                .document(dateKey).get().await()
            val done = (daily.getLong("completedLessons") ?: 0L).toInt()
            done to goal
        } catch (_: Exception) {
            0 to 5
        }
    }

    suspend fun loadWeekStudiedDays(uid: String?): Set<Int> {
        if (uid.isNullOrBlank()) return emptySet()
        return try {
            val cal = Calendar.getInstance()
            val keys = (0..6).map { offset ->
                val c = Calendar.getInstance()
                c.add(Calendar.DAY_OF_YEAR, -offset)
                dayFormat.format(c.time) to c.get(Calendar.DAY_OF_WEEK)
            }
            val startKey = keys.last().first
            val docs = db.collection(FirestoreCollections.USERS).document(uid)
                .collection(FirestoreCollections.DAILY_PROGRESS)
                .whereGreaterThanOrEqualTo("date", startKey)
                .get()
                .await()
                .documents
            val studiedKeys = docs.filter {
                ((it.getLong("completedLessons") ?: 0L).toInt()) > 0
            }.map { it.id }.toSet()
            keys.filter { it.first in studiedKeys }.map { it.second }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    suspend fun loadCourseProgressMap(uid: String?): Map<String, CourseProgressDoc> {
        if (uid.isNullOrBlank()) return emptyMap()
        return try {
            db.collection(FirestoreCollections.USERS).document(uid)
                .collection(FirestoreCollections.COURSE_PROGRESS)
                .get()
                .await()
                .documents
                .mapNotNull { doc ->
                    val id = doc.id
                    CourseProgressDoc(
                        courseId = id,
                        completedCount = (doc.getLong("completedCount") as? Number)?.toInt()
                            ?: (doc.get("completedLessonIds") as? List<*>)?.size ?: 0,
                        lessonTotal = (doc.getLong("lessonTotal") as? Number)?.toInt() ?: 0,
                        fullyCompleted = doc.getBoolean("fullyCompleted") == true,
                        lastOpenedAtMs = doc.getTimestamp("lastOpenedAt")?.toDate()?.time ?: 0L
                    ) to id
                }
                .associate { it.second to it.first }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** Cấp cao nhất đã mở khóa nhờ hoàn thành đủ khóa ở cấp hiện tại. */
    fun resolveUnlockedThrough(
        userCefr: String,
        courses: List<PublishedCourse>,
        progress: Map<String, CourseProgressDoc>
    ): String {
        var unlocked = CefrLevels.normalize(userCefr)
        val levels = listOf("A1", "A2", "B1", "B2", "C1", "C2")
        for (level in levels) {
            if (CefrLevels.rank(level) > CefrLevels.rank(unlocked) + 1) break
            if (CefrLevels.rank(level) < CefrLevels.rank(unlocked)) continue
            val atLevel = courses.filter {
                CefrLevels.normalize(it.cefrLevel) == level && it.isPublished
            }
            if (atLevel.isEmpty()) continue
            val allDone = atLevel.all { course ->
                val p = progress[course.id]
                val total = course.lessonCount.coerceAtLeast(1)
                p != null && (p.fullyCompleted || p.completedCount >= total)
            }
            if (allDone) {
                val nextIdx = levels.indexOf(level) + 1
                if (nextIdx in levels.indices) {
                    unlocked = levels[nextIdx]
                }
            }
        }
        return unlocked
    }
}

data class CourseProgressDoc(
    val courseId: String,
    val completedCount: Int,
    val lessonTotal: Int,
    val fullyCompleted: Boolean,
    val lastOpenedAtMs: Long
)

data class PublishedCourse(
    val id: String,
    val title: String,
    val skill: String,
    val cefrLevel: String,
    val topicCount: Int,
    val lessonCount: Int,
    val isPublished: Boolean,
    val metaStats: String = ""
)
