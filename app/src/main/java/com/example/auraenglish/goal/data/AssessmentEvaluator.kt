package com.example.auraenglish.goal.data

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Bộ chấm điểm đánh giá năng lực đầu vào, quy đổi CEFR (A1-C2)
 * và xếp hạng độ ưu tiên lộ trình học dựa trên công thức chuẩn.
 */
object AssessmentEvaluator {

    private val cefrOrder = listOf("A1", "A2", "B1", "B2", "C1", "C2")

    data class LessonCandidate(
        val title: String,
        val skill: QuestionType,
        val cefrLevel: String,
        val goalTag: String
    )

    private val defaultLessonCatalog = listOf(
        LessonCandidate("Luyện nghe giao tiếp phản xạ", QuestionType.LISTENING, "A2", "daily"),
        LessonCandidate("Luyện nghe công sở & hội thoại", QuestionType.LISTENING, "B1", "daily"),
        LessonCandidate("Luyện nghe TOEIC Part 1-4", QuestionType.LISTENING, "B1", "toeic"),
        LessonCandidate("IELTS Listening Section 1-4", QuestionType.LISTENING, "B2", "ielts"),
        LessonCandidate("Từ vựng giao tiếp thông dụng", QuestionType.VOCAB, "A2", "daily"),
        LessonCandidate("Từ vựng công sở & TOEIC cốt lõi", QuestionType.VOCAB, "B1", "toeic"),
        LessonCandidate("Từ vựng học thuật IELTS", QuestionType.VOCAB, "B2", "ielts"),
        LessonCandidate("Từ vựng nền tảng học đường", QuestionType.VOCAB, "A2", "school"),
        LessonCandidate("Ngữ pháp trọng tâm & thì cơ bản", QuestionType.GRAMMAR, "A2", "school"),
        LessonCandidate("Ngữ pháp ứng dụng TOEIC Part 5", QuestionType.GRAMMAR, "B1", "toeic"),
        LessonCandidate("Cấu trúc câu nâng cao & mệnh đề", QuestionType.GRAMMAR, "B2", "ielts"),
        LessonCandidate("Đọc hiểu email & thông báo ngắn", QuestionType.READING, "B1", "daily"),
        LessonCandidate("Đọc hiểu văn bản TOEIC Part 7", QuestionType.READING, "B1", "toeic"),
        LessonCandidate("Đọc hiểu học thuật nâng cao", QuestionType.READING, "B2", "ielts")
    )

    fun evaluate(
        questions: List<AssessmentQuestion>,
        userAnswers: Map<Int, Int>,
        goalInput: AssessmentGoalInput,
        extraLessons: List<LessonCandidate> = emptyList()
    ): AssessmentResultSummary {
        if (questions.isEmpty()) {
            return AssessmentResultSummary(
                totalQuestions = 0,
                targetGoal = goalInput.goalId,
                targetScore = goalInput.targetScore,
                dailyGoalMinutes = goalInput.dailyGoalMinutes
            )
        }

        var correct = 0
        var wrong = 0
        var skipped = 0

        val skillCorrect = mutableMapOf<QuestionType, Int>()
        val skillTotal = mutableMapOf<QuestionType, Int>()

        questions.forEach { q ->
            skillTotal[q.type] = (skillTotal[q.type] ?: 0) + 1
            val ans = userAnswers[q.id]
            when {
                ans == null -> skipped++
                ans == q.correctIndex -> {
                    correct++
                    skillCorrect[q.type] = (skillCorrect[q.type] ?: 0) + 1
                }
                else -> wrong++
            }
        }

        val grammarScore = computeSkillScore(skillCorrect[QuestionType.GRAMMAR] ?: 0, skillTotal[QuestionType.GRAMMAR] ?: 0)
        val vocabScore = computeSkillScore(skillCorrect[QuestionType.VOCAB] ?: 0, skillTotal[QuestionType.VOCAB] ?: 0)
        val readingScore = computeSkillScore(skillCorrect[QuestionType.READING] ?: 0, skillTotal[QuestionType.READING] ?: 0)
        val listeningScore = computeSkillScore(skillCorrect[QuestionType.LISTENING] ?: 0, skillTotal[QuestionType.LISTENING] ?: 0)

        val activeScores = listOfNotNull(
            if ((skillTotal[QuestionType.GRAMMAR] ?: 0) > 0) grammarScore else null,
            if ((skillTotal[QuestionType.VOCAB] ?: 0) > 0) vocabScore else null,
            if ((skillTotal[QuestionType.READING] ?: 0) > 0) readingScore else null,
            if ((skillTotal[QuestionType.LISTENING] ?: 0) > 0) listeningScore else null
        )

        val totalScore = if (activeScores.isNotEmpty()) {
            (activeScores.sum().toDouble() / activeScores.size).roundToInt()
        } else {
            ((correct.toFloat() / questions.size) * 100f).roundToInt()
        }

        val cefrCode = scoreToCefrCode(totalScore)
        val cefrLabel = cefrCodeToLabel(cefrCode)

        val skillScores = mapOf(
            QuestionType.VOCAB to vocabScore,
            QuestionType.GRAMMAR to grammarScore,
            QuestionType.LISTENING to listeningScore,
            QuestionType.READING to readingScore
        )

        val sortedByScoreDesc = skillScores.entries.sortedByDescending { it.value }
        val strongest = sortedByScoreDesc.take(2)
        val weakest = sortedByScoreDesc.takeLast(2).reversed()

        val strengthText = buildStrengthText(strongest)
        val improveText = buildImproveText(weakest)

        val candidates = if (extraLessons.isNotEmpty()) extraLessons + defaultLessonCatalog else defaultLessonCatalog
        val rankedLessons = rankLessons(
            candidates = candidates.distinctBy { it.title },
            skillScores = skillScores,
            userCefr = cefrCode,
            userGoalId = goalInput.goalId
        ).take(5)

        val roadmapTitle = goalIdToRoadmapTitle(goalInput.goalId)
        val durationWeeks = estimateDurationWeeks(cefrCode, goalInput.dailyGoalMinutes)
        val recommendedDuration = "Bắt đầu từ $cefrCode · $durationWeeks tuần (${goalInput.dailyGoalMinutes} phút/ngày)"

        return AssessmentResultSummary(
            totalQuestions = questions.size,
            correctCount = correct,
            wrongCount = wrong,
            skippedCount = skipped,
            score = totalScore,
            cefrCode = cefrCode,
            level = cefrLabel,
            vocabScore = vocabScore,
            grammarScore = grammarScore,
            listeningScore = listeningScore,
            readingScore = readingScore,
            targetGoal = goalInput.goalId,
            targetScore = goalInput.targetScore,
            dailyGoalMinutes = goalInput.dailyGoalMinutes,
            recommendedRoadmap = roadmapTitle,
            recommendedDuration = recommendedDuration,
            strengthText = strengthText,
            improveText = improveText,
            recommendedLessons = rankedLessons,
            completedAtMillis = System.currentTimeMillis()
        )
    }

