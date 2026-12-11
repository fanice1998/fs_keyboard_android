# 選字評測基準（靈犀）

評測句來自 `data/eval/bopomola/`（BopoMola v1.0.0，CC0，見該資料夾 README）。

**JVM 耗時不等於手機實機延遲，只用來前後比較。**

## 怎麼跑

靈犀包不在 git，需要放在 `data/lingxi`（要有 `data/lexicon.bin` 與 `select/` 模型）。在本機：

```
./gradlew :app:testDebugUnitTest --tests 'com.fskeyboard.ime.lingxi.SelectionBenchmarkTest' -i
```

測試把每句的讀音交給 `LingxiEngine.select`，前文欄當 `context`；跑兩種模式：`useModel=false`（統計順序）與 `useModel=true`（模型重排）。指標：整句首選率（第一個候選等於整句）、字準確率（1 − 編輯距離 ÷ 字數，每句錯誤數最多算字數）、每次 `select` 的耗時 p50／p95。沒有靈犀包時測試跳過。CI 上 `app/build.gradle.kts` 在 `CI=true` 時只排除 `LingxiSelectTest`，沒有排除這個測試。CI 的單元測試步驟有沒有靈犀包還沒確認；沒有就跳過，有就會跑（模型載入會讓它變慢），要不要比照 `LingxiSelectTest` 排除，留給維護者決定。

## CI 怎麼用

CI（android workflow 的 `apk` job）會下載靈犀包並跑這個測試。表格會貼在該次執行的摘要頁，也存成 `selection-benchmark` artifact（`.md` 表格與 `.tsv` 逐列數字）。

`data/eval/bopomola/baseline.tsv` 記下每個檔、每種模式的整句首選句數。CI 上任一模式的首選總數比它少，測試就失敗，PR 不會自動合併。改動刻意讓首選變好時，請在同一個 PR 更新 `baseline.tsv`。耗時只回報、不擋：GitHub runner 的 JVM 耗時會飄，也不等於手機實機延遲。

## 第一次結果

2026-12-11，CI runner（JVM），程式為 #51 合併前的 main（還沒有 #52 的重排閘門）。評測不傳 deadline，所以模型重排一定跑完；實際打字時每鍵預算是 25 ms，超過就退回統計順序。

| 檔 | 模式 | 句數 | 整句首選率 | 字準確率 | select p50 ms | select p95 ms |
|---|---|---|---|---|---|---|
| existing.txt | 統計順序 | 109 | 83.5% | 96.9% | 4.47 | 14.71 |
| existing.txt | 模型重排 | 109 | 86.2% | 97.2% | 27.39 | 46.33 |
| homophones.txt | 統計順序 | 165 | 81.2% | 97.5% | 3.74 | 8.27 |
| homophones.txt | 模型重排 | 165 | 87.3% | 98.3% | 34.63 | 55.58 |
| oov.txt | 統計順序 | 25 | 84.0% | 98.3% | 2.62 | 6.55 |
| oov.txt | 模型重排 | 25 | 84.0% | 97.4% | 32.50 | 53.11 |
| user-reported.txt | 統計順序 | 202 | 53.0% | 92.1% | 2.27 | 7.79 |
| user-reported.txt | 模型重排 | 202 | 61.9% | 93.2% | 24.89 | 67.17 |
| user-typing.txt | 統計順序 | 76 | 88.2% | 98.7% | 3.43 | 10.81 |
| user-typing.txt | 模型重排 | 76 | 89.5% | 98.9% | 38.97 | 80.80 |
| holdout.txt | 統計順序 | 227 | 78.9% | 97.3% | 3.65 | 8.15 |
| holdout.txt | 模型重排 | 227 | 83.7% | 97.9% | 37.98 | 57.83 |

合計 804 句：統計順序首選 599 句（74.5%），模型重排 642 句（79.9%）。模型重排的 select p50 在 runner 上已超過 25 ms，表示在手機上多半會超時、退回統計順序，模型的好處大多沒用到。

## 第 3 層：打錯讀音（鄰鍵讀音）

`LingxiEngine.select` 可選擇傳入每個音節的替代讀音與 log 混淆分數（`alternatives`），Viterbi 在每條弧上多試「該段換一個音節」的讀音，路徑分數 = 語言模型分數 + 混淆分數 × λ（`ALT_LAMBDA`，目前 1.0）。不傳時行為與之前完全相同。

- 替代讀音：每個音節最多換一個鍵、只取合法音節、最多 3 個、混淆分數 ≤ −2.0 就丟掉（`ALT_MIN_LOG`）。
- 替代讀音的路徑要比原讀音的統計第一名高出 `ALT_WIN`（0.5）才排第一；否則最多一個替代排在原讀音第一名後面。原讀音的第一名一定留在候選列。
- 超過每鍵 25 ms 預算就只用原讀音。
- 評測：`SelectionBenchmarkTest` 對每個檔多跑 `stat-alt`、`model-alt`（傳入標準鍵盤幾何的鄰鍵讀音），CI 上兩者的整句首選總數都不能少於 `baseline.tsv`；`data/eval/typo/typo.txt`（見該資料夾 README）上開啟後不能比關閉時少。

數字（待 CI 跑出後填入）：

| 評測 | 模式 | 關閉 | 開啟 |
|---|---|---|---|
| typo.txt | 統計順序 | 待填 | 待填 |
| typo.txt | 模型重排 | 待填 | 待填 |

select p95 增加多少：待 CI 的 `selection-benchmark` artifact 填入。λ 與 `ALT_WIN` 尚未用評測調過，第一版只是保守值。
