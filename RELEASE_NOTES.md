# Blocker Release Notes

This document contains release notes, changelogs, and notable changes for all releases of Blocker.

---

## v1.0.7.2 (Current Release)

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

## v1.0.7.1

**Release Date:** November 29, 2026  
**Version:** 1.0.7.1  
**Build:** 149 (`versionCode`: `149` / `versionName`: `"1.0.7.1"`)  

### Major Fixes & Enhancements:
- **Zero-Race Tamper Guard & Anti-Bypass Hardening:**
  - **0ms Tamper Curtain & Home Kick:** Instant `TamperCurtainOverlay` + `GLOBAL_ACTION_HOME` kick on Developer Options, USB/Wireless Debugging, and Date & Time settings, backed by `android:notificationTimeout="0"` and native single-IPC detection.
  - **Forceful USB & Wireless Debugging Auto-Disabler:** Automatically disables USB Debugging and Wireless Debugging via `SystemSettingsTamperObserver` while preserving full Uninstall Protection.
  - **Monotonic Clock Guard:** Added `MonotonicClockGuard` and `TimeTamperReceiver` to prevent clock-rollback bypasses on covenant unlock timers.
  - **0ms Recents Exclusion:** Eliminated the Recents/minimize uninstall gap (`excludeFromRecents` + `finishAndRemoveTask()`).
  - **Strict System Settings Gate for Date & Time:** Locked Date & Time protection exclusively to verified System Settings packages (`VERIFIED_SYSTEM_SETTINGS_PACKAGES`), preventing false triggers in Messenger (`com.facebook.orca`) and other apps/keyboards.
- **Browser Whitelisting Compatibility:**
  - Excluded MX Player (`com.mxtech.videoplayer.*`) from `BrowserRegistry` discovery and enforcement so video playback is never blocked as an unapproved browser.
- **Encrypted & Expanded Blocklists (`bl_d.enc` & `bl_k.enc`):**
  - Migrated blocklist assets to AES-256-GCM encryption: **67,218** unique domains (including StevenBlack `porn-only`, existing domains, and 153 curated Japanese/Arabic/Anime domains) and **148** keywords.
- **WhatsApp Contact Integration:**
  - Added a WhatsApp "Contact Me" button with a custom SVG icon (`ic_whatsapp.xml`).
- **Two-Step Protection Activation & Dedicated Full-Screen NavHost Routes:**
  - Moved Protection Mode briefing and final confirmation into dedicated full-screen `NavHost` destinations (`protection_briefing` -> `protection_final_confirm` with **Confirm** and **Quit**), keeping `HomeScreen` clean with a compact `"Protection Mode is Off"` card.
- **Encrypted Adult APK/Clone Blocklist (`bl_p.enc`), WebAPK Filtering & DO Sideload Lock:**
  - Added AES-256-GCM encrypted `bl_p.enc` (83 rules covering 32 adult apps and clone tokens) with `AdultAppBlockEngine` (`O(1)` exact + cached label/segment clone scanner + Device Owner package suspension) and synced 28 companion domains into `bl_d.enc` (**67,227** domains).
  - Added standalone PWA / WebAPK (`org.chromium.webapk.*`, `com.sec.android.app.sbrowser.webapk.*`) label and in-page filtering.
  - Added `UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES_GLOBALLY` under Release Device Owner lockdown, temporarily lifted during the 15-minute typing-challenge debugging/update window.
- **Deliverables:**
  - `Blocker-debug-1.0.7.1.apk` and `Blocker-release-1.0.7.1.apk`.

---

## v1.0.7

**Release Date:** November 23, 2026  
**Version:** 1.0.7  
**Build:** 140 (`versionCode`: `1007140` debug / `1107140` release)  

### Major Fixes & Enhancements:
- **Opt-in 10-Minute Temporary Accessibility Pause (Banking App Compatibility & Tamper Shield):**
  - **Permission Setup Opt-In & Seamless Upgrade Migration:** Added an optional toggle during initial setup ("Temporary Accessibility Pause") to allow users to enable a 10-minute accessibility pause for banking applications that flag active accessibility services. Defaults to OFF; when OFF, the feature remains completely hidden from Settings. Existing users upgrading from previous versions receive an automatic one-time 3D migration prompt on HomeScreen to choose whether to enable the option or keep it permanently hidden.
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
  - Standardized APK deliverables: `Blocker-debug-1.0.7.apk` and `Blocker-release-1.0.7.apk` (clean naming without `-v` prefix).
  - Monotonic `versionCode` progression (`1007138` debug / `1107138` release, `versionName = "1.0.7"`) ensuring smooth in-place upgrades.

---

## v1.0.6.9

**Release Date:** November 16, 2026  
**Version:** 1.0.6.9  
**Build:** 125 (`versionCode`: `1007025` debug / `1107025` release)  

### Major Fixes & Enhancements:
- **Strict Focus Mode App Blocking & Exact System Whitelist:**
  - Enforced instantaneous (0ms) app blocking during manual Focus, Daily Schedules, and Prayer Focus sessions: any foreground app not in the user's `allowedUserPackages` is kicked to Home with an instant blackout shield and tracked in daily blocked statistics.
  - Eliminated all risky `contains("android")` substring matching in favor of an exact system whitelist (`isStrictCoreSystemExempt`): only exact `"com.android.systemui"`, exact `"android"`, Blocker package, default launcher, active IMEs, and dialer/incall UI are exempt. Settings (`com.android.settings`) is blocked during Focus Mode unless explicitly allowed in Essential Apps or during permission setup.
  - Added dual-engine enforcement: runs on every Accessibility event and backed by a 250ms foreground watchdog (`BlockerForegroundService`) to ensure unallowed apps are immediately ejected.
