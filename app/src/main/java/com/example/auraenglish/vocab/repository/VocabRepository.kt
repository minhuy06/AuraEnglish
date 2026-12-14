package com.example.auraenglish.vocab.repository

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.vocab.data.CustomTopicUiModel
import com.example.auraenglish.vocab.data.VocabWordUiModel
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date

data class TopicDetailData(
    val topic: CustomTopicUiModel,
    val words: List<VocabWordUiModel>
)

/**
 * Repository làm việc với Cloud Firestore cho phân hệ Từ vựng Flashcard & Chủ đề tự tạo.
 *
 * Cấu trúc dữ liệu:
 * - `custom_topics/{topicId}`
 * - `custom_topics/{topicId}/words/{wordId}`
 * - Tích hợp đọc `users/{uid}.autoPronounceFlashcard` và ghi thưởng điểm vào `users/{uid}` + `score_logs`.
 */
class VocabRepository {

    private val db get() = FirebaseProvider.db
    private val topicsCol get() = db.collection(FirestoreCollections.CUSTOM_TOPICS)
    private val coursesCol get() = db.collection(FirestoreCollections.COURSES)
    private val usersCol get() = db.collection(FirestoreCollections.USERS)
    private val scoreLogsCol get() = db.collection(FirestoreCollections.SCORE_LOGS)

    private val vnZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
    private val displayDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")

    private fun requireUid(): String =
        FirebaseProvider.currentUid()
            ?: throw IllegalStateException("Vui lòng đăng nhập tài khoản để đồng bộ kho từ vựng.")

    suspend fun getTopics(): Result<List<CustomTopicUiModel>> {
        return try {
            val uid = requireUid()
            val docs = topicsCol
                .whereEqualTo("uid", uid)
                .get()
                .await()
                .documents

            val topics = docs
                .sortedByDescending { doc ->
                    (doc.getTimestamp("createdAt") ?: doc.getTimestamp("updatedAt"))?.seconds ?: 0L
                }
                .map { doc -> mapTopicDoc(doc) }

            Result.success(topics)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải danh sách chủ đề.")))
        }
    }

    suspend fun createTopic(name: String, description: String = ""): Result<CustomTopicUiModel> {
        return try {
            val uid = requireUid()
            val cleanName = name.trim()
            if (cleanName.isBlank()) {
                return Result.failure(IllegalArgumentException("Tên chủ đề không được để trống."))
            }

            val now = Timestamp.now()
            val docRef = topicsCol.document()
            val payload = mapOf(
                "uid" to uid,
                "name" to cleanName,
                "title" to cleanName,
                "description" to description.trim(),
                "wordCount" to 0,
                "learnedCount" to 0,
                "createdAt" to now,
                "updatedAt" to now
            )
            docRef.set(payload).await()

            Result.success(
                CustomTopicUiModel(
                    id = docRef.id,
                    name = cleanName,
                    createdDate = formatDisplayDate(now),
                    wordCount = 0,
                    learnedCount = 0
                )
            )
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tạo chủ đề mới.")))
        }
    }

    suspend fun renameTopic(topicId: String, newName: String): Result<Unit> {
        return try {
            requireUid()
            val cleanName = newName.trim()
            if (cleanName.isBlank()) {
                return Result.failure(IllegalArgumentException("Tên chủ đề không được để trống."))
            }

            topicsCol.document(topicId)
                .set(
                    mapOf(
                        "name" to cleanName,
                        "title" to cleanName,
                        "updatedAt" to Timestamp.now()
                    ),
                    SetOptions.merge()
                )
                .await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể đổi tên chủ đề.")))
        }
    }

    /**
     * Xóa toàn bộ sub-collection `words` rồi mới xóa document cha `custom_topics/{topicId}`.
     */
    suspend fun deleteTopic(topicId: String): Result<Unit> {
        return try {
            requireUid()
            val topicRef = topicsCol.document(topicId)
            val wordDocs = topicRef.collection(FirestoreCollections.WORDS)
                .get()
                .await()
                .documents

            val chunks = wordDocs.chunked(BATCH_DELETE_CHUNK_SIZE)
            if (chunks.isEmpty()) {
                topicRef.delete().await()
            } else {
                chunks.forEachIndexed { index, chunk ->
                    val batch = db.batch()
                    chunk.forEach { wordDoc -> batch.delete(wordDoc.reference) }
                    if (index == chunks.lastIndex) {
                        batch.delete(topicRef)
                    }
                    batch.commit().await()
                }
            }

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể xóa chủ đề.")))
        }
    }

