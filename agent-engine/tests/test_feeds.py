"""Unit tests for URL canonicalization, dedup store, and resilient RSS ingestion."""

from __future__ import annotations

from pathlib import Path

import httpx

from agent_engine.feeds import (
    FeedSource,
    SeenStore,
    canonicalize_url,
    fetch_candidates,
    hash_url,
    parse_feed_entries,
)
from agent_engine.schemas import ArticleSlot

FIXTURES = Path(__file__).parent / "fixtures"


def test_canonicalize_url_strips_tracking_and_trailing_slash() -> None:
    a = canonicalize_url(
        "HTTPS://Example.org/ai/kv-cache-paged-attention/?utm_source=rss&utm_medium=feed#top"
    )
    b = canonicalize_url("https://example.org/ai/kv-cache-paged-attention?ref=twitter")
    assert a == "https://example.org/ai/kv-cache-paged-attention"
    assert a == b
    assert hash_url(a) == hash_url(b)


def test_parse_feed_entries_produces_canonical_candidates() -> None:
    xml = (FIXTURES / "sample_rss.xml").read_text(encoding="utf-8")
    entries = parse_feed_entries(xml, "Sample Feed", ArticleSlot.AI_ENG)
    assert len(entries) == 2
    assert entries[0].canonical_url == entries[1].canonical_url
    assert entries[0].url_hash == entries[1].url_hash


def test_seen_store_dedup_roundtrip_and_pre_llm_filtering(tmp_path: Path) -> None:
    store_path = tmp_path / "seen_items.json"
    store = SeenStore()
    seen_url = "https://paulgraham.com/ds.html?utm_source=test"
    store.mark_seen([seen_url], "2026-12-27")
    store.save(store_path)

    reloaded = SeenStore.load(store_path)
    assert reloaded.contains("https://paulgraham.com/ds.html")

    candidates = fetch_candidates(reloaded, include_live_feeds=False)
    urls = {c.canonical_url for c in candidates}
    assert "https://paulgraham.com/ds.html" not in urls
    assert {c.slot_hint for c in candidates} == {
        ArticleSlot.TECH_HISTORY,
        ArticleSlot.AI_ENG,
        ArticleSlot.STARTUP_PROD,
    }


def test_dead_rss_feed_fails_silently_and_falls_back_to_evergreen() -> None:
    xml = (FIXTURES / "sample_rss.xml").read_text(encoding="utf-8")

    def handler(request: httpx.Request) -> httpx.Response:
        if "dead" in str(request.url):
            return httpx.Response(500, text="Internal Server Error")
        if "timeout" in str(request.url):
            raise httpx.ReadTimeout("timed out")
        return httpx.Response(200, text=xml)

    feeds = (
        FeedSource("Dead Feed", "https://dead.example.org/rss", ArticleSlot.TECH_HISTORY),
        FeedSource("Timeout Feed", "https://timeout.example.org/rss", ArticleSlot.STARTUP_PROD),
        FeedSource("Good Feed", "https://good.example.org/rss", ArticleSlot.AI_ENG),
    )

    transport = httpx.MockTransport(handler)
    with httpx.Client(transport=transport) as client:
        candidates = fetch_candidates(
            seen_store=SeenStore(),
            http_client=client,
            include_live_feeds=True,
            feeds=feeds,
        )

    urls = {c.canonical_url for c in candidates}
    # Good feed entry survived and duplicate tracking variant collapsed once
    assert "https://example.org/ai/kv-cache-paged-attention" in urls
    assert (
        sum(
            1
            for c in candidates
            if c.canonical_url == "https://example.org/ai/kv-cache-paged-attention"
        )
        == 1
    )
    # Dead/timeout feeds did not crash; evergreen filled all 3 slots
    assert {c.slot_hint for c in candidates} == {
        ArticleSlot.TECH_HISTORY,
        ArticleSlot.AI_ENG,
        ArticleSlot.STARTUP_PROD,
    }


def test_hash_url_ignores_scheme_and_www_for_dedup() -> None:
    assert hash_url("http://www.paulgraham.com/ds.html") == hash_url(
        "https://paulgraham.com/ds.html"
    )


def test_corrupted_seen_store_loads_empty_silently(tmp_path: Path) -> None:
    bad_path = tmp_path / "seen_items.json"
    bad_path.write_text("{not valid json", encoding="utf-8")
    loaded = SeenStore.load(bad_path)
    assert len(loaded) == 0
