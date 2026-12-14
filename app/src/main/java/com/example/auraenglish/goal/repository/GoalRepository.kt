package com.example.auraenglish.goal.repository

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.core.session.SessionManager
import com.example.auraenglish.goal.data.AssessmentEvaluator
import com.example.auraenglish.goal.data.AssessmentGoalInput
import com.example.auraenglish.goal.data.AssessmentQuestion
import com.example.auraenglish.goal.data.AssessmentResultSummary
import com.example.auraenglish.goal.data.AssessmentSessionStore
import com.example.auraenglish.goal.data.PlacementSeedData
import com.example.auraenglish.goal.data.QuestionType
import com.example.auraenglish.goal.data.RecommendedLesson
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Repository Cloud Firestore cho phân hệ Thiết lập mục tiêu & Đánh giá năng lực đầu vào.
 *
 * Collections sử dụng:
 * - `placement_questions/{questionId}`
 * - `user_assessments/{assessmentId}`
 * - `users/{uid}` (đồng bộ `targetGoal`, `targetScore`, `dailyGoalMinutes`, `cefrLevel`, `onboardingCompleted`)
 */
class GoalRepository {

    private val db get() = FirebaseProvider.db
    private val questionsCol get() = db.collection(FirestoreCollections.PLACEMENT_QUESTIONS)
    private val assessmentsCol get() = db.collection(FirestoreCollections.USER_ASSESSMENTS)
    private val usersCol get() = db.collection(FirestoreCollections.USERS)
    private val coursesCol get() = db.collection(FirestoreCollections.COURSES)

