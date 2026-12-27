"""Deterministic candidate ingestion, URL canonicalization, and dedup."""

from __future__ import annotations

import hashlib
import json
import logging
from dataclasses import dataclass
from importlib import resources
from pathlib import Path
from typing import Any
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

import feedparser
import httpx

from agent_engine.schemas import ArticleSlot, CandidateArticle, SeenItem

logger = logging.getLogger(__name__)

_TRACKING_PARAM_PREFIXES = ("utm_", "mc_", "oly_")
_TRACKING_PARAM_EXACT = frozenset({"ref", "source", "fbclid", "gclid", "igshid", "feature"})


@dataclass(frozen=True)
class FeedSource:
    name: str
    url: str
    slot_hint: ArticleSlot


DEFAULT_RSS_FEEDS: tuple[FeedSource, ...] = (
    FeedSource(
        name="Paul Graham",
        url="http://www.aaronsw.com/2002/feeds/pgessays.rss",
        slot_hint=ArticleSlot.STARTUP_PROD,
    ),
    FeedSource(
        name="Derek Sivers",
        url="https://sive.rs/en.atom",
        slot_hint=ArticleSlot.STARTUP_PROD,
    ),
    FeedSource(
        name="Julia Evans",
        url="https://jvns.ca/atom.xml",
        slot_hint=ArticleSlot.AI_ENG,
    ),
    FeedSource(
        name="Simon Willison TIL",
        url="https://til.simonwillison.net/tils.atom",
        slot_hint=ArticleSlot.AI_ENG,
    ),
    FeedSource(
        name="Hugging Face Blog",
        url="https://huggingface.co/blog/feed.xml",
        slot_hint=ArticleSlot.AI_ENG,
    ),
    FeedSource(
        name="IEEE Spectrum",
        url="https://spectrum.ieee.org/feeds/feed.rss",
        slot_hint=ArticleSlot.TECH_HISTORY,
    ),
)


def canonicalize_url(url: str) -> str:
    """Normalize URL by lowercasing scheme/host, removing tracking params & fragments."""
    raw = url.strip()
    parts = urlsplit(raw)
    scheme = parts.scheme.lower()
    netloc = parts.netloc.lower()
    # Strip default ports
    if (scheme == "http" and netloc.endswith(":80")) or (
        scheme == "https" and netloc.endswith(":443")
    ):
        netloc = netloc.rsplit(":", 1)[0]

    filtered_query = [
        (k, v)
        for k, v in parse_qsl(parts.query, keep_blank_values=False)
        if not (
            k.lower().startswith(_TRACKING_PARAM_PREFIXES)
            or k.lower() in _TRACKING_PARAM_EXACT
        )
    ]
    query = urlencode(sorted(filtered_query))

    path = parts.path or "/"
    if len(path) > 1 and path.endswith("/"):
        path = path.rstrip("/")

    return urlunsplit((scheme, netloc, path, query, ""))


def hash_url(canonical_url: str) -> str:
    """Hash URL ignoring scheme (http/https) and leading www. for reliable dedup."""
    parts = urlsplit(canonicalize_url(canonical_url))
    netloc = parts.netloc.removeprefix("www.")
    dedup_key = urlunsplit(("https", netloc, parts.path, parts.query, ""))
    return hashlib.sha256(dedup_key.encode("utf-8")).hexdigest()


