package com.example.auraenglish.grammar.repository

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.grammar.data.GrammarAttemptUiModel
import com.example.auraenglish.grammar.data.GrammarExamUiModel
import com.example.auraenglish.grammar.data.GrammarQuestionUiModel
import com.example.auraenglish.grammar.data.GrammarSessionStore
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class GrammarExamSummary(
    val id: String,
    val title: String,
    val level: String,
    val questionCount: Int,
    val bestScore: Int
)

/**
 * Repository Cloud Firestore cho phân hệ Luyện đề Ngữ pháp.
 *
 * Cấu trúc dữ liệu:
 * - `grammar_exams/{examId}` + sub-collection `questions/{questionId}`
 * - `grammar_attempts/{attemptId}`
 * - Cộng thưởng XP & streak vào `users/{uid}` + `score_logs` (`source = "GRAMMAR"`).
 */
class GrammarRepository {

    private val db get() = FirebaseProvider.db
    private val examsCol get() = db.collection(FirestoreCollections.GRAMMAR_EXAMS)
    private val attemptsCol get() = db.collection(FirestoreCollections.GRAMMAR_ATTEMPTS)
    private val usersCol get() = db.collection(FirestoreCollections.USERS)
    private val scoreLogsCol get() = db.collection(FirestoreCollections.SCORE_LOGS)

