package com.UsagiSoda.StickerHop.whatsapp

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.UsagiSoda.StickerHop.network.TelegramRepository
import com.UsagiSoda.StickerHop.network.TelegramSticker
import com.UsagiSoda.StickerHop.network.TelegramStickerSet
import com.UsagiSoda.StickerHop.utils.ConvertedStickerResult
import com.UsagiSoda.StickerHop.utils.StickerConverter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

data class ImportProgress(
    val completed: Int,
    val total: Int,
    val message: String
) {
    val fraction: Float
        get() = if (total <= 0) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

class StickerImportManager(
    context: Context,
    private val telegramRepository: TelegramRepository,
    private val storage: StickerPackStorage
) {
    private val appContext = context.applicationContext

    /**
     * Downloads and converts a Telegram sticker set into one or more WhatsApp-ready packs
     * (auto-splitting into parts of 3..30 stickers whenever the Telegram set exceeds 30 stickers).
     *
     * Downloads and CPU conversions run concurrently with bounded semaphores so network latency
     * overlaps with multi-core decoding/WebP encoding while keeping memory usage predictable.
     */
    suspend fun importTelegramSet(
        stickerSet: TelegramStickerSet,
        onProgress: (ImportProgress) -> Unit = {}
    ): List<StoredStickerPack> = withContext(Dispatchers.IO) {
        val rawStickers = stickerSet.stickers
        if (rawStickers.isEmpty()) {
            throw IOException("This Telegram sticker pack has no stickers.")
        }

        // WhatsApp requires at least 3 stickers per pack
        val paddedStickers = if (rawStickers.size < StickerConverter.MIN_STICKERS_PER_PACK) {
            List(StickerConverter.MIN_STICKERS_PER_PACK) { idx -> rawStickers[idx % rawStickers.size] }
        } else {
            rawStickers
        }

        val isAnimatedPack = stickerSet.isAnimatedPack
        val partRanges = StickerConverter.splitIntoWhatsAppParts(paddedStickers.size)
        val totalParts = partRanges.size
        val totalToConvert = paddedStickers.size
        val shortName = stickerSet.name.ifBlank { "pack" }
        val baseId = StickerPackStorage.sanitizeIdentifier(shortName.lowercase())

        val cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val downloadSemaphore = Semaphore(permits = MAX_CONCURRENT_DOWNLOADS)
        val convertSemaphore = Semaphore(
            permits = if (isAnimatedPack) cpuCores.coerceIn(2, 3) else cpuCores.coerceIn(2, 4)
        )
        val globalCompleted = AtomicInteger(0)
        val createdParts = mutableListOf<StoredStickerPack>()

        onProgress(
            ImportProgress(
                completed = 0,
                total = totalToConvert,
                message = if (totalParts > 1) {
                    "Converting Part 1/$totalParts · 0 of $totalToConvert"
                } else {
                    "Converting 0 of $totalToConvert stickers"
                }
            )
        )

        for ((partIdx, range) in partRanges.withIndex()) {
            val partNumber = partIdx + 1
            val identifier = if (totalParts == 1) {
                baseId
            } else {
                StickerPackStorage.sanitizeIdentifier("${baseId}_part_$partNumber")
            }
            val displayName = if (totalParts == 1) {
                stickerSet.title.ifBlank { shortName }
            } else {
                "${stickerSet.title.ifBlank { shortName }} (Part $partNumber/$totalParts)"
            }

            val packDir = storage.getPackDir(identifier)
            // Clear any old files in this part directory before writing fresh assets
            packDir.listFiles()?.forEach { it.delete() }

            val trayBitmapRef = AtomicReference<Bitmap?>(null)
            val totalBytes = AtomicLong(0L)
            val slice = range.map { paddedStickers[it] }

            val storedStickers = try {
                coroutineScope {
                    slice.mapIndexed { localIdx, tgSticker ->
                        async(Dispatchers.IO) {
                            val converted = downloadAndConvertSticker(
                                sticker = tgSticker,
                                packIsAnimated = isAnimatedPack,
                                downloadSemaphore = downloadSemaphore,
                                convertSemaphore = convertSemaphore
                            )

                            val fileName = String.format(java.util.Locale.US, "sticker_%02d.webp", localIdx)
                            val outFile = File(packDir, fileName)
                            outFile.writeBytes(converted.webpBytes)
                            totalBytes.addAndGet(converted.webpBytes.size.toLong())

                            if (localIdx == 0) {
                                trayBitmapRef.set(converted.previewBitmap)
                            } else if (!converted.previewBitmap.isRecycled) {
                                converted.previewBitmap.recycle()
                            }

                            val done = globalCompleted.incrementAndGet()
                            val stepLabel = if (totalParts > 1) {
                                "Converting Part $partNumber/$totalParts · $done of $totalToConvert"
                            } else {
                                "Converting sticker $done of $totalToConvert"
                            }
                            onProgress(ImportProgress(done, totalToConvert, stepLabel))

                            val emoji = tgSticker.emoji?.takeIf { it.isNotBlank() } ?: "🙂"
                            StoredSticker(
                                fileName = fileName,
                                emojis = listOf(emoji),
                                accessibilityText = "${stickerSet.title} sticker ${localIdx + 1}"
                            )
                        }
                    }.awaitAll()
                }
            } catch (e: Exception) {
                trayBitmapRef.getAndSet(null)?.let { if (!it.isRecycled) it.recycle() }
                throw e
            }

            // Write 96x96 tray icon
            val trayFile = File(packDir, StoredStickerPack.TRAY_ICON_FILE_NAME)
            val iconBmp = trayBitmapRef.getAndSet(null)
            if (iconBmp != null) {
                try {
                    val trayBytes = StickerConverter.createTrayIconPng(iconBmp)
                    trayFile.writeBytes(trayBytes)
                    totalBytes.addAndGet(trayBytes.size.toLong())
                } finally {
                    if (!iconBmp.isRecycled) iconBmp.recycle()
                }
            }

            val nextVersion = storage.nextVersionFor(identifier)
            createdParts.add(
                StoredStickerPack(
                    identifier = identifier,
                    name = displayName,
                    publisher = StoredStickerPack.DEFAULT_PUBLISHER,
                    author = "@$shortName",
                    telegramShortName = shortName,
                    telegramUrl = "https://t.me/addstickers/$shortName",
                    trayImageFile = StoredStickerPack.TRAY_ICON_FILE_NAME,
                    imageDataVersion = nextVersion,
                    animatedStickerPack = isAnimatedPack,
                    totalSizeBytes = totalBytes.get(),
                    partIndex = partNumber,
                    totalParts = totalParts,
                    stickers = storedStickers
                )
            )
        }

        storage.saveOrReplacePacksForTelegramSet(shortName, createdParts)
        createdParts
    }

    private suspend fun downloadAndConvertSticker(
        sticker: TelegramSticker,
        packIsAnimated: Boolean,
        downloadSemaphore: Semaphore,
        convertSemaphore: Semaphore
    ): ConvertedStickerResult = try {
        val fileId = sticker.fileId
        val bytes = downloadSemaphore.withPermit {
            telegramRepository.downloadFile(fileId)
        }
        convertSemaphore.withPermit {
            withContext(Dispatchers.Default) {
                when {
                    sticker.isAnimated || isTgsPayload(bytes) -> {
                        StickerConverter.convertTgsToAnimatedWebp(bytes)
                    }
                    sticker.isVideo || isWebmPayload(bytes) -> {
                        StickerConverter.convertWebmToAnimatedWebp(appContext, bytes)
                    }
                    packIsAnimated -> {
                        // Static sticker inside an animated Telegram pack -> encode as valid 2-frame animated WebP
                        StickerConverter.convertStaticToAnimatedWebp(bytes)
                    }
                    else -> {
                        StickerConverter.convertStaticSticker(bytes)
                    }
                }
            }
        }
    } catch (e: Exception) {
        Log.w(
            "StickerImportManager",
            "Sticker conversion failed for fileId=${sticker.fileId} (animated=${sticker.isAnimated}, video=${sticker.isVideo})",
            e
        )
        // Fallback: if a video/TGS decoder hits an unusual codec and a thumbnail_id is available,
        // try converting the thumbnail so one unusual sticker doesn't abort the whole pack.
        val thumbId = sticker.thumbnailId?.takeIf { it.isNotBlank() }
        if (thumbId != null) {
            val thumbBytes = downloadSemaphore.withPermit {
                telegramRepository.downloadFile(thumbId)
            }
            convertSemaphore.withPermit {
                withContext(Dispatchers.Default) {
                    if (packIsAnimated) {
                        StickerConverter.convertStaticToAnimatedWebp(thumbBytes)
                    } else {
                        StickerConverter.convertStaticSticker(thumbBytes)
                    }
                }
            }
        } else {
            throw e
        }
    }

    private fun isTgsPayload(bytes: ByteArray): Boolean {
        if (bytes.size < 2) return false
        val isGzip = bytes[0] == 0x1F.toByte() && bytes[1] == 0x8B.toByte()
        val isJson = bytes[0] == '{'.code.toByte()
        return isGzip || isJson
    }

    private fun isWebmPayload(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x1A.toByte() &&
            bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() &&
            bytes[3] == 0xA3.toByte()
    }

    companion object {
        private const val MAX_CONCURRENT_DOWNLOADS = 10
    }
}
