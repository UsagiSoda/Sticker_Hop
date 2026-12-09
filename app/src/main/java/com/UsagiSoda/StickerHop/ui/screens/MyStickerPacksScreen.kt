package com.UsagiSoda.StickerHop.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AddLink
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.UsagiSoda.StickerHop.ui.components.CircularIconActionButton
import com.UsagiSoda.StickerHop.ui.components.InWhatsAppPill
import com.UsagiSoda.StickerHop.ui.components.StatusPill
import com.UsagiSoda.StickerHop.ui.components.StickerArtwork
import com.UsagiSoda.StickerHop.ui.components.StickerCrateBottomBar
import com.UsagiSoda.StickerHop.ui.components.StickerCratePrimaryButton
import com.UsagiSoda.StickerHop.ui.components.StickerCrateSecondaryButton
import com.UsagiSoda.StickerHop.ui.components.StickerCrateTab
import com.UsagiSoda.StickerHop.ui.components.StickerCrateTopBar
import com.UsagiSoda.StickerHop.ui.model.PackFilter
import com.UsagiSoda.StickerHop.ui.model.SampleStickerData
import com.UsagiSoda.StickerHop.ui.model.StickerFormat
import com.UsagiSoda.StickerHop.ui.model.StickerPack
import com.UsagiSoda.StickerHop.ui.theme.MonoSmallTextStyle
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateRadius
import com.UsagiSoda.StickerHop.ui.theme.StickerCrateSpacing
import com.UsagiSoda.StickerHop.ui.theme.TelegramStickersTheme

