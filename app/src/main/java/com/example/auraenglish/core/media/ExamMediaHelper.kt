package com.example.auraenglish.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import java.net.HttpURLConnection
import java.net.URL

/**
 * Resolve ảnh/audio cho đề TOEIC:
 * - https/http → mạng
 * - sample-data/de1/..., de1/..., assets/exams/de1/... → file trong assets
 */
object ExamMediaHelper {

    fun isRemoteUrl(raw: String): Boolean {
        val v = raw.trim().lowercase()
        return v.startsWith("http://") || v.startsWith("https://")
    }

    /** Đường dẫn asset tương đối (vd exams/de1/pic_part1_1.png), null nếu remote hoặc không tìm thấy. */
    fun resolveAssetPath(context: Context, raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || isRemoteUrl(value)) return null
        val cleaned = value
            .removePrefix("asset://")
            .removePrefix("file:///android_asset/")
            .removePrefix("assets/")
            .trimStart('/')
        val fileName = cleaned.substringAfterLast('/')
        val candidates = linkedSetOf(
            cleaned,
            "exams/de1/$fileName",
            "exams/$fileName",
            cleaned.removePrefix("sample-data/"),
            "exams/" + cleaned.removePrefix("sample-data/")
        )
        return candidates.firstOrNull { assetExists(context, it) }
    }

    fun assetExists(context: Context, path: String): Boolean {
        return try {
            context.assets.open(path).close()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun loadBitmap(context: Context, raw: String): Bitmap? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        return try {
            if (isRemoteUrl(value)) {
                val conn = (URL(value).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    doInput = true
                }
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            } else {
                val assetPath = resolveAssetPath(context, value) ?: return null
                context.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun preparePlayer(context: Context, raw: String, onReady: (MediaPlayer) -> Unit, onError: () -> Unit): MediaPlayer? {
        val value = raw.trim()
        if (value.isEmpty()) {
            onError()
            return null
        }
        return try {
            if (isRemoteUrl(value)) {
                MediaPlayer().apply {
                    setDataSource(value)
                    setOnPreparedListener(onReady)
                    setOnErrorListener { _, _, _ ->
                        onError()
                        true
                    }
                    prepareAsync()
                }
            } else {
                val assetPath = resolveAssetPath(context, value)
                if (assetPath == null) {
                    onError()
                    return null
                }
                val afd = context.assets.openFd(assetPath)
                MediaPlayer().apply {
                    setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    afd.close()
                    setOnPreparedListener(onReady)
                    setOnErrorListener { _, _, _ ->
                        onError()
                        true
                    }
                    prepareAsync()
                }
            }
        } catch (_: Exception) {
            onError()
            null
        }
    }
}
