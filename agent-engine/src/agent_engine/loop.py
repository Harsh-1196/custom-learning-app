"""Week 1 pure-Python Loop Engineering engine (zero LangGraph).

Implements:
1. Bounded 3-retry validation loop (`for attempt in range(1, max_retries + 1)`).
2. Deterministic-before-LLM candidate gating and cached verbatim extraction.
3. Exact validator error feedback appended into the conversation history on retry.
4. Strict "Original Articles Only" enforcement (verbatim body & substring excerpt check).
5. Silent deterministic evergreen fallback when all retry attempts are exhausted.
"""

from __future__ import annotations

import json
import re
import time
from collections.abc import Callable
from datetime import UTC, datetime
from typing import Any

from pydantic import ValidationError

from agent_engine.extractor import (
    ExtractionError,
    ExtractionResult,
    compute_content_sha256,
    estimate_read_time_min,
    extract_default_lead_excerpt,
    is_verbatim_excerpt,
)
from agent_engine.feeds import (
    SeenStore,
    canonicalize_url,
    hash_url,
    load_evergreen_candidates,
    load_evergreen_catalog,
)
from agent_engine.llm_client import LLMClient, LLMClientError
from agent_engine.schemas import (
    MAX_DEEP_READ_MIN,
    MAX_QUICK_READ_MIN,
    MAX_TAKEAWAY_CHARS,
    SCHEMA_VERSION,
    AiPickItem,
    ArticleItem,
    ArticleSlot,
    AttemptRecord,
    BookHook,
    CandidateArticle,
    CurationDraft,
    DailyEdition,
    EditionStatus,
    HistoryHighlight,
    LoopRunReport,
    MakerSpark,
    QuickReadItem,
)

MAX_RETRIES = 3
_REQUIRED_SLOTS: tuple[ArticleSlot, ...] = (
    ArticleSlot.TECH_HISTORY,
    ArticleSlot.AI_ENG,
    ArticleSlot.STARTUP_PROD,
)
_JSON_FENCE_RE = re.compile(r"^\s*```(?:json)?\s*(.*?)\s*```\s*$", re.DOTALL | re.IGNORECASE)

ExtractFn = Callable[[str], ExtractionResult]


class DraftValidationError(ValueError):
    """Raised when a CurationDraft fails Pydantic or deterministic invariants."""

    def __init__(self, errors: list[str]) -> None:
        self.errors = errors
        super().__init__("; ".join(errors))


def should_include_maker_spark(date_key: str) -> bool:
    """Render Maker Spark 3 days/week (Tue, Thu, Sun) per docs/SPEC.md."""
    weekday = datetime.strptime(date_key, "%Y-%m-%d").weekday()
    return weekday in {1, 3, 6}


def _strip_json_fences(raw_text: str) -> str:
    match = _JSON_FENCE_RE.match(raw_text)
    if match:
        return match.group(1).strip()
    return raw_text.strip()


def _format_pydantic_errors(exc: ValidationError) -> list[str]:
    messages: list[str] = []
    for err in exc.errors():
        loc = ".".join(str(part) for part in err.get("loc", ()))
        msg = err.get("msg", "validation error")
        messages.append(f"Schema error at '{loc or 'root'}': {msg}")
    return messages


def build_system_prompt() -> str:
    return (
        "You are the curation selector for Daily Signal, a calm high-signal daily digest.\n"
        "STRICT RULES:\n"
        "1. Original Articles Only: NEVER summarize, rewrite, or generate article bodies.\n"
        "2. Select EXACTLY 3 distinct candidate URLs from the provided list: one each for "
        "TECH_HISTORY, AI_ENG, and STARTUP_PROD.\n"
        "3. `lead_excerpt` MUST be a verbatim sentence copied character-for-character from "
        "the candidate's opening prose (at least 25 characters). Do NOT paraphrase.\n"
        "4. `takeaway_note` MUST be a concise 1-line annotation (<=180 chars) ONLY for "
        "STARTUP_PROD. For TECH_HISTORY and AI_ENG, set `takeaway_note` to null.\n"
        "5. Provide 2 to 3 real `ai_picks` (builder-first repos/tools with valid http(s) URLs).\n"
        "6. Respond ONLY with a single valid JSON object matching the requested schema."
    )


