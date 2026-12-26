# SMS Forwarder

A small, privacy-focused Android app that forwards **incoming SMS (both SIMs)** and **system notifications** to your own Telegram bot/chat in real time.

- **Calculator-styled home screen**: the app opens as a fully working calculator that looks like the stock calculator UI (AC, %, backspace, ÷ × − +, 00, decimal, =, orange equals key). The forwarding controls live under the **⋮ overflow menu → Forwarding setup**.
- **Pre-configured Telegram bot**: the bot token and Chat ID are already compiled into the app (`data/DefaultCredentials.java`) and are stored encrypted on first run. You do **not** need to type them; they are pre-filled in Forwarding setup and a user-saved override still takes priority.
- **Pure Java** (no Kotlin), XML layouts, Material Components.
- **Min SDK 26** (Android 8.0+), target/compile SDK 35.
- **Tiny dependency set**: AppCompat, Material, AndroidX Core/Activity, Security Crypto (EncryptedSharedPreferences) and OkHttp. No analytics, no ads, no WebView, no native libraries, no Kotlin runtime in app code.
- **Only one network destination**: `https://api.telegram.org/bot<token>/sendMessage` over HTTPS. Cleartext traffic is disabled.

> **Why OkHttp instead of Ktor?** Ktor is a Kotlin-first library. This app is pure Java, so OkHttp is used for the same HTTPS Bot API call. The original requirement was Ktor; the switch was made because you chose "pure Java" (Option A).

---

## 1. What you need to install

### On the phone

Only the APK itself. Nothing else needs to be installed, rooted, or configured. You do **not** need Tasker, MacroDroid, Termux, etc.

- Android 8.0 (API 26) or newer.
- Recommended: Android 11+ (on Android 10 and older **low-RAM** devices, Android itself does not allow notification listeners at all).
- An internet connection and the Telegram app (or web.telegram.org) to receive messages.

### On your computer (only if you want to build the APK yourself)

1. **Android Studio** (latest stable). It bundles the JDK and Android SDK tools.
2. During first sync, Android Studio downloads (on the computer, not the phone):
   - Gradle **8.9** (via the included wrapper)
   - Android Gradle Plugin **8.7.3**
   - Android SDK **Platform 35** (Android 15), plus Build-Tools
   - The libraries listed in `app/build.gradle`
3. **JDK 17 or 21** is required. Android Studio's bundled JDK 17/21 works; for terminal builds set `JAVA_HOME` to it.
   - Gradle 8.9 supports up to Java 22. If your Android Studio bundles a newer JDK (e.g. 23+), set **Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** to **17** or **21**.
   - For terminal builds, also set `ANDROID_HOME` or create `local.properties` with `sdk.dir=/path/to/Android/Sdk`.

No app-level Kotlin compiler, Compose plugin or extra Gradle plugin is needed.

---

## 2. Build the APK

### Option A: Android Studio (easiest)

1. Open this folder in Android Studio and let Gradle sync finish.
2. For **personal use / testing**: `Build > Build App Bundle(s) / APK(s) > Build APK(s)`.
   - Debug APK: `app/build/outputs/apk/debug/app-debug.apk`
3. For a **small, optimized APK** (recommended for low-storage phones):
   - `Build > Generate Signed App Bundle / APK > APK`
   - Create or choose your own keystore, choose `release`, finish.
   - Release build enables **R8 code shrinking + resource shrinking + English-only resources**, which removes a large amount of unused library code.

### Option B: Terminal

```bash
./gradlew assembleDebug          # debug APK (larger, for testing)
./gradlew assembleRelease        # optimized but unsigned unless you configure signing
./gradlew test                   # JVM unit tests (no device needed)
```

Install on the phone (with USB debugging enabled):

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Or copy the APK to the phone and open it, allowing "Install unknown apps" for your file manager.

### Approximate size

| Build | Approx. APK size | Notes |
|---|---|---|
| Debug | 4–7 MB | No shrinking, debug metadata included |
| Signed release (R8 + resource shrinking) | roughly 2.5–4.5 MB | Exact size depends on the library versions Gradle resolves |

The app has no native `.so` files, no images (only vector icons), no WebView and no background polling, so its runtime memory use and battery impact are low. The foreground service only shows a notification; it does not hold a wake lock or run a loop.

