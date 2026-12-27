# AGENTS.md — Workspace Engineering & Product Rules

## 1. Source of Truth
* `docs/SPEC.md` is the authoritative specification for both `agent-engine/` and `mobile-app/`.
* Read `docs/SPEC.md` before planning or modifying any code.
* **Strict v1 Discipline:** Do NOT build v2 features (TTS audio, OS widgets, cloud user auth/sync, custom in-app course URL importers, ML recommenders) unless explicitly instructed.

## 2. Non-Negotiable Product & Content Invariants
* **Original Articles Only (CRITICAL):** NEVER use an LLM to summarize, rewrite, shorten, paraphrase, chunk into micro-lessons, or attach generated quizzes to any `Today` article or `Learn` lesson. All article and lesson bodies (`verbatim_body_md`) must be extracted deterministically from the original upstream source with full text, headings, code blocks, and formulas preserved intact. Verify integrity with `content_sha256` and balanced code-fence checks.
* **Critic Swaps, Never Rewrites:** In the Anti-Hype Evaluator-Optimizer loop, a failing grade (`< 7`) instructs the curator to **select a different original candidate article** — never to rewrite or edit the original author's text.
* **3-Tab Mobile Ceiling:** Keep mobile navigation strictly to `Today`, `Learn`, and `Saved`, plus a minimal Settings sheet and the In-App Reader. No extra tabs, floating clutter, or red unread badges.
* **Zero-Backlog Invariant:** In the `Learn` tab, never stack missed days or auto-advance a lesson on the same day it is checked off. Advancement happens strictly on date rollover (`today > completed_on_date`). Maintain unit tests for rollover, skip-day retention, and same-day check/uncheck undo.
* **Instant Hero Reveal:** The `Today` hero button (mid-sized tactile button on the lower-right corner) reads strictly from local storage (<100ms). Never run agent calls or blocking spinners on launch or reveal.
* **Silent Fallback Rule:** Every network fetch and agent node must enforce tight timeouts, bounded retries, and graceful fallback to cached or evergreen original content. Never surface raw stack traces, HTTP codes, or broken empty states in the mobile UI.
* **Finite Endcap:** The `Today` feed must always terminate with the `"You're all caught up"` card.

## 3. Architecture & Code Quality Rules

### Shared Contract
* `agent-engine/` and `mobile-app/` communicate strictly via the versioned JSON schemas (`daily_edition.json`, `syllabus.json`) defined in `docs/SPEC.md` Section 7. Never break schema compatibility without updating both sides and bumping `schema_version`.

### `agent-engine/` (Python Agentic Pipeline)
* **Bounded Loops Only:** Every validation loop (max 3 retries) and critic loop (max 2 revision cycles) must enforce an explicit retry ceiling to prevent infinite loops and runaway token costs.
* **Deterministic Before LLM:** Always execute URL hash dedup, semantic similarity checks, HTTP status checks, and HTML-to-Markdown verbatim extraction in plain deterministic Python *before* calling any LLM.
* **Clean Tool Isolation:** Keep RSS, GitHub, and article-fetching tools decoupled behind MCP / typed tool interfaces so they are unit-testable offline with mocks.
* **Observability & Evals Required:** Emit traces for every node/retry/fallback and keep `evals/` pytest tests runnable against the 30-item benchmark dataset before merging agent logic changes.
* **Real Sources Only:** Never fabricate URLs, quotes, or course lessons. Use verified upstream paths (e.g., `https://github.com/amitshekhariitbhu/llm-inference-engineering`) or clearly mark fixtures inside `tests/fixtures/`.

### `mobile-app/` (Offline-First Kotlin / Jetpack Compose Client)
* **Offline-First Single Source of Truth:** UI screens read exclusively from the local DB/store — never call network endpoints directly from UI components.
* **Layer Separation:** Separate `ui/`, `domain/` (zero-backlog state machine, edition controller), and `data/` (local DB, JSON sync worker, bundled fallback seeds).
* **Light & Dark Parity:** Zero hardcoded hex colors inside UI widgets; use centralized semantic theme tokens and check both themes on every UI change.
* **Lean Dependencies:** Prefer platform-native or lightweight maintained libraries.

## 4. Antigravity Workflow Protocol
1. **Plan Before Coding:** For every slice or milestone, write a concise implementation plan referencing `docs/SPEC.md` and ask about any ambiguous decisions in Section 10 before editing code.
2. **Build One Focused Slice per Session:** Keep diffs strictly scoped to either one `agent-engine/` week milestone OR one `mobile-app/` slice from Section 9.
3. **Verify Before Finishing:**
   * `agent-engine/`: Run unit tests (including verbatim-extraction/code-fence checks, bounded retry termination, and swap-only critic routing), linter/type-checker (`ruff` / `mypy` or `pyright`), and eval suite when touching pipeline logic.
   * `mobile-app/`: Run domain unit tests (zero-backlog date rollover, fallback behavior), static analyzer, and verify clean build.
4. **Keep `docs/SPEC.md` Current:** Record locked decisions from Section 10 at the bottom of `docs/SPEC.md` once confirmed.
