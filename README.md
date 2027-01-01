# 每天的新詞

這個分支由 `.github/workflows/update-lexicon.yml` 每天重新產生，不要手動改。做法寫在 main 的 `docs/new-words.md`。

- `words.tsv`：飛雪鍵盤下載的清單。詞是中文維基百科的條目名稱，以 [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/deed.zh-hant) 提供。我們改成台灣用字、去掉不適合的，再加上注音。
- `days/`：最近 14 天的瀏覽次數，取自[維基媒體的統計](https://dumps.wikimedia.org/other/pageviews/)（CC0）。
