package com.UsagiSoda.StickerHop.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesomeMosaic
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.UsagiSoda.StickerHop.ui.model.StickerItem
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateRadius
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

private sealed interface TgsPreviewState {
    data object Loading : TgsPreviewState
    data class Ready(val json: String) : TgsPreviewState
    data object Error : TgsPreviewState
}

private object StickerPreviewMediaCache {
    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val tgsJsonCache = LruCache<String, String>(30)

    @Volatile
    private var videoImageLoader: ImageLoader? = null

    fun getVideoImageLoader(context: Context): ImageLoader {
        return videoImageLoader ?: synchronized(this) {
            videoImageLoader ?: ImageLoader.Builder(context.applicationContext)
                .okHttpClient(httpClient)
                .components {
                    add(VideoFrameDecoder.Factory())
                }
                .crossfade(true)
                .build()
                .also { videoImageLoader = it }
        }
    }

    suspend fun loadTgsJson(url: String): String = withContext(Dispatchers.IO) {
        synchronized(tgsJsonCache) {
            tgsJsonCache.get(url)
        }?.let { return@withContext it }

        val request = Request.Builder().url(url).build()
        val bytes = httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("Failed to fetch TGS preview (HTTP ${response.code})")
            }
            response.body?.bytes() ?: throw IOException("Empty TGS preview response")
        }

        val json = decompressTgsToUtf8(bytes)
        synchronized(tgsJsonCache) {
            tgsJsonCache.put(url, json)
        }
        json
    }

    private fun decompressTgsToUtf8(bytes: ByteArray): String {
        val isGzip = bytes.size >= 2 &&
            bytes[0] == 0x1F.toByte() &&
            bytes[1] == 0x8B.toByte()
        if (!isGzip) {
            return String(bytes, StandardCharsets.UTF_8)
        }
        return GZIPInputStream(ByteArrayInputStream(bytes))
            .bufferedReader(StandardCharsets.UTF_8)
            .use { it.readText() }
    }
}

/**
 * Renders a sticker preview thumbnail preserving background transparency across all Telegram formats:
 * - Animated `.tgs` (GZIP Lottie): downloads & gunzips on `Dispatchers.IO` and loops with `LottieAnimation`.
 * - Video `.webm`: loads the first frame using Coil's `VideoFrameDecoder`.
 * - Static `.webp` (or local file/drawable): loads with standard Coil `AsyncImage`.
 */
@Composable
fun StickerPreviewThumbnail(
    sticker: StickerItem,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = StickerCrateRadius.Xs
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        when {
            !sticker.filePath.isNullOrBlank() -> {
                AsyncImage(
                    model = File(sticker.filePath),
                    contentDescription = sticker.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            sticker.drawableRes != null -> {
                Image(
                    painter = painterResource(id = sticker.drawableRes),
                    contentDescription = sticker.label,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            sticker.isAnimated && !sticker.imageUrl.isNullOrBlank() -> {
                TgsAnimatedPreview(
                    url = sticker.imageUrl,
                    contentDescription = sticker.label
                )
            }

            sticker.isVideo && !sticker.imageUrl.isNullOrBlank() -> {
                WebmVideoPreview(
                    url = sticker.imageUrl,
                    contentDescription = sticker.label
                )
            }

            !sticker.imageUrl.isNullOrBlank() -> {
                StaticStickerPreview(
                    url = sticker.imageUrl,
                    contentDescription = sticker.label
                )
            }

            else -> {
                PreviewFallbackIcon(contentDescription = sticker.label)
            }
        }
    }
}

@Composable
private fun TgsAnimatedPreview(
    url: String,
    contentDescription: String
) {
    val loadState by produceState<TgsPreviewState>(initialValue = TgsPreviewState.Loading, key1 = url) {
        value = runCatching {
            TgsPreviewState.Ready(StickerPreviewMediaCache.loadTgsJson(url))
        }.getOrElse {
            TgsPreviewState.Error
        }
    }

    when (val state = loadState) {
        is TgsPreviewState.Loading -> {
            SubtlePreviewLoader()
        }

        is TgsPreviewState.Error -> {
            PreviewFallbackIcon(contentDescription = contentDescription)
        }

        is TgsPreviewState.Ready -> {
            val compositionResult = rememberLottieComposition(
                spec = LottieCompositionSpec.JsonString(state.json),
                cacheKey = url
            )
            when {
                compositionResult.value != null -> {
                    LottieAnimation(
                        composition = compositionResult.value,
                        iterations = LottieConstants.IterateForever,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                compositionResult.isFailure -> {
                    PreviewFallbackIcon(contentDescription = contentDescription)
                }

                else -> {
                    SubtlePreviewLoader()
                }
            }
        }
    }
}

@Composable
private fun WebmVideoPreview(
    url: String,
    contentDescription: String
) {
    val context = LocalContext.current
    val videoImageLoader = remember(context) {
        StickerPreviewMediaCache.getVideoImageLoader(context)
    }
    var painterState by remember(url) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Loading(null))
    }

    val request = remember(url, context) {
        ImageRequest.Builder(context)
            .data(url)
            .videoFrameMillis(0L)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .allowHardware(false)
            // Always decode with VideoFrameDecoder even when proxy omits a video/* MIME type
            .decoderFactory { result, options, loader ->
                VideoFrameDecoder.Factory().create(result, options, loader)
                    ?: VideoFrameDecoder(result.source, options)
            }
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            imageLoader = videoImageLoader,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            onState = { painterState = it },
            modifier = Modifier.fillMaxSize()
        )
        when (painterState) {
            is AsyncImagePainter.State.Loading -> SubtlePreviewLoader()
            is AsyncImagePainter.State.Error -> PreviewFallbackIcon(contentDescription = contentDescription)
            else -> Unit
        }
    }
}

@Composable
private fun StaticStickerPreview(
    url: String,
    contentDescription: String
) {
    val context = LocalContext.current
    var painterState by remember(url) {
        mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Loading(null))
    }

    val request = remember(url, context) {
        ImageRequest.Builder(context)
            .data(url)
            .bitmapConfig(Bitmap.Config.ARGB_8888)
            .crossfade(true)
            .build()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent),
        contentAlignment = Alignment.Center
    ) {
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            onState = { painterState = it },
            modifier = Modifier.fillMaxSize()
        )
        when (painterState) {
            is AsyncImagePainter.State.Loading -> SubtlePreviewLoader()
            is AsyncImagePainter.State.Error -> PreviewFallbackIcon(contentDescription = contentDescription)
            else -> Unit
        }
    }
}

@Composable
private fun SubtlePreviewLoader() {
    CircularProgressIndicator(
        modifier = Modifier.size(20.dp),
        strokeWidth = 2.dp,
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
        trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
    )
}

@Composable
private fun PreviewFallbackIcon(contentDescription: String) {
    Icon(
        imageVector = Icons.Outlined.AutoAwesomeMosaic,
        contentDescription = contentDescription,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(24.dp)
    )
}
