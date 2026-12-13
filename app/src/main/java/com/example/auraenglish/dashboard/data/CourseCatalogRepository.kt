package com.example.auraenglish.dashboard.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

/** Danh mục khóa học học viên — chỉ đọc `courses` đã xuất bản trên Firestore. */
class CourseCatalogRepository {

    private val db = FirebaseProvider.db
    private val progressRepo = StudyProgressRepository()

    fun observePublishedCourses(
        onUpdate: (List<PublishedCourse>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.COURSES)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    if (data["isPublished"] != true) return@mapNotNull null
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
                onUpdate(list)
            }
    }

    suspend fun buildDashCourses(
        uid: String?,
        published: List<PublishedCourse>,
        userCefr: String,
        filter: CourseFilter?,
        query: String
    ): List<DashCourse> {
        val progress = progressRepo.loadCourseProgressMap(uid)
        val unlockedThrough = progressRepo.resolveUnlockedThrough(userCefr, published, progress)
        return published.mapNotNull { course ->
            val skillFilter = parseCourseFilter(course.skill) ?: return@mapNotNull null
            if (filter != null && skillFilter != filter) return@mapNotNull null
            if (query.isNotBlank()) {
                val q = query.lowercase()
                val hay = "${course.title} ${course.cefrLevel} ${course.metaStats}".lowercase()
                if (!hay.contains(q)) return@mapNotNull null
            }
            val p = progress[course.id]
            val total = course.lessonCount.coerceAtLeast(0)
            val done = (p?.completedCount ?: 0).coerceAtMost(total.coerceAtLeast(p?.completedCount ?: 0))
            val unlocked = CefrLevels.isUnlocked(course.cefrLevel, userCefr, unlockedThrough)
            DashCourse(
                id = course.id,
                title = course.title,
                topics = course.topicCount,
                lessons = course.lessonCount,
                done = done,
                total = total.coerceAtLeast(1),
                filter = skillFilter,
                accentRes = skillFilter.toAccentRes(),
                iconRes = skillFilter.toIconRes(),
                doneLabel = total > 0 && done >= total,
                cefrLevel = CefrLevels.normalize(course.cefrLevel),
                locked = !unlocked,
                lockReason = if (unlocked) "" else "Hoàn thành cấp trước để mở ${CefrLevels.normalize(course.cefrLevel)}"
            )
        }.sortedWith(
            compareBy<DashCourse> { CefrLevels.rank(it.cefrLevel) }
                .thenBy { it.title.lowercase() }
        )
    }

    suspend fun loadUserCefr(uid: String?): String {
        if (uid.isNullOrBlank()) return "A2"
        return try {
            val doc = db.collection(FirestoreCollections.USERS).document(uid).get().await()
            CefrLevels.normalize(doc.getString("cefrLevel").orEmpty().ifBlank { "A2" })
        } catch (_: Exception) {
            "A2"
        }
    }
}
