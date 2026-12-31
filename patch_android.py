#!/usr/bin/env python3
"""Copies the Blocker sources into a fresh React Native 0.73 project and patches its Android files.
Usage: patch_android.py <project_dir> <source_dir>   (safe to run more than once)"""
import re
import shutil
import sys
from pathlib import Path

proj, src = Path(sys.argv[1]).resolve(), Path(sys.argv[2]).resolve()
here = Path(__file__).resolve().parent
main = proj / "android" / "app" / "src" / "main"
warnings = []


def read(p): return p.read_text(encoding="utf-8")
def write(p, t): p.write_text(t, encoding="utf-8")


# 1. JS side (legacy RN support, skipped in Pure Kotlin)
if (src / "App.tsx").exists():
    shutil.copy(src / "App.tsx", proj / "App.tsx")
if (src / "src").exists():
    shutil.copytree(src / "src", proj / "src", dirs_exist_ok=True)

# 2. Kotlin files (migrate legacy com.blocker package directory to com.prachir if needed)
legacy_main_pkg_dir = main / "java" / "com" / "blocker"
target_main_pkg_dir = main / "java" / "com" / "prachir"
if legacy_main_pkg_dir.exists() and not target_main_pkg_dir.exists():
    target_main_pkg_dir.parent.mkdir(parents=True, exist_ok=True)
    shutil.move(str(legacy_main_pkg_dir), str(target_main_pkg_dir))
elif legacy_main_pkg_dir.exists() and target_main_pkg_dir.exists():
    shutil.rmtree(legacy_main_pkg_dir)

legacy_test_pkg_dir = proj / "android" / "app" / "src" / "test" / "java" / "com" / "blocker"
if legacy_test_pkg_dir.exists():
    shutil.rmtree(legacy_test_pkg_dir)

app_kt = next(main.glob("java/**/MainApplication.kt"), None)
if app_kt is None:
    sys.exit("ERROR: MainApplication.kt not found.")
pkg = "com.prachir"
for kt in (src / "android").glob("*.kt"):
    write(app_kt.parent / kt.name, re.sub(r"^package\s+[\w.]+", f"package {pkg}", read(kt), count=1, flags=re.M))
for obsolete_file in ["AccessibilityOffUninstallGuardService.kt", "AccessibilityPauseManager.kt", "UninstallShieldOverlay.kt", "DeveloperOptionsMuteOverlay.kt"]:
    stale = app_kt.parent / obsolete_file
    if stale.exists():
        stale.unlink()
for ks in (src / "android").glob("*.keystore"):
    shutil.copy(ks, proj / "android" / "app" / ks.name)
for sub in ["data", "ui", "engine"]:
    subdir = src / "android" / sub
    if subdir.exists():
        shutil.copytree(subdir, app_kt.parent / sub, dirs_exist_ok=True)

proguard_src = src / "android" / "proguard-rules.pro"
if proguard_src.exists():
    shutil.copy2(proguard_src, proj / "android" / "app" / "proguard-rules.pro")

unit_test_src = src / "android" / "test"
if unit_test_src.exists():
    shutil.copytree(unit_test_src, proj / "android" / "app" / "src" / "test", dirs_exist_ok=True)

# 2b. Native C++ engine (CMake + C++ sources)
cpp_src = src / "android" / "cpp"
if cpp_src.exists():
    cpp_dest = main / "cpp"
    shutil.copytree(cpp_src, cpp_dest, dirs_exist_ok=True)

# 2c. Pre-compiled encrypted blocklists & static assets
assets_src = src / "android" / "assets"
bg_pattern_root = here / "assets" / "bg-pattern.jpg"
if bg_pattern_root.exists():
    assets_src.mkdir(parents=True, exist_ok=True)
    shutil.copy2(bg_pattern_root, assets_src / "bg-pattern.jpg")
# Ensure legacy plaintext/unencrypted blocklist.bin is never left in source or APK assets
(assets_src / "blocklist.bin").unlink(missing_ok=True)
if assets_src.exists():
    assets_dest = main / "assets"
    (assets_dest / "blocklist.bin").unlink(missing_ok=True)
    shutil.copytree(assets_src, assets_dest, dirs_exist_ok=True)
    (assets_dest / "blocklist.bin").unlink(missing_ok=True)

# 2d. Resources in source/android/res (drawables, etc.)
res_src = src / "android" / "res"
if res_src.exists():
    shutil.copytree(res_src, main / "res", dirs_exist_ok=True)
obsolete_bg_xml = main / "res" / "drawable" / "bg_royal_obsidian_pattern.xml"
if obsolete_bg_xml.exists():
    obsolete_bg_xml.unlink()



