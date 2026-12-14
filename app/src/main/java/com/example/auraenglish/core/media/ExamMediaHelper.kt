package com.example.auraenglish.core.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Resolve ảnh/audio cho đề TOEIC / Listening:
 * - https/http → mạng (MediaPlayer + fallback tải cache)
 * - sample-data/de1/..., de1/..., assets/exams/de1/... → file trong assets
 */
object ExamMediaHelper {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val io = Executors.newCachedThreadPool()

    fun isRemoteUrl(raw: String): Boolean {
        val v = normalizeUrl(raw).lowercase()
        return v.startsWith("http://") || v.startsWith("https://")
    }

    /** Chuẩn hóa URL dán từ Firestore (bỏ quote/whitespace). */
    fun normalizeUrl(raw: String): String =
        raw.trim()
            .trim('"')
            .trim('\'')
            .replace('\u00A0', ' ')
            .trim()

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
                val conn = (URL(normalizeUrl(value)).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    doInput = true
                    setRequestProperty("User-Agent", USER_AGENT)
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

    fun preparePlayer(
        context: Context,
        raw: String,
        onReady: (MediaPlayer) -> Unit,
        onError: () -> Unit
    ): MediaPlayer? {
        val value = normalizeUrl(raw)
        if (value.isEmpty()) {
            onError()
            return null
        }
        return try {
            if (isRemoteUrl(value)) {
                prepareRemote(context.applicationContext, value, onReady, onError)
            } else {
                val assetPath = resolveAssetPath(context, value)
                if (assetPath == null) {
                    onError()
                    return null
                }
                val afd = context.assets.openFd(assetPath)
                MediaPlayer().apply {
                    applyAudioAttrs()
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

    private fun prepareRemote(
        appContext: Context,
        url: String,
        onReady: (MediaPlayer) -> Unit,
        onError: () -> Unit
    ): MediaPlayer {
        val player = MediaPlayer()
        var fellBack = false
        player.applyAudioAttrs()
        player.setOnPreparedListener(onReady)
        player.setOnErrorListener { mp, _, _ ->
            if (!fellBack) {
                fellBack = true
                runCatching { mp.reset() }
                downloadThenPlay(appContext, url, mp, onReady, onError)
            } else {
                onError()
            }
            true
        }
        try {
            player.setDataSource(
                appContext,
                Uri.parse(url),
                mapOf(
                    "User-Agent" to USER_AGENT,
                    "Accept" to "*/*",
                    "Connection" to "keep-alive"
                )
            )
            player.prepareAsync()
        } catch (_: Exception) {
            fellBack = true
            downloadThenPlay(appContext, url, player, onReady, onError)
        }
        return player
    }

    private fun downloadThenPlay(
        appContext: Context,
        url: String,
        player: MediaPlayer,
        onReady: (MediaPlayer) -> Unit,
        onError: () -> Unit
    ) {
        io.execute {
            try {
                val file = downloadToCache(appContext, url)
                mainHandler.post {
                    try {
                        runCatching { player.reset() }
                        player.applyAudioAttrs()
                        player.setOnPreparedListener(onReady)
                        player.setOnErrorListener { _, _, _ ->
                            onError()
                            true
                        }
                        player.setDataSource(file.absolutePath)
                        player.prepareAsync()
                    } catch (_: Exception) {
                        onError()
                    }
                }
            } catch (_: Exception) {
                mainHandler.post { onError() }
            }
        }
    }

    private fun downloadToCache(context: Context, url: String): File {
        val safeName = "cloud_audio_${url.hashCode().toUInt().toString(16)}.bin"
        val file = File(context.cacheDir, safeName)
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept", "*/*")
        }
        conn.inputStream.use { input ->
            file.outputStream().use { output -> input.copyTo(output) }
        }
        if (file.length() <= 0L) {
            file.delete()
            error("empty audio download")
        }
        return file
    }

    private fun MediaPlayer.applyAudioAttrs() {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
        )
    }

    private const val USER_AGENT = "Mozilla/5.0 (Linux; Android 13) AuraEnglish/1.0"
}
