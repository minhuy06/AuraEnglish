package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

// Service quản lý bộ đề & Cửa hàng trên Firestore (`toeic_exams`)
class AdminExamShopRepository {

    private val collection = FirebaseProvider.db.collection(FirestoreCollections.TOEIC_EXAMS)

    /**
     * Part 1–2: `options` chỉ là ["A","B","C","D"] (hoặc 3 chữ Part 2),
     * nội dung chấm/xem lại nằm ở `answerKey`. `hideOptions` mặc định true với Part 1–2.
     */
    private fun resolveImportOptions(
        obj: JSONObject,
        part: Int,
        groupHideOptions: Boolean?
    ): Pair<List<String>, Boolean> {
        val hideOptions = when {
            obj.has("hideOptions") -> obj.optBoolean("hideOptions")
            groupHideOptions != null -> groupHideOptions
            else -> part in 1..2
        }
        val answerKeyArr = obj.optJSONArray("answerKey")
        val optionsArr = obj.optJSONArray("options")
        val fromAnswerKey = if (answerKeyArr != null && answerKeyArr.length() > 0) {
            (0 until answerKeyArr.length()).map { answerKeyArr.optString(it, "").trim() }
        } else {
            emptyList()
        }
        val fromOptions = if (optionsArr != null && optionsArr.length() > 0) {
            (0 until optionsArr.length()).map { optionsArr.optString(it, "").trim() }
        } else {
            emptyList()
        }
        val stored = when {
            fromAnswerKey.isNotEmpty() -> fromAnswerKey
            fromOptions.isNotEmpty() -> fromOptions
            else -> emptyList()
        }
        return stored to hideOptions
    }