# 3. XML resources
xml_dir = main / "res" / "xml"
xml_dir.mkdir(parents=True, exist_ok=True)
write(xml_dir / "accessibility_service_config.xml", """<?xml version="1.0" encoding="utf-8"?>
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged|typeViewTextChanged|typeViewFocused|typeViewClicked|typeViewLongClicked|typeViewScrolled"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagDefault|flagReportViewIds|flagIncludeNotImportantViews"
    android:canRetrieveWindowContent="true"
    android:isAccessibilityTool="true"
    android:notificationTimeout="50"
    android:description="@string/a11y_desc"/>
""")
write(xml_dir / "device_admin.xml", """<?xml version="1.0" encoding="utf-8"?>
<device-admin xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-policies>
        <limit-password />
        <watch-login />
        <reset-password />
        <force-lock />
        <wipe-data />
        <expire-password />
        <encrypted-storage />
        <disable-camera />
        <disable-keyguard-features />
    </uses-policies>
</device-admin>
""")
write(xml_dir / "device_admin_policies.xml", """<?xml version="1.0" encoding="utf-8"?>
<device-admin xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-policies>
        <limit-password />
        <watch-login />
        <reset-password />
        <force-lock />
        <wipe-data />
        <expire-password />
        <encrypted-storage />
        <disable-camera />
        <disable-keyguard-features />
    </uses-policies>
</device-admin>
""")
write(xml_dir / "file_paths.xml", """<?xml version="1.0" encoding="utf-8"?>
<paths>
    <cache-path name="apk_updates" path="updates/"/>
</paths>
""")
strings = main / "res" / "values" / "strings.xml"
s = read(strings)
if "a11y_desc" not in s:
    s = s.replace("</resources>", '    <string name="a11y_desc">Blocks adult sites and selected apps, scans the screen for blocked keywords, and protects Prachir settings from tampering.</string>\n</resources>')
else:
    s = re.sub(
        r'(<string name="a11y_desc">)[^<]*(</string>)',
        r'\1Blocks adult sites and selected apps, scans the screen for blocked keywords, and protects Prachir settings from tampering.\2',
        s,
        count=1,
    )
write(strings, s)

# App name is always "Prachir", regardless of what name the project was initialized with.
s = read(strings)
s = re.sub(r'(<string name="app_name">)[^<]*(</string>)', r"\1Prachir\2", s, count=1)
if "app_name" not in s:
    s = s.replace("<resources>", '<resources>\n    <string name="app_name">Prachir</string>', 1)
write(strings, s)

# 3b. App icon, generated from assets/prachir.png by generate_icons.py.
# Adaptive icons live in source/android/res/mipmap-anydpi-v26 & drawable(-nodpi), while legacy
# density PNG fallbacks live in android_icons/mipmap-*.
icons_dir = here / "android_icons"
if icons_dir.exists():
    res_dir = main / "res"
    for mipmap_dir in icons_dir.glob("mipmap-*"):
        dest = res_dir / mipmap_dir.name
        dest.mkdir(parents=True, exist_ok=True)
        for f in mipmap_dir.iterdir():
            shutil.copy(f, dest / f.name)
        for stale in ("ic_launcher_foreground.png", "ic_launcher_foreground.webp", "ic_launcher_background.webp"):
            (dest / stale).unlink(missing_ok=True)
    for legacy in (res_dir / "mipmap").glob("ic_launcher*.png"):
        legacy.unlink()
else:
    warnings.append("No android_icons/ found \u2014 run ./generate_icons.py first to build the app icon from assets/prachir.png.")