- **Dedicated Distraction Shields & Page Hierarchy Separation:**
  - Cleaned up the **Focus** page to strictly house Focus Session Status/Timer, Daily Schedules, Allowed Essential Apps Whitelist, and Focus Notification Suppressor.
  - Social media and short-form distraction controls are consolidated on the **Home** Executive Dashboard:
    - **Separate Instagram Shields:** Independent toggles for **"Block Instagram Reels"** (`block_insta_reels`) and **"Block Instagram Explore"** (`block_insta_search`).
    - **Complete Facebook Video & Reels Shield:** Blocks both Facebook Reels and all playing Facebook Videos (Watch/Video tabs, dedicated video player classes `VideoPlayer`, `FullScreenVideo`, `WatchFeed`, `VideoHome`, `Tahoe`, etc., active playback controls `"Pause video"`, `"Enter fullscreen"`, `"Rewind 10 seconds"`, and click-to-play thumbnails) while **100% preserving Facebook Stories** (`isFacebookStoryViewerOrStoryClick` evaluated first).
    - **YouTube Shorts Shield:** Rapid ejection from Shorts player back to subscriptions or timeline.
- **Focus Mode Notification Bar Turn-off Time:**
  - Streamlined the notification panel during active Focus sessions: removed CPU-draining chronometer ticking and progress bars in favor of a clean, quiet ongoing notification: `"Focus Mode Active  •  Focus mode will be off at [time]"` which dismisses automatically upon completion.
- **Onboarding Keep-Alive & Unrestricted Battery Usage Option:**
  - Added an **"Unrestricted Battery Usage"** row to the initial permission setup with title (`maxLines = 1, softWrap = false`), subtitle, and lifecycle intent tracking.
  - Enhanced permission lifecycle so the app never accidentally closes or minimizes when navigating to Android Settings during onboarding, requiring core permissions before the final **"Start Protection & Enter Blocker"** button.
- **3D Tactile Card Architecture & Visual Design:**
  - Modernized the UI with multi-stop vertical beveled borders and purple ambient/spot colored shadows (`ambientColor = Color.Black, spotColor = Color(0xFF7C3AED)`).
  - Upgraded the Home screen with an Executive Dashboard, 3-tile bento, and recessed 3D well for the Daily Blocked Activity chart.
- **Daily App Usage Studio & Usage Limits (`App Blocker` Tab):**
  - Added a 3-way switcher: **"Block Apps"**, **"Usage Limits"**, and **"Daily Usage"** with interactive screen time bar charts and top app breakdown via `UsageStatsRepository`.
- **Local Backup & Restore (`Settings` Tab):**
  - Added local encrypted/checksummed backup and restore for focus schedules, allowed apps, and custom blocking rules.
- **Background Keep-Alive & Freeze Prevention:**
  - Replaced `finishAndRemoveTask()` in `MainActivity` with safe task exclusion via `finish()`, closing the Activity and hiding it from Recents without triggering the OEM "task swiped/killed" hook that freezes background services on aggressive ROMs (MIUI/HyperOS, OneUI, HiOS/XOS, ColorOS, Vivo).
  - Added `onTaskRemoved` lifecycle hooks in `BlockerAccessibilityService` and `BlockerNotificationListenerService` to immediately post keep-alive heartbeats and keep services running.
  - Promoted `BlockerAccessibilityService` to a foreground service using `ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE`, `stopWithTask="false"`, and a low-importance quiet ongoing notification, preventing Android OOM and Cached App Freezer kills.
  - Prevented Binder IPC buffer exhaustion and main-thread stalls by pausing watchdogs when screen is off (`PowerManager.isInteractive`), deduplicating redundant watchdog scans (`lastEventProcessedElapsedMs < 300L` / `isScanningAtomic`), and applying 150ms `TYPE_WINDOW_CONTENT_CHANGED` fast-path throttling for non-exempt apps.
  - Added self-healing rebind recovery: checks service health on device unlock (`ACTION_USER_PRESENT`) and notification events, automatically rebinding `BlockerNotificationListenerService` if disconnected.

---

## v1.0.6.8

**Release Date:** November 12, 2026  
**Version:** 1.0.6.8  
**Build:** 112 (`versionCode`: `1006911` debug / `1106911` release)  

### Major New Features & Enhancements:
- **Incognito & Private Tab Blocker (`Web` Tab — Local Zero-VPN):**
  - Added `IncognitoDetector` (`RECOGNIZED_BROWSER_PACKAGES`) covering Chrome, Brave, Edge, Firefox/Fenix/Focus, Samsung Internet, Opera, Vivaldi, Kiwi, DuckDuckGo, and Mi Browser.
  - Triggers `BlockCategory.INCOGNITO` with a 400ms monotonic cooldown, instant `TamperShieldManager` shield, `GLOBAL_ACTION_BACK`, HUD alert, and bilingual overlay using view-ID signals, top-22% chrome badges, and active landing phrases while strictly ignoring normal page content and overflow menu items (`"New Incognito tab"`, `"New private tab"`, `"Turn on Secret mode"`).
  - Added the **Incognito & Private Tab Blocker** toggle card on `BlocklistScreen` with immediate ON and countdown-protected OFF (`00:00:03` in Debug / `24h` in Release) + single-line `"Abort"` button.
- **SafeSearch & Search Query Guard (`Web` Tab — Local Stage-0):**
  - Added `SafeSearchGuard` inspecting URLs across Google, Bing, DuckDuckGo, Yahoo, Brave Search, Yandex, and Ecosia for SafeSearch-off query parameters (`safe=off`, `safe=0`, `safe=images`, `adlt=off`, `adlt=demote`, `kp=-2`, `kp=-1`, `vm=p`, `safesearch=off`, `family=0`, `family=no`, `fyandex=0`).
  - Blocks selecting `"Off"` or `"Blur"` on search engine SafeSearch settings pages and inspects decoded search query parameters (`q=`, `p=`, `text=`) against `NativeBlockerBridge.matchTextRule` and custom keywords while honoring whitelisted phrases (`isMatchShieldedByWhitelist`).
  - Added the **SafeSearch & Query Guard** toggle card on `BlocklistScreen` with standard delay lock when disabling.
