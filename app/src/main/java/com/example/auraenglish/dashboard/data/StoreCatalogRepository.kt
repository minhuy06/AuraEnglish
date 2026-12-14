package com.example.auraenglish.dashboard.data

import com.example.auraenglish.admin.data.ExamSetUiModel
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query

// Cửa hàng học viên đọc realtime collection `toeic_exams`.
// Chỉ hiện bộ đề trả phí đang bán. Bộ đề đã ngừng bán vẫn hiện nếu user đã mua.
class StoreCatalogRepository {

    fun observeCatalog(
        uid: String?,
        onUpdate: (List<DashStoreItem>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        val ownedIds = mutableSetOf<String>()
        var exams = emptyList<ExamSetUiModel>()
        var purchaseListener: ListenerRegistration? = null
        var examsReady = false
        var purchasesReady = uid.isNullOrBlank() || uid == "admin_local"

        fun publish() {
            if (!examsReady || !purchasesReady) return
            onUpdate(toStoreItems(exams, ownedIds))
        }

        if (!uid.isNullOrBlank() && uid != "admin_local") {
            purchaseListener = FirebaseProvider.db
                .collection(FirestoreCollections.USERS)
                .document(uid)
                .collection(FirestoreCollections.PURCHASED_EXAMS)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) {
                        onError(error)
                        return@addSnapshotListener
                    }
                    ownedIds.clear()
                    snapshot?.documents.orEmpty().forEach { doc ->
                        // Chỉ tính đã mua khi đã xác minh thanh toán (tránh bản ghi mở khóa giả)
                        if (doc.getBoolean("verified") != true) return@forEach
                        val examId = doc.getString("examId")?.takeIf { it.isNotBlank() } ?: doc.id
                        ownedIds.add(examId)
                    }
                    purchasesReady = true
                    publish()
                }
        }

        val examListener = FirebaseProvider.db
            .collection(FirestoreCollections.TOEIC_EXAMS)
            .orderBy(ExamSetUiModel.FIELD_CREATED_AT, Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                exams = snapshot?.documents.orEmpty().mapNotNull { doc ->
                    doc.data?.let { ExamSetUiModel.fromMap(doc.id, it) }
                }
                examsReady = true
                publish()
            }

        return ListenerRegistration {
            examListener.remove()
            purchaseListener?.remove()
        }
    }

    fun filter(items: List<DashStoreItem>, filter: StoreFilter, query: String): List<DashStoreItem> {
        val base = when (filter) {
            StoreFilter.ALL -> items
            StoreFilter.OWNED -> items.filter { it.owned }
            StoreFilter.NOT_OWNED -> items.filter { !it.owned }
        }
        if (query.isBlank()) return base
        val q = query.lowercase()
        return base.filter {
            it.title.lowercase().contains(q) || it.meta.lowercase().contains(q)
        }
    }

    private fun toStoreItems(
        exams: List<ExamSetUiModel>,
        ownedIds: Set<String>
    ): List<DashStoreItem> {
        return exams
            .filter { exam ->
                val owned = exam.id in ownedIds
                exam.isPaid && (owned || (exam.isSelling && !exam.isDeleted))
            }
            .mapIndexed { index, exam ->
                val countText = if (exam.examCount > 0) {
                    "${exam.examCount} đề • ${exam.questionCount} câu"
                } else {
                    "${exam.questionCount} câu hỏi"
                }
                DashStoreItem(
                    id = exam.id,
                    index = (index + 1).toString().padStart(2, '0'),
                    title = exam.title,
                    meta = countText,
                    owned = exam.id in ownedIds,
                    price = formatPrice(exam.price),
                    priceAmount = exam.price.coerceAtLeast(0L)
                )
            }
    }

    private fun formatPrice(amount: Long): String =
        amount.coerceAtLeast(0L)
            .toString()
            .reversed()
            .chunked(3)
            .joinToString(".")
            .reversed()
}
