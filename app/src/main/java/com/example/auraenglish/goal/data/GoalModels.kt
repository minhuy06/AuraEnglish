package com.example.auraenglish.goal.data

enum class QuestionType {
    GRAMMAR,
    VOCAB,
    READING,
    LISTENING
}

data class GoalItem(
    val id: String,
    val letter: String,
    val title: String,
    val description: String,
    val letterColorRes: Int,
    var isSelected: Boolean = false
)

data class AssessmentGoalInput(
    val goalId: String = "daily",
    val targetScore: Int = 650,
    val dailyGoalMinutes: Int = 15
)

data class RecommendedLesson(
    val title: String = "",
    val skill: QuestionType = QuestionType.LISTENING,
    val cefrLevel: String = "B1",
    val goalTag: String = "general",
    val priorityScore: Int = 0
)

data class AssessmentQuestion(
    val id: Int = 0,
    val docId: String = "",
    val number: Int = 0,
    val type: QuestionType = QuestionType.GRAMMAR,
    val cefrLevel: String = "B1",
    val question: String = "",
    val passage: String? = null,
    val audioResName: String? = null,
    val audioScript: String? = null,
    val options: List<String> = emptyList(),
    val correctIndex: Int = 0,
    var selectedOptionIndex: Int? = null
)

data class AssessmentResultSummary(
    val totalQuestions: Int = 20,
    val correctCount: Int = 0,
    val wrongCount: Int = 0,
    val skippedCount: Int = 0,
    val score: Int = 0,
    val cefrCode: String = "A1",
    val level: String = "A1 - Sơ cấp",
    val vocabScore: Int = 0,
    val grammarScore: Int = 0,
    val listeningScore: Int = 0,
    val readingScore: Int = 0,
    val targetGoal: String = "daily",
    val targetScore: Int = 650,
    val dailyGoalMinutes: Int = 15,
    val recommendedRoadmap: String = "Giao tiếp hàng ngày",
    val recommendedDuration: String = "Bắt đầu từ A1 · 8 tuần",
    val strengthText: String = "",
    val improveText: String = "",
    val recommendedLessons: List<RecommendedLesson> = emptyList(),
    val completedAtMillis: Long = System.currentTimeMillis()
)

