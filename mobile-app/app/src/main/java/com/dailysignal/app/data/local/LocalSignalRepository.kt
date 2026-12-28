package com.dailysignal.app.data.local

import android.content.ContentValues
import android.content.Context
import com.dailysignal.app.data.model.AiPickItem
import com.dailysignal.app.data.model.ArticleItem
import com.dailysignal.app.data.model.DEFAULT_FEED_BASE_URL
import com.dailysignal.app.data.model.DailyEdition
import com.dailysignal.app.data.model.DailyGoal
import com.dailysignal.app.data.model.EditionsPool
import com.dailysignal.app.data.model.FeedbackState
import com.dailysignal.app.data.model.LearningTrack
import com.dailysignal.app.data.model.LessonItem
import com.dailysignal.app.data.model.QuickReadItem
import com.dailysignal.app.data.model.ReaderFontSize
import com.dailysignal.app.data.model.SavedItem
import com.dailysignal.app.data.model.SavedItemType
import com.dailysignal.app.data.model.SignalJson
import com.dailysignal.app.data.model.SyllabusBundle
import com.dailysignal.app.data.model.ThemeMode
import com.dailysignal.app.data.model.UserPreferences
import com.dailysignal.app.domain.ZeroBacklogEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

interface SignalRepository {
    val edition: StateFlow<DailyEdition?>
    val tracks: StateFlow<List<LearningTrack>>
    val savedItems: StateFlow<List<SavedItem>>
    val preferences: StateFlow<UserPreferences>
    val openedIds: StateFlow<Set<String>>
    val todayGoals: StateFlow<List<DailyGoal>>
    val yesterdayUnfinishedGoals: StateFlow<List<DailyGoal>>

    suspend fun initializeIfNeeded(today: String = LocalDate.now().toString())
    suspend fun evaluateDateRollover(today: String = LocalDate.now().toString())
    fun revealTodayEdition()
    fun markArticleOpened(id: String)
    fun setArticleFeedback(articleId: String, feedback: FeedbackState)
    fun toggleSaveArticle(article: ArticleItem)
    fun toggleSaveQuickRead(item: QuickReadItem)
    fun toggleSaveAiPick(pick: AiPickItem)
    fun toggleSaveLesson(track: LearningTrack, lesson: LessonItem)
    fun removeSavedItem(id: String)
    fun markSavedItemRead(id: String)
    fun toggleTrackLessonComplete(trackId: String, today: String = LocalDate.now().toString())
    fun toggleTrackPaused(trackId: String)
    fun advanceTrackLesson(trackId: String)
    fun previousTrackLesson(trackId: String)
    fun addDailyGoal(dateKey: String, text: String)
    fun toggleDailyGoal(id: String)
    fun updateDailyGoal(id: String, text: String)
    fun deleteDailyGoal(id: String)
    fun carryOverYesterdayGoals(today: String)
    fun dismissYesterdayGoals()
    fun updatePreferences(transform: (UserPreferences) -> UserPreferences)
    suspend fun upsertEdition(newEdition: DailyEdition)
    suspend fun upsertEditionsPool(pool: EditionsPool)
    fun currentPoolDateKey(): String?
    fun rotateToNextEditionFromPool(): Boolean
    suspend fun upsertSyllabus(bundle: SyllabusBundle)
    suspend fun clearCacheAndReseed(today: String = LocalDate.now().toString())
}

