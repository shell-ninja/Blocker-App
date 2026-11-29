package com.blocker

import android.app.ActivityManager
import android.content.Context
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import com.blocker.data.BlockerRepository
import com.blocker.ui.BlockerAppRoot
import com.blocker.ui.components.RoyalObsidianBackground
import com.blocker.ui.theme.BlockerTheme
import com.blocker.ui.theme.NordicColors

object PermissionFlowTracker {
    @Volatile
    var isLaunchingPermissionIntent: Boolean = false
    @Volatile
    var lastDndPermissionRequestMs: Long = 0L
    @Volatile
    var lastNotificationAccessRequestMs: Long = 0L
    @Volatile
    var lastBatteryPermissionRequestMs: Long = 0L
    @Volatile
    var lastAccessibilityPermissionRequestMs: Long = 0L
    @Volatile
    var isOnPermissionSetupScreen: Boolean = true
}

class MainActivity : ComponentActivity() {

    companion object {
        var isLaunchingExternal: Boolean
            get() = PermissionFlowTracker.isLaunchingPermissionIntent
            set(value) {
                PermissionFlowTracker.isLaunchingPermissionIntent = value
            }
        @Volatile
        var requestedTab: String? = null
    }

    private lateinit var repo: BlockerRepository

    private fun isLeavingForAllowedSystemFlow(): Boolean =
        PermissionFlowTracker.isLaunchingPermissionIntent

    private fun enforceRecentsExclusion() {
        runCatching {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.appTasks?.forEach { it.setExcludeFromRecents(true) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enforceRecentsExclusion()
        WindowCompat.setDecorFitsSystemWindows(window, false)

        val tab = intent?.getStringExtra("tab")
        if (tab != null) {
            requestedTab = tab
        }

        BlockerStore.autoClampStuckTimers(this)
        repo = BlockerRepository(this)

        setContent {
            BlockerTheme {
                RoyalObsidianBackground(modifier = Modifier.fillMaxSize()) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = Color.Transparent
                    ) {
                        BlockerAppRoot(repo = repo)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        BlockerStore.autoClampStuckTimers(this)
        PermissionFlowTracker.isLaunchingPermissionIntent = false
        enforceRecentsExclusion()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
        if (nm?.isNotificationPolicyAccessGranted == true) {
            PermissionFlowTracker.lastDndPermissionRequestMs = 0L
        }
        if (BlockerNotificationListenerService.isGranted(this)) {
            PermissionFlowTracker.lastNotificationAccessRequestMs = 0L
        }
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isIgnoringBatteryOptimizations(packageName) == true) {
            PermissionFlowTracker.lastBatteryPermissionRequestMs = 0L
        }
        if (::repo.isInitialized) {
            repo.refreshAll()
        }
    }

    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent?.getStringExtra("tab")
        if (tab != null) {
            requestedTab = tab
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!isLeavingForAllowedSystemFlow() && BlockerStore.isInitialSetupActivated(this)) {
            enforceRecentsExclusion()
            finishAndRemoveTask()
        }
    }

    override fun onPause() {
        super.onPause()
        if (!isChangingConfigurations &&
            !isLeavingForAllowedSystemFlow() &&
            BlockerStore.isInitialSetupActivated(this)
        ) {
            enforceRecentsExclusion()
            finishAndRemoveTask()
        }
    }

    override fun onStop() {
        super.onStop()
        enforceRecentsExclusion()
        if (!isChangingConfigurations &&
            !isLeavingForAllowedSystemFlow() &&
            BlockerStore.isInitialSetupActivated(this)
        ) {
            finishAndRemoveTask()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val isActivated = BlockerStore.isInitialSetupActivated(this)
        if (!isActivated || PermissionFlowTracker.isOnPermissionSetupScreen) {
            moveTaskToBack(true)
            return
        }
        enforceRecentsExclusion()
        finishAndRemoveTask()
    }
}
