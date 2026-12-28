package com.dailysignal.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dailysignal.app.data.model.AiPickItem
import com.dailysignal.app.data.model.ArticleItem
import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.DailyGoal
import com.dailysignal.app.data.model.FeedbackState
import com.dailysignal.app.data.model.QuickReadItem
import com.dailysignal.app.ui.TodayViewMode
import com.dailysignal.app.ui.theme.DailySignalTheme
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TodayScreen(
    edition: DailyEdition?,
    savedIds: Set<String>,
    openedIds: Set<String>,
    todayGoals: List<DailyGoal>,
    yesterdayUnfinishedGoals: List<DailyGoal>,
    currentBookOverride: String,
    viewMode: TodayViewMode,
    onSelectViewMode: (TodayViewMode) -> Unit,
    isRefreshing: Boolean,
    onRefreshToday: () -> Unit,
    onOpenUrl: (String, String?) -> Unit,
    onShareLink: (String, String) -> Unit,
    onToggleSaveArticle: (ArticleItem) -> Unit,
    onToggleSaveQuickRead: (QuickReadItem) -> Unit,
    onArticleFeedback: (String, FeedbackState) -> Unit,
    onToggleSaveAiPick: (AiPickItem) -> Unit,
    onAddGoal: (String) -> Unit,
    onToggleGoal: (String) -> Unit,
    onDeleteGoal: (String) -> Unit,
    onCarryOverYesterdayGoals: () -> Unit,
    onDismissYesterdayGoals: () -> Unit,
    onNavigateToLearn: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    if (edition == null) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "Loading today's links...",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    val greeting = remember {
        when (LocalTime.now().hour) {
            in 5..11 -> "Good morning"
            in 12..16 -> "Good afternoon"
            else -> "Good evening"
        }
    }
    val formattedDate = remember(edition.dateKey) {
        runCatching {
            LocalDate.parse(edition.dateKey)
                .format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
        }.getOrDefault(edition.dateKey)
    }

    // Shared sleek header bar with Feed | Reels toggle + Refresh button
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.surfaceSubtle)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TodayViewMode.entries.forEach { mode ->
                    val selected = viewMode == mode
                    Surface(
                        onClick = { onSelectViewMode(mode) },
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) colors.surface else Color.Transparent,
                    ) {
                        Text(
                            text = mode.label,
                            color = if (selected) colors.inkPrimary else colors.inkSecondary,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            val haptics = LocalHapticFeedback.current
            Surface(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onRefreshToday()
                },
                enabled = !isRefreshing,
                shape = RoundedCornerShape(999.dp),
                color = colors.surface,
                modifier = Modifier.border(1.dp, colors.border, RoundedCornerShape(999.dp)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    if (isRefreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh Today",
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Text(
                        text = if (isRefreshing) "Refreshing" else "Refresh",
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
        }

        if (viewMode == TodayViewMode.REELS) {
            TodayReelsView(
                edition = edition,
                savedIds = savedIds,
                openedIds = openedIds,
                currentBookOverride = currentBookOverride,
                onOpenUrl = onOpenUrl,
                onShareLink = onShareLink,
                onToggleSaveArticle = onToggleSaveArticle,
                onToggleSaveQuickRead = onToggleSaveQuickRead,
                onArticleFeedback = onArticleFeedback,
                onRefreshNewDeck = onRefreshToday,
                onNavigateToLearn = onNavigateToLearn,
            )
            return@Column
        }

    // Direct-to-Feed: zero pre-reveal Hero gate! Opens straight into today's finite drop.
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "today_greeting") {
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                Text(
                    text = formattedDate.uppercase(Locale.getDefault()),
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = greeting,
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val quickLabel = if (edition.quickReads.isNotEmpty()) {
                    "${edition.quickReads.size} quick (<7m) • ${edition.articles.size} deep (≤15m)"
                } else {
                    "${edition.articles.size} deep reads (≤15m)"
                }
                Text(
                    text = quickLabel,
                    color = colors.accent,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        // Section 1: Today's Intentions (Customizable 1-3 daily goals — Option C Hybrid)
        item(key = "today_intentions") {
            DailyIntentionsCard(
                goals = todayGoals,
                yesterdayUnfinished = yesterdayUnfinishedGoals,
                suggestions = listOf(
                    edition.dsaAnchor,
                    edition.exerciseCue,
                    "Read 1 Learn lesson end-to-end",
                ),
                onAddGoal = onAddGoal,
                onToggleGoal = onToggleGoal,
                onDeleteGoal = onDeleteGoal,
                onCarryOver = onCarryOverYesterdayGoals,
                onDismissCarryOver = onDismissYesterdayGoals,
            )
        }

        // Section 2: Quick Reads (< 7 min) — identical card layout to Deep Reads
        if (edition.quickReads.isNotEmpty()) {
            item(key = "quick_reads_header") {
                Text(
                    text = "QUICK READS • UNDER 7 MIN",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            items(
                items = edition.quickReads,
                key = { it.id },
            ) { quick ->
                QuickReadCard(
                    item = quick,
                    isSaved = quick.id in savedIds,
                    isOpened = quick.id in openedIds,
                    onClick = { onOpenUrl(quick.canonicalUrl, quick.id) },
                    onShare = { onShareLink(quick.title, quick.canonicalUrl) },
                    onToggleSave = { onToggleSaveQuickRead(quick) },
                )
            }
        }

        // Section 3: Deep Reads (<= 15 min max)
        item(key = "deep_reads_header") {
            Text(
                text = "DEEP READS • ≤ 15 MIN EACH",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }

        items(
            items = edition.articles,
            key = { it.id },
        ) { article ->
            ArticleCard(
                article = article,
                isSaved = article.id in savedIds,
                isOpened = article.id in openedIds,
                onClick = { onOpenUrl(article.canonicalUrl, article.id) },
                onShare = { onShareLink(article.title, article.canonicalUrl) },
                onToggleSave = { onToggleSaveArticle(article) },
                onFeedback = { fb -> onArticleFeedback(article.id, fb) },
            )
        }

        // Section 4: Shipped Tools & Repos (Builder-First Radar)
        if (edition.aiPicks.isNotEmpty()) {
            item(key = "shipped_tools_group") {
                ShippedToolsCard(
                    picks = edition.aiPicks,
                    savedIds = savedIds,
                    openedIds = openedIds,
                    onOpenUrl = { p -> onOpenUrl(p.canonicalUrl, p.id) },
                    onShare = { p -> onShareLink(p.title, p.canonicalUrl) },
                    onToggleSave = onToggleSaveAiPick,
                )
            }
        }

        item(key = "history_highlight") {
            val h = edition.historyHighlight
            CompactInfoCard(
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.HistoryEdu,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = "ON THIS DAY • ${h.year}",
                title = h.title,
                body = h.narrative,
            )
        }

        edition.makerSpark?.let { spark ->
            item(key = "maker_spark") {
                CompactInfoCard(
                    icon = {
                        Icon(
                            imageVector = Icons.Outlined.Memory,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    label = "MAKER SPARK • ${spark.platform.uppercase(Locale.getDefault())} • ${spark.difficulty.uppercase(Locale.getDefault())}",
                    title = spark.title,
                    body = spark.idea,
                )
            }
        }

        item(key = "book_hook") {
            val book = edition.bookHook
            val displayedBook = if (currentBookOverride.isNotBlank()) {
                currentBookOverride
            } else {
                "${book.bookTitle} — ${book.author}"
            }
            CompactInfoCard(
                icon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = "BOOK HOOK OF THE DAY",
                title = displayedBook,
                body = book.hook,
            )
        }

        // Finite Endcap
        item(key = "caught_up_endcap") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.accentContainer)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "You're all caught up for today",
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "No endless scroll. Close the app or continue a Learn track.",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Button(
                    onClick = onNavigateToLearn,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.accentOn,
                    ),
                ) {
                    Text(text = "Go to Learn", style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }
    }
}

@Composable
private fun DailyIntentionsCard(
    goals: List<DailyGoal>,
    yesterdayUnfinished: List<DailyGoal>,
    suggestions: List<String>,
    onAddGoal: (String) -> Unit,
    onToggleGoal: (String) -> Unit,
    onDeleteGoal: (String) -> Unit,
    onCarryOver: () -> Unit,
    onDismissCarryOver: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    val haptics = LocalHapticFeedback.current
    var showAddInput by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    var suggestionIdx by remember { mutableStateOf(0) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "TODAY'S INTENTIONS (${goals.size}/3)",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (goals.size < 3) {
                    IconButton(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            val suggestion = suggestions[suggestionIdx % suggestions.size]
                            suggestionIdx++
                            onAddGoal(suggestion)
                        },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.AutoAwesome,
                            contentDescription = "Suggest a goal",
                            tint = colors.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(
                        onClick = { showAddInput = !showAddInput },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add custom goal",
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        if (yesterdayUnfinished.isNotEmpty() && goals.size < 3) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceSubtle)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "${yesterdayUnfinished.size} left from yesterday",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.bodySmall,
                )
                Row {
                    TextButton(onClick = onCarryOver) {
                        Text("Carry over", color = colors.accent, style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = onDismissCarryOver, modifier = Modifier.size(28.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Dismiss",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (goals.isEmpty() && !showAddInput) {
            Text(
                text = "Tap + to write your 1–3 goals for today, or ✨ for a suggestion.",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        goals.forEach { goal ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (goal.isDone) colors.successBg else colors.surfaceSubtle)
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleGoal(goal.id)
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (goal.isDone) Icons.Filled.CheckCircle else Icons.Outlined.Circle,
                    contentDescription = null,
                    tint = if (goal.isDone) colors.successInk else colors.accent,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = goal.text,
                    color = if (goal.isDone) colors.successInk else colors.inkPrimary,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        textDecoration = if (goal.isDone) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = { onDeleteGoal(goal.id) },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "Remove goal",
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (showAddInput && goals.size < 3) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = draftText,
                    onValueChange = { draftText = it },
                    placeholder = { Text("e.g., Solve 2 sliding window problems") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (draftText.isNotBlank()) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onAddGoal(draftText)
                            draftText = ""
                            showAddInput = false
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.accent,
                        contentColor = colors.accentOn,
                    ),
                ) {
                    Text("Add")
                }
            }
        }
    }
}

@Composable
private fun QuickReadCard(
    item: QuickReadItem,
    isSaved: Boolean,
    isOpened: Boolean,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onToggleSave: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    val haptics = LocalHapticFeedback.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isOpened) 0.78f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SlotPill(
                label = "Quick Read",
                background = colors.accentContainer,
                ink = colors.accent,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isOpened) {
                    Text(
                        text = "Opened ✓",
                        color = colors.accent,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Text(
                    text = "${item.readTimeMin} min",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (!item.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = item.imageUrl,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceSubtle),
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        Text(
            text = item.title,
            color = colors.inkPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = item.author?.let { "$it • ${item.sourceName}" } ?: item.sourceName,
            color = colors.inkSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = item.leadExcerpt,
            color = colors.inkPrimary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
        )
        Spacer(modifier = Modifier.height(10.dp))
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
                IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share link",
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(onClick = onToggleSave, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isSaved) "Remove bookmark" else "Save",
                        tint = if (isSaved) colors.accent else colors.inkSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ArticleCard(
    article: ArticleItem,
    isSaved: Boolean,
    isOpened: Boolean,
    onClick: () -> Unit,
    onShare: () -> Unit,
    onToggleSave: () -> Unit,
    onFeedback: (FeedbackState) -> Unit,
) {
    val colors = DailySignalTheme.colors
    val haptics = LocalHapticFeedback.current
    val (pillLabel, pillBg, pillInk) = when (article.slot) {
        ArticleSlot.TECH_HISTORY -> Triple("Tech History", colors.slotTechBg, colors.slotTechInk)
        ArticleSlot.AI_ENG -> Triple("AI & Engineering", colors.slotAiBg, colors.slotAiInk)
        ArticleSlot.STARTUP_PROD -> Triple(
            "Startup & Productivity",
            colors.slotStartupBg,
            colors.slotStartupInk,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isOpened) 0.78f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SlotPill(label = pillLabel, background = pillBg, ink = pillInk)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (isOpened) {
                    Text(
                        text = "Opened ✓",
                        color = colors.accent,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Text(
                    text = "${article.readTimeMin} min",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (!article.imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = article.imageUrl,
                contentDescription = article.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surfaceSubtle),
            )
            Spacer(modifier = Modifier.height(10.dp))
        }
        Text(
            text = article.title,
            color = colors.inkPrimary,
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = article.author?.let { "$it • ${article.sourceName}" } ?: article.sourceName,
            color = colors.inkSecondary,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = article.leadExcerpt,
            color = colors.inkPrimary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 3,
        )

        if (article.slot == ArticleSlot.STARTUP_PROD && !article.takeawayNote.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surfaceSubtle)
                    .padding(10.dp),
            ) {
                Text(
                    text = "1-LINE TAKEAWAY",
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Text(
                    text = article.takeawayNote,
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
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
                IconButton(onClick = { onFeedback(FeedbackState.UP) }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (article.feedback == FeedbackState.UP) {
                            Icons.Filled.ThumbUp
                        } else {
                            Icons.Outlined.ThumbUp
                        },
                        contentDescription = "Helpful",
                        tint = if (article.feedback == FeedbackState.UP) colors.accent else colors.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(onClick = { onFeedback(FeedbackState.DOWN) }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (article.feedback == FeedbackState.DOWN) {
                            Icons.Filled.ThumbDown
                        } else {
                            Icons.Outlined.ThumbDown
                        },
                        contentDescription = "Less like this",
                        tint = if (article.feedback == FeedbackState.DOWN) colors.inkPrimary else colors.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(onClick = onShare, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = "Share link",
                        tint = colors.inkSecondary,
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(onClick = onToggleSave, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isSaved) "Remove bookmark" else "Save",
                        tint = if (isSaved) colors.accent else colors.inkSecondary,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ShippedToolsCard(
    picks: List<AiPickItem>,
    savedIds: Set<String>,
    openedIds: Set<String>,
    onOpenUrl: (AiPickItem) -> Unit,
    onShare: (AiPickItem) -> Unit,
    onToggleSave: (AiPickItem) -> Unit,
) {
    val colors = DailySignalTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "SHIPPED TOOLS & REPOS",
            color = colors.inkSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        picks.forEachIndexed { index, pick ->
            if (index > 0) HorizontalDivider(color = colors.border)
            val isOpened = pick.id in openedIds
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isOpened) 0.72f else 1f)
                    .clickable { onOpenUrl(pick) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pick.title,
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${pick.whatItIs} ${pick.whyItMatters}",
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row {
                    IconButton(onClick = { onShare(pick) }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = Icons.Outlined.Share,
                            contentDescription = "Share link",
                            tint = colors.inkSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(onClick = { onToggleSave(pick) }, modifier = Modifier.size(34.dp)) {
                        val isSaved = pick.id in savedIds
                        Icon(
                            imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = if (isSaved) "Remove" else "Save",
                            tint = if (isSaved) colors.accent else colors.inkSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactInfoCard(
    icon: @Composable () -> Unit,
    label: String,
    title: String,
    body: String,
) {
    val colors = DailySignalTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .padding(16.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            icon()
            Text(
                text = label,
                color = colors.inkSecondary,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = title,
            color = colors.inkPrimary,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = body,
            color = colors.inkSecondary,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun SlotPill(
    label: String,
    background: Color,
    ink: Color,
) {
    Text(
        text = label,
        color = ink,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
