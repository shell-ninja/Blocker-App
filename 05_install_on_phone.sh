#!/usr/bin/env bash
# Installs Prachir APK over ADB with reliable multi-device selection and
# optional interactive account-aware Device Owner provisioning.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"
source "$HERE/env.sh"

INPUT="${1:-debug}"
FLAG="${2:-}"
APK=""
APK_DIR="$HERE/apk"
RECEIVER_COMPONENT="com.blocker/com.blocker.BlockerDeviceAdminReceiver"

# Colors when interactive TTY supports them
if [ -t 1 ]; then
  C_GREEN='\033[0;32m'
  C_YELLOW='\033[1;33m'
  C_RED='\033[0;31m'
  C_CYAN='\033[0;36m'
  C_BOLD='\033[1m'
  C_RESET='\033[0m'
else
  C_GREEN='' C_YELLOW='' C_RED='' C_CYAN='' C_BOLD='' C_RESET=''
fi

if ! command -v adb >/dev/null 2>&1; then
  printf '%bError: adb is not installed or not in PATH.%b\n' "$C_RED" "$C_RESET"
  exit 1
fi

# Direct APK file path or filename support
if [ -f "$INPUT" ]; then
  APK="$(realpath "$INPUT")"
elif [ -f "$APK_DIR/$INPUT" ]; then
  APK="$APK_DIR/$INPUT"
elif [ -f "$HERE/$INPUT" ]; then
  APK="$HERE/$INPUT"
elif [[ "$INPUT" == *.apk ]]; then
  echo "Error: APK file '$INPUT' not found in $APK_DIR or current directory."
  exit 1
fi

if [ -z "$APK" ]; then
  MODE="$INPUT"
  BUILD_NUM="$(cat "$HERE/.build_number" 2>/dev/null | tr -d '[:space:]' || echo "0")"
  APP_VER="$(cat "$HERE/VERSION" 2>/dev/null | tr -d '[:space:]' || echo "")"

  # Determine target mode:
  TARGET_MODE="$MODE"
  if [ "$MODE" = "release" ] && [ "$FLAG" != "--final" ] && [ "$FLAG" != "-f" ]; then
    TARGET_MODE="debug"
  fi

  # Prefer versioned APK (e.g. Prachir-release-1.0.8.0.apk), then build-numbered APKs
  if [ -n "$APP_VER" ]; then
    for DIR in "$APK_DIR" "$HERE"; do
      if [ -f "$DIR/Prachir-$TARGET_MODE-$APP_VER.apk" ]; then
        APK="$DIR/Prachir-$TARGET_MODE-$APP_VER.apk"
        break
      fi
    done
  fi

  if [ -z "$APK" ]; then
    for DIR in "$APK_DIR" "$HERE"; do
      if [ -f "$DIR/Prachir-$TARGET_MODE-$BUILD_NUM.apk" ]; then
        APK="$DIR/Prachir-$TARGET_MODE-$BUILD_NUM.apk"
        break
      fi
    done
  fi

  if [ -z "$APK" ] && [ "$BUILD_NUM" -gt 0 ] 2>/dev/null; then
    PREV=$((BUILD_NUM - 1))
    for DIR in "$APK_DIR" "$HERE"; do
      if [ -f "$DIR/Prachir-$TARGET_MODE-$PREV.apk" ]; then
        APK="$DIR/Prachir-$TARGET_MODE-$PREV.apk"
        break
      fi
    done
  fi

  # Fallback to latest matching APK for target mode
  if [ -z "$APK" ]; then
    APK="$(ls -t "$APK_DIR"/Prachir-"$TARGET_MODE"-*.apk "$HERE"/Prachir-"$TARGET_MODE"-*.apk "$APK_DIR"/Blocker-"$TARGET_MODE"-*.apk "$HERE"/Blocker-"$TARGET_MODE"-*.apk 2>/dev/null | head -1 || true)"
  fi

  # If debug was targeted but not found, check legacy release-debug
  if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    if [ "$TARGET_MODE" = "debug" ]; then
      APK="$(ls -t "$APK_DIR"/Prachir-release-debug-*.apk "$HERE"/Prachir-release-debug-*.apk "$APK_DIR"/Blocker-release-debug-*.apk "$HERE"/Blocker-release-debug-*.apk 2>/dev/null | head -1 || true)"
    fi
  fi

  # If still not found and in release mode, fallback to release
  if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    if [ "$TARGET_MODE" = "debug" ] && [ "$MODE" = "release" ]; then
      APK="$(ls -t "$APK_DIR"/Prachir-release-*.apk "$HERE"/Prachir-release-*.apk "$APK_DIR"/Blocker-release-*.apk "$HERE"/Blocker-release-*.apk 2>/dev/null | head -1 || true)"
      TARGET_MODE="release"
    fi
  fi

  if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    echo "No APK found for mode '$MODE'. Run ./build_apk.sh $MODE first."
    exit 1
  fi
