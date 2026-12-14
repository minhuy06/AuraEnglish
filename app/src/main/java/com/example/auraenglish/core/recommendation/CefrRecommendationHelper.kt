package com.example.auraenglish.core.recommendation

/**
 * Tiện ích lọc và sắp xếp khóa học / bài luyện tập theo trình độ CEFR hiện tại của người dùng.
 *
 * Quy tắc:
 * - User từ B1 trở lên: ẩn các bài quá dễ (thấp hơn trình độ hiện tại từ 2 bậc trở lên, VD: B1 ẩn A1, B2 ẩn A1/A2).
 * - Nếu sau khi lọc không còn bài nào thì tự động giữ lại danh sách gốc để tránh màn hình trống.
 * - Sắp xếp ưu tiên bài đúng trình độ hiện tại lên đầu, sau đó tới cao hơn 1 bậc, thấp hơn 1 bậc.
 */
object CefrRecommendationHelper {

    private val cefrOrder = listOf("A1", "A2", "B1", "B2", "C1", "C2")
    private val cefrRegex = Regex("\\b(A1|A2|B1|B2|C1|C2)\\b", RegexOption.IGNORE_CASE)

    fun normalize(level: String?): String {
        val upper = level?.trim()?.uppercase().orEmpty()
        return if (upper in cefrOrder) upper else ""
    }

    fun resolveLevel(explicitLevel: String?, fallbackText: String? = null): String {
        val direct = normalize(explicitLevel)
        if (direct.isNotEmpty()) return direct
        if (fallbackText.isNullOrBlank()) return ""
        return cefrRegex.find(fallbackText)?.value?.uppercase().orEmpty()
    }

    fun shouldShowForUser(itemLevel: String?, userLevel: String?): Boolean {
        val itemCode = normalize(itemLevel)
        val userCode = normalize(userLevel)
        if (itemCode.isEmpty() || userCode.isEmpty()) return true

        val userIdx = cefrOrder.indexOf(userCode)
        val itemIdx = cefrOrder.indexOf(itemCode)
        if (userIdx < 2) return true // A1, A2: hiển thị đầy đủ
        return itemIdx >= userIdx - 1
    }

    fun sortPriority(itemLevel: String?, userLevel: String?): Int {
        val itemCode = normalize(itemLevel)
        val userCode = normalize(userLevel)
        if (itemCode.isEmpty() || userCode.isEmpty()) return 100

        val diff = cefrOrder.indexOf(itemCode) - cefrOrder.indexOf(userCode)
        return when {
            diff == 0 -> 0
            diff == 1 -> 1
            diff == -1 -> 2
            diff > 1 -> 2 + diff
            else -> 20 + (-diff)
        }
    }

    fun <T> filterAndSort(
        items: List<T>,
        userLevel: String?,
        levelExtractor: (T) -> String?
    ): List<T> {
        val userCode = normalize(userLevel)
        if (userCode.isEmpty() || items.isEmpty()) return items

        val filtered = items.filter { shouldShowForUser(levelExtractor(it), userCode) }
        val targetList = if (filtered.isNotEmpty()) filtered else items
        return targetList.sortedBy { sortPriority(levelExtractor(it), userCode) }
    }
}
