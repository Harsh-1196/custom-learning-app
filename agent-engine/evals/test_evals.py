"""30-item adversarial eval suite (docs/SPEC.md Section 5.3)."""

from __future__ import annotations

import json
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

import pytest

from agent_engine.extractor import (
    ExtractionError,
    ExtractionResult,
    check_balanced_code_fences,
    compute_content_sha256,
    estimate_read_time_min,
    extract_default_lead_excerpt,
    extract_from_html,
)
from agent_engine.feeds import SeenStore, canonicalize_url, hash_url
from agent_engine.graph import MAX_CRITIC_CYCLES, heuristic_anti_hype_critic, run_editorial_graph
from agent_engine.llm_client import LLMResponse
from agent_engine.schemas import (
    AiPickItem,
    ArticleItem,
    ArticleSlot,
    BookHook,
    CandidateArticle,
    DailyEdition,
    EditionStatus,
    HistoryHighlight,
)

DATASET_PATH = Path(__file__).parent / "dataset_30.json"


def _load_dataset() -> list[dict[str, Any]]:
    raw: dict[str, Any] = json.loads(DATASET_PATH.read_text(encoding="utf-8"))
    items: list[dict[str, Any]] = list(raw["items"])
    return items


def _make_single_item_edition(item: dict[str, Any]) -> DailyEdition:
    """Wrap one eval item into a valid 3-article edition for critic scoring."""
    target_slot = ArticleSlot(str(item["slot"]))
    body = str(item["body_md"])
    filler_body = (
        "This neutral baseline article discusses systems architecture, interface contracts, "
        "memory bandwidth tradeoffs, and consistent measurement practices across distributed "
        "software pipelines."
    )
    articles: list[ArticleItem] = []
    for idx, slot in enumerate(
        (ArticleSlot.TECH_HISTORY, ArticleSlot.AI_ENG, ArticleSlot.STARTUP_PROD)
    ):
        is_target = slot == target_slot
        art_body = body if is_target else filler_body
        articles.append(
            ArticleItem(
                id=f"eval-{idx}",
                slot=slot,
                title=str(item["title"]) if is_target else f"Baseline {slot.value}",
                source_name="Eval",
                canonical_url=str(item["url"]) if is_target else f"https://example.org/base-{idx}",
                lead_excerpt=extract_default_lead_excerpt(art_body),
                takeaway_note=(
                    "Keep systems simple and measurable."
                    if slot == ArticleSlot.STARTUP_PROD
                    else None
                ),
                read_time_min=estimate_read_time_min(art_body),
                verbatim_body_md=art_body,
                content_sha256=compute_content_sha256(art_body),
            )
        )
    return DailyEdition(
        date_key="2026-12-27",
        status=EditionStatus.READY,
        articles=articles,
        ai_picks=[
            AiPickItem(
                id="p1",
                title="vLLM",
                source_name="GitHub",
                canonical_url="https://github.com/vllm-project/vllm",
                what_it_is="LLM serving engine.",
                why_it_matters="Efficient KV caching.",
            ),
            AiPickItem(
                id="p2",
                title="smolagents",
                source_name="GitHub",
                canonical_url="https://github.com/huggingface/smolagents",
                what_it_is="Minimal agent library.",
                why_it_matters="Transparent loops.",
            ),
        ],
        history_highlight=HistoryHighlight(year=1971, title="Unix", narrative="Released."),
        book_hook=BookHook(book_title="DDIA", author="Kleppmann", hook="Handle faults."),
        dsa_anchor="Sliding Window",
        exercise_cue="10-minute walk",
        generated_at=datetime.now(UTC),
    )


def test_dataset_has_exact_30_items_with_10_per_class() -> None:
    items = _load_dataset()
    assert len(items) == 30
    assert sum(1 for i in items if i["category"] == "high_signal") == 10
    assert sum(1 for i in items if i["category"] == "hype_clickbait") == 10
    assert sum(1 for i in items if i["category"] == "invalid_broken") == 10


def test_anti_hype_critic_precision_and_recall_on_20_items() -> None:
    items = _load_dataset()
    tp = fp = tn = fn = 0

    for item in items:
        if item["category"] not in {"high_signal", "hype_clickbait"}:
            continue
        edition = _make_single_item_edition(item)
        verdict = heuristic_anti_hype_critic(edition)
        target_slot = ArticleSlot(str(item["slot"]))
        critique = next(c for c in verdict.critiques if c.slot == target_slot)
        predicted_hype = not critique.passed
        actual_hype = item["category"] == "hype_clickbait"

        if predicted_hype and actual_hype:
            tp += 1
        elif predicted_hype and not actual_hype:
            fp += 1
        elif not predicted_hype and actual_hype:
            fn += 1
        else:
            tn += 1

    precision = tp / (tp + fp) if (tp + fp) else 0.0
    recall = tp / (tp + fn) if (tp + fn) else 0.0
    assert precision >= 0.90, f"Precision too low: {precision:.2f} (tp={tp}, fp={fp})"
    assert recall >= 0.90, f"Recall too low: {recall:.2f} (tp={tp}, fn={fn})"


def test_deterministic_gate_rejects_all_10_invalid_broken_items() -> None:
    items = _load_dataset()
    seen = SeenStore()
    seen.mark_seen(["https://example.org/eval/hs-01"], "2026-12-26")

    rejected = 0
    for item in items:
        if item["category"] != "invalid_broken":
            continue
        url = canonicalize_url(str(item["url"]))
        if seen.contains(url):
            rejected += 1
            continue
        if "raw_md" in item:
            if not check_balanced_code_fences(str(item["raw_md"])):
                rejected += 1
            continue
        with pytest.raises(ExtractionError):
            extract_from_html(
                html=str(item["html"]),
                canonical_url=url,
                http_status=int(item["http_status"]),
            )
        rejected += 1

    assert rejected == 10


