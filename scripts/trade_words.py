#!/usr/bin/env python3
"""
Makes the one file with the words of every trade that the keyboard downloads once a month, see docs/trade-words.md.

    python scripts/trade_words.py --lexicon data/feixue --state <folder> [--days <folder> --refresh]

The lists in app/src/main/assets/trade-words are the base. With --refresh, titles of Chinese Wikipedia that belong
to a trade and that people read these days are added: the titles are CC BY-SA 4.0 and the page view counts CC0, so
an app that is sold may use them. <folder> keeps what was added in the months before.
"""

import argparse
import json
import re
import sys
import time
import zlib
from collections import Counter, defaultdict, deque
from datetime import datetime, timezone
from pathlib import Path

import new_words
from new_words import EXCLUDED, HAN, NOT_A_WORD, NOT_OFFERED, ROOT, TO_SIMPLIFIED, Lexicon, listed, readings_of, taiwanese, toneless

LISTS = ROOT / "app" / "src" / "main" / "assets" / "trade-words"
TRADES = ("it", "fin", "biz", "co")

DUMPS = "https://dumps.wikimedia.org/zhwiki/latest/zhwiki-latest-{}.sql.gz"

# The categories a trade starts from and how many steps down belong to it. Written in Simplified characters, because
# Wikipedia uses both.
ROOTS = {
    "it": (3, "信息技术 计算机科学 软件 互联网 计算机技术 电脑 电脑硬件 通信技术 程序设计语言"),
    "fin": (3, "金融 会计学 投资 保险学 税务 股票"),
    "biz": (2, "市场营销 市场学 电子商务 销售 物流 采购 工商管理 客户关系管理 广告学 商业文件 商业模式"),
}
# Categories on the way down that lead somewhere else.
ELSEWHERE = re.compile(
    "邮|珠宝|宝石|收藏|玩具|旗|文物|商品|标本|钟|武器|集市|谷仓|仓库$|领土|器官|腐败|战|土地|集团|列车|各国|各大洲|各地|人物|公司|企业|游戏"
    "|作品|史|组织|大学|学校|模板|小作品|列表|奖|会议|期刊|国家|城市|年|动画|电影|电视|小说|音乐|虚构|角色|网站$|家$|者$|博客|社群|文化|政治"
    "|事件|法律|法$|职业|教育|媒体|出版|手机型号|品牌|维基|用户|分类|图像|主题|题材|硬币|钱币|建筑|商人|银行$|超市|商店|食|车|航空|铁路"
)
COMPANIES = re.compile(
    "(软件|软体|科技|资讯科技|信息技术|互联网|网际网路|电子|半导体|电脑|计算机|云计算|云端|通信|电信|金融|证券|保险|支付|金融控股).{0,4}(公司|企业|厂商|提供商)$"
    "|证券交易所上市公司$|银行$"
)
NOT_COMPANIES = re.compile("游戏|已结业|已除牌|中央银行")
# A page in one of these is about a person, an event or something to watch or play, whatever else it is in.
NOT_WORK = re.compile("出生$|逝世$|在世人物|人物$|(?<!机器)人$|家$|事件|案件|案$|诉讼|丑闻|争议|战争|冲突|革命|影片|电影|电视|动画|漫画|小说|作品|游戏|角色|歌曲|组合$|团体$|主播|YouTube|诈骗|运动$|恐怖|雷达|色情|成人|军事|军用|武器|飞机|无人机|导弹|铁路")

# A title counts when it was looked up on so many of the 14 days, and so often in all.
LEAST_DAYS = 4
LEAST_VIEWS = 12
# No added word is taken for more common than this, and next to a word that sounds the same it stays behind.
MOST_CHANCE = 4e-6
LEAST_CHANCE = 5e-7
# For each trade and month. The most read ones come first.
MOST_ADDED = 300
# A list much shorter than this means that something broke.
LEAST_WORDS = 1000


# --- which title belongs to which trade ---------------------------------------

PAGE = re.compile(rb"^(?:INSERT INTO `page` VALUES )?\((\d+),(0|14),'((?:[^'\\]|\\.)*)',([01]),")
TARGET = re.compile(rb"^(?:INSERT INTO `linktarget` VALUES )?\((\d+),14,'((?:[^'\\]|\\.)*)'\)")
LINK_FROM = re.compile(rb"^(?:INSERT INTO `categorylinks` VALUES )?\((\d+),")
LINK_TO = re.compile(rb",'(page|subcat)',\d+,(\d+)\)[,;]?\s*$")


def title_of(raw: bytes) -> str:
    return re.sub(rb"\\(.)", rb"\1", raw).decode("utf-8", "replace")


