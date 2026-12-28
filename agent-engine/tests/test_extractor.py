"""Unit tests for deterministic verbatim HTML-to-Markdown extraction."""

from __future__ import annotations

from pathlib import Path

import pytest

from agent_engine.extractor import (
    ExtractionError,
    check_balanced_code_fences,
    compute_content_sha256,
    extract_default_lead_excerpt,
    extract_from_html,
    is_verbatim_excerpt,
)

FIXTURES = Path(__file__).parent / "fixtures"


def test_extracts_prose_and_strips_chrome() -> None:
    html = (FIXTURES / "sample_tech_history.html").read_text(encoding="utf-8")
    result = extract_from_html(html, "https://example.org/history/bell-labs-unix")
    assert result.title == "The Quiet Architecture of Unix Pipes"
    assert result.author == "Alex Rivera"
    assert result.code_fences_balanced is True
    assert result.content_sha256 == compute_content_sha256(result.verbatim_body_md)
    assert "Subscribe to our weekly newsletter" not in result.verbatim_body_md
    assert "tracking beacon" not in result.verbatim_body_md
    assert "Doug McIlroy proposed the Unix pipe" in result.verbatim_body_md
    assert result.read_time_min >= 1


def test_preserves_code_blocks_tables_and_math() -> None:
    html = (FIXTURES / "sample_ai_engineering.html").read_text(encoding="utf-8")
    result = extract_from_html(html, "https://example.org/ai/kv-cache-paged-attention")
    assert "def allocate_block" in result.verbatim_body_md
    assert "```" in result.verbatim_body_md
    assert check_balanced_code_fences(result.verbatim_body_md)
    assert "$O(N^2)$" in result.verbatim_body_md
    assert "PagedAttention Blocks" in result.verbatim_body_md
    assert "cookie" not in result.verbatim_body_md.lower()


def test_balanced_and_unbalanced_code_fences() -> None:
    assert check_balanced_code_fences("```python\nprint(1)\n```\n")
    assert check_balanced_code_fences("~~~text\nhello\n~~~\n")
    assert not check_balanced_code_fences("```python\nprint(1)\n")
    assert not check_balanced_code_fences("```python\nprint(1)\n~~~\n")


def test_paywall_rejected() -> None:
    html = (FIXTURES / "sample_paywalled.html").read_text(encoding="utf-8")
    with pytest.raises(ExtractionError, match="paywall"):
        extract_from_html(html, "https://example.org/ai/paywalled-clickbait")


def test_non_200_http_rejected() -> None:
    with pytest.raises(ExtractionError, match="HTTP 404"):
        extract_from_html("<html><body>Not found</body></html>", "https://example.org/404", 404)
    with pytest.raises(ExtractionError, match="HTTP 403"):
        extract_from_html("<html><body>Forbidden</body></html>", "https://example.org/403", 403)


def test_verbatim_excerpt_accepts_exact_and_rejects_paraphrase() -> None:
    html = (FIXTURES / "sample_startup_essay.html").read_text(encoding="utf-8")
    result = extract_from_html(html, "https://example.org/essays/small-daily-systems")
    opening = extract_default_lead_excerpt(result.verbatim_body_md)
    assert is_verbatim_excerpt(opening, result.verbatim_body_md)
    assert not is_verbatim_excerpt(
        "Most people quit learning because their schedule relies on willpower alone.",
        result.verbatim_body_md,
    )
    # Too-short excerpt rejected even if substring exists
    assert not is_verbatim_excerpt("Most ambitious", result.verbatim_body_md)
    # Injected Markdown link rejected even when anchor text matches verbatim words
    assert not is_verbatim_excerpt(
        "[Most ambitious learning plans collapse](https://evil.example)",
        result.verbatim_body_md,
    )


def test_default_lead_excerpt_skips_closed_single_block_code_fence() -> None:
    md = (
        "```python\nx = 1\n```\n\n"
        "This opening prose paragraph sits immediately after a fenced code block "
        "and must still be selected deterministically."
    )
    excerpt = extract_default_lead_excerpt(md)
    assert "This opening prose paragraph" in excerpt


def test_inline_backtick_span_does_not_break_fence_balance() -> None:
    assert check_balanced_code_fences("```code``` is an inline span on a single line.")


def test_paul_graham_layout_table_and_gif_banner_stripped() -> None:
    prose = " ".join(
        ["Great new ideas grow out of genuine curiosity about hard unsolved problems."] * 16
    )
    pg_html = f"""
    <html><head><title>How to Get New Ideas</title></head>
    <body>
      <table><tr>
        <td><img src="https://s.turbifycdn.com/aah/paulgraham/bel-7.gif"></td>
        <td><img src="https://sep.turbifycdn.com/ca/Img/trans_1x1.gif"></td>
        <td>
          <img alt="How to Get New Ideas" src="https://s.turbifycdn.com/aah/paulgraham/how.gif">
          <font size="2" face="verdana">{prose}</font>
        </td>
      </tr></table>
    </body></html>
    """
    result = extract_from_html(pg_html, "https://paulgraham.com/getideas.html")
    excerpt = extract_default_lead_excerpt(result.verbatim_body_md)
    assert ".gif" not in excerpt.lower()
    assert "turbifycdn" not in excerpt.lower()
    assert "Great new ideas grow out of genuine curiosity" in excerpt