    private val vnZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    /**
     * Tải đề ngữ pháp từ Firestore. Nếu `grammar_exams` chưa có đề nào thì tự động seed đề mặc định.
     */
    suspend fun loadExam(examId: String? = null): Result<GrammarExamUiModel> {
        return try {
            if (!examId.isNullOrBlank()) {
                val doc = examsCol.document(examId).get().await()
                if (doc.exists()) {
                    val questions = fetchQuestionsForExam(doc.id)
                    if (questions.isNotEmpty()) {
                        return Result.success(mapExamDoc(doc, questions))
                    }
                }
            }

            val allExamDocs = examsCol.get().await().documents
            val publishedDocs = allExamDocs
                .filter { it.getBoolean("isPublished") != false }
                .sortedBy { it.getTimestamp("createdAt")?.seconds ?: 0L }

            for (doc in publishedDocs) {
                val questions = fetchQuestionsForExam(doc.id)
                if (questions.isNotEmpty()) {
                    return Result.success(mapExamDoc(doc, questions))
                }
            }

            // Chưa có đề trên Firestore -> tự động seed đề mẫu mặc định để trải nghiệm thực tế ngay
            val seeded = seedDefaultExam()
            Result.success(seeded)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải đề ngữ pháp từ máy chủ."))
            )
        }
    }

    /**
     * Tải danh sách các đề ngữ pháp đã xuất bản kèm điểm cao nhất của người dùng (từ `grammar_attempts`)
     * để hiển thị dữ liệu thật trên tab Ngữ pháp ở `DashboardCategoryActivity`.
     */
    suspend fun loadGrammarCourseSummaries(uid: String?): Result<List<GrammarExamSummary>> {
        return try {
            val allDocs = examsCol.get().await().documents
            val publishedDocs = allDocs
                .filter { it.getBoolean("isPublished") != false }
                .sortedBy { it.getTimestamp("createdAt")?.seconds ?: 0L }

            val bestScoreByExam = mutableMapOf<String, Int>()
            if (!uid.isNullOrBlank()) {
                val attemptDocs = attemptsCol
                    .whereEqualTo("uid", uid)
                    .get()
                    .await()
                    .documents
                for (attempt in attemptDocs) {
                    val examId = attempt.getString("examId").orEmpty()
                    if (examId.isBlank()) continue
                    val score = (attempt.getLong("score") ?: 0L).toInt().coerceAtLeast(0)
                    val prev = bestScoreByExam[examId] ?: 0
                    if (score > prev) {
                        bestScoreByExam[examId] = score
                    }
                }
            }

            val summaries = mutableListOf<GrammarExamSummary>()
            for (doc in publishedDocs) {
                val storedCount = (doc.getLong("questionCount") ?: 0L).toInt()
                val actualCount = if (storedCount > 0) {
                    storedCount
                } else {
                    fetchQuestionsForExam(doc.id).size
                }
                if (actualCount <= 0) continue

                val title = doc.getString("title")?.takeIf { it.isNotBlank() }
                    ?: GrammarSessionStore.EXAM_TITLE
                val level = doc.getString("level")?.takeIf { it.isNotBlank() } ?: "B1"
                val bestScore = (bestScoreByExam[doc.id] ?: 0).coerceIn(0, actualCount)

                summaries.add(
                    GrammarExamSummary(
                        id = doc.id,
                        title = title,
                        level = level,
                        questionCount = actualCount,
                        bestScore = bestScore
                    )
                )
            }

            if (summaries.isEmpty()) {
                val seeded = seedDefaultExam()
                val bestScore = (bestScoreByExam[seeded.id] ?: 0).coerceIn(0, seeded.questions.size)
                summaries.add(
                    GrammarExamSummary(
                        id = seeded.id,
                        title = seeded.title,
                        level = seeded.level,
                        questionCount = seeded.questions.size,
                        bestScore = bestScore
                    )
                )
            }

            Result.success(summaries)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải danh sách đề ngữ pháp."))
            )
        }
    }

    /**
     * Lấy ngân hàng câu hỏi ngữ pháp từ Firestore (dùng chung cho Phòng thi nhóm chủ đề Ngữ pháp).
     */
    suspend fun loadQuestionPool(limit: Int): Result<List<GrammarQuestionUiModel>> {
        return try {
            val allExamDocs = examsCol.get().await().documents
                .filter { it.getBoolean("isPublished") != false }
                .sortedBy { it.getTimestamp("createdAt")?.seconds ?: 0L }

            val collected = mutableListOf<GrammarQuestionUiModel>()
            for (doc in allExamDocs) {
                collected.addAll(fetchQuestionsForExam(doc.id))
                if (collected.size >= limit) break
            }

            if (collected.isEmpty()) {
                val seeded = seedDefaultExam()
                collected.addAll(seeded.questions)
            }

            val normalized = collected
                .take(limit.coerceAtLeast(1))
                .mapIndexed { idx, q -> q.copy(id = idx + 1, number = idx + 1) }

            Result.success(normalized)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải ngân hàng câu hỏi ngữ pháp."))
            )
        }
    }

    /**
     * Chấm điểm, lưu lịch sử làm bài vào `grammar_attempts` và cộng thưởng XP + streak cho người dùng.
     */
    suspend fun submitAttempt(
        exam: GrammarExamUiModel,
        userAnswers: Map<Int, Int>
    ): Result<GrammarAttemptUiModel> {
        return try {
            val questions = exam.questions
            val total = questions.size
            val score = questions.count { q -> userAnswers[q.id] == q.correctIndex }

            val answersMapForFirestore = buildMap<String, Int> {
                questions.forEach { q ->
                    userAnswers[q.id]?.let { chosenIndex ->
                        put(q.docId, chosenIndex)
                    }
                }
            }

            val uid = FirebaseProvider.currentUid()
            var attemptId = ""
            var awardedPoints = 0

            if (!uid.isNullOrBlank()) {
                val attemptRef = attemptsCol.document()
                attemptId = attemptRef.id
                val payload = mapOf(
                    "uid" to uid,
                    "examId" to exam.id,
                    "examTitle" to exam.title,
                    "score" to score,
                    "total" to total,
                    "answersMap" to answersMapForFirestore,
                    "createdAt" to Timestamp.now()
                )
                attemptRef.set(payload).await()

                val rewarded = runCatching {
                    recordGrammarReward(uid = uid, examId = exam.id, points = GRAMMAR_SESSION_POINTS)
                }.getOrDefault(false)
                if (rewarded) {
                    awardedPoints = GRAMMAR_SESSION_POINTS
                }
            }

            val attempt = GrammarAttemptUiModel(
                attemptId = attemptId,
                examId = exam.id,
                examTitle = exam.title,
                questions = questions,
                userAnswers = userAnswers.toMap(),
                score = score,
                total = total,
                awardedPoints = awardedPoints
            )
            GrammarSessionStore.lastAttempt = attempt
            Result.success(attempt)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể lưu kết quả bài làm ngữ pháp."))
            )
        }
    }

    /**
     * Đọc lại chi tiết một lần làm bài từ Firestore `grammar_attempts/{attemptId}`
     * (dùng khi mở `GrammarReviewActivity` mà cache trong RAM không còn).
     */
    suspend fun loadAttempt(attemptId: String): Result<GrammarAttemptUiModel?> {
        if (attemptId.isBlank()) return Result.success(null)
        return try {
            val attemptDoc = attemptsCol.document(attemptId).get().await()
            if (!attemptDoc.exists()) return Result.success(null)

            val examId = attemptDoc.getString("examId").orEmpty()
            val examTitle = attemptDoc.getString("examTitle")?.takeIf { it.isNotBlank() }
                ?: GrammarSessionStore.EXAM_TITLE
            val score = (attemptDoc.getLong("score") ?: 0L).toInt()
            val total = (attemptDoc.getLong("total") ?: 0L).toInt()

            val examResult = loadExam(examId.ifBlank { null })
            val exam = examResult.getOrNull() ?: GrammarSessionStore.createDefaultExam()

            val rawAnswers = attemptDoc.get("answersMap") as? Map<*, *>
            val parsedAnswers = mutableMapOf<Int, Int>()
            if (rawAnswers != null) {
                exam.questions.forEach { q ->
                    val rawVal = rawAnswers[q.docId] ?: rawAnswers[q.id.toString()]
                    val chosen = (rawVal as? Number)?.toInt()
                    if (chosen != null) {
                        parsedAnswers[q.id] = chosen
                    }
                }
            }

            Result.success(
                GrammarAttemptUiModel(
                    attemptId = attemptDoc.id,
                    examId = exam.id,
                    examTitle = examTitle,
                    questions = exam.questions,
                    userAnswers = parsedAnswers,
                    score = score,
                    total = if (total > 0) total else exam.questions.size,
                    awardedPoints = 0
                )
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải lại kết quả bài làm."))
            )
        }
    }

    private suspend fun fetchQuestionsForExam(examId: String): List<GrammarQuestionUiModel> {
        val docs = examsCol.document(examId)
            .collection(FirestoreCollections.QUESTIONS)
            .get()
            .await()
            .documents

        if (docs.isEmpty()) return emptyList()

        return docs
            .sortedBy { doc ->
                (doc.getLong("order") ?: doc.getLong("number") ?: Long.MAX_VALUE)
            }
            .mapIndexed { idx, doc -> mapQuestionDoc(doc, idx) }
    }

    private suspend fun seedDefaultExam(): GrammarExamUiModel {
        val defaultExam = GrammarSessionStore.createDefaultExam()
        val now = Timestamp.now()

        runCatching {
            val examRef = examsCol.document(defaultExam.id)
            val batch = db.batch()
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
            defaultExam.questions.forEachIndexed { index, q ->
                val qRef = examRef.collection(FirestoreCollections.QUESTIONS).document(q.docId)
                batch.set(
                    qRef,
                    mapOf(
                        "order" to (index + 1),
                        "content" to q.question,
                        "options" to q.options,
                        "correctIndex" to q.correctIndex,
                        "explanation" to "${q.explanationRule}\n${q.explanationExample}",
                        "explanationRule" to q.explanationRule,
                        "explanationExample" to q.explanationExample
                    ),
                    SetOptions.merge()
                )
            }
            batch.commit().await()
        }

        return defaultExam
    }

    private suspend fun recordGrammarReward(
        uid: String,
        examId: String,
        points: Int
    ): Boolean {
        val today = LocalDate.now(vnZone)
        val dayKey = today.format(dayFmt)
        val yesterdayKey = today.minusDays(1).format(dayFmt)
        val monthKey = today.format(monthFmt)
        val refId = "${examId}_$dayKey"
        val logId = "${uid}_${SCORE_SOURCE_GRAMMAR}_$refId"
            .replace("/", "_")
            .replace(":", "_")

        val logRef = scoreLogsCol.document(logId)
        val userRef = usersCol.document(uid)

        return db.runTransaction { tx ->
            if (tx.get(logRef).exists()) return@runTransaction false

            val userSnap = tx.get(userRef)
            val prevDayKey = userSnap.getString("rankingDayKey").orEmpty()
            val prevMonthKey = userSnap.getString("rankingMonthKey").orEmpty()
            val prevDayXp = (userSnap.getLong("rankingDayXp") ?: 0L).toInt()
            val prevMonthXp = (userSnap.getLong("rankingMonthXp") ?: 0L).toInt()

            val nextDayXp = if (prevDayKey == dayKey) prevDayXp + points else points
            val nextMonthXp = if (prevMonthKey == monthKey) prevMonthXp + points else points

            val lastStudyDate = userSnap.getString("lastStudyDate").orEmpty()
            val prevStreak = (userSnap.getLong("streakDays") ?: 0L).toInt()
            val nextStreak = when (lastStudyDate) {
                dayKey -> prevStreak.coerceAtLeast(1)
                yesterdayKey -> prevStreak + 1
                else -> 1
            }

            val now = Timestamp.now()

            tx.set(
                logRef,
                mapOf(
                    "uid" to uid,
                    "source" to SCORE_SOURCE_GRAMMAR,
                    "refId" to refId,
                    "points" to points,
                    "dayKey" to dayKey,
                    "monthKey" to monthKey,
                    "createdAt" to now
                )
            )

            tx.set(
                userRef,
                mapOf(
                    "totalPoints" to FieldValue.increment(points.toLong()),
                    "rankingDayKey" to dayKey,
                    "rankingDayXp" to nextDayXp,
                    "rankingMonthKey" to monthKey,
                    "rankingMonthXp" to nextMonthXp,
                    "rankingLastAt" to now,
                    "lastStudyDate" to dayKey,
                    "streakDays" to nextStreak,
                    "updatedAt" to FieldValue.serverTimestamp()
                ),
                SetOptions.merge()
            )
            true
        }.await()
    }

    private fun mapExamDoc(
        doc: DocumentSnapshot,
        questions: List<GrammarQuestionUiModel>
    ): GrammarExamUiModel {
        val title = doc.getString("title")?.takeIf { it.isNotBlank() }
            ?: GrammarSessionStore.EXAM_TITLE
        val level = doc.getString("level")?.takeIf { it.isNotBlank() } ?: "B1"
        val duration = (doc.getLong("durationMinutes") ?: 10L).toInt().coerceAtLeast(1)

        return GrammarExamUiModel(
            id = doc.id,
            title = title,
            level = level,
            durationMinutes = duration,
            questions = questions
        )
    }

    private fun mapQuestionDoc(doc: DocumentSnapshot, index: Int): GrammarQuestionUiModel {
        val number = index + 1
        val content = doc.getString("content")?.takeIf { it.isNotBlank() }
            ?: doc.getString("question").orEmpty()

        val rawOptions = doc.get("options") as? List<*>
        val options = rawOptions?.map { it?.toString().orEmpty() }
            ?.takeIf { it.size >= 4 }
            ?: listOf("", "", "", "")

        val correctIndex = (doc.getLong("correctIndex") ?: 0L).toInt().coerceIn(0, options.lastIndex)

        val fallbackExplanation = doc.getString("explanation").orEmpty()
        val rule = doc.getString("explanationRule")?.takeIf { it.isNotBlank() }
            ?: fallbackExplanation.substringBefore("\n").trim()
                .ifBlank { "Đáp án đúng là phương án ${'A' + correctIndex}." }
        val example = doc.getString("explanationExample")?.takeIf { it.isNotBlank() }
            ?: fallbackExplanation.substringAfter("\n", "").trim()

        return GrammarQuestionUiModel(
            id = number,
            number = number,
            question = content,
            options = options,
            correctIndex = correctIndex,
            explanationRule = rule,
            explanationExample = example,
            docId = doc.id
        )
    }

    companion object {
        const val GRAMMAR_SESSION_POINTS = 30
        private const val SCORE_SOURCE_GRAMMAR = "GRAMMAR"
    }
}
