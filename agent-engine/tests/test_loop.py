"""Unit tests for the pure-Python bounded 3-retry loop and silent fallback."""

from __future__ import annotations

import json
from typing import Any

from agent_engine.cli import _offline_fixture_bundle, _valid_draft_dict, run_benchmark
from agent_engine.extractor import (
    ExtractionError,
    ExtractionResult,
    compute_content_sha256,
    extract_default_lead_excerpt,
)
from agent_engine.feeds import SeenStore, canonicalize_url
from agent_engine.llm_client import LLMResponse
from agent_engine.loop import MAX_RETRIES, run_curation_loop
from agent_engine.schemas import ArticleSlot, EditionStatus


class RecordingMockLLM:
    def __init__(self, responses: list[str]) -> None:
        self._responses = responses
        self.calls: list[list[dict[str, str]]] = []

    def complete_json(
        self,
        messages: list[dict[str, str]],
        temperature: float = 0.2,
    ) -> LLMResponse:
        # Snapshot message list so assertions inspect what each attempt actually received.
        self.calls.append([dict(m) for m in messages])
        idx = min(len(self.calls) - 1, len(self._responses) - 1)
        content = self._responses[idx]
        return LLMResponse(
            content=content,
            prompt_tokens=100,
            completion_tokens=50,
            total_tokens=150,
            model="mock-groq",
        )


def _setup_fixture_env() -> tuple[Any, dict[str, ExtractionResult], Any]:
    candidates, extracted = _offline_fixture_bundle()

    def extract_fn(url: str) -> ExtractionResult:
        canonical = canonicalize_url(url)
        if canonical not in extracted:
            raise ExtractionError(canonical, "Soft paywall detected")
        return extracted[canonical]

    return candidates, extracted, extract_fn


def test_clean_attempt_one_pass_preserves_verbatim_body_byte_for_byte() -> None:
    candidates, extracted, extract_fn = _setup_fixture_env()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    startup_url = "https://example.org/essays/small-daily-systems"

    draft_json = json.dumps(
        _valid_draft_dict(
            tech_url,
            extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md),
            ai_url,
            extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md),
            startup_url,
            extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md),
            include_spark=True,
        )
    )

    llm = RecordingMockLLM([draft_json])
    seen = SeenStore()
    edition, report = run_curation_loop(
        date_key="2026-12-27",
        candidates=candidates,
        seen_store=seen,
        llm_client=llm,
        extract_fn=extract_fn,
    )

    assert edition.status == EditionStatus.READY
    assert report.succeeded_on_attempt == 1
    assert report.attempt_count == 1
    assert report.used_fallback is False
    assert len(llm.calls) == 1

    for article in edition.articles:
        expected = extracted[article.canonical_url]
        assert article.verbatim_body_md == expected.verbatim_body_md
        assert article.content_sha256 == compute_content_sha256(expected.verbatim_body_md)
        assert seen.contains(article.canonical_url)
        if article.slot == ArticleSlot.STARTUP_PROD:
            assert article.takeaway_note is not None
        else:
            assert article.takeaway_note is None


def test_retry_feedback_recovers_from_paraphrased_excerpt() -> None:
    candidates, extracted, extract_fn = _setup_fixture_env()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_ex = extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    paraphrased = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            "An LLM-rewritten summary describing paged KV caches for transformers.",
            startup_url,
            startup_ex,
        )
    )
    corrected = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
            include_spark=True,
        )
    )

    llm = RecordingMockLLM([paraphrased, corrected])
    edition, report = run_curation_loop(
        date_key="2026-12-27",
        candidates=candidates,
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=extract_fn,
    )

    assert edition.status == EditionStatus.READY
    assert report.succeeded_on_attempt == 2
    assert report.attempt_count == 2
    assert report.attempts[0].passed is False
    assert any("paraphrased" in e.lower() for e in report.attempts[0].errors)
    # Verify exact validator feedback was injected into Attempt 2 prompt history
    feedback_prompt = llm.calls[1][-1]["content"]
    assert "lead_excerpt" in feedback_prompt
    assert "paraphrased" in feedback_prompt.lower()


