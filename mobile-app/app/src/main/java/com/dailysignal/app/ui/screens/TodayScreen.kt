package com.dailysignal.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.DirectionsRun
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HistoryEdu
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dailysignal.app.data.model.AiPickItem
import com.dailysignal.app.data.model.ArticleItem
import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.FeedbackState
import com.dailysignal.app.ui.theme.DailySignalTheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun TodayScreen(
    edition: DailyEdition?,
    savedIds: Set<String>,
    currentBookOverride: String,
    onRevealClick: () -> Unit,
    onOpenArticle: (ArticleItem) -> Unit,
    onToggleSaveArticle: (ArticleItem) -> Unit,
    onArticleFeedback: (String, FeedbackState) -> Unit,
    onOpenAiPickUrl: (String) -> Unit,
    onToggleSaveAiPick: (AiPickItem) -> Unit,
    onNavigateToLearn: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    if (edition == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.canvas),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Preparing today's drop...",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        return
    }

    AnimatedContent(
        targetState = edition.isRevealed,
        transitionSpec = {
            fadeIn(animationSpec = tween(220)) togetherWith fadeOut(animationSpec = tween(140))
        },
        label = "today_reveal_transition",
    ) { isRevealed ->
        if (!isRevealed) {
            TodayPreReveal(
                edition = edition,
                onRevealClick = onRevealClick,
            )
        } else {
            TodayRevealedFeed(
                edition = edition,
                savedIds = savedIds,
                currentBookOverride = currentBookOverride,
                onOpenArticle = onOpenArticle,
                onToggleSaveArticle = onToggleSaveArticle,
                onArticleFeedback = onArticleFeedback,
                onOpenAiPickUrl = onOpenAiPickUrl,
                onToggleSaveAiPick = onToggleSaveAiPick,
                onNavigateToLearn = onNavigateToLearn,
            )
        }
    }
}

@Composable
private fun TodayPreReveal(
    edition: DailyEdition,
    onRevealClick: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    val formattedDate = remember(edition.dateKey) {
        runCatching {
            LocalDate.parse(edition.dateKey)
                .format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
        }.getOrDefault(edition.dateKey)
    }
    val totalMin = remember(edition.articles) { edition.articles.sumOf { it.readTimeMin } }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas)
            .padding(horizontal = 24.dp, vertical = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(top = 48.dp),
        ) {
            Text(
                text = formattedDate.uppercase(Locale.getDefault()),
                color = colors.inkSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "One calm drop.\nZero rabbit holes.",
                color = colors.inkPrimary,
                style = MaterialTheme.typography.displaySmall,
            )
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.accentContainer)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accent),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Ready • ${edition.articles.size} original reads (~$totalMin min)",
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }

        // Mid-sized tactile Hero Icon Button anchored on the lower-right corner (locked spec)
        Surface(
            onClick = onRevealClick,
            shape = RoundedCornerShape(20.dp),
            color = colors.accent,
            shadowElevation = 6.dp,
            tonalElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = colors.accentOn,
                    modifier = Modifier.size(22.dp),
                )
                Text(
                    text = "Open Today's Drop",
                    color = colors.accentOn,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                )
            }
        }
    }
}

