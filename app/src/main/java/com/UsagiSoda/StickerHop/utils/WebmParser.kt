package com.UsagiSoda.StickerHop.utils

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

data class WebmFrame(
    val timestampUs: Long,
    val durationMs: Int,
    val colorData: ByteArray,
    val alphaData: ByteArray?,
    val isKeyframe: Boolean
)

data class Vp9ColorInfo(
    val isFullRange: Boolean,
    val isBt709: Boolean
)

data class ParsedWebm(
    val mimeType: String,
    val width: Int,
    val height: Int,
    val hasAlpha: Boolean,
    val totalDurationMs: Long,
    val frames: List<WebmFrame>
)

/**
 * Pure-Kotlin EBML / Matroska demuxer for WebM video stickers (VP9 & VP8),
 * preserving both primary video frames and BlockAdditions alpha frames (AlphaMode = 1).
 */
object WebmParser {

    private const val ID_SEGMENT = 0x18538067L
    private const val ID_INFO = 0x1549A966L
    private const val ID_TIMECODE_SCALE = 0x2AD7B1L
    private const val ID_DURATION = 0x4489L

    private const val ID_TRACKS = 0x1654AE6BL
    private const val ID_TRACK_ENTRY = 0xAEL
    private const val ID_TRACK_NUMBER = 0xD7L
    private const val ID_TRACK_TYPE = 0x83L
    private const val ID_CODEC_ID = 0x86L
    private const val ID_VIDEO = 0xE0L
    private const val ID_PIXEL_WIDTH = 0xB0L
    private const val ID_PIXEL_HEIGHT = 0xBAL
    private const val ID_ALPHA_MODE = 0x53C0L

    private const val ID_CLUSTER = 0x1F43B675L
    private const val ID_CLUSTER_TIMESTAMP = 0xE7L
    private const val ID_SIMPLE_BLOCK = 0xA3L
    private const val ID_BLOCK_GROUP = 0xA0L
    private const val ID_BLOCK = 0xA1L
    private const val ID_BLOCK_DURATION = 0x9BL
    private const val ID_BLOCK_ADDITIONS = 0x75A1L
    private const val ID_BLOCK_MORE = 0xA6L
    private const val ID_BLOCK_ADD_ID = 0xEEL
    private const val ID_BLOCK_ADDITIONAL = 0xA5L

    private const val TRACK_TYPE_VIDEO = 1L

    private class RawFrame(
        val timestampUs: Long,
        val explicitDurationTicks: Long?,
        val colorData: ByteArray,
        val alphaData: ByteArray?,
        val isKeyframe: Boolean
    )

    private class Cursor(val data: ByteArray, var pos: Int = 0)

