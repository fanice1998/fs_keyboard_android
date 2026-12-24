# FsKeyboard

Android 台灣注音輸入法骨架。Kotlin `InputMethodService` 負責鍵盤與候選列。注音走 ChiaKey，librime 不再連結。

授權是 Apache-2.0。這裡沒有同文、fcitx5-android 或其他 GPL 前端的程式碼，也沒有放入 LGPL 的注音方案、朙月拼音或 rime-prelude。鍵盤對照與拼寫代數是依標準注音鍵位自寫的。詞庫是專案自寫的小樣本。見 `NOTICE.md`。

## 資料流

```
注音鍵
  -> FsKeyboardService
  -> CandidateController
  -> ZhuyinEngine（ChiaKeySession）
  -> EngineSnapshot（每個候選帶著原本的 engineIndex）
  -> CandidatePresenter（使用者偏好，再依長度分段）
  -> 候選列
```

點選時：

- 注音候選走 `ZhuyinEngine.select`（`ChiaKeySession`）。
- 沒有組字時，下一個詞仍從 `assets/lexicon/lexicon.bin` 讀。

## 專案結構

```
app/src/main/java/com/fskeyboard/ime/
  FsKeyboardService.kt          輸入法生命週期、建立鍵盤畫面
  keyboard/                     標準注音、英文、符號，三種版面
  candidate/                    候選列、點選、上屏
  engine/                       ZhuyinEngine、ChiaKeySession、詞庫下載
  settings/                     系統鍵盤設定頁
app/src/main/cpp/chiakey_jni.cpp  ChiaKey C API 的薄封裝
app/src/main/assets/rime/shared 注音方案、示範詞庫、OpenCC t2tw / s2tw 設定
third_party/librime/            不再建置、不再連結
tools/install-shared-data.sh    複製 OpenCC 字典
```

注音引擎是 `ZhuyinEngine`，實作是 `ChiaKeySession`。

`ZhuyinLayout` 是注音鍵位的唯一來源。鍵盤顯示注音符號，`KeyAction.Bopomofo` 把注音字形交給 ChiaKey。方案裡的 `algebra` 與 `preedit_format` 必須和這張表一致。

## 鍵盤

注音版面用標準注音鍵位，四排字母鍵加一排功能鍵：

```
ㄅ ㄉ ˇ ˋ ㄓ ˊ ˙ ㄚ ㄞ ㄢ ㄦ
ㄆ ㄊ ㄍ ㄐ ㄔ ㄗ ㄧ ㄛ ㄟ ㄣ
ㄇ ㄋ ㄎ ㄑ ㄕ ㄘ ㄨ ㄜ ㄠ ㄤ
ㄈ ㄌ ㄏ ㄒ ㄖ ㄙ ㄩ ㄝ ㄡ ㄥ 刪
符 英 ， 空格 。 換行
```

注音鍵送出的是畫面上的注音符號，由 ChiaKey 組字。聲調鍵 `ˊ ˇ ˋ ˙` 用功能鍵的顏色。

`，` `。` 是 `KeyAction.Punctuation`，直接上屏，不送進 ChiaKey。半形逗號、句號、斜線已經是 `ㄝ` `ㄡ` `ㄥ`。有候選時，標點會先接受畫面上的第一個候選再上屏；只有組字、沒有候選時，先清掉組字再上屏。

底部可切到英文或符號。英文版面的「注」回到注音。候選列右側的「臺 / 通」切換方案選項 `zh_tw`：`臺` 是 OpenCC `t2tw`（臺灣標準），`通` 是關掉 filter 後的詞庫原文。候選詞有內容說明，自繪按鍵還沒有無障礙節點。

ChiaKey 詞庫還沒就緒時，注音鍵會在候選列提示下載，不會把注音送進引擎。

## JNI

注音 JNI 是 `ChiaKeyNative` / `chiakey_jni.cpp`。librime 不再連結，`rime_jni.cpp` 與 `RimeNative` 已刪。下面的對照是舊契約，不是目前的輸入路徑。

