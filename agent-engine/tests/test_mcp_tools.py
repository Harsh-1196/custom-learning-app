"""Unit tests for MCP-compatible decoupled fetch tools."""

from __future__ import annotations

from pathlib import Path

import httpx

from agent_engine.mcp_tools import build_default_tool_registry

FIXTURES = Path(__file__).parent / "fixtures"


def test_registry_lists_all_four_tools() -> None:
    registry = build_default_tool_registry()
    names = {t.name for t in registry.list_tools()}
    assert names == {
        "fetch_rss_feed",
        "fetch_article_verbatim",
        "fetch_github_repo_markdown_list",
        "fetch_evergreen_candidates",
        "fetch_show_hn_picks",
    }


def test_mcp_tools_mocked_offline_rss_article_and_github() -> None:
    rss_xml = (FIXTURES / "sample_rss.xml").read_text(encoding="utf-8")
    ai_html = (FIXTURES / "sample_ai_engineering.html").read_text(encoding="utf-8")

    def handler(request: httpx.Request) -> httpx.Response:
        url = str(request.url)
        if "rss" in url:
            return httpx.Response(200, text=rss_xml)
        if "api.github.com" in url:
            return httpx.Response(
                200,
                json={
                    "tree": [
                        {"type": "blob", "path": "README.md"},
                        {"type": "blob", "path": "01-kv-cache.md"},
                        {"type": "blob", "path": "image.png"},
                    ]
                },
            )
        if "fail" in url:
            return httpx.Response(500, text="error")
        return httpx.Response(200, text=ai_html)

    with httpx.Client(transport=httpx.MockTransport(handler)) as client:
        registry = build_default_tool_registry(http_client=client)

        rss_res = registry.call_tool(
            "fetch_rss_feed",
            {
                "feed_url": "https://example.org/rss",
                "source_name": "Sample",
                "slot_hint": "AI_ENG",
            },
        )
        assert rss_res["ok"] is True
        assert len(rss_res["candidates"]) == 2

        art_res = registry.call_tool(
            "fetch_article_verbatim",
            {"url": "https://example.org/article"},
        )
        assert art_res["ok"] is True
        assert "def allocate_block" in art_res["verbatim_body_md"]

        gh_res = registry.call_tool(
            "fetch_github_repo_markdown_list",
            {"owner": "amitshekhariitbhu", "repo": "llm-inference-engineering"},
        )
        assert gh_res["ok"] is True
        assert [f["path"] for f in gh_res["files"]] == ["01-kv-cache.md", "README.md"]

        fail_res = registry.call_tool(
            "fetch_article_verbatim",
            {"url": "https://example.org/fail"},
        )
        assert fail_res["ok"] is False
        assert "error" in fail_res

        ev_res = registry.call_tool("fetch_evergreen_candidates", {})
        assert ev_res["ok"] is True
        assert len(ev_res["candidates"]) >= 3
