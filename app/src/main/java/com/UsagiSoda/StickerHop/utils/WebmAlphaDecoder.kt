package com.UsagiSoda.StickerHop.utils

import android.graphics.Bitmap
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap

data class DecodedVideoFrame(
    val bitmap: Bitmap,
    val durationMs: Int
)

/**
 * Decodes Telegram .webm video stickers (VP9 / VP8) frame-by-frame via Android MediaCodec,
 * decoding both the primary color stream and the Matroska BlockAdditions alpha stream
 * (AlphaMode = 1) so output Bitmaps preserve true smooth motion and full 8-bit transparency.
 */
object WebmAlphaDecoder {

    private const val MAX_KEPT_FRAMES = 24
    private const val DEQUEUE_TIMEOUT_US = 2_000L

    private val preferredDecoderCache = ConcurrentHashMap<String, String>()

    // Precomputed lookup table mapping studio/limited-range luma [16..235] -> [0..255]
    private val LIMITED_ALPHA_LUT = ByteArray(256) { y ->
        (((y - 16) * 255 + 109) / 219).coerceIn(0, 255).toByte()
    }

    private val LIMITED_Y_LUT = IntArray(256) { y ->
        298 * (y - 16).coerceAtLeast(0)
    }

    private class AlphaPlane(
        val width: Int,
        val height: Int,
        val alphaBytes: ByteArray
    )

    fun decode(webmBytes: ByteArray): List<DecodedVideoFrame> {
        val parsed = WebmParser.parse(webmBytes)
        val totalFrames = parsed.frames.size
        if (totalFrames == 0) {
            throw IOException("WebM sticker contains no frames.")
        }

        // Choose which frame indices to retain (while still decoding all frames for inter-frame prediction)
        val keptPlan = buildKeptFramePlan(parsed.frames, MAX_KEPT_FRAMES)
        val keptIndexSet = keptPlan.keys

        // Pass 1: Decode alpha VP9/VP8 stream if present
        val alphaPlanes = HashMap<Int, AlphaPlane>(keptIndexSet.size)
        val hasAlphaStream = parsed.hasAlpha && parsed.frames.firstOrNull()?.alphaData != null
        if (hasAlphaStream) {
            val alphaPayloads = parsed.frames.mapNotNull { it.alphaData }
            if (alphaPayloads.size == totalFrames) {
                val alphaColorInfo = WebmParser.detectVp9ColorInfo(alphaPayloads.first())
                decodeVideoStream(
                    mimeType = parsed.mimeType,
                    width = parsed.width,
                    height = parsed.height,
                    payloads = alphaPayloads,
                    keepIndices = keptIndexSet
                ) { frameIdx, image ->
                    alphaPlanes[frameIdx] = extractAlphaPlane(image, alphaColorInfo.isFullRange)
                }
            }
        }

        // Pass 2: Decode color VP9/VP8 stream and composite with alpha plane into ARGB_8888 Bitmaps
        val colorPayloads = parsed.frames.map { it.colorData }
        val colorInfo = WebmParser.detectVp9ColorInfo(colorPayloads.first())
        val decodedMap = LinkedHashMap<Int, Bitmap>(keptIndexSet.size)

        try {
            decodeVideoStream(
                mimeType = parsed.mimeType,
                width = parsed.width,
                height = parsed.height,
                payloads = colorPayloads,
                keepIndices = keptIndexSet
            ) { frameIdx, image ->
                val alphaPlane = alphaPlanes[frameIdx]
                decodedMap[frameIdx] = yuvImageToArgbBitmap(
                    image = image,
                    alphaPlane = alphaPlane,
                    colorInfo = colorInfo
                )
            }
        } catch (e: Exception) {
            decodedMap.values.forEach { if (!it.isRecycled) it.recycle() }
            throw e
        }

        val result = keptPlan.entries.mapNotNull { (idx, durationMs) ->
            val bmp = decodedMap[idx] ?: return@mapNotNull null
            DecodedVideoFrame(bitmap = bmp, durationMs = durationMs)
        }

        if (result.isEmpty()) {
            throw IOException("MediaCodec decoded 0 frames from WebM sticker.")
        }
        return result
    }

