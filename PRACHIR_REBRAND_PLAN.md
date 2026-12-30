# Prachir Rebrand Plan (Next Version)

> **Status:** Planning only — execute in the next release after `v1.0.7.3`.  
> **Scope:** Rename app & GitHub repo from **Blocker (`Blocker-App`)** to **Prachir**, migrate the theme to the **LUNA** color palette while keeping the **zero-blur matte-satin 3D Clay** design, and replace the app icon with the new fortified-shield PNG.

---

## 1. Visual Assets & Brand Identity

### New Name
- **App Display Name:** `Prachir`
- **GitHub Repository Name:** `Prachir` (`shell-ninja/Prachir`)
- **APK Naming:** `Prachir-debug-<version>.apk` and `Prachir-release-<version>.apk`
- **Release Target:** Next version after `v1.0.7.3` (e.g., `v1.0.8.0` or `v2.0.0`, increment `versionCode` monotonically from `1007494` / `1107494`)

### New App Icon (PNG)
- **Uploaded Source Path:**  
  `/home/shell-ninja/.gemini/antigravity/brain/cabbfccf-110b-4596-ae2f-9a77e1357159/.user_uploaded/media_1798604047301_584e80a0.png`
- **Description:** Rounded-square fortified brick shield with crenellations and a glowing cyan inner shield checkmark, matching the LUNA palette.
- **Target Asset Path:** `assets/app-icon-source.png` (keep a backup copy of the old icon in git history).

### LUNA Color Palette
| Role | Hex | Name |
| --- | --- | --- |
| Highlight / Glow / Light Accent | `#A7EBF2` | Ice Cyan |
| Bright Mid-Accent / Active Ring | `#54ACBF` | Teal |
| Primary Interactive / Clay Mid | `#26658C` | Steel Blue |
| Elevated Surface / Deep Shade | `#023859` | Deep Ocean |
| Canvas / Darkest Shadow Anchor | `#011C40` | Midnight Navy |

---

## 2. Package Name & Upgrade Compatibility Strategy

### Recommended (Phase 1 — Safe In-Place Upgrade)
- **Keep `applicationId = "com.blocker"` and Kotlin package `com.blocker` unchanged.**
- **Why:**
  - Existing users upgrade cleanly in-place with zero data loss.
  - Existing **Device Owner** (`com.blocker/.BlockerDeviceAdminReceiver`) remains bound.
  - Existing hardcoded `com.blocker` tamper guards, `AccessibilityAutoRestoreWatchdog`, and release keystore (`keystore.properties`) continue working untouched.
- Rename only **user-facing** strings, wordmarks, icons, theme colors, APK filenames, docs, and the GitHub repository name.

### Optional Later (Phase 2 — Full Package Rename)
- Only if a clean break is desired: migrate `applicationId` / `namespace` to `com.prachir`.
- **Warning:** Breaks in-place updates from `com.blocker`, requires uninstalling the old app, resetting Device Owner, and re-granting all permissions. Requires updating every `com.blocker` check across Kotlin, manifests, scripts (`05_install_on_phone.sh`), and unit tests.

---

## 3. LUNA -> Matte-Satin 3D Clay Token Mapping

> **Clay Design Guardrails (Do Not Violate):**
> - **Zero Blur:** No `Modifier.blur(...)`, `RenderEffect.createBlurEffect(...)`, `BlurMaskFilter`, or `WindowManager.LayoutParams.FLAG_BLUR_BEHIND`.
> - Preserve `matteClayCushion`, smooth multi-stop gradients via `drawWithCache`, `18dp–22dp` corners, `16dp` padding, and native hardware `Modifier.shadow(...)`.
> - Keep **un-tinted 3D clay vector icons** (`Color.Unspecified` / `Image(...)`).
> - Keep semantic status colors distinct from LUNA blues: **Emerald** (active/safe), **Crimson** (danger/block), **Amber** (warning/missing permission).

### Dark Clay Theme (`BlockerThemeState.isDark == true`)

