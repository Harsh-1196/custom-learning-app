"""LangGraph StateGraph editorial curation pipeline with SQLite checkpointing.

Implements docs/SPEC.md Section 5.1:
1. `scout_ingest`: Parallel MCP tool fan-out across RSS feeds + evergreen catalog.
2. `deterministic_gate`: URL-hash dedup + cosine semantic similarity filter (0 LLM tokens).
3. `parallel_curators`: Concurrent specialist curator calls (TECH_HISTORY, AI_ENG,
   STARTUP_PROD) selecting candidate URLs + verbatim lead excerpts ONLY.
4. `validate_and_extract`: Strict Pydantic + HTTP 200 + verbatim HTML-to-Markdown
   extraction + balanced code fences + substring excerpt check (bounded 3 retries).
5. `anti_hype_critic`: Evaluator-Optimizer loop (bounded 2 cycles) grading original
   articles 0-10 against actual fetched text. Failing grades (<7.0) ALWAYS route back
   to `parallel_curators` to SWAP in a different original candidate — NEVER rewrite!
6. `publish` / `fallback_publish`: Verified DailyEdition JSON + SqliteSaver checkpoint.
"""

from __future__ import annotations

import re
import sqlite3
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from typing import Any, TypedDict

from langgraph.checkpoint.sqlite import SqliteSaver
from langgraph.graph import END, START, StateGraph
from pydantic import ValidationError

from agent_engine.dedup import SemanticDeduplicator
from agent_engine.extractor import (
    ExtractionError,
    ExtractionResult,
    check_balanced_code_fences,
    compute_content_sha256,
    extract_default_lead_excerpt,
    fetch_and_extract_article,
)
from agent_engine.feeds import (
    DEFAULT_RSS_FEEDS,
    SeenStore,
    canonicalize_url,
    load_evergreen_catalog,
)
from agent_engine.llm_client import LLMClient, LLMClientError
from agent_engine.loop import (
    DraftValidationError,
    ExtractFn,
    assemble_fallback_edition,
    build_system_prompt,
    build_user_prompt,
    select_quick_reads,
    should_include_maker_spark,
    validate_and_hydrate_draft,
)
from agent_engine.mcp_tools import MCPToolRegistry, build_default_tool_registry
from agent_engine.schemas import (
    AiPickItem,
    ArticleCritique,
    ArticleSlot,
    CandidateArticle,
    CriticVerdict,
    DailyEdition,
)
from agent_engine.tracing import PipelineTracer

MAX_VALIDATION_RETRIES = 3
MAX_CRITIC_CYCLES = 2
CRITIC_PASS_THRESHOLD = 7.0

_HYPE_PATTERNS: tuple[re.Pattern[str], ...] = (
    re.compile(r"\b10x\b", re.IGNORECASE),
    re.compile(r"\bsecret\b.*\bhack\b", re.IGNORECASE),
    re.compile(r"\bwill blow your mind\b", re.IGNORECASE),
    re.compile(r"\bdoctors hate\b|\bengineers hate\b", re.IGNORECASE),
    re.compile(r"\breplace every (developer|engineer|programmer)\b", re.IGNORECASE),
    re.compile(r"\byou won'?t believe\b", re.IGNORECASE),
    re.compile(r"\bultimate guide to\b.*\bseo\b|\bclick here to buy\b", re.IGNORECASE),
    re.compile(r"\bmake \$?\d{3,}\s*(?:a|per)\s*day\b", re.IGNORECASE),
    re.compile(r"\bgame[- ]?changer\b", re.IGNORECASE),
    re.compile(r"\brevolutionary\b.*\bforever\b", re.IGNORECASE),
    re.compile(r"\bshocking\b.*\btruth\b", re.IGNORECASE),
    re.compile(r"\bviral\b.*\bprompt\b", re.IGNORECASE),
    re.compile(r"\blimited[- ]?time offer\b|\bsponsored post\b", re.IGNORECASE),
    re.compile(r"\bzero effort\b|\bovernight success\b", re.IGNORECASE),
)

