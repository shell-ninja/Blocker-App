package com.blocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Receives system time/timezone changes and shutdown events so monotonic countdowns
 * checkpoint elapsed hardware time accurately without trusting manipulated wall clocks.
 */
class TimeTamperReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        when (action) {
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> {
                MonotonicClockGuard.onSystemTimeOrAutoTimeChanged(context)
            }
            Intent.ACTION_SHUTDOWN,
            "android.intent.action.QUICKBOOT_POWEROFF" -> {
                MonotonicClockGuard.checkpointAll(context, fromShutdown = true)
            }
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                MonotonicClockGuard.onBootCompleted(context)
            }
        }
    }
}
