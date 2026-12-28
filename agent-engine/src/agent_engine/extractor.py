"""Deterministic verbatim article extraction and integrity verification.

Zero LLM calls happen in this module. HTML chrome (navbars, sidebars, ads,
scripts, popups) is stripped deterministically while preserving headings,
paragraphs, code blocks, tables, inline links, and formulas intact.
"""

from __future__ import annotations

import hashlib
import re
from dataclasses import dataclass
from urllib.parse import urljoin, urlsplit

import httpx
import trafilatura
from bs4 import BeautifulSoup, Tag
from markdownify import markdownify as md_convert

_CHROME_TAGS = ("nav", "header", "footer", "aside", "script", "style", "noscript", "form", "svg")
_CHROME_ATTR_RE = re.compile(
    r"\b(nav|navbar|sidebar|cookie|newsletter|advert|ads|promo|banner|popup|modal|footer|header)\b",
    re.IGNORECASE,
)
_FENCE_RE = re.compile(r"^ {0,3}(`{3,}|~{3,})(.*)$")
_MD_LINK_RE = re.compile(r"!?\[([^\]]+)\]\((?:[^()]+|\([^()]*\))*\)")
_MD_IMAGE_RE = re.compile(r"!\[[^\]]*\]\([^)]*\)")
_WS_RE = re.compile(r"\s+")
_PAYWALL_PHRASES = (
    "subscribe to continue reading",
    "members-only story",
    "sign in to read the full",
    "become a paid subscriber",
    "this post is for paid subscribers",
    "create a free account to continue reading",
    "already a subscriber? sign in",
)
_SENTENCE_SPLIT_RE = re.compile(r"(?<=[.!?])\s+")


class ExtractionError(ValueError):
    """Raised when deterministic fetching or verbatim extraction fails validation."""

    def __init__(self, url: str, reason: str) -> None:
        self.url = url
        self.reason = reason
        super().__init__(f"{url}: {reason}")


_BAD_IMAGE_SUBSTRINGS = (
    ".gif",
    ".svg",
    "turbifycdn",
    "trans_1x1",
    "spacer",
    "favicon",
    "sprite",
    "pixel",
)


@dataclass(frozen=True)
class ExtractionResult:
    canonical_url: str
    http_status: int
    title: str | None
    author: str | None
    verbatim_body_md: str
    content_sha256: str
    word_count: int
    read_time_min: int
    code_fences_balanced: bool
    is_paywalled: bool
    image_url: str | None = None


def check_balanced_code_fences(markdown: str) -> bool:
    """Return True iff all fenced code blocks (``` or ~~~) are properly closed."""
    open_char: str | None = None
    open_len = 0

    for line in markdown.splitlines():
        match = _FENCE_RE.match(line)
        if not match:
            continue
        fence = match.group(1)
        info = match.group(2).strip()
        char = fence[0]
        length = len(fence)

        if open_char is None:
            # CommonMark §4.5: backtick fence info strings cannot contain backticks.
            if char == "`" and "`" in info:
                continue
            open_char = char
            open_len = length
        elif char == open_char and length >= open_len and not info:
            open_char = None
            open_len = 0

    return open_char is None


def compute_content_sha256(verbatim_body_md: str) -> str:
    return hashlib.sha256(verbatim_body_md.encode("utf-8")).hexdigest()


def estimate_read_time_min(verbatim_body_md: str) -> int:
    word_count = len(verbatim_body_md.split())
    return max(1, round(word_count / 220))


def detect_paywall(
    html: str,
    extracted_md: str,
    word_count: int,
    http_status: int = 200,
) -> bool:
    if http_status in {401, 402, 403}:
        return True
    if word_count >= 250:
        return False
    combined = f"{extracted_md}\n{html}".lower()
    return any(phrase in combined for phrase in _PAYWALL_PHRASES)


def _code_language_callback(el: Tag) -> str | None:
    """Extract language identifier from <code> or parent <pre> class attributes."""
    candidates: list[str] = []
    if el.name == "pre":
        code_child = el.find("code")
        if isinstance(code_child, Tag):
            classes = code_child.get("class")
            if isinstance(classes, list):
                candidates.extend(str(c) for c in classes)
    classes = el.get("class")
    if isinstance(classes, list):
        candidates.extend(str(c) for c in classes)

    for cls_name in candidates:
        lower = cls_name.lower()
        if lower.startswith("language-"):
            return cls_name[len("language-") :]
        if lower.startswith("lang-"):
            return cls_name[len("lang-") :]
    return None


def _is_usable_image_url(candidate: str) -> bool:
    lower = candidate.lower()
    if not lower.startswith(("http://", "https://")):
        return False
    return not any(bad in lower for bad in _BAD_IMAGE_SUBSTRINGS)


