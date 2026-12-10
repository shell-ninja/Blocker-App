package com.blocker

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Triggered via AlarmManager.ELAPSED_REALTIME_WAKEUP when the 15-minute
 * USB/Wireless Debugging unlock window expires, immediately re-engaging debugging restrictions.
 */
class AdbRelockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        runCatching {
            val rem = TamperGuardPolicy.getAdbSetupRemainingMs(context)
            if (rem <= 0L) {
                TamperGuardPolicy.clearAdbSetupWindow(context, reengage = true)
            } else {
                TamperGuardPolicy.scheduleAdbRelockAlarmIfNeeded(context, rem)
            }
        }
    }
}
