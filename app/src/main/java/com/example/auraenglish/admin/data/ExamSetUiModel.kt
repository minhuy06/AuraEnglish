package com.example.auraenglish.admin.data

import com.google.firebase.Timestamp

// Trạng thái kinh doanh của bộ đề trên Cửa hàng
enum class ExamShopStatus(val value: String) {
    SELLING("SELLING"),
    STOPPED("STOPPED");

    companion object {
        fun fromValue(raw: String?): ExamShopStatus {
            return entries.firstOrNull { it.value.equals(raw, ignoreCase = true) } ?: SELLING
        }
    }
}

// Bộ lọc danh sách bộ đề ở màn Admin
enum class ExamShopFilter {
    ALL,
    SHOP_PAID,
    FREE,
    SELLING,
    STOPPED
}

// Model UI & Schema Firestore cho collection `toeic_exams`
data class ExamSetUiModel(
    val id: String = "",
    val index: String = "01",
    val title: String = "",
    val description: String = "",
    val isPaid: Boolean = false,
    val price: Long = 0L,
    val status: ExamShopStatus = ExamShopStatus.SELLING,
    val examCount: Int = 0,
    val questionCount: Int = 0,
    val durationMinutes: Int = 0,
    val purchaseCount: Int = 0,
    val attemptCount: Int = 0,
    val avgScore: Int = 0,
    val revenue: Long = 0L,
    val questionIds: List<String> = emptyList(),
    val isDeleted: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
) {
    val isSelling: Boolean
        get() = status == ExamShopStatus.SELLING && !isDeleted

    val priceLabel: String
        get() = if (isPaid && price > 0) formatVnd(price) else "Miễn phí"

    val revenueLabel: String
        get() = formatVnd(if (revenue > 0) revenue else price * purchaseCount)

    val meta: String
        get() = if (isPaid) {
            val countText = if (examCount > 0) "$examCount đề" else "$questionCount câu hỏi"
            "$countText • $questionCount câu hỏi • Đã bán: $purchaseCount"
        } else {
            val qCount = if (questionCount > 0) questionCount else examCount
            "$qCount câu • 120 phút (Part 1 - Part 7)"
        }

    fun toFirestoreMap(isNew: Boolean = false): MutableMap<String, Any> {
        val now = Timestamp.now()
        val map = mutableMapOf<String, Any>(
            FIELD_TITLE to title,
            FIELD_DESCRIPTION to description,
            FIELD_IS_PAID to isPaid,
            FIELD_PRICE to if (isPaid) price else 0L,
            FIELD_STATUS to status.value,
            FIELD_EXAM_COUNT to examCount,
            FIELD_QUESTION_COUNT to questionCount,
            FIELD_PURCHASE_COUNT to purchaseCount,
            FIELD_ATTEMPT_COUNT to attemptCount,
            FIELD_AVG_SCORE to avgScore,
            FIELD_REVENUE to revenue,
            FIELD_QUESTION_IDS to questionIds,
            FIELD_IS_DELETED to isDeleted,
            FIELD_UPDATED_AT to now
        )
        if (isNew) {
            map[FIELD_CREATED_AT] = now
        }
        return map
    }

    companion object {
        const val FIELD_TITLE = "title"
        const val FIELD_DESCRIPTION = "description"
        const val FIELD_IS_PAID = "isPaid"
        const val FIELD_PRICE = "price"
        const val FIELD_STATUS = "status"
        const val FIELD_EXAM_COUNT = "examCount"
        const val FIELD_QUESTION_COUNT = "questionCount"
        const val FIELD_DURATION_MINUTES = "durationMinutes"
        const val FIELD_PURCHASE_COUNT = "purchaseCount"
        const val FIELD_ATTEMPT_COUNT = "attemptCount"
        const val FIELD_AVG_SCORE = "avgScore"
        const val FIELD_REVENUE = "revenue"
        const val FIELD_QUESTION_IDS = "questionIds"
        const val FIELD_IS_DELETED = "isDeleted"
        const val FIELD_CREATED_AT = "createdAt"
        const val FIELD_UPDATED_AT = "updatedAt"

        fun fromMap(id: String, data: Map<String, Any?>, positionIndex: Int = 1): ExamSetUiModel {
            val isPaid = data[FIELD_IS_PAID] as? Boolean ?: false
            val price = (data[FIELD_PRICE] as? Number)?.toLong() ?: 0L
            val examCount = (data[FIELD_EXAM_COUNT] as? Number)?.toInt() ?: 0
            val questionCount = (data[FIELD_QUESTION_COUNT] as? Number)?.toInt() ?: 0
            val durationMinutes = (data[FIELD_DURATION_MINUTES] as? Number)?.toInt() ?: 0
            val purchaseCount = (data[FIELD_PURCHASE_COUNT] as? Number)?.toInt() ?: 0
            val attemptCount = (data[FIELD_ATTEMPT_COUNT] as? Number)?.toInt() ?: 0
            val avgScore = (data[FIELD_AVG_SCORE] as? Number)?.toInt() ?: 0
            val revenue = (data[FIELD_REVENUE] as? Number)?.toLong() ?: (price * purchaseCount)
            val questionIds = (data[FIELD_QUESTION_IDS] as? List<*>)
                ?.mapNotNull { it as? String }
                .orEmpty()
            val createdAt = (data[FIELD_CREATED_AT] as? Timestamp)?.toDate()?.time
                ?: (data[FIELD_CREATED_AT] as? Number)?.toLong() ?: 0L
            val updatedAt = (data[FIELD_UPDATED_AT] as? Timestamp)?.toDate()?.time
                ?: (data[FIELD_UPDATED_AT] as? Number)?.toLong() ?: 0L

            return ExamSetUiModel(
                id = id,
                index = positionIndex.toString().padStart(2, '0'),
                title = data[FIELD_TITLE] as? String ?: "",
                description = data[FIELD_DESCRIPTION] as? String ?: "",
                isPaid = isPaid,
                price = price,
                status = ExamShopStatus.fromValue(data[FIELD_STATUS] as? String),
                examCount = examCount,
                questionCount = questionCount,
                durationMinutes = durationMinutes,
                purchaseCount = purchaseCount,
                attemptCount = attemptCount,
                avgScore = avgScore,
                revenue = revenue,
                questionIds = questionIds,
                isDeleted = data[FIELD_IS_DELETED] as? Boolean ?: false,
                createdAt = createdAt,
                updatedAt = updatedAt
            )
        }

        fun formatVnd(amount: Long): String {
            val formatted = amount.coerceAtLeast(0L)
                .toString()
                .reversed()
                .chunked(3)
                .joinToString(".")
                .reversed()
            return "${formatted}đ"
        }
    }
}