fi

# ---------- 1. Reliable Multi-Device ADB Selection ----------
is_wireless_serial() {
  local s="$1"
  if [[ "$s" == *_adb-tls-connect* ]] || [[ "$s" == *._adb* ]] || [[ "$s" =~ ^[0-9]+\.[0-9]+\.[0-9]+\.[0-9]+:[0-9]+$ ]]; then
    return 0
  fi
  return 1
}

select_adb_device() {
  local raw_devices
  raw_devices="$(adb devices -l 2>/dev/null | tr -d '\r' || true)"

  local -a online_serials=()
  local -a online_labels=()
  local has_unauthorized=0

  while IFS= read -r line; do
    [ -z "$line" ] && continue
    [[ "$line" == List\ of\ devices* ]] && continue
    local serial state rest
    serial="$(awk '{print $1}' <<< "$line")"
    state="$(awk '{print $2}' <<< "$line")"
    rest="$(cut -d' ' -f3- <<< "$line" 2>/dev/null || true)"
    if [ "$state" = "unauthorized" ]; then
      has_unauthorized=1
      continue
    fi
    if [ "$state" = "device" ] && [ -n "$serial" ]; then
      local kind="USB"
      if is_wireless_serial "$serial"; then
        kind="Wireless"
      fi
      online_serials+=("$serial")
      online_labels+=("$kind | $serial${rest:+ ($rest)}")
    fi
  done <<< "$raw_devices"

  local count="${#online_serials[@]}"
  if [ "$count" -eq 0 ]; then
    printf '%bNo authorized ADB devices found.%b\n' "$C_RED" "$C_RESET"
    if [ "$has_unauthorized" -eq 1 ]; then
      echo "A device is connected but 'unauthorized'. Unlock your phone and tap Allow on the RSA USB debugging prompt."
    else
      echo "Please connect your phone cleanly:"
      echo "  1. Enable Developer options and turn ON USB debugging on your phone."
      echo "  2. Connect the USB data cable to this computer."
      echo "  3. Unlock the screen and accept the 'Allow USB debugging' RSA prompt."
    fi
    exit 1
  fi

  if [ "$count" -eq 1 ]; then
    SERIAL="${online_serials[0]}"
    printf '%bUsing ADB device:%b %s\n' "$C_CYAN" "$C_RESET" "${online_labels[0]}"
    return 0
  fi

  # 2+ online devices: prefer USB device as default
  local default_idx=1
  local i
  for ((i = 0; i < count; i++)); do
    if ! is_wireless_serial "${online_serials[$i]}"; then
      default_idx=$((i + 1))
      break
    fi
  done

  echo
  printf '%bMultiple ADB devices detected:%b\n' "$C_BOLD" "$C_RESET"
  for ((i = 0; i < count; i++)); do
    local marker=""
    if [ $((i + 1)) -eq "$default_idx" ]; then
      marker=" [default]"
    fi
    printf '  [%d] %s%s\n' "$((i + 1))" "${online_labels[$i]}" "$marker"
  done

  local choice=""
  if ! read -r -p "Select device [1-$count, Enter for $default_idx]: " choice; then
    choice=""
  fi
  if [ -z "$choice" ]; then
    choice="$default_idx"
  fi
  if ! [[ "$choice" =~ ^[0-9]+$ ]] || [ "$choice" -lt 1 ] || [ "$choice" -gt "$count" ]; then
    echo "Invalid selection '$choice'. Using default device [$default_idx]."
    choice="$default_idx"
  fi

  SERIAL="${online_serials[$((choice - 1))]}"
  printf '%bSelected ADB device:%b %s\n' "$C_CYAN" "$C_RESET" "$SERIAL"
}

