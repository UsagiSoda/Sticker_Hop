package com.UsagiSoda.StickerHop.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.UsagiSoda.StickerHop.ui.components.StatusPill
import com.UsagiSoda.StickerHop.ui.components.StickerArtwork
import com.UsagiSoda.StickerHop.ui.components.StickerCrateBottomBar
import com.UsagiSoda.StickerHop.ui.components.StickerCratePrimaryButton
import com.UsagiSoda.StickerHop.ui.components.StickerCrateSecondaryButton
import com.UsagiSoda.StickerHop.ui.components.StickerCrateTab
import com.UsagiSoda.StickerHop.ui.components.StickerCrateTopBar
import com.UsagiSoda.StickerHop.ui.components.StickerPreviewThumbnail
import com.UsagiSoda.StickerHop.ui.model.SampleStickerData
import com.UsagiSoda.StickerHop.ui.model.StickerFormat
import com.UsagiSoda.StickerHop.ui.model.StickerPack
import com.UsagiSoda.StickerHop.ui.theme.MonoSmallTextStyle
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateRadius
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateSpacing
import com.UsagiSoda.StickerHop.ui.theme.TelegramStickersTheme
import com.UsagiSoda.StickerHop.whatsapp.ImportProgress

@Composable
fun ImportPackScreen(
    urlInput: String,
    isLinkValid: Boolean,
    isLoadingPreview: Boolean,
    previewError: String?,
    previewPack: StickerPack?,
    expectedPartsCount: Int,
    importProgress: ImportProgress?,
    isConvertedSaved: Boolean,
    recentPacks: List<StickerPack>,
    onUrlChange: (String) -> Unit,
    onPasteClick: () -> Unit,
    onRetryPreview: () -> Unit,
    onConvertAndSave: () -> Unit,
    onAddDirectlyToWhatsApp: () -> Unit,
    onSeeAllClick: () -> Unit,
    onPackClick: (String) -> Unit,
    onHelpClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        StickerCrateTopBar(onHelpClick = onHelpClick)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = StickerCrateSpacing.Lg,
                end = StickerCrateSpacing.Lg,
                top = StickerCrateSpacing.Xs,
                bottom = StickerCrateSpacing.Xl
            ),
            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Lg)
        ) {
            // Page Intro
            item(key = "intro") {
                Column(verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)) {
                    Text(
                        text = "Import from Telegram",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Paste any Telegram sticker pack link to convert it for WhatsApp.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Paste Link Card
            item(key = "paste_link_card") {
                PasteLinkCard(
                    urlInput = urlInput,
                    isLinkValid = isLinkValid,
                    onUrlChange = onUrlChange,
                    onPasteClick = onPasteClick
                )
            }

            // Loading / Error / Live Pack Preview Card
            when {
                isLoadingPreview -> {
                    item(key = "preview_loading") {
                        PreviewLoadingCard()
                    }
                }
                previewError != null -> {
                    item(key = "preview_error") {
                        PreviewErrorCard(
                            errorMessage = previewError,
                            onRetry = onRetryPreview
                        )
                    }
                }
                isLinkValid && previewPack != null -> {
                    item(key = "preview_card") {
                        LivePackPreviewCard(
                            pack = previewPack,
                            expectedPartsCount = expectedPartsCount,
                            importProgress = importProgress,
                            isConvertedSaved = isConvertedSaved,
                            onConvertAndSave = onConvertAndSave,
                            onAddDirectlyToWhatsApp = onAddDirectlyToWhatsApp,
                            onOpenDetails = {
                                if (previewPack.isSavedInLibrary) {
                                    onPackClick(previewPack.id)
                                }
                            }
                        )
                    }
                }
            }

            // Recently Imported Strip
            if (recentPacks.isNotEmpty()) {
                item(key = "recent_imports") {
                    RecentImportsSection(
                        packs = recentPacks.take(2),
                        onSeeAllClick = onSeeAllClick,
                        onPackClick = onPackClick
                    )
                }
            }
        }
    }
}