# 4. Manifest
mf = main / "AndroidManifest.xml"
t = read(mf)
if "BlockerAccessibilityService" not in t:
    if "xmlns:tools" not in t:
        t = t.replace('xmlns:android="http://schemas.android.com/apk/res/android"',
                      'xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:tools="http://schemas.android.com/tools"', 1)
    head = """<uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW"/>
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" tools:ignore="ProtectedPermissions"/>
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS"/>
    <queries>
        <intent>
            <action android:name="android.intent.action.MAIN"/>
            <category android:name="android.intent.category.LAUNCHER"/>
        </intent>
        <intent>
            <action android:name="android.intent.action.MAIN"/>
            <category android:name="android.intent.category.HOME"/>
        </intent>
        <intent>
            <action android:name="android.settings.SETTINGS"/>
        </intent>
        <intent>
            <action android:name="android.settings.ACCESSIBILITY_SETTINGS"/>
        </intent>
        <intent>
            <action android:name="android.settings.SECURITY_SETTINGS"/>
        </intent>
        <intent>
            <action android:name="android.settings.DATE_SETTINGS"/>
        </intent>
        <intent>
            <action android:name="com.android.phone.EmergencyDialer.DIAL"/>
        </intent>
        <intent>
            <action android:name="android.intent.action.CALL_EMERGENCY"/>
        </intent>
        <intent>
            <action android:name="android.intent.action.DIAL"/>
        </intent>
        <intent>
            <action android:name="android.settings.APPLICATION_DETAILS_SETTINGS"/>
            <data android:scheme="package"/>
        </intent>
        <intent>
            <action android:name="android.intent.action.VIEW"/>
            <category android:name="android.intent.category.BROWSABLE"/>
            <data android:scheme="https"/>
        </intent>
        <intent>
            <action android:name="android.intent.action.VIEW"/>
            <category android:name="android.intent.category.BROWSABLE"/>
            <data android:scheme="http"/>
        </intent>
        <package android:name="com.whatsapp"/>
        <package android:name="com.whatsapp.w4b"/>
    </queries>

    """
    tail = """    <service
        android:name=".BlockerAccessibilityService"
        android:label="@string/app_name"
        android:exported="false"
        android:directBootAware="true"
        android:stopWithTask="false"
        android:foregroundServiceType="specialUse"
        android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
        <intent-filter>
            <action android:name="android.accessibilityservice.AccessibilityService"/>
        </intent-filter>
        <meta-data
            android:name="android.accessibilityservice"
            android:resource="@xml/accessibility_service_config"/>
        <property
            android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
            android:value="accessibility_protection_engine"/>
    </service>

    <receiver
        android:name=".BlockerDeviceAdminReceiver"
        android:label="@string/app_name"
        android:exported="true"
        android:permission="android.permission.BIND_DEVICE_ADMIN">
        <meta-data android:name="android.app.device_admin" android:resource="@xml/device_admin_policies"/>
        <intent-filter>
            <action android:name="android.app.action.DEVICE_ADMIN_ENABLED"/>
        </intent-filter>
    </receiver>

    <service
        android:name=".BlockerForegroundService"
        android:exported="false"
        android:foregroundServiceType="specialUse">
        <property
            android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
            android:value="Distraction and adult content protection"/>
    </service>

    <receiver
        android:name=".BootReceiver"
        android:directBootAware="true"
        android:exported="true">
        <intent-filter>
            <action android:name="android.intent.action.LOCKED_BOOT_COMPLETED"/>
            <action android:name="android.intent.action.BOOT_COMPLETED"/>
            <action android:name="android.intent.action.USER_UNLOCKED"/>
            <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
            <action android:name="android.intent.action.USER_PRESENT"/>
        </intent-filter>
    </receiver>
    <service
        android:name=".ProtectionWatchdogService"
        android:permission="android.permission.BIND_JOB_SERVICE"
        android:directBootAware="true"
        android:exported="false" />
    <receiver
        android:name=".AdbRelockReceiver"
        android:exported="false" />
    """
    if "<application" not in t or "</application>" not in t:
        sys.exit("ERROR: unexpected AndroidManifest.xml layout")
    t = t.replace("<application", head + "<application", 1)
    t = t.replace("</application>", tail + "</application>", 1)
    write(mf, t)

# 4b. Permissions added after the first release. Kept apart from the block above (which only runs once per
# manifest) so re-running this script upgrades a manifest that was already patched.
t = read(mf)
extra = []
for perm, attrs in (
    ("android.permission.WRITE_SECURE_SETTINGS", ' tools:ignore="ProtectedPermissions"'),
    ("android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS", ""),
    ("android.permission.REQUEST_INSTALL_PACKAGES", ""),
    ("android.permission.FOREGROUND_SERVICE", ""),
    ("android.permission.FOREGROUND_SERVICE_SPECIAL_USE", ' tools:ignore="ProtectedPermissions"'),
    ("android.permission.RECEIVE_BOOT_COMPLETED", ""),
    ("android.permission.ACCESS_WIFI_STATE", ""),
    ("android.permission.CHANGE_WIFI_STATE", ""),
    ("android.permission.ACCESS_NETWORK_STATE", ""),
    ("android.permission.ACCESS_NOTIFICATION_POLICY", ""),
    ("android.permission.KILL_BACKGROUND_PROCESSES", ""),
):
    if perm not in t:
        extra.append(f'<uses-permission android:name="{perm}"{attrs}/>')
if extra:
    if "xmlns:tools" not in t:
        t = t.replace('xmlns:android="http://schemas.android.com/apk/res/android"',
                      'xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:tools="http://schemas.android.com/tools"', 1)
    t = t.replace("<application", "\n    ".join(extra) + "\n    <application", 1)
    write(mf, t)

# Manifest hygiene: strip unused EXPAND_STATUS_BAR permission, enforce allowBackup="false",
# set internal JobService ProtectionWatchdogService exported="false", and deduplicate <queries>.
t = read(mf)
t = re.sub(r'\s*<uses-permission\s+android:name="android\.permission\.EXPAND_STATUS_BAR"\s*/>\s*\n?', '\n', t)
t = re.sub(r'android:allowBackup="true"', 'android:allowBackup="false"', t)
if 'android:allowBackup=' not in t:
    t = re.sub(r'(<application\b)', r'\1\n      android:allowBackup="false"', t, count=1)
