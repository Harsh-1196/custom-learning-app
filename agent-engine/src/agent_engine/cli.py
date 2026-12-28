"""CLI runner and Attempt 1 vs. Attempt 3 loop benchmark harness."""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections.abc import Sequence
from datetime import UTC, datetime, timedelta
from pathlib import Path
from typing import Any

import httpx
from dotenv import load_dotenv

from agent_engine.curriculum import build_syllabus
from agent_engine.extractor import (
    ExtractionError,
    ExtractionResult,
    extract_default_lead_excerpt,
    extract_from_html,
    fetch_and_extract_article,
)
from agent_engine.feeds import (
    SeenStore,
    canonicalize_url,
    fetch_candidates,
    hash_url,
)
from agent_engine.graph import run_editorial_graph
from agent_engine.llm_client import GroqClient, LLMClient, LLMClientError, LLMResponse
from agent_engine.loop import (
    MAX_RETRIES,
    assemble_fallback_edition,
    run_curation_loop,
    should_include_maker_spark,
)
from agent_engine.schemas import (
    SCHEMA_VERSION,
    ArticleSlot,
    CandidateArticle,
    DailyEdition,
    EditionsPool,
    LoopRunReport,
)

_FIXTURES_DIR = Path(__file__).resolve().parents[2] / "tests" / "fixtures"


class _ScriptedLLMClient:
    """Deterministic scripted LLM client for offline CLI runs and benchmarks."""

    def __init__(self, responses: list[str]) -> None:
        self._responses = responses
        self.calls = 0

    def complete_json(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
    ) -> LLMResponse:
        idx = min(self.calls, len(self._responses) - 1)
        self.calls += 1
        prompt_tokens = sum(len(m.get("content", "").split()) for m in messages)
        content = self._responses[idx]
        completion_tokens = len(content.split())
        return LLMResponse(
            content=content,
            prompt_tokens=prompt_tokens,
            completion_tokens=completion_tokens,
            total_tokens=prompt_tokens + completion_tokens,
            model="scripted-offline",
        )


def _offline_fixture_bundle() -> tuple[list[CandidateArticle], dict[str, ExtractionResult]]:
    """Load realistic offline HTML fixtures as candidates + pre-bound extractions."""
    specs = [
        (
            ArticleSlot.TECH_HISTORY,
            "https://example.org/history/bell-labs-unix",
            "The Quiet Architecture of Unix Pipes",
            "Alex Rivera",
            "Tech History Fixture",
            "sample_tech_history.html",
            None,
        ),
        (
            ArticleSlot.AI_ENG,
            "https://example.org/ai/kv-cache-paged-attention",
            "Understanding KV Cache and PagedAttention in LLM Serving",
            "Maya Lin",
            "AI Engineering Fixture",
            "sample_ai_engineering.html",
            None,
        ),
        (
            ArticleSlot.AI_ENG,
            "https://example.org/ai/continuous-batching-notes",
            "Practical Notes on Continuous Batching",
            "Sam Patel",
            "AI Engineering Alt Fixture",
            "sample_ai_engineering_alt.html",
            None,
        ),
        (
            ArticleSlot.AI_ENG,
            "https://example.org/ai/paywalled-clickbait",
            "10x Secret LLM Hack Behind a Paywall",
            "Hype Press",
            "Paywalled Fixture",
            "sample_paywalled.html",
            None,
        ),
        (
            ArticleSlot.STARTUP_PROD,
            "https://example.org/essays/small-daily-systems",
            "Small Daily Systems Outlast Motivation",
            "Jordan Lee",
            "Startup & Productivity Fixture",
            "sample_startup_essay.html",
            "Shrink the starting friction until showing up on a tired day takes under two minutes.",
        ),
    ]

    candidates: list[CandidateArticle] = []
    extracted: dict[str, ExtractionResult] = {}
    for slot, url, title, author, source, filename, takeaway in specs:
        canonical = canonicalize_url(url)
        html = (_FIXTURES_DIR / filename).read_text(encoding="utf-8")
        snippet = title
        try:
            res = extract_from_html(html, canonical_url=canonical, http_status=200)
            extracted[canonical] = res
            snippet = extract_default_lead_excerpt(res.verbatim_body_md)
        except ExtractionError:
            pass
        candidates.append(
            CandidateArticle(
                title=title,
                author=author,
                source_name=source,
                canonical_url=canonical,
                url_hash=hash_url(canonical),
                slot_hint=slot,
                rss_snippet=snippet,
                is_evergreen=(filename != "sample_paywalled.html"),
                preset_takeaway=takeaway,
            )
        )
    return candidates, extracted


