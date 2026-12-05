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

    private fun isAccessibilityMainList(combinedLower: String): Boolean {
        val hasListHeader = "downloaded apps" in combinedLower ||
            "downloaded services" in combinedLower ||
            "installed apps" in combinedLower ||
            "installed services" in combinedLower ||
            "interaction controls" in combinedLower ||
            "system controls" in combinedLower ||
            "display and text" in combinedLower ||
            "text and display" in combinedLower ||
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
        if (input.isDebugBuild || !input.isProtectionActive || input.isDeviceOwnerLocked) {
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
            ("stop $appNameLower" in combinedText ||
                "stop blocker" in combinedText ||
                "turn off blocker" in combinedText ||
                "turning off blocker" in combinedText ||
                "turn off $appNameLower" in combinedText ||
                "turning off $appNameLower" in combinedText ||
                "do you want to uninstall" in combinedText)

        // Strictly ignore all non-Settings, non-Installer packages (e.g. WhatsApp, Messenger, Browsers)
        if (!inVerifiedSettings && !inVerifiedInstaller && !systemStopPrompt) {
            return TamperDecision.Allow
        }

        val selfInWindow = mentionsSelf(combinedText, appNameLower, appPkgLower)
        val selfInClicked = mentionsSelf(clickedLower, appNameLower, appPkgLower)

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

        // Rule C: Accessibility Disable Lock (never bypassed by filtering pause or ADB setup window)
        if (inVerifiedSettings || systemStopPrompt) {
            val isStopPrompt = "stop blocker" in combinedText ||
                "turn off blocker" in combinedText ||
                "turning off blocker" in combinedText ||
                "stop $appNameLower" in combinedText ||
                "turn off $appNameLower" in combinedText ||
                "turning off $appNameLower" in combinedText ||
                ("বন্ধ" in combinedText && selfInWindow && "accessibility" in combinedText)
            if (isStopPrompt) {
                return TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY)
            }

            val isA11yContext = "accessibility" in combinedText ||
                "installed apps" in combinedText ||
                "downloaded apps" in combinedText ||
                "installed services" in combinedText ||
                "downloaded services" in combinedText ||
                "toggleaccessibilityservice" in clsLower ||
                "togglefeaturepreferencefragment" in clsLower ||
                "অ্যাক্সেসিবিলিটি" in combinedText
            if (inVerifiedSettings && input.eventType == EVENT_VIEW_CLICKED && isA11yContext && selfInClicked) {
                return TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY)
            }

            val hasA11yDetailSignals = "use blocker" in combinedText ||
                "use $appNameLower" in combinedText ||
                "shortcut" in combinedText ||
                "toggleaccessibilityservice" in clsLower ||
                "togglefeaturepreferencefragment" in clsLower ||
                ("accessibility" in combinedText && !isAccessibilityMainList(combinedText))
            if (inVerifiedSettings && selfInWindow && hasA11yDetailSignals) {
                return TamperDecision.Block(TamperRule.RULE_C_ACCESSIBILITY)
            }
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
}
