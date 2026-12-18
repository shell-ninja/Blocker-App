# Blocker Release Notes

This document contains release notes, changelogs, and notable changes for all releases of Blocker.

---

## v1.0.7.3 (Current Release)

**Release Date:** December 18, 2026  
**Version:** 1.0.7.3  
**Build:** `versionCode`: `1007487` debug / `1107487` release (`versionName`: `"1.0.7.3"`)  
**Release SHA-256:** `c78c94781641bbe13dc61dc02de0c2b8836cd18f67b6b465e0d2283f8fb694b0`

### Release Highlights:
- **OriginOS 5 / Android 15 False-Positive Tamper Fixes (`ScopedTamperGuard`, `BlockerAccessibilityService`):**
  - Removed `com.android.systemui` from text-based tamper scanning and explicitly ignored `com.vivo.upslide`, `com.vivo.gamecube`, `com.vivo.gamespace`, IME/keyboard windows, `SeekBar` / brightness / volume sliders, and `TYPE_NOTIFICATION_STATE_CHANGED`.
  - Added `!PowerManager.isInteractive`, `KeyguardManager.isKeyguardLocked`, and 20-second post-boot grace gates, and required `rootInActiveWindow` to belong to an allowed Settings/Installer package.
- **Single-Interaction Multi-Stage Escalation Prevention (`AccessibilityPenaltyController`):**
  - Enforced a minimum **15-second** cooldown between strike increments and required leaving and re-entering a verified tamper target before escalating to a higher penalty stage or Stage 4 Total Focus Mode.
- **Hard-Whitelisted Phone, Contacts & Telecom (`OemPackageResolver`, `SystemExemptions`):**
  - Added `EMERGENCY_AND_COMMS_ALLOWLIST` (dynamic default dialer, `ACTION_DIAL`, `ContactsContract.Contacts.CONTENT_URI`, plus Stock & Vivo/iQOO OriginOS fallbacks) across Focus Mode, Stage 4 Total Focus Mode, Accessibility blocking, and `UsageStatsManager` fallback.
- **Tamper Diagnostic History (Settings UI + Export):**
  - Persists the last 50 tamper detections/penalties locally and adds a **Tamper Diagnostic History** card in Settings with one-tap **Copy Diagnostics** (device brand/model, Android SDK, `v1.0.7.3`).
- **Customizable Blocked Popup Message & Synced Countdown (`BlockedFullPageOverlay`, `SettingsScreen`):**
  - Added **Blocked Popup Message** settings: **Islamic Messages** (default) or **Custom Message** (custom heading up to 60 chars + custom body up to 200 chars with religion-neutral fallbacks `"Stay Focused"` / `"This app or content is blocked."`), plus configurable duration (`2s`–`30s`, default `5s`).
  - Synchronized both the popup progress bar and seconds countdown to a single monotonic clock (`33 ms` tick) dismissing only when `remainingMs <= 0L`.
- **Vivo/iQOO Play Store Focus Guard:**
  - Enforced `com.android.vending` detection in both `BlockerAccessibilityService` and `BlockerForegroundService` (`UsageStatsManager` fallback) during Focus Mode on Vivo/iQOO devices, activating the 15-minute `com.android.settings` lock and triggering `AccessibilityAutoRestoreWatchdog`.

---

## v1.0.7.2

**Release Date:** December 16, 2026  
**Version:** 1.0.7.2  
**Build:** `versionCode`: `1007387` debug / `1107387` release (`versionName`: `"1.0.7.2"`)  
**Release SHA-256:** `53d0ccb0551c65e5884bedd30a63598a24f92b74f57645ccbab696553d610c4c` (prior v1.0.7.2 build: **0 detections** on VirusTotal, checked December 8, 2026)

### Final Release Highlights:
- **Zero-Blur Matte-Satin Claymorphism UI & 5-Second Blocked Popup:**
  - Redesigned the app with a 60/120 Hz zero-blur matte-satin Claymorphism design system (`ClaySurface.kt`), dimmed popup backdrops, and a strict 5-second buttonless full-page blocked overlay.
  - Streamlined the Settings screen, renamed ADB lockdown to **Device Ownership**, and styled **Backup & Restore**, **Device Ownership**, and **Bangla/English** controls in matte-satin clay.
- **Vivo/iQOO Play Store Focus Guard, Timer Fix & Silent Chronometer Notification:**
  - Added a Vivo/iQOO-scoped Play Store Focus Mode guard in both `BlockerAccessibilityService` and the `UsageStatsManager` fallback poller that immediately exits `com.android.vending`, activates the 15-minute `com.android.settings` lock, and triggers `AccessibilityAutoRestoreWatchdog`.
  - Fixed Focus Mode `00:00` countdown display using a single authoritative `focus_end_time_millis` timestamp, replaced repeated 5-second notification updates with a silent `IMPORTANCE_LOW` chronometer notification (`blocker_focus_timer_v2`), and separated Instant Focus app toggles from the 24-hour schedule cooldown.