def build_user_prompt(
    date_key: str,
    candidates: list[CandidateArticle],
    include_maker_spark: bool,
    pre_extracted_excerpts: dict[str, str] | None = None,
) -> str:
    lines: list[dict[str, Any]] = []
    for c in candidates:
        excerpt_hint = (
            pre_extracted_excerpts.get(c.canonical_url, c.rss_snippet)
            if pre_extracted_excerpts
            else c.rss_snippet
        )
        lines.append(
            {
                "slot_hint": c.slot_hint.value,
                "title": c.title,
                "author": c.author,
                "source_name": c.source_name,
                "candidate_url": c.canonical_url,
                "verbatim_opening_hint": excerpt_hint,
                "preset_takeaway": c.preset_takeaway,
            }
        )

    schema_example = {
        "articles": [
            {
                "slot": "TECH_HISTORY",
                "candidate_url": "https://...",
                "title": "Exact original title",
                "lead_excerpt": "Verbatim opening sentence copied from original article.",
                "takeaway_note": None,
            },
            {
                "slot": "AI_ENG",
                "candidate_url": "https://...",
                "title": "Exact original title",
                "lead_excerpt": "Verbatim opening sentence copied from original article.",
                "takeaway_note": None,
            },
            {
                "slot": "STARTUP_PROD",
                "candidate_url": "https://...",
                "title": "Exact original title",
                "lead_excerpt": "Verbatim opening sentence copied from original article.",
                "takeaway_note": "One crisp, actionable 1-line takeaway annotation.",
            },
        ],
        "ai_picks": [
            {
                "id": "pick-1",
                "title": "Tool/Repo Name",
                "source_name": "GitHub",
                "canonical_url": "https://github.com/...",
                "what_it_is": "One line describing what it is.",
                "why_it_matters": "One line explaining why it matters to a builder.",
            },
            {
                "id": "pick-2",
                "title": "Tool/Repo Name",
                "source_name": "GitHub",
                "canonical_url": "https://github.com/...",
                "what_it_is": "One line describing what it is.",
                "why_it_matters": "One line explaining why it matters to a builder.",
            },
        ],
        "history_highlight": {
            "year": 1969,
            "title": "Event Title",
            "narrative": "Short factual historical highlight.",
            "source_url": "https://...",
        },
        "maker_spark": (
            {
                "title": "Build Idea",
                "platform": "Raspberry Pi",
                "idea": "Concise hardware spark.",
                "difficulty": "Beginner",
                "reference_url": "https://www.raspberrypi.com/documentation/",
            }
            if include_maker_spark
            else None
        ),
        "book_hook": {
            "book_title": "Book Title",
            "author": "Author Name",
            "hook": "One crisp mental model or quote.",
        },
        "dsa_anchor": "One focused DSA pattern prompt.",
        "exercise_cue": "One low-friction movement cue.",
    }

    return (
        f"Date: {date_key}\n"
        f"Include maker_spark: {str(include_maker_spark).lower()}\n\n"
        f"Available Candidates (pick ONLY from these exact candidate_url values):\n"
        f"{json.dumps(lines, indent=2)}\n\n"
        f"Required JSON Shape:\n{json.dumps(schema_example, indent=2)}"
    )


def _is_transient_error(exc: ExtractionError) -> bool:
    lower = exc.reason.lower()
    return "timed out" in lower or "http request failed" in lower


def _best_title(extracted_title: str | None, candidate: CandidateArticle) -> str:
    """Use extracted headline unless missing or identical to the site/author name."""
    if not extracted_title:
        return candidate.title
    cleaned = extracted_title.strip()
    if not cleaned or cleaned.lower() == candidate.source_name.strip().lower():
        return candidate.title
    return cleaned