select_adb_device

# ---------- 2. Install Prachir APK & Verify ----------
if [ -n "${MODE:-}" ] && [ "$MODE" = "release" ] && [ "$TARGET_MODE" = "debug" ]; then
  echo "=== Notice: Installing Test Version ==="
  echo "Installing test APK: $(basename "$APK")"
  echo "This version has identical code and blocklists, but 1-minute timers for testing."
  echo "To install the final locked-down release (real 1-30 day timers, no back door), run:"
  echo "    ./05_install_on_phone.sh release --final"
  echo
else
  echo "Installing $(basename "$APK") ($APK)..."
fi

set +e
INSTALL_OUTPUT="$(adb -s "$SERIAL" install -r "$APK" 2>&1)"
INSTALL_RC=$?
set -e

if [ -n "$INSTALL_OUTPUT" ]; then
  printf '%s\n' "$INSTALL_OUTPUT"
fi

if [ "$INSTALL_RC" -ne 0 ]; then
  INSTALL_LOWER="$(printf '%s' "$INSTALL_OUTPUT" | tr '[:upper:]' '[:lower:]')"
  if [[ "$INSTALL_LOWER" == *"install_failed_update_incompatible"* ]] || \
     [[ "$INSTALL_LOWER" == *"install_failed_version_downgrade"* ]] || \
     [[ "$INSTALL_LOWER" == *"signatures do not match"* ]]; then
    echo
    printf '%bPackage conflict detected while installing %s.%b\n' "$C_YELLOW" "$(basename "$APK")" "$C_RESET"
    echo "The currently installed com.blocker package on $SERIAL uses a different signing key"
    echo "(older debug.keystore build vs. new dedicated release keystore, or Debug vs. Release APK)"
    echo "or has a higher versionCode."
    echo

    if adb -s "$SERIAL" shell dumpsys device_policy 2>/dev/null | grep -q "com.blocker"; then
      printf '%bPrachir is currently active as Device Owner on %s.%b\n' "$C_RED" "$SERIAL" "$C_RESET"
      echo "Please complete Prachir's unlock cooldown and disable Protection Mode / Device Owner first before uninstalling, then re-run this installer."
      exit 1
    fi

    CLEAN_REPLY=""
    if ! read -r -p "Uninstall the old conflicting com.blocker package and perform a clean install now? [y/N]: " CLEAN_REPLY; then
      CLEAN_REPLY=""
    fi

    if [[ ! "$CLEAN_REPLY" =~ ^[Yy]$ ]]; then
      echo "Clean install cancelled. Existing com.blocker was left untouched."
      exit 1
    fi

    echo "Removing conflicting com.blocker package..."
    adb -s "$SERIAL" uninstall com.blocker || true
    adb -s "$SERIAL" shell pm uninstall --user 0 com.blocker >/dev/null 2>&1 || true

    REMAINING_PKG="$(adb -s "$SERIAL" shell pm list packages -u com.blocker 2>/dev/null | tr -d '\r' || true)"
    if [ -n "$REMAINING_PKG" ]; then
      printf '%bCould not fully remove existing com.blocker (%s).%b\n' "$C_RED" "$REMAINING_PKG" "$C_RESET"
      echo "Please deactivate Prachir in Settings -> Device admin apps (and choose 'Uninstall for all users' if Dual Apps / Work Profile is enabled), then retry."
      exit 1
    fi

    echo "Performing clean install of $(basename "$APK")..."
    if ! adb -s "$SERIAL" install "$APK"; then
      printf '%bError: Clean installation failed on device %s.%b\n' "$C_RED" "$SERIAL" "$C_RESET"
      exit 1
    fi
  else
    printf '%bError: APK installation failed on device %s.%b\n' "$C_RED" "$SERIAL" "$C_RESET"
    exit 1
  fi
