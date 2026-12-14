package com.example.auraenglish.admin.data

enum class AdminCourseSkill(val label: String) {
    ALL("Tất cả"),
    VOCAB("Từ vựng"),
    GRAMMAR("Ngữ pháp"),
    LISTEN("Luyện nghe")
}

data class AdminCourseUiModel(
    val id: String,
    val title: String,
    val skill: AdminCourseSkill,
    val cefrLevel: String,
    val metaStats: String,
    val isPublished: Boolean,
    val itemCount: Int = 0
) {
    val skillTag: String get() = "${skill.label} • $cefrLevel"
}

data class AdminCourseWordItem(
    val id: String,
    val word: String,
    val phonetic: String,
    val posTag: String,
    val meaning: String,
    val example: String,
    val emoji: String = "📘"
)

data class AdminGrammarQuestionItem(
    val id: String,
    val order: Int,
    val content: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanationRule: String,
    val explanationExample: String
)

data class PublishedVocabCourseSummary(
    val id: String,
    val title: String,
    val cefrLevel: String,
    val wordCount: Int,
    val learnedCount: Int
)