- **Focus & Prayer Notification Suppressor (`Focus` Tab):**
  - Added `BlockerNotificationListenerService` (registered with `BIND_NOTIFICATION_LISTENER_SERVICE`) to cancel notifications from blocked apps and perform active status-bar sweeps (`sweepActiveNotificationsIfRunning()`) whenever Focus, Study, Daily Schedule, or Prayer sessions are active.
  - Preserves incoming/missed calls, alarms, navigation, ongoing foreground services, car-category alerts, dialer/telecom/clock/SMS/system packages, whitelisted session apps, and Blocker notifications; Study Mode enforces full notification lockdown for non-essential packages.
  - Added Android Notification Access allow-gate rules across Kotlin (`PermissionFlowTracker.lastNotificationAccessRequestMs` + Rule A / Rule B) and native C++ (`is_notification_access_screen` in `blocker_engine.cpp`), plus the **Notification Suppressor** card on `FocusScreen` with `"Granted"` / `"Permission Required"` status badge, single-line `"Grant Notification Access"` button, and countdown-locked toggle.
- **Custom Manual Focus Duration Input (`Focus` Tab):**
  - Added a `"Custom"` chip alongside the Focus preset chips (`15m`, `30m`, `45m`, `1h`, `2h`, `4h`) with an inline **Custom Duration (`1m – 24h`)** row directly beneath the chips.
  - Added single-line `Hours` (`0–23`) and `Minutes` (`0–59`) numeric `OutlinedTextField` inputs with `-` / `+` stepper buttons, Royal Purple styling, `BringIntoViewRequester` + `imePadding()` keyboard clearance, automatic `1–1440` minute validation/clamping, and `HH:MM:SS` countdown formatting on the Start button and active timer badge.
- **Manual Prayer Time (Salah) Focus Mode (`Prayer` Tab):**
  - Added a dedicated `Prayer` segment next to `Focus` and `Study` on the Focus screen for configuring manual daily Salah focus schedules: **Fajr (ফজর)**, **Dhuhr (যোহর)**, **Asr (আসর)**, **Maghrib (মাগরিব)**, **Isha (ইশা)**, and **Jumu'ah (জুমু'আহ)** automatically replacing Dhuhr on Fridays.
  - Added live **Next Prayer** countdown banner, per-prayer enable toggles, start time picker, focus duration selector, per-prayer Do Not Disturb override, and **Auto Do Not Disturb** synchronization (using existing notification policy permission grants safely).
  - Enforced standard Protection delay locks whenever attempting to turn off an enabled Prayer Time focus window while Protection Mode is active.
- **Documentation & Visual Preview Refresh:**
  - Replaced all 10 `ScreenShots/*.jpg` captures with updated `v1.0.6.8` Royal Obsidian dark-theme UI screenshots and updated `README.md` / `RELEASE_NOTES.md`.

---

## v1.0.6.7

**Release Date:** November 11, 2026  
**Version:** 1.0.6.7  
**Build:** 109  

### Major Fixes & Enhancements:
- **GitHub Update Checker Rate-Limit Fix (`HTTP 403` Web Fallback & ETag Cache):**
  - Added conditional `If-None-Match` (`ETag`) caching (`HTTP 304 Not Modified`) and a 10-minute automatic update-check cooldown (`AUTO_CHECK_COOLDOWN_MS`) using dedicated UI preference keys in `UpdateManager`, preventing repeated auto-checks from exhausting GitHub's unauthenticated REST API quota.
  - Added automatic fallback to GitHub web endpoints (`/releases/latest` `302` tag redirect, `/releases/expanded_assets/<tag>` `.apk` asset resolution with HTTP `HEAD` `Content-Length` size verification, and `/releases.atom` changelog metadata) whenever `api.github.com` returns `HTTP 403` / `429` or fails.
  - Updated `BlockerForegroundService.runBackgroundUpdateCheck` to use `UpdateManager.resolveLatestTagViaWeb()` on `HTTP 403` / `429` while keeping its 2-hour background check schedule (with 24-hour pending-update backoff) independent.
- **Royal Obsidian `bg-pattern.jpg` Background & Unstacked Study Mode UI:**
  - Replaced procedural hexagon and dot-matrix canvases with `RoyalObsidianBackground`, rendering `assets/bg-pattern.jpg` at low opacity (`0.16f`) over Deep Obsidian (`#070512`) with a purple vignette scrim, synced via Gradle's `copyBgPattern` task and `patch_android.py`.
  - Unstacked the Study Mode layout into a single-column scrollable sequence of non-overlapping cards (Motivation Quote Card, Do Not Disturb & Wi-Fi quick readiness controls, and Study Session Configuration for Focus Duration, Rest Break, and Rounds `1–12`).
  - Added smooth Compose state animations, compact update buttons on `SettingsScreen`, and single-line truncated placeholders with IME padding across `BlocklistScreen`.
- **Focus Mode App Locking, Per-Schedule Whitelists & 12 AM Schedule Math Fix:**
  - Enforced delay locks when modifying allowed apps during active Focus Mode or Protection Mode, and added per-schedule allowed-app configuration (`FocusSchedule.allowedApps` / `ScheduleAppPickerDialog`).
  - Fixed 12:00 AM midnight schedule range calculation and premature activation in `FocusSchedule.isActiveNow` and `BlockerStore`.
- **Do Not Disturb (Notification Policy) Permission Allow-Gate:**
  - Exempted Android's Do Not Disturb / Notification Policy Access grant workflow (`PermissionFlowTracker.lastDndPermissionRequestMs`, Kotlin `Rule A` / `Rule B`, and native C++ `is_dnd_screen` check in `blocker_engine.cpp`) so users can grant DND permission cleanly from Study Mode without being kicked out of Settings.
  - Strictly blocks revoking Blocker's own DND access when Protection Mode or Study Mode is active.
