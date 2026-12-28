package com.dailysignal.app.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.dailysignal.app.data.model.ArticleItem
import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.FeedbackState
import com.dailysignal.app.data.model.QuickReadItem
import com.dailysignal.app.ui.theme.DailySignalTheme
import kotlinx.coroutines.launch

private sealed interface ReelSlide {
    data class DeepRead(val article: ArticleItem) : ReelSlide
    data class QuickRead(val item: QuickReadItem) : ReelSlide
    data class History(val year: Int, val title: String, val body: String, val url: String?, val imageUrl: String?) : ReelSlide
    data class Spark(val platform: String, val title: String, val body: String, val url: String?) : ReelSlide
    data class Book(val title: String, val body: String) : ReelSlide
    data object Endcap : ReelSlide
}

/**
 * Wikipedia Beta-inspired vertical snap-scrolling article reel deck.
 * Strictly finite: terminates cleanly on the "You're all caught up" slide.
 */
@Composable
fun TodayReelsView(
    edition: DailyEdition,
    savedIds: Set<String>,
    openedIds: Set<String>,
    currentBookOverride: String,
    onOpenUrl: (String, String?) -> Unit,
    onShareLink: (String, String) -> Unit,
    onToggleSaveArticle: (ArticleItem) -> Unit,
    onToggleSaveQuickRead: (QuickReadItem) -> Unit,
    onArticleFeedback: (String, FeedbackState) -> Unit,
    onRefreshNewDeck: () -> Unit,
    onNavigateToLearn: () -> Unit,
) {
    val slides = remember(edition, currentBookOverride) {
        buildList {
            edition.articles.forEach { add(ReelSlide.DeepRead(it)) }
            edition.quickReads.forEach { add(ReelSlide.QuickRead(it)) }
            add(
                ReelSlide.History(
                    year = edition.historyHighlight.year,
                    title = edition.historyHighlight.title,
                    body = edition.historyHighlight.narrative,
                    url = edition.historyHighlight.sourceUrl,
                    imageUrl = edition.historyHighlight.imageUrl,
                ),
            )
            edition.makerSpark?.let {
                add(ReelSlide.Spark(it.platform, it.title, it.idea, it.referenceUrl))
            }
            val displayedBook = if (currentBookOverride.isNotBlank()) {
                currentBookOverride
            } else {
                "${edition.bookHook.bookTitle} — ${edition.bookHook.author}"
            }
            add(ReelSlide.Book(displayedBook, edition.bookHook.hook))
            add(ReelSlide.Endcap)
        }
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    val colors = DailySignalTheme.colors
    val haptics = LocalHapticFeedback.current

    VerticalPager(
        state = pagerState,
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvas),
    ) { page ->
        val slide = slides[page]
        val contentCount = (slides.size - 1).coerceAtLeast(1)

        if (slide is ReelSlide.Endcap) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.canvas)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(colors.accentContainer)
                        .border(1.dp, colors.border, RoundedCornerShape(24.dp))
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "You're all caught up",
                        color = colors.inkPrimary,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Want another set of reads? Load the next fresh deck or continue a Learn track.",
                        color = colors.inkSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Button(
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onRefreshNewDeck()
                            scope.launch { pagerState.scrollToPage(0) }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.accent,
                            contentColor = colors.accentOn,
                        ),
                    ) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Refresh New Deck")
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onNavigateToLearn,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Go to Learn", color = colors.inkPrimary)
                        Spacer(modifier = Modifier.width(6.dp))
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            tint = colors.inkPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
            return@VerticalPager
        }

        val (pillLabel, pillBg, pillInk, headline, subtitle, excerpt, imageUrl, targetUrl, targetId, takeaway) =
            when (slide) {
                is ReelSlide.DeepRead -> {
                    val a = slide.article
                    val (l, bg, ink) = when (a.slot) {
                        ArticleSlot.TECH_HISTORY -> Triple("Tech History", colors.slotTechBg, colors.slotTechInk)
                        ArticleSlot.AI_ENG -> Triple("AI & Engineering", colors.slotAiBg, colors.slotAiInk)
                        ArticleSlot.STARTUP_PROD -> Triple("Startup & Productivity", colors.slotStartupBg, colors.slotStartupInk)
                    }
                    ReelMeta(
                        label = "$l • ${a.readTimeMin} min",
                        bg = bg,
                        ink = ink,
                        title = a.title,
                        subtitle = a.author?.let { "$it • ${a.sourceName}" } ?: a.sourceName,
                        body = a.leadExcerpt,
                        imageUrl = a.imageUrl,
                        url = a.canonicalUrl,
                        id = a.id,
                        takeaway = if (a.slot == ArticleSlot.STARTUP_PROD) a.takeawayNote else null,
                    )
                }
                is ReelSlide.QuickRead -> {
                    val q = slide.item
                    ReelMeta(
                        label = "Quick Read • ${q.readTimeMin} min",
                        bg = colors.accentContainer,
                        ink = colors.accent,
                        title = q.title,
                        subtitle = q.author?.let { "$it • ${q.sourceName}" } ?: q.sourceName,
                        body = q.leadExcerpt,
                        imageUrl = q.imageUrl,
                        url = q.canonicalUrl,
                        id = q.id,
                        takeaway = null,
                    )
                }
                is ReelSlide.History -> ReelMeta(
                    label = "On This Day • ${slide.year}",
                    bg = colors.slotTechBg,
                    ink = colors.slotTechInk,
                    title = slide.title,
                    subtitle = "Tech & World History",
                    body = slide.body,
                    imageUrl = slide.imageUrl,
                    url = slide.url,
                    id = null,
                    takeaway = null,
                )
                is ReelSlide.Spark -> ReelMeta(
                    label = "Maker Spark • ${slide.platform}",
                    bg = colors.slotAiBg,
                    ink = colors.slotAiInk,
                    title = slide.title,
                    subtitle = "Weekend Hardware Idea",
                    body = slide.body,
                    imageUrl = null,
                    url = slide.url,
                    id = null,
                    takeaway = null,
                )
                is ReelSlide.Book -> ReelMeta(
                    label = "Book Hook",
                    bg = colors.slotStartupBg,
                    ink = colors.slotStartupInk,
                    title = slide.title,
                    subtitle = "Daily Reading Note",
                    body = slide.body,
                    imageUrl = null,
                    url = null,
                    id = null,
                    takeaway = null,
                )
                ReelSlide.Endcap -> return@VerticalPager
            }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 10.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(colors.surface)
                .border(1.dp, colors.border, RoundedCornerShape(24.dp)),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Hero image band (Wikipedia Beta style) with graceful semantic gradient fallback
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.46f)
                        .background(
                            Brush.verticalGradient(
                                listOf(pillBg, colors.surfaceSubtle),
                            ),
                        ),
                ) {
                    if (!imageUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = imageUrl,
                            contentDescription = headline,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                            .align(Alignment.TopStart),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = pillLabel,
                            color = pillInk,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(pillBg.copy(alpha = 0.94f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                        Text(
                            text = "${page + 1} / $contentCount",
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.surface.copy(alpha = 0.88f))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                    if (targetId != null && targetId in openedIds) {
                        Text(
                            text = "Opened ✓",
                            color = colors.accentOn,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.accent.copy(alpha = 0.9f))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }

                // Editorial body band
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.54f)
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = headline,
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.headlineSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            maxLines = 3,
                        )
                        Text(
                            text = subtitle,
                            color = colors.inkSecondary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            text = excerpt,
                            color = colors.inkPrimary,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 5,
                        )
                        if (!takeaway.isNullOrBlank()) {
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
                                    text = takeaway,
                                    color = colors.inkPrimary,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }

                    // Bottom action bar + subtle swipe cue
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (targetUrl != null) {
                                Button(
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onOpenUrl(targetUrl, targetId)
                                    },
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.accent,
                                        contentColor = colors.accentOn,
                                    ),
                                ) {
                                    Icon(
                                        Icons.Outlined.OpenInBrowser,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Read Original", style = MaterialTheme.typography.labelMedium)
                                }
                            } else {
                                Spacer(modifier = Modifier.width(1.dp))
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (slide is ReelSlide.DeepRead) {
                                    IconButton(onClick = { onArticleFeedback(slide.article.id, FeedbackState.UP) }) {
                                        Icon(
                                            imageVector = if (slide.article.feedback == FeedbackState.UP) {
                                                Icons.Filled.ThumbUp
                                            } else {
                                                Icons.Outlined.ThumbUp
                                            },
                                            contentDescription = "Helpful",
                                            tint = if (slide.article.feedback == FeedbackState.UP) {
                                                colors.accent
                                            } else {
                                                colors.inkSecondary
                                            },
                                        )
                                    }
                                }
                                if (targetUrl != null) {
                                    IconButton(onClick = { onShareLink(headline, targetUrl) }) {
                                        Icon(
                                            Icons.Outlined.Share,
                                            contentDescription = "Share",
                                            tint = colors.inkSecondary,
                                        )
                                    }
                                }
                                if (slide is ReelSlide.DeepRead || slide is ReelSlide.QuickRead) {
                                    val saved = targetId != null && targetId in savedIds
                                    IconButton(
                                        onClick = {
                                            when (slide) {
                                                is ReelSlide.DeepRead -> onToggleSaveArticle(slide.article)
                                                is ReelSlide.QuickRead -> onToggleSaveQuickRead(slide.item)
                                                else -> Unit
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (saved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                            contentDescription = "Bookmark",
                                            tint = if (saved) colors.accent else colors.inkSecondary,
                                        )
                                    }
                                }
                            }
                        }

                        if (page == 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.KeyboardArrowUp,
                                    contentDescription = null,
                                    tint = colors.inkSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    text = "Swipe up for next story",
                                    color = colors.inkSecondary,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class ReelMeta(
    val label: String,
    val bg: Color,
    val ink: Color,
    val title: String,
    val subtitle: String,
    val body: String,
    val imageUrl: String?,
    val url: String?,
    val id: String?,
    val takeaway: String?,
)
