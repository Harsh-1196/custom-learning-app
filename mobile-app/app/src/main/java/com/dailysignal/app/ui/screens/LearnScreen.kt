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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.text.font.FontWeight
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
    onOpenLesson: (LearningTrack, LessonItem) -> Unit,
    onToggleSaveLesson: (LearningTrack, LessonItem) -> Unit,
    onToggleComplete: (String) -> Unit,
    onTogglePause: (String) -> Unit,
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
                    text = "ZERO-BACKLOG TRACKS",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "One original lesson per day",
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
                onOpenLesson = { lesson -> onOpenLesson(track, lesson) },
                onToggleSaveLesson = { lesson -> onToggleSaveLesson(track, lesson) },
                onToggleComplete = { onToggleComplete(track.id) },
                onTogglePause = { onTogglePause(track.id) },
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
    onOpenLesson: (LessonItem) -> Unit,
    onToggleSaveLesson: (LessonItem) -> Unit,
    onToggleComplete: () -> Unit,
    onTogglePause: () -> Unit,
    onNextLesson: () -> Unit,
    onViewSyllabus: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    var menuExpanded by remember { mutableStateOf(false) }

    val lesson = track.lessons.getOrNull(track.currentIndex) ?: return
    val isDoneToday = ZeroBacklogEngine.isCompletedToday(track, today)
    val allDone = ZeroBacklogEngine.isAllLessonsCompleted(track)
    val progress = ZeroBacklogEngine.progressFraction(track)
    val percent = (progress * 100f).roundToInt()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = track.title,
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.titleMedium,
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
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Lesson ${track.currentIndex + 1} of ${track.lessons.size} • $percent%",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Track options",
                        tint = colors.inkSecondary,
                    )
                }
                DropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text(if (track.isPaused) "Resume Track" else "Pause Track") },
                        onClick = {
                            menuExpanded = false
                            onTogglePause()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("View Syllabus") },
                        onClick = {
                            menuExpanded = false
                            onViewSyllabus()
                        },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = colors.accent,
            trackColor = colors.surfaceSubtle,
        )

        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (isDoneToday) colors.successBg else colors.surfaceSubtle)
                .clickable { onOpenLesson(lesson) }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IconButton(
                onClick = onToggleComplete,
                enabled = !track.isPaused,
            ) {
                Icon(
                    imageVector = if (isDoneToday || allDone) {
                        Icons.Filled.CheckCircle
                    } else {
                        Icons.Outlined.Circle
                    },
                    contentDescription = if (isDoneToday) {
                        "Undo today's completion"
                    } else {
                        "Mark lesson complete"
                    },
                    tint = if (isDoneToday || allDone) colors.successInk else colors.accent,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = lesson.title,
                    color = if (isDoneToday) colors.successInk else colors.inkPrimary,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                    ),
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = when {
                        allDone -> "Track complete — all original lessons read"
                        isDoneToday -> "Done for today — Next lesson unlocks tomorrow"
                        track.isPaused -> "Paused • Tap to read anyway"
                        else -> "${lesson.readTimeMin} min read • Original lesson"
                    },
                    color = if (isDoneToday) colors.successInk else colors.inkSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = { onToggleSaveLesson(lesson) }) {
                val isSaved = lesson.id in savedIds
                Icon(
                    imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (isSaved) "Remove bookmark" else "Save lesson",
                    tint = if (isSaved) colors.accent else colors.inkSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        if (!track.isPaused && track.currentIndex < track.lessons.lastIndex) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onNextLesson) {
                    Text(
                        text = "Next in series",
                        color = colors.accent,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier
                            .padding(start = 4.dp)
                            .size(15.dp),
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
                text = "${track.lessons.size} original lessons in sequence",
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
                        else -> "Upcoming"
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${idx + 1}. ${lesson.title}",
                                color = colors.inkPrimary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "${lesson.readTimeMin} min read",
                                color = colors.inkSecondary,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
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
