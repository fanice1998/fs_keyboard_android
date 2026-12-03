# ONNX 重排模型

鍵盤用 `ContextCandidateEncoder` 產生特徵，`OnnxRerankModel.score` 讀 `scores`。這一頁對應 `tools/train-rerank.py`。張量名稱沒有另外發明。

## 契約

來自 `OnnxContract`、`ContextCandidateEncoder`、`OnnxRerankModel`：

| 名稱 | dtype | shape |
| --- | --- | --- |
| `features` | float32 | `[1, N, 64]` |
| `mask` | float32 | `[1, N]` |
| `scores` | float32 | `[1, N]` |

`N` 是這次候選數。程式會餵 2 到 9。分數愈高愈前面。`mask` 在出貨路徑上全是 1；模型把它乘上分數，所以這個輸入是圖的一部分。

64 維，與 `ContextCandidateEncoder` 相同：

| 維度 | 值 |
| --- | --- |
| 0 | 候選在窗口裡的名次 / 9 |
| 1 | `min(候選字數, 16) / 16` |
| 2 | 上文長度 / 20。上文先留最後 20 個 UTF-16 code unit |
| 3 | `min(組字長度, 16) / 16` |
| 4 | 候選裡有沒有字出現在上文末 4 個 code unit |
| 5..63 | `上文 + "\n" + 組字 + "\t" + 候選` 的字元雙字雜湊，寬度 59，再除以 `sqrt(雙字數)` |

雜湊是 Kotlin 的寫法：`(code1 * 131 + code2) and Int.MAX_VALUE`，奇數桶減 1、偶數桶加 1。`String.get` 與 `length` 是 UTF-16 code unit，不是 Unicode scalar。BMP 兩者相同。詞庫裡的增補字元會變成兩個 surrogate，訓練端用 UTF-16LE 對齊。`sqrt` 依 `kotlin.math.sqrt(Float)`：先轉 Double 再開根，再縮回 Float。

`engineIndex` 不是模型輸入。`RerankDecider` 只重排原來的候選物件。同分留著原來的相對順序。

Session 仍是 `OnnxRerankModel` 的設定：一條 intra thread、一條 inter thread、`ALL_OPT`、循序。模型檔本身不設執行緒。

## 架構與大小

逐候選的 MLP，候選之間不互相看：

`scores = mask * (relu(features · W1 + b1) · W2 + b2)`

`W1` 是 64×64，`W2` 是 64×1。兩個矩陣是 INT8，各配一個 scalar scale 與 zero point 0，用 `DequantizeLinear` 還原後做 float `MatMul`。偏置、輸入、輸出維持 float32。opset 13。

權重是 weight-only INT8，不是 activation 也量化。這對應 `MODEL.txt` 的「把權重量化成 INT8，張量名稱不要改」。

本機跑 `tools/train-rerank.py` 產出的檔是 **5182 bytes**。CI 的 `train` job 會再印一次 `model bytes`。兩邊若不同，以該次 CI log 為準。

## 訓練資料

只用倉庫裡已經有的兩份表，也就是 `tools/build-lexicon.sh` 編進 `lexicon.bin` 的輸入：

- `data/lexicon/mcbopomofo.tsv`：讀音、詞、log10 unigram
- `data/lexicon/bigram.tsv`：左詞、右詞、log10 P(右|左)

沒有呼叫 `tools/fetch-corpus.sh`，也沒有讀 `ChiaKeySource.db`。bigram 是用 mcbopomofo 詞表切出來的，跟千秋 unigram 不是同一份詞彙；拿千秋詞來當候選會和 bigram 的詞界對不齊。

一個訓練例：

1. 左詞 `w1` 當上文。`<s>` 留著，表示句首。
2. `w1` 的後繼詞各自的注音讀音當成組字。
3. 同一個讀音底下的同音詞，依 unigram log10 由高到低，同分再依字串排序。這是「頻率順序」，拿來當模型看到的候選順序，也就是 feature 0。
4. 窗口長度 2 到 9。至少 5 個同音詞時，用 SHA-256(`w1`、讀音) 在 5..min(9, 可用數) 裡選一個固定長度。
5. 標籤是窗口裡 bigram log10 最高的那個。沒有 bigram 的候選視為極低分。平手留前面的頻率名次。所以沒有任何 bigram 時，標籤就是頻率第一名。

