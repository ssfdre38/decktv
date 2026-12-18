# DeckTV

**Ultra-lightweight (~68 KB) native power-user launcher for Google TV & Android TV.**

Zero ads, zero recommendations spam, zero third-party dependencies, instant cold start, and built directly with the standard Android SDK (`aapt2` + `javac` + `d8` + `apksigner` — compiles in ~3 seconds).

Tested on **onn. 4K Streaming Box (Android TV 14 / API 34)** and compatible with Android TV 9+ (`minSdkVersion 28`).

---

## Features

- **Live Telemetry Dashboard**
  - Clock, date, and device model
  - Auto-refreshing status cards for **Wi-Fi band / local IP / link speed / RSSI**, **RAM usage**, **Internal storage free space**, **System uptime**, and **ADB debugging status**
- **Pinned Favorites + All Apps Grid**
  - Displays both **Android TV (`LEANBACK_LAUNCHER`)** apps and **sideloaded (`LAUNCHER`)** apps with automatic icon-tinted fallback cards for apps without TV banners
  - Hold **OK** (or press **Menu**) on any app to **Pin/Unpin**, **Move Left/Right**, or open **App Info** (*Force Stop / Clear Cache / Permissions*)
  - Quick filter pill (`All` / `User Apps` / `System`)
- **Global Slide-Over Quick Settings & Notifications Drawer (`QuickPanelActivity`)**
  - Slides over the right edge of **any running app** without leaving your video/app
  - Backed by a live `NotificationListenerService` (`DeckNotificationService`) — displays real Android system & app notifications, interactive notification action buttons, tap-to-open, dismiss, and Clear All
  - Quick tiles for **Settings**, **Network**, **Apps**, **Storage**, **Remote IR Setup**, **Dev Options**, plus **DeckTV Home**, **Remote Keys**, and **Sys Info**
  - Live notification count badge (`● Panel (N)`) on the Home screen
- **Interactive Global Remote Button Mapper (`DeckKeyService`)**
  - Accessibility-based global key interceptor (`FLAG_REQUEST_FILTER_KEY_EVENTS`) that works across all apps
  - Pre-configured for Google TV / onn. 4K remotes (`Settings/Gear`, `YouTube`, `Netflix`, `Disney+`, `Paramount+`, `Live TV/Guide`, `Profile`, `Star/Magic`)
  - Built-in **`+ Record Any Button`** live key capture & action picker right on the TV — customize any non-navigation button to any installed app or system action with **zero rebuilds**
- **System Diagnostics Overlay**
  - Full device, OS/security patch, build ID, display metrics, interface/IP/DNS, ADB target (`adb connect <ip>:5555`), memory, storage, and uptime summary

---

## Project Structure

```text
├── AndroidManifest.xml
├── build.ps1                                        # Zero-Gradle 3-second Android SDK build script
├── res/
│   ├── drawable-xhdpi/                              # TV banner (320x180) & launcher icon (192x192)
│   ├── values/                                      # Dark TV & translucent Quick Panel themes
│   └── xml/deck_key_service_config.xml              # Accessibility key-filter config
└── src/com/decktv/launcher/
    ├── MainActivity.java                            # Dashboard UI, focus engine, modals, Remote Keys UI
    ├── QuickPanelActivity.java                      # Translucent right-edge Quick Settings & Notifications drawer
    ├── DeckKeyService.java                          # Global AccessibilityService remote key interceptor & recorder
    ├── DeckNotificationService.java                 # Live Android NotificationListenerService
    ├── ButtonMapStore.java                          # Remote button mapping store & action executor
    ├── AppRepository.java                           # Leanback + sideloaded app loader & favorites persistence
    ├── TelemetryCollector.java                      # Network, RAM, storage, uptime & ADB telemetry
    ├── UiFactory.java                               # Programmatic dark-glass drawables & focus animations
    └── NotificationPanelBridgeActivity.java         # Intent bridge for TOGGLE_NOTIFICATION_HANDLER_PANEL
```

---

## Build (Windows PowerShell)

### Prerequisites
- Android SDK (`platforms\android-34` and `build-tools\34.0.0`) in `%LOCALAPPDATA%\Android\Sdk`
- JDK 11+ (uses `C:\Program Files\Java\jdk-17` or `%JAVA_HOME%`)
- `adb` (Android Platform Tools)

### Compile & Sign
```powershell
.\build.ps1
```
Outputs a signed APK at `build\DeckTV.apk` (generates a local `build\debug.keystore` on first run; never committed).

---

## Install & Setup via ADB

### 1. Connect & Sideload
```powershell
adb connect <TV_IP>:5555
adb install -r build\DeckTV.apk
adb shell am start -n com.decktv.launcher/.MainActivity
```

### 2. Enable Global Remote Shortcuts & Live Notifications
```powershell
# Allow live Android notifications in Quick Panel
adb shell cmd notification allow_listener com.decktv.launcher/com.decktv.launcher.DeckNotificationService

# Enable global remote button remapping across all apps
adb shell settings put secure enabled_accessibility_services com.decktv.launcher/com.decktv.launcher.DeckKeyService
adb shell settings put secure accessibility_enabled 1
```
*(Note: `am force-stop com.decktv.launcher` will automatically disable the Accessibility service on Android — if you ever force-stop the app, re-run the two `settings put` lines above or re-enable **DeckTV Remote Key Mapper** in TV Accessibility settings.)*

### 3. Set as Default Home Launcher (Google TV / Android TV 14)
Google TV enforces two stock launcher packages (`launcherx` at priority 2 and `setupwraith` at priority 1). Disable both for user 0 and set `DeckTV` as the Home activity:
```powershell
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell cmd package set-home-activity com.decktv.launcher/.MainActivity
```

### Revert Back to Stock Google TV Anytime (Zero Data Loss)
```powershell
adb shell "pm enable com.google.android.tungsten.setupwraith; pm enable com.google.android.apps.tv.launcherx"
```

---

## Remote Controls

| Button | Action |
|---|---|
| **OK / Select** | Launch app / open notification |
| **Hold OK** or **Menu** | App Options (Pin, Reorder, App Info) or Notification Actions / Dismiss |
| **Settings / Gear** | Toggle slide-over **Quick Settings & Notifications** drawer over any app |
| **Back** | Close modal/drawer, or jump back to top on Home screen |
| **YouTube / Netflix / Disney+ / Paramount+ / Guide / Profile / Star** | Customizable globally via **Remote Keys → + Record Any Button** |

---

## License

[MIT](LICENSE)