fi

if ! adb -s "$SERIAL" shell pm path com.blocker 2>/dev/null | tr -d '\r' | grep -q "package:"; then
  printf '%bError: Could not verify com.blocker package after installation on %s.%b\n' "$C_RED" "$SERIAL" "$C_RESET"
  exit 1
fi

printf '%bVerified: com.blocker installed cleanly on %s.%b\n' "$C_GREEN" "$SERIAL" "$C_RESET"
adb -s "$SERIAL" shell pm grant com.blocker android.permission.WRITE_SECURE_SETTINGS >/dev/null 2>&1 || true

# ---------- 3. Interactive Device Owner Prompt ----------
echo
DO_REPLY=""
if ! read -r -p "Do you want to enable Device Owner (Kernel Lock) permission for maximum anti-tamper protection? [y/N]: " DO_REPLY; then
  DO_REPLY=""
fi

if [[ ! "$DO_REPLY" =~ ^[Yy]$ ]]; then
  echo "Skipping Device Owner setup. Prachir is installed and ready in Standard Mode."
  echo "Installed. Open Prachir on the phone."
  exit 0
fi

# ---------- 4. Account- & User-Aware Device Owner Provisioning Engine ----------
is_blocker_device_owner() {
  local policy
  policy="$(adb -s "$SERIAL" shell dumpsys device_policy 2>/dev/null | tr -d '\r' || true)"
  if printf '%s\n' "$policy" | grep -E -q "com\.blocker/(com\.blocker\.)?BlockerDeviceAdminReceiver"; then
    if printf '%s\n' "$policy" | awk '/Device Owner:/,0' | grep -E -q "com\.blocker/(com\.blocker\.)?BlockerDeviceAdminReceiver"; then
      return 0
    fi
  fi
  return 1
}

open_accounts_settings_on_phone() {
  echo "Opening Accounts settings on your phone..."
  adb -s "$SERIAL" shell am start -a android.settings.SYNC_SETTINGS >/dev/null 2>&1 || \
    adb -s "$SERIAL" shell am start -a android.settings.SETTINGS >/dev/null 2>&1 || true
}

