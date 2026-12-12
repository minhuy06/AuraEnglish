package com.example.auraenglish.listening.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

// Repository Firestore cho phân hệ Nghe chép chính tả (`listening_exams`, `exam_attempts`)
class ListeningFirestoreRepository {

    private val db = FirebaseProvider.db

    fun observeListeningExams(
        onUpdate: (List<ListeningExam>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.LISTENING_EXAMS)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val docs = snap?.documents.orEmpty()
                val exams = docs.mapIndexed { idx, doc ->
                    mapExam(doc.id, doc.data.orEmpty(), idx)
                }
                onUpdate(exams)
            }
    }

    suspend fun loadExam(examId: String): Result<ListeningExam> {
        return try {
            val doc = db.collection(FirestoreCollections.LISTENING_EXAMS).document(examId).get().await()
            if (!doc.exists()) {
                return Result.failure(IllegalArgumentException("Không tìm thấy bài nghe."))
            }
            val exam = mapExam(doc.id, doc.data.orEmpty(), 0)
            if (exam.questions.isEmpty()) {
                return Result.failure(IllegalStateException("Bài nghe chưa có câu hỏi."))
            }
            ListeningSession.bind(exam)
            Result.success(exam)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun mapExam(id: String, data: Map<String, Any?>, idx: Int): ListeningExam {
        val rawQuestions = (data["questions"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()
        val questions = rawQuestions.mapIndexed { qIdx, qMap ->
            val text = (qMap["answerText"] as? String
                ?: qMap["answer"] as? String
                ?: "").trim()
            val words = if (text.isNotEmpty()) {
                ListeningSession.tokenize(text)
            } else {
                (qMap["answerWords"] as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            }
            ListeningQuestion(
                number = (qMap["number"] as? Number)?.toInt() ?: (qIdx + 1),
                audioUrl = (qMap["audioUrl"] as? String)?.trim().orEmpty(),
                audioRes = 0,
                answerWords = words,
                answerText = text.ifBlank { words.joinToString(" ") }
            )
        }
        return ListeningExam(
            id = id,
            index = (idx + 1).toString().padStart(2, '0'),
            title = data["title"] as? String ?: "Bài nghe ${idx + 1}",
            meta = data["meta"] as? String ?: "${questions.size} câu • Chép chính tả",
            questions = questions
        )
    }

    fun isDictationMatch(userInput: String, expectedAnswer: String): Boolean {
        val normUser = normalizeText(userInput)
        val normExpected = normalizeText(expectedAnswer)
        return normUser.isNotEmpty() && normUser == normExpected
    }

    private fun normalizeText(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9'\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    suspend fun saveListeningAttempt(
        uid: String?,
        examId: String,
        examTitle: String,
        correctCount: Int,
        totalCount: Int
    ): Result<Unit> {
        if (uid.isNullOrBlank()) return Result.success(Unit)
        return try {
            db.collection(FirestoreCollections.EXAM_ATTEMPTS)
                .add(
                    mapOf(
                        "uid" to uid,
                        "examId" to examId,
                        "examTitle" to examTitle,
                        "type" to "LISTENING",
                        "correctCount" to correctCount,
                        "totalCount" to totalCount,
                        "score" to ((correctCount.toDouble() / totalCount.coerceAtLeast(1)) * 100).toInt(),
                        "createdAt" to Timestamp.now()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
