package com.dailysignal.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Today
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dailysignal.app.data.model.SavedItemType
import com.dailysignal.app.domain.ZeroBacklogEngine
import com.dailysignal.app.ui.reader.ReaderScreen
import com.dailysignal.app.ui.screens.LearnScreen
import com.dailysignal.app.ui.screens.SavedScreen
import com.dailysignal.app.ui.screens.SettingsSheet
import com.dailysignal.app.ui.screens.SyllabusSheet
import com.dailysignal.app.ui.screens.TodayScreen
import com.dailysignal.app.ui.theme.DailySignalTheme
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DailySignalApp(viewModel: MainViewModel) {
    val context = LocalContext.current
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val edition by viewModel.edition.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val savedItems by viewModel.savedItems.collectAsStateWithLifecycle()
    val openedIds by viewModel.openedIds.collectAsStateWithLifecycle()
    val todayGoals by viewModel.todayGoals.collectAsStateWithLifecycle()
    val yesterdayGoals by viewModel.yesterdayUnfinishedGoals.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val todayViewMode by viewModel.todayViewMode.collectAsStateWithLifecycle()
    val savedFilter by viewModel.savedFilter.collectAsStateWithLifecycle()
    val activeReader by viewModel.activeReader.collectAsStateWithLifecycle()
    val showSettings by viewModel.showSettings.collectAsStateWithLifecycle()
    val syllabusTrackId by viewModel.syllabusTrackId.collectAsStateWithLifecycle()
    val syncStatusMessage by viewModel.syncStatusMessage.collectAsStateWithLifecycle()
    val isRefreshingToday by viewModel.isRefreshingToday.collectAsStateWithLifecycle()

    val today by viewModel.todayDate.collectAsStateWithLifecycle()
    val savedIds = remember(savedItems) { savedItems.map { it.id }.toSet() }

    DailySignalTheme(themeMode = preferences.themeMode) {
        val colors = DailySignalTheme.colors

        val readerPayload = activeReader
        if (readerPayload != null) {
            BackHandler { viewModel.closeReader() }
            val matchingTrack = readerPayload.trackId?.let { tid ->
                tracks.firstOrNull { it.id == tid }
            }
            val isLessonDoneToday = matchingTrack?.let {
                ZeroBacklogEngine.isCompletedToday(it, today)
            } ?: false

            ReaderScreen(
                payload = readerPayload,
                fontSize = preferences.readerFontSize,
                isSaved = readerPayload.id in savedIds,
                isLessonCompletedToday = isLessonDoneToday,
                onBack = { viewModel.closeReader() },
                onCycleFontSize = { viewModel.cycleReaderFontSize() },
                onToggleSave = { viewModel.toggleSaveFromReader(readerPayload) },
                onOpenOriginalUrl = { url -> openInCustomTab(context, url, colors.surface.toArgb()) },
                onToggleLessonComplete = if (
                    readerPayload.savedType == SavedItemType.LESSON &&
                    matchingTrack != null &&
                    !matchingTrack.isPaused
                ) {
                    { viewModel.toggleTrackLessonComplete(matchingTrack.id) }
                } else {
                    null
                },
                onPreviousLesson = if (
                    readerPayload.savedType == SavedItemType.LESSON &&
                    matchingTrack != null &&
                    matchingTrack.currentIndex > 0
                ) {
                    { viewModel.previousTrackLesson(matchingTrack.id) }
                } else {
                    null
                },
                onNextLesson = if (
                    readerPayload.savedType == SavedItemType.LESSON &&
                    matchingTrack != null &&
                    matchingTrack.currentIndex < matchingTrack.lessons.lastIndex
                ) {
                    { viewModel.advanceTrackLesson(matchingTrack.id) }
                } else {
                    null
                },
            )
            return@DailySignalTheme
        }

        Scaffold(
            containerColor = colors.canvas,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.canvas,
                        titleContentColor = colors.inkPrimary,
                        actionIconContentColor = colors.inkSecondary,
                    ),
                    title = {
                        Text(
                            text = selectedTab.label,
                            style = MaterialTheme.typography.headlineSmall,
                        )
                    },
                    actions = {
                        IconButton(onClick = { viewModel.openSettings() }) {
                            Icon(
                                imageVector = Icons.Outlined.Settings,
                                contentDescription = "Settings",
                            )
                        }
                    },
                )
            },
            bottomBar = {
                // Strict 3-Tab Ceiling (Today, Learn, Saved) — zero unread red badges
                NavigationBar(
                    containerColor = colors.surface,
                    contentColor = colors.inkPrimary,
                ) {
                    AppTab.entries.forEach { tab ->
                        val selected = selectedTab == tab
                        val icon = when (tab) {
                            AppTab.TODAY -> if (selected) Icons.Filled.Today else Icons.Outlined.Today
                            AppTab.LEARN -> if (selected) Icons.AutoMirrored.Filled.MenuBook else Icons.AutoMirrored.Outlined.MenuBook
                            AppTab.SAVED -> if (selected) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder
                        }
                        NavigationBarItem(
                            selected = selected,
                            onClick = { viewModel.selectTab(tab) },
                            icon = { Icon(imageVector = icon, contentDescription = tab.label) },
                            label = { Text(text = tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = colors.accent,
                                selectedTextColor = colors.accent,
                                indicatorColor = colors.accentContainer,
                                unselectedIconColor = colors.inkSecondary,
                                unselectedTextColor = colors.inkSecondary,
                            ),
                        )
                    }
                }
            },
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when (selectedTab) {
                    AppTab.TODAY -> TodayScreen(
                        edition = edition,
                        savedIds = savedIds,
                        openedIds = openedIds,
                        todayGoals = todayGoals,
                        yesterdayUnfinishedGoals = yesterdayGoals,
                        currentBookOverride = preferences.currentBookTitle,
                        viewMode = todayViewMode,
                        onSelectViewMode = { viewModel.setTodayViewMode(it) },
                        isRefreshing = isRefreshingToday,
                        onRefreshToday = { viewModel.refreshTodayWithNewArticles() },
                        onOpenUrl = { url, id ->
                            if (id != null) viewModel.markArticleOpened(id)
                            openInCustomTab(context, url, colors.surface.toArgb())
                        },
                        onShareLink = { title, url -> shareLink(context, title, url) },
                        onToggleSaveArticle = { viewModel.toggleSaveArticle(it) },
                        onToggleSaveQuickRead = { viewModel.toggleSaveQuickRead(it) },
                        onArticleFeedback = { id, fb -> viewModel.setArticleFeedback(id, fb) },
                        onToggleSaveAiPick = { viewModel.toggleSaveAiPick(it) },
                        onAddGoal = { viewModel.addDailyGoal(it) },
                        onToggleGoal = { viewModel.toggleDailyGoal(it) },
                        onDeleteGoal = { viewModel.deleteDailyGoal(it) },
                        onCarryOverYesterdayGoals = { viewModel.carryOverYesterdayGoals() },
                        onDismissYesterdayGoals = { viewModel.dismissYesterdayGoals() },
                        onNavigateToLearn = { viewModel.selectTab(AppTab.LEARN) },
                    )

                    AppTab.LEARN -> LearnScreen(
                        tracks = tracks,
                        today = today,
                        savedIds = savedIds,
                        openedIds = openedIds,
                        onOpenLessonUrl = { _, lesson ->
                            viewModel.markArticleOpened(lesson.id)
                            openInCustomTab(context, lesson.sourceUrl, colors.surface.toArgb())
                        },
                        onShareLesson = { lesson -> shareLink(context, lesson.title, lesson.sourceUrl) },
                        onToggleSaveLesson = { track, lesson ->
                            viewModel.toggleSaveLesson(track, lesson)
                        },
                        onToggleComplete = { trackId -> viewModel.toggleTrackLessonComplete(trackId) },
                        onTogglePause = { trackId -> viewModel.toggleTrackPaused(trackId) },
                        onPrevLesson = { trackId -> viewModel.previousTrackLesson(trackId) },
                        onNextLesson = { trackId -> viewModel.advanceTrackLesson(trackId) },
                        onViewSyllabus = { trackId -> viewModel.openSyllabus(trackId) },
                    )

                    AppTab.SAVED -> SavedScreen(
                        items = savedItems,
                        selectedFilter = savedFilter,
                        onSelectFilter = { viewModel.selectSavedFilter(it) },
                        onOpenSavedItem = { item ->
                            if (!item.verbatimBodyMd.isNullOrBlank()) {
                                viewModel.openSavedInReader(item)
                            } else {
                                openInCustomTab(context, item.canonicalUrl, colors.surface.toArgb())
                            }
                        },
                        onRemoveSavedItem = { id -> viewModel.removeSavedItem(id) },
                    )
                }
            }
        }

        if (showSettings) {
            SettingsSheet(
                preferences = preferences,
                syncStatusMessage = syncStatusMessage,
                onSetThemeMode = { viewModel.setThemeMode(it) },
                onSetFontSize = { viewModel.setReaderFontSize(it) },
                onSaveBookTitle = { viewModel.setCurrentBookTitle(it) },
                onSaveFeedBaseUrl = { viewModel.setFeedBaseUrl(it) },
                onManualRefresh = { viewModel.manualRefresh() },
                onClearCache = { viewModel.clearCacheAndReseed() },
                onDismiss = { viewModel.closeSettings() },
            )
        }

        val activeSyllabusTrack = syllabusTrackId?.let { tid -> tracks.firstOrNull { it.id == tid } }
        if (activeSyllabusTrack != null) {
            SyllabusSheet(
                track = activeSyllabusTrack,
                onOpenLesson = { lesson ->
                    viewModel.markArticleOpened(lesson.id)
                    openInCustomTab(context, lesson.sourceUrl, colors.surface.toArgb())
                },
                onDismiss = { viewModel.closeSyllabus() },
            )
        }
    }
}