- **Clean APK Naming & Monotonic In-Place Upgrade Architecture:**
  - Standardized generated APK names without a `v` prefix: `Blocker-debug-1.0.6.7.apk` and `Blocker-release-1.0.6.7.apk`.
  - Updated monotonic `versionCode` progression (`1006811` for debug, `1106811` for release) to guarantee seamless in-place APK upgrades over installed builds without encountering `INSTALL_FAILED_VERSION_DOWNGRADE`.
- **3-Second Live Debug Timers & Startup Auto-Clamping:**
  - Debug builds enforce a 3-second (`DEBUG_UNLOCK_DURATION_MS = 3000L`) live countdown delay for rapid testing, while Release builds strictly enforce real **1 to 30 day** delayed-unlock timers with no backdoors.
  - Startup clamping (`autoClampStuckTimers`) automatically clamps lingering persisted countdown timestamps down to 3 seconds on Debug builds.
- **Real-Time 1-Second Countdown Ticker & Protected Settings Locks:**
  - Eliminated frozen countdown timers by protecting future epoch timestamps from being overwritten while active and driving UI badges from a shared 1-second ticker (`currentTimeMillisFlow`) across HomeScreen, FocusScreen, and SettingsScreen.
  - Strict countdown delay enforcement across Distraction Shields, Daily Schedule deletion/toggle-off, Focus Mode cancellation, and Custom Web/Keyword removal while Protection or Focus Mode is active.
- **Device Admin Apps List Screen Smart Allow-Gate:**
  - Disentangled the general Android "Device admin apps" list overview screen from detail and deactivation pages so users can freely browse and manage other system administrators (such as Google Find My Device and Play Protect) while deflecting Blocker's own deactivation page in 0ms.
- **Exact Blocked URL & Matched Keyword Reporting:**
  - Native C++ engine (`matchUrlRule`) and regex gatekeepers extract and return the exact blocked domain host (e.g. `Blocked URL: m.example.com` / `ব্লককৃত লিংক: m.example.com`) or restricted keyword substring (`Blocked Keyword: "phrase"` / `নিষিদ্ধ কীওয়ার্ড: "phrase"`) across floating HUD banners and bilingual Islamic reminder dialogs.
- **Soft Keyboard Auto-Scroll & Input Clearance:**
  - Enabled `android:windowSoftInputMode="adjustResize"` for `MainActivity`, applied `Modifier.imePadding()`, and attached `BringIntoViewRequester` with bottom clearance on the Web & Keywords page so input fields scroll above the keyboard.
- **Default Blocklist Hardening & GitHub Privacy Encryption:**
  - Added `redgifs.com` (domain) and `redgifs`, `futanari`, `pawg`, `erotic` (keywords) to the default binary block engine (`blocklist.bin`) with obfuscated repository assets (`encrypted-blocklist` and base64 encoding).
- **Precision Scoped Tamper Guard (Free Uninstallation & Long-Press for Other Apps):**
  - Scoped launcher long-press and `PackageInstaller` checks strictly to Blocker (`com.blocker`), allowing other apps to be long-pressed, updated, inspected, or uninstalled freely.
- **Auto-Close & Background Removal on Minimize:**
  - Minimizing Blocker immediately invokes `finishAndRemoveTask()`, removing the task from Android Recents.
- **Surgical Facebook Newsfeed & Silent Distraction Ejection:**
  - Passive Facebook Newsfeed browsing is preserved cleanly; tapping a full-screen video or Reel performs an in-app `GLOBAL_ACTION_BACK` / Home-tab redirection without warning popups or kicking users out to the phone launcher.
  - Wrapped accessibility node queries in `try ... finally { runCatching { root.recycle() } }` to eliminate Binder/IPC leaks.
- **Maximum Anti-Tamper & Anti-Uninstall Lockdown:**
  - Enforces 0ms launcher long-press deflection for Blocker, Settings/App Info protection, 200ms `BlockerForegroundService` package installer watchdog, Android Device Administrator enforcement, and Device Owner uninstall lock support.

---

## v1.0.6.6

**Release Date:** November 2026  
**Version:** 1.0.6.6  

### Major Fixes:
- **Facebook Newsfeed Video & Reels Multi-Stage Interception:**
  - Resolved issue where Facebook videos opened from the newsfeed and scrollable video feeds bypassed Reels blocking.
  - Comprehensive click-time interception for Reels navigation tabs, composer shortcuts, video thumbnails, and Reels shelves across standard Facebook (`com.facebook.katana`) and Facebook Lite (`com.facebook.lite`).
  - Implemented multi-stage ejection pipeline: immediate `GLOBAL_ACTION_BACK`, automated Home tab navigation at 80ms, stage-1 retry at 150ms, and complete kick-to-home at 350ms if playback persists.
  - Context-aware newsfeed detection preserves normal browsing of text posts, images, comments, and reactions without false positives.
- **Reddit Mature Content Lockdown (Material 3 & Jetpack Compose Support):**
  - Resolved bypass where Reddit's "Show mature content (I'm over 18)" toggle could be enabled. Modern Reddit uses Jetpack Compose and Material 3 switches that report state via `stateDescription` (`"On"` / `"Off"`) with merged row semantics.
  - Robust multi-signal state inspection evaluates `stateDescription` (via reflection), `isChecked`, `isSelected`, `contentDescription`, `text`, and child node trees.
  - Automatically intercepts and dismisses 18+ confirmation dialogs ("Are you over 18?"), trapping clicks on positive buttons ("I'm over 18", "Continue") and reverting the toggle to OFF.
  - Added aggressive safety fallback: ejects the user from Reddit Settings if the toggle fails to revert within 2 attempts, preventing leaving the screen with mature content enabled.
- **SecureTime Monotonic Clock Drift & Runaway Tamper Loop Fix:**
  - Diagnosed and fixed a critical bug where normal network NTP/cellular clock adjustments caused `SecureTime` to lock into an unthrottled discrepancy branch, incrementing the tamper counter on every call and generating thousands of false bypass attempts.
  - Anchors are now refreshed smoothly within a 5-minute tolerance window, keeping hardware monotonic time and device wall-clock time continuously synchronized.
  - Rate-limited tamper increments to at most once per 60 seconds.
  - Added automatic stat sanitization on module startup to clear runaway tamper counts.
