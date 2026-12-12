package com.example.auraenglish.admin.data

import com.google.firebase.Timestamp

// 1 Đề thi con nằm trong Bộ đề (`toeic_exams/{setId}/exams/{subExamId}`)
data class SubExamItem(
    val id: String = "",
    val title: String = "",
    val durationMinutes: Int = 120,
    val questionCount: Int = 0,
    val createdAt: Long = 0L
) {
    companion object {
        fun fromMap(id: String, data: Map<String, Any?>): SubExamItem {
            return SubExamItem(
                id = id,
                title = data["title"] as? String ?: "",
                durationMinutes = (data["durationMinutes"] as? Number)?.toInt() ?: 120,
                questionCount = (data["questionCount"] as? Number)?.toInt() ?: 0,
                createdAt = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: 0L
            )
        }
    }
}

// 1 Câu hỏi nằm trong Đề thi con (`toeic_exams/{setId}/exams/{subExamId}/questions/{qId}`)
data class ExamQuestionItem(
    val id: String = "",
    val part: Int = 5,
    val order: Int = 1,
    val groupId: String = "",
    val content: String = "",
    val options: List<String> = emptyList(),
    val correctIndex: Int = 0,
    val explanation: String = "",
    val passage: String = "",
    val imageUrl: String = "",
    val audioUrl: String = "",
    val hideOptions: Boolean = false
) {
    val correctLetter: String
        get() = listOf("A", "B", "C", "D").getOrElse(correctIndex) { "A" }

    companion object {
        fun fromMap(id: String, data: Map<String, Any?>): ExamQuestionItem {
            val opts = (data["options"] as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val part = (data["part"] as? Number)?.toInt() ?: 5
            val hideOptions = data["hideOptions"] as? Boolean ?: (part in 1..2)
            return ExamQuestionItem(
                id = id,
                part = part,
                order = (data["order"] as? Number)?.toInt() ?: 1,
                groupId = data["groupId"] as? String ?: "",
                content = data["content"] as? String ?: "",
                options = opts,
                correctIndex = (data["correctIndex"] as? Number)?.toInt() ?: 0,
                explanation = data["explanation"] as? String ?: "",
                passage = data["passage"] as? String ?: "",
                imageUrl = data["imageUrl"] as? String ?: "",
                audioUrl = data["audioUrl"] as? String ?: "",
                hideOptions = hideOptions
            )
        }
    }
}
