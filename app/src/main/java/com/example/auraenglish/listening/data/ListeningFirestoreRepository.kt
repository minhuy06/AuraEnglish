package com.example.auraenglish.listening.data

import com.example.auraenglish.R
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
                if (docs.isEmpty()) {
                    onUpdate(ListeningSampleData.exams)
                    return@addSnapshotListener
                }
                val exams = docs.mapIndexed { idx, doc ->
                    val rawQuestions = (doc.get("questions") as? List<*>)
                        ?.mapNotNull { it as? Map<*, *> }
                        .orEmpty()
                    val questions = rawQuestions.mapIndexed { qIdx, qMap ->
                        val text = (qMap["answerText"] as? String
                            ?: qMap["answer"] as? String
                            ?: "").trim()
                        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
                        ListeningQuestion(
                            number = (qMap["number"] as? Number)?.toInt() ?: (qIdx + 1),
                            audioRes = R.raw.listen_sample,
                            answerWords = words,
                            answerText = text
                        )
                    }
                    ListeningExam(
                        id = doc.id,
                        index = (idx + 1).toString().padStart(2, '0'),
                        title = doc.getString("title") ?: "Bài nghe ${idx + 1}",
                        meta = doc.getString("meta") ?: "${questions.size} câu • Chép chính tả",
                        questions = questions
                    )
                }
                onUpdate(exams)
            }
    }

    // So khớp văn bản & chấm điểm chép chính tả (bỏ qua hoa/thường, dấu câu và khoảng trắng thừa)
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