- **Delay Timer & Protection Mode Synchronization:**
  - Fixed issue where re-enabling Protection Mode left obsolete pending removal queues active, causing phantom confirmation cards. Re-enabling protection now cancels obsolete removal queues immediately.
  - Gated UI `LockBar` confirmation controls strictly on Kotlin's authoritative `ready` state, preventing premature "Timer complete" displays and "Timer still running" rejections.
- **Crash Immunity & Sleep Mode Prevention:**
  - Resolved native C++ race conditions in `libblocker_engine.so` by wrapping memory-mapped blocklist operations with recursive mutexes.
  - Fixed buffer underflow / negative index read in Aho-Corasick whole-word boundary verification that previously caused SIGSEGV crashes on certain text patterns.
  - Hardened background watchdogs (`appLimitWatchdog`, `appBlockWatchdog`) with structured exception handlers so uncaught runtime exceptions never kill the main thread.
  - Added global `UncaughtExceptionHandler` and auto-revival logic in `BlockerForegroundService` to prevent Android from flagging the app as crashy or putting it into deep sleep.
- **Power Off Prevention Cycle Toggle Fix:**
  - Fixed a critical false-positive bug where toggling off "Prevent Power off & Restart" still prevented the user from turning off or rebooting their phone.
  - Power menu and shutdown dialogs now properly honor the disabled state and 2-hour delay unlock window without being misidentified as scheduled power events.

### Features Added:
- **Reddit NSFW Content Interception (Default ON):**
  - Intercepts Reddit's 18+ interstitial warning screens and prompts ("This community is 18+", "NSFW content").
  - Detects NSFW badges, tags, and posts, automatically executing a back navigation action and displaying the protection overlay.
- **Blocking Latency Reduction & Accuracy Enhancement:**
  - In-memory caching for launcher packages completely eliminates expensive synchronous `packageManager.queryIntentActivities` Binder IPC calls on every touch/click event.
  - Moved granular social media shields (Facebook, Instagram, YouTube, Reddit) to top-priority execution ahead of window content throttles.
  - Reduced content scanning interval (`SCAN_GAP_MS`) from 1000ms to 250ms for responsive content blocking without perceptible lag.
  - Resolved C++ ASCII whole-word boundary verification bug that treated uppercase ASCII characters as word boundaries (fixing compound word false positives such as "PORNSTAR").
  - Implemented whitelist shielding integration with the native engine to protect educational and technical terms (e.g., "sex education", "action cam", "camera", "essex").
- **UI Modernization & Low-End Device Responsiveness:**
  - Modernized React Native dashboard with refined typography, sleek 2x2 metric grid, and real-time protection health indicators.
  - Added dedicated Distraction Shields management for Facebook Reels & Videos and Reddit Mature Content Lockdown with persistent enforcement badges.
  - Implemented SectionList virtualization (`initialNumToRender`, `maxToRenderPerBatch`, `windowSize`, `removeClippedSubviews`) in App Blocker to eliminate scroll stutter and frame drops on budget devices (e.g., Infinix Hot 30i).
  - Preserved strict focus and study mode lockdown in the React Native UI.

---

## v1.0.6.5

**Release Date:** October 2026  
**Version:** 1.0.6.5  
**Build:** 33

### Zero-Latency Press-and-Hold Defense & Destructive Shortcut Shield
- **0ms Instant Press-and-Hold Blocking on Launchers (BlockerHero Philosophy):**
  - Blocks press-and-hold (long-press) exclusively for the Blocker app icon across all Android launchers (Transsion HiOS/XOS, Samsung OneUI, Pixel, MIUI, Nova, Lawnchair, etc.).
  - Other apps on the device remain 100% interactive (can be long-pressed, rearranged, uninstalled, or inspected normally).
  - Normal single-tap to open Blocker works instantly without hindrance.
  - Eliminated OS-level delivery delay: reduced `android:notificationTimeout` from `50ms` to `0ms` and enabled `TYPE_VIEW_LONG_CLICKED` in service configuration.
  - Moved launcher detection to the very first line of `onAccessibilityEvent` for sub-millisecond evaluation with pure in-memory string matching (eliminating synchronous Binder IPC roundtrips).
  - Fires `GLOBAL_ACTION_BACK` and `GLOBAL_ACTION_HOME` in under a millisecond, collapsing any launcher popup/context menu and aborting drag gestures before drop targets or "App info" shortcuts can render.
- **Launcher Popup & Destructive Shortcut Intercept:**
  - If a launcher context menu or drop target ("App info", "Uninstall", "Delete", "Remove") is clicked, it is instantly intercepted and dismissed.
- **Settings App Info Destructive Action Shield:**
  - Intercepts clicks on "Uninstall", "Disable", "Force stop", "Clear storage", and "Deactivate" inside App Info in 0ms, preventing fast-finger bypasses.
  - Debounce delays removed from auto-cancel and kick actions so 100% of detection events execute immediately.

### Instant Zero-Latency Browser Interception (BlockerHero Benchmark)
- **Pre-bundled Binary Blocklist Asset (`blocklist.bin`):** Pre-compiles all 9,355 adult domains and 59 keywords into an 81.6 KB flat binary embedded in APK assets. Extracted and memory-mapped (`mmap`) into C++ memory in 0.5ms on service start with zero dependency on React Native JS runtime.
- **Stage 0 Browser Gatekeeper:** Browser URL inspection runs at line 1 of `onAccessibilityEvent` ahead of any 75ms throttles, usage logging, or settings checks.
- **Zero-IPC Event Source Fast Path (`ev.source`):** Directly reads the address bar node from the event source on URL updates, bypassing the expensive 15–35ms `rootInActiveWindow` Binder IPC traversal.
- **100% Solid Obsidian Blackout Shield (`0xFF070512`):** Covers the entire screen in pure opaque obsidian in 0ms on the current VSYNC, eliminating photon bleed and transparency leaks.
- **Zero-Delay Tab Ejection:** Replaced the legacy 300ms `goToGoogle` simulation (`ACTION_CLICK` -> 150ms -> `ACTION_SET_TEXT` -> 150ms -> `ACTION_IME_ENTER`) with immediate `GLOBAL_ACTION_BACK` at 0ms and a backup ejection at 80ms.
- **600ms Transient Cooldown:** Tuned `quietUntil` from 5000ms to 600ms so subsequent adult tabs are protected immediately.

