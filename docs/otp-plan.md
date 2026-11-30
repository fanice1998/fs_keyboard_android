# OTP (驗證碼) 複製貼上功能 — 並行實作計劃

## 目標
簡訊/信箱驗證碼（如「您的驗證碼是 123456」）複製到剪貼簿後，鍵盤候選欄自動顯示
「驗證碼 123456」chip，點一下只把數字 123456 輸入當前欄位。

## 已完成的契約層（main agent，請勿修改這些契約簽名）

| 文件 | 契約內容 |
|------|---------|
| `app/src/main/java/com/fskeyboard/ime/otp/OtpCode.kt` | `data class OtpCode(code, source, foundAt, matchedKeyword)`, `isFresh(now)`, `OTP_TTL_MILLIS=5min`, `OTP_MIN/MAX_DIGITS=4/8` |
| `app/src/main/java/com/fskeyboard/ime/otp/OtpExtractor.kt` | `object OtpExtractor { fun extractOtp(text: String?): OtpCode? }` — 目前 stub 回傳 null，**Agent A 填入完整實作** |
| `candidate/Candidate.kt` | `CandidateSource.OTP` 已加；`coversOpenSyllables`/`accentIndex` 已排除 OTP |
| `settings/KeyboardPreferences.kt` | `otpDetectionEnabled()` / `setOtpDetectionEnabled()` 已加，key=`otp_detection_enabled`，預設 true |
| `candidate/CandidateController.kt` | 已加構造參數 `otpEnabled: () -> Boolean = { true }`；已加 `internal var otpOffer: OtpCode? = null` 和 `fun refreshOtp()` stub（目前只清空）——**Agent B 填入實作** |

## Sub-agent 分工（文件不重疊，可並行）

### Agent A — OTP 萃取邏輯 + 測試
**只碰這些文件：**
- `app/src/main/java/com/fskeyboard/ime/otp/OtpExtractor.kt`（把 stub 換成完整實作）
- `app/src/test/java/com/fskeyboard/ime/otp/OtpExtractorTest.kt`（新建，完整單元測試）

**實作規格（見 OtpExtractor.kt 檔頭註解）：**
1. 關鍵字優先：驗證碼/验证码/動態密碼/动态密码/校驗碼/校验码/密碼/密码/OTP/code/passcode/PIN/one-time（case-insensitive）。關鍵字後（可隔非數字字元如「是」「：」「is」）第一個獨立 4-8 位數字即為 code。
2. 無關鍵字時找獨立 4-8 位純數字 run（前後不是數字；若前後隔空格/連字號後仍是數字則跳過，避免抓電話號碼如 0912-345-678）。多個候選優先順序：6 位 > 4 位 > 8 位 > 最靠前。
3. 9 位以上數字不算 OTP。回傳 null 表示沒有。
4. `OtpCode.source` = 原始 text，`foundAt` = System.currentTimeMillis()，`matchedKeyword` = 命中的關鍵字或 ""。

**測試案例必須涵蓋：**
- `【App】您的驗證碼是 123456，請於 5 分鐘內輸入` → 123456
- `Your code is 987654. Expires in 10 min.` → 987654
- `動態密碼：445566` → 445566
- `驗證碼 12345678`（8 位）→ 12345678
- `code: 12345678901`（11 位）→ null
- `我的電話是 0912-345-678` → null（電話號碼不應匹配）
- `金額 1,000 元` → null
- `無任何數字` → null
- 空字串 / null → null
- 多個數字時選 6 位優先

### Agent B — 候選欄 OTP chip 顯示與點擊
**只碰這個文件：**
- `app/src/main/java/com/fskeyboard/ime/candidate/CandidateController.kt`

**要改的地方：**
1. `refreshOtp()`：讀 `clipboard()` 的 text，呼叫 `OtpExtractor.extractOtp`，若 `otpEnabled()` 為 false 或結果 null 或 `!isFresh()` 則 `otpOffer = null`，否則設值。然後 `presenter.publish` 刷新 UI（參考現有 `refreshClipboard()` 後的流程，必要時呼叫 `refreshIdleSuggestions()` 或直接觸發重繪）。
2. `refreshClipboard()`：除了現有邏輯，最後呼叫 `refreshOtp()`。
3. `clipboardCandidates()`：若 `otpOffer != null && clipVisible && mode.isLetters`，回傳 list 包含 OTP chip 在前：
   ```kotlin
   Candidate(
     text = context.getString(R.string.otp_chip_label, otpOffer.code), // 需 Agent D 加字串，見下
     engineIndex = -1,
     source = CandidateSource.OTP,
     span = 0,
   )
   ```
   注意：若 `R.string.otp_chip_label` 尚未存在（Agent D 未完成），編譯會過不了——**請 Agent B 直接用硬編碼 fallback**：`text = "驗證碼 ${otpOffer.code}"`，不要依賴 R.string。Agent D 完成後再統一換成字串資源也可以，但為了並行，B 用硬編碼。
   原本的 CLIPBOARD chip 照常附在後面。
