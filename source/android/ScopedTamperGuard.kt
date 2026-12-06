package com.blocker

/**
 * Pure, framework-free anti-tamper evaluation engine shared by BlockerAccessibilityService
 * and JUnit unit tests. Enforces Rules A-F cleanly with zero debouncing and strict
 * isolation to verified System Settings & PackageInstaller packages.
 */
object ScopedTamperGuard {

    const val EVENT_VIEW_CLICKED = 1
    const val EVENT_WINDOW_STATE_CHANGED = 32
    const val EVENT_WINDOW_CONTENT_CHANGED = 2048

    val VERIFIED_SYSTEM_SETTINGS_PACKAGES = setOf(
        "com.android.settings",
        "com.transsion.settings",
        "com.transsion.ossettingsext",
        "com.transsion.appmanager",
        "com.samsung.android.settings",
        "com.miui.settings",
        "com.coloros.settings",
        "com.oplus.settings",
        "com.vivo.settings",
        "com.huawei.settings",
        "com.oneplus.settings",
        "com.google.android.settings.intelligence"
    )

    val VERIFIED_INSTALLER_PACKAGES = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller"
    )

    enum class TamperRule {
        RULE_A_APP_INFO,
        RULE_B_UNINSTALL,
        RULE_C_ACCESSIBILITY,
        RULE_D_DEVICE_ADMIN,
        RULE_E_DATE_TIME,
        RULE_F_DEBUGGING
    }

    data class TamperEvalInput(
        val isDebugBuild: Boolean,
        val isProtectionActive: Boolean,
        val isDeviceOwnerLocked: Boolean = false,
        val isDeviceAdminActive: Boolean = false,
        val isFilteringPaused: Boolean = false,
        val isAdbSetupWindowActive: Boolean = false,
        val isGrantWindowAllowed: Boolean = false,
        val eventPackage: String,
        val rootPackage: String = eventPackage,
        val eventType: Int = EVENT_WINDOW_STATE_CHANGED,
        val className: String = "",
        val windowTitle: String = "",
        val nodeText: String = "",
        val clickedText: String = "",
        val appPackage: String = "com.blocker",
        val appLabel: String = "Blocker"
    )

    sealed class TamperDecision {
        object Allow : TamperDecision()
        data class Block(val rule: TamperRule) : TamperDecision()

        val isBlocked: Boolean get() = this is Block
    }

    fun isVerifiedSettingsPackage(pkg: String?): Boolean {
        val p = pkg?.trim()?.lowercase().orEmpty()
        if (p.isEmpty()) return false
        return p in VERIFIED_SYSTEM_SETTINGS_PACKAGES
    }

    fun isVerifiedInstallerPackage(pkg: String?): Boolean {
        val p = pkg?.trim()?.lowercase().orEmpty()
        if (p.isEmpty()) return false
        return p in VERIFIED_INSTALLER_PACKAGES
    }

    private fun mentionsSelf(textLower: String, appLabelLower: String, appPkgLower: String): Boolean {
        if (textLower.isEmpty()) return false
        return "blocker" in textLower ||
            "prachir" in textLower ||
            "com.blocker" in textLower ||
            "ব্লকার" in textLower ||
            "প্রাচীর" in textLower ||
            (appPkgLower.isNotEmpty() && appPkgLower in textLower) ||
            (appLabelLower.isNotEmpty() && appLabelLower in textLower)
    }

    private fun isMainSettingsRootDashboard(nodeTextLower: String, classNameLower: String): Boolean {
        if ("accessibilitysettings" in classNameLower ||
            "toggleaccessibilityservice" in classNameLower ||
            "accessibilitydetails" in classNameLower ||
            "installedservices" in classNameLower ||
            "accessibilityshortcut" in classNameLower ||
            "accessibilityservicewarning" in classNameLower ||
            "togglefeaturepreferencefragment" in classNameLower
        ) {
            return false
        }
        val hasInnerA11yContent = "downloaded apps" in nodeTextLower ||
            "downloaded services" in nodeTextLower ||
            "installed services" in nodeTextLower ||
            "accessibility services" in nodeTextLower ||
            "screen readers" in nodeTextLower ||
            "talkback" in nodeTextLower ||
            "select to speak" in nodeTextLower ||
            "switch access" in nodeTextLower ||
            "color and motion" in nodeTextLower ||
            "interaction controls" in nodeTextLower ||
            "accessibility shortcuts" in nodeTextLower ||
            "more downloaded services" in nodeTextLower ||
            "accessibility menu" in nodeTextLower ||
            "use blocker" in nodeTextLower ||
            "stop blocker" in nodeTextLower ||
            "turn off blocker" in nodeTextLower ||
            "turning off blocker" in nodeTextLower ||
            "ব্লকার ব্যবহার" in nodeTextLower
        if (hasInnerA11yContent) return false

        var rootCategories = 0
        for (token in listOf(
            "network & internet", "wi-fi", "wifi", "connections", "connected devices",
            "battery", "storage", "sound & vibration", "display",
            "wallpaper", "security & privacy", "about phone", "my phone",
            "digital wellbeing", "passwords & accounts"
        )) {
            if (token in nodeTextLower) {
                rootCategories++
                if (rootCategories >= 2) return true
            }
        }
        return "settingshomepageactivity" in classNameLower || "toplevelsettings" in classNameLower
    }

    fun isStopAccessibilityConfirmation(combinedLower: String, appLabelLower: String = "blocker"): Boolean =
        "stop blocker" in combinedLower ||
            "turn off blocker" in combinedLower ||
            "turning off blocker" in combinedLower ||
            "stop $appLabelLower" in combinedLower ||
            "turn off $appLabelLower" in combinedLower ||
            "turning off $appLabelLower" in combinedLower ||
            ("বন্ধ" in combinedLower && ("blocker" in combinedLower || appLabelLower in combinedLower) && "accessibility" in combinedLower) ||
            ("stop service" in combinedLower && ("blocker" in combinedLower || appLabelLower in combinedLower))

    /**
     * Detects ANY Accessibility Settings page (top-level Accessibility menu, Downloaded apps /
     * Installed services / Accessibility services, Blocker Accessibility detail page, Settings Search
     * jumps into Accessibility, and "Stop Blocker" confirmation dialogs), while NEVER false-positiving
     * on the main Settings root dashboard.
     */
    fun isAccessibilitySettingsPage(
        classNameLower: String,
        titleLower: String,
        nodeTextLower: String,
        appLabelLower: String = "blocker",
        appPkgLower: String = "com.blocker"
    ): Boolean {
        val combined = "$titleLower $nodeTextLower".trim()
        if ("device admin" in combined || "device administrator" in combined || "admin app" in combined) {
            return false
        }
        if (isMainSettingsRootDashboard(nodeTextLower, classNameLower)) {
            return false
        }

        val hasExplicitA11yClass = "accessibilitysettings" in classNameLower ||
            "toggleaccessibilityservice" in classNameLower ||
            "accessibilitydetails" in classNameLower ||
            "installedservices" in classNameLower ||
            "accessibilityshortcut" in classNameLower ||
            "accessibilityservicewarning" in classNameLower ||
            "togglefeaturepreferencefragment" in classNameLower
        if (hasExplicitA11yClass) return true

        val isAppInfoClass = "installedappdetails" in classNameLower ||
            "applicationdetails" in classNameLower ||
            "appinfo" in classNameLower
        if (isAppInfoClass && !isStopAccessibilityConfirmation(combined, appLabelLower) && "use $appLabelLower" !in combined && "use blocker" !in combined) {
            return false
        }

        val trimmedTitle = titleLower.trim()
        val hasA11yHeader = trimmedTitle == "accessibility" ||
            trimmedTitle == "downloaded apps" ||
            trimmedTitle == "downloaded services" ||
            trimmedTitle == "installed services" ||
            trimmedTitle == "accessibility services" ||
            trimmedTitle == "অ্যাক্সেসিবিলিটি" ||
            (mentionsSelf(trimmedTitle, appLabelLower, appPkgLower) &&
                ("use " in combined || "shortcut" in combined || "accessibility" in combined))
        if (hasA11yHeader) return true

        return "downloaded apps" in combined ||
            "downloaded services" in combined ||
            "installed services" in combined ||
            "accessibility services" in combined ||
            ("installed apps" in combined && "accessibility" in combined) ||
            "screen readers" in combined ||
            "talkback" in combined ||
            "select to speak" in combined ||
            "switch access" in combined ||
            "color and motion" in combined ||
            "interaction controls" in combined ||
            "accessibility shortcuts" in combined ||
            "more downloaded services" in combined ||
            "accessibility menu" in combined ||
            "use blocker" in combined ||
            "use $appLabelLower" in combined ||
            "blocker shortcut" in combined ||
            isStopAccessibilityConfirmation(combined, appLabelLower) ||
            "ব্লকার ব্যবহার" in combined ||
            ("accessibility" in combined && ("system controls" in combined || "caption preferences" in combined || "audio" in combined || "general" in combined))
    }

    private fun isAccessibilityMainList(combinedLower: String): Boolean {
        val hasListHeader = "downloaded apps" in combinedLower ||
            "downloaded services" in combinedLower ||
            "installed apps" in combinedLower ||
            "installed services" in combinedLower ||
            "interaction controls" in combinedLower ||
            "system controls" in combinedLower ||
            "screen readers" in combinedLower ||
            "accessibility shortcuts" in combinedLower ||
            "more downloaded services" in combinedLower ||
            "talkback" in combinedLower ||
            "select to speak" in combinedLower ||
            "switch access" in combinedLower
        val hasDetailControl = "use blocker" in combinedLower ||
            "stop blocker" in combinedLower ||
            "turn off blocker" in combinedLower ||
            "turning off blocker" in combinedLower
        return hasListHeader && !hasDetailControl
    }

    private fun isSystemPromptPackage(pkgLower: String): Boolean =
        pkgLower == "android" || pkgLower == "com.android.systemui"

    fun evaluate(input: TamperEvalInput): TamperDecision {
        if (input.isDebugBuild || !input.isProtectionActive) {
            return TamperDecision.Allow
        }

        val evPkg = input.eventPackage.trim().lowercase()
        val rootPkg = input.rootPackage.trim().lowercase()
        val appPkgLower = input.appPackage.trim().lowercase().ifEmpty { "com.blocker" }
        val appNameLower = input.appLabel.trim().lowercase().ifEmpty { "blocker" }

        if (evPkg == appPkgLower || rootPkg == appPkgLower) {
            return TamperDecision.Allow
        }

        val inVerifiedSettings = isVerifiedSettingsPackage(evPkg) || isVerifiedSettingsPackage(rootPkg)
        val inVerifiedInstaller = isVerifiedInstallerPackage(evPkg) || isVerifiedInstallerPackage(rootPkg)

        val clsLower = input.className.lowercase()
        val titleLower = input.windowTitle.lowercase()
        val nodesLower = input.nodeText.lowercase()
        val clickedLower = input.clickedText.lowercase()
        val combinedText = "$titleLower $nodesLower $clickedLower".trim()

        val systemStopPrompt = (isSystemPromptPackage(evPkg) || isSystemPromptPackage(rootPkg)) &&
            mentionsSelf(combinedText, appNameLower, appPkgLower) &&
            (isStopAccessibilityConfirmation(combinedText, appNameLower) || "do you want to uninstall" in combinedText)

        // Strictly ignore all non-Settings, non-Installer packages (e.g. Launchers, SystemUI, WhatsApp, Browsers)
        if (!inVerifiedSettings && !inVerifiedInstaller && !systemStopPrompt) {
            return TamperDecision.Allow
        }

        val selfInWindow = mentionsSelf(combinedText, appNameLower, appPkgLower)
        val selfInClicked = mentionsSelf(clickedLower, appNameLower, appPkgLower)

        // Rule C: Block ENTIRE Accessibility Settings pages (Standard & Device Owner, never bypassed by filtering pause)
        if (inVerifiedSettings || systemStopPrompt) {
            if (isSystemPromptPackage(evPkg) || isSystemPromptPackage(rootPkg)) {
                if (isStopAccessibilityConfirmation(combinedText, appNameLower)) {
                    return TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY)
                }
            } else if (isAccessibilitySettingsPage(
                    classNameLower = clsLower,
                    titleLower = titleLower,
                    nodeTextLower = "$nodesLower $clickedLower".trim(),
                    appLabelLower = appNameLower,
                    appPkgLower = appPkgLower
                )
            ) {
                return TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY)
            }
        }

        if (input.isDeviceOwnerLocked) {
            return TamperDecision.Allow
        }

        // Rule B: PackageInstaller Uninstall Lock (APK updates & fresh installs allowed)
        if (inVerifiedInstaller && selfInWindow) {
            val hasUninstall = "uninstall" in combinedText ||
                "do you want to uninstall" in combinedText ||
                "delete" in combinedText ||
                "remove" in combinedText ||
                "আনইনস্টল" in combinedText
            if (hasUninstall) {
                return TamperDecision.Block(TamperRule.RULE_B_UNINSTALL)
            }
            val hasInstallOrUpdate = "update" in combinedText ||
                "do you want to update" in combinedText ||
                "install" in combinedText ||
                "updating" in combinedText ||
                "app installed" in combinedText ||
                "আপডেট" in combinedText ||
                "ইনস্টল" in combinedText
            if (hasInstallOrUpdate) {
                return TamperDecision.Allow
            }
        }

        // Rule D: Device Admin Deactivation Lock (re-activation when !isDeviceAdminActive always allowed)
        val isDeviceAdminSurface = "deviceadmin" in clsLower ||
            "device admin" in combinedText ||
            "device administrator" in combinedText ||
            "admin app" in combinedText
        if (isDeviceAdminSurface) {
            if (!input.isDeviceAdminActive) {
                return TamperDecision.Allow
            }
            val hasDeactivateControl = "deactivate" in combinedText ||
                "deactivate this device admin app" in combinedText ||
                "deactivate & uninstall" in combinedText ||
                ("device admin" in combinedText && "remove" in combinedText) ||
                "নিষ্ক্রিয়" in combinedText
            val isExplicitDeactivationPrompt = hasDeactivateControl && !("activate" in combinedText && !hasDeactivateControl)
            val clickedAdminRow = input.eventType == EVENT_VIEW_CLICKED && selfInClicked
            if (selfInWindow && (isExplicitDeactivationPrompt || clickedAdminRow)) {
                return TamperDecision.Block(TamperRule.RULE_D_DEVICE_ADMIN)
            }
            return TamperDecision.Allow
        }

        // Rule A: Blocker App Info Lock (never bypassed by filtering pause, ADB window, or grant flow)
        if (inVerifiedSettings) {
            val hasAppInfoControls = "uninstall" in combinedText ||
                "force stop" in combinedText ||
                "clear storage" in combinedText ||
                "clear data" in combinedText ||
                "storage & cache" in combinedText ||
                "app info" in combinedText ||
                ("notifications" in combinedText && "permissions" in combinedText) ||
                ("open" in combinedText && "force stop" in combinedText) ||
                "appinfo" in clsLower ||
                "installedappdetails" in clsLower ||
                "applicationdetails" in clsLower
            if (selfInWindow && hasAppInfoControls) {
                return TamperDecision.Block(TamperRule.RULE_A_APP_INFO)
            }

            val isExplicitAppListClick = input.eventType == EVENT_VIEW_CLICKED &&
                selfInClicked &&
                !input.isGrantWindowAllowed &&
                !isAccessibilityMainList(combinedText)
            if (isExplicitAppListClick) {
                return TamperDecision.Block(TamperRule.RULE_A_APP_INFO)
            }
        }

        // Rule E: Inner Date & Time Lock (Parent Settings -> System menu always allowed)
        if (inVerifiedSettings) {
            val isParentSystemMenu = "developer options" in combinedText ||
                "languages" in combinedText ||
                "language & input" in combinedText ||
                "languages & input" in combinedText ||
                "system update" in combinedText ||
                "reset options" in combinedText ||
                "gestures" in combinedText ||
                "backup" in combinedText ||
                "multiple users" in combinedText

            val isDateTimeClass = "datetimesettings" in clsLower ||
                "zonepicker" in clsLower ||
                "datepickerdialog" in clsLower ||
                "timepickerdialog" in clsLower

            val hasInnerDateTimeControls = "set time automatically" in combinedText ||
                "automatic date & time" in combinedText ||
                "auto-set time" in combinedText ||
                "use network-provided time" in combinedText ||
                "set time zone automatically" in combinedText ||
                "automatic time zone" in combinedText ||
                "use 24-hour format" in combinedText ||
                "use locale default" in combinedText ||
                ("set date" in combinedText && "set time" in combinedText)

            if ((isDateTimeClass || hasInnerDateTimeControls) && !isParentSystemMenu) {
                return TamperDecision.Block(TamperRule.RULE_E_DATE_TIME)
            }

            // Rule F: USB / Wireless Debugging & Developer Options Lock
            // Bypassed ONLY during active 15-minute ADB Setup Window while !isDeviceOwner
            if (!input.isAdbSetupWindowActive) {
                val isDevClass = "developmentsettings" in clsLower ||
                    "developeroptions" in clsLower ||
                    "wirelessdebugging" in clsLower ||
                    "adbdialog" in clsLower ||
                    "adbwireless" in clsLower
                val hasDevControls = "usb debugging" in combinedText ||
                    "wireless debugging" in combinedText ||
                    "revoke usb debugging" in combinedText ||
                    ("developer options" in combinedText && !isParentSystemMenu)
                if (isDevClass || hasDevControls) {
                    return TamperDecision.Block(TamperRule.RULE_F_DEBUGGING)
                }
            }
        }

        return TamperDecision.Allow
    }

    const val ACCESSIBILITY_KICK_COOLDOWN_MS = 350L
    const val SETTINGS_PROCESS_KILL_DELAY_MS = 180L
    const val DEBUGGING_SWITCH_CLICK_COOLDOWN_MS = 400L
    const val AUTO_DISABLE_ADB_PASS_TIMEOUT_MS = 8_000L

    val SEARCH_DEV_SUBSTRINGS = listOf("developer option")

    fun isBlockedDevSettingsSearchQuery(queryLower: String): Boolean {
        val norm = queryLower.trim().lowercase()
        return SEARCH_DEV_SUBSTRINGS.any { it in norm }
    }

    fun shouldThrottleAccessibilityKick(nowElapsedMs: Long, lastKickElapsedMs: Long): Boolean {
        return lastKickElapsedMs > 0L && (nowElapsedMs - lastKickElapsedMs) < ACCESSIBILITY_KICK_COOLDOWN_MS
    }

    fun shouldThrottleDebuggingSwitchClick(nowElapsedMs: Long, lastClickElapsedMs: Long): Boolean {
        return lastClickElapsedMs > 0L && (nowElapsedMs - lastClickElapsedMs) < DEBUGGING_SWITCH_CLICK_COOLDOWN_MS
    }

    fun settingsProcessesToKill(settingsPkg: String?, ownPackage: String): List<String> {
        val ownLower = ownPackage.trim().lowercase()
        val candidates = ArrayList<String>(3)
        val livePkg = settingsPkg?.trim().orEmpty()
        if (livePkg.isNotEmpty()) candidates.add(livePkg)
        candidates.add("com.android.settings")
        candidates.add("com.transsion.settings")

        val out = ArrayList<String>(candidates.size)
        val seen = HashSet<String>(candidates.size)
        for (raw in candidates) {
            val clean = raw.trim()
            val lower = clean.lowercase()
            if (clean.isEmpty()) continue
            if (lower == ownLower) continue
            if (lower == "android" || lower == "com.android.systemui") continue
            if ("launcher" in lower || lower == "com.transsion.xoslauncher") continue
            if (!isVerifiedSettingsPackage(lower) && "settings" !in lower) continue
            if (seen.add(lower)) {
                out.add(clean)
            }
        }
        return out
    }

    fun executeAccessibilitySettingsKick(
        isStopDialog: Boolean,
        settingsPkg: String?,
        ownPackage: String,
        nowElapsedMs: Long,
        lastKickElapsedMs: Long,
        clickStopDialogCancel: () -> Unit,
        performBack: () -> Unit,
        performHome: () -> Unit,
        scheduleBackgroundKill: (delayMs: Long, packagesToKill: List<String>) -> Unit
    ): Long {
        if (shouldThrottleAccessibilityKick(nowElapsedMs, lastKickElapsedMs)) {
            return lastKickElapsedMs
        }
        if (isStopDialog) {
            clickStopDialogCancel()
        }
        performBack()
        performHome()
        val targets = settingsProcessesToKill(settingsPkg, ownPackage)
        if (targets.isNotEmpty()) {
            scheduleBackgroundKill(SETTINGS_PROCESS_KILL_DELAY_MS, targets)
        }
        return nowElapsedMs
    }
}
