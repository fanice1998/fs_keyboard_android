#!/usr/bin/env bash
# Publish the lexicon data files to the repo's `lexicon` GitHub Release.
# The app downloads ChiaKeySource.db and lingxi-pack.zip from
#   releases/download/lexicon/...
# Run this whenever data/chiakey/ or data/lingxi/ changes:
#   gh auth login   # once
#   bash tools/publish-lexicon.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

DB="data/chiakey/ChiaKeySource.db"
SRC="data/lingxi"
ZIP="$(mktemp -d)/lingxi-pack.zip"

for f in "$DB" "$SRC/data/lexicon.bin" "$SRC/data/lm.bin" \
         "$SRC/data/english/words.bin" "$SRC/select/model.onnx" \
         "$SRC/select/vocab.json" "$SRC/select/manifest.json"; do
  if [ ! -f "$f" ]; then
    echo "Missing: $f" >&2
    exit 1
  fi
done

# Pack with the lingxi/ prefix that LexiconDownload.extractPack strips.
STAGE="$(dirname "$ZIP")/stage"
mkdir -p "$STAGE/lingxi/english" "$STAGE/lingxi/select"
cp "$SRC/data/lexicon.bin"            "$STAGE/lingxi/lexicon.bin"
cp "$SRC/data/lm.bin"                 "$STAGE/lingxi/lm.bin"
cp "$SRC/data/english/words.bin"      "$STAGE/lingxi/english/words.bin"
cp "$SRC/select/model.onnx"           "$STAGE/lingxi/select/model.onnx"
cp "$SRC/select/vocab.json"           "$STAGE/lingxi/select/vocab.json"
cp "$SRC/select/manifest.json"        "$STAGE/lingxi/select/manifest.json"
( cd "$STAGE" && zip -qr "$ZIP" . )

echo "Uploading to release tag 'lexicon' ..."
gh release create lexicon "$DB" "$ZIP" --clobber \
  --title "Lexicon data" \
  --notes "詞庫資料檔（ChiaKeySource.db + lingxi-pack.zip），供 App 內 LexiconDownload 下載。"

echo "Done. Verify:"
echo "  curl -sI https://github.com/$(gh repo view --json nameWithOwner -q .nameWithOwner)/releases/download/lexicon/ChiaKeySource.db"
echo "  curl -sI https://github.com/$(gh repo view --json nameWithOwner -q .nameWithOwner)/releases/download/lexicon/lingxi-pack.zip"
