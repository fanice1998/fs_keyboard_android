#!/usr/bin/env python3
"""Writes the notices of the closed or compiled libraries in the app into app/src/main/assets/licences.

  python3 tools/library-notices.py

google.txt       what Google's own libraries (ML Kit and what it needs) say about the open source in them,
                 from the third_party_licenses files inside the AARs. A text that several share is there once.
onnxruntime.txt  ONNX Runtime's licence and its ThirdPartyNotices.txt.

Run it again after changing either library's version in app/build.gradle.kts. LicenceTextsTest compares the
version in the first line with the one the build uses.
"""
import io
import json
import re
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/licences"
GOOGLE = "https://dl.google.com/dl/android/maven2"
RULE = "\n\n" + "=" * 60 + "\n"


def version(library: str) -> str:
    return re.search(re.escape(library) + r":([\w.\-]+)\"", (ROOT / "app/build.gradle.kts").read_text())[1]


def get(url: str) -> bytes:
    with urllib.request.urlopen(url, timeout=120) as answer:
        return answer.read()


def aar_and_needs(group: str, name: str, number: str, seen: dict) -> None:
    """The AARs of Google's own groups that [name] needs, itself first."""
    if name in seen:
        return
    base = f"{GOOGLE}/{group.replace('.', '/')}/{name}/{number}/{name}-{number}"
    seen[name] = zipfile.ZipFile(io.BytesIO(get(base + ".aar")))
    pom = get(base + ".pom").decode()
    for needed in re.findall(r"<dependency>(.*?)</dependency>", pom, re.S):
        part = {key: re.search(f"<{key}>(.*?)</{key}>", needed) for key in ("groupId", "artifactId", "version", "scope")}
        if part["scope"] and part["scope"][1] == "test":
            continue
        if part["groupId"][1] in ("com.google.mlkit", "com.google.android.gms", "com.google.android.datatransport"):
            aar_and_needs(part["groupId"][1], part["artifactId"][1], part["version"][1].strip("[]"), seen)


def google() -> str:
    number = version("com.google.mlkit:digital-ink-recognition")
    aars: dict = {}
    aar_and_needs("com.google.mlkit", "digital-ink-recognition", number, aars)
    names: dict = {}
    done = set()
    for aar in aars.values():
        if "third_party_licenses.json" not in aar.namelist():
            continue
        places = json.loads(aar.read("third_party_licenses.json"))
        texts = aar.read("third_party_licenses.txt")
        for name, place in places.items():
            if name in done:
                continue
            done.add(name)
            text = texts[place["start"]:place["start"] + place["length"]].decode("utf-8", "replace")
            names.setdefault("\n".join(line.rstrip() for line in text.splitlines()).strip(), []).append(name)
    parts = [", ".join(sorted(found)) + "\n\n" + text for text, found in sorted(names.items(), key=lambda it: sorted(it[1]))]
    return f"digital-ink-recognition {number}\n\n" + RULE.lstrip().join([""] + [p + "\n\n" for p in parts]).strip() + "\n"


def onnxruntime() -> str:
    number = version("com.microsoft.onnxruntime:onnxruntime-android")
    raw = f"https://raw.githubusercontent.com/microsoft/onnxruntime/v{number}"
    texts = [get(f"{raw}/{name}").decode("utf-8-sig").replace("\r\n", "\n").strip() for name in ("LICENSE", "ThirdPartyNotices.txt")]
    return f"onnxruntime-android {number}\n\n" + RULE.join(texts) + "\n"


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, text in (("google.txt", google()), ("onnxruntime.txt", onnxruntime())):
        (OUT / name).write_text(text, encoding="utf-8")
        print(name, len(text))
