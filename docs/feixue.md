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
| `model.onnx`、`vocab.json` | 選字模型（32 位元，建置用）和它的字表 | 同上 |
| `NOTICE.txt` | 來源、修改內容和授權 | 同上 |
| `reading.net` | 鍵盤用的選字模型，8 位元 | `engine/feixue_net` 的 `pack_models` 從 `model.onnx` 做出來 |
| `text.net`、`tinylm.json`、`tinylm-chars.txt` | 會意：看前後文的小型語言模型 | 善解 BopoMola 的 release，由 `pack_models` 換成鍵盤讀的格式，權重不變 |
| `words.pack` | 引擎讀的詞庫檔 | Gradle 的 `packWords` 從前三個表做出來 |

除了 `model.onnx` 和三個表格，這些檔案都會進 APK，放在 `assets/feixue/`，不壓縮，直接從 APK 讀，不另外占手機空間。加 `-PbundleFeixue=false` 可以建出不附詞庫的版本，打得出注音，但不能選字。

表格的欄位寫在 `decoder/tool/PackTool.kt`。`tools/feixue.sha256` 列出每個下載檔該有的 SHA-256，對不上就停。

## 計算模型的程式

`engine/feixue_net` 是我們自己寫的 Rust 程式，只會算這兩個模型，沒有用別的套件。Gradle 的 `feixueNet` 會把它編成手機用的 `libfeixue_net.so`，要先裝好 Rust、Android NDK 和手機的編譯目標：

```bash
rustup target add aarch64-linux-android
sdkmanager "ndk;27.3.13750724"
```

- `src/reading.rs` 和 `src/text.rs` 是兩個模型的算法，`src/kernel.rs` 是各種處理器最內層的乘法，`src/file.rs` 寫了模型檔的格式。
- 權重是 8 位元，算的時候每 64 或 128 個輸入共用一個縮放比例。整數加總沒有誤差，所以同一句在每種處理器上的分數都一樣。
- Kotlin 這邊從 `decoder/FeixueNetwork.kt` 呼叫。模型開到一半讓鍵盤閃退三次，`OpeningGuard` 就會停用它一天，鍵盤照樣能打字。
- 要換同樣結構的模型，改 `tools/fetch-feixue.sh` 下載的檔案就好。結構不同的話，`pack_models` 會停下來，要先改 `src/`。

## 換一版資料

1. 改好表格或模型，和新的 `NOTICE.txt` 一起包成 zip，放上新的 release（`feixue-data-2`……）。舊的 release 不要改，舊版程式還要用它建置。
2. 更新 `tools/fetch-feixue.sh` 的網址和 `tools/feixue.sha256`。
3. 開 PR。CI 會量準確度，變差就不會合併，見 `docs/perf/selection-baseline.md`。

只改詞庫檔格式時不用換資料，`packWords` 會重新產生。

## 授權

程式是 Apache-2.0。詞庫、詞頻、選字模型和會意都以 CC BY-SA 4.0 提供：可以商用，要標示來源，改作後用同樣的授權分享。內含的 MIT、BSD、CC BY、CC0 和政府開放資料各有標示要求，全文在 `NOTICE.txt`，建置時會一起放進 APK。

選字模型的底模是 Funmula 的 0c-sequence-d512（MIT），用 CC0 句子和中文維基百科的句子微調。
