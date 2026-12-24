# BopoMola 評測句

來源：[Nanako0129/BopoMola](https://github.com/Nanako0129/BopoMola) tag `v1.0.0`，commit `391a31d9400609fe0751b680399a5a2fc6eeb8b3`。

授權：CC0。依據是 BopoMola 的 `LICENSES/data.md`「評測資料」一節。

檔案照抄原檔，內容未改：

| 這裡 | BopoMola 原路徑 |
|---|---|
| `existing.txt` | `eval/dev/existing.txt` |
| `homophones.txt` | `eval/dev/homophones.txt` |
| `oov.txt` | `eval/dev/oov.txt` |
| `user-reported.txt` | `eval/dev/user-reported.txt` |
| `user-typing.txt` | `eval/dev/user-typing.txt` |
| `holdout-2026-10-03/holdout.txt` | `eval/dev/holdout-2026-10-03/holdout.txt` |

每行格式：`前文|要打的句子|注音讀音（音節以空白分隔）`。`#` 開頭是註解。

不放 `eval/sets/moedict.txt`、`eval/variants.tsv`、`eval/forms*.tsv`、`eval/accept/`，這些是 CC BY-ND，只能用於評測、不得改作。

`../baseline.tsv` 記下引擎現在答對的句數，見 `docs/perf/selection-baseline.md`。