    /**
     * Trả về `null` nếu `topicId` không tồn tại trên Firestore (dùng để fallback các khóa mẫu hệ thống).
     */
    suspend fun getTopicWithWords(topicId: String): Result<TopicDetailData?> {
        return try {
            if (topicId.isBlank()) return Result.success(null)
            val topicRef = topicsCol.document(topicId)
            val topicDoc = topicRef.get().await()
            if (!topicDoc.exists()) {
                return loadAdminVocabCourseWithWords(topicId)
            }

            val wordDocs = topicRef.collection(FirestoreCollections.WORDS)
                .get()
                .await()
                .documents

            val words = wordDocs
                .sortedByDescending { doc ->
                    (doc.getTimestamp("addedAt") ?: doc.getTimestamp("createdAt"))?.seconds ?: 0L
                }
                .map { doc -> mapWordDoc(topicId, doc) }

            val actualWordCount = words.size
            val actualLearnedCount = words.count { it.isLearned }
            val storedWordCount = (topicDoc.getLong("wordCount") ?: -1L).toInt()
            val storedLearnedCount = (topicDoc.getLong("learnedCount") ?: -1L).toInt()

            if (storedWordCount != actualWordCount || storedLearnedCount != actualLearnedCount) {
                runCatching {
                    topicRef.set(
                        mapOf(
                            "wordCount" to actualWordCount,
                            "learnedCount" to actualLearnedCount
                        ),
                        SetOptions.merge()
                    ).await()
                }
            }

            val topic = mapTopicDoc(topicDoc).copy(
                wordCount = actualWordCount,
                learnedCount = actualLearnedCount
            )
            Result.success(TopicDetailData(topic = topic, words = words))
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải danh sách từ vựng.")))
        }
    }

    suspend fun addWord(
        topicId: String,
        word: String,
        meaning: String,
        phonetic: String,
        posTag: String,
        example: String = "",
        emoji: String = DEFAULT_EMOJI
    ): Result<VocabWordUiModel> {
        return try {
            requireUid()
            val cleanWord = word.trim()
            val cleanMeaning = meaning.trim()
            if (cleanWord.isBlank() || cleanMeaning.isBlank()) {
                return Result.failure(IllegalArgumentException("Vui lòng nhập đầy đủ từ tiếng Anh và nghĩa."))
            }

            val cleanPhonetic = phonetic.trim().ifBlank { "/.../" }
            val cleanPosTag = posTag.trim().ifBlank { DEFAULT_POS_TAG }
            val cleanExample = example.trim().ifBlank { "Example sentence with \"$cleanWord\"." }
            val cleanEmoji = emoji.trim().ifBlank { DEFAULT_EMOJI }
            val now = Timestamp.now()

            val topicRef = topicsCol.document(topicId)
            val wordRef = topicRef.collection(FirestoreCollections.WORDS).document()

            val wordPayload = mapOf(
                "word" to cleanWord,
                "phonetic" to cleanPhonetic,
                "posTag" to cleanPosTag,
                "wordType" to cleanPosTag,
                "meaning" to cleanMeaning,
                "example" to cleanExample,
                "emoji" to cleanEmoji,
                "isLearned" to false,
                "srsLevel" to 0,
                "nextReviewAt" to now,
                "addedAt" to now,
                "updatedAt" to now
            )

            val batch = db.batch()
            batch.set(wordRef, wordPayload)
            batch.set(
                topicRef,
                mapOf(
                    "wordCount" to FieldValue.increment(1),
                    "updatedAt" to now
                ),
                SetOptions.merge()
            )
            batch.commit().await()

            Result.success(
                VocabWordUiModel(
                    id = wordRef.id,
                    topicId = topicId,
                    word = cleanWord,
                    phonetic = cleanPhonetic,
                    posTag = cleanPosTag,
                    meaning = cleanMeaning,
                    example = cleanExample,
                    emoji = cleanEmoji,
                    isLearned = false,
                    srsLevel = 0
                )
            )
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể thêm từ vựng mới.")))
        }
    }