| Kotlin | librime |
| --- | --- |
| `startup(sharedDir, userDir, logDir)` | `setup`、`initialize`、`start_maintenance(false)`、`join_maintenance_thread` |
| `createSession` / `destroySession` | `create_session` / `destroy_session` |
| `selectSchema` | `select_schema` |
| `processKey(session, keycode, mask, limit)` | `process_key`，再讀 commit 與候選 |
| `selectCandidate(session, index, limit)` | `select_candidate`（全域索引，不是目前頁） |
| `snapshot` | 只讀 commit 與 context |
| `clearComposition` | `clear_composition` |
| `setOption` / `getOption` | 同名 API |
| `lastError` / `version` | 部署錯誤字串、`get_version` |

`processKey` 的 keycode 用 X11 keysym。注音鍵送的是標準鍵位上的 ASCII。`RimeKey` 定義了空白 `0x20`、退格 `0xff08`、換行 `0xff0d`。

回傳的 `RimeResponse` 建構子簽名是 JNI 契約的一部分：

```
(ZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;[Ljava/lang/String;[II)V
```

依序是 `consumed`、`commit`、`preedit`、`preview`、候選文字、註解、全域 `indices`、Rime 目前高亮的全域索引。`indices[i]` 要原樣放進 `Candidate.engineIndex`。

候選用 `candidate_list_begin` / `next` / `end` 讀取，最多 `limit` 筆，上限 200。

## 載入 librime 與方案

注音走 ChiaKey，librime 不再連結。CI 不再執行 `tools/ci-engine.sh`，也不再編譯 librime。`gradle.properties` 沒有 `rime.enabled`。CI 會把當次訓練的 `model.onnx` 打進 APK；git 仍不收這個檔。

下面是舊的 librime 接法，現在不要做。

### 1. 編譯 librime

