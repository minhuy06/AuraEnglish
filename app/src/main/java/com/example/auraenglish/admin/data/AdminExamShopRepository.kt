package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await
import org.json.JSONArray

// Service quản lý bộ đề & Cửa hàng trên Firestore (`toeic_exams`)
class AdminExamShopRepository {

    private val collection = FirebaseProvider.db.collection(FirestoreCollections.TOEIC_EXAMS)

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

    // Import hàng loạt câu hỏi từ mảng JSON vào sub-collection `toeic_exams/{examId}/questions`
    suspend fun importQuestionsFromJson(
        examId: String,
        rawJson: String
    ): Result<Int> {
        return try {
            val array = JSONArray(rawJson.trim())
            if (array.length() == 0) {
                return Result.failure(IllegalArgumentException("Mảng JSON đang rỗng."))
            }

            val examRef = collection.document(examId)
            val questionsCol = examRef.collection(FirestoreCollections.QUESTIONS)
            val batch = FirebaseProvider.db.batch()
            val addedIds = mutableListOf<String>()
            val now = Timestamp.now()

            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val content = obj.optString("content", "").trim()
                if (content.isEmpty()) {
                    return Result.failure(IllegalArgumentException("Câu hỏi thứ ${i + 1} thiếu trường 'content'."))
                }
                val optionsJson = obj.optJSONArray("options")
                    ?: return Result.failure(IllegalArgumentException("Câu hỏi thứ ${i + 1} thiếu mảng 'options'."))
                val options = mutableListOf<String>()
                for (j in 0 until optionsJson.length()) {
                    options.add(optionsJson.optString(j, ""))
                }
                if (options.size < 2) {
                    return Result.failure(IllegalArgumentException("Câu hỏi thứ ${i + 1} cần ít nhất 2 đáp án."))
                }

                val part = obj.optInt("part", 5)
                val correctIndex = obj.optInt("correctIndex", 0).coerceIn(0, options.lastIndex)
                val explanation = obj.optString("explanation", "").trim()

                val qRef = questionsCol.document()
                addedIds.add(qRef.id)
                batch.set(
                    qRef,
                    mapOf(
                        "part" to part,
                        "order" to (i + 1),
                        "content" to content,
                        "options" to options,
                        "correctIndex" to correctIndex,
                        "explanation" to explanation,
                        "createdAt" to now
                    )
                )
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
}
