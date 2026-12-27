# Product Specification — Daily Signal & Zero-Backlog Learning App

## 1. Product Vision & Core Principles
A calm, offline-first mobile app paired with an autonomous agentic curation backend (`agent-engine/`). Built to replace doomscrolling (Instagram Reels, YouTube Shorts) with one finite, high-signal daily drop of **original articles** and structured, guilt-free learning — while serving as a production-grade **Loop Engineering & Graph Engineering** portfolio project.

**Non-Negotiable Product Principles:**
1. **Original Articles Only (Verbatim Fidelity):** Every daily article and every Learn lesson is served as the **full, unmodified original piece**. No LLM summarization, no rewriting, no shortening, and no auto-chunking into micro-lessons. Webpage cleanup is strictly limited to deterministic HTML-to-Markdown/reader extraction (removing navbars, popups, and ads while preserving every heading, paragraph, code block, formula, and image).
2. **Finite by Design:** No infinite feeds, no algorithmic rabbit holes, no unread-count red badges. Every daily drop ends with a clear `"You're all caught up"` card.
3. **Instantaneous Reveal:** Tapping the daily hero button opens today's complete pre-fetched edition directly from local storage (target <100ms render, zero blocking spinners).
4. **Zero-Backlog Learning:** Structured learning tracks advance strictly one original lesson per day upon completion. Skipped days never stack into a queue.
5. **Silent Resilience:** If a network feed, parser, or agent run fails, the system falls back silently to the last verified edition or evergreen archive. Never show raw errors, crash screens, or empty states.
6. **Minimal & Clutter-Free:** Clean typography, generous whitespace, exactly 3 bottom tabs, and seamless Light & Dark modes.

---

## 2. Two-Part System Architecture

```text
repo-root/
├── agent-engine/   # Python agentic backend (Loop Eng + LangGraph + PydanticAI + MCP + Evals)
│                   # Runs asynchronously overnight via GitHub Actions cron (zero hosting cost)
│                   # Publishes strictly validated static artifacts: daily_edition.json, syllabus.json
└── mobile-app/     # Thin, offline-first 3-tab Native Android app (Kotlin + Jetpack Compose)
                    # Background worker silently pre-fetches published JSON + verbatim bodies
```

* **Zero Heavy AI on Device:** No agent loops run when the user taps the hero icon. All scouting, filtering, critique loops, and verification run asynchronously overnight inside `agent-engine/`.
* **Single Strict Contract:** `agent-engine/` and `mobile-app/` communicate solely through versioned, Pydantic-validated JSON schemas (`daily_edition.json` and `syllabus.json`).

---

## 3. Clean v1 MVP vs. v2 Cutline