def _valid_draft_dict(
    tech_url: str,
    tech_excerpt: str,
    ai_url: str,
    ai_excerpt: str,
    startup_url: str,
    startup_excerpt: str,
    takeaway: str = "Shrink the starting friction until showing up takes under two minutes.",
    include_spark: bool = False,
) -> dict[str, Any]:
    return {
        "articles": [
            {
                "slot": "TECH_HISTORY",
                "candidate_url": tech_url,
                "title": "The Quiet Architecture of Unix Pipes",
                "lead_excerpt": tech_excerpt,
                "takeaway_note": None,
            },
            {
                "slot": "AI_ENG",
                "candidate_url": ai_url,
                "title": "Understanding KV Cache and PagedAttention in LLM Serving",
                "lead_excerpt": ai_excerpt,
                "takeaway_note": None,
            },
            {
                "slot": "STARTUP_PROD",
                "candidate_url": startup_url,
                "title": "Small Daily Systems Outlast Motivation",
                "lead_excerpt": startup_excerpt,
                "takeaway_note": takeaway,
            },
        ],
        "ai_picks": [
            {
                "id": "pick-vllm",
                "title": "vLLM",
                "source_name": "GitHub",
                "canonical_url": "https://github.com/vllm-project/vllm",
                "what_it_is": "High-throughput LLM serving engine with PagedAttention.",
                "why_it_matters": (
                    "Concrete reference implementation for modern KV cache management."
                ),
            },
            {
                "id": "pick-smolagents",
                "title": "smolagents",
                "source_name": "GitHub",
                "canonical_url": "https://github.com/huggingface/smolagents",
                "what_it_is": "Minimalist library for building tool-calling agents in Python.",
                "why_it_matters": "Keeps agent loops inspectable and easy to debug offline.",
            },
        ],
        "history_highlight": {
            "year": 1971,
            "title": "First Edition of Unix Manual",
            "narrative": "Bell Labs published the first Unix Programmer's Manual.",
            "source_url": "https://en.wikipedia.org/wiki/Unix",
        },
        "maker_spark": (
            {
                "title": "E-Ink Focus Board",
                "platform": "Raspberry Pi",
                "idea": "Display today's single focus cue on a quiet e-paper HAT.",
                "difficulty": "Beginner",
                "reference_url": "https://www.raspberrypi.com/documentation/",
            }
            if include_spark
            else None
        ),
        "book_hook": {
            "book_title": "Designing Data-Intensive Applications",
            "author": "Martin Kleppmann",
            "hook": "Reliability comes from tolerating faults cleanly, not assuming perfection.",
        },
        "dsa_anchor": "Sliding Window — fixed vs. dynamic bounds.",
        "exercise_cue": "10 pushups or a 10-minute walk.",
    }


def _print_report(report: LoopRunReport) -> None:
    print(
        f"Date: {report.date_key} | Attempts: {report.attempt_count}/{report.max_retries} | "
        f"Succeeded on: {report.succeeded_on_attempt} | Fallback: {report.used_fallback} | "
        f"Tokens: {report.total_tokens} | Latency: {report.total_latency_ms:.1f}ms"
    )
    for rec in report.attempts:
        status = "PASS" if rec.passed else "FAIL"
        print(f"  Attempt {rec.attempt}: {status} ({rec.latency_ms:.1f}ms, {rec.total_tokens} tok)")
        for err in rec.errors:
            print(f"    - {err}")


