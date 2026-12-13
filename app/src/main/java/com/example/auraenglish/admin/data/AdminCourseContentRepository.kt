package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

data class CourseTopic(
    val id: String,
    val title: String,
    val lessonCount: Int = 0
)

data class CourseLesson(
    val id: String,
    val title: String,
    val questions: List<AdminListeningQuestion> = emptyList()
) {
    val questionCount: Int get() = questions.size
}

class AdminCourseContentRepository {

    private val db = FirebaseProvider.db
    private val jsonParser = AdminListeningRepository()

    fun observeListenCourses(
        onUpdate: (List<AdminCourseUiModel>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.COURSES)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val courses = snap?.documents.orEmpty().mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val skill = (data["skill"] as? String).orEmpty()
                    if (!skill.equals("LISTEN", ignoreCase = true)) return@mapNotNull null
                    val topics = (data["topicCount"] as? Number)?.toInt() ?: 0
                    val lessons = (data["lessonCount"] as? Number)?.toInt() ?: 0
                    AdminCourseUiModel(
                        id = doc.id,
                        title = (data["title"] as? String).orEmpty().ifBlank { "Khóa nghe" },
                        skill = AdminCourseSkill.LISTEN,
                        cefrLevel = (data["cefrLevel"] as? String).orEmpty().ifBlank { "A2" },
                        metaStats = (data["metaStats"] as? String)
                            ?: "$topics chủ đề • $lessons bài học",
                        isPublished = data["isPublished"] as? Boolean ?: false
                    )
                }
                onUpdate(courses)
            }
    }

    suspend fun createCourse(title: String, cefrLevel: String): Result<String> {
        val name = title.trim()
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Nhập tên khóa học."))
        return try {
            val ref = db.collection(FirestoreCollections.COURSES).document()
            ref.set(
                mapOf(
                    "title" to name,
                    "skill" to "LISTEN",
                    "cefrLevel" to cefrLevel.ifBlank { "A2" },
                    "metaStats" to "0 chủ đề • 0 bài học",
                    "topicCount" to 0,
                    "lessonCount" to 0,
                    "isPublished" to false,
                    "createdAt" to Timestamp.now(),
                    "updatedAt" to Timestamp.now()
                )
            ).await()
            Result.success(ref.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateCourse(courseId: String, title: String, cefrLevel: String): Result<Unit> {
        return try {
            db.collection(FirestoreCollections.COURSES).document(courseId)
                .update(
                    mapOf(
                        "title" to title.trim(),
                        "cefrLevel" to cefrLevel.ifBlank { "A2" },
                        "updatedAt" to Timestamp.now()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setPublished(courseId: String, published: Boolean): Result<Unit> {
        return try {
            db.collection(FirestoreCollections.COURSES).document(courseId)
                .update(
                    mapOf(
                        "isPublished" to published,
                        "updatedAt" to Timestamp.now()
                    )
                ).await()
            syncCourseVisibility(courseId, published)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteCourse(courseId: String): Result<Unit> {
        return try {
            val topics = topicsCol(courseId).get().await()
            for (topic in topics.documents) {
                val lessons = topic.reference.collection(LESSONS).get().await()
                for (lesson in lessons.documents) {
                    db.collection(FirestoreCollections.LISTENING_EXAMS).document(lesson.id).delete().await()
                    lesson.reference.delete().await()
                }
                topic.reference.delete().await()
            }
            db.collection(FirestoreCollections.COURSES).document(courseId).delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observePublished(
        courseId: String,
        onUpdate: (Boolean) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.COURSES).document(courseId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                onUpdate(snap?.getBoolean("isPublished") == true)
            }
    }

    fun observeTopics(
        courseId: String,
        onUpdate: (List<CourseTopic>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return topicsCol(courseId)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val topics = snap?.documents.orEmpty().map { doc ->
                    CourseTopic(
                        id = doc.id,
                        title = doc.getString("title").orEmpty().ifBlank { "Chủ đề" },
                        lessonCount = doc.getLong("lessonCount")?.toInt() ?: 0
                    )
                }
                onUpdate(topics)
            }
    }

    suspend fun createTopic(courseId: String, title: String): Result<String> {
        val name = title.trim()
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Nhập tên chủ đề."))
        return try {
            val ref = topicsCol(courseId).document()
            ref.set(
                mapOf(
                    "title" to name,
                    "lessonCount" to 0,
                    "createdAt" to Timestamp.now()
                )
            ).await()
            refreshCounts(courseId)
            Result.success(ref.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteTopic(courseId: String, topicId: String): Result<Unit> {
        return try {
            val lessons = lessonsCol(courseId, topicId).get().await()
            for (lesson in lessons.documents) {
                db.collection(FirestoreCollections.LISTENING_EXAMS).document(lesson.id).delete().await()
                lesson.reference.delete().await()
            }
            topicsCol(courseId).document(topicId).delete().await()
            refreshCounts(courseId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeLessons(
        courseId: String,
        topicId: String,
        onUpdate: (List<CourseLesson>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return lessonsCol(courseId, topicId)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val lessons = snap?.documents.orEmpty().map { doc ->
                    CourseLesson(
                        id = doc.id,
                        title = doc.getString("title").orEmpty().ifBlank { "Bài học" },
                        questions = mapQuestions(doc.get("questions"))
                    )
                }
                onUpdate(lessons)
            }
    }

    suspend fun createLesson(courseId: String, topicId: String, title: String): Result<String> {
        return saveLesson(courseId, topicId, null, title, emptyList())
    }

    suspend fun importLesson(
        courseId: String,
        topicId: String,
        title: String,
        rawJson: String
    ): Result<Int> {
        val parsed = jsonParser.parseQuestions(rawJson)
        if (parsed.isFailure) {
            return Result.failure(parsed.exceptionOrNull() ?: IllegalArgumentException("JSON không hợp lệ"))
        }
        val questions = parsed.getOrThrow()
        val saved = saveLesson(courseId, topicId, null, title, questions)
        return saved.map { questions.size }
    }

    suspend fun replaceLessonQuestions(
        courseId: String,
        topicId: String,
        lessonId: String,
        title: String,
        questions: List<AdminListeningQuestion>
    ): Result<Unit> {
        return saveLesson(courseId, topicId, lessonId, title, questions).map { }
    }

    suspend fun deleteLesson(courseId: String, topicId: String, lessonId: String): Result<Unit> {
        return try {
            lessonsCol(courseId, topicId).document(lessonId).delete().await()
            db.collection(FirestoreCollections.LISTENING_EXAMS).document(lessonId).delete().await()
            refreshCounts(courseId, topicId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun parseQuestions(raw: String) = jsonParser.parseQuestions(raw)

    private suspend fun saveLesson(
        courseId: String,
        topicId: String,
        lessonId: String?,
        title: String,
        questions: List<AdminListeningQuestion>
    ): Result<String> {
        val name = title.trim()
        if (name.isEmpty()) return Result.failure(IllegalArgumentException("Nhập tên bài học."))
        return try {
            val numbered = questions.mapIndexed { index, question ->
                question.copy(number = index + 1, audioUrl = question.audioUrl.trim(), answerText = question.answerText.trim())
            }.filter { it.answerText.isNotEmpty() }
            val ref = if (lessonId.isNullOrBlank()) {
                lessonsCol(courseId, topicId).document()
            } else {
                lessonsCol(courseId, topicId).document(lessonId)
            }
            val payload = mutableMapOf<String, Any>(
                "title" to name,
                "questionCount" to numbered.size,
                "questions" to numbered.map {
                    mapOf(
                        "number" to it.number,
                        "audioUrl" to it.audioUrl,
                        "answerText" to it.answerText
                    )
                },
                "updatedAt" to Timestamp.now()
            )
            if (lessonId.isNullOrBlank()) payload["createdAt"] = Timestamp.now()
            ref.set(payload, com.google.firebase.firestore.SetOptions.merge()).await()
            refreshCounts(courseId, topicId)
            mirrorLesson(courseId, topicId, ref.id, name, numbered)
            Result.success(ref.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun mirrorLesson(
        courseId: String,
        topicId: String,
        lessonId: String,
        title: String,
        questions: List<AdminListeningQuestion>
    ) {
        val course = db.collection(FirestoreCollections.COURSES).document(courseId).get().await()
        val published = course.getBoolean("isPublished") == true
        val examRef = db.collection(FirestoreCollections.LISTENING_EXAMS).document(lessonId)
        if (!published || questions.isEmpty()) {
            examRef.delete().await()
            return
        }
        val topicTitle = topicsCol(courseId).document(topicId).get().await().getString("title").orEmpty()
        examRef.set(
            mapOf(
                "title" to listOf(topicTitle, title).filter { it.isNotBlank() }.joinToString(" • "),
                "courseId" to courseId,
                "topicId" to topicId,
                "meta" to "${questions.size} câu • Chép chính tả",
                "questions" to questions.map {
                    mapOf("number" to it.number, "audioUrl" to it.audioUrl, "answerText" to it.answerText)
                },
                "createdAt" to Timestamp.now(),
                "updatedAt" to Timestamp.now()
            ),
            com.google.firebase.firestore.SetOptions.merge()
        ).await()
    }

    private suspend fun syncCourseVisibility(courseId: String, published: Boolean) {
        val topics = topicsCol(courseId).get().await()
        for (topic in topics.documents) {
            val lessons = topic.reference.collection(LESSONS).get().await()
            for (lesson in lessons.documents) {
                val questions = mapQuestions(lesson.get("questions"))
                val title = lesson.getString("title").orEmpty()
                if (published) {
                    mirrorLesson(courseId, topic.id, lesson.id, title, questions)
                } else {
                    db.collection(FirestoreCollections.LISTENING_EXAMS).document(lesson.id).delete().await()
                }
            }
        }
    }

    private suspend fun refreshCounts(courseId: String, topicId: String? = null) {
        if (topicId != null) {
            val lessonCount = lessonsCol(courseId, topicId).get().await().size()
            topicsCol(courseId).document(topicId)
                .update("lessonCount", lessonCount)
                .await()
        }
        val topics = topicsCol(courseId).get().await()
        var lessons = 0
        for (topic in topics.documents) {
            lessons += topic.reference.collection(LESSONS).get().await().size()
        }
        db.collection(FirestoreCollections.COURSES).document(courseId)
            .update(
                mapOf(
                    "topicCount" to topics.size(),
                    "lessonCount" to lessons,
                    "metaStats" to "${topics.size()} chủ đề • $lessons bài học",
                    "updatedAt" to Timestamp.now()
                )
            ).await()
    }

    private fun mapQuestions(raw: Any?): List<AdminListeningQuestion> {
        val list = raw as? List<*> ?: return emptyList()
        return list.mapIndexedNotNull { index, item ->
            val map = item as? Map<*, *> ?: return@mapIndexedNotNull null
            val text = (map["answerText"] as? String ?: map["answer"] as? String ?: "").trim()
            if (text.isEmpty()) return@mapIndexedNotNull null
            AdminListeningQuestion(
                number = (map["number"] as? Number)?.toInt() ?: (index + 1),
                audioUrl = (map["audioUrl"] as? String).orEmpty(),
                answerText = text
            )
        }
    }

    private fun topicsCol(courseId: String) =
        db.collection(FirestoreCollections.COURSES).document(courseId).collection(TOPICS)

    private fun lessonsCol(courseId: String, topicId: String) =
        topicsCol(courseId).document(topicId).collection(LESSONS)

    private companion object {
        const val TOPICS = "topics"
        const val LESSONS = "lessons"
    }
}
