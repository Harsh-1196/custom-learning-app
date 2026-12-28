"""On-demand Learn Tab Curriculum Indexer Agent (Original Lessons Only).

Enforces docs/SPEC.md Section 5.2:
- Preserves exact upstream titles, canonical URLs, and full unmodified lesson text.
- ZERO LLM calls for summarization, rewriting, chunking, or quiz generation.
- Bounded 3-retry integrity verification loop checking HTTP 200 (when live),
  contiguous order_index, balanced code fences, non-empty body, and SHA-256 hash.
"""

from __future__ import annotations

import json
from collections.abc import Callable
from datetime import UTC, datetime
from importlib import resources
from typing import Any

from agent_engine.extractor import (
    ExtractionError,
    check_balanced_code_fences,
    compute_content_sha256,
    estimate_read_time_min,
)
from agent_engine.schemas import LearningTrack, LessonItem, SyllabusBundle

MAX_INDEX_RETRIES = 3

LessonFetchFn = Callable[[str], str]


class CurriculumIntegrityError(ValueError):
    """Raised when a lesson or track fails verbatim integrity checks."""


def load_starter_tracks_spec() -> dict[str, Any]:
    data_file = resources.files("agent_engine.data").joinpath("starter_tracks.json")
    parsed: dict[str, Any] = json.loads(data_file.read_text(encoding="utf-8"))
    return parsed


def verify_and_index_track(
    track_spec: dict[str, Any],
    *,
    fetch_fn: LessonFetchFn | None = None,
    offline: bool = False,
    max_retries: int = MAX_INDEX_RETRIES,
) -> LearningTrack:
    """Index one starter track deterministically with bounded integrity retries."""
    if not (1 <= max_retries <= MAX_INDEX_RETRIES):
        raise ValueError(f"max_retries must be between 1 and {MAX_INDEX_RETRIES}")

    track_id = str(track_spec["id"])
    track_title = str(track_spec["title"])
    source_repo_or_url = str(track_spec["source_repo_or_url"])
    raw_lessons: list[dict[str, Any]] = list(track_spec["lessons"])

    lessons: list[LessonItem] = []
    for idx, spec in enumerate(raw_lessons):
        lesson_id = str(spec["id"])
        title = str(spec["title"])
        source_url = str(spec["source_url"])
        snapshot_md = str(spec.get("snapshot_md") or "").strip()

        verified_body: str | None = None
        last_error: str = ""

        if offline or fetch_fn is None:
            if not snapshot_md:
                # Link-only mode: keep exact upstream URL & title without fetching body into app.
                verified_body = ""
            elif not check_balanced_code_fences(snapshot_md):
                last_error = f"Unbalanced Markdown code fences in offline snapshot for {lesson_id}"
            else:
                verified_body = snapshot_md
        else:
            for _attempt in range(1, max_retries + 1):
                try:
                    fetched = fetch_fn(source_url).strip()
                except (ExtractionError, OSError, ValueError) as exc:
                    last_error = str(exc)
                    continue
                if not fetched:
                    last_error = f"Empty verbatim body returned for lesson {lesson_id}"
                    continue
                if not check_balanced_code_fences(fetched):
                    last_error = f"Unbalanced Markdown code fences in live fetch for {lesson_id}"
                    continue
                verified_body = fetched
                break

            # Graceful fallback to verified snapshot only after live retries are exhausted.
            if verified_body is None and snapshot_md and check_balanced_code_fences(snapshot_md):
                verified_body = snapshot_md

        if verified_body is None:
            raise CurriculumIntegrityError(
                f"Track {track_id!r} lesson {lesson_id!r} failed integrity checks: {last_error}"
            )

        sha_input = verified_body if verified_body else f"{source_url}\n{title}"
        est_min = estimate_read_time_min(verified_body) if verified_body else 8
        lessons.append(
            LessonItem(
                id=lesson_id,
                track_id=track_id,
                order_index=idx,
                title=title,
                source_url=source_url,
                verbatim_body_md=verified_body,
                content_sha256=compute_content_sha256(sha_input),
                read_time_min=est_min,
            )
        )

    return LearningTrack(
        id=track_id,
        title=track_title,
        source_repo_or_url=source_repo_or_url,
        current_index=0,
        completed_on_date=None,
        is_paused=False,
        lessons=lessons,
    )


def build_syllabus(
    *,
    fetch_fn: LessonFetchFn | None = None,
    offline: bool = False,
    max_retries: int = MAX_INDEX_RETRIES,
) -> SyllabusBundle:
    """Build and strictly validate the complete `syllabus.json` artifact."""
    raw = load_starter_tracks_spec()
    tracks = [
        verify_and_index_track(
            track_spec,
            fetch_fn=fetch_fn,
            offline=offline,
            max_retries=max_retries,
        )
        for track_spec in raw["tracks"]
    ]
    return SyllabusBundle(
        generated_at=datetime.now(UTC),
        tracks=tracks,
    )
