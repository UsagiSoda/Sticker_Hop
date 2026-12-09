package com.UsagiSoda.StickerHop

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.UsagiSoda.StickerHop.network.TelegramRepository
import com.UsagiSoda.StickerHop.utils.StickerConverter
import com.UsagiSoda.StickerHop.utils.WebmAlphaDecoder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.nio.charset.StandardCharsets

@RunWith(AndroidJUnit4::class)
class WebmAlphaInstrumentedTest {

    @Test
    fun realTelegramWebmSticker_decodesAnimatedFramesWithTransparencyAndValidWebpAlpha() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repo = TelegramRepository()
        val set = repo.fetchStickerSet("ButterscotchWIP")
        val videoStickers = set.stickers.filter { it.isVideo }.take(5)
        var transparentWebmBytes: ByteArray? = null
        val summary = StringBuilder()

        for ((idx, videoSticker) in videoStickers.withIndex()) {
            val webmBytes = repo.downloadFile(videoSticker.fileId)
            val parsed = com.UsagiSoda.StickerHop.utils.WebmParser.parse(webmBytes)
            val decodedFrames = WebmAlphaDecoder.decode(webmBytes)
            assertTrue("Expected > 5 decoded frames, got ${decodedFrames.size}", decodedFrames.size > 5)

            val firstFrame = decodedFrames.first().bitmap
            val midFrame = decodedFrames[decodedFrames.size / 2].bitmap

            var minA = 255
            var maxA = 0
            var transparentCount = 0
            var opaqueCount = 0
            var diffPixels = 0
            for (y in 0 until firstFrame.height step 4) {
                for (x in 0 until firstFrame.width step 4) {
                    val p0 = firstFrame.getPixel(x, y)
                    val pMid = midFrame.getPixel(x, y)
                    val a0 = Color.alpha(p0)
                    if (a0 < minA) minA = a0
                    if (a0 > maxA) maxA = a0
                    if (a0 == 0) transparentCount++
                    if (a0 >= 250) opaqueCount++
                    if (p0 != pMid) diffPixels++
                }
            }
            summary.appendLine(
                "sticker[$idx]: frames=${parsed.frames.size}, decoded=${decodedFrames.size}, " +
                    "minA=$minA, maxA=$maxA, trans=$transparentCount, opaque=$opaqueCount, diff=$diffPixels"
            )
            assertTrue("sticker[$idx] should animate (diff=$diffPixels): $summary", diffPixels > 100)
            if (transparentWebmBytes == null && transparentCount > 500 && opaqueCount > 500) {
                transparentWebmBytes = webmBytes
            }
            decodedFrames.forEach { it.bitmap.recycle() }
        }
        val webmBytes = requireNotNull(transparentWebmBytes) {
            "Expected at least one transparent video sticker:\n$summary"
        }

        // 2. Verify full conversion outputs WhatsApp-valid Animated WebP <= 500KB with ALPH chunks
        val converted = StickerConverter.convertWebmToAnimatedWebp(context, webmBytes)
        val out = converted.webpBytes
        converted.previewBitmap.recycle()

        assertTrue("Output exceeds WhatsApp 500 KB limit: ${out.size}", out.size <= 500 * 1024)
        assertEquals("RIFF", String(out, 0, 4, StandardCharsets.US_ASCII))
        assertEquals("WEBP", String(out, 8, 4, StandardCharsets.US_ASCII))
        assertEquals("VP8X", String(out, 12, 4, StandardCharsets.US_ASCII))
        assertEquals("VP8X must have Animation + Alpha flags (0x12)", 0x12, out[20].toInt() and 0xFF)

        // Count ANMF frames and verify ALPH chunks exist and frame sizes vary (not repeated static frame!)
        var offset = 12
        val anmfSizes = mutableListOf<Int>()
        var alphCount = 0
        while (offset + 8 <= out.size) {
            val fourCC = String(out, offset, 4, StandardCharsets.US_ASCII)
            val chunkSize = readUInt32LE(out, offset + 4)
            if (fourCC == "ANMF") {
                anmfSizes.add(chunkSize)
                val firstSubChunk = String(out, offset + 8 + 16, 4, StandardCharsets.US_ASCII)
                if (firstSubChunk == "ALPH" || firstSubChunk == "VP8L") {
                    alphCount++
                }
            }
            offset += 8 + chunkSize + (chunkSize % 2)
        }

        assertTrue("Expected multiple ANMF frames, got ${anmfSizes.size}", anmfSizes.size > 5)
        assertEquals("Every ANMF frame should include ALPH transparency", anmfSizes.size, alphCount)
        assertTrue(
            "Expected varying ANMF frame sizes (animated, not static copies): $anmfSizes",
            anmfSizes.toSet().size > 3
        )
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}
