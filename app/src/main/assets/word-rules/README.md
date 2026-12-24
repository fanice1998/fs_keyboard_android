# 規則表（BopoMola，CC0）

兩張表原樣取自 BopoMola，授權 CC0 1.0（BopoMola `LICENSES/data.md`），不需署名。

- 來源：https://github.com/Nanako0129/BopoMola
- tag：`v1.0.0`
- commit：`391a31d9400609fe0751b680399a5a2fc6eeb8b3`
- 路徑：`data/lexicon/` 下的 `rerank-protect.tsv`、`word-boost.tsv`

| 檔 | 作用 | BopoMola 規格 |
|---|---|---|
| `word-boost.tsv` | 指定詞在 Viterbi 路徑上加一個常數 | `docs/spec/decoder.md` §4.8 |
| `rerank-protect.tsv` | 統計第一名含保護詞時，模型重排不得換掉 | `docs/spec/decoder.md` §7 |

詞庫裡沒有的（讀音, 詞）會略過。讀這兩張表的是 `decoder/WordBoosts.kt` 和 `decoder/WordProtection.kt`。