@Composable
fun MyStickerPacksScreen(
    packs: List<StickerPack>,
    searchQuery: String,
    activeFilter: PackFilter,
    updatingPackIds: Set<String>,
    onSearchQueryChange: (String) -> Unit,
    onFilterChange: (PackFilter) -> Unit,
    onPackClick: (String) -> Unit,
    onAddToWhatsApp: (String) -> Unit,
    onUpdatePack: (String) -> Unit,
    onCopyPackLink: (StickerPack) -> Unit,
    onDeletePack: (String) -> Unit,
    onImportNewClick: () -> Unit,
    onHelpClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val totalStickers = remember(packs) { packs.sumOf { it.stickerCount } }
    val inWhatsAppCount = remember(packs) { packs.count { it.hasAnyPartInWhatsApp } }
    val animatedCount = remember(packs) { packs.count { it.format == StickerFormat.ANIMATED } }

    val filteredPacks = remember(packs, searchQuery, activeFilter) {
        val query = searchQuery.trim().lowercase()
        packs.filter { pack ->
            val matchesQuery = query.isEmpty() ||
                pack.title.lowercase().contains(query) ||
                pack.author.lowercase().contains(query)
            val matchesFilter = when (activeFilter) {
                PackFilter.ALL -> true
                PackFilter.IN_WHATSAPP -> pack.hasAnyPartInWhatsApp
                PackFilter.ANIMATED -> pack.format == StickerFormat.ANIMATED
            }
            matchesQuery && matchesFilter
        }
    }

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
                        text = "My Sticker Packs",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${packs.size} ${if (packs.size == 1) "pack" else "packs"} · $totalStickers stickers saved",
                        style = MonoSmallTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Search & Filter Bar
            item(key = "search_filter") {
                Column(verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)) {
                    PackSearchField(
                        query = searchQuery,
                        onQueryChange = onSearchQueryChange
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
                    ) {
                        FilterChipPill(
                            label = "All (${packs.size})",
                            selected = activeFilter == PackFilter.ALL,
                            onClick = { onFilterChange(PackFilter.ALL) }
                        )
                        FilterChipPill(
                            label = "In WhatsApp ($inWhatsAppCount)",
                            selected = activeFilter == PackFilter.IN_WHATSAPP,
                            onClick = { onFilterChange(PackFilter.IN_WHATSAPP) }
                        )
                        FilterChipPill(
                            label = "Animated ($animatedCount)",
                            selected = activeFilter == PackFilter.ANIMATED,
                            onClick = { onFilterChange(PackFilter.ANIMATED) }
                        )
                    }
                }
            }

            // Pack Cards List
            if (packs.isEmpty()) {
                item(key = "empty_library") {
                    Surface(
                        shape = RoundedCornerShape(StickerCrateRadius.Xl),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(StickerCrateSpacing.Xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
                            ) {
                                Text(
                                    text = "No sticker packs yet",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Paste a Telegram sticker link to convert static or animated packs for WhatsApp.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            StickerCratePrimaryButton(
                                text = "Import from Telegram",
                                icon = Icons.Outlined.AddLink,
                                onClick = onImportNewClick,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            } else if (filteredPacks.isEmpty()) {
                item(key = "empty_filter") {
                    Surface(
                        shape = RoundedCornerShape(StickerCrateRadius.Xl),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(StickerCrateSpacing.Xl),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
                        ) {
                            Text(
                                text = "No matching packs",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Try a different search or filter chip.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = filteredPacks,
                    key = { it.id }
                ) { pack ->
                    PackLibraryCard(
                        pack = pack,
                        isUpdating = pack.id in updatingPackIds,
                        onClick = { onPackClick(pack.id) },
                        onAddToWhatsApp = { onAddToWhatsApp(pack.id) },
                        onUpdatePack = { onUpdatePack(pack.id) },
                        onCopyLink = { onCopyPackLink(pack) },
                        onDeletePack = { onDeletePack(pack.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun PackSearchField(
    query: String,
    onQueryChange: (String) -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor = if (isFocused) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(StickerCrateRadius.Md))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .border(
                width = if (isFocused) 1.5.dp else 1.dp,
                color = borderColor,
                shape = RoundedCornerShape(StickerCrateRadius.Md)
            )
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )

        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (query.isEmpty()) {
                Text(
                    text = "Search saved packs...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { isFocused = it.isFocused }
            )
        }

        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.size(20.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = "Clear search",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun FilterChipPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(durationMillis = 120),
        label = "chipBg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.onPrimary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 120),
        label = "chipText"
    )

    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bgColor)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = StickerCrateSpacing.Lg, vertical = StickerCrateSpacing.Sm),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor
        )
    }
}

@Composable
private fun PackLibraryCard(
    pack: StickerPack,
    isUpdating: Boolean,
    onClick: () -> Unit,
    onAddToWhatsApp: () -> Unit,
    onUpdatePack: () -> Unit,
    onCopyLink: () -> Unit,
    onDeletePack: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(StickerCrateRadius.Xl),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(StickerCrateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Md)
            ) {
                StickerArtwork(
                    drawableRes = pack.coverDrawableRes,
                    imageUrl = pack.coverImageUrl,
                    filePath = pack.coverFilePath,
                    contentDescription = "${pack.title} sticker pack",
                    cornerRadius = StickerCrateRadius.Sm,
                    modifier = Modifier.size(64.dp)
                )

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Xs)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = pack.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = StickerCrateSpacing.Sm)
                        )

                        when {
                            pack.isAddedToWhatsApp -> InWhatsAppPill()
                            pack.isPartiallyAddedToWhatsApp -> StatusPill(
                                text = "${pack.addedPartsCount}/${pack.totalParts} in WA",
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                contentColor = MaterialTheme.colorScheme.primary,
                                leadingIcon = Icons.Filled.CheckCircle
                            )
                            pack.format == StickerFormat.ANIMATED -> StatusPill(
                                text = "Animated",
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            else -> StatusPill(
                                text = "Ready",
                                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = pack.metaSummary,
                        style = MonoSmallTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = StickerCrateSpacing.Xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(StickerCrateSpacing.Sm)
            ) {
                if (pack.isAddedToWhatsApp) {
                    StickerCrateSecondaryButton(
                        text = if (isUpdating) "Updating..." else "Update Pack",
                        icon = Icons.Outlined.Sync,
                        onClick = onUpdatePack,
                        enabled = !isUpdating,
                        compactVerticalPadding = true,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Update ${pack.title} pack" }
                    )
                } else {
                    val remainingParts = pack.remainingPartsToAdd.size
                    val addButtonText = when {
                        pack.isPartiallyAddedToWhatsApp ->
                            "Add Remaining $remainingParts ${if (remainingParts == 1) "Part" else "Parts"}"
                        pack.isMultiPart ->
                            "Add All ${pack.totalParts} Parts to WhatsApp"
                        else ->
                            "Add to WhatsApp"
                    }
                    StickerCratePrimaryButton(
                        text = addButtonText,
                        icon = Icons.Outlined.AddCircleOutline,
                        onClick = onAddToWhatsApp,
                        compactVerticalPadding = true,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { contentDescription = "Add ${pack.title} to WhatsApp" }
                    )
                }

                Box {
                    CircularIconActionButton(
                        icon = Icons.Outlined.MoreHoriz,
                        contentDescription = "More options for ${pack.title}",
                        onClick = { menuExpanded = true }
                    )
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    ) {
                        DropdownMenuItem(
                            text = { Text("View pack details", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Visibility,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Copy Telegram link", style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onCopyLink()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "Remove pack",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeletePack()
                            }
                        )
                    }
                }
            }
        }
    }
}

@Preview(name = "My Sticker Packs (Light)", showSystemUi = true)
@Composable
fun MyStickerPacksScreenPreview() {
    TelegramStickersTheme(darkTheme = false) {
        Scaffold(
            bottomBar = {
                StickerCrateBottomBar(
                    selectedTab = StickerCrateTab.MY_PACKS,
                    onTabSelected = {}
                )
            }
        ) { innerPadding ->
            MyStickerPacksScreen(
                packs = SampleStickerData.initialPacks,
                searchQuery = "",
                activeFilter = PackFilter.ALL,
                updatingPackIds = emptySet(),
                onSearchQueryChange = {},
                onFilterChange = {},
                onPackClick = {},
                onAddToWhatsApp = {},
                onUpdatePack = {},
                onCopyPackLink = {},
                onDeletePack = {},
                onImportNewClick = {},
                onHelpClick = {},
                modifier = Modifier.padding(bottom = innerPadding.calculateBottomPadding())
            )
        }
    }
}