    /**
     * Selects up to [maxFrames] evenly distributed frame indices, merging the durations
     * of any skipped frames onto the preceding kept frame so animation speed stays accurate.
     */
    internal fun buildKeptFramePlan(
        frames: List<WebmFrame>,
        maxFrames: Int = MAX_KEPT_FRAMES
    ): LinkedHashMap<Int, Int> {
        val plan = LinkedHashMap<Int, Int>()
        if (frames.isEmpty()) return plan

        if (frames.size <= maxFrames) {
            frames.forEachIndexed { idx, frame ->
                plan[idx] = frame.durationMs.coerceIn(16, 1000)
            }
            return plan
        }

        val keptIndices = LinkedHashSet<Int>(maxFrames)
        for (k in 0 until maxFrames) {
            val idx = ((k.toDouble() * frames.size) / maxFrames).toInt().coerceIn(0, frames.lastIndex)
            keptIndices.add(idx)
        }

        var activeIdx = 0
        var accumulatedMs = 0
        for (i in frames.indices) {
            if (i in keptIndices && i != 0) {
                plan[activeIdx] = accumulatedMs.coerceIn(16, 1000)
                activeIdx = i
                accumulatedMs = frames[i].durationMs
            } else {
                accumulatedMs += frames[i].durationMs
            }
        }
        plan[activeIdx] = accumulatedMs.coerceIn(16, 1000)
        return plan
    }

