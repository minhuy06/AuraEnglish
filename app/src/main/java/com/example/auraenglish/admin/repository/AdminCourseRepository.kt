package com.example.auraenglish.admin.repository

import android.content.Context
import com.example.auraenglish.admin.data.AdminCourseContentRepository
import com.example.auraenglish.admin.data.AdminCourseSkill
import com.example.auraenglish.admin.data.AdminCourseUiModel
import com.example.auraenglish.admin.data.AdminCourseWordItem
import com.example.auraenglish.admin.data.AdminGrammarQuestionItem
import com.example.auraenglish.admin.data.AdminPermissionGuard
import com.example.auraenglish.admin.data.PublishedVocabCourseSummary
import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.grammar.data.GrammarSessionStore
import com.example.auraenglish.vocab.data.VocabSessionStore
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Repository quản lý toàn bộ Khóa học trên Cloud Firestore (`courses/{courseId}`):
 * - `LISTEN`: ủy quyền sang [AdminCourseContentRepository] để giữ nguyên luồng Luyện nghe.
 * - `VOCAB`: lưu từ vựng ở sub-collection `courses/{courseId}/words/{wordId}`.
 * - `GRAMMAR`: đồng bộ 1-1 với `grammar_exams/{courseId}` + sub-collection `questions/{questionId}`.
 */
class AdminCourseRepository(context: Context) {

    private val db get() = FirebaseProvider.db
    private val coursesCol get() = db.collection(FirestoreCollections.COURSES)
    private val grammarExamsCol get() = db.collection(FirestoreCollections.GRAMMAR_EXAMS)
    private val usersCol get() = db.collection(FirestoreCollections.USERS)

    private val permissionGuard = AdminPermissionGuard(context.applicationContext)
    private val listenRepository = AdminCourseContentRepository()

    private suspend fun ensureAdmin(): Result<Unit> = permissionGuard.verifyAdminAccess()