    suspend fun deleteWord(topicId: String, wordId: String): Result<Unit> {
        return try {
            requireUid()
            val topicRef = topicsCol.document(topicId)
            val wordRef = topicRef.collection(FirestoreCollections.WORDS).document(wordId)

            db.runTransaction { tx ->
                val wordSnap = tx.get(wordRef)
                if (!wordSnap.exists()) return@runTransaction

                val topicSnap = tx.get(topicRef)
                val wasLearned = wordSnap.getBoolean("isLearned") ?: false
                val currentWords = (topicSnap.getLong("wordCount") ?: 0L).toInt()
                val currentLearned = (topicSnap.getLong("learnedCount") ?: 0L).toInt()

                val nextWords = (currentWords - 1).coerceAtLeast(0)
                val nextLearned = (if (wasLearned) currentLearned - 1 else currentLearned)
                    .coerceIn(0, nextWords)

                tx.delete(wordRef)
                if (topicSnap.exists()) {
                    tx.set(
                        topicRef,
                        mapOf(
                            "wordCount" to nextWords,
                            "learnedCount" to nextLearned,
                            "updatedAt" to Timestamp.now()
                        ),
                        SetOptions.merge()
                    )
                }
            }.await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể xóa từ vựng.")))
        }
    }

    /**
     * Cập nhật trạng thái Đã nhớ / Chưa nhớ và lịch ôn tập SRS (`srsLevel`, `nextReviewAt`),
     * đồng thời cập nhật `learnedCount` của chủ đề cha trong cùng một Transaction.
     *
     * @return Cấp độ SRS mới (`0..5`).
     */
    suspend fun updateWordSrs(
        topicId: String,
        wordId: String,
        learned: Boolean
    ): Result<Int> {
        return try {
            val uid = requireUid()
            val topicRef = topicsCol.document(topicId)
            val wordRef = topicRef.collection(FirestoreCollections.WORDS).document(wordId)

            // Nếu là khóa Từ vựng hệ thống do Admin tạo (`courses/{courseId}`), lưu tiến độ riêng của từng học viên
            if (!topicRef.get().await().exists()) {
                val courseRef = coursesCol.document(topicId)
                if (courseRef.get().await().exists()) {
                    val progressRef = usersCol.document(uid)
                        .collection(COURSE_PROGRESS_SUBCOL)
                        .document(topicId)
                    db.runTransaction { tx ->
                        val snap = tx.get(progressRef)
                        val existing = (snap.get("learnedWordIds") as? List<*>)
                            ?.mapNotNull { it?.toString() }
                            ?.toMutableSet()
                            ?: mutableSetOf()
                        if (learned) existing.add(wordId) else existing.remove(wordId)
                        tx.set(
                            progressRef,
                            mapOf(
                                "learnedWordIds" to existing.toList(),
                                "learnedCount" to existing.size,
                                "updatedAt" to Timestamp.now()
                            ),
                            SetOptions.merge()
                        )
                    }.await()
                    return Result.success(if (learned) 1 else 0)
                }
            }

            val newSrsLevel = db.runTransaction { tx ->
                val wordSnap = tx.get(wordRef)
                if (!wordSnap.exists()) {
                    throw IllegalStateException("Không tìm thấy từ vựng cần cập nhật.")
                }

                val topicSnap = tx.get(topicRef)
                val wasLearned = wordSnap.getBoolean("isLearned") ?: false
                val prevLevel = (wordSnap.getLong("srsLevel") ?: 0L).toInt()
                val nextLevel = if (learned) {
                    (prevLevel + 1).coerceAtMost(SRS_INTERVAL_DAYS.lastIndex)
                } else {
                    0
                }

                val now = Timestamp.now()
                val intervalDays = SRS_INTERVAL_DAYS[nextLevel]
                val nextReview = Timestamp(Date.from(Instant.now().plusSeconds(intervalDays * SECONDS_PER_DAY)))

                tx.set(
                    wordRef,
                    mapOf(
                        "isLearned" to learned,
                        "srsLevel" to nextLevel,
                        "nextReviewAt" to nextReview,
                        "updatedAt" to now
                    ),
                    SetOptions.merge()
                )

                if (topicSnap.exists() && wasLearned != learned) {
                    val wordCount = (topicSnap.getLong("wordCount") ?: 0L).toInt().coerceAtLeast(1)
                    val prevLearnedCount = (topicSnap.getLong("learnedCount") ?: 0L).toInt()
                    val delta = if (learned) 1 else -1
                    val nextLearnedCount = (prevLearnedCount + delta).coerceIn(0, wordCount)

                    tx.set(
                        topicRef,
                        mapOf(
                            "learnedCount" to nextLearnedCount,
                            "updatedAt" to now
                        ),
                        SetOptions.merge()
                    )
                }

                nextLevel
            }.await()

            Result.success(newSrsLevel)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể lưu tiến độ học từ.")))
        }
    }

