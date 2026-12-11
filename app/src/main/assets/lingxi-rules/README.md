# 靈犀規則表（BopoMola，CC0）

三張表原樣取自 BopoMola，授權 CC0 1.0（BopoMola `LICENSES/data.md`），不需署名。

- 來源：https://github.com/Nanako0129/BopoMola
- tag：`v1.0.0`
- commit：`391a31d9400609fe0751b680399a5a2fc6eeb8b3`
- 路徑：`data/lexicon/` 下的 `variant-order.tsv`、`rerank-protect.tsv`、`word-boost.tsv`

| 檔 | 作用 | BopoMola 規格 |
|---|---|---|
| `variant-order.tsv` | 同讀音下少用寫法的 prw 不高於常用寫法 | `docs/spec/decoder.md` §2.3 |
| `word-boost.tsv` | 指定詞在 Viterbi 路徑上加一個常數 | `docs/spec/decoder.md` §4.8 |
| `rerank-protect.tsv` | 統計第一名含保護詞時，模型重排不得換掉 | `docs/spec/decoder.md` §7 |

載入規則見 `LingxiRules.kt`：靈犀詞庫裡沒有的（讀音, 詞）略過並記 log，不讓載入失敗。
這個資料夾在 APK assets 內，執行時由 `LingxiRuntime` 讀取。