class LocalSignalRepository(
    context: Context,
    private val dbHelper: DailySignalDbHelper = DailySignalDbHelper(context.applicationContext),
    private val seedLoader: AssetSeedLoader = AssetSeedLoader(context.applicationContext),
) : SignalRepository {

    @OptIn(ExperimentalCoroutinesApi::class)
    private val dbDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val ioScope = CoroutineScope(SupervisorJob() + dbDispatcher)

    private val _edition = MutableStateFlow<DailyEdition?>(null)
    override val edition: StateFlow<DailyEdition?> = _edition.asStateFlow()

    private val _tracks = MutableStateFlow<List<LearningTrack>>(emptyList())
    override val tracks: StateFlow<List<LearningTrack>> = _tracks.asStateFlow()

    private val _savedItems = MutableStateFlow<List<SavedItem>>(emptyList())
    override val savedItems: StateFlow<List<SavedItem>> = _savedItems.asStateFlow()

    private val _preferences = MutableStateFlow(UserPreferences())
    override val preferences: StateFlow<UserPreferences> = _preferences.asStateFlow()

    private val _openedIds = MutableStateFlow<Set<String>>(emptySet())
    override val openedIds: StateFlow<Set<String>> = _openedIds.asStateFlow()

    private val _todayGoals = MutableStateFlow<List<DailyGoal>>(emptyList())
    override val todayGoals: StateFlow<List<DailyGoal>> = _todayGoals.asStateFlow()

    private val _yesterdayUnfinishedGoals = MutableStateFlow<List<DailyGoal>>(emptyList())
    override val yesterdayUnfinishedGoals: StateFlow<List<DailyGoal>> =
        _yesterdayUnfinishedGoals.asStateFlow()

    @Volatile
    private var editionsPool: List<DailyEdition> = emptyList()
    @Volatile
    private var editionsPoolDateKey: String? = null
    @Volatile
    private var poolIndex: Int = 0

    override suspend fun initializeIfNeeded(today: String) = withContext(dbDispatcher) {
        val prefs = loadPreferences()
        _preferences.value = prefs

        var loadedSaved = loadSavedItems()
        _savedItems.value = loadedSaved
        _openedIds.value = loadOpenedIds()
        _todayGoals.value = loadGoalsForDate(today)
        val yesterday = runCatching { LocalDate.parse(today).minusDays(1).toString() }.getOrNull()
        _yesterdayUnfinishedGoals.value = if (yesterday != null) {
            loadGoalsForDate(yesterday).filter { !it.isDone }
        } else {
            emptyList()
        }

        val feedbackMap = loadFeedbackMap()
        val savedIds = loadedSaved.map { it.id }.toSet()

        var currentEdition = loadLatestEdition()
        if (currentEdition == null) {
            val seed = runCatching { seedLoader.loadSeedEdition() }.getOrNull()
            if (seed != null) {
                persistEdition(seed)
                currentEdition = seed
            }
        }
        _edition.value = currentEdition?.let { applyLocalArticleState(it, savedIds, feedbackMap) }

        val storedPoolJson = getMeta(DailySignalDbHelper.META_EDITIONS_POOL_JSON)
        val loadedPool = storedPoolJson?.let { raw ->
            runCatching { SignalJson.decodeFromString(EditionsPool.serializer(), raw) }.getOrNull()
        } ?: seedLoader.loadSeedEditionsPool()?.also { pool ->
            setMeta(
                DailySignalDbHelper.META_EDITIONS_POOL_JSON,
                SignalJson.encodeToString(EditionsPool.serializer(), pool),
            )
        }
        if (loadedPool != null && loadedPool.editions.isNotEmpty()) {
            editionsPool = loadedPool.editions
            editionsPoolDateKey = loadedPool.dateKey
            poolIndex = (getMeta(DailySignalDbHelper.META_POOL_INDEX)?.toIntOrNull() ?: 0)
                .coerceIn(0, editionsPool.lastIndex)
        }

        var currentTracks = loadTracks()
        if (currentTracks.isEmpty()) {
            val seedSyllabus = runCatching { seedLoader.loadSeedSyllabus() }.getOrNull()
            if (seedSyllabus != null) {
                seedSyllabus.tracks.forEach { persistTrack(it) }
                currentTracks = seedSyllabus.tracks
            }
        }
        val lastEval = getMeta(DailySignalDbHelper.META_LAST_EVALUATED_DATE)
        val rolled = ZeroBacklogEngine.evaluateDateRollover(currentTracks, lastEval, today)
        if (rolled != currentTracks) {
            rolled.forEach { persistTrack(it) }
        }
        setMeta(DailySignalDbHelper.META_LAST_EVALUATED_DATE, today)
        _tracks.value = rolled
    }

    override suspend fun evaluateDateRollover(today: String) = withContext(Dispatchers.IO) {
        val currentTracks = _tracks.value.ifEmpty { loadTracks() }
        val lastEval = getMeta(DailySignalDbHelper.META_LAST_EVALUATED_DATE)
        val rolled = ZeroBacklogEngine.evaluateDateRollover(currentTracks, lastEval, today)
        if (rolled != currentTracks) {
            rolled.forEach { persistTrack(it) }
            _tracks.value = rolled
        }
        setMeta(DailySignalDbHelper.META_LAST_EVALUATED_DATE, today)
    }

    override fun revealTodayEdition() {
        val current = _edition.value ?: return
        if (current.isRevealed) return
        val updated = current.copy(isRevealed = true)
        _edition.value = updated
        ioScope.launch {
            persistEdition(updated)
        }
    }

    override fun markArticleOpened(id: String) {
        if (id in _openedIds.value) return
        _openedIds.value = _openedIds.value + id
        ioScope.launch {
            val values = ContentValues().apply {
                put("article_id", id)
                put("opened_at", System.currentTimeMillis())
            }
            dbHelper.writableDatabase.insertWithOnConflict(
                DailySignalDbHelper.TABLE_OPENED,
                null,
                values,
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    override fun setArticleFeedback(articleId: String, feedback: FeedbackState) {
        val current = _edition.value ?: return
        val nextFeedback = current.articles.firstOrNull { it.id == articleId }?.feedback
            ?.let { existing -> if (existing == feedback) FeedbackState.NONE else feedback }
            ?: feedback
        val updatedArticles = current.articles.map {
            if (it.id == articleId) it.copy(feedback = nextFeedback) else it
        }
        _edition.value = current.copy(articles = updatedArticles)
        ioScope.launch {
            val db = dbHelper.writableDatabase
            val values = ContentValues().apply {
                put("article_id", articleId)
                put("feedback", nextFeedback.name)
            }
            db.insertWithOnConflict(
                DailySignalDbHelper.TABLE_FEEDBACK,
                null,
                values,
                android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    override fun toggleSaveArticle(article: ArticleItem) {
        val existing = _savedItems.value.any { it.id == article.id }
        if (existing) {
            removeSavedItem(article.id)
        } else {
            val item = SavedItem(
                id = article.id,
                type = SavedItemType.ARTICLE,
                title = article.title,
                subtitle = article.leadExcerpt,
                sourceName = article.author?.let { "$it • ${article.sourceName}" }
                    ?: article.sourceName,
                canonicalUrl = article.canonicalUrl,
                verbatimBodyMd = article.verbatimBodyMd,
                takeawayNote = if (article.slot == com.dailysignal.app.data.model.ArticleSlot.STARTUP_PROD) {
                    article.takeawayNote
                } else {
                    null
                },
                readTimeMin = article.readTimeMin,
                isRead = false,
                savedAtEpochMs = System.currentTimeMillis(),
            )
            addSavedItem(item)
        }
        syncArticleSavedFlag(article.id, !existing)
    }

    override fun toggleSaveQuickRead(item: QuickReadItem) {
        val existing = _savedItems.value.any { it.id == item.id }
        if (existing) {
            removeSavedItem(item.id)
        } else {
            val saved = SavedItem(
                id = item.id,
                type = SavedItemType.ARTICLE,
                title = item.title,
                subtitle = item.leadExcerpt,
                sourceName = item.author?.let { "$it • ${item.sourceName}" } ?: item.sourceName,
                canonicalUrl = item.canonicalUrl,
                verbatimBodyMd = null,
                readTimeMin = item.readTimeMin,
                isRead = item.id in _openedIds.value,
                savedAtEpochMs = System.currentTimeMillis(),
            )
            addSavedItem(saved)
        }
    }

    override fun toggleSaveAiPick(pick: AiPickItem) {
        val existing = _savedItems.value.any { it.id == pick.id }
        if (existing) {
            removeSavedItem(pick.id)
        } else {
            val item = SavedItem(
                id = pick.id,
                type = SavedItemType.AI_PICK,
                title = pick.title,
                subtitle = "${pick.whatItIs} ${pick.whyItMatters}".trim(),
                sourceName = pick.sourceName,
                canonicalUrl = pick.canonicalUrl,
                verbatimBodyMd = null,
                readTimeMin = 1,
                isRead = false,
                savedAtEpochMs = System.currentTimeMillis(),
            )
            addSavedItem(item)
        }
    }

    override fun toggleSaveLesson(track: LearningTrack, lesson: LessonItem) {
        val existing = _savedItems.value.any { it.id == lesson.id }
        if (existing) {
            removeSavedItem(lesson.id)
        } else {
            val item = SavedItem(
                id = lesson.id,
                type = SavedItemType.LESSON,
                title = lesson.title,
                subtitle = track.title,
                sourceName = track.title,
                canonicalUrl = lesson.sourceUrl,
                verbatimBodyMd = lesson.verbatimBodyMd,
                readTimeMin = lesson.readTimeMin,
                trackId = track.id,
                lessonId = lesson.id,
                isRead = false,
                savedAtEpochMs = System.currentTimeMillis(),
            )
            addSavedItem(item)
        }
    }

    override fun removeSavedItem(id: String) {
        _savedItems.value = _savedItems.value.filterNot { it.id == id }
        syncArticleSavedFlag(id, false)
        ioScope.launch {
            dbHelper.writableDatabase.delete(
                DailySignalDbHelper.TABLE_SAVED,
                "id = ?",
                arrayOf(id),
            )
        }
    }

    override fun markSavedItemRead(id: String) {
        val target = _savedItems.value.firstOrNull { it.id == id } ?: return
        if (target.isRead) return
        val updated = target.copy(isRead = true)
        _savedItems.value = _savedItems.value.map { if (it.id == id) updated else it }
        ioScope.launch { persistSavedItem(updated) }
    }

    override fun toggleTrackLessonComplete(trackId: String, today: String) {
        var changed: LearningTrack? = null
        _tracks.value = _tracks.value.map { track ->
            if (track.id == trackId) {
                ZeroBacklogEngine.toggleLessonCompleteToday(track, today).also { changed = it }
            } else {
                track
            }
        }
        changed?.let { t -> ioScope.launch { persistTrack(t) } }
    }

    override fun toggleTrackPaused(trackId: String) {
        var changed: LearningTrack? = null
        _tracks.value = _tracks.value.map { track ->
            if (track.id == trackId) {
                ZeroBacklogEngine.toggleTrackPaused(track).also { changed = it }
            } else {
                track
            }
        }
        changed?.let { t -> ioScope.launch { persistTrack(t) } }
    }

    override fun advanceTrackLesson(trackId: String) {
        var changed: LearningTrack? = null
        _tracks.value = _tracks.value.map { track ->
            if (track.id == trackId) {
                ZeroBacklogEngine.advanceToNextLesson(track).also { changed = it }
            } else {
                track
            }
        }
        changed?.let { t -> ioScope.launch { persistTrack(t) } }
    }

    override fun previousTrackLesson(trackId: String) {
        var changed: LearningTrack? = null
        _tracks.value = _tracks.value.map { track ->
            if (track.id == trackId) {
                ZeroBacklogEngine.goToPreviousLesson(track).also { changed = it }
            } else {
                track
            }
        }
        changed?.let { t -> ioScope.launch { persistTrack(t) } }
    }

    override fun addDailyGoal(dateKey: String, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty() || _todayGoals.value.size >= 3) return
        val goal = DailyGoal(
            id = "goal-${System.nanoTime()}",
            dateKey = dateKey,
            text = cleaned,
            isDone = false,
            sortOrder = _todayGoals.value.size,
        )
        _todayGoals.value = _todayGoals.value + goal
        ioScope.launch { persistGoal(goal) }
    }

    override fun toggleDailyGoal(id: String) {
        var changed: DailyGoal? = null
        _todayGoals.value = _todayGoals.value.map { g ->
            if (g.id == id) g.copy(isDone = !g.isDone).also { changed = it } else g
        }
        changed?.let { g -> ioScope.launch { persistGoal(g) } }
    }

    override fun updateDailyGoal(id: String, text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        var changed: DailyGoal? = null
        _todayGoals.value = _todayGoals.value.map { g ->
            if (g.id == id) g.copy(text = cleaned).also { changed = it } else g
        }
        changed?.let { g -> ioScope.launch { persistGoal(g) } }
    }

    override fun deleteDailyGoal(id: String) {
        _todayGoals.value = _todayGoals.value.filterNot { it.id == id }
        ioScope.launch {
            dbHelper.writableDatabase.delete(
                DailySignalDbHelper.TABLE_GOALS,
                "id = ?",
                arrayOf(id),
            )
        }
    }

    override fun carryOverYesterdayGoals(today: String) {
        val slotsLeft = (3 - _todayGoals.value.size).coerceAtLeast(0)
        if (slotsLeft == 0) return
        val toAdd = _yesterdayUnfinishedGoals.value.take(slotsLeft)
        toAdd.forEach { old -> addDailyGoal(today, old.text) }
        _yesterdayUnfinishedGoals.value = emptyList()
    }

    override fun dismissYesterdayGoals() {
        _yesterdayUnfinishedGoals.value = emptyList()
    }

    override fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        val updated = transform(_preferences.value)
        _preferences.value = updated
        ioScope.launch {
            setMeta(DailySignalDbHelper.META_THEME_MODE, updated.themeMode.name)
            setMeta(DailySignalDbHelper.META_READER_FONT_SIZE, updated.readerFontSize.name)
            setMeta(DailySignalDbHelper.META_CURRENT_BOOK, updated.currentBookTitle)
            setMeta(DailySignalDbHelper.META_FEED_BASE_URL, updated.feedBaseUrl)
            setMeta(DailySignalDbHelper.META_LAST_SYNC_MS, updated.lastSyncEpochMs.toString())
        }
    }

    override suspend fun upsertEdition(newEdition: DailyEdition) = withContext(Dispatchers.IO) {
        val existingReveal = loadEditionRevealState(newEdition.dateKey)
        val merged = newEdition.copy(isRevealed = existingReveal)
        persistEdition(merged)
        val savedIds = _savedItems.value.map { it.id }.toSet()
        val feedbackMap = loadFeedbackMap()
        _edition.value = applyLocalArticleState(merged, savedIds, feedbackMap)
    }

    override suspend fun upsertEditionsPool(pool: EditionsPool) = withContext(dbDispatcher) {
        if (pool.editions.isEmpty()) return@withContext
        val isNewDate = pool.dateKey != editionsPoolDateKey
        editionsPool = pool.editions
        editionsPoolDateKey = pool.dateKey
        if (isNewDate) {
            poolIndex = 0
            setMeta(DailySignalDbHelper.META_POOL_INDEX, "0")
        } else {
            poolIndex = poolIndex.coerceIn(0, editionsPool.lastIndex)
        }
        setMeta(
            DailySignalDbHelper.META_EDITIONS_POOL_JSON,
            SignalJson.encodeToString(EditionsPool.serializer(), pool),
        )
    }

    override fun currentPoolDateKey(): String? = editionsPoolDateKey

    override fun rotateToNextEditionFromPool(): Boolean {
        val pool = editionsPool
        if (pool.size < 2) return false
        val nextIdx = (poolIndex + 1) % pool.size
        poolIndex = nextIdx
        val nextEdition = pool[nextIdx].copy(isRevealed = true)
        val savedIds = _savedItems.value.map { it.id }.toSet()
        val feedbackMap = loadFeedbackMap()
        _edition.value = applyLocalArticleState(nextEdition, savedIds, feedbackMap)
        ioScope.launch {
            setMeta(DailySignalDbHelper.META_POOL_INDEX, nextIdx.toString())
            persistEdition(nextEdition)
        }
        return true
    }

    override suspend fun upsertSyllabus(bundle: SyllabusBundle) = withContext(Dispatchers.IO) {
        val existingById = _tracks.value.associateBy { it.id }
        val mergedTracks = bundle.tracks.mapNotNull { incoming ->
            val existing = existingById[incoming.id]
            if (incoming.lessons.isEmpty()) {
                return@mapNotNull existing
            }
            if (existing != null) {
                incoming.copy(
                    currentIndex = existing.currentIndex.coerceIn(0, incoming.lessons.lastIndex),
                    completedOnDate = existing.completedOnDate,
                    isPaused = existing.isPaused,
                )
            } else {
                incoming
            }
        }
        mergedTracks.forEach { persistTrack(it) }
        _tracks.value = mergedTracks
    }

    override suspend fun clearCacheAndReseed(today: String) = withContext(Dispatchers.IO) {
        val db = dbHelper.writableDatabase
        db.delete(DailySignalDbHelper.TABLE_EDITIONS, null, null)
        db.delete(DailySignalDbHelper.TABLE_TRACKS, null, null)
        db.delete(DailySignalDbHelper.TABLE_FEEDBACK, null, null)
        db.delete(DailySignalDbHelper.TABLE_META, "meta_key = ?", arrayOf(DailySignalDbHelper.META_LAST_EVALUATED_DATE))
        initializeIfNeeded(today)
    }

    private fun addSavedItem(item: SavedItem) {
        _savedItems.value = listOf(item) + _savedItems.value.filterNot { it.id == item.id }
        ioScope.launch { persistSavedItem(item) }
    }

    private fun syncArticleSavedFlag(id: String, isSaved: Boolean) {
        val current = _edition.value ?: return
        if (current.articles.none { it.id == id }) return
        val updatedArticles = current.articles.map {
            if (it.id == id) it.copy(isSaved = isSaved) else it
        }
        _edition.value = current.copy(articles = updatedArticles)
    }

    private fun applyLocalArticleState(
        edition: DailyEdition,
        savedIds: Set<String>,
        feedbackMap: Map<String, FeedbackState>,
    ): DailyEdition {
        return edition.copy(
            articles = edition.articles.map { article ->
                article.copy(
                    isSaved = article.id in savedIds,
                    feedback = feedbackMap[article.id] ?: article.feedback,
                )
            },
        )
    }

    private fun persistEdition(edition: DailyEdition) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("date_key", edition.dateKey)
            put("payload_json", SignalJson.encodeToString(DailyEdition.serializer(), edition))
            put("is_revealed", if (edition.isRevealed) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict(
            DailySignalDbHelper.TABLE_EDITIONS,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun loadLatestEdition(): DailyEdition? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT payload_json, is_revealed FROM ${DailySignalDbHelper.TABLE_EDITIONS} " +
                "ORDER BY date_key DESC LIMIT 1",
            null,
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val json = cursor.getString(0)
            val revealed = cursor.getInt(1) == 1
            return runCatching {
                SignalJson.decodeFromString(DailyEdition.serializer(), json)
                    .copy(isRevealed = revealed)
            }.getOrNull()
        }
    }

    private fun loadEditionRevealState(dateKey: String): Boolean {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT is_revealed FROM ${DailySignalDbHelper.TABLE_EDITIONS} WHERE date_key = ? LIMIT 1",
            arrayOf(dateKey),
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == 1
        }
    }

    private fun persistTrack(track: LearningTrack) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("track_id", track.id)
            put("payload_json", SignalJson.encodeToString(LearningTrack.serializer(), track))
            put("current_index", track.currentIndex)
            put("completed_on_date", track.completedOnDate)
            put("is_paused", if (track.isPaused) 1 else 0)
            put("updated_at", System.currentTimeMillis())
        }
        db.insertWithOnConflict(
            DailySignalDbHelper.TABLE_TRACKS,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun loadTracks(): List<LearningTrack> {
        val db = dbHelper.readableDatabase
        val results = mutableListOf<LearningTrack>()
        db.rawQuery(
            "SELECT payload_json, current_index, completed_on_date, is_paused " +
                "FROM ${DailySignalDbHelper.TABLE_TRACKS} ORDER BY rowid ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val json = cursor.getString(0)
                val idx = cursor.getInt(1)
                val completed = if (cursor.isNull(2)) null else cursor.getString(2)
                val paused = cursor.getInt(3) == 1
                runCatching {
                    SignalJson.decodeFromString(LearningTrack.serializer(), json).copy(
                        currentIndex = idx,
                        completedOnDate = completed,
                        isPaused = paused,
                    )
                }.getOrNull()?.let { results.add(it) }
            }
        }
        return results
    }

    private fun persistSavedItem(item: SavedItem) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("id", item.id)
            put("type", item.type.name)
            put("payload_json", SignalJson.encodeToString(SavedItem.serializer(), item))
            put("is_read", if (item.isRead) 1 else 0)
            put("saved_at", item.savedAtEpochMs)
        }
        db.insertWithOnConflict(
            DailySignalDbHelper.TABLE_SAVED,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun loadSavedItems(): List<SavedItem> {
        val db = dbHelper.readableDatabase
        val results = mutableListOf<SavedItem>()
        db.rawQuery(
            "SELECT payload_json, is_read FROM ${DailySignalDbHelper.TABLE_SAVED} " +
                "ORDER BY saved_at DESC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val json = cursor.getString(0)
                val isRead = cursor.getInt(1) == 1
                runCatching {
                    SignalJson.decodeFromString(SavedItem.serializer(), json)
                        .copy(isRead = isRead)
                }.getOrNull()?.let { results.add(it) }
            }
        }
        return results
    }

    private fun loadFeedbackMap(): Map<String, FeedbackState> {
        val db = dbHelper.readableDatabase
        val map = mutableMapOf<String, FeedbackState>()
        db.rawQuery(
            "SELECT article_id, feedback FROM ${DailySignalDbHelper.TABLE_FEEDBACK}",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getString(0)
                val raw = cursor.getString(1)
                runCatching { FeedbackState.valueOf(raw) }.getOrNull()?.let { map[id] = it }
            }
        }
        return map
    }

    private fun loadPreferences(): UserPreferences {
        val theme = getMeta(DailySignalDbHelper.META_THEME_MODE)
            ?.let { raw -> runCatching { ThemeMode.valueOf(raw) }.getOrNull() }
            ?: ThemeMode.SYSTEM
        val fontSize = getMeta(DailySignalDbHelper.META_READER_FONT_SIZE)
            ?.let { raw -> runCatching { ReaderFontSize.valueOf(raw) }.getOrNull() }
            ?: ReaderFontSize.MEDIUM
        val book = getMeta(DailySignalDbHelper.META_CURRENT_BOOK).orEmpty()
        val feedUrl = getMeta(DailySignalDbHelper.META_FEED_BASE_URL) ?: DEFAULT_FEED_BASE_URL
        val lastSync = getMeta(DailySignalDbHelper.META_LAST_SYNC_MS)?.toLongOrNull() ?: 0L
        return UserPreferences(
            themeMode = theme,
            readerFontSize = fontSize,
            currentBookTitle = book,
            feedBaseUrl = feedUrl,
            lastSyncEpochMs = lastSync,
        )
    }

    private fun getMeta(key: String): String? {
        val db = dbHelper.readableDatabase
        db.rawQuery(
            "SELECT meta_value FROM ${DailySignalDbHelper.TABLE_META} WHERE meta_key = ? LIMIT 1",
            arrayOf(key),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    private fun setMeta(key: String, value: String) {
        val db = dbHelper.writableDatabase
        val values = ContentValues().apply {
            put("meta_key", key)
            put("meta_value", value)
        }
        db.insertWithOnConflict(
            DailySignalDbHelper.TABLE_META,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun loadOpenedIds(): Set<String> {
        val ids = mutableSetOf<String>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT article_id FROM ${DailySignalDbHelper.TABLE_OPENED}",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ids.add(cursor.getString(0))
            }
        }
        return ids
    }

    private fun persistGoal(goal: DailyGoal) {
        val values = ContentValues().apply {
            put("id", goal.id)
            put("date_key", goal.dateKey)
            put("text", goal.text)
            put("is_done", if (goal.isDone) 1 else 0)
            put("sort_order", goal.sortOrder)
        }
        dbHelper.writableDatabase.insertWithOnConflict(
            DailySignalDbHelper.TABLE_GOALS,
            null,
            values,
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    private fun loadGoalsForDate(dateKey: String): List<DailyGoal> {
        val goals = mutableListOf<DailyGoal>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, date_key, text, is_done, sort_order FROM ${DailySignalDbHelper.TABLE_GOALS} " +
                "WHERE date_key = ? ORDER BY sort_order ASC",
            arrayOf(dateKey),
        ).use { cursor ->
            while (cursor.moveToNext()) {
                goals.add(
                    DailyGoal(
                        id = cursor.getString(0),
                        dateKey = cursor.getString(1),
                        text = cursor.getString(2),
                        isDone = cursor.getInt(3) == 1,
                        sortOrder = cursor.getInt(4),
                    ),
                )
            }
        }
        return goals
    }
}