4. `onCandidate(candidate)`：加一個 branch 在 CLIPBOARD 之前或之後：
   ```kotlin
   if (candidate.source == CandidateSource.OTP) {
       val code = otpOffer?.code ?: return
       commit(code)
       otpOffer = null  // 用過即清，避免重複點
       presenter.publish(...)  // 刷新 UI 隱藏 chip
       return
   }
   ```
5. 確保 `hideClipboard()` 等清除邏輯也把 `otpOffer` 清掉（在現有 `hideClipboard()` 函數裡加 `otpOffer = null`）。

### Agent C — 剪貼簿即時監聽 + 服務串接
**只碰這個文件：**
- `app/src/main/java/com/fskeyboard/ime/FsKeyboardService.kt`

**要改的地方：**
1. 在 `FsKeyboardService` 加 `ClipboardManager` 監聽：
   - `onCreate()` 時取得 `ClipboardManager`，`addPrimaryClipChangedListener { controller.refreshOtp() }`
   - `onDestroy()` 時 `removePrimaryClipChangedListener`
   - 注意：listener callback 在主線程，`controller.refreshOtp()` 也是主線程安全的。
2. 建構 `CandidateController` 時傳入 `otpEnabled = { KeyboardPreferences(this).otpDetectionEnabled() }`。找現有建構 controller 的地方，加這個具名參數。
3. 在 `onStartInput` 相关流程確保 `controller.refreshOtp()` 被呼叫（現有 `controller.onStartInput(restarting)` 裡 `refreshClipboard()` 會被 B 改成含 refreshOtp，但保險起見可在 service 層也呼叫一次）。

### Agent D — 設定頁開關 UI + 字串資源
**只碰這些文件：**
- `app/src/main/java/com/fskeyboard/ime/settings/ImeSettingsActivity.kt`
- `app/src/main/res/layout/settings_page_input.xml`
- `app/src/main/res/values/strings.xml`

**要改的地方：**
1. `strings.xml` 加：
   ```xml
   <string name="otp_switch">自動偵測驗證碼</string>
   <string name="otp_summary">複製簡訊或信箱中的驗證碼後，候選欄會顯示「驗證碼」按鈕，點一下直接填入數字。複製後五分鐘內有效。</string>
   <string name="otp_chip_label">驗證碼 %1$s</string>
   ```
2. `settings_page_input.xml` 在 `rerank_switch` 之後（或 unused_habit 之後）加一個 Switch：
   ```xml
   <Switch android:id="@+id/otp_switch" ... android:text="@string/otp_switch" />
   <TextView ... android:text="@string/otp_summary" />
   ```
3. `ImeSettingsActivity.kt` 的 `initInputPage()` 加：
   ```kotlin
   val otpSwitch = pageInput.findViewById<Switch>(R.id.otp_switch)
   otpSwitch.isChecked = keyboardPreferences.otpDetectionEnabled()
   otpSwitch.setOnCheckedChangeListener { _, checked ->
       keyboardPreferences.setOtpDetectionEnabled(checked)
   }
   ```

## 驗收標準
- `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest` 全過（既有 39 個 lexicon 相關失敗為預存，與本功能無關）
- OtpExtractorTest 全過
- 手動：複製簡訊 → 開鍵盤 → 候選欄出現「驗證碼 123456」→ 點一下只輸入 123456
- 關閉設定開關後不出現 chip
- 複製後超過 5 分鐘 chip 消失

## 注意事項
- 各 agent **只碰自己負責的文件**，不要動別人的文件
- 契約層（OtpCode.kt, OtpExtractor.kt 簽名, CandidateSource.OTP, KeyboardPreferences 的 otp 方法, CandidateController 的 otpOffer/refreshOtp 簽名）已由 main agent 定好，請勿改簽名
- 編譯指令：`JAVA_HOME=/opt/homebrew/opt/openjdk@21 ./gradlew :app:compileDebugKotlin -PbundleChiaKeyLexicon=false -PbundleLingxi=false`

<!-- test automerge pipeline -->
