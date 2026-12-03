# 階段 0：CI 模擬器量測基線

Issue #14 的階段 0。這一頁只定義怎麼量、以及這次 CI 跑出來的數字。選詞行為沒有改。

下面每一個有單位的數字，以及文末的結果表，都標成：

**CI 模擬器數據，僅供前後比較**

沒有在這次流程裡量到或核對過的項目標 **未驗證**。這些數字不是實機效能。實機效能：未驗證。

後來的階段要沿用同一套做法。若這一頁和程式不一致，以 `Phase0BaselineTest` 與 `tools/phase0-summary.py` 為準，並在同一次變更裡改這一頁。

## 量什麼

| 指標 | 定義 |
| --- | --- |
| key-to-first-candidate | 主執行緒上，`ZhuyinCompositionSession.onKey` 進入到返回。裡面含 `SelectionEngine.propose`（階段 1 抽出前的 `offer`）、`CandidatePresenter.publish`（preference 與 length band）。不含 ONNX `score`。 |
| lookup | `showHeld` 裡 `offer` 的奈秒，與 `KeyStages.noteLookup` 是同一段。`offer` 呼叫 `SelectionEngine.propose`。`Phase0Timing.onLookupNanos` 只在測試掛上；正式版是 null，不影響候選順序。 |
| onnx infer window=5 | `OnnxRerankModel.score` 的牆鐘時間。候選剛好 5 筆，`contextBefore` 是空字串。這就是 `NeuralCandidateReranker.infer` 呼叫的 `score`。IME 的 50ms budget 不套在這段計時上。 |
| startup scan | `buildChiaKeyIndex` 對 `ChiaKeyIndexPlan.ranges()` 的每一段，把預設單一來源（`LexiconSources.bundled`，weight 恰好是 1，內容是 `ChiaKeyUnigramScan.rows` 的唯讀 cursor）逐列送進 `PartialLexicon.Builder.add` 的奈秒總和。 |
| startup build | 同一個迴圈裡 `PartialLexicon.Builder.build` 的奈秒總和。 |
| first char | 掃表執行緒已經進入之後，主執行緒打 `CORPUS` 的第一個字（ㄉ）。此時 partial lexicon 仍是 `PartialLexicon.EMPTY`，和索引尚未 `offer` 的正式路徑相同。 |
| 首字是否被掃表阻塞 | `onKey` 返回當下讀 `CountDownLatch.count`。掃表執行緒還沒結束則為 false（首字沒有等到掃表結束）。掃表已經結束則這項是 **未驗證**，不從兩個時間倒推成阻塞。 |

按鍵路徑上的 `OnnxCandidateRanker` 與 `FsKeyboardService` 相同：預設 window 9、budget 50ms、`ContextCandidateEncoder`。這個倉庫沒有 `assets/rerank/model.onnx`，所以 `willScore` 為 false，按鍵執行緒不會送出推論。

靈犀沒有載入（`lingxi = null`，Gradle `-PbundleLingxi=false`）。靈犀 `select/model.onnx` 不是這次的 rerank 量測。靈犀選詞延遲：未驗證。

## 模擬器與建置

| 項目 | 值 |
| --- | --- |
| workflow | `.github/workflows/phase0-baseline.yml`，job `phase0-baseline` |
| 觸發 | pull request 到 `main`、`cursor/selection-*` 或 `selection/*`，以及 `workflow_dispatch` |
| runner | `ubuntu-latest` |
| emulator action | `reactivecircus/android-emulator-runner@v2.38.0` |
| system image | `system-images;android-34;aosp_atd;x86_64` |
| API level | 34 |
| target | `aosp_atd` |
| ABI | `x86_64` |
| AVD profile | `pixel_6` |
| cores | 2 |
| RAM | `6144M` |
| disk | `8192M` |
| animations | 關閉（`disable-animations: true`） |
| emulator options | `-no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim` |
| CPU 加速 | 若 `/dev/kvm` 存在，先 `chmod 666`，`disable-linux-hw-accel: false`。若不存在，`ANDROID_I_WANT_MY_TCG=yes` 且 `disable-linux-hw-accel: true`（模擬器 37 拒絕沒有這個變數的 `-accel off`）。該次跑法寫在 artifact `phase0-kvm.txt`。 |
| boot timeout | `/dev/kvm` 可用時 900 秒，否則 1800 秒 |
| job timeout | 120 分鐘 |
| JDK | Temurin 17 |
| Android Gradle 套件 | `platform-tools`、`platforms;android-36`、`ndk;27.2.12479018`、`emulator`、上面的 system image |
| NDK | `27.2.12479018` |
| Gradle | `./gradlew :app:assembleDebug :app:assembleDebugAndroidTest -PperfAbi=x86_64 -PbundleLingxi=false` |
| 詞庫資料庫 | release `lexicon` 的 `ChiaKeySource.db`，放到 `data/chiakey/ChiaKeySource.db` 再打進 APK |
| `lexicon.bin` | `bash tools/build-lexicon.sh`（bigram）。腳本仍會編 aarch64 的 `libfs_lexicon.so`，x86_64 APK 不會打包它。這條路徑只 `System.loadLibrary("fs_chiakey")`。 |
| rerank 模型 | 未打包。`app/src/main/assets/rerank/model.onnx` 不在 git 裡。 |

`-PperfAbi` 空白時，APK 仍是 `arm64-v8a`。`-PbundleLingxi=false` 是既有開關，讓 ChiaKey 資料庫留在 assets，掃表走未合併靈犀時 `FsKeyboardService.startChiaKey` 的那條路。

測試在模擬器上的指令：

