"""Structured JSONL observability tracer with optional Langfuse hook."""

from __future__ import annotations

import logging
import os
import re
import threading
import time
from collections.abc import Iterator
from contextlib import contextmanager
from datetime import UTC, datetime
from pathlib import Path
from typing import Any

from agent_engine.schemas import TraceEvent

logger = logging.getLogger(__name__)


class PipelineTracer:
    """Thread-safe node/retry/critic/fallback tracer emitting JSONL locally."""

    def __init__(self, run_id: str, trace_dir: Path | None = None) -> None:
        self.run_id = run_id
        self._trace_dir = trace_dir
        self._lock = threading.Lock()
        self._events: list[TraceEvent] = []
        self._langfuse_enabled = bool(
            os.getenv("LANGFUSE_PUBLIC_KEY") and os.getenv("LANGFUSE_SECRET_KEY")
        )
        if self._trace_dir is not None:
            self._trace_dir.mkdir(parents=True, exist_ok=True)
            safe_id = re.sub(r"[^A-Za-z0-9_.-]+", "_", run_id).strip("._") or "run"
            self._trace_file: Path | None = self._trace_dir / f"{safe_id}.jsonl"
        else:
            self._trace_file = None

    @property
    def events(self) -> list[TraceEvent]:
        with self._lock:
            return list(self._events)

    def record(
        self,
        node: str,
        event_type: str,
        latency_ms: float = 0.0,
        tokens: int = 0,
        metadata: dict[str, Any] | None = None,
    ) -> TraceEvent:
        event = TraceEvent(
            timestamp=datetime.now(UTC),
            run_id=self.run_id,
            node=node,
            event_type=event_type,
            latency_ms=round(max(0.0, latency_ms), 2),
            tokens=max(0, tokens),
            metadata=dict(metadata or {}),
        )
        with self._lock:
            self._events.append(event)
            if self._trace_file is not None:
                try:
                    with self._trace_file.open("a", encoding="utf-8") as fh:
                        fh.write(event.model_dump_json() + "\n")
                except OSError as exc:
                    logger.warning("Failed to append trace event: %s", exc)
        if self._langfuse_enabled:
            logger.debug("Langfuse hook active for event %s.%s", node, event_type)
        return event

    @contextmanager
    def span(
        self,
        node: str,
        metadata: dict[str, Any] | None = None,
    ) -> Iterator[None]:
        started = time.perf_counter()
        self.record(node=node, event_type="node_start", metadata=metadata)
        try:
            yield
        except Exception as exc:
            elapsed = (time.perf_counter() - started) * 1000.0
            self.record(
                node=node,
                event_type="node_error",
                latency_ms=elapsed,
                metadata={"error": f"{type(exc).__name__}: {exc}"},
            )
            raise
        else:
            elapsed = (time.perf_counter() - started) * 1000.0
            self.record(node=node, event_type="node_end", latency_ms=elapsed, metadata=metadata)

    def summary(self) -> dict[str, Any]:
        with self._lock:
            total_tokens = sum(e.tokens for e in self._events)
            total_latency = round(sum(e.latency_ms for e in self._events), 2)
            retries = sum(1 for e in self._events if e.event_type == "validation_retry")
            critic_swaps = sum(1 for e in self._events if e.event_type == "critic_swap")
            fallbacks = sum(1 for e in self._events if e.event_type == "fallback_used")
            return {
                "run_id": self.run_id,
                "event_count": len(self._events),
                "total_tokens": total_tokens,
                "total_latency_ms": total_latency,
                "validation_retries": retries,
                "critic_swaps": critic_swaps,
                "fallbacks": fallbacks,
                "langfuse_enabled": self._langfuse_enabled,
                "trace_file": str(self._trace_file) if self._trace_file else None,
            }
