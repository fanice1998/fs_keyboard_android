# 介面文字和語言

人會讀到的文字都在 `app/src/main/res/values*/strings.xml`，程式裡只寫 `R.string.名稱`。

| 資料夾 | 內容 | 誰會看到 |
|---|---|---|
| `values/` | 英文 | 手機語言沒有翻譯的人 |
| `values-zh-rTW/` | 繁體中文 | 手機是中文的人，香港、澳門和簡體中文也是 |

Android 不會自動把繁體給簡體手機用，所以建置時 `chineseForAll` 會把同一份檔案再放進 `values-zh`。以後有簡體翻譯時，拿掉這個工作。

## 新增一段文字

1. 在 `values/strings.xml` 寫英文，在其他每個語言的檔案寫翻譯。
2. 會變的部分用 `%1$s`、`%1$d`，不要在程式裡把兩段字接起來。每種語言的語序不同。
3. 數量用 `<plurals>`。英文要 `one` 和 `other`，中文只要 `other`。
4. 並列的項目用 `list_separator` 和 `summary_separator` 接，中文是「、」和「，」，英文是逗號。
5. 品牌名稱等每種語言都一樣的字，加上 `translatable="false"`，而且只放在 `values/`。
6. 名稱叫 `key_…` 的字畫在按鍵上，要短。

## 新增一種語言，以日文為例

1. 把 `values/strings.xml` 複製成 `values-ja/strings.xml`，翻譯每一句，拿掉 `translatable="false"` 的幾行，`language_tag` 寫 `ja`。複數要寫那個語言用到的每一種。
2. 在 `values/strings.xml` 加 `language_ja`，寫這個語言自己的名字「日本語」。
3. 在 `AppLanguage` 加一行。設定的「介面語言」頁就會多一個選項。
4. 在 `res/xml/locales_config.xml` 加一行，Android 13 以上的系統設定也會列出來。

少翻一句、多一句、`%1$s` 對不上，或漏了第 3、4 步，`TranslationTest` 會失敗。

阿拉伯文這類從右到左的語言還沒看過畫面，加之前要先檢查。

## 自動檢查

- `InterfaceTextTest`：程式裡出現新的中文字，或直接把文字交給畫面，就會失敗。不是介面的字（詞庫、辨認驗證碼的詞、筆勢紀錄）列在測試開頭，附上理由。
- `TranslationTest`：每種語言的文字齊全，數字和名稱的位置一致。
- `LongTextTest`：把英文的字拉長四成，再看每個設定頁有沒有被切掉、超出畫面或從字中間斷開。
- `InterfaceLanguageTest`：哪種手機語言看到哪種文字，以及換語言。

## 怎麼決定用哪種語言

設定的「介面語言」可以選「跟手機一樣」或指定一種，設定頁和鍵盤一起換，打字的語言不變。Android 13 以上由系統記住，和系統設定裡這個 App 的語言是同一個設定。更舊的手機由 `KeyboardPreferences` 記住，`InterfaceLanguage` 把它套到設定頁和鍵盤。
