"""Strict Pydantic v2 data contract matching docs/SPEC.md Section 7.

CRITICAL INVARIANT ("Original Articles Only"):
The LLM curation draft model (`SelectedArticleDraft`) intentionally omits
`verbatim_body_md`, `content_sha256`, and `read_time_min`. Those fields are
populated exclusively by deterministic extraction from the original upstream
source in `agent_engine.extractor`.
"""

from __future__ import annotations

import re
from datetime import datetime
from enum import StrEnum
from typing import Any

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

SCHEMA_VERSION = "1.3.0"
MAX_DEEP_READ_MIN = 15
MAX_QUICK_READ_MIN = 6

_DATE_KEY_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")
_SHA256_RE = re.compile(r"^[0-9a-f]{64}$")
_REQUIRED_SLOTS = frozenset({"TECH_HISTORY", "AI_ENG", "STARTUP_PROD"})
MAX_TAKEAWAY_CHARS = 180


class EditionStatus(StrEnum):
    PENDING = "PENDING"
    READY = "READY"
    FALLBACK = "FALLBACK"


class ArticleSlot(StrEnum):
    TECH_HISTORY = "TECH_HISTORY"
    AI_ENG = "AI_ENG"
    STARTUP_PROD = "STARTUP_PROD"


class FeedbackState(StrEnum):
    NONE = "NONE"
    UP = "UP"
    DOWN = "DOWN"


def _validate_calendar_date(value: str) -> str:
    if not _DATE_KEY_RE.match(value):
        raise ValueError(f"Date must be YYYY-MM-DD, got {value!r}")
    try:
        datetime.strptime(value, "%Y-%m-%d")
    except ValueError as exc:
        raise ValueError(f"Invalid calendar date: {value!r}") from exc
    return value


def _validate_http_url(value: str) -> str:
    stripped = value.strip()
    if not (stripped.startswith("http://") or stripped.startswith("https://")):
        raise ValueError(f"URL must start with http:// or https://: {value!r}")
    return stripped


class ArticleItem(BaseModel):
    """Published daily original article matching docs/SPEC.md Section 7."""

    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1)
    slot: ArticleSlot
    title: str = Field(min_length=1)
    author: str | None = None
    source_name: str = Field(min_length=1)
    canonical_url: str = Field(min_length=1)
    lead_excerpt: str = Field(min_length=1)
    takeaway_note: str | None = None
    read_time_min: int = Field(ge=1, le=MAX_DEEP_READ_MIN)
    verbatim_body_md: str = ""
    content_sha256: str
    image_url: str | None = None
    curation_score: float | None = Field(default=None, ge=0.0, le=10.0)
    is_saved: bool = False
    feedback: FeedbackState = FeedbackState.NONE

    @field_validator("image_url")
    @classmethod
    def _check_article_image_url(cls, value: str | None) -> str | None:
        return None if value is None else _validate_http_url(value)

    @field_validator("canonical_url")
    @classmethod
    def _check_canonical_url(cls, value: str) -> str:
        return _validate_http_url(value)

    @field_validator("content_sha256")
    @classmethod
    def _check_sha256(cls, value: str) -> str:
        if not _SHA256_RE.match(value):
            raise ValueError(f"content_sha256 must be 64 lowercase hex chars, got {value!r}")
        return value

    @model_validator(mode="after")
    def _check_takeaway_slot_rule(self) -> ArticleItem:
        if self.slot != ArticleSlot.STARTUP_PROD and self.takeaway_note is not None:
            raise ValueError(
                f"takeaway_note is only permitted for STARTUP_PROD, not {self.slot.value}"
            )
        if self.takeaway_note is not None:
            cleaned = self.takeaway_note.strip()
            if not cleaned:
                raise ValueError("takeaway_note must not be blank when provided")
            if len(cleaned) > MAX_TAKEAWAY_CHARS:
                raise ValueError(
                    f"takeaway_note exceeds {MAX_TAKEAWAY_CHARS} chars ({len(cleaned)})"
                )
        return self


