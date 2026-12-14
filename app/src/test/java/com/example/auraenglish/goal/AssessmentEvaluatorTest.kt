package com.example.auraenglish.goal

import com.example.auraenglish.goal.data.AssessmentEvaluator
import com.example.auraenglish.goal.data.AssessmentGoalInput
import com.example.auraenglish.goal.data.PlacementSeedData
import com.example.auraenglish.goal.data.QuestionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AssessmentEvaluatorTest {

    @Test
    fun evaluate_balanced20Questions_matchesExpectedScoresAndCefr() {
        val questions = PlacementSeedData.defaultQuestions
        assertEquals(20, questions.size)

        // Giả lập bài làm giống ví dụ trong input.txt:
        // Grammar: 4/5 (sai câu 5), Vocab: 3/5 (sai câu 8, 9),
        // Reading: 4/5 (sai câu 15), Listening: 2/5 (sai câu 18, 19, 20)
        val answers = mutableMapOf<Int, Int>()
        questions.forEach { q ->
            val shouldBeWrong = q.id in setOf(5, 8, 9, 15, 18, 19, 20)
            answers[q.id] = if (shouldBeWrong) (q.correctIndex + 1) % 4 else q.correctIndex
        }

        val summary = AssessmentEvaluator.evaluate(
            questions = questions,
            userAnswers = answers,
            goalInput = AssessmentGoalInput(goalId = "daily", targetScore = 80, dailyGoalMinutes = 15)
        )

        assertEquals(13, summary.correctCount)
        assertEquals(7, summary.wrongCount)
        assertEquals(0, summary.skippedCount)
        assertEquals(80, summary.grammarScore)
        assertEquals(60, summary.vocabScore)
        assertEquals(80, summary.readingScore)
        assertEquals(40, summary.listeningScore)
        assertEquals(65, summary.score)
        assertEquals("B1", summary.cefrCode)
        assertTrue(summary.recommendedLessons.isNotEmpty())
        assertEquals(QuestionType.LISTENING, summary.recommendedLessons.first().skill)
    }

    @Test
    fun scoreToCefrCode_coversAllLevelsA1ToC2() {
        assertEquals("A1", AssessmentEvaluator.scoreToCefrCode(0))
        assertEquals("A1", AssessmentEvaluator.scoreToCefrCode(39))
        assertEquals("A2", AssessmentEvaluator.scoreToCefrCode(40))
        assertEquals("A2", AssessmentEvaluator.scoreToCefrCode(54))
        assertEquals("B1", AssessmentEvaluator.scoreToCefrCode(55))
        assertEquals("B1", AssessmentEvaluator.scoreToCefrCode(69))
        assertEquals("B2", AssessmentEvaluator.scoreToCefrCode(70))
        assertEquals("B2", AssessmentEvaluator.scoreToCefrCode(84))
        assertEquals("C1", AssessmentEvaluator.scoreToCefrCode(85))
        assertEquals("C1", AssessmentEvaluator.scoreToCefrCode(94))
        assertEquals("C2", AssessmentEvaluator.scoreToCefrCode(95))
        assertEquals("C2", AssessmentEvaluator.scoreToCefrCode(100))
    }
}
