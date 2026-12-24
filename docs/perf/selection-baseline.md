# 選字準確度

`AccuracyTest` 用 `data/eval/` 的句子量飛雪引擎：把每句的注音交給引擎，數第一個候選就是整句的有幾句。題目來自 BopoMola v1.0.0（CC0，804 句）、我們做的打錯鍵題目（225 句）和按錯鍵題目 `slips/`（720 句），見各資料夾的 README。

```bash
tools/fetch-feixue.sh
./gradlew :app:testDebugUnitTest --tests '*AccuracyTest' -i
```

沒有 `data/feixue` 時這個測試會跳過。

## CI 怎麼用

CI 會下載資料並跑這個測試，把表格貼在該次執行的摘要頁，也存成 `selection-benchmark` artifact。

`data/eval/baseline.tsv` 記下現在答對的句數。每個資料夾各自加總，任一種打法的總數少 4 句以上，測試就失敗，PR 不會合併。會意是 8 位元量化模型，在不同的處理器上會差一兩句，所以留 3 句的空間。沒有 VNNI 指令的 x86 處理器會截掉太大的乘積，CI 上看過少 5 句，推測就是這個原因，所以放寬到 8 句。測試報告會寫出這次跑在哪種處理器上。改動讓句數變多時，把 `app/build/reports/selection-benchmark/baseline.tsv` 複製過去，一起放進同一個 PR。

量三種打法：

- **每個字都打聲調**，看引擎分不分得清同音字。
- **不打聲調、開著按鍵容錯**，跟手機預設的情況一樣。`typo` 沒有不開容錯的欄位，因為關掉就救不回打錯的鍵。
- **把整串按鍵交給引擎**，只用在 `slips/`。少按、多按、順序反了的時候，音節怎麼分也得猜，所以題目不先分好音節。

只比句數，不比時間。CI 機器的速度每次不同，也不等於手機。手機上的速度看設定的「按鍵反應時間」。

## 按錯鍵的分數怎麼定

`keyboard/KeySlips.kt` 的 `SlipCosts` 是每種按錯要扣幾分，`decoder/CandidateRow.kt` 的 `SlipMargin` 是改過鍵的句子要贏多少才排第一。兩個都是這樣調的：同一批句子，一份打對、一份照上面六種方式按錯，選打對的幾乎不掉、按錯的救回最多的值。

那批句子也出自 `data/eval/bopomola/`，只是按錯的地方是另外隨機產生的，所以 `slips/` 的成績可能比換一批全新的句子好看一點。之後再調，最好用別的句子。