- **False-Positive Tamper Fixes, Safe Compound Whitelist & Backup/Restore Hardening:**
  - Restricted tamper text scanning strictly to system/installer packages, excluded `.apk` and generic `"delete"` false triggers, ignored `TYPE_NOTIFICATION_STATE_CHANGED`, and added a Setup Completion + Settings-exit / 20-second post-setup grace gate.
  - Added `SAFE_COMPOUND_WHITELIST` whole-word compound sanitization in `EncryptedBlocklistLoader` (allowing SFW terms like `unixporn` / `linuxporn` without creating keyword-bypass loopholes).
  - Hardened Backup & Restore with `BackupRestoreFlowGuard` for system SAF file pickers and pure-Kotlin JSON serialization.
- **Universal Unchangeable SafeSearch & Browser Policy Lock (`SafeSearchGuard`, `DeviceOwnerController`):**
  - Enforces strict SafeSearch parameters across all allowed browsers (`Google`, `Bing`, `DuckDuckGo`, `Brave Search`, `Yahoo`, `Yandex`, `Ecosia`, and `Qwant`) with 3,000 ms per-query anti-loop protection, silent rewrites when absent, and a `"SafeSearch Enforced"` HUD when explicitly relaxed.
  - Blocks SafeSearch settings URLs (including `Startpage` and `Qwant`), in-page SafeSearch Filter/Blur/Off pickers and `"SafeSearch is off"` banners across `Vivaldi`, `Brave`, `Opera`, `Firefox`, `Chrome`, `Edge`, `Samsung Internet`, and `DuckDuckGo`, and native browser SafeSearch / Secure DNS settings screens without false-positiving on regular web articles.
  - Allows Private / Incognito browsing across all browsers (fixing fresh Firefox onboarding) while keeping URL, keyword, and SafeSearch filtering active inside Private tabs.
  - In Device Owner mode, locks Android 10+ Private DNS to `family.adguard-dns.com` (`DISALLOW_CONFIG_PRIVATE_DNS`) and pushes managed enterprise policies (`ForceGoogleSafeSearch`, `ForceBingSafeSearch`, `ForceYouTubeRestrict`, `DnsOverHttpsMode="off"`) across compatible browsers including `Vivaldi`.
- **Focus Multi-Schedule, On-Demand 24h Cooldown & Auto-Stop (`FocusScheduleLockController`, `FocusStopController`):**
  - Restored full multi-schedule creation with an on-demand monotonic **24-hour** (`5s` Debug) per-schedule cooldown triggered only on edit, pause, or delete attempts.
  - Fixed `"Stop Focus Mode"` to auto-terminate Focus Mode synchronously when its wait timer expires and skip only the currently matching schedule window until its end time while preserving future occurrences and Stage 4 Penalty Focus.
- **Hardened Study Mode (`StudyModeEmergencyState`):**
  - Scoped Phone/Dialer access strictly to Study Mode's **Emergency Call** button (or active voice calls), locked Blocker in the foreground during Study Mode, and replaced instant stop with a continuous **5-second press-and-hold** `"Hold 5s to End Study Mode"` control.
- **Bulletproof Full System Settings Lock & 4-Stage Escalating Tamper Penalty (`AccessibilityPenaltyController`, `TamperKickDispatcher`):**
  - Dual-source top-of-main-thread Settings Lock Gate inspecting both `ev.packageName` and `rootInActiveWindow?.packageName`, showing a 600 ms touch-swallow curtain with live countdown, firing direct Home redirects with two-step post-animation verification (`160 ms` / `380 ms`), background Settings termination (`260 ms`), and `ACTION_USER_PRESENT` cleanup (`180 ms` / `450 ms`).
  - Escalates from instant lock + 15-minute Full System Settings Lock -> 3 warnings -> Stage 4 (15-minute phone lockout + 1-hour Zero-System-App Total Focus Mode) across Samsung One UI, Xiaomi HyperOS/MIUI, OPPO/OnePlus/Realme ColorOS, Vivo FuntouchOS, Transsion XOS/HiOS, Motorola, Nothing OS, and Pixel/AOSP (`OemPackageResolver`).