class SeenStore:
    """Local JSON-backed store of already-displayed canonical URL hashes."""

    def __init__(self, items: list[SeenItem] | None = None) -> None:
        self._by_hash: dict[str, SeenItem] = {}
        for item in items or []:
            self._by_hash[item.url_hash] = item

    @classmethod
    def load(cls, path: Path) -> SeenStore:
        if not path.exists():
            return cls()
        try:
            raw = json.loads(path.read_text(encoding="utf-8"))
            if not isinstance(raw, list):
                logger.warning("Ignoring malformed seen store %s: expected JSON list", path)
                return cls()
            items = [SeenItem.model_validate(entry) for entry in raw]
            return cls(items)
        except (OSError, ValueError) as exc:
            logger.warning("Ignoring unreadable/corrupted seen store %s: %s", path, exc)
            return cls()

    def save(self, path: Path) -> None:
        path.parent.mkdir(parents=True, exist_ok=True)
        payload = [item.model_dump(mode="json") for item in self._by_hash.values()]
        path.write_text(json.dumps(payload, indent=2), encoding="utf-8")

    def contains(self, url: str) -> bool:
        return hash_url(url) in self._by_hash

    def mark_seen(self, urls: list[str], seen_date: str) -> None:
        for url in urls:
            canonical = canonicalize_url(url)
            url_hash = hash_url(canonical)
            if url_hash not in self._by_hash:
                self._by_hash[url_hash] = SeenItem(url_hash=url_hash, seen_date=seen_date)

    def __len__(self) -> int:
        return len(self._by_hash)


def load_evergreen_catalog() -> dict[str, Any]:
    """Load the bundled verified evergreen catalog JSON."""
    data_file = resources.files("agent_engine.data").joinpath("evergreen_catalog.json")
    raw_text = data_file.read_text(encoding="utf-8")
    parsed: dict[str, Any] = json.loads(raw_text)
    return parsed


def load_evergreen_candidates() -> list[CandidateArticle]:
    catalog = load_evergreen_catalog()
    candidates: list[CandidateArticle] = []
    for raw in catalog.get("candidates", []):
        canonical = canonicalize_url(str(raw["canonical_url"]))
        candidates.append(
            CandidateArticle(
                title=str(raw["title"]),
                author=raw.get("author"),
                source_name=str(raw["source_name"]),
                canonical_url=canonical,
                url_hash=hash_url(canonical),
                slot_hint=ArticleSlot(str(raw["slot_hint"])),
                published_at=raw.get("published_at"),
                rss_snippet=str(raw.get("rss_snippet", "")),
                is_evergreen=bool(raw.get("is_evergreen", True)),
                preset_takeaway=raw.get("preset_takeaway"),
            )
        )
    return candidates


def parse_feed_entries(
    xml_content: str,
    source_name: str,
    slot_hint: ArticleSlot,
) -> list[CandidateArticle]:
    """Deterministically parse RSS/Atom XML into CandidateArticle records."""
    parsed = feedparser.parse(xml_content)
    results: list[CandidateArticle] = []
    for entry in parsed.entries:
        link = str(entry.get("link") or "").strip()
        title = str(entry.get("title") or "").strip()
        if not link or not title or not link.startswith(("http://", "https://")):
            continue
        canonical = canonicalize_url(link)
        author_raw = entry.get("author")
        author = str(author_raw).strip() if author_raw else None
        published_raw = entry.get("published") or entry.get("updated")
        published_at = str(published_raw).strip() if published_raw else None
        snippet = str(entry.get("summary") or "").strip()
        results.append(
            CandidateArticle(
                title=title,
                author=author,
                source_name=source_name,
                canonical_url=canonical,
                url_hash=hash_url(canonical),
                slot_hint=slot_hint,
                published_at=published_at,
                rss_snippet=snippet[:400],
                is_evergreen=False,
                preset_takeaway=None,
            )
        )
    return results