def test_retry_feedback_swaps_paywalled_url_and_recovers_on_attempt_three() -> None:
    candidates, extracted, extract_fn = _setup_fixture_env()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_alt_url = "https://example.org/ai/continuous-batching-notes"
    paywall_url = "https://example.org/ai/paywalled-clickbait"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_alt_ex = extract_default_lead_excerpt(extracted[ai_alt_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    paywalled = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            paywall_url,
            "Subscribe to continue reading this members-only story.",
            startup_url,
            startup_ex,
        )
    )
    hallucinated = json.dumps(
        _valid_draft_dict(
            "https://example.org/not-in-pool",
            tech_ex,
            ai_alt_url,
            ai_alt_ex,
            startup_url,
            startup_ex,
        )
    )
    corrected = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_alt_url,
            ai_alt_ex,
            startup_url,
            startup_ex,
            include_spark=True,
        )
    )

    llm = RecordingMockLLM([paywalled, hallucinated, corrected])
    edition, report = run_curation_loop(
        date_key="2026-12-27",
        candidates=candidates,
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=extract_fn,
    )

    assert edition.status == EditionStatus.READY
    assert report.succeeded_on_attempt == 3
    assert report.attempt_count == 3
    assert any("paywall" in e.lower() for e in report.attempts[0].errors)
    assert any("not in the provided candidate pool" in e.lower() for e in report.attempts[1].errors)


def test_bounded_three_retry_ceiling_triggers_silent_fallback() -> None:
    candidates, _, extract_fn = _setup_fixture_env()
    llm = RecordingMockLLM(["not json", "{bad", '{"articles": []}'])
    seen = SeenStore()

    edition, report = run_curation_loop(
        date_key="2026-12-27",
        candidates=candidates,
        seen_store=seen,
        llm_client=llm,
        extract_fn=extract_fn,
        max_retries=MAX_RETRIES,
    )

    assert len(llm.calls) == MAX_RETRIES
    assert report.attempt_count == MAX_RETRIES
    assert report.succeeded_on_attempt is None
    assert report.used_fallback is True
    assert edition.status == EditionStatus.FALLBACK
    assert len(edition.articles) == 3
    assert all(seen.contains(a.canonical_url) for a in edition.articles)


def test_benchmark_attempt_three_beats_attempt_one() -> None:
    summary = run_benchmark(live_groq=False)
    assert summary["attempt_3_pass_rate"] > summary["attempt_1_pass_rate"]
    assert summary["fallback_count"] == 1


def test_malformed_url_triggers_retry_instead_of_crash() -> None:
    candidates, extracted, extract_fn = _setup_fixture_env()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_ex = extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    bad_url = json.dumps(
        _valid_draft_dict(
            "http://[broken-ipv6",
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
            include_spark=True,
        )
    )
    corrected = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
            include_spark=True,
        )
    )
    llm = RecordingMockLLM([bad_url, corrected])
    edition, report = run_curation_loop(
        date_key="2026-12-27",
        candidates=candidates,
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=extract_fn,
    )
    assert edition.status == EditionStatus.READY
    assert report.succeeded_on_attempt == 2
    assert any("malformed candidate_url" in e.lower() for e in report.attempts[0].errors)


def test_maker_spark_schedule_enforced() -> None:
    candidates, extracted, extract_fn = _setup_fixture_env()
    tech_url = "https://example.org/history/bell-labs-unix"
    ai_url = "https://example.org/ai/kv-cache-paged-attention"
    startup_url = "https://example.org/essays/small-daily-systems"

    tech_ex = extract_default_lead_excerpt(extracted[tech_url].verbatim_body_md)
    ai_ex = extract_default_lead_excerpt(extracted[ai_url].verbatim_body_md)
    startup_ex = extract_default_lead_excerpt(extracted[startup_url].verbatim_body_md)

    # Sunday 2026-12-27 requires maker_spark != None.
    missing_spark = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
            include_spark=False,
        )
    )
    with_spark = json.dumps(
        _valid_draft_dict(
            tech_url,
            tech_ex,
            ai_url,
            ai_ex,
            startup_url,
            startup_ex,
            include_spark=True,
        )
    )
    llm = RecordingMockLLM([missing_spark, with_spark])
    edition, report = run_curation_loop(
        date_key="2026-12-27",
        candidates=candidates,
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=extract_fn,
    )
    assert edition.status == EditionStatus.READY
    assert edition.maker_spark is not None
    assert report.succeeded_on_attempt == 2
    assert any("maker spark" in e.lower() for e in report.attempts[0].errors)