用與這個 App 相同的 Android ABI（`arm64-v8a`、`x86_64`）與 `minSdk 26` 編譯 [librime](https://github.com/rime/librime)（BSD-3-Clause）。用戶詞需要 LevelDB userdb 模組，字形轉換需要它連結的 OpenCC。依 librime 自己的依賴說明準備 Boost、glog、yaml-cpp、marisa、LevelDB、OpenCC，再用 NDK toolchain 產出 `librime.so`。

確認兩件事：

```sh
nm -D librime.so | grep rime_get_api
readelf -d librime.so | grep NEEDED
```

`NEEDED` 列出的每一個 `.so` 都要跟 `librime.so` 放在一起。

### 2. 放到 third_party

```
third_party/librime/include/rime_api.h
third_party/librime/jniLibs/arm64-v8a/librime.so
third_party/librime/jniLibs/arm64-v8a/<NEEDED 的其他 .so>
third_party/librime/jniLibs/x86_64/...
```

`rime_api.h` 必須和 `.so` 是同一個 librime 版本。現在不要設 `rime.enabled`。CMake 只建 `libfs_chiakey.so`，不再連結 `librime.so`。

### 3. 放入 OpenCC 字典

`t2tw.json` 與 `s2tw.json` 已經在 assets 裡。字典本體不在版控中。從與 librime 相同版本的 OpenCC 資料目錄複製：

```sh
tools/install-shared-data.sh /path/to/opencc/share/opencc
```

預設方案用 `t2tw`，需要這三個檔，並且跟 json 放在同一個 `opencc/` 目錄：

- `CJK_Compatibility_Ideographs.ocd2`
- `TWVariantsPhrases.ocd2`
- `TWVariants.ocd2`

`s2tw` 另外還需要：

- `STPhrases.ocd2`
- `STPhrases_GeneratedFromRegionalPhrases.ocd2`
- `STCharacters.ocd2`

安裝腳本會一次複製這六個檔。字典缺失時，方案仍可部署，但 `t2tw` 不會生效，候選維持詞庫原文。

### 4. 方案怎麼進到 librime

共享資料在 `app/src/main/assets/rime/shared/`：

- `default.yaml`：`schema_list` 指向 `fs_zhuyin`
- `fs_zhuyin.schema.yaml`：注音、`zh_tw` 預設開啟、`simplifier.opencc_config: t2tw.json`、`enable_user_dict: true`
- `fs_zhuyin.dict.yaml`：單字是全字庫注音（CNS 第 1、2 字面），詞組是專案自寫的。文字是臺灣繁體，編碼是注音，聲調在音節最後，輕聲也是後綴
- `data/lexicon/mcbopomofo.tsv`（不在 assets 裡）：Rust 詞庫的主要詞組表，約 17 萬筆，由 `tools/import-mcbopomofo.py` 從小麥注音（MIT）轉出。`fs_zhuyin.dict.yaml` 只補它沒有的讀音，排在最後。`tools/build-lexicon.sh` 把兩者和 `data/lexicon/bigram.tsv` 編成 `assets/lexicon/lexicon.bin`，App 啟動時直接讀進記憶體，不用解析
- `data/lexicon/bigram.tsv`：詞與詞相鄰的機率，從 Leipzig 繁體新聞語料（CC BY）統計，只留出現 5 次以上的組合。整句選字和候選排序會看前一個詞，包括游標前剛送出的字
- `assets/lexicon/english.tsv`：英文詞頻，從 Leipzig `eng_news_2024_300K`（CC BY）的詞表統計。少於 5 次的詞不收，兩個字母的詞要至少 100 次，最多 4 萬詞。`data/lexicon/english_extra.txt` 補上資訊用語，沒有或不夠常見的詞抬到第 5000 名的次數。英文鍵盤打字時用前綴對這份表，空白鍵送出第一個候選。`tools/build-english.sh` 可重算
- `opencc/t2tw.json`：預設。通用繁體對到臺灣標準
- `opencc/s2tw.json`：詞庫若改成簡體，把方案的 `opencc_config` 換成這個檔

拼寫代數把每個注音符號對到標準鍵位，例如 `ㄅ` → `1`、`ㄥ` → `/`。全部對完之後才做 `derive/[3467]//`，所以聲調鍵 `ˇ ˋ ˊ ˙` 可以不打。`preedit_format` 是反向對照，組字區才會顯示注音。

librime 不再把這棵目錄裝進執行中的引擎。舊的 `RimeDataInstaller` 會複製到：

```
files/rime/shared     唯讀共享資料
files/rime/user       用戶資料，更新 assets 時不會刪
files/rime/user/build 編譯後的 prism
```

改了 assets 就要把 `VERSION` 加 1，已安裝的 App 才會重拷共享資料。用戶詞在 `files/rime/user/fs_zhuyin.userdb`，不要去清那個目錄。

個人設定放在用戶目錄，例如 `fs_zhuyin.custom.yaml`：

```yaml
patch:
  menu/page_size: 6
```

JNI `startup` 把 `shared_data_dir` 指到 shared、`user_data_dir` 指到 user，`app_name` 是 `rime.fskeyboard`。接著做增量部署（`start_maintenance(false)`），成功後 `create_session` 並 `select_schema("fs_zhuyin")`。部署失敗時候選列會顯示 `lastError()`，詳細原因在 logcat 的 `FsKeyboard`。

`zh_tw` 的 `reset: 1` 讓新會話預設套用 t2tw。使用者點「臺 / 通」會呼叫 `set_option`，下一次讀取 context 就是另一種字形。

### 5. 建置與啟用

需要 JDK 17 或以上、Android SDK（此專案 `compileSdk 36`）。用 Android Studio 開啟目錄，或：

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

安裝後到系統設定啟用「FsKeyboard 注音」，再在鍵盤清單裡選它。同一個設定頁可以打開「FsKeyboard 設定」。這個 App 沒有桌面圖示。

## 用戶詞

選詞走 `ZhuyinEngine.select`。librime 的 userdb 不再使用。

## 測試

單元測試鎖住這些契約，不需要裝置，也不需要 librime：

- 注音鍵位與 `ZhuyinLayout` 一致，聲調鍵角色是 `TONE`
- `，` `。` 不送出半形逗號與句號
- 方案代數與鍵位雙向對得起來，`derive` 在所有 `xform` 之後
- 方案預設 `t2tw` 與 `enable_user_dict`
- 詞庫是 tab 分隔的注音，聲調在音節最後
- `rime_jni.cpp`、`RimeEngine.kt`、`RustZhuyinLexicon.kt` 不在原始碼裡
- 依偏好和長度重新排序之後 `engineIndex` 還在
- 空白鍵接受畫面上的第一個候選

```sh
./gradlew :app:testDebugUnitTest
```

示範詞庫只夠部署與看候選，不是完整注音詞典。
