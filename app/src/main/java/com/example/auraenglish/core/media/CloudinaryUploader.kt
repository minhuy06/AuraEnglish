package com.example.auraenglish.core.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

object CloudinaryUploader {

    private const val CLOUD_NAME = "vh1bkmoi"
    private const val UPLOAD_PRESET_AVATAR = "auraenglish_avatar"
    private const val UPLOAD_PRESET_AUDIO = "auraenglish_audio"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun uploadAvatar(context: Context, imageUri: Uri): String =
        uploadFile(context, imageUri, "image", UPLOAD_PRESET_AVATAR, "image/jpeg", "avatar", "jpg", 5 * 1024 * 1024)

    suspend fun uploadAudio(context: Context, audioUri: Uri): String =
        uploadFile(context, audioUri, "video", UPLOAD_PRESET_AUDIO, "audio/mpeg", "audio", "mp3", 20 * 1024 * 1024)

    private suspend fun uploadFile(
        context: Context,
        fileUri: Uri,
        resourceType: String,
        uploadPreset: String,
        defaultMimeType: String,
        filePrefix: String,
        defaultExtension: String,
        maxBytes: Int
    ): String = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val bytes = appCtx.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
            ?: throw IOException("Không đọc được tệp đã chọn")
        if (bytes.size > maxBytes) {
            throw IOException("Tệp vượt quá giới hạn ${maxBytes / (1024 * 1024)}MB")
        }

        val mimeType = appCtx.contentResolver.getType(fileUri) ?: defaultMimeType
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("upload_preset", uploadPreset)
            .addFormDataPart(
                "file",
                "${filePrefix}_${System.currentTimeMillis()}.$defaultExtension",
                bytes.toRequestBody(mimeType.toMediaTypeOrNull())
            )
            .build()

        val request = Request.Builder()
            .url("https://api.cloudinary.com/v1_1/$CLOUD_NAME/$resourceType/upload")
            .post(body)
            .build()

        client.newCall(request).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                throw IOException("Upload Cloudinary thất bại (${res.code}): $raw")
            }
            JSONObject(raw).optString("secure_url").takeIf { it.isNotBlank() }
                ?: throw IOException("Không nhận được secure_url từ Cloudinary")
        }
    }
}