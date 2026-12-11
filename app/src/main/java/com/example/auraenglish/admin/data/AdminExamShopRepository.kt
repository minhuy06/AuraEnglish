package com.example.auraenglish.admin.data

import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.tasks.await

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
}
