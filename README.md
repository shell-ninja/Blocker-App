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

## Security & Scan Verification

- **Scanned Artifact:** `Blocker-release-1.0.7.3.apk` (signed with dedicated release keystore)
- **Current Release SHA-256 Checksum:** `c78c94781641bbe13dc61dc02de0c2b8836cd18f67b6b465e0d2283f8fb694b0`
- **Prior Scan Summary:** **0 detections** on VirusTotal (checked `December 8, 2026` on earlier v1.0.7.2 build; non-APK file scanners excluded) — [View Prior VirusTotal Report](https://www.virustotal.com/gui/file/75cb14b51d76b647cd637573b1937add6bd7453be5bc3dbd2383a36e710e40d5?nocache=1)

### How to Verify Locally
1. Download `Blocker-release-1.0.7.3.apk` from the official GitHub Releases page.
2. Compute its SHA-256 hash (`sha256sum Blocker-release-1.0.7.3.apk` on Linux/macOS or `CertUtil -hashfile Blocker-release-1.0.7.3.apk SHA256` on Windows) and confirm it matches the checksum above.
3. Search that SHA-256 hash on VirusTotal to inspect the matching report.

---

## What's New in 1.0.8.0

- **Prachir Rebrand, LUNA 3D Clay Palette & New Adaptive Icon:**
  - Rebranded visible app identity (`Prachir`), wordmark (`P R A C H I R`), notifications, overlays, support subject, and updater repository links (`shell-ninja/Prachir`) while preserving `applicationId = "com.blocker"` for seamless in-place upgrades and Device Owner continuity.
  - Migrated Dark and Light 3D Clay surfaces and accents to the **LUNA** palette (`#A7EBF2`, `#54ACBF`, `#26658C`, `#023859`, `#011C40`) with zero-blur depth.
  - Replaced app icon with the new fortified-shield artwork (`assets/prachir.png`), configuring Android Adaptive Icons (`ic_launcher_foreground.webp`, `ic_launcher_background.xml`, `ic_launcher_monochrome.xml`) plus fallback mipmaps.
- **Light-Mode Readability & System Bar Contrast:**
  - Updated semantic Light/Dark Luna text tokens (`TextPrimary`, `TextBody`, `TextSecondary`, `TextMuted`) and replaced hardcoded dark backdrops, white/pale text, borders, and icon tints across **About Protection Mode**, **Protection Confirmation**, popups/modals, **Home**, **Apps**, **Web**, and **Settings**.
  - Synced status and navigation bar icon luminance cleanly via `WindowInsetsControllerCompat` (`BlockerTheme` and `AccentGlassDialog`) and ensured `ProtectionFinalConfirmScreen` scrolls cleanly without clipping the bottom red anti-tamper warning box.
- **Top-Bar Theme Toggle, 1s Circular Wave Reveal & Protection Warning Tooltip:**
  - Replaced runtime `AppCompatDelegate.setDefaultNightMode` / repeated `enableEdgeToEdge` calls with pure reactive Jetpack Compose theme switching.
  - Upgraded `LunaClayThemeSwitch` to a continuous GPU-translated (`graphicsLayer { translationX }`) `360ms` slide with interpolated track/rim/thumb/sun/moon colors and icon rotations.
  - Added a `1000ms` (`FastOutSlowInEasing`) circular water-spread theme reveal originating from the exact live window center of the top-right Dark/Light toggle (`LayoutCoordinates.positionInWindow()` + `decorView.drawToBitmap()` + `CompositingStrategy.Offscreen` `BlendMode.Clear`), with `withFrameNanos` frame sync, animator-scale fallback, double-tap lock, and immediate `Bitmap.recycle()`.
  - Tapping the top-bar amber warning icon when Protection Mode is off routes directly to **About Protection Mode**, paired with a dismissible upward-pointing floating tooltip (`"Protection is off • Tap icon to enable"`).
- **Home `Block` Card, Settings & Web Clay UI Polish:**
  - Renamed the Home short-form blocking card header to **`Block`**, removed repeated `"Block "` prefixes (`Facebook Reels / Videos`, `Instagram Reels`, `Instagram Explore`, `YouTube Shorts`), removed per-row `(?)` icons, and consolidated all four toggle explanations into the single header `(?)` tooltip.
  - Standardized **Settings** **Backup** / **Restore** and `RestoreGateView` buttons to full pill clay corners (`RoundedCornerShape(50)`), unified the **Support & Feedback** card with shared `ClayCard` styling, and styled **Email Support** as a rounded 3D clay pill button preserving the `shellninja.sh@gmail.com` mailto + device-info intent.
  - Added shared `RecessedClayTextField` (sunken `#D4EBF2` Light / `#02233E` Dark surface with inset bevel rim and `15dp` corners) for all **Web** screen inputs, updated all Web action buttons (`Add`, `Add Limit`, `Test`, modal actions) to rounded clay pills, and replaced hardcoded dark chips/dialogs with Light/Dark reactive Luna tokens.

---

## Previously in 1.0.7.3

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
- **Custom URL Daily Usage Limits (`SiteUsageLimit` & `BlocklistScreen`):**
  - Added a **Site Usage Limits** card on the **Web** page to cap daily browsing time on specific domains or paths (e.g., `wikipedia.org`, `reddit.com/r/linux`) with `15m` / `30m` / `1h` presets, live progress bars, `Active` / `Blocked Today` badges, and automatic midnight reset.
  - Tracks active browser viewing time via `SystemClock.elapsedRealtime()` (pausing and flushing on navigation, app switch, or screen-off) with scheme-less subdomain matching (`wikipedia.org` matches `en.wikipedia.org` and `en.m.wikipedia.org`), locks active timers against editing/deletion/duplicate-subdomain bypass, and blocks the site for the rest of the day once the limit is reached.
  - Added a persisted **24-hour timed delete** button (with confirmation dialog, live `Deletes in Xh Ym` countdown, **Cancel** action, and automatic removal on expiry) while keeping the limit enforced during the countdown.
- **Unconditional System Settings Lock During Focus Mode:**
  - Hard-locks `com.android.settings` (and Vivo/iQOO settings/permission packages) across both `BlockerAccessibilityService` and `UsageStatsManager` fallback during **any** active Focus Mode session, ignoring user allowlist exclusions and marking Settings as **System Locked** in the Focus Mode app pickers.
  - Preserves the Vivo/iQOO Play Store guard (`maxOf(focusEndTimeMillis, now + 15m)` Settings lock + `AccessibilityAutoRestoreWatchdog`) and `EMERGENCY_AND_COMMS_ALLOWLIST` (Phone, Dialer, Contacts, InCallUI, SOS).
- **Halfway Notification Toast for Custom URL Limits (`SiteLimitHalfwayToastOverlay`):**
  - Displays a non-blocking, auto-dismissing (`4s`) top-of-screen `TYPE_ACCESSIBILITY_OVERLAY` toast pill once per day when active browsing reaches 50% of a custom URL's daily limit (e.g., `"Halfway on wikipedia.org • 30s left today"`), resetting automatically at local midnight.
- **Direct Boot Post-Reboot Protection & Thin Startup (`DirectBootState`, `BootReceiver`, `MainApplication`):**
  - Added `android:directBootAware="true"` to `BlockerAccessibilityService`, `BootReceiver`, and `ProtectionWatchdogService` with a Device-Protected Storage mirror (`DirectBootState`) for minimal lock flags, safe `LOCKED_BOOT_COMPLETED` / `USER_UNLOCKED` / `BOOT_COMPLETED` handling, `ForegroundServiceStartNotAllowedException` guards, and thin cold-start initialization on `Dispatchers.IO`.
  - Removed the 20-second post-boot suppression of verified Settings/Installer tamper checks (while keeping `com.android.systemui`, Keyguard, and screen-off ignored) and added a compact, dismissible **Background Reliability Warning** card in Settings with one-tap **Unrestricted Battery** and **OEM Autostart** actions.
- **3D Clay Gradient Bottom Navigation & Email Support (`BlockerAppRoot`, `SettingsScreen`):**
  - Replaced monochrome bottom navigation bar icons with crisp, un-tinted 24dp multi-stop 3D clay gradient `VectorDrawable` XMLs (`1.0f` active / `0.72f` inactive alpha).
  - Replaced WhatsApp contact with **Email Support** (`shellninja.sh@gmail.com`), featuring a 3D clay coral-red envelope icon (`ic_mail_3d.xml`), pre-filled `ACTION_SENDTO` `mailto:` intent with device/Android/app version info, and safe clipboard fallback.
- **50% & 75% Non-Blocking URL Warnings (`SiteUsageLimit`, `SiteLimitHalfwayToastOverlay`):**
  - Fires once-per-day non-blocking top `TYPE_ACCESSIBILITY_OVERLAY` toast alerts at both **50%** and **75%** of a custom URL's daily limit without overlapping on the same tick, resetting automatically at local midnight.
- **Local Weekly Insights (`WeeklyInsightsStore`, `HomeScreen`):**
  - Tracks rolling 7-day block counts, per-site limit hits, Focus Mode completion streaks, and time-of-day risk buckets locally.
  - Displays a **Weekly Insights** clay card on Home with 3 KPI tiles (`Blocks (7d)`, `Focus Streak`, `Peak Risk Time`), **Top 3 Limited Sites**, and **Blocked Attempts by Time of Day** progress bars.
- **Persistent Light / Dark / System Theme & Compact Health Strip (`BlockerTheme`, `SettingsScreen`, `HomeScreen`):**
  - Added a persistent **Appearance** (`Light` | `Dark` | `System`) toggle in Settings plus a sun/moon quick-toggle button in the top bar, syncing edge-to-edge system bars and zero-blur Light/Dark 3D clay surfaces.
  - Consolidated the Home health strip into one horizontal pill row (`Accessibility`, `Battery`, `Autostart`, `Overlay`) that collapses into a single **All Protections Active** pill once all 4 are active.

---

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
> Starting with release-signed `v1.0.7.2`, builds use a dedicated release signing certificate. Users upgrading from older debug-signed builds (or switching between Debug and Release APKs) must uninstall the previous `com.blocker` once after completing the unlock cooldown before installing `Prachir-release-1.0.8.0.apk`. All future release updates signed with the same release key will update in-place normally.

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
6. *(Optional)* **Write Secure Settings:** Allows Blocker to automatically and instantly turn off USB & Wireless debugging if enabled (`adb shell pm grant com.blocker android.permission.WRITE_SECURE_SETTINGS`).

---

## Detailed Release History

For complete release notes, changelogs, and historical version details, see [`RELEASE_NOTES.md`](RELEASE_NOTES.md).

---

## License & Credits

* **Developer:** [Shell Ninja](https://github.com/shell-ninja)
