package com.UsagiSoda.StickerHop.whatsapp

import android.content.Context
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import java.io.File

data class StoredSticker(
    @SerializedName("file_name") val fileName: String = "",
    @SerializedName("emojis") val emojis: List<String> = listOf("🙂"),
    @SerializedName("accessibility_text") val accessibilityText: String = "Sticker"
)

data class StoredStickerPack(
    @SerializedName("identifier") val identifier: String = "",
    @SerializedName("name") val name: String = "",
    @SerializedName("publisher") val publisher: String = DEFAULT_PUBLISHER,
    @SerializedName("author") val author: String = "",
    @SerializedName("telegram_short_name") val telegramShortName: String = "",
    @SerializedName("telegram_url") val telegramUrl: String = "",
    @SerializedName("tray_image_file") val trayImageFile: String = TRAY_ICON_FILE_NAME,
    @SerializedName("image_data_version") val imageDataVersion: String = "1",
    @SerializedName("animated_sticker_pack") val animatedStickerPack: Boolean = false,
    @SerializedName("total_size_bytes") val totalSizeBytes: Long = 0L,
    @SerializedName("part_index") val partIndex: Int = 1,
    @SerializedName("total_parts") val totalParts: Int = 1,
    @SerializedName("stickers") val stickers: List<StoredSticker> = emptyList()
) {
    companion object {
        const val DEFAULT_PUBLISHER = "Sticker Hop"
        const val TRAY_ICON_FILE_NAME = "tray_icon.png"
    }
}

class StickerPackStorage(context: Context) {
    private val appContext = context.applicationContext
    private val gson = Gson()
    private val rootDir: File = File(appContext.filesDir, "sticker_packs").apply { mkdirs() }
    private val indexFile: File = File(rootDir, "index.json")

    @Synchronized
    fun loadAllPacks(): List<StoredStickerPack> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            val json = indexFile.readText()
            val listType = object : TypeToken<List<StoredStickerPack>>() {}.type
            gson.fromJson<List<StoredStickerPack>>(json, listType) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun getPack(identifier: String): StoredStickerPack? {
        return loadAllPacks().firstOrNull { it.identifier == identifier }
    }

    fun getPackDir(identifier: String): File {
        val safeId = sanitizeIdentifier(identifier)
        return File(rootDir, safeId).apply { mkdirs() }
    }

    fun getAssetFile(identifier: String, fileName: String): File? {
        val packDir = File(rootDir, sanitizeIdentifier(identifier))
        if (!packDir.exists()) return null
        val candidate = File(packDir, fileName)
        val canonicalRoot = runCatching { packDir.canonicalPath }.getOrNull() ?: return null
        val canonicalFile = runCatching { candidate.canonicalPath }.getOrNull() ?: return null
        if (!canonicalFile.startsWith(canonicalRoot + File.separator)) return null
        return candidate.takeIf { it.exists() && it.isFile }
    }

    @Synchronized
    fun saveOrReplacePacksForTelegramSet(
        telegramShortName: String,
        newParts: List<StoredStickerPack>
    ) {
        val existing = loadAllPacks()
        val newIds = newParts.map { it.identifier }.toSet()
        // Remove stale parts of the same Telegram set that no longer exist
        existing.filter {
            it.telegramShortName.equals(telegramShortName, ignoreCase = true) &&
                it.identifier !in newIds
        }.forEach { stale ->
            File(rootDir, sanitizeIdentifier(stale.identifier)).deleteRecursively()
        }

        val remaining = existing.filterNot {
            it.telegramShortName.equals(telegramShortName, ignoreCase = true) ||
                it.identifier in newIds
        }
        writeIndex(newParts + remaining)
    }

    @Synchronized
    fun deletePack(identifier: String) {
        deletePacks(listOf(identifier))
    }

    @Synchronized
    fun deletePacks(identifiers: Collection<String>) {
        if (identifiers.isEmpty()) return
        val idSet = identifiers.toSet()
        val updated = loadAllPacks().filterNot { it.identifier in idSet }
        idSet.forEach { id ->
            File(rootDir, sanitizeIdentifier(id)).deleteRecursively()
        }
        writeIndex(updated)
    }

    fun nextVersionFor(identifier: String): String {
        val current = getPack(identifier)?.imageDataVersion?.toIntOrNull() ?: 0
        return (current + 1).toString()
    }

    private fun writeIndex(packs: List<StoredStickerPack>) {
        rootDir.mkdirs()
        val temp = File(rootDir, "index.json.tmp")
        temp.writeText(gson.toJson(packs))
        if (indexFile.exists()) {
            indexFile.delete()
        }
        temp.renameTo(indexFile)
    }

    companion object {
        private val INVALID_ID_CHARS = Regex("[^A-Za-z0-9_.-]+")

        fun sanitizeIdentifier(raw: String): String {
            val cleaned = INVALID_ID_CHARS.replace(raw.trim(), "_")
                .trim('_')
                .ifBlank { "pack" }
            return cleaned.take(120)
        }
    }
}