| Capability | v1 MVP (Build Now) | v2 (Explicitly Out of Scope for v1) |
| :--- | :--- | :--- |
| **Navigation & Theme** | 3 bottom tabs (`Today`, `Learn`, `Saved`), Light/Dark/System theme | Home-screen OS widgets, tablet split-view |
| **Instant Fetch Hero** | Mid-sized tactile Hero Icon Button on the lower-right corner + async background pre-fetch worker + local cache | Push notifications, customizable drop schedules |
| **3 Daily Original Articles** | 1 Tech History + 1 AI & Engineering + 1 Startup/Productivity (verbatim original text + evergreen archive rotation + separate 1-line takeaway note for Slot #3) | Custom user-added RSS/Substack UI manager |
| **Daily Discovery Cards** | "On This Day" History, 2–3 Builder-First AI Picks, 2–3x/week Pi/Arduino Maker Spark, Book Hook of the Day | Audio briefings (TTS) — **explicitly excluded (no TTS)** |
| **Action Nudges** | 1 Daily DSA/College Anchor + 1 Zero-Guilt Exercise Cue | Streak graphs, workout logging, calendar sync |
| **Zero-Backlog Learn Tab** | 3 starter tracks of **original full lessons** (LLM Inference, Agentic AI, Economics) indexed verbatim, tick-to-advance logic, progress bar, pause/resume | Dynamic URL/GitHub repo importer in mobile UI |
| **Agentic Backend (`agent-engine/`)** | Pure-Python loop prototype → LangGraph `StateGraph`, PydanticAI validation loops, MCP fetch tools, evaluator-optimizer anti-hype critic, SQLite checkpoints, Langfuse/LangSmith traces, 30-item pytest eval benchmark | Multi-user personalization, hosted database/API server |
| **Reader & Bookmarks** | Clean distraction-free reader (font size control, full original text, code/math preserved) + "Open Original" browser fallback + one-tap Save | Highlights, notes, Markdown export, cloud sync |

---

## 4. Mobile App Information Architecture & Screen Specs

### Bottom Navigation (Fixed, 3 Tabs Only)
1. **Today** — Daily instant-reveal digest and focus nudges.
2. **Learn** — Sequential, zero-backlog original course/article tracks.
3. **Saved** — Bookmarked original articles and lessons ("Save for Weekend").

Top-right header across tabs: single subtle **Settings** icon (opens modal sheet: Theme Light/Dark/System, Reader Font Size, Current Book Title, Manual Refresh, Clear Cache).

### Screen 1: `Today` Tab
**State A — Pre-Reveal (First open of the day):**
* Minimal screen with today's date, calm greeting, and one **mid-sized, tactile Hero Icon Button positioned on the lower-right corner** (`"Open Today's Drop"`).
* Subtle readiness line (e.g., *"Ready • 3 original reads"*).
* Tapping reveals **State B** instantly from local DB with zero spinner.

**State B — Revealed Daily Edition (Vertical Scannable Cards):**
1. **3 Daily Curated Original Articles** (`Tech History`, `AI & Engineering`, `Startup & Productivity`):
   * Title, original author/source name, estimated read time, authentic opening excerpt/lead line (verbatim from the article — **not** an LLM rewrite), bookmark icon, subtle thumbs-up/down.
   * Tapping opens the **full, unmodified original article** in the In-App Reader (with one-tap "Open Original in Browser").
   * Slot #3 (`Startup & Productivity`) displays an optional, clearly separated **1-Line Takeaway** annotation below the card/article footer (never mixed into or replacing the original text).
2. **Builder-First AI Picks** (2–3 compact items):
   * Real repos, tools, or projects shipped in the last 24 hours. Shows title, 2-line *"What it is + Why it matters to a builder"* metadata note, and direct repo/source link.
3. **On This Day in Tech & World History** (1 compact card).
4. **Hardware / Maker Spark** (renders 2–3 days/week — 1 bite-sized Raspberry Pi or Arduino project idea; cleanly hidden on off-days).
5. **Book Hook of the Day** (1 quote or concept tied to the configured book or curated pool).
6. **Daily Focus Strip** (compact dual-row card):
   * **DSA / College Anchor:** 1 focused pattern or revision prompt.
   * **Movement Cue:** 1 low-friction starter (e.g., *"10 pushups or a 10-minute walk"*).
7. **Finite Finish Card:** `"You're all caught up for today"` with a subtle link to the `Learn` tab.

### Screen 2: `Learn` Tab (Zero-Backlog Original Series)
* One clean card per active learning track showing:
  * Track title & progress strip (e.g., `Lesson 4 of 22 • 18%`).
  * **Today's Single Original Lesson:** Exact original title, author/source, estimated read time, and tap to read the **full unmodified original** (in-app reader or direct source URL).
  * **Tick-to-Advance Checkbox:** Marks today's lesson complete. Never replaces it until tomorrow (`"Done for today — Next lesson unlocks tomorrow"`).
  * Secondary menu (`...`): `Pause Track` / `Resume Track`, `View Syllabus` (read-only ordered list of original lesson titles).
* **Pre-configured Starter Tracks (v1):**
  1. **LLM Inference Engineering** — Original guides in reading order from `https://github.com/amitshekhariitbhu/llm-inference-engineering`.
  2. **Agentic AI** — Original units/pages in reading order from the **Hugging Face Agents Course** and **Hugging Face LLM Course**.
  3. **Core Economics** — Curated sequential reading list of full, original foundational essays/guides covering core micro and macro concepts.

### Screen 3: `Saved` Tab
* Filter pills: `All`, `Articles`, `AI Picks`, `Lessons`.
* Opens full verbatim item in In-App Reader; swipe/tap to unsave; subtle "Read" indicator.

### Modal Screen: Distraction-Free In-App Reader
* Renders the **full original article/lesson verbatim** (Markdown or sanitized readable HTML preserving code blocks, syntax, tables, LaTeX/formulas, and relative links).
* 3 font-size presets (`Aa`), clean line-height (`1.6–1.7`), constrained reading measure.
* Header actions: Back, Font Size, Save/Bookmark, **Open Original URL in Browser**.
* Footer for `Learn` lessons: inline **"Mark Lesson Complete ✓"** synced with the `Learn` tab.
* Footer for `Startup & Productivity` articles: clearly separated **1-Line Takeaway** note (outside the article body).

---

## 5. Agentic Backend Spec (`agent-engine/`) — Loop & Graph Engineering

### 5.1 Daily Editorial Curation Graph (LangGraph `StateGraph`)
Runs on a scheduled GitHub Actions cron (overnight) and commits/publishes validated JSON artifacts:

1. **Parallel Scout & Ingest (MCP Tools):** Fan out concurrent MCP tool calls to fetch candidates from configured RSS/Atom feeds, GitHub Trending/Releases, Hacker News, and the Startup/Productivity evergreen index.
2. **Deterministic Gate & Semantic Deduplicator (Zero LLM Tokens):**
   * Reject any canonical URL or hash present in `seen_items`.
   * Run embedding cosine-similarity check against recent digests to eliminate the same news rewritten by multiple blogs.
3. **Specialist Curator Workers (Parallelization):** Three concurrent nodes select candidates for:
   * `tech_history_curator` (Tech History)
   * `ai_eng_curator` (AI & Engineering article + 2–3 Builder-First AI Picks)
   * `startup_prod_curator` (James Clear, Paul Graham, Farnam Street, First Round Review, A Smart Bear, Indie Hackers, Derek Sivers, Signal v. Noise — routes automatically to unread evergreen classics when no fresh post exists)
4. **Deterministic Schema & Link Validation Loop (Loop Engineering — max 3 retries):**
   * Strict **Pydantic** contract check: HTTP 200 live canonical URL, valid verbatim content extraction (non-paywalled, non-empty, word count floor), valid authentic lead excerpt present inside the source text, exact required slot fields.
   * On failure, feed the exact validator error back into the node prompt to self-correct within a hard 3-retry budget; if exhausted, trigger fallback candidate selection.
5. **Anti-Hype Critic (Evaluator-Optimizer Loop — max 2 revision cycles):**
   * Separate judge model grades each selected original article `0–10` on signal-vs-hype, technical/conceptual depth, and anti-SEO quality against the **actual fetched original text**.
   * Scores `< 7` trigger a conditional edge back to the curator with specific critique notes to **swap in a stronger runner-up article** (never to rewrite the article itself!).
6. **Verbatim Reader Extractor, Checkpoint & Publish:**
   * Extract clean, **unmodified full original content** (`verbatim_body_md`) deterministically using HTML/Readability parsers — **zero LLM involvement in the article body**.
   * Compute `content_sha256` hash to verify intact extraction.
   * Persist LangGraph SQLite checkpoint (replay/audit) + export `daily_edition.json` + append displayed canonical URLs to `seen_items`.

### 5.2 On-Demand Curriculum Indexer Agent (`Learn` Tab — Original Lessons Only)
Replaces manual syllabus assembly **without altering, summarizing, or chunking lesson content**:
1. **Source Discovery Tool (MCP):** Reads raw GitHub repo file trees/README TOCs (e.g., `llm-inference-engineering`) or course navigation indexes (Hugging Face Agents/LLM Course).
2. **Sequencing Node:** Orders the **original, complete lessons/pages** in intended curriculum order (preserving exact upstream titles and canonical URLs).
3. **Integrity Verification Loop (max 3 retries):**
   * Verifies every URL resolves (HTTP 200), ordering has no gaps or duplicates, and verbatim Markdown/HTML extraction preserves all code fences (balanced triple backticks), formulas, and images without truncation.
   * Never runs an LLM rewrite, summary, chunker, or quiz generator over lesson text.
4. **Export:** Outputs strictly validated `syllabus.json` containing ordered pointers and optional verbatim offline snapshots (`verbatim_body_md` + `content_sha256`).

### 5.3 Observability & Evaluation Harness (Resume Core)
* **Tracing:** Instrument every graph node, retry loop, fallback route, token count, and latency metric with **Langfuse** (open-source) or **LangSmith**.
* **Automated Benchmark (`evals/`):** Maintain a static 30-item adversarial dataset (10 high-signal engineering/history/startup articles, 10 AI clickbait/SEO fluff pieces, 10 broken/duplicate/paywalled links). Run via `pytest` to measure:
  * Hype-rejection precision & recall
  * Schema + link pass rate across attempt 1 vs. post-retry loop
  * Verbatim extraction integrity (`0` LLM-altered bodies)
  * Total daily inference token budget & cost ceiling

---

## 6. Mobile Core Mechanics & State Machines

### 6.1 Background Pre-Fetch & Instant Hero Reveal
* Platform-native background worker (Android `WorkManager`) fetches the latest published `daily_edition.json` (+ `syllabus.json` diffs) silently when on network.
* Writes directly into the local database and sets `edition.status = READY`.
* **Hero Tap:** If `READY`, sets `is_revealed = true` immediately (<100ms, zero network call).
* **Fallback Rule:** If unready when tapped, fetch with a **hard 3-second timeout**; on timeout/offline, render the latest cached or pre-bundled evergreen edition silently.

### 6.2 Zero-Backlog Tick-to-Advance Engine
Every `LearningTrack` stores: `current_index` (int), `completed_on_date` (`YYYY-MM-DD | null`), `is_paused` (bool).
* **On App Open / Local Midnight Rollover (`today > last_evaluated_date`):**
  * For each active (`!is_paused`) track:
    * If `completed_on_date != null` AND `completed_on_date < today` AND `current_index < total_lessons - 1`:
      * Increment `current_index += 1`, set `completed_on_date = null`.
    * Else: **Do NOT increment.** Exact same original lesson stays active today. Zero backlog.
* **On Checkmark Toggle Today:**
  * Check: set `completed_on_date = today` (keep card on screen showing `"Done for today — Next lesson unlocks tomorrow"`).
  * Uncheck (same-day undo): set `completed_on_date = null`.

---

## 7. Logical Data Contract (Shared JSON / Local DB Schema)

```text
DailyEdition
- schema_version: String
- date_key: String (PK, "YYYY-MM-DD")
- status: Enum (PENDING, READY, FALLBACK)
- is_revealed: Boolean (local mobile state)
- articles: List<ArticleItem> (exactly 3: TECH_HISTORY, AI_ENG, STARTUP_PROD)
- ai_picks: List<AiPickItem> (2-3 items)
- history_highlight: HistoryHighlight
- maker_spark: MakerSpark? (nullable on off-days)
- book_hook: BookHook
- dsa_anchor: String
- exercise_cue: String
- generated_at: Timestamp

ArticleItem
- id: String (PK)
- slot: Enum (TECH_HISTORY, AI_ENG, STARTUP_PROD)
- title: String (exact original headline)
- author: String?
- source_name: String
- canonical_url: String
- lead_excerpt: String (verbatim opening lines from original — NOT LLM summary)
- takeaway_note: String? (separate optional 1-line note for STARTUP_PROD only)
- read_time_min: Int
- verbatim_body_md: String (full unmodified original content, HTML chrome stripped)
- content_sha256: String
- curation_score: Float? (from Anti-Hype Critic for auditing/evals)
- is_saved: Boolean (local mobile state)
- feedback: Enum (NONE, UP, DOWN) (local mobile state)

LearningTrack
- id: String (PK: "llm-inference", "agentic-ai", "economics")
- title: String
- source_repo_or_url: String
- current_index: Int (local mobile state)
- completed_on_date: String? ("YYYY-MM-DD", local mobile state)
- is_paused: Boolean (local mobile state)
- lessons: List<LessonItem>

LessonItem
- id: String (PK)
- track_id: String (FK)
- order_index: Int
- title: String (exact original upstream title)
- source_url: String (direct canonical link to original lesson)
- verbatim_body_md: String (full intact original Markdown/HTML — zero chunking/summaries)
- content_sha256: String
- read_time_min: Int

SeenItem
- url_hash: String (PK)
- embedding_ref: String? (agent-engine semantic dedup)
- seen_date: String ("YYYY-MM-DD")
```

---

## 8. Visual Design & Performance Standards
* **Light Mode:** Warm off-white canvas (`#FAF9F6`), crisp white elevated cards, dark charcoal ink.
* **True Dark Mode:** Deep slate/charcoal (`#111315`), elevated surface (`#1A1D21`), soft off-white ink.
* **Typography:** Clean sans-serif for UI chrome; generous line-height (`1.6–1.7`), proper monospace styling for code blocks, and constrained line measure in the In-App Reader.
* **Performance Targets:** Cold launch <800ms, hero reveal <100ms, 60fps scroll, zero raw errors surfaced in UI.

---

## 9. Recommended Progressive Build Order
**Track A — `agent-engine/` (Learn Agentic AI & Build Resume Depth):**
1. **Week 1 — Pure-Python Loop Engineering:** Single script fetching real candidates + Pydantic validator + URL/extraction check + `for attempt in range(3)` error-feedback retry loop (no LangGraph yet — measure Attempt 1 vs. Attempt 3 pass rate).
2. **Week 2 — LangGraph & MCP Orchestration:** Refactor into `StateGraph` with MCP tools, parallel curator workers, conditional Anti-Hype Critic loop (swap-only, max 2 cycles), verbatim extractor, SQLite checkpointing, and the **Learn Tab Curriculum Indexer Agent** (original lessons only).
3. **Week 3 — Observability & Trajectory Evals:** Instrument Langfuse/LangSmith tracing + 30-item adversarial `pytest` benchmark suite.
4. **Week 4 — Scheduled Cron Publishing:** Deploy free daily GitHub Actions workflow publishing `daily_edition.json` and `syllabus.json` (plus evergreen fallback).

**Track B — `mobile-app/` (Slice-by-Slice in Antigravity):**
1. **Slice 1 — Shell, Theme & Mock UI:** 3 tabs, Light/Dark tokens, Hero reveal (mid-sized lower-right button), card layouts, full-article In-App Reader using mock JSON matching Section 7.
2. **Slice 2 — Local DB & Zero-Backlog Learn Engine:** Local persistence, `syllabus.json` import, tick-to-advance date rollover + unit tests, `Saved` tab.
3. **Slice 3 — Pre-Fetch Sync Worker:** Async background worker pulling published `daily_edition.json` / `syllabus.json` from `agent-engine/` output + 3-second fallback + offline caching.
4. **Slice 4 — Resilience & Polish:** Airplane-mode tests, code-block/math reader QA, scroll/memory profiling, Light/Dark contrast audit.

---

## 10. Open Decisions to Confirm During `/plan`
1. **Mobile Framework:** Flutter vs. React Native (Expo) vs. Native Android (Kotlin/Jetpack Compose first).
2. **LLM Provider for `agent-engine/`:** Low-cost API model for curation/critic loops (e.g., Gemini API / Groq / local Ollama during dev).
3. **Artifact Hosting:** GitHub repo branch/GitHub Pages/Releases JSON served directly to the mobile pre-fetch worker (free, zero backend server).

### Locked Decisions (Confirmed)
* **Mobile Framework & UI Overrides:** Native Android (**Kotlin + Jetpack Compose**), **Direct-to-Feed `Today` screen** (no pre-reveal Hero button gate), **no TTS** (audio TTS explicitly excluded).
* **v1.1 Product Upgrades (Confirmed):**
  * **Clickable Original Links (Chrome Custom Tabs):** `Today` article cards open the original webpage in theme-matched Android Chrome Custom Tabs so diagrams, code, and math render intact; backend still verifies HTTP 200, paywalls, read-time caps, SHA-256, and verbatim `lead_excerpt` (`daily_edition.json` compacts `verbatim_body_md` to `""`).
  * **Two Read-Time Tiers:** `3` **Quick Reads** (`< 7 min`, `1–6 min`) + `3` **Deep Reads** (`≤ 15 min` max each: `TECH_HISTORY`, `AI_ENG`, `STARTUP_PROD`).
  * **Shipped Tools & Repos:** Renamed from Builder-First AI Picks, fed by live Show HN + evergreen fallback.
  * **Learn Tab Voluntary Advance:** Zero-backlog preserved (missed days never stack), plus voluntary **← Previous / Next Lesson →** navigation anytime.
  * **Customizable Today's Intentions:** Editable 1–3 daily goals card right on `Today` with optional **Suggest** button and dismissible yesterday carry-over chip.
* **LLM Provider (`agent-engine/`):** **Groq API** (OpenAI-compatible endpoint `https://api.groq.com/openai/v1/chat/completions`, default model `openai/gpt-oss-120b`, configurable via `GROQ_API_KEY` and `GROQ_MODEL`).
* **Artifact Hosting:** **GitHub Pages** serving static HTTPS JSON artifacts (`daily_edition.json` and `syllabus.json`) at `https://harsh-1196.github.io/custom-learning-app`.
* **Monorepo Structure:**
  * `agent-engine/` — Python 3.12+ backend (Loop Engineering → LangGraph → MCP → Evals → GitHub Actions).
  * `mobile-app/` — Native Android Kotlin / Jetpack Compose offline-first client.
