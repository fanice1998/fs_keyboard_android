#!/usr/bin/env bash
# Downloads what 飛雪 needs into data/feixue, which git ignores: the word tables and the select model from
# this repo's release, and 會意 from BopoMola's release. engine/feixue_net then writes the two models the way
# the keyboard reads them. See docs/feixue.md.
#
# Files that are there already with the right SHA-256 are kept. Needs curl, unzip and cargo.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT="$ROOT/data/feixue"

DATA_URL=https://github.com/fanice1998/fs_keyboard_android/releases/download/feixue-data-1/feixue-data-1.zip
DATA_SHA=1d895da4bba28724781c788090d5dd0be1ba79f5b97f87dc50cd14965537746e
HUIYI_URL=https://github.com/Nanako0129/BopoMola/releases/download/sj-sr-10-31m/tinylm.sjtl
HUIYI_SHA=ee109fb284cbd5fea8db825752fec5b8a08deb6541d772dc682091e2c99c70d4

# What must be in data/feixue at the end.
SUMS="$ROOT/tools/feixue.sha256"

matches() { (cd "$OUT" && grep -E " ($1)\$" "$SUMS" | sha256sum --check --status >/dev/null 2>&1); }

fetch() { # url sha file
  curl -fsSL --retry 5 --retry-all-errors --retry-delay 5 -o "$3" "$1"
  echo "$2  $3" | sha256sum --check --status || { echo "wrong SHA-256: $1" >&2; exit 1; }
}

mkdir -p "$OUT"
SCRATCH="$(mktemp -d)"
trap 'rm -rf "$SCRATCH"' EXIT

if matches '.*\.gz|model\.onnx|vocab\.json|NOTICE\.txt'; then
  echo "have the word tables and the select model"
else
  fetch "$DATA_URL" "$DATA_SHA" "$SCRATCH/data.zip"
  unzip -oq "$SCRATCH/data.zip" -d "$OUT"
  # The notice says what was done to the models, and that has changed since the release.
  sed -i.old \
    -e 's/^底模是 Funmula 的 .*$/&放進鍵盤時再壓成 8 位元。/' \
    -e 's/轉成 ONNX 格式並重新量化。$/換成鍵盤讀的檔案格式，權重沒有改。/' "$OUT/NOTICE.txt"
  rm "$OUT/NOTICE.txt.old"
fi

if matches 'reading\.net|text\.net|tinylm.*'; then
  echo "have the models in the keyboard's format"
else
  fetch "$HUIYI_URL" "$HUIYI_SHA" "$SCRATCH/tinylm.sjtl"
  cargo run --release --locked --manifest-path "$ROOT/engine/feixue_net/Cargo.toml" --bin pack_models -- \
    "$OUT/model.onnx" "$SCRATCH/tinylm.sjtl" "$OUT"
fi

(cd "$OUT" && sha256sum --check --quiet "$SUMS")
echo "飛雪 is in $OUT"
