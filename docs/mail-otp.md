# 從 Gmail 通知讀驗證碼

設定 > 快捷輸入 > 從 Gmail 通知直接填入。預設關閉。

`otp/MailOtpListener.kt` 是通知監聽服務，只看 `com.google.android.gm` 的通知，`otp/MailOtp.kt` 從主旨和信的開頭找驗證碼。只有驗證碼留在記憶體，五分鐘後忘掉，不寫檔、不寫進紀錄、不送出去。

## Android 15 以後要多一步

系統把通知標成有驗證碼時，一般 App 只會收到「內容已隱藏」。AOSP 的 `NotificationManagerService.isAppTrustedNotificationListenerService` 在這幾種情況才給完整內容：

- App 有 `RECEIVE_SENSITIVE_NOTIFICATIONS` 權限（`signature|role`，一般 App 拿不到）
- App 是平台簽章
- App 的 appop `RECEIVE_SENSITIVE_NOTIFICATIONS` 是 allow，預設是 ignore
- App 和配對裝置有關聯

第三種可以用 shell 身分（adb 或 Shizuku 的 rish）打開：

```sh
cmd appops set --user 0 com.fskeyboard.ime RECEIVE_SENSITIVE_NOTIFICATIONS allow
cmd notification allow_listener com.fskeyboard.ime/com.fskeyboard.ime.otp.MailOtpListener
```

上面是正式版的套件名稱。debug 版（自用的 APK）把斜線前的 `com.fskeyboard.ime` 換成 `com.fskeyboard.ime.debug`，斜線後的類別名稱不變。

順序不能反過來：系統在監聽服務連上時才檢查 appop。第二行也會打開通知存取，和在系統設定裡允許一樣。

收回：

```sh
cmd notification disallow_listener com.fskeyboard.ime/com.fskeyboard.ime.otp.MailOtpListener
cmd appops set --user 0 com.fskeyboard.ime RECEIVE_SENSITIVE_NOTIFICATIONS default
```

appop 存在系統裡，重新開機和更新 App 後應該還在，解除安裝或「重設應用程式偏好設定」會清掉。這是照 AOSP 推論的，還沒在 Samsung 手機上試過。

## 讀不到的時候

- 信在「促銷內容」這類分頁時，Gmail 預設不發通知。
- 通知只有信的開頭，驗證碼寫在很後面就看不到。
- 主旨和開頭沒有「驗證碼」「code」這類字時不會猜。
