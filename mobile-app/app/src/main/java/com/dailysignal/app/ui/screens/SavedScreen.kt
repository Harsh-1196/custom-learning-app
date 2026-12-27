package com.dailysignal.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.dailysignal.app.data.model.SavedFilter
import com.dailysignal.app.data.model.SavedItem
import com.dailysignal.app.data.model.SavedItemType
import com.dailysignal.app.domain.SavedFilterEngine
import com.dailysignal.app.ui.theme.DailySignalTheme

@Composable
fun SavedScreen(
    items: List<SavedItem>,
    selectedFilter: SavedFilter,
    onSelectFilter: (SavedFilter) -> Unit,
    onOpenSavedItem: (SavedItem) -> Unit,
    onRemoveSavedItem: (String) -> Unit,
) {
    val colors = DailySignalTheme.colors
    val filtered = remember(items, selectedFilter) {
        SavedFilterEngine.filterSavedItems(items, selectedFilter)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(
                items = SavedFilter.entries,
                key = { it.name },
            ) { filter ->
                val isSelected = filter == selectedFilter
                FilterChip(
                    selected = isSelected,
                    onClick = { onSelectFilter(filter) },
                    label = {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.accentContainer,
                        selectedLabelColor = colors.inkPrimary,
                        containerColor = colors.surface,
                        labelColor = colors.inkSecondary,
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = isSelected,
                        borderColor = colors.border,
                        selectedBorderColor = colors.accent,
                    ),
                )
            }
        }

        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Nothing saved here yet",
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Bookmark original reads, AI picks, or lessons for the weekend.",
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(
                    items = filtered,
                    key = { it.id },
                ) { item ->
                    SavedItemCard(
                        item = item,
                        onClick = { onOpenSavedItem(item) },
                        onRemove = { onRemoveSavedItem(item.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedItemCard(
    item: SavedItem,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    val typeLabel = when (item.type) {
        SavedItemType.ARTICLE -> "ARTICLE"
        SavedItemType.AI_PICK -> "AI PICK"
        SavedItemType.LESSON -> "LESSON"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = typeLabel,
                    color = colors.accent,
                    style = MaterialTheme.typography.labelSmall,
                )
                if (item.isRead) {
                    Text(
                        text = "Read",
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.surfaceSubtle)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = item.title,
                color = colors.inkPrimary,
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = "${item.sourceName} • ${item.readTimeMin} min read",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                imageVector = Icons.Outlined.DeleteOutline,
                contentDescription = "Remove from Saved",
                tint = colors.inkSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
