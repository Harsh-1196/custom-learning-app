"""Unit tests for Learn Tab verbatim Curriculum Indexer Agent."""

from __future__ import annotations

from agent_engine.curriculum import build_syllabus, verify_and_index_track
from agent_engine.extractor import check_balanced_code_fences, compute_content_sha256


def test_build_syllabus_offline_produces_three_verified_tracks() -> None:
    bundle = build_syllabus(offline=True)
    track_ids = {t.id for t in bundle.tracks}
    assert track_ids == {"llm-inference", "agentic-ai", "economics"}

    for track in bundle.tracks:
        assert track.current_index == 0
        assert track.completed_on_date is None
        assert track.is_paused is False
        assert [lesson.order_index for lesson in track.lessons] == list(range(len(track.lessons)))
        for lesson in track.lessons:
            assert check_balanced_code_fences(lesson.verbatim_body_md)
            expected_sha = (
                compute_content_sha256(lesson.verbatim_body_md)
                if lesson.verbatim_body_md
                else compute_content_sha256(f"{lesson.source_url}\n{lesson.title}")
            )
            assert lesson.content_sha256 == expected_sha
            assert lesson.read_time_min >= 1
    by_id = {t.id: t for t in bundle.tracks}
    assert by_id["llm-inference"].lessons[0].title == "Autoregressive Models"
    assert "Welcome to the course" in by_id["agentic-ai"].lessons[0].title
    assert "The capitalist revolution" in by_id["economics"].lessons[0].title


def test_indexer_rejects_unbalanced_live_fetch_and_falls_back_to_snapshot() -> None:
    track_spec = {
        "id": "llm-inference",
        "title": "LLM Inference Engineering",
        "source_repo_or_url": "https://github.com/amitshekhariitbhu/llm-inference-engineering",
        "lessons": [
            {
                "id": "l-1",
                "title": "KV Cache",
                "source_url": "https://example.org/lesson-1",
                "snapshot_md": "# KV Cache\n\n```python\nx = 1\n```\n",
            }
        ],
    }

    def broken_fetch(_url: str) -> str:
        return "# KV Cache\n\n```python\nx = 1\n"  # unclosed fence!

    track = verify_and_index_track(track_spec, fetch_fn=broken_fetch, offline=False)
    assert len(track.lessons) == 1
    assert check_balanced_code_fences(track.lessons[0].verbatim_body_md)
    assert track.lessons[0].verbatim_body_md == "# KV Cache\n\n```python\nx = 1\n```"
