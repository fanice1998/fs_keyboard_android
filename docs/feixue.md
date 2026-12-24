# 飛雪的資料和模型

選字引擎（`com.fskeyboard.ime.decoder`）用的檔案都在 `data/feixue/`，git 不追蹤，一個指令就能備齊。之後建出來的 APK 就能打出國字：

```bash
tools/fetch-feixue.sh
./gradlew :app:assembleDebug
```

| 檔案 | 內容 | 從哪裡來 |
|---|---|---|
| `words.tsv.gz` | 60 萬列詞和讀音 | release `feixue-data-1` |
| `unigrams.tsv.gz`、`bigrams.tsv.gz` | 46 萬個詞的詞頻、1,770 萬組詞對 | 同上 |
| `model.onnx`、`vocab.json` | 選字模型和它的字表 | 同上 |
| `NOTICE.txt` | 來源、修改內容和授權 | 同上 |
| `tinylm.onnx`、`tinylm.json`、`tinylm-chars.txt` | 會意：看前後文的小型語言模型 | 善解 BopoMola 的 release，由 `tools/convert-huiyi.py` 轉成 ONNX |
| `words.pack` | 引擎讀的詞庫檔 | Gradle 的 `packWords` 從前三個表做出來 |

APK 裡這些檔案放在 `assets/feixue/`，不壓縮，直接從 APK 讀，不另外占手機空間。加 `-PbundleFeixue=false` 可以建出不附詞庫的版本，打得出注音，但不能選字。

表格的欄位寫在 `decoder/tool/PackTool.kt`。`tools/feixue.sha256` 列出每個下載檔該有的 SHA-256，對不上就停。

## 換一版資料

1. 改好表格或模型，和新的 `NOTICE.txt` 一起包成 zip，放上新的 release（`feixue-data-2`……）。舊的 release 不要改，舊版程式還要用它建置。
2. 更新 `tools/fetch-feixue.sh` 的網址和 `tools/feixue.sha256`。
3. 開 PR。CI 會量準確度，變差就不會合併，見 `docs/perf/selection-baseline.md`。

只改詞庫檔格式時不用換資料，`packWords` 會重新產生。

## 授權

程式是 Apache-2.0。詞庫、詞頻、選字模型和會意都以 CC BY-SA 4.0 提供：可以商用，要標示來源，改作後用同樣的授權分享。內含的 MIT、BSD、CC BY、CC0 和政府開放資料各有標示要求，全文在 `NOTICE.txt`，建置時會一起放進 APK。

選字模型的底模是 Funmula 的 0c-sequence-d512（MIT），用 CC0 句子和中文維基百科的句子微調。