    fun parse(bytes: ByteArray): ParsedWebm {
        if (bytes.size < 16) {
            throw IOException("Invalid WebM sticker data (too short).")
        }

        var timecodeScaleNs = 1_000_000L
        var durationTicks: Double? = null

        var videoTrackNumber = 1L
        var foundVideoTrack = false
        var codecId = "V_VP9"
        var pixelWidth = 512
        var pixelHeight = 512
        var alphaMode = 0L

        val rawFrames = mutableListOf<RawFrame>()

        fun parseBlockPayload(
            blockStart: Int,
            blockEnd: Int,
            clusterTimestamp: Long,
            isSimpleBlock: Boolean
        ): Triple<Long, ByteArray, Boolean>? {
            if (blockEnd - blockStart < 4) return null
            val c = Cursor(bytes, blockStart)
            val trackNum = readVintData(c) ?: return null
            if (foundVideoTrack && trackNum != videoTrackNumber) return null
            if (c.pos + 3 > blockEnd) return null

            val relTime = ((bytes[c.pos].toInt() shl 8) or (bytes[c.pos + 1].toInt() and 0xFF)).toShort().toLong()
            val flags = bytes[c.pos + 2].toInt() and 0xFF
            c.pos += 3

            val lacing = (flags ushr 1) and 0x03
            val isKeyframe = isSimpleBlock && ((flags and 0x80) != 0)
            if (lacing != 0) {
                // Laced video blocks are exceedingly rare; if present, skip frame count byte
                if (c.pos < blockEnd) c.pos += 1
            }

            if (c.pos >= blockEnd) return null
            val payload = bytes.copyOfRange(c.pos, blockEnd)
            val absTicks = (clusterTimestamp + relTime).coerceAtLeast(0L)
            val timestampUs = (absTicks * timecodeScaleNs) / 1_000L
            return Triple(timestampUs, payload, isKeyframe)
        }

        fun parseTrackEntry(start: Int, end: Int) {
            val c = Cursor(bytes, start)
            var tNum = 0L
            var tType = 0L
            var tCodec = ""
            var tWidth = 0
            var tHeight = 0
            var tAlpha = 0L

            while (c.pos < end) {
                val id = readElementId(c) ?: break
                val size = readElementSize(c) ?: break
                val elemStart = c.pos
                val elemEnd = computeElementEnd(elemStart, size, end)
                when (id) {
                    ID_TRACK_NUMBER -> tNum = readUInt(bytes, elemStart, elemEnd)
                    ID_TRACK_TYPE -> tType = readUInt(bytes, elemStart, elemEnd)
                    ID_CODEC_ID -> tCodec = String(bytes, elemStart, elemEnd - elemStart, StandardCharsets.US_ASCII)
                    ID_VIDEO -> {
                        val vc = Cursor(bytes, elemStart)
                        while (vc.pos < elemEnd) {
                            val vid = readElementId(vc) ?: break
                            val vsz = readElementSize(vc) ?: break
                            val vStart = vc.pos
                            val vEnd = computeElementEnd(vStart, vsz, elemEnd)
                            when (vid) {
                                ID_PIXEL_WIDTH -> tWidth = readUInt(bytes, vStart, vEnd).toInt()
                                ID_PIXEL_HEIGHT -> tHeight = readUInt(bytes, vStart, vEnd).toInt()
                                ID_ALPHA_MODE -> tAlpha = readUInt(bytes, vStart, vEnd)
                            }
                            vc.pos = vEnd
                        }
                    }
                }
                c.pos = elemEnd
            }

            if (tType == TRACK_TYPE_VIDEO && !foundVideoTrack) {
                foundVideoTrack = true
                if (tNum > 0L) videoTrackNumber = tNum
                if (tCodec.isNotBlank()) codecId = tCodec
                if (tWidth > 0) pixelWidth = tWidth
                if (tHeight > 0) pixelHeight = tHeight
                alphaMode = tAlpha
            }
        }

        fun parseBlockGroup(start: Int, end: Int, clusterTimestamp: Long) {
            val c = Cursor(bytes, start)
            var timestampUs: Long? = null
            var colorData: ByteArray? = null
            var alphaData: ByteArray? = null
            var explicitDuration: Long? = null

            while (c.pos < end) {
                val id = readElementId(c) ?: break
                val size = readElementSize(c) ?: break
                val elemStart = c.pos
                val elemEnd = computeElementEnd(elemStart, size, end)
                when (id) {
                    ID_BLOCK -> {
                        val parsed = parseBlockPayload(elemStart, elemEnd, clusterTimestamp, isSimpleBlock = false)
                        if (parsed != null) {
                            timestampUs = parsed.first
                            colorData = parsed.second
                        }
                    }
                    ID_BLOCK_DURATION -> {
                        explicitDuration = readUInt(bytes, elemStart, elemEnd)
                    }
                    ID_BLOCK_ADDITIONS -> {
                        val ac = Cursor(bytes, elemStart)
                        while (ac.pos < elemEnd) {
                            val aid = readElementId(ac) ?: break
                            val asz = readElementSize(ac) ?: break
                            val aStart = ac.pos
                            val aEnd = computeElementEnd(aStart, asz, elemEnd)
                            if (aid == ID_BLOCK_MORE) {
                                val mc = Cursor(bytes, aStart)
                                var addId = 1L // Per Matroska spec, BlockAddID defaults to 1
                                var addBytes: ByteArray? = null
                                while (mc.pos < aEnd) {
                                    val mid = readElementId(mc) ?: break
                                    val msz = readElementSize(mc) ?: break
                                    val mStart = mc.pos
                                    val mEnd = computeElementEnd(mStart, msz, aEnd)
                                    when (mid) {
                                        ID_BLOCK_ADD_ID -> addId = readUInt(bytes, mStart, mEnd)
                                        ID_BLOCK_ADDITIONAL -> addBytes = bytes.copyOfRange(mStart, mEnd)
                                    }
                                    mc.pos = mEnd
                                }
                                if (addId == 1L && addBytes != null && addBytes.isNotEmpty()) {
                                    alphaData = addBytes
                                }
                            }
                            ac.pos = aEnd
                        }
                    }
                }
                c.pos = elemEnd
            }

            val ts = timestampUs
            val color = colorData
            if (ts != null && color != null) {
                val isKey = isVp9OrVp8Keyframe(color, codecId)
                rawFrames.add(
                    RawFrame(
                        timestampUs = ts,
                        explicitDurationTicks = explicitDuration,
                        colorData = color,
                        alphaData = alphaData,
                        isKeyframe = isKey
                    )
                )
            }
        }

        fun parseCluster(start: Int, end: Int) {
            val c = Cursor(bytes, start)
            var clusterTimestamp = 0L

            while (c.pos < end) {
                val id = readElementId(c) ?: break
                // If an unknown-size Cluster hits another top-level Segment child, stop cluster parsing
                if (id == ID_CLUSTER || id == ID_TRACKS || id == ID_INFO) {
                    break
                }
                val size = readElementSize(c) ?: break
                val elemStart = c.pos
                val elemEnd = computeElementEnd(elemStart, size, end)
                when (id) {
                    ID_CLUSTER_TIMESTAMP -> clusterTimestamp = readUInt(bytes, elemStart, elemEnd)
                    ID_SIMPLE_BLOCK -> {
                        val parsed = parseBlockPayload(elemStart, elemEnd, clusterTimestamp, isSimpleBlock = true)
                        if (parsed != null) {
                            rawFrames.add(
                                RawFrame(
                                    timestampUs = parsed.first,
                                    explicitDurationTicks = null,
                                    colorData = parsed.second,
                                    alphaData = null,
                                    isKeyframe = parsed.third
                                )
                            )
                        }
                    }
                    ID_BLOCK_GROUP -> parseBlockGroup(elemStart, elemEnd, clusterTimestamp)
                }
                c.pos = elemEnd
            }
        }

        fun parseSegment(start: Int, end: Int) {
            val c = Cursor(bytes, start)
            while (c.pos < end) {
                val id = readElementId(c) ?: break
                val size = readElementSize(c) ?: break
                val elemStart = c.pos
                val elemEnd = if (id == ID_CLUSTER && size < 0L) {
                    findNextClusterOrEnd(bytes, elemStart, end)
                } else {
                    computeElementEnd(elemStart, size, end)
                }

                when (id) {
                    ID_INFO -> {
                        val ic = Cursor(bytes, elemStart)
                        while (ic.pos < elemEnd) {
                            val iid = readElementId(ic) ?: break
                            val isz = readElementSize(ic) ?: break
                            val iStart = ic.pos
                            val iEnd = computeElementEnd(iStart, isz, elemEnd)
                            when (iid) {
                                ID_TIMECODE_SCALE -> {
                                    val scale = readUInt(bytes, iStart, iEnd)
                                    if (scale > 0L) timecodeScaleNs = scale
                                }
                                ID_DURATION -> {
                                    durationTicks = readFloat(bytes, iStart, iEnd)
                                }
                            }
                            ic.pos = iEnd
                        }
                    }
                    ID_TRACKS -> {
                        val tc = Cursor(bytes, elemStart)
                        while (tc.pos < elemEnd) {
                            val tid = readElementId(tc) ?: break
                            val tsz = readElementSize(tc) ?: break
                            val tStart = tc.pos
                            val tEnd = computeElementEnd(tStart, tsz, elemEnd)
                            if (tid == ID_TRACK_ENTRY) {
                                parseTrackEntry(tStart, tEnd)
                            }
                            tc.pos = tEnd
                        }
                    }
                    ID_CLUSTER -> parseCluster(elemStart, elemEnd)
                }
                c.pos = elemEnd
            }
        }

        // Top-level walk
        val root = Cursor(bytes, 0)
        while (root.pos < bytes.size) {
            val id = readElementId(root) ?: break
            val size = readElementSize(root) ?: break
            val elemStart = root.pos
            val elemEnd = computeElementEnd(elemStart, size, bytes.size)
            if (id == ID_SEGMENT) {
                parseSegment(elemStart, elemEnd)
            }
            root.pos = elemEnd
        }

        if (rawFrames.isEmpty()) {
            throw IOException("No video frames found in WebM sticker.")
        }

        // Compute per-frame durations accurately from timestamps / BlockDuration / Segment Duration
        val deltasMs = mutableListOf<Int>()
        for (i in 0 until rawFrames.lastIndex) {
            val delta = ((rawFrames[i + 1].timestampUs - rawFrames[i].timestampUs) / 1000L).toInt()
            if (delta in 10..1000) deltasMs.add(delta)
        }
        val fallbackFrameMs = if (deltasMs.isNotEmpty()) {
            deltasMs.sorted()[deltasMs.size / 2]
        } else {
            40
        }
        val declaredTotalMs = durationTicks?.let { (it * timecodeScaleNs / 1_000_000.0).toLong() }

        val frames = rawFrames.mapIndexed { idx, rf ->
            val explicitMs = rf.explicitDurationTicks?.let { (it * timecodeScaleNs / 1_000_000L).toInt() }
            val durMs = when {
                idx < rawFrames.lastIndex -> {
                    val delta = ((rawFrames[idx + 1].timestampUs - rf.timestampUs) / 1000L).toInt()
                    if (delta > 0) delta else (explicitMs ?: fallbackFrameMs)
                }
                explicitMs != null && explicitMs > 0 -> explicitMs
                declaredTotalMs != null && declaredTotalMs > (rf.timestampUs / 1000L) -> {
                    (declaredTotalMs - (rf.timestampUs / 1000L)).toInt()
                }
                else -> fallbackFrameMs
            }.coerceIn(16, 1000)

            WebmFrame(
                timestampUs = rf.timestampUs,
                durationMs = durMs,
                colorData = rf.colorData,
                alphaData = rf.alphaData,
                isKeyframe = rf.isKeyframe || idx == 0
            )
        }

        val mimeType = when {
            codecId.contains("VP8", ignoreCase = true) -> "video/x-vnd.on2.vp8"
            else -> "video/x-vnd.on2.vp9"
        }
        val hasAlpha = alphaMode == 1L || frames.any { it.alphaData != null }
        val totalDurationMs = frames.sumOf { it.durationMs.toLong() }

        return ParsedWebm(
            mimeType = mimeType,
            width = pixelWidth,
            height = pixelHeight,
            hasAlpha = hasAlpha,
            totalDurationMs = totalDurationMs,
            frames = frames
        )
    }

