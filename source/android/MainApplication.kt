package com.blocker

import android.app.Application
import com.blocker.data.EncryptedBlocklistLoader

class MainApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        SystemExemptions.init(this)
        BlockerStore.seedDefaultKeywordsMigration(this)
        EncryptedBlocklistLoader.initAsync(this)
        if (BlockerStore.set(this, "domains").isNotEmpty() || BlockerStore.set(this, "keywords").isNotEmpty()) {
            BlockerStore.syncBinaryBlocklist(this)
        }
    }
}