    private fun decodeVideoStream(
        mimeType: String,
        width: Int,
        height: Int,
        payloads: List<ByteArray>,
        keepIndices: Set<Int>,
        onFrameDecoded: (frameIdx: Int, image: Image) -> Unit
    ) {
        val codec = createPreferredDecoder(mimeType)
        try {
            val maxInputSize = payloads.maxOf { it.size }.coerceAtLeast(65_536)
            val format = MediaFormat.createVideoFormat(mimeType, width, height).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
                )
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, maxInputSize)
            }
            codec.configure(format, null, null, 0)
            codec.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputIdx = 0
            var inputDone = false
            var outputDone = false
            var consecutiveEmptyPolls = 0
            var fallbackOutputIdx = 0

            while (!outputDone && consecutiveEmptyPolls < 1_000) {
                var madeProgress = false

                // Feed next input frame without blocking longer than needed
                if (!inputDone) {
                    val inBufIdx = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US)
                    if (inBufIdx >= 0) {
                        madeProgress = true
                        if (inputIdx < payloads.size) {
                            val inputBuf = codec.getInputBuffer(inBufIdx)
                                ?: throw IOException("MediaCodec input buffer was null.")
                            inputBuf.clear()
                            val frameBytes = payloads[inputIdx]
                            inputBuf.put(frameBytes)
                            val flags = if (inputIdx == 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                            codec.queueInputBuffer(
                                inBufIdx,
                                0,
                                frameBytes.size,
                                inputIdx.toLong() * 1_000L,
                                flags
                            )
                            inputIdx++
                        } else {
                            codec.queueInputBuffer(
                                inBufIdx,
                                0,
                                0,
                                0L,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            inputDone = true
                        }
                    }
                }

                // Drain immediately available outputs (non-blocking while still feeding inputs)
                val outTimeout = if (inputDone || !madeProgress) DEQUEUE_TIMEOUT_US else 0L
                var draining = true
                while (draining) {
                    val outBufIdx = codec.dequeueOutputBuffer(bufferInfo, outTimeout)
                    when {
                        outBufIdx >= 0 -> {
                            madeProgress = true
                            val isEos = (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0
                            if (bufferInfo.size > 0) {
                                val mappedIdx = if (bufferInfo.presentationTimeUs >= 0L) {
                                    (bufferInfo.presentationTimeUs / 1_000L).toInt()
                                } else {
                                    fallbackOutputIdx
                                }
                                fallbackOutputIdx++

                                if (mappedIdx in keepIndices) {
                                    val image = codec.getOutputImage(outBufIdx)
                                    try {
                                        if (image != null) {
                                            onFrameDecoded(mappedIdx, image)
                                        }
                                    } finally {
                                        image?.close()
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outBufIdx, false)
                            if (isEos) {
                                outputDone = true
                                draining = false
                            }
                        }
                        outBufIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            madeProgress = true
                        }
                        else -> {
                            draining = false
                        }
                    }
                }

                consecutiveEmptyPolls = if (madeProgress) 0 else consecutiveEmptyPolls + 1
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }

    private fun createPreferredDecoder(mimeType: String): MediaCodec {
        val cachedName = preferredDecoderCache[mimeType]
        if (cachedName != null) {
            return if (cachedName.isNotEmpty()) {
                runCatching { MediaCodec.createByCodecName(cachedName) }
                    .getOrElse { MediaCodec.createDecoderByType(mimeType) }
            } else {
                MediaCodec.createDecoderByType(mimeType)
            }
        }

        val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        val softwareDecoder = codecList.firstOrNull { info ->
            if (info.isEncoder) return@firstOrNull false
            if (!info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }) {
                return@firstOrNull false
            }
            val lower = info.name.lowercase()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                info.isSoftwareOnly
            } else {
                lower.startsWith("omx.google.") || lower.startsWith("c2.android.")
            }
        }

        val resolvedName = softwareDecoder?.name.orEmpty()
        preferredDecoderCache[mimeType] = resolvedName
        return if (resolvedName.isNotEmpty()) {
            runCatching { MediaCodec.createByCodecName(resolvedName) }
                .getOrElse { MediaCodec.createDecoderByType(mimeType) }
        } else {
            MediaCodec.createDecoderByType(mimeType)
        }
    }

    private fun copyBufferToArray(buffer: ByteBuffer): ByteArray {
        val dup = buffer.duplicate()
        dup.clear()
        val arr = ByteArray(dup.remaining())
        dup.get(arr)
        return arr
    }

    private fun extractAlphaPlane(image: Image, isFullRange: Boolean): AlphaPlane {
        val crop = image.cropRect
        val width = crop.width().coerceAtLeast(1)
        val height = crop.height().coerceAtLeast(1)
        val yPlane = image.planes[0]
        val yArr = copyBufferToArray(yPlane.buffer)
        val rowStride = yPlane.rowStride
        val pixelStride = yPlane.pixelStride

        val alphaBytes = ByteArray(width * height)
        if (isFullRange && pixelStride == 1) {
            for (row in 0 until height) {
                val srcOffset = (crop.top + row) * rowStride + crop.left
                System.arraycopy(yArr, srcOffset, alphaBytes, row * width, width)
            }
        } else if (isFullRange) {
            var dst = 0
            for (row in 0 until height) {
                var src = (crop.top + row) * rowStride + crop.left * pixelStride
                for (col in 0 until width) {
                    alphaBytes[dst++] = yArr[src]
                    src += pixelStride
                }
            }
        } else {
            val lut = LIMITED_ALPHA_LUT
            var dst = 0
            if (pixelStride == 1) {
                for (row in 0 until height) {
                    var src = (crop.top + row) * rowStride + crop.left
                    val end = src + width
                    while (src < end) {
                        alphaBytes[dst++] = lut[yArr[src++].toInt() and 0xFF]
                    }
                }
            } else {
                for (row in 0 until height) {
                    var src = (crop.top + row) * rowStride + crop.left * pixelStride
                    repeat(width) {
                        alphaBytes[dst++] = lut[yArr[src].toInt() and 0xFF]
                        src += pixelStride
                    }
                }
            }
        }
        return AlphaPlane(width = width, height = height, alphaBytes = alphaBytes)
    }

    private fun yuvImageToArgbBitmap(
        image: Image,
        alphaPlane: AlphaPlane?,
        colorInfo: Vp9ColorInfo
    ): Bitmap {
        val crop = image.cropRect
        val width = crop.width().coerceAtLeast(1)
        val height = crop.height().coerceAtLeast(1)
        val cropTop = crop.top
        val cropLeft = crop.left

        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]

        val yArr = copyBufferToArray(yPlane.buffer)
        val uArr = copyBufferToArray(uPlane.buffer)
        val vArr = copyBufferToArray(vPlane.buffer)

        val yRowStride = yPlane.rowStride
        val yPixelStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixelStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixelStride = vPlane.pixelStride

        val hasMatchingAlpha = alphaPlane != null &&
            alphaPlane.width == width &&
            alphaPlane.height == height
        val alphaBytes = if (hasMatchingAlpha) alphaPlane.alphaBytes else null

        // Hoist color conversion coefficients outside the pixel loop
        val isFullRange = colorInfo.isFullRange
        val rvCoeff: Int
        val guCoeff: Int
        val gvCoeff: Int
        val buCoeff: Int
        if (isFullRange) {
            if (colorInfo.isBt709) {
                rvCoeff = 403; guCoeff = 48; gvCoeff = 120; buCoeff = 475
            } else {
                rvCoeff = 359; guCoeff = 88; gvCoeff = 183; buCoeff = 454
            }
        } else {
            if (colorInfo.isBt709) {
                rvCoeff = 459; guCoeff = 55; gvCoeff = 136; buCoeff = 541
            } else {
                rvCoeff = 409; guCoeff = 100; gvCoeff = 208; buCoeff = 516
            }
        }
        val limitedYLut = LIMITED_Y_LUT

        val pixels = IntArray(width * height)
        var dst = 0

        for (row in 0 until height) {
            val srcYRow = cropTop + row
            val srcUvRow = srcYRow ushr 1
            var yIdx = srcYRow * yRowStride + cropLeft * yPixelStride
            val uRowOffset = srcUvRow * uRowStride
            val vRowOffset = srcUvRow * vRowStride

            for (col in 0 until width) {
                val a = if (alphaBytes != null) {
                    alphaBytes[dst].toInt() and 0xFF
                } else if (alphaPlane != null) {
                    val ax = (col * alphaPlane.width) / width
                    val ay = (row * alphaPlane.height) / height
                    alphaPlane.alphaBytes[ay * alphaPlane.width + ax].toInt() and 0xFF
                } else {
                    255
                }

                if (a == 0) {
                    pixels[dst++] = 0
                    yIdx += yPixelStride
                    continue
                }

                val y = yArr[yIdx].toInt() and 0xFF
                yIdx += yPixelStride

                val uvCol = (cropLeft + col) ushr 1
                val u = (uArr[uRowOffset + uvCol * uPixelStride].toInt() and 0xFF) - 128
                val v = (vArr[vRowOffset + uvCol * vPixelStride].toInt() and 0xFF) - 128

                var r: Int
                var g: Int
                var b: Int
                if (isFullRange) {
                    r = y + ((rvCoeff * v + 128) shr 8)
                    g = y - ((guCoeff * u + gvCoeff * v + 128) shr 8)
                    b = y + ((buCoeff * u + 128) shr 8)
                } else {
                    val yScaled = limitedYLut[y]
                    r = (yScaled + rvCoeff * v + 128) shr 8
                    g = (yScaled - guCoeff * u - gvCoeff * v + 128) shr 8
                    b = (yScaled + buCoeff * u + 128) shr 8
                }

                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255

                pixels[dst++] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }

        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setHasAlpha(true)
            setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }
}
