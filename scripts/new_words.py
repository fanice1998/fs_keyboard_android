#!/usr/bin/env python3
"""
Makes the keyboard's list of new words: names, shows, games and events that people read about on Chinese
Wikipedia these days and that the lexicon does not have. See docs/new-words.md.

    python scripts/new_words.py --lexicon data/feixue --state <folder>

The page view counts are CC0 and the titles CC BY-SA 4.0, so an app that is sold may use the list.
<folder> keeps the counts of the last days, so each run only downloads what is missing.
"""

import argparse
import gzip
import json
import math
import re
import sys
import time
import urllib.error
import urllib.request
import zlib
from collections import Counter, defaultdict
from datetime import datetime, timedelta, timezone
from itertools import product
from pathlib import Path

import opencc

ROOT = Path(__file__).resolve().parent.parent
EXCLUDED = ROOT / "lexicon-updates" / "excluded.txt"
SURNAMES = ROOT / "lexicon-updates" / "surnames.tsv"

DUMPS = "https://dumps.wikimedia.org/other/pageviews/{0:%Y}/{0:%Y-%m}/pageviews-{0:%Y%m%d}-{1:02d}0000.gz"
AGENT = "FsKeyboardNewWords/1.0 (https://github.com/fanice1998/fs_keyboard_android)"

# UTC. Noon and eight in the evening in Taiwan: two files of 40 MB instead of the 24 of a whole day.
HOURS = (4, 12)
# Counts are kept this long, and a word has to be read on so many of these days.
DAYS = 14
LEAST_DAYS = 6
LEAST_VIEWS = 60
MOST_WORDS = 6000
# Titles stored per day. Far more than can get on the list.
TITLES_PER_DAY = 30000
# A list much shorter than this means that something broke.
LEAST_WORDS = 1000

HAN = re.compile(r"[\u4e00-\u9fff]+")
SHORTEST, LONGEST = 3, 8

# Names of pages about something, not words anybody types,
NOT_A_WORD = re.compile(r"(列表|年表|職表|一覽|消歧義|爭議|命案|碎屍案|遇害案|殺人案|條目|排名|的演變|行政區劃|選舉區|車次|方式)$|^(對.+的|關於|歷屆|歷任)")
# and what a keyboard should not bring up by itself.
NOT_OFFERED = re.compile(r"自殺|自殘|陰莖|陰道|陰部|陰蒂|射精|性交|口交|肛交|乳交|手淫|自慰|性器|色情|三級片|裸體|強姦|性愛|性行為|情色|亂倫|戀童|快感")
# A game or film and all that came after it: the word is what stands in front.
SERIES = re.compile(r"(系列電影|電影系列|遊戲系列|系列)$")


# --- page views -------------------------------------------------------------

def clean(title: str) -> str | None:
    """The title without what is in brackets or between the parts of a foreign name. None when it is not all 漢字."""
    title = re.sub(r"[ _]*[(（].*", "", title).replace("·", "").replace("・", "").replace("•", "")
    title = SERIES.sub("", title)
    return title if SHORTEST <= len(title) <= LONGEST and HAN.fullmatch(title) else None


def views_in(lines) -> Counter:
    """Views per title from the lines of one hour: `project title views bytes`, sorted by project."""
    seen = Counter()
    for line in lines:
        if not line.startswith((b"zh ", b"zh.m ")):
            continue
        parts = line.decode("utf-8", "replace").split(" ")
        if len(parts) < 3 or not parts[2].isdigit():
            continue
        title = clean(parts[1])
        if title:
            seen[title] += int(parts[2])
    return seen


def lines_of(url: str):
    """The unpacked lines of a .gz without keeping the file."""
    request = urllib.request.Request(url, headers={"User-Agent": AGENT})
    with urllib.request.urlopen(request, timeout=60) as answer:
        unpack = zlib.decompressobj(31)
        rest = b""
        while chunk := answer.read(1 << 20):
            *lines, rest = (rest + unpack.decompress(chunk)).split(b"\n")
            yield from lines
        if not unpack.eof:
            raise OSError("cut off: " + url)


def fetch_day(day) -> Counter:
    seen = Counter()
    for hour in HOURS:
        for attempt in range(4):
            try:
                seen += views_in(lines_of(DUMPS.format(day, hour)))
                break
            except urllib.error.HTTPError as error:
                if error.code == 404 or attempt == 3:
                    raise
            except (OSError, zlib.error):
                if attempt == 3:
                    raise
            time.sleep(20 * (attempt + 1))
    return seen


