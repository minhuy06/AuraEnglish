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
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.TimeUnit

object CloudinaryUploader {

    private const val CLOUD_NAME = "al075m83"
    // Tạo 2 Upload preset Unsigned trên Cloudinary (Settings → Upload):
    // auraenglish_image (ảnh) và auraenglish_audio (audio/video).
    private const val UPLOAD_PRESET_IMAGE = "auraenglish_image"
    private const val UPLOAD_PRESET_AUDIO = "auraenglish_audio"

    private const val FOLDER_AVATARS = "auraenglish/avatars"
    private const val FOLDER_EXAMS = "auraenglish/exams"

    fun examFolder(examKey: String?): String {
        val raw = examKey?.trim().orEmpty()
        if (raw.isEmpty()) return FOLDER_EXAMS
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace('đ', 'd')
            .replace('Đ', 'd')
            .lowercase(Locale.US)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
        return if (normalized.isEmpty()) FOLDER_EXAMS else "$FOLDER_EXAMS/$normalized"
    }

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    suspend fun uploadAvatar(context: Context, imageUri: Uri): String =
        uploadFile(
            context = context,
            fileUri = imageUri,
            resourceType = "image",
            uploadPreset = UPLOAD_PRESET_IMAGE,
            assetFolder = FOLDER_AVATARS,
            defaultMimeType = "image/jpeg",
            filePrefix = "avatar",
            defaultExtension = "jpg",
            maxBytes = 5 * 1024 * 1024
        )

    suspend fun uploadImage(
        context: Context,
        imageUri: Uri,
        assetFolder: String = FOLDER_EXAMS
    ): String {
        val rawUrl = uploadFile(
            context = context,
            fileUri = imageUri,
            resourceType = "image",
            uploadPreset = UPLOAD_PRESET_IMAGE,
            assetFolder = assetFolder,
            defaultMimeType = "image/jpeg",
            filePrefix = "exam_img",
            defaultExtension = "jpg",
            maxBytes = 5 * 1024 * 1024
        )
        return rawUrl.replace("/image/upload/", "/image/upload/f_auto,q_auto,w_900/")
    }

    suspend fun uploadAudio(
        context: Context,
        audioUri: Uri,
        assetFolder: String = FOLDER_EXAMS
    ): String =
        uploadFile(
            context = context,
            fileUri = audioUri,
            resourceType = "video",
            uploadPreset = UPLOAD_PRESET_AUDIO,
            assetFolder = assetFolder,
            defaultMimeType = "audio/mpeg",
            filePrefix = "audio",
            defaultExtension = "mp3",
            maxBytes = 20 * 1024 * 1024
        )

    private suspend fun uploadFile(
        context: Context,
        fileUri: Uri,
        resourceType: String,
        uploadPreset: String,
        assetFolder: String,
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
            .addFormDataPart("asset_folder", assetFolder)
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