### Headless Native C++ Engine & Memory Footprint Optimization
- **Mmap Flat Binary Search (`libblocker_engine.so`):** Compiled for `armeabi-v7a` (14KB) and `arm64-v8a` (20KB). Implements branchless FNV-1a 64-bit sorted domain binary search and flat Aho-Corasick automaton with zero heap allocations on hot path.
- **Zero-Copy JNI Primitive Passing:** Reusable pre-allocated `CharArray` buffers eliminate JVM garbage collection churn.
- **Decoupled Background Execution:** React Native JS host (`reactNativeHost`) is lazily instantiated, keeping background RAM usage under 8MB on 1GB RAM devices.

### Bilingual Blocker Popup Overlays (English & বাংলা)
- **Initial Language Selection (Step 0):** Users choose between English and বাংলা with live Quranic preview cards before setting up system permissions.
- **Dedicated Popup Messages Language Card in Settings:** Users can switch popup language at any time in `SettingsScreen.tsx`.
- **Authentic Islamic Translations in Bengali:**
  - Quranic verses (Surah Al-Alaq 96:14, Al-Isra 17:36, An-Nur 24:30, An-Nisa 4:1, Al-Isra 17:34) and Hadiths (Sahih al-Bukhari 6412) translated with reverent, accurate Islamic Bengali phrasing.
  - Headings (`"আল্লাহকে ভয় করুন"`), Subheadings (`"আপনার আখিরাত ধ্বংস করবেন না"`), and Buttons (`"আস্তাগফিরুল্লাহ"`, `"বুঝেছি"`, `"পড়াশোনায় ফিরুন"`).
- **Scope Restriction:** Localization strictly applies to blocker popup warning overlays; main application UI remains in English.
- **Native HarfBuzz Shaping:** Zero external font dependencies; standard Android `TextView` natively renders Bengali typography with zero memory overhead.

---

## v1.0.6.4
**Version:** 1.0.6.4  
**Build:** 32

### Hardware-Level Anti-Tamper & Power Lockdown
- **Hardware Anti-Tamper Enforcement (`DISALLOW_SAFE_BOOT` via Device Owner):**
  - Resolved hardware-level anti-tamper vulnerabilities where restricted boot modes could be leveraged to bypass protection.
  - When provisioned as Device Owner, Blocker automatically enforces `UserManager.DISALLOW_SAFE_BOOT` through `DevicePolicyManager.addUserRestriction()`.
  - Automatically verified and applied on device boot (`BootReceiver`), package update (`MY_PACKAGE_REPLACED`), Device Admin/Owner activation (`BlockerDeviceAdminReceiver`), app startup (`BlockerNativeModule`), Accessibility Service connection, and Foreground Service start (`BlockerForegroundService`).
  - Wrapped safely in error guards so regular Device Admin functionality remains fully intact and unaffected.
- **Scheduled Power Off Prevention & Auto-Cancellation:**
  - Prevents users from scheduling an automated shutdown (e.g. 1 minute later) to bypass delay timers or power restrictions.
  - Intercepts and blocks access to "Scheduled power on/off", "Auto power off", and "Auto restart" configuration screens across MediaTek (`com.mediatek.schpwronoff`), Transsion (Infinix/Tecno), Xiaomi, Samsung, and ColorOS.
  - Actively intercepts scheduled shutdown countdown dialogs, automatically clicks "Cancel" / "Dismiss", sends back commands, and kicks to home to prevent the phone from powering down.
  - When provisioned as Device Owner, automatically freezes and hides scheduled power-off packages so RTC hardware alarms cannot trigger.
- **Prevent Power off & Restart Shield (2-Hour Cooldown Delay):**
  - Added an active barrier in the Accessibility Service that immediately intercepts and dismisses the on-screen Power Menu (Global Actions dialog) across AOSP, Samsung, Transsion (Infinix/Tecno), Xiaomi, and ColorOS devices.
  - Instantly fires back/collapse actions the moment the power menu dialog is summoned, preventing users from tapping "Power off" or "Restart".
  - Can be toggled from Settings under the Uninstall & Settings Shield card.
  - Turning ON takes effect immediately. Turning OFF is protected behind a **2-hour delay timer** (`power_menu`), giving the user a cool-off window to reconsider and stay focused before the change can be confirmed.
- **Deactivate Device Owner in Settings with Anti-Tamper Lock Protection:**
  - Added Device Owner status indicator ("Active" / "Inactive") in the Settings screen under the Uninstall & Settings Shield section.
  - When Device Owner is active, provides a "Deactivate" action.
  - Immediate deactivation is strictly prevented while master protection or uninstall shield is active, or while any lock/cooldown timer is running.
  - Deactivation requests queue into the tamper-resistant countdown delay timer (`device_owner`), requiring confirmation only after the cooldown delay finishes.
  - Deactivation cleanly unhides packages and removes restrictions before calling `dpm.clearDeviceOwnerApp()`.

---

## v1.0.6.3

**Release Date:** October 2026  
**Version:** 1.0.6.3  
**Build:** 28

### Security & Blocking Engine Hardening
- **Unconditional App Kick Defense (Zero-Debounce Kick):**
  - Resolved an issue where rapidly launching a blocked game/app from the home screen or recents menu could bypass blocking: previously, the 700ms debounce guard was evaluated before kicking, allowing rapid repeated app launches to slip past.
  - The kick action (`GLOBAL_ACTION_BACK` + `kickToHome()`) is now executed **unconditionally on 100% of detections** with zero debounce delay. The 700ms debounce window is strictly reserved for UI overlays and statistics counting.
