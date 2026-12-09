package com.UsagiSoda.StickerHop

import com.UsagiSoda.StickerHop.network.TelegramRepository
import com.UsagiSoda.StickerHop.network.TelegramStickerSet
import com.UsagiSoda.StickerHop.ui.model.groupStoredPacks
import com.google.gson.Gson
import com.UsagiSoda.StickerHop.ui.model.stripPartSuffix
import com.UsagiSoda.StickerHop.utils.AnimatedWebpMuxer
import com.UsagiSoda.StickerHop.utils.StickerConverter
import com.UsagiSoda.StickerHop.utils.WebmAlphaDecoder
import com.UsagiSoda.StickerHop.utils.WebmFrame
import com.UsagiSoda.StickerHop.utils.WebmParser
import com.UsagiSoda.StickerHop.whatsapp.StickerPackStorage
import com.UsagiSoda.StickerHop.whatsapp.StoredSticker
import com.UsagiSoda.StickerHop.whatsapp.StoredStickerPack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

class StickerPipelineTest {

    @Test
    fun parsePackShortName_handlesSupportedTelegramFormats() {
        assertEquals("LazyPugs", TelegramRepository.parsePackShortName("https://t.me/addstickers/LazyPugs"))
        assertEquals("Office_Frog", TelegramRepository.parsePackShortName("t.me/addstickers/Office_Frog?ref=1"))
        assertEquals("PixelArcade", TelegramRepository.parsePackShortName("https://telegram.me/addstickers/PixelArcade"))
        assertEquals("DramaLlamas", TelegramRepository.parsePackShortName("tg://addstickers?set=DramaLlamas"))
        assertNull(TelegramRepository.parsePackShortName("https://example.com/not-telegram"))
        assertNull(TelegramRepository.parsePackShortName(""))
    }

    @Test
    fun proxyFileUrlAndPackJson_matchCloudflareWorkersSpec() {
        val repo = TelegramRepository()
        assertEquals(
            "https://stickerhop-proxy.rafael-sebas-ald.workers.dev/file?file_id=CAACAgIAAxkBAAIB_123",
            repo.buildFileUrl("CAACAgIAAxkBAAIB_123")
        )

        val json = """
            {
              "ok": true,
              "name": "NombreDelPack",
              "title": "Título visible del pack",
              "is_animated": false,
              "is_video": false,
              "stickers": [
                {
                  "file_id": "CAACAgIAAxkBAAIB_123",
                  "emoji": "😀",
                  "is_animated": false,
                  "is_video": false
                }
              ]
            }
        """.trimIndent()
        val parsed = Gson().fromJson(json, TelegramStickerSet::class.java)
        assertTrue(parsed.ok)
        assertEquals("NombreDelPack", parsed.name)
        assertEquals("Título visible del pack", parsed.title)
        assertFalse(parsed.isAnimatedPack)
        assertEquals(1, parsed.stickers.size)
        assertEquals("CAACAgIAAxkBAAIB_123", parsed.stickers[0].fileId)
        assertEquals("😀", parsed.stickers[0].emoji)
        assertFalse(parsed.stickers[0].isAnimated)
        assertFalse(parsed.stickers[0].isVideo)
    }

    @Test
    fun splitIntoWhatsAppParts_enforcesMin3AndMax30PerPart() {
        assertEquals(listOf(0..23), StickerConverter.splitIntoWhatsAppParts(24))
        assertEquals(listOf(0..29), StickerConverter.splitIntoWhatsAppParts(30))

        // 31 stickers must rebalance to 28 + 3 (never a 1-sticker invalid pack)
        val split31 = StickerConverter.splitIntoWhatsAppParts(31)
        assertEquals(listOf(0..27, 28..30), split31)
        assertTrue(split31.all { it.count() in 3..30 })

        // 32 stickers must rebalance to 29 + 3 (never a 2-sticker invalid pack)
        val split32 = StickerConverter.splitIntoWhatsAppParts(32)
        assertEquals(listOf(0..28, 29..31), split32)
        assertTrue(split32.all { it.count() in 3..30 })

        // 50 stickers splits cleanly into 30 + 20
        val split50 = StickerConverter.splitIntoWhatsAppParts(50)
        assertEquals(listOf(0..29, 30..49), split50)

        // 61 stickers splits into 30 + 28 + 3
        val split61 = StickerConverter.splitIntoWhatsAppParts(61)
        assertEquals(listOf(0..29, 30..57, 58..60), split61)
        assertTrue(split61.all { it.count() in 3..30 })
    }

    @Test
    fun sanitizeIdentifier_producesWhatsAppSafeIdentifier() {
        assertEquals("lazy_pugs_1", StickerPackStorage.sanitizeIdentifier("Lazy Pugs / #1!").lowercase())
        assertEquals("pack", StickerPackStorage.sanitizeIdentifier("   ///   "))
    }

    @Test
    fun animatedWebpMuxer_buildsValidRiffVp8xAnimAnmfContainer() {
        val fakeFrame = buildMinimalSingleFrameWebp(byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05))
        val muxed = AnimatedWebpMuxer.mux(
            canvasWidth = 512,
            canvasHeight = 512,
            frames = listOf(
                AnimatedWebpMuxer.EncodedFrame(fakeFrame, 80),
                AnimatedWebpMuxer.EncodedFrame(fakeFrame, 80)
            )
        )

        assertEquals("RIFF", String(muxed, 0, 4, StandardCharsets.US_ASCII))
        assertEquals("WEBP", String(muxed, 8, 4, StandardCharsets.US_ASCII))
        assertEquals("VP8X", String(muxed, 12, 4, StandardCharsets.US_ASCII))
        assertEquals("ANIM", String(muxed, 30, 4, StandardCharsets.US_ASCII))
        assertEquals("ANMF", String(muxed, 44, 4, StandardCharsets.US_ASCII))

        // Verify RIFF payload size field matches total length - 8
        val riffSize = (muxed[4].toInt() and 0xFF) or
            ((muxed[5].toInt() and 0xFF) shl 8) or
            ((muxed[6].toInt() and 0xFF) shl 16) or
            ((muxed[7].toInt() and 0xFF) shl 24)
        assertEquals(muxed.size - 8, riffSize)

        // Verify 512x512 (stored as 511 = 0x0001FF LE) in VP8X
        val widthMinusOne = (muxed[24].toInt() and 0xFF) or
            ((muxed[25].toInt() and 0xFF) shl 8) or
            ((muxed[26].toInt() and 0xFF) shl 16)
        val heightMinusOne = (muxed[27].toInt() and 0xFF) or
            ((muxed[28].toInt() and 0xFF) shl 8) or
            ((muxed[29].toInt() and 0xFF) shl 16)
        assertEquals(511, widthMinusOne)
        assertEquals(511, heightMinusOne)
    }

    @Test
    fun groupStoredPacks_mergesMultiPartTelegramSetsIntoSingleUiPack() {
        assertEquals("Mega Pack", stripPartSuffix("Mega Pack (Part 1/3)"))
        assertEquals("Simple Pack", stripPartSuffix("Simple Pack"))

        val part2 = StoredStickerPack(
            identifier = "megapack_part_2",
            name = "Mega Pack (Part 2/2)",
            author = "@MegaPack",
            telegramShortName = "MegaPack",
            telegramUrl = "https://t.me/addstickers/MegaPack",
            animatedStickerPack = true,
            totalSizeBytes = 2_000_000L,
            partIndex = 2,
            totalParts = 2,
            stickers = List(15) { StoredSticker("sticker_$it.webp", listOf("🔥")) }
        )
        val part1 = StoredStickerPack(
            identifier = "megapack_part_1",
            name = "Mega Pack (Part 1/2)",
            author = "@MegaPack",
            telegramShortName = "MegaPack",
            telegramUrl = "https://t.me/addstickers/MegaPack",
            animatedStickerPack = true,
            totalSizeBytes = 3_000_000L,
            partIndex = 1,
            totalParts = 2,
            stickers = List(30) { StoredSticker("sticker_$it.webp", listOf("😀")) }
        )
        val single = StoredStickerPack(
            identifier = "singlepack",
            name = "Single Pack",
            author = "@SinglePack",
            telegramShortName = "SinglePack",
            telegramUrl = "https://t.me/addstickers/SinglePack",
            animatedStickerPack = false,
            totalSizeBytes = 500_000L,
            partIndex = 1,
            totalParts = 1,
            stickers = List(10) { StoredSticker("sticker_$it.webp", listOf("🙂")) }
        )

        val grouped = groupStoredPacks(
            storedPacks = listOf(part2, single, part1),
            fileResolver = { id, file -> "/tmp/$id/$file" },
            isWhitelisted = { it == "megapack_part_1" || it == "singlepack" }
        )

        assertEquals(2, grouped.size)

        val mega = grouped[0]
        assertEquals("megapack", mega.id)
        assertEquals("Mega Pack", mega.title)
        assertEquals(45, mega.stickerCount)
        assertEquals(2, mega.totalParts)
        assertEquals(2, mega.parts.size)
        assertEquals("megapack_part_1", mega.parts[0].id)
        assertEquals("megapack_part_2", mega.parts[1].id)
        assertTrue(mega.parts[0].isAddedToWhatsApp)
        assertFalse(mega.parts[1].isAddedToWhatsApp)
        assertEquals(1, mega.addedPartsCount)
        assertTrue(mega.isPartiallyAddedToWhatsApp)
        assertFalse(mega.isAddedToWhatsApp)
        assertEquals(listOf("megapack_part_2"), mega.remainingPartsToAdd.map { it.id })

        val small = grouped[1]
        assertEquals("singlepack", small.id)
        assertEquals("Single Pack", small.title)
        assertEquals(10, small.stickerCount)
        assertEquals(1, small.totalParts)
        assertFalse(small.isMultiPart)
        assertTrue(small.isAddedToWhatsApp)
    }

    @Test
    fun webmParser_extractsVp9ColorAndAlphaBlocksAndColorRange() {
        val limitedHeader = byteArrayOf(0x82.toByte(), 0x49, 0x83.toByte(), 0x42, 0x00, 0x1F)
        val limitedInfo = WebmParser.detectVp9ColorInfo(limitedHeader)
        assertFalse(limitedInfo.isFullRange)
        assertFalse(limitedInfo.isBt709)

        val fullBt709Header = byteArrayOf(0x82.toByte(), 0x49, 0x83.toByte(), 0x42, 0x50, 0x1F)
        val fullInfo = WebmParser.detectVp9ColorInfo(fullBt709Header)
        assertTrue(fullInfo.isFullRange)
        assertTrue(fullInfo.isBt709)

        // Build a minimal valid WebM containing 2 BlockGroups with AlphaMode=1 & BlockAdditional alpha
        val webm = buildMinimalAlphaWebm(
            width = 512,
            height = 512,
            frame0Color = limitedHeader,
            frame0Alpha = limitedHeader,
            frame1Color = byteArrayOf(0x86.toByte(), 0x11, 0x22, 0x33),
            frame1Alpha = byteArrayOf(0x86.toByte(), 0x44, 0x55, 0x66)
        )
        val parsed = WebmParser.parse(webm)
        assertEquals("video/x-vnd.on2.vp9", parsed.mimeType)
        assertEquals(512, parsed.width)
        assertEquals(512, parsed.height)
        assertTrue(parsed.hasAlpha)
        assertEquals(2, parsed.frames.size)
        assertEquals(80, parsed.frames[0].durationMs)
        assertEquals(6, parsed.frames[0].alphaData?.size)
        assertEquals(4, parsed.frames[1].colorData.size)
        assertEquals(4, parsed.frames[1].alphaData?.size)

        // Verify frame sampling preserves total animation duration when downsampling > 36 frames
        val longFrames = List(72) { idx ->
            WebmFrame(
                timestampUs = idx * 33_000L,
                durationMs = 33,
                colorData = byteArrayOf(1),
                alphaData = byteArrayOf(2),
                isKeyframe = idx == 0
            )
        }
        val plan = WebmAlphaDecoder.buildKeptFramePlan(longFrames, maxFrames = 36)
        assertEquals(36, plan.size)
        assertEquals(72 * 33, plan.values.sum())
    }

    private fun buildMinimalAlphaWebm(
        width: Int,
        height: Int,
        frame0Color: ByteArray,
        frame0Alpha: ByteArray,
        frame1Color: ByteArray,
        frame1Alpha: ByteArray
    ): ByteArray {
        fun elem(id: ByteArray, body: ByteArray): ByteArray = ByteArrayOutputStream().apply {
            write(id)
            // 2-byte EBML VINT size (0x4000 | size) supports up to 16382 bytes
            write(0x40 or ((body.size ushr 8) and 0x3F))
            write(body.size and 0xFF)
            write(body)
        }.toByteArray()

        fun blockGroup(relMs: Int, color: ByteArray, alpha: ByteArray): ByteArray {
            val blockPayload = ByteArrayOutputStream().apply {
                write(0x81) // track 1 VINT
                write((relMs ushr 8) and 0xFF)
                write(relMs and 0xFF)
                write(0x00) // flags
                write(color)
            }.toByteArray()
            val blockMore = elem(byteArrayOf(0xA6.toByte()),
                elem(byteArrayOf(0xEE.toByte()), byteArrayOf(0x01)) +
                    elem(byteArrayOf(0xA5.toByte()), alpha)
            )
            val blockAdditions = elem(byteArrayOf(0x75, 0xA1.toByte()), blockMore)
            return elem(byteArrayOf(0xA0.toByte()), elem(byteArrayOf(0xA1.toByte()), blockPayload) + blockAdditions)
        }

        val info = elem(
            byteArrayOf(0x15, 0x49, 0xA9.toByte(), 0x66),
            elem(byteArrayOf(0x2A, 0xD7.toByte(), 0xB1.toByte()), byteArrayOf(0x0F, 0x42, 0x40)) // 1,000,000 ns
        )
        val video = elem(
            byteArrayOf(0xE0.toByte()),
            elem(byteArrayOf(0xB0.toByte()), byteArrayOf((width ushr 8).toByte(), (width and 0xFF).toByte())) +
                elem(byteArrayOf(0xBA.toByte()), byteArrayOf((height ushr 8).toByte(), (height and 0xFF).toByte())) +
                elem(byteArrayOf(0x53, 0xC0.toByte()), byteArrayOf(0x01))
        )
        val trackEntry = elem(
            byteArrayOf(0xAE.toByte()),
            elem(byteArrayOf(0xD7.toByte()), byteArrayOf(0x01)) +
                elem(byteArrayOf(0x83.toByte()), byteArrayOf(0x01)) +
                elem(byteArrayOf(0x86.toByte()), "V_VP9".toByteArray(StandardCharsets.US_ASCII)) +
                video
        )
        val tracks = elem(byteArrayOf(0x16, 0x54, 0xAE.toByte(), 0x6B), trackEntry)
        val cluster = elem(
            byteArrayOf(0x1F, 0x43, 0xB6.toByte(), 0x75),
            elem(byteArrayOf(0xE7.toByte()), byteArrayOf(0x00)) +
                blockGroup(0, frame0Color, frame0Alpha) +
                blockGroup(80, frame1Color, frame1Alpha)
        )
        val segment = elem(byteArrayOf(0x18, 0x53, 0x80.toByte(), 0x67), info + tracks + cluster)
        val ebmlHeader = elem(byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()), byteArrayOf())
        return ebmlHeader + segment
    }

    private fun buildMinimalSingleFrameWebp(vp8Payload: ByteArray): ByteArray {
        val paddedLen = vp8Payload.size + (vp8Payload.size % 2)
        val riffSize = 4 + 8 + paddedLen
        return ByteArrayOutputStream().apply {
            write("RIFF".toByteArray(StandardCharsets.US_ASCII))
            write(riffSize and 0xFF)
            write((riffSize ushr 8) and 0xFF)
            write((riffSize ushr 16) and 0xFF)
            write((riffSize ushr 24) and 0xFF)
            write("WEBP".toByteArray(StandardCharsets.US_ASCII))
            write("VP8L".toByteArray(StandardCharsets.US_ASCII))
            write(vp8Payload.size and 0xFF)
            write((vp8Payload.size ushr 8) and 0xFF)
            write((vp8Payload.size ushr 16) and 0xFF)
            write((vp8Payload.size ushr 24) and 0xFF)
            write(vp8Payload)
            if (vp8Payload.size % 2 == 1) write(0)
        }.toByteArray()
    }
}
