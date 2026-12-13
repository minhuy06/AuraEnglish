package com.example.auraenglish.ranking.data

/** Kỳ xếp hạng — chỉ dùng Ngày (VN) và Tháng dương lịch. */
enum class RankPeriod { DAY, MONTH }

data class RankEntry(
    val rank: Int,
    val name: String,
    val initials: String,
    val xp: Int,
    val avatarColorRes: Int,
    val avatarUrl: String? = null,
    val isCurrentUser: Boolean = false
)

object RankingData {
    fun formatXp(xp: Int): String =
        xp.toString()
            .reversed()
            .chunked(3)
            .joinToString(".")
            .reversed()
}