    private fun computeSkillScore(correct: Int, total: Int): Int {
        if (total <= 0) return 0
        return ((correct.toFloat() / total) * 100f).roundToInt().coerceIn(0, 100)
    }

    fun scoreToCefrCode(score: Int): String = when {
        score >= 95 -> "C2"
        score >= 85 -> "C1"
        score >= 70 -> "B2"
        score >= 55 -> "B1"
        score >= 40 -> "A2"
        else -> "A1"
    }

    fun cefrCodeToLabel(code: String): String = when (code.uppercase()) {
        "C2" -> "C2 - Thành thạo"
        "C1" -> "C1 - Cao cấp"
        "B2" -> "B2 - Trung cao cấp"
        "B1" -> "B1 - Trung cấp"
        "A2" -> "A2 - Sơ trung cấp"
        else -> "A1 - Sơ cấp"
    }

    /**
     * Công thức xếp hạng ưu tiên bài học:
     * Khoảng cách = 100 - điểm kỹ năng của bài đó
     * Khớp trình độ = 100 (cùng bậc), 60 (lệch 1 bậc), 20 (lệch >= 2 bậc)
     * Khớp mục tiêu = 100 (đúng mục tiêu), 40 (chung)
     * Độ ưu tiên = 0.50 * Khoảng cách + 0.30 * Khớp trình độ + 0.20 * Khớp mục tiêu
     */
    fun rankLessons(
        candidates: List<LessonCandidate>,
        skillScores: Map<QuestionType, Int>,
        userCefr: String,
        userGoalId: String
    ): List<RecommendedLesson> {
        val userIdx = cefrOrder.indexOf(userCefr.uppercase()).takeIf { it >= 0 } ?: 0
        return candidates.map { item ->
            val skillScore = skillScores[item.skill] ?: 50
            val gap = (100 - skillScore).coerceIn(0, 100)

            val itemIdx = cefrOrder.indexOf(item.cefrLevel.uppercase()).takeIf { it >= 0 } ?: userIdx
            val levelDiff = abs(itemIdx - userIdx)
            val levelMatch = when (levelDiff) {
                0 -> 100
                1 -> 60
                else -> 20
            }

            val goalMatch = if (item.goalTag.equals(userGoalId, ignoreCase = true)) 100 else 40
            val priority = (0.50 * gap + 0.30 * levelMatch + 0.20 * goalMatch).roundToInt()

            RecommendedLesson(
                title = item.title,
                skill = item.skill,
                cefrLevel = item.cefrLevel,
                goalTag = item.goalTag,
                priorityScore = priority
            )
        }.sortedByDescending { it.priorityScore }
    }

    private fun skillLabel(type: QuestionType): String = when (type) {
        QuestionType.VOCAB -> "Từ vựng"
        QuestionType.GRAMMAR -> "Ngữ pháp"
        QuestionType.LISTENING -> "Nghe"
        QuestionType.READING -> "Đọc hiểu"
    }

    private fun buildStrengthText(strongest: List<Map.Entry<QuestionType, Int>>): String {
        val names = strongest.joinToString(" · ") { "${skillLabel(it.key)} (${it.value}%)" }
        return "$names\nNắm vững kiến thức nền tảng ở các kỹ năng nổi trội."
    }

    private fun buildImproveText(weakest: List<Map.Entry<QuestionType, Int>>): String {
        val names = weakest.joinToString(" · ") { "${skillLabel(it.key)} (${it.value}%)" }
        return "$names\nƯu tiên luyện tập thêm các kỹ năng này mỗi ngày."
    }

    private fun goalIdToRoadmapTitle(goalId: String): String = when (goalId) {
        "toeic" -> "Lộ trình TOEIC chuyên sâu"
        "ielts" -> "Lộ trình IELTS học thuật"
        "school" -> "Tiếng Anh học đường & thi cử"
        else -> "Giao tiếp hàng ngày & công sở"
    }

    private fun estimateDurationWeeks(cefrCode: String, dailyMinutes: Int): Int {
        val baseWeeks = when (cefrCode) {
            "A1" -> 12
            "A2" -> 10
            "B1" -> 8
            "B2" -> 6
            else -> 4
        }
        return if (dailyMinutes >= 30) (baseWeeks - 2).coerceAtLeast(4) else baseWeeks
    }
}
