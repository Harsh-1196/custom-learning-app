"""Decoupled MCP-compatible typed tool interface for RSS, GitHub, and article fetching.

All tools accept an injected `httpx.Client` so they remain 100% unit-testable offline
with `httpx.MockTransport` and enforce tight timeouts + silent structured error payloads.
"""

from __future__ import annotations

from collections.abc import Callable
from typing import Any

import httpx
from pydantic import BaseModel, ConfigDict, Field

from agent_engine.extractor import ExtractionError, fetch_and_extract_article
from agent_engine.feeds import (
    fetch_show_hn_picks,
    load_evergreen_candidates,
    parse_feed_entries,
)
from agent_engine.schemas import ArticleSlot

ToolHandler = Callable[[dict[str, Any]], dict[str, Any]]


class ToolSpec(BaseModel):
    model_config = ConfigDict(extra="forbid")

    name: str = Field(min_length=1)
    description: str = Field(min_length=1)
    input_schema: dict[str, Any] = Field(default_factory=dict)


class MCPToolRegistry:
    """Minimal MCP-style tool registry isolating external I/O from agent graphs."""

    def __init__(self) -> None:
        self._specs: dict[str, ToolSpec] = {}
        self._handlers: dict[str, ToolHandler] = {}

    def register(self, spec: ToolSpec, handler: ToolHandler) -> None:
        self._specs[spec.name] = spec
        self._handlers[spec.name] = handler

    def list_tools(self) -> list[ToolSpec]:
        return list(self._specs.values())

    def call_tool(self, name: str, arguments: dict[str, Any] | None = None) -> dict[str, Any]:
        handler = self._handlers.get(name)
        if handler is None:
            return {"ok": False, "error": f"Unknown tool: {name}"}
        try:
            return handler(arguments or {})
        except Exception as exc:  # pragma: no cover - defensive tool boundary
            return {"ok": False, "error": f"{type(exc).__name__}: {exc}"}