def run_benchmark(live_groq: bool = False) -> dict[str, Any]:
    """Run Attempt 1 vs. Attempt 2 vs. Attempt 3 pass-rate benchmark."""
    date_key = "2026-12-27"
    candidates, extracted = _offline_fixture_bundle()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    ai_alt_url = "https://example.org/ai/continuous-batching-notes"
    paywall_url = "https://example.org/ai/paywalled-clickbait"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_ex = extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md)
    ai_alt_ex = extract_default_lead_excerpt(extracted[ai_alt_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    def offline_extract(url: str) -> ExtractionResult:
        canonical = canonicalize_url(url)
        if canonical not in extracted:
            raise ExtractionError(canonical, "Paywalled or unavailable fixture URL")
        return extracted[canonical]

    good_json = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
            include_spark=should_include_maker_spark(date_key),
        )
    )
    good_alt_json = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_alt_url,
            ai_alt_ex,
            startup_url,
            startup_ex,
            include_spark=should_include_maker_spark(date_key),
        )
    )
    paraphrased_json = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            "This paraphrased summary explains memory blocks for language models.",
            startup_url,
            startup_ex,
        )
    )
    hallucinated_url_json = json.dumps(
        _valid_draft_dict(
            "https://example.org/invented-article-url",
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
        )
    )
    paywalled_json = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            paywall_url,
            "Subscribe to continue reading this exclusive article.",
            startup_url,
            startup_ex,
        )
    )

    scenarios: list[tuple[str, LLMClient]]
    if live_groq:
        groq = GroqClient()
        scenarios = [("live_groq_offline_candidates", groq)]
    else:
        scenarios = [
            ("clean_first_try", _ScriptedLLMClient([good_json])),
            ("malformed_json_recovery", _ScriptedLLMClient(["{broken json", good_json])),
            ("paraphrased_excerpt_recovery", _ScriptedLLMClient([paraphrased_json, good_json])),
            (
                "hallucinated_url_recovery",
                _ScriptedLLMClient([hallucinated_url_json, paraphrased_json, good_json]),
            ),
            ("paywalled_swap_recovery", _ScriptedLLMClient([paywalled_json, good_alt_json])),
            (
                "exhaustion_silent_fallback",
                _ScriptedLLMClient(["{bad", "{still bad", "{never valid"]),
            ),
        ]

    reports: list[tuple[str, LoopRunReport]] = []
    for name, client in scenarios:
        seen = SeenStore()
        edition, report = run_curation_loop(
            date_key=date_key,
            candidates=candidates,
            seen_store=seen,
            llm_client=client,
            extract_fn=offline_extract,
            max_retries=MAX_RETRIES,
        )
        assert edition.articles and len(edition.articles) == 3
        reports.append((name, report))

    total = len(reports)
    pass_a1 = sum(1 for _, r in reports if r.succeeded_on_attempt == 1)
    pass_a2 = sum(1 for _, r in reports if r.succeeded_on_attempt in {1, 2})
    pass_a3 = sum(1 for _, r in reports if r.succeeded_on_attempt in {1, 2, 3})
    fallbacks = sum(1 for _, r in reports if r.used_fallback)

    print("=== Daily Signal Week 1 Loop Benchmark ===")
    for name, report in reports:
        outcome = (
            f"PASS@{report.succeeded_on_attempt}"
            if report.succeeded_on_attempt
            else "FALLBACK"
        )
        print(
            f"  {name:<30} -> {outcome:<8} "
            f"(attempts={report.attempt_count}, tok={report.total_tokens})"
        )
    print("------------------------------------------")
    print(f"Attempt 1 Pass Rate: {pass_a1}/{total} ({pass_a1 / total * 100:.1f}%)")
    print(f"Attempt 2 Pass Rate: {pass_a2}/{total} ({pass_a2 / total * 100:.1f}%)")
    print(f"Attempt 3 Pass Rate: {pass_a3}/{total} ({pass_a3 / total * 100:.1f}%)")
    print(f"Silent Fallbacks:    {fallbacks}/{total}")

    return {
        "total": total,
        "attempt_1_pass_rate": pass_a1 / total,
        "attempt_2_pass_rate": pass_a2 / total,
        "attempt_3_pass_rate": pass_a3 / total,
        "fallback_count": fallbacks,
    }


