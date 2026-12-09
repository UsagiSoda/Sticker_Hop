package com.UsagiSoda.StickerHop.network

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

data class TelegramStickerPreview(
    val set: TelegramStickerSet,
    val previewImageUrls: List<String?>,
    val estimatedSizeMb: String
)

class TelegramRepository(
    private val baseUrl: String = PROXY_BASE_URL
) {
    private val gson = Gson()

    private val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 24
                maxRequestsPerHost = 10
            }
        )
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private val api: TelegramApiService by lazy {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        Retrofit.Builder()
            .baseUrl(normalizedBaseUrl)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
            .create(TelegramApiService::class.java)
    }

    suspend fun fetchStickerSet(packName: String): TelegramStickerSet = withContext(Dispatchers.IO) {
        val cleanName = packName.trim()
        if (cleanName.isEmpty()) {
            throw IllegalArgumentException("Invalid Telegram sticker pack link.")
        }

        val response = try {
            api.getStickerPack(cleanName)
        } catch (e: JsonParseException) {
            throw IOException("Invalid response from Sticker Hop proxy server.", e)
        }

        if (!response.isSuccessful) {
            val serverMessage = extractErrorMessage(response.errorBody()?.string())
            throw IOException(
                when (response.code()) {
                    400 -> serverMessage ?: "Invalid sticker pack name \"$cleanName\"."
                    404 -> serverMessage ?: "Sticker pack \"$cleanName\" was not found. Check the link and try again."
                    else -> serverMessage ?: "Could not load sticker pack \"$cleanName\" (HTTP ${response.code()})."
                }
            )
        }

        val body = response.body()
            ?: throw IOException("Empty response received for sticker pack \"$cleanName\".")

        if (!body.ok) {
            throw IOException(
                body.error?.takeIf { it.isNotBlank() }
                    ?: "Could not find Telegram sticker pack \"$cleanName\"."
            )
        }

        if (body.stickers.isEmpty()) {
            throw IOException("Telegram sticker pack \"$cleanName\" has no stickers.")
        }

        body.copy(name = body.name.ifBlank { cleanName })
    }

    fun buildFileUrl(fileId: String): String {
        val normalizedBaseUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        return normalizedBaseUrl.toHttpUrl()
            .newBuilder()
            .addPathSegment("file")
            .addQueryParameter("file_id", fileId)
            .build()
            .toString()
    }

    suspend fun downloadFile(fileId: String): ByteArray = withContext(Dispatchers.IO) {
        if (fileId.isBlank()) {
            throw IOException("Sticker file_id is missing.")
        }
        val response = api.downloadFile(fileId)
        if (!response.isSuccessful) {
            val serverMessage = extractErrorMessage(response.errorBody()?.string())
            throw IOException(
                serverMessage ?: "Failed to download sticker file (HTTP ${response.code()})."
            )
        }
        response.body()?.use { it.bytes() }
            ?: throw IOException("Empty sticker file response for $fileId.")
    }

    suspend fun fetchPackPreview(rawUrlOrName: String): TelegramStickerPreview {
        val packName = parsePackShortName(rawUrlOrName)
            ?: throw IllegalArgumentException("Invalid Telegram sticker pack link.")
        val set = fetchStickerSet(packName)

        val previewUrls = set.stickers.take(3).map { sticker ->
            val previewFileId = sticker.fileId.takeIf { it.isNotBlank() }
                ?: sticker.thumbnailId?.takeIf { it.isNotBlank() }
            previewFileId?.let { buildFileUrl(it) }
        }

        val estimatedPerStickerBytes = if (set.isAnimatedPack) 120_000L else 45_000L
        val estimatedMb = formatSizeMb(set.stickers.size * estimatedPerStickerBytes)
        return TelegramStickerPreview(
            set = set,
            previewImageUrls = previewUrls,
            estimatedSizeMb = estimatedMb
        )
    }

    private fun extractErrorMessage(rawErrorBody: String?): String? {
        if (rawErrorBody.isNullOrBlank()) return null
        return runCatching {
            val obj = gson.fromJson(rawErrorBody, JsonObject::class.java)
            listOf("error", "description", "message")
                .firstNotNullOfOrNull { key ->
                    obj?.get(key)?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
                }
        }.getOrNull()
    }

    companion object {
        const val PROXY_BASE_URL = "https://stickerhop-proxy.rafael-sebas-ald.workers.dev/"

        private val ADDSTICKERS_REGEX = Regex(
            pattern = """(?:https?://)?(?:www\.)?(?:t\.me|telegram\.me|telegram\.dog)/addstickers/([A-Za-z0-9_]+)""",
            option = RegexOption.IGNORE_CASE
        )
        private val TG_SCHEME_REGEX = Regex(
            pattern = """tg://addstickers\?set=([A-Za-z0-9_]+)""",
            option = RegexOption.IGNORE_CASE
        )

        fun parsePackShortName(rawInput: String): String? {
            val trimmed = rawInput.trim()
            if (trimmed.isEmpty()) return null
            ADDSTICKERS_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            TG_SCHEME_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
            return null
        }

        fun formatSizeMb(bytes: Long): String {
            val mb = bytes / (1024.0 * 1024.0)
            return if (mb < 0.1) {
                String.format(Locale.US, "%.0f KB", (bytes / 1024.0).coerceAtLeast(1.0))
            } else {
                String.format(Locale.US, "%.1f MB", mb)
            }
        }
    }
}
