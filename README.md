# FsKeyboard

Android 台灣注音輸入法。Kotlin `InputMethodService` 負責鍵盤與候選列。

程式授權是 Apache-2.0，第三方的程式、資料和字型各有自己的授權，見 `NOTICE.md`。`app/src/main/assets/lingxi/PROGRAM.txt` 說明選字引擎目前的來源和授權限制。

## 資料流

```
注音鍵
  -> FsKeyboardService
  -> CandidateController
  -> ZhuyinCompositionSession（組字中的注音和已選的字）
  -> ZhuyinSelection（學過的字優先，加上前段的詞和注音）
  -> Decoder（注音變成詞；現在是靈犀詞庫、語言模型和選字模型）
  -> CandidatePresenter（使用者偏好，再依長度分段）
  -> 候選列
```

沒有組字時，下一個詞從 `assets/lexicon/lexicon.bin` 讀。

## 專案結構

```
app/src/main/java/com/fskeyboard/ime/
  FsKeyboardService.kt          輸入法生命週期、建立鍵盤畫面
  keyboard/                     注音、英文、符號版面和觸控
  candidate/                    候選列、點選、上屏
  compose/                      組字狀態
  selection/                    選字，和引擎要符合的介面 Decoder
  lingxi/                       靈犀詞庫、語言模型、選字模型
  decoder/                      飛雪自己的選字引擎，還沒接上鍵盤
  lexicon/                      下一個詞、使用者詞、詞庫下載
  handwriting/、ink/、pen/      手寫
  voice/                        語音輸入
  settings/                     設定頁
engine/fs_lexicon/              產生 lexicon.bin 的 Rust 程式
data/lexicon/                   lexicon.bin 的來源
```

`ZhuyinLayout` 是注音鍵位的唯一來源。

## 鍵盤

注音版面用標準注音鍵位，四排字母鍵加一排功能鍵：

```
ㄅ ㄉ ˇ ˋ ㄓ ˊ ˙ ㄚ ㄞ ㄢ ㄦ
ㄆ ㄊ ㄍ ㄐ ㄔ ㄗ ㄧ ㄛ ㄟ ㄣ
ㄇ ㄋ ㄎ ㄑ ㄕ ㄘ ㄨ ㄜ ㄠ ㄤ
ㄈ ㄌ ㄏ ㄒ ㄖ ㄙ ㄩ ㄝ ㄡ ㄥ 刪
符 英 ， 空格 。 換行
```

注音鍵送出的是畫面上的注音符號。聲調鍵 `ˊ ˇ ˋ ˙` 用功能鍵的顏色。

`，` `。` 是 `KeyAction.Punctuation`，直接上屏。半形逗號、句號、斜線已經是 `ㄝ` `ㄡ` `ㄥ`。有候選時，標點會先接受畫面上的第一個候選再上屏；只有組字、沒有候選時，先清掉組字再上屏。

底部可切到英文或符號。英文版面的「注」回到注音。

注音詞庫載入前，打的注音照樣留在畫面上，載入完成就補上候選。沒有附詞庫的版本可以在設定頁下載。

## 資料

- `data/lexicon/mcbopomofo.tsv`：約 17 萬筆詞組，由 `tools/import-mcbopomofo.py` 從小麥注音（MIT）轉出。
- `data/lexicon/bigram.tsv`：詞與詞相鄰的機率，從 Leipzig 繁體新聞語料（CC BY）統計。
- `app/src/main/assets/rime/shared/fs_zhuyin.dict.yaml`：單字是全字庫注音，詞組是專案自寫的。
- `app/src/main/assets/lexicon/english.tsv`：英文詞頻，從 Leipzig 英文新聞（CC BY）統計，`tools/build-english.sh` 可重算。

`tools/build-lexicon.sh` 把前三項編成 `assets/lexicon/lexicon.bin`。

飛雪的詞庫檔由 `decoder/tool/PackTool.kt` 從三張文字表（詞和讀音、詞頻、詞與詞相鄰的機率）編成，欄位寫在那個檔的開頭。把 `words.pack`、`model.onnx`、`vocab.json` 和會意的三個 `tinylm` 檔放在 `data/feixue/`，`FeixueBenchmarkTest` 就會印出跑分。

注音詞庫不進 git。放在 `data/lingxi/`，或加 `-PbundleLingxi=false` 建出不附詞庫的版本。

## 建置

需要 JDK 17、Android SDK（`compileSdk 36`）和 Rust。不需要 NDK。

```sh
bash tools/build-lexicon.sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

安裝後到系統設定啟用「FsKeyboard 注音」，再在鍵盤清單裡選它。