def _cmd_run(args: argparse.Namespace) -> int:
    load_dotenv()
    date_key: str = args.date or datetime.now(UTC).strftime("%Y-%m-%d")
    output_path = Path(args.output)
    seen_path = Path(args.seen_file)
    timeout = float(os.getenv("HTTP_TIMEOUT_SECONDS", "8.0"))

    seen_store = SeenStore.load(seen_path)

    if args.offline_fixtures:
        candidates, extracted = _offline_fixture_bundle()
        tech_url = "https://example.org/history/bell-labs-unix"
        ai_url = "https://example.org/ai/kv-cache-paged-attention"
        startup_url = "https://example.org/essays/small-daily-systems"
        good_json = json.dumps(
            _valid_draft_dict(
                tech_url,
                extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md),
                ai_url,
                extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md),
                startup_url,
                extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md),
                include_spark=should_include_maker_spark(date_key),
            )
        )
        llm_client = _ScriptedLLMClient([good_json])

        def extract_fn(url: str) -> ExtractionResult:
            canonical = canonicalize_url(url)
            if canonical not in extracted:
                raise ExtractionError(canonical, "Unavailable in offline fixtures")
            return extracted[canonical]

        edition, report = run_curation_loop(
            date_key=date_key,
            candidates=candidates,
            seen_store=seen_store,
            llm_client=llm_client,
            extract_fn=extract_fn,
            max_retries=MAX_RETRIES,
        )
    else:
        try:
            llm_client_live = GroqClient()
        except LLMClientError as exc:
            print(f"Configuration error: {exc}", file=sys.stderr)
            return 2
        with httpx.Client(timeout=timeout) as http_client:
            candidates = fetch_candidates(
                seen_store=seen_store,
                http_client=http_client,
                include_live_feeds=True,
            )

            def live_extract_fn(url: str) -> ExtractionResult:
                return fetch_and_extract_article(url, http_client=http_client)

            edition, report = run_curation_loop(
                date_key=date_key,
                candidates=candidates,
                seen_store=seen_store,
                llm_client=llm_client_live,
                extract_fn=live_extract_fn,
                max_retries=MAX_RETRIES,
            )

    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(edition.model_dump_json(indent=2), encoding="utf-8")
    seen_store.save(seen_path)

    _print_report(report)
    print(f"Status: {edition.status.value} -> wrote {output_path}")
    for art in edition.articles:
        print(
            f"  [{art.slot.value}] {art.title} | {art.read_time_min} min | "
            f"sha256={art.content_sha256[:12]}..."
        )
    return 0


def _cmd_run_graph(args: argparse.Namespace) -> int:
    load_dotenv()
    date_key: str = args.date or datetime.now(UTC).strftime("%Y-%m-%d")
    output_path = Path(args.output)
    seen_path = Path(args.seen_file)
    checkpoint_db = Path(args.checkpoint_db) if args.checkpoint_db else None
    trace_dir = Path(args.trace_dir) if args.trace_dir else None
    seen_store = SeenStore.load(seen_path)

    if args.offline_fixtures:
        candidates, extracted = _offline_fixture_bundle()
        tech_url = "https://example.org/history/bell-labs-unix"
        ai_url = "https://example.org/ai/kv-cache-paged-attention"
        startup_url = "https://example.org/essays/small-daily-systems"
        good_json = json.dumps(
            _valid_draft_dict(
                tech_url,
                extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md),
                ai_url,
                extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md),
                startup_url,
                extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md),
                include_spark=should_include_maker_spark(date_key),
            )
        )
        offline_bodies = {url: res.verbatim_body_md for url, res in extracted.items()}

        def _offline_extract(url: str) -> ExtractionResult:
            canonical = canonicalize_url(url)
            if canonical not in extracted:
                raise ExtractionError(canonical, "Unavailable in offline fixtures")
            return extracted[canonical]

        edition, summary = run_editorial_graph(
            date_key=date_key,
            seen_store=seen_store,
            llm_client=_ScriptedLLMClient([good_json]),
            extract_fn=_offline_extract,
            injected_candidates=candidates,
            offline_fallback_bodies=offline_bodies,
            checkpoint_db=checkpoint_db,
            trace_dir=trace_dir,
        )
    else:
        try:
            llm_client_live = GroqClient()
        except LLMClientError as exc:
            print(f"Configuration error: {exc}", file=sys.stderr)
            return 2
        edition, summary = run_editorial_graph(
            date_key=date_key,
            seen_store=seen_store,
            llm_client=llm_client_live,
            checkpoint_db=checkpoint_db,
            trace_dir=trace_dir,
        )

    output_path.parent.mkdir(parents=True, exist_ok=True)
    if getattr(args, "compact_bodies", False):
        compact_articles = [
            a.model_copy(update={"verbatim_body_md": ""}) for a in edition.articles
        ]
        edition = edition.model_copy(update={"articles": compact_articles})
    output_path.write_text(edition.model_dump_json(indent=2), encoding="utf-8")
    seen_store.save(seen_path)
    print(f"Graph Status: {edition.status.value} -> wrote {output_path}")
    print(
        f"Deep: {len(edition.articles)} | Quick: {len(edition.quick_reads)} "
        f"| Picks: {len(edition.ai_picks)}"
    )
    print(f"Trace Summary: {json.dumps(summary)}")
    return 0


