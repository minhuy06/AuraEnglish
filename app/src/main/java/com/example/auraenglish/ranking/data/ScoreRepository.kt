package com.example.auraenglish.ranking.data

import com.example.auraenglish.R
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

enum class ScoreSource {
    TOEIC,
    LISTENING,
    VOCAB,
    GRAMMAR
}

object ScoreRules {
    const val TOEIC_EXAM = 200
    const val LISTENING_LESSON = 50
    /** XP khi hoàn thành cả bài Từ vựng / Ngữ pháp (chưa chốt riêng → 30). */
    const val VOCAB_LESSON = 30
    const val GRAMMAR_LESSON = 30
    const val LEADERBOARD_SIZE = 20
}

data class LeaderboardBundle(
    val podium: List<RankEntry>,
    val listRows: List<RankEntry>,
    val me: RankEntry?,
    val aboveMe: RankEntry?
)

/**
 * Cộng XP + xếp hạng Ngày (VN) / Tháng dương lịch.
 * Không cộng streak. Đồng điểm → ai đạt mốc sớm hơn xếp trên.
 */
class ScoreRepository {

    private val db = FirebaseProvider.db
    private val vnZone = ZoneId.of("Asia/Ho_Chi_Minh")
    private val dayFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val monthFmt = DateTimeFormatter.ofPattern("yyyy-MM")

    private val avatarColors = listOf(
        R.color.rank_avatar_tl,
        R.color.rank_avatar_ma,
        R.color.rank_avatar_qb,
        R.color.rank_avatar_gh,
        R.color.rank_avatar_nt,
        R.color.rank_avatar_dh,
        R.color.rank_avatar_qk
    )

    fun todayKey(): String = LocalDate.now(vnZone).format(dayFmt)
    fun monthKey(): String = LocalDate.now(vnZone).format(monthFmt)