def fetch_show_hn_picks(
    http_client: httpx.Client,
    limit: int = 3,
) -> list[dict[str, str]]:
    """Fetch fresh shipped tools/repos from Hacker News Show HN (silent empty list on failure)."""
    api_url = "https://hn.algolia.com/api/v1/search_by_date?tags=show_hn&hitsPerPage=15"
    try:
        response = http_client.get(
            api_url,
            follow_redirects=True,
            headers={
                "User-Agent": "DailySignalBot/1.1 (+https://github.com/Harsh-1196/custom-learning-app)"
            },
        )
        if response.status_code != 200:
            return []
        hits = response.json().get("hits", [])
    except (httpx.HTTPError, ValueError, TypeError) as exc:
        logger.warning("Skipping Show HN picks: %s", exc)
        return []

    picks: list[dict[str, str]] = []
    seen_urls: set[str] = set()
    for hit in hits:
        raw_url = str(hit.get("url") or "").strip()
        raw_title = str(hit.get("title") or "").strip()
        object_id = str(hit.get("objectID") or "").strip()
        if not raw_url or not raw_title or not raw_url.startswith(("http://", "https://")):
            continue
        canonical = canonicalize_url(raw_url)
        if canonical in seen_urls:
            continue
        seen_urls.add(canonical)
        clean_title = raw_title.removeprefix("Show HN:").removeprefix("Show HN").strip(" -:")
        if not clean_title:
            continue
        source = "GitHub" if "github.com" in canonical.lower() else "Show HN"
        picks.append(
            {
                "id": f"pick-hn-{object_id or hash_url(canonical)[:8]}",
                "title": clean_title[:100],
                "source_name": source,
                "canonical_url": canonical,
                "what_it_is": f"Shipped on {source} by a builder community member.",
                "why_it_matters": "Fresh real-world project worth inspecting directly.",
            }
        )
        if len(picks) >= limit:
            break
    return picks


def fetch_candidates(
    seen_store: SeenStore,
    http_client: httpx.Client | None = None,
    include_live_feeds: bool = True,
    feeds: tuple[FeedSource, ...] = DEFAULT_RSS_FEEDS,
    max_per_slot: int = 6,
) -> list[CandidateArticle]:
    """Fetch RSS candidates + merge unseen evergreen pool, deduping BEFORE any LLM call."""
    discovered: list[CandidateArticle] = []

    if include_live_feeds and http_client is not None:
        for feed in feeds:
            try:
                response = http_client.get(
                    feed.url,
                    follow_redirects=True,
                    headers={"User-Agent": "DailySignalBot/0.1 (+https://github.com/daily-signal)"},
                )
                if response.status_code != 200:
                    logger.warning(
                        "Skipping feed %s (%s): HTTP %s",
                        feed.name,
                        feed.url,
                        response.status_code,
                    )
                    continue
                discovered.extend(
                    parse_feed_entries(response.text, feed.name, feed.slot_hint)
                )
            except (httpx.HTTPError, ValueError) as exc:
                logger.warning("Skipping feed %s (%s): %s", feed.name, feed.url, exc)

    # Merge live candidates first (up to max_per_slot - 2 to guarantee room for evergreen),
    # then always append unseen evergreen classics so sparse or broken live feeds never
    # starve a slot.
    evergreen = load_evergreen_candidates()
    live_cap = max(1, max_per_slot - 2) if max_per_slot >= 3 else max_per_slot

    seen_hashes_this_run: set[str] = set()
    by_slot: dict[ArticleSlot, list[CandidateArticle]] = {
        ArticleSlot.TECH_HISTORY: [],
        ArticleSlot.AI_ENG: [],
        ArticleSlot.STARTUP_PROD: [],
    }

    for candidate in discovered:
        if seen_store.contains(candidate.canonical_url):
            continue
        if candidate.url_hash in seen_hashes_this_run:
            continue
        slot_bucket = by_slot[candidate.slot_hint]
        if len(slot_bucket) >= live_cap:
            continue
        seen_hashes_this_run.add(candidate.url_hash)
        slot_bucket.append(candidate)

    for candidate in evergreen:
        if seen_store.contains(candidate.canonical_url):
            continue
        if candidate.url_hash in seen_hashes_this_run:
            continue
        slot_bucket = by_slot[candidate.slot_hint]
        if len(slot_bucket) >= max_per_slot:
            continue
        seen_hashes_this_run.add(candidate.url_hash)
        slot_bucket.append(candidate)

    ordered: list[CandidateArticle] = []
    for slot in (ArticleSlot.TECH_HISTORY, ArticleSlot.AI_ENG, ArticleSlot.STARTUP_PROD):
        ordered.extend(by_slot[slot])
    return ordered