def _cached_extract(
    url: str,
    extract_fn: ExtractFn,
    cache: dict[str, ExtractionResult | ExtractionError],
) -> ExtractionResult:
    canonical = canonicalize_url(url)
    cached = cache.get(canonical)
    if isinstance(cached, ExtractionError) and not _is_transient_error(cached):
        raise cached
    if isinstance(cached, ExtractionResult):
        return cached
    try:
        result = extract_fn(canonical)
    except ExtractionError as exc:
        if not _is_transient_error(exc):
            cache[canonical] = exc
        raise
    cache[canonical] = result
    return result


def validate_and_hydrate_draft(
    raw_json: str,
    candidates_by_url: dict[str, CandidateArticle],
    seen_store: SeenStore,
    extract_fn: ExtractFn,
    date_key: str,
    extraction_cache: dict[str, ExtractionResult | ExtractionError] | None = None,
) -> DailyEdition:
    """Validate LLM JSON strictly and hydrate full verbatim bodies deterministically."""
    cleaned_json = _strip_json_fences(raw_json)
    try:
        parsed_obj = json.loads(cleaned_json)
    except json.JSONDecodeError as exc:
        raise DraftValidationError(
            [f"Invalid JSON syntax: {exc.msg} at line {exc.lineno} col {exc.colno}"]
        ) from exc

    try:
        draft = CurationDraft.model_validate(parsed_obj)
    except ValidationError as exc:
        raise DraftValidationError(_format_pydantic_errors(exc)) from exc

    errors: list[str] = []
    cache = extraction_cache if extraction_cache is not None else {}

    if len(draft.articles) != 3:
        errors.append(
            f"Expected exactly 3 articles (TECH_HISTORY, AI_ENG, STARTUP_PROD), "
            f"got {len(draft.articles)}."
        )

    if not (2 <= len(draft.ai_picks) <= 3):
        errors.append(f"Expected 2 to 3 ai_picks, got {len(draft.ai_picks)}.")

    expect_spark = should_include_maker_spark(date_key)
    if expect_spark and draft.maker_spark is None:
        errors.append(
            f"Date {date_key} is a Maker Spark day (Tue/Thu/Sun); maker_spark must be provided."
        )
    elif not expect_spark and draft.maker_spark is not None:
        errors.append(
            f"Date {date_key} is an off-day for Maker Spark; set maker_spark to null."
        )

    seen_slots: set[ArticleSlot] = set()
    seen_urls: set[str] = set()
    hydrated_articles: list[ArticleItem] = []

    for entry in draft.articles:
        if entry.slot in seen_slots:
            errors.append(f"Duplicate slot {entry.slot.value}; each slot must appear once.")
            continue
        seen_slots.add(entry.slot)

        try:
            canonical = canonicalize_url(entry.candidate_url)
        except ValueError as exc:
            errors.append(
                f"Slot {entry.slot.value}: malformed candidate_url {entry.candidate_url!r} ({exc})."
            )
            continue
        if canonical in seen_urls:
            errors.append(f"Slot {entry.slot.value}: duplicate candidate_url {canonical}.")
            continue
        seen_urls.add(canonical)

        candidate = candidates_by_url.get(canonical)
        if candidate is None:
            errors.append(
                f"Slot {entry.slot.value}: candidate_url {entry.candidate_url!r} is NOT in the "
                "provided candidate pool. Never invent URLs; choose an exact listed candidate_url."
            )
            continue

        if seen_store.contains(canonical):
            errors.append(
                f"Slot {entry.slot.value}: candidate_url {canonical} was already seen in a prior "
                "edition. Select a different unseen candidate."
            )
            continue

        # Enforce takeaway_note invariant strictly per slot.
        if entry.slot == ArticleSlot.STARTUP_PROD:
            takeaway = (entry.takeaway_note or "").strip()
            if not takeaway:
                errors.append(
                    "Slot STARTUP_PROD: takeaway_note must be a non-empty 1-line annotation "
                    f"(<= {MAX_TAKEAWAY_CHARS} chars)."
                )
            elif len(takeaway) > MAX_TAKEAWAY_CHARS:
                errors.append(
                    f"Slot STARTUP_PROD: takeaway_note exceeds {MAX_TAKEAWAY_CHARS} chars "
                    f"({len(takeaway)})."
                )
        else:
            if entry.takeaway_note is not None:
                errors.append(
                    f"Slot {entry.slot.value}: takeaway_note must be null (only allowed on "
                    "STARTUP_PROD)."
                )

        # Deterministic live HTTP + verbatim HTML-to-Markdown extraction check.
        try:
            extracted = _cached_extract(canonical, extract_fn, cache)
        except ExtractionError as exc:
            errors.append(
                f"Slot {entry.slot.value}: candidate_url {canonical} failed deterministic "
                f"extraction ({exc.reason}). Swap to a different valid candidate."
            )
            continue

        # Enforce hard 15-minute ceiling on Deep Reads.
        if extracted.read_time_min > MAX_DEEP_READ_MIN:
            errors.append(
                f"Slot {entry.slot.value}: candidate_url {canonical} is too long "
                f"({extracted.read_time_min} min > max {MAX_DEEP_READ_MIN} min). "
                "Swap to a shorter original article."
            )
            continue

        # Verify zero paraphrasing in lead_excerpt.
        if not is_verbatim_excerpt(entry.lead_excerpt, extracted.verbatim_body_md):
            errors.append(
                f"Slot {entry.slot.value}: lead_excerpt was paraphrased or not found verbatim "
                f"in the original article at {canonical}. Copy an exact sentence (>=25 chars) "
                "verbatim from the original opening prose."
            )
            continue

        hydrated_articles.append(
            ArticleItem(
                id=f"{date_key}-{entry.slot.value.lower()}-{hash_url(canonical)[:8]}",
                slot=entry.slot,
                title=_best_title(extracted.title, candidate),
                author=extracted.author or candidate.author,
                source_name=candidate.source_name,
                canonical_url=canonical,
                lead_excerpt=entry.lead_excerpt.strip(),
                takeaway_note=(
                    entry.takeaway_note.strip()
                    if entry.slot == ArticleSlot.STARTUP_PROD and entry.takeaway_note
                    else None
                ),
                read_time_min=extracted.read_time_min,
                verbatim_body_md=extracted.verbatim_body_md,
                content_sha256=extracted.content_sha256,
                image_url=extracted.image_url,
            )
        )

    missing_slots = [s.value for s in _REQUIRED_SLOTS if s not in seen_slots]
    if missing_slots:
        errors.append(f"Missing required article slots: {', '.join(missing_slots)}.")

    if errors:
        raise DraftValidationError(errors)

    # Sort articles deterministically by slot order for stable JSON output.
    slot_order = {slot: idx for idx, slot in enumerate(_REQUIRED_SLOTS)}
    hydrated_articles.sort(key=lambda a: slot_order[a.slot])

    return DailyEdition(
        schema_version=SCHEMA_VERSION,
        date_key=date_key,
        status=EditionStatus.READY,
        is_revealed=False,
        articles=hydrated_articles,
        ai_picks=draft.ai_picks,
        history_highlight=draft.history_highlight,
        maker_spark=draft.maker_spark,
        book_hook=draft.book_hook,
        dsa_anchor=draft.dsa_anchor,
        exercise_cue=draft.exercise_cue,
        generated_at=datetime.now(UTC),
    )