t = re.sub(
    r'(<service\s+android:name="\.ProtectionWatchdogService"[^>]*?)android:exported="true"',
    r'\1android:exported="false"',
    t,
    flags=re.DOTALL,
)
qm = re.search(r'(<queries>)(.*?)(</queries>)', t, flags=re.DOTALL)
if qm:
    q_inner = qm.group(2)
    q_entries = re.findall(r'<intent>.*?</intent>|<package\b[^>]*/>', q_inner, flags=re.DOTALL)
    seen_q = set()
    dedup_q = []
    for entry in q_entries:
        norm = re.sub(r'\s+', ' ', entry.replace(' />', '/>')).strip()
        if norm not in seen_q:
            seen_q.add(norm)
            dedup_q.append("        " + re.sub(r'\n\s*', '\n        ', entry.strip()))
    if dedup_q:
        t = t[:qm.start()] + "<queries>\n" + "\n".join(dedup_q) + "\n    </queries>" + t[qm.end():]
write(mf, t)

t = read(mf)
if "</queries>" in t:
    query_additions = []
    for wa_pkg in ("com.whatsapp", "com.whatsapp.w4b"):
        if wa_pkg not in t:
            query_additions.append(f'        <package android:name="{wa_pkg}"/>')
    for scheme in ("https", "http"):
        if f'<data android:scheme="{scheme}"' not in t:
            query_additions.append(
                f'        <intent>\n'
                f'            <action android:name="android.intent.action.VIEW" />\n'
                f'            <category android:name="android.intent.category.BROWSABLE" />\n'
                f'            <data android:scheme="{scheme}" />\n'
                f'        </intent>'
            )
    for action_name in (
        "android.settings.ACCESSIBILITY_SETTINGS",
        "android.settings.SECURITY_SETTINGS",
        "android.settings.DATE_SETTINGS",
        "com.android.phone.EmergencyDialer.DIAL",
        "android.intent.action.CALL_EMERGENCY",
        "android.intent.action.DIAL",
    ):
        if action_name not in t:
            query_additions.append(
                f'        <intent>\n'
                f'            <action android:name="{action_name}" />\n'
                f'        </intent>'
            )
    if query_additions:
        t = t.replace("</queries>", "\n".join(query_additions) + "\n    </queries>", 1)
        write(mf, t)

# Ensure BlockerForegroundService and BootReceiver exist if manifest was previously patched
t = read(mf)
extra_components = []
if "BlockerForegroundService" not in t:
    extra_components.append("""    <service
        android:name=".BlockerForegroundService"
        android:exported="false"
        android:foregroundServiceType="specialUse">
        <property
            android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
            android:value="Distraction and adult content protection"/>
    </service>""")
if "BootReceiver" not in t:
    extra_components.append("""    <receiver
        android:name=".BootReceiver"
        android:exported="true">
        <intent-filter>
            <action android:name="android.intent.action.BOOT_COMPLETED"/>
            <action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>
            <action android:name="android.intent.action.USER_PRESENT"/>
        </intent-filter>
    </receiver>
    <service
        android:name=".ProtectionWatchdogService"
        android:permission="android.permission.BIND_JOB_SERVICE"
        android:exported="false" />""")
if "BlockerVpnService" not in t:
    extra_components.append("""    <service
        android:name=".BlockerVpnService"
        android:exported="false"
        android:permission="android.permission.BIND_VPN_SERVICE">
        <intent-filter>
            <action android:name="android.net.VpnService"/>
        </intent-filter>
    </service>""")
if "BlockerNotificationListenerService" not in t:
    extra_components.append("""    <service
        android:name=".BlockerNotificationListenerService"
        android:label="@string/app_name"
        android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE"
        android:exported="true">
        <intent-filter>
            <action android:name="android.service.notification.NotificationListenerService"/>
        </intent-filter>
    </service>""")
if "AccessibilityPauseGuardService" not in t:
    extra_components.append("""    <service
        android:name=".engine.tamper.AccessibilityPauseGuardService"
        android:exported="false"
        android:foregroundServiceType="specialUse"
        android:stopWithTask="false">
        <property
            android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
            android:value="accessibility_pause_uninstall_protection" />
    </service>
    <receiver
        android:name=".engine.tamper.AccessibilityPauseExpiryReceiver"
        android:exported="false" />""")
if "TimeTamperReceiver" not in t:
    extra_components.append("""    <receiver
        android:name=".TimeTamperReceiver"
        android:exported="true">
        <intent-filter>
            <action android:name="android.intent.action.TIME_SET"/>
            <action android:name="android.intent.action.TIMEZONE_CHANGED"/>
            <action android:name="android.intent.action.ACTION_SHUTDOWN"/>
            <action android:name="android.intent.action.QUICKBOOT_POWEROFF"/>
        </intent-filter>
    </receiver>""")
