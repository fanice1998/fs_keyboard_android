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
TRADES = ("it", "fin", "biz", "co", "med", "law", "des", "eng", "game")

DUMPS = "https://dumps.wikimedia.org/zhwiki/latest/zhwiki-latest-{}.sql.gz"

# The categories a trade starts from and how many steps down belong to it. Written in Simplified characters, because
# Wikipedia uses both.
ROOTS = {
    "it": (3, "信息技术 计算机科学 软件 互联网 计算机技术 电脑 电脑硬件 通信技术 程序设计语言"),
    "fin": (3, "金融 会计学 投资 保险学 税务 股票"),
    "biz": (2, "市场营销 市场学 电子商务 销售 物流 采购 工商管理 客户关系管理 广告学 商业文件 商业模式"),
    "med": (
        3,
        "医学专科 临床医学 疾病 药物 护理学 解剖学 药学 症状和体征 医疗程序 医学检验 健康照护 医疗预防 医学术语 "
        "口腔科疾病 牙科分支 诊断 医疗设备 医疗器械",
    ),
    "law": (
        2,
        "民法 刑法 行政法 民事诉讼法学 刑事诉讼法学 诉讼法 知识产权 知识产权法 劳动法 公证 法律程序 公共行政 行政程序法 "
        "程序法学 实体法学 经济法学 法律实践 法源 法律术语 民事诉讼 刑事诉讼 合同法 民商法学 公务员",
    ),
    "des": (
        2,
        "摄影 摄影技术 摄影器材 数位摄影 字体排印 印刷 印刷术语 电影技术 影片和电影技术 电影术语 电影制作 电影剪辑 "
        "电影摄影 动画技术 动画术语 颜色 图像处理 音频工程 室内设计 工业设计 服装设计 艺术设计 平面设计 图形文件格式 "
        "影像处理软件 网页设计 色彩空间 设计 录音技术 视觉艺术 艺术技法 绘画技法 版式设计",
    ),
    "eng": (
        2,
        "机械工程 电机工程 制造 制造业 土木工程 材料科学 化学工程 金属加工 工具机 机械零件 工业自动化 自动控制 生产管理 "
        "半导体器件制造 建筑工程 测量学 建筑机械 焊接 切削工具 接合 工业工程 工程制图 电子工程 电路 紧固件 结构工程 "
        "岩土工程 冶金 品质管理 建筑材料 机械制造",
    ),
    "game": (
        2,
        "电子游戏术语 电子游戏类型 电子游戏游戏性 电子竞技术语 角色扮演游戏术语 游戏术语 桌上游戏术语 动画术语 漫画术语 "
        "日本动漫术语 游戏类型 动漫术语 电子竞技 电子游戏文化 游戏设计 电子游戏硬件 御宅族",
    ),
}
# Categories on the way down that lead somewhere else.
ELSEWHERE = re.compile(
    "邮|珠宝|宝石|收藏|玩具|旗|文物|商品|标本|钟|武器|集市|谷仓|仓库$|领土|器官|腐败|战|土地|集团|列车|各国|各大洲|各地|人物|公司|企业|游戏"
    "|作品|史|组织|大学|学校|模板|小作品|列表|奖|会议|期刊|国家|城市|年|动画|电影|电视|小说|音乐|虚构|角色|网站$|家$|者$|博客|社群|文化|政治"
    "|事件|法律|法$|职业|教育|媒体|出版|手机型号|品牌|维基|用户|分类|图像|主题|题材|硬币|钱币|建筑|商人|银行$|超市|商店|食|车|航空|铁路"
)
# The later trades each have their own.
ELSEWHERE_COMMON = (
    "各国|各大洲|各地|各年|各世纪|各时期|各宗教|人物|公司|企业|厂商|作品|史$|史_|史学|组织|大学|学校|学院|医学院|模板|小作品|列表|奖"
    "|会议|期刊|杂志|国家|城市|年$|[0-9]|家$|者$|博客|社群|题材|争议|阴谋|维基|用户|分类$|协会|学会|出版|书籍|书$|典籍|教育"
    "|主题首页|网站|博物馆|事件|事故|灾|战争|列车|军|武器|虚构|政治|政策|经济学|产业$|之最|节日|日$|品牌|机构$|职业$|职业_|条目"
    "|颜色模板|导航|关系$|师$|人$|官$|级$|系列|系列_|电影$|影片$|影业|口岸|会展|展览|工厂$|病院|医院|死于|传说|殖民|名单"
    "|运动_|之乡|电视节目|角色$|女性|男性|歌曲|商$|厂$|Hololive|YouTuber|Cosplayer|动画公司|组织$|乐队|频道"
    "|所$"
)
ELSEWHERE_OF = {
    "med": re.compile(
        ELSEWHERE_COMMON + "|"
        "性姿势|性与|性文化|性感|性技巧|性_|拥抱|接吻|女神|神话|禁欲|身心疗法|都市传说|死亡$|兽|动物|植物|毒品|运动|行动主义|宗教"
        "|健康与|犯罪|信息|食|菜|饮|公害|爆发|疫情|巫|灵药|阿育吠陀|藏药|体育|化合物$|各结构|各主题|各人口|护理专科$|毛发|性行为"
        "|性玩具|武|心理测|社会|哲学|昏迷|暗网|赛博格|灭鼠|杀虫|杀真菌|头戴|胸罩|泳|与死|瑜伽|抱|吻|裸|性工作|性兴奋|堕胎"
        "|天然纤维|顶复门|属$|科$_|超能|法医|法律|音乐"
    ),
    "law": re.compile(
        ELSEWHERE_COMMON + "|"
        "杀人|伊斯兰|犹太|英国|中国|美国|香港|日本|印度|法国|德国|台湾|澳门|中华人民|欧洲|国际|监狱|犯罪$|罪案|谋杀|案$|特赦"
        "|政府机关|交通|公共设施|公共服务|公共安全|抗议|游行|恶名|公有领域|教育|地方自治|政治|官方语言|户籍|毒|药|儿童|人工智能"
        "|计算机|体育|公务机|逮捕|电影|罪名$|开放|拆弹|矿难|火$|党$|连锁|人道|合作社|科举|绝罚|邮务|外交|殉职|标准|机关事务"
        "|技术规格|拘留|封锁|应急|宵禁|呼吸|防护|防空|石绵|天然气|遗传|自由软体|总督|演说|计划|自由软件|游戏|音乐|专用交通"
    ),
    "des": re.compile(
        ELSEWHERE_COMMON + "|"
        "照相药品|有色气体|光谱|数据压缩|压缩算法|数据建模|武器|纹章|影视城|屏风|海报$|硬币|公司|马赛克|人工智能|记忆卡|文具|校对"
        "|书籍|报纸|版画$|打印机|电动飞机|包浩斯|生活用品|家具|复古|无障碍|组织设计|游戏|萌|珠宝|建筑|雕塑|绘画$|画作|地图|旗"
        "|各主题|题材|卫星|天文|军|壁画|佛|石窟|陶瓷|书法|医学|旅游|涂鸦|色素|国家代表色|眼|毛|宝石|皮肤|化学|颜料|染料|女性|裸"
        "|成人|球衣|服饰|民族|剧场|歌剧|特摄|装饰车|金属英雄|英雄|战队|同人|魔法|BL|御宅|脸|长明|虚拟经济|分散式|编码$|字符编码"
        "|Unicode|日语编码|EDA|硬件描述|电子设计|超媒体|统一塑模|显示卡|ChatGPT|哔哩|柯达|太空|天幕|哥特|装置|竹|银器"
        "|灯|花艺|视频点播|互动电视|标点符号混合|软件设计|信息系统|数字电路"
    ),
    "eng": re.compile(
        ELSEWHERE_COMMON + "|"
        "军|武|航空|航天|桥梁|桥$|交通|公路|铁路|高速|水坝|水库|运河|家用|乐器|厨房|打字|石油|油页岩|凝聚|超导|超颖|磁序|食品"
        "|人工地形|填海|堆填|造纸|时钟|钟|珠宝|金属美术|黄金|手工业|裁缝|游乐|机器人$|机器人学|机械计算机|计算机|软件|软体|建筑物"
        "|建筑师|历史古迹|城市|车辆|汽车$|汽车_|船|火箭|卫星|音|耳机|扬声器|相机|手机|电脑|行动电话|塔|隧道$|地铁|机场|港|污染"
        "|环境工程|组织工程|生化|绿色化学|家具|瓷|陶|纺织|服装|珍珠|玻璃艺术|化合物|矿物|公差$|巨型工程|毒剂|民具|竹|秸秆|电子烟"
        "|烟|香水|枪|炮|微处理器|幽灵|最高点|攀岩|水果|草药|前药|刀|兽|窗$|网吧|家品|足部|卫生纸|美术材料|化妆|钻石|考古"
        "|植物产品|动物性|云游戏|元素|铱|同位素|污垢|容器$|主板|舞台|艺术|古代|畜力|载具|林业|自行车|宝石|地震|海洋|地理|工程故障"
    ),
    "game": re.compile(
        ELSEWHERE_COMMON + "|"
        "各|体育|球|赌|博彩|酒令|儿童|人物|赛事|队|选手|组织|媒体|中国象棋|围棋|国际象棋|包含|支持|使用|改编|冒险$|电子竞技游戏"
        "|麻将$|棋$|开发|色情|成人|重制|战队|ChatGPT|个人电脑|英雄$|超级英雄|沙丘|放送|会|封禁|月姬|看门狗|VOCALOID"
        "|智力游戏设计|暴力|审查|死亡搁浅|科学幻想$|家用电脑"
    ),
}
COMPANIES = re.compile(
    "(软件|软体|科技|资讯科技|信息技术|互联网|网际网路|电子|半导体|电脑|计算机|云计算|云端|通信|电信|金融|证券|保险|支付|金融控股).{0,4}(公司|企业|厂商|提供商)$"
    "|证券交易所上市公司$|银行$"
)
NOT_COMPANIES = re.compile("游戏|已结业|已除牌|中央银行")
# A page in one of these is about a person, an event or something to watch or play, whatever else it is in.
NOT_WORK = re.compile("出生$|逝世$|在世人物|人物$|(?<!机器)人$|家$|事件|案件|案$|诉讼|丑闻|争议|战争|冲突|革命|影片|电影|电视|动画|漫画|小说|作品|游戏|角色|歌曲|组合$|团体$|主播|YouTube|诈骗|运动$|恐怖|雷达|色情|成人|军事|军用|武器|飞机|无人机|导弹|铁路")