def _cmd_build_syllabus(args: argparse.Namespace) -> int:
    output_path = Path(args.output)
    bundle = build_syllabus(offline=bool(args.offline_fixtures))
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(bundle.model_dump_json(indent=2), encoding="utf-8")
    total_lessons = sum(len(t.lessons) for t in bundle.tracks)
    print(f"Syllabus: {len(bundle.tracks)} tracks, {total_lessons} lessons -> {output_path}")
    return 0


def _build_editions_pool(
    *,
    primary_edition: DailyEdition,
    date_key: str,
    offline_fixtures: bool,
    pool_size: int = 3,
) -> EditionsPool:
    """Build 3 distinct editions for the Today Refresh button."""
    editions: list[DailyEdition] = [primary_edition]
    used_urls: set[str] = {
        canonicalize_url(a.canonical_url) for a in primary_edition.articles
    } | {canonicalize_url(q.canonical_url) for q in primary_edition.quick_reads}

    base_date = datetime.strptime(date_key, "%Y-%m-%d")

    if offline_fixtures:
        candidates, extracted = _offline_fixture_bundle()
        offline_bodies = {url: res.verbatim_body_md for url, res in extracted.items()}

        def _offline_extract(url: str) -> ExtractionResult:
            canonical = canonicalize_url(url)
            if canonical not in extracted:
                raise ExtractionError(canonical, "Unavailable in offline fixtures")
            return extracted[canonical]

        for offset in range(1, pool_size):
            alt_date = (base_date - timedelta(days=offset)).strftime("%Y-%m-%d")
            alt = assemble_fallback_edition(
                date_key=alt_date,
                candidates=candidates,
                extract_fn=_offline_extract,
                offline_fallback_bodies=offline_bodies,
            )
            compact_articles = [
                a.model_copy(update={"verbatim_body_md": ""}) for a in alt.articles
            ]
            editions.append(alt.model_copy(update={"articles": compact_articles}))
    else:
        with httpx.Client(timeout=8.0) as http_client:
            pool_seen = SeenStore()
            pool_seen.mark_seen(list(used_urls), date_key)
            all_candidates = fetch_candidates(
                seen_store=pool_seen,
                http_client=http_client,
                include_live_feeds=True,
                max_per_slot=10,
            )
            cache: dict[str, ExtractionResult | ExtractionError] = {}

            def _live_extract(url: str) -> ExtractionResult:
                return fetch_and_extract_article(url, http_client=http_client)

            for offset in range(1, pool_size):
                alt_date = (base_date - timedelta(days=offset)).strftime("%Y-%m-%d")
                unseen_cands = [
                    c for c in all_candidates if canonicalize_url(c.canonical_url) not in used_urls
                ]
                ordered_cands = unseen_cands + [
                    c for c in all_candidates if canonicalize_url(c.canonical_url) in used_urls
                ]
                try:
                    alt = assemble_fallback_edition(
                        date_key=alt_date,
                        candidates=ordered_cands,
                        extract_fn=_live_extract,
                        extraction_cache=cache,
                    )
                except ExtractionError:
                    break
                for a in alt.articles:
                    used_urls.add(canonicalize_url(a.canonical_url))
                for q in alt.quick_reads:
                    used_urls.add(canonicalize_url(q.canonical_url))
                compact_articles = [
                    a.model_copy(update={"verbatim_body_md": ""}) for a in alt.articles
                ]
                editions.append(alt.model_copy(update={"articles": compact_articles}))

    return EditionsPool(
        schema_version=SCHEMA_VERSION,
        date_key=date_key,
        generated_at=datetime.now(UTC),
        editions=editions,
    )


