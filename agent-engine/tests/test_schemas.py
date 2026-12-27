"""Unit tests for the shared Section 7 Pydantic v2 data contract."""

from __future__ import annotations

from datetime import UTC, datetime

import pytest
from pydantic import ValidationError

from agent_engine.extractor import compute_content_sha256
from agent_engine.schemas import (
    SCHEMA_VERSION,
    AiPickItem,
    ArticleItem,
    ArticleSlot,
    BookHook,
    DailyEdition,
    EditionStatus,
    HistoryHighlight,
    SelectedArticleDraft,
)


def _make_article(
    slot: ArticleSlot,
    url: str,
    takeaway: str | None = None,
) -> ArticleItem:
    body = f"Original article content for {slot.value} preserved verbatim."
    return ArticleItem(
        id=f"art-{slot.value.lower()}",
        slot=slot,
        title=f"Title for {slot.value}",
        author="Author Name",
        source_name="Source",
        canonical_url=url,
        lead_excerpt=body,
        takeaway_note=takeaway,
        read_time_min=4,
        verbatim_body_md=body,
        content_sha256=compute_content_sha256(body),
    )


def _make_ai_picks(count: int = 2) -> list[AiPickItem]:
    return [
        AiPickItem(
            id=f"pick-{i}",
            title=f"Tool {i}",
            source_name="GitHub",
            canonical_url=f"https://github.com/org/repo-{i}",
            what_it_is="Builder tool.",
            why_it_matters="Solves a real engineering problem.",
        )
        for i in range(count)
    ]


def test_daily_edition_roundtrip_json() -> None:
    edition = DailyEdition(
        schema_version=SCHEMA_VERSION,
        date_key="2026-12-27",
        status=EditionStatus.READY,
        is_revealed=False,
        articles=[
            _make_article(ArticleSlot.TECH_HISTORY, "https://example.org/history"),
            _make_article(ArticleSlot.AI_ENG, "https://example.org/ai"),
            _make_article(
                ArticleSlot.STARTUP_PROD,
                "https://example.org/startup",
                takeaway="Keep the daily habit small enough to repeat on tired days.",
            ),
        ],
        ai_picks=_make_ai_picks(2),
        history_highlight=HistoryHighlight(
            year=1969,
            title="ARPANET",
            narrative="First packet-switched message sent.",
            source_url="https://en.wikipedia.org/wiki/ARPANET",
        ),
        maker_spark=None,
        book_hook=BookHook(
            book_title="DDIA",
            author="Martin Kleppmann",
            hook="Reliability means handling faults gracefully.",
        ),
        dsa_anchor="Sliding Window",
        exercise_cue="10-minute walk",
        generated_at=datetime.now(UTC),
    )
    serialized = edition.model_dump_json()
    restored = DailyEdition.model_validate_json(serialized)
    assert restored == edition
    assert restored.schema_version == SCHEMA_VERSION


def test_takeaway_note_forbidden_on_non_startup_slots() -> None:
    with pytest.raises(ValidationError, match="only permitted for STARTUP_PROD"):
        _make_article(
            ArticleSlot.AI_ENG,
            "https://example.org/ai",
            takeaway="Should not be allowed here.",
        )


def test_invalid_sha256_rejected() -> None:
    with pytest.raises(ValidationError, match="content_sha256"):
        ArticleItem(
            id="bad-hash",
            slot=ArticleSlot.TECH_HISTORY,
            title="Test",
            source_name="Source",
            canonical_url="https://example.org/x",
            lead_excerpt="Some verbatim excerpt long enough to pass.",
            read_time_min=2,
            verbatim_body_md="Body text.",
            content_sha256="not-a-valid-sha256",
        )


def test_edition_requires_exact_three_unique_slots_and_urls() -> None:
    with pytest.raises(ValidationError, match="cover exactly"):
        DailyEdition(
            date_key="2026-12-27",
            status=EditionStatus.READY,
            articles=[
                _make_article(ArticleSlot.TECH_HISTORY, "https://example.org/1"),
                _make_article(ArticleSlot.TECH_HISTORY, "https://example.org/2"),
                _make_article(
                    ArticleSlot.STARTUP_PROD,
                    "https://example.org/3",
                    takeaway="Actionable takeaway.",
                ),
            ],
            ai_picks=_make_ai_picks(2),
            history_highlight=HistoryHighlight(year=1971, title="Unix", narrative="Released."),
            book_hook=BookHook(book_title="B", author="A", hook="H"),
            dsa_anchor="DSA",
            exercise_cue="Walk",
            generated_at=datetime.now(UTC),
        )


def test_edition_requires_two_to_three_ai_picks() -> None:
    with pytest.raises(ValidationError, match="2 to 3 ai_picks"):
        DailyEdition(
            date_key="2026-12-27",
            status=EditionStatus.READY,
            articles=[
                _make_article(ArticleSlot.TECH_HISTORY, "https://example.org/1"),
                _make_article(ArticleSlot.AI_ENG, "https://example.org/2"),
                _make_article(
                    ArticleSlot.STARTUP_PROD,
                    "https://example.org/3",
                    takeaway="Actionable takeaway.",
                ),
            ],
            ai_picks=_make_ai_picks(1),
            history_highlight=HistoryHighlight(year=1971, title="Unix", narrative="Released."),
            book_hook=BookHook(book_title="B", author="A", hook="H"),
            dsa_anchor="DSA",
            exercise_cue="Walk",
            generated_at=datetime.now(UTC),
        )


def test_llm_draft_schema_forbids_verbatim_body_field() -> None:
    with pytest.raises(ValidationError, match="Extra inputs are not permitted"):
        SelectedArticleDraft.model_validate(
            {
                "slot": "AI_ENG",
                "candidate_url": "https://example.org/ai",
                "title": "Test",
                "lead_excerpt": "Opening sentence from the original article.",
                "verbatim_body_md": "LLM must never supply article bodies!",
            }
        )
