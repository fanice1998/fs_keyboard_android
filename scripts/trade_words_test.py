import unittest
from collections import Counter

import trade_words
from new_words_test import lexicon
from trade_words import Categories

WORDS = {
    "提": ("ㄊㄧˊ", 1e-4), "示": ("ㄕˋ", 1e-4), "詞": ("ㄘˊ", 1e-4), "注": ("ㄓㄨˋ", 1e-4), "入": ("ㄖㄨˋ", 1e-4),
    "長": ("ㄔㄤˊ", 1e-4), "江": ("ㄐㄧㄤ", 1e-4), "實": ("ㄕˊ", 1e-4), "業": ("ㄧㄝˋ", 1e-4), "提示詞": ("ㄊㄧˊ ㄕˋ ㄘˊ", 1e-7),
    "體": ("ㄊㄧˊ", 1e-6), "事": ("ㄕˋ", 1e-4), "辭": ("ㄘˊ", 1e-4),
}

TARGETS = [
    "INSERT INTO `linktarget` VALUES",
    "(1,14,'软件'),", "(2,14,'軟體安全'),", "(3,14,'电子公司'),", "(4,14,'1990年出生'),", "(5,0,'提示詞注入'),", "(6,14,'软件公司'),", "(7,14,'It\\'s');",
]
PAGES = [
    "(10,14,'軟體安全',0,0,0.1,'20261201','20261201',1,2,'wikitext',NULL),",
    "(11,14,'软件公司',0,0,0.1,'20261201','20261201',1,2,'wikitext',NULL),",
    "(20,0,'提示詞注入_(攻擊)',0,0,0.1,'20261201','20261201',1,2,'wikitext',NULL),",
    "(21,0,'長江實業',0,0,0.1,'20261201','20261201',1,2,'wikitext',NULL),",
    "(22,0,'提入江',0,0,0.1,'20261201','20261201',1,2,'wikitext',NULL),",
    "(23,0,'實業詞',1,0,0.1,'20261201','20261201',1,2,'wikitext',NULL);",
]
LINKS = [
    "(10,'x','2026-01-01 00:00:00','','subcat',1,1),",
    "(11,'x','2026-01-01 00:00:00','','subcat',1,1),",
    "(20,'a,\\'b','2026-01-01 00:00:00','','page',1,2),",
    "(21,'x','2026-01-01 00:00:00','','page',1,2),",
    "(21,'x','2026-01-01 00:00:00','','page',1,3),",
    "(22,'x','2026-01-01 00:00:00','','page',1,2),",
    "(22,'x','2026-01-01 00:00:00','','page',1,4),",
    "(23,'x','2026-01-01 00:00:00','','page',1,2);",
]


def read(name, take):
    take(line.encode() for line in {"linktarget": TARGETS, "page": PAGES, "categorylinks": LINKS}[name])


class CategoriesTest(unittest.TestCase):
    def setUp(self):
        self.found = Categories({"提示詞注入", "長江實業", "提入江", "實業詞"}).read(read)

    def test_a_page_belongs_to_the_trade_its_categories_are_under(self):
        self.assertEqual({"it"}, self.found.trades()["提示詞注入"])

    def test_a_company_is_only_a_company(self):
        self.assertEqual({"co"}, self.found.trades()["長江實業"])

    def test_people_and_other_names_of_a_page_do_not_count(self):
        self.assertEqual({"提示詞注入", "長江實業"}, set(self.found.trades()))

    def test_the_way_down_stops_at_categories_about_something_else(self):
        self.assertEqual({"软件", "软体安全"}, self.found.under(["软件"], 3))
        self.assertEqual({"软件"}, self.found.under(["软件"], 0))


class LaterTradesTest(unittest.TestCase):
    def trades(self, **pages):
        found = Categories(set(pages))
        found.of.update({title: set(categories.split()) for title, categories in pages.items()})
        found.below["临床医学"] = {"内科学", "医疗电影"}
        return {title: sorted(trades) for title, trades in found.trades().items()}

    def test_a_term_belongs_to_its_trade(self):
        self.assertEqual({"主動脈夾層": ["med"], "焦距": ["des"]}, self.trades(主動脈夾層="内科学", 焦距="摄影"))

    def test_gods_and_films_are_no_terms(self):
        self.assertEqual({}, self.trades(五府千歲="内科学 台湾民间信仰", 國王的演講="医疗电影", 長空之王="临床医学 2023年中国电影作品"))

    def test_the_title_of_a_game_or_an_anime_is_known_there(self):
        titles = self.trades(鬼滅之刃="2019年日本电视动画 吸血鬼题材漫画", 刺客教條="2007年电子游戏", 炭治郎="2019年日本电视动画 动画角色")
        self.assertEqual({"鬼滅之刃": ["game"], "刺客教條": ["game"]}, titles)