    /**
     * Đọc cài đặt "Tự động phát âm Flashcard" của người dùng từ `users/{uid}`.
     */
    suspend fun isAutoPronounceEnabled(): Boolean {
        val uid = FirebaseProvider.currentUid() ?: return true
        return runCatching {
            val doc = usersCol.document(uid).get().await()
            doc.getBoolean("autoPronounceFlashcard") ?: true
        }.getOrDefault(true)
    }

    /**
     * Cộng thưởng điểm XP và cập nhật chuỗi ngày học (`streakDays`, `lastStudyDate`) + `score_logs`
     * khi hoàn thành một phiên học Flashcard. Mỗi chủ đề chỉ cộng thưởng tối đa 1 lần/ngày.
     *
     * @return `true` nếu đã cộng thưởng mới, `false` nếu hôm nay đã nhận thưởng cho chủ đề này.
     */
    suspend fun recordStudySessionReward(
        topicId: String,
        points: Int = VOCAB_SESSION_POINTS
    ): Result<Boolean> {
        val uid = FirebaseProvider.currentUid() ?: return Result.success(false)
        if (topicId.isBlank() || points <= 0) return Result.success(false)

        return try {
            val today = LocalDate.now(vnZone)
            val dayKey = today.format(dayFmt)
            val yesterdayKey = today.minusDays(1).format(dayFmt)
            val monthKey = today.format(monthFmt)
            val refId = "${topicId}_$dayKey"
            val logId = "${uid}_VOCAB_$refId"
                .replace("/", "_")
                .replace(":", "_")

            val logRef = scoreLogsCol.document(logId)
            val userRef = usersCol.document(uid)

            val awarded = db.runTransaction { tx ->
                if (tx.get(logRef).exists()) return@runTransaction false

                val userSnap = tx.get(userRef)
                val prevDayKey = userSnap.getString("rankingDayKey").orEmpty()
                val prevMonthKey = userSnap.getString("rankingMonthKey").orEmpty()
                val prevDayXp = (userSnap.getLong("rankingDayXp") ?: 0L).toInt()
                val prevMonthXp = (userSnap.getLong("rankingMonthXp") ?: 0L).toInt()

                val nextDayXp = if (prevDayKey == dayKey) prevDayXp + points else points
                val nextMonthXp = if (prevMonthKey == monthKey) prevMonthXp + points else points

                val lastStudyDate = userSnap.getString("lastStudyDate").orEmpty()
                val prevStreak = (userSnap.getLong("streakDays") ?: 0L).toInt()
                val nextStreak = when (lastStudyDate) {
                    dayKey -> prevStreak.coerceAtLeast(1)
                    yesterdayKey -> prevStreak + 1
                    else -> 1
                }

                val now = Timestamp.now()

                tx.set(
                    logRef,
                    mapOf(
                        "uid" to uid,
                        "source" to SCORE_SOURCE_VOCAB,
                        "refId" to refId,
                        "points" to points,
                        "dayKey" to dayKey,
                        "monthKey" to monthKey,
                        "createdAt" to now
                    )
                )

                tx.set(
                    userRef,
                    mapOf(
                        "totalPoints" to FieldValue.increment(points.toLong()),
                        "rankingDayKey" to dayKey,
                        "rankingDayXp" to nextDayXp,
                        "rankingMonthKey" to monthKey,
                        "rankingMonthXp" to nextMonthXp,
                        "rankingLastAt" to now,
                        "lastStudyDate" to dayKey,
                        "streakDays" to nextStreak,
                        "updatedAt" to FieldValue.serverTimestamp()
                    ),
                    SetOptions.merge()
                )
                true
            }.await()

            Result.success(awarded)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể cập nhật điểm thưởng.")))
        }
    }

