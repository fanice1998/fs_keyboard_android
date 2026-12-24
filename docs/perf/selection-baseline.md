# 選字準確度

`AccuracyTest` 用 `data/eval/` 的句子量飛雪引擎：把每句的注音交給引擎，數第一個候選就是整句的有幾句。題目來自 BopoMola v1.0.0（CC0，804 句）和我們做的打錯鍵題目（225 句），見各資料夾的 README。

```bash
tools/fetch-feixue.sh
./gradlew :app:testDebugUnitTest --tests '*AccuracyTest' -i
```

沒有 `data/feixue` 時這個測試會跳過。

## CI 怎麼用

CI 會下載資料並跑這個測試，把表格貼在該次執行的摘要頁，也存成 `selection-benchmark` artifact。

`data/eval/baseline.tsv` 記下現在答對的句數。`bopomola` 和 `typo` 各自加總，任一種打法的總數少 4 句以上，測試就失敗，PR 不會合併。會意在不同的處理器上會差一兩句，所以留 3 句的空間。改動讓句數變多時，把 `app/build/reports/selection-benchmark/baseline.tsv` 複製過去，一起放進同一個 PR。

量兩種打法：

- **每個字都打聲調**，看引擎分不分得清同音字。
- **不打聲調、開著按鍵容錯**，跟手機預設的情況一樣。`typo` 沒有不開容錯的欄位，因為關掉就救不回打錯的鍵。

只比句數，不比時間。CI 機器的速度每次不同，也不等於手機。手機上的速度看設定的「按鍵反應時間」。