class SelectTest(unittest.TestCase):
    def select(self, views, trades, known=()):
        return trade_words.select(Counter(views), 10_000, trades, lexicon(WORDS), set(known))

    def test_a_new_word_gets_its_reading_and_a_chance(self):
        rows = self.select({"提示詞注入": 50}, {"提示詞注入": {"it", "biz"}})
        word, reading, chance = rows["it"][0]
        self.assertEqual(("提示詞注入", "ㄊㄧˊ ㄕˋ ㄘˊ ㄓㄨˋ ㄖㄨˋ"), (word, reading))
        self.assertTrue(trade_words.LEAST_CHANCE <= chance <= trade_words.MOST_CHANCE)
        self.assertEqual(rows["it"], rows["biz"])
        self.assertEqual([], rows["co"])

    def test_known_words_stay_out(self):
        self.assertEqual([], self.select({"提示詞注入": 50}, {"提示詞注入": {"it"}}, ["提示詞注入"])["it"])
        self.assertEqual([], self.select({"提示詞": 50}, {"提示詞": {"it"}})["it"])

    def test_a_company_goes_by_its_short_name(self):
        rows = self.select({"長江實業公司": 50, "長江實業": 20}, {"長江實業公司": {"co"}, "長江實業": {"co"}})
        self.assertEqual(["長江實業"], [row[0] for row in rows["co"]])

    def test_a_word_stays_behind_one_that_sounds_the_same(self):
        chance = self.select({"體事辭": 9000}, {"體事辭": {"it"}})["it"][0][2]
        self.assertAlmostEqual(1e-8, chance)


class LookedUpTest(unittest.TestCase):
    def test_once_is_not_enough(self):
        days = {str(day): Counter({"提示詞注入": 3}) for day in range(14)}
        days["0"]["長江實業"] = 500
        self.assertEqual({"提示詞注入": 42}, dict(trade_words.looked_up(days)))


class FileTest(unittest.TestCase):
    base = {"it": [("提示詞", "ㄊㄧˊ ㄕˋ ㄘˊ", 1e-3)], "co": [("長江", "ㄔㄤˊ ㄐㄧㄤ", 1e-5)]}

    def test_added_words_go_where_their_chance_belongs(self):
        merged = trade_words.merge(self.base, {"it": [("注入", "ㄓㄨˋ ㄖㄨˋ", 1e-2), ("提示詞", "x", 1.0)]}, {"長江"})
        self.assertEqual(["注入", "提示詞"], [row[0] for row in merged["it"]])
        self.assertEqual(1e-3, merged["it"][1][2])
        self.assertEqual([], merged["co"])

    def test_the_format_the_keyboard_reads(self):
        text = trade_words.table(self.base, "2026-12-26")
        self.assertEqual("# fs-trade-words 1 2026-12-26", text.splitlines()[0])
        self.assertIn("\n## it\n提示詞\tㄊㄧˊ ㄕˋ ㄘˊ\t0.001\n## co\n", text)
        self.assertEqual(self.base, trade_words.read_sections(text))


class PackagedListsTest(unittest.TestCase):
    def test_the_english_words_have_a_chance_each(self):
        text = trade_words.english_sections()
        self.assertEqual([f"## {trade}.en" for trade in trade_words.TRADES], [line for line in text.splitlines() if line.startswith("#")])
        for line in text.splitlines():
            if not line.startswith("#"):
                word, chance = line.split("\t")
                self.assertTrue(word.isascii() and 0 < float(chance) < 1, line)

    def test_every_list_can_be_read(self):
        for trade in trade_words.TRADES:
            rows = trade_words.read_list(trade_words.LISTS / f"{trade}.tsv")
            self.assertGreater(len(rows), trade_words.LEAST_WORDS)
            for word, reading, _ in rows:
                self.assertEqual(len(word), len(reading.split(" ")), word)


if __name__ == "__main__":
    unittest.main()