def _extract_image_url(soup: BeautifulSoup, page_url: str) -> str | None:
    selectors = (
        ("meta", {"property": "og:image:secure_url"}),
        ("meta", {"property": "og:image"}),
        ("meta", {"name": "twitter:image"}),
        ("meta", {"name": "twitter:image:src"}),
    )
    for tag_name, attrs in selectors:
        tag = soup.find(tag_name, attrs=attrs)
        if not isinstance(tag, Tag):
            continue
        raw = tag.get("content")
        if not isinstance(raw, str) or not raw.strip():
            continue
        resolved = urljoin(page_url, raw.strip())
        if _is_usable_image_url(resolved):
            return resolved
    return None


def _extract_metadata(
    soup: BeautifulSoup,
    page_url: str = "",
) -> tuple[str | None, str | None, str | None]:
    title: str | None = None
    h1 = soup.find("h1")
    if isinstance(h1, Tag):
        h1_text = h1.get_text(" ", strip=True)
        if h1_text:
            title = h1_text
    if title is None and soup.title and soup.title.string:
        title_text = soup.title.string.strip()
        if title_text:
            title = title_text

    author: str | None = None
    meta_author = soup.find("meta", attrs={"name": re.compile(r"^author$", re.I)})
    if isinstance(meta_author, Tag):
        content = meta_author.get("content")
        if isinstance(content, str) and content.strip():
            author = content.strip()

    image_url = _extract_image_url(soup, page_url) if page_url else None
    return title, author, image_url


def _find_main_container(soup: BeautifulSoup) -> Tag:
    for selector in ("article", "main", "body"):
        found = soup.find(selector)
        if isinstance(found, Tag):
            return found
    return soup


def _extract_with_bs4_markdownify(html: str) -> str:
    soup = BeautifulSoup(html, "html.parser")
    container = _find_main_container(soup)

    for tag_name in _CHROME_TAGS:
        for el in container.find_all(tag_name):
            el.decompose()

    # Strip all <img> elements so spacer/title GIFs (e.g. paulgraham.com) never pollute excerpts.
    for img in container.find_all("img"):
        img.decompose()

    # Unwrap legacy HTML layout tables (e.g. paulgraham.com <table><font>...</font></table>)
    # while keeping genuine data tables that contain <th> header cells.
    for table in list(container.find_all("table")):
        if not table.parent:
            continue
        has_th = table.find("th") is not None
        has_font = table.find("font") is not None
        text_len = len(table.get_text(" ", strip=True))
        if has_font or (not has_th and text_len > 300):
            for inner_tag in list(table.find_all(["tbody", "thead", "tfoot", "tr", "td"])):
                inner_tag.unwrap()
            table.unwrap()

    for el in list(container.find_all(True)):
        if el.attrs is None:
            continue
        cls_val = el.get("class")
        cls_str = " ".join(str(c) for c in cls_val) if isinstance(cls_val, list) else ""
        id_val = str(el.get("id") or "")
        if _CHROME_ATTR_RE.search(f"{cls_str} {id_val}") and el.name not in {
            "article",
            "main",
            "body",
            "h1",
            "h2",
            "h3",
            "p",
            "pre",
            "code",
            "table",
        }:
            el.decompose()

    raw_md = str(
        md_convert(
            str(container),
            heading_style="ATX",
            code_language_callback=_code_language_callback,
            bullets="-",
        )
    )
    cleaned_lines = [line.rstrip() for line in raw_md.splitlines()]
    collapsed = re.sub(r"\n{3,}", "\n\n", "\n".join(cleaned_lines)).strip()
    return collapsed


def extract_verbatim_markdown(
    html: str,
    url: str,
) -> tuple[str, str | None, str | None, str | None]:
    """Deterministically extract clean verbatim Markdown plus (title, author, image_url)."""
    soup = BeautifulSoup(html, "html.parser")
    title, author, image_url = _extract_metadata(soup, url)

    container = _find_main_container(soup)
    has_pre_blocks = bool(container.find("pre"))
    container_copy = BeautifulSoup(str(container), "html.parser")
    for tag_name in _CHROME_TAGS:
        for el in container_copy.find_all(tag_name):
            el.decompose()
    container_word_count = len(container_copy.get_text(" ", strip=True).split())

    traf_md = trafilatura.extract(
        html,
        url=url,
        output_format="markdown",
        include_formatting=True,
        include_links=True,
        include_images=True,
        include_tables=True,
        favor_recall=True,
    )
    traf_text = (traf_md or "").strip()
    traf_words = len(traf_text.split())
    traf_has_fences = "```" in traf_text or "~~~" in traf_text

    # Safeguard: fall back deterministically to BeautifulSoup + markdownify if
    # trafilatura returned nothing, stripped <pre> code blocks, or dropped >50% of text.
    if (
        not traf_text
        or ".gif" in traf_text.lower()
        or "turbifycdn" in traf_text.lower()
        or (has_pre_blocks and not traf_has_fences)
        or (container_word_count >= 100 and traf_words < container_word_count * 0.5)
    ):
        fallback_md = _extract_with_bs4_markdownify(html)
        if fallback_md:
            return fallback_md, title, author, image_url

    return traf_text, title, author, image_url