object PlacementSeedData {
    val defaultQuestions: List<AssessmentQuestion> = listOf(
        // Ngữ pháp (5 câu)
        AssessmentQuestion(
            id = 1,
            docId = "q01",
            number = 1,
            type = QuestionType.GRAMMAR,
            cefrLevel = "A2",
            question = "You ___ wear a helmet when riding a motorbike in Vietnam.",
            options = listOf("must", "might", "could", "would"),
            correctIndex = 0
        ),
        AssessmentQuestion(
            id = 2,
            docId = "q02",
            number = 2,
            type = QuestionType.GRAMMAR,
            cefrLevel = "B1",
            question = "She has worked at this company ___ 2021.",
            options = listOf("for", "since", "during", "from"),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 3,
            docId = "q03",
            number = 3,
            type = QuestionType.GRAMMAR,
            cefrLevel = "B1",
            question = "The quarterly report ___ by the marketing team yesterday.",
            options = listOf("prepared", "was prepared", "is preparing", "has prepared"),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 4,
            docId = "q04",
            number = 4,
            type = QuestionType.GRAMMAR,
            cefrLevel = "B1",
            question = "Mr. Minh is the manager ___ approved our new project proposal.",
            options = listOf("which", "whom", "who", "whose"),
            correctIndex = 2
        ),
        AssessmentQuestion(
            id = 5,
            docId = "q05",
            number = 5,
            type = QuestionType.GRAMMAR,
            cefrLevel = "B2",
            question = "If I ___ more time, I would travel around the world.",
            options = listOf("have", "had", "will have", "would have"),
            correctIndex = 1
        ),

        // Từ vựng (5 câu)
        AssessmentQuestion(
            id = 6,
            docId = "q06",
            number = 6,
            type = QuestionType.VOCAB,
            cefrLevel = "A2",
            question = "The company is looking for a candidate with excellent communication ___.",
            options = listOf("skills", "tools", "habits", "methods"),
            correctIndex = 0
        ),
        AssessmentQuestion(
            id = 7,
            docId = "q07",
            number = 7,
            type = QuestionType.VOCAB,
            cefrLevel = "A2",
            question = "Please submit the financial report before the upcoming ___.",
            options = listOf("meeting", "deadline", "budget", "office"),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 8,
            docId = "q08",
            number = 8,
            type = QuestionType.VOCAB,
            cefrLevel = "B1",
            question = "We need to ___ our strategy to reach more customers this quarter.",
            options = listOf("refuse", "cancel", "adjust", "postpone"),
            correctIndex = 2
        ),
        AssessmentQuestion(
            id = 9,
            docId = "q09",
            number = 9,
            type = QuestionType.VOCAB,
            cefrLevel = "B1",
            question = "The manager offered an apology for the unexpected ___ in delivery.",
            options = listOf("slow", "wait", "hold", "delay"),
            correctIndex = 3
        ),
        AssessmentQuestion(
            id = 10,
            docId = "q10",
            number = 10,
            type = QuestionType.VOCAB,
            cefrLevel = "B1",
            question = "All employees are entitled to 14 days of paid annual ___.",
            options = listOf("vacation", "rest", "leave", "stop"),
            correctIndex = 2
        ),

        // Đọc hiểu (5 câu)
        AssessmentQuestion(
            id = 11,
            docId = "q11",
            number = 11,
            type = QuestionType.READING,
            cefrLevel = "A2",
            passage = "Emma studies English every evening because she wants to work abroad.",
            question = "Why does Emma study English?",
            options = listOf(
                "To meet her friends",
                "To work abroad",
                "To watch television",
                "To learn mathematics"
            ),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 12,
            docId = "q12",
            number = 12,
            type = QuestionType.READING,
            cefrLevel = "B1",
            passage = "Dear Team, please be reminded that our office will undergo system maintenance this Saturday from 9 AM to 3 PM. Network services will be temporarily unavailable.",
            question = "What is the main purpose of this email?",
            options = listOf(
                "To reschedule a meeting",
                "To introduce a new employee",
                "To announce office maintenance",
                "To celebrate a company anniversary"
            ),
            correctIndex = 2
        ),
        AssessmentQuestion(
            id = 13,
            docId = "q13",
            number = 13,
            type = QuestionType.READING,
            cefrLevel = "B1",
            passage = "Dear Team, please be reminded that our office will undergo system maintenance this Saturday from 9 AM to 3 PM. Network services will be temporarily unavailable.",
            question = "When will the network be unavailable?",
            options = listOf(
                "Friday all day",
                "Sunday morning",
                "Next Monday afternoon",
                "Saturday 9 AM to 3 PM"
            ),
            correctIndex = 3
        ),
        AssessmentQuestion(
            id = 14,
            docId = "q14",
            number = 14,
            type = QuestionType.READING,
            cefrLevel = "B1",
            passage = "Welcome to the Digital Marketing Workshop. All attendees are kindly requested to bring their laptops and install the required software before 8:30 AM.",
            question = "What is requested of all attendees?",
            options = listOf(
                "Pay the entrance fee in cash",
                "Bring laptops with required software",
                "Submit a printed presentation",
                "Arrive after 9:00 AM"
            ),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 15,
            docId = "q15",
            number = 15,
            type = QuestionType.READING,
            cefrLevel = "B2",
            passage = "The library will close early on Friday because of a staff meeting. Visitors can return books at the front desk until 4 PM. Online renewals remain available all day.",
            question = "What can visitors still do after the library closes?",
            options = listOf(
                "Borrow new books",
                "Renew books online",
                "Join the staff meeting",
                "Return books at 6 PM"
            ),
            correctIndex = 1
        ),

        // Nghe (5 câu)
        AssessmentQuestion(
            id = 16,
            docId = "q16",
            number = 16,
            type = QuestionType.LISTENING,
            cefrLevel = "A2",
            audioResName = "nghe_a2_1",
            audioScript = "The morning flight to Da Nang departs at 8:30.",
            question = "What time does the flight depart?",
            options = listOf("At 9:45", "At 8:30", "Tomorrow afternoon", "In terminal 2"),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 17,
            docId = "q17",
            number = 17,
            type = QuestionType.LISTENING,
            cefrLevel = "A2",
            audioResName = "nghe_a2_2",
            audioScript = "Please meet the client in meeting room B on the third floor.",
            question = "Where should they meet the client?",
            options = listOf("At the cafeteria", "In the lobby", "In meeting room B", "At the airport"),
            correctIndex = 2
        ),
        AssessmentQuestion(
            id = 18,
            docId = "q18",
            number = 18,
            type = QuestionType.LISTENING,
            cefrLevel = "B1",
            audioResName = "nghe_b1_1",
            audioScript = "I'm sorry I missed your call. I was in a workshop until noon.",
            question = "Why did the speaker miss the call?",
            options = listOf(
                "The phone was broken",
                "The speaker was in a workshop",
                "The speaker was on a flight",
                "The call came at night"
            ),
            correctIndex = 1
        ),
        AssessmentQuestion(
            id = 19,
            docId = "q19",
            number = 19,
            type = QuestionType.LISTENING,
            cefrLevel = "B1",
            audioResName = "nghe_b1_2",
            audioScript = "The workshop fee is 250,000 dong and includes lunch.",
            question = "How much is the fee?",
            options = listOf("25,000 dong", "200,000 dong", "250,000 dong", "500,000 dong"),
            correctIndex = 2
        ),
        AssessmentQuestion(
            id = 20,
            docId = "q20",
            number = 20,
            type = QuestionType.LISTENING,
            cefrLevel = "B2",
            audioResName = "nghe_b2",
            audioScript = "We have finished the report, but the manager wants the charts updated before Friday.",
            question = "What should the team do next?",
            options = listOf(
                "Send the report today",
                "Cancel the meeting",
                "Write a new report",
                "Update the charts before Friday"
            ),
            correctIndex = 3
        )
    )
}

object AssessmentSessionStore {

    var selectedGoalId: String = "daily"
    var targetScore: Int = 650
    var dailyGoalMinutes: Int = 15

    var questions: List<AssessmentQuestion> = PlacementSeedData.defaultQuestions
    val userAnswers: MutableMap<Int, Int> = mutableMapOf()
    var latestResultSummary: AssessmentResultSummary? = null

    fun resetSession() {
        userAnswers.clear()
        latestResultSummary = null
    }

    fun getResultSummary(): AssessmentResultSummary {
        return latestResultSummary ?: AssessmentEvaluator.evaluate(
            questions = questions,
            userAnswers = userAnswers,
            goalInput = AssessmentGoalInput(
                goalId = selectedGoalId,
                targetScore = targetScore,
                dailyGoalMinutes = dailyGoalMinutes
            )
        )
    }
}