if "ProtectionWatchdogService" not in t:
    extra_components.append("""    <service
        android:name=".ProtectionWatchdogService"
        android:permission="android.permission.BIND_JOB_SERVICE"
        android:exported="false" />""")
if "AdbRelockReceiver" not in t:
    extra_components.append("""    <receiver
        android:name=".AdbRelockReceiver"
        android:exported="false" />""")
if "USER_PRESENT" not in t and 'android:name=".BootReceiver"' in t:
    t = t.replace(
        '<action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>',
        '<action android:name="android.intent.action.MY_PACKAGE_REPLACED"/>\n            <action android:name="android.intent.action.USER_PRESENT"/>',
        1
    )
    write(mf, t)
t = read(mf)
if "LOCKED_BOOT_COMPLETED" not in t and 'android:name=".BootReceiver"' in t:
    t = t.replace(
        '<action android:name="android.intent.action.BOOT_COMPLETED"/>',
        '<action android:name="android.intent.action.LOCKED_BOOT_COMPLETED"/>\n            <action android:name="android.intent.action.BOOT_COMPLETED"/>\n            <action android:name="android.intent.action.USER_UNLOCKED"/>',
        1
    )
    write(mf, t)
for comp_name in [".BlockerAccessibilityService", ".BootReceiver", ".ProtectionWatchdogService"]:
    t = read(mf)
    pattern = rf'(<(?:service|receiver)\s+[^>]*android:name="{re.escape(comp_name)}"[^>]*)(>)'
    m_comp = re.search(pattern, t)
    if m_comp and 'android:directBootAware="true"' not in m_comp.group(1):
        t = t[:m_comp.start(1)] + m_comp.group(1) + '\n        android:directBootAware="true"' + t[m_comp.end(1):]
        write(mf, t)
if extra_components:
    t = t.replace("</application>", "\n".join(extra_components) + "\n</application>", 1)
    write(mf, t)

# Remove obsolete AccessibilityOffUninstallGuardService declaration if present in manifest
if "AccessibilityOffUninstallGuardService" in t:
    t = re.sub(r'\s*<service\s+android:name="\.AccessibilityOffUninstallGuardService"[\s\S]*?</service>', '', t)
    write(mf, t)

# Upgrade BlockerAccessibilityService declaration with foregroundServiceType, stopWithTask and property
t = read(mf)
if 'android:name=".BlockerAccessibilityService"' in t:
    changed = False
    m = re.search(r'(<service\s+android:name="\.BlockerAccessibilityService"[^>]*)(>)', t)
    if m:
        svc_tag = m.group(1)
        new_tag = svc_tag
        if 'android:stopWithTask="false"' not in svc_tag:
            new_tag += '\n        android:stopWithTask="false"'
        if 'android:foregroundServiceType="specialUse"' not in svc_tag:
            new_tag += '\n        android:foregroundServiceType="specialUse"'
        if new_tag != svc_tag:
            t = t[:m.start(1)] + new_tag + t[m.end(1):]
            changed = True
    m_full = re.search(r'(<service\s+android:name="\.BlockerAccessibilityService".*?)(</service>)', t, re.DOTALL)
    if m_full and 'accessibility_protection_engine' not in m_full.group(1):
        prop = """        <property
            android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
            android:value="accessibility_protection_engine"/>"""
        t = t[:m_full.start(2)] + prop + "\n    " + t[m_full.start(2):]
        changed = True
    if changed:
        write(mf, t)

# FileProvider for in-app APK installer
t = read(mf)
if "androidx.core.content.FileProvider" not in t:
    provider_xml = """    <provider
        android:name="androidx.core.content.FileProvider"
        android:authorities="${applicationId}.fileprovider"
        android:exported="false"
        android:grantUriPermissions="true">
        <meta-data
            android:name="android.support.FILE_PROVIDER_PATHS"
            android:resource="@xml/file_paths" />
    </provider>
    """
    t = t.replace("</application>", provider_xml + "</application>", 1)
    write(mf, t)

# 4c. Set excludeFromRecents="true", autoRemoveFromRecents="true", singleTask and resizeableActivity=false on MainActivity (0ms Recents exclusion)
t = read(mf)
if 'android:name=".MainActivity"' in t:
    if 'android:windowSoftInputMode="adjustResize"' not in t:
        t = t.replace('android:name=".MainActivity"', 'android:name=".MainActivity"\n        android:windowSoftInputMode="adjustResize"', 1)
    if 'android:excludeFromRecents=' in t:
        t = re.sub(r'android:excludeFromRecents="[^"]*"', 'android:excludeFromRecents="true"', t)
    else:
        t = t.replace('android:name=".MainActivity"', 'android:name=".MainActivity"\n        android:excludeFromRecents="true"', 1)
    if 'android:autoRemoveFromRecents=' in t:
        t = re.sub(r'android:autoRemoveFromRecents="[^"]*"', 'android:autoRemoveFromRecents="true"', t)
    else:
        t = t.replace('android:name=".MainActivity"', 'android:name=".MainActivity"\n        android:autoRemoveFromRecents="true"', 1)
    if 'android:resizeableActivity="false"' not in t:
        t = t.replace('android:name=".MainActivity"', 'android:name=".MainActivity"\n        android:resizeableActivity="false"', 1)
    if 'android:noHistory="true"' in t:
        t = t.replace('        android:noHistory="true"\n', '')