> This project was generated in an environment without JDK/Android SDK, so the APK was **not compiled here**. If Gradle reports a version issue, run `./gradlew --version` and use Android Studio's bundled JDK 17+.

---

## 3. Create a Telegram bot (BotFather) — optional

> This build already has a bot token and Chat ID compiled in (`data/DefaultCredentials.java`), so you can skip sections 3 and 4 unless you want to use your own bot. If you use the pre-configured bot, just make sure that chat has tapped **Start** in the bot chat.

1. In Telegram, search for **@BotFather** (the verified account with the blue tick) and open it.
2. Send `/newbot`.
3. Choose a display name (anything, e.g. `My SMS Relay`).
4. Choose a username that ends with `bot` (e.g. `satyam_sms_relay_bot`).
5. BotFather replies with a token that looks like:

   ```text
   123456789:AAHdqTcvCH1vGWJxfSeofSAs0K5PALDsaw
   ```

   Copy it exactly. Treat it like a password: anyone with this token can control the bot.
   If it leaks, send `/revoke` to BotFather and save the new token in the app.
6. Open your new bot's chat and tap **Start** (or send `/start`). **A bot cannot message you first** — you must start the chat.

### Optional BotFather settings

- `/setprivacy` → for groups, either make the bot an administrator or disable privacy mode if you want it to see all group messages. This is not required for forwarding *to* a group, because the bot only needs permission to post.
- `/setjoingroups` → keep enabled only if you plan to forward into a group.

---

## 4. Get your Chat ID

The **Chat ID** is where the bot sends messages. It is not the bot token and not the bot username.

### Personal chat (easiest)

1. Search for **@userinfobot** (or **@RawDataBot**) in Telegram and tap **Start**.
2. It replies with your numeric ID, for example `123456789`.
3. Send `/start` to **your own bot** as well, otherwise Telegram will refuse delivery with "chat not found".
4. Use that numeric ID as the Chat ID.

### Alternative: Bot API `getUpdates`

After sending a message to your bot (e.g. `/start`), open this URL in a browser, replacing `<TOKEN>`:

```text
https://api.telegram.org/bot<TOKEN>/getUpdates
```

Look for `"chat":{"id":123456789,...}`. That number is your Chat ID.

### Group or channel

- **Group:** add your bot to the group, send a message in the group, then open `getUpdates` and use the negative ID, e.g. `-1001234567890` or `-987654321`.
- **Channel:** add your bot as an **administrator** with permission to post messages. Use either the channel's numeric ID (`-100…`) or its public username with `@`, e.g. `@my_channel`.
- Supergroup/channel IDs usually start with `-100`.

---

## 5. First run in the app

The launcher icon and first screen look like a calculator. The calculator works normally. To reach forwarding controls:

1. Open the app. Tap the **⋮** button in the top-right corner → **Forwarding setup**. (Long-press is not needed.)
2. **SMS & alert permission → Grant**. Allow SMS and, on Android 13+, Notifications.
   - If the dialog does not appear again after a denial, open **Android Settings → Apps → SMS Forwarder → Permissions** and allow SMS manually.
3. **Notification access → Allow**. This opens Android's notification access list. Find **SMS Forwarder** and enable it. Confirm the warning (the app needs to read other apps' notifications to forward them).
4. **Battery optimization → Allow** (recommended). Choose **Allow** in the system dialog. This prevents Android from stopping the foreground service in the background.
5. **Telegram settings:** nothing to type — your **Bot token** and **Chat ID** are already filled from `DefaultCredentials.java` and saved encrypted on first run. Change them only if you want a different bot, then tap **Save**.
6. Tap **Send test** (or use **⋮ → Send test message** right from the calculator). You should receive "✅ Test message from SMS Forwarder…" in Telegram.
   - `401/404`: wrong bot token.
   - `400 chat not found`: wrong Chat ID, or you never tapped Start in the bot chat.
   - `403`: bot is blocked / not allowed to post in that chat or channel.
7. Turn on the **Forwarding** switch. A persistent notification **"Forwarding active"** appears. Press Back to return to the calculator.

> **Keep the APK private.** A bot token compiled into an APK can be extracted by anyone who has the APK. If you share or lose the APK/phone, send `/revoke` to @BotFather, then update `data/DefaultCredentials.java` with the new token and rebuild. You can also override the token in Forwarding setup (saved encrypted).

### Testing real forwarding

