# 飛雪（fs_model）

飛雪是我們自己的選字模型：靈犀包加上 BopoMola v1.0.0 的通語模型和補詞合成。

這一頁講的是給舊引擎用的組法，切換到新引擎後會和舊引擎一起拿掉。新引擎用的是同一份資料，已經放在 release `feixue-data-1`，見 [feixue.md](feixue.md)。

## 怎麼建

```bash
tools/fetch-bopomola.sh                       # 下載到 data/bopomola（git 不追蹤）
./gradlew assembleDebug -PbundleFsModel=true  # 需要 data/lingxi 的靈犀包
```

`buildFsModel` 在 `app/build/generated/fs_model/` 寫出 `lexicon.bin`、`lm.bin` 和 `lexicon.merged`（補詞用的旗標位元），`copyLingxiPack` 用它們取代靈犀包的檔案。有 ChiaKey 詞庫時，ChiaKey 合併改從飛雪的詞庫開始，並沿用同一個補詞旗標位元。原本的 `data/lingxi` 不會被改。APK 裡的路徑仍是 `lingxi/`，執行時的載入程式沒有改。

## 合了什麼

- **語言模型**：BopoMola 的通語二元模型（`bigram.sjlm`，release `sj-lm-7-9.7m`）和靈犀的 `lm.bin` 各佔一半混合。兩邊的詞表合併；每個機率是 `0.5 × BopoMola + 0.5 × 靈犀`，BopoMola 的二元機率用它自己的折扣 `(count − D) / total`，`</s>` 不收。結果約 46 萬詞、1,770 萬組二元，檔案 52 MB 變 80 MB。
- **詞庫補詞**：`overlay-add.tsv`、`sandhi-add.tsv`、`names-add.tsv`。已經有的（字、讀音）不重複加。混合後語言模型認得的詞像一般詞一樣進搜尋（先驗 1，字已有別的讀音時 0.2）；其他的當罕用補位詞，先驗取 BopoMola 自己的分數。詞庫 8.8 MB 變 20.3 MB。
- **不收**：標籤 `萌典補詞`（教育部《重編國語辭典修訂本》詞目，CC BY-ND 3.0 臺灣，不能改作）和 `colloq`（同一本辭典決定的疊字讀音）。

## 量測（data/eval/bopomola，804 句）

| 設定 | 統計順序首選 | 模型重排首選 |
|---|---|---|
| 靈犀原包 | 599 | 642 |
| 飛雪 | 618 | 647 |

統計順序每鍵 p50 約 5 ms 變 6 ms（同一台機器）。

## 授權

- `bigram.sjlm`、`overlay-add.tsv`、`names-add.tsv`：CC BY-SA 4.0（署名：Wikipedia 與 Wiktionary 貢獻者、CC-CEDICT 貢獻者、name-suggestion-index、政府資料開放授權條款第 1 版的各提供機關；完整清單見 BopoMola 的 `LICENSES/data.md`）。
- `sandhi-add.tsv`：MIT（小麥注音的衍生）。
- 把這些資料合進來的 APK 是改作物，可以散布，也可以商用，條件是資料部分以 CC BY-SA 4.0 分享，並附上來源標示。標示全文在 release `feixue-data-1` 的 `NOTICE.txt`。