| Token | Current (Violet/Obsidian) | New (LUNA Dark Clay) | Notes |
| --- | --- | --- | --- |
| `CanvasBg` | `#0E111A` | `#011C40` | Midnight Navy canvas |
| `CardSurface` / `CardBody` | `#171C2B` | `#023859` | Deep Ocean raised card |
| `CardTopLeft` | `#1A2031` | `#08446B` | Soft lifted top-left bevel |
| `CardBottomRight` | `#141826` | `#022A46` | Soft lower-right shade |
| `CardSurfaceHero` / `HeroBody` | `#1D2336` / `#1C2235` | `#0A486E` | Featured/hero card |
| `HeroTopLeft` | `#21283E` | `#13567E` | Hero top-left bevel |
| `HeroBottomRight` | `#171C2C` | `#03304F` | Hero bottom shade |
| `CardSurfaceBottom` | `#131724` | `#022644` | Bottom dock surface |
| `CardSurfaceSecondary` / `WellBody` | `#111521` | `#012240` | Recessed/debossed well |
| `TrackMuted` | `#23293D` | `#0B3F61` | Inactive progress tracks |
| `HairlineBorder` | `White 8%` | `#A7EBF2` at `10%` | Subtle icy micro-rim |
| `ActiveBorder` | `#8F6BFF 30%` | `#54ACBF` at `38%` | Active card rim |
| `AccentPrimary` / `PrimaryMid` | `#7C53FA` | `#26658C` | Steel Blue primary CTA |
| `AccentSecondary` / `PrimaryTopLeft` | `#8F6BFF` | `#54ACBF` | Teal top-left highlight |
| `AccentDeep` / `PrimaryBottomRight` | `#6339E3` | `#0E4569` | Deep ocean bevel |
| `PrimaryShadowAmbient` | `#5D34E0` | `#011530` | Soft navy shadow |
| `PrimaryShadowSpot` | `#4C24CC` | `#011026` | Deep spot shadow |
| `PrimaryInnerShadow` | `#2E1280` | `#011C40` | Inner clay press shade |
| `AccentChipBody` | `#2B234A` | `#0A4463` | Teal-navy chip surface |
| `AccentChipText` | `#C4B5FD` | `#A7EBF2` | Ice Cyan chip text |
| `NeutralChipBody` | `#22283C` | `#06304F` | Neutral dark clay chip |
| `NeutralChipText` | `#C7C2DF` | `#CFE7EE` | Soft ice-grey label |
| `TileViolet` | `#262A42` | `#0A4261` | Icon tile pad |
| `TextPrimary` | `#F8FAFC` | `#F0F9FC` | Crisp ice-white text |
| `TextSecondary` | `#94A3B8` | `#9AC6D4` | Muted cyan-grey |
| `TextMuted` | `#64748B` | `#608EA0` | Subtle caption text |
| `BlackoutShield` | `#0E111A` | `#011C40` | Overlay/shield background |

### Light Clay Theme (`BlockerThemeState.isDark == false`)

| Token | Current | New (LUNA Light Clay) | Notes |
| --- | --- | --- | --- |
| `CanvasBg` | `#F4F6FB` | `#EEF7FA` | Soft ice-tinted canvas |
| `CardSurface` / `CardBody` | `#FFFFFF` | `#FFFFFF` | Clean raised clay card |
| `CardBottomRight` | `#F8FAFF` | `#F2F9FC` | Gentle cyan-white shade |
| `CardSurfaceHero` / `HeroBody` | `#F8FAFF` | `#F0F9FC` | Hero surface |
| `HeroBottomRight` | `#EFF3FC` | `#E1F2F7` | Soft teal-ice bevel |
| `CardSurfaceSecondary` / `WellBody` | `#E9EEF7` | `#DFF0F5` | Debossed well |
| `TrackMuted` | `#E2E8F0` | `#D2E7EE` | Progress track |
| `HairlineBorder` | `#CBD5E1 55%` | `#54ACBF` at `24%` | Subtle rim |
| `AccentPrimary` | `#7C53FA` | `#26658C` | High-contrast Steel Blue |
| `AccentChipBody` | `#EDE9FE` | `#DAF4F7` | Light Ice Cyan chip |
| `AccentChipText` | `#5B21B6` | `#023859` | Deep Ocean chip label |
| `TileViolet` | `#EDE9FE` | `#DAF4F7` | Icon tile pad |
| `TextPrimary` | `#111827` | `#011C40` | Midnight Navy text |
| `TextSecondary` | `#64748B` | `#2B5B73` | Muted ocean text |
| `TextMuted` | `#94A3B8` | `#5D8699` | Caption text |

### Color Files to Update
1. `source/android/ui/theme/NordicPalette.kt`
2. `source/android/ui/theme/Theme.kt`
3. `source/android/ui/components/ClayComponents.kt`
4. Hardcoded hex audit in:
   - `source/android/ui/components/NordicTextures.kt`
   - `source/android/ui/components/CyberComponents.kt`
   - `source/android/ui/screens/HomeScreen.kt`
   - `source/android/ui/screens/SettingsScreen.kt`
   - `source/android/ui/screens/DailyAppUsageView.kt`
   - Optional: update bottom-nav/email 3D vector gradients (`source/android/res/drawable/ic_nav_*_3d.xml`) to harmonize with LUNA (`#A7EBF2` / `#54ACBF` / `#26658C` / `#023859`) while keeping `ic_mail_3d.xml` clearly recognizable.

---

