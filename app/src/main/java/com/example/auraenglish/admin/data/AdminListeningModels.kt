package com.example.auraenglish.admin.data

data class AdminListeningQuestion(
    val number: Int,
    val audioUrl: String,
    val answerText: String
)

data class AdminListeningExam(
    val id: String,
    val title: String,
    val questions: List<AdminListeningQuestion> = emptyList()
) {
    val meta: String
        get() = "${questions.size} câu • Chép chính tả"
}
