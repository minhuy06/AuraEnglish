package com.example.auraenglish.vocab.helper

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class VocabLookupResult(
    val meaningVi: String = "",
    val phonetic: String = "",
    val posTag: String? = null
) {
    val hasAnyData: Boolean
        get() = meaningVi.isNotBlank() || phonetic.isNotBlank() || posTag != null
}

/**
 * Tra cứu nghĩa tiếng Việt, phiên âm IPA và từ loại từ từ/cụm từ tiếng Anh.
 * - Nghĩa tiếng Việt: Google Translate GTX (miễn phí, không cần key), fallback MyMemory API.
 * - Phiên âm IPA & Từ loại: Free Dictionary API (chạy song song cho từ đơn tiếng Anh).
 */
object VocabLookupHelper {

    const val POS_NOUN = "(n) Danh từ"
    const val POS_VERB = "(v) Động từ"
    const val POS_ADJ = "(adj) Tính từ"
    const val POS_ADV = "(adv) Trạng từ"

    private const val MAX_CACHE_SIZE = 200
    private val cache = ConcurrentHashMap<String, VocabLookupResult>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()
    }

    fun normalizeWord(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ")

    fun shouldLookup(raw: String): Boolean {
        val clean = normalizeWord(raw)
        if (clean.length < 2) return false
        return clean.any { it in 'a'..'z' || it in 'A'..'Z' }
    }

    fun isSingleEnglishWord(normalized: String): Boolean =
        normalized.isNotBlank() && Regex("^[A-Za-z][A-Za-z'\\-]*$").matches(normalized)

    fun mapPartOfSpeech(rawPos: String?): String? =
        when (rawPos?.trim()?.lowercase(Locale.US)) {
            "noun" -> POS_NOUN
            "verb" -> POS_VERB
            "adjective" -> POS_ADJ
            "adverb" -> POS_ADV
            else -> null
        }

    fun normalizePhonetic(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isBlank()) return ""
        val inner = clean.trim('/', '[', ']', ' ')
        if (inner.isBlank()) return ""
        return "/$inner/"
    }

    fun formatMeaning(rawTranslated: String?, originalEnglish: String): String {
        val cleaned = rawTranslated
            ?.trim()
            ?.replace(Regex("\\s+"), " ")
            ?.trim('"', '\'', ' ')
            .orEmpty()
        if (cleaned.isBlank()) return ""
        if (cleaned.equals(originalEnglish.trim(), ignoreCase = true)) return ""
        return cleaned.replaceFirstChar { ch ->
            if (ch.isLowerCase()) ch.titlecase(Locale.forLanguageTag("vi-VN")) else ch.toString()
        }
    }

    fun buildGoogleTranslateUrl(normalizedWord: String): String {
        val encoded = URLEncoder.encode(normalizedWord, StandardCharsets.UTF_8.name())
        return "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=vi&dt=t&q=$encoded"
    }

    fun buildMyMemoryUrl(normalizedWord: String): String {
        val encoded = URLEncoder.encode(normalizedWord, StandardCharsets.UTF_8.name())
        return "https://api.mymemory.translated.net/get?q=$encoded&langpair=en|vi"
    }

    fun buildDictionaryUrl(singleWord: String): String {
        val encoded = URLEncoder.encode(singleWord.lowercase(Locale.US), StandardCharsets.UTF_8.name())
        return "https://api.dictionaryapi.dev/api/v2/entries/en/$encoded"
    }

    suspend fun lookup(englishWord: String): VocabLookupResult {
        val clean = normalizeWord(englishWord)
        if (!shouldLookup(clean)) return VocabLookupResult()

        val cacheKey = clean.lowercase(Locale.US)
        cache[cacheKey]?.let { return it }

        val result = withContext(Dispatchers.IO) {
            coroutineScope {
                val meaningDeferred = async { fetchVietnameseMeaning(clean) }
                val metaDeferred = async {
                    if (isSingleEnglishWord(clean)) fetchDictionaryMeta(clean) else Pair("", null)
                }

                val meaning = meaningDeferred.await()
                val (phonetic, posTag) = metaDeferred.await()
                VocabLookupResult(
                    meaningVi = meaning,
                    phonetic = phonetic,
                    posTag = posTag
                )
            }
        }

        if (result.hasAnyData) {
            if (cache.size >= MAX_CACHE_SIZE) {
                cache.clear()
            }
            cache[cacheKey] = result
        }
        return result
    }

    private fun fetchVietnameseMeaning(clean: String): String {
        val googleBody = executeGet(buildGoogleTranslateUrl(clean))
        val googleMeaning = googleBody?.let { parseGoogleTranslateJson(it, clean) }.orEmpty()
        if (googleMeaning.isNotBlank()) return googleMeaning

        val myMemoryBody = executeGet(buildMyMemoryUrl(clean))
        return myMemoryBody?.let { parseMyMemoryJson(it, clean) }.orEmpty()
    }

    private fun fetchDictionaryMeta(singleWord: String): Pair<String, String?> {
        val body = executeGet(buildDictionaryUrl(singleWord)) ?: return "" to null
        return parseDictionaryJson(body)
    }

    private fun executeGet(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "AuraEnglish/1.0")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                response.body?.string()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseGoogleTranslateJson(json: String, originalEnglish: String): String {
        return try {
            val root = JSONArray(json)
            val sentences = root.optJSONArray(0) ?: return ""
            val sb = StringBuilder()
            for (i in 0 until sentences.length()) {
                val segment = sentences.optJSONArray(i) ?: continue
                val piece = segment.optString(0, "")
                if (piece.isNotBlank()) {
                    sb.append(piece)
                }
            }
            formatMeaning(sb.toString(), originalEnglish)
        } catch (_: Exception) {
            ""
        }
    }

    internal fun parseMyMemoryJson(json: String, originalEnglish: String): String {
        return try {
            val root = JSONObject(json)
            val translated = root.optJSONObject("responseData")?.optString("translatedText", "").orEmpty()
            if (translated.contains("MYMEMORY WARNING", ignoreCase = true)) return ""
            formatMeaning(translated, originalEnglish)
        } catch (_: Exception) {
            ""
        }
    }

    internal fun parseDictionaryJson(json: String): Pair<String, String?> {
        return try {
            val entries = JSONArray(json)
            var phonetic = ""
            var posTag: String? = null

            for (i in 0 until entries.length()) {
                val entry = entries.optJSONObject(i) ?: continue

                if (phonetic.isBlank()) {
                    val direct = normalizePhonetic(entry.optString("phonetic", ""))
                    if (direct.isNotBlank()) {
                        phonetic = direct
                    } else {
                        val phonetics = entry.optJSONArray("phonetics")
                        if (phonetics != null) {
                            for (j in 0 until phonetics.length()) {
                                val text = normalizePhonetic(
                                    phonetics.optJSONObject(j)?.optString("text", "")
                                )
                                if (text.isNotBlank()) {
                                    phonetic = text
                                    break
                                }
                            }
                        }
                    }
                }

                if (posTag == null) {
                    val meanings = entry.optJSONArray("meanings")
                    if (meanings != null) {
                        for (j in 0 until meanings.length()) {
                            val mapped = mapPartOfSpeech(
                                meanings.optJSONObject(j)?.optString("partOfSpeech", "")
                            )
                            if (mapped != null) {
                                posTag = mapped
                                break
                            }
                        }
                    }
                }

                if (phonetic.isNotBlank() && posTag != null) break
            }
            phonetic to posTag
        } catch (_: Exception) {
            "" to null
        }
    }
}
