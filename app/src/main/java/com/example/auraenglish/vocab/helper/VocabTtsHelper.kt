package com.example.auraenglish.vocab.helper

import android.content.Context
import android.speech.tts.TextToSpeech
import android.util.Log
import java.util.Locale

/**
 * Helper phát âm tiếng Anh bằng Android TextToSpeech (TTS) cho danh sách từ vựng và Flashcard.
 *
 * - Tự chờ nếu `speak()` được gọi trước khi TTS khởi tạo xong (`pendingWord`).
 * - Tự fallback theo thứ tự `Locale.US` -> `Locale.UK` -> `Locale.ENGLISH`.
 * - Nhớ gọi [release] trong `onDestroy()` của Activity để tránh rò rỉ bộ nhớ.
 */
class VocabTtsHelper(
    context: Context,
    private val onUnavailable: (() -> Unit)? = null
) {

    private var tts: TextToSpeech? = null
    private var isReady: Boolean = false
    private var isFailed: Boolean = false
    private var isReleased: Boolean = false
    private var pendingWord: String? = null

    init {
        val appContext = context.applicationContext
        tts = TextToSpeech(appContext) { status ->
            if (isReleased) {
                tts?.shutdown()
                tts = null
                return@TextToSpeech
            }

            if (status == TextToSpeech.SUCCESS) {
                val engine = tts
                if (engine != null && configureEnglishLocale(engine)) {
                    engine.setSpeechRate(DEFAULT_SPEECH_RATE)
                    engine.setPitch(DEFAULT_PITCH)
                    isReady = true
                    pendingWord?.let { word ->
                        pendingWord = null
                        speakNow(engine, word)
                    }
                } else {
                    isFailed = true
                    pendingWord = null
                    Log.w(TAG, "Thiết bị không hỗ trợ gói ngôn ngữ tiếng Anh cho TextToSpeech.")
                }
            } else {
                isFailed = true
                pendingWord = null
                Log.w(TAG, "Khởi tạo TextToSpeech thất bại (status=$status).")
            }
        }
    }

    /**
     * Phát âm một từ/câu tiếng Anh.
     *
     * @return `true` nếu đã phát hoặc đang chờ engine khởi tạo xong, `false` nếu thiết bị không có TTS.
     */
    fun speak(text: String): Boolean {
        val cleanText = text.trim()
        if (cleanText.isBlank() || isReleased) return false

        if (isFailed) {
            onUnavailable?.invoke()
            return false
        }

        val engine = tts ?: return false
        if (!isReady) {
            pendingWord = cleanText
            return true
        }

        return speakNow(engine, cleanText)
    }

    fun stop() {
        pendingWord = null
        if (!isReleased) {
            runCatching { tts?.stop() }
        }
    }

    fun release() {
        isReleased = true
        isReady = false
        pendingWord = null
        runCatching {
            tts?.stop()
            tts?.shutdown()
        }
        tts = null
    }

    private fun configureEnglishLocale(engine: TextToSpeech): Boolean {
        val candidates = listOf(Locale.US, Locale.UK, Locale.ENGLISH)
        for (locale in candidates) {
            val result = engine.setLanguage(locale)
            if (result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED) {
                return true
            }
        }
        return false
    }

    private fun speakNow(engine: TextToSpeech, text: String): Boolean {
        val utteranceId = "vocab_${System.currentTimeMillis()}"
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            Log.w(TAG, "Không thể phát âm từ: $text")
            onUnavailable?.invoke()
            return false
        }
        return true
    }

    companion object {
        private const val TAG = "VocabTtsHelper"
        private const val DEFAULT_SPEECH_RATE = 0.95f
        private const val DEFAULT_PITCH = 1.0f
    }
}
