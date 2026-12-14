package com.example.auraenglish.practice.data

import com.example.auraenglish.admin.data.ExamSkillType

// Trạng thái đề / filter chip.
enum class ExamStatus { ALL, TODO, DOING, DONE }

// Model 1 đề TOEIC (list + overview).
data class PracticeExam(
    val id: String,
    val index: String,
    val title: String,
    val meta: String = "",
    val durationMinutes: Int = 0,
    var status: ExamStatus,
    var answeredCount: Int = 0,
    var score: Int = 0,
    val parts: List<PracticePart>,
    val skillType: ExamSkillType = ExamSkillType.FULL
)

// 1 Part trong đề
data class PracticePart(
    val number: Int,
    val title: String,
    val done: Int,
    val total: Int,
    val colorResName: String
)

// 1 câu hỏi (Part 1–7).
data class PracticeQuestion(
    val number: Int,
    val tag: String,
    val stem: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val translation: String = "",
    val part: Int = 5,
    val imageUrl: String = "",
    val audioUrl: String = "",
    /** Part 1–2: chỉ hiện A/B/C/D khi làm bài; đáp án đầy đủ vẫn lưu trong options để chấm/xem lại. */
    val hideOptions: Boolean = false,
    var userAnswerIndex: Int? = null,
    var flagged: Boolean = false
) {
    val isAnswered: Boolean get() = userAnswerIndex != null
}

// Từ đã lưu khi bôi đen trên stem.
data class SavedWord(
    val word: String,
    val fromQuestion: Int,
    val topic: String = "Từ vựng công sở",
    val phonetic: String = "",
    val wordType: String = "",
    val addedAt: Long = System.currentTimeMillis()
)

data class PracticeResultSummary(
    val score: Int = 0,
    val correct: Int = 0,
    val wrong: Int = 0,
    val skipped: Int = 0,
    val total: Int = 0,
    val listening: Int = 0,
    val listeningTotal: Int = 0,
    val reading: Int = 0,
    val readingTotal: Int = 0,
    val timeText: String = "00:00",
    val partResults: List<Pair<Int, Int>> = emptyList(),
    val skillType: ExamSkillType = ExamSkillType.FULL
)

/**
 * Phiên làm bài hiện tại — dữ liệu lấy từ kho đề Firestore, không dùng đề mẫu cứng.
 */
data class PracticeSubExam(
    val setId: String,
    val subExamId: String,
    val title: String,
    val questionCount: Int,
    val durationMinutes: Int,
    val meta: String,
    val skillType: ExamSkillType = ExamSkillType.FULL,
    var status: ExamStatus = ExamStatus.TODO,
    var answeredCount: Int = 0,
    var score: Int = 0
)

object PracticeSession {

    const val EXTRA_EXAM_ID = "extra_exam_id"
    const val EXTRA_SET_ID = "extra_set_id"
    const val EXTRA_SUB_EXAM_ID = "extra_sub_exam_id"
    const val EXTRA_ATTEMPT_ID = "extra_attempt_id"
    const val EXTRA_QUESTION_NUMBER = "extra_question_number"
    const val EXTRA_PART_NUMBER = "extra_part_number"

    var currentExamId: String = ""
    var setId: String = ""
    var subExamId: String = ""
    var exam: PracticeExam? = null
    var questions: MutableList<PracticeQuestion> = mutableListOf()
    var activePart: Int = 5
    var result: PracticeResultSummary = PracticeResultSummary()
    var startedAtMs: Long = 0L
    var skillType: ExamSkillType = ExamSkillType.FULL

    /** Toàn bộ câu theo thứ tự làm bài (không lọc theo Part). */
    fun allQuestionsInOrder(): List<PracticeQuestion> = questions.toList()

    fun draftDocId(uid: String): String {
        val sid = setId.ifBlank { currentExamId }
        val sub = subExamId.ifBlank { "_" }
        return "${uid}_${sid}_${sub}"
    }

    private val _savedWords = linkedMapOf<String, SavedWord>()
    val savedWords: List<SavedWord> get() = _savedWords.values.toList().asReversed()

    private val _topics = linkedSetOf("Từ vựng công sở", "Ngữ pháp TOEIC", "Luyện đề ngữ pháp")
    val topics: List<String> get() = _topics.toList()

    fun clear() {
        questions = mutableListOf()
        result = PracticeResultSummary()
        startedAtMs = 0L
        setId = ""
        subExamId = ""
        skillType = ExamSkillType.FULL
    }

    fun bindExam(
        practiceExam: PracticeExam,
        loaded: List<PracticeQuestion>,
        examSetId: String = "",
        examSubId: String = ""
    ) {
        exam = practiceExam
        currentExamId = practiceExam.id
        setId = examSetId.ifBlank { practiceExam.id }
        subExamId = examSubId
        skillType = practiceExam.skillType
        questions = loaded.map { it.copy() }.toMutableList()
        result = PracticeResultSummary(skillType = skillType)
        if (startedAtMs == 0L) startedAtMs = System.currentTimeMillis()
    }