# Clean up duplicate/legacy DeviceAdminReceiver entries so strictly one exists
for legacy_rec in [r"\.PrachirDeviceAdminReceiver", r"\.MyDeviceAdminReceiver"]:
    t = re.sub(rf'\s*<receiver[^>]*android:name="{legacy_rec}"[^>]*>.*?</receiver>', '', t, flags=re.DOTALL)
if 'android:name=".BlockerDeviceAdminReceiver"' not in t:
    blocker_rec = """    <receiver
        android:name=".BlockerDeviceAdminReceiver"
        android:label="@string/app_name"
        android:exported="true"
        android:permission="android.permission.BIND_DEVICE_ADMIN">
        <meta-data android:name="android.app.device_admin" android:resource="@xml/device_admin_policies"/>
        <intent-filter>
            <action android:name="android.app.action.DEVICE_ADMIN_ENABLED"/>
            <action android:name="android.app.action.DEVICE_OWNER_CHANGED"/>
        </intent-filter>
    </receiver>
"""
    t = t.replace("</application>", blocker_rec + "</application>", 1)
elif 'DEVICE_OWNER_CHANGED' not in t:
    t = t.replace(
        '<action android:name="android.app.action.DEVICE_ADMIN_ENABLED"/>',
        '<action android:name="android.app.action.DEVICE_ADMIN_ENABLED"/>\n            <action android:name="android.app.action.DEVICE_OWNER_CHANGED"/>',
        1
    )
write(mf, t)

# 5. app/build.gradle
gr = proj / "android" / "app" / "build.gradle"
g = read(gr)
g = re.sub(r'(namespace\s+")[^"]+(")', r'\1com.prachir\2', g, count=1)
g = re.sub(r'(applicationId\s+")[^"]+(")', r'\1com.prachir\2', g, count=1)
if "core-ktx" not in g:
    g, n = re.subn(r"dependencies\s*\{", 'dependencies {\n    implementation("androidx.core:core-ktx:1.12.0")', g, count=1)
    if not n:
        warnings.append("Could not add core-ktx to android/app/build.gradle (add: implementation(\"androidx.core:core-ktx:1.12.0\"))")
if "react {" in g and "debuggableVariants = []" not in g:
    g, n = re.subn(r"^react\s*\{", "react {\n    debuggableVariants = []", g, count=1, flags=re.M)
    if not n:
        warnings.append("Could not bundle JS into debug builds (add 'debuggableVariants = []' inside the react { } block)")

# versionCode/versionName, from VERSION and .build_number (set_version.py keeps these current)
version_file = here / "VERSION"
build_file = here / ".build_number"
app_version = version_file.read_text(encoding="utf-8").strip() if version_file.exists() else "1.0.0"
try:
    build_number = int(build_file.read_text(encoding="utf-8").strip()) if build_file.exists() else 0
except ValueError:
    build_number = 0
# Android requires versionCode to strictly monotonically increase across releases to prevent
# INSTALL_FAILED_VERSION_DOWNGRADE ("App not installed as package appears to be invalid").
# We derive a deterministic base versionCode from the semantic marketing version (MAJOR.MINOR.PATCH.HOTFIX),
# guaranteeing that any higher marketing version will always have a higher versionCode than older versions
# regardless of whether .build_number is reset.
digits = [int(p) for p in re.findall(r"\d+", app_version)]
major = digits[0] if len(digits) > 0 else 1
minor = digits[1] if len(digits) > 1 else 0
patch = digits[2] if len(digits) > 2 else 0
hotfix = digits[3] if len(digits) > 3 else 0

semver_base = (major * 1_000_000) + (minor * 100_000) + (patch * 1_000) + (hotfix * 100)
# Strictly monotonic across all builds without % 100 wrap-around at build 200+.
# Floor 1008200 guarantees an upgrade over prior v1.0.8.0 build 199 (1008199 / release 1108199) and v1.0.7.3.
version_code = max(1008200, semver_base + build_number + 100)
g, n1 = re.subn(r"versionCode\s+\d+", f"versionCode {version_code}", g, count=1)
g, n2 = re.subn(r'versionName\s+"[^"]*"', f'versionName "{app_version}"', g, count=1)
if not n1 or not n2:
    warnings.append(
        f"Could not find versionCode/versionName in android/app/build.gradle to set them to "
        f"{build_number}/\"{app_version}\" \u2014 set them there by hand."
    )
