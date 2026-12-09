package com.UsagiSoda.StickerHop.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import com.airbnb.lottie.AsyncUpdates
import com.airbnb.lottie.LottieCompositionFactory
import com.airbnb.lottie.LottieDrawable
import com.airbnb.lottie.LottieFeatureFlag
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import kotlin.math.min
import kotlin.math.roundToInt

data class ConvertedStickerResult(
    val webpBytes: ByteArray,
    val previewBitmap: Bitmap
)

object StickerConverter {
    private const val TAG = "StickerConverter"

    const val STICKER_SIZE = 512
    const val TRAY_ICON_SIZE = 96
    const val MAX_STATIC_BYTES = 95 * 1024 // WhatsApp limit: 100 KB
    const val MAX_ANIMATED_BYTES = 480 * 1024 // WhatsApp limit: 500 KB
    const val MAX_TRAY_ICON_BYTES = 48 * 1024 // WhatsApp limit: 50 KB
    const val MAX_STICKERS_PER_PACK = 30
    const val MIN_STICKERS_PER_PACK = 3

    /**
     * Splits a sticker pack into WhatsApp-legal chunks of [MIN_STICKERS_PER_PACK]..[MAX_STICKERS_PER_PACK].
     * Prevents invalid trailing parts of 1 or 2 stickers by rebalancing the final two parts
     * (e.g. 31 -> 28 + 3, 32 -> 29 + 3).
     */
    fun splitIntoWhatsAppParts(
        totalCount: Int,
        maxPerPack: Int = MAX_STICKERS_PER_PACK,
        minPerPack: Int = MIN_STICKERS_PER_PACK
    ): List<IntRange> {
        if (totalCount <= 0) return emptyList()
        if (totalCount <= maxPerPack) return listOf(0 until totalCount)

        val parts = mutableListOf<IntRange>()
        var start = 0
        while (start < totalCount) {
            val remaining = totalCount - start
            if (remaining <= maxPerPack) {
                parts.add(start until totalCount)
                break
            }
            val nextRemaining = remaining - maxPerPack
            val take = if (nextRemaining in 1 until minPerPack) {
                remaining - minPerPack
            } else {
                maxPerPack
            }
            parts.add(start until (start + take))
            start += take
        }
        return parts
    }

    fun convertStaticSticker(sourceBytes: ByteArray): ConvertedStickerResult {
        val decoded = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size)
            ?: throw IOException("Unable to decode static sticker image.")

        // Fast-path: Telegram static stickers that are already 512x512 single-frame WebP under 95 KB
        // don't need lossy re-encoding at all.
        if (decoded.width == STICKER_SIZE &&
            decoded.height == STICKER_SIZE &&
            sourceBytes.size <= MAX_STATIC_BYTES &&
            isSingleFrameWebp(sourceBytes)
        ) {
            return ConvertedStickerResult(webpBytes = sourceBytes, previewBitmap = decoded)
        }

        val squared = fitCenteredOnSquare(decoded, STICKER_SIZE)
        if (squared !== decoded) decoded.recycle()

