# Prachir Release Notes

> [!IMPORTANT]
> ## **⚠️ IMPORTANT UPGRADE NOTICE: APP & PACKAGE RENAMED (`com.blocker` → `com.prachir`)**
>
> **Blocker is now Prachir, and its Android package ID has changed from `com.blocker` to `com.prachir`.**
>
> **Because the package ID changed, Android will NOT overwrite or upgrade your existing `com.blocker` installation automatically — installing this APK without removing the old app will leave TWO separate blocker apps on your phone and cause conflicts.**
>
> ### **Follow these 4 steps to upgrade safely without losing your settings:**
> 1. **BACK UP YOUR SETTINGS FIRST:** Open your existing **Blocker (`com.blocker`)** app → **Settings → Backup & Restore → Backup**, and save the `.json` backup file.
> 2. **TURN OFF PROTECTION & UNINSTALL THE OLD APP (`com.blocker`):** Complete any active lock/cooldown, disable **Device Admin** and **Accessibility** (if **Device Owner** was enabled, run `adb shell dpm remove-active-admin com.blocker/.BlockerDeviceAdminReceiver`), then **uninstall the old `com.blocker` app**.
> 3. **INSTALL PRACHIR (`com.prachir`):** Install the new `Prachir-release-1.0.8.0.apk`.
> 4. **RESTORE & RE-GRANT PERMISSIONS:** Open **Prachir**, re-grant Android permissions (**Accessibility**, **Overlay**, **Usage Access**, **Battery Optimization**, etc.), then go to **Settings → Backup & Restore → Restore** to load your saved `.json` backup.  
> *(Note: Optional ADB permission commands now use `com.prachir`, e.g. `adb shell pm grant com.prachir android.permission.WRITE_SECURE_SETTINGS` and `adb shell dpm set-device-owner com.prachir/.BlockerDeviceAdminReceiver`.)*

---

This document contains release notes, changelogs, and notable changes for all releases of Prachir (formerly Blocker).

---

## v1.0.8.0 (Current Release — Prachir Rebrand)

**Version:** 1.0.8.0  
**Build:** `versionCode`: `1008000` debug / `1108000` release (`versionName`: `"1.0.8.0"`)  
**Package ID:** `com.prachir` *(migrated from `com.blocker` — see the **Important Upgrade Notice** at the top before installing)*

### Release Highlights:
- **Rebranded & Migrated Package ID to Prachir (`com.prachir`):**
  - Migrated Android `applicationId`, `namespace`, Kotlin/JNI packages, manifest components, build scripts, and documentation from `com.blocker` to **`com.prachir`**, alongside the visible app name (`Prachir`), wordmark (`P R A C H I R`), notifications, overlays, updater repository URLs (`shell-ninja/Prachir`), and support email subject.
- **LUNA Matte-Satin 3D Clay Theme:**
  - Migrated Dark and Light Clay design tokens to the **LUNA** palette (`#A7EBF2` Ice Cyan, `#54ACBF` Teal, `#26658C` Steel Blue, `#023859` Deep Ocean, `#011C40` Midnight Navy) while preserving the zero-blur matte-satin 3D Clay aesthetic and semantic status colors.
- **New Fortified-Shield App Icon + Adaptive Icons:**
  - Generated crisp Adaptive Icons (`ic_launcher_foreground.webp`, `ic_launcher_background.xml`, `ic_launcher_monochrome.xml`) plus legacy fallback mipmaps and in-app logo from `assets/prachir.png`.

---

## v1.0.7.3

**Release Date:** December 24, 2026  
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
- **Custom URL Daily Usage Limits (`SiteUsageLimit`, `BlocklistScreen`, `BlockerAccessibilityService`):**
  - Added a **Site Usage Limits** card on the **Web** page to cap daily time on specific allowed domains or paths (e.g., `wikipedia.org`, `reddit.com/r/linux`) with `15m` / `30m` / `1h` presets, live progress bars, `Active` / `Blocked Today` badges, and automatic local-midnight reset.
  - Tracks active browser time via `SystemClock.elapsedRealtime()` (pausing and flushing on navigation, app switch, or screen-off) with normalized scheme-less subdomain matching (`wikipedia.org` -> `en.wikipedia.org`, `en.m.wikipedia.org`), locks active timers against editing/deletion/subdomain-conflict overwrites, and blocks the site for the rest of the day once the limit is reached.
  - Added a persisted **24-hour timed delete** button (confirmation dialog, live countdown badge, **Cancel** button, and automatic deletion on expiry) while keeping the limit enforced during the countdown.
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
  - Added `seventyFiveNotifiedToday` (default `false`, reset at local midnight) and non-blocking top `TYPE_ACCESSIBILITY_OVERLAY` toast alerts at both **50%** and **75%** of a custom URL's daily limit without stacking on the same tick.
- **Local Weekly Insights (`WeeklyInsightsStore`, `HomeScreen`):**
  - Added rolling 7-day local insights tracking (`blocksPrevented`, `siteLimitHits`, `focusSessionCompleted`, time-of-day buckets, `focusStreakDays`, `peakRiskTime`).
  - Added a **Weekly Insights** clay card on Home with 3 KPI tiles (`Blocks (7d)`, `Focus Streak`, `Peak Risk Time`), **Top 3 Limited Sites**, and **Blocked Attempts by Time of Day** horizontal progress bars.
- **Persistent Light / Dark / System Theme & Compact Health Strip (`BlockerTheme`, `SettingsScreen`, `HomeScreen`):**
  - Added a persistent **Appearance** (`Light` | `Dark` | `System`) segmented toggle in Settings plus a sun/moon quick toggle in `BrandTopBar`, syncing edge-to-edge system bars and zero-blur Light/Dark 3D clay surfaces.
  - Consolidated the Home health strip into one horizontal pill row (`Accessibility`, `Battery`, `Autostart`, `Overlay`) collapsing into **All Protections Active** when all 4 are active.

---