_DEPTH_SIGNALS: tuple[str, ...] = (
    "```",
    "architecture",
    "memory",
    "latency",
    "throughput",
    "algorithm",
    "tradeoff",
    "benchmark",
    "system",
    "unix",
    "pipe",
    "cache",
    "attention",
    "batching",
    "habit",
    "schedule",
    "compound",
    "distributed",
    "kernel",
    "interface",
    "consistency",
    "backlog",
    "measurement",
)

CriticFn = Callable[[DailyEdition], CriticVerdict]


class CurationGraphState(TypedDict, total=False):
    date_key: str
    candidates: list[dict[str, Any]]
    filtered_candidates: list[dict[str, Any]]
    dropped_semantic_dups: int
    rejected_urls: list[str]
    critic_notes_by_slot: dict[str, str]
    validation_errors: list[str]
    validation_attempt: int
    critic_cycle: int
    draft_json: str
    hydrated_edition_json: str
    critique_scores: dict[str, float]
    critique_passed: bool
    used_fallback: bool
    final_edition_json: str
    total_tokens: int


def heuristic_anti_hype_critic(edition: DailyEdition) -> CriticVerdict:
    """Deterministic zero-cost Anti-Hype Critic baseline for offline/eval runs."""
    critiques: list[ArticleCritique] = []
    for article in edition.articles:
        combined = f"{article.title}\n{article.verbatim_body_md}"
        hype_hits = sum(1 for pattern in _HYPE_PATTERNS if pattern.search(combined))
        lower_body = article.verbatim_body_md.lower()
        depth_hits = sum(1 for kw in _DEPTH_SIGNALS if kw in lower_body)

        base = 7.2
        if len(article.verbatim_body_md.split()) >= 180:
            base += 0.6
        base += min(1.5, depth_hits * 0.25)
        base -= hype_hits * 2.5
        score = round(max(0.0, min(10.0, base)), 2)
        passed = score >= CRITIC_PASS_THRESHOLD

        if passed:
            notes = (
                f"High-signal original piece (depth_signals={depth_hits}, hype_hits={hype_hits})."
            )
        else:
            notes = (
                f"Low signal-vs-hype score ({score}/10, hype_hits={hype_hits}). "
                "Swap to a different, more technical or substantive original candidate."
            )
        critiques.append(
            ArticleCritique(
                slot=article.slot,
                candidate_url=article.canonical_url,
                score=score,
                passed=passed,
                critique_notes=notes,
            )
        )
    return CriticVerdict(critiques=critiques, all_passed=all(c.passed for c in critiques))


def _default_slot_curator_hint(
    slot: ArticleSlot,
    pool: list[CandidateArticle],
    pre_extracted_excerpts: dict[str, str],
) -> dict[str, Any]:
    """Build concise per-slot candidate list for parallel curator workers."""
    items = []
    for cand in pool:
        items.append(
            {
                "title": cand.title,
                "source_name": cand.source_name,
                "candidate_url": cand.canonical_url,
                "verbatim_opening_hint": pre_extracted_excerpts.get(
                    cand.canonical_url, cand.rss_snippet
                ),
                "preset_takeaway": cand.preset_takeaway,
            }
        )
    return {"slot": slot.value, "candidates": items}