模擬器 action 把 `script` 依換行拆成各自的 shell，所以 workflow 只呼叫一行 `bash tools/phase0-emulator.sh`。那個腳本做：

```sh
adb install -r -d app/build/outputs/apk/debug/app-debug.apk
adb install -r -t -d app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb logcat -c
adb shell am instrument -w -e class com.fskeyboard.ime.perf.Phase0BaselineTest com.fskeyboard.ime.debug.test/androidx.test.runner.AndroidJUnitRunner
adb logcat -d -s FsKeyboard
adb exec-out run-as com.fskeyboard.ime.debug cat files/phase0/samples.tsv
python3 tools/phase0-summary.py phase0-samples.tsv --markdown phase0-summary.md
```

`adb logcat -s FsKeyboard` 再過濾 `latency|lookup|infer` 看得到同一輪的行。百分位不從 logcat 算：log 可能丟行。百分位只從 `files/phase0/samples.tsv` 算。原始 TSV、摘要、logcat 上傳為 artifact `phase0-baseline`。

## 輸入、暖機、次數

來源是 `Phase0BaselineTest.CORPUS`。每個字元是一筆按鍵。詞與詞之間用 backspace 清掉組字，backspace 不是樣本。

| 注音 | 字數 |
| --- | ---: |
| ㄉㄜ˙ | 3 |
| ㄋㄧˇㄏㄠˇ | 6 |
| ㄊㄞˊㄨㄢ | 5 |
| ㄓㄨˋㄧㄣ | 5 |
| ㄐㄧㄣㄊㄧㄢ | 6 |
| ㄎㄜˇㄧˇ | 5 |
| ㄨㄛˇㄇㄣ˙ | 6 |
| ㄕㄣˊㄇㄜ˙ | 6 |
| ㄘㄜˋㄕˋ | 5 |
| ㄋㄧˇㄏㄠˇㄇㄚ | 8 |
| ㄓㄨˋㄧㄣㄕㄨㄖㄨˋ | 10 |

一輪 65 鍵。

| 常數 | 值 |
| --- | ---: |
| `WARMUP_PASSES` | 1（65 鍵，不進百分位） |
| `MEASURED_PASSES` | 3（195 鍵） |
| `ONNX_WARMUP` | 5（只在模型存在時，用第一份 5 筆候選，不進百分位） |
| `ONNX_WINDOW` | 5 |

`InstrumentationRegistry.waitForIdleSync()` 呼叫兩次：掃表執行緒啟動之前一次，索引換上之後、暖機之前一次。鍵與鍵之間不呼叫。

暖機與量測都在主執行緒。計時只包住 `onKey`。`Log.i` 在計時結束之後。

ONNX 在全部按鍵樣本記完之後才跑，所以按鍵時間不和 `score` 重疊。沒有模型時不跑，摘要寫未驗證。

## 百分位

與 `KeyLatencyStats.percentile` 相同，由 `tools/phase0-summary.py` 計算：

```text
sort ascending
rank = (percent * n + 99) // 100
value = sorted[rank - 1]
```

`n` 是該指標的 measured 筆數。樣本是奈秒，摘要印成毫秒，小數三位。p50 用 percent 50，p95 用 percent 95。

腳本會拒絕這幾種檔案：`status` 不是 `complete`、`lexicon.bin` 沒載入、`words` 是 0、暖機或量測鍵數不等於 65 乘上對應輪數。`python3 tools/phase0-summary.py --self-test` 用 1..100 檢查 p50=50、p95=95、p99=99，與 `KeyLatencyStatsTest` 的 nearest-rank 相同。

## 這次基線

來源是 workflow run [47028978875](https://github.com/fanice1998/fs_keyboard_android/actions/runs/47028978875)，commit `d3b2cb7745e9e4b10a68ce2ba286da247d4d07f3`，artifact `phase0-baseline` 的 `phase0-summary.md`。`phase0-kvm.txt` 是 `kvm=yes`（`/dev/kvm` 存在，硬體加速）。

| 指標 | n | p50 | p95 |
| --- | ---: | ---: | ---: |
| key-to-first-candidate | 195 | 0.091 ms | 1.403 ms |
| lookup | 195 | 0.029 ms | 0.994 ms |
| onnx infer window=5 | 0 | 未驗證 | 未驗證 |

| 啟動項 | 值 |
| --- | --- |
| db_copy | 340.894 ms |
| engine_open | 578.063 ms |
| startup_scan | 4565.585 ms |
| startup_build | 3115.232 ms |
| first_char | 1.331 ms |
| first_char_lookup | 0.183 ms |
| scan_running_at_first_char_return | true |
| 首字是否被掃表阻塞 | false（首字返回時掃表執行緒尚未結束） |
| words | 356811 |
| sdk_int | 34 |
| abis | x86_64 |
| fingerprint | `Android/sdk_slim_x86_64/emulator64_x86_64:14/UE1A.230829.036.A1/11228894:userdebug/test-keys` |
| heap_max | 603979776 |
| lexicon_bin | present |
| rerank_model | absent |
| CI run | https://github.com/fanice1998/fs_keyboard_android/actions/runs/47028978875 |

上表每一個有單位的數字都是：CI 模擬器數據，僅供前後比較。

同一輪在這顆模擬器上：key-to-first-candidate p95 1.403 ms，低於 16 ms。ONNX rerank p95（window=5）是未驗證，因為 `assets/rerank/model.onnx` 沒有打包，`rerank_model=absent`。掃表沒有挡住首字：首字返回時掃表執行緒尚未結束。實機效能：未驗證。靈犀選詞延遲：未驗證。