def normalize_for_verbatim_match(text: str) -> str:
    """Normalize whitespace and Markdown punctuation without changing wording."""
    without_links = _MD_LINK_RE.sub(r"\1", text)
    cleaned = without_links.translate(str.maketrans("", "", "*_`#>"))
    return _WS_RE.sub(" ", cleaned).strip().lower()


def is_verbatim_excerpt(excerpt: str, verbatim_body_md: str, min_chars: int = 25) -> bool:
    """Verify excerpt is a verbatim substring of the original article body.

    Rejects injected Markdown links/URLs not present in the original text.
    """
    if "](" in excerpt and excerpt.strip() not in verbatim_body_md:
        return False
    norm_excerpt = normalize_for_verbatim_match(excerpt)
    if len(norm_excerpt) < min_chars:
        return False
    norm_body = normalize_for_verbatim_match(verbatim_body_md)
    return norm_excerpt in norm_body


def _extract_prose_line_clean(text: str) -> str:
    without_imgs = _MD_IMAGE_RE.sub("", text)
    return _WS_RE.sub(" ", without_imgs).strip()


def extract_default_lead_excerpt(verbatim_body_md: str, max_chars: int = 240) -> str:
    """Deterministically pull the opening prose paragraph (1-2 verbatim sentences)."""
    open_char: str | None = None
    open_len = 0
    for block in re.split(r"\n\s*\n", verbatim_body_md.strip()):
        stripped = block.strip()
        if not stripped:
            continue
        lines = stripped.splitlines()
        started_in_fence = open_char is not None
        saw_fence = False
        for line in lines:
            match = _FENCE_RE.match(line)
            if not match:
                continue
            fence = match.group(1)
            info = match.group(2).strip()
            char = fence[0]
            length = len(fence)
            if open_char is None:
                if char == "`" and "`" in info:
                    continue
                open_char = char
                open_len = length
                saw_fence = True
            elif char == open_char and length >= open_len and not info:
                open_char = None
                open_len = 0
                saw_fence = True
        if started_in_fence or saw_fence or open_char is not None:
            continue
        if stripped.startswith(("#", "|", "![")):
            continue
        if ".gif" in stripped.lower() or "turbifycdn" in stripped.lower():
            continue
        paragraph = _extract_prose_line_clean(stripped)
        alpha_count = sum(1 for ch in paragraph if ch.isalpha())
        if len(paragraph) < 40 or alpha_count < 30:
            continue
        sentences = _SENTENCE_SPLIT_RE.split(paragraph)
        chosen = sentences[0]
        if len(sentences) > 1 and len(chosen) + 1 + len(sentences[1]) <= max_chars:
            chosen = f"{chosen} {sentences[1]}"
        if len(chosen) > max_chars:
            chosen = chosen[: max_chars - 3].rsplit(" ", 1)[0].rstrip(",;:") + "..."
        return chosen
    # Last-resort deterministic slice ignoring images/tables/GIF URLs
    fallback_lines = [
        _extract_prose_line_clean(ln)
        for ln in verbatim_body_md.splitlines()
        if not ln.strip().startswith(("#", "|", "!["))
        and ".gif" not in ln.lower()
        and "turbifycdn" not in ln.lower()
    ]
    collapsed = _WS_RE.sub(" ", " ".join(x for x in fallback_lines if x)).strip()
    return collapsed[:max_chars]