    // Lắng nghe realtime danh sách bộ đề (đồng bộ tức thì với Cửa hàng học viên)
    fun observeExamSets(
        onUpdate: (List<ExamSetUiModel>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return collection
            .orderBy(ExamSetUiModel.FIELD_CREATED_AT, Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val docs = snapshot?.documents.orEmpty()
                val items = docs.mapNotNull { doc ->
                    val data = doc.data ?: return@mapNotNull null
                    val model = ExamSetUiModel.fromMap(doc.id, data)
                    if (model.isDeleted) null else model
                }.mapIndexed { idx, item ->
                    item.copy(index = (idx + 1).toString().padStart(2, '0'))
                }
                onUpdate(items)
            }
    }

    // Lấy danh sách bộ đề 1 lần kèm bộ lọc trạng thái & từ khóa tìm kiếm
    suspend fun getExamSets(
        query: String = "",
        filter: ExamShopFilter = ExamShopFilter.ALL
    ): Result<List<ExamSetUiModel>> {
        return try {
            val snapshot = collection
                .orderBy(ExamSetUiModel.FIELD_CREATED_AT, Query.Direction.DESCENDING)
                .get()
                .await()

            val allItems = snapshot.documents.mapNotNull { doc ->
                val data = doc.data ?: return@mapNotNull null
                val model = ExamSetUiModel.fromMap(doc.id, data)
                if (model.isDeleted) null else model
            }

            Result.success(applyFilterAndSearch(allItems, query, filter))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun applyFilterAndSearch(
        items: List<ExamSetUiModel>,
        query: String,
        filter: ExamShopFilter
    ): List<ExamSetUiModel> {
        val keyword = query.trim().lowercase()
        return items
            .filter { item ->
                when (filter) {
                    ExamShopFilter.ALL -> true
                    ExamShopFilter.SHOP_PAID -> item.isPaid
                    ExamShopFilter.FREE -> !item.isPaid
                    ExamShopFilter.SELLING -> item.status == ExamShopStatus.SELLING
                    ExamShopFilter.STOPPED -> item.status == ExamShopStatus.STOPPED
                }
            }
            .filter { item ->
                if (keyword.isEmpty()) true
                else item.title.lowercase().contains(keyword) ||
                    item.description.lowercase().contains(keyword)
            }
            .mapIndexed { idx, item ->
                item.copy(index = (idx + 1).toString().padStart(2, '0'))
            }
    }

    // Thêm mới bộ đề thi lên Firestore
    suspend fun createExamSet(
        title: String,
        isPaid: Boolean,
        price: Long,
        examCount: Int,
        questionCount: Int,
        description: String,
        questionIds: List<String> = emptyList()
    ): Result<String> {
        return try {
            val docRef = collection.document()
            val normalizedPrice = if (isPaid) price.coerceAtLeast(0L) else 0L
            val normalizedQCount = if (questionIds.isNotEmpty()) questionIds.size else questionCount.coerceAtLeast(0)
            val model = ExamSetUiModel(
                id = docRef.id,
                title = title.trim(),
                description = description.trim(),
                isPaid = isPaid,
                price = normalizedPrice,
                status = ExamShopStatus.SELLING,
                examCount = examCount.coerceAtLeast(0),
                questionCount = normalizedQCount,
                questionIds = questionIds
            )
            docRef.set(model.toFirestoreMap(isNew = true)).await()
            Result.success(docRef.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Chỉnh sửa thông tin bộ đề thi
    suspend fun updateExamSet(
        examId: String,
        title: String,
        examCount: Int,
        questionCount: Int,
        description: String
    ): Result<Unit> {
        return try {
            val updates = mapOf<String, Any>(
                ExamSetUiModel.FIELD_TITLE to title.trim(),
                ExamSetUiModel.FIELD_EXAM_COUNT to examCount.coerceAtLeast(0),
                ExamSetUiModel.FIELD_QUESTION_COUNT to questionCount.coerceAtLeast(0),
                ExamSetUiModel.FIELD_DESCRIPTION to description.trim(),
                ExamSetUiModel.FIELD_UPDATED_AT to Timestamp.now()
            )
            collection.document(examId).update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Cập nhật giá bán & mô tả cho bộ đề trả phí
    suspend fun updatePriceAndInfo(
        examId: String,
        price: Long,
        description: String
    ): Result<Unit> {
        return try {
            val updates = mapOf<String, Any>(
                ExamSetUiModel.FIELD_PRICE to price.coerceAtLeast(0L),
                ExamSetUiModel.FIELD_DESCRIPTION to description.trim(),
                ExamSetUiModel.FIELD_UPDATED_AT to Timestamp.now()
            )
            collection.document(examId).update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Gán danh sách câu hỏi vào bộ đề và cập nhật số lượng câu hỏi
    suspend fun assignQuestions(
        examId: String,
        questionIds: List<String>
    ): Result<Unit> {
        return try {
            val distinctIds = questionIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val updates = mapOf<String, Any>(
                ExamSetUiModel.FIELD_QUESTION_IDS to distinctIds,
                ExamSetUiModel.FIELD_QUESTION_COUNT to distinctIds.size,
                ExamSetUiModel.FIELD_UPDATED_AT to Timestamp.now()
            )
            collection.document(examId).update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Ngừng bán hoặc Mở bán lại (không ảnh hưởng quyền truy cập của học viên đã mua)
    suspend fun updateSellingStatus(
        examId: String,
        selling: Boolean
    ): Result<Unit> {
        return try {
            val newStatus = if (selling) ExamShopStatus.SELLING else ExamShopStatus.STOPPED
            val updates = mapOf<String, Any>(
                ExamSetUiModel.FIELD_STATUS to newStatus.value,
                ExamSetUiModel.FIELD_UPDATED_AT to Timestamp.now()
            )
            collection.document(examId).update(updates).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Xóa bộ đề an toàn:
    // - Nếu đã có học viên mua (purchaseCount > 0) → soft delete (isDeleted = true, status = STOPPED)
    //   để học viên đã mua vẫn giữ nguyên quyền truy cập.
    // - Nếu chưa có ai mua → xóa hẳn document khỏi Firestore.
    suspend fun deleteExamSetSafely(examId: String): Result<Boolean> {
        return try {
            val docRef = collection.document(examId)
            val snapshot = docRef.get().await()
            val purchaseCount = (snapshot.get(ExamSetUiModel.FIELD_PURCHASE_COUNT) as? Number)?.toInt() ?: 0

            if (purchaseCount > 0) {
                docRef.update(
                    mapOf<String, Any>(
                        ExamSetUiModel.FIELD_IS_DELETED to true,
                        ExamSetUiModel.FIELD_STATUS to ExamShopStatus.STOPPED.value,
                        ExamSetUiModel.FIELD_UPDATED_AT to Timestamp.now()
                    )
                ).await()
                Result.success(true) // soft-deleted
            } else {
                docRef.delete().await()
                Result.success(false) // hard-deleted
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Import hàng loạt câu hỏi (hỗ trợ cả 2 định dạng:
    // 1) Dạng nhóm đầy đủ 7 Part: { "groups": [ { "part": 1..7, "passage": "...", "imageUrl": "...", "audioUrl": "...", "questions": [...] } ] }
    // 2) Dạng mảng phẳng (Part 5): [ { "part": 5, "content": "...", "options": [...], "correctIndex": 0, "explanation": "..." } ]
    suspend fun importQuestionsFromJson(
        examId: String,
        rawJson: String
    ): Result<Int> {
        return try {
            val trimmed = rawJson.trim()
            val examRef = collection.document(examId)
            val questionsCol = examRef.collection(FirestoreCollections.QUESTIONS)
            val batch = FirebaseProvider.db.batch()
            val addedIds = mutableListOf<String>()
            val now = Timestamp.now()
            var orderCounter = 0

            fun appendQuestion(
                obj: JSONObject,
                defaultPart: Int,
                groupId: String,
                groupPassage: String,
                groupImageUrl: String,
                groupAudioUrl: String,
                groupHideOptions: Boolean?
            ): Result<Unit> {
                orderCounter++
                val part = obj.optInt("part", defaultPart).coerceIn(1, 7)
                val content = obj.optString("content", "").trim()
                if (content.isEmpty() && part !in 1..2) {
                    return Result.failure(IllegalArgumentException("Câu hỏi #$orderCounter (Part $part) thiếu trường 'content'."))
                }

                val (options, hideOptions) = resolveImportOptions(obj, part, groupHideOptions)
                val minOptions = if (part == 2) 3 else 4
                if (options.size < minOptions) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Câu hỏi #$orderCounter (Part $part) cần 'answerKey' hoặc 'options' (≥$minOptions)."
                        )
                    )
                }

                val correctIndex = obj.optInt("correctIndex", 0).coerceIn(0, options.lastIndex)
                val explanation = obj.optString("explanation", "").trim()
                val passage = obj.optString("passage", groupPassage).trim()
                val imageUrl = obj.optString("imageUrl", groupImageUrl).trim()
                val audioUrl = obj.optString("audioUrl", groupAudioUrl).trim()

                val qRef = questionsCol.document()
                addedIds.add(qRef.id)
                val docData = mutableMapOf<String, Any>(
                    "part" to part,
                    "order" to orderCounter,
                    "groupId" to groupId,
                    "content" to content,
                    "options" to options,
                    "hideOptions" to hideOptions,
                    "correctIndex" to correctIndex,
                    "explanation" to explanation,
                    "createdAt" to now
                )
                if (passage.isNotEmpty()) docData["passage"] = passage
                if (imageUrl.isNotEmpty()) docData["imageUrl"] = imageUrl
                if (audioUrl.isNotEmpty()) docData["audioUrl"] = audioUrl

                batch.set(qRef, docData)
                return Result.success(Unit)
            }

            if (trimmed.startsWith("{")) {
                val root = JSONObject(trimmed)
                val groups = root.optJSONArray("groups")
                    ?: return Result.failure(IllegalArgumentException("JSON object cần có mảng 'groups'."))
                if (groups.length() == 0) {
                    return Result.failure(IllegalArgumentException("Mảng 'groups' đang rỗng."))
                }

                for (g in 0 until groups.length()) {
                    val groupObj = groups.getJSONObject(g)
                    val groupPart = groupObj.optInt("part", 5)
                    val groupId = groupObj.optString("groupId", "p${groupPart}_g${g + 1}")
                    val groupPassage = groupObj.optString("passage", "").trim()
                    val groupImageUrl = groupObj.optString("imageUrl", "").trim()
                    val groupAudioUrl = groupObj.optString("audioUrl", "").trim()
                    val groupHideOptions = if (groupObj.has("hideOptions")) {
                        groupObj.optBoolean("hideOptions")
                    } else {
                        null
                    }
                    val qArray = groupObj.optJSONArray("questions")
                        ?: return Result.failure(IllegalArgumentException("Group #${g + 1} thiếu mảng 'questions'."))

                    for (q in 0 until qArray.length()) {
                        val res = appendQuestion(
                            obj = qArray.getJSONObject(q),
                            defaultPart = groupPart,
                            groupId = groupId,
                            groupPassage = groupPassage,
                            groupImageUrl = groupImageUrl,
                            groupAudioUrl = groupAudioUrl,
                            groupHideOptions = groupHideOptions
                        )
                        if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
                    }
                }
            } else {
                val array = JSONArray(trimmed)
                if (array.length() == 0) {
                    return Result.failure(IllegalArgumentException("Mảng JSON đang rỗng."))
                }
                for (i in 0 until array.length()) {
                    val qObj = array.getJSONObject(i)
                    val qPart = qObj.optInt("part", 5)
                    val res = appendQuestion(
                        obj = qObj,
                        defaultPart = qPart,
                        groupId = qObj.optString("groupId", "p${qPart}_q${i + 1}"),
                        groupPassage = "",
                        groupImageUrl = "",
                        groupAudioUrl = "",
                        groupHideOptions = null
                    )
                    if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
                }
            }

            val existingSnap = examRef.get().await()
            val existingIds = (existingSnap.get(ExamSetUiModel.FIELD_QUESTION_IDS) as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val mergedIds = (existingIds + addedIds).distinct()

            batch.update(
                examRef,
                mapOf(
                    ExamSetUiModel.FIELD_QUESTION_IDS to mergedIds,
                    ExamSetUiModel.FIELD_QUESTION_COUNT to mergedIds.size,
                    ExamSetUiModel.FIELD_UPDATED_AT to now
                )
            )

            batch.commit().await()
            Result.success(addedIds.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // ==================== QUẢN LÝ ĐỀ CON & CÂU HỎI TRONG BỘ ĐỀ ====================

    private fun subExamsCol(setId: String) =
        collection.document(setId).collection("exams")

    private fun subExamQuestionsCol(setId: String, subExamId: String) =
        subExamsCol(setId).document(subExamId).collection(FirestoreCollections.QUESTIONS)

    fun observeSubExams(
        setId: String,
        onUpdate: (List<SubExamItem>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return subExamsCol(setId)
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { SubExamItem.fromMap(doc.id, it) }
                }
                onUpdate(list)
            }
    }

    suspend fun createSubExam(
        setId: String,
        title: String,
        durationMinutes: Int = 120,
        skillType: ExamSkillType = ExamSkillType.FULL
    ): Result<String> {
        return try {
            val now = Timestamp.now()
            val ref = subExamsCol(setId).document()
            val batch = FirebaseProvider.db.batch()
            batch.set(
                ref,
                mapOf(
                    "title" to title.trim(),
                    "durationMinutes" to durationMinutes.coerceAtLeast(1),
                    "questionCount" to 0,
                    "skillType" to skillType.value,
                    "createdAt" to now
                )
            )
            batch.update(
                collection.document(setId),
                mapOf(
                    ExamSetUiModel.FIELD_EXAM_COUNT to FieldValue.increment(1),
                    ExamSetUiModel.FIELD_UPDATED_AT to now
                )
            )
            batch.commit().await()
            Result.success(ref.id)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteSubExam(setId: String, subExamId: String): Result<Unit> {
        return try {
            val qDocs = subExamQuestionsCol(setId, subExamId).get().await().documents
            val batch = FirebaseProvider.db.batch()
            qDocs.forEach { batch.delete(it.reference) }
            batch.delete(subExamsCol(setId).document(subExamId))
            batch.commit().await()
            recalcSetTotals(setId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun observeQuestions(
        setId: String,
        subExamId: String,
        onUpdate: (List<ExamQuestionItem>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return subExamQuestionsCol(setId, subExamId)
            .orderBy("order", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { ExamQuestionItem.fromMap(doc.id, it) }
                }
                onUpdate(list)
            }
    }

    suspend fun deleteQuestion(setId: String, subExamId: String, questionId: String): Result<Unit> {
        return try {
            subExamQuestionsCol(setId, subExamId).document(questionId).delete().await()
            val remaining = subExamQuestionsCol(setId, subExamId).get().await().size()
            subExamsCol(setId).document(subExamId).update("questionCount", remaining).await()
            recalcSetTotals(setId)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // Parse JSON để Xem trước (Preview) trước khi lưu lên Firestore
    fun parseQuestionsFromJson(rawJson: String): Result<List<ExamQuestionItem>> {
        return try {
            val trimmed = rawJson.trim()
            val parsed = mutableListOf<ExamQuestionItem>()
            var orderCounter = 0

            fun parseOne(
                obj: JSONObject,
                defaultPart: Int,
                groupId: String,
                groupPassage: String,
                groupImageUrl: String,
                groupAudioUrl: String,
                groupHideOptions: Boolean?
            ): Result<Unit> {
                orderCounter++
                val part = obj.optInt("part", defaultPart).coerceIn(1, 7)
                val content = obj.optString("content", "").trim()
                if (content.isEmpty() && part !in 1..2) {
                    return Result.failure(IllegalArgumentException("Câu #$orderCounter (Part $part) thiếu 'content'."))
                }
                val (options, hideOptions) = resolveImportOptions(obj, part, groupHideOptions)
                val minOptions = if (part == 2) 3 else 4
                if (options.size < minOptions) {
                    return Result.failure(
                        IllegalArgumentException(
                            "Câu #$orderCounter (Part $part) cần 'answerKey' hoặc 'options' (≥$minOptions)."
                        )
                    )
                }
                parsed.add(
                    ExamQuestionItem(
                        part = part,
                        order = orderCounter,
                        groupId = groupId,
                        content = content,
                        options = options,
                        correctIndex = obj.optInt("correctIndex", 0).coerceIn(0, options.lastIndex),
                        explanation = obj.optString("explanation", "").trim(),
                        passage = obj.optString("passage", groupPassage).trim(),
                        imageUrl = obj.optString("imageUrl", groupImageUrl).trim(),
                        audioUrl = obj.optString("audioUrl", groupAudioUrl).trim(),
                        hideOptions = hideOptions
                    )
                )
                return Result.success(Unit)
            }

            if (trimmed.startsWith("{")) {
                val groups = JSONObject(trimmed).optJSONArray("groups")
                    ?: return Result.failure(IllegalArgumentException("JSON object cần có mảng 'groups'."))
                if (groups.length() == 0) return Result.failure(IllegalArgumentException("Mảng 'groups' rỗng."))
                for (g in 0 until groups.length()) {
                    val gObj = groups.getJSONObject(g)
                    val gPart = gObj.optInt("part", 5)
                    val gId = gObj.optString("groupId", "p${gPart}_g${g + 1}")
                    val groupHide = if (gObj.has("hideOptions")) gObj.optBoolean("hideOptions") else null
                    val qArr = gObj.optJSONArray("questions")
                        ?: return Result.failure(IllegalArgumentException("Group #${g + 1} thiếu 'questions'."))
                    for (q in 0 until qArr.length()) {
                        val res = parseOne(
                            qArr.getJSONObject(q),
                            gPart,
                            gId,
                            gObj.optString("passage", "").trim(),
                            gObj.optString("imageUrl", "").trim(),
                            gObj.optString("audioUrl", "").trim(),
                            groupHide
                        )
                        if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
                    }
                }
            } else {
                val arr = JSONArray(trimmed)
                if (arr.length() == 0) return Result.failure(IllegalArgumentException("Mảng JSON rỗng."))
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val qPart = obj.optInt("part", 5)
                    val res = parseOne(
                        obj, qPart, obj.optString("groupId", "p${qPart}_q${i + 1}"),
                        "", "", "", null
                    )
                    if (res.isFailure) return Result.failure(res.exceptionOrNull()!!)
                }
            }
            Result.success(parsed)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun saveQuestionsToSubExam(
        setId: String,
        subExamId: String,
        questions: List<ExamQuestionItem>
    ): Result<Int> {
        return try {
            val existingCount = subExamQuestionsCol(setId, subExamId).get().await().size()
            val batch = FirebaseProvider.db.batch()
            val now = Timestamp.now()

            questions.forEachIndexed { idx, q ->
                val ref = subExamQuestionsCol(setId, subExamId).document()
                val doc = mutableMapOf<String, Any>(
                    "part" to q.part,
                    "order" to (existingCount + idx + 1),
                    "groupId" to q.groupId,
                    "content" to q.content,
                    "options" to q.options,
                    "hideOptions" to q.hideOptions,
                    "correctIndex" to q.correctIndex,
                    "explanation" to q.explanation,
                    "createdAt" to now
                )
                if (q.passage.isNotEmpty()) doc["passage"] = q.passage
                if (q.imageUrl.isNotEmpty()) doc["imageUrl"] = q.imageUrl
                if (q.audioUrl.isNotEmpty()) doc["audioUrl"] = q.audioUrl
                batch.set(ref, doc)
            }

            val newSubCount = existingCount + questions.size
            batch.update(subExamsCol(setId).document(subExamId), "questionCount", newSubCount)
            batch.commit().await()
            recalcSetTotals(setId)
            Result.success(questions.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun updateQuestionMedia(
        setId: String,
        subExamId: String,
        questionId: String,
        imageUrl: String,
        audioUrl: String
    ): Result<Unit> {
        return try {
            subExamQuestionsCol(setId, subExamId)
                .document(questionId)
                .update(
                    mapOf(
                        "imageUrl" to imageUrl.trim(),
                        "audioUrl" to audioUrl.trim(),
                        "updatedAt" to Timestamp.now()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun recalcSetTotals(setId: String) {
        val exams = subExamsCol(setId).get().await().documents
        val totalQuestions = exams.sumOf { (it.get("questionCount") as? Number)?.toInt() ?: 0 }
        collection.document(setId).update(
            mapOf(
                ExamSetUiModel.FIELD_EXAM_COUNT to exams.size,
                ExamSetUiModel.FIELD_QUESTION_COUNT to totalQuestions,
                ExamSetUiModel.FIELD_UPDATED_AT to Timestamp.now()
            )
        ).await()
    }
}
