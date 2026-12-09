package com.UsagiSoda.StickerHop.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.UsagiSoda.StickerHop.ui.components.PackDetailsTopBar
import com.UsagiSoda.StickerHop.ui.components.StatusPill
import com.UsagiSoda.StickerHop.ui.components.StickerArtwork
import com.UsagiSoda.StickerHop.ui.components.StickerCrateBottomBar
import com.UsagiSoda.StickerHop.ui.components.StickerCratePrimaryButton
import com.UsagiSoda.StickerHop.ui.components.StickerCrateSecondaryButton
import com.UsagiSoda.StickerHop.ui.components.StickerCrateTab
import com.UsagiSoda.StickerHop.ui.model.SampleStickerData
import com.UsagiSoda.StickerHop.ui.model.StickerItem
import com.UsagiSoda.StickerHop.ui.model.StickerPack
import com.UsagiSoda.StickerHop.ui.model.StickerPackPart
import com.UsagiSoda.StickerHop.ui.theme.MonoSmallTextStyle
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateRadius
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateSpacing
import com.UsagiSoda.StickerHop.ui.theme.TelegramStickersTheme

@Composable
fun PackDetailsScreen(
    pack: StickerPack,
    isUpdating: Boolean,
    updatesChecked: Boolean,
    onBackClick: () -> Unit,
    onShareClick: () -> Unit,
    onCopySourceLink: () -> Unit,
    onAddPackToWhatsApp: () -> Unit,
    onAddPartToWhatsApp: (String) -> Unit,
    onCheckUpdates: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inspectedSticker by remember { mutableStateOf<StickerItem?>(null) }
    var selectedPartIndex by remember(pack.id, pack.parts.size) { mutableStateOf<Int?>(null) }
    val hasMultipleParts = pack.parts.size > 1
    val activePart = selectedPartIndex?.let { pack.parts.getOrNull(it) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        PackDetailsTopBar(
            title = "Pack Details",
            onBackClick = onBackClick,
            onShareClick = onShareClick
        )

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
            // Pack Hero Summary Card
            item(key = "hero_summary") {
                PackHeroSummaryCard(
                    pack = pack,
                    onCopySourceLink = onCopySourceLink
                )
            }

            // WhatsApp Parts Card (when pack exceeds 30 stickers and is split into parts)
            if (hasMultipleParts) {
                item(key = "whatsapp_parts") {
                    WhatsAppPartsSection(
                        parts = pack.parts,
                        addedPartsCount = pack.addedPartsCount,
                        selectedPartIndex = selectedPartIndex,
                        onSelectPart = { idx ->
                            selectedPartIndex = if (selectedPartIndex == idx) null else idx
                        },
                        onAddPartToWhatsApp = onAddPartToWhatsApp
                    )
                }
            }

            // Stickers Header & Part Filter Chips
            item(key = "stickers_header") {
                Column(verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = if (activePart != null) {
                                "Part ${activePart.partIndex} stickers"
                            } else {
                                "Stickers in pack"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val countLabel = if (activePart != null) {
                            "${activePart.stickers.size} of ${activePart.stickerCount} shown"
                        } else {
                            "${pack.previewStickers.size} of ${pack.stickerCount} shown"
                        }
                        Text(
                            text = countLabel,
                            style = MonoSmallTextStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (hasMultipleParts) {
                        PartFilterChipRow(
                            pack = pack,
                            selectedPartIndex = selectedPartIndex,
                            onSelectPart = { selectedPartIndex = it }
                        )
                    }
                }
            }

            // Sticker Preview Grid (lazy rows for smooth scrolling even on 100+ sticker packs)
            if (hasMultipleParts && activePart == null) {
                pack.parts.forEach { part ->
                    item(key = "part_header_${part.id}") {
                        PartStickersDividerHeader(part = part)
                    }
                    stickerGridRows(
                        keyPrefix = "part_${part.id}",
                        stickers = part.stickers,
                        onStickerClick = { inspectedSticker = it }
                    )
                }
            } else {
                val stickersToShow = activePart?.stickers ?: pack.previewStickers
                stickerGridRows(
                    keyPrefix = activePart?.id ?: pack.id,
                    stickers = stickersToShow,
                    onStickerClick = { inspectedSticker = it }
                )
            }

            // Primary Export Actions
            item(key = "export_actions") {
                Column(
                    modifier = Modifier.padding(top = StickerCrateSpacing.Xs),
                    verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
                ) {
                    val remainingParts = pack.remainingPartsToAdd.size
                    val primaryButtonText = when {
                        hasMultipleParts && pack.isAddedToWhatsApp ->
                            "All ${pack.parts.size} Parts in WhatsApp"
                        hasMultipleParts && pack.isPartiallyAddedToWhatsApp ->
                            "Add Remaining $remainingParts ${if (remainingParts == 1) "Part" else "Parts"} to WhatsApp"
                        hasMultipleParts ->
                            "Add All ${pack.parts.size} Parts to WhatsApp"
                        pack.isAddedToWhatsApp ->
                            "Added to WhatsApp"
                        else ->
                            "Add Pack to WhatsApp"
                    }
                    StickerCratePrimaryButton(
                        text = primaryButtonText,
                        icon = if (pack.isAddedToWhatsApp) Icons.Filled.CheckCircle else Icons.Outlined.AddCircleOutline,
                        onClick = onAddPackToWhatsApp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val updateButtonLabel = when {
                        isUpdating -> "Checking Telegram..."
                        updatesChecked -> "Up to Date · ${pack.stickerCount} Stickers"
                        else -> "Check Telegram for Updates"
                    }
                    StickerCrateSecondaryButton(
                        text = updateButtonLabel,
                        icon = Icons.Outlined.Sync,
                        onClick = onCheckUpdates,
                        enabled = !isUpdating,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

    inspectedSticker?.let { sticker ->
        AlertDialog(
            onDismissRequest = { inspectedSticker = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            shape = RoundedCornerShape(StickerCrateRadius.Xl),
            title = {
                Text(
                    text = sticker.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(StickerCrateRadius.Lg))
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(StickerCrateSpacing.Md),
                    contentAlignment = Alignment.Center
                ) {
                    StickerArtwork(
                        drawableRes = sticker.drawableRes,
                        imageUrl = sticker.imageUrl,
                        filePath = sticker.filePath,
                        contentDescription = sticker.label,
                        cornerRadius = StickerCrateRadius.Md,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedSticker = null }) {
                    Text(
                        text = "Close",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        )
    }
}

private fun LazyListScope.stickerGridRows(
    keyPrefix: String,
    stickers: List<StickerItem>,
    onStickerClick: (StickerItem) -> Unit
) {
    val rows = stickers.chunked(3)
    items(
        items = rows.withIndex().toList(),
        key = { (rowIdx, _) -> "${keyPrefix}_row_$rowIdx" }
    ) { (_, rowItems) ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
        ) {
            rowItems.forEach { sticker ->
                Surface(
                    onClick = { onStickerClick(sticker) },
                    shape = RoundedCornerShape(StickerCrateRadius.Sm),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(StickerCrateSpacing.Xs),
                        contentAlignment = Alignment.Center
                    ) {
                        StickerArtwork(
                            drawableRes = sticker.drawableRes,
                            imageUrl = sticker.imageUrl,
                            filePath = sticker.filePath,
                            contentDescription = sticker.label,
                            cornerRadius = StickerCrateRadius.Xs,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            repeat(3 - rowItems.size) {
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PackHeroSummaryCard(
    pack: StickerPack,
    onCopySourceLink: () -> Unit
) {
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
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
            ) {
                StickerArtwork(
                    drawableRes = pack.coverDrawableRes,
                    imageUrl = pack.coverImageUrl,
                    filePath = pack.coverFilePath,
                    contentDescription = "${pack.title} pack cover",
                    cornerRadius = StickerCrateRadius.Md,
                    modifier = Modifier.size(64.dp)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = pack.title,
                            style = MaterialTheme.typography.headlineLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = StickerCrateSpacing.Sm)
                        )
                        val statusText = when {
                            pack.isAddedToWhatsApp -> "In WhatsApp"
                            pack.isPartiallyAddedToWhatsApp -> "${pack.addedPartsCount}/${pack.totalParts} in WA"
                            else -> "Ready"
                        }
                        val showCheckIcon = pack.isAddedToWhatsApp || pack.isPartiallyAddedToWhatsApp
                        StatusPill(
                            text = statusText,
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.primary,
                            leadingIcon = if (showCheckIcon) Icons.Filled.CheckCircle else null
                        )
                    }

                    Text(
                        text = "by ${pack.author}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Metadata Strip
            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
            ) {
                MetadataColumn(
                    value = pack.stickerCount.toString(),
                    label = if (pack.isMultiPart) "in ${pack.totalParts} parts" else "Stickers",
                    modifier = Modifier.weight(1f)
                )
                MetadataColumn(
                    value = pack.sizeMb,
                    label = "WhatsApp size",
                    modifier = Modifier.weight(1f)
                )
                MetadataColumn(
                    value = pack.format.label,
                    label = pack.format.specLabel,
                    modifier = Modifier.weight(1f)
                )
            }

            // Source Link Pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(StickerCrateRadius.Md))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .clickable(onClick = onCopySourceLink)
                    .padding(horizontal = StickerCrateSpacing.Md, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = pack.shortLink,
                    style = MonoSmallTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = StickerCrateSpacing.Sm)
                )
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy Telegram pack link",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun WhatsAppPartsSection(
    parts: List<StickerPackPart>,
    addedPartsCount: Int,
    selectedPartIndex: Int?,
    onSelectPart: (Int) -> Unit,
    onAddPartToWhatsApp: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "WhatsApp parts",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "$addedPartsCount of ${parts.size} in WhatsApp",
                style = MonoSmallTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Text(
            text = "WhatsApp limits each pack to 30 stickers. Add parts one by one or all together below.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(StickerCrateRadius.Xl),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                parts.forEachIndexed { idx, part ->
                    val isSelected = selectedPartIndex == idx
                    val rowBg by animateColorAsState(
                        targetValue = if (isSelected) {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLowest
                        },
                        animationSpec = tween(durationMillis = 120),
                        label = "partRowBg"
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .clickable(
                                onClickLabel = "Filter stickers to Part ${part.partIndex}",
                                onClick = { onSelectPart(idx) }
                            )
                            .padding(horizontal = StickerCrateSpacing.Lg, vertical = StickerCrateSpacing.Md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
                    ) {
                        StickerArtwork(
                            drawableRes = part.coverDrawableRes,
                            imageUrl = part.coverImageUrl,
                            filePath = part.coverFilePath,
                            contentDescription = "Part ${part.partIndex} cover",
                            cornerRadius = StickerCrateRadius.Sm,
                            modifier = Modifier.size(44.dp)
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Part ${part.partIndex} of ${part.totalParts}",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${part.stickerCount} stickers · ${part.sizeMb}",
                                style = MonoSmallTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        PartWhatsAppActionPill(
                            part = part,
                            onClick = { onAddPartToWhatsApp(part.id) }
                        )
                    }

                    if (idx < parts.lastIndex) {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(horizontal = StickerCrateSpacing.Lg)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PartWhatsAppActionPill(
    part: StickerPackPart,
    onClick: () -> Unit
) {
    val bgColor = if (part.isAddedToWhatsApp) {
        MaterialTheme.colorScheme.surfaceVariant
    } else {
        MaterialTheme.colorScheme.primary
    }
    val contentColor = if (part.isAddedToWhatsApp) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onPrimary
    }
    val actionLabel = if (part.isAddedToWhatsApp) {
        "Re-add Part ${part.partIndex} to WhatsApp"
    } else {
        "Add Part ${part.partIndex} to WhatsApp"
    }

    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(StickerCrateRadius.Md))
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = actionLabel }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
    ) {
        Icon(
            imageVector = if (part.isAddedToWhatsApp) {
                Icons.Filled.CheckCircle
            } else {
                Icons.Outlined.AddCircleOutline
            },
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = if (part.isAddedToWhatsApp) "In WA" else "Add",
            style = MaterialTheme.typography.labelMedium,
            color = contentColor
        )
    }
}

@Composable
private fun PartFilterChipRow(
    pack: StickerPack,
    selectedPartIndex: Int?,
    onSelectPart: (Int?) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
    ) {
        PartChipPill(
            label = "All (${pack.stickerCount})",
            selected = selectedPartIndex == null,
            isAddedToWhatsApp = false,
            onClick = { onSelectPart(null) }
        )
        pack.parts.forEachIndexed { idx, part ->
            PartChipPill(
                label = "Part ${part.partIndex} (${part.stickerCount})",
                selected = selectedPartIndex == idx,
                isAddedToWhatsApp = part.isAddedToWhatsApp,
                onClick = { onSelectPart(idx) }
            )
        }
    }
}

@Composable
private fun PartChipPill(
    label: String,
    selected: Boolean,
    isAddedToWhatsApp: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(durationMillis = 120),
        label = "partChipBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 120),
        label = "partChipText"
    )

    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = StickerCrateSpacing.Md, vertical = StickerCrateSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
    ) {
        if (isAddedToWhatsApp) {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(14.dp)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor
        )
    }
}

@Composable
private fun PartStickersDividerHeader(part: StickerPackPart) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = StickerCrateSpacing.Xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Part ${part.partIndex} · ${part.stickerCount} stickers",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = if (part.isAddedToWhatsApp) "In WhatsApp" else "Not added",
            style = MonoSmallTextStyle,
            color = if (part.isAddedToWhatsApp) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}

@Composable
private fun MetadataColumn(
    value: String,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Preview(name = "Pack Details (Single Part)", showSystemUi = true)
@Composable
fun PackDetailsScreenPreview() {
    TelegramStickersTheme(darkTheme = false) {
        Scaffold(
            bottomBar = {
                StickerCrateBottomBar(
                    selectedTab = StickerCrateTab.MY_PACKS,
                    onTabSelected = {}
                )
            }
        ) { innerPadding ->
            PackDetailsScreen(
                pack = SampleStickerData.initialPacks.first(),
                isUpdating = false,
                updatesChecked = false,
                onBackClick = {},
                onShareClick = {},
                onCopySourceLink = {},
                onAddPackToWhatsApp = {},
                onAddPartToWhatsApp = {},
                onCheckUpdates = {},
                modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
            )
        }
    }
}

@Preview(name = "Pack Details (Multi-Part)", showSystemUi = true)
@Composable
fun PackDetailsMultiPartPreview() {
    TelegramStickersTheme(darkTheme = false) {
        Scaffold(
            bottomBar = {
                StickerCrateBottomBar(
                    selectedTab = StickerCrateTab.MY_PACKS,
                    onTabSelected = {}
                )
            }
        ) { innerPadding ->
            PackDetailsScreen(
                pack = SampleStickerData.multiPartPixelArcade,
                isUpdating = false,
                updatesChecked = false,
                onBackClick = {},
                onShareClick = {},
                onCopySourceLink = {},
                onAddPackToWhatsApp = {},
                onAddPartToWhatsApp = {},
                onCheckUpdates = {},
                modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
            )
        }
    }
}
