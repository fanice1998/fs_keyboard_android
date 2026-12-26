import datetime
import gzip
import tempfile
import unittest
from collections import Counter
from pathlib import Path

import new_words


def lexicon(words: dict[str, tuple[str, float]], known: list[str] = ()) -> new_words.Lexicon:
    """A lexicon with word: (reading, chance); [known] are supplement words."""
    with tempfile.TemporaryDirectory() as folder:
        rows = "".join(f"{word}\t{reading}\t1.0\t\n" for word, (reading, _) in words.items())
        rows += "".join(f"{word}\tㄅㄚ\t1.0\ts\n" for word in known)
        Path(folder, "words.tsv.gz").write_bytes(gzip.compress(rows.encode()))
        chances = "".join(f"{word}\t{chance}\n" for word, (_, chance) in words.items())
        Path(folder, "unigrams.tsv.gz").write_bytes(gzip.compress(chances.encode()))
        return new_words.Lexicon(Path(folder))


WORDS = {
    "單": ("ㄉㄢ", 1e-4), "立": ("ㄌㄧˋ", 1e-4), "文": ("ㄨㄣˊ", 1e-4), "身": ("ㄕㄣ", 1e-4), "單身": ("ㄉㄢ ㄕㄣ", 1e-5),
    "陳": ("ㄔㄣˊ", 1e-4), "致": ("ㄓˋ", 1e-4), "中": ("ㄓㄨㄥ", 1e-4), "沉滯中": ("ㄔㄣˊ ㄓˋ ㄓㄨㄥ", 1e-7),
}


class CleanTest(unittest.TestCase):
    def test_brackets_dots_and_series_go(self):
        self.assertEqual("末日博士", new_words.clean("末日博士_(漫威漫畫)"))
        self.assertEqual("凡妮莎寇比", new_words.clean("凡妮莎·寇比"))
        self.assertEqual("薩爾達傳說", new_words.clean("薩爾達傳說系列"))

    def test_what_is_not_all_characters_is_no_word(self):
        for title in ("BLACKPINK", "2026年", "Special:搜索", "鹿晗", "一二三四五六七八九"):
            self.assertIsNone(new_words.clean(title))

    def test_only_chinese_wikipedia_counts(self):
        lines = ["zh 單立文 3 0", "zh.m 單立文 4 0", "zh-yue 單立文 9 0", "zh.d 單立文 9 0", "ja 單立文 9 0", "zh 單立文"]
        self.assertEqual(Counter({"單立文": 7}), new_words.views_in(line.encode() for line in lines))


class TaiwaneseTest(unittest.TestCase):
    def test_characters(self):
        for title, word in {
            "国台办": "國台辦", "臺灣啤酒": "台灣啤酒", "朴珍荣": "朴珍榮", "朴珍榮": "朴珍榮", "曾峻岳": "曾峻岳",
            "钟嘉欣": "鍾嘉欣", "占士邦": "占士邦", "占领华尔街": "佔領華爾街",
        }.items():
            self.assertEqual(word, new_words.taiwanese(title))


class ReadingTest(unittest.TestCase):
    def test_a_surname_has_its_own_reading(self):
        words = lexicon(WORDS)
        surnames = {"單": "ㄕㄢˋ"}
        self.assertEqual("ㄕㄢˋ ㄌㄧˋ ㄨㄣˊ", new_words.readings_of("單立文", words, surnames)[0][0])
        self.assertEqual("ㄉㄢ ㄕㄣ ㄨㄣˊ", new_words.readings_of("單身文", words, surnames)[0][0])
        self.assertAlmostEqual(1.0, sum(share for _, share in new_words.readings_of("單立文", words, surnames)))

    def test_no_reading_for_an_unknown_character(self):
        self.assertEqual([], new_words.readings_of("單立峮", lexicon(WORDS), {}))


class SelectTest(unittest.TestCase):
    def days(self, seen: dict[str, int], days: int = 14) -> dict[str, Counter]:
        return {str(day): Counter(seen) for day in range(days)}

    def words(self, days, known=(), excluded=()):
        return {row["word"]: row for row in new_words.select(days, lexicon(WORDS, known), set(excluded), {})}

    def test_only_words_the_lexicon_does_not_have(self):
        self.assertEqual({"陳致中"}, set(self.words(self.days({"陳致中": 9, "單立文": 9}), known=["單立文"])))

    def test_a_word_has_to_be_read_on_several_days(self):
        days = self.days({"單立文": 100})
        days["0"]["陳致中"] = 5000
        self.assertEqual({"單立文"}, set(self.words(days)))

    def test_lists_and_unsuitable_and_excluded_words_stay_out(self):
        seen = {"單身列表": 100, "單身自殺": 100, "陳致中": 100, "單立文": 100}
        self.assertEqual({"單立文"}, set(self.words(self.days(seen), excluded=["陳致中"])))

    def test_a_new_word_stays_behind_one_that_sounds_the_same(self):
        rows = self.words(self.days({"陳致中": 100, "單立文": 100}))
        self.assertAlmostEqual(1e-8, rows["陳致中"]["chance"])
        self.assertAlmostEqual(new_words.MOST_CHANCE, rows["單立文"]["chance"])


class TableTest(unittest.TestCase):
    def test_the_format_the_keyboard_reads(self):
        text = new_words.table([{"word": "單立文", "readings": [("ㄕㄢˋ ㄌㄧˋ ㄨㄣˊ", 1.0)], "chance": 4e-6}], "2026-12-26")
        lines = text.splitlines()
        self.assertEqual("# fs-new-words 1 2026-12-26", lines[0])
        self.assertEqual("單立文\tㄕㄢˋ ㄌㄧˋ ㄨㄣˊ\t4.00e-06\t1.00", lines[-1])


class DaysTest(unittest.TestCase):
    def test_only_missing_days_are_downloaded_and_old_ones_go(self):
        fetched = []

        def fetch(day):
            fetched.append(f"{day:%Y%m%d}")
            if fetched[-1] == "20261225":
                raise OSError("not out yet")
            return Counter({"單立文": 3})

        before, new_words.fetch_day = new_words.fetch_day, fetch
        self.addCleanup(setattr, new_words, "fetch_day", before)
        with tempfile.TemporaryDirectory() as folder:
            for name in ("20261224", "20261101"):
                Path(folder, name + ".tsv.gz").write_bytes(gzip.compress("陳致中\t5\n".encode()))
            days = new_words.update_days(Path(folder), datetime.datetime(2026, 12, 26))
            self.assertNotIn("20261224", fetched)
            self.assertEqual(new_words.DAYS - 1, len(fetched))
            self.assertEqual(new_words.DAYS - 1, len(days))
            self.assertEqual(sorted(days), sorted(file.name[:8] for file in Path(folder).iterdir()))


if __name__ == "__main__":
    unittest.main()