def select_quick_reads(
    *,
    date_key: str,
    candidates: list[CandidateArticle],
    exclude_urls: set[str],
    extract_fn: ExtractFn,
    extraction_cache: dict[str, ExtractionResult | ExtractionError] | None = None,
    max_items: int = 3,
) -> list[QuickReadItem]:
    """Deterministically pick up to 3 unseen original Quick Reads strictly under 7 minutes."""
    cache = extraction_cache if extraction_cache is not None else {}
    excluded = {canonicalize_url(u) for u in exclude_urls}
    seen_here: set[str] = set()
    quick: list[QuickReadItem] = []

    for cand in candidates:
        canonical = canonicalize_url(cand.canonical_url)
        if canonical in excluded or canonical in seen_here:
            continue
        try:
            extracted = _cached_extract(canonical, extract_fn, cache)
        except ExtractionError:
            continue
        if not (1 <= extracted.read_time_min <= MAX_QUICK_READ_MIN):
            continue
        seen_here.add(canonical)
        quick.append(
            QuickReadItem(
                id=f"{date_key}-quick-{hash_url(canonical)[:8]}",
                title=_best_title(extracted.title, cand),
                author=extracted.author or cand.author,
                source_name=cand.source_name,
                canonical_url=canonical,
                lead_excerpt=extract_default_lead_excerpt(
                    extracted.verbatim_body_md, max_chars=180
                ),
                read_time_min=extracted.read_time_min,
                content_sha256=extracted.content_sha256,
                image_url=extracted.image_url,
            )
        )
        if len(quick) >= max_items:
            break
    return quick