## 4. App Icon Generation Checklist

1. Copy uploaded PNG to `assets/app-icon-source.png`.
2. Resize cleanly (high-quality Lanczos resampling) to generate both `ic_launcher.png` and `ic_launcher_round.png` in:
   - `project/android/app/src/main/res/mipmap-mdpi/` (`48x48`)
   - `project/android/app/src/main/res/mipmap-hdpi/` (`72x72`)
   - `project/android/app/src/main/res/mipmap-xhdpi/` (`96x96`)
   - `project/android/app/src/main/res/mipmap-xxhdpi/` (`144x144`)
   - `project/android/app/src/main/res/mipmap-xxxhdpi/` (`192x192`)
3. For `ic_launcher_round.png`, apply a crisp circular mask so round launchers look clean without clipped corners.
4. Optionally add `mipmap-anydpi-v26/ic_launcher.xml` (adaptive icon) with `#011C40` background if targeting Android 8+ launcher shape consistency.
5. Check `patch_android.py` and `build_apk.sh` to ensure no step overwrites the new icons with old ones.

---

## 5. App Rename Checklist (`Blocker` -> `Prachir`)

- [x] `project/android/app/src/main/res/values/strings.xml`:
  - `app_name` -> `Prachir`
  - `a11y_desc` -> update `"Blocker"` to `"Prachir"`
- [x] `source/android/ui/components/NordicGauges.kt`:
  - `BrandTopBar` wordmark -> `PRACHIR`
- [x] `source/android/ui/screens/SettingsScreen.kt`:
  - Support email subject -> `"Prachir App v${BuildConfig.VERSION_NAME} - Support"`
  - Diagnostics export header & backup UI labels -> `Prachir`
- [x] Overlays & Notifications (`BlockedFullPageOverlay.kt`, `SiteLimitHalfwayToastOverlay.kt`, `BlockerForegroundService.kt`, `AccessibilityPauseGuardService.kt`, etc.):
  - Replace user-facing `"Blocker"` strings with `"Prachir"` (do **not** change SharedPreferences keys, intent actions, or tamper-detection identifiers unless intentionally migrating them).
- [x] Build & version files:
  - `VERSION`
  - `source/src/data/appVersion.ts`
  - `project/android/app/build.gradle` (bump `versionName` and `versionCode`; keep `applicationId "com.blocker"` for Phase 1)
  - `build_apk.sh` & `05_install_on_phone.sh` (APK filenames -> `Prachir-debug-<ver>.apk`, `Prachir-release-<ver>.apk`)
- [x] Documentation:
  - `README.md` (title, description, icon, screenshots note, APK filenames, GitHub links)
  - `RELEASE_NOTES.md` (new version section documenting the rebrand, LUNA clay theme, and new icon)
  - `GUIDE.md` & `APP_KNOWLEDGE.md` (repo name & app name references)

---

## 6. GitHub Repository Rename Checklist (`Blocker-App` -> `Prachir`)

1. Go to GitHub -> `shell-ninja/Blocker-App` -> **Settings** -> **General** -> **Repository name** -> rename to `Prachir`.
   - GitHub automatically redirects old URLs and git remotes for continuity.
2. Update local git remote:
   ```bash
   git remote set-url origin git@github.com:shell-ninja/Prachir.git
   git remote -v
   ```
3. (Optional) Rename local working directory from `Blocker-App` to `Prachir`.
4. Update all `shell-ninja/Blocker-App` references inside `README.md`, `GUIDE.md`, and scripts to `shell-ninja/Prachir`.
5. Keep existing `keystore.properties` and release `.jks` file safe and backed up (never commit them).

---

## 7. Verification Checklist (When Implementing)

1. Run `python3 patch_android.py project source`.
2. Run `./gradlew testDebugUnitTest assembleDebug assembleRelease --no-daemon` inside `project/android/`.
3. Verify all unit tests pass (`failures="0"`, `errors="0"`, `skipped="0"`).
4. Verify APK outputs exist: `apk/Prachir-debug-<ver>.apk` and `apk/Prachir-release-<ver>.apk`, signed with the release keystore.
5. Check on-device:
   - Launcher icon (both rounded-square and circular) renders cleanly.
   - Dark Clay (`#011C40` / `#023859` / `#26658C` / `#54ACBF` / `#A7EBF2`) and Light Clay (`#EEF7FA` / `#FFFFFF` / `#26658C` / `#023859`) both have crisp text contrast and zero blur.
   - Status bars, bottom navigation, `Weekly Insights`, `Health Strip`, and Settings `Appearance` toggle all look cohesive.
   - Upgrading from `v1.0.7.3` preserves settings, blocklists, site usage limits, and Device Owner (if Phase 1 keeps `applicationId = "com.blocker"`).