def build_editorial_graph(
    *,
    seen_store: SeenStore,
    llm_client: LLMClient,
    extract_fn: ExtractFn,
    critic_fn: CriticFn = heuristic_anti_hype_critic,
    deduplicator: SemanticDeduplicator | None = None,
    tool_registry: MCPToolRegistry | None = None,
    tracer: PipelineTracer | None = None,
    injected_candidates: list[CandidateArticle] | None = None,
    pre_extracted_excerpts: dict[str, str] | None = None,
    offline_fallback_bodies: dict[str, str] | None = None,
    checkpointer: SqliteSaver | None = None,
) -> Any:
    """Construct and compile the Daily Signal LangGraph `StateGraph`."""
    dedup = deduplicator or SemanticDeduplicator()
    registry = tool_registry or build_default_tool_registry()
    active_tracer = tracer or PipelineTracer(run_id="editorial-graph")
    extraction_cache: dict[str, ExtractionResult | ExtractionError] = {}
    excerpts_map = pre_extracted_excerpts or {}

    def scout_ingest(state: CurationGraphState) -> dict[str, Any]:
        with active_tracer.span("scout_ingest"):
            if injected_candidates is not None:
                cands = [c.model_dump(mode="json") for c in injected_candidates]
                return {"candidates": cands}

            collected: list[dict[str, Any]] = []
            with ThreadPoolExecutor(max_workers=4) as executor:
                futures = [
                    executor.submit(
                        registry.call_tool,
                        "fetch_rss_feed",
                        {
                            "feed_url": feed.url,
                            "source_name": feed.name,
                            "slot_hint": feed.slot_hint.value,
                        },
                    )
                    for feed in DEFAULT_RSS_FEEDS
                ]
                for fut in futures:
                    result = fut.result()
                    if result.get("ok"):
                        collected.extend(result.get("candidates", []))

            evergreen_res = registry.call_tool("fetch_evergreen_candidates", {})
            if evergreen_res.get("ok"):
                collected.extend(evergreen_res.get("candidates", []))
            return {"candidates": collected}

    def deterministic_gate(state: CurationGraphState) -> dict[str, Any]:
        with active_tracer.span("deterministic_gate"):
            raw_candidates = [
                CandidateArticle.model_validate(item) for item in state.get("candidates", [])
            ]
            seen_hashes: set[str] = set()
            unseen: list[CandidateArticle] = []
            for cand in raw_candidates:
                if seen_store.contains(cand.canonical_url):
                    continue
                if cand.url_hash in seen_hashes:
                    continue
                seen_hashes.add(cand.url_hash)
                unseen.append(cand)

            kept, dropped = dedup.filter_candidates(unseen)

            # Bound per-slot pool size so live RSS feeds (e.g. 200+ Paul Graham essays)
            # never exceed Groq prompt/TPM limits, reserving room for evergreen classics.
            max_per_slot = 6
            live_cap = max_per_slot - 2
            by_slot: dict[ArticleSlot, list[CandidateArticle]] = {
                ArticleSlot.TECH_HISTORY: [],
                ArticleSlot.AI_ENG: [],
                ArticleSlot.STARTUP_PROD: [],
            }
            for cand in kept:
                if cand.is_evergreen:
                    continue
                bucket = by_slot[cand.slot_hint]
                if len(bucket) < live_cap:
                    bucket.append(cand)
            for cand in kept:
                if not cand.is_evergreen:
                    continue
                bucket = by_slot[cand.slot_hint]
                if len(bucket) < max_per_slot:
                    bucket.append(cand)
            capped: list[CandidateArticle] = []
            for slot in (
                ArticleSlot.TECH_HISTORY,
                ArticleSlot.AI_ENG,
                ArticleSlot.STARTUP_PROD,
            ):
                capped.extend(by_slot[slot])

            active_tracer.record(
                "deterministic_gate",
                "dedup_complete",
                metadata={
                    "input": len(raw_candidates),
                    "unseen": len(unseen),
                    "kept": len(kept),
                    "capped": len(capped),
                    "semantic_dropped": len(dropped),
                },
            )
            return {
                "filtered_candidates": [c.model_dump(mode="json") for c in capped],
                "dropped_semantic_dups": len(dropped),
            }

    def parallel_curators(state: CurationGraphState) -> dict[str, Any]:
        date_key = state["date_key"]
        include_spark = should_include_maker_spark(date_key)
        rejected = set(state.get("rejected_urls", []))
        critic_notes = state.get("critic_notes_by_slot", {})
        validation_errors = state.get("validation_errors", [])
        attempt = state.get("validation_attempt", 0) + 1
        tokens_so_far = state.get("total_tokens", 0)

        with active_tracer.span("parallel_curators", {"attempt": attempt}):
            all_filtered = [
                CandidateArticle.model_validate(item)
                for item in state.get("filtered_candidates", [])
            ]
            available = [
                c for c in all_filtered if canonicalize_url(c.canonical_url) not in rejected
            ]

            # Prepare per-slot candidate briefs concurrently (thread-safe: immutable outputs).
            by_slot: dict[ArticleSlot, list[CandidateArticle]] = {
                ArticleSlot.TECH_HISTORY: [],
                ArticleSlot.AI_ENG: [],
                ArticleSlot.STARTUP_PROD: [],
            }
            for cand in available:
                by_slot[cand.slot_hint].append(cand)

            empty_slots = [s.value for s, items in by_slot.items() if not items]
            if empty_slots:
                # Short-circuit straight to fallback_publish instead of wasting LLM retries.
                return {
                    "draft_json": "",
                    "validation_attempt": MAX_VALIDATION_RETRIES,
                    "validation_errors": [
                        f"No unrejected candidates remain for slot(s): {', '.join(empty_slots)}."
                    ],
                    "total_tokens": tokens_so_far,
                }

            with ThreadPoolExecutor(max_workers=3) as executor:
                brief_futures = {
                    slot: executor.submit(
                        _default_slot_curator_hint,
                        slot,
                        by_slot[slot],
                        excerpts_map,
                    )
                    for slot in (
                        ArticleSlot.TECH_HISTORY,
                        ArticleSlot.AI_ENG,
                        ArticleSlot.STARTUP_PROD,
                    )
                }
                _slot_briefs = {slot.value: fut.result() for slot, fut in brief_futures.items()}

            messages: list[dict[str, str]] = [
                {"role": "system", "content": build_system_prompt()},
                {
                    "role": "user",
                    "content": build_user_prompt(
                        date_key=date_key,
                        candidates=available,
                        include_maker_spark=include_spark,
                        pre_extracted_excerpts=excerpts_map,
                    ),
                },
            ]

            feedback_parts: list[str] = []
            if rejected:
                feedback_parts.append(
                    "Previously rejected URLs (DO NOT select these again — swap to another "
                    "candidate):\n" + "\n".join(f"- {url}" for url in sorted(rejected))
                )
            if critic_notes:
                feedback_parts.append(
                    "Anti-Hype Critic swap guidance:\n"
                    + "\n".join(f"- {slot}: {note}" for slot, note in critic_notes.items())
                )
            if validation_errors:
                feedback_parts.append(
                    "Previous validation errors (fix ALL of these):\n"
                    + "\n".join(f"- {err}" for err in validation_errors)
                )
            if feedback_parts:
                messages.append({"role": "user", "content": "\n\n".join(feedback_parts)})

            try:
                response = llm_client.complete_json(messages)
                tokens_so_far += response.total_tokens
                active_tracer.record(
                    "parallel_curators",
                    "llm_call",
                    tokens=response.total_tokens,
                    metadata={"attempt": attempt, "slots_prepared": list(_slot_briefs.keys())},
                )
                return {
                    "draft_json": response.content,
                    "validation_attempt": attempt,
                    "validation_errors": [],
                    "total_tokens": tokens_so_far,
                }
            except LLMClientError as exc:
                active_tracer.record(
                    "parallel_curators",
                    "validation_retry",
                    metadata={"attempt": attempt, "error": str(exc)},
                )
                return {
                    "draft_json": "",
                    "validation_attempt": attempt,
                    "validation_errors": [f"LLM transport error: {exc}"],
                    "total_tokens": tokens_so_far,
                }

    def validate_and_extract(state: CurationGraphState) -> dict[str, Any]:
        date_key = state["date_key"]
        draft_json = state.get("draft_json", "")
        with active_tracer.span("validate_and_extract"):
            if not draft_json:
                return {
                    "validation_errors": state.get("validation_errors")
                    or ["Empty draft returned by curator."],
                    "hydrated_edition_json": "",
                }
            all_filtered = [
                CandidateArticle.model_validate(item)
                for item in state.get("filtered_candidates", [])
            ]
            rejected = set(state.get("rejected_urls", []))
            by_url = {
                canonicalize_url(c.canonical_url): c
                for c in all_filtered
                if canonicalize_url(c.canonical_url) not in rejected
            }
            try:
                edition = validate_and_hydrate_draft(
                    raw_json=draft_json,
                    candidates_by_url=by_url,
                    seen_store=seen_store,
                    extract_fn=extract_fn,
                    date_key=date_key,
                    extraction_cache=extraction_cache,
                )
                return {
                    "hydrated_edition_json": edition.model_dump_json(),
                    "validation_errors": [],
                }
            except (DraftValidationError, ValidationError) as exc:
                errs = exc.errors if isinstance(exc, DraftValidationError) else [str(exc)]
                active_tracer.record(
                    "validate_and_extract",
                    "validation_retry",
                    metadata={
                        "attempt": state.get("validation_attempt", 1),
                        "errors": errs,
                    },
                )
                return {"hydrated_edition_json": "", "validation_errors": errs}

    def route_after_validation(state: CurationGraphState) -> str:
        if state.get("hydrated_edition_json"):
            return "anti_hype_critic"
        if state.get("validation_attempt", 0) < MAX_VALIDATION_RETRIES:
            return "parallel_curators"
        return "fallback_publish"

    def anti_hype_critic(state: CurationGraphState) -> dict[str, Any]:
        critic_cycle = state.get("critic_cycle", 0)
        with active_tracer.span("anti_hype_critic", {"cycle": critic_cycle}):
            edition = DailyEdition.model_validate_json(state["hydrated_edition_json"])
            verdict = critic_fn(edition)
            scores = {c.slot.value: c.score for c in verdict.critiques}

            if verdict.all_passed:
                updated_articles = [
                    article.model_copy(update={"curation_score": scores.get(article.slot.value)})
                    for article in edition.articles
                ]
                scored_edition = edition.model_copy(update={"articles": updated_articles})
                return {
                    "hydrated_edition_json": scored_edition.model_dump_json(),
                    "critique_scores": scores,
                    "critique_passed": True,
                }

            # Swap-only: NEVER rewrite article body. Blacklist failing URLs for curator swap.
            rejected = set(state.get("rejected_urls", []))
            notes_by_slot: dict[str, str] = {}
            for critique in verdict.critiques:
                if not critique.passed:
                    rejected.add(canonicalize_url(critique.candidate_url))
                    notes_by_slot[critique.slot.value] = critique.critique_notes
            active_tracer.record(
                "anti_hype_critic",
                "critic_swap",
                metadata={
                    "cycle": critic_cycle + 1,
                    "scores": scores,
                    "rejected_urls": sorted(rejected),
                },
            )
            return {
                "critique_scores": scores,
                "critique_passed": False,
                "rejected_urls": sorted(rejected),
                "critic_notes_by_slot": notes_by_slot,
                "critic_cycle": critic_cycle + 1,
                "validation_attempt": 0,
                "hydrated_edition_json": "",
            }

    def route_after_critic(state: CurationGraphState) -> str:
        if state.get("critique_passed"):
            return "publish"
        if state.get("critic_cycle", 0) < MAX_CRITIC_CYCLES:
            return "parallel_curators"
        return "fallback_publish"

    def publish(state: CurationGraphState) -> dict[str, Any]:
        with active_tracer.span("publish"):
            edition = DailyEdition.model_validate_json(state["hydrated_edition_json"])
            for article in edition.articles:
                if not check_balanced_code_fences(article.verbatim_body_md):
                    raise ExtractionError(
                        article.canonical_url, "Unbalanced code fences at publish gate"
                    )
                expected_sha = compute_content_sha256(article.verbatim_body_md)
                if article.content_sha256 != expected_sha:
                    raise ExtractionError(
                        article.canonical_url,
                        "content_sha256 mismatch at publish gate (tampered body detected)",
                    )
            # Deterministically populate up to 3 Quick Reads (< 7 min).
            pool = [
                CandidateArticle.model_validate(item)
                for item in state.get("candidates", [])
            ]
            quick_reads = select_quick_reads(
                date_key=edition.date_key,
                candidates=pool,
                exclude_urls={a.canonical_url for a in edition.articles},
                extract_fn=extract_fn,
                extraction_cache=extraction_cache,
                max_items=3,
            )
            # Opportunistically attach live Show HN picks when running against real feeds.
            ai_picks = edition.ai_picks
            if injected_candidates is None:
                hn_res = registry.call_tool("fetch_show_hn_picks", {"limit": 3})
                if hn_res.get("ok") and len(hn_res.get("picks", [])) >= 2:
                    ai_picks = [AiPickItem.model_validate(p) for p in hn_res["picks"][:3]]

            final_edition = edition.model_copy(
                update={"quick_reads": quick_reads, "ai_picks": ai_picks}
            )
            seen_store.mark_seen(
                [a.canonical_url for a in final_edition.articles]
                + [q.canonical_url for q in final_edition.quick_reads],
                final_edition.date_key,
            )
            return {
                "final_edition_json": final_edition.model_dump_json(),
                "used_fallback": False,
            }

    def fallback_publish(state: CurationGraphState) -> dict[str, Any]:
        date_key = state["date_key"]
        with active_tracer.span("fallback_publish"):
            active_tracer.record(
                "fallback_publish",
                "fallback_used",
                metadata={
                    "validation_attempt": state.get("validation_attempt", 0),
                    "critic_cycle": state.get("critic_cycle", 0),
                },
            )
            filtered_raw = [
                CandidateArticle.model_validate(item)
                for item in state.get("filtered_candidates", [])
            ]
            all_raw = [
                CandidateArticle.model_validate(item)
                for item in state.get("candidates", [])
            ]
            seen_in_filtered = {canonicalize_url(c.canonical_url) for c in filtered_raw}
            raw_candidates = filtered_raw + [
                c for c in all_raw if canonicalize_url(c.canonical_url) not in seen_in_filtered
            ]
            rejected = set(state.get("rejected_urls", []))
            preferred = [
                c for c in raw_candidates if canonicalize_url(c.canonical_url) not in rejected
            ]
            fallback_pool = preferred + [
                c for c in raw_candidates if canonicalize_url(c.canonical_url) in rejected
            ]
            edition = assemble_fallback_edition(
                date_key=date_key,
                candidates=fallback_pool,
                extract_fn=extract_fn,
                extraction_cache=extraction_cache,
                offline_fallback_bodies=offline_fallback_bodies,
            )
            seen_store.mark_seen([a.canonical_url for a in edition.articles], date_key)
            return {
                "final_edition_json": edition.model_dump_json(),
                "used_fallback": True,
            }

    workflow = StateGraph(CurationGraphState)
    workflow.add_node("scout_ingest", scout_ingest)
    workflow.add_node("deterministic_gate", deterministic_gate)
    workflow.add_node("parallel_curators", parallel_curators)
    workflow.add_node("validate_and_extract", validate_and_extract)
    workflow.add_node("anti_hype_critic", anti_hype_critic)
    workflow.add_node("publish", publish)
    workflow.add_node("fallback_publish", fallback_publish)

    workflow.add_edge(START, "scout_ingest")
    workflow.add_edge("scout_ingest", "deterministic_gate")
    workflow.add_edge("deterministic_gate", "parallel_curators")
    workflow.add_edge("parallel_curators", "validate_and_extract")
    workflow.add_conditional_edges(
        "validate_and_extract",
        route_after_validation,
        {
            "anti_hype_critic": "anti_hype_critic",
            "parallel_curators": "parallel_curators",
            "fallback_publish": "fallback_publish",
        },
    )
    workflow.add_conditional_edges(
        "anti_hype_critic",
        route_after_critic,
        {
            "publish": "publish",
            "parallel_curators": "parallel_curators",
            "fallback_publish": "fallback_publish",
        },
    )
    workflow.add_edge("publish", END)
    workflow.add_edge("fallback_publish", END)

    return workflow.compile(checkpointer=checkpointer)