def build_default_tool_registry(
    http_client: httpx.Client | None = None,
    timeout_seconds: float = 8.0,
) -> MCPToolRegistry:
    """Create the default Daily Signal MCP tool registry."""
    registry = MCPToolRegistry()

    def _with_client(fn: Callable[[httpx.Client], dict[str, Any]]) -> dict[str, Any]:
        if http_client is not None:
            return fn(http_client)
        with httpx.Client(timeout=timeout_seconds) as client:
            return fn(client)

    def fetch_rss_feed(args: dict[str, Any]) -> dict[str, Any]:
        feed_url = str(args.get("feed_url") or "").strip()
        source_name = str(args.get("source_name") or "").strip()
        slot_hint = ArticleSlot(str(args.get("slot_hint") or ArticleSlot.AI_ENG.value))
        if not feed_url.startswith(("http://", "https://")):
            return {"ok": False, "error": f"Invalid feed_url: {feed_url!r}", "candidates": []}

        def _do(client: httpx.Client) -> dict[str, Any]:
            try:
                resp = client.get(
                    feed_url,
                    follow_redirects=True,
                    headers={"User-Agent": "DailySignalBot/0.2 (+https://github.com/daily-signal)"},
                )
            except httpx.HTTPError as exc:
                return {"ok": False, "error": str(exc), "candidates": []}
            if resp.status_code != 200:
                return {
                    "ok": False,
                    "error": f"HTTP {resp.status_code}",
                    "candidates": [],
                }
            entries = parse_feed_entries(resp.text, source_name or feed_url, slot_hint)
            return {
                "ok": True,
                "candidates": [e.model_dump(mode="json") for e in entries],
            }

        return _with_client(_do)

    def fetch_article_verbatim(args: dict[str, Any]) -> dict[str, Any]:
        url = str(args.get("url") or "").strip()
        min_words = int(args.get("min_words") or 150)
        if not url.startswith(("http://", "https://")):
            return {"ok": False, "error": f"Invalid url: {url!r}"}

        def _do(client: httpx.Client) -> dict[str, Any]:
            try:
                result = fetch_and_extract_article(url, http_client=client, min_words=min_words)
            except ExtractionError as exc:
                return {"ok": False, "error": exc.reason, "url": exc.url}
            return {
                "ok": True,
                "canonical_url": result.canonical_url,
                "http_status": result.http_status,
                "title": result.title,
                "author": result.author,
                "verbatim_body_md": result.verbatim_body_md,
                "content_sha256": result.content_sha256,
                "word_count": result.word_count,
                "read_time_min": result.read_time_min,
                "code_fences_balanced": result.code_fences_balanced,
            }

        return _with_client(_do)

    def fetch_github_repo_markdown_list(args: dict[str, Any]) -> dict[str, Any]:
        owner = str(args.get("owner") or "").strip()
        repo = str(args.get("repo") or "").strip()
        branch = str(args.get("branch") or "main").strip()
        if not owner or not repo:
            return {"ok": False, "error": "owner and repo are required", "files": []}
        api_url = f"https://api.github.com/repos/{owner}/{repo}/git/trees/{branch}?recursive=1"

        def _do(client: httpx.Client) -> dict[str, Any]:
            try:
                resp = client.get(
                    api_url,
                    follow_redirects=True,
                    headers={
                        "Accept": "application/vnd.github+json",
                        "User-Agent": "DailySignalBot/0.2",
                    },
                )
            except httpx.HTTPError as exc:
                return {"ok": False, "error": str(exc), "files": []}
            if resp.status_code != 200:
                return {"ok": False, "error": f"HTTP {resp.status_code}", "files": []}
            try:
                tree = resp.json().get("tree", [])
            except ValueError as exc:
                return {"ok": False, "error": f"Invalid JSON: {exc}", "files": []}
            md_files = sorted(
                str(entry["path"])
                for entry in tree
                if entry.get("type") == "blob"
                and str(entry.get("path", "")).lower().endswith(".md")
            )
            return {
                "ok": True,
                "owner": owner,
                "repo": repo,
                "branch": branch,
                "files": [
                    {
                        "path": path,
                        "blob_url": f"https://github.com/{owner}/{repo}/blob/{branch}/{path}",
                        "raw_url": f"https://raw.githubusercontent.com/{owner}/{repo}/{branch}/{path}",
                    }
                    for path in md_files
                ],
            }

        return _with_client(_do)

    def fetch_evergreen_candidates(_args: dict[str, Any]) -> dict[str, Any]:
        candidates = load_evergreen_candidates()
        return {
            "ok": True,
            "candidates": [c.model_dump(mode="json") for c in candidates],
        }

    def fetch_show_hn_tool(args: dict[str, Any]) -> dict[str, Any]:
        limit = int(args.get("limit") or 3)

        def _do(client: httpx.Client) -> dict[str, Any]:
            picks = fetch_show_hn_picks(client, limit=max(1, min(limit, 5)))
            return {"ok": True, "picks": picks}

        return _with_client(_do)

    registry.register(
        ToolSpec(
            name="fetch_rss_feed",
            description="Fetch and canonicalize RSS/Atom entries for a given slot.",
            input_schema={
                "type": "object",
                "properties": {
                    "feed_url": {"type": "string"},
                    "source_name": {"type": "string"},
                    "slot_hint": {"type": "string"},
                },
                "required": ["feed_url", "source_name", "slot_hint"],
            },
        ),
        fetch_rss_feed,
    )
    registry.register(
        ToolSpec(
            name="fetch_article_verbatim",
            description="Fetch an article and extract verbatim Markdown with SHA-256.",
            input_schema={
                "type": "object",
                "properties": {
                    "url": {"type": "string"},
                    "min_words": {"type": "integer"},
                },
                "required": ["url"],
            },
        ),
        fetch_article_verbatim,
    )
    registry.register(
        ToolSpec(
            name="fetch_github_repo_markdown_list",
            description="List Markdown files in a GitHub repository in sorted path order.",
            input_schema={
                "type": "object",
                "properties": {
                    "owner": {"type": "string"},
                    "repo": {"type": "string"},
                    "branch": {"type": "string"},
                },
                "required": ["owner", "repo"],
            },
        ),
        fetch_github_repo_markdown_list,
    )
    registry.register(
        ToolSpec(
            name="fetch_evergreen_candidates",
            description="Return bundled verified evergreen articles.",
            input_schema={"type": "object", "properties": {}},
        ),
        fetch_evergreen_candidates,
    )
    registry.register(
        ToolSpec(
            name="fetch_show_hn_picks",
            description="Fetch fresh shipped tools and repos from Hacker News Show HN.",
            input_schema={
                "type": "object",
                "properties": {"limit": {"type": "integer"}},
            },
        ),
        fetch_show_hn_tool,
    )
    return registry
