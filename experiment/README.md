# 實驗：不用 ONNX Runtime 跑飛雪的兩個模型

只用來量，不會併進 main，App 不用這裡的任何東西。

- `nn/`：三個小程式，讀同一份輸入，用 RTen、tract、或自己寫的引擎算分數，再和 ONNX Runtime 比。
- `inputs/`：從 `data/eval` 的公開句子抽出來的模型輸入。
- `py/`：轉檔，和用 ONNX Runtime、MNN、ExecuTorch 跑同一份輸入。
- `.github/workflows/experiment-nn.yml`：推到這個分支時在 arm64 機器上跑一次，結果在執行的摘要頁。