# The same for the later trades, where a page about a film or a game may well be about the work.
NOT_LATER_WORK = re.compile(
    "出生$|逝世$|在世人物|人物$|(?<!机器)人$|家$|事件|案件|案$|丑闻|争议|战争|冲突|革命|组合$|团体$|主播|YouTube|诈骗|恐怖主义|色情|成人|军事"
    "|军用|武器|导弹|公司$|歌曲|单曲|专辑|列表|神$|之神|神话|神祇|信仰|宗教|道教|佛教|基督|天主|传说|角色|虚构|作品|题材|电影(?!技术|术语|制作|剪辑|摄影|剪接)|剧情片|电视剧|小说|书籍"
    "|图书|网站|性行为|性犯罪|性产业|性偏离|性学|性文化|性工作|性玩具|性癖|性倾向|肛门|裸体|BDSM|刑具|自慰|毒品|非法药品|药物文化|帮派|赌博|物种微格式|建筑物|旅游"
    "|景点|教堂|迷因|手势|汉字|商标|灾难|瘟疫|武术|气功|劳动史|聊天机器人|人工智能|民俗|巫术|阴谋|马克思|哲学|女性主义|女权|粪|性欲|性高潮|人类性|精液"
)
# Games, anime and manga by name, which people who are into them type often.
WORKS = re.compile("^[0-9]{4}年(电子游戏|手机游戏|日本电视动画|日本动画电影|动画电影|日本漫画|日本轻小说)|(日本动画电视系列|日本漫画作品|日本轻小说|电子游戏作品)$|^(PlayStation|Xbox|任天堂|Windows|IOS|Android|Steam).*游戏$")
NOT_A_WORK = re.compile("人物|角色|列表|公司|导演处女作|歌曲|术语|真人|电视剧|年电影作品|网络剧|人工智能|色情|成人|工口|H漫画|18禁")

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

    def under(self, roots: list[str], steps: int, elsewhere: re.Pattern = ELSEWHERE) -> set[str]:
        found = {root: 0 for root in roots}
        waiting = deque(roots)
        while waiting:
            category = waiting.popleft()
            if found[category] == steps:
                continue
            for below in self.below.get(category, ()):
                if below not in found and not elsewhere.search(below):
                    found[below] = found[category] + 1
                    waiting.append(below)
        return set(found)

    def trades(self) -> dict[str, set[str]]:
        """The trades of each page."""
        trees = {trade: self.under(roots.split(), steps, ELSEWHERE_OF.get(trade, ELSEWHERE)) for trade, (steps, roots) in ROOTS.items()}
        found: dict[str, set[str]] = defaultdict(set)
        for title, categories in self.of.items():
            if any(WORKS.search(it) for it in categories) and not any(NOT_A_WORK.search(it) for it in categories):
                found[title].add("game")
            if not any(NOT_LATER_WORK.search(it) for it in categories):
                found[title].update(trade for trade in ELSEWHERE_OF if categories & trees[trade])
            if any(NOT_WORK.search(it) for it in categories):
                continue
            if any(COMPANIES.search(it) and not NOT_COMPANIES.search(it) for it in categories):
                # A company belongs to one trade only, also when it is about software.
                found[title] = {"co"}
                continue
            found[title].update(trade for trade, tree in trees.items() if trade not in ELSEWHERE_OF and categories & tree)
        return {title: trades for title, trades in found.items() if trades}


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