- **Background Process Termination (`killBackgroundProcesses`):**
  - When a blocked app or game is kicked out, Blocker automatically terminates its background processes via `ActivityManager.killBackgroundProcesses(pkg)` with permission `KILL_BACKGROUND_PROCESSES`.
  - Prevents intensive native games (Unity, Unreal Engine, OpenGL/Vulkan) from remaining active in the background, keeping audio running, or lingering in device RAM.
- **Continuous Active-Window Watchdog (`appBlockWatchdog`):**
  - Added a dedicated 350ms continuous polling watchdog that inspects `rootInActiveWindow` and `currentFgPkg`.
  - Ensures that even if a full-screen hardware-accelerated game bypasses or silences accessibility UI event dispatches, the watchdog immediately detects the foreground package and kicks the user back home.
- **Immediate Top-Priority Event Intercept:**
  - Placed blocked app checks at the top of `onAccessibilityEvent` directly after interactive checks, avoiding any 75ms throttling or downstream view processing delays.

---

## v1.0.6.2

**Release Date:** October 2026  
**Version:** 1.0.6.2  
**Build:** 24

### Security & Anti-Tamper Hardening
- **Universal App Hiding & Freezer Defense (`guardAppHidingAndFreezer`):**
  - Defeats package hibernation and freezing bypasses across all Android OEM launchers and privacy suites where hiding Blocker suspended the package and killed the Accessibility Service.
  - **Comprehensive Multi-OEM Coverage:**
    - **Samsung One UI:** Traps Home screen "Hide apps on Home and Apps screens" (`HideAppsActivity`, `HideAppsSettingActivity`) and drawer long-press popups.
    - **Xiaomi / Redmi / POCO (HyperOS & MIUI):** Intercepts Security app "Hidden apps" (`com.miui.securitycenter`, `AppLockHiddenAppsActivity`) and MIUI Home drawer hide gestures.
    - **OnePlus / Oppo / Realme (OxygenOS, ColorOS, Realme UI):** Blocks Privacy "Hide apps" (`com.coloros.safecenter`, `com.oplus.safecenter`, `HideAppActivity`).
    - **Vivo / iQOO (Funtouch OS & OriginOS):** Intercepts Privacy and App Encryption "Hide App" (`com.vivo.permissionmanager`, `SoftHideActivity`).
    - **Transsion (Infinix XOS & Tecno HiOS):** Intercepts XOS Launcher Desktop Settings, XHide (`com.xui.xhide`), and App Freezer (`com.transsion.freezer`).
    - **Huawei & Honor (EMUI & MagicOS):** Intercepts PrivateSpace and hidden application settings (`com.huawei.systemmanager`, `com.hihonor.systemmanager`).
    - **Stock & Third-Party Launchers:** Covers Pixel Launcher, Nothing Launcher, Motorola Launcher, Nova Launcher, Lawnchair, Microsoft Launcher, Niagara Launcher, and Smart Launcher.
  - **Multi-Tier Defense Architecture:**
    1. **Desktop & Drawer Long-Press Interception:** Intercepts `TYPE_VIEW_LONG_CLICKED` on Blocker's icon on the launcher desktop and drawer, kicking immediately to home and preventing the context menu (Hide / Freeze / Uninstall / Drag) from appearing. Regular taps (`TYPE_VIEW_CLICKED`) continue to launch Blocker normally.
    2. **Destructive Action Interception:** Intercepts clicks on "Hide", "Freeze", "Send to Freezer", "Disable", or "Uninstall" in launcher popups.
    3. **Screen & Activity Interception:** Detects and kicks users out of hidden app configuration screens, App Freezer, and XHide.
    4. **Multi-Select Picker Protection:** Proactively intercepts taps on Blocker's row or toggle switch inside any app hiding or freezing list.

---

## v1.0.6.1

**Release Date:** October 2026  
**Version:** 1.0.6.1  
**Build:** 19

### Security Hardening & Audit Mitigations
- **Monotonic Hardware Time Tracking (`SecureTime`):**
  - Replaced vulnerable wall-clock checks with hardware uptime tracking via `SystemClock.elapsedRealtime()`.
  - Persists monotonic hardware anchors to prevent timer-bypass exploits via ADB (`date -s`), NTP changes, or SIM removal.
- **HMAC-SHA256 State Integrity Verification:**
  - Enforced cryptographic HMAC-SHA256 checksums (`computeIntegrityHmac`) across critical SharedPreferences keys.
  - Automatically detects and reverts manual file edits or root manipulation.
- **Code Signing Certificate Verification:**
  - Enforces cryptographic package signature checks (`GET_SIGNING_CERTIFICATES` / `GET_SIGNATURES`) on downloaded updates in `launchInstallIntent()` matching the currently installed package.
- **Device Admin Deactivation Mitigation:**
  - Closes the deactivation window in `onDisableRequested()` with immediate back/home actions and dialog cancellation.
  - Automatically prompts immediate re-activation and posts a high-priority alert notification (ID 1002) if disabled.
- **Reboot Accessibility Shield:**
  - `BootReceiver` checks `Settings.Secure` on boot and package replacement.
  - Automatically restores the Accessibility Service or posts high-priority alert notification 1003 if inactive.
- **Memory & Resource Safety:**
  - Capped `collectText` recursion depth to 16 with guaranteed `recycle()` calls across all accessibility node walks.
  - Enforced 2MB size cap and JSON validation on backup state restoration.

### Performance & User Experience
- **0ms Instantaneous Block Overlay:**
  - Unified scrim and card into a single-window `FrameLayout` overlay displayed synchronously before the Home action kicks, eliminating overlay delay and IPC latency.
  - Short-circuited `guardBlockerAppInfo` for non-settings applications, saving 50-100ms on every accessibility event.