class QuickReadItem(BaseModel):
    """Short original read strictly under 7 minutes (1-6 min) for Today Quick Reads."""

    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1)
    title: str = Field(min_length=1)
    author: str | None = None
    source_name: str = Field(min_length=1)
    canonical_url: str = Field(min_length=1)
    lead_excerpt: str = Field(min_length=1)
    read_time_min: int = Field(ge=1, le=MAX_QUICK_READ_MIN)
    content_sha256: str
    image_url: str | None = None
    is_saved: bool = False

    @field_validator("image_url")
    @classmethod
    def _check_quick_image_url(cls, value: str | None) -> str | None:
        return None if value is None else _validate_http_url(value)

    @field_validator("canonical_url")
    @classmethod
    def _check_quick_url(cls, value: str) -> str:
        return _validate_http_url(value)

    @field_validator("content_sha256")
    @classmethod
    def _check_quick_sha256(cls, value: str) -> str:
        if not _SHA256_RE.match(value):
            raise ValueError(f"content_sha256 must be 64 lowercase hex chars, got {value!r}")
        return value


class AiPickItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1)
    title: str = Field(min_length=1)
    source_name: str = Field(min_length=1)
    canonical_url: str = Field(min_length=1)
    what_it_is: str = Field(min_length=1)
    why_it_matters: str = Field(min_length=1)

    @field_validator("canonical_url")
    @classmethod
    def _check_url(cls, value: str) -> str:
        return _validate_http_url(value)


