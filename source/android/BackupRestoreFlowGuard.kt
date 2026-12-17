package com.blocker

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import java.util.Locale

/**
 * Monotonic, time-bounded guard allowing Android's system Storage Access Framework (SAF)
 * document picker exclusively during Blocker's own Backup export or Restore import flow.
 *
 * Cleared immediately when the ActivityResultLauncher callback finishes, or auto-expires
 * after [MAX_WINDOW_MS] (90 seconds). Never overrides Stage 4 Strict Focus or Study Mode.
 */
object BackupRestoreFlowGuard {

    const val MAX_WINDOW_MS: Long = 90_000L

    internal val DEFAULT_SAF_PACKAGES_LOWER: Set<String> = setOf(
        "com.google.android.documentsui",
        "com.android.documentsui",
        "com.android.externalstorage",
        "com.android.providers.downloads.ui",
        "com.android.providers.media.module"
    )

    @Volatile
    private var activeUntilElapsedMs: Long = 0L

    @Volatile
    private var dynamicSafPackagesLower: Set<String> = emptySet()

    fun begin(context: Context, nowElapsedMs: Long = SystemClock.elapsedRealtime()) {
        val discovered = runCatching { resolveSafPickerPackages(context.packageManager) }
            .getOrDefault(emptySet())
        dynamicSafPackagesLower = discovered
        activeUntilElapsedMs = nowElapsedMs + MAX_WINDOW_MS
    }

    internal fun beginForTest(
        safPackagesLower: Set<String> = emptySet(),
        nowElapsedMs: Long
    ) {
        dynamicSafPackagesLower = safPackagesLower.map { it.trim().lowercase(Locale.ROOT) }.toSet()
        activeUntilElapsedMs = nowElapsedMs + MAX_WINDOW_MS
    }

    fun end() {
        activeUntilElapsedMs = 0L
        dynamicSafPackagesLower = emptySet()
    }

    fun isActive(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Boolean {
        val deadline = activeUntilElapsedMs
        if (deadline <= 0L) return false
        if (nowElapsedMs >= deadline) {
            activeUntilElapsedMs = 0L
            dynamicSafPackagesLower = emptySet()
            return false
        }
        return true
    }

    fun isAllowedSafPackage(
        rawPkg: String?,
        nowElapsedMs: Long = SystemClock.elapsedRealtime()
    ): Boolean {
        if (!isActive(nowElapsedMs)) return false
        val norm = rawPkg?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (norm.isEmpty()) return false
        return norm in DEFAULT_SAF_PACKAGES_LOWER || norm in dynamicSafPackagesLower
    }

    private fun resolveSafPickerPackages(pm: PackageManager): Set<String> {
        val intents = listOf(
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
            },
            Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            },
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
        )
        return buildSet {
            for (intent in intents) {
                val resolved = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    }
                }.getOrNull()
                resolved?.activityInfo?.packageName?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }?.let {
                    add(it)
                }
                val queried = runCatching {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
                    } else {
                        @Suppress("DEPRECATION")
                        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    }
                }.getOrDefault(emptyList())
                queried.mapNotNull { it.activityInfo?.packageName?.trim()?.lowercase(Locale.ROOT) }
                    .filter { it.isNotEmpty() }
                    .forEach { add(it) }
            }
        }
    }
}
