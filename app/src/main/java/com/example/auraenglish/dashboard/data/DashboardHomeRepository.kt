package com.example.auraenglish.dashboard.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await

/** Tổng hợp dữ liệu Trang chủ từ Firestore (profile + tiến độ + khóa đang học). */
class DashboardHomeRepository {

    private val db = FirebaseProvider.db
    private val progressRepo = StudyProgressRepository()
    private val courseRepo = CourseCatalogRepository()

    suspend fun loadHome(uid: String?): HomeDashboardSnapshot = coroutineScope {
        if (uid.isNullOrBlank()) return@coroutineScope HomeDashboardSnapshot()

        val userDeferred = async {
            runCatching { db.collection(FirestoreCollections.USERS).document(uid).get().await() }
                .getOrNull()
        }
        val dailyDeferred = async { progressRepo.loadDailyProgress(uid) }
        val weekDeferred = async { progressRepo.loadWeekStudiedDays(uid) }
        val coursesDeferred = async {
            runCatching {
                db.collection(FirestoreCollections.COURSES)
                    .whereEqualTo("isPublished", true)
                    .get()
                    .await()
                    .documents
                    .mapNotNull { doc ->
                        val data = doc.data ?: return@mapNotNull null
                        PublishedCourse(
                            id = doc.id,
                            title = (data["title"] as? String).orEmpty().ifBlank { "Khóa học" },
                            skill = (data["skill"] as? String).orEmpty(),
                            cefrLevel = (data["cefrLevel"] as? String).orEmpty().ifBlank { "A2" },
                            topicCount = (data["topicCount"] as? Number)?.toInt() ?: 0,
                            lessonCount = (data["lessonCount"] as? Number)?.toInt() ?: 0,
                            isPublished = true,
                            metaStats = (data["metaStats"] as? String).orEmpty()
                        )
                    }
            }.getOrDefault(emptyList())
        }
        val progressMapDeferred = async { progressRepo.loadCourseProgressMap(uid) }

        val user = userDeferred.await()
        val (dailyDone, dailyGoal) = dailyDeferred.await()
        val week = weekDeferred.await()
        val published = coursesDeferred.await()
        val progressMap = progressMapDeferred.await()

        val fullName = user?.getString("fullName")?.takeIf { it.isNotBlank() } ?: "Học viên"
        val streak = (user?.getLong("streakDays") ?: 0L).toInt()
        val cefr = CefrLevels.normalize(user?.getString("cefrLevel").orEmpty().ifBlank { "A2" })

        val dashCourses = courseRepo.buildDashCourses(
            uid = uid,
            published = published,
            userCefr = cefr,
            filter = null,
            query = ""
        )

        val continueCourse = progressMap.values
            .asSequence()
            .filter { !it.fullyCompleted && it.lastOpenedAtMs > 0L }
            .sortedByDescending { it.lastOpenedAtMs }
            .mapNotNull { p -> dashCourses.firstOrNull { it.id == p.courseId && !it.doneLabel && !it.locked } }
            .firstOrNull()

        val skillProgress = CourseFilter.entries.associateWith { filter ->
            val subset = dashCourses.filter { it.filter == filter && !it.locked }
            if (subset.isEmpty()) 0f
            else {
                val done = subset.sumOf { it.done }
                val total = subset.sumOf { it.total.coerceAtLeast(1) }
                (done.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            }
        }

        val hero = when {
            continueCourse != null ->
                "Gợi ý: tiếp tục ${continueCourse.title} · ${continueCourse.cefrLevel}"
            dashCourses.any { !it.locked && !it.doneLabel } ->
                "Gợi ý: mở khóa ${dashCourses.first { !it.locked && !it.doneLabel }.title}"
            else -> "Gợi ý: luyện đề TOEIC hoặc luyện nghe trong danh mục"
        }

        HomeDashboardSnapshot(
            displayName = fullName,
            initials = buildInitials(fullName),
            streakDays = streak,
            dailyCompleted = dailyDone,
            dailyGoal = dailyGoal,
            weekStudied = week,
            continueCourse = continueCourse,
            skillProgress = skillProgress,
            heroSuggest = hero
        )
    }

    private fun buildInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "HV"
        }
    }
}