    /**
     * Parses VP9 uncompressed keyframe header (RFC / VP9 Bitstream Spec section 6.2) to detect
     * color_range (0 = limited studio range 16..235, 1 = full range 0..255) and BT.709 vs BT.601.
     */
    fun detectVp9ColorInfo(frameBytes: ByteArray): Vp9ColorInfo {
        if (frameBytes.size < 6) return Vp9ColorInfo(isFullRange = false, isBt709 = false)
        // Look for the VP9 keyframe sync code 0x49 0x83 0x42 at offset 1 (profiles 0..2)
        if (frameBytes[1] == 0x49.toByte() &&
            frameBytes[2] == 0x83.toByte() &&
            frameBytes[3] == 0x42.toByte()
        ) {
            val b0 = frameBytes[0].toInt() and 0xFF
            val profileLow = (b0 ushr 5) and 0x01
            val profileHigh = (b0 ushr 4) and 0x01
            val profile = profileLow or (profileHigh shl 1)
            val colorByte = frameBytes[4].toInt() and 0xFF
            if (profile == 0 || profile == 1) {
                // 3 bits color_space (bits 7..5), 1 bit color_range (bit 4)
                val colorSpace = (colorByte ushr 5) and 0x07
                val colorRange = (colorByte ushr 4) and 0x01
                return Vp9ColorInfo(
                    isFullRange = colorRange == 1 || colorSpace == 7,
                    isBt709 = colorSpace == 2
                )
            }
        }
        return Vp9ColorInfo(isFullRange = false, isBt709 = false)
    }

