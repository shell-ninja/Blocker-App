<p align="center">
  <img src="assets/app-icon-source.png" alt="Blocker icon" width="120" />
</p>

# Blocker `1.0.7.3`

> **Current Version:** `1.0.7.3` | **Platform:** Android 8.0+ (API 26+) | **Architecture:** Pure Kotlin + Jetpack Compose + C++ JNI | **License:** Open Source

A privacy-focused, zero-telemetry Android distraction and content blocker built with Pure Kotlin, Jetpack Compose, a native C++ matching engine, and Android Accessibility Services.

> [!CAUTION]
> **Test in Debug Mode Before Installing Release (`Blocker-release-1.0.7.3.apk`)**  
> Release mode enforces **strict, non-bypassable OS & Accessibility tamper locks** designed for serious self-control and accountability:
> - **Delayed Unlocks:** Weakening protection, removing custom rules, or disabling debugging locks enforces a **24-hour** monotonic unlock countdown and a strict **40-word** paste-proof typing challenge.
> - **Escalating 4-Stage Accessibility Tamper Penalty:** Attempting to force-stop or toggle Accessibility triggers an immediate screen lock + **15-minute Full System Settings Lock**; repeated strikes issue **3 warnings** and escalate to **Stage 4 (15-minute phone lockout + 1-hour Zero-System-App Total Focus Mode)**.
> - Always test your blocklists, allowed apps, and focus workflows on **`Blocker-debug-1.0.7.3.apk`** first — Debug keeps full tamper strictness enabled with accelerated **5-second** unlock timers, **10-word** challenges, and **1-minute** penalty durations so you can test safely before switching to Release.

> [!WARNING]
> **Open-Source Transparency, Play Protect & Security Scanners**  
> Blocker is **100% open source** (`source/android/`) and operates strictly **on-device with zero telemetry, zero remote servers, and zero data collection**. Because the app declares Android `AccessibilityService` and `DeviceAdminReceiver` capabilities strictly to block adult content, reels, and self-tampering offline, Play Protect or heuristic AV engines (such as VirusTotal heuristic scanners) may display generic PUA/accessibility warnings on sideloaded builds. You can audit every line of Kotlin, C++, and Gradle configuration in this repository or compile APKs directly from source.  
> - **If Play Protect prompts during install:** Tap **"More details"** -> **"Install anyway"** (or temporarily toggle off **"Scan apps with Play Protect"** in Google Play Store -> Profile -> Play Protect -> Settings, install Blocker, and re-enable it afterward).

---

Blocker runs entirely on-device: no remote DNS, no tracking servers, no telemetry, and no account required. It blocks distracting websites, full-screen short-form video players (YouTube Shorts, Instagram Reels, Facebook Reels), and adult domains across browsers and apps.

---

## Security & Scan Verification

