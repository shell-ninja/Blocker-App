package com.blocker

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * 15-minute periodic JobScheduler health-check to keep BlockerForegroundService
 * alive and re-apply Device Owner policies if needed.
 */
class ProtectionWatchdogService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        runCatching {
            DirectBootState.load(applicationContext)
            if (!DirectBootState.isUserUnlocked(applicationContext)) {
                jobFinished(params, false)
                return false
            }
            if (BlockerStore.active(applicationContext) || BlockerStore.focusActive(applicationContext)) {
                BlockerForegroundService.start(applicationContext)
                AccessibilityAutoRestoreWatchdog.checkAndHeal(applicationContext)
                if (DeviceOwnerController.isDeviceOwner(applicationContext)) {
                    DeviceOwnerController.applyProtectionPolicies(
                        applicationContext,
                        BlockerStore.set(applicationContext, "apps")
                    )
                }
            }
        }
        jobFinished(params, false)
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false
}

object ProtectionWatchdogWorker {
    private const val JOB_ID = 1072

    fun schedule(context: Context) {
        runCatching {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val component = ComponentName(context, ProtectionWatchdogService::class.java)
            val info = JobInfo.Builder(JOB_ID, component)
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
            scheduler.schedule(info)
        }
    }
}
