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

`baseline.tsv` 不是 BopoMola 的檔案，是本 repo 記下的基準：每個檔、每種模式（`stat` 統計順序、`model` 模型重排）的整句首選句數；`stat-open`、`model-open` 是同一批句子拿掉所有聲調符號、當成沒打聲調時的首選句數。CI 上 `SelectionBenchmarkTest` 會比較每種模式的首選總數，比這裡少就失敗。改動刻意讓首選變好時，請在同一個 PR 更新這個檔。