def extract_from_html(
    html: str,
    canonical_url: str,
    http_status: int = 200,
    min_words: int = 150,
    max_read_time_min: int | None = None,
) -> ExtractionResult:
    """Run full deterministic extraction and integrity checks on raw HTML."""
    if http_status in {401, 402, 403}:
        raise ExtractionError(canonical_url, f"Paywalled or forbidden HTTP {http_status}")
    if http_status != 200:
        raise ExtractionError(canonical_url, f"Expected HTTP 200, got HTTP {http_status}")

    verbatim_md, title, author, image_url = extract_verbatim_markdown(html, canonical_url)
    word_count = len(verbatim_md.split())
    paywalled = detect_paywall(html, verbatim_md, word_count, http_status=http_status)
    if paywalled:
        raise ExtractionError(canonical_url, "Detected soft paywall or gated preview content")
    if word_count < min_words:
        raise ExtractionError(
            canonical_url,
            f"Extracted body too short ({word_count} words < minimum {min_words})",
        )
    balanced = check_balanced_code_fences(verbatim_md)
    if not balanced:
        raise ExtractionError(canonical_url, "Unbalanced Markdown code fences detected")

    read_time_min = estimate_read_time_min(verbatim_md)
    if max_read_time_min is not None and read_time_min > max_read_time_min:
        raise ExtractionError(
            canonical_url,
            f"Article exceeds {max_read_time_min}-minute read limit ({read_time_min} min)",
        )

    return ExtractionResult(
        canonical_url=canonical_url,
        http_status=http_status,
        title=title,
        author=author,
        verbatim_body_md=verbatim_md,
        content_sha256=compute_content_sha256(verbatim_md),
        word_count=word_count,
        read_time_min=read_time_min,
        code_fences_balanced=balanced,
        is_paywalled=paywalled,
        image_url=image_url,
    )


def _fetch_wikipedia_summary(
    url: str,
    http_client: httpx.Client,
) -> tuple[str | None, str | None, str | None]:
    """Fetch clean title, summary extract, and Wikimedia hero image via Wikipedia REST API."""
    parts = urlsplit(url)
    if "en.wikipedia.org" not in parts.netloc.lower() or not parts.path.startswith("/wiki/"):
        return None, None, None
    slug = parts.path[len("/wiki/") :].split("#", 1)[0].strip("/")
    if not slug or ":" in slug:
        return None, None, None
    api_url = f"https://en.wikipedia.org/api/rest_v1/page/summary/{slug}"
    try:
        resp = http_client.get(
            api_url,
            follow_redirects=True,
            headers={
                "User-Agent": "DailySignalBot/1.3 (https://github.com/Harsh-1196/custom-learning-app)"
            },
        )
        if resp.status_code != 200:
            return None, None, None
        data = resp.json()
    except (httpx.HTTPError, ValueError):
        return None, None, None

    title_raw = data.get("title")
    title = str(title_raw).strip() if isinstance(title_raw, str) and title_raw.strip() else None
    extract_raw = data.get("extract")
    extract = (
        str(extract_raw).strip()
        if isinstance(extract_raw, str) and extract_raw.strip()
        else None
    )
    img: str | None = None
    thumb = data.get("thumbnail")
    if isinstance(thumb, dict) and isinstance(thumb.get("source"), str):
        cand = str(thumb["source"]).strip()
        if _is_usable_image_url(cand):
            img = cand
    if img is None:
        orig = data.get("originalimage")
        if isinstance(orig, dict) and isinstance(orig.get("source"), str):
            cand = str(orig["source"]).strip()
            if _is_usable_image_url(cand):
                img = cand
    return title, extract, img


def fetch_and_extract_article(
    url: str,
    http_client: httpx.Client,
    min_words: int = 150,
    max_read_time_min: int | None = None,
) -> ExtractionResult:
    """Fetch a live URL with tight timeout and run deterministic verbatim extraction."""
    # Wikipedia REST API gives crisp hero photos & clean opening summaries without scraping bloat.
    if "en.wikipedia.org/wiki/" in url.lower():
        w_title, w_extract, w_img = _fetch_wikipedia_summary(url, http_client)
        if w_extract and len(w_extract.split()) >= 30:
            return ExtractionResult(
                canonical_url=url,
                http_status=200,
                title=w_title,
                author="Wikipedia",
                verbatim_body_md=w_extract,
                content_sha256=compute_content_sha256(w_extract),
                word_count=len(w_extract.split()),
                read_time_min=min(
                    max_read_time_min or 8,
                    max(4, min(10, estimate_read_time_min(w_extract) + 5)),
                ),
                code_fences_balanced=True,
                is_paywalled=False,
                image_url=w_img,
            )

    effective_min_words = 80 if "folklore.org" in url.lower() else min_words
    try:
        response = http_client.get(
            url,
            follow_redirects=True,
            headers={
                "User-Agent": "DailySignalBot/1.3 (https://github.com/Harsh-1196/custom-learning-app)"
            },
        )
    except httpx.TimeoutException as exc:
        raise ExtractionError(url, f"Request timed out: {exc}") from exc
    except httpx.HTTPError as exc:
        raise ExtractionError(url, f"HTTP request failed: {exc}") from exc

    return extract_from_html(
        html=response.text,
        canonical_url=url,
        http_status=response.status_code,
        min_words=effective_min_words,
        max_read_time_min=max_read_time_min,
    )