def _build_offline_evergreen_article(
    date_key: str,
    slot: ArticleSlot,
    candidate: CandidateArticle,
    fallback_body_md: str,
) -> ArticleItem:
    body = fallback_body_md.strip()
    return ArticleItem(
        id=f"{date_key}-{slot.value.lower()}-{hash_url(candidate.canonical_url)[:8]}",
        slot=slot,
        title=candidate.title,
        author=candidate.author,
        source_name=candidate.source_name,
        canonical_url=candidate.canonical_url,
        lead_excerpt=extract_default_lead_excerpt(body),
        takeaway_note=(
            (candidate.preset_takeaway or "Focus on fundamentals that compound over time.")
            if slot == ArticleSlot.STARTUP_PROD
            else None
        ),
        read_time_min=estimate_read_time_min(body),
        verbatim_body_md=body,
        content_sha256=compute_content_sha256(body),
    )


def assemble_fallback_edition(
    date_key: str,
    candidates: list[CandidateArticle],
    extract_fn: ExtractFn,
    extraction_cache: dict[str, ExtractionResult | ExtractionError] | None = None,
    offline_fallback_bodies: dict[str, str] | None = None,
) -> DailyEdition:
    """Silently assemble a valid evergreen FALLBACK DailyEdition with zero LLM calls."""
    catalog = load_evergreen_catalog()
    cache = extraction_cache if extraction_cache is not None else {}
    used_urls: set[str] = set()
    articles: list[ArticleItem] = []

    by_slot: dict[ArticleSlot, list[CandidateArticle]] = {slot: [] for slot in _REQUIRED_SLOTS}
    for cand in candidates:
        by_slot[cand.slot_hint].append(cand)
    # Append full evergreen catalog behind unseen candidates so fallback still succeeds
    # even when seen_items exhausts a slot's fresh candidates.
    evergreen_by_slot: dict[ArticleSlot, list[CandidateArticle]] = {
        slot: [] for slot in _REQUIRED_SLOTS
    }
    for cand in load_evergreen_candidates():
        evergreen_by_slot[cand.slot_hint].append(cand)

    for slot in _REQUIRED_SLOTS:
        chosen: ArticleItem | None = None
        seen_in_slot = {c.canonical_url for c in by_slot[slot]}
        pool = list(by_slot[slot]) + [
            c for c in evergreen_by_slot[slot] if c.canonical_url not in seen_in_slot
        ]
        for cand in pool:
            if cand.canonical_url in used_urls:
                continue
            try:
                extracted = _cached_extract(cand.canonical_url, extract_fn, cache)
            except ExtractionError:
                continue
            if extracted.read_time_min > MAX_DEEP_READ_MIN:
                continue
            used_urls.add(cand.canonical_url)
            chosen = ArticleItem(
                id=f"{date_key}-{slot.value.lower()}-{hash_url(cand.canonical_url)[:8]}",
                slot=slot,
                title=_best_title(extracted.title, cand),
                author=extracted.author or cand.author,
                source_name=cand.source_name,
                canonical_url=cand.canonical_url,
                lead_excerpt=extract_default_lead_excerpt(extracted.verbatim_body_md),
                takeaway_note=(
                    (cand.preset_takeaway or "Focus on fundamentals that compound over time.")
                    if slot == ArticleSlot.STARTUP_PROD
                    else None
                ),
                read_time_min=extracted.read_time_min,
                verbatim_body_md=extracted.verbatim_body_md,
                content_sha256=extracted.content_sha256,
                image_url=extracted.image_url,
            )
            break

        if chosen is None and offline_fallback_bodies:
            for cand in by_slot[slot]:
                if cand.canonical_url in used_urls:
                    continue
                body = offline_fallback_bodies.get(cand.canonical_url)
                if body:
                    used_urls.add(cand.canonical_url)
                    chosen = _build_offline_evergreen_article(date_key, slot, cand, body)
                    break

        if chosen is None:
            raise ExtractionError(
                f"slot:{slot.value}",
                f"No extractable or offline fallback candidate available for {slot.value}",
            )
        articles.append(chosen)

    day_index = datetime.strptime(date_key, "%Y-%m-%d").toordinal()
    all_picks = [AiPickItem.model_validate(item) for item in catalog["fallback_ai_picks"]]
    pick_start = day_index % max(1, len(all_picks))
    ai_picks = [all_picks[(pick_start + i) % len(all_picks)] for i in range(min(3, len(all_picks)))]
    history_raw = catalog["history_highlights"]
    history_highlight = HistoryHighlight.model_validate(history_raw[day_index % len(history_raw)])
    maker_spark: MakerSpark | None = None
    if should_include_maker_spark(date_key):
        sparks_raw = catalog["maker_sparks"]
        maker_spark = MakerSpark.model_validate(sparks_raw[day_index % len(sparks_raw)])
    books_raw = catalog["book_hooks"]
    book_hook = BookHook.model_validate(books_raw[day_index % len(books_raw)])
    dsa_anchors: list[str] = list(catalog["dsa_anchors"])
    exercise_cues: list[str] = list(catalog["exercise_cues"])

    # Attach deterministic Quick Reads (< 7 min) avoiding duplicates with Deep Reads.
    quick_reads = select_quick_reads(
        date_key=date_key,
        candidates=candidates,
        exclude_urls={a.canonical_url for a in articles},
        extract_fn=extract_fn,
        extraction_cache=cache,
        max_items=3,
    )

    return DailyEdition(
        schema_version=SCHEMA_VERSION,
        date_key=date_key,
        status=EditionStatus.FALLBACK,
        is_revealed=False,
        articles=articles,
        quick_reads=quick_reads,
        ai_picks=ai_picks,
        history_highlight=history_highlight,
        maker_spark=maker_spark,
        book_hook=book_hook,
        dsa_anchor=dsa_anchors[day_index % len(dsa_anchors)],
        exercise_cue=exercise_cues[day_index % len(exercise_cues)],
        generated_at=datetime.now(UTC),
    )


