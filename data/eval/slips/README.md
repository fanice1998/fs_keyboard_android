# 按錯鍵評測

`tools/make-slip-eval.py` 產生（固定 seed），不是手寫。每行是 `前文|想打的句子|實際按的鍵`。第三欄是一整串按鍵，不分音節，因為按錯之後怎麼分音節也是鍵盤要猜的。全部不打聲調，跟多數人在手機上打字一樣。

| 檔案 | 每句的錯 |
|---|---|
| `neighbour.txt` | 一個鍵按到隔壁，也可能按到聲調鍵 |
| `several.txt` | 一半的音節各有一個鍵按到隔壁，最少兩個 |
| `missing.txt` | 少按一個鍵 |
| `extra.txt` | 旁邊多按到一個鍵 |
| `order.txt` | 同一個音節裡兩個鍵的順序反了 |
| `tone.txt` | 多按一個聲調，而且多半是錯的聲調 |

句子取自 `data/eval/bopomola/`（CC0），授權見該資料夾的 README。

`typo/` 是較早的題目：每句只錯一個鍵、錯完仍是合法音節，並分好音節。

重新產生：`python3 -I tools/make-slip-eval.py`。`AccuracyTest` 會跑這些檔，見 `docs/perf/selection-baseline.md`。