@Composable
private fun PasteLinkCard(
    urlInput: String,
    isLinkValid: Boolean,
    onUrlChange: (String) -> Unit,
    onPasteClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(StickerCrateRadius.Xl),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(StickerCrateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)) {
                Text(
                    text = "Telegram pack link",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val fieldBg = if (isFocused) {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
                val borderColor = if (isFocused) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(StickerCrateRadius.Md))
                        .background(fieldBg)
                        .border(
                            width = if (isFocused) 1.5.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(StickerCrateRadius.Md)
                        )
                        .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Link,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )

                    Box(
                        modifier = Modifier.weight(1f),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (urlInput.isEmpty()) {
                            Text(
                                text = "https://t.me/addstickers/...",
                                style = MonoSmallTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = urlInput,
                            onValueChange = onUrlChange,
                            singleLine = true,
                            textStyle = MonoSmallTextStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isFocused = it.isFocused }
                        )
                    }

                    Surface(
                        onClick = onPasteClick,
                        shape = RoundedCornerShape(StickerCrateRadius.Xs),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ContentPaste,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Paste",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                Text(
                    text = "Supports static and animated t.me/addstickers links",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = StickerCrateSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Format: WebP · 512×512",
                    style = MonoSmallTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isLinkValid) {
                    StatusPill(
                        text = "Link valid",
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.primary,
                        leadingIcon = Icons.Filled.CheckCircle
                    )
                } else {
                    StatusPill(
                        text = "Paste link",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        leadingIcon = Icons.Outlined.ErrorOutline
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewLoadingCard() {
    Surface(
        shape = RoundedCornerShape(StickerCrateRadius.Xl),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(StickerCrateSpacing.Lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(22.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Loading pack from Telegram...",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Fetching sticker metadata and thumbnails",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun PreviewErrorCard(
    errorMessage: String,
    onRetry: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(StickerCrateRadius.Xl),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(StickerCrateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Couldn't load sticker pack",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            StickerCrateSecondaryButton(
                text = "Try Again",
                icon = Icons.Outlined.Refresh,
                onClick = onRetry,
                compactVerticalPadding = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun LivePackPreviewCard(
    pack: StickerPack,
    expectedPartsCount: Int,
    importProgress: ImportProgress?,
    isConvertedSaved: Boolean,
    onConvertAndSave: () -> Unit,
    onAddDirectlyToWhatsApp: () -> Unit,
    onOpenDetails: () -> Unit
) {
    val isBusy = importProgress != null

    Surface(
        shape = RoundedCornerShape(StickerCrateRadius.Xl),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(StickerCrateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = pack.isSavedInLibrary, onClick = onOpenDetails),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = StickerCrateSpacing.Sm),
                    verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
                ) {
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = pack.metaSummary,
                        style = MonoSmallTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                StatusPill(
                    text = if (pack.format == StickerFormat.ANIMATED) "Animated" else "Preview",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }

            // 3-Column Sticker Preview Grid
            val previewItems = pack.previewStickers.take(3)
            if (previewItems.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
                ) {
                    previewItems.forEach { sticker ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(StickerCrateRadius.Sm))
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable(enabled = pack.isSavedInLibrary, onClick = onOpenDetails)
                                .padding(StickerCrateSpacing.Xs),
                            contentAlignment = Alignment.Center
                        ) {
                            StickerPreviewThumbnail(
                                sticker = sticker,
                                cornerRadius = StickerCrateRadius.Xs,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    repeat(3 - previewItems.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            val caption = buildString {
                append("Showing ${previewItems.size} of ${pack.stickerCount} stickers · ")
                if (expectedPartsCount > 1) {
                    append("Will split into $expectedPartsCount WhatsApp packs (max 30 each).")
                } else {
                    append("All stickers will be auto-cropped for WhatsApp.")
                }
            }
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Conversion Progress Indicator
            if (importProgress != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(StickerCrateRadius.Md))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(StickerCrateSpacing.Md),
                    verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = importProgress.message,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${(importProgress.fraction * 100).toInt()}%",
                            style = MonoSmallTextStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    LinearProgressIndicator(
                        progress = { importProgress.fraction },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                    )
                }
            }

            // Primary & Secondary Conversion Actions
            Column(
                modifier = Modifier.padding(top = StickerCrateSpacing.Xs),
                verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
            ) {
                val saveLabel = when {
                    isBusy -> "Converting..."
                    isConvertedSaved -> "Saved to My Packs"
                    expectedPartsCount > 1 -> "Convert & Save ($expectedPartsCount Parts)"
                    else -> "Convert & Save to Library"
                }
                StickerCratePrimaryButton(
                    text = saveLabel,
                    icon = if (isConvertedSaved) Icons.Filled.CheckCircle else Icons.Outlined.Download,
                    onClick = onConvertAndSave,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
                val addLabel = when {
                    isBusy -> "Preparing for WhatsApp..."
                    expectedPartsCount > 1 -> "Convert & Add All $expectedPartsCount Parts to WhatsApp"
                    else -> "Add Directly to WhatsApp"
                }
                StickerCrateSecondaryButton(
                    text = addLabel,
                    icon = Icons.AutoMirrored.Outlined.Send,
                    onClick = onAddDirectlyToWhatsApp,
                    enabled = !isBusy,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun RecentImportsSection(
    packs: List<StickerPack>,
    onSeeAllClick: () -> Unit,
    onPackClick: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Recently imported",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "See all",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clip(RoundedCornerShape(StickerCrateRadius.Xs))
                    .clickable(onClick = onSeeAllClick)
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
        ) {
            packs.forEach { pack ->
                RecentPackCard(
                    pack = pack,
                    onClick = { onPackClick(pack.id) },
                    modifier = Modifier.weight(1f)
                )
            }
            if (packs.size == 1) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun RecentPackCard(
    pack: StickerPack,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(StickerCrateRadius.Xl),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(0.dp, MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(StickerCrateSpacing.Md),
            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
            ) {
                StickerArtwork(
                    drawableRes = pack.coverDrawableRes,
                    imageUrl = pack.coverImageUrl,
                    filePath = pack.coverFilePath,
                    contentDescription = "${pack.title} pack icon",
                    cornerRadius = StickerCrateRadius.Sm,
                    modifier = Modifier.size(44.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pack.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = if (pack.isMultiPart) {
                            "${pack.stickerCount} · ${pack.totalParts} parts"
                        } else {
                            "${pack.stickerCount} stickers"
                        },
                        style = MonoSmallTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
            ) {
                if (pack.isAddedToWhatsApp) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "In WhatsApp",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (pack.isPartiallyAddedToWhatsApp) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${pack.addedPartsCount}/${pack.totalParts} in WA",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Ready to add",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Preview(name = "Paste Link & Convert (Light)", showSystemUi = true)
@Composable
fun ImportPackScreenPreview() {
    TelegramStickersTheme(darkTheme = false) {
        Scaffold(
            bottomBar = {
                StickerCrateBottomBar(
                    selectedTab = StickerCrateTab.IMPORT,
                    onTabSelected = {}
                )
            }
        ) { innerPadding ->
            ImportPackScreen(
                urlInput = "https://t.me/addstickers/LazyPugs",
                isLinkValid = true,
                isLoadingPreview = false,
                previewError = null,
                previewPack = SampleStickerData.initialPacks.first(),
                expectedPartsCount = 1,
                importProgress = null,
                isConvertedSaved = false,
                recentPacks = SampleStickerData.initialPacks.drop(1).take(2),
                onUrlChange = {},
                onPasteClick = {},
                onRetryPreview = {},
                onConvertAndSave = {},
                onAddDirectlyToWhatsApp = {},
                onSeeAllClick = {},
                onPackClick = {},
                onHelpClick = {},
                modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
            )
        }
    }
}