def read_dump(name: str, take) -> None:
    """Gives every line of a table to [take]. Starts over when the download breaks off."""
    for attempt in range(4):
        try:
            take(new_words.lines_of(DUMPS.format(name)))
            return
        except (OSError, zlib.error) as error:
            print(f"{name}: {error}", file=sys.stderr)
            if attempt == 3:
                raise
            time.sleep(60 * (attempt + 1))


class Categories:
    """Which categories a page is in, for the pages called for, and which categories a category has."""

    def __init__(self, wanted: set[str]):
        self.wanted = wanted
        self.names: dict[int, str] = {}
        self.of: dict[str, set[str]] = defaultdict(set)
        self.below: dict[str, set[str]] = defaultdict(set)
        self.pages: dict[int, str] = {}
        self.categories: dict[int, str] = {}

    def read(self, read=read_dump) -> "Categories":
        read("linktarget", self.take_targets)
        read("page", self.take_pages)
        read("categorylinks", self.take_links)
        return self

    def take_targets(self, lines) -> None:
        for line in lines:
            if row := TARGET.match(line):
                self.names[int(row[1])] = TO_SIMPLIFIED(title_of(row[2]))

    def take_pages(self, lines) -> None:
        for line in lines:
            if not (row := PAGE.match(line)):
                continue
            if row[2] == b"14":
                self.categories[int(row[1])] = TO_SIMPLIFIED(title_of(row[3]))
            elif row[4] == b"0" and (title := new_words.clean(title_of(row[3]))) in self.wanted:
                self.pages[int(row[1])] = title

    def take_links(self, lines) -> None:
        for line in lines:
            source, target = LINK_FROM.match(line), LINK_TO.search(line)
            if not source or not target:
                continue
            above = self.names.get(int(target[2]))
            if above is None:
                continue
            if target[1] == b"subcat":
                if below := self.categories.get(int(source[1])):
                    self.below[above].add(below)
            elif title := self.pages.get(int(source[1])):
                self.of[title].add(above)

    def under(self, roots: list[str], steps: int) -> set[str]:
        found = {root: 0 for root in roots}
        waiting = deque(roots)
        while waiting:
            category = waiting.popleft()
            if found[category] == steps:
                continue
            for below in self.below.get(category, ()):
                if below not in found and not ELSEWHERE.search(below):
                    found[below] = found[category] + 1
                    waiting.append(below)
        return set(found)

    def trades(self) -> dict[str, set[str]]:
        """The trades of each page."""
        trees = {trade: self.under(roots.split(), steps) for trade, (steps, roots) in ROOTS.items()}
        found: dict[str, set[str]] = defaultdict(set)
        for title, categories in self.of.items():
            if any(NOT_WORK.search(it) for it in categories):
                continue
            if any(COMPANIES.search(it) and not NOT_COMPANIES.search(it) for it in categories):
                # A company belongs to one trade only, also when it is about software.
                found[title] = {"co"}
                continue
            for trade, tree in trees.items():
                if categories & tree:
                    found[title].add(trade)
        return found


# --- the lists ----------------------------------------------------------------

# Words of the mainland that OpenCC leaves, and titles that are no words anybody types at work.
NOT_HERE = re.compile("信息|數據庫|數據結構|軟件|硬件|網絡|視頻|服務器|互聯網|程序員|數字人民幣|(史|的對比|陰謀論|名稱|制度)$")
# What a company's name is without the end that nobody types.
COMPANY_END = re.compile("(股份有限公司|有限公司|公司|集團)$")


def read_list(path: Path) -> list[tuple[str, str, float]]:
    rows = (line.split("\t") for line in path.read_text(encoding="utf-8").splitlines() if line and not line.startswith("#"))
    return [(word, reading, float(chance)) for word, reading, chance in rows]