    /**
     * Cộng XP một lần theo (uid, source, refId). Trùng thì bỏ qua.
     */
    suspend fun awardPoints(
        uid: String?,
        source: ScoreSource,
        refId: String,
        points: Int
    ): Result<Boolean> {
        if (uid.isNullOrBlank() || refId.isBlank() || points <= 0) {
            return Result.success(false)
        }
        return try {
            val logId = "${uid}_${source.name}_$refId"
                .replace("/", "_")
                .replace(":", "_")
            val logRef = db.collection(FirestoreCollections.SCORE_LOGS).document(logId)
            val userRef = db.collection(FirestoreCollections.USERS).document(uid)
            val day = todayKey()
            val month = monthKey()
            val awarded = db.runTransaction { tx ->
                val existing = tx.get(logRef)
                if (existing.exists()) return@runTransaction false

                val userSnap = tx.get(userRef)
                val prevDayKey = userSnap.getString("rankingDayKey").orEmpty()
                val prevMonthKey = userSnap.getString("rankingMonthKey").orEmpty()
                val prevDayXp = (userSnap.getLong("rankingDayXp") ?: 0L).toInt()
                val prevMonthXp = (userSnap.getLong("rankingMonthXp") ?: 0L).toInt()
                val nextDayXp = if (prevDayKey == day) prevDayXp + points else points
                val nextMonthXp = if (prevMonthKey == month) prevMonthXp + points else points
                val now = Timestamp.now()

                tx.set(
                    logRef,
                    mapOf(
                        "uid" to uid,
                        "source" to source.name,
                        "refId" to refId,
                        "points" to points,
                        "dayKey" to day,
                        "monthKey" to month,
                        "createdAt" to now
                    )
                )
                tx.set(
                    userRef,
                    mapOf(
                        "totalPoints" to FieldValue.increment(points.toLong()),
                        "rankingDayKey" to day,
                        "rankingDayXp" to nextDayXp,
                        "rankingMonthKey" to month,
                        "rankingMonthXp" to nextMonthXp,
                        "rankingLastAt" to now,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                true
            }.await()
            Result.success(awarded)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadLeaderboard(
        uid: String?,
        period: RankPeriod
    ): Result<LeaderboardBundle> {
        return try {
            val (fieldXp, fieldKey, keyValue) = when (period) {
                RankPeriod.DAY -> Triple("rankingDayXp", "rankingDayKey", todayKey())
                RankPeriod.MONTH -> Triple("rankingMonthXp", "rankingMonthKey", monthKey())
            }

            val docs = db.collection(FirestoreCollections.USERS)
                .whereEqualTo(fieldKey, keyValue)
                .orderBy(fieldXp, Query.Direction.DESCENDING)
                .orderBy("rankingLastAt", Query.Direction.ASCENDING)
                .limit(ScoreRules.LEADERBOARD_SIZE.toLong())
                .get()
                .await()
                .documents

            val topEntries = docs.mapIndexed { index, doc ->
                toEntry(doc.id, doc.data.orEmpty(), fieldXp, index + 1, uid)
            }

            var me = topEntries.firstOrNull { it.isCurrentUser }
            var aboveMe = me?.let { m -> topEntries.firstOrNull { it.rank == m.rank - 1 } }

            if (me == null && !uid.isNullOrBlank()) {
                val myDoc = db.collection(FirestoreCollections.USERS).document(uid).get().await()
                val myKey = myDoc.getString(fieldKey).orEmpty()
                val myXp = (myDoc.getLong(fieldXp) ?: 0L).toInt()
                if (myKey == keyValue && myXp > 0) {
                    val higher = db.collection(FirestoreCollections.USERS)
                        .whereEqualTo(fieldKey, keyValue)
                        .whereGreaterThan(fieldXp, myXp)
                        .get()
                        .await()
                        .size()
                    // Tie-break: same XP but earlier rankingLastAt ranks higher
                    val sameXpEarlier = db.collection(FirestoreCollections.USERS)
                        .whereEqualTo(fieldKey, keyValue)
                        .whereEqualTo(fieldXp, myXp)
                        .whereLessThan(
                            "rankingLastAt",
                            myDoc.getTimestamp("rankingLastAt") ?: Timestamp.now()
                        )
                        .get()
                        .await()
                        .size()
                    val myRank = higher + sameXpEarlier + 1
                    me = toEntry(uid, myDoc.data.orEmpty(), fieldXp, myRank, uid)
                    if (myRank > 1) {
                        val aboveDocs = db.collection(FirestoreCollections.USERS)
                            .whereEqualTo(fieldKey, keyValue)
                            .orderBy(fieldXp, Query.Direction.DESCENDING)
                            .orderBy("rankingLastAt", Query.Direction.ASCENDING)
                            .limit(myRank.toLong())
                            .get()
                            .await()
                            .documents
                        val aboveDoc = aboveDocs.getOrNull(myRank - 2)
                        if (aboveDoc != null) {
                            aboveMe = toEntry(
                                aboveDoc.id,
                                aboveDoc.data.orEmpty(),
                                fieldXp,
                                myRank - 1,
                                uid
                            )
                        }
                    }
                } else {
                    me = RankEntry(
                        rank = 0,
                        name = myDoc.getString("fullName")?.takeIf { it.isNotBlank() } ?: "Bạn",
                        initials = initials(myDoc.getString("fullName")),
                        xp = 0,
                        avatarColorRes = R.color.rank_avatar_dh,
                        avatarUrl = myDoc.getString("avatarUrl")?.takeIf { it.isNotBlank() },
                        isCurrentUser = true
                    )
                }
            }

            Result.success(
                LeaderboardBundle(
                    podium = topEntries.take(3),
                    listRows = topEntries.drop(3),
                    me = me,
                    aboveMe = aboveMe
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun toEntry(
        id: String,
        data: Map<String, Any?>,
        xpField: String,
        rank: Int,
        currentUid: String?
    ): RankEntry {
        val name = (data["fullName"] as? String)?.takeIf { it.isNotBlank() } ?: "Học viên"
        val xp = (data[xpField] as? Number)?.toInt() ?: 0
        val color = avatarColors[kotlin.math.abs(id.hashCode()) % avatarColors.size]
        val avatarUrl = (data["avatarUrl"] as? String)?.takeIf { it.isNotBlank() }
        return RankEntry(
            rank = rank,
            name = name,
            initials = initials(name),
            xp = xp,
            avatarColorRes = color,
            avatarUrl = avatarUrl,
            isCurrentUser = !currentUid.isNullOrBlank() && id == currentUid
        )
    }

    private fun initials(name: String?): String {
        val parts = name.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "HV"
        }
    }
}