def update_days(folder: Path, today) -> dict[str, Counter]:
    """The counts of the last [DAYS] days there are. Downloads the missing ones and drops older files."""
    folder.mkdir(parents=True, exist_ok=True)
    days = {}
    for back in range(1, DAYS + 1):
        day = today - timedelta(days=back)
        file = folder / f"{day:%Y%m%d}.tsv.gz"
        if not file.exists():
            try:
                seen = fetch_day(day)
            except (OSError, zlib.error) as error:
                # Yesterday's may not be out yet. The next run tries again.
                print(f"{day:%Y-%m-%d}: {error}", file=sys.stderr)
                continue
            rows = "".join(f"{title}\t{views}\n" for title, views in seen.most_common(TITLES_PER_DAY))
            file.write_bytes(gzip.compress(rows.encode(), mtime=0))
            print(f"{day:%Y-%m-%d}: {len(seen)} titles")
        with gzip.open(file, "rt", encoding="utf-8") as lines:
            days[file.name[:8]] = Counter({title: int(views) for title, views in (line.rstrip("\n").split("\t") for line in lines)})
    for file in folder.glob("*.tsv.gz"):
        if file.name[:8] not in days:
            file.unlink()
    return days


# --- the lexicon ------------------------------------------------------------

class Lexicon:
    """The word tables the keyboard's lexicon is made of, see docs/feixue.md."""

    def __init__(self, folder: Path):
        self.words: set[str] = set()
        self.readings: dict[str, list[tuple[str, float]]] = defaultdict(list)
        self.chances: dict[str, float] = {}
        with gzip.open(folder / "unigrams.tsv.gz", "rt", encoding="utf-8") as lines:
            for line in lines:
                word, chance = line.rstrip("\n").split("\t")
                self.chances[word] = float(chance)
        # The most common word per reading, tones left out: most people do not type them.
        self.rivals: dict[str, float] = defaultdict(float)
        with gzip.open(folder / "words.tsv.gz", "rt", encoding="utf-8") as lines:
            for line in lines:
                word, reading, share, flags = line.rstrip("\n").split("\t")
                self.words.add(word)
                if flags:
                    continue
                self.readings[word].append((reading, float(share)))
                chance = self.chances.get(word, 1e-8) * float(share)
                key = toneless(reading)
                self.rivals[key] = max(self.rivals[key], chance)
        self.longest = max(map(len, self.readings))

    def cut(self, text: str) -> list[str] | None:
        """[text] in the lexicon's words, the likeliest way. None when a character has no reading."""
        best = [(0.0, 0)] + [(-math.inf, 0)] * len(text)
        for end in range(1, len(text) + 1):
            for start in range(max(0, end - self.longest), end):
                word = text[start:end]
                if word not in self.readings:
                    continue
                score = best[start][0] + math.log(self.chances.get(word, 1e-8))
                if score > best[end][0]:
                    best[end] = (score, start)
        if best[-1][0] == -math.inf:
            return None
        words, end = [], len(text)
        while end:
            start = best[end][1]
            words.append(text[start:end])
            end = start
        return words[::-1]


def toneless(reading: str) -> str:
    return re.sub("[ˊˇˋ˙]", "", reading)


# --- words ------------------------------------------------------------------

LEAST_SHARE = 0.15
MOST_READINGS = 4


def readings_of(word: str, lexicon: Lexicon, surnames: dict[str, str]) -> list[tuple[str, float]]:
    """How [word] can be read, by the words and characters it is made of, each with its share."""
    parts = lexicon.cut(word)
    if parts is None:
        return []
    choices = [lexicon.readings[part] for part in parts]
    # 單立文, but not 單身男女: only a character that stands alone in front of a name is read as a surname.
    if len(word) <= 4 and len(parts[0]) == 1 and parts[0] in surnames:
        own = surnames[parts[0]]
        others = [(reading, share * 0.3) for reading, share in choices[0] if reading != own]
        choices[0] = [(own, 1.0)] + others
    found: dict[str, float] = {}
    for combination in product(*(sorted(some, key=lambda it: -it[1])[:MOST_READINGS] for some in choices)):
        reading = " ".join(part for part, _ in combination)
        found[reading] = max(found.get(reading, 0.0), math.prod(share for _, share in combination))
    top = max(found.values())
    kept = sorted(((r, s) for r, s in found.items() if s >= LEAST_SHARE * top), key=lambda it: -it[1])[:MOST_READINGS]
    total = sum(share for _, share in kept)
    return [(reading, share / total) for reading, share in kept]


# How much more often a page is opened than its title is typed. The names the lexicon has say exp(-4.2); four times
# that got more new words right and still no everyday sentence wrong.
VIEW_TO_CHANCE = math.exp(-2.8)
# No new word is taken for more common than this,
MOST_CHANCE = 4e-6
# and where the lexicon has a word with the same sound, it stays this far behind it.
BEHIND_RIVAL = 0.1


def select(days: dict[str, Counter], lexicon: Lexicon, excluded: set[str], surnames: dict[str, str]) -> list[dict]:
    """The words of the list, most read first."""
    names: dict[str, str] = {}
    views: Counter = Counter()
    on: dict[str, set] = defaultdict(set)
    for day, seen in days.items():
        for title, count in seen.items():
            word = names.get(title)
            if word is None:
                word = names[title] = taiwanese(title)
            views[word] += count
            on[word].add(day)
    total = sum(views.values())
    # The first days after the start there are fewer to go by.
    least_days = min(LEAST_DAYS, max(1, len(days) // 2))
    least_views = LEAST_VIEWS * len(days) / DAYS
    rows = []
    for word, count in views.most_common():
        if count < least_views or len(rows) == MOST_WORDS:
            break
        if word in lexicon.words or word.replace("台", "臺") in lexicon.words:
            continue
        if word in excluded or len(on[word]) < least_days:
            continue
        if not SHORTEST <= len(word) <= LONGEST or NOT_A_WORD.search(word) or NOT_OFFERED.search(word):
            continue
        readings = readings_of(word, lexicon, surnames)
        if not readings:
            continue
        chance = min(MOST_CHANCE, count / total * VIEW_TO_CHANCE)
        rival = max(lexicon.rivals.get(toneless(reading), 0.0) for reading, _ in readings)
        if rival:
            chance = min(chance, rival * BEHIND_RIVAL)
        rows.append({"word": word, "readings": readings, "chance": chance})
    return rows


TO_TAIWAN = opencc.OpenCC("s2twp").convert
TO_SIMPLIFIED = opencc.OpenCC("t2s").convert
# Right in both scripts as a family name, where OpenCC takes them for the Simplified form of another character.
KEPT_SURNAMES = "朴于余范姜涂谷游"
# 佔 only in the words for taking something. Elsewhere, mostly in names, it is 占.
TAKING = re.compile(r"佔(?=[領據有用中])|(?<=[霸侵獨強攻])佔")


def taiwanese(title: str) -> str:
    """The title in the characters people in Taiwan type."""
    word = TO_TAIWAN(title)
    if word != title and TO_SIMPLIFIED(title) != title:
        # Traditional already: what OpenCC changes there is mostly a character that is right.
        word = title
    if len(title) == len(word):
        if len(word) <= 4 and title[0] in KEPT_SURNAMES:
            word = title[0] + word[1:]
        if len(word) == 3 and title[0] == "钟":
            word = "鍾" + word[1:]
        word = "".join("岳" if old == "岳" else new for old, new in zip(title, word))
    if "佔" in word and not TAKING.search(word):
        word = word.replace("佔", "占")
    return word.replace("臺", "台")


def table(rows: list[dict], date: str) -> str:
    """The file the keyboard reads: word, reading, P(word), P(reading | word), with tabs between."""
    lines = [
        f"# fs-new-words 1 {date}",
        "# Titles of Chinese Wikipedia, CC BY-SA 4.0. Chosen by Wikimedia's page view counts, CC0.",
    ]
    for row in rows:
        for reading, share in row["readings"]:
            lines.append(f"{row['word']}\t{reading}\t{row['chance']:.2e}\t{share:.2f}")
    return "\n".join(lines) + "\n"


def listed(path: Path) -> list[str]:
    if not path.exists():
        return []
    lines = (line.split("#")[0].strip() for line in path.read_text(encoding="utf-8").splitlines())
    return [line for line in lines if line]


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--lexicon", type=Path, required=True)
    parser.add_argument("--state", type=Path, required=True)
    parser.add_argument("--date", type=lambda text: datetime.strptime(text, "%Y-%m-%d").replace(tzinfo=timezone.utc))
    options = parser.parse_args()
    today = options.date or datetime.now(timezone.utc)

    days = update_days(options.state / "days", today)
    if not days:
        sys.exit("no page views")
    excluded = set(listed(EXCLUDED))
    surnames = dict(line.split("\t") for line in listed(SURNAMES))
    rows = select(days, Lexicon(options.lexicon), excluded, surnames)
    if len(rows) < LEAST_WORDS:
        sys.exit(f"only {len(rows)} words, so the list stays as it was")
    file = options.state / "words.tsv"
    before = {line.split("\t")[0] for line in file.read_text(encoding="utf-8").splitlines()} if file.exists() else set()
    file.write_text(table(rows, f"{today:%Y-%m-%d}"), encoding="utf-8")
    words = [row["word"] for row in rows]
    came = [word for word in words if word not in before]
    print(json.dumps({"days": len(days), "words": len(words), "new since the last list": len(came)}))
    print(" ".join(came[:200]))


if __name__ == "__main__":
    main()