@Composable
private fun TodayRevealedFeed(
    edition: DailyEdition,
    savedIds: Set<String>,
    currentBookOverride: String,
    onOpenArticle: (ArticleItem) -> Unit,
    onToggleSaveArticle: (ArticleItem) -> Unit,
    onArticleFeedback: (String, FeedbackState) -> Unit,
    onOpenAiPickUrl: (String) -> Unit,
    onToggleSaveAiPick: (AiPickItem) -> Unit,
    onNavigateToLearn: () -> Unit,
) {
    val colors = DailySignalTheme.colors
    val formattedDate = remember(edition.dateKey) {
        runCatching {
            LocalDate.parse(edition.dateKey)
                .format(DateTimeFormatter.ofPattern("EEEE, MMM d", Locale.getDefault()))
        }.getOrDefault(edition.dateKey)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                Text(
                    text = formattedDate.uppercase(Locale.getDefault()),
                    color = colors.inkSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "Today's 3 Original Reads",
                    color = colors.inkPrimary,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        items(
            items = edition.articles,
            key = { it.id },
        ) { article ->
            ArticleCard(
                article = article,
                isSaved = article.id in savedIds,
                onClick = { onOpenArticle(article) },
                onToggleSave = { onToggleSaveArticle(article) },
                onFeedback = { fb -> onArticleFeedback(article.id, fb) },
            )
        }

        if (edition.aiPicks.isNotEmpty()) {
            item(key = "ai_picks_group") {
                AiPicksGroupCard(
                    picks = edition.aiPicks,
                    savedIds = savedIds,
                    onOpenUrl = onOpenAiPickUrl,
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

        item(key = "daily_focus_strip") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.border, RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Code,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Column {
                        Text(
                            text = "DSA / COLLEGE ANCHOR",
                            color = colors.inkSecondary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            text = edition.dsaAnchor,
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                HorizontalDivider(color = colors.border)
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.DirectionsRun,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Column {
                        Text(
                            text = "MOVEMENT CUE",
                            color = colors.inkSecondary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                        Text(
                            text = edition.exerciseCue,
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }

        // Non-negotiable Finite Finish Endcap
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
                    text = "No endless scroll. Close the app or knock out one Learn lesson.",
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
                    Text(
                        text = "Go to Learn",
                        style = MaterialTheme.typography.titleSmall,
                    )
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

@Composable
private fun ArticleCard(
    article: ArticleItem,
    isSaved: Boolean,
    onClick: () -> Unit,
    onToggleSave: () -> Unit,
    onFeedback: (FeedbackState) -> Unit,
) {
    val colors = DailySignalTheme.colors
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
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surface)
            .border(1.dp, colors.border, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SlotPill(label = pillLabel, background = pillBg, ink = pillInk)
            Text(
                text = "${article.readTimeMin} min read",
                color = colors.inkSecondary,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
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
            horizontalArrangement = Arrangement.End,
        ) {
            IconButton(onClick = { onFeedback(FeedbackState.UP) }) {
                Icon(
                    imageVector = if (article.feedback == FeedbackState.UP) {
                        Icons.Filled.ThumbUp
                    } else {
                        Icons.Outlined.ThumbUp
                    },
                    contentDescription = "Helpful",
                    tint = if (article.feedback == FeedbackState.UP) {
                        colors.accent
                    } else {
                        colors.inkSecondary
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = { onFeedback(FeedbackState.DOWN) }) {
                Icon(
                    imageVector = if (article.feedback == FeedbackState.DOWN) {
                        Icons.Filled.ThumbDown
                    } else {
                        Icons.Outlined.ThumbDown
                    },
                    contentDescription = "Less like this",
                    tint = if (article.feedback == FeedbackState.DOWN) {
                        colors.inkPrimary
                    } else {
                        colors.inkSecondary
                    },
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onToggleSave) {
                Icon(
                    imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (isSaved) "Remove bookmark" else "Save",
                    tint = if (isSaved) colors.accent else colors.inkSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun AiPicksGroupCard(
    picks: List<AiPickItem>,
    savedIds: Set<String>,
    onOpenUrl: (String) -> Unit,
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
            text = "BUILDER-FIRST AI PICKS",
            color = colors.inkSecondary,
            style = MaterialTheme.typography.labelSmall,
        )
        picks.forEachIndexed { index, pick ->
            if (index > 0) HorizontalDivider(color = colors.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenUrl(pick.canonicalUrl) },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pick.title,
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${pick.whatItIs} ${pick.whyItMatters}",
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = { onToggleSave(pick) }) {
                    val isSaved = pick.id in savedIds
                    Icon(
                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                        contentDescription = if (isSaved) "Remove AI Pick" else "Save AI Pick",
                        tint = if (isSaved) colors.accent else colors.inkSecondary,
                        modifier = Modifier.size(18.dp),
                    )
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
