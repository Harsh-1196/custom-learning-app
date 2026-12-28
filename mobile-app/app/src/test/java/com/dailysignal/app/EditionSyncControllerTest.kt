package com.dailysignal.app

import com.dailysignal.app.data.local.SignalRepository
import com.dailysignal.app.data.model.AiPickItem
import com.dailysignal.app.data.model.ArticleItem
import com.dailysignal.app.data.model.ArticleSlot
import com.dailysignal.app.data.model.BookHook
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.EditionStatus
import com.dailysignal.app.data.model.FeedbackState
import com.dailysignal.app.data.model.HistoryHighlight
import com.dailysignal.app.data.model.LearningTrack
import com.dailysignal.app.data.model.LessonItem
import com.dailysignal.app.data.model.SavedItem
import com.dailysignal.app.data.model.SyllabusBundle
import com.dailysignal.app.data.model.UserPreferences
import com.dailysignal.app.data.remote.FeedFetcher
import com.dailysignal.app.domain.EditionSyncController
import com.dailysignal.app.domain.SyncOutcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class EditionSyncControllerTest {

    private class FakeSignalRepository(
        initialEdition: DailyEdition?,
    ) : SignalRepository {
        private val _edition = MutableStateFlow(initialEdition)
        override val edition: StateFlow<DailyEdition?> = _edition.asStateFlow()

        private val _tracks = MutableStateFlow<List<LearningTrack>>(emptyList())
        override val tracks: StateFlow<List<LearningTrack>> = _tracks.asStateFlow()

        private val _saved = MutableStateFlow<List<SavedItem>>(emptyList())
        override val savedItems: StateFlow<List<SavedItem>> = _saved.asStateFlow()

        private val _prefs = MutableStateFlow(UserPreferences())
        override val preferences: StateFlow<UserPreferences> = _prefs.asStateFlow()

        private val _opened = MutableStateFlow<Set<String>>(emptySet())
        override val openedIds: StateFlow<Set<String>> = _opened.asStateFlow()

        private val _goals = MutableStateFlow<List<com.dailysignal.app.data.model.DailyGoal>>(emptyList())
        override val todayGoals: StateFlow<List<com.dailysignal.app.data.model.DailyGoal>> = _goals.asStateFlow()

        private val _yesterdayGoals = MutableStateFlow<List<com.dailysignal.app.data.model.DailyGoal>>(emptyList())
        override val yesterdayUnfinishedGoals: StateFlow<List<com.dailysignal.app.data.model.DailyGoal>> =
            _yesterdayGoals.asStateFlow()

        override suspend fun initializeIfNeeded(today: String) = Unit
        override suspend fun evaluateDateRollover(today: String) = Unit
        override fun revealTodayEdition() {
            _edition.value = _edition.value?.copy(isRevealed = true)
        }
        override fun markArticleOpened(id: String) {
            _opened.value = _opened.value + id
        }
        override fun setArticleFeedback(articleId: String, feedback: FeedbackState) = Unit
        override fun toggleSaveArticle(article: ArticleItem) = Unit
        override fun toggleSaveQuickRead(item: com.dailysignal.app.data.model.QuickReadItem) = Unit
        override fun toggleSaveAiPick(pick: AiPickItem) = Unit
        override fun toggleSaveLesson(track: LearningTrack, lesson: LessonItem) = Unit
        override fun removeSavedItem(id: String) = Unit
        override fun markSavedItemRead(id: String) = Unit
        override fun toggleTrackLessonComplete(trackId: String, today: String) = Unit
        override fun toggleTrackPaused(trackId: String) = Unit
        override fun advanceTrackLesson(trackId: String) = Unit
        override fun previousTrackLesson(trackId: String) = Unit
        override fun addDailyGoal(dateKey: String, text: String) = Unit
        override fun toggleDailyGoal(id: String) = Unit
        override fun updateDailyGoal(id: String, text: String) = Unit
        override fun deleteDailyGoal(id: String) = Unit
        override fun carryOverYesterdayGoals(today: String) = Unit
        override fun dismissYesterdayGoals() = Unit
        override fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
            _prefs.value = transform(_prefs.value)
        }
        override suspend fun upsertEdition(newEdition: DailyEdition) {
            _edition.value = newEdition
        }
        override suspend fun upsertEditionsPool(pool: com.dailysignal.app.data.model.EditionsPool) = Unit
        override fun currentPoolDateKey(): String? = _edition.value?.dateKey
        override fun rotateToNextEditionFromPool(): Boolean = false
        override suspend fun upsertSyllabus(bundle: SyllabusBundle) {
            _tracks.value = bundle.tracks
        }
        override suspend fun clearCacheAndReseed(today: String) = Unit
    }

    private fun sampleEdition(
        dateKey: String,
        status: EditionStatus = EditionStatus.READY,
    ): DailyEdition {
        val sha = "a".repeat(64)
        return DailyEdition(
            dateKey = dateKey,
            status = status,
            isRevealed = false,
            articles = listOf(
                ArticleItem("1", ArticleSlot.TECH_HISTORY, "Unix", sourceName = "S", canonicalUrl = "https://a", leadExcerpt = "Unix pipes...", readTimeMin = 3, verbatimBodyMd = "Body 1", contentSha256 = sha),
                ArticleItem("2", ArticleSlot.AI_ENG, "KV", sourceName = "S", canonicalUrl = "https://b", leadExcerpt = "KV cache...", readTimeMin = 4, verbatimBodyMd = "Body 2", contentSha256 = sha),
                ArticleItem("3", ArticleSlot.STARTUP_PROD, "Habits", sourceName = "S", canonicalUrl = "https://c", leadExcerpt = "Small habits...", takeawayNote = "Start small.", readTimeMin = 3, verbatimBodyMd = "Body 3", contentSha256 = sha),
            ),
            aiPicks = listOf(
                AiPickItem("p1", "vLLM", "GitHub", "https://github.com/vllm-project/vllm", "Engine", "Fast"),
                AiPickItem("p2", "smolagents", "GitHub", "https://github.com/huggingface/smolagents", "Agents", "Clean"),
            ),
            historyHighlight = HistoryHighlight(1971, "Unix", "Manual released."),
            bookHook = BookHook("DDIA", "Kleppmann", "Handle faults."),
            dsaAnchor = "Sliding Window",
            exerciseCue = "10-minute walk",
            generatedAt = "2026-12-27T00:00:00Z",
        )
    }

    @Test
    fun syncNowUpdatesRepositoryOnValidRemotePayload() = runTest {
        val repo = FakeSignalRepository(sampleEdition("2026-12-26"))
        val remoteEdition = sampleEdition("2026-12-27")
        val remoteSyllabus = SyllabusBundle(
            generatedAt = "2026-12-27T00:00:00Z",
            tracks = listOf(
                LearningTrack(
                    id = "llm-inference",
                    title = "LLM Inference Engineering",
                    sourceRepoOrUrl = "https://github.com/amitshekhariitbhu/llm-inference-engineering",
                    lessons = listOf(
                        LessonItem("l1", "llm-inference", 0, "KV Cache", "https://example.org/l1", "Body", "b".repeat(64), 4),
                    ),
                ),
            ),
        )
        val fetcher = object : FeedFetcher {
            override suspend fun fetchDailyEdition(baseUrl: String, timeoutMs: Int) = remoteEdition
            override suspend fun fetchSyllabus(baseUrl: String, timeoutMs: Int) = remoteSyllabus
        }

        val controller = EditionSyncController(repo, fetcher)
        val outcome = controller.syncNow("https://example.github.io/daily-signal")
        assertEquals(SyncOutcome.SYNCED, outcome)
        assertEquals("2026-12-27", repo.edition.value?.dateKey)
        assertEquals(1, repo.tracks.value.size)
        assertTrue(repo.preferences.value.lastSyncEpochMs > 0L)
    }

    @Test
    fun syncNowEnforcesThreeSecondTimeoutAndFallsBackSilently() = runTest {
        val cached = sampleEdition("2026-12-26")
        val repo = FakeSignalRepository(cached)
        val slowFetcher = object : FeedFetcher {
            override suspend fun fetchDailyEdition(baseUrl: String, timeoutMs: Int): DailyEdition? {
                delay(10_000L)
                return sampleEdition("2026-12-27")
            }
            override suspend fun fetchSyllabus(baseUrl: String, timeoutMs: Int): SyllabusBundle? = null
        }

        val controller = EditionSyncController(repo, slowFetcher)
        val outcome = controller.syncNow(
            baseUrl = "https://example.github.io/daily-signal",
            timeoutMs = EditionSyncController.LIVE_FALLBACK_TIMEOUT_MS,
        )
        assertEquals(SyncOutcome.OFFLINE_FALLBACK, outcome)
        assertEquals("2026-12-26", repo.edition.value?.dateKey)
    }

    @Test
    fun syncNowHandlesNetworkErrorSilently() = runTest {
        val cached = sampleEdition("2026-12-26")
        val repo = FakeSignalRepository(cached)
        val brokenFetcher = object : FeedFetcher {
            override suspend fun fetchDailyEdition(baseUrl: String, timeoutMs: Int): DailyEdition? {
                throw IOException("No route to host")
            }
            override suspend fun fetchSyllabus(baseUrl: String, timeoutMs: Int): SyllabusBundle? = null
        }

        val controller = EditionSyncController(repo, brokenFetcher)
        val outcome = controller.syncNow("https://example.github.io/daily-signal")
        assertEquals(SyncOutcome.OFFLINE_FALLBACK, outcome)
        assertEquals("2026-12-26", repo.edition.value?.dateKey)
    }

    @Test
    fun instantRevealSkipsNetworkWhenTodayEditionIsReady() = runTest {
        var fetchCalls = 0
        val repo = FakeSignalRepository(sampleEdition("2026-12-27", EditionStatus.READY))
        val fetcher = object : FeedFetcher {
            override suspend fun fetchDailyEdition(baseUrl: String, timeoutMs: Int): DailyEdition? {
                fetchCalls++
                return null
            }
            override suspend fun fetchSyllabus(baseUrl: String, timeoutMs: Int): SyllabusBundle? = null
        }

        val controller = EditionSyncController(repo, fetcher)
        val outcome = controller.revealOrFetchWithFallback(
            today = "2026-12-27",
            baseUrl = "https://example.github.io/daily-signal",
        )
        assertEquals(SyncOutcome.SYNCED, outcome)
        assertEquals(0, fetchCalls)
        assertTrue(repo.edition.value?.isRevealed == true)
    }

    @Test
    fun staleEditionAttemptsBoundedSyncThenRevealsEvenIfOffline() = runTest {
        var fetchCalls = 0
        val repo = FakeSignalRepository(sampleEdition("2026-12-26", EditionStatus.READY))
        val fetcher = object : FeedFetcher {
            override suspend fun fetchDailyEdition(baseUrl: String, timeoutMs: Int): DailyEdition? {
                fetchCalls++
                return null
            }
            override suspend fun fetchSyllabus(baseUrl: String, timeoutMs: Int): SyllabusBundle? = null
        }

        val controller = EditionSyncController(repo, fetcher)
        val outcome = controller.revealOrFetchWithFallback(
            today = "2026-12-27",
            baseUrl = "https://example.github.io/daily-signal",
        )
        assertEquals(SyncOutcome.OFFLINE_FALLBACK, outcome)
        assertEquals(1, fetchCalls)
        assertTrue(repo.edition.value?.isRevealed == true)
    }
}