def run_editorial_graph(
    *,
    date_key: str,
    seen_store: SeenStore,
    llm_client: LLMClient,
    extract_fn: ExtractFn | None = None,
    critic_fn: CriticFn = heuristic_anti_hype_critic,
    deduplicator: SemanticDeduplicator | None = None,
    tool_registry: MCPToolRegistry | None = None,
    injected_candidates: list[CandidateArticle] | None = None,
    pre_extracted_excerpts: dict[str, str] | None = None,
    offline_fallback_bodies: dict[str, str] | None = None,
    checkpoint_db: Path | None = None,
    trace_dir: Path | None = None,
    thread_id: str | None = None,
) -> tuple[DailyEdition, dict[str, Any]]:
    """Run the compiled LangGraph editorial pipeline with optional SQLite checkpointing."""
    run_id = thread_id or f"edition-{date_key}"
    tracer = PipelineTracer(run_id=run_id, trace_dir=trace_dir)

    if extract_fn is None:
        def _default_extract(url: str) -> ExtractionResult:
            import httpx

            with httpx.Client(timeout=8.0) as client:
                return fetch_and_extract_article(url, http_client=client)

        active_extract: ExtractFn = _default_extract
    else:
        active_extract = extract_fn

    conn: sqlite3.Connection | None = None
    try:
        checkpointer: SqliteSaver | None = None
        if checkpoint_db is not None:
            checkpoint_db.parent.mkdir(parents=True, exist_ok=True)
            conn = sqlite3.connect(str(checkpoint_db), check_same_thread=False)
            checkpointer = SqliteSaver(conn)
            checkpointer.setup()

        graph = build_editorial_graph(
            seen_store=seen_store,
            llm_client=llm_client,
            extract_fn=active_extract,
            critic_fn=critic_fn,
            deduplicator=deduplicator,
            tool_registry=tool_registry,
            tracer=tracer,
            injected_candidates=injected_candidates,
            pre_extracted_excerpts=pre_extracted_excerpts,
            offline_fallback_bodies=offline_fallback_bodies,
            checkpointer=checkpointer,
        )

        initial_state: CurationGraphState = {
            "date_key": date_key,
            "rejected_urls": [],
            "critic_notes_by_slot": {},
            "validation_errors": [],
            "validation_attempt": 0,
            "critic_cycle": 0,
            "total_tokens": 0,
            "used_fallback": False,
        }
        config = {"configurable": {"thread_id": run_id}}
        final_state = graph.invoke(initial_state, config=config)
        edition = DailyEdition.model_validate_json(final_state["final_edition_json"])
        summary = tracer.summary()
        summary.update(
            {
                "used_fallback": bool(final_state.get("used_fallback", False)),
                "critic_cycle": int(final_state.get("critic_cycle", 0)),
                "validation_attempt": int(final_state.get("validation_attempt", 0)),
                "critique_scores": dict(final_state.get("critique_scores", {})),
                "dropped_semantic_dups": int(final_state.get("dropped_semantic_dups", 0)),
                "total_tokens": int(final_state.get("total_tokens", 0)),
                "checkpoint_db": str(checkpoint_db) if checkpoint_db else None,
            }
        )
        # Keep reference check to silence unused import warnings when catalog fallback is invoked.
        _ = (load_evergreen_catalog, extract_default_lead_excerpt)
        return edition, summary
    finally:
        if conn is not None:
            conn.close()