    private fun isVp9OrVp8Keyframe(payload: ByteArray, codecId: String): Boolean {
        if (payload.size < 4) return false
        return if (codecId.contains("VP8", ignoreCase = true)) {
            (payload[0].toInt() and 0x01) == 0
        } else {
            payload[1] == 0x49.toByte() &&
                payload[2] == 0x83.toByte() &&
                payload[3] == 0x42.toByte()
        }
    }

    private fun computeElementEnd(elemStart: Int, size: Long, parentEnd: Int): Int {
        if (size < 0L) return parentEnd // Unknown EBML size extends to end of parent
        val endLong = elemStart.toLong() + size
        return if (endLong > parentEnd.toLong() || endLong < elemStart.toLong()) {
            parentEnd
        } else {
            endLong.toInt()
        }
    }

    private fun findNextClusterOrEnd(bytes: ByteArray, start: Int, limit: Int): Int {
        var i = start + 1
        while (i + 4 <= limit) {
            if (bytes[i] == 0x1F.toByte() &&
                bytes[i + 1] == 0x43.toByte() &&
                bytes[i + 2] == 0xB6.toByte() &&
                bytes[i + 3] == 0x75.toByte()
            ) {
                return i
            }
            i++
        }
        return limit
    }

    private fun readElementId(c: Cursor): Long? {
        if (c.pos >= c.data.size) return null
        val first = c.data[c.pos].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var length = 1
        while (length <= 4 && (first and mask) == 0) {
            mask = mask ushr 1
            length++
        }
        if (length > 4 || c.pos + length > c.data.size) return null
        var value = 0L
        for (i in 0 until length) {
            value = (value shl 8) or (c.data[c.pos + i].toInt() and 0xFF).toLong()
        }
        c.pos += length
        return value
    }