class HistoryHighlight(BaseModel):
    model_config = ConfigDict(extra="forbid")

    year: int = Field(ge=1400, le=2100)
    title: str = Field(min_length=1)
    narrative: str = Field(min_length=1)
    source_url: str | None = None
    image_url: str | None = None

    @field_validator("image_url")
    @classmethod
    def _check_history_image_url(cls, value: str | None) -> str | None:
        return None if value is None else _validate_http_url(value)

    @field_validator("source_url")
    @classmethod
    def _check_optional_url(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return _validate_http_url(value)


class MakerSpark(BaseModel):
    model_config = ConfigDict(extra="forbid")

    title: str = Field(min_length=1)
    platform: str = Field(min_length=1)
    idea: str = Field(min_length=1)
    difficulty: str = Field(min_length=1)
    reference_url: str | None = None

    @field_validator("reference_url")
    @classmethod
    def _check_optional_url(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return _validate_http_url(value)


class BookHook(BaseModel):
    model_config = ConfigDict(extra="forbid")

    book_title: str = Field(min_length=1)
    author: str = Field(min_length=1)
    hook: str = Field(min_length=1)


class DailyEdition(BaseModel):
    """Top-level daily artifact consumed by mobile-app/ via daily_edition.json."""

    model_config = ConfigDict(extra="forbid")

    schema_version: str = Field(default=SCHEMA_VERSION, min_length=1)
    date_key: str
    status: EditionStatus
    is_revealed: bool = False
    articles: list[ArticleItem]
    quick_reads: list[QuickReadItem] = Field(default_factory=list)
    ai_picks: list[AiPickItem]
    history_highlight: HistoryHighlight
    maker_spark: MakerSpark | None = None
    book_hook: BookHook
    dsa_anchor: str = Field(min_length=1)
    exercise_cue: str = Field(min_length=1)
    generated_at: datetime

    @field_validator("date_key")
    @classmethod
    def _check_date_key(cls, value: str) -> str:
        return _validate_calendar_date(value)

    @model_validator(mode="after")
    def _check_edition_invariants(self) -> DailyEdition:
        if len(self.articles) != 3:
            raise ValueError(
                f"DailyEdition must contain exactly 3 articles, got {len(self.articles)}"
            )
        slots = {article.slot.value for article in self.articles}
        if slots != _REQUIRED_SLOTS:
            raise ValueError(
                f"DailyEdition articles must cover exactly {sorted(_REQUIRED_SLOTS)}, "
                f"got {sorted(slots)}"
            )
        urls = [article.canonical_url for article in self.articles]
        if len(set(urls)) != 3:
            raise ValueError("DailyEdition articles must have 3 distinct canonical URLs")
        if len(self.quick_reads) > 3:
            raise ValueError(
                f"DailyEdition must contain at most 3 quick_reads, got {len(self.quick_reads)}"
            )
        quick_urls = [q.canonical_url for q in self.quick_reads]
        if len(set(quick_urls)) != len(quick_urls):
            raise ValueError("DailyEdition quick_reads must have distinct canonical URLs")
        if not (2 <= len(self.ai_picks) <= 3):
            raise ValueError(f"DailyEdition must contain 2 to 3 ai_picks, got {len(self.ai_picks)}")
        return self


class SeenItem(BaseModel):
    model_config = ConfigDict(extra="forbid")

    url_hash: str
    embedding_ref: str | None = None
    seen_date: str

    @field_validator("url_hash")
    @classmethod
    def _check_hash(cls, value: str) -> str:
        if not _SHA256_RE.match(value):
            raise ValueError(f"url_hash must be 64 lowercase hex chars, got {value!r}")
        return value

    @field_validator("seen_date")
    @classmethod
    def _check_date(cls, value: str) -> str:
        return _validate_calendar_date(value)


class CandidateArticle(BaseModel):
    """Pre-LLM candidate discovered from RSS/Atom feeds or evergreen catalog."""

    model_config = ConfigDict(extra="forbid")

    title: str = Field(min_length=1)
    author: str | None = None
    source_name: str = Field(min_length=1)
    canonical_url: str = Field(min_length=1)
    url_hash: str
    slot_hint: ArticleSlot
    published_at: str | None = None
    rss_snippet: str = ""
    is_evergreen: bool = False
    preset_takeaway: str | None = None

    @field_validator("canonical_url")
    @classmethod
    def _check_url(cls, value: str) -> str:
        return _validate_http_url(value)

    @field_validator("url_hash")
    @classmethod
    def _check_hash(cls, value: str) -> str:
        if not _SHA256_RE.match(value):
            raise ValueError(f"url_hash must be 64 lowercase hex chars, got {value!r}")
        return value


class SelectedArticleDraft(BaseModel):
    """LLM selection payload ONLY — intentionally excludes article body fields."""

    model_config = ConfigDict(extra="forbid")

    slot: ArticleSlot
    candidate_url: str = Field(min_length=1)
    title: str = Field(min_length=1)
    lead_excerpt: str = Field(min_length=1)
    takeaway_note: str | None = None


class CurationDraft(BaseModel):
    """Raw structured selection emitted by the Groq curator inside the retry loop."""

    model_config = ConfigDict(extra="forbid")

    articles: list[SelectedArticleDraft]
    ai_picks: list[AiPickItem]
    history_highlight: HistoryHighlight
    maker_spark: MakerSpark | None = None
    book_hook: BookHook
    dsa_anchor: str = Field(min_length=1)
    exercise_cue: str = Field(min_length=1)


class AttemptRecord(BaseModel):
    model_config = ConfigDict(extra="forbid")

    attempt: int = Field(ge=1)
    passed: bool
    errors: list[str] = Field(default_factory=list)
    latency_ms: float = Field(ge=0.0)
    prompt_tokens: int = Field(default=0, ge=0)
    completion_tokens: int = Field(default=0, ge=0)
    total_tokens: int = Field(default=0, ge=0)


class LoopRunReport(BaseModel):
    model_config = ConfigDict(extra="forbid")

    date_key: str
    max_retries: int = Field(ge=1)
    attempt_count: int = Field(ge=0)
    succeeded_on_attempt: int | None = None
    used_fallback: bool
    total_tokens: int = Field(default=0, ge=0)
    total_latency_ms: float = Field(default=0.0, ge=0.0)
    attempts: list[AttemptRecord] = Field(default_factory=list)


class EditionsPool(BaseModel):
    """Multi-edition pool published to editions_pool.json for Today Refresh."""

    model_config = ConfigDict(extra="forbid")

    schema_version: str = Field(default=SCHEMA_VERSION, min_length=1)
    date_key: str
    generated_at: datetime
    editions: list[DailyEdition] = Field(min_length=1)

    @field_validator("date_key")
    @classmethod
    def _check_pool_date(cls, value: str) -> str:
        return _validate_calendar_date(value)


class LessonItem(BaseModel):
    """Full unmodified original lesson matching docs/SPEC.md Section 7."""

    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1)
    track_id: str = Field(min_length=1)
    order_index: int = Field(ge=0)
    title: str = Field(min_length=1)
    source_url: str = Field(min_length=1)
    verbatim_body_md: str = ""
    content_sha256: str
    read_time_min: int = Field(ge=1)

    @field_validator("source_url")
    @classmethod
    def _check_source_url(cls, value: str) -> str:
        return _validate_http_url(value)

    @field_validator("content_sha256")
    @classmethod
    def _check_lesson_sha256(cls, value: str) -> str:
        if not _SHA256_RE.match(value):
            raise ValueError(f"content_sha256 must be 64 lowercase hex chars, got {value!r}")
        return value


class LearningTrack(BaseModel):
    """Sequential zero-backlog track of original lessons matching docs/SPEC.md Section 7."""

    model_config = ConfigDict(extra="forbid")

    id: str = Field(min_length=1)
    title: str = Field(min_length=1)
    source_repo_or_url: str = Field(min_length=1)
    current_index: int = Field(default=0, ge=0)
    completed_on_date: str | None = None
    is_paused: bool = False
    lessons: list[LessonItem] = Field(min_length=1)

    @field_validator("source_repo_or_url")
    @classmethod
    def _check_repo_url(cls, value: str) -> str:
        return _validate_http_url(value)

    @field_validator("completed_on_date")
    @classmethod
    def _check_completed_date(cls, value: str | None) -> str | None:
        if value is None:
            return None
        return _validate_calendar_date(value)

    @model_validator(mode="after")
    def _check_track_invariants(self) -> LearningTrack:
        indices = [lesson.order_index for lesson in self.lessons]
        expected = list(range(len(self.lessons)))
        if indices != expected:
            raise ValueError(
                f"Track {self.id!r} lesson order_index must be contiguous {expected}, got {indices}"
            )
        urls = [lesson.source_url for lesson in self.lessons]
        if len(set(urls)) != len(urls):
            raise ValueError(f"Track {self.id!r} contains duplicate lesson source_url values")
        for lesson in self.lessons:
            if lesson.track_id != self.id:
                raise ValueError(
                    f"Lesson {lesson.id!r} track_id {lesson.track_id!r} != track id {self.id!r}"
                )
        if self.current_index >= len(self.lessons):
            raise ValueError(
                f"Track {self.id!r} current_index {self.current_index} out of bounds "
                f"for {len(self.lessons)} lessons"
            )
        return self


_REQUIRED_TRACK_IDS = frozenset({"llm-inference", "agentic-ai", "economics"})


class SyllabusBundle(BaseModel):
    """Published syllabus.json artifact consumed by mobile-app/ Learn tab."""

    model_config = ConfigDict(extra="forbid")

    schema_version: str = Field(default=SCHEMA_VERSION, min_length=1)
    generated_at: datetime
    tracks: list[LearningTrack] = Field(min_length=1)

    @model_validator(mode="after")
    def _check_tracks(self) -> SyllabusBundle:
        ids = [t.id for t in self.tracks]
        if len(set(ids)) != len(ids):
            raise ValueError("SyllabusBundle contains duplicate track ids")
        missing = _REQUIRED_TRACK_IDS - set(ids)
        if missing:
            raise ValueError(f"SyllabusBundle missing required starter tracks: {sorted(missing)}")
        return self


class ArticleCritique(BaseModel):
    """Anti-Hype Critic grade for one selected original article (swap-only, never rewrite)."""

    model_config = ConfigDict(extra="forbid")

    slot: ArticleSlot
    candidate_url: str = Field(min_length=1)
    score: float = Field(ge=0.0, le=10.0)
    passed: bool
    critique_notes: str = ""

    @field_validator("candidate_url")
    @classmethod
    def _check_url(cls, value: str) -> str:
        return _validate_http_url(value)


class CriticVerdict(BaseModel):
    model_config = ConfigDict(extra="forbid")

    critiques: list[ArticleCritique]
    all_passed: bool


class TraceEvent(BaseModel):
    model_config = ConfigDict(extra="forbid")

    timestamp: datetime
    run_id: str = Field(min_length=1)
    node: str = Field(min_length=1)
    event_type: str = Field(min_length=1)
    latency_ms: float = Field(default=0.0, ge=0.0)
    tokens: int = Field(default=0, ge=0)
    metadata: dict[str, Any] = Field(default_factory=dict)
