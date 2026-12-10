package com.blocker

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.SystemClock

/**
 * Standard-Mode (non-Device-Owner) panic screen-lock via DevicePolicyManager.lockNow().
 *
 * Strictly guarded to Release builds with Protection Mode active, non-Device-Owner mode,
 * active Device Admin, and a strict 4-second monotonic cooldown so it can never cause a
 * lock loop. Only invoked on explicit last-stage tamper confirmation dialogs or Device Admin
 * deactivation attempts.
 */
object StandardModePanicLock {

    const val PANIC_LOCK_COOLDOWN_MS = 4_000L

    @Volatile
    private var lastLockElapsedMs: Long = 0L

    private val lock = Any()

    /**
     * Pure JVM-testable policy guard & monotonic 4-second cooldown check.
     */
    @Suppress("UNUSED_PARAMETER")
    fun shouldTriggerPanicLock(
        isDebugBuild: Boolean,
        isProtectionActive: Boolean,
        isDeviceOwner: Boolean,
        isAdminActive: Boolean,
        nowElapsedMs: Long,
        lastLockElapsedMs: Long
    ): Boolean {
        if (!isProtectionActive || isDeviceOwner || !isAdminActive) {
            return false
        }
        if (lastLockElapsedMs > 0L && (nowElapsedMs - lastLockElapsedMs) < PANIC_LOCK_COOLDOWN_MS) {
            return false
        }
        return true
    }

    /**
     * Stateful JVM-testable trigger gate using caller-supplied clock and lock action.
     */
    fun tryTriggerWithAction(
        isDebugBuild: Boolean,
        isProtectionActive: Boolean,
        isDeviceOwner: Boolean,
        isAdminActive: Boolean,
        nowElapsedMs: Long,
        performLockNow: () -> Boolean
    ): Boolean {
        synchronized(lock) {
            if (!shouldTriggerPanicLock(
                    isDebugBuild = isDebugBuild,
                    isProtectionActive = isProtectionActive,
                    isDeviceOwner = isDeviceOwner,
                    isAdminActive = isAdminActive,
                    nowElapsedMs = nowElapsedMs,
                    lastLockElapsedMs = lastLockElapsedMs
                )
            ) {
                return false
            }
            lastLockElapsedMs = nowElapsedMs
        }
        return runCatching { performLockNow() }.getOrDefault(false)
    }

    fun resetCooldownForTesting() {
        synchronized(lock) {
            lastLockElapsedMs = 0L
        }
    }

    fun triggerIfAllowed(context: Context): Boolean {
        val appCtx = context.applicationContext
        val isProtectionActive = ProtectionStateCache.isProtectionActiveNow(appCtx) &&
            BlockerStore.active(appCtx) &&
            !BlockerStore.guardOpen(appCtx, "protection") &&
            !BlockerStore.guardOpen(appCtx, "shield")
        val isOwner = DeviceOwnerController.isDeviceOwner(appCtx)
        val dpm = appCtx.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        val admin = DeviceOwnerHelper.getAdminComponent(appCtx)
        val adminActive = runCatching { dpm.isAdminActive(admin) }.getOrDefault(false)

        return tryTriggerWithAction(
            isDebugBuild = BuildConfig.DEBUG,
            isProtectionActive = isProtectionActive,
            isDeviceOwner = isOwner,
            isAdminActive = adminActive,
            nowElapsedMs = SystemClock.elapsedRealtime(),
            performLockNow = {
                dpm.lockNow()
                true
            }
        )
    }
}