if "versionCodeOverride" not in g:
    variant_hook = """
    applicationVariants.all { variant ->
        if (variant.buildType.name == "release") {
            variant.outputs.each { output ->
                output.versionCodeOverride = defaultConfig.versionCode + 100000
            }
        }
    }
}
"""
    g = re.sub(r"\n\}\s*\n(dependencies\s*\{)", variant_hook + r"\1", g, count=1)

if "externalNativeBuild" not in g:
    cmake_block = """
        externalNativeBuild {
            cmake {
                arguments "-DANDROID_STL=c++_shared"
            }
        }
        ndk {
            abiFilters "armeabi-v7a", "arm64-v8a", "x86_64"
        }
"""
    g = re.sub(r"(defaultConfig\s*\{)", r"\1" + cmake_block, g, count=1)
    cmake_root = """
    externalNativeBuild {
        cmake {
            path file("src/main/cpp/CMakeLists.txt")
            version "3.22.1"
        }
    }
"""
    g = re.sub(r"(buildTypes\s*\{)", cmake_root + r"\1", g, count=1)
g = re.sub(r'abiFilters\s+"armeabi-v7a",\s*"arm64-v8a"(?!,\s*"x86_64")', 'abiFilters "armeabi-v7a", "arm64-v8a", "x86_64"', g)

if "buildConfig true" not in g:
    g = re.sub(r"(buildFeatures\s*\{[^}]*)", r'\1\n        buildConfig true', g, count=1)
if 'buildConfigField "boolean", "IS_DEBUG_TIMER"' not in g:
    g = re.sub(r"(debug\s*\{[^}]*)", r'\1\n            buildConfigField "boolean", "IS_DEBUG_TIMER", "true"\n            buildConfigField "long", "DEBUG_UNLOCK_DURATION_MS", "5000L"', g, count=1)
    g = re.sub(r"(release\s*\{[^}]*)", r'\1\n            buildConfigField "boolean", "IS_DEBUG_TIMER", "false"\n            buildConfigField "long", "DEBUG_UNLOCK_DURATION_MS", "60000L"', g, count=1)
else:
    g = g.replace('buildConfigField "long", "DEBUG_UNLOCK_DURATION_MS", "3000L"', 'buildConfigField "long", "DEBUG_UNLOCK_DURATION_MS", "5000L"')
if "copyBgPattern" not in g:
    copy_bg_task = """
tasks.register("copyBgPattern", Copy) {
    def srcImg = file("${rootProject.projectDir}/../../assets/bg-pattern.jpg")
    if (srcImg.exists()) {
        from(srcImg)
        into(file("src/main/assets"))
    }
}
tasks.matching { it.name == "preBuild" }.configureEach {
    dependsOn("copyBgPattern")
}
"""
    g = re.sub(r"(dependencies\s*\{)", copy_bg_task + r"\1", g, count=1)

if "junit:junit" not in g:
    g = re.sub(
        r"(dependencies\s*\{)",
        r"\1\n    testImplementation 'junit:junit:4.13.2'",
        g,
        count=1,
    )
if "navigation-compose" not in g:
    g = re.sub(
        r"(dependencies\s*\{)",
        r"\1\n    implementation 'androidx.navigation:navigation-compose:2.7.7'",
        g,
        count=1,
    )

# Enable R8 code shrinking, resource shrinking, optimize rules & V2/V3 signing on release
g = re.sub(r'\bminifyEnabled\s+false\b', 'minifyEnabled true', g)
if "shrinkResources" not in g:
    g = re.sub(
        r'(minifyEnabled\s+true)',
        r'\1\n            shrinkResources true',
        g,
        count=1,
    )
g = g.replace('proguard-android.txt', 'proguard-android-optimize.txt')
if "enableV2Signing" not in g:
    g = re.sub(
        r"(signingConfigs\s*\{\s*debug\s*\{[^\}]*)(\})",
        r"\1    enableV1Signing true\n            enableV2Signing true\n            enableV3Signing true\n        \2",
        g,
        count=1,
        flags=re.DOTALL,
    )

# Dedicated Release Keystore Signing via keystore.properties (never falls back to debug.keystore on release)
# Remove any misplaced pre-plugins keystore block from prior patch runs
g = re.sub(r'^(?:import java\.util\.Properties\s*\n+)?def keystoreProps\b[\s\S]*?\n(?=\s*plugins\s*\{)', '', g, flags=re.M)

if "def keystoreProps =" not in g:
    keystore_loader = """def keystoreProps = new java.util.Properties()
def keystorePropsFile = [
    rootProject.file("keystore.properties"),
    file("${rootProject.projectDir}/../../keystore.properties")
].find { it.exists() }
if (keystorePropsFile != null) {
    keystorePropsFile.withInputStream { keystoreProps.load(it) }
}

"""
    g = re.sub(r"(^android\s*\{)", keystore_loader + r"\1", g, count=1, flags=re.M)