- **Restored Facebook Reels & Scrollable Video Interception with Newsfeed Guard:**
  - Blocks dedicated full-screen Reels viewer playback, dedicated Reels/Video tabs, and the full-screen scrollable video viewer (ChannelFeed / Warion) launched from newsfeed video clicks.
  - Safely protects normal newsfeed browsing (posts, status updates, stories, header search) from false exits.
- **Opt-In Granular Distraction Shields:**
  - Facebook Reels, Instagram Reels, Instagram Search, and YouTube Shorts now default to **OFF (`false`)**, giving users complete choice over what to block in Focus Mode > Distraction Shields.
- **Study Mode Emergency Exit:**
  - Restored immediate emergency unlock via 4-second long-press, properly disabling DND, unmuting audio streams, and resetting active study blocks without delay timer queue trapping.
- **Intelligent 2-Hour Update Check Cycle:**
  - Automated update checks now run on an active 2-hour cycle (in both foreground app lifecycle and persistent background service) instead of 24 hours.
  - When a new update is detected, the user is notified and the cycle backs off to 24 hours if not updated immediately to avoid spam. Resets back to 2 hours once updated.

---

## v1.0.6

**Release Date:** October 2026  
**Version:** 1.0.6  
**Build:** 12

### Changes & Fixes
- **Unrestricted Background Service Access:**
  - Whitelisted battery optimization intents (`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS`) so users can grant background execution without being blocked by App Info protection.
- **Do Not Disturb Permission Exemption:**
  - Whitelisted DND notification policy access (`ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS`) to allow silent mode enforcement during study sessions.
- **Instant 0ms App Info Tamper Protection:**
  - Eliminated high-overhead Binder IPC lookups during settings navigation that previously caused touch latency when viewing installed apps.
  - Restored instantaneous, single-frame exit (`GLOBAL_ACTION_BACK`) when tapping Blocker in the system App List.
- **Date & Time Tamper Protection:**
  - Closed vulnerability where users could advance the device clock in Android Settings to bypass multi-day delayed unlock timers.
  - Implemented dual-layer protection (instant window interception + continuous screen scanner) that immediately locks out Date & Time settings while Protection Mode or Study Mode is active.
- **Lockout Stability & Zero Minimize/Reopen Loops:**
  - Differentiated navigation bar touches from notification shade expansions in `com.android.systemui`, preventing accidental minimization during active sessions.
  - Debounced home screen launcher navigation to bring Blocker smoothly to the front during active lockdown sessions without thrashing.
  - Intercepted Android hardware back buttons and edge gestures with `BackHandler`.
- **Notification Shade & Quick Settings Collapse:**
  - Automated panel collapsing via `StatusBarManager.collapsePanels()` and `GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE` prevents pulling down the notification shade, blocking unauthorized toggling of Wi-Fi, mobile data, or airplane mode.
- **Removed AI Aesthetics:**
  - Purged all flare/sparkle icons across the interface, replacing them with clean academic icons (`BookOpen`, `Bookmark`).

---

## v1.0.5

**Release Date:** October 2026  
**Version:** 1.0.5  
**Build:** 10

### Features
- **Pomodoro Study Mode:**
  - Added aggressive full-phone lockdown mode integrated into the Focus page.
  - Customizable focus cycles (15m-180m), rest breaks (3m-15m), and session rounds (1-6).
  - All apps, home launcher, settings, and navigation blocked during study sessions.
  - Complete silencing: DND (`INTERRUPTION_FILTER_NONE`) and zeroed volume streams.
  - Interactive Wi-Fi controls: monitor and toggle Wi-Fi directly within Blocker without breaking lockdown.
  - Emergency safeguard: dialer and emergency telecom services explicitly whitelisted.

---

## v1.0.4

**Release Date:** October 2026  
**Version:** 1.0.4  
**Build:** 8

### Fixes & Enhancements
- **Facebook Scrolling Fix:**
  - Resolved an issue where scrolling through Facebook newsfeed videos triggered erroneous back actions.
- **In-App Updater Enhancements:**
  - Monotonic `versionCode` calculation to prevent `INSTALL_FAILED_VERSION_DOWNGRADE` errors.
  - Pre-install package verification and on-demand cache purge in settings.
- **Focus Schedule Stability:**
  - Prevented schedule editing resets during background state sync.

---

## v1.0.3.1

**Release Date:** October 2026  
**Version:** 1.0.3.1  
**Build:** 5

### Improvements
- Persistent sticky foreground service for OEM background killer defense.
- Accurate daily per-app usage limits via `UsageStatsManager`.
- Per-schedule focus allowed apps list.
- Improved color palette and native system time picker integration.

---

## v1.0.3

**Release Date:** October 2026  
**Version:** 1.0.3  
**Build:** 3

### Security
- Instant exit from App Info page inside Settings.
- Hardened Device Administrator anti-tamper checks.
- Prevented uninstallation attempts while Protection Mode is active.

---

## v1.0.2

**Release Date:** October 2026  
**Version:** 1.0.2  
**Build:** 2

### Features & Security
- Integrated GitHub Releases in-app updater with automated 24-hour update checks.
- Added in-app markdown changelog viewer and direct APK installer.
- Cryptographic URL sanitization and automated storage cache cleanup.
- Enforced release vs. debug build separation to prevent accidental downgrades.

---

## v1.0.1

**Release Date:** October 2026  
**Version:** 1.0.1  
**Build:** 1

### Initial Refinements
- Added app branding and mipmap icon generation assets.
- Cleaned up navigation bar and accessibility kick timing.

---

## v1.0.0

**Release Date:** October 2026  
**Version:** 1.0.0  
**Build:** 0

### Initial Release
- Core React Native UI with bottom tab navigation.
- Native Android Accessibility Service content blocking engine.
- Browser URL bar interception across major Android web browsers.
- Local adult domain database with custom domain blocklists and keyword whitelisting.
- 1-30 day delayed unlock timers.
- Device Administrator uninstall guard.
