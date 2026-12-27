"""Unit tests for the LangGraph StateGraph editorial curation pipeline."""

from __future__ import annotations

import json
from pathlib import Path

from agent_engine.cli import _offline_fixture_bundle, _valid_draft_dict
from agent_engine.extractor import (
    ExtractionError,
    ExtractionResult,
    compute_content_sha256,
    extract_default_lead_excerpt,
)
from agent_engine.feeds import SeenStore, canonicalize_url
from agent_engine.graph import MAX_CRITIC_CYCLES, MAX_VALIDATION_RETRIES, run_editorial_graph
from agent_engine.llm_client import LLMResponse
from agent_engine.schemas import (
    ArticleCritique,
    ArticleSlot,
    CriticVerdict,
    DailyEdition,
    EditionStatus,
)


class ScriptedGraphLLM:
    def __init__(self, responses: list[str]) -> None:
        self._responses = responses
        self.calls: list[list[dict[str, str]]] = []

    def complete_json(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
    ) -> LLMResponse:
        self.calls.append([dict(m) for m in messages])
        idx = min(len(self.calls) - 1, len(self._responses) - 1)
        return LLMResponse(
            content=self._responses[idx],
            prompt_tokens=120,
            completion_tokens=80,
            total_tokens=200,
            model="mock-groq-graph",
        )


def test_graph_critic_rejects_and_swaps_without_rewriting_body(tmp_path: Path) -> None:
    candidates, extracted = _offline_fixture_bundle()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    ai_alt_url = "https://example.org/ai/continuous-batching-notes"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_ex = extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md)
    ai_alt_ex = extract_default_lead_excerpt(extracted[ai_alt_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    first_draft = json.dumps(
        _valid_draft_dict(
            tech_url, tech_ex, ai_url, ai_ex, startup_url, startup_ex, include_spark=True
        )
    )
    swapped_draft = json.dumps(
        _valid_draft_dict(
            tech_url, tech_ex, ai_alt_url, ai_alt_ex, startup_url, startup_ex, include_spark=True
        )
    )

    def extract_fn(url: str) -> ExtractionResult:
        canonical = canonicalize_url(url)
        if canonical not in extracted:
            raise ExtractionError(canonical, "Unavailable fixture")
        return extracted[canonical]

    def strict_critic(edition: DailyEdition) -> CriticVerdict:
        critiques: list[ArticleCritique] = []
        for art in edition.articles:
            is_bad = art.canonical_url == ai_url
            critiques.append(
                ArticleCritique(
                    slot=art.slot,
                    candidate_url=art.canonical_url,
                    score=4.5 if is_bad else 8.8,
                    passed=not is_bad,
                    critique_notes="Swap to another original AI article." if is_bad else "Strong.",
                )
            )
        return CriticVerdict(critiques=critiques, all_passed=all(c.passed for c in critiques))

    ckpt = tmp_path / "graph_ckpt.sqlite"
    trace_dir = tmp_path / "traces"
    llm = ScriptedGraphLLM([first_draft, swapped_draft])

    edition, summary = run_editorial_graph(
        date_key="2026-12-27",
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=extract_fn,
        critic_fn=strict_critic,
        injected_candidates=candidates,
        checkpoint_db=ckpt,
        trace_dir=trace_dir,
    )

    assert edition.status == EditionStatus.READY
    assert summary["used_fallback"] is False
    assert summary["critic_swaps"] == 1
    assert summary["critic_cycle"] == 1
    assert ckpt.exists()
    assert trace_dir.exists()
    assert list(trace_dir.glob("*.jsonl"))

    ai_art = next(a for a in edition.articles if a.slot == ArticleSlot.AI_ENG)
    assert ai_art.canonical_url == ai_alt_url
    assert ai_art.curation_score == 8.8
    assert ai_art.verbatim_body_md == extracted[ai_alt_url].verbatim_body_md
    assert ai_art.content_sha256 == compute_content_sha256(extracted[ai_alt_url].verbatim_body_md)


def test_graph_validation_retry_ceiling_falls_back_silently(tmp_path: Path) -> None:
    candidates, extracted = _offline_fixture_bundle()
    offline_bodies = {url: res.verbatim_body_md for url, res in extracted.items()}

    def extract_fn(url: str) -> ExtractionResult:
        canonical = canonicalize_url(url)
        if canonical not in extracted:
            raise ExtractionError(canonical, "Unavailable fixture")
        return extracted[canonical]

    llm = ScriptedGraphLLM(["{bad1", "{bad2", "{bad3", "{should_never_run"])
    edition, summary = run_editorial_graph(
        date_key="2026-12-27",
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=extract_fn,
        injected_candidates=candidates,
        offline_fallback_bodies=offline_bodies,
        checkpoint_db=tmp_path / "fallback.sqlite",
    )

    assert len(llm.calls) == MAX_VALIDATION_RETRIES
    assert edition.status == EditionStatus.FALLBACK
    assert summary["used_fallback"] is True
    assert len(edition.articles) == 3


def test_graph_critic_cycle_ceiling_falls_back_silently(tmp_path: Path) -> None:
    candidates, extracted = _offline_fixture_bundle()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    ai_alt_url = "https://example.org/ai/continuous-batching-notes"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_ex = extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md)
    ai_alt_ex = extract_default_lead_excerpt(extracted[ai_alt_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    d1 = json.dumps(
        _valid_draft_dict(
            tech_url, tech_ex, ai_url, ai_ex, startup_url, startup_ex, include_spark=True
        )
    )
    d2 = json.dumps(
        _valid_draft_dict(
            tech_url, tech_ex, ai_alt_url, ai_alt_ex, startup_url, startup_ex, include_spark=True
        )
    )

    def extract_fn(url: str) -> ExtractionResult:
        canonical = canonicalize_url(url)
        if canonical not in extracted:
            raise ExtractionError(canonical, "Unavailable fixture")
        return extracted[canonical]

    def always_fail_critic(edition: DailyEdition) -> CriticVerdict:
        return CriticVerdict(
            critiques=[
                ArticleCritique(
                    slot=a.slot,
                    candidate_url=a.canonical_url,
                    score=3.0 if a.slot == ArticleSlot.AI_ENG else 9.0,
                    passed=(a.slot != ArticleSlot.AI_ENG),
                    critique_notes=(
                        "Swap AI candidate." if a.slot == ArticleSlot.AI_ENG else "Strong."
                    ),
                )
                for a in edition.articles
            ],
            all_passed=False,
        )

    edition, summary = run_editorial_graph(
        date_key="2026-12-27",
        seen_store=SeenStore(),
        llm_client=ScriptedGraphLLM([d1, d2]),
        extract_fn=extract_fn,
        critic_fn=always_fail_critic,
        injected_candidates=candidates,
        checkpoint_db=tmp_path / "critic_cap.sqlite",
    )

    assert edition.status == EditionStatus.FALLBACK
    assert summary["critic_cycle"] == MAX_CRITIC_CYCLES
    assert summary["used_fallback"] is True
