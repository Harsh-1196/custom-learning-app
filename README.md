# Daily Signal & Zero-Backlog Learning App

A calm, offline-first Native Android app (`mobile-app/`) paired with an autonomous Python agentic curation backend (`agent-engine/`). Built to replace doomscrolling with one finite, high-signal daily drop of **original articles** and guilt-free daily learning.

## Non-Negotiable Product Invariants
- **Original Articles Only:** Zero LLM summarization, rewriting, shortening, or lesson chunking. Article and lesson bodies (`verbatim_body_md`) are extracted deterministically from upstream sources with `content_sha256` and balanced code-fence verification.
- **Swap-Only Anti-Hype Critic:** Failing grades (`< 7.0`) route back to the curator to **swap in a different original candidate** — never to rewrite author text (bounded at 2 cycles).
- **3-Tab Mobile Ceiling:** Strictly `Today`, `Learn`, and `Saved`, plus a minimal Settings sheet and Distraction-Free In-App Reader. No TTS, no extra tabs, no red unread badges.
- **Instant Hero Reveal:** Mid-sized tactile `"Open Today's Drop"` Hero button anchored on the **lower-right corner** of the `Today` pre-reveal screen. Reads from local SQLite first (<100ms, zero blocking spinners).
- **Zero-Backlog Learn Engine:** Missed days never stack into a queue. Advancement happens strictly on date rollover (`today > completed_on_date`).
- **Silent Fallback:** Hard 3-second fetch timeout and graceful fallback to cached/evergreen content.

## Repository Layout
```text
├── agent-engine/                  # Python 3.12+ (Loop Eng, LangGraph, MCP, Evals)
│   ├── src/agent_engine/
│   │   ├── schemas.py             # Shared Pydantic v2 contract (DailyEdition, SyllabusBundle)
│   │   ├── extractor.py           # Deterministic HTML-to-Markdown verbatim extractor
│   │   ├── feeds.py               # URL canonicalization, SeenStore dedup, RSS + evergreen pool
│   │   ├── dedup.py               # Zero-token cosine similarity deduplicator
│   │   ├── mcp_tools.py           # Mockable MCP-style tool registry (RSS, GitHub, Verbatim)
│   │   ├── llm_client.py          # Groq OpenAI-compatible JSON client
│   │   ├── loop.py                # Week 1 pure-Python bounded 3-retry error-feedback loop
│   │   ├── graph.py               # LangGraph StateGraph + SqliteSaver + swap-only Critic
│   │   ├── curriculum.py          # Verbatim Learn Tab Curriculum Indexer Agent
│   │   ├── tracing.py             # JSONL tracer (+ optional Langfuse hook)
│   │   └── cli.py                 # run, benchmark, run-graph, build-syllabus, publish-site
│   ├── evals/                     # 30-item adversarial pytest benchmark suite
│   └── tests/                     # Offline unit tests + HTML/RSS fixtures
├── mobile-app/                    # Native Android (Kotlin + Jetpack Compose + SQLite + WorkManager)
├── docs-site/                     # Static GitHub Pages output (daily_edition.json, syllabus.json)
├── .github/workflows/daily_publish.yml
├── docs/SPEC.md                   # Authoritative specification & locked decisions
└── AGENTS.md                      # Workspace engineering & invariant rules
```

## Locked Stack Decisions
- **Mobile:** Native Android (`Kotlin` + `Jetpack Compose`, `compileSdk 36`, `minSdk 26`, platform-native `SQLiteOpenHelper`, `kotlinx.serialization`, `WorkManager`).
- **LLM Provider:** **Groq API** (`llama-3.3-70b-versatile`, OpenAI-compatible endpoint via `GROQ_API_KEY`).
- **Artifact Hosting:** **GitHub Pages** serving static `daily_edition.json` and `syllabus.json` generated nightly by `.github/workflows/daily_publish.yml`.
- **TTS Audio:** Explicitly excluded (no TTS).

## Quickstart

### 1. Python Backend (`agent-engine/`)
```powershell
cd agent-engine
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -e ".[dev]"

# Run unit tests + 30-item adversarial eval suite
.\.venv\Scripts\python.exe -m pytest tests evals -v

# Linter & strict type check
.\.venv\Scripts\python.exe -m ruff check src tests evals
.\.venv\Scripts\python.exe -m mypy src tests evals

# Attempt 1 vs. Attempt 3 loop benchmark
.\.venv\Scripts\python.exe -m agent_engine.cli benchmark

# Build static GitHub Pages artifacts (offline fixtures)
.\.venv\Scripts\python.exe -m agent_engine.cli publish-site --site-dir ..\docs-site --offline-fixtures
```

### 2. Android App (`mobile-app/`)
Set `JAVA_HOME` (JDK 17) and `ANDROID_HOME` (Android SDK with API 36), then:
```powershell
cd mobile-app
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug
```
Pre-configured default GitHub Pages base URL: `https://harsh-1196.github.io/custom-learning-app` (editable anytime inside **Settings → Static Feed URL (GitHub Pages)**) for periodic (every 12 hours) silent WorkManager pre-fetching.