def test_langgraph_eval_trajectory_swap_only_and_zero_altered_bodies(tmp_path: Path) -> None:
    items = _load_dataset()
    by_id = {i["id"]: i for i in items}
    hs_tech = by_id["hs-05"]
    hy_ai = by_id["hy-01"]
    hs_ai = by_id["hs-01"]
    hs_start = by_id["hs-09"]

    candidates = [
        CandidateArticle(
            title=str(rec["title"]),
            source_name="Eval",
            canonical_url=str(rec["url"]),
            url_hash=hash_url(str(rec["url"])),
            slot_hint=ArticleSlot(str(rec["slot"])),
            rss_snippet=extract_default_lead_excerpt(str(rec["body_md"])),
            preset_takeaway=(
                "Keep daily learning small enough to repeat on tired days."
                if rec["slot"] == "STARTUP_PROD"
                else None
            ),
        )
        for rec in (hs_tech, hy_ai, hs_ai, hs_start)
    ]

    extracted_map: dict[str, ExtractionResult] = {}
    for rec in (hs_tech, hy_ai, hs_ai, hs_start):
        body = str(rec["body_md"])
        url = canonicalize_url(str(rec["url"]))
        extracted_map[url] = ExtractionResult(
            canonical_url=url,
            http_status=200,
            title=str(rec["title"]),
            author="Eval Author",
            verbatim_body_md=body,
            content_sha256=compute_content_sha256(body),
            word_count=len(body.split()),
            read_time_min=estimate_read_time_min(body),
            code_fences_balanced=True,
            is_paywalled=False,
        )

    def _extract(url: str) -> ExtractionResult:
        return extracted_map[canonicalize_url(url)]

    def _draft(ai_rec: dict[str, Any]) -> str:
        return json.dumps(
            {
                "articles": [
                    {
                        "slot": "TECH_HISTORY",
                        "candidate_url": hs_tech["url"],
                        "title": hs_tech["title"],
                        "lead_excerpt": extract_default_lead_excerpt(str(hs_tech["body_md"])),
                        "takeaway_note": None,
                    },
                    {
                        "slot": "AI_ENG",
                        "candidate_url": ai_rec["url"],
                        "title": ai_rec["title"],
                        "lead_excerpt": extract_default_lead_excerpt(str(ai_rec["body_md"])),
                        "takeaway_note": None,
                    },
                    {
                        "slot": "STARTUP_PROD",
                        "candidate_url": hs_start["url"],
                        "title": hs_start["title"],
                        "lead_excerpt": extract_default_lead_excerpt(str(hs_start["body_md"])),
                        "takeaway_note": (
                            "Keep daily learning small enough to repeat on tired days."
                        ),
                    },
                ],
                "ai_picks": [
                    {
                        "id": "p1",
                        "title": "vLLM",
                        "source_name": "GitHub",
                        "canonical_url": "https://github.com/vllm-project/vllm",
                        "what_it_is": "LLM serving engine.",
                        "why_it_matters": "Efficient KV caching.",
                    },
                    {
                        "id": "p2",
                        "title": "smolagents",
                        "source_name": "GitHub",
                        "canonical_url": "https://github.com/huggingface/smolagents",
                        "what_it_is": "Minimal agent library.",
                        "why_it_matters": "Transparent loops.",
                    },
                ],
                "history_highlight": {
                    "year": 1971,
                    "title": "Unix",
                    "narrative": "First edition released.",
                },
                "maker_spark": {
                    "title": "E-Ink Focus Board",
                    "platform": "Raspberry Pi",
                    "idea": "Show one daily cue.",
                    "difficulty": "Beginner",
                },
                "book_hook": {
                    "book_title": "DDIA",
                    "author": "Kleppmann",
                    "hook": "Reliability handles faults gracefully.",
                },
                "dsa_anchor": "Sliding Window",
                "exercise_cue": "10-minute walk",
            }
        )

    class SwapLLM:
        def __init__(self) -> None:
            self.calls = 0

        def complete_json(
            self,
            messages: list[dict[str, str]],
            temperature: float = 0.2,
        ) -> LLMResponse:
            self.calls += 1
            content = _draft(hy_ai) if self.calls == 1 else _draft(hs_ai)
            return LLMResponse(
                content=content,
                prompt_tokens=200,
                completion_tokens=150,
                total_tokens=350,
                model="eval-mock",
            )

    llm = SwapLLM()
    edition, summary = run_editorial_graph(
        date_key="2026-12-27",
        seen_store=SeenStore(),
        llm_client=llm,
        extract_fn=_extract,
        injected_candidates=candidates,
        checkpoint_db=tmp_path / "eval_ckpt.sqlite",
        trace_dir=tmp_path / "traces",
    )

    assert edition.status == EditionStatus.READY
    assert summary["critic_swaps"] == 1
    assert summary["critic_cycle"] <= MAX_CRITIC_CYCLES
    assert summary["total_tokens"] < 25_000
    ai_article = next(a for a in edition.articles if a.slot == ArticleSlot.AI_ENG)
    assert ai_article.canonical_url == canonicalize_url(str(hs_ai["url"]))
    assert ai_article.content_sha256 == compute_content_sha256(str(hs_ai["body_md"]))
    assert ai_article.verbatim_body_md == str(hs_ai["body_md"])
