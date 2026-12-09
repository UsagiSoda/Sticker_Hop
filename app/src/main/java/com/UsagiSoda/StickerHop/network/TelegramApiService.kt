package com.UsagiSoda.StickerHop.network

import com.google.gson.annotations.SerializedName
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Query
import retrofit2.http.Streaming

data class TelegramStickerSet(
    @SerializedName("ok") val ok: Boolean = false,
    @SerializedName("name") val name: String = "",
    @SerializedName("title") val title: String = "",
    @SerializedName("is_animated") val isAnimated: Boolean = false,
    @SerializedName("is_video") val isVideo: Boolean = false,
    @SerializedName("stickers") val stickers: List<TelegramSticker> = emptyList(),
    @SerializedName("error", alternate = ["description", "message"]) val error: String? = null
) {
    val isAnimatedPack: Boolean
        get() = isAnimated || isVideo || stickers.any { it.isAnimated || it.isVideo }
}

data class TelegramSticker(
    @SerializedName("file_id") val fileId: String = "",
    @SerializedName("emoji") val emoji: String? = null,
    @SerializedName("is_animated") val isAnimated: Boolean = false,
    @SerializedName("is_video") val isVideo: Boolean = false,
    @SerializedName("thumbnail_id", alternate = ["thumb_id"]) val thumbnailId: String? = null
)

interface TelegramApiService {
    @GET("pack")
    suspend fun getStickerPack(@Query("name") name: String): Response<TelegramStickerSet>

    @Streaming
    @GET("file")
    suspend fun downloadFile(@Query("file_id") fileId: String): Response<ResponseBody>
}
