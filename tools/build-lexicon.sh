#!/usr/bin/env bash
# Compile the phrase table, the Rime dictionary and the bigrams into
# app/src/main/assets/lexicon/lexicon.bin. The output is not in git.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

cd "$ROOT/engine/fs_lexicon"
cargo run --release --bin compile_lexicon -- \
  "$ROOT/data/lexicon/mcbopomofo.tsv" \
  "$ROOT/app/src/main/assets/rime/shared/fs_zhuyin.dict.yaml" \
  "$ROOT/data/lexicon/bigram.tsv" \
  "$ROOT/app/src/main/assets/lexicon/lexicon.bin"