inspect_hidden_account_authenticators() {
  echo
  printf '%b--- Active Accounts & Registered Account Authenticators ---%b\n' "$C_BOLD" "$C_RESET"
  local dump_acc
  dump_acc="$(adb -s "$SERIAL" shell dumpsys account 2>/dev/null | tr -d '\r' | grep -E "Account \{|AuthenticatorDescription" || true)"
  if [ -z "$dump_acc" ]; then
    echo "(No accounts or AuthenticatorDescription entries returned)"
  else
    printf '%s\n' "$dump_acc"
  fi
  echo "Tip: Look at packageName= inside AuthenticatorDescription if an app keeps an account open."
}

print_dpm_failure_remediation() {
  local err_msg="$1"
  local err_lower
  err_lower="$(printf '%s' "$err_msg" | tr '[:upper:]' '[:lower:]')"
  echo
  printf '%bDevice Owner attempt did not succeed:%b\n' "$C_RED" "$C_RESET"
  printf '  %s\n' "$err_msg"
  echo
  if [[ "$err_lower" == *"already some accounts"* ]]; then
    printf '%bWhy it failed:%b Android still detects one or more signed-in or hidden app/SIM accounts.\n' "$C_YELLOW" "$C_RESET"
    echo "How to fix:"
    echo "  - Choose [h] below to inspect exact account and authenticator package names."
    echo "  - Sign out of or temporarily uninstall/remove stubborn apps (e.g. WhatsApp, Microsoft Edge, Telegram, OEM Cloud)."
    echo "  - If a carrier/SIM account authenticator appears, temporarily eject the physical SIM card for 10 seconds, retry, and re-insert afterward."
    echo "  - Press Enter once accounts are cleared to retry."
  elif [[ "$err_lower" == *"several users"* ]] || [[ "$err_lower" == *"more than one user"* ]]; then
    printf '%bWhy it failed:%b Extra Android users or Dual Apps / Work Profile / Guest profiles still exist.\n' "$C_YELLOW" "$C_RESET"
    echo "How to fix:"
    echo "  - Press Enter to run the user check ('pm list users') and remove extra profiles, or disable Dual Apps / XClone / Work Profile in Settings."
  elif [[ "$err_lower" == *"already provisioned"* ]] || [[ "$err_lower" == *"device is already"* ]]; then
    printf '%bWhy it failed:%b This OEM build or Android state reports the device is already provisioned.\n' "$C_YELLOW" "$C_RESET"
    echo "Options:"
    echo "  - Verify no leftover Work Profile or MDM exists in Settings -> Passwords & accounts / Users."
    echo "  - Press Enter/[f] to retry after checking, or press [s] to skip cleanly and keep Standard Mode."
  elif [[ "$err_lower" == *"unknown admin"* ]] || [[ "$err_lower" == *"componentinfo"* ]]; then
    printf '%bWhy it failed:%b Android could not resolve BlockerDeviceAdminReceiver.\n' "$C_YELLOW" "$C_RESET"
    echo "How to fix:"
    echo "  - Re-run installation so the latest Prachir APK is cleanly installed, then retry."
  else
    printf '%bTip:%b Press [h] to check hidden accounts, [o] to open phone Settings, [f] to force retry, or [s] to skip.\n' "$C_YELLOW" "$C_RESET"
  fi
}

try_set_device_owner() {
  local dpm_out
  dpm_out="$(adb -s "$SERIAL" shell dpm set-device-owner "$RECEIVER_COMPONENT" 2>&1 | tr -d '\r' || true)"
  dpm_out="$(printf '%s' "$dpm_out" | sed 's/^[[:space:]]*//;s/[[:space:]]*$//')"
  if [[ "$dpm_out" == *"Success:"* ]]; then
    if is_blocker_device_owner; then
      echo
      printf '%bSUCCESS: Prachir is now set as Device Owner (Kernel Lock active).%b\n' "$C_GREEN" "$C_RESET"
      echo "You can now open Settings -> Accounts on your phone and sign back into your Google and app accounts."
      echo "Installed. Open Prachir on the phone."
      return 0
    fi
  fi
  print_dpm_failure_remediation "${dpm_out:-Unknown dpm error}"
  return 1
}

# Step A: Check if already Device Owner
if is_blocker_device_owner; then
  printf '%bDevice Owner is already active for Prachir.%b\n' "$C_GREEN" "$C_RESET"
  echo "Installed. Open Prachir on the phone."
  exit 0
fi

# Step B: Clear, reassuring explanation
echo
printf '%bImportant Temporary Step:%b\n' "$C_BOLD" "$C_RESET"
echo "Android requires all accounts and extra user profiles (Work Profile / Dual Apps) to be temporarily removed before enabling Device Owner. No factory reset is needed — you can sign right back into all your accounts immediately after this step succeeds."

FIRST_PASS=1
while true; do
  # 1. Detect secondary users / Work Profiles / Dual Apps / XClone
  USERS_RAW="$(adb -s "$SERIAL" shell pm list users 2>/dev/null | tr -d '\r' || true)"
  EXTRA_USER_IDS=()
  EXTRA_USER_NAMES=()
  while IFS= read -r uline; do
    if [[ "$uline" =~ UserInfo\{([0-9]+):([^:}]+): ]]; then
      uid="${BASH_REMATCH[1]}"
      uname="${BASH_REMATCH[2]}"
      if [ "$uid" != "0" ]; then
        EXTRA_USER_IDS+=("$uid")
        EXTRA_USER_NAMES+=("$uname")
      fi
    fi
  done <<< "$USERS_RAW"

  if [ "${#EXTRA_USER_IDS[@]}" -gt 0 ]; then
    echo
    printf '%bDetected extra user profile(s) / Dual Apps / Work Profiles:%b\n' "$C_YELLOW" "$C_RESET"
    local_idx=0
    for uid in "${EXTRA_USER_IDS[@]}"; do
      uname="${EXTRA_USER_NAMES[$local_idx]}"
      echo "  - User ID $uid ($uname)"
      RM_REPLY=""
      if read -r -p "Remove secondary user ID $uid ($uname)? WARNING: removes that profile's data [y/N]: " RM_REPLY; then
        :
      else
        RM_REPLY=""
      fi
      if [[ "$RM_REPLY" =~ ^[Yy]$ ]]; then
        adb -s "$SERIAL" shell pm remove-user "$uid" >/dev/null 2>&1 || true
      else
        echo "  Please disable Dual Apps / XClone / Work Profile in phone Settings before enabling Device Owner."
      fi
      local_idx=$((local_idx + 1))
    done

    # Re-check remaining extra users
    USERS_RAW="$(adb -s "$SERIAL" shell pm list users 2>/dev/null | tr -d '\r' || true)"
    EXTRA_USER_IDS=()
    while IFS= read -r uline; do
      if [[ "$uline" =~ UserInfo\{([0-9]+): ]]; then
        uid="${BASH_REMATCH[1]}"
        [ "$uid" != "0" ] && EXTRA_USER_IDS+=("$uid")
      fi
    done <<< "$USERS_RAW"
  fi
  EXTRA_USER_COUNT="${#EXTRA_USER_IDS[@]}"

  # 2. Detect blocking accounts
  ACCOUNTS_RAW="$(adb -s "$SERIAL" shell dumpsys account 2>/dev/null | tr -d '\r' | grep "Account {" || true)"
  ACCOUNT_COUNT=0
  if [ -n "$ACCOUNTS_RAW" ]; then
    ACCOUNT_COUNT="$(printf '%s\n' "$ACCOUNTS_RAW" | wc -l | tr -d '[:space:]')"
  fi

  if [ "$ACCOUNT_COUNT" -gt 0 ] || [ "$EXTRA_USER_COUNT" -gt 0 ]; then
    echo
    printf '%bPre-flight Check: %d blocking account(s) and %d extra user profile(s) found:%b\n' \
      "$C_YELLOW" "$ACCOUNT_COUNT" "$EXTRA_USER_COUNT" "$C_RESET"
    if [ -n "$ACCOUNTS_RAW" ]; then
      printf '%s\n' "$ACCOUNTS_RAW" | sed 's/^[[:space:]]*/  - /'
    fi
    if [ "$FIRST_PASS" -eq 1 ]; then
      open_accounts_settings_on_phone
      FIRST_PASS=0
    fi
  else
    FIRST_PASS=0
    echo
    echo "Pre-flight Check: 0 blocking accounts and only Owner user (ID 0) present. Attempting Device Owner..."
    if try_set_device_owner; then
      exit 0
    fi
  fi

  # Interactive retry / inspect / open / force / skip menu
  while true; do
    echo
    printf '%bChoose an option:%b\n' "$C_BOLD" "$C_RESET"
    echo "  [Enter] Re-check accounts & run Device Owner command"
    echo "  [o]     Open Accounts Settings on phone again"
    echo "  [h]     Inspect hidden/app/SIM account authenticators"
    echo "  [f]     Force-try dpm set-device-owner now anyway"
    echo "  [s]     Skip Device Owner setup (keep Blocker installed in Standard Mode)"
    MENU_CHOICE=""
    if ! read -r -p "Action [Enter/o/h/f/s]: " MENU_CHOICE; then
      MENU_CHOICE="s"
    fi
    case "${MENU_CHOICE}" in
      "")
        break
        ;;
      [Oo])
        open_accounts_settings_on_phone
        ;;
      [Hh])
        inspect_hidden_account_authenticators
        ;;
      [Ff])
        if try_set_device_owner; then
          exit 0
        fi
        ;;
      [Ss])
        echo
        echo "Skipping Device Owner setup. Blocker remains installed in Standard Mode."
        echo "Installed. Open Blocker on the phone."
        exit 0
        ;;
      *)
        echo "Unrecognized choice '$MENU_CHOICE'."
        ;;
    esac
  done
done
