package com.example.auraenglish.practice.data

import com.example.auraenglish.admin.data.ExamSetUiModel
import com.example.auraenglish.admin.data.ExamSkillType
import com.example.auraenglish.admin.data.SubExamItem
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

data class ExamAttemptResult(
    val examId: String,
    val correctCount: Int,
    val totalCount: Int,
    val score: Int,
    val attemptId: String = ""
)

/** Bài nộp đã lưu — đủ để xem lại đáp án + giải thích sau khi thoát app. */
data class ExamAttemptReview(
    val attemptId: String,
    val setId: String,
    val subExamId: String,
    val examId: String,
    val examTitle: String,
    val score: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val skippedCount: Int,
    val totalCount: Int,
    val listening: Int,
    val listeningTotal: Int,
    val reading: Int,
    val readingTotal: Int,
    val timeText: String,
    val skillType: ExamSkillType = ExamSkillType.FULL,
    val questions: List<PracticeQuestion>
)

// Repository Firestore cho phân hệ Luyện đề TOEIC (`toeic_exams`, `exam_attempts`, `user_bookmarks`, `custom_topics`)
class PracticeFirestoreRepository {

    private val db = FirebaseProvider.db

    // Lấy realtime danh sách đề Luyện tập: đề MIỄN PHÍ (isPaid == false) + đề trả phí user đã mua
    fun observePracticeExams(
        uid: String?,
        onUpdate: (List<PracticeExam>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        val ownedIds = mutableSetOf<String>()
        val attemptsByExam = mutableMapOf<String, Pair<Int, Int>>() // examId -> (answered, score)
        var rawExams = emptyList<ExamSetUiModel>()
        var ownedListener: ListenerRegistration? = null
        var attemptListener: ListenerRegistration? = null

        fun publish() {
            val visible = rawExams
                .filter { exam ->
                    !exam.isDeleted && exam.isSelling && (!exam.isPaid || exam.id in ownedIds)
                }
                .mapIndexed { idx, exam ->
                    val attempt = attemptsByExam[exam.id]
                    val status = when {
                        attempt == null -> ExamStatus.TODO
                        else -> ExamStatus.DONE
                    }
                    val qTotal = exam.questionCount.coerceAtLeast(0)
                    val duration = exam.durationMinutes.takeIf { it > 0 }
                        ?: estimateDurationMinutes(qTotal)
                    PracticeExam(
                        id = exam.id,
                        index = (idx + 1).toString().padStart(2, '0'),
                        title = exam.title,
                        meta = formatExamMeta(qTotal, duration),
                        durationMinutes = duration,
                        status = status,
                        answeredCount = attempt?.first ?: 0,
                        score = attempt?.second ?: 0,
                        parts = defaultParts()
                    )
                }
            onUpdate(visible)
        }

        if (!uid.isNullOrBlank() && uid != "admin_local") {
            ownedListener = db.collection(FirestoreCollections.USERS)
                .document(uid)
                .collection(FirestoreCollections.PURCHASED_EXAMS)
                .addSnapshotListener { snap, _ ->
                    ownedIds.clear()
                    snap?.documents.orEmpty().forEach { doc ->
                        if (doc.getBoolean("verified") != true) return@forEach
                        val examId = doc.getString("examId")?.takeIf { it.isNotBlank() } ?: doc.id
                        ownedIds.add(examId)
                    }
                    publish()
                }

            attemptListener = db.collection(FirestoreCollections.EXAM_ATTEMPTS)
                .whereEqualTo("uid", uid)
                .addSnapshotListener { snap, _ ->
                    attemptsByExam.clear()
                    snap?.documents.orEmpty().forEach { doc ->
                        if (doc.getString("type") == "LISTENING") return@forEach
                        val setId = doc.getString("setId").orEmpty()
                        val examId = doc.getString("examId").orEmpty()
                        val key = setId.ifBlank { examId.substringBefore(':') }
                        if (key.isBlank()) return@forEach
                        val answered = (doc.get("answeredCount") as? Number)?.toInt() ?: 0
                        val score = (doc.get("score") as? Number)?.toInt() ?: 0
                        val prev = attemptsByExam[key]
                        if (prev == null || score >= prev.second) {
                            attemptsByExam[key] = answered to score
                        }
                    }
                    publish()
                }
        }

        val examListener = db.collection(FirestoreCollections.TOEIC_EXAMS)
            .orderBy(ExamSetUiModel.FIELD_CREATED_AT, Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                rawExams = snap?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { ExamSetUiModel.fromMap(doc.id, it) }
                }
                publish()
            }

        return ListenerRegistration {
            examListener.remove()
            ownedListener?.remove()
            attemptListener?.remove()
        }
    }