    private suspend fun loadAdminVocabCourseWithWords(courseId: String): Result<TopicDetailData?> {
        val courseRef = coursesCol.document(courseId)
        val courseDoc = courseRef.get().await()
        if (!courseDoc.exists()) return Result.success(null)

        val wordDocs = courseRef.collection(FirestoreCollections.WORDS)
            .get()
            .await()
            .documents

        val uid = FirebaseProvider.currentUid()
        val learnedIds = if (!uid.isNullOrBlank()) {
            runCatching {
                val progressDoc = usersCol.document(uid)
                    .collection(COURSE_PROGRESS_SUBCOL)
                    .document(courseId)
                    .get()
                    .await()
                (progressDoc.get("learnedWordIds") as? List<*>)
                    ?.mapNotNull { it?.toString() }
                    ?.toSet()
                    ?: emptySet()
            }.getOrDefault(emptySet())
        } else {
            emptySet()
        }

        val words = wordDocs
            .sortedByDescending { doc ->
                (doc.getTimestamp("addedAt") ?: doc.getTimestamp("createdAt"))?.seconds ?: 0L
            }
            .map { doc ->
                mapWordDoc(courseId, doc).copy(isLearned = doc.id in learnedIds)
            }

        val topic = mapTopicDoc(courseDoc).copy(
            wordCount = words.size,
            learnedCount = words.count { it.isLearned }
        )
        return Result.success(TopicDetailData(topic = topic, words = words))
    }

    private fun mapTopicDoc(doc: DocumentSnapshot): CustomTopicUiModel {
        val name = doc.getString("name")?.takeIf { it.isNotBlank() }
            ?: doc.getString("title")?.takeIf { it.isNotBlank() }
            ?: "Chủ đề từ vựng"
        val timestamp = doc.getTimestamp("createdAt") ?: doc.getTimestamp("updatedAt")
        val wordCount = (doc.getLong("wordCount") ?: 0L).toInt().coerceAtLeast(0)
        val learnedCount = (doc.getLong("learnedCount") ?: 0L).toInt().coerceIn(0, wordCount)

        return CustomTopicUiModel(
            id = doc.id,
            name = name,
            createdDate = formatDisplayDate(timestamp),
            wordCount = wordCount,
            learnedCount = learnedCount
        )
    }

    private fun mapWordDoc(topicId: String, doc: DocumentSnapshot): VocabWordUiModel {
        val word = doc.getString("word").orEmpty()
        val phonetic = doc.getString("phonetic")?.takeIf { it.isNotBlank() } ?: "/.../"
        val posTag = doc.getString("posTag")?.takeIf { it.isNotBlank() }
            ?: doc.getString("wordType")?.takeIf { it.isNotBlank() }
            ?: DEFAULT_POS_TAG
        val meaning = doc.getString("meaning")?.takeIf { it.isNotBlank() }
            ?: doc.getString("wordType").orEmpty()
        val example = doc.getString("example")?.takeIf { it.isNotBlank() }
            ?: "Example sentence with \"$word\"."
        val emoji = doc.getString("emoji")?.takeIf { it.isNotBlank() } ?: DEFAULT_EMOJI
        val isLearned = doc.getBoolean("isLearned") ?: false
        val srsLevel = (doc.getLong("srsLevel") ?: 0L).toInt().coerceAtLeast(0)

        return VocabWordUiModel(
            id = doc.id,
            topicId = topicId,
            word = word,
            phonetic = phonetic,
            posTag = posTag,
            meaning = meaning,
            example = example,
            emoji = emoji,
            isLearned = isLearned,
            srsLevel = srsLevel
        )
    }

    private fun formatDisplayDate(timestamp: Timestamp?): String {
        val instant = timestamp?.toDate()?.toInstant() ?: Instant.now()
        return instant.atZone(vnZone).toLocalDate().format(displayDateFmt)
    }

    companion object {
        const val VOCAB_SESSION_POINTS = 30
        private const val COURSE_PROGRESS_SUBCOL = "course_progress"
        private const val SCORE_SOURCE_VOCAB = "VOCAB"
        private const val DEFAULT_EMOJI = "📘"
        private const val DEFAULT_POS_TAG = "(n) Danh từ"
        private const val BATCH_DELETE_CHUNK_SIZE = 450
        private const val SECONDS_PER_DAY = 86_400L
        private val SRS_INTERVAL_DAYS = listOf(0L, 1L, 3L, 7L, 14L, 30L)
    }
}
