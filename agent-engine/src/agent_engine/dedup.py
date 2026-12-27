"""Deterministic zero-token semantic deduplication using word + bigram cosine similarity."""

from __future__ import annotations

import hashlib
import math
import re
from collections import Counter

from agent_engine.schemas import CandidateArticle

_HTML_TAG_RE = re.compile(r"<[^>]+>")
_TOKEN_RE = re.compile(r"[a-z0-9]+")
_STOPWORDS = frozenset(
    {
        "a",
        "an",
        "and",
        "are",
        "as",
        "at",
        "be",
        "by",
        "for",
        "from",
        "how",
        "in",
        "is",
        "it",
        "of",
        "on",
        "or",
        "that",
        "the",
        "this",
        "to",
        "with",
        "why",
        "your",
    }
)


def _tokenize(text: str) -> list[str]:
    plain = _HTML_TAG_RE.sub(" ", text)
    words = [w for w in _TOKEN_RE.findall(plain.lower()) if w not in _STOPWORDS and len(w) > 1]
    bigrams = [f"{words[i]}_{words[i + 1]}" for i in range(len(words) - 1)]
    return words + bigrams


def _vectorize(text: str) -> Counter[str]:
    return Counter(_tokenize(text))


def cosine_similarity(text_a: str, text_b: str) -> float:
    """Compute cosine similarity in [0.0, 1.0] over normalized word/bigram counts."""
    vec_a = _vectorize(text_a)
    vec_b = _vectorize(text_b)
    if not vec_a or not vec_b:
        return 0.0
    common = set(vec_a.keys()) & set(vec_b.keys())
    dot = sum(vec_a[t] * vec_b[t] for t in common)
    norm_a = math.sqrt(sum(v * v for v in vec_a.values()))
    norm_b = math.sqrt(sum(v * v for v in vec_b.values()))
    if norm_a == 0.0 or norm_b == 0.0:
        return 0.0
    return dot / (norm_a * norm_b)


def compute_text_fingerprint(text: str) -> str:
    """Deterministic SHA-256 over normalized content tokens for audit references."""
    normalized = " ".join(sorted(set(_tokenize(text))))
    return hashlib.sha256(normalized.encode("utf-8")).hexdigest()


class SemanticDeduplicator:
    """Filters rewritten/duplicate stories before calling any LLM (0 tokens)."""

    def __init__(self, recent_texts: list[str] | None = None, threshold: float = 0.72) -> None:
        if not (0.0 < threshold <= 1.0):
            raise ValueError(f"threshold must be in (0, 1], got {threshold}")
        self._threshold = threshold
        self._recent_texts: list[str] = list(recent_texts or [])

    @property
    def threshold(self) -> float:
        return self._threshold

    def is_near_duplicate(self, candidate_text: str) -> tuple[bool, float]:
        max_sim = 0.0
        for ref in self._recent_texts:
            sim = cosine_similarity(candidate_text, ref)
            if sim > max_sim:
                max_sim = sim
            if sim >= self._threshold:
                return True, round(sim, 4)
        return False, round(max_sim, 4)

    def filter_candidates(
        self,
        candidates: list[CandidateArticle],
    ) -> tuple[list[CandidateArticle], list[tuple[CandidateArticle, float]]]:
        """Return (kept_candidates, dropped_with_similarity)."""
        kept: list[CandidateArticle] = []
        dropped: list[tuple[CandidateArticle, float]] = []
        accepted_texts: list[str] = list(self._recent_texts)

        for candidate in candidates:
            sig = f"{candidate.title} {candidate.rss_snippet}".strip()
            max_sim = 0.0
            is_dup = False
            for ref in accepted_texts:
                sim = cosine_similarity(sig, ref)
                if sim > max_sim:
                    max_sim = sim
                if sim >= self._threshold:
                    is_dup = True
                    break
            if is_dup:
                dropped.append((candidate, round(max_sim, 4)))
            else:
                kept.append(candidate)
                accepted_texts.append(sig)
        return kept, dropped
