package com.example.auraenglish.room.repository

import com.example.auraenglish.core.firebase.FirebaseErrorMapper
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.example.auraenglish.grammar.repository.GrammarRepository
import com.example.auraenglish.room.data.InviteError
import com.example.auraenglish.room.data.InviteResult
import com.example.auraenglish.room.data.RoomMemberUiModel
import com.example.auraenglish.room.data.RoomQuestionUiModel
import com.example.auraenglish.room.data.RoomSessionConfig
import com.example.auraenglish.room.data.RoomSessionStore
import com.example.auraenglish.room.data.RoomStatus
import com.example.auraenglish.room.data.RoomTopic
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.random.Random

/**
 * Repository Cloud Firestore Realtime cho phân hệ Thi theo phòng nhóm (`rooms/{roomCode}` + `members/{uid}`).
 */
class RoomRepository(
    private val grammarRepository: GrammarRepository = GrammarRepository()
) {
    private val db get() = FirebaseProvider.db
    private val roomsCol get() = db.collection(FirestoreCollections.ROOMS)
    private val usersCol get() = db.collection(FirestoreCollections.USERS)
    private val scoreLogsCol get() = db.collection(FirestoreCollections.SCORE_LOGS)

    private val vnZone: ZoneId = ZoneId.of("Asia/Ho_Chi_Minh")
    private val dayFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val monthFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    fun currentUid(): String? = FirebaseProvider.currentUid()

    private fun requireUid(): String =
        FirebaseProvider.currentUid()
            ?: throw IllegalStateException("Vui lòng đăng nhập để sử dụng tính năng Thi theo phòng.")

    private data class UserBrief(
        val uid: String,
        val username: String,
        val fullName: String,
        val initials: String,
        val avatarUrl: String
    )

    /**
     * Bước 1: Tạo phòng thi mới trên Firestore (`rooms/{roomCode}` + `members/{uid}`).
     */
    suspend fun createRoom(
        roomName: String,
        topic: RoomTopic,
        questionCount: Int,
        durationMinutes: Int
    ): Result<RoomSessionConfig> {
        return try {
            val host = fetchCurrentUserBrief()
            val code = generateUniqueRoomCode()
            val questions = buildRoomQuestions(topic, questionCount)
            val resolvedName = roomName.trim().ifEmpty { "Phòng thi của ${host.fullName}" }
            val now = Timestamp.now()

            val roomRef = roomsCol.document(code)
            val hostMemberRef = roomRef.collection(FirestoreCollections.ROOM_MEMBERS).document(host.uid)

            val roomPayload = mapOf(
                "code" to code,
                "roomName" to resolvedName,
                "hostUid" to host.uid,
                "topicType" to topic.name,
                "topicName" to topic.label,
                "questionCount" to questions.size,
                "durationMinutes" to durationMinutes.coerceAtLeast(1),
                "maxMembers" to MAX_MEMBERS,
                "status" to RoomStatus.WAITING.name,
                "questions" to questions.map { q -> questionToMap(q) },
                "startedAt" to null,
                "createdAt" to now,
                "updatedAt" to now
            )

            val hostMemberPayload = mapOf(
                "uid" to host.uid,
                "username" to host.username,
                "fullName" to host.fullName,
                "initials" to host.initials,
                "avatarUrl" to host.avatarUrl,
                "isHost" to true,
                "isReady" to true,
                "hasSubmitted" to false,
                "correctCount" to 0,
                "totalQuestions" to questions.size,
                "score" to 0,
                "elapsedSeconds" to 0,
                "finishedAt" to null,
                "joinedAt" to now
            )

            val batch = db.batch()
            batch.set(roomRef, roomPayload)
            batch.set(hostMemberRef, hostMemberPayload)
            batch.commit().await()

            Result.success(
                RoomSessionConfig(
                    code = code,
                    roomName = resolvedName,
                    topic = topic,
                    questionCount = questions.size,
                    durationMinutes = durationMinutes.coerceAtLeast(1),
                    hostUid = host.uid,
                    status = RoomStatus.WAITING,
                    questions = questions
                )
            )
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tạo phòng thi mới."))
            )
        }
    }

    /**
     * Bước 2a: Tham gia phòng thi bằng mã 6 ký tự.
     */
    suspend fun joinRoomByCode(rawCode: String): Result<RoomSessionConfig> {
        return try {
            val guest = fetchCurrentUserBrief()
            val code = rawCode.trim().uppercase()
            if (code.length != ROOM_CODE_LENGTH) {
                return Result.failure(IllegalArgumentException("Mã phòng phải gồm đúng 6 ký tự."))
            }

            val roomRef = roomsCol.document(code)
            val roomDoc = roomRef.get().await()
            if (!roomDoc.exists()) {
                return Result.failure(IllegalArgumentException("Không tìm thấy phòng có mã $code."))
            }

            val roomConfig = mapRoomDoc(roomDoc)
            val membersCol = roomRef.collection(FirestoreCollections.ROOM_MEMBERS)
            val membersSnap = membersCol.get().await()
            val alreadyInRoom = membersSnap.documents.any { it.id == guest.uid }

            if (!alreadyInRoom) {
                if (roomConfig.status != RoomStatus.WAITING) {
                    return Result.failure(IllegalStateException("Phòng $code đã bắt đầu thi hoặc đã kết thúc."))
                }
                if (membersSnap.size() >= MAX_MEMBERS) {
                    return Result.failure(IllegalStateException("Phòng $code đã đủ tối đa $MAX_MEMBERS thành viên."))
                }

                val now = Timestamp.now()
                val guestPayload = mapOf(
                    "uid" to guest.uid,
                    "username" to guest.username,
                    "fullName" to guest.fullName,
                    "initials" to guest.initials,
                    "avatarUrl" to guest.avatarUrl,
                    "isHost" to false,
                    "isReady" to false,
                    "hasSubmitted" to false,
                    "correctCount" to 0,
                    "totalQuestions" to roomConfig.questionCount,
                    "score" to 0,
                    "elapsedSeconds" to 0,
                    "finishedAt" to null,
                    "joinedAt" to now
                )

                val batch = db.batch()
                batch.set(membersCol.document(guest.uid), guestPayload)
                batch.update(roomRef, "updatedAt", now)
                batch.commit().await()
            }

            Result.success(roomConfig)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tham gia phòng thi."))
            )
        }
    }

    /**
     * Bước 2b: Chủ phòng mời thành viên thật bằng `username` (hoặc `email`) có trong `users`.
     */
    suspend fun inviteMemberByUsername(roomCode: String, rawUsername: String): InviteResult {
        val cleanInput = rawUsername.trim()
        if (cleanInput.isEmpty()) {
            return InviteResult.Failure(InviteError.EMPTY)
        }

        return try {
            val currentUid = requireUid()
            val code = roomCode.trim().uppercase()
            val roomRef = roomsCol.document(code)
            val roomDoc = roomRef.get().await()
            if (!roomDoc.exists()) {
                return InviteResult.Failure(InviteError.NETWORK)
            }

            val roomConfig = mapRoomDoc(roomDoc)
            val membersCol = roomRef.collection(FirestoreCollections.ROOM_MEMBERS)
            val membersSnap = membersCol.get().await()
            if (membersSnap.size() >= MAX_MEMBERS) {
                return InviteResult.Failure(InviteError.ROOM_FULL)
            }

            val normalizedKey = cleanInput.lowercase()
            var targetDoc = usersCol
                .whereEqualTo("username", normalizedKey)
                .limit(1)
                .get()
                .await()
                .documents
                .firstOrNull()

            if (targetDoc == null && normalizedKey.contains("@")) {
                targetDoc = usersCol
                    .whereEqualTo("email", normalizedKey)
                    .limit(1)
                    .get()
                    .await()
                    .documents
                    .firstOrNull()
            }

            if (targetDoc == null) {
                return InviteResult.Failure(InviteError.NOT_FOUND)
            }

            val targetUid = targetDoc.id
            if (membersSnap.documents.any { it.id == targetUid }) {
                return InviteResult.Failure(InviteError.DUPLICATE)
            }

            val targetUsername = targetDoc.getString("username").orEmpty().ifBlank { normalizedKey }
            val targetName = targetDoc.getString("fullName")?.takeIf { it.isNotBlank() } ?: targetUsername
            val targetAvatar = targetDoc.getString("avatarUrl").orEmpty()
            val targetInitials = computeInitials(targetName)
            val now = Timestamp.now()

            val memberPayload = mapOf(
                "uid" to targetUid,
                "username" to targetUsername,
                "fullName" to targetName,
                "initials" to targetInitials,
                "avatarUrl" to targetAvatar,
                "isHost" to false,
                "isReady" to true,
                "hasSubmitted" to false,
                "correctCount" to 0,
                "totalQuestions" to roomConfig.questionCount,
                "score" to 0,
                "elapsedSeconds" to 0,
                "finishedAt" to null,
                "joinedAt" to now
            )

            val batch = db.batch()
            batch.set(membersCol.document(targetUid), memberPayload)
            batch.update(roomRef, "updatedAt", now)
            batch.commit().await()

            InviteResult.Success(
                RoomMemberUiModel(
                    id = targetUid,
                    name = targetName,
                    initials = targetInitials,
                    isHost = false,
                    isCurrentUser = targetUid == currentUid,
                    isReady = true,
                    username = targetUsername,
                    avatarUrl = targetAvatar,
                    totalQuestions = roomConfig.questionCount
                )
            )
        } catch (_: Exception) {
            InviteResult.Failure(InviteError.NETWORK)
        }
    }

    /**
     * Tải cấu hình phòng 1 lần (dùng cho màn làm bài và xếp hạng).
     */
    suspend fun loadRoom(roomCode: String): Result<RoomSessionConfig> {
        return try {
            val code = roomCode.trim().uppercase()
            val doc = roomsCol.document(code).get().await()
            if (!doc.exists()) {
                return Result.failure(IllegalArgumentException("Phòng $code không tồn tại hoặc đã đóng."))
            }
            Result.success(mapRoomDoc(doc))
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tải thông tin phòng thi."))
            )
        }
    }

    /**
     * Lắng nghe Realtime thông tin phòng `rooms/{roomCode}` (trạng thái WAITING / IN_PROGRESS / FINISHED, chủ phòng).
     */
    fun observeRoom(
        roomCode: String,
        onUpdate: (RoomSessionConfig) -> Unit,
        onDeleted: () -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {
        val code = roomCode.trim().uppercase()
        return roomsCol.document(code).addSnapshotListener { snap, error ->
            if (error != null) {
                onError(FirebaseErrorMapper.toUserMessage(error, "Mất kết nối tới phòng thi."))
                return@addSnapshotListener
            }
            if (snap == null || !snap.exists()) {
                onDeleted()
                return@addSnapshotListener
            }
            onUpdate(mapRoomDoc(snap))
        }
    }

    /**
     * Lắng nghe Realtime danh sách thành viên trong `rooms/{roomCode}/members`.
     */
    fun observeMembers(
        roomCode: String,
        onUpdate: (List<RoomMemberUiModel>) -> Unit,
        onError: (String) -> Unit
    ): ListenerRegistration {
        val code = roomCode.trim().uppercase()
        val myUid = FirebaseProvider.currentUid()
        return roomsCol.document(code)
            .collection(FirestoreCollections.ROOM_MEMBERS)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(FirebaseErrorMapper.toUserMessage(error, "Không thể đồng bộ danh sách thành viên."))
                    return@addSnapshotListener
                }
                val docs = snap?.documents.orEmpty()
                val sorted = docs
                    .sortedWith(
                        compareByDescending<DocumentSnapshot> { it.getBoolean("isHost") == true }
                            .thenBy { it.getTimestamp("joinedAt")?.seconds ?: 0L }
                    )
                    .map { doc -> mapMemberDoc(doc, myUid) }
                onUpdate(sorted)
            }
    }

    /**
     * Thành viên đổi trạng thái Sẵn sàng / Hủy sẵn sàng.
     */
    suspend fun toggleReady(roomCode: String, nextReady: Boolean): Result<Boolean> {
        return try {
            val uid = requireUid()
            val code = roomCode.trim().uppercase()
            val roomRef = roomsCol.document(code)
            val memberRef = roomRef.collection(FirestoreCollections.ROOM_MEMBERS).document(uid)
            val now = Timestamp.now()

            val batch = db.batch()
            batch.set(memberRef, mapOf("isReady" to nextReady), SetOptions.merge())
            batch.update(roomRef, "updatedAt", now)
            batch.commit().await()

            Result.success(nextReady)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể cập nhật trạng thái sẵn sàng."))
            )
        }
    }

    /**
     * Chủ phòng mời 1 thành viên ra khỏi phòng.
     */
    suspend fun kickMember(roomCode: String, targetUid: String): Result<Unit> {
        return try {
            val uid = requireUid()
            val code = roomCode.trim().uppercase()
            val roomRef = roomsCol.document(code)
            val roomDoc = roomRef.get().await()
            if (!roomDoc.exists()) return Result.success(Unit)

            if (roomDoc.getString("hostUid") != uid) {
                return Result.failure(IllegalAccessException("Chỉ chủ phòng mới có quyền mời thành viên ra khỏi phòng."))
            }
            if (targetUid == uid) return Result.success(Unit)

            val batch = db.batch()
            batch.delete(roomRef.collection(FirestoreCollections.ROOM_MEMBERS).document(targetUid))
            batch.update(roomRef, "updatedAt", Timestamp.now())
            batch.commit().await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể mời thành viên ra khỏi phòng."))
            )
        }
    }

    /**
     * Rời phòng: xóa `members/{uid}`. Nếu là chủ phòng rời đi thì chuyển quyền cho người kế tiếp hoặc xóa phòng nếu trống.
     */
    suspend fun leaveRoom(roomCode: String): Result<Unit> {
        return try {
            val uid = FirebaseProvider.currentUid() ?: return Result.success(Unit)
            val code = roomCode.trim().uppercase()
            val roomRef = roomsCol.document(code)
            val roomDoc = roomRef.get().await()
            if (!roomDoc.exists()) return Result.success(Unit)

            val membersCol = roomRef.collection(FirestoreCollections.ROOM_MEMBERS)
            val membersSnap = membersCol.get().await()
            val remaining = membersSnap.documents
                .filter { it.id != uid }
                .sortedBy { it.getTimestamp("joinedAt")?.seconds ?: 0L }

            val now = Timestamp.now()
            val batch = db.batch()
            batch.delete(membersCol.document(uid))

            if (remaining.isEmpty()) {
                batch.delete(roomRef)
            } else if (roomDoc.getString("hostUid") == uid) {
                val nextHost = remaining.first()
                batch.update(
                    roomRef,
                    mapOf(
                        "hostUid" to nextHost.id,
                        "updatedAt" to now
                    )
                )
                batch.set(
                    nextHost.reference,
                    mapOf(
                        "isHost" to true,
                        "isReady" to true
                    ),
                    SetOptions.merge()
                )
            } else {
                batch.update(roomRef, "updatedAt", now)
            }

            batch.commit().await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể rời khỏi phòng thi."))
            )
        }
    }

    /**
     * Chủ phòng bắt đầu bài thi: reset điểm cũ của tất cả thành viên và chuyển `status = IN_PROGRESS`.
     */
    suspend fun startExam(roomCode: String): Result<Unit> {
        return try {
            val uid = requireUid()
            val code = roomCode.trim().uppercase()
            val roomRef = roomsCol.document(code)
            val roomDoc = roomRef.get().await()
            if (!roomDoc.exists()) {
                return Result.failure(IllegalStateException("Phòng thi không còn tồn tại."))
            }
            if (roomDoc.getString("hostUid") != uid) {
                return Result.failure(IllegalAccessException("Chỉ chủ phòng mới có quyền bắt đầu bài thi."))
            }

            val membersSnap = roomRef.collection(FirestoreCollections.ROOM_MEMBERS).get().await()
            val allReady = membersSnap.documents.all { doc ->
                doc.getBoolean("isHost") == true || doc.getBoolean("isReady") == true
            }
            if (!allReady) {
                return Result.failure(IllegalStateException("Vui lòng chờ tất cả thành viên sẵn sàng."))
            }

            val questionCount = (roomDoc.getLong("questionCount") ?: 5L).toInt().coerceAtLeast(1)
            val now = Timestamp.now()
            val batch = db.batch()
            batch.update(
                roomRef,
                mapOf(
                    "status" to RoomStatus.IN_PROGRESS.name,
                    "startedAt" to now,
                    "updatedAt" to now
                )
            )
            membersSnap.documents.forEach { memberDoc ->
                batch.set(
                    memberDoc.reference,
                    mapOf(
                        "hasSubmitted" to false,
                        "correctCount" to 0,
                        "totalQuestions" to questionCount,
                        "score" to 0,
                        "elapsedSeconds" to 0,
                        "finishedAt" to null
                    ),
                    SetOptions.merge()
                )
            }
            batch.commit().await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể bắt đầu bài thi."))
            )
        }
    }

    /**
     * Nộp bài thi phòng nhóm: chấm điểm, lưu kết quả lên `rooms/{code}/members/{uid}`,
     * cộng thưởng XP (`score / 10 + 50`) vào `users/{uid}` + `score_logs` (`source = "ROOM"`).
     *
     * @return Số XP thực tế được cộng cho ván thi này.
     */
    suspend fun submitExam(
        roomCode: String,
        startedAtMillis: Long,
        questions: List<RoomQuestionUiModel>,
        userAnswers: Map<Int, Int>,
        elapsedSeconds: Int
    ): Result<Int> {
        return try {
            val uid = requireUid()
            val code = roomCode.trim().uppercase()
            val totalQuestions = questions.size
            val correctCount = questions.count { q -> userAnswers[q.id] == q.correctIndex }
            val score = correctCount * POINTS_PER_CORRECT
            val safeElapsed = elapsedSeconds.coerceAtLeast(1)
            val now = Timestamp.now()

            val roomRef = roomsCol.document(code)
            val membersCol = roomRef.collection(FirestoreCollections.ROOM_MEMBERS)

            membersCol.document(uid).set(
                mapOf(
                    "hasSubmitted" to true,
                    "correctCount" to correctCount,
                    "totalQuestions" to totalQuestions,
                    "score" to score,
                    "elapsedSeconds" to safeElapsed,
                    "finishedAt" to now
                ),
                SetOptions.merge()
            ).await()

            // Nếu tất cả thành viên đã nộp -> cập nhật trạng thái phòng thành FINISHED
            runCatching {
                val allMembers = membersCol.get().await().documents
                if (allMembers.isNotEmpty() && allMembers.all { it.getBoolean("hasSubmitted") == true }) {
                    roomRef.update(
                        mapOf(
                            "status" to RoomStatus.FINISHED.name,
                            "updatedAt" to now
                        )
                    ).await()
                }
            }

            val xpBonus = score / 10 + BASE_ROOM_XP
            val roundKey = if (startedAtMillis > 0L) startedAtMillis.toString() else todayKey()
            val awarded = runCatching {
                recordRoomReward(uid = uid, refId = "${code}_$roundKey", points = xpBonus)
            }.getOrDefault(false)

            Result.success(if (awarded) xpBonus else 0)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể nộp bài thi phòng nhóm."))
            )
        }
    }

    /**
     * Chủ phòng khởi tạo ván mới (Rematch): đổi bộ câu hỏi mới, đặt lại `status = WAITING` và reset điểm thành viên.
     */
    suspend fun resetRoomForRematch(roomCode: String): Result<Unit> {
        return try {
            val uid = requireUid()
            val code = roomCode.trim().uppercase()
            val roomRef = roomsCol.document(code)
            val roomDoc = roomRef.get().await()
            if (!roomDoc.exists()) {
                return Result.failure(IllegalStateException("Phòng thi không còn tồn tại."))
            }

            // Chỉ chủ phòng reset trạng thái chung; thành viên khác chỉ cần quay lại phòng chờ
            if (roomDoc.getString("hostUid") != uid) {
                return Result.success(Unit)
            }

            val config = mapRoomDoc(roomDoc)
            val newQuestions = buildRoomQuestions(config.topic, config.questionCount)
            val membersSnap = roomRef.collection(FirestoreCollections.ROOM_MEMBERS).get().await()
            val now = Timestamp.now()

            val batch = db.batch()
            batch.update(
                roomRef,
                mapOf(
                    "status" to RoomStatus.WAITING.name,
                    "startedAt" to null,
                    "questionCount" to newQuestions.size,
                    "questions" to newQuestions.map { q -> questionToMap(q) },
                    "updatedAt" to now
                )
            )
            membersSnap.documents.forEach { memberDoc ->
                val isHost = memberDoc.getBoolean("isHost") == true
                batch.set(
                    memberDoc.reference,
                    mapOf(
                        "isReady" to isHost,
                        "hasSubmitted" to false,
                        "correctCount" to 0,
                        "totalQuestions" to newQuestions.size,
                        "score" to 0,
                        "elapsedSeconds" to 0,
                        "finishedAt" to null
                    ),
                    SetOptions.merge()
                )
            }
            batch.commit().await()

            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(
                Exception(FirebaseErrorMapper.toUserMessage(e, "Không thể tạo ván thi mới."))
            )
        }
    }

    // --- Helper nội bộ ---

    private suspend fun recordRoomReward(uid: String, refId: String, points: Int): Boolean {
        if (points <= 0) return false
        val today = LocalDate.now(vnZone)
        val dayKey = today.format(dayFmt)
        val yesterdayKey = today.minusDays(1).format(dayFmt)
        val monthKey = today.format(monthFmt)
        val logId = "${uid}_${SCORE_SOURCE_ROOM}_$refId"
            .replace("/", "_")
            .replace(":", "_")

        val logRef = scoreLogsCol.document(logId)
        val userRef = usersCol.document(uid)

        return db.runTransaction { tx ->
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
                    "source" to SCORE_SOURCE_ROOM,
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
    }

    private fun todayKey(): String = LocalDate.now(vnZone).format(dayFmt)

    private suspend fun fetchCurrentUserBrief(): UserBrief {
        val uid = requireUid()
        val authUser = FirebaseProvider.auth.currentUser
        val doc = runCatching { usersCol.document(uid).get().await() }.getOrNull()

        val fullName = doc?.getString("fullName")?.takeIf { it.isNotBlank() }
            ?: authUser?.displayName?.takeIf { it.isNotBlank() }
            ?: authUser?.email?.substringBefore("@")?.takeIf { it.isNotBlank() }
            ?: "Học viên"

        val username = doc?.getString("username")?.takeIf { it.isNotBlank() }
            ?: authUser?.email?.substringBefore("@")?.lowercase().orEmpty()

        val avatarUrl = doc?.getString("avatarUrl").orEmpty()

        return UserBrief(
            uid = uid,
            username = username,
            fullName = fullName,
            initials = computeInitials(fullName),
            avatarUrl = avatarUrl
        )
    }

    private suspend fun generateUniqueRoomCode(): String {
        repeat(10) {
            val candidate = buildString(ROOM_CODE_LENGTH) {
                repeat(ROOM_CODE_LENGTH) {
                    append(ROOM_CODE_CHARS[Random.nextInt(ROOM_CODE_CHARS.length)])
                }
            }
            val exists = roomsCol.document(candidate).get().await().exists()
            if (!exists) return candidate
        }
        return "RM${System.currentTimeMillis().toString().takeLast(4)}"
    }

    private suspend fun buildRoomQuestions(
        topic: RoomTopic,
        requestedCount: Int
    ): List<RoomQuestionUiModel> {
        val targetCount = requestedCount.coerceAtLeast(1)
        val merged = mutableListOf<RoomQuestionUiModel>()

        if (topic == RoomTopic.GRAMMAR) {
            val remoteGrammar = grammarRepository.loadQuestionPool(targetCount).getOrDefault(emptyList())
            remoteGrammar.forEach { q ->
                merged.add(
                    RoomQuestionUiModel(
                        id = q.id,
                        number = q.number,
                        question = q.question,
                        options = q.options,
                        correctIndex = q.correctIndex
                    )
                )
            }
        }

        if (merged.size < targetCount) {
            val existingTexts = merged.map { it.question.trim().lowercase() }.toSet()
            val fallback = RoomSessionStore.getDefaultQuestionBank(topic)
                .filter { it.question.trim().lowercase() !in existingTexts }
                .shuffled()
            merged.addAll(fallback.take(targetCount - merged.size))
        }

        return merged.take(targetCount).mapIndexed { index, q ->
            q.copy(id = index + 1, number = index + 1)
        }
    }

    private fun questionToMap(q: RoomQuestionUiModel): Map<String, Any> = mapOf(
        "id" to q.id,
        "number" to q.number,
        "question" to q.question,
        "options" to q.options,
        "correctIndex" to q.correctIndex
    )

    private fun mapRoomDoc(doc: DocumentSnapshot): RoomSessionConfig {
        val code = doc.getString("code")?.takeIf { it.isNotBlank() } ?: doc.id
        val roomName = doc.getString("roomName")?.takeIf { it.isNotBlank() } ?: "Phòng thi #$code"
        val hostUid = doc.getString("hostUid").orEmpty()

        val topic = runCatching {
            RoomTopic.valueOf(doc.getString("topicType").orEmpty())
        }.getOrDefault(RoomTopic.VOCAB)

        val status = runCatching {
            RoomStatus.valueOf(doc.getString("status").orEmpty())
        }.getOrDefault(RoomStatus.WAITING)

        val durationMinutes = (doc.getLong("durationMinutes") ?: 5L).toInt().coerceAtLeast(1)
        val startedAtMillis = doc.getTimestamp("startedAt")?.toDate()?.time ?: 0L

        val rawQuestions = doc.get("questions") as? List<*>
        val questions = rawQuestions.orEmpty().mapIndexedNotNull { idx, item ->
            val map = item as? Map<*, *> ?: return@mapIndexedNotNull null
            val qText = (map["question"] as? String).orEmpty()
            val opts = (map["options"] as? List<*>)?.map { it?.toString().orEmpty() }.orEmpty()
            if (qText.isBlank() || opts.size < 4) return@mapIndexedNotNull null
            val number = (map["number"] as? Number)?.toInt() ?: (idx + 1)
            val id = (map["id"] as? Number)?.toInt() ?: number
            val correctIdx = ((map["correctIndex"] as? Number)?.toInt() ?: 0).coerceIn(0, opts.lastIndex)
            RoomQuestionUiModel(
                id = id,
                number = number,
                question = qText,
                options = opts,
                correctIndex = correctIdx
            )
        }

        val questionCount = questions.size.takeIf { it > 0 }
            ?: (doc.getLong("questionCount") ?: 5L).toInt().coerceAtLeast(1)

        return RoomSessionConfig(
            code = code,
            roomName = roomName,
            topic = topic,
            questionCount = questionCount,
            durationMinutes = durationMinutes,
            hostUid = hostUid,
            status = status,
            startedAtMillis = startedAtMillis,
            questions = questions
        )
    }

    private fun mapMemberDoc(doc: DocumentSnapshot, currentUid: String?): RoomMemberUiModel {
        val uid = doc.getString("uid")?.takeIf { it.isNotBlank() } ?: doc.id
        val username = doc.getString("username").orEmpty()
        val fullName = doc.getString("fullName")?.takeIf { it.isNotBlank() }
            ?: username.ifBlank { "Học viên" }
        val initials = doc.getString("initials")?.takeIf { it.isNotBlank() }
            ?: computeInitials(fullName)

        return RoomMemberUiModel(
            id = uid,
            name = fullName,
            initials = initials,
            isHost = doc.getBoolean("isHost") == true,
            isCurrentUser = !currentUid.isNullOrBlank() && uid == currentUid,
            isReady = doc.getBoolean("isReady") == true,
            username = username,
            avatarUrl = doc.getString("avatarUrl").orEmpty(),
            hasSubmitted = doc.getBoolean("hasSubmitted") == true,
            correctCount = (doc.getLong("correctCount") ?: 0L).toInt().coerceAtLeast(0),
            totalQuestions = (doc.getLong("totalQuestions") ?: 0L).toInt().coerceAtLeast(0),
            score = (doc.getLong("score") ?: 0L).toInt().coerceAtLeast(0),
            elapsedSeconds = (doc.getLong("elapsedSeconds") ?: 0L).toInt().coerceAtLeast(0)
        )
    }

    private fun computeInitials(name: String): String {
        val parts = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return when {
            parts.size >= 2 -> "${parts.first().first()}${parts.last().first()}".uppercase()
            parts.size == 1 -> parts.first().take(2).uppercase()
            else -> "HV"
        }
    }

    companion object {
        const val MAX_MEMBERS = 4
        private const val ROOM_CODE_LENGTH = 6
        private const val ROOM_CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private const val POINTS_PER_CORRECT = 100
        private const val BASE_ROOM_XP = 50
        private const val SCORE_SOURCE_ROOM = "ROOM"
    }
}
