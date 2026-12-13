package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.listening.data.ListeningSession
import com.google.firebase.Timestamp
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

class AdminListeningRepository {

    private val db = FirebaseProvider.db

    fun observeExams(
        onUpdate: (List<AdminListeningExam>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.LISTENING_EXAMS)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val exams = snap?.documents.orEmpty().map { doc ->
                    mapExam(doc.id, doc.data.orEmpty())
                }
                onUpdate(exams)
            }
    }

    fun observeExam(
        examId: String,
        onUpdate: (AdminListeningExam?) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.LISTENING_EXAMS)
            .document(examId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                if (snap == null || !snap.exists()) {
                    onUpdate(null)
                    return@addSnapshotListener
                }
                onUpdate(mapExam(snap.id, snap.data.orEmpty()))
            }
    }

    suspend fun createExam(title: String, questions: List<AdminListeningQuestion>): Result<String> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nhập tên bài nghe."))
        }
        return try {
            val numbered = renumber(questions)
            val ref = db.collection(FirestoreCollections.LISTENING_EXAMS)
                .add(examPayload(cleanTitle, numbered, includeCreatedAt = true))
                .await()
            Result.success(ref.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateTitle(examId: String, title: String): Result<Unit> {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) {
            return Result.failure(IllegalArgumentException("Nhập tên bài nghe."))
        }
        return try {
            db.collection(FirestoreCollections.LISTENING_EXAMS).document(examId)
                .update(
                    mapOf(
                        "title" to cleanTitle,
                        "updatedAt" to Timestamp.now()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun replaceQuestions(
        examId: String,
        title: String,
        questions: List<AdminListeningQuestion>
    ): Result<Unit> {
        return try {
            val numbered = renumber(questions)
            db.collection(FirestoreCollections.LISTENING_EXAMS).document(examId)
                .update(examPayload(title, numbered, includeCreatedAt = false))
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteExam(examId: String): Result<Unit> {
        return try {
            db.collection(FirestoreCollections.LISTENING_EXAMS).document(examId).delete().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun parseQuestions(raw: String): Result<List<AdminListeningQuestion>> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            return Result.failure(IllegalArgumentException("JSON đang trống."))
        }
        return try {
            val array = when {
                trimmed.startsWith("[") -> JSONArray(trimmed)
                trimmed.startsWith("{") -> {
                    val root = JSONObject(trimmed)
                    root.optJSONArray("questions")
                        ?: return Result.failure(
                            IllegalArgumentException("JSON cần mảng 'questions' hoặc là một mảng câu.")
                        )
                }
                else -> return Result.failure(IllegalArgumentException("JSON phải là object hoặc mảng."))
            }
            if (array.length() == 0) {
                return Result.failure(IllegalArgumentException("Chưa có câu nào trong JSON."))
            }
            val questions = mutableListOf<AdminListeningQuestion>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                    ?: return Result.failure(IllegalArgumentException("Câu ${i + 1} không phải object."))
                val answer = obj.optString("answerText").ifBlank { obj.optString("answer") }.trim()
                if (answer.isEmpty()) {
                    return Result.failure(IllegalArgumentException("Câu ${i + 1} thiếu answerText."))
                }
                questions += AdminListeningQuestion(
                    number = i + 1,
                    audioUrl = obj.optString("audioUrl").trim(),
                    answerText = answer
                )
            }
            Result.success(questions)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("JSON không hợp lệ: ${e.message}"))
        }
    }

    private fun examPayload(
        title: String,
        questions: List<AdminListeningQuestion>,
        includeCreatedAt: Boolean
    ): Map<String, Any> {
        val payload = mutableMapOf<String, Any>(
            "title" to title.trim(),
            "meta" to "${questions.size} câu • Chép chính tả",
            "questions" to questions.map { question ->
                mapOf(
                    "number" to question.number,
                    "audioUrl" to question.audioUrl,
                    "answerText" to question.answerText
                )
            },
            "updatedAt" to Timestamp.now()
        )
        if (includeCreatedAt) {
            payload["createdAt"] = Timestamp.now()
        }
        return payload
    }

    private fun renumber(questions: List<AdminListeningQuestion>): List<AdminListeningQuestion> {
        return questions.mapIndexed { index, question ->
            question.copy(
                number = index + 1,
                audioUrl = question.audioUrl.trim(),
                answerText = question.answerText.trim()
            )
        }.filter { it.answerText.isNotEmpty() }
    }

    private fun mapExam(id: String, data: Map<String, Any?>): AdminListeningExam {
        val rawQuestions = (data["questions"] as? List<*>)
            ?.mapNotNull { it as? Map<*, *> }
            .orEmpty()
        val questions = rawQuestions.mapIndexed { index, item ->
            val text = (item["answerText"] as? String ?: item["answer"] as? String ?: "").trim()
            val words = if (text.isNotEmpty()) {
                ListeningSession.tokenize(text)
            } else {
                emptyList()
            }
            AdminListeningQuestion(
                number = (item["number"] as? Number)?.toInt() ?: (index + 1),
                audioUrl = (item["audioUrl"] as? String)?.trim().orEmpty(),
                answerText = text.ifBlank { words.joinToString(" ") }
            )
        }
        return AdminListeningExam(
            id = id,
            title = (data["title"] as? String)?.trim().orEmpty().ifBlank { "Bài nghe" },
            questions = questions
        )
    }
}
