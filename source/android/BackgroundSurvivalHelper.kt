package com.blocker

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import java.util.Locale

/**
 * Universal Background & RAM Protection helper across all Android OEMs.
 */
object BackgroundSurvivalHelper {

    data class BrandSurvivalGuidance(
        val title: String,
        val instruction: String
    )

    fun getBrandGuidance(): BrandSurvivalGuidance {
        val mfg = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)
        val instruction = when {
            mfg.contains("transsion") || mfg.contains("infinix") || mfg.contains("tecno") || mfg.contains("itel") ->
                "Open Phone Master -> Boost / Speedup Protected Apps & Auto-Start and whitelist Blocker."
            mfg.contains("samsung") ->
                "Open Device Care -> Battery -> Background usage limits -> Never auto sleeping apps and add Blocker."
            mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco") ->
                "Open Security -> Permissions -> Autostart and set Battery saver to No restrictions for Blocker."
            mfg.contains("oppo") || mfg.contains("realme") || mfg.contains("oneplus") ->
                "Open Phone Manager / Battery -> Allow background activity & Auto-launch for Blocker."
            mfg.contains("vivo") || mfg.contains("iqoo") ->
                "Open iManager -> App Manager -> Autostart & High background power consumption for Blocker."
            mfg.contains("huawei") || mfg.contains("honor") ->
                "Open Optimizer / App Launch -> Manage manually (Auto-launch + Run in background) for Blocker."
            else ->
                "Open App Info -> App battery usage -> Unrestricted so Android never stops Blocker."
        }
        return BrandSurvivalGuidance(
            title = "Background & RAM Protection",
            instruction = instruction
        )
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean = runCatching {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    private fun markLaunchingSystemSettings() {
        PermissionFlowTracker.beginFeatureGrant(AllowedGrantType.BATTERY_UNRESTRICTED)
    }

    fun requestIgnoreBatteryOptimizations(context: Context, returnRoute: String = "settings") {
        markLaunchingSystemSettings()
        PermissionAutoReturnMonitor.startWatching(
            context.applicationContext,
            PermissionType.BATTERY_UNRESTRICTED,
            returnRoute
        )
        val ok = runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
        if (!ok) {
            PermissionAutoReturnMonitor.cancel()
            openAppInfo(context)
        }
    }

    fun openBackgroundProtection(context: Context, returnRoute: String = "settings") {
        if (!isIgnoringBatteryOptimizations(context)) {
            requestIgnoreBatteryOptimizations(context, returnRoute)
            return
        }
        openOemAutoStartOrProtectedApps(context)
    }

    fun openOemAutoStartOrProtectedApps(context: Context) {
        markLaunchingSystemSettings()
        val pm = context.packageManager
        val mfg = Build.MANUFACTURER.orEmpty().lowercase(Locale.ROOT)

        val oemIntents = buildList {
            if (mfg.contains("samsung")) {
                add(Intent().setComponent(ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity")))
                add(Intent().setComponent(ComponentName("com.samsung.android.sm", "com.samsung.android.sm.battery.ui.BatteryActivity")))
            }
            if (mfg.contains("xiaomi") || mfg.contains("redmi") || mfg.contains("poco")) {
                add(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")))
            }
            if (mfg.contains("oppo") || mfg.contains("realme") || mfg.contains("oneplus")) {
                add(Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")))
                add(Intent().setComponent(ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity")))
            }
            if (mfg.contains("vivo") || mfg.contains("iqoo")) {
                add(Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")))
                add(Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")))
            }
            if (mfg.contains("huawei") || mfg.contains("honor")) {
                add(Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")))
                add(Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity")))
            }
            if (mfg.contains("transsion") || mfg.contains("infinix") || mfg.contains("tecno") || mfg.contains("itel")) {
                add(Intent().setComponent(ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")))
                add(Intent().setComponent(ComponentName("com.transsion.phonemaster", "com.transsion.phonemaster.MainActivity")))
            }
            // Cross-OEM fallbacks if manufacturer string differs
            add(Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")))
            add(Intent().setComponent(ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity")))
            add(Intent().setComponent(ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")))
            add(Intent().setComponent(ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity")))
            add(Intent().setComponent(ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity")))
            add(Intent().setComponent(ComponentName("com.transsion.phonemaster", "com.cyin.himgr.autostart.AutoStartActivity")))
        }

        for (intent in oemIntents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching { pm.resolveActivity(intent, 0) }.getOrNull()
            if (resolved != null) {
                val started = runCatching { context.startActivity(intent); true }.getOrDefault(false)
                if (started) return
            }
        }
        openAppInfo(context)
    }

    fun openAppInfo(context: Context) {
        markLaunchingSystemSettings()
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}