- **Release Packaging, R8 Shrinking & Dedicated Keystore Signing:**
  - Enabled R8 code and resource shrinking (`minifyEnabled true`, `shrinkResources true`) reducing `Blocker-release-1.0.7.2.apk` to 6.8 MB while keeping all services, receivers, policy engines, encrypted blocklists, and C++ JNI symbols intact.
  - Configured dedicated release keystore signing (V2 + V3) and cleaned manifest/accessibility permissions (`0` detections on VirusTotal).

### Major Fixes & Enhancements:
- **ANR-Free Accessibility Worker & Dedicated Priority Tamper Lane:**
  - Refactored `BlockerAccessibilityService.onAccessibilityEvent()` to extract lightweight scalar metadata in <2ms and dispatch content scans to `engineScope` (`Channel.CONFLATED`).
  - Added a dedicated `tamperScope` / `tamperChannel` priority lane for verified System Settings (`SubSettings` included) and PackageInstaller windows so App Info, Uninstall, Device Admin, Accessibility disable, and inner Date & Time screens are caught immediately on the first frame.
  - Preserved parent `Settings -> System` accessibility while locking inner Date & Time detail controls, and allowed legitimate `PackageInstaller` APK updates while blocking uninstalls.
- **Hardened 10-Minute Filtering Pause & Device Admin Recovery:**
  - Converted the 10-minute pause into a `MonotonicClockGuard`-anchored **10-Minute Filtering Pause** (`filtering_pause_10m`) that pauses content/distraction filtering only while keeping Accessibility, Device Admin, App Info, Uninstall, and Date & Time 100% locked.
  - Fixed Device Admin re-activation when inactive and added a one-tap `"Device Admin Inactive — Tap to Re-enable"` recovery banner on the Dashboard.
- **Blocked App Unblock Waiting Period:**
  - Fixed toggling blocked apps OFF while protected: opens a confirmation sheet, persists per-app `MonotonicClockGuard` timers, renders live inline countdowns + `"Cancel"`, and auto-unblocks at 0.
- **Release-Only Device Owner ("Nuclear Protection") & Relaxed Debug Rules:**
  - Added `DeviceOwnerController.applyMaxLockdown` for release builds (uninstall lock, `setUserControlDisabledPackages`, `DISALLOW_CONFIG_DATE_TIME`, `DISALLOW_DEBUGGING_FEATURES`) with clean unlock handoff and a collapsible ADB setup card in Settings.
  - Relaxed tamper/uninstall/Recents locks in `BuildConfig.DEBUG` for frictionless testing while keeping all content filtering active.
- **Progressive (Just-in-Time) Permissions & Universal Background Survival:**
  - Scoped initial onboarding to the 4 core permissions with a `"Why are these permissions needed?"` Privacy & Permission Guide, and added Just-in-Time permission sheets for Focus, Study, Prayer, Notification Suppressor, and Daily Usage with `PermissionFlowTracker.beginFeatureGrant` safe grant whitelisting.
  - Added brand-adaptive `BackgroundSurvivalHelper` (Infinix/Transsion, Samsung, Xiaomi, OPPO/Realme/OnePlus, Vivo/iQOO, Huawei/Honor, Stock Android) and `ProtectionWatchdogService` (`JobScheduler`).
- **Expanded Blocklists & Heuristic Cleanup:**
  - Expanded `bl_k.enc` to **226** encrypted keywords, removed `canTakeScreenshot="true"` and `FLAG_BLUR_BEHIND` / `Modifier.blur` across overlays, and cleaned version displays to `Version 1.0.7.2`.
- **Two-Step Protection Activation & Dedicated Full-Screen NavHost Routes:**
  - Moved Protection Mode briefing and final confirmation into dedicated full-screen `NavHost` destinations (`protection_briefing` -> `protection_final_confirm` with **Confirm** and **Quit**), keeping `HomeScreen` clean with a compact `"Protection Mode is Off"` card.
- **Encrypted Adult APK/Clone Blocklist (`bl_p.enc`), WebAPK Filtering & DO Sideload Lock:**
  - Added AES-256-GCM encrypted `bl_p.enc` (83 rules covering 32 adult apps and clone tokens) with `AdultAppBlockEngine` (`O(1)` exact + cached label/segment clone scanner + Device Owner package suspension) and synced 28 companion domains into `bl_d.enc` (**67,227** domains).
  - Added standalone PWA / WebAPK (`org.chromium.webapk.*`, `com.sec.android.app.sbrowser.webapk.*`) label and in-page filtering.
  - Added `UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY` under Release Device Owner lockdown, temporarily lifted during the 15-minute typing-challenge debugging/update window.
- **Deliverables:**
  - `Blocker-debug-1.0.7.2.apk` and `Blocker-release-1.0.7.2.apk`.

---