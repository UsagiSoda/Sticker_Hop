package com.UsagiSoda.StickerHop.utils

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin RIFF/WebP container muxer that combines single-frame WebP images
 * (encoded by Android's Bitmap.compress) into a standards-compliant Animated WebP
 * compatible with WhatsApp's animated sticker validator.
 */
object AnimatedWebpMuxer {

    data class EncodedFrame(
        val webpBytes: ByteArray,
        val durationMs: Int
    )

    internal data class ExtractedFrame(
        val bitstream: ByteArray,
        val hasAlpha: Boolean
    )

    fun mux(
        canvasWidth: Int,
        canvasHeight: Int,
        frames: List<EncodedFrame>,
        loopCount: Int = 0
    ): ByteArray {
        require(frames.isNotEmpty()) { "At least one frame is required to mux animated WebP." }
        require(canvasWidth in 1..16_777_215 && canvasHeight in 1..16_777_215) {
            "Invalid canvas dimensions: ${canvasWidth}x${canvasHeight}"
        }

        val extractedFrames = frames.mapNotNull { frame ->
            val extracted = extractFrameChunksWithInfo(frame.webpBytes)
            if (extracted.bitstream.isEmpty()) null else extracted to frame.durationMs
        }
        require(extractedFrames.isNotEmpty()) { "No valid WebP frame chunks could be extracted." }

        val anyAlpha = extractedFrames.any { it.first.hasAlpha }
        val body = ByteArrayOutputStream()

        // 1. VP8X extended file header chunk (10 bytes payload)
        // Flags: bit 1 (0x02) = Animation, bit 4 (0x10) = Alpha
        val vp8xFlags = if (anyAlpha) 0x12 else 0x02
        val vp8xPayload = ByteArrayOutputStream(10).apply {
            write(vp8xFlags)
            write(0x00)
            write(0x00)
            write(0x00)
            writeUInt24LE(canvasWidth - 1)
            writeUInt24LE(canvasHeight - 1)
        }.toByteArray()
        body.writeChunk("VP8X", vp8xPayload)

        // 2. ANIM global animation parameters chunk (6 bytes payload)
        // Background color (BGRA = transparent 0x00000000) + loop count (0 = infinite)
        val animPayload = ByteArrayOutputStream(6).apply {
            write(0x00)
            write(0x00)
            write(0x00)
            write(0x00)
            writeUInt16LE(loopCount)
        }.toByteArray()
        body.writeChunk("ANIM", animPayload)

        // 3. ANMF frame chunks
        for ((extracted, rawDuration) in extractedFrames) {
            val duration = rawDuration.coerceIn(10, 16_777_215)
            val anmfPayload = ByteArrayOutputStream(16 + extracted.bitstream.size).apply {
                writeUInt24LE(0) // Frame X / 2
                writeUInt24LE(0) // Frame Y / 2
                writeUInt24LE(canvasWidth - 1)
                writeUInt24LE(canvasHeight - 1)
                writeUInt24LE(duration)
                // Flags: bit 0 (dispose to background = 1), bit 1 (do not blend = 1) => 0x03
                write(0x03)
                write(extracted.bitstream)
            }.toByteArray()
            body.writeChunk("ANMF", anmfPayload)
        }

        val bodyBytes = body.toByteArray()
        val riffSize = 4 + bodyBytes.size // "WEBP" + chunks

        return ByteArrayOutputStream(12 + bodyBytes.size).apply {
            write("RIFF".toByteArray(StandardCharsets.US_ASCII))
            writeUInt32LE(riffSize)
            write("WEBP".toByteArray(StandardCharsets.US_ASCII))
            write(bodyBytes)
        }.toByteArray()
    }

    /**
     * Extracts ALPH + VP8 / VP8L subchunks from a standard single-frame RIFF WEBP file.
     */
    internal fun extractFrameChunksWithInfo(singleWebp: ByteArray): ExtractedFrame {
        if (singleWebp.size < 12) return ExtractedFrame(ByteArray(0), hasAlpha = false)
        val riff = String(singleWebp, 0, 4, StandardCharsets.US_ASCII)
        val webp = String(singleWebp, 8, 4, StandardCharsets.US_ASCII)
        if (riff != "RIFF" || webp != "WEBP") return ExtractedFrame(ByteArray(0), hasAlpha = false)

        val out = ByteArrayOutputStream()
        var hasAlpha = false
        var offset = 12
        while (offset + 8 <= singleWebp.size) {
            val fourCC = String(singleWebp, offset, 4, StandardCharsets.US_ASCII)
            val chunkSize = readUInt32LE(singleWebp, offset + 4)
            val dataStart = offset + 8
            val dataEnd = dataStart + chunkSize
            if (chunkSize < 0 || dataEnd > singleWebp.size) break

            if (fourCC == "ALPH" || fourCC == "VP8 " || fourCC == "VP8L") {
                if (fourCC == "ALPH" || fourCC == "VP8L") {
                    hasAlpha = true
                }
                out.write(singleWebp, offset, 8 + chunkSize)
                if (chunkSize % 2 == 1) {
                    out.write(0)
                }
            }

            offset = dataEnd + (chunkSize % 2)
        }
        return ExtractedFrame(out.toByteArray(), hasAlpha = hasAlpha)
    }

    private fun ByteArrayOutputStream.writeChunk(fourCC: String, payload: ByteArray) {
        write(fourCC.toByteArray(StandardCharsets.US_ASCII))
        writeUInt32LE(payload.size)
        write(payload)
        if (payload.size % 2 == 1) {
            write(0)
        }
    }

    private fun ByteArrayOutputStream.writeUInt16LE(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeUInt24LE(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
        write((value ushr 16) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeUInt32LE(value: Int) {
        write(value and 0xFF)
        write((value ushr 8) and 0xFF)
        write((value ushr 16) and 0xFF)
        write((value ushr 24) and 0xFF)
    }

    private fun readUInt32LE(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}