def _cmd_publish_site(args: argparse.Namespace) -> int:
    site_dir = Path(args.site_dir)
    site_dir.mkdir(parents=True, exist_ok=True)
    date_key: str = args.date or datetime.now(UTC).strftime("%Y-%m-%d")
    graph_args = argparse.Namespace(
        date=date_key,
        output=str(site_dir / "daily_edition.json"),
        seen_file=args.seen_file,
        checkpoint_db=(
            str(Path(args.seen_file).parent / "graph_ckpt.sqlite")
            if not args.offline_fixtures
            else None
        ),
        trace_dir=None,
        offline_fixtures=args.offline_fixtures,
        compact_bodies=True,
    )
    rc = _cmd_run_graph(graph_args)
    if rc != 0:
        return rc

    primary_edition = DailyEdition.model_validate_json(
        (site_dir / "daily_edition.json").read_text(encoding="utf-8")
    )
    pool = _build_editions_pool(
        primary_edition=primary_edition,
        date_key=date_key,
        offline_fixtures=bool(args.offline_fixtures),
        pool_size=3,
    )
    (site_dir / "editions_pool.json").write_text(pool.model_dump_json(indent=2), encoding="utf-8")
    print(f"Editions Pool: {len(pool.editions)} editions -> {site_dir / 'editions_pool.json'}")

    syllabus_args = argparse.Namespace(
        output=str(site_dir / "syllabus.json"),
        offline_fixtures=args.offline_fixtures,
    )
    rc = _cmd_build_syllabus(syllabus_args)
    if rc != 0:
        return rc
    index_html = (
        "<!DOCTYPE html><html lang='en'><head><meta charset='utf-8'>"
        "<title>Daily Signal Artifacts</title></head><body>"
        "<h1>Daily Signal Static Feed</h1>"
        "<ul>"
        "<li><a href='daily_edition.json'>daily_edition.json</a></li>"
        "<li><a href='editions_pool.json'>editions_pool.json</a></li>"
        "<li><a href='syllabus.json'>syllabus.json</a></li>"
        "</ul></body></html>\n"
    )
    (site_dir / "index.html").write_text(index_html, encoding="utf-8")
    return 0


def main(argv: Sequence[str] | None = None) -> int:
    parser = argparse.ArgumentParser(prog="agent-engine")
    sub = parser.add_subparsers(dest="command", required=True)

    run_parser = sub.add_parser("run", help="Run one bounded curation loop and emit JSON.")
    run_parser.add_argument("--date", default=None, help="Edition date (YYYY-MM-DD).")
    run_parser.add_argument(
        "--output",
        default="output/daily_edition.json",
        help="Output path for daily_edition.json.",
    )
    run_parser.add_argument(
        "--seen-file",
        default="output/seen_items.json",
        help="Path for seen_items.json dedup store.",
    )
    run_parser.add_argument(
        "--offline-fixtures",
        action="store_true",
        help="Run end-to-end against bundled offline HTML fixtures.",
    )

    graph_parser = sub.add_parser(
        "run-graph",
        help="Run the LangGraph StateGraph editorial pipeline.",
    )
    graph_parser.add_argument("--date", default=None, help="Edition date (YYYY-MM-DD).")
    graph_parser.add_argument("--output", default="output/daily_edition.json")
    graph_parser.add_argument("--seen-file", default="output/seen_items.json")
    graph_parser.add_argument("--checkpoint-db", default=None)
    graph_parser.add_argument("--trace-dir", default=None)
    graph_parser.add_argument("--offline-fixtures", action="store_true")

    syllabus_parser = sub.add_parser(
        "build-syllabus",
        help="Build strictly verified syllabus.json for Learn tab starter tracks.",
    )
    syllabus_parser.add_argument("--output", default="output/syllabus.json")
    syllabus_parser.add_argument("--offline-fixtures", action="store_true")

    publish_parser = sub.add_parser(
        "publish-site",
        help="Build daily_edition.json, syllabus.json, and index.html for GitHub Pages.",
    )
    publish_parser.add_argument("--date", default=None)
    publish_parser.add_argument("--site-dir", default="../docs-site")
    publish_parser.add_argument("--seen-file", default="output/seen_items.json")
    publish_parser.add_argument("--offline-fixtures", action="store_true")

    bench_parser = sub.add_parser(
        "benchmark",
        help="Measure Attempt 1 vs. Attempt 3 pass rate across loop scenarios.",
    )
    bench_parser.add_argument(
        "--live-groq",
        action="store_true",
        help="Run benchmark against live Groq API using GROQ_API_KEY.",
    )

    args = parser.parse_args(argv)
    if args.command == "run":
        return _cmd_run(args)
    if args.command == "run-graph":
        return _cmd_run_graph(args)
    if args.command == "build-syllabus":
        return _cmd_build_syllabus(args)
    if args.command == "publish-site":
        return _cmd_publish_site(args)
    if args.command == "benchmark":
        run_benchmark(live_groq=bool(args.live_groq))
        return 0
    return 1


if __name__ == "__main__":
    sys.exit(main())
