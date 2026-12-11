# 打錯讀音評測（第 3 層）

`typo.txt` 由 `tools/make-typo-eval.py` 產生（固定 seed），不是手寫。格式同 `data/eval/bopomola/`：`前文|想打的句子|實際打出的讀音`。

做法：從 `data/eval/bopomola/` 各檔挑音節數 ≥ 4 的句子，隨機選一個音節，依直式注音鍵盤（同 `ZhuyinLayout` 與交錯）把其中一個鍵換成鄰鍵，換出來仍是合法音節（`assets/zhuyin/syllables.tsv`）才保留。句子來源檔的授權見 `data/eval/bopomola/README.md`（CC0）；沒有用 CC BY-SA 或 CC BY-ND 的檔。

重新產生：`python3 -I tools/make-typo-eval.py`。

`SelectionBenchmarkTest` 會跑這個檔，兩種模式各跑「不傳」與「傳入鄰鍵替代讀音」。CI 上開啟後的整句首選數不能比關閉時少。要把數字釘成基準，在這個資料夾放 `baseline.tsv`（格式同 `../bopomola/baseline.tsv`，模式名可用 `stat-alt`、`model-alt`），測試就會擋退步。