    /**
     * Lấy bộ câu hỏi đánh giá đầu vào từ Firestore.
     * Nếu collection `placement_questions` chưa có dữ liệu thì tự động seed bộ 20 câu chuẩn 1 lần.
     */
    suspend fun loadPlacementQuestions(): Result<List<AssessmentQuestion>> {
        return try {
            val snapshot = questionsCol.get().await()
            if (snapshot.isEmpty) {
                seedDefaultQuestions()
                return Result.success(PlacementSeedData.defaultQuestions)
            }

            val parsed = snapshot.documents
                .mapNotNull { mapQuestionDoc(it) }
                .sortedBy { it.number }

            if (parsed.isEmpty()) {
                seedDefaultQuestions()
                Result.success(PlacementSeedData.defaultQuestions)
            } else {
                Result.success(parsed)
            }
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải bộ câu hỏi đánh giá đầu vào."))
            )
        }
    }

    /**
     * Tải mục tiêu học tập hiện tại từ `users/{uid}` để điền sẵn khi người dùng bấm Đổi lộ trình.
     */
    suspend fun loadCurrentLearningGoal(sessionManager: SessionManager? = null): AssessmentGoalInput? {
        val uid = FirebaseProvider.currentUid() ?: sessionManager?.getUid()
        if (uid.isNullOrBlank()) return null

        return try {
            val doc = usersCol.document(uid).get().await()
            if (!doc.exists()) return null
            val goalId = doc.getString("targetGoal")
                ?.trim()
                ?.lowercase()
                ?.takeIf { it in listOf("daily", "toeic", "ielts", "school") }
                ?: return null
            val targetScore = (doc.getLong("targetScore") ?: 0L).toInt()
            val dailyMinutes = (doc.getLong("dailyGoalMinutes") ?: 15L).toInt()
            AssessmentGoalInput(
                goalId = goalId,
                targetScore = targetScore,
                dailyGoalMinutes = dailyMinutes
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Lưu mục tiêu học tập (lý do học, mục tiêu điểm, thời lượng mỗi ngày) vào hồ sơ `users/{uid}`.
     */
    suspend fun saveLearningGoal(
        goalInput: AssessmentGoalInput,
        sessionManager: SessionManager? = null
    ): Result<Unit> {
        AssessmentSessionStore.selectedGoalId = goalInput.goalId
        AssessmentSessionStore.targetScore = goalInput.targetScore
        AssessmentSessionStore.dailyGoalMinutes = goalInput.dailyGoalMinutes

        val uid = FirebaseProvider.currentUid() ?: sessionManager?.getUid()
        if (uid.isNullOrBlank()) {
            return Result.success(Unit)
        }

        val goalLabel = when (goalInput.goalId.trim().lowercase()) {
            "daily" -> "Giao tiếp hàng ngày"
            "toeic" -> "Công việc / TOEIC"
            "ielts" -> "Du học / IELTS"
            "school" -> "Thi cử ở trường"
            else -> "Giao tiếp hàng ngày"
        }

        return try {
            val payload = hashMapOf<String, Any>(
                "targetGoal" to goalInput.goalId,
                "learningGoal" to goalLabel,
                "targetScore" to goalInput.targetScore,
                "dailyGoalMinutes" to goalInput.dailyGoalMinutes
            )
            usersCol.document(uid).set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể lưu mục tiêu học tập."))
            )
        }
    }

    /**
     * Chấm điểm bài đánh giá đầu vào, xếp hạng lộ trình học gợi ý, lưu `user_assessments`
     * và cập nhật `cefrLevel` + `onboardingCompleted = true` vào `users/{uid}`.
     */
    suspend fun submitAssessmentAndSyncOnboarding(
        questions: List<AssessmentQuestion>,
        userAnswers: Map<Int, Int>,
        goalInput: AssessmentGoalInput,
        sessionManager: SessionManager
    ): Result<AssessmentResultSummary> {
        val uid = FirebaseProvider.currentUid() ?: sessionManager.getUid()
        val extraLessons = loadCourseLessonCandidates()
        val summary = AssessmentEvaluator.evaluate(
            questions = questions,
            userAnswers = userAnswers,
            goalInput = goalInput,
            extraLessons = extraLessons
        )

        AssessmentSessionStore.latestResultSummary = summary

        if (uid.isNullOrBlank()) {
            sessionManager.setOnboardingCompleted(true)
            return Result.success(summary)
        }

        return try {
            val assessmentDoc = assessmentsCol.document()
            val answersPayload = userAnswers.entries.associate { (k, v) -> k.toString() to v }
            val lessonsPayload = summary.recommendedLessons.map { lesson ->
                hashMapOf(
                    "title" to lesson.title,
                    "skill" to lesson.skill.name,
                    "cefrLevel" to lesson.cefrLevel,
                    "goalTag" to lesson.goalTag,
                    "priorityScore" to lesson.priorityScore
                )
            }

            val assessmentPayload = hashMapOf(
                "id" to assessmentDoc.id,
                "uid" to uid,
                "totalQuestions" to summary.totalQuestions,
                "correctCount" to summary.correctCount,
                "wrongCount" to summary.wrongCount,
                "skippedCount" to summary.skippedCount,
                "score" to summary.score,
                "cefrCode" to summary.cefrCode,
                "level" to summary.level,
                "vocabScore" to summary.vocabScore,
                "grammarScore" to summary.grammarScore,
                "listeningScore" to summary.listeningScore,
                "readingScore" to summary.readingScore,
                "targetGoal" to summary.targetGoal,
                "targetScore" to summary.targetScore,
                "dailyGoalMinutes" to summary.dailyGoalMinutes,
                "recommendedRoadmap" to summary.recommendedRoadmap,
                "recommendedDuration" to summary.recommendedDuration,
                "strengthText" to summary.strengthText,
                "improveText" to summary.improveText,
                "recommendedLessons" to lessonsPayload,
                "answers" to answersPayload,
                "completedAt" to Timestamp.now()
            )

            val userUpdates = hashMapOf<String, Any>(
                "targetGoal" to summary.targetGoal,
                "targetScore" to summary.targetScore,
                "dailyGoalMinutes" to summary.dailyGoalMinutes,
                "cefrLevel" to summary.cefrCode,
                "onboardingCompleted" to true
            )

            val batch = db.batch()
            batch.set(assessmentDoc, assessmentPayload)
            batch.set(usersCol.document(uid), userUpdates, SetOptions.merge())
            batch.commit().await()

            sessionManager.saveCefrLevel(summary.cefrCode)
            sessionManager.setOnboardingCompleted(true)
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể lưu kết quả đánh giá năng lực."))
            )
        }
    }

    /**
     * Đồng bộ trạng thái đã hoàn thành Onboarding khi người dùng xác nhận vào học hoặc bỏ qua.
     */
    suspend fun markOnboardingCompleted(
        sessionManager: SessionManager,
        cefrCode: String? = null
    ): Result<Unit> {
        sessionManager.setOnboardingCompleted(true)
        if (!cefrCode.isNullOrBlank()) {
            sessionManager.saveCefrLevel(cefrCode)
        }
        val uid = FirebaseProvider.currentUid() ?: sessionManager.getUid()
        if (uid.isNullOrBlank()) {
            return Result.success(Unit)
        }

        return try {
            val payload = hashMapOf<String, Any>(
                "onboardingCompleted" to true
            )
            if (!cefrCode.isNullOrBlank()) {
                payload["cefrLevel"] = cefrCode
            }
            usersCol.document(uid).set(payload, SetOptions.merge()).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể đồng bộ trạng thái Onboarding."))
            )
        }
    }

    /**
     * Tải kết quả đánh giá gần nhất của người dùng (dùng khi cần khôi phục ở màn Result/Detail).
     */
    suspend fun fetchLatestAssessment(uid: String): Result<AssessmentResultSummary?> {
        return try {
            val snapshot = assessmentsCol
                .whereEqualTo("uid", uid)
                .get()
                .await()

            val latestDoc = snapshot.documents
                .maxByOrNull { it.getTimestamp("completedAt")?.seconds ?: 0L }
                ?: return Result.success(null)

            val lessons = (latestDoc.get("recommendedLessons") as? List<*>)
                ?.mapNotNull { raw ->
                    val map = raw as? Map<*, *> ?: return@mapNotNull null
                    val skillName = map["skill"] as? String ?: QuestionType.LISTENING.name
                    val skill = runCatching { QuestionType.valueOf(skillName) }.getOrDefault(QuestionType.LISTENING)
                    RecommendedLesson(
                        title = map["title"] as? String ?: "",
                        skill = skill,
                        cefrLevel = map["cefrLevel"] as? String ?: "B1",
                        goalTag = map["goalTag"] as? String ?: "general",
                        priorityScore = (map["priorityScore"] as? Number)?.toInt() ?: 0
                    )
                }.orEmpty()

            val summary = AssessmentResultSummary(
                totalQuestions = (latestDoc.getLong("totalQuestions") ?: 20L).toInt(),
                correctCount = (latestDoc.getLong("correctCount") ?: 0L).toInt(),
                wrongCount = (latestDoc.getLong("wrongCount") ?: 0L).toInt(),
                skippedCount = (latestDoc.getLong("skippedCount") ?: 0L).toInt(),
                score = (latestDoc.getLong("score") ?: 0L).toInt(),
                cefrCode = latestDoc.getString("cefrCode") ?: "A1",
                level = latestDoc.getString("level") ?: "A1 - Sơ cấp",
                vocabScore = (latestDoc.getLong("vocabScore") ?: 0L).toInt(),
                grammarScore = (latestDoc.getLong("grammarScore") ?: 0L).toInt(),
                listeningScore = (latestDoc.getLong("listeningScore") ?: 0L).toInt(),
                readingScore = (latestDoc.getLong("readingScore") ?: 0L).toInt(),
                targetGoal = latestDoc.getString("targetGoal") ?: "daily",
                targetScore = (latestDoc.getLong("targetScore") ?: 650L).toInt(),
                dailyGoalMinutes = (latestDoc.getLong("dailyGoalMinutes") ?: 15L).toInt(),
                recommendedRoadmap = latestDoc.getString("recommendedRoadmap") ?: "Giao tiếp hàng ngày",
                recommendedDuration = latestDoc.getString("recommendedDuration") ?: "",
                strengthText = latestDoc.getString("strengthText") ?: "",
                improveText = latestDoc.getString("improveText") ?: "",
                recommendedLessons = lessons,
                completedAtMillis = latestDoc.getTimestamp("completedAt")?.toDate()?.time
                    ?: System.currentTimeMillis()
            )
            AssessmentSessionStore.latestResultSummary = summary
            Result.success(summary)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải kết quả đánh giá."))
            )
        }
    }

    private suspend fun seedDefaultQuestions() {
        val batch = db.batch()
        PlacementSeedData.defaultQuestions.forEach { q ->
            val docRef = questionsCol.document(q.docId.ifBlank { "q${q.number}" })
            val data = hashMapOf(
                "id" to q.id,
                "number" to q.number,
                "type" to q.type.name,
                "cefrLevel" to q.cefrLevel,
                "question" to q.question,
                "passage" to q.passage,
                "audioResName" to q.audioResName,
                "audioScript" to q.audioScript,
                "options" to q.options,
                "correctIndex" to q.correctIndex
            )
            batch.set(docRef, data)
        }
        batch.commit().await()
    }

    private suspend fun loadCourseLessonCandidates(): List<AssessmentEvaluator.LessonCandidate> {
        return try {
            val courseCandidates = coursesCol.get().await().documents.mapNotNull { doc ->
                val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val category = (doc.getString("category") ?: "").lowercase()
                val skill = when {
                    category.contains("nghe") || category.contains("listen") -> QuestionType.LISTENING
                    category.contains("ngữ pháp") || category.contains("grammar") -> QuestionType.GRAMMAR
                    category.contains("đọc") || category.contains("read") -> QuestionType.READING
                    else -> QuestionType.VOCAB
                }
                val level = (doc.getString("cefrLevel") ?: doc.getString("level"))
                    ?.uppercase()
                    ?.takeIf { it in listOf("A1", "A2", "B1", "B2", "C1", "C2") }
                    ?: "B1"
                val goalTag = when {
                    title.contains("TOEIC", ignoreCase = true) -> "toeic"
                    title.contains("IELTS", ignoreCase = true) -> "ielts"
                    title.contains("công sở", ignoreCase = true) || title.contains("giao tiếp", ignoreCase = true) -> "daily"
                    else -> "general"
                }
                AssessmentEvaluator.LessonCandidate(
                    title = title,
                    skill = skill,
                    cefrLevel = level,
                    goalTag = goalTag
                )
            }
            val listeningCandidates = db.collection(FirestoreCollections.LISTENING_EXAMS).get().await().documents
                .mapNotNull { doc ->
                    val title = doc.getString("title")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val level = (doc.getString("cefrLevel") ?: doc.getString("level"))
                        ?.uppercase()
                        ?.takeIf { it in listOf("A1", "A2", "B1", "B2", "C1", "C2") }
                        ?: "B1"
                    val goalTag = when {
                        title.contains("TOEIC", ignoreCase = true) -> "toeic"
                        title.contains("IELTS", ignoreCase = true) -> "ielts"
                        title.contains("công sở", ignoreCase = true) || title.contains("giao tiếp", ignoreCase = true) -> "daily"
                        else -> "general"
                    }
                    AssessmentEvaluator.LessonCandidate(
                        title = title,
                        skill = QuestionType.LISTENING,
                        cefrLevel = level,
                        goalTag = goalTag
                    )
                }
            courseCandidates + listeningCandidates
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun mapQuestionDoc(doc: DocumentSnapshot): AssessmentQuestion? {
        val number = doc.getLong("number")?.toInt() ?: return null
        val id = doc.getLong("id")?.toInt() ?: number
        val typeStr = doc.getString("type") ?: QuestionType.GRAMMAR.name
        val type = runCatching { QuestionType.valueOf(typeStr.uppercase()) }.getOrDefault(QuestionType.GRAMMAR)
        val options = (doc.get("options") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val questionText = doc.getString("question") ?: return null
        if (options.isEmpty()) return null

        return AssessmentQuestion(
            id = id,
            docId = doc.id,
            number = number,
            type = type,
            cefrLevel = doc.getString("cefrLevel") ?: "B1",
            question = questionText,
            passage = doc.getString("passage"),
            audioResName = doc.getString("audioResName"),
            audioScript = doc.getString("audioScript"),
            options = options,
            correctIndex = (doc.getLong("correctIndex") ?: 0L).toInt()
        )
    }
}
