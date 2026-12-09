package com.UsagiSoda.StickerHop.ui.model

import androidx.annotation.DrawableRes
import com.UsagiSoda.StickerHop.R
import com.UsagiSoda.StickerHop.network.TelegramRepository
import com.UsagiSoda.StickerHop.whatsapp.StickerPackStorage
import com.UsagiSoda.StickerHop.whatsapp.StoredStickerPack

enum class StickerFormat(val label: String, val specLabel: String) {
    STATIC(label = "Static", specLabel = "WebP 512px"),
    ANIMATED(label = "Animated", specLabel = "WebP 512px")
}

enum class PackFilter {
    ALL,
    IN_WHATSAPP,
    ANIMATED
}

data class StickerItem(
    val id: String,
    val label: String,
    @param:DrawableRes val drawableRes: Int? = null,
    val imageUrl: String? = null,
    val filePath: String? = null,
    val isAnimated: Boolean = false,
    val isVideo: Boolean = false
)

data class StickerPackPart(
    val id: String,
    val title: String,
    val partIndex: Int,
    val totalParts: Int,
    val stickerCount: Int,
    val sizeMb: String,
    val isAddedToWhatsApp: Boolean,
    @param:DrawableRes val coverDrawableRes: Int? = null,
    val coverImageUrl: String? = null,
    val coverFilePath: String? = null,
    val stickers: List<StickerItem> = emptyList()
)

data class StickerPack(
    val id: String,
    val title: String,
    val author: String,
    val telegramShortName: String = "",
    val telegramUrl: String,
    val shortLink: String,
    val stickerCount: Int,
    val sizeMb: String,
    val format: StickerFormat,
    val isAddedToWhatsApp: Boolean,
    val isSavedInLibrary: Boolean = true,
    val partIndex: Int = 1,
    val totalParts: Int = 1,
    val parts: List<StickerPackPart> = emptyList(),
    @param:DrawableRes val coverDrawableRes: Int? = null,
    val coverImageUrl: String? = null,
    val coverFilePath: String? = null,
    val previewStickers: List<StickerItem> = emptyList()
) {
    val isMultiPart: Boolean
        get() = parts.size > 1 || totalParts > 1

    val addedPartsCount: Int
        get() = if (parts.isNotEmpty()) {
            parts.count { it.isAddedToWhatsApp }
        } else if (isAddedToWhatsApp) {
            1
        } else {
            0
        }

    val hasAnyPartInWhatsApp: Boolean
        get() = addedPartsCount > 0

    val isPartiallyAddedToWhatsApp: Boolean
        get() = parts.size > 1 && addedPartsCount in 1 until parts.size

    val remainingPartsToAdd: List<StickerPackPart>
        get() = parts.filterNot { it.isAddedToWhatsApp }

    val metaSummary: String
        get() = if (totalParts > 1) {
            "$stickerCount stickers · $totalParts parts · $sizeMb · ${format.label}"
        } else {
            "$stickerCount stickers · $sizeMb · ${format.label}"
        }
}

private val PART_SUFFIX_REGEX = Regex("\\s*\\(Part\\s+\\d+/\\d+\\)$", RegexOption.IGNORE_CASE)

fun stripPartSuffix(name: String): String {
    return PART_SUFFIX_REGEX.replace(name.trim(), "").trim().ifBlank { name.trim() }
}

fun groupStoredPacksToUiModels(
    storedPacks: List<StoredStickerPack>,
    storage: StickerPackStorage,
    isWhitelisted: (identifier: String) -> Boolean
): List<StickerPack> {
    return groupStoredPacks(
        storedPacks = storedPacks,
        fileResolver = { identifier, fileName ->
            storage.getAssetFile(identifier, fileName)?.absolutePath
        },
        isWhitelisted = isWhitelisted
    )
}