def run_curation_loop(
    date_key: str,
    candidates: list[CandidateArticle],
    seen_store: SeenStore,
    llm_client: LLMClient,
    extract_fn: ExtractFn,
    max_retries: int = MAX_RETRIES,
    pre_extracted_excerpts: dict[str, str] | None = None,
    offline_fallback_bodies: dict[str, str] | None = None,
) -> tuple[DailyEdition, LoopRunReport]:
    """Execute bounded pure-Python curation loop with error-feedback retries."""
    if not (1 <= max_retries <= MAX_RETRIES):
        raise ValueError(f"max_retries must be between 1 and {MAX_RETRIES}, got {max_retries}")

    candidates_by_url = {canonicalize_url(c.canonical_url): c for c in candidates}
    extraction_cache: dict[str, ExtractionResult | ExtractionError] = {}
    include_spark = should_include_maker_spark(date_key)

    messages: list[dict[str, str]] = [
        {"role": "system", "content": build_system_prompt()},
        {
            "role": "user",
            "content": build_user_prompt(
                date_key=date_key,
                candidates=candidates,
                include_maker_spark=include_spark,
                pre_extracted_excerpts=pre_extracted_excerpts,
            ),
        },
    ]

    attempts: list[AttemptRecord] = []
    total_tokens = 0
    total_latency_ms = 0.0

    for attempt in range(1, max_retries + 1):
        started = time.perf_counter()
        raw_content = ""
        prompt_tokens = 0
        completion_tokens = 0
        call_tokens = 0
        errors: list[str] = []

        try:
            response = llm_client.complete_json(messages)
            raw_content = response.content
            prompt_tokens = response.prompt_tokens
            completion_tokens = response.completion_tokens
            call_tokens = response.total_tokens
            edition = validate_and_hydrate_draft(
                raw_json=raw_content,
                candidates_by_url=candidates_by_url,
                seen_store=seen_store,
                extract_fn=extract_fn,
                date_key=date_key,
                extraction_cache=extraction_cache,
            )
            elapsed_ms = (time.perf_counter() - started) * 1000.0
            total_tokens += call_tokens
            total_latency_ms += elapsed_ms
            attempts.append(
                AttemptRecord(
                    attempt=attempt,
                    passed=True,
                    errors=[],
                    latency_ms=round(elapsed_ms, 2),
                    prompt_tokens=prompt_tokens,
                    completion_tokens=completion_tokens,
                    total_tokens=call_tokens,
                )
            )
            seen_store.mark_seen([a.canonical_url for a in edition.articles], date_key)
            report = LoopRunReport(
                date_key=date_key,
                max_retries=max_retries,
                attempt_count=attempt,
                succeeded_on_attempt=attempt,
                used_fallback=False,
                total_tokens=total_tokens,
                total_latency_ms=round(total_latency_ms, 2),
                attempts=attempts,
            )
            return edition, report
        except LLMClientError as exc:
            errors = [f"LLM transport error: {exc}"]
        except DraftValidationError as exc:
            errors = exc.errors

        elapsed_ms = (time.perf_counter() - started) * 1000.0
        total_tokens += call_tokens
        total_latency_ms += elapsed_ms
        attempts.append(
            AttemptRecord(
                attempt=attempt,
                passed=False,
                errors=errors,
                latency_ms=round(elapsed_ms, 2),
                prompt_tokens=prompt_tokens,
                completion_tokens=completion_tokens,
                total_tokens=call_tokens,
            )
        )

        if attempt < max_retries:
            if raw_content:
                messages.append({"role": "assistant", "content": raw_content})
            bullet_errors = "\n".join(f"- {err}" for err in errors)
            messages.append(
                {
                    "role": "user",
                    "content": (
                        f"Attempt {attempt} failed strict validation with these exact errors:\n"
                        f"{bullet_errors}\n\n"
                        "Fix ALL errors above and respond with ONLY a corrected JSON object. "
                        "Remember: copy `lead_excerpt` verbatim from the original article, "
                        "choose only listed valid URLs, and never rewrite article bodies."
                    ),
                }
            )

    # All retries exhausted: fall back silently to deterministic evergreen edition.
    fallback_edition = assemble_fallback_edition(
        date_key=date_key,
        candidates=candidates,
        extract_fn=extract_fn,
        extraction_cache=extraction_cache,
        offline_fallback_bodies=offline_fallback_bodies,
    )
    seen_store.mark_seen([a.canonical_url for a in fallback_edition.articles], date_key)
    report = LoopRunReport(
        date_key=date_key,
        max_retries=max_retries,
        attempt_count=max_retries,
        succeeded_on_attempt=None,
        used_fallback=True,
        total_tokens=total_tokens,
        total_latency_ms=round(total_latency_ms, 2),
        attempts=attempts,
    )
    return fallback_edition, report