    /** Tải metadata bộ đề từ kho `toeic_exams`. */
    suspend fun loadExamMeta(examId: String): Result<PracticeExam> {
        return try {
            val examRef = db.collection(FirestoreCollections.TOEIC_EXAMS).document(examId)
            val doc = examRef.get().await()
            if (!doc.exists()) {
                return Result.failure(IllegalArgumentException("Không tìm thấy đề trong kho đề."))
            }
            val model = ExamSetUiModel.fromMap(doc.id, doc.data.orEmpty())
            val qTotal = model.questionCount.takeIf { it > 0 } ?: 0
            var duration = model.durationMinutes
            if (duration <= 0) {
                val subDurations = examRef.collection("exams")
                    .get()
                    .await()
                    .documents
                    .mapNotNull { (it.get("durationMinutes") as? Number)?.toInt()?.takeIf { m -> m > 0 } }
                duration = subDurations.maxOrNull() ?: 0
            }
            if (duration <= 0) {
                duration = estimateDurationMinutes(qTotal)
            }
            Result.success(
                PracticeExam(
                    id = model.id,
                    index = model.id.takeLast(2).padStart(2, '0'),
                    title = model.title,
                    meta = formatExamMeta(qTotal, duration),
                    durationMinutes = duration,
                    status = ExamStatus.TODO,
                    parts = emptyList()
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Tải câu hỏi từ `toeic_exams/{examId}/questions` hoặc từ đề con đầu tiên `toeic_exams/{examId}/exams/{subId}/questions`
    suspend fun loadQuestions(examId: String): Result<List<PracticeQuestion>> {
        return try {
            val examRef = db.collection(FirestoreCollections.TOEIC_EXAMS).document(examId)
            var docs = examRef.collection(FirestoreCollections.QUESTIONS)
                .orderBy("order", Query.Direction.ASCENDING)
                .get()
                .await()
                .documents

            if (docs.isEmpty()) {
                val firstSub = examRef.collection("exams")
                    .orderBy("createdAt", Query.Direction.ASCENDING)
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .firstOrNull()
                if (firstSub != null) {
                    docs = firstSub.reference
                        .collection(FirestoreCollections.QUESTIONS)
                        .orderBy("order", Query.Direction.ASCENDING)
                        .get()
                        .await()
                        .documents
                }
            }

            // Nếu bộ đề có nhiều đề con, gộp toàn bộ câu hỏi theo thứ tự đề con
            if (docs.isEmpty()) {
                val subExams = examRef.collection("exams")
                    .orderBy("createdAt", Query.Direction.ASCENDING)
                    .get()
                    .await()
                    .documents
                val merged = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
                for (sub in subExams) {
                    val subQs = sub.reference.collection(FirestoreCollections.QUESTIONS)
                        .orderBy("order", Query.Direction.ASCENDING)
                        .get()
                        .await()
                        .documents
                    merged.addAll(subQs)
                }
                docs = merged
            }

            val questions = docs.mapIndexed { idx, doc ->
                mapQuestionDoc(doc, idx).copy(number = idx + 1)
            }
            Result.success(questions)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadExamForPractice(examId: String): Result<PracticeExam> {
        return loadSubExamForPractice(setId = examId, subExamId = "")
    }

    /** Danh sách đề con trong bộ đề; nếu chưa có đề con nhưng có câu ở cấp bộ đề → 1 mục ảo. */
    suspend fun loadSubExams(setId: String, uid: String? = null): Result<List<PracticeSubExam>> {
        return try {
            val setRef = db.collection(FirestoreCollections.TOEIC_EXAMS).document(setId)
            val setDoc = setRef.get().await()
            if (!setDoc.exists()) {
                return Result.failure(IllegalArgumentException("Không tìm thấy bộ đề."))
            }
            val setTitle = setDoc.getString("title").orEmpty().ifBlank { "Bộ đề" }
            val subs = setRef.collection("exams")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .get()
                .await()
                .documents
                .map { doc ->
                    val item = SubExamItem.fromMap(doc.id, doc.data.orEmpty())
                    PracticeSubExam(
                        setId = setId,
                        subExamId = item.id,
                        title = item.title.ifBlank { "Đề thi" },
                        questionCount = item.questionCount,
                        durationMinutes = item.durationMinutes,
                        meta = formatExamMeta(
                            item.questionCount,
                            item.durationMinutes,
                            item.skillType
                        ),
                        skillType = item.skillType
                    )
                }
            val withStatus = applyAttemptStatus(setId, uid, subs)
            if (withStatus.isNotEmpty()) return Result.success(withStatus)

            val setLevelCount = setRef.collection(FirestoreCollections.QUESTIONS).get().await().size()
            if (setLevelCount > 0) {
                val duration = (setDoc.get("durationMinutes") as? Number)?.toInt()
                    ?: estimateDurationMinutes(setLevelCount)
                return Result.success(
                    applyAttemptStatus(
                        setId,
                        uid,
                        listOf(
                            PracticeSubExam(
                                setId = setId,
                                subExamId = "",
                                title = setTitle,
                                questionCount = setLevelCount,
                                durationMinutes = duration,
                                meta = formatExamMeta(setLevelCount, duration)
                            )
                        )
                    )
                )
            }
            Result.success(emptyList())
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadSubExamForPractice(setId: String, subExamId: String): Result<PracticeExam> {
        val meta = loadExamMeta(setId).getOrElse { return Result.failure(it) }
        val questions = if (subExamId.isBlank()) {
            loadQuestions(setId).getOrElse { return Result.failure(it) }
        } else {
            loadSubExamQuestions(setId, subExamId).getOrElse { return Result.failure(it) }
        }
        if (questions.isEmpty()) {
            return Result.failure(IllegalStateException("Đề chưa có câu hỏi trong kho đề."))
        }
        var duration = meta.durationMinutes
        var title = meta.title
        var skillType = ExamSkillType.FULL
        if (subExamId.isNotBlank()) {
            val subDoc = db.collection(FirestoreCollections.TOEIC_EXAMS)
                .document(setId)
                .collection("exams")
                .document(subExamId)
                .get()
                .await()
            if (subDoc.exists()) {
                val sub = SubExamItem.fromMap(subDoc.id, subDoc.data.orEmpty())
                title = sub.title.ifBlank { title }
                if (sub.durationMinutes > 0) duration = sub.durationMinutes
                skillType = sub.skillType
            }
        }
        if (skillType == ExamSkillType.FULL) {
            skillType = ExamSkillType.inferFromParts(questions.map { it.part })
        }
        val qCount = questions.size
        if (duration <= 0) duration = estimateDurationMinutes(qCount)
        val parts = PracticeSession.partsFromQuestions(questions)
        val exam = meta.copy(
            id = if (subExamId.isBlank()) setId else "$setId:$subExamId",
            title = title,
            parts = parts,
            answeredCount = questions.count { it.isAnswered },
            durationMinutes = duration,
            meta = formatExamMeta(qCount, duration, skillType),
            skillType = skillType
        )
        PracticeSession.bindExam(exam, questions, examSetId = setId, examSubId = subExamId)
        return Result.success(exam)
    }

    suspend fun loadSubExamQuestions(setId: String, subExamId: String): Result<List<PracticeQuestion>> {
        return try {
            val docs = db.collection(FirestoreCollections.TOEIC_EXAMS)
                .document(setId)
                .collection("exams")
                .document(subExamId)
                .collection(FirestoreCollections.QUESTIONS)
                .orderBy("order", Query.Direction.ASCENDING)
                .get()
                .await()
                .documents
            Result.success(
                docs.mapIndexed { idx, doc ->
                    mapQuestionDoc(doc, idx).copy(number = idx + 1)
                }
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun mapQuestionDoc(doc: DocumentSnapshot, idx: Int): PracticeQuestion {
        val part = (doc.get("part") as? Number)?.toInt()?.coerceIn(1, 7) ?: 5
        val options = (doc.get("options") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val passage = doc.getString("passage").orEmpty()
        val content = doc.getString("content").orEmpty()
        val stem = when {
            passage.isNotBlank() && content.isNotBlank() -> "$passage\n\n$content"
            content.isNotBlank() -> content
            passage.isNotBlank() -> passage
            else -> "[Part $part]"
        }
        val hideOptions = doc.getBoolean("hideOptions") ?: (part in 1..2)
        return PracticeQuestion(
            number = (doc.get("order") as? Number)?.toInt() ?: (idx + 1),
            tag = "Part $part",
            stem = stem,
            options = options,
            correctIndex = (doc.get("correctIndex") as? Number)?.toInt()
                ?.coerceIn(0, (options.size - 1).coerceAtLeast(0))
                ?: 0,
            explanation = doc.getString("explanation").orEmpty(),
            translation = doc.getString("translation").orEmpty(),
            part = part,
            imageUrl = doc.getString("imageUrl").orEmpty(),
            audioUrl = doc.getString("audioUrl").orEmpty(),
            hideOptions = hideOptions
        )
    }

    suspend fun saveDraft(uid: String?): Result<Unit> {
        if (uid.isNullOrBlank()) return Result.success(Unit)
        if (PracticeSession.questions.isEmpty()) return Result.success(Unit)
        return try {
            val answers = PracticeSession.questions
                .mapNotNull { q -> q.userAnswerIndex?.let { q.number.toString() to it } }
                .toMap()
            val flagged = PracticeSession.questions.filter { it.flagged }.map { it.number }
            db.collection(FirestoreCollections.EXAM_DRAFTS)
                .document(PracticeSession.draftDocId(uid))
                .set(
                    mapOf(
                        "uid" to uid,
                        "setId" to PracticeSession.setId,
                        "subExamId" to PracticeSession.subExamId,
                        "examId" to PracticeSession.currentExamId,
                        "answers" to answers,
                        "flagged" to flagged,
                        "answeredCount" to PracticeSession.questions.count { it.isAnswered },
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

    suspend fun loadDraft(uid: String?, setId: String, subExamId: String): Result<Pair<Map<Int, Int>, Set<Int>>> {
        if (uid.isNullOrBlank()) return Result.success(emptyMap<Int, Int>() to emptySet())
        return try {
            val docId = "${uid}_${setId}_${subExamId.ifBlank { "_" }}"
            val doc = db.collection(FirestoreCollections.EXAM_DRAFTS).document(docId).get().await()
            if (!doc.exists()) return Result.success(emptyMap<Int, Int>() to emptySet())
            val answersRaw = doc.get("answers") as? Map<*, *> ?: emptyMap<Any, Any>()
            val answers = answersRaw.mapNotNull { (k, v) ->
                val num = k.toString().toIntOrNull() ?: return@mapNotNull null
                val idx = (v as? Number)?.toInt() ?: return@mapNotNull null
                num to idx
            }.toMap()
            val flagged = (doc.get("flagged") as? List<*>)
                ?.mapNotNull { (it as? Number)?.toInt() }
                ?.toSet()
                .orEmpty()
            Result.success(answers to flagged)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun clearDraft(uid: String?, setId: String, subExamId: String): Result<Unit> {
        if (uid.isNullOrBlank()) return Result.success(Unit)
        return try {
            val docId = "${uid}_${setId}_${subExamId.ifBlank { "_" }}"
            db.collection(FirestoreCollections.EXAM_DRAFTS).document(docId).delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun formatExamMeta(
        questionCount: Int,
        durationMinutes: Int,
        skillType: ExamSkillType = ExamSkillType.FULL
    ): String {
        val q = questionCount.coerceAtLeast(0)
        val m = durationMinutes.coerceAtLeast(0)
        val skillLabel = when (skillType) {
            ExamSkillType.LISTENING -> "Listening"
            ExamSkillType.READING -> "Reading"
            ExamSkillType.FULL -> "Listening + Reading"
        }
        return when {
            q == 0 && m == 0 -> "Chưa có câu hỏi"
            m == 0 -> "$q câu • $skillLabel"
            else -> "$q câu - $m phút • $skillLabel"
        }
    }

    fun estimateDurationMinutes(questionCount: Int): Int {
        if (questionCount <= 0) return 0
        // ~36 giây/câu theo nhịp TOEIC, tối thiểu 1 phút
        return (questionCount * 0.6).toInt().coerceAtLeast(1)
    }

    private suspend fun applyAttemptStatus(
        setId: String,
        uid: String?,
        subs: List<PracticeSubExam>
    ): List<PracticeSubExam> {
        if (uid.isNullOrBlank() || subs.isEmpty()) return subs
        val docs = try {
            db.collection(FirestoreCollections.EXAM_ATTEMPTS)
                .whereEqualTo("uid", uid)
                .get()
                .await()
                .documents
        } catch (_: Exception) {
            return subs
        }
        return subs.map { sub ->
            val matched = docs.filter { doc ->
                if (doc.getString("type") == "LISTENING") return@filter false
                val docSet = doc.getString("setId").orEmpty()
                val docSub = doc.getString("subExamId").orEmpty()
                val docExam = doc.getString("examId").orEmpty()
                val sameSet = docSet == setId || docExam == setId || docExam.startsWith("$setId:")
                if (!sameSet) return@filter false
                when {
                    sub.subExamId.isBlank() -> docSub.isBlank() || docExam == setId
                    else -> docSub == sub.subExamId || docExam == "$setId:${sub.subExamId}"
                }
            }
            if (matched.isEmpty()) return@map sub
            val best = matched.maxBy { (it.get("score") as? Number)?.toInt() ?: 0 }
            sub.copy(
                status = ExamStatus.DONE,
                answeredCount = (best.get("answeredCount") as? Number)?.toInt() ?: sub.questionCount,
                score = (best.get("score") as? Number)?.toInt() ?: 0
            )
        }
    }

    // Nộp bài, chấm điểm tự động và lưu vào `exam_attempts` (kèm đáp án + giải thích từng câu)
    suspend fun submitAttempt(
        uid: String?,
        setId: String,
        subExamId: String,
        examTitle: String,
        questions: List<PracticeQuestion>,
        timeText: String = PracticeSession.result.timeText
    ): Result<ExamAttemptResult> {
        val total = questions.size.coerceAtLeast(1)
        val answered = questions.count { it.isAnswered }
        val correct = questions.count {
            it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex
        }
        val wrong = questions.count {
            it.userAnswerIndex != null && it.userAnswerIndex != it.correctIndex
        }
        val skipped = questions.count { !it.isAnswered }
        val toeicScore = ((correct.toDouble() / total) * 990).toInt().coerceIn(0, 990)
        val skillType = PracticeSession.resolveSkillType().let { stored ->
            if (stored != ExamSkillType.FULL) stored
            else ExamSkillType.inferFromParts(questions.map { it.part })
        }
        val listeningQs = questions.filter { it.part in 1..4 }
        val readingQs = questions.filter { it.part in 5..7 }
        val listeningCorrect = listeningQs.count {
            it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex
        }
        val readingCorrect = readingQs.count {
            it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex
        }
        val examKey = if (subExamId.isBlank()) setId else "$setId:$subExamId"
        val questionMaps = questions.map { questionToAttemptMap(it) }

        if (uid.isNullOrBlank() || setId.isBlank()) {
            return Result.success(ExamAttemptResult(examKey, correct, total, toeicScore))
        }

        return try {
            val now = Timestamp.now()
            val ref = db.collection(FirestoreCollections.EXAM_ATTEMPTS)
                .add(
                    mapOf(
                        "uid" to uid,
                        "setId" to setId,
                        "subExamId" to subExamId,
                        "examId" to examKey,
                        "examTitle" to examTitle,
                        "type" to "TOEIC",
                        "skillType" to skillType.value,
                        "submitted" to true,
                        "answeredCount" to answered,
                        "correctCount" to correct,
                        "wrongCount" to wrong,
                        "skippedCount" to skipped,
                        "totalCount" to total,
                        "listening" to listeningCorrect,
                        "listeningTotal" to listeningQs.size,
                        "reading" to readingCorrect,
                        "readingTotal" to readingQs.size,
                        "timeText" to timeText,
                        "score" to toeicScore,
                        "questions" to questionMaps,
                        "createdAt" to now
                    )
                )
                .await()
            runCatching {
                db.collection(FirestoreCollections.TOEIC_EXAMS).document(setId)
                    .update(
                        mapOf(
                            ExamSetUiModel.FIELD_ATTEMPT_COUNT to FieldValue.increment(1),
                            ExamSetUiModel.FIELD_UPDATED_AT to now
                        )
                    )
                    .await()
            }
            Result.success(
                ExamAttemptResult(
                    examId = examKey,
                    correctCount = correct,
                    totalCount = total,
                    score = toeicScore,
                    attemptId = ref.id
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Tải bài nộp (ưu tiên attemptId) để xem lại đáp án + giải thích. */
    suspend fun loadAttemptReview(
        uid: String?,
        setId: String,
        subExamId: String,
        attemptId: String = ""
    ): Result<ExamAttemptReview?> {
        if (uid.isNullOrBlank()) return Result.success(null)
        return try {
            val doc = if (attemptId.isNotBlank()) {
                db.collection(FirestoreCollections.EXAM_ATTEMPTS).document(attemptId).get().await()
                    .takeIf { it.exists() && it.getString("uid") == uid }
            } else {
                val docs = db.collection(FirestoreCollections.EXAM_ATTEMPTS)
                    .whereEqualTo("uid", uid)
                    .get()
                    .await()
                    .documents
                docs.filter { snap ->
                    if (snap.getString("type") == "LISTENING") return@filter false
                    if (snap.get("submitted") == false) return@filter false
                    val docSet = snap.getString("setId").orEmpty()
                    val docSub = snap.getString("subExamId").orEmpty()
                    val docExam = snap.getString("examId").orEmpty()
                    val sameSet = docSet == setId || docExam == setId || docExam.startsWith("$setId:")
                    if (!sameSet) return@filter false
                    when {
                        subExamId.isBlank() -> docSub.isBlank() || docExam == setId
                        else -> docSub == subExamId || docExam == "$setId:$subExamId"
                    }
                }.maxByOrNull { snap ->
                    snap.getTimestamp("createdAt")?.toDate()?.time ?: 0L
                }
            } ?: return Result.success(null)

            val questions = (doc.get("questions") as? List<*>)
                ?.mapNotNull { raw ->
                    val map = raw as? Map<*, *> ?: return@mapNotNull null
                    mapAttemptQuestion(map)
                }
                .orEmpty()
            if (questions.isEmpty()) return Result.success(null)

            Result.success(
                ExamAttemptReview(
                    attemptId = doc.id,
                    setId = doc.getString("setId").orEmpty().ifBlank { setId },
                    subExamId = doc.getString("subExamId").orEmpty().ifBlank { subExamId },
                    examId = doc.getString("examId").orEmpty(),
                    examTitle = doc.getString("examTitle").orEmpty(),
                    score = (doc.get("score") as? Number)?.toInt() ?: 0,
                    correctCount = (doc.get("correctCount") as? Number)?.toInt()
                        ?: questions.count {
                            it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex
                        },
                    wrongCount = (doc.get("wrongCount") as? Number)?.toInt()
                        ?: questions.count {
                            it.userAnswerIndex != null && it.userAnswerIndex != it.correctIndex
                        },
                    skippedCount = (doc.get("skippedCount") as? Number)?.toInt()
                        ?: questions.count { !it.isAnswered },
                    totalCount = (doc.get("totalCount") as? Number)?.toInt()
                        ?: questions.size,
                    listening = (doc.get("listening") as? Number)?.toInt() ?: 0,
                    listeningTotal = (doc.get("listeningTotal") as? Number)?.toInt() ?: 0,
                    reading = (doc.get("reading") as? Number)?.toInt() ?: 0,
                    readingTotal = (doc.get("readingTotal") as? Number)?.toInt() ?: 0,
                    timeText = doc.getString("timeText").orEmpty().ifBlank { "0:00" },
                    skillType = ExamSkillType.fromValue(doc.getString("skillType")).let { stored ->
                        if (stored != ExamSkillType.FULL) stored
                        else ExamSkillType.inferFromParts(questions.map { it.part })
                    },
                    questions = questions
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun questionToAttemptMap(q: PracticeQuestion): Map<String, Any> {
        return mapOf(
            "number" to q.number,
            "tag" to q.tag,
            "stem" to q.stem,
            "options" to q.options,
            "correctIndex" to q.correctIndex,
            "explanation" to q.explanation,
            "translation" to q.translation,
            "part" to q.part,
            "imageUrl" to q.imageUrl,
            "audioUrl" to q.audioUrl,
            "hideOptions" to q.hideOptions,
            "userAnswerIndex" to (q.userAnswerIndex ?: -1),
            "flagged" to q.flagged
        )
    }

    private fun mapAttemptQuestion(raw: Map<*, *>): PracticeQuestion? {
        val options = (raw["options"] as? List<*>)?.map { it?.toString().orEmpty() }.orEmpty()
        if (options.isEmpty() && raw["stem"] == null) return null
        val number = (raw["number"] as? Number)?.toInt() ?: return null
        val part = (raw["part"] as? Number)?.toInt()?.coerceIn(1, 7) ?: 5
        val userRaw = (raw["userAnswerIndex"] as? Number)?.toInt()
        val userAnswer = if (userRaw == null || userRaw < 0) null else userRaw
        return PracticeQuestion(
            number = number,
            tag = raw["tag"]?.toString().orEmpty().ifBlank { "Part $part" },
            stem = raw["stem"]?.toString().orEmpty(),
            options = options,
            correctIndex = (raw["correctIndex"] as? Number)?.toInt()
                ?.coerceIn(0, (options.size - 1).coerceAtLeast(0))
                ?: 0,
            explanation = raw["explanation"]?.toString().orEmpty(),
            translation = raw["translation"]?.toString().orEmpty(),
            part = part,
            imageUrl = raw["imageUrl"]?.toString().orEmpty(),
            audioUrl = raw["audioUrl"]?.toString().orEmpty(),
            hideOptions = raw["hideOptions"] as? Boolean ?: false,
            userAnswerIndex = userAnswer,
            flagged = raw["flagged"] as? Boolean ?: false
        )
    }

    // Đánh dấu / bỏ đánh dấu câu hỏi khó vào `user_bookmarks`
    suspend fun setBookmark(
        uid: String?,
        examId: String,
        question: PracticeQuestion,
        bookmarked: Boolean
    ): Result<Unit> {
        if (uid.isNullOrBlank()) return Result.success(Unit)
        val docId = "${uid}_${examId}_${question.number}"
        val ref = db.collection(FirestoreCollections.USER_BOOKMARKS).document(docId)
        return try {
            if (bookmarked) {
                ref.set(
                    mapOf(
                        "uid" to uid,
                        "examId" to examId,
                        "number" to question.number,
                        "tag" to question.tag,
                        "stem" to question.stem,
                        "options" to question.options,
                        "correctIndex" to question.correctIndex,
                        "explanation" to question.explanation,
                        "translation" to question.translation,
                        "part" to question.part,
                        "createdAt" to Timestamp.now()
                    ),
                    SetOptions.merge()
                ).await()
            } else {
                ref.delete().await()
            }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeBookmarks(
        uid: String?,
        onUpdate: (List<PracticeQuestion>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration? {
        if (uid.isNullOrBlank()) return null
        return db.collection(FirestoreCollections.USER_BOOKMARKS)
            .whereEqualTo("uid", uid)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().map { doc ->
                    val options = (doc.get("options") as? List<*>)
                        ?.mapNotNull { it as? String }
                        .orEmpty()
                    PracticeQuestion(
                        number = (doc.get("number") as? Number)?.toInt() ?: 1,
                        tag = doc.getString("tag") ?: "Part 5",
                        stem = doc.getString("stem").orEmpty(),
                        options = options,
                        correctIndex = (doc.get("correctIndex") as? Number)?.toInt() ?: 0,
                        explanation = doc.getString("explanation").orEmpty(),
                        translation = doc.getString("translation").orEmpty(),
                        part = (doc.get("part") as? Number)?.toInt() ?: 5,
                        flagged = true
                    )
                }.sortedBy { it.number }
                onUpdate(list)
            }
    }

    // Lưu từ vựng trực tiếp từ câu hỏi vào kho từ vựng cá nhân (`custom_topics/{topicId}/words`)
    suspend fun saveWordToVocab(uid: String?, savedWord: SavedWord): Result<Unit> {
        if (uid.isNullOrBlank()) return Result.success(Unit)
        return try {
            val topicId = "${uid}_${savedWord.topic.lowercase().replace(Regex("[^a-z0-9]+"), "_")}"
            val topicRef = db.collection(FirestoreCollections.CUSTOM_TOPICS).document(topicId)
            val now = Timestamp.now()

            val wordId = savedWord.word.lowercase().replace(Regex("[^a-z0-9]+"), "_")
            val wordRef = topicRef.collection(FirestoreCollections.WORDS).document(wordId)
            val alreadyExists = wordRef.get().await().exists()

            val topicData = mutableMapOf<String, Any>(
                "uid" to uid,
                "name" to savedWord.topic,
                "title" to savedWord.topic,
                "updatedAt" to now
            )
            if (!alreadyExists) {
                topicData["wordCount"] = FieldValue.increment(1)
            }
            topicRef.set(topicData, SetOptions.merge()).await()

            wordRef.set(
                mapOf(
                    "word" to savedWord.word,
                    "phonetic" to savedWord.phonetic,
                    "meaning" to savedWord.wordType,
                    "wordType" to savedWord.wordType,
                    "example" to "",
                    "fromQuestion" to savedWord.fromQuestion,
                    "isLearned" to false,
                    "srsLevel" to 0,
                    "addedAt" to now
                ),
                SetOptions.merge()
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun defaultParts(): List<PracticePart> = listOf(
        PracticePart(1, "Part 1: Mô tả tranh", 0, 6, "practice_part_1"),
        PracticePart(2, "Part 2: Hỏi - Đáp", 0, 25, "practice_part_2"),
        PracticePart(3, "Part 3: Hội thoại ngắn", 0, 39, "practice_part_3"),
        PracticePart(4, "Part 4: Bài nói ngắn", 0, 30, "practice_part_4"),
        PracticePart(5, "Part 5: Hoàn thành câu", 0, 30, "practice_part_5"),
        PracticePart(6, "Part 6: Hoàn thành đoạn văn", 0, 16, "practice_part_6"),
        PracticePart(7, "Part 7: Đọc hiểu", 0, 54, "practice_part_7")
    )
}