fun groupStoredPacks(
    storedPacks: List<StoredStickerPack>,
    fileResolver: (identifier: String, fileName: String) -> String?,
    isWhitelisted: (identifier: String) -> Boolean
): List<StickerPack> {
    if (storedPacks.isEmpty()) return emptyList()

    // LinkedHashMap preserves order of first appearance (most recently imported first)
    val grouped = LinkedHashMap<String, MutableList<StoredStickerPack>>()
    for (pack in storedPacks) {
        val key = if (pack.telegramShortName.isNotBlank()) {
            "tg:${pack.telegramShortName.lowercase()}"
        } else {
            "id:${pack.identifier}"
        }
        grouped.getOrPut(key) { mutableListOf() }.add(pack)
    }

    return grouped.values.map { rawGroup ->
        val ordered = rawGroup.sortedWith(compareBy<StoredStickerPack> { it.partIndex }.thenBy { it.identifier })
        val first = ordered.first()
        val totalParts = ordered.size
        val canonicalId = if (first.telegramShortName.isNotBlank()) {
            StickerPackStorage.sanitizeIdentifier(first.telegramShortName.lowercase())
        } else {
            first.identifier
        }
        val baseTitle = stripPartSuffix(first.name)

        val uiParts = ordered.mapIndexed { idx, stored ->
            val trayPath = fileResolver(stored.identifier, stored.trayImageFile)
            val items = stored.stickers.mapIndexed { stickerIdx, sticker ->
                val stickerPath = fileResolver(stored.identifier, sticker.fileName)
                StickerItem(
                    id = "${stored.identifier}_$stickerIdx",
                    label = sticker.emojis.firstOrNull()?.let { "$it Sticker ${stickerIdx + 1}" }
                        ?: "Sticker ${stickerIdx + 1}",
                    filePath = stickerPath
                )
            }
            StickerPackPart(
                id = stored.identifier,
                title = stored.name,
                partIndex = idx + 1,
                totalParts = totalParts,
                stickerCount = stored.stickers.size,
                sizeMb = TelegramRepository.formatSizeMb(stored.totalSizeBytes),
                isAddedToWhatsApp = isWhitelisted(stored.identifier),
                coverFilePath = trayPath ?: items.firstOrNull()?.filePath,
                stickers = items
            )
        }

        val allStickers = uiParts.flatMap { it.stickers }
        val totalBytes = ordered.sumOf { it.totalSizeBytes }
        val isAnimated = ordered.any { it.animatedStickerPack }
        val shortLink = if (first.telegramShortName.isNotBlank()) {
            "t.me/addstickers/${first.telegramShortName}"
        } else {
            first.telegramUrl.removePrefix("https://").removePrefix("http://")
        }

        StickerPack(
            id = canonicalId,
            title = baseTitle,
            author = first.author.ifBlank { "@${first.telegramShortName}" },
            telegramShortName = first.telegramShortName,
            telegramUrl = first.telegramUrl,
            shortLink = shortLink,
            stickerCount = uiParts.sumOf { it.stickerCount },
            sizeMb = TelegramRepository.formatSizeMb(totalBytes),
            format = if (isAnimated) StickerFormat.ANIMATED else StickerFormat.STATIC,
            isAddedToWhatsApp = uiParts.isNotEmpty() && uiParts.all { it.isAddedToWhatsApp },
            isSavedInLibrary = true,
            partIndex = 1,
            totalParts = totalParts,
            parts = uiParts,
            coverFilePath = uiParts.firstOrNull()?.coverFilePath,
            previewStickers = allStickers
        )
    }
}

object SampleStickerData {
    val lazyPugsStickers = listOf(
        StickerItem("pug_1", "Morning Coffee", R.drawable.sticker_pug_coffee),
        StickerItem("pug_2", "Afternoon Nap", R.drawable.sticker_pug_nap),
        StickerItem("pug_3", "Two Paws Up", R.drawable.sticker_pug_paws),
        StickerItem("pug_4", "Party Pug", R.drawable.sticker_pug_party),
        StickerItem("pug_5", "Big Hug", R.drawable.sticker_pug_hug),
        StickerItem("pug_6", "Surprised", R.drawable.sticker_pug_surprised)
    )