- **Scanned Artifact:** `Blocker-release-1.0.7.3.apk` (signed with dedicated release keystore)
- **Current Release SHA-256 Checksum:** `c78c94781641bbe13dc61dc02de0c2b8836cd18f67b6b465e0d2283f8fb694b0`
- **Prior Scan Summary:** **0 detections** on VirusTotal (checked `December 8, 2026` on earlier v1.0.7.2 build; non-APK file scanners excluded) — [View Prior VirusTotal Report](https://www.virustotal.com/gui/file/75cb14b51d76b647cd637573b1937add6bd7453be5bc3dbd2383a36e710e40d5?nocache=1)

### How to Verify Locally
1. Download `Blocker-release-1.0.7.3.apk` from the official GitHub Releases page.
2. Compute its SHA-256 hash (`sha256sum Blocker-release-1.0.7.3.apk` on Linux/macOS or `CertUtil -hashfile Blocker-release-1.0.7.3.apk SHA256` on Windows) and confirm it matches the checksum above.
3. Search that SHA-256 hash on VirusTotal to inspect the matching report.

---

## What's New in 1.0.7.3

- **OriginOS 5 / Android 15 False-Positive Tamper Fixes (`ScopedTamperGuard` & `AccessibilityService`):**
  - Removed `com.android.systemui` from text-based tamper scanning and explicitly ignored `com.vivo.upslide`, `com.vivo.gamecube`, `com.vivo.gamespace`, IME/keyboard windows, `SeekBar` / brightness / volume sliders, and `TYPE_NOTIFICATION_STATE_CHANGED`.
  - Added `!PowerManager.isInteractive`, `KeyguardManager.isKeyguardLocked`, and 20-second post-boot (`SystemClock.elapsedRealtime() < 20_000L`) gates, and required `rootInActiveWindow` to belong to an explicit Settings/Installer package.
- **Single-Interaction Multi-Stage Escalation Prevention (`AccessibilityPenaltyController`):**
  - Enforced a minimum **15-second** cooldown between strike increments and required leaving and re-entering a verified tamper target before escalating to a higher penalty stage or Stage 4 Total Focus Mode.
- **Hard-Whitelisted Phone, Contacts & Telecom (`OemPackageResolver` & `SystemExemptions`):**
  - Added `EMERGENCY_AND_COMMS_ALLOWLIST` (dynamic `TelecomManager.getDefaultDialerPackage()`, `ACTION_DIAL`, `ContactsContract.Contacts.CONTENT_URI`, plus Stock & Vivo/iQOO OriginOS fallbacks) across Focus Mode, Stage 4 Total Focus Mode, Accessibility blocking, and `UsageStatsManager` fallback.
- **Tamper Diagnostic History (Settings UI + Export):**
  - Persists the last 50 tamper detections/penalties locally and adds a **Tamper Diagnostic History** section in Settings with one-tap **Copy Diagnostics**.
- **Customizable Blocked Popup Message & Synced Countdown (`BlockedFullPageOverlay` & `SettingsScreen`):**
  - Added **Blocked Popup Message** settings in Settings: **Islamic Messages** (default) or **Custom Message** (custom heading up to 60 chars + custom body up to 200 chars with religion-neutral fallbacks `"Stay Focused"` / `"This app or content is blocked."`), plus configurable duration (`2s`–`30s`, default `5s`).
  - Synchronized both the popup progress bar and seconds countdown to a single monotonic clock (`33 ms` tick) dismissing only when `remainingMs <= 0L`.
- **Vivo/iQOO Play Store Focus Guard:**
  - Verified and wired `BlockerAccessibilityService` + `BlockerForegroundService` (`UsageStatsManager` fallback) to exit `com.android.vending` during Focus Mode on Vivo/iQOO devices, lock `com.android.settings` for 15 minutes, and trigger `AccessibilityAutoRestoreWatchdog`.

---

## What's New in 1.0.7.2

- **ANR-Free Non-Blocking Accessibility Engine & Priority Tamper Lane:**
  - Moved heavy screen/node inspection off the Main Thread onto a dedicated `engineScope` + conflated `Channel<ScanRequest>`, eliminating `"Blocker has stopped"` ANRs.
  - Added a dedicated `tamperScope` / `tamperChannel` priority lane so `TYPE_WINDOW_STATE_CHANGED`, `SubSettings`, App Info, PackageInstaller, Device Admin, Accessibility, and inner Date & Time screens are never dropped during scroll/content bursts.
- **Hardened 10-Minute Filtering Pause & Blocked App Unblock Flow:**
  - Scoped the 10-minute pause strictly to content/distraction filtering while keeping `BlockerAccessibilityService`, Device Admin, App Info, Uninstall, and Date & Time locks 100% active.
  - Fixed the Blocked Apps unblock toggle with a confirmation sheet, live `MonotonicClockGuard` inline countdown (`tnum`), `"Cancel"` action, and automatic completion.
- **Hybrid Device Owner ("Nuclear Protection") & Universal OEM Background Survival:**
  - Added release-only `DeviceOwnerController.applyMaxLockdown` (`setUninstallBlocked`, `setUserControlDisabledPackages`, `DISALLOW_CONFIG_DATE_TIME`, `DISALLOW_DEBUGGING_FEATURES`) with clean unlock handoff and a collapsible ADB setup card in Settings.
  - Added brand-adaptive Background & RAM Protection (`BackgroundSurvivalHelper`) across Transsion/Infinix, Samsung, Xiaomi/Redmi/POCO, OPPO/Realme/OnePlus, Vivo/iQOO, Huawei/Honor, and Stock Android, plus `ProtectionWatchdogService` (`JobScheduler`).
- **Progressive (Just-in-Time) Permissions & Trust Guide:**
  - Streamlined initial onboarding to the 4 core permissions with a `"Why are these permissions needed?"` offline privacy guide, and added Just-in-Time permission sheets for Focus, Study, Prayer, Notification Suppressor, and Daily Usage with `PermissionFlowTracker.beginFeatureGrant` safe grant whitelisting.
- **Matte-Satin Zero-Blur Claymorphism UI & 5-Second Blocked Popup:**
  - Redesigned the app with a 60/120 Hz zero-blur matte-satin Claymorphism design system (`ClaySurface.kt`), dimmed popup backdrops, and a strict 5-second buttonless full-page blocked overlay.
  - Expanded `bl_k.enc` to **226** encrypted adult keywords with `SAFE_COMPOUND_WHITELIST` whole-word compound sanitization (e.g., allowing `unixporn` / `linuxporn` without opening keyword-bypass loopholes).
- **OEM Hardening, Focus Timer & False-Positive Tamper Fixes:**
  - Added Vivo/iQOO Play Store Focus Mode guard (`BlockerAccessibilityService` + `UsageStatsManager` fallback) that immediately exits Play Store, locks `com.android.settings` for 15 minutes, and triggers `AccessibilityAutoRestoreWatchdog`.
  - Fixed Focus Mode `00:00` countdown display with a single authoritative `focus_end_time_millis` timestamp, eliminated 5-second notification spam via a silent `IMPORTANCE_LOW` chronometer notification (`blocker_focus_timer_v2`), and separated Instant Focus app toggles from the 24-hour schedule cooldown.
  - Restricted tamper text scanning strictly to system/installer packages, excluded `.apk` and generic `"delete"` false triggers, ignored `TYPE_NOTIFICATION_STATE_CHANGED`, and added a Setup Completion + Settings-exit / 20-second post-setup grace gate.
  - Hardened Backup & Restore with `BackupRestoreFlowGuard` for system SAF file pickers and pure-Kotlin JSON serialization.
- **Universal Unchangeable SafeSearch & Browser Policy Lock (`SafeSearchGuard` & `DeviceOwnerController`):**
  - Enforces strict SafeSearch parameters across **every allowed browser** (`Google`, `Bing`, `DuckDuckGo`, `Brave Search`, `Yahoo`, `Yandex`, `Ecosia`, and `Qwant`) with per-query anti-loop protection, silent enforcement when parameters are absent, and a live `"SafeSearch Enforced"` HUD when parameters are explicitly disabled or relaxed.
  - Blocks SafeSearch settings URLs (including `Startpage` and `Qwant`), in-page SafeSearch Filter/Blur/Off pickers and `"SafeSearch is off"` banners (including in `Vivaldi`, `Brave`, `Opera`, `Firefox`, `Chrome`, `Edge`, `Samsung Internet`, and `DuckDuckGo`), and native browser SafeSearch / Secure DNS settings screens without false-positiving on regular articles.
  - Allows Private / Incognito browsing across all browsers (fixing fresh Firefox onboarding) while keeping URL, keyword, and SafeSearch filtering active inside both normal and Private tabs.
  - In **Device Owner** mode, locks Android 10+ Private DNS to `family.adguard-dns.com` (`DISALLOW_CONFIG_PRIVATE_DNS`) and pushes managed enterprise policies (`ForceGoogleSafeSearch`, `ForceBingSafeSearch`, `ForceYouTubeRestrict`, `DnsOverHttpsMode="off"`) across compatible browsers including `Vivaldi`.
- **Focus Multi-Schedule, On-Demand 24h Cooldown & Auto-Stop (`FocusScheduleLockController` & `FocusStopController`):**
  - Supports creating and running multiple independent Focus Schedules while enforcing an on-demand monotonic **24-hour** (`5s` Debug) cooldown per schedule only when editing, pausing, or deleting.
  - Auto-terminates Focus Mode synchronously when `"Stop Focus Mode"` completes its wait timer and skips only the currently matching schedule window until its end time without affecting future occurrences or Stage 4 Penalty Focus.
- **Hardened Study Mode (`StudyModeEmergencyState`):**
  - Allows the Phone app only when launched from Study Mode's **Emergency Call** button (or during an active voice call), locks Blocker to the foreground, and requires a continuous **5-second press-and-hold** (`HoldToEndStudyButton`) to exit.
- **Escalating 4-Stage Tamper Penalty, Bulletproof Full Settings Lock & Stage 4 Total Focus (`AccessibilityPenaltyController` & `TamperKickDispatcher`):**
  - Accessibility tamper attempts trigger Stage 0 immediate screen lock + a **15-minute Full System Settings Lock**, followed by **3 escalating warnings**, and finally **Stage 4 (15-minute Phone Lockout + 1-hour Zero-System-App Total Focus Mode)** across Samsung One UI, Xiaomi HyperOS/MIUI, OPPO/OnePlus/Realme ColorOS, Vivo FuntouchOS, Transsion XOS/HiOS, Motorola, Nothing OS, and Pixel/AOSP (`OemPackageResolver`).
  - Dual-source top-of-main-thread Settings Lock Gate checks both `ev.packageName` and `rootInActiveWindow?.packageName`, shows a 600 ms touch-swallow curtain with live remaining countdown, fires direct Home redirects with two-step post-animation verification (160 ms / 380 ms) plus background Settings termination, and cleans up unlocked Settings on `ACTION_USER_PRESENT`.
- **Two-Step Protection Activation, Dynamic OemResolver & Release Shrinking:**
  - Enforces full anti-tamper strictness across both Debug and Release (`BuildPolicyConfig`), adds R8 code/resource shrinking and clean manifest/permission hygiene for release APKs, and adds a strict red accountability confirmation notice on `protection_final_confirm`.
- **Encrypted Adult APK/Clone Blocklist (`bl_p.enc`) & Standalone PWA Filtering:**
  - Added `bl_p.enc` (32 cataloged adult apps across `PKG:` package IDs and `LBL:` clone tokens) with `AdultAppBlockEngine` (`O(1)` exact lookup, cached label/segment clone scanner, and Device Owner package suspension) and synced 28 companion domains into `bl_d.enc` (**67,227** domains).
  - Added `org.chromium.webapk.*` / Samsung Internet WebAPK scanning so adult PWAs are intercepted on launch and in-page.

---

- **Opt-in 10-Minute Temporary Accessibility Pause (Banking App Compatibility & Tamper Shield):**
  - **Permission Setup Opt-In & Seamless Upgrade Migration:** Added an optional toggle during initial setup ("Temporary Accessibility Pause") to allow users to enable a 10-minute accessibility pause for banking applications that flag active accessibility services. Defaults to OFF; when OFF, the feature remains completely hidden from Settings. Existing users upgrading to v1.0.7 receive an automatic one-time 3D migration prompt on HomeScreen to choose whether to enable the option or keep it permanently hidden.
  - **Strict 10-Minute Timer & Real-Time Countdown:** In Settings, users who opted in can trigger a 10-minute temporary accessibility pause with an active countdown display.
  - **Uncompromising Settings & Uninstall Shield:** While Accessibility is paused, a foreground guard service (`AccessibilityPauseGuardService`) runs with 100ms usage tracking, completely locking access to System Settings, PackageInstaller, Google Play Store, and OEM Security apps with touch-blocking overlays and instant Home redirects.
  - **Device Administrator Protection:** Intercepts deactivation requests while paused to prevent uninstall bypasses.
  - **Automatic & Mandatory Re-Enable:** At the exact 10-minute mark, `AccessibilityPauseExpiryReceiver` automatically restores accessibility (if `WRITE_SECURE_SETTINGS` is granted) or displays a persistent, unclosable re-enable prompt until Blocker Accessibility is reconnected.
- **Bulletproof OEM & Custom Home Launcher Protection (`SystemExemptions.kt` & `FocusEnforcer.kt`):**
  - Resolved an issue where Focus Mode app blocking incorrectly blocked OEM home launchers (including Infinix/Transsion's `com.transsion.XOSLauncher`, HiOS, HyperOS, OneUI, Pixel launcher, and 3rd-party launchers like Lawnchair and Nova).
  - Built a centralized single-source-of-truth system exemptions engine (`SystemExemptions.isNeverBlockPackage`):
    - Added API-33-safe `PackageManager.queryIntentActivities` & `resolveActivity` using `ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())`.
    - Added runtime cached per-package `CATEGORY_HOME` probing (`ConcurrentHashMap<String, Boolean>`) to automatically identify any launcher installed on the device.
    - Normalized all package evaluations to lowercase (`Locale.ROOT`) to eliminate case-sensitive comparison bugs on OEM packages (`com.transsion.XOSLauncher`).
    - Added built-in recognition for Transsion companion system services (`smartpanel`, `magiclauncher`, `desktop`, `zerohome`, `minusone`, `hiassistant`, `aivoiceassistant`, etc.).
    - Hardened the final execution sink gate with `SystemExemptions.isNeverBlockPackage(context, pkg)` to make accidental launcher blocking architecturally impossible.
  - Eliminated stale `UsageStatsManager` fallback false blocks following `GLOBAL_ACTION_HOME`:
    - Checks visible `TYPE_APPLICATION` windows in `AccessibilityService.windows` for active launchers before falling back to usage stats.
    - Enforces a 1,200ms grace period (`lastFocusHomeKickElapsedMs`) after kicking out an unallowed app so Focus Mode does not re-trigger during the Home transition animation.
    - Dynamic package-change `BroadcastReceiver` automatically clears probe caches and refreshes launcher definitions on package installs, updates, or removals.
- **Litho-Aware Facebook Video & Reels Guard (Zero Newsfeed Refresh Loops):**
  - Overhauled Facebook distraction detection in `FacebookReelsDetector.kt` using reverse-order Litho accessibility tree traversal (`childCount - 1 downTo 0`, cap 350 nodes) to detect full-screen Reels and playing videos without traversing deep horizontal feed posts.
  - Prioritized detection pipeline:
    - **Facebook Stories 100% Whitelisted:** Story trays and viewers (`"story"`, `"stories"`, `"'s story"`, `"add to story"`, `"your story"`, `StoryViewer`) are verified first and guaranteed uninterrupted.
    - **Dedicated Full-Screen Reels:** Verified by right-edge vertical action button stacks (`abs(dx) <= 52dp`, `abs(dy) >= 36dp`), top overlay controls, and bottom comment bars.
    - **Watch / Video Tabs:** Verified by top-bar tab navigation in the top 24% of the screen.
  - Non-looping inline pause: Pauses playing videos within the main Newsfeed without firing `GLOBAL_ACTION_BACK`, completely stopping feed reload loops, screen freezes, and duplicate overlays.
  - Single-back and delayed escalation for dedicated full-screen video players with 1,500ms debounce and 1,300ms auto-dismissing HUD banner.
  - Zero fallback to native C++ engine on Facebook packages, preventing false-positive triggers from feed timestamps and seekbars.
- **High-Craft UI Polish & Interaction Design:**
  - Standardized 3D card geometry across the app: `Elevated3DCard` and `Hero3DCard` updated with `RoundedCornerShape(22.dp)`, 1px beveled specular rim gradient, and balanced ambient/spot drop shadows (`0xFF7C3AED` 45% / `Color.Black` 35%). Standardized `Recessed3DWell` with `RoundedCornerShape(14.dp)`.
  - Floating Cyber Bottom Dock upgraded with `Modifier.navigationBarsPadding()` for edge-to-edge system navigation bars, animated tab pill width (`40.dp` to `48.dp`), and animated icon/label tint transitions (`tween(180)`).
  - Smooth Compose tab crossfades: Wrapped root navigation switcher in `Crossfade(animationSpec = tween(180))` for seamless screen transitions.
  - Standardized `StatusPillBadge` typography with `11.5.sp`, `FontWeight.SemiBold`, subtle glowing status dot, and tabular numbers (`tnum`).
  - Refined `QuickShieldRow` on the Home screen with `42.dp` squircle pedestals, `20.dp` icons, `12.dp` spacing, and balanced subtitle line heights.
- **Clean Monotonic Upgrade Pipeline:**
  - Standardized APK deliverables: `Blocker-debug-1.0.7.apk` and `Blocker-release-1.0.7.apk` (clean naming without `-v` prefix, stored in `apk/` for release uploads).
  - Monotonic `versionCode` progression (`1007140` debug / `1107140` release, `versionName = "1.0.7"`) ensuring smooth in-place upgrades.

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

<table>
  <tr>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_102514.png" width="220" alt="Home dashboard and protection telemetry" /><br/>
      <b>Home Dashboard</b><br/>
      <sub>Maximum Protection hero card (67,224 domains &amp; 226 encrypted keywords), shield status pills, telemetry HUD, and 7-day activity spline chart.</sub>
    </td>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_102553.png" width="220" alt="Quick distraction shields and tamper matrix" /><br/>
      <b>Quick Shields &amp; Tamper Matrix</b><br/>
      <sub>One-tap toggles for Facebook Reels, Instagram Reels, Instagram Explore, and YouTube Shorts alongside the 7/7 System Tamper Matrix.</sub>
    </td>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_102614.png" width="220" alt="Focus mode and daily schedules" /><br/>
      <b>Focus Mode &amp; Daily Schedules</b><br/>
      <sub>Preset focus durations, custom duration selector, and multi-schedule Daily Schedules with on-demand modification cooldown.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_102720.png" width="220" alt="Study mode lockdown" /><br/>
      <b>Study Mode (Lockdown)</b><br/>
      <sub>Motivational quote card, Do Not Disturb &amp; Wi-Fi quick controls, and customizable Pomodoro focus/break cycles.</sub>
    </td>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_102753.png" width="220" alt="Prayer time Salah focus mode" /><br/>
      <b>Prayer Time (Salah) Focus</b><br/>
      <sub>Automated daily prayer windows (Fajr, Dhuhr, Asr, Maghrib, Isha, and Friday Jumu'ah) with Auto-DND synchronization.</sub>
    </td>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_102806.png" width="220" alt="Apps and packages blocking" /><br/>
      <b>Apps &amp; Packages</b><br/>
      <sub>Live app search, All/Blocked/User/System filter chips, daily screen time, per-app usage limits, and one-tap app blocking.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_103243.png" width="220" alt="Daily screen time and usage analytics" /><br/>
      <b>Daily Usage Analytics</b><br/>
      <sub>Visual bar breakdown of today's screen time across User, System, and All apps with per-app usage percentages.</sub>
    </td>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_103254.png" width="220" alt="Web Security Studio and SafeSearch" /><br/>
      <b>Web Security Studio</b><br/>
      <sub>Native C++ engine status, SafeSearch &amp; Query Guard enforcement, and custom blocked domain/keyword rules.</sub>
    </td>
    <td align="center" width="33%">
      <img src="ScreenShots/hyprland_screenshot_261216_103306.png" width="220" alt="Parental lock and approved browsers" /><br/>
      <b>Parental Lock &amp; Approved Browsers</b><br/>
      <sub>Master Password lock, Prevent Power Off tamper guard, and strict Approved Browsers whitelist enforcement.</sub>
    </td>
  </tr>
</table>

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

If you do not have the Android SDK command-line tools yet, place `commandlinetools-linux-*_latest.zip` directly in the `Blocker-App` directory (or `~/Downloads`). You can also place `android-ndk-r25b-linux.zip` and `gradle-8.3-all.zip` in `Blocker-App` to skip large downloads over the network. The build script automatically detects and sets them up.

### 2. Build Commands

#### Debug Build (Recommended First Step):
```bash
./build_apk.sh debug
```
* Keeps full tamper strictness enabled with **5-second** unlock timers, **10-word** typing challenges, and **1-minute** penalty timers so you can verify everything without locking yourself out.
* Automatically compiles blocklists, increments the build number, patches Android project files, and compiles.
* Outputs the binary to: `apk/Blocker-debug-1.0.7.2.apk`.

#### Release Build (When Ready for Real Protection):
```bash
./build_apk.sh release
```
* Enforces real **24-hour** delayed-unlock timers, **40-word** challenges, **15-minute** Settings/Stage-4 lockouts, and R8-shrunk release packaging.
* Strict anti-tamper security: settings changes cannot be bypassed without waiting the full duration.
* Outputs the binaries to: `apk/Blocker-release-1.0.7.2.apk` and `apk/Blocker-debug-1.0.7.2.apk`.

### 3. Install on Device

> [!NOTE]
> **One-Time Clean Install When Upgrading to Release-Signed `v1.0.7.2`**  
> Starting with release-signed `v1.0.7.2`, Blocker uses a dedicated release signing certificate. Users upgrading from older builds (or switching between Debug and Release APKs) must uninstall the previous `com.blocker` once after completing the unlock cooldown before installing `Blocker-release-1.0.7.2.apk`. All future release updates signed with the same release key will update in-place normally.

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
* Replace `assets/app-icon-source.png` with your desired PNG image (recommended 1024x1024).
* Regenerate all Android mipmap icon resolutions:
  ```bash
  python3 generate_icons.py
  python3 embed_icon.py
  ```

---

## Required Android Permissions

Once installed on a physical device, Blocker requires the following permissions to provide full protection:
1. **Accessibility Service:** Required to inspect active window activities, detect open URL bars in web browsers, scan text for blocked keywords, detect short-form video players (YouTube Shorts, Reels), and enforce Study Mode phone lockdown.
2. **Display Over Other Apps (Overlay):** Used to display the non-intrusive blocked notification banner and reminder screen.
3. **Usage Access (Package Usage Stats):** Required to calculate daily per-app usage time and enforce daily app limits.
4. **Device Administrator:** Prevents immediate uninstallation while Protection Mode is active.
5. *(Optional)* **Do Not Disturb (Notification Policy Access):** Allows Pomodoro Study Mode to automatically suppress all notifications, alerts, and ringtones during focus sessions.
6. *(Optional)* **Write Secure Settings:** Allows Blocker to automatically and instantly turn off USB & Wireless debugging if enabled (`adb shell pm grant com.blocker android.permission.WRITE_SECURE_SETTINGS`).

---

## Detailed Release History

For complete release notes, changelogs, and historical version details, see [`RELEASE_NOTES.md`](RELEASE_NOTES.md).

---

## License & Credits

* **Developer:** [Shell Ninja](https://github.com/shell-ninja)
