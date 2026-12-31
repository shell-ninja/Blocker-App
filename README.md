<p align="center">
  <img src="assets/prachir.png" alt="Prachir icon" width="120" />
</p>

# Prachir `1.0.8.0`

> **Current Version:** `1.0.8.0` | **Platform:** Android 8.0+ (API 26+) | **Architecture:** Pure Kotlin + Jetpack Compose + C++ JNI | **License:** Open Source

A privacy-focused, zero-telemetry Android distraction and content blocker built with Pure Kotlin, Jetpack Compose, a native C++ matching engine, and Android Accessibility Services.

> [!CAUTION]
> **Test in Debug Mode Before Installing Release (`Prachir-release-1.0.8.0.apk`)**  
> Release mode enforces **strict, non-bypassable OS & Accessibility tamper locks** designed for serious self-control and accountability:
> - **Delayed Unlocks:** Weakening protection, removing custom rules, or disabling debugging locks enforces a **24-hour** monotonic unlock countdown and a strict **40-word** paste-proof typing challenge.
> - **Escalating 4-Stage Accessibility Tamper Penalty:** Attempting to force-stop or toggle Accessibility triggers an immediate screen lock + **15-minute Full System Settings Lock**; repeated strikes issue **3 warnings** and escalate to **Stage 4 (15-minute phone lockout + 1-hour Zero-System-App Total Focus Mode)**.
> - Always test your blocklists, allowed apps, and focus workflows on **`Prachir-debug-1.0.8.0.apk`** first — Debug keeps full tamper strictness enabled with accelerated **5-second** unlock timers, **10-word** challenges, and **1-minute** penalty durations so you can test safely before switching to Release.

> [!WARNING]
> **Open-Source Transparency, Play Protect & Security Scanners**  
> Blocker is **100% open source** (`source/android/`) and operates strictly **on-device with zero telemetry, zero remote servers, and zero data collection**. Because the app declares Android `AccessibilityService` and `DeviceAdminReceiver` capabilities strictly to block adult content, reels, and self-tampering offline, Play Protect or heuristic AV engines (such as VirusTotal heuristic scanners) may display generic PUA/accessibility warnings on sideloaded builds. You can audit every line of Kotlin, C++, and Gradle configuration in this repository or compile APKs directly from source.  
> - **If Play Protect prompts during install:** Tap **"More details"** -> **"Install anyway"** (or temporarily toggle off **"Scan apps with Play Protect"** in Google Play Store -> Profile -> Play Protect -> Settings, install Blocker, and re-enable it afterward).

---

Blocker runs entirely on-device: no remote DNS, no tracking servers, no telemetry, and no account required. It blocks distracting websites, full-screen short-form video players (YouTube Shorts, Instagram Reels, Facebook Reels), and adult domains across browsers and apps.

---

## Security & VirusTotal Analysis