    /**
     * Reads an EBML VINT element size. Returns -1L for "unknown size" (all value bits = 1).
     */
    private fun readElementSize(c: Cursor): Long? {
        if (c.pos >= c.data.size) return null
        val first = c.data[c.pos].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var length = 1
        while (length <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            length++
        }
        if (length > 8 || c.pos + length > c.data.size) return null
        var value = (first and (mask - 1)).toLong()
        val allOnes = ((1L shl (7 * length)) - 1L)
        for (i in 1 until length) {
            value = (value shl 8) or (c.data[c.pos + i].toInt() and 0xFF).toLong()
        }
        c.pos += length
        return if (value == allOnes) -1L else value
    }

    private fun readVintData(c: Cursor): Long? {
        if (c.pos >= c.data.size) return null
        val first = c.data[c.pos].toInt() and 0xFF
        if (first == 0) return null
        var mask = 0x80
        var length = 1
        while (length <= 8 && (first and mask) == 0) {
            mask = mask ushr 1
            length++
        }
        if (length > 8 || c.pos + length > c.data.size) return null
        var value = (first and (mask - 1)).toLong()
        for (i in 1 until length) {
            value = (value shl 8) or (c.data[c.pos + i].toInt() and 0xFF).toLong()
        }
        c.pos += length
        return value
    }

    private fun readUInt(bytes: ByteArray, start: Int, end: Int): Long {
        var value = 0L
        for (i in start until end) {
            value = (value shl 8) or (bytes[i].toInt() and 0xFF).toLong()
        }
        return value
    }

    private fun readFloat(bytes: ByteArray, start: Int, end: Int): Double? {
        val len = end - start
        return when (len) {
            4 -> ByteBuffer.wrap(bytes, start, 4).float.toDouble()
            8 -> ByteBuffer.wrap(bytes, start, 8).double
            else -> null
        }
    }
}