    fun resolveSkillType(): ExamSkillType {
        val stored = exam?.skillType ?: skillType
        if (stored != ExamSkillType.FULL) return stored
        return ExamSkillType.inferFromParts(questions.map { it.part })
    }

    fun questionsForPart(part: Int): List<PracticeQuestion> =
        questions.filter { it.part == part }

    fun activeQuestions(): List<PracticeQuestion> = allQuestionsInOrder()

    fun applyDraftAnswers(answers: Map<Int, Int>, flagged: Set<Int>) {
        questions.forEach { q ->
            answers[q.number]?.let { q.userAnswerIndex = it }
            q.flagged = q.number in flagged
        }
    }

    fun questionByNumber(number: Int): PracticeQuestion? =
        questions.firstOrNull { it.number == number }

    fun setAnswer(number: Int, optionIndex: Int) {
        questions.find { it.number == number }?.userAnswerIndex = optionIndex
    }

    fun toggleFlag(number: Int): Boolean {
        val q = questions.find { it.number == number } ?: return false
        q.flagged = !q.flagged
        return q.flagged
    }

    fun flaggedQuestions(filter: ExamStatus = ExamStatus.ALL): List<PracticeQuestion> {
        val flagged = questions.filter { it.flagged }
        return when (filter) {
            ExamStatus.TODO -> flagged.filter { !it.isAnswered }
            ExamStatus.DONE -> flagged.filter { it.isAnswered }
            else -> flagged
        }
    }

    fun buildResultSummary(): PracticeResultSummary {
        val total = questions.size.coerceAtLeast(1)
        val correct = questions.count { it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex }
        val wrong = questions.count { it.userAnswerIndex != null && it.userAnswerIndex != it.correctIndex }
        val skipped = questions.count { !it.isAnswered }
        val score = ((correct.toDouble() / total) * 990).toInt().coerceIn(0, 990)
        val listeningQs = questions.filter { it.part in 1..4 }
        val readingQs = questions.filter { it.part in 5..7 }
        val listeningCorrect = listeningQs.count {
            it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex
        }
        val readingCorrect = readingQs.count {
            it.userAnswerIndex != null && it.userAnswerIndex == it.correctIndex
        }
        val elapsed = if (startedAtMs > 0) System.currentTimeMillis() - startedAtMs else 0L
        val minutes = (elapsed / 60000).toInt()
        val seconds = ((elapsed % 60000) / 1000).toInt()
        val partResults = (1..7).map { part ->
            val qs = questionsForPart(part)
            val done = qs.count { it.isAnswered }
            done to qs.size
        }
        val summary = PracticeResultSummary(
            score = score,
            correct = correct,
            wrong = wrong,
            skipped = skipped,
            total = total,
            listening = listeningCorrect,
            listeningTotal = listeningQs.size,
            reading = readingCorrect,
            readingTotal = readingQs.size,
            timeText = "%d:%02d".format(minutes, seconds),
            partResults = partResults,
            skillType = resolveSkillType()
        )
        result = summary
        return summary
    }

    fun addTopic(raw: String): Boolean {
        val name = raw.trim().replace(Regex("\\s+"), " ")
        if (name.isEmpty()) return false
        val exists = _topics.any { it.equals(name, ignoreCase = true) }
        if (exists) return false
        _topics.add(name)
        return true
    }

    fun addWord(
        raw: String,
        fromQuestion: Int,
        topic: String = topics.first(),
        phonetic: String = "",
        wordType: String = ""
    ): SavedWord? {
        val word = raw.trim().replace(Regex("\\s+"), " ")
        if (word.isEmpty()) return null
        val key = word.lowercase()
        if (_savedWords.containsKey(key)) return null
        val topicName = topic.ifBlank { topics.first() }
        if (_topics.none { it.equals(topicName, ignoreCase = true) }) {
            _topics.add(topicName)
        }
        val saved = SavedWord(
            word = word,
            fromQuestion = fromQuestion,
            topic = topicName,
            phonetic = phonetic.trim(),
            wordType = wordType.trim()
        )
        _savedWords[key] = saved
        return saved
    }

    fun partsFromQuestions(questions: List<PracticeQuestion>): List<PracticePart> {
        val titles = listOf(
            "Part 1: Mô tả hình ảnh",
            "Part 2: Hỏi - đáp",
            "Part 3: Đoạn hội thoại",
            "Part 4: Bài nói ngắn",
            "Part 5: Hoàn thành câu",
            "Part 6: Hoàn thành đoạn văn",
            "Part 7: Đọc hiểu"
        )
        val colors = listOf(
            "practice_part1", "practice_part2", "practice_part3", "practice_part4",
            "practice_part5", "practice_part6", "practice_part7"
        )
        return (1..7).map { part ->
            val qs = questions.filter { it.part == part }
            val total = qs.size
            val done = qs.count { it.isAnswered }
            PracticePart(
                number = part,
                title = titles[part - 1],
                done = done,
                total = total.coerceAtLeast(if (total == 0) 0 else total),
                colorResName = colors[part - 1]
            )
        }
    }
}
