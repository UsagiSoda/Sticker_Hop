package com.UsagiSoda.StickerHop.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.UsagiSoda.StickerHop.network.TelegramRepository
import com.UsagiSoda.StickerHop.network.TelegramStickerPreview
import com.UsagiSoda.StickerHop.ui.model.PackFilter
import com.UsagiSoda.StickerHop.ui.model.StickerFormat
import com.UsagiSoda.StickerHop.ui.model.StickerItem
import com.UsagiSoda.StickerHop.ui.model.StickerPack
import com.UsagiSoda.StickerHop.ui.model.groupStoredPacksToUiModels
import com.UsagiSoda.StickerHop.utils.StickerConverter
import com.UsagiSoda.StickerHop.whatsapp.ImportProgress
import com.UsagiSoda.StickerHop.whatsapp.StickerImportManager
import com.UsagiSoda.StickerHop.whatsapp.StickerPackStorage
import com.UsagiSoda.StickerHop.whatsapp.WhatsAppHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class WhatsAppExportTarget(
    val identifier: String,
    val packName: String
)

data class StickerCrateUiState(
    val packs: List<StickerPack> = emptyList(),
    val urlInput: String = "",
    val isLinkValid: Boolean = false,
    val isLoadingPreview: Boolean = false,
    val previewError: String? = null,
    val previewPack: StickerPack? = null,
    val expectedPartsCount: Int = 1,
    val importProgress: ImportProgress? = null,
    val isConvertedSaved: Boolean = false,
    val searchQuery: String = "",
    val activeFilter: PackFilter = PackFilter.ALL,
    val updatingPackIds: Set<String> = emptySet(),
    val updatedPackIds: Set<String> = emptySet(),
    val pendingWhatsAppQueue: List<WhatsAppExportTarget> = emptyList()
)

sealed interface StickerCrateEvent {
    data class ShowMessage(val message: String) : StickerCrateEvent
    data class LaunchWhatsAppAddPack(
        val identifier: String,
        val packName: String,
        val remainingCount: Int
    ) : StickerCrateEvent
}

class StickerCrateViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val telegramRepository = TelegramRepository()
    private val storage = StickerPackStorage(appContext)
    private val importManager = StickerImportManager(appContext, telegramRepository, storage)

    private val _uiState = MutableStateFlow(StickerCrateUiState())
    val uiState: StateFlow<StickerCrateUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<StickerCrateEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<StickerCrateEvent> = _events.asSharedFlow()

    private var previewJob: Job? = null
    private var currentRemotePreview: TelegramStickerPreview? = null

    init {
        refreshSavedPacks()
    }

    fun refreshSavedPacks() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                groupStoredPacksToUiModels(storage.loadAllPacks(), storage) { identifier ->
                    WhatsAppHelper.isPackWhitelisted(appContext, identifier)
                }
            }
            _uiState.update { state ->
                val previewShortName = state.previewPack?.telegramShortName
                val stillSaved = !previewShortName.isNullOrBlank() && loaded.any {
                    it.telegramShortName.equals(previewShortName, ignoreCase = true)
                }
                state.copy(
                    packs = loaded,
                    isConvertedSaved = if (state.previewPack != null) stillSaved else state.isConvertedSaved,
                    previewPack = state.previewPack?.copy(isSavedInLibrary = stillSaved)
                )
            }
        }
    }

    fun onUrlInputChange(newUrl: String, immediate: Boolean = false) {
        val packShortName = TelegramRepository.parsePackShortName(newUrl)
        val isValid = packShortName != null
        _uiState.update {
            it.copy(
                urlInput = newUrl,
                isLinkValid = isValid,
                previewError = null,
                isConvertedSaved = false,
                previewPack = if (isValid) it.previewPack else null,
                expectedPartsCount = if (isValid) it.expectedPartsCount else 1
            )
        }

        previewJob?.cancel()
        if (!isValid) {
            currentRemotePreview = null
            _uiState.update { it.copy(isLoadingPreview = false) }
            return
        }

        previewJob = viewModelScope.launch {
            if (!immediate) delay(450L)
            fetchPreview(newUrl)
        }
    }

    fun retryPreview() {
        val currentUrl = _uiState.value.urlInput
        if (TelegramRepository.parsePackShortName(currentUrl) != null) {
            previewJob?.cancel()
            previewJob = viewModelScope.launch {
                fetchPreview(currentUrl)
            }
        }
    }

    private suspend fun fetchPreview(rawUrl: String) {
        _uiState.update { it.copy(isLoadingPreview = true, previewError = null) }
        try {
            val preview = telegramRepository.fetchPackPreview(rawUrl)
            currentRemotePreview = preview
            val set = preview.set
            val partsCount = StickerConverter.splitIntoWhatsAppParts(set.stickers.size.coerceAtLeast(3)).size
            val existingSaved = _uiState.value.packs.any {
                it.telegramShortName.equals(set.name, ignoreCase = true)
            }

            val previewItems = set.stickers.take(3).mapIndexed { idx, tgSticker ->
                val emoji = tgSticker.emoji.orEmpty()
                val itemIsAnimated = tgSticker.isAnimated || (set.isAnimated && !tgSticker.isVideo)
                val itemIsVideo = tgSticker.isVideo || (set.isVideo && !tgSticker.isAnimated)
                StickerItem(
                    id = "${set.name}_preview_$idx",
                    label = if (emoji.isNotBlank()) "$emoji Sticker ${idx + 1}" else "Sticker ${idx + 1}",
                    imageUrl = preview.previewImageUrls.getOrNull(idx),
                    isAnimated = itemIsAnimated,
                    isVideo = itemIsVideo
                )
            }

            val uiPreview = StickerPack(
                id = StickerPackStorage.sanitizeIdentifier(set.name.lowercase()),
                title = set.title.ifBlank { set.name },
                author = "@${set.name}",
                telegramShortName = set.name,
                telegramUrl = "https://t.me/addstickers/${set.name}",
                shortLink = "t.me/addstickers/${set.name}",
                stickerCount = set.stickers.size,
                sizeMb = preview.estimatedSizeMb,
                format = if (set.isAnimatedPack) StickerFormat.ANIMATED else StickerFormat.STATIC,
                isAddedToWhatsApp = false,
                isSavedInLibrary = existingSaved,
                totalParts = partsCount,
                coverImageUrl = preview.previewImageUrls.firstOrNull { !it.isNullOrBlank() },
                previewStickers = previewItems
            )

            _uiState.update {
                it.copy(
                    isLoadingPreview = false,
                    previewError = null,
                    previewPack = uiPreview,
                    expectedPartsCount = partsCount,
                    isConvertedSaved = existingSaved
                )
            }
        } catch (e: Exception) {
            currentRemotePreview = null
            _uiState.update {
                it.copy(
                    isLoadingPreview = false,
                    previewPack = null,
                    previewError = e.message ?: "Failed to load Telegram sticker pack."
                )
            }
        }
    }

    fun convertAndSaveCurrentPack(alsoAddToWhatsApp: Boolean = false) {
        if (_uiState.value.importProgress != null) return
        val remote = currentRemotePreview
        val shortName = remote?.set?.name ?: TelegramRepository.parsePackShortName(_uiState.value.urlInput)
        if (shortName == null) {
            emitMessage("Paste a valid t.me/addstickers link first.")
            return
        }

        // If already saved locally and user tapped "Add Directly to WhatsApp", export unadded (or all) parts immediately.
        if (alsoAddToWhatsApp && _uiState.value.isConvertedSaved) {
            val savedPack = _uiState.value.packs.find {
                it.telegramShortName.equals(shortName, ignoreCase = true)
            }
            if (savedPack != null) {
                val partsToSend = savedPack.remainingPartsToAdd.ifEmpty { savedPack.parts }
                val targets = partsToSend.map { WhatsAppExportTarget(it.id, it.title) }
                if (targets.isNotEmpty()) {
                    enqueueWhatsAppExport(targets)
                    return
                }
            }
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    importProgress = ImportProgress(0, 1, "Fetching sticker pack from Telegram...")
                )
            }
            try {
                val set = remote?.set ?: telegramRepository.fetchStickerSet(shortName)
                val savedParts = importManager.importTelegramSet(set) { progress ->
                    _uiState.update { state -> state.copy(importProgress = progress) }
                }

                refreshSavedPacks()
                _uiState.update {
                    it.copy(
                        importProgress = null,
                        isConvertedSaved = true
                    )
                }

                val summary = if (savedParts.size > 1) {
                    "Saved ${set.title} (${set.stickers.size} stickers · ${savedParts.size} WhatsApp parts)"
                } else {
                    "Saved ${set.title} (${set.stickers.size} stickers) to My Packs"
                }
                emitMessage(summary)

                if (alsoAddToWhatsApp && savedParts.isNotEmpty()) {
                    val targets = savedParts.map { WhatsAppExportTarget(it.identifier, it.name) }
                    enqueueWhatsAppExport(targets)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(importProgress = null) }
                emitMessage(e.message ?: "Failed to convert sticker pack.")
            }
        }
    }

    fun requestAddPackToWhatsApp(packId: String) {
        val pack = _uiState.value.packs.find { it.id == packId }
        if (pack == null) {
            emitMessage("Sticker pack not found in library.")
            return
        }
        val partsToSend = pack.remainingPartsToAdd.ifEmpty { pack.parts }
        val targets = if (partsToSend.isNotEmpty()) {
            partsToSend.map { WhatsAppExportTarget(it.id, it.title) }
        } else {
            listOf(WhatsAppExportTarget(pack.id, pack.title))
        }
        enqueueWhatsAppExport(targets)
    }

    fun requestAddPartToWhatsApp(packId: String, partId: String) {
        val pack = _uiState.value.packs.find { it.id == packId }
        val part = pack?.parts?.find { it.id == partId }
        if (part == null) {
            emitMessage("Sticker pack part not found.")
            return
        }
        enqueueWhatsAppExport(listOf(WhatsAppExportTarget(part.id, part.title)))
    }

    private fun enqueueWhatsAppExport(targets: List<WhatsAppExportTarget>) {
        if (targets.isEmpty()) return
        if (!WhatsAppHelper.isWhatsAppInstalled(appContext)) {
            emitMessage("WhatsApp or WhatsApp Business is not installed on this device.")
            return
        }
        val first = targets.first()
        val remaining = targets.drop(1)
        _uiState.update { it.copy(pendingWhatsAppQueue = remaining) }
        _events.tryEmit(
            StickerCrateEvent.LaunchWhatsAppAddPack(
                identifier = first.identifier,
                packName = first.packName,
                remainingCount = remaining.size
            )
        )
    }

    fun onWhatsAppAddResult(wasAdded: Boolean, validationError: String?) {
        refreshSavedPacks()
        val remaining = _uiState.value.pendingWhatsAppQueue

        if (!validationError.isNullOrBlank()) {
            _uiState.update { it.copy(pendingWhatsAppQueue = emptyList()) }
            emitMessage("WhatsApp rejected pack: $validationError")
            return
        }

        if (wasAdded) {
            if (remaining.isNotEmpty()) {
                val next = remaining.first()
                val tail = remaining.drop(1)
                _uiState.update { it.copy(pendingWhatsAppQueue = tail) }
                emitMessage("Part added! Sending ${next.packName} to WhatsApp...")
                _events.tryEmit(
                    StickerCrateEvent.LaunchWhatsAppAddPack(
                        identifier = next.identifier,
                        packName = next.packName,
                        remainingCount = tail.size
                    )
                )
            } else {
                emitMessage("Sticker pack added to WhatsApp!")
            }
        } else {
            _uiState.update { it.copy(pendingWhatsAppQueue = emptyList()) }
        }
    }

    fun updatePackFromTelegram(packId: String) {
        val target = _uiState.value.packs.find { it.id == packId } ?: return
        val shortName = target.telegramShortName.ifBlank {
            TelegramRepository.parsePackShortName(target.telegramUrl)
        }
        if (shortName.isNullOrBlank()) {
            emitMessage("No Telegram source link found for ${target.title}.")
            return
        }
        if (packId in _uiState.value.updatingPackIds) return

        viewModelScope.launch {
            _uiState.update { it.copy(updatingPackIds = it.updatingPackIds + packId) }
            try {
                val latestSet = telegramRepository.fetchStickerSet(shortName)
                val previousStickerCount = target.stickerCount

                val latestParts = importManager.importTelegramSet(latestSet)
                refreshSavedPacks()

                val canonicalId = StickerPackStorage.sanitizeIdentifier(shortName.lowercase())
                _uiState.update {
                    it.copy(
                        updatingPackIds = it.updatingPackIds - packId,
                        updatedPackIds = it.updatedPackIds + packId + canonicalId
                    )
                }

                if (latestSet.stickers.size == previousStickerCount) {
                    emitMessage("${latestSet.title} is up to date (${latestSet.stickers.size} stickers)")
                } else {
                    emitMessage(
                        "Updated ${latestSet.title} (${latestSet.stickers.size} stickers in " +
                            "${latestParts.size} part${if (latestParts.size == 1) "" else "s"})"
                    )
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(updatingPackIds = it.updatingPackIds - packId) }
                emitMessage(e.message ?: "Failed to check Telegram for updates.")
            }
        }
    }

    fun deletePack(packId: String) {
        val removed = _uiState.value.packs.find { it.id == packId }
        val identifiersToDelete = removed?.parts
            ?.map { it.id }
            ?.ifEmpty { listOf(packId) }
            ?: listOf(packId)

        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                storage.deletePacks(identifiersToDelete)
            }
            refreshSavedPacks()
            if (removed != null) {
                emitMessage("Removed ${removed.title}")
            }
        }
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun onFilterChange(filter: PackFilter) {
        _uiState.update { it.copy(activeFilter = filter) }
    }

    private fun emitMessage(message: String) {
        _events.tryEmit(StickerCrateEvent.ShowMessage(message))
    }
}
