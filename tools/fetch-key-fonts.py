#!/usr/bin/env python3
"""Downloads the key label fonts, cut down to the glyphs the keys use.

Needs fontTools (pip install fonttools). Google Fonts makes the cut. This script then gives
each font its own family name, because a changed font may not carry a reserved name, and adds
the license fields. Output: app/src/main/res/font/keys_*.ttf
and app/src/main/res/raw/key_font_glyphs.txt
"""
import re
import sys
import urllib.parse
import urllib.request
from pathlib import Path

from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parent.parent
LAYOUTS = ROOT / "app/src/main/java/com/fskeyboard/ime/keyboard/KeyboardLayouts.kt"
OUT = ROOT / "app/src/main/res/font"
# What was asked for, so the keyboard knows which words the fonts can draw.
GLYPHS = ROOT / "app/src/main/res/raw/key_font_glyphs.txt"
# Extra words for the space and Enter keys.
WORDS = "空格白注音英文飛雪換行完成送出搜尋前往下一個全形半"
# The keys and tabs of the panels: strings.xml (voice_*, handwriting_hint) and the emoji categories.
WORDS += "取消說完了回到鍵盤在這裡寫字手寫清除"
WORDS += "歷史表情手勢人物動物自然食物飲料活動物件符號旅行地點旗幟"
FONTS = {
    "round": ("Chiron GoRound TC", "FsKeys Round", (400, 500, 700)),
    "soft": ("Huninn", "FsKeys Soft", (400,)),
    "kai": ("LXGW WenKai TC", "FsKeys Kai", (400, 700)),
    "serif": ("Noto Serif TC", "FsKeys Serif", (400, 500, 700)),
}
WEIGHT_NAMES = {400: "Regular", 500: "Medium", 700: "Bold"}


def glyph_text() -> str:
    source = LAYOUTS.read_text(encoding="utf-8")
    labels = "".join(re.findall(r'"([^"\n]*)"', source)) + "".join(re.findall(r"'(.)'", source))
    chars = {chr(c) for c in range(0x21, 0x7F)}
    chars |= {chr(c) for c in range(0x3105, 0x312A)} | set("ˇˋˊ˙ˉ") | set(WORDS)
    chars |= {c for c in labels if 0x7F < ord(c) < 0x10000}
    return "".join(sorted(chars))


def fetch(url: str) -> bytes:
    # A plain user agent gets TrueType files. Browsers would get WOFF2.
    request = urllib.request.Request(url, headers={"User-Agent": "curl/8"})
    with urllib.request.urlopen(request, timeout=60) as response:
        return response.read()


def main() -> int:
    text = glyph_text()
    OUT.mkdir(parents=True, exist_ok=True)
    GLYPHS.parent.mkdir(parents=True, exist_ok=True)
    GLYPHS.write_text(text, encoding="utf-8")
    for key, (family, new_name, weights) in FONTS.items():
        for weight in weights:
            axis = f":wght@{weight}" if len(weights) > 1 else ""
            css = fetch(
                "https://fonts.googleapis.com/css2?family="
                + urllib.parse.quote_plus(family) + axis + "&text=" + urllib.parse.quote(text)
            ).decode()
            urls = re.findall(r"url\((https://fonts\.gstatic\.com/[^)]+)\)", css)
            if len(urls) != 1:
                print(f"{family} {weight}: expected one file, got {len(urls)}", file=sys.stderr)
                return 1
            path = OUT / f"keys_{key}_{weight}.ttf"
            path.write_bytes(fetch(urls[0]))
            font = TTFont(path)
            names = font["name"]
            style = WEIGHT_NAMES[weight]
            for name_id in (3, 16, 17, 21, 22, 25):
                names.removeNames(nameID=name_id)
            for name_id, value in {
                1: new_name if weight == 400 else f"{new_name} {style}",
                2: "Regular",
                4: f"{new_name} {style}",
                6: f"{new_name.replace(' ', '')}-{style}",
                13: f"Cut down and renamed from {family}. SIL Open Font License, Version 1.1.",
                14: "https://openfontlicense.org",
            }.items():
                names.setName(value, name_id, 3, 1, 0x409)
            font.save(path)
            cmap = font.getBestCmap()
            missing = "".join(c for c in text if ord(c) not in cmap)
            print(f"{path.name} {path.stat().st_size} bytes, missing: {missing or 'none'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
