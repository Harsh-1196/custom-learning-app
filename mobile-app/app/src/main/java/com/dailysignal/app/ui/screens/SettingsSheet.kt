package com.dailysignal.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dailysignal.app.data.model.ReaderFontSize
import com.dailysignal.app.data.model.ThemeMode
import com.dailysignal.app.data.model.UserPreferences
import com.dailysignal.app.ui.theme.DailySignalTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    preferences: UserPreferences,
    syncStatusMessage: String?,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetFontSize: (ReaderFontSize) -> Unit,
    onSaveBookTitle: (String) -> Unit,
    onSaveFeedBaseUrl: (String) -> Unit,
    onManualRefresh: () -> Unit,
    onClearCache: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    var bookInput by remember(preferences.currentBookTitle) {
        mutableStateOf(preferences.currentBookTitle)
    }
    var feedUrlInput by remember(preferences.feedBaseUrl) {
        mutableStateOf(preferences.feedBaseUrl)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        contentColor = colors.inkPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Settings",
                color = colors.inkPrimary,
                style = MaterialTheme.typography.headlineSmall,
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "APPEARANCE",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        val selected = preferences.themeMode == mode
                        FilterChip(
                            selected = selected,
                            onClick = { onSetThemeMode(mode) },
                            label = { Text(mode.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accentContainer,
                                selectedLabelColor = colors.inkPrimary,
                            ),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "READER FONT SIZE",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReaderFontSize.entries.forEach { size ->
                        val selected = preferences.readerFontSize == size
                        FilterChip(
                            selected = selected,
                            onClick = { onSetFontSize(size) },
                            label = { Text(size.label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.accentContainer,
                                selectedLabelColor = colors.inkPrimary,
                            ),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "CURRENT BOOK TITLE",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                OutlinedTextField(
                    value = bookInput,
                    onValueChange = { bookInput = it },
                    placeholder = { Text("e.g., Designing Data-Intensive Applications") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "STATIC FEED URL (GITHUB PAGES)",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                OutlinedTextField(
                    value = feedUrlInput,
                    onValueChange = { feedUrlInput = it },
                    placeholder = { Text("https://<user>.github.io/<repo>") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(
                    onClick = {
                        onSaveBookTitle(bookInput)
                        onSaveFeedBaseUrl(feedUrlInput)
                    },
                ) {
                    Text(text = "Save Book & Feed URL", color = colors.accent)
                }
            }

            if (!syncStatusMessage.isNullOrBlank()) {
                Text(
                    text = syncStatusMessage,
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            HorizontalDivider(color = colors.border)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                OutlinedButton(
                    onClick = onManualRefresh,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text(text = "Manual Refresh", color = colors.inkPrimary)
                }
                TextButton(onClick = onClearCache) {
                    Text(text = "Clear Cache", color = colors.inkSecondary)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
