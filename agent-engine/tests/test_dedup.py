"""Unit tests for zero-token semantic deduplication."""

from __future__ import annotations

from agent_engine.dedup import SemanticDeduplicator, compute_text_fingerprint, cosine_similarity
from agent_engine.feeds import hash_url
from agent_engine.schemas import ArticleSlot, CandidateArticle


def _cand(title: str, snippet: str, url: str) -> CandidateArticle:
    return CandidateArticle(
        title=title,
        source_name="Test",
        canonical_url=url,
        url_hash=hash_url(url),
        slot_hint=ArticleSlot.AI_ENG,
        rss_snippet=snippet,
    )


def test_cosine_similarity_high_for_rewrites_and_low_for_distinct() -> None:
    sim_dup = cosine_similarity(
        "PagedAttention reduces KV cache memory waste in LLM inference serving",
        "LLM inference serving cuts KV cache memory waste with PagedAttention",
    )
    sim_diff = cosine_similarity(
        "PagedAttention reduces KV cache memory waste in LLM inference serving",
        "Bell Labs released the first edition of Unix pipes for text streams",
    )
    assert sim_dup > 0.72
    assert sim_diff < 0.25


def test_filter_candidates_drops_near_duplicate_rewrite() -> None:
    dedup = SemanticDeduplicator(
        recent_texts=["PagedAttention cuts KV cache memory waste in LLM serving"],
        threshold=0.65,
    )
    cands = [
        _cand(
            "PagedAttention Cuts KV Cache Memory Waste in LLM Serving",
            "How paged blocks help serving throughput",
            "https://example.org/blog-a/paged-attention",
        ),
        _cand(
            "Unix Pipes Composable Text Streams",
            "Doug McIlroy proposed chaining small tools over stdin and stdout.",
            "https://example.org/blog-b/unix-pipes",
        ),
    ]
    kept, dropped = dedup.filter_candidates(cands)
    assert len(kept) == 1
    assert kept[0].canonical_url == "https://example.org/blog-b/unix-pipes"
    assert len(dropped) == 1
    assert len(compute_text_fingerprint("hello world")) == 64