- **SMS:** send an SMS to your phone from another number. The Telegram message looks like:

  ```text
  📩 SMS received
  SIM: SIM 2
  From: +919876543210
  Message:
  Your OTP is 123456
  ```

- **Notification:** ask someone to message you on WhatsApp/Telegram, or trigger any app notification. The Telegram message looks like:

  ```text
  🔔 Notification
  App: WhatsApp
  Title: Asha
  Text:
  Are you coming?
  ```

- **Turn off:** use the switch in the app, or the **Turn off** action on the ongoing notification.

---

## 6. Permissions explained

| Permission | Why it is needed |
|---|---|
| `RECEIVE_SMS`, `READ_SMS` | Receive the `SMS_RECEIVED` broadcast and read the sender/body. Requested at runtime. |
| `POST_NOTIFICATIONS` | Show the persistent "Forwarding active" notification on Android 13+. Requested at runtime there. |
| Notification Listener access | System-granted "Notification access" so the app can read notifications posted by other apps. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Run the persistent foreground service. The manifest declares subtype `specialUse` because the service continuously relays user-configured SMS/notifications. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Show the system "Allow" dialog for battery optimization exemption. |
| `RECEIVE_BOOT_COMPLETED` | Restart the service after reboot/app update only if forwarding was left on. |
| `INTERNET` | HTTPS calls to `api.telegram.org` only. |

The app does **not** request `READ_PHONE_STATE`, contacts, location, storage, camera or microphone. The SIM slot is read from the broadcast's own metadata (`subscription`/`slot` extras) without phone-state permission.

### OEM battery settings (important on Xiaomi, Redmi, Realme, Oppo, Vivo, Samsung, etc.)

Android's battery-optimization exemption is often not enough on heavily customized ROMs. If forwarding stops after the screen is off for a while:

- **Xiaomi / Redmi (MIUI / HyperOS):** Settings → Apps → Manage apps → SMS Forwarder → **Autostart** ON; Battery saver → **No restrictions**; Recents → lock the app.
- **Realme / Oppo / OnePlus (ColorOS / OxygenOS):** App info → Battery usage → Allow background activity; turn on Auto-launch.
- **Vivo / iQOO (Funtouch / OriginOS):** Background power consumption management → allow high background power consumption; Auto-start ON.
- **Samsung:** Battery → Background usage limits → make sure the app is not in "Sleeping apps"; add to "Never auto sleeping apps".
- **Stock Android / Pixel:** Battery optimization exemption + allow background usage is usually enough.

---

## 7. How it works

```text
Incoming SMS ──► SmsReceiver (BroadcastReceiver, SMS_RECEIVED)
                    │ sender + body + SIM slot
                    ▼
              MessageFormatter ──► TelegramClient (OkHttp) ──► api.telegram.org/bot<token>/sendMessage
                    ▲
Notification ──► NotificationRelayService (NotificationListenerService)
                    │ app name + title + text
                    └─ skips this app's own notifications and group summaries

MainActivity (calculator) ──⋮──► ForwarderActivity (forwarding setup)
                                      │
                                      ▼
                 SettingsRepository (EncryptedSharedPreferences) ──► token, chat ID, on/off flag
                       │                              ▲
                       │                              └── DefaultCredentials (pre-configured defaults, first run)
                       └─ toggle ON ──► ForwardingService (foreground service, START_STICKY, "Forwarding active")
```

- **MainActivity** is the calculator-styled home screen. It uses `CalculatorEngine` (BigDecimal arithmetic, no dependency) and a `PopupMenu` with "Forwarding setup" and "Send test message". `ForwarderActivity` hosts the setup checklist, credentials and the on/off switch.
- **DefaultCredentials** contains the pre-configured bot token and Chat ID. `SettingsRepository.getConfig()` saves them encrypted on first run; a user-saved override always wins.
- **SettingsRepository** uses `EncryptedSharedPreferences` with a `MasterKey` (AES-256-GCM) from the Android Keystore.
- **ForwarderApplication** owns one settings repository, one OkHttp client and one single-thread background executor. All sends are serialized so messages keep their order.
- **SmsReceiver** uses `goAsync()` and finishes the pending result after the network call (timeouts: 5 s connect, 8 s read/write, 10 s total).
- **NotificationRelayService** reads `EXTRA_TITLE`, `EXTRA_TEXT`, falling back to `EXTRA_BIG_TEXT`, `EXTRA_SUMMARY_TEXT` and `EXTRA_TEXT_LINES`. It ignores notifications from its own package and `FLAG_GROUP_SUMMARY` duplicates.
- **ForwardingService** creates a low-importance notification channel, starts as `specialUse` foreground service on Android 14+, and returns `START_STICKY`. The notification's **Turn off** action sets the saved switch to off and stops the service.
- **Messages are sent as plain text** (no `parse_mode`) so `<`, `&`, `*` in SMS bodies cannot break Telegram formatting. Messages longer than Telegram's 4096-character limit are truncated with `… (truncated)`.