    val multiPartPixelArcade = StickerPack(
        id = "pixel_arcade",
        title = "Pixel Arcade",
        author = "@retro_pixels",
        telegramShortName = "PixelArcade",
        telegramUrl = "https://t.me/addstickers/PixelArcade",
        shortLink = "t.me/addstickers/PixelArcade",
        stickerCount = 54,
        sizeMb = "5.8 MB",
        format = StickerFormat.ANIMATED,
        isAddedToWhatsApp = false,
        isSavedInLibrary = true,
        totalParts = 2,
        parts = listOf(
            StickerPackPart(
                id = "pixel_arcade_part_1",
                title = "Pixel Arcade (Part 1/2)",
                partIndex = 1,
                totalParts = 2,
                stickerCount = 30,
                sizeMb = "3.2 MB",
                isAddedToWhatsApp = true,
                coverDrawableRes = R.drawable.sticker_pixel_arcade,
                stickers = listOf(
                    StickerItem("arcade_1", "Player One", R.drawable.sticker_pixel_arcade),
                    StickerItem("arcade_2", "Level Up", R.drawable.sticker_pug_party),
                    StickerItem("arcade_3", "GG", R.drawable.sticker_pug_paws)
                )
            ),
            StickerPackPart(
                id = "pixel_arcade_part_2",
                title = "Pixel Arcade (Part 2/2)",
                partIndex = 2,
                totalParts = 2,
                stickerCount = 24,
                sizeMb = "2.6 MB",
                isAddedToWhatsApp = false,
                coverDrawableRes = R.drawable.sticker_pug_party,
                stickers = listOf(
                    StickerItem("arcade_4", "Boss Fight", R.drawable.sticker_pug_surprised),
                    StickerItem("arcade_5", "Coffee Buff", R.drawable.sticker_pug_coffee),
                    StickerItem("arcade_6", "Victory Hug", R.drawable.sticker_pug_hug)
                )
            )
        ),
        coverDrawableRes = R.drawable.sticker_pixel_arcade,
        previewStickers = listOf(
            StickerItem("arcade_1", "Player One", R.drawable.sticker_pixel_arcade),
            StickerItem("arcade_2", "Level Up", R.drawable.sticker_pug_party),
            StickerItem("arcade_3", "GG", R.drawable.sticker_pug_paws),
            StickerItem("arcade_4", "Boss Fight", R.drawable.sticker_pug_surprised),
            StickerItem("arcade_5", "Coffee Buff", R.drawable.sticker_pug_coffee),
            StickerItem("arcade_6", "Victory Hug", R.drawable.sticker_pug_hug)
        )
    )

    val initialPacks = listOf(
        StickerPack(
            id = "lazy_pugs",
            title = "Lazy Pugs",
            author = "@pugs_daily",
            telegramShortName = "LazyPugs",
            telegramUrl = "https://t.me/addstickers/LazyPugs",
            shortLink = "t.me/addstickers/LazyPugs",
            stickerCount = 24,
            sizeMb = "1.8 MB",
            format = StickerFormat.STATIC,
            isAddedToWhatsApp = false,
            isSavedInLibrary = true,
            coverDrawableRes = R.drawable.sticker_pug_cover,
            previewStickers = lazyPugsStickers
        ),
        StickerPack(
            id = "office_frog",
            title = "Office Frog",
            author = "@frog_desk",
            telegramShortName = "OfficeFrog",
            telegramUrl = "https://t.me/addstickers/OfficeFrog",
            shortLink = "t.me/addstickers/OfficeFrog",
            stickerCount = 18,
            sizeMb = "1.4 MB",
            format = StickerFormat.STATIC,
            isAddedToWhatsApp = true,
            isSavedInLibrary = true,
            coverDrawableRes = R.drawable.sticker_office_frog,
            previewStickers = listOf(
                StickerItem("frog_1", "Desk Frog", R.drawable.sticker_office_frog),
                StickerItem("frog_2", "Coffee Break", R.drawable.sticker_pug_coffee),
                StickerItem("frog_3", "Approved", R.drawable.sticker_pug_paws)
            )
        ),
        multiPartPixelArcade,
        StickerPack(
            id = "drama_llamas",
            title = "Drama Llamas",
            author = "@llama_mood",
            telegramShortName = "DramaLlamas",
            telegramUrl = "https://t.me/addstickers/DramaLlamas",
            shortLink = "t.me/addstickers/DramaLlamas",
            stickerCount = 16,
            sizeMb = "1.1 MB",
            format = StickerFormat.STATIC,
            isAddedToWhatsApp = true,
            isSavedInLibrary = true,
            coverDrawableRes = R.drawable.sticker_drama_llamas,
            previewStickers = listOf(
                StickerItem("llama_1", "No Drama", R.drawable.sticker_drama_llamas),
                StickerItem("llama_2", "Spill Tea", R.drawable.sticker_pug_coffee),
                StickerItem("llama_3", "Shocked", R.drawable.sticker_pug_surprised)
            )
        )
    )
}