        val encoded = encodeStaticWebpUnderLimit(squared, MAX_STATIC_BYTES)
        return ConvertedStickerResult(webpBytes = encoded, previewBitmap = squared)
    }

    fun convertStaticToAnimatedWebp(sourceBytes: ByteArray): ConvertedStickerResult {
        val decoded = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size)
            ?: throw IOException("Unable to decode static sticker image.")

        val frameWebp: ByteArray
        val previewBitmap: Bitmap
        if (decoded.width == STICKER_SIZE &&
            decoded.height == STICKER_SIZE &&
            sourceBytes.size <= MAX_ANIMATED_BYTES / 3 &&
            isSingleFrameWebp(sourceBytes)
        ) {
            frameWebp = sourceBytes
            previewBitmap = decoded
        } else {
            val squared = fitCenteredOnSquare(decoded, STICKER_SIZE)
            if (squared !== decoded) decoded.recycle()
            frameWebp = encodeSingleWebp(squared, quality = 75)
            previewBitmap = squared
        }

        val animated = AnimatedWebpMuxer.mux(
            canvasWidth = STICKER_SIZE,
            canvasHeight = STICKER_SIZE,
            frames = listOf(
                AnimatedWebpMuxer.EncodedFrame(frameWebp, 500),
                AnimatedWebpMuxer.EncodedFrame(frameWebp, 500)
            )
        )
        return ConvertedStickerResult(webpBytes = animated, previewBitmap = previewBitmap)
    }

    fun convertTgsToAnimatedWebp(tgsBytes: ByteArray): ConvertedStickerResult {
        val json = gunzipOrPlainText(tgsBytes)
        val compositionResult = LottieCompositionFactory.fromJsonStringSync(json, null)
        val composition = compositionResult.value
            ?: throw IOException("Unable to parse Telegram .tgs animation.", compositionResult.exception)

        val rawDurationMs = composition.duration.toLong().coerceIn(500L, 6000L)
        val targetFps = 12
        val frameCount = ((rawDurationMs / 1000f) * targetFps).roundToInt().coerceIn(8, 24)
        val frameDurationMs = (rawDurationMs / frameCount).toInt().coerceIn(40, 250)

        val bounds = composition.bounds
        val compW = bounds.width().coerceAtLeast(1).toFloat()
        val compH = bounds.height().coerceAtLeast(1).toFloat()
        val scale = min(STICKER_SIZE / compW, STICKER_SIZE / compH)
        val offsetX = (STICKER_SIZE - compW * scale) / 2f
        val offsetY = (STICKER_SIZE - compH * scale) / 2f

        val drawable = LottieDrawable().apply {
            setAsyncUpdates(AsyncUpdates.DISABLED)
            enableFeatureFlag(LottieFeatureFlag.MergePathsApi19, true)
            setComposition(composition)
            setBounds(0, 0, bounds.width().coerceAtLeast(1), bounds.height().coerceAtLeast(1))
        }

        val renderedFrames = ArrayList<Bitmap>(frameCount)
        val frameDurations = ArrayList<Int>(frameCount)
        try {
            for (i in 0 until frameCount) {
                val frameBitmap = Bitmap.createBitmap(STICKER_SIZE, STICKER_SIZE, Bitmap.Config.ARGB_8888).apply {
                    setHasAlpha(true)
                }
                val canvas = Canvas(frameBitmap)
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                canvas.save()
                canvas.translate(offsetX, offsetY)
                canvas.scale(scale, scale)
                drawable.progress = i.toFloat() / frameCount.toFloat()
                drawable.draw(canvas)
                canvas.restore()
                renderedFrames.add(frameBitmap)
                frameDurations.add(frameDurationMs)
            }

            val previewBitmap = renderedFrames.first().copy(Bitmap.Config.ARGB_8888, false)
            val animatedBytes = encodeFramesUnderLimit(
                frames = renderedFrames,
                frameDurationsMs = frameDurations,
                maxBytes = MAX_ANIMATED_BYTES
            )
            return ConvertedStickerResult(webpBytes = animatedBytes, previewBitmap = previewBitmap)
        } finally {
            renderedFrames.forEach { if (!it.isRecycled) it.recycle() }
        }
    }

    fun convertWebmToAnimatedWebp(context: Context, webmBytes: ByteArray): ConvertedStickerResult {
        // Primary path: EBML demuxer + dual MediaCodec VP9/VP8 decoder preserving smooth motion & 8-bit alpha
        val decodedFrames = runCatching { WebmAlphaDecoder.decode(webmBytes) }
            .onFailure { err ->
                Log.w(TAG, "WebmAlphaDecoder failed, falling back to MediaMetadataRetriever", err)
            }
            .getOrNull()

        if (!decodedFrames.isNullOrEmpty()) {
            val squaredFrames = ArrayList<Bitmap>(decodedFrames.size)
            val durations = ArrayList<Int>(decodedFrames.size)
            try {
                for (df in decodedFrames) {
                    val bmp = if (df.bitmap.width == STICKER_SIZE && df.bitmap.height == STICKER_SIZE) {
                        df.bitmap.apply { setHasAlpha(true) }
                    } else {
                        val fitted = fitCenteredOnSquare(df.bitmap, STICKER_SIZE)
                        if (fitted !== df.bitmap && !df.bitmap.isRecycled) df.bitmap.recycle()
                        fitted
                    }
                    squaredFrames.add(bmp)
                    durations.add(df.durationMs)
                }

                val previewBitmap = squaredFrames.first().copy(Bitmap.Config.ARGB_8888, false)
                val animatedBytes = encodeFramesUnderLimit(
                    frames = squaredFrames,
                    frameDurationsMs = durations,
                    maxBytes = MAX_ANIMATED_BYTES
                )
                return ConvertedStickerResult(webpBytes = animatedBytes, previewBitmap = previewBitmap)
            } finally {
                squaredFrames.forEach { if (!it.isRecycled) it.recycle() }
                decodedFrames.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
            }
        }

        // Last-resort fallback for non-WebM video containers
        return convertVideoWithRetrieverFallback(context, webmBytes)
    }

    private fun convertVideoWithRetrieverFallback(
        context: Context,
        videoBytes: ByteArray
    ): ConvertedStickerResult {
        val tempFile = File.createTempFile("tg_sticker_", ".webm", context.cacheDir)
        val retriever = MediaMetadataRetriever()
        val renderedFrames = mutableListOf<Bitmap>()
        val durations = mutableListOf<Int>()
        try {
            tempFile.writeBytes(videoBytes)
            retriever.setDataSource(tempFile.absolutePath)

            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceIn(300L, 6000L)
                ?: 2500L

            val targetFps = 12
            val frameCount = ((durationMs / 1000f) * targetFps).roundToInt().coerceIn(6, 24)
            val frameDurationMs = (durationMs / frameCount).toInt().coerceIn(45, 250)

            for (i in 0 until frameCount) {
                val timeUs = (i.toLong() * durationMs * 1000L) / frameCount
                val rawFrame = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                if (rawFrame != null) {
                    val squared = fitCenteredOnSquare(rawFrame, STICKER_SIZE)
                    if (squared !== rawFrame) rawFrame.recycle()
                    renderedFrames.add(squared)
                    durations.add(frameDurationMs)
                }
            }

            if (renderedFrames.isEmpty()) {
                throw IOException("Unable to extract video frames from Telegram .webm sticker.")
            }

            val previewBitmap = renderedFrames.first().copy(Bitmap.Config.ARGB_8888, false)
            val animatedBytes = encodeFramesUnderLimit(
                frames = renderedFrames,
                frameDurationsMs = durations,
                maxBytes = MAX_ANIMATED_BYTES
            )
            return ConvertedStickerResult(webpBytes = animatedBytes, previewBitmap = previewBitmap)
        } finally {
            runCatching { retriever.release() }
            renderedFrames.forEach { if (!it.isRecycled) it.recycle() }
            runCatching { tempFile.delete() }
        }
    }

    fun createTrayIconPng(sourceBitmap: Bitmap): ByteArray {
        val trayBitmap = fitCenteredOnSquare(sourceBitmap, TRAY_ICON_SIZE)
        try {
            val pngOut = ByteArrayOutputStream()
            trayBitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOut)
            val pngBytes = pngOut.toByteArray()
            if (pngBytes.size <= MAX_TRAY_ICON_BYTES) {
                return pngBytes
            }
            return encodeStaticWebpUnderLimit(trayBitmap, MAX_TRAY_ICON_BYTES)
        } finally {
            if (trayBitmap !== sourceBitmap && !trayBitmap.isRecycled) {
                trayBitmap.recycle()
            }
        }
    }

    /**
     * Probes 1-2 representative frames first to predict the optimal (stride, quality) pair
     * instead of brute-force re-encoding every frame across all quality steps, and aborts
     * early mid-pass if accumulated bytes already exceed [maxBytes].
     */
    private fun encodeFramesUnderLimit(
        frames: List<Bitmap>,
        frameDurationsMs: List<Int>,
        maxBytes: Int
    ): ByteArray {
        val qualitySteps = intArrayOf(75, 58, 42, 28, 18)
        val strideSteps = intArrayOf(1, 2, 3)

        // Probe 1-2 frames once per quality to estimate per-frame byte budget quickly
        val probeIndices = if (frames.size >= 3) {
            intArrayOf(0, frames.size / 2)
        } else {
            intArrayOf(0)
        }
        val probeCache = HashMap<Int, Map<Int, ByteArray>>()
        val avgBytesByQuality = HashMap<Int, Int>()

        fun probeAvgBytes(quality: Int): Int {
            avgBytesByQuality[quality]?.let { return it }
            val encodedProbe = HashMap<Int, ByteArray>(probeIndices.size)
            var sum = 0
            for (idx in probeIndices) {
                val bytes = encodeSingleWebp(frames[idx], quality)
                encodedProbe[idx] = bytes
                sum += bytes.size
            }
            probeCache[quality] = encodedProbe
            val avg = (sum / probeIndices.size).coerceAtLeast(1)
            avgBytesByQuality[quality] = avg
            return avg
        }

        // Choose the first (stride, quality) whose probe estimate fits comfortably inside maxBytes
        var startStrideIdx = strideSteps.lastIndex
        var startQualityIdx = qualitySteps.lastIndex
        outer@ for (sIdx in strideSteps.indices) {
            val stride = strideSteps[sIdx]
            val estimatedCount = (frames.size + stride - 1) / stride
            for (qIdx in qualitySteps.indices) {
                val estTotal = probeAvgBytes(qualitySteps[qIdx]).toLong() * estimatedCount + 64L * estimatedCount
                if (estTotal <= (maxBytes * 0.96).toLong()) {
                    startStrideIdx = sIdx
                    startQualityIdx = qIdx
                    break@outer
                }
            }
        }

        var lastResult = ByteArray(0)
        for (sIdx in startStrideIdx until strideSteps.size) {
            val stride = strideSteps[sIdx]
            val sampledIndices = ArrayList<Int>((frames.size + stride - 1) / stride)
            val sampledDurations = ArrayList<Int>((frames.size + stride - 1) / stride)

            var i = 0
            while (i < frames.size) {
                sampledIndices.add(i)
                var mergedDuration = 0
                val groupEnd = min(i + stride, frames.size)
                for (j in i until groupEnd) {
                    mergedDuration += frameDurationsMs.getOrElse(j) { 60 }
                }
                sampledDurations.add(mergedDuration.coerceAtLeast(16))
                i += stride
            }

            // Enforce WhatsApp <= 10s total duration by scaling down proportionally if needed
            val totalDurationMs = sampledDurations.sum()
            val finalDurations = if (totalDurationMs > 9_500) {
                val scaleFactor = 9_500.0 / totalDurationMs.toDouble()
                sampledDurations.map { (it * scaleFactor).roundToInt().coerceAtLeast(16) }
            } else {
                sampledDurations
            }

            val firstQIdx = if (sIdx == startStrideIdx) startQualityIdx else 0
            for (qIdx in firstQIdx until qualitySteps.size) {
                val quality = qualitySteps[qIdx]
                val cachedForQuality = probeCache[quality]
                val isLastAttempt = (sIdx == strideSteps.lastIndex && qIdx == qualitySteps.lastIndex)

                val encodedFrames = ArrayList<AnimatedWebpMuxer.EncodedFrame>(sampledIndices.size)
                var runningBytes = 64L
                var exceededEarly = false

                for ((slot, origIdx) in sampledIndices.withIndex()) {
                    val webpBytes = cachedForQuality?.get(origIdx) ?: encodeSingleWebp(frames[origIdx], quality)
                    encodedFrames.add(
                        AnimatedWebpMuxer.EncodedFrame(
                            webpBytes = webpBytes,
                            durationMs = finalDurations[slot]
                        )
                    )
                    runningBytes += webpBytes.size + 16L
                    // Bail out immediately mid-pass if we already know this quality won't fit
                    if (!isLastAttempt && runningBytes > maxBytes + 8_192L) {
                        exceededEarly = true
                        break
                    }
                }

                if (exceededEarly) continue

                val muxed = AnimatedWebpMuxer.mux(
                    canvasWidth = STICKER_SIZE,
                    canvasHeight = STICKER_SIZE,
                    frames = encodedFrames
                )
                lastResult = muxed
                if (muxed.size <= maxBytes) {
                    return muxed
                }
            }
        }
        return lastResult
    }

    private fun encodeStaticWebpUnderLimit(bitmap: Bitmap, maxBytes: Int): ByteArray {
        val qualities = intArrayOf(88, 72, 56, 40, 26, 14)
        var best = ByteArray(0)
        for (quality in qualities) {
            best = encodeSingleWebp(bitmap, quality)
            if (best.size <= maxBytes) {
                return best
            }
        }
        return best
    }

    private fun encodeSingleWebp(bitmap: Bitmap, quality: Int): ByteArray {
        val out = ByteArrayOutputStream(24 * 1024)
        val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        bitmap.compress(format, quality, out)
        return out.toByteArray()
    }

    private fun isSingleFrameWebp(bytes: ByteArray): Boolean {
        if (bytes.size < 20) return false
        if (bytes[0] != 'R'.code.toByte() ||
            bytes[1] != 'I'.code.toByte() ||
            bytes[2] != 'F'.code.toByte() ||
            bytes[3] != 'F'.code.toByte() ||
            bytes[8] != 'W'.code.toByte() ||
            bytes[9] != 'E'.code.toByte() ||
            bytes[10] != 'B'.code.toByte() ||
            bytes[11] != 'P'.code.toByte()
        ) {
            return false
        }
        // Check VP8X animation flag (bit 1 = 0x02 at byte 20)
        if (bytes[12] == 'V'.code.toByte() &&
            bytes[13] == 'P'.code.toByte() &&
            bytes[14] == '8'.code.toByte() &&
            bytes[15] == 'X'.code.toByte()
        ) {
            val flags = bytes[20].toInt() and 0xFF
            if ((flags and 0x02) != 0) return false
        }
        return true
    }

    private fun fitCenteredOnSquare(source: Bitmap, targetSize: Int): Bitmap {
        val result = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888).apply {
            setHasAlpha(true)
        }
        val canvas = Canvas(result)
        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

        val srcW = source.width.coerceAtLeast(1).toFloat()
        val srcH = source.height.coerceAtLeast(1).toFloat()
        val scale = min(targetSize / srcW, targetSize / srcH)
        val dstW = srcW * scale
        val dstH = srcH * scale
        val left = (targetSize - dstW) / 2f
        val top = (targetSize - dstH) / 2f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, RectF(left, top, left + dstW, top + dstH), paint)
        return result
    }

    private fun gunzipOrPlainText(bytes: ByteArray): String {
        val isGzip = bytes.size >= 2 &&
            bytes[0] == 0x1F.toByte() &&
            bytes[1] == 0x8B.toByte()
        if (!isGzip) {
            return String(bytes, StandardCharsets.UTF_8)
        }
        return GZIPInputStream(ByteArrayInputStream(bytes)).bufferedReader(StandardCharsets.UTF_8).use {
            it.readText()
        }
    }
}
