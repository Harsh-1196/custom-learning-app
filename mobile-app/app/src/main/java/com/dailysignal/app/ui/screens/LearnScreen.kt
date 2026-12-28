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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.dailysignal.app.data.model.LearningTrack
import com.dailysignal.app.data.model.LessonItem
import com.dailysignal.app.domain.ZeroBacklogEngine
import com.dailysignal.app.ui.theme.DailySignalTheme
import java.time.LocalDate
import kotlin.math.roundToInt

@Composable
fun LearnScreen(
    tracks: List<LearningTrack>,
    today: String,
    savedIds: Set<String>,
    openedIds: Set<String>,
    onOpenLessonUrl: (LearningTrack, LessonItem) -> Unit,
    onShareLesson: (LessonItem) -> Unit,
    onToggleSaveLesson: (LearningTrack, LessonItem) -> Unit,
    onToggleComplete: (String) -> Unit,
    onTogglePause: (String) -> Unit,
    onPrevLesson: (String) -> Unit,
    onNextLesson: (String) -> Unit,
    onViewSyllabus: (String) -> Unit,
) {
    val colors = DailySignalTheme.colors

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "learn_header") {
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                Text(
                    text = "STRUCTURED LEARNING • EXACT UPSTREAM ORDER",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Tap any lesson to read the original",
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        items(
            items = tracks,
            key = { it.id },
        ) { track ->
            LearningTrackCard(
                track = track,
                today = today,
                savedIds = savedIds,
                openedIds = openedIds,
                onOpenLessonUrl = { lesson -> onOpenLessonUrl(track, lesson) },
                onShareLesson = onShareLesson,
                onToggleSaveLesson = { lesson -> onToggleSaveLesson(track, lesson) },
                onToggleComplete = { onToggleComplete(track.id) },
                onTogglePause = { onTogglePause(track.id) },
                onPrevLesson = { onPrevLesson(track.id) },
                onNextLesson = { onNextLesson(track.id) },
                onViewSyllabus = { onViewSyllabus(track.id) },
            )
        }
    }
}

@Composable
private fun LearningTrackCard(
    track: LearningTrack,
    today: String,
    savedIds: Set<String>,
    openedIds: Set<String>,
    onOpenLessonUrl: (LessonItem) -> Unit,
    onShareLesson: (LessonItem) -> Unit,
    onToggleSaveLesson: (LessonItem) -> Unit,
    onToggleComplete: () -> Unit,
    onTogglePause: () -> Unit,
    onPrevLesson: () -> Unit,
    onNextLesson: () -> Unit,
    onViewSyllabus: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    val haptics = LocalHapticFeedback.current
    var menuExpanded by remember { mutableStateOf(false) }

    val lesson = track.lessons.getOrNull(track.currentIndex) ?: return
    val isDoneToday = ZeroBacklogEngine.isCompletedToday(track, today)
    val allDone = ZeroBacklogEngine.isAllLessonsCompleted(track)
    val isOpened = lesson.id in openedIds
    val isSaved = lesson.id in savedIds
    val progress = ZeroBacklogEngine.progressFraction(track)
    val percent = (progress * 100f).roundToInt()

    val (pillBg, pillInk) = when (track.id) {
        "llm-inference" -> Pair(colors.slotAiBg, colors.slotAiInk)
        "agentic-ai" -> Pair(colors.slotTechBg, colors.slotTechInk)
        else -> Pair(colors.slotStartupBg, colors.slotStartupInk)
    }

    // Mirrors Deep Reads card layout — clean, clickable, opens original site in Custom Tab.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOpenLessonUrl(lesson)
            }
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = track.title,
                    color = pillInk,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(pillBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                if (track.isPaused) {
                    Text(
                        text = "PAUSED",
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.surfaceSubtle)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${track.currentIndex + 1}/${track.lessons.size} • $percent%",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
                Box {
                    IconButton(onClick = { menuExpanded = true }, modifier = Modifier.size(30.dp)) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Track options",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("View Full Lesson List") },
                            onClick = {
                                menuExpanded = false
                                onViewSyllabus()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (track.isPaused) "Resume Track" else "Pause Track") },
                            onClick = {
                                menuExpanded = false
                                onTogglePause()
                            },
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = colors.accent,
            trackColor = colors.surfaceSubtle,
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "${track.currentIndex + 1}. ${lesson.title}",
            color = if (isDoneToday) colors.successInk else colors.inkPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = when {
                allDone -> "Track complete — all ${track.lessons.size} lessons done"
                isDoneToday -> "Done for today • Tap Next to keep going"
                isOpened -> "Opened ✓ • Tap checkmark when finished"
                else -> "Lesson ${track.currentIndex + 1} of ${track.lessons.size} • Original link"
            },
            color = if (isDoneToday) colors.successInk else colors.inkSecondary,
            style = MaterialTheme.typography.bodySmall,
        )

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = colors.accentContainer,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.OpenInBrowser,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Read original",
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onPrevLesson,
                    enabled = track.currentIndex > 0,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Previous lesson",
                        tint = if (track.currentIndex > 0) colors.inkPrimary else colors.border,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = onNextLesson,
                    enabled = track.currentIndex < track.lessons.lastIndex,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Next lesson",
                        tint = if (track.currentIndex < track.lessons.lastIndex) colors.accent else colors.border,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleComplete()
                    },
                    enabled = !track.isPaused,
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        imageVector = if (isDoneToday || allDone) {
                            Icons.Filled.CheckCircle
                        } else {
                            Icons.Outlined.Circle
                        },
                        contentDescription = if (isDoneToday) "Undo complete" else "Mark complete",
                        tint = if (isDoneToday || allDone) colors.successInk else colors.accent,
                        modifier = Modifier.size(19.dp),
                    )
                }
                IconButton(onClick = { onShareLesson(lesson) }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share link",
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
                IconButton(onClick = { onToggleSaveLesson(lesson) }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isSaved) "Remove bookmark" else "Save lesson",
                        tint = if (isSaved) colors.accent else colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyllabusSheet(
    track: LearningTrack,
    onOpenLesson: (LessonItem) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = DailySignalTheme.colors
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
        ) {
            Text(
                text = track.title,
                color = colors.inkPrimary,
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${track.lessons.size} original lessons in exact upstream order",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(modifier = Modifier.height(14.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp),
            ) {
                items(
                    items = track.lessons,
                    key = { it.id },
                ) { lesson ->
                    val idx = lesson.orderIndex
                    if (idx > 0) HorizontalDivider(color = colors.border)
                    val statusLabel = when {
                        idx < track.currentIndex -> "Done"
                        idx == track.currentIndex &&
                            track.completedOnDate == LocalDate.now().toString() -> "Done today"
                        idx == track.currentIndex && track.completedOnDate != null -> "Done"
                        idx == track.currentIndex -> "Current"
                        else -> "Open"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                onOpenLesson(lesson)
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "${idx + 1}. ${lesson.title}",
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                        )
                        Text(
                            text = statusLabel,
                            color = if (idx == track.currentIndex) colors.accent else colors.inkSecondary,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}