def looked_up(days: dict[str, Counter]) -> Counter:
    """The titles read on enough days, with their views."""
    views: Counter = Counter()
    on: Counter = Counter()
    for seen in days.values():
        views.update(seen)
        on.update(seen.keys())
    least_days = min(LEAST_DAYS, max(1, len(days) // 2))
    least_views = LEAST_VIEWS * len(days) / new_words.DAYS
    return Counter({title: count for title, count in views.items() if on[title] >= least_days and count >= least_views})


def select(views: Counter, total: int, trades: dict[str, set[str]], lexicon: Lexicon, known: set[str]):
    """New rows for each trade, the most read first. [known] words are left out."""
    rows: dict[str, list[tuple[str, str, float]]] = {trade: [] for trade in TRADES}
    seen = set()
    for title, count in views.most_common():
        for trade in trades.get(title, ()):
            word = taiwanese(title)
            if trade == "co":
                word = COMPANY_END.sub("", word)
            if (trade, word) in seen or len(rows[trade]) == MOST_ADDED:
                continue
            seen.add((trade, word))
            if word in known or word in lexicon.words or word.replace("台", "臺") in lexicon.words:
                continue
            if not 3 <= len(word) <= 7 or NOT_A_WORD.search(word) or NOT_OFFERED.search(word) or NOT_HERE.search(word):
                continue
            readings = readings_of(word, lexicon, {})
            if not readings:
                continue
            reading = readings[0][0]
            chance = max(LEAST_CHANCE, min(MOST_CHANCE, count / total * new_words.VIEW_TO_CHANCE))
            if rival := lexicon.rivals.get(toneless(reading), 0.0):
                chance = min(chance, rival * new_words.BEHIND_RIVAL)
            rows[trade].append((word, reading, chance))
    return rows


def merge(base: dict[str, list], added: dict[str, list], excluded: set[str]) -> dict[str, list]:
    """The packaged lists with the added words behind them, the most common words first."""
    merged = {}
    for trade, rows in base.items():
        words = {}
        for word, reading, chance in rows + added.get(trade, []):
            if word not in excluded:
                words.setdefault(word, (word, reading, chance))
        merged[trade] = sorted(words.values(), key=lambda row: (-row[2], row[0]))
    return merged


def sections(lists: dict[str, list]) -> str:
    return "".join(f"## {trade}\n" + "".join(f"{w}\t{r}\t{c:.3g}\n" for w, r, c in rows) for trade, rows in lists.items())


def english_sections() -> str:
    """The packaged English words, each trade's in a section of its own like `it.en`."""
    return "".join(f"## {trade}.en\n" + (LISTS / f"{trade}.en.tsv").read_text(encoding="utf-8") for trade in TRADES)


def table(lists: dict[str, list], date: str) -> str:
    """The file the keyboard reads: a section for each trade, with rows as in the packaged lists."""
    return (
        f"# fs-trade-words 1 {date}\n"
        "# CC BY-SA 4.0. Made from terms of the National Academy for Educational Research (terms.naer.edu.tw), Chinese\n"
        "# Wikipedia and the Chinese texts of open source software. The sources are listed in NOTICE.md.\n"
    ) + sections(lists)


def read_sections(text: str) -> dict[str, list]:
    lists: dict[str, list] = {}
    rows: list = []
    for line in text.splitlines():
        if line.startswith("## "):
            rows = lists.setdefault(line[3:], [])
        elif line and not line.startswith("#"):
            word, reading, chance = line.split("\t")
            rows.append((word, reading, float(chance)))
    return lists


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--lexicon", type=Path, required=True)
    parser.add_argument("--state", type=Path, required=True)
    parser.add_argument("--days", type=Path, help="page views that new_words.py keeps")
    parser.add_argument("--refresh", action="store_true", help="look for words of this month too")
    options = parser.parse_args()
    today = datetime.now(timezone.utc)

    excluded = set(listed(EXCLUDED))
    base = {trade: read_list(LISTS / f"{trade}.tsv") for trade in TRADES}
    kept = options.state / "added.tsv"
    added = read_sections(kept.read_text(encoding="utf-8")) if kept.exists() else {}
    came: dict[str, list] = {trade: [] for trade in TRADES}
    if options.refresh:
        lexicon = Lexicon(options.lexicon)
        days = new_words.update_days(options.days, today)
        if not days:
            sys.exit("no page views")
        views = looked_up(days)
        trades = Categories(set(views)).read().trades()
        known = excluded | {row[0] for lists in (base, added) for rows in lists.values() for row in rows}
        came = select(views, sum(sum(seen.values()) for seen in days.values()), trades, lexicon, known)
    in_base = {trade: {row[0] for row in rows} for trade, rows in base.items()}
    added = {
        trade: [row for row in added.get(trade, []) + came[trade] if row[0] not in in_base[trade] and row[0] not in excluded]
        for trade in TRADES
    }
    lists = merge(base, added, excluded)
    for trade, rows in lists.items():
        if len(rows) < LEAST_WORDS:
            sys.exit(f"only {len(rows)} words for {trade}, so the file stays as it was")
    options.state.mkdir(parents=True, exist_ok=True)
    kept.write_text("# Words added since the packaged lists were made.\n" + sections(added), encoding="utf-8")
    (options.state / "words.tsv").write_text(table(lists, f"{today:%Y-%m-%d}") + english_sections(), encoding="utf-8")
    print(json.dumps({trade: {"words": len(rows), "new this time": len(came[trade])} for trade, rows in lists.items()}))
    for trade, rows in came.items():
        print(trade, " ".join(row[0] for row in rows))


if __name__ == "__main__":
    main()
