#!/usr/bin/env python3
"""Build the word list of the emoji search, app/src/main/assets/emoji_words.tsv.

Input folder (not in git), all from Unicode CLDR, Unicode License v3 (SPDX Unicode-3.0):
  annotations/{zh-Hant,en}/annotations.json          npm cldr-annotations-full
  annotationsDerived/{zh-Hant,en}/annotations.json   npm cldr-annotations-derived-full
  emoji-test.txt                                     unicode-org/cldr, tools/cldr-code/.../util/data/emoji

Everyday Taiwanese words, English chat words and corrections of our own are in tools/emoji-words/.
Readings come from data/lexicon/mcbopomofo.tsv.

Output, tab separated:
  first row   E, then every emoji without skin tones, space separated. Rows below point at it by number.
  other rows  word, readings (`|` between them, a space between syllables, empty without bopomofo),
              then three number lists: from our own list, as the emoji's name, as a keyword.

    python3 -I tools/build-emoji-words.py <folder> <CLDR version>
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
WORDS = ROOT / "tools/emoji-words"
OUTPUT = ROOT / "app/src/main/assets/emoji_words.tsv"
SKIN_TONES = {chr(code) for code in range(0x1F3FB, 0x1F400)}
GENDER = re.compile("^[\U0001F468\U0001F469]\u200d|\u200d[\u2640\u2642]")
HAN = re.compile("^[\u3400-\u9fff\U00020000-\U0003ffff]+$")
OWN, NAME, KEYWORD = 0, 1, 2


def bare(emoji):
    return emoji.replace("\ufe0f", "")


def without_gender(emoji):
    return re.sub("\u200d[\u2640\u2642]$", "", bare(emoji))


def rows(path):
    for line in path.read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            yield line.split("\t")


def all_emoji(source):
    """Fully qualified emoji in Unicode's order, the man and woman forms after the rest."""
    found = []
    for line in (source / "emoji-test.txt").read_text(encoding="utf-8").splitlines():
        match = re.match(r"([0-9A-F ]+?)\s*; fully-qualified", line)
        if match:
            emoji = "".join(chr(int(code, 16)) for code in match[1].split())
            if not SKIN_TONES & set(emoji):
                found.append(emoji)
    return sorted(found, key=lambda emoji: bool(GENDER.search(emoji)))


def annotations(source, language):
    merged = {}
    for kind in ("annotations", "annotationsDerived"):
        data = json.loads((source / kind / language / "annotations.json").read_text(encoding="utf-8"))
        merged.update({bare(key): value for key, value in data[kind]["annotations"].items()})
    return merged


class Readings:
    def __init__(self):
        self.table = {}
        for reading, text, score in rows(ROOT / "data/lexicon/mcbopomofo.tsv"):
            self.table.setdefault(text, []).append((-float(score), reading))
        for found in self.table.values():
            found.sort()

    def of(self, word):
        if not HAN.match(word):
            return []
        if word in self.table:
            # A reading much rarer than the first is a literary one nobody would search by.
            best = self.table[word][0][0]
            return [reading for score, reading in self.table[word] if score - best < 1.0]
        parts, at = [], 0
        while at < len(word):
            size = next((n for n in range(min(8, len(word) - at), 0, -1) if word[at:at + n] in self.table), 0)
            if size == 0:
                return []
            parts.append(self.table[word[at:at + size]][0][1])
            at += size
        return [" ".join(parts)]


def main(source, version):
    source = pathlib.Path(source)
    emoji = all_emoji(source)
    number = {bare(item): index for index, item in enumerate(emoji)}
    index = {}

    def add(word, item, kind):
        word = " ".join(word.replace("’", "'").strip("“”\"!！?？. ").split()).lower()
        if not word:
            return
        lists = index.setdefault(word, ([], [], []))
        if not any(number[bare(item)] in found for found in lists):
            lists[kind].append(number[bare(item)])

    for name in ("extra-zh.tsv", "extra-en.tsv"):
        for words, items in rows(WORDS / name):
            for word in words.split(" "):
                for item in items.split(" "):
                    add(word.replace("_", " "), item, OWN)

    dropped = {bare(item): set(words.split(" ")) for item, words in rows(WORDS / "drop-zh.tsv")}
    for language in ("zh-Hant", "en"):
        table = annotations(source, language)
        missing = [item for item in emoji if bare(item) not in table]
        print(f"{language}: {len(emoji) - len(missing)} of {len(emoji)} emoji have words", *missing)
        for kind, field in ((NAME, "tts"), (KEYWORD, "default")):
            for item in emoji:
                for text in table.get(bare(item), {}).get(field, []):
                    # "旗子：台灣" and "flag: Taiwan": both halves are words, the country is the name.
                    halves = [part for part in re.split(r"[：:，]\s*", text) if part.strip()]
                    for place, word in enumerate(halves):
                        if language == "zh-Hant" and word in dropped.get(without_gender(item), ()):
                            continue
                        add(word, item, kind if place == len(halves) - 1 else KEYWORD)

    readings = Readings()
    silent = []
    with OUTPUT.open("w", encoding="utf-8", newline="\n") as out:
        out.write("# Generated by tools/build-emoji-words.py from Unicode CLDR " + version + ", see NOTICE.md.\n")
        out.write("E\t" + " ".join(emoji) + "\n")
        for word in sorted(index):
            found = readings.of(word)
            if HAN.match(word) and not found:
                silent.append(word)
            lists = [" ".join(map(str, numbers)) for numbers in index[word]]
            out.write("\t".join([word, "|".join(found), *lists]) + "\n")
    print(f"{len(index)} words, {OUTPUT.stat().st_size} bytes; no reading:", *silent)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
