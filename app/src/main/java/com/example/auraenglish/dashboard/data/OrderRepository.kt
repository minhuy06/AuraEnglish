package com.example.auraenglish.dashboard.data

import com.example.auraenglish.admin.data.ExamSetUiModel
import com.example.auraenglish.core.firebase.FirebaseProvider
import com.example.auraenglish.core.firebase.FirestoreCollections
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

data class ExamOrder(
    val id: String,
    val uid: String,
    val examId: String,
    val examTitle: String,
    val amount: Long,
    val status: OrderStatus,
    val transferContent: String,
    val qrImageUrl: String,
    val createdAtMs: Long = 0L
)

/**
 * Đơn mua bộ đề + VietQR.
 * Flow: createPendingOrder → QR → user báo đã CK (WAITING_CONFIRM, chưa mở khóa)
 * → markOrderPaid từ webhook/admin mới ghi purchased_exams.
 */
class OrderRepository {

    private val db = FirebaseProvider.db

    suspend fun createPendingOrder(
        uid: String?,
        examId: String,
        examTitle: String,
        amount: Long
    ): Result<ExamOrder> {
        if (uid.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Vui lòng đăng nhập để mua bộ đề"))
        }
        if (examId.isBlank() || amount <= 0L) {
            return Result.failure(IllegalArgumentException("Bộ đề hoặc giá không hợp lệ"))
        }
        return try {
            val purchaseRef = db.collection(FirestoreCollections.USERS).document(uid)
                .collection(FirestoreCollections.PURCHASED_EXAMS).document(examId)
            val owned = purchaseRef.get().await()
            if (owned.exists()) {
                // Chỉ chặn khi đã xác minh thanh toán thật. Bản ghi mở khóa giả / cũ → xóa để mua lại.
                if (owned.getBoolean("verified") == true) {
                    return Result.failure(IllegalStateException("Bạn đã sở hữu bộ đề này"))
                }
                runCatching { purchaseRef.delete().await() }
            }

            val ref = db.collection(FirestoreCollections.ORDERS).document()
            val transfer = "AE${ref.id.takeLast(8).uppercase()}"
            val qrUrl = VietQrConfig.buildQrImageUrl(amount, transfer)
            val now = Timestamp.now()
            ref.set(
                mapOf(
                    "uid" to uid,
                    "examId" to examId,
                    "examTitle" to examTitle,
                    "amount" to amount,
                    "status" to OrderStatus.PENDING.name,
                    "transferContent" to transfer,
                    "qrImageUrl" to qrUrl,
                    "bankId" to VietQrConfig.BANK_ID,
                    "accountNo" to VietQrConfig.ACCOUNT_NO,
                    "accountName" to VietQrConfig.ACCOUNT_NAME,
                    "createdAt" to now,
                    "updatedAt" to now
                )
            ).await()
            Result.success(
                ExamOrder(
                    id = ref.id,
                    uid = uid,
                    examId = examId,
                    examTitle = examTitle,
                    amount = amount,
                    status = OrderStatus.PENDING,
                    transferContent = transfer,
                    qrImageUrl = qrUrl,
                    createdAtMs = now.toDate().time
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun loadOrder(orderId: String): Result<ExamOrder?> {
        return try {
            val doc = db.collection(FirestoreCollections.ORDERS).document(orderId).get().await()
            if (!doc.exists()) return Result.success(null)
            Result.success(mapOrder(doc.id, doc.data.orEmpty()))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Học viên báo đã chuyển khoản — chỉ chuyển sang WAITING_CONFIRM.
     * Không mở khóa bộ đề. Mở khóa chỉ qua [markOrderPaid] (admin / webhook ngân hàng).
     */
    suspend fun confirmUserPaid(uid: String?, orderId: String): Result<ExamOrder> {
        if (uid.isNullOrBlank()) {
            return Result.failure(IllegalStateException("Vui lòng đăng nhập"))
        }
        return try {
            val orderRef = db.collection(FirestoreCollections.ORDERS).document(orderId)
            val orderSnap = orderRef.get().await()
            if (!orderSnap.exists()) {
                return Result.failure(IllegalArgumentException("Không tìm thấy đơn hàng"))
            }
            if (orderSnap.getString("uid") != uid) {
                return Result.failure(IllegalStateException("Đơn hàng không thuộc tài khoản này"))
            }
            val status = orderSnap.getString("status").orEmpty()
            when (status) {
                OrderStatus.PAID.name ->
                    return Result.success(mapOrder(orderSnap.id, orderSnap.data.orEmpty()))
                OrderStatus.WAITING_CONFIRM.name ->
                    return Result.success(mapOrder(orderSnap.id, orderSnap.data.orEmpty()))
                OrderStatus.CANCELLED.name ->
                    return Result.failure(IllegalStateException("Đơn hàng đã hủy"))
            }
            val now = Timestamp.now()
            orderRef.set(
                mapOf(
                    "status" to OrderStatus.WAITING_CONFIRM.name,
                    "userConfirmedAt" to now,
                    "updatedAt" to now
                ),
                SetOptions.merge()
            ).await()
            val refreshed = orderRef.get().await()
            Result.success(mapOrder(refreshed.id, refreshed.data.orEmpty()))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /** Đơn chờ admin đối soát (WAITING_CONFIRM + PENDING gần đây). */
    fun observeOrdersNeedingReview(
        onUpdate: (List<ExamOrder>) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.ORDERS)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty()
                    .mapNotNull { doc ->
                        val order = mapOrder(doc.id, doc.data.orEmpty())
                        when (order.status) {
                            OrderStatus.WAITING_CONFIRM, OrderStatus.PENDING -> order
                            else -> null
                        }
                    }
                    .sortedByDescending { it.createdAtMs }
                onUpdate(list)
            }
    }

    fun observeOrder(
        orderId: String,
        onUpdate: (ExamOrder) -> Unit,
        onError: (Exception) -> Unit
    ): ListenerRegistration {
        return db.collection(FirestoreCollections.ORDERS).document(orderId)
            .addSnapshotListener { snap, error ->
                if (error != null) {
                    onError(error)
                    return@addSnapshotListener
                }
                if (snap == null || !snap.exists()) return@addSnapshotListener
                onUpdate(mapOrder(snap.id, snap.data.orEmpty()))
            }
    }

    /** Admin đối soát: đã thấy tiền vào TK → mở khóa bộ đề. */
    suspend fun markOrderPaid(orderId: String, verifiedBy: String = "admin"): Result<Unit> {
        return try {
            val snap = db.collection(FirestoreCollections.ORDERS).document(orderId).get().await()
            if (!snap.exists()) return Result.failure(IllegalArgumentException("Không có đơn"))
            val status = snap.getString("status").orEmpty()
            if (status == OrderStatus.PAID.name) return Result.success(Unit)
            markOrderPaidInternal(
                orderId = orderId,
                uid = snap.getString("uid").orEmpty(),
                examId = snap.getString("examId").orEmpty(),
                amount = snap.getLong("amount") ?: 0L,
                verifiedBy = verifiedBy
            )
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun markOrderPaidInternal(
        orderId: String,
        uid: String,
        examId: String,
        amount: Long,
        verifiedBy: String = "admin"
    ) {
        val now = Timestamp.now()
        val batch = db.batch()
        val orderRef = db.collection(FirestoreCollections.ORDERS).document(orderId)
        batch.set(
            orderRef,
            mapOf(
                "status" to OrderStatus.PAID.name,
                "paidAt" to now,
                "updatedAt" to now,
                "verified" to true,
                "verifiedBy" to verifiedBy
            ),
            SetOptions.merge()
        )
        if (uid.isNotBlank() && examId.isNotBlank()) {
            val purchaseRef = db.collection(FirestoreCollections.USERS).document(uid)
                .collection(FirestoreCollections.PURCHASED_EXAMS).document(examId)
            batch.set(
                purchaseRef,
                mapOf(
                    "examId" to examId,
                    "orderId" to orderId,
                    "amount" to amount,
                    "purchasedAt" to now,
                    "verified" to true
                ),
                SetOptions.merge()
            )
            val examRef = db.collection(FirestoreCollections.TOEIC_EXAMS).document(examId)
            batch.set(
                examRef,
                mapOf(
                    ExamSetUiModel.FIELD_PURCHASE_COUNT to FieldValue.increment(1),
                    ExamSetUiModel.FIELD_REVENUE to FieldValue.increment(amount),
                    ExamSetUiModel.FIELD_UPDATED_AT to now
                ),
                SetOptions.merge()
            )
        }
        batch.commit().await()
    }

    private fun mapOrder(id: String, data: Map<String, Any?>): ExamOrder {
        val amount = (data["amount"] as? Number)?.toLong() ?: 0L
        val transfer = data["transferContent"] as? String ?: "AE${id.takeLast(8).uppercase()}"
        return ExamOrder(
            id = id,
            uid = data["uid"] as? String ?: "",
            examId = data["examId"] as? String ?: "",
            examTitle = data["examTitle"] as? String ?: "",
            amount = amount,
            status = runCatching {
                OrderStatus.valueOf(data["status"] as? String ?: OrderStatus.PENDING.name)
            }.getOrDefault(OrderStatus.PENDING),
            transferContent = transfer,
            qrImageUrl = (data["qrImageUrl"] as? String).orEmpty()
                .ifBlank { VietQrConfig.buildQrImageUrl(amount, transfer) },
            createdAtMs = (data["createdAt"] as? Timestamp)?.toDate()?.time ?: 0L
        )
    }
}
