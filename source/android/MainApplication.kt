package com.blocker

import android.app.Application
import com.blocker.data.EncryptedBlocklistLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MainApplication : Application() {

    private val appInitScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DirectBootState.load(this)
        if (!DirectBootState.isUserUnlocked(this)) {
            return
        }
        BlockerStore.applyNightMode(this)
        appInitScope.launch {
            runCatching {
                SystemExemptions.init(this@MainApplication)
                ProtectionWatchdogWorker.schedule(this@MainApplication)
                DeviceOwnerController.applyMaxLockdown(this@MainApplication)
                BlockerStore.seedDefaultKeywordsMigration(this@MainApplication)
                EncryptedBlocklistLoader.initAsync(this@MainApplication)
                com.blocker.data.AdultAppBlockEngine.initAsync(this@MainApplication)
                if (BlockerStore.set(this@MainApplication, "domains").isNotEmpty() ||
                    BlockerStore.set(this@MainApplication, "keywords").isNotEmpty()
                ) {
                    BlockerStore.syncBinaryBlocklist(this@MainApplication)
                }
                DirectBootState.syncFromCredentialProtected(this@MainApplication)
            }
        }
    }
}