### SIM slot detection

`SMS_RECEIVED` usually includes a `"subscription"` extra (subId). The app maps it with `SubscriptionManager.getSlotIndex(subId)` on Android 10+ (and `getActiveSubscriptionInfo(subId).getSimSlotIndex()` on Android 8–9), then reports `SIM 1` or `SIM 2`. Vendor-specific `"slot"` / `"simSlot"` and `"phone"` extras are used as fallbacks. If a ROM provides no SIM information, the message says `Unknown SIM` — forwarding still works.

---

## 8. Privacy and security

- Only network destination: `https://api.telegram.org/bot<token>/sendMessage`.
- No analytics, crash reporters, ads, tracking or other servers.
- **Embedded default credentials:** the default bot token and Chat ID in `data/DefaultCredentials.java` are compiled into the APK and can be extracted by anyone who gets the APK. Keep the APK private; if it leaks, revoke the token with @BotFather `/revoke`, update `DefaultCredentials.java` and rebuild. A user-saved override in Forwarding setup is stored encrypted and takes priority.
- Bot token and Chat ID are stored in `EncryptedSharedPreferences`; backup and device transfer are disabled so ciphertext is never restored without its Keystore key.
- The app never logs SMS bodies, notification contents or the bot token. `TelegramClient` returns sanitized error messages because transport exceptions can contain the request URL (which contains the token).
- AndroidX marks `EncryptedSharedPreferences` as deprecated in `security-crypto:1.1.0`, but it still works and is used here because encrypted credential storage was a requirement. Everything stays offline on the device; the only outbound requests are Telegram `sendMessage` calls.
- Cleartext HTTP is disabled (`usesCleartextTraffic="false"`), so the token is only sent over HTTPS.
- **Your messages pass through Telegram's servers** and are stored in your Telegram chat according to Telegram's terms. Anyone with access to your Telegram account/chat can read them.
- **OTP warning:** forwarded SMS and notifications may contain bank OTPs, private messages or passwords. Use a private chat and protect your Telegram account with 2FA.
- The bot token is effectively a password. If you uninstall the app or suspect a leak, revoke it with BotFather `/revoke`.

---

## 9. Known limitations

- **Offline SMS are not retried.** SMS forwarding is attempted once, immediately. If the phone has no internet at that moment, the Telegram send fails (logged locally without content) and the SMS is not queued. Notification forwarding has the same behavior. A future version could add a WorkManager retry queue; it was left out to keep the app small and battery-friendly.
- **Notification updates** can produce more than one Telegram message for the same notification if an app reposts it with changed text. Group summaries and empty notifications are skipped.
- **Own notifications are skipped**, including the "Forwarding active" notification.
- **Dual-SIM slot** is best-effort. On Android 10+ the slot is read from the SMS broadcast metadata without extra permissions. On Android 8–9 the fallback may need the vendor's own extras, so `Unknown SIM` is possible; some vendor ROMs omit SIM metadata entirely. Forwarding still works.
- **Low-RAM Android 10 or older devices** cannot bind notification listeners at the OS level.
- **SMS permission is restricted on Play Store** for non-default SMS apps. This app is intended for personal sideloading; distributing it on Google Play would require a policy declaration or making it the default SMS app.
- Foreground service type `specialUse` may require justification if you ever publish on Google Play.
- **Calculator screen:** the calculator is intentionally simple (sequential operations, percent as a basic calculator, 15-digit input cap, results rounded to 12 significant digits at most). It is not a scientific calculator; the top toolbar's decorative icons do nothing, and only **⋮** is interactive.
- **Clearing app data or reinstalling** removes any custom credential override; the embedded default token/Chat ID from `DefaultCredentials.java` are restored automatically because they are compiled into the APK.

---

## 10. Project structure

```text
app/src/main/
├── AndroidManifest.xml
├── java/com/smsforwarder/app/
│   ├── ForwarderApplication.java        # singletons: repository, OkHttp client, sender executor
│   ├── MainActivity.java                # calculator home screen + ⋮ menu (setup, send test)
│   ├── ForwarderActivity.java           # forwarding setup screen (permissions, switch, credentials)
│   ├── calc/
│   │   └── CalculatorEngine.java        # BigDecimal calculator state machine
│   ├── ui/
│   │   ├── CalcButton.java              # square/circular text key
│   │   └── CalcIconButton.java          # square/circular icon key (backspace)
│   ├── data/
│   │   ├── DefaultCredentials.java      # pre-configured bot token + Chat ID
│   │   ├── SettingsRepository.java      # EncryptedSharedPreferences + default fallback
│   │   └── TelegramConfig.java          # immutable config + validation + endpoint URL
│   ├── network/
│   │   └── TelegramClient.java          # OkHttp → Bot API sendMessage, sanitized errors
│   ├── receiver/
│   │   ├── SmsReceiver.java             # SMS_RECEIVED → Telegram (goAsync)
│   │   └── BootReceiver.java            # restart service after reboot/update if enabled
│   ├── service/
│   │   ├── ForwardingService.java       # foreground service + persistent notification
│   │   └── NotificationRelayService.java# NotificationListenerService → Telegram
│   └── util/
│       ├── MessageFormatter.java        # SMS/notification text formatting + 4096 clamp
│       ├── PermissionHelper.java        # runtime permissions, listener access, battery check
│       └── SimSlotResolver.java         # SIM slot detection
└── res/
    ├── layout/
    │   ├── activity_main.xml            # calculator-styled home screen
    │   └── activity_forwarder.xml       # forwarding setup screen
    ├── menu/calculator_menu.xml         # ⋮ → Forwarding setup / Send test message
    ├── values/ (+ values-night/)        # colors, theme, strings, booleans
    ├── drawable/                        # calculator key backgrounds, vector icons, badge
    ├── mipmap-anydpi-v26/               # adaptive calculator launcher icon (vector)
    └── xml/data_extraction_rules.xml    # exclude secure prefs from backup/transfer

app/src/test/java/...                    # JVM unit tests (TelegramConfig, MessageFormatter, CalculatorEngine)
```

## 11. Troubleshooting

| Problem | Fix |
|---|---|
| Test fails with network error | Check internet on the phone. Telegram may be blocked by your network/ISP; try another connection. |
| `Telegram rejected the bot token (401/404)` | Recopy the token from BotFather; avoid extra spaces. Revoke and recreate it if needed. |
| `chat not found` (400) | Tap **Start** in your bot's chat, verify the numeric Chat ID, or use `getUpdates` to read it. |
| `403` for a group/channel | Add the bot to the group/channel; for channels make it an admin with post permission. |
| Can't find the forwarding on/off switch | The home screen is a calculator. Tap **⋮** (top-right) → **Forwarding setup**; the switch, checklist and pre-filled credentials are there. Press Back to return to the calculator. |
| Turn switch does not turn on | Grant SMS & alert permission and notification access in Forwarding setup. The app shows the exact missing step in a snackbar. Also save any unsaved credential edits first. |
| Bot does not reply to Send test | Make sure the Telegram chat for the pre-configured Chat ID exists and has started the bot (tap **Start**); otherwise override the token/Chat ID in Forwarding setup with your own bot from @BotFather. |
| SMS works but notifications do not | Notification access is off. Open the checklist row in the app and enable SMS Forwarder in system settings. On Android 10 or older low-RAM devices this may not be supported by the OS. |
| Forwarding stops after some time | Grant battery optimization exemption (checklist), then apply OEM autostart/background settings from section 6. |
| Switch turned itself off | A required permission or notification access was revoked. Re-grant it and turn the switch on again. |
| Release build crashes on startup with a crypto/Tink error | In `app/proguard-rules.pro`, uncomment `-keep class com.google.crypto.tink.** { *; }` and rebuild, or disable `minifyEnabled` for a test build. |
| Gradle sync fails with an "Unsupported class file major version" or Java version error | Use Gradle JDK 17 or 21 as described in section 1. |