- **Scanned Artifact:** `Prachir-release-1.0.8.0.apk` (`6.92 MB`, `com.blocker` v1.0.8.0, signed with dedicated release keystore)
- **Detection Ratio:** **0 / 68** (`No security vendors flagged this file as malicious`; `74` total engines evaluated)
- **Analysis Date:** `2026-12-31 03:25:29 UTC` — [View Full VirusTotal Report](https://www.virustotal.com/gui/file/67ba82146392e5c27c696f1a8d5bfc833bde2a641c97bc3daacdd9afd5e86a15?nocache=1)
- **SHA-256 Checksum:** `67ba82146392e5c27c696f1a8d5bfc833bde2a641c97bc3daacdd9afd5e86a15`

| Category | Engines | Notes |
| --- | ---: | --- |
| **Undetected (Clean)** | **68** | Flagged clean by all 68 supporting scanners (including AhnLab-V3, BitDefender, Avast, ClamAV, CrowdStrike Falcon) |
| **Malicious** | **0** | Zero malicious detections |
| **Suspicious** | **0** | Zero heuristic/suspicious detections |
| **Timeout / Failure** | **0** | Zero scanner errors |
| **Unable to process file type** | **6** | Non-APK / unsupported scanners (`AliCloud`, `Arctic Wolf`, `DeepInstinct`, `Palo Alto Networks`, `SecureAge`, `Trapmine`) |

<p align="center">
  <img src="assets/virustotal-stats-chart.png" alt="VirusTotal Security Analysis Chart for Prachir 1.0.8.0" width="840" />
</p>

<details>
<summary>View VirusTotal Report Screenshot</summary>
<br/>
<p align="center">
  <img src="assets/virustotal-scan.png" alt="VirusTotal 0/68 Detection Report Screenshot" width="840" />
</p>
</details>

### Verify Checksum Locally
```bash
sha256sum Prachir-release-1.0.8.0.apk
# Expected: 67ba82146392e5c27c696f1a8d5bfc833bde2a641c97bc3daacdd9afd5e86a15
```

---

## Release Notes

For full release notes, changelogs, and version history, see [`RELEASE_NOTES.md`](RELEASE_NOTES.md).

---

## Core Features

- **Pomodoro Study Mode (Full Phone Lockdown):** Seamlessly integrated into the Focus page with a segmented switcher.
  - **Customizable Cycles:** Set study focus intervals (15m to 180m), rest breaks (3m to 15m), and session rounds (1 to 6).
  - **Aggressive Phone Lockdown:** All apps, home launcher, settings, and navigation are blocked during study sessions, returning directly to the running study timer within milliseconds.
  - **Quick Settings & Status Bar Shield:** Automatically collapses notification shade pulls via public Android Accessibility `GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE` (API 31+), preventing unauthorized toggling of Wi-Fi, mobile data, or airplane mode.
  - **Complete Silencing & Do Not Disturb:** Automatically activates Do Not Disturb (`INTERRUPTION_FILTER_NONE`) and zeroes ringtone, media, notification, and system volume streams, cleanly restoring prior volumes upon completion.
  - **Interactive Wi-Fi Controls:** Monitor Wi-Fi status and toggle network connectivity on demand directly within Blocker without breaking lockdown.
  - **Display Standby Friendly:** Safely turn off the screen using the physical power button; unlocking returns straight to the active timer.
  - **Emergency Safeguard:** Dialer and emergency telecom services are explicitly whitelisted for critical safety.
- **Anti-Tamper & Clock Manipulation Defense:**
  - **Date & Time Tamper Shield:** Dual-layer protection (instant window interception + continuous screen text scanner) prevents users from manipulating device date/time in Android Settings to prematurely expire delayed unlock timers.
  - **System Settings Guard:** Strictly blocks access to Developer Options, Device Administrator settings, and App Info / Force Stop / Uninstall screens.
  - **Debugging Lockdown:** Automatically detects and disables USB and Wireless debugging if enabled.
- **Hardened Content & Distraction Shields:**
  - **URL User-Info Domain Spoofing Defense:** Hardened domain extraction parser (`hostOf`) strips user credentials (`user@host`) and decodes percent-encoded characters, eliminating bypasses like `https://safe.org@blocked-domain.com`.
  - **Granular Distraction Shields:** Independent toggles for YouTube Shorts, Instagram Reels, and Facebook Reels without breaking main app feeds.
  - **Offline Content Database:** Fast, local, obfuscated adult domain database with custom domain blocklists and keyword whitelisting.
- **In-App Updater & Security Verification:**
  - **Automated Update Checks:** Checks for official GitHub releases on an active 2-hour cycle (with 24-hour backoff if an update is pending) with in-app changelog viewer and direct APK installer.
  - **Package Identity Verification:** Enforces strict package name validation (`pi.packageName == rc.packageName`) before invoking Android package installer on downloaded APKs.
  - **URL Sanitization:** Release links are strictly validated against official GitHub repositories.
  - **Automatic Storage Cleanup:** Purges cached APK files immediately upon successful installation.
- **Delayed Unlock Timers:** Any attempt to weaken protections, unblock apps, or shorten timers requires waiting out an unbreakable delay of 24 hours to 30 days.

---

## Screenshots

<p align="center">
  <img src="ScreenShots/full_mockup.png" alt="Prachir Android app mockup" width="840" />
</p>

---

## Architecture Overview

```text
Blocker/
├── source/android/                    # Pure Kotlin + Jetpack Compose + C++ JNI source
│   ├── AccessibilityService.kt        # Core accessibility interceptor & tamper defense
│   ├── AccessibilityPenaltyController.kt # 4-stage escalation & Stage 4 focus lockout
│   ├── DeviceOwnerController.kt       # Kernel-level DPM lockdown & Private DNS / SafeSearch
│   ├── SafeSearchGuard.kt             # Multi-engine SafeSearch & DNS settings guard
│   ├── OemPackageResolver.kt          # Cross-OEM launcher, settings & dialer resolution
│   ├── cpp/                           # Native C++ zero-heap rule matching engine
│   ├── data/                          # BlockerRepository, encrypted blocklist loaders, updater
│   ├── ui/                            # Jetpack Compose screens, navigation & frosted components
│   └── test/                          # Local JVM JUnit unit test suite
├── blocklists/                        # Encrypted blocklist generators & custom lists
├── assets/                            # App icon & backdrop assets
├── build_apk.sh                       # Main automated build script
├── 05_install_on_phone.sh             # Interactive ADB + Device Owner installer script
├── compile_blocklist_bin.py           # AES-256-GCM blocklist compiler (bl_d/bl_k/bl_p.enc)
├── patch_android.py                   # Syncs source/ into project/ and patches Android Gradle/Manifest
└── set_version.py                     # Increments build number and syncs VERSION
```

---

## Prerequisites & Required Packages

Building Blocker requires:

1. **Operating System:** Linux (Arch Linux recommended; Debian/Ubuntu supported with equivalent packages)
2. **Java Development Kit:** JDK 17 (OpenJDK 17)
3. **Node.js:** Node.js LTS (v18 or v20) and `npm`
4. **Android SDK & Build Tools:**
   - Android SDK Platform 34 (`platforms;android-34`)
   - Build Tools 34.0.0 (`build-tools;34.0.0`)
   - NDK 25.1.8937393 (`ndk;25.1.8937393`)
   - CMake 3.22.1 (`cmake;3.22.1`)
   - Android Command-Line Tools (`cmdline-tools;latest`)
   - Android Platform Tools (`adb`)
5. **Python:** Python 3.8+ with standard library (used by build helper scripts)
6. **System Utilities:** `git`, `unzip`, `bash`

### Package Installation Commands

#### Arch Linux:
```bash
sudo pacman -S --needed jdk17-openjdk nodejs npm android-tools unzip git python
sudo archlinux-java set java-17-openjdk
```

#### Ubuntu / Debian:
```bash
sudo apt update
sudo apt install -y openjdk-17-jdk nodejs npm adb unzip git python3
sudo update-alternatives --set java /usr/lib/jvm/java-17-openjdk-amd64/bin/java
```

---

## Building the APK

The primary build pipeline is controlled by `build_apk.sh`.

### 1. Configure Environment (`env.sh`)

Ensure `env.sh` points to your installed Android SDK and Java 17 locations:

```bash
export JAVA_HOME=/usr/lib/jvm/java-17-openjdk

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
export ANDROID_HOME="$HERE/Android/Sdk"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"
```

If you do not have the Android SDK command-line tools yet, place `commandlinetools-linux-*_latest.zip` directly in the `Prachir` directory (or `~/Downloads`). You can also place `android-ndk-r25b-linux.zip` and `gradle-8.3-all.zip` in `Prachir` to skip large downloads over the network. The build script automatically detects and sets them up.

### 2. Build Commands

#### Debug Build (Recommended First Step):
```bash
./build_apk.sh debug
```
* Keeps full tamper strictness enabled with **5-second** unlock timers, **10-word** typing challenges, and **1-minute** penalty timers so you can verify everything without locking yourself out.
* Automatically compiles blocklists, increments the build number, patches Android project files, and compiles.
* Outputs the binary to: `apk/Prachir-debug-1.0.8.0.apk`.

#### Release Build (When Ready for Real Protection):
```bash
./build_apk.sh release
```
* Enforces real **24-hour** delayed-unlock timers, **40-word** challenges, **15-minute** Settings/Stage-4 lockouts, and R8-shrunk release packaging.
* Strict anti-tamper security: settings changes cannot be bypassed without waiting the full duration.
* Outputs the binaries to: `apk/Prachir-release-1.0.8.0.apk` and `apk/Prachir-debug-1.0.8.0.apk`.

### 3. Install on Device

> [!NOTE]
> **One-Time Clean Install When Upgrading to Release-Signed `v1.0.7.2`+**  
> Starting with release-signed `v1.0.7.2`, builds use a dedicated release signing certificate. Users upgrading from older debug-signed builds (or switching between Debug and Release APKs) must back up settings, disable protection/Device Admin, and uninstall the previous `com.blocker` app before installing `Prachir-release-1.0.8.0.apk` (`com.prachir`). All future release updates signed with the same release key will update in-place normally.

#### Direct APK Sideloading (Phone):
1. Copy or download the compiled APK to your Android device.
2. Open the file to start installation.
3. If **Google Play Protect** blocks the install:
   - Tap **"More details"** -> **"Install anyway"**.
   - If blocked completely, open **Google Play Store** -> tap your **Profile** (top right) -> **Play Protect** -> tap **Settings** -> temporarily turn off **"Scan apps with Play Protect"** while installing. You can turn it back on after installation.

---

## How to Modify and Customize

### 1. Editing App Logic & UI
All application development takes place under `source/android/`:
* **UI Screens & Components:** Edit `source/android/ui/screens/` and `source/android/ui/components/` (`HomeScreen.kt`, `SettingsScreen.kt`, `FocusScreen.kt`, `BlocklistScreen.kt`, `AppBlockerScreen.kt`, etc.).
* **Data, Blocklist Loaders & Updater:** Edit `source/android/data/` (`BlockerRepository.kt`, `EncryptedBlocklistLoader.kt`, `AdultAppBlockEngine.kt`, `UpdateManager.kt`).
* **Native Android Interception & Anti-Tamper:** Edit `source/android/AccessibilityService.kt`, `AccessibilityPenaltyController.kt`, `SafeSearchGuard.kt`, and `DeviceOwnerController.kt`.
* **Native C++ Matching Engine:** Edit `source/android/cpp/blocker_engine.cpp` and `blocker_engine.h`.

**Important:** Do **not** edit directly inside `project/` — that directory is synced from `source/` by `patch_android.py`. Always edit inside `source/android/` so changes persist across builds.

To manually sync changes from `source/` into the build target without a full rebuild:
```bash
python3 patch_android.py project source
```

### 2. Adding or Modifying Blocklists
* **Custom Additions:** Open `blocklists/my_list.txt` and add one domain or keyword per line.
* **Whitelist Items:** Open `blocklists/whitelist.txt` and add entries (e.g., words like `camera` or `essex` that contain false-positive substrings).
* After updating text lists, regenerate the TypeScript database:
  ```bash
  python3 import_lists.py
  ```

### 3. Changing the App Icon
* Replace `assets/prachir.png` with your desired PNG image (recommended 1024x1024+).
* Regenerate Adaptive Icons and Android mipmap fallback resolutions:
  ```bash
  python3 generate_icons.py
  python3 patch_android.py project source
  ```

---

## Required Android Permissions

Once installed on a physical device, Blocker requires the following permissions to provide full protection:
1. **Accessibility Service:** Required to inspect active window activities, detect open URL bars in web browsers, scan text for blocked keywords, detect short-form video players (YouTube Shorts, Reels), and enforce Study Mode phone lockdown.
2. **Display Over Other Apps (Overlay):** Used to display the non-intrusive blocked notification banner and reminder screen.
3. **Usage Access (Package Usage Stats):** Required to calculate daily per-app usage time and enforce daily app limits.
4. **Device Administrator:** Prevents immediate uninstallation while Protection Mode is active.
5. *(Optional)* **Do Not Disturb (Notification Policy Access):** Allows Pomodoro Study Mode to automatically suppress all notifications, alerts, and ringtones during focus sessions.
6. *(Optional)* **Write Secure Settings:** Allows Blocker to automatically and instantly turn off USB & Wireless debugging if enabled (`adb shell pm grant com.prachir android.permission.WRITE_SECURE_SETTINGS`).

---

## Detailed Release History

For complete release notes, changelogs, and historical version details, see [`RELEASE_NOTES.md`](RELEASE_NOTES.md).

---

## License & Credits

* **Developer:** [Shell Ninja](https://github.com/shell-ninja)