    /**
     * Lắng nghe Realtime toàn bộ khóa học (`VOCAB`, `GRAMMAR`, `LISTEN`) trên collection `courses`.
     */
    fun observeAllCourses(
        onUpdate: (List<AdminCourseUiModel>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {
        return coursesCol.addSnapshotListener { snap, error ->
            if (error != null) {
                onError(FirebaseErrorMapper.toUserMessage(error, "Không thể tải danh sách khóa học."))
                return@addSnapshotListener
            }

            val list = snap?.documents.orEmpty()
                .sortedByDescending { doc ->
                    (doc.getTimestamp("createdAt") ?: doc.getTimestamp("updatedAt"))?.seconds ?: 0L
                }
                .mapNotNull { doc -> mapCourseDoc(doc) }

            onUpdate(list)
        }
    }

    /**
     * Đảm bảo:
     * 1) Các đề trong `grammar_exams` (như `grammar_exam_01`) đều xuất hiện trong `courses` để Admin quản lý.
     * 2) Nếu chưa có khóa `VOCAB` nào trên `courses`, seed 1 khóa mẫu thật (`vocab_course_office`) để học viên học được ngay.
     */
    suspend fun ensureStarterCoursesSynced() {
        runCatching {
            val existingCourses = coursesCol.get().await().documents
            val existingIds = existingCourses.map { it.id }.toSet()
            val hasVocabCourse = existingCourses.any {
                it.getString("skill").equals(AdminCourseSkill.VOCAB.name, ignoreCase = true)
            }
            val now = Timestamp.now()

            // Đồng bộ các đề grammar_exams hiện có sang `courses/{examId}` nếu chưa có
            val grammarDocs = grammarExamsCol.get().await().documents
            if (grammarDocs.isEmpty() && existingCourses.none {
                    it.getString("skill").equals(AdminCourseSkill.GRAMMAR.name, ignoreCase = true)
                }
            ) {
                seedDefaultGrammarCourse(now)
            } else {
                for (examDoc in grammarDocs) {
                    if (examDoc.id in existingIds) continue
                    val title = examDoc.getString("title")?.takeIf { it.isNotBlank() }
                        ?: GrammarSessionStore.EXAM_TITLE
                    val level = examDoc.getString("level")?.takeIf { it.isNotBlank() } ?: "B1"
                    val qCount = (examDoc.getLong("questionCount") ?: 0L).toInt().coerceAtLeast(0)
                    val isPublished = examDoc.getBoolean("isPublished") != false
                    val createdAt = examDoc.getTimestamp("createdAt") ?: now

                    coursesCol.document(examDoc.id).set(
                        mapOf(
                            "title" to title,
                            "skill" to AdminCourseSkill.GRAMMAR.name,
                            "cefrLevel" to level,
                            "questionCount" to qCount,
                            "lessonCount" to qCount,
                            "metaStats" to formatGrammarMeta(qCount),
                            "isPublished" to isPublished,
                            "createdAt" to createdAt,
                            "updatedAt" to now
                        ),
                        SetOptions.merge()
                    ).await()
                }
            }

            // Nếu chưa có khóa Từ vựng nào trên Firestore -> seed 1 khóa Từ vựng công sở thật
            if (!hasVocabCourse) {
                seedDefaultVocabCourse(now)
            }
        }
    }

    suspend fun createCourse(
        title: String,
        skill: AdminCourseSkill,
        cefrLevel: String,
        metaStats: String
    ): Result<String> {
        ensureAdmin().onFailure { return Result.failure(it) }

        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập tên khóa học."))
        }
        val cleanLevel = cefrLevel.trim().ifBlank { "B1" }

        if (skill == AdminCourseSkill.LISTEN) {
            return listenRepository.createCourse(cleanTitle, cleanLevel)
        }

        return try {
            val now = Timestamp.now()
            val courseRef = coursesCol.document()
            val cleanMeta = metaStats.trim().ifBlank {
                when (skill) {
                    AdminCourseSkill.VOCAB -> formatVocabMeta(0)
                    AdminCourseSkill.GRAMMAR -> formatGrammarMeta(0)
                    else -> "Chưa xuất bản"
                }
            }

            val batch = db.batch()
            batch.set(
                courseRef,
                mapOf(
                    "title" to cleanTitle,
                    "skill" to skill.name,
                    "cefrLevel" to cleanLevel,
                    "metaStats" to cleanMeta,
                    "wordCount" to 0,
                    "questionCount" to 0,
                    "lessonCount" to 0,
                    "isPublished" to false,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            )

            if (skill == AdminCourseSkill.GRAMMAR) {
                batch.set(
                    grammarExamsCol.document(courseRef.id),
                    mapOf(
                        "title" to cleanTitle,
                        "level" to cleanLevel,
                        "durationMinutes" to DEFAULT_GRAMMAR_DURATION_MINUTES,
                        "questionCount" to 0,
                        "isPublished" to false,
                        "createdAt" to now,
                        "updatedAt" to now
                    )
                )
            }

            batch.commit().await()
            Result.success(courseRef.id)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tạo khóa học mới."))
            )
        }
    }

    suspend fun updateCourse(
        courseId: String,
        oldSkill: AdminCourseSkill,
        title: String,
        newSkill: AdminCourseSkill,
        cefrLevel: String,
        metaStats: String
    ): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }

        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập tên khóa học."))
        }
        val cleanLevel = cefrLevel.trim().ifBlank { "B1" }

        if (oldSkill == AdminCourseSkill.LISTEN && newSkill == AdminCourseSkill.LISTEN) {
            return listenRepository.updateCourse(courseId, cleanTitle, cleanLevel)
        }

        return try {
            val now = Timestamp.now()
            val courseRef = coursesCol.document(courseId)
            val existingDoc = courseRef.get().await()
            val isPublished = existingDoc.getBoolean("isPublished") == true
            val existingCount = when (newSkill) {
                AdminCourseSkill.VOCAB -> (existingDoc.getLong("wordCount") ?: 0L).toInt()
                AdminCourseSkill.GRAMMAR -> (existingDoc.getLong("questionCount") ?: 0L).toInt()
                else -> (existingDoc.getLong("lessonCount") ?: 0L).toInt()
            }
            val resolvedMeta = metaStats.trim().ifBlank {
                existingDoc.getString("metaStats")?.takeIf { it.isNotBlank() }
                    ?: when (newSkill) {
                        AdminCourseSkill.VOCAB -> formatVocabMeta(existingCount)
                        AdminCourseSkill.GRAMMAR -> formatGrammarMeta(existingCount)
                        else -> "0 chủ đề • 0 bài học"
                    }
            }

            val batch = db.batch()
            batch.set(
                courseRef,
                mapOf(
                    "title" to cleanTitle,
                    "skill" to newSkill.name,
                    "cefrLevel" to cleanLevel,
                    "metaStats" to resolvedMeta,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )

            if (newSkill == AdminCourseSkill.GRAMMAR) {
                batch.set(
                    grammarExamsCol.document(courseId),
                    mapOf(
                        "title" to cleanTitle,
                        "level" to cleanLevel,
                        "durationMinutes" to DEFAULT_GRAMMAR_DURATION_MINUTES,
                        "questionCount" to existingCount,
                        "isPublished" to isPublished,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                )
            } else if (oldSkill == AdminCourseSkill.GRAMMAR && newSkill != AdminCourseSkill.GRAMMAR) {
                batch.set(
                    grammarExamsCol.document(courseId),
                    mapOf("isPublished" to false, "updatedAt" to now),
                    SetOptions.merge()
                )
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể cập nhật khóa học."))
            )
        }
    }

    suspend fun setPublished(
        courseId: String,
        skill: AdminCourseSkill,
        published: Boolean
    ): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }

        if (skill == AdminCourseSkill.LISTEN) {
            return listenRepository.setPublished(courseId, published)
        }

        return try {
            val now = Timestamp.now()
            val batch = db.batch()
            batch.set(
                coursesCol.document(courseId),
                mapOf(
                    "isPublished" to published,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )

            if (skill == AdminCourseSkill.GRAMMAR) {
                batch.set(
                    grammarExamsCol.document(courseId),
                    mapOf(
                        "isPublished" to published,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                )
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể cập nhật trạng thái hiển thị."))
            )
        }
    }

    suspend fun deleteCourse(courseId: String, skill: AdminCourseSkill): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }

        if (skill == AdminCourseSkill.LISTEN) {
            return listenRepository.deleteCourse(courseId)
        }

        return try {
            val courseRef = coursesCol.document(courseId)

            if (skill == AdminCourseSkill.VOCAB) {
                val wordDocs = courseRef.collection(FirestoreCollections.WORDS).get().await().documents
                deleteDocumentsInChunks(wordDocs.map { it.reference })
            } else if (skill == AdminCourseSkill.GRAMMAR) {
                val examRef = grammarExamsCol.document(courseId)
                val qDocs = examRef.collection(FirestoreCollections.QUESTIONS).get().await().documents
                deleteDocumentsInChunks(qDocs.map { it.reference })
                runCatching { examRef.delete().await() }
            }

            courseRef.delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể xóa khóa học."))
            )
        }
    }

    // ==================== QUẢN LÝ NỘI DUNG KHÓA TỪ VỰNG (VOCAB) ====================

    fun observeCourseWords(
        courseId: String,
        onUpdate: (List<AdminCourseWordItem>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {
        return coursesCol.document(courseId)
            .collection(FirestoreCollections.WORDS)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(FirebaseErrorMapper.toUserMessage(error, "Không thể tải danh sách từ vựng."))
                    return@addSnapshotListener
                }
                val words = snap?.documents.orEmpty()
                    .sortedByDescending { doc ->
                        (doc.getTimestamp("addedAt") ?: doc.getTimestamp("createdAt"))?.seconds ?: 0L
                    }
                    .map { doc -> mapWordDoc(doc) }
                onUpdate(words)
            }
    }

    suspend fun saveCourseWord(
        courseId: String,
        wordId: String? = null,
        word: String,
        meaning: String,
        phonetic: String,
        posTag: String,
        example: String
    ): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }
        val cleanWord = word.trim()
        val cleanMeaning = meaning.trim()
        if (cleanWord.isBlank() || cleanMeaning.isBlank()) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập đầy đủ từ tiếng Anh và nghĩa."))
        }

        return try {
            val now = Timestamp.now()
            val wordsCol = coursesCol.document(courseId).collection(FirestoreCollections.WORDS)
            val targetRef = if (wordId.isNullOrBlank()) wordsCol.document() else wordsCol.document(wordId)

            val payload = mutableMapOf<String, Any>(
                "word" to cleanWord,
                "phonetic" to phonetic.trim().ifBlank { "/.../" },
                "posTag" to posTag.trim().ifBlank { "(n) Danh từ" },
                "meaning" to cleanMeaning,
                "example" to example.trim().ifBlank { "Example sentence with \"$cleanWord\"." },
                "emoji" to "📘",
                "updatedAt" to now
            )
            if (wordId.isNullOrBlank()) {
                payload["addedAt"] = now
            }

            targetRef.set(payload, SetOptions.merge()).await()
            syncVocabCourseCount(courseId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể lưu từ vựng."))
            )
        }
    }

    suspend fun deleteCourseWord(courseId: String, wordId: String): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }
        return try {
            coursesCol.document(courseId)
                .collection(FirestoreCollections.WORDS)
                .document(wordId)
                .delete()
                .await()
            syncVocabCourseCount(courseId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể xóa từ vựng."))
            )
        }
    }

    suspend fun importCourseWords(
        courseId: String,
        words: List<AdminCourseWordItem>
    ): Result<Int> {
        ensureAdmin().onFailure { return Result.failure(it) }
        if (words.isEmpty()) {
            return Result.failure(IllegalArgumentException("Danh sách từ vựng cần import đang rỗng."))
        }

        return try {
            val wordsCol = coursesCol.document(courseId).collection(FirestoreCollections.WORDS)
            val baseSeconds = Timestamp.now().seconds
            words.chunked(BATCH_DELETE_CHUNK_SIZE).forEachIndexed { chunkIdx, chunk ->
                val batch = db.batch()
                chunk.forEachIndexed { idx, item ->
                    val ts = Timestamp(baseSeconds + (chunkIdx * BATCH_DELETE_CHUNK_SIZE) + idx, 0)
                    val cleanWord = item.word.trim()
                    batch.set(
                        wordsCol.document(),
                        mapOf(
                            "word" to cleanWord,
                            "phonetic" to item.phonetic.trim().ifBlank { "/.../" },
                            "posTag" to item.posTag.trim().ifBlank { "(n) Danh từ" },
                            "meaning" to item.meaning.trim(),
                            "example" to item.example.trim().ifBlank { "Example sentence with \"$cleanWord\"." },
                            "emoji" to item.emoji.trim().ifBlank { "📘" },
                            "addedAt" to ts,
                            "updatedAt" to ts
                        )
                    )
                }
                batch.commit().await()
            }
            syncVocabCourseCount(courseId)
            Result.success(words.size)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể import danh sách từ vựng."))
            )
        }
    }

    // ==================== QUẢN LÝ NỘI DUNG KHÓA NGỮ PHÁP (GRAMMAR) ====================

    fun observeGrammarQuestions(
        courseId: String,
        onUpdate: (List<AdminGrammarQuestionItem>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {
        return grammarExamsCol.document(courseId)
            .collection(FirestoreCollections.QUESTIONS)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(FirebaseErrorMapper.toUserMessage(error, "Không thể tải danh sách câu hỏi ngữ pháp."))
                    return@addSnapshotListener
                }
                val questions = snap?.documents.orEmpty()
                    .sortedBy { doc -> doc.getLong("order") ?: Long.MAX_VALUE }
                    .mapIndexed { idx, doc -> mapGrammarQuestionDoc(doc, idx) }
                onUpdate(questions)
            }
    }

    suspend fun saveGrammarQuestion(
        courseId: String,
        questionId: String? = null,
        content: String,
        options: List<String>,
        correctIndex: Int,
        explanationRule: String,
        explanationExample: String
    ): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }
        val cleanContent = content.trim()
        val cleanOptions = options.map { it.trim() }
        if (cleanContent.isBlank() || cleanOptions.size < 4 || cleanOptions.any { it.isBlank() }) {
            return Result.failure(IllegalArgumentException("Vui lòng nhập đầy đủ câu hỏi và 4 đáp án A, B, C, D."))
        }

        return try {
            val now = Timestamp.now()
            val examRef = grammarExamsCol.document(courseId)
            val questionsCol = examRef.collection(FirestoreCollections.QUESTIONS)

            // Đảm bảo document cha trên `grammar_exams` tồn tại
            if (!examRef.get().await().exists()) {
                val courseDoc = coursesCol.document(courseId).get().await()
                examRef.set(
                    mapOf(
                        "title" to (courseDoc.getString("title") ?: "Đề ngữ pháp"),
                        "level" to (courseDoc.getString("cefrLevel") ?: "B1"),
                        "durationMinutes" to DEFAULT_GRAMMAR_DURATION_MINUTES,
                        "questionCount" to 0,
                        "isPublished" to (courseDoc.getBoolean("isPublished") == true),
                        "createdAt" to now,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                ).await()
            }

            val nextOrder = if (questionId.isNullOrBlank()) {
                questionsCol.get().await().size() + 1
            } else {
                (questionsCol.document(questionId).get().await().getLong("order") ?: 1L).toInt()
            }

            val cleanRule = explanationRule.trim()
                .ifBlank { "Đáp án đúng là phương án ${'A' + correctIndex.coerceIn(0, 3)}." }
            val cleanExample = explanationExample.trim()
            val combinedExplanation = if (cleanExample.isNotBlank()) {
                "$cleanRule\n$cleanExample"
            } else {
                cleanRule
            }

            val targetRef = if (questionId.isNullOrBlank()) {
                questionsCol.document()
            } else {
                questionsCol.document(questionId)
            }

            targetRef.set(
                mapOf(
                    "order" to nextOrder,
                    "content" to cleanContent,
                    "options" to cleanOptions.take(4),
                    "correctIndex" to correctIndex.coerceIn(0, 3),
                    "explanation" to combinedExplanation,
                    "explanationRule" to cleanRule,
                    "explanationExample" to cleanExample,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            ).await()

            syncGrammarCourseCount(courseId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể lưu câu hỏi ngữ pháp."))
            )
        }
    }

    suspend fun deleteGrammarQuestion(courseId: String, questionId: String): Result<Unit> {
        ensureAdmin().onFailure { return Result.failure(it) }
        return try {
            grammarExamsCol.document(courseId)
                .collection(FirestoreCollections.QUESTIONS)
                .document(questionId)
                .delete()
                .await()
            syncGrammarCourseCount(courseId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể xóa câu hỏi ngữ pháp."))
            )
        }
    }

    suspend fun importGrammarQuestions(
        courseId: String,
        questions: List<AdminGrammarQuestionItem>
    ): Result<Int> {
        ensureAdmin().onFailure { return Result.failure(it) }
        if (questions.isEmpty()) {
            return Result.failure(IllegalArgumentException("Danh sách câu hỏi cần import đang rỗng."))
        }

        return try {
            val now = Timestamp.now()
            val examRef = grammarExamsCol.document(courseId)
            val questionsCol = examRef.collection(FirestoreCollections.QUESTIONS)

            if (!examRef.get().await().exists()) {
                val courseDoc = coursesCol.document(courseId).get().await()
                examRef.set(
                    mapOf(
                        "title" to (courseDoc.getString("title") ?: "Đề ngữ pháp"),
                        "level" to (courseDoc.getString("cefrLevel") ?: "B1"),
                        "durationMinutes" to DEFAULT_GRAMMAR_DURATION_MINUTES,
                        "questionCount" to 0,
                        "isPublished" to (courseDoc.getBoolean("isPublished") == true),
                        "createdAt" to now,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                ).await()
            }

            val existingMaxOrder = questionsCol.get().await().documents
                .mapNotNull { it.getLong("order")?.toInt() }
                .maxOrNull() ?: 0

            questions.chunked(BATCH_DELETE_CHUNK_SIZE).forEachIndexed { chunkIdx, chunk ->
                val batch = db.batch()
                chunk.forEachIndexed { idx, q ->
                    val globalOffset = (chunkIdx * BATCH_DELETE_CHUNK_SIZE) + idx + 1
                    val order = existingMaxOrder + globalOffset
                    val safeCorrect = q.correctIndex.coerceIn(0, 3)
                    val cleanRule = q.explanationRule.trim()
                        .ifBlank { "Đáp án đúng là phương án ${'A' + safeCorrect}." }
                    val cleanExample = q.explanationExample.trim()
                    val combinedExplanation = if (cleanExample.isNotBlank()) {
                        "$cleanRule\n$cleanExample"
                    } else {
                        cleanRule
                    }
                    batch.set(
                        questionsCol.document(),
                        mapOf(
                            "order" to order,
                            "content" to q.content.trim(),
                            "options" to q.options.map { it.trim() }.take(4),
                            "correctIndex" to safeCorrect,
                            "explanation" to combinedExplanation,
                            "explanationRule" to cleanRule,
                            "explanationExample" to cleanExample,
                            "updatedAt" to now
                        )
                    )
                }
                batch.commit().await()
            }

            syncGrammarCourseCount(courseId)
            Result.success(questions.size)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể import câu hỏi ngữ pháp."))
            )
        }
    }

    // ==================== PHÍA HỌC VIÊN: KHÓA TỪ VỰNG ĐÃ XUẤT BẢN ====================

    /**
     * Tải các khóa `VOCAB` đã xuất bản (`isPublished == true`) kèm số từ học viên đã thuộc
     * từ `users/{uid}/course_progress/{courseId}` cho `DashboardCategoryActivity`.
     */
    suspend fun loadPublishedVocabCourses(uid: String?): Result<List<PublishedVocabCourseSummary>> {
        return try {
            var courseDocs = coursesCol.get().await().documents
            val hasAnyVocab = courseDocs.any {
                it.getString("skill").equals(AdminCourseSkill.VOCAB.name, ignoreCase = true)
            }
            if (!hasAnyVocab) {
                runCatching { seedDefaultVocabCourse(Timestamp.now()) }
                courseDocs = coursesCol.get().await().documents
            }

            val progressByCourse = mutableMapOf<String, Int>()
            if (!uid.isNullOrBlank()) {
                runCatching {
                    val progressDocs = usersCol.document(uid)
                        .collection(SUBCOL_COURSE_PROGRESS)
                        .get()
                        .await()
                        .documents
                    for (pDoc in progressDocs) {
                        val ids = pDoc.get("learnedWordIds") as? List<*>
                        val count = ids?.size ?: (pDoc.getLong("learnedCount") ?: 0L).toInt()
                        progressByCourse[pDoc.id] = count.coerceAtLeast(0)
                    }
                }
            }

            val publishedVocab = courseDocs
                .filter { doc ->
                    doc.getString("skill").equals(AdminCourseSkill.VOCAB.name, ignoreCase = true) &&
                        doc.getBoolean("isPublished") == true
                }
                .sortedByDescending { doc ->
                    (doc.getTimestamp("createdAt") ?: doc.getTimestamp("updatedAt"))?.seconds ?: 0L
                }
                .mapNotNull { doc ->
                    val storedCount = (doc.getLong("wordCount") ?: 0L).toInt()
                    val actualCount = if (storedCount > 0) {
                        storedCount
                    } else {
                        doc.reference.collection(FirestoreCollections.WORDS).get().await().size()
                    }
                    if (actualCount <= 0) return@mapNotNull null

                    val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: "Khóa từ vựng"
                    val level = doc.getString("cefrLevel")?.takeIf { it.isNotBlank() } ?: "B1"
                    val learned = (progressByCourse[doc.id] ?: 0).coerceIn(0, actualCount)

                    PublishedVocabCourseSummary(
                        id = doc.id,
                        title = title,
                        cefrLevel = level,
                        wordCount = actualCount,
                        learnedCount = learned
                    )
                }

            Result.success(publishedVocab)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải danh sách khóa từ vựng."))
            )
        }
    }

    // ==================== HELPER NỘI BỘ ====================

    private suspend fun syncVocabCourseCount(courseId: String) {
        val count = coursesCol.document(courseId)
            .collection(FirestoreCollections.WORDS)
            .get()
            .await()
            .size()
        coursesCol.document(courseId).set(
            mapOf(
                "wordCount" to count,
                "lessonCount" to count,
                "metaStats" to formatVocabMeta(count),
                "updatedAt" to Timestamp.now()
            ),
            SetOptions.merge()
        ).await()
    }

    private suspend fun syncGrammarCourseCount(courseId: String) {
        val count = grammarExamsCol.document(courseId)
            .collection(FirestoreCollections.QUESTIONS)
            .get()
            .await()
            .size()
        val now = Timestamp.now()
        val batch = db.batch()
        batch.set(
            grammarExamsCol.document(courseId),
            mapOf("questionCount" to count, "updatedAt" to now),
            SetOptions.merge()
        )
        batch.set(
            coursesCol.document(courseId),
            mapOf(
                "questionCount" to count,
                "lessonCount" to count,
                "metaStats" to formatGrammarMeta(count),
                "updatedAt" to now
            ),
            SetOptions.merge()
        )
        batch.commit().await()
    }

    private suspend fun seedDefaultVocabCourse(now: Timestamp) {
        val sampleWords = VocabSessionStore.getWordsByTopic("t_office")
        if (sampleWords.isEmpty()) return

        val courseRef = coursesCol.document(DEFAULT_VOCAB_COURSE_ID)
        val batch = db.batch()
        batch.set(
            courseRef,
            mapOf(
                "title" to "Tiếng Anh công sở",
                "skill" to AdminCourseSkill.VOCAB.name,
                "cefrLevel" to "B1",
                "wordCount" to sampleWords.size,
                "lessonCount" to sampleWords.size,
                "metaStats" to formatVocabMeta(sampleWords.size),
                "isPublished" to true,
                "createdAt" to now,
                "updatedAt" to now
            ),
            SetOptions.merge()
        )
        sampleWords.forEach { item ->
            val wordRef = courseRef.collection(FirestoreCollections.WORDS).document(item.id)
            batch.set(
                wordRef,
                mapOf(
                    "word" to item.word,
                    "phonetic" to item.phonetic,
                    "posTag" to item.posTag,
                    "meaning" to item.meaning,
                    "example" to item.example,
                    "emoji" to item.emoji,
                    "addedAt" to now,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
        }
        batch.commit().await()
    }

    private suspend fun seedDefaultGrammarCourse(now: Timestamp) {
        val defaultExam = GrammarSessionStore.createDefaultExam()
        val courseRef = coursesCol.document(defaultExam.id)
        val examRef = grammarExamsCol.document(defaultExam.id)

        val batch = db.batch()
        batch.set(
            courseRef,
            mapOf(
                "title" to defaultExam.title,
                "skill" to AdminCourseSkill.GRAMMAR.name,
                "cefrLevel" to defaultExam.level,
                "questionCount" to defaultExam.questions.size,
                "lessonCount" to defaultExam.questions.size,
                "metaStats" to formatGrammarMeta(defaultExam.questions.size),
                "isPublished" to true,
                "createdAt" to now,
                "updatedAt" to now
            ),
            SetOptions.merge()
        )
        batch.set(
            examRef,
            mapOf(
                "title" to defaultExam.title,
                "level" to defaultExam.level,
                "durationMinutes" to defaultExam.durationMinutes,
                "questionCount" to defaultExam.questions.size,
                "isPublished" to true,
                "createdAt" to now,
                "updatedAt" to now
            ),
            SetOptions.merge()
        )
        defaultExam.questions.forEachIndexed { idx, q ->
            batch.set(
                examRef.collection(FirestoreCollections.QUESTIONS).document(q.docId),
                mapOf(
                    "order" to (idx + 1),
                    "content" to q.question,
                    "options" to q.options,
                    "correctIndex" to q.correctIndex,
                    "explanation" to "${q.explanationRule}\n${q.explanationExample}",
                    "explanationRule" to q.explanationRule,
                    "explanationExample" to q.explanationExample,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
        }
        batch.commit().await()
    }

    private suspend fun deleteDocumentsInChunks(refs: List<com.google.firebase.firestore.DocumentReference>) {
        refs.chunked(BATCH_DELETE_CHUNK_SIZE).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { batch.delete(it) }
            batch.commit().await()
        }
    }

    private fun mapCourseDoc(doc: DocumentSnapshot): AdminCourseUiModel? {
        val rawSkill = doc.getString("skill").orEmpty()
        val skill = when {
            rawSkill.equals("VOCAB", ignoreCase = true) -> AdminCourseSkill.VOCAB
            rawSkill.equals("GRAMMAR", ignoreCase = true) -> AdminCourseSkill.GRAMMAR
            rawSkill.equals("LISTEN", ignoreCase = true) -> AdminCourseSkill.LISTEN
            else -> return null
        }

        val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: "Khóa học"
        val cefrLevel = doc.getString("cefrLevel")?.takeIf { it.isNotBlank() }
            ?: doc.getString("level")?.takeIf { it.isNotBlank() }
            ?: "B1"

        val itemCount = when (skill) {
            AdminCourseSkill.VOCAB -> (doc.getLong("wordCount") ?: doc.getLong("lessonCount") ?: 0L).toInt()
            AdminCourseSkill.GRAMMAR -> (doc.getLong("questionCount") ?: doc.getLong("lessonCount") ?: 0L).toInt()
            else -> (doc.getLong("lessonCount") ?: 0L).toInt()
        }.coerceAtLeast(0)

        val defaultMeta = when (skill) {
            AdminCourseSkill.VOCAB -> formatVocabMeta(itemCount)
            AdminCourseSkill.GRAMMAR -> formatGrammarMeta(itemCount)
            else -> {
                val topics = (doc.getLong("topicCount") ?: 0L).toInt()
                "$topics chủ đề • $itemCount bài học"
            }
        }
        val metaStats = doc.getString("metaStats")?.takeIf { it.isNotBlank() } ?: defaultMeta
        val isPublished = doc.getBoolean("isPublished") == true

        return AdminCourseUiModel(
            id = doc.id,
            title = title,
            skill = skill,
            cefrLevel = cefrLevel,
            metaStats = metaStats,
            isPublished = isPublished,
            itemCount = itemCount
        )
    }

    private fun mapWordDoc(doc: DocumentSnapshot): AdminCourseWordItem = AdminCourseWordItem(
        id = doc.id,
        word = doc.getString("word").orEmpty(),
        phonetic = doc.getString("phonetic")?.takeIf { it.isNotBlank() } ?: "/.../",
        posTag = doc.getString("posTag")?.takeIf { it.isNotBlank() } ?: "(n) Danh từ",
        meaning = doc.getString("meaning").orEmpty(),
        example = doc.getString("example").orEmpty(),
        emoji = doc.getString("emoji")?.takeIf { it.isNotBlank() } ?: "📘"
    )

    private fun mapGrammarQuestionDoc(doc: DocumentSnapshot, index: Int): AdminGrammarQuestionItem {
        val rawOptions = doc.get("options") as? List<*>
        val options = rawOptions?.map { it?.toString().orEmpty() }
            ?.takeIf { it.size >= 4 }
            ?: listOf("", "", "", "")
        val correctIndex = (doc.getLong("correctIndex") ?: 0L).toInt().coerceIn(0, 3)
        val fallbackExplanation = doc.getString("explanation").orEmpty()
        val rule = doc.getString("explanationRule")?.takeIf { it.isNotBlank() }
            ?: fallbackExplanation.substringBefore("\n").trim()
        val example = doc.getString("explanationExample")?.takeIf { it.isNotBlank() }
            ?: fallbackExplanation.substringAfter("\n", "").trim()

        return AdminGrammarQuestionItem(
            id = doc.id,
            order = (doc.getLong("order") ?: (index + 1).toLong()).toInt(),
            content = doc.getString("content")?.takeIf { it.isNotBlank() }
                ?: doc.getString("question").orEmpty(),
            options = options.take(4),
            correctIndex = correctIndex,
            explanationRule = rule,
            explanationExample = example
        )
    }

    private fun formatVocabMeta(count: Int): String = "$count từ vựng Flashcard"

    private fun formatGrammarMeta(count: Int): String = "$count câu hỏi ngữ pháp"

    companion object {
        const val SUBCOL_COURSE_PROGRESS = "course_progress"
        private const val DEFAULT_VOCAB_COURSE_ID = "vocab_course_office"
        private const val DEFAULT_GRAMMAR_DURATION_MINUTES = 10
        private const val BATCH_DELETE_CHUNK_SIZE = 450
    }
}
