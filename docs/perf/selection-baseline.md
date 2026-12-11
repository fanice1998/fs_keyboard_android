# 選字評測基準（靈犀）

評測句來自 `data/eval/bopomola/`（BopoMola v1.0.0，CC0，見該資料夾 README）。

**JVM 耗時不等於手機實機延遲，只用來前後比較。**

## 怎麼跑

靈犀包不在 git，需要放在 `data/lingxi`（要有 `data/lexicon.bin` 與 `select/` 模型）。在本機：

```
./gradlew :app:testDebugUnitTest --tests 'com.fskeyboard.ime.lingxi.SelectionBenchmarkTest' -i
```

測試把每句的讀音交給 `LingxiEngine.select`，前文欄當 `context`；跑兩種模式：`useModel=false`（統計順序）與 `useModel=true`（模型重排）。指標：整句首選率（第一個候選等於整句）、字準確率（1 − 編輯距離 ÷ 字數，每句錯誤數最多算字數）、每次 `select` 的耗時 p50／p95。沒有靈犀包時測試跳過。CI 上 `app/build.gradle.kts` 在 `CI=true` 時只排除 `LingxiSelectTest`，沒有排除這個測試。CI 的單元測試步驟有沒有靈犀包還沒確認；沒有就跳過，有就會跑（模型載入會讓它變慢），要不要比照 `LingxiSelectTest` 排除，留給維護者決定。

## 第一次結果

尚未量測：建立這個 PR 的環境沒有 `data/lingxi` 靈犀包，也不跑 Gradle。請在有靈犀包的機器上跑上面的指令，把輸出的表貼在這裡。
