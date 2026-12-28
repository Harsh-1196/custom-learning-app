package com.dailysignal.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dailysignal.app.DailySignalApplication
import com.dailysignal.app.data.local.SignalRepository
import com.dailysignal.app.data.model.AiPickItem
import com.dailysignal.app.data.model.ArticleItem
import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.DailyGoal
import com.dailysignal.app.data.model.EditionStatus
import com.dailysignal.app.data.model.FeedbackState
import com.dailysignal.app.data.model.LearningTrack
import com.dailysignal.app.data.model.LessonItem
import com.dailysignal.app.data.model.QuickReadItem
import com.dailysignal.app.data.model.ReaderFontSize
import com.dailysignal.app.data.model.ReaderPayload
import com.dailysignal.app.data.model.SavedFilter
import com.dailysignal.app.data.model.SavedItem
import com.dailysignal.app.data.model.SavedItemType
import com.dailysignal.app.data.model.ThemeMode
import com.dailysignal.app.data.model.UserPreferences
import com.dailysignal.app.data.sync.PrefetchScheduler
import com.dailysignal.app.domain.EditionSyncController
import com.dailysignal.app.domain.SyncOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class AppTab(val label: String) {
    TODAY("Today"),
    LEARN("Learn"),
    SAVED("Saved"),
}

enum class TodayViewMode(val label: String) {
    FEED("Feed"),
    REELS("Reels"),
}

class MainViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val app: DailySignalApplication = application as DailySignalApplication
    private val repository: SignalRepository = app.repository
    private val syncController: EditionSyncController = app.syncController

    val edition: StateFlow<DailyEdition?> = repository.edition
    val tracks: StateFlow<List<LearningTrack>> = repository.tracks
    val savedItems: StateFlow<List<SavedItem>> = repository.savedItems
    val preferences: StateFlow<UserPreferences> = repository.preferences
    val openedIds: StateFlow<Set<String>> = repository.openedIds
    val todayGoals: StateFlow<List<DailyGoal>> = repository.todayGoals
    val yesterdayUnfinishedGoals: StateFlow<List<DailyGoal>> =
        repository.yesterdayUnfinishedGoals

    private val _selectedTab = MutableStateFlow(AppTab.TODAY)
    val selectedTab: StateFlow<AppTab> = _selectedTab.asStateFlow()

    private val _todayViewMode = MutableStateFlow(TodayViewMode.FEED)
    val todayViewMode: StateFlow<TodayViewMode> = _todayViewMode.asStateFlow()

    private val _todayDate = MutableStateFlow(LocalDate.now().toString())
    val todayDate: StateFlow<String> = _todayDate.asStateFlow()

    private val _savedFilter = MutableStateFlow(SavedFilter.ALL)
    val savedFilter: StateFlow<SavedFilter> = _savedFilter.asStateFlow()

    private val _activeReader = MutableStateFlow<ReaderPayload?>(null)
    val activeReader: StateFlow<ReaderPayload?> = _activeReader.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _syllabusTrackId = MutableStateFlow<String?>(null)
    val syllabusTrackId: StateFlow<String?> = _syllabusTrackId.asStateFlow()

    private val _syncStatusMessage = MutableStateFlow<String?>(null)
    val syncStatusMessage: StateFlow<String?> = _syncStatusMessage.asStateFlow()

    private val _isRefreshingToday = MutableStateFlow(false)
    val isRefreshingToday: StateFlow<Boolean> = _isRefreshingToday.asStateFlow()

    init {
        viewModelScope.launch {
            val today = LocalDate.now().toString()
            _todayDate.value = today
            repository.initializeIfNeeded(today)
        }
    }

    fun onResume() {
        viewModelScope.launch {
            val today = LocalDate.now().toString()
            _todayDate.value = today
            repository.evaluateDateRollover(today)
        }
    }

    fun selectTab(tab: AppTab) {
        _selectedTab.value = tab
    }

    fun setTodayViewMode(mode: TodayViewMode) {
        _todayViewMode.value = mode
    }

    fun selectSavedFilter(filter: SavedFilter) {
        _savedFilter.value = filter
    }

    fun revealTodayEdition() {
        val current = edition.value
        val today = LocalDate.now().toString()
        _todayDate.value = today
        // Instant Hero Reveal (<10ms local flip, zero blocking spinners) when ready.
        if (current != null &&
            current.status != EditionStatus.PENDING &&
            current.dateKey == today
        ) {
            repository.revealTodayEdition()
            return
        }
        viewModelScope.launch {
            val outcome = syncController.revealOrFetchWithFallback(
                today = today,
                baseUrl = preferences.value.feedBaseUrl,
                timeoutMs = EditionSyncController.LIVE_FALLBACK_TIMEOUT_MS,
            )
            _syncStatusMessage.value = when (outcome) {
                SyncOutcome.SYNCED -> null
                SyncOutcome.OFFLINE_FALLBACK -> "Showing offline edition"
                SyncOutcome.SKIPPED_NO_URL -> null
            }
        }
    }

    fun setArticleFeedback(articleId: String, feedback: FeedbackState) {
        repository.setArticleFeedback(articleId, feedback)
    }

    fun toggleSaveArticle(article: ArticleItem) {
        repository.toggleSaveArticle(article)
    }

    fun toggleSaveQuickRead(item: QuickReadItem) {
        repository.toggleSaveQuickRead(item)
    }

    fun markArticleOpened(id: String) {
        repository.markArticleOpened(id)
    }

    fun toggleSaveAiPick(pick: AiPickItem) {
        repository.toggleSaveAiPick(pick)
    }

    fun toggleSaveLesson(track: LearningTrack, lesson: LessonItem) {
        repository.toggleSaveLesson(track, lesson)
    }

    fun removeSavedItem(id: String) {
        repository.removeSavedItem(id)
    }

    fun openArticleInReader(article: ArticleItem) {
        _activeReader.value = ReaderPayload(
            id = article.id,
            title = article.title,
            authorOrSource = article.author?.let { "$it • ${article.sourceName}" }
                ?: article.sourceName,
            canonicalUrl = article.canonicalUrl,
            verbatimBodyMd = article.verbatimBodyMd,
            readTimeMin = article.readTimeMin,
            takeawayNote = if (article.slot == com.dailysignal.app.data.model.ArticleSlot.STARTUP_PROD) {
                article.takeawayNote
            } else {
                null
            },
            savedType = SavedItemType.ARTICLE,
            subtitle = article.leadExcerpt,
        )
    }

    fun openLessonInReader(track: LearningTrack, lesson: LessonItem) {
        _activeReader.value = ReaderPayload(
            id = lesson.id,
            title = lesson.title,
            authorOrSource = track.title,
            canonicalUrl = lesson.sourceUrl,
            verbatimBodyMd = lesson.verbatimBodyMd,
            readTimeMin = lesson.readTimeMin,
            trackId = track.id,
            lessonId = lesson.id,
            savedType = SavedItemType.LESSON,
            subtitle = track.title,
        )
    }

    fun openSavedInReader(item: SavedItem) {
        val body = item.verbatimBodyMd ?: return
        repository.markSavedItemRead(item.id)
        _activeReader.value = ReaderPayload(
            id = item.id,
            title = item.title,
            authorOrSource = item.sourceName,
            canonicalUrl = item.canonicalUrl,
            verbatimBodyMd = body,
            readTimeMin = item.readTimeMin,
            takeawayNote = item.takeawayNote,
            trackId = item.trackId,
            lessonId = item.lessonId,
            savedType = item.type,
            subtitle = item.subtitle,
        )
    }

    fun closeReader() {
        _activeReader.value = null
    }

    fun toggleSaveFromReader(payload: ReaderPayload) {
        val existing = savedItems.value.any { it.id == payload.id }
        if (existing) {
            removeSavedItem(payload.id)
            return
        }
        when (payload.savedType) {
            SavedItemType.ARTICLE -> {
                val art = edition.value?.articles?.firstOrNull { it.id == payload.id }
                if (art != null) toggleSaveArticle(art)
            }
            SavedItemType.LESSON -> {
                val track = tracks.value.firstOrNull { it.id == payload.trackId }
                val lesson = track?.lessons?.firstOrNull { it.id == payload.lessonId }
                if (track != null && lesson != null) toggleSaveLesson(track, lesson)
            }
            SavedItemType.AI_PICK -> Unit
        }
    }

    fun toggleTrackLessonComplete(trackId: String) {
        val today = LocalDate.now().toString()
        _todayDate.value = today
        repository.toggleTrackLessonComplete(trackId, today)
    }

    fun toggleTrackPaused(trackId: String) {
        repository.toggleTrackPaused(trackId)
    }

    fun advanceTrackLesson(trackId: String) {
        repository.advanceTrackLesson(trackId)
        // If the reader is open for this track, seamlessly load the next lesson!
        val active = _activeReader.value
        if (active?.savedType == SavedItemType.LESSON && active.trackId == trackId) {
            val updated = tracks.value.firstOrNull { it.id == trackId } ?: return
            val nextLesson = updated.lessons.getOrNull(updated.currentIndex) ?: return
            openLessonInReader(updated, nextLesson)
        }
    }

    fun previousTrackLesson(trackId: String) {
        repository.previousTrackLesson(trackId)
        val active = _activeReader.value
        if (active?.savedType == SavedItemType.LESSON && active.trackId == trackId) {
            val updated = tracks.value.firstOrNull { it.id == trackId } ?: return
            val prevLesson = updated.lessons.getOrNull(updated.currentIndex) ?: return
            openLessonInReader(updated, prevLesson)
        }
    }

    fun addDailyGoal(text: String) {
        repository.addDailyGoal(_todayDate.value, text)
    }

    fun toggleDailyGoal(id: String) {
        repository.toggleDailyGoal(id)
    }

    fun updateDailyGoal(id: String, text: String) {
        repository.updateDailyGoal(id, text)
    }

    fun deleteDailyGoal(id: String) {
        repository.deleteDailyGoal(id)
    }

    fun carryOverYesterdayGoals() {
        repository.carryOverYesterdayGoals(_todayDate.value)
    }

    fun dismissYesterdayGoals() {
        repository.dismissYesterdayGoals()
    }

    fun openSyllabus(trackId: String) {
        _syllabusTrackId.value = trackId
    }

    fun closeSyllabus() {
        _syllabusTrackId.value = null
    }

    fun openSettings() {
        _showSettings.value = true
    }

    fun closeSettings() {
        _showSettings.value = false
    }

    fun setThemeMode(mode: ThemeMode) {
        repository.updatePreferences { it.copy(themeMode = mode) }
    }

    fun cycleReaderFontSize() {
        repository.updatePreferences { prefs ->
            val next = when (prefs.readerFontSize) {
                ReaderFontSize.SMALL -> ReaderFontSize.MEDIUM
                ReaderFontSize.MEDIUM -> ReaderFontSize.LARGE
                ReaderFontSize.LARGE -> ReaderFontSize.SMALL
            }
            prefs.copy(readerFontSize = next)
        }
    }

    fun setReaderFontSize(size: ReaderFontSize) {
        repository.updatePreferences { it.copy(readerFontSize = size) }
    }

    fun setCurrentBookTitle(title: String) {
        repository.updatePreferences { it.copy(currentBookTitle = title.trim()) }
    }

    fun setFeedBaseUrl(url: String) {
        val cleaned = url.trim()
        repository.updatePreferences { it.copy(feedBaseUrl = cleaned) }
        if (cleaned.isNotEmpty()) {
            PrefetchScheduler.enqueueImmediatePrefetch(app)
        }
    }

    fun refreshTodayWithNewArticles() {
        if (_isRefreshingToday.value) return
        viewModelScope.launch {
            _isRefreshingToday.value = true
            try {
                // 1) Immediately rotate to the NEXT complete edition (Deep + Quick + Tools +
                //    History + Maker Spark + Book Hook) so every single card refreshes.
                val rotatedLocally = repository.rotateToNextEditionFromPool()
                // 2) Only update the remote pool if GitHub Pages published a newer dateKey —
                //    NEVER overwrite the active rotated edition!
                val outcome = syncController.syncPoolIfNewer(
                    baseUrl = preferences.value.feedBaseUrl,
                    timeoutMs = EditionSyncController.LIVE_FALLBACK_TIMEOUT_MS,
                )
                _syncStatusMessage.value = when {
                    rotatedLocally && outcome == SyncOutcome.SYNCED -> "Refreshed with new reads"
                    rotatedLocally -> "Showing next edition"
                    outcome == SyncOutcome.SYNCED -> "Up to date"
                    else -> "Offline — showing cached reads"
                }
            } finally {
                _isRefreshingToday.value = false
            }
        }
    }

    fun manualRefresh() {
        viewModelScope.launch {
            val today = LocalDate.now().toString()
            _todayDate.value = today
            val outcome = syncController.syncNow(
                baseUrl = preferences.value.feedBaseUrl,
                timeoutMs = EditionSyncController.LIVE_FALLBACK_TIMEOUT_MS,
            )
            repository.evaluateDateRollover(today)
            _syncStatusMessage.value = when (outcome) {
                SyncOutcome.SYNCED -> "Up to date"
                SyncOutcome.OFFLINE_FALLBACK -> "Offline — showing cached edition"
                SyncOutcome.SKIPPED_NO_URL -> "Local edition refreshed"
            }
        }
    }

    fun clearCacheAndReseed() {
        viewModelScope.launch {
            repository.clearCacheAndReseed(LocalDate.now().toString())
            _syncStatusMessage.value = "Cache cleared — showing bundled edition"
            _showSettings.value = false
        }
    }
}