sc_match = re.search(r"(signingConfigs\s*\{\s*debug\s*\{[^}]*\})(\s*\})", g, flags=re.DOTALL)
if sc_match and "keyAlias keystoreProps" not in sc_match.group(0):
    release_signing_block = """
        release {
            def storeFilePath = keystoreProps.getProperty("storeFile")?.trim()
            if (storeFilePath) {
                def resolvedStore = file(storeFilePath)
                if (!resolvedStore.exists()) {
                    resolvedStore = rootProject.file(storeFilePath)
                }
                if (!resolvedStore.exists()) {
                    resolvedStore = file("${rootProject.projectDir}/../../${storeFilePath}")
                }
                storeFile resolvedStore
            }
            storePassword keystoreProps.getProperty("storePassword")
            keyAlias keystoreProps.getProperty("keyAlias")
            keyPassword keystoreProps.getProperty("keyPassword")
            enableV1Signing true
            enableV2Signing true
            enableV3Signing true
        }"""
    g = g[:sc_match.end(1)] + release_signing_block + g[sc_match.end(1):]

# Switch buildTypes.release from signingConfigs.debug to signingConfigs.release
g = re.sub(
    r"(buildTypes\s*\{[\s\S]*?\brelease\s*\{[\s\S]*?signingConfig\s+)signingConfigs\.debug\b",
    r"\1signingConfigs.release",
    g,
    count=1,
)

# Fail-safe: refuse release packaging if keystore.properties or referenced storeFile is missing
if "Release signing requires keystore.properties" not in g:
    failsafe_hook = """
gradle.taskGraph.whenReady { graph ->
    def runningRelease = graph.allTasks.any {
        it.project == project && it.name.contains("Release") && !it.name.contains("UnitTest") && !it.name.contains("Lint")
    }
    if (runningRelease) {
        if (keystorePropsFile == null) {
            throw new GradleException(
                "Release signing requires keystore.properties (at repo root or project/android/keystore.properties) " +
                "with storeFile, storePassword, keyAlias, and keyPassword. Refusing to fall back to debug.keystore."
            )
        }
        def sfPath = keystoreProps.getProperty("storeFile")?.trim()
        def sp = keystoreProps.getProperty("storePassword")?.trim()
        def ka = keystoreProps.getProperty("keyAlias")?.trim()
        def kp = keystoreProps.getProperty("keyPassword")?.trim()
        if (!sfPath || !sp || !ka || !kp) {
            throw new GradleException("keystore.properties is missing required keys (storeFile, storePassword, keyAlias, keyPassword).")
        }
        def resolvedSf = android.signingConfigs.release.storeFile
        if (resolvedSf == null || !resolvedSf.exists()) {
            throw new GradleException("Release keystore storeFile not found: ${sfPath}. Refusing to fall back to debug.keystore.")
        }
    }
}
"""
    g = re.sub(r"(dependencies\s*\{)", failsafe_hook + "\n" + r"\1", g, count=1)
else:
    g = g.replace("def resolvedSf = signingConfigs.release.storeFile", "def resolvedSf = android.signingConfigs.release.storeFile")

write(gr, g)

# 6. Decouple React Native in MainApplication.kt and register native package
a = read(app_kt)
if "val reactNativeHost: ReactNativeHost =" in a:
    a = re.sub(
        r"override\s+val\s+reactNativeHost:\s*ReactNativeHost\s*=\s*(object\s*:\s*DefaultReactNativeHost\(this\)\s*\{[\s\S]*?\n\s*\})",
        r"override val reactNativeHost: ReactNativeHost by lazy {\n      \1\n  }",
        a,
        count=1
    )
if "ReactNativeFlipper.initializeFlipper(this, reactNativeHost.reactInstanceManager)" in a:
    a = a.replace("ReactNativeFlipper.initializeFlipper(this, reactNativeHost.reactInstanceManager)", "// ReactNativeFlipper.initializeFlipper(this, reactNativeHost.reactInstanceManager)")
if "EncryptedBlocklistLoader" not in a and "initAsync" not in a:
    a = re.sub(
        r"(super\.onCreate\(\))",
        r'\1\n    com.prachir.data.EncryptedBlocklistLoader.initAsync(this)',
        a,
        count=1
    )

if "PackageList" in a and "BlockerPackage()" not in a:
    a, n = re.subn(r"//\s*add\(MyReactNativePackage\(\)\)", "add(BlockerPackage())", a, count=1)
    if n:
        write(app_kt, a)
    else:
        warnings.append(f"Add `add(BlockerPackage())` inside PackageList(this).packages.apply {{ ... }} in {app_kt}")
else:
    write(app_kt, a)

print("Patched project:", proj)
for w in warnings:
    print("WARNING:", w)
sys.exit(2 if warnings else 0)