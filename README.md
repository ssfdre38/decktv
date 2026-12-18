# DeckTV

**Ultra-lightweight (~85 KB) native power-user launcher for Google TV & Android TV.**

Zero ads, zero sponsored recommendation rows, zero third-party dependencies, instant cold start, and built directly with the standard Android SDK (`aapt2` + `javac` + `d8` + `apksigner`).

Tested on **onn. 4K Streaming Box (Android TV 14 / API 34)** and compatible with Google TV / Android TV 9+ (`minSdkVersion 28`).

> **[Download the latest APK from Releases](https://github.com/ssfdre38/decktv/releases/latest)** — no compiling required.

---

## Screenshots

| Home Dashboard & Live Telemetry | Slide-Over Quick Settings & Notifications |
|---|---|
| ![DeckTV Home Dashboard](docs/screenshots/home.png) | ![DeckTV Quick Panel & Notifications](docs/screenshots/quick-panel.png) |

| Interactive Remote Button Mapper | Built-In Web Portal (Wallpaper & APK Upload) |
|---|---|
| ![DeckTV Remote Button Mapper](docs/screenshots/remote-mapper.png) | ![DeckTV Built-In Web Portal](docs/screenshots/web-portal.png) |

---

## Features

- **Live Telemetry Dashboard**
  - Clock, date, and device model
  - Auto-refreshing status pills for **Wi-Fi band / local IP / link speed / RSSI**, **RAM usage**, **Internal storage free space**, **System uptime**, and **ADB debugging status**
- **Pinned Favorites + All Apps Grid**
  - Shows both **Android TV (`LEANBACK_LAUNCHER`)** apps and **sideloaded (`LAUNCHER`)** apps with automatic icon-tinted fallback cards for apps without TV banners
  - Hold **OK** (or press **Menu**) on any app to **Pin/Unpin**, **Move Left/Right**, or open **App Info** (*Force Stop / Clear Cache / Permissions*)
  - Quick filter pill (`All` / `User Apps` / `System`)
- **Global Slide-Over Quick Settings & Live Notifications Drawer (`QuickPanelActivity`)**
  - Slides over the right edge of **any running app** without leaving what you're watching
  - Backed by a live Android `NotificationListenerService` (`DeckNotificationService`) — shows real system & app notifications, interactive notification action buttons, tap-to-open, dismiss, and **Clear All**
  - Quick tiles for **Settings**, **Network**, **Apps**, **Storage**, **Remote IR Setup**, **Dev Options**, plus **DeckTV Home**, **Remote Keys**, and **Sys Info**
  - Live notification counter badge (`● Panel (N)`) on the Home screen
- **Interactive Global Remote Button Mapper (`DeckKeyService`)**
  - Accessibility-based global key interceptor (`FLAG_REQUEST_FILTER_KEY_EVENTS`) that works across every app
  - Pre-configured for Google TV / onn. 4K remotes (`Settings/Gear`, `YouTube`, `Netflix`, `Disney+`, `Paramount+`, `Live TV/Guide`, `Profile`, `Star/Magic`)
  - Built-in **`+ Record Any Button`** live key capture & action picker right on the TV — map any non-navigation button to any installed app or system action with **zero rebuilds**
- **Built-In Local Web Portal (`http://<TV_IP>:8088`) — No PC Server, No ADB, No USB Needed:**
  - Toggle **ON/OFF** right from DeckTV's **`Web Portal`** pill (or Quick Panel); protected by a fresh random **4-digit Session PIN** displayed on the TV screen every time you start it.
  - **Custom Background Wallpaper & Theme Uploader:** Upload any `PNG / JPG / WebP` from a phone or PC browser to update DeckTV's background live, tune the glass dimming slider (`15%–90%`), pick an accent color, or reset to default gradient.
  - **Direct Browser APK Sideloader:** Drag & drop any `.apk` (up to 500 MB, streamed in 32 KB chunks with a live progress bar) straight to the TV and immediately launch Android TV's native Package Installer via built-in `ApkFileProvider`. Also manage/re-install/delete uploaded APKs from the browser.
- **System Diagnostics Overlay**
  - Device, Android OS & security patch, build ID, display resolution/DPI, interface/IP/DNS, ADB target (`adb connect <ip>:5555`), memory, storage, and uptime summary

---

## How to Install on Your Own Google TV / Android TV (via ADB)

Everything below is **100% reversible** with no root and no data loss.

### Step 1 — Enable Developer Mode & Debugging on Your TV
1. On your Google TV box, open **Settings → System → About**.
2. Scroll down to **Android TV OS build** and press **OK** **7 times** until it says *"You are now a developer!"*.
3. Go back to **Settings → System → Developer options**.
4. Turn **ON** **USB debugging** *(on some boxes this is labeled **Network debugging** — enabling USB debugging on Chromecast with Google TV / onn. 4K opens ADB over Wi-Fi on port `5555`)*.
5. Find your TV's local IP address under **Settings → Network & Internet → (your Wi-Fi network)** or **Settings → System → About → Status** (for example, `192.168.1.50`).

### Step 2 — Install `adb` (Android Platform Tools) on Your Computer
Pick your OS:

- **Windows (PowerShell):**
  ```powershell
  winget install Google.PlatformTools
  ```
  *(Or download the standalone ZIP from [Android Platform Tools](https://developer.android.com/tools/releases/platform-tools) and extract it.)*

- **macOS (Homebrew):**
  ```bash
  brew install android-platform-tools
  ```

- **Linux (Ubuntu / Debian):**
  ```bash
  sudo apt update && sudo apt install -y android-tools-adb
  ```

### Step 3 — Download the APK
Download **`DeckTV-v1.1.0.apk`** from the [Latest Release](https://github.com/ssfdre38/decktv/releases/latest) into your current folder (or build it yourself — see [Build from Source](#build-from-source)).

### Step 4 — Connect to Your TV & Sideload DeckTV
Replace `<TV_IP>` with your TV's IP address (keep your computer and TV on the same Wi-Fi/LAN):

```bash
adb connect <TV_IP>:5555
```

> **Watch your TV screen!** On the first connection, an **"Allow USB debugging?"** prompt pops up on the TV. Check **"Always allow from this computer"** and select **Allow** with your remote.

Verify the connection shows `device` (not `unauthorized`):
```bash
adb devices
```

Install DeckTV and launch it to preview before switching your default launcher:
```bash
adb install -r DeckTV-v1.1.0.apk
adb shell am start -n com.decktv.launcher/.MainActivity
```

### Step 5 — Enable Live Notifications, Global Remote Mapping & Direct APK Installs
Run these commands once so **Quick Panel** reads real Android notifications, **Remote Keys** intercepts buttons globally across all apps, and the **Web Portal** can launch Android's APK installer without an extra settings prompt:

```bash
# 1. Grant Notification Listener access for the Quick Panel notifications feed
adb shell cmd notification allow_listener com.decktv.launcher/com.decktv.launcher.DeckNotificationService

# 2. Enable global remote shortcut interception (Settings/Gear, YouTube, Netflix, Disney+, etc.)
adb shell settings put secure enabled_accessibility_services com.decktv.launcher/com.decktv.launcher.DeckKeyService
adb shell settings put secure accessibility_enabled 1

# 3. Allow DeckTV's Web Portal to trigger Android's native APK Package Installer
adb shell appops set com.decktv.launcher REQUEST_INSTALL_PACKAGES allow
```

> **Tip:** If you already use another Accessibility service (like Button Mapper or TalkBack), check existing services first with `adb shell settings get secure enabled_accessibility_services` and append `:com.decktv.launcher/com.decktv.launcher.DeckKeyService` separated by a colon.

### Step 6 — Make DeckTV Your Default Home Launcher
Once you've previewed DeckTV and are happy with it, switch the **Home** button to DeckTV:

#### Google TV (onn. 4K, Chromecast with Google TV, Google TV Streamer, Android TV 12–14)
Google TV enforces two stock Home packages (`launcherx` at priority 2 and `setupwraith` at priority 1, which triggers a recovery screen if only `launcherx` is disabled). Disable both for user 0 and set `DeckTV` as the Home activity:
```bash
adb shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
adb shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
adb shell cmd package set-home-activity com.decktv.launcher/.MainActivity
```

#### Classic Android TV (NVIDIA Shield, older Android TV boxes)
If your device uses the classic Android TV launcher (`com.google.android.tvlauncher`) instead of Google TV:
```bash
adb shell pm disable-user --user 0 com.google.android.tvlauncher
adb shell cmd package set-home-activity com.decktv.launcher/.MainActivity
```

Press the **Home** button on your remote — it should snap straight to **DeckTV**.

---

## Reverting to Stock Google TV / Uninstalling

### Revert to Stock Google TV (Instant, Zero Data Loss)
```bash
# Google TV devices
adb shell pm enable com.google.android.tungsten.setupwraith
adb shell pm enable com.google.android.apps.tv.launcherx

# Classic Android TV devices (if applicable)
adb shell pm enable com.google.android.tvlauncher
```

### Full Uninstall (Optional)
Re-enable the stock launcher **first** (above), then remove DeckTV:
```bash
adb uninstall com.decktv.launcher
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

## Troubleshooting

- **`cannot connect to <TV_IP>:5555: actively refused (10061)`**
  - Unlocking Developer options alone doesn't open ADB. Go into **Settings → System → Developer options** and toggle **USB debugging** (or **Network debugging**) **ON**.
  - If your TV uses **Wireless debugging** (random port instead of `5555`), pair first with `adb pair <TV_IP>:<PAIR_PORT> <6_DIGIT_CODE>`, then `adb connect <TV_IP>:<CONNECT_PORT>`.
- **`unauthorized` in `adb devices`**
  - Look at your TV screen and accept the *"Allow USB debugging?"* dialog, then re-run `adb connect <TV_IP>:5555`.
- **Global remote buttons stopped working after force-stopping DeckTV**
  - Android automatically disables an app's Accessibility service if you run `am force-stop`. Re-run the two `settings put secure` commands in [Step 5](#step-5--enable-live-notifications--global-remote-button-mapping) (or re-enable **DeckTV Remote Key Mapper** under TV Accessibility settings).
- **Home button opens a Google TV recovery / setup screen**
  - Make sure `com.google.android.tungsten.setupwraith` is also disabled (see [Step 6](#step-6--make-decktv-your-default-home-launcher)).

---

## Build from Source (Windows PowerShell)

No Gradle download required — builds directly with Android SDK command-line tools in ~3 seconds.

### Prerequisites
- Android SDK (`platforms\android-34` and `build-tools\34.0.0`) at `%LOCALAPPDATA%\Android\Sdk`
- JDK 11+ (`C:\Program Files\Java\jdk-17` or `%JAVA_HOME%`)

### Build & Sign
```powershell
.\build.ps1
```
Produces a signed APK at `build\DeckTV.apk` (auto-generates a local `build\debug.keystore` on first run; gitignored).

---

## Project Structure

```text
├── AndroidManifest.xml
├── build.ps1                                        # Zero-Gradle Android SDK build script
├── docs/screenshots/                                # README screenshots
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
    ├── WebPortalServer.java                         # Embedded streaming HTTP :8088 server & browser portal
    ├── DeckThemeStore.java                          # Custom wallpaper, scrim dimming & accent color storage
    ├── ApkFileProvider.java                         # Zero-dependency ContentProvider for native APK installs
    └── NotificationPanelBridgeActivity.java         # Intent bridge for TOGGLE_NOTIFICATION_HANDLER_PANEL
```

---

## License

[MIT](LICENSE)