切分用左詞的 SHA-256 第一個 byte，`mod 10 == 0` 進測試，同一個左詞不會同時出現在訓練和測試。訓練最多 50000 筆、測試最多 8000 筆，排序後等距抽樣。訓練時把「標籤不是頻率第一名」的例重複 3 次；測試不重複。種子 `20261203`，Adam，8 個 epoch，hidden 64。

這套標籤最多只反映 bigram 與 unigram 頻率。它不是真人選詞，也沒有比一個詞更長的上下文。特徵是 59 桶的雜湊，碰撞之後模型看不到原始 bigram 機率。組字在訓練裡是詞表上的完整讀音，不是打到一半的注音。同音詞來自 mcbopomofo，不是千秋當下回傳的那一列。

## 離線指標

定義：top-1 是模型（或對照）選中的候選是否等於上面的 bigram 標籤。頻率基線永遠選 index 0。分歧子集是標籤不是 index 0 的測試列，頻率基線在那裡是 0。bigram oracle 依定義是 100%，因為標籤就是那個 argmax，不是另外量到的準確率。

本機執行 `python3 tools/train-rerank.py` 的測試集（8000 筆，其中 1674 筆分歧，20.93%）：

| 指標 | 值 |
| --- | ---: |
| 頻率基線 top-1 | 79.07% |
| 頻率基線 top-1（只看分歧） | 0.00% |
| float 模型 top-1 | 83.05% |
| float 模型 top-1（只看分歧） | 55.68% |
| INT8 模型 top-1 | 83.06% |
| INT8 模型 top-1（只看分歧） | 55.73% |
| INT8 選到頻率第一名的比例 | 77.70% |
| bigram oracle top-1 | 100%（定義如此） |

CI `train` job 用同一支腳本重跑。上面這張表若和該 job 的 `metrics.md` 不一致，以 CI 那次為準。

## 為什麼 onnx 不進 git

`.gitignore` 本來就排除 `app/src/main/assets/rerank/*.onnx`。權重由腳本決定，不把某一次的二進位檔當來源。

`android.yml` 的 `train` job 訓練、檢查契約、上傳 artifact `rerank-model`。`apk` 與 `rerank-emulator` 在打包前把同一個 artifact 放進 `app/src/main/assets/rerank/model.onnx`，所以 APK 吃到的是該次 CI 產出的檔。本機只跑 Gradle、沒跑腳本時，assets 裡沒有模型；鍵盤本來就會維持原候選順序。

## CI 模擬器計時

階段 0 的 harness 已在 `main`（PR #15），合併 `main` 時跟著進來。`rerank-emulator` 仍只量 `OnnxRerankModel.score`，不跑階段 0 的按鍵計時。

`rerank-emulator` job 對齊那份做法裡的 ONNX 部分：

| 項目 | 值 |
| --- | --- |
| 計時 | `OnnxRerankModel.score` 的牆鐘，含 encoder |
| 窗口 | 5 個候選 |
| 上文 | 空字串 |
| 暖機 | 5 次，不進百分位 |
| 百分位 | nearest-rank，`rank = (percent * n + 99) // 100`，樣本是奈秒 |
| 執行緒 | 生產路徑的 1 thread、`ALL_OPT`、循序 |
| 映像 | `system-images;android-34;aosp_atd;x86_64`，API 34，`pixel_6`，2 cores，`6144M` |
| 模擬器選項 | `-no-window -gpu swiftshader_indirect -no-snapshot -noaudio -no-boot-anim` |
| KVM | `/dev/kvm` 存在就 `chmod 666`，否則 `ANDROID_I_WANT_MY_TCG=yes` |

和階段 0 不同的地方：候選是測試裡固定的 10 組各 5 個字，每組循環，量測 100 次。不是 ChiaKey 按鍵語料，也不量 key-to-first-candidate 或掃表。百分位由 `tools/rerank-summary.py` 從 `files/rerank-timing/samples.tsv` 計算，不從 logcat 算。

這頁不寫模擬器上的 p50/p95。沒有該次 job 的 `rerank-summary.md` 之前，計時是未驗證。有單位的數字要標成：CI 模擬器數據，僅供前後比較。實機效能：未驗證。
