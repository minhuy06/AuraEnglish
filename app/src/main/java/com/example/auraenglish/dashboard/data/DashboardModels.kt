package com.example.auraenglish.dashboard.data

import com.example.auraenglish.R

enum class CourseFilter { ALL, VOCAB, GRAMMAR, EXAM, LISTEN }

enum class StoreFilter { ALL, OWNED, NOT_OWNED }

enum class OrderStatus { PENDING, WAITING_CONFIRM, PAID, CANCELLED }

data class DashCourse(
    val id: String = "",
    val title: String,
    val topics: Int,
    val lessons: Int,
    val done: Int,
    val total: Int,
    val filter: CourseFilter,
    val accentRes: Int,
    val iconRes: Int,
    val doneLabel: Boolean = false,
    val cefrLevel: String = "A2",
    val locked: Boolean = false,
    val lockReason: String = ""
)

data class DashStoreItem(
    val index: String,
    val title: String,
    val meta: String,
    val owned: Boolean,
    val price: String = "",
    val priceAmount: Long = 0L,
    val id: String = ""
)

data class HomeDashboardSnapshot(
    val displayName: String = "Học viên",
    val initials: String = "HV",
    val streakDays: Int = 0,
    val dailyCompleted: Int = 0,
    val dailyGoal: Int = 5,
    val weekStudied: Set<Int> = emptySet(), // Calendar.DAY_OF_WEEK values that have progress
    val continueCourse: DashCourse? = null,
    val skillProgress: Map<CourseFilter, Float> = emptyMap(),
    val heroSuggest: String = "Gợi ý: mở danh mục và tiếp tục bài đang học"
) {
    val dailyPercent: Int
        get() {
            val goal = dailyGoal.coerceAtLeast(1)
            return ((dailyCompleted.toFloat() / goal) * 100f).toInt().coerceIn(0, 100)
        }
}

object CefrLevels {
    private val order = listOf("A1", "A2", "B1", "B2", "C1", "C2")

    fun rank(level: String): Int {
        val key = level.trim().uppercase()
        val idx = order.indexOfFirst { it.equals(key, ignoreCase = true) }
        return if (idx >= 0) idx else 1 // default A2
    }

    fun normalize(level: String): String {
        val key = level.trim().uppercase()
        return order.firstOrNull { it.equals(key, ignoreCase = true) } ?: "A2"
    }

    fun isUnlocked(courseLevel: String, userLevel: String, unlockedThrough: String): Boolean {
        val courseRank = rank(courseLevel)
        val unlockRank = maxOf(rank(userLevel), rank(unlockedThrough))
        return courseRank <= unlockRank
    }
}

fun CourseFilter.toAccentRes(): Int = when (this) {
    CourseFilter.ALL, CourseFilter.VOCAB -> R.drawable.bg_dash_skill_vocab
    CourseFilter.GRAMMAR -> R.drawable.bg_dash_skill_grammar
    CourseFilter.EXAM -> R.drawable.bg_dash_skill_exam
    CourseFilter.LISTEN -> R.drawable.bg_listen_headphones
}

fun CourseFilter.toIconRes(): Int = when (this) {
    CourseFilter.ALL, CourseFilter.VOCAB -> R.drawable.ic_dash_vocab
    CourseFilter.GRAMMAR -> R.drawable.ic_dash_grammar
    CourseFilter.EXAM -> R.drawable.ic_dash_exam
    CourseFilter.LISTEN -> R.drawable.ic_dash_listen
}

fun parseCourseFilter(skill: String): CourseFilter? = when (skill.trim().uppercase()) {
    "VOCAB", "VOCABULARY" -> CourseFilter.VOCAB
    "GRAMMAR" -> CourseFilter.GRAMMAR
    "LISTEN", "LISTENING" -> CourseFilter.LISTEN
    "EXAM", "TOEIC" -> CourseFilter.EXAM
    else -> null
}
