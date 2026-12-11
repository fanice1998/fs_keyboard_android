#!/usr/bin/env bash
# Download the BopoMola v1.0.0 data that the personal build mixes into the 靈犀 pack.
# Files land in data/bopomola, which git ignores. Never commit them or attach them to a release:
# they are CC BY-SA 4.0 (see docs/bopomola-personal-pack.md), and the APK that bundles them
# stays on your own phone.
#
#   bigram.sjlm     通語二元模型, release asset sj-lm-7-9.7m
#   overlay-add.tsv 維基／維基詞典／CC-CEDICT 補詞 (the 萌典補詞 rows are skipped at merge time)
#   sandhi-add.tsv  一／不 變調與輕聲讀音列 (MIT, from 小麥注音)
#   names-add.tsv   品牌、地名、學校等名單層
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/data/bopomola"
mkdir -p "$OUT"

TAG=v1.0.0
RAW="https://raw.githubusercontent.com/Nanako0129/BopoMola/$TAG/data/lexicon"
FILES=(
  "bigram.sjlm|https://github.com/Nanako0129/BopoMola/releases/download/sj-lm-7-9.7m/bigram.sjlm|e3fb60561ea0c9a1908e8c4fc2cd8c28c36ffacd015ba45c17223a046148eb5a"
  "overlay-add.tsv|$RAW/overlay-add.tsv|83e257285bc0cca908f84544156f8bb7f62d7bf28ac3bf6d63a3413c08ac9675"
  "sandhi-add.tsv|$RAW/sandhi-add.tsv|50855a26f60d3a54b7c91120ab1625b9ab48cf31c58672472687774b1fcb73ee"
  "names-add.tsv|$RAW/names-add.tsv|4af62525d2e2c0b6ef1b3fd65677f43b768b8cd5f632e3c9479b5c81760f2e02"
)

sha() {
  if command -v sha256sum >/dev/null; then sha256sum "$1" | cut -d' ' -f1; else shasum -a 256 "$1" | cut -d' ' -f1; fi
}

for entry in "${FILES[@]}"; do
  IFS='|' read -r name url want <<<"$entry"
  dest="$OUT/$name"
  if [[ -f "$dest" && "$(sha "$dest")" == "$want" ]]; then
    echo "have $name"
    continue
  fi
  echo "fetch $name"
  curl -fL --retry 3 -o "$dest.partial" "$url"
  got="$(sha "$dest.partial")"
  if [[ "$got" != "$want" ]]; then
    rm -f "$dest.partial"
    echo "sha256 mismatch for $name: $got" >&2
    exit 1
  fi
  mv "$dest.partial" "$dest"
done

echo "BopoMola $TAG data in $OUT"
echo "Build the personal APK with: ./gradlew assembleDebug -PbundleBopomola=true"
