# 會動的主題

一般主題是一組選項，由鍵盤照著畫。會動的主題（程式裡叫 scene）自己畫整個鍵盤：背景、按鍵、候選字，還有按下去的動畫和聲音。鍵的位置、打出什麼字、小提示、震動仍然由鍵盤負責，所以打字的行為每一套都一樣。

這個專案只有介面，沒有任何一套 scene。沒有的時候，設定裡也不會出現「會動的主題」。

## 怎麼加進去

```bash
./gradlew :app:assembleDebug -PextraScenes=../我的主題
```

那個資料夾和 App 一起編譯：

| 資料夾 | 內容 |
|---|---|
| `kotlin/` | 程式。一定要有 `com.fskeyboard.ime.scene.ExtraScenes`，是實作 `SceneShelf` 的 `object` |
| `res/` | 名稱等文字，三個資料夾都要有：`values/`、`values-zh-rTW/`、`values-zh/` |
| `assets/` | 字型等檔案 |
| `test/` | 測試，和 App 的測試一起跑 |

同一個資料夾也可以放鍵盤寵物，見 `docs/pets.md`；要賣的話見 `docs/shop.md`。

## 一套 scene 要做什麼

- `KeyboardScene`：代號、名稱，和 `apply`。`apply` 用 `sceneSpec` 給一組顏色，讓 scene 沒有畫的地方（表情、手寫、語音、選單）配得起來。別人的 App 沒有這套 scene 時，整個鍵盤就用這組顏色。
- `looks`：同一套有好幾種顏色時才需要。每種顏色是一個 `KeyboardScene`，代號各自不同；設定裡只佔一格，選了以後下面會出現顏色。
- `ScenePainter`：每一格怎麼畫。長度都是 dp，原點在整個鍵盤的左上角。

`SceneHost` 管時間。有鍵按下去才開始一格一格畫，`step` 回傳 `false` 而且每個鍵都彈回來以後就停，停著的時候不耗電。所以 `step` 一定要有停下來的時候。

手機關掉動畫時 `stage.moving` 是 `false`，這時不要讓東西移動，只留按鍵的反應。

直向、橫向、英文、符號、數字、手寫、表情和語音都用同一個 `ScenePainter`。橫向時候選字在兩邊按鍵中間，`stage.barHeight` 是 0。
