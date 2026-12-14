package com.example.auraenglish.admin.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Parse và chuẩn hóa dữ liệu JSON cho chức năng Import hàng loạt ở Admin Quản lý khóa học:
 * - Khóa Từ vựng (VOCAB): hỗ trợ mảng `[...]` hoặc `{ "words": [...] }` / `{ "items": [...] }`.
 * - Khóa Ngữ pháp (GRAMMAR): hỗ trợ mảng `[...]` hoặc `{ "questions": [...] }` / `{ "items": [...] }`.
 */
object AdminCourseJsonParser {

    const val POS_NOUN = "(n) Danh từ"
    const val POS_VERB = "(v) Động từ"
    const val POS_ADJ = "(adj) Tính từ"
    const val POS_ADV = "(adv) Trạng từ"

    fun normalizePosTag(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return POS_NOUN
        val lower = trimmed.lowercase(Locale.US)
        return when {
            lower == "n" || lower == "noun" || lower.startsWith("(n)") || lower.contains("danh từ") -> POS_NOUN
            lower == "v" || lower == "verb" || lower.startsWith("(v)") || lower.contains("động từ") -> POS_VERB
            lower == "adj" || lower == "adjective" || lower.startsWith("(adj)") || lower.contains("tính từ") -> POS_ADJ
            lower == "adv" || lower == "adverb" || lower.startsWith("(adv)") || lower.contains("trạng từ") -> POS_ADV
            else -> trimmed
        }
    }

    fun normalizePhonetic(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return "/.../"
        val inner = clean.trim('/', '[', ']', ' ')
        return if (inner.isBlank()) "/.../" else "/$inner/"
    }

    fun parseCorrectIndex(rawValue: Any?): Int? {
        return when (rawValue) {
            is Number -> rawValue.toInt().takeIf { it in 0..3 }
            is String -> {
                val clean = rawValue.trim().uppercase(Locale.US)
                when (clean) {
                    "A", "0" -> 0
                    "B", "1" -> 1
                    "C", "2" -> 2
                    "D", "3" -> 3
                    else -> null
                }
            }
            else -> null
        }
    }

    fun formatVocabPreview(words: List<AdminCourseWordItem>): String =
        words.mapIndexed { idx, item ->
            val phoneticPart = item.phonetic.takeIf { it.isNotBlank() && it != "/.../" }?.let { " $it" }.orEmpty()
            "${idx + 1}. ${item.word}$phoneticPart [${item.posTag}] → ${item.meaning}"
        }.joinToString("\n")

    fun formatGrammarPreview(questions: List<AdminGrammarQuestionItem>): String =
        questions.mapIndexed { idx, q ->
            val letter = ('A' + q.correctIndex.coerceIn(0, 3)).toString()
            "${idx + 1}. ${q.content} → Đáp án: $letter"
        }.joinToString("\n")

