#!/usr/bin/env python3
"""
Daily lexicon candidate extractor for FS Keyboard.

Currently focused on PTT title scraping as a high-signal source for
Taiwanese internet slang. Outputs a JSON delta that can be reviewed
or later merged into the RIME dictionary.

Usage (local):
    python scripts/update_lexicon.py

Intended to run daily via GitHub Actions.
"""

import json
import re
import time
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable

import jieba
import requests

# ---------------------------------------------------------------------------
# Config
# ---------------------------------------------------------------------------

BOARDS = [
    "Gossiping",
    "C_Chat",
    "joke",
    "Baseball",
    "WomenTalk",
    "Stock",
    "Tech_Job",
]

PAGES_PER_BOARD = 2          # how many index pages to fetch per board
MIN_WORD_LEN = 2
MAX_WORD_LEN = 8
MIN_FREQ = 2                 # appear at least this many times across titles
REQUEST_DELAY = 1.2          # seconds between requests (be polite)

OUTPUT_DIR = Path("lexicon-updates/candidates")
EXISTING_DICT = Path("app/src/main/assets/rime/shared/fs_zhuyin.dict.yaml")

USER_AGENT = (
    "Mozilla/5.0 (compatible; FSKeyboardLexiconBot/1.0; "
    "+https://github.com/fanice1998/fs_keyboard_android)"
)

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

def fetch_ptt_index(board: str, page: int | None = None) -> str:
    """Fetch a PTT board index page. page=None means the latest page."""
    if page is None:
        url = f"https://www.ptt.cc/bbs/{board}/index.html"
    else:
        url = f"https://www.ptt.cc/bbs/{board}/index{page}.html"

    headers = {"User-Agent": USER_AGENT}
    # PTT requires over18 cookie for some boards
    cookies = {"over18": "1"}

    resp = requests.get(url, headers=headers, cookies=cookies, timeout=15)
    resp.raise_for_status()
    return resp.text


def extract_titles(html: str) -> list[str]:
    """Very simple title extractor from PTT index HTML."""
    # PTT index titles are in <div class="title"> ... <a ...>title</a>
    titles = re.findall(
        r'<div class="title">\s*<a[^>]*>([^<]+)</a>',
        html,
        flags=re.IGNORECASE,
    )
    return [t.strip() for t in titles if t.strip()]


def segment_with_jieba(text: str) -> Iterable[str]:
    """Segment text using jieba and yield candidate words."""
    # cut_for_search gives more overlapping candidates, good for slang discovery
    for token in jieba.cut_for_search(text):
        token = token.strip()
        if not token:
            continue
        # Keep only CJK-dominant tokens of reasonable length
        if re.fullmatch(r"[\u4e00-\u9fff]+", token) and MIN_WORD_LEN <= len(token) <= MAX_WORD_LEN:
            yield token


def load_existing_words() -> set[str]:
    """Load words already present in the RIME dictionary (best-effort)."""
    words: set[str] = set()
    if not EXISTING_DICT.exists():
        return words

    in_entries = False
    for line in EXISTING_DICT.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = line.strip()
        if line == "...":
            in_entries = True
            continue
        if not in_entries or not line or line.startswith("#"):
            continue
        # RIME dict line format: word\tcode\tfreq
        parts = line.split("\t")
        if parts:
            words.add(parts[0])
    return words


def main() -> None:
    print(f"[{datetime.now(timezone.utc).isoformat()}] Starting lexicon update")

    all_titles: list[str] = []

    for board in BOARDS:
        print(f"Fetching board: {board}")
        try:
            # First get the latest page to discover current index number if needed
            html = fetch_ptt_index(board)
            titles = extract_titles(html)
            all_titles.extend(titles)
            print(f"  -> {len(titles)} titles")

            # Optionally fetch previous pages (simple approach: just latest for now)
            time.sleep(REQUEST_DELAY)
        except Exception as e:
            print(f"  !! Failed to fetch {board}: {e}")
            continue

    print(f"Total titles collected: {len(all_titles)}")

    # Count candidate words
    counter: Counter[str] = Counter()
    for title in all_titles:
        for word in segment_with_jieba(title):
            counter[word] += 1

    existing = load_existing_words()
    print(f"Existing dictionary size (approx): {len(existing)}")

    candidates = []
    for word, freq in counter.most_common():
        if freq < MIN_FREQ:
            continue
        if word in existing:
            continue
        candidates.append({"word": word, "freq": freq})

    # Keep top N to avoid noise
    candidates = candidates[:200]

    today = datetime.now(timezone.utc).strftime("%Y-%m-%d")
    OUTPUT_DIR.mkdir(parents=True, exist_ok=True)

    out_path = OUTPUT_DIR / f"{today}.json"
    payload = {
        "date": today,
        "source": "ptt-titles",
        "boards": BOARDS,
        "candidate_count": len(candidates),
        "candidates": candidates,
    }

    out_path.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    print(f"Wrote {len(candidates)} candidates to {out_path}")

    # Also write a latest.json for easy consumption
    latest = OUTPUT_DIR / "latest.json"
    latest.write_text(
        json.dumps(payload, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    print(f"Updated {latest}")


if __name__ == "__main__":
    main()
