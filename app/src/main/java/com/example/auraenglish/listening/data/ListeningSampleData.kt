package com.example.auraenglish.listening.data

enum class ListenStatus { TODO, DOING, DONE }

data class ListeningExam(
    val id: String,
    val index: String,
    val title: String,
    val meta: String = "10 câu · Dictation",
    var status: ListenStatus = ListenStatus.TODO,
    var answeredCount: Int = 0,
    var correctCount: Int = 0,
    val questions: List<ListeningQuestion>,
    val cefrLevel: String = ""
)

data class ListeningQuestion(
    val number: Int,
    /** URL audio (https Storage hoặc path đã lưu trên Firestore). */
    val audioUrl: String = "",
    /** Fallback raw resource; 0 = không dùng. */
    val audioRes: Int = 0,
    val answerWords: List<String>,
    val answerText: String,
    var userAnswer: String = "",
    var submitted: Boolean = false,
    var wordResults: List<Boolean> = emptyList()
) {
    val blankPattern: String
        get() = answerWords.joinToString(" ") { word ->
            val letters = word.filter { it.isLetterOrDigit() }
            val stars = "*".repeat(letters.length.coerceAtLeast(1))
            val punct = word.filterNot { it.isLetterOrDigit() }
            stars + punct
        }
}

/**
 * Phiên nghe hiện tại + helper chấm dictation (không còn đề mẫu cứng).
 */
object ListeningSession {

    const val EXTRA_EXAM_ID = "extra_listen_exam_id"
    const val EXTRA_QUESTION = "extra_listen_question"

    var currentExam: ListeningExam? = null

    fun bind(exam: ListeningExam) {
        currentExam = exam
    }

    fun examById(id: String): ListeningExam? =
        currentExam?.takeIf { it.id == id }

    fun refreshProgress(exam: ListeningExam) {
        exam.answeredCount = exam.questions.count { it.submitted }
        exam.correctCount = exam.questions.count { q ->
            q.submitted && q.wordResults.isNotEmpty() && q.wordResults.all { it }
        }
        exam.status = when {
            exam.answeredCount == 0 -> ListenStatus.TODO
            exam.answeredCount >= exam.questions.size -> ListenStatus.DONE
            else -> ListenStatus.DOING
        }
    }

    fun checkAnswer(question: ListeningQuestion, input: String): List<Boolean> {
        val expected = question.answerWords.map { normalize(it) }
        val actual = tokenize(input).map { normalize(it) }
        return expected.mapIndexed { i, word ->
            actual.getOrNull(i) == word
        }
    }

    fun tokenize(text: String): List<String> =
        text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }

    private fun normalize(word: String): String =
        word.lowercase().filter { it.isLetterOrDigit() }
}