    fun parseVocabWords(rawJson: String): Result<List<AdminCourseWordItem>> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("JSON đang trống."))
        }

        return try {
            val array = extractArray(trimmed, listOf("words", "items", "vocabulary", "data"))
                ?: return Result.failure(
                    IllegalArgumentException("Không tìm thấy mảng từ vựng. Dùng dạng [ ... ] hoặc { \"words\": [ ... ] }.")
                )

            if (array.length() == 0) {
                return Result.failure(IllegalArgumentException("Danh sách từ vựng trong JSON đang rỗng."))
            }

            val result = ArrayList<AdminCourseWordItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                    ?: return Result.failure(IllegalArgumentException("Mục #${i + 1} không phải là đối tượng JSON hợp lệ."))

                val word = firstNonBlank(obj, "word", "english", "term")
                val meaning = firstNonBlank(obj, "meaning", "meaningVi", "definition")
                if (word.isBlank() || meaning.isBlank()) {
                    return Result.failure(
                        IllegalArgumentException("Từ #${i + 1} thiếu trường bắt buộc 'word' hoặc 'meaning'.")
                    )
                }

                val phonetic = normalizePhonetic(firstNonBlank(obj, "phonetic", "ipa"))
                val posTag = normalizePosTag(firstNonBlank(obj, "posTag", "partOfSpeech", "pos", "type"))
                val example = firstNonBlank(obj, "example", "exampleSentence")
                    .ifBlank { "Example sentence with \"$word\"." }
                val emoji = firstNonBlank(obj, "emoji").ifBlank { "📘" }

                result.add(
                    AdminCourseWordItem(
                        id = "",
                        word = word,
                        phonetic = phonetic,
                        posTag = posTag,
                        meaning = meaning,
                        example = example,
                        emoji = emoji
                    )
                )
            }
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException(e.message ?: "Cú pháp JSON không hợp lệ."))
        }
    }

    fun parseGrammarQuestions(rawJson: String): Result<List<AdminGrammarQuestionItem>> {
        val trimmed = rawJson.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("JSON đang trống."))
        }

        return try {
            val array = extractArray(trimmed, listOf("questions", "items", "data"))
                ?: return Result.failure(
                    IllegalArgumentException("Không tìm thấy mảng câu hỏi. Dùng dạng [ ... ] hoặc { \"questions\": [ ... ] }.")
                )

            if (array.length() == 0) {
                return Result.failure(IllegalArgumentException("Danh sách câu hỏi trong JSON đang rỗng."))
            }

            val result = ArrayList<AdminGrammarQuestionItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                    ?: return Result.failure(IllegalArgumentException("Câu #${i + 1} không phải là đối tượng JSON hợp lệ."))

                val content = firstNonBlank(obj, "content", "question")
                if (content.isBlank()) {
                    return Result.failure(IllegalArgumentException("Câu #${i + 1} thiếu trường 'content' (nội dung câu hỏi)."))
                }

                val options = extractOptions(obj)
                if (options.size < 4 || options.any { it.isBlank() }) {
                    return Result.failure(IllegalArgumentException("Câu #${i + 1} phải có đủ 4 đáp án A, B, C, D."))
                }

                val rawCorrect: Any? = when {
                    obj.has("correctIndex") && !obj.isNull("correctIndex") -> obj.get("correctIndex")
                    obj.has("correctAnswer") && !obj.isNull("correctAnswer") -> obj.get("correctAnswer")
                    obj.has("answer") && !obj.isNull("answer") -> obj.get("answer")
                    else -> null
                }
                val correctIndex = parseCorrectIndex(rawCorrect)
                    ?: return Result.failure(
                        IllegalArgumentException("Câu #${i + 1} thiếu hoặc sai đáp án đúng (dùng 'correctIndex': 0..3 hoặc 'correctAnswer': \"A\"..\"D\").")
                    )

                val rule = firstNonBlank(obj, "explanationRule", "rule", "explanation")
                    .ifBlank { "Đáp án đúng là phương án ${'A' + correctIndex}." }
                val example = firstNonBlank(obj, "explanationExample", "example")

                result.add(
                    AdminGrammarQuestionItem(
                        id = "",
                        order = obj.optInt("order", i + 1).coerceAtLeast(1),
                        content = content,
                        options = options.take(4),
                        correctIndex = correctIndex,
                        explanationRule = rule,
                        explanationExample = example
                    )
                )
            }
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException(e.message ?: "Cú pháp JSON không hợp lệ."))
        }
    }

    private fun extractArray(trimmed: String, candidateKeys: List<String>): JSONArray? {
        if (trimmed.startsWith("[")) {
            return JSONArray(trimmed)
        }
        val root = JSONObject(trimmed)
        for (key in candidateKeys) {
            val arr = root.optJSONArray(key)
            if (arr != null) return arr
        }
        return null
    }

    private fun extractOptions(obj: JSONObject): List<String> {
        val arr = obj.optJSONArray("options")
        if (arr != null) {
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                list.add(arr.optString(i, "").trim())
            }
            return list
        }
        val a = firstNonBlank(obj, "optionA", "a", "A")
        val b = firstNonBlank(obj, "optionB", "b", "B")
        val c = firstNonBlank(obj, "optionC", "c", "C")
        val d = firstNonBlank(obj, "optionD", "d", "D")
        return listOf(a, b, c, d).filter { it.isNotBlank() }
    }

    private fun firstNonBlank(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val value = obj.optString(key, "").trim()
            if (value.isNotBlank()) return value
        }
        return ""
    }
}
