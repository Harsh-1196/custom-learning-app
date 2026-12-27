package com.dailysignal.app.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailysignal.app.data.model.ReaderFontSize
import com.dailysignal.app.data.model.ReaderPayload
import com.dailysignal.app.ui.theme.DailySignalTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    payload: ReaderPayload,
    fontSize: ReaderFontSize,
    isSaved: Boolean,
    isLessonCompletedToday: Boolean,
    onBack: () -> Unit,
    onCycleFontSize: () -> Unit,
    onToggleSave: () -> Unit,
    onOpenOriginalUrl: (String) -> Unit,
    onToggleLessonComplete: (() -> Unit)? = null,
    onPreviousLesson: (() -> Unit)? = null,
    onNextLesson: (() -> Unit)? = null,
) {
    val colors = DailySignalTheme.colors

    Scaffold(
        containerColor = colors.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.canvas,
                    titleContentColor = colors.inkPrimary,
                    navigationIconContentColor = colors.inkPrimary,
                    actionIconContentColor = colors.inkPrimary,
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                        )
                    }
                },
                title = {
                    Text(
                        text = payload.authorOrSource,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.inkSecondary,
                        maxLines = 1,
                    )
                },
                actions = {
                    TextButton(onClick = onCycleFontSize) {
                        Text(
                            text = "Aa",
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                        )
                    }
                    IconButton(onClick = onToggleSave) {
                        Icon(
                            imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isSaved) "Remove bookmark" else "Save",
                            tint = if (isSaved) colors.accent else colors.inkPrimary,
                        )
                    }
                    IconButton(onClick = { onOpenOriginalUrl(payload.canonicalUrl) }) {
                        Icon(
                            imageVector = Icons.Outlined.OpenInBrowser,
                            contentDescription = "Open original article in browser",
                        )
                    }
                },
            )
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(
                    text = payload.title,
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${payload.authorOrSource} • ${payload.readTimeMin} min read • Original verbatim",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 18.dp),
                    color = colors.border,
                )

                MarkdownVerbatimView(
                    markdown = payload.verbatimBodyMd,
                    fontSize = fontSize,
                )

                // Separate 1-Line Takeaway note strictly for STARTUP_PROD articles
                if (!payload.takeawayNote.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.slotStartupBg)
                            .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                            .padding(14.dp),
                    ) {
                        Text(
                            text = "1-LINE TAKEAWAY NOTE",
                            color = colors.slotStartupInk,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = payload.takeawayNote,
                            color = colors.slotStartupInk,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                // Inline Learn completion button synced with Learn tab
                if (onToggleLessonComplete != null) {
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = onToggleLessonComplete,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isLessonCompletedToday) colors.successBg else colors.accent,
                            contentColor = if (isLessonCompletedToday) colors.successInk else colors.accentOn,
                        ),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(vertical = 4.dp),
                        ) {
                            Icon(
                                imageVector = if (isLessonCompletedToday) {
                                    Icons.Filled.CheckCircle
                                } else {
                                    Icons.Outlined.CheckCircle
                                },
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = if (isLessonCompletedToday) {
                                    "Done for today — Next lesson unlocks tomorrow"
                                } else {
                                    "Mark Lesson Complete"
                                },
                                style = MaterialTheme.typography.titleSmall,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                if (onPreviousLesson != null || onNextLesson != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onPreviousLesson != null) {
                            TextButton(onClick = onPreviousLesson) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = null,
                                    tint = colors.inkPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = " Previous",
                                    color = colors.inkPrimary,
                                    style = MaterialTheme.typography.titleSmall,
                                )
                            }
                        } else {
                            Spacer(modifier = Modifier.size(1.dp))
                        }
                        if (onNextLesson != null) {
                            Button(
                                onClick = onNextLesson,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.surfaceSubtle,
                                    contentColor = colors.inkPrimary,
                                ),
                            ) {
                                Text(
                                    text = "Next Lesson ",
                                    style = MaterialTheme.typography.titleSmall,
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                }
                TextButton(
                    onClick = { onOpenOriginalUrl(payload.canonicalUrl) },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Text(
                        text = "Open Original Source in Browser",
                        color = colors.accent,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}
