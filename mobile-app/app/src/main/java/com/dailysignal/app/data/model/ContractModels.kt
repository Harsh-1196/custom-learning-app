package com.dailysignal.app.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Shared JSON codec matching agent-engine/ Pydantic v2 outputs. */
val SignalJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = true
}

@Serializable
enum class EditionStatus {
    PENDING,
    READY,
    FALLBACK,
}

@Serializable
enum class ArticleSlot {
    TECH_HISTORY,
    AI_ENG,
    STARTUP_PROD,
}

@Serializable
enum class FeedbackState {
    NONE,
    UP,
    DOWN,
}

@Serializable
data class ArticleItem(
    val id: String,
    val slot: ArticleSlot,
    val title: String,
    val author: String? = null,
    @SerialName("source_name") val sourceName: String,
    @SerialName("canonical_url") val canonicalUrl: String,
    @SerialName("lead_excerpt") val leadExcerpt: String,
    @SerialName("takeaway_note") val takeawayNote: String? = null,
    @SerialName("read_time_min") val readTimeMin: Int,
    @SerialName("verbatim_body_md") val verbatimBodyMd: String = "",
    @SerialName("content_sha256") val contentSha256: String,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("curation_score") val curationScore: Double? = null,
    @SerialName("is_saved") val isSaved: Boolean = false,
    val feedback: FeedbackState = FeedbackState.NONE,
)

@Serializable
data class QuickReadItem(
    val id: String,
    val title: String,
    val author: String? = null,
    @SerialName("source_name") val sourceName: String,
    @SerialName("canonical_url") val canonicalUrl: String,
    @SerialName("lead_excerpt") val leadExcerpt: String,
    @SerialName("read_time_min") val readTimeMin: Int,
    @SerialName("content_sha256") val contentSha256: String,
    @SerialName("image_url") val imageUrl: String? = null,
    @SerialName("is_saved") val isSaved: Boolean = false,
)

@Serializable
data class AiPickItem(
    val id: String,
    val title: String,
    @SerialName("source_name") val sourceName: String,
    @SerialName("canonical_url") val canonicalUrl: String,
    @SerialName("what_it_is") val whatItIs: String,
    @SerialName("why_it_matters") val whyItMatters: String,
)

@Serializable
data class HistoryHighlight(
    val year: Int,
    val title: String,
    val narrative: String,
    @SerialName("source_url") val sourceUrl: String? = null,
    @SerialName("image_url") val imageUrl: String? = null,
)

@Serializable
data class MakerSpark(
    val title: String,
    val platform: String,
    val idea: String,
    val difficulty: String,
    @SerialName("reference_url") val referenceUrl: String? = null,
)

@Serializable
data class BookHook(
    @SerialName("book_title") val bookTitle: String,
    val author: String,
    val hook: String,
)

@Serializable
data class DailyEdition(
    @SerialName("schema_version") val schemaVersion: String = "1.3.0",
    @SerialName("date_key") val dateKey: String,
    val status: EditionStatus,
    @SerialName("is_revealed") val isRevealed: Boolean = false,
    val articles: List<ArticleItem>,
    @SerialName("quick_reads") val quickReads: List<QuickReadItem> = emptyList(),
    @SerialName("ai_picks") val aiPicks: List<AiPickItem>,
    @SerialName("history_highlight") val historyHighlight: HistoryHighlight,
    @SerialName("maker_spark") val makerSpark: MakerSpark? = null,
    @SerialName("book_hook") val bookHook: BookHook,
    @SerialName("dsa_anchor") val dsaAnchor: String,
    @SerialName("exercise_cue") val exerciseCue: String,
    @SerialName("generated_at") val generatedAt: String,
)

@Serializable
data class EditionsPool(
    @SerialName("schema_version") val schemaVersion: String = "1.3.0",
    @SerialName("date_key") val dateKey: String,
    @SerialName("generated_at") val generatedAt: String,
    val editions: List<DailyEdition>,
)

@Serializable
data class LessonItem(
    val id: String,
    @SerialName("track_id") val trackId: String,
    @SerialName("order_index") val orderIndex: Int,
    val title: String,
    @SerialName("source_url") val sourceUrl: String,
    @SerialName("verbatim_body_md") val verbatimBodyMd: String = "",
    @SerialName("content_sha256") val contentSha256: String,
    @SerialName("read_time_min") val readTimeMin: Int,
)

@Serializable
data class LearningTrack(
    val id: String,
    val title: String,
    @SerialName("source_repo_or_url") val sourceRepoOrUrl: String,
    @SerialName("current_index") val currentIndex: Int = 0,
    @SerialName("completed_on_date") val completedOnDate: String? = null,
    @SerialName("is_paused") val isPaused: Boolean = false,
    val lessons: List<LessonItem>,
)

@Serializable
data class SyllabusBundle(
    @SerialName("schema_version") val schemaVersion: String = "1.0.0",
    @SerialName("generated_at") val generatedAt: String,
    val tracks: List<LearningTrack>,
)

@Serializable
enum class SavedItemType {
    ARTICLE,
    AI_PICK,
    LESSON,
}

enum class SavedFilter(val label: String) {
    ALL("All"),
    ARTICLES("Articles"),
    AI_PICKS("AI Picks"),
    LESSONS("Lessons"),
}

@Serializable
data class SavedItem(
    val id: String,
    val type: SavedItemType,
    val title: String,
    val subtitle: String = "",
    @SerialName("source_name") val sourceName: String,
    @SerialName("canonical_url") val canonicalUrl: String,
    @SerialName("verbatim_body_md") val verbatimBodyMd: String? = null,
    @SerialName("takeaway_note") val takeawayNote: String? = null,
    @SerialName("read_time_min") val readTimeMin: Int = 1,
    @SerialName("track_id") val trackId: String? = null,
    @SerialName("lesson_id") val lessonId: String? = null,
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("saved_at_epoch_ms") val savedAtEpochMs: Long = 0L,
)

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class ReaderFontSize(val label: String, val bodySp: Float) {
    SMALL("Small", 15f),
    MEDIUM("Medium", 17f),
    LARGE("Large", 19.5f),
}

const val DEFAULT_FEED_BASE_URL = "https://harsh-1196.github.io/custom-learning-app"

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val readerFontSize: ReaderFontSize = ReaderFontSize.MEDIUM,
    val currentBookTitle: String = "",
    val feedBaseUrl: String = DEFAULT_FEED_BASE_URL,
    val lastSyncEpochMs: Long = 0L,
)

data class DailyGoal(
    val id: String,
    val dateKey: String,
    val text: String,
    val isDone: Boolean = false,
    val sortOrder: Int = 0,
)

data class ReaderPayload(
    val id: String,
    val title: String,
    val authorOrSource: String,
    val canonicalUrl: String,
    val verbatimBodyMd: String,
    val readTimeMin: Int,
    val takeawayNote: String? = null,
    val trackId: String? = null,
    val lessonId: String? = null,
    val savedType: SavedItemType,
    val subtitle: String = "",
)
