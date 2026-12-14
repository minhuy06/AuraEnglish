package com.example.auraenglish.core.progress

import com.google.firebase.firestore.DocumentSnapshot
import java.time.LocalDate
import java.time.ZoneId

/**
 * Streak, số bài trong ngày và số bài theo kỹ năng của đúng tài khoản đang học.
 * Streak không phải một khoản XP riêng.
 */
object StudyProgress {

    const val FIELD_STUDY_DAY_KEY = "studyDayKey"
    const val FIELD_STUDY_DAY_COUNT = "studyDayCount"
    const val FIELD_STUDIED_DAYS = "studiedDays"
    const val FIELD_PROGRESS_TOEIC = "progressToeic"
    const val FIELD_PROGRESS_LISTEN = "progressListen"
    const val FIELD_PROGRESS_VOCAB = "progressVocab"
    const val FIELD_PROGRESS_GRAMMAR = "progressGrammar"
    const val FIELD_PROGRESS_ROOM = "progressRoom"

    private val zone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private const val SKILL_BAR_GOAL = 10

    fun today(): LocalDate = LocalDate.now(zone)

    fun todayKey(): String = today().toString()

    fun progressField(source: String): String = when (source) {
        "TOEIC" -> FIELD_PROGRESS_TOEIC
        "LISTENING" -> FIELD_PROGRESS_LISTEN
        "VOCAB" -> FIELD_PROGRESS_VOCAB
        "GRAMMAR" -> FIELD_PROGRESS_GRAMMAR
        "ROOM" -> FIELD_PROGRESS_ROOM
        else -> "progressOther"
    }

    fun visibleStreak(streakDays: Int, lastStudyDate: String, today: LocalDate = today()): Int {
        val todayKey = today.toString()
        val yesterdayKey = today.minusDays(1).toString()
        return if (lastStudyDate == todayKey || lastStudyDate == yesterdayKey) {
            streakDays.coerceAtLeast(0)
        } else {
            0
        }
    }

    fun lessonsToday(studyDayKey: String, studyDayCount: Int, today: LocalDate = today()): Int {
        return if (studyDayKey == today.toString()) studyDayCount.coerceAtLeast(0) else 0
    }

    fun skillRatio(completed: Int): Float {
        if (completed <= 0) return 0f
        return (completed.toFloat() / SKILL_BAR_GOAL).coerceIn(0f, 1f)
    }

    /**
     * Các field ghi thêm khi một bài vừa được cộng XP lần đầu.
     */
    fun rewardFields(userSnap: DocumentSnapshot, dayKey: String, source: String): Map<String, Any> {
        val today = LocalDate.parse(dayKey)
        val yesterdayKey = today.minusDays(1).toString()
        val lastStudyDate = userSnap.getString("lastStudyDate").orEmpty()
        val prevStreak = (userSnap.getLong("streakDays") ?: 0L).toInt()
        val nextStreak = when (lastStudyDate) {
            dayKey -> prevStreak.coerceAtLeast(1)
            yesterdayKey -> prevStreak + 1
            else -> 1
        }

        val studyKey = userSnap.getString(FIELD_STUDY_DAY_KEY).orEmpty()
        val studyCount = (userSnap.getLong(FIELD_STUDY_DAY_COUNT) ?: 0L).toInt()
        val nextCount = if (studyKey == dayKey) studyCount + 1 else 1

        val progressField = progressField(source)
        val prevProgress = (userSnap.getLong(progressField) ?: 0L).toInt()

        val cutoff = today.minusDays(21).toString()
        val keptDays = (userSnap.get(FIELD_STUDIED_DAYS) as? List<*>)
            .orEmpty()
            .mapNotNull { it as? String }
            .filter { it >= cutoff }
        val studiedDays = (keptDays + dayKey).distinct()

        return mapOf(
            "lastStudyDate" to dayKey,
            "streakDays" to nextStreak,
            FIELD_STUDY_DAY_KEY to dayKey,
            FIELD_STUDY_DAY_COUNT to nextCount,
            progressField to (prevProgress + 1),
            FIELD_STUDIED_DAYS to studiedDays
        )
    }
}
