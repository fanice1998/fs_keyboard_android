# 當機紀錄

當機時，手機上會留下最後一次的紀錄。沒有東西會自動傳出去，使用者按「回報問題」時才問要不要附上。

| 檔案（在 App 自己的 `files/`） | 哪些版本有 | 內容 |
|---|---|---|
| `crash/last-crash-summary.txt` | 全部 | 時間、飛雪的版本、錯誤種類、程式位置 |
| `crash/last-crash.txt` | 只有測試版 | 完整的紀錄，例外訊息可能帶到打過的字 |

信裡只放第一個。「清除學過的內容」勾「紀錄」時，兩個都會刪掉。

## 讀正式版的紀錄

正式版的程式名稱會被 R8 改短，紀錄會像 `at a.b.c(r8-map-id-00f1e9f:12)`。要用那一版的對照表換回來：

1. 看紀錄第一行的版本，找到那一版的 `.aab`。每次發版都有，在 GitHub Releases。
2. 從裡面拿出對照表。檔案開頭的 `pg_map_id` 要和 `r8-map-id-` 後面的字一樣。
3. 用 Android SDK 的 `retrace` 換回原本的名稱和行數。

```bash
unzip -p FsKeyboard-v0.1.400.aab BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map > proguard.map
"$ANDROID_HOME"/cmdline-tools/latest/bin/retrace proguard.map crash.txt
```

沒有留下 `.aab` 的版本就換不回來，所以在別的地方打包正式版時，也要把 `.aab` 或 `mapping.txt` 收好。
