package com.blocker

import com.blocker.data.AdultAppBlockEngine
import com.blocker.data.EncryptedBlocklistLoader
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream

class AdultAppBlockEngineTest {

    private fun openAsset(name: String): File {
        val candidates = listOf(
            File("src/main/assets/$name"),
            File("app/src/main/assets/$name")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Missing encrypted asset $name in ${File(".").absolutePath}")
    }

    @Test
    fun blpEncDecryptsCleanly_andCoversAllCatalogedAppsAndCompanionDomains() {
        val blpFile = openAsset("bl_p.enc")
        val state = FileInputStream(blpFile).use { AdultAppBlockEngine.loadFromStream(it) }

        assertTrue(state.isLoaded)
        assertTrue(state.exactPackageSet.size >= 26)
        val totalTokens = state.singleWordTokens.size + state.phraseTokens.size
        assertTrue(totalTokens >= 57)

        // Verify companion domains are also synced inside bl_d.enc
        val bldFile = openAsset("bl_d.enc")
        val domains = FileInputStream(bldFile).use { EncryptedBlocklistLoader.decryptLinesFromStream(it) }
            .map { it.lowercase() }
            .toHashSet()
        listOf(
            "nutaku.net", "mikandi.com", "hentoid.com", "e-hentai.org", "exhentai.org",
            "nhentai.net", "hentaihaven.xxx", "literotica.com", "pornhub.com", "xnxx.com",
            "xvideos.com", "milevids.com", "istripper.com", "wankz.com", "wankzvr.com",
            "pornoxo.com", "ullu.app", "altt.co.in", "altbalaji.com", "primeshots.in",
            "voovi.app", "camfrog.com", "stripchat.com", "bigo.tv", "feeld.co",
            "go3fun.co", "grindr.com", "fetlife.com"
        ).forEach { domain ->
            assertTrue("Missing companion domain in bl_d.enc: $domain", domain in domains)
        }
    }

    @Test
    fun exactAdultPackages_matchImmediately() {
        val state = FileInputStream(openAsset("bl_p.enc")).use { AdultAppBlockEngine.loadFromStream(it) }

        listOf(
            "me.devsaki.hentoid",
            "com.project.nutaku",
            "cdi.videostreaming.app",
            "com.fliptankes",
            "com.mikandi.android.v3.manager",
            "cm.aptoide.pt",
            "com.grindrapp.android",
            "sg.bigo.live",
            "co.feeld"
        ).forEach { pkg ->
            assertTrue("Expected exact package match for $pkg", AdultAppBlockEngine.matchesRule(pkg, null, state))
        }
    }

    @Test
    fun sideloadedRandomizedClonesMatch_whileBenignAppsDoNotFalsePositive() {
        val state = FileInputStream(openAsset("bl_p.enc")).use { AdultAppBlockEngine.loadFromStream(it) }

        // Sideloaded clones with randomized package IDs
        listOf(
            "JHenTai",
            "Hentai Haven",
            "AIO Streamer",
            "WankzVR",
            "FetLife",
            "18+ Live – Video Chat",
            "HotShots Digital",
            "ALTT",
            "Ullu",
            "FreePornhubClone"
        ).forEach { label ->
            assertTrue(
                "Expected randomized clone with label '$label' to be caught",
                AdultAppBlockEngine.matchesRule("com.random.xyz123", label, state)
            )
        }

        // Benign apps / boundary collision regression checks ("altt" vs "Wallet", "18+" vs "18 Wheeler")
        listOf(
            "com.whatsapp" to "WhatsApp",
            "com.android.settings" to "Settings",
            "com.example.finance" to "My Wallet",
            "com.fitness.tracker" to "Pullup Tracker",
            "com.sim.truck" to "18 Wheeler Pro",
            "com.spotify.music" to "Spotify"
        ).forEach { (pkg, label) ->
            assertFalse(
                "False positive on benign app $pkg ($label)",
                AdultAppBlockEngine.matchesRule(pkg, label, state)
            )
        }
    }

    @Test
    fun webApkPackageWithAdultLabelOrPageContentIsIntercepted() {
        val state = FileInputStream(openAsset("bl_p.enc")).use { AdultAppBlockEngine.loadFromStream(it) }
        val bldDomains = FileInputStream(openAsset("bl_d.enc")).use {
            EncryptedBlocklistLoader.decryptLinesFromStream(it).map { d -> d.lowercase() }.toHashSet()
        }

        val sampleWebApk = "org.chromium.webapk.a1b2c3"
        assertTrue(BrowserRegistry.isWebApkPackage(sampleWebApk))
        assertTrue(BrowserRegistry.isWebApkPackage("com.sec.android.app.sbrowser.webapk.x99"))

        // Adult PWA labels caught on launch
        assertTrue(AdultAppBlockEngine.matchesWebApkLabel(sampleWebApk, "Stripchat", state = state))
        assertTrue(AdultAppBlockEngine.matchesWebApkLabel(sampleWebApk, "FetLife", state = state))
        assertTrue(AdultAppBlockEngine.matchesWebApkLabel(sampleWebApk, "Pornhub", state = state))

        // Benign PWA label is NOT blocked
        assertFalse(AdultAppBlockEngine.matchesWebApkLabel(sampleWebApk, "Spotify", state = state))

        // Domain inside WebAPK content is caught by domain matcher
        assertNotNull(EncryptedBlocklistLoader.findMatchingDomain("fetlife.com", bldDomains))
        assertNotNull(EncryptedBlocklistLoader.findMatchingDomain("stripchat.com", bldDomains))
    }

    @Test
    fun deviceOwnerUnknownSourcesRestriction_enforcedUnderLockdownAndLiftedOnlyIn15MinWindow() {
        // Release + Device Owner + Protection Active + No active 15m window -> ENFORCED
        assertTrue(
            DeviceOwnerController.shouldEnforceUnknownSourcesRestriction(
                isDebugBuild = false,
                isDeviceOwner = true,
                isProtectionActive = true,
                isDo15MinWindowActive = false
            )
        )
        assertFalse(
            DeviceOwnerController.shouldLiftUnknownSourcesRestrictionForWindow(
                isDebugBuild = false,
                isDeviceOwner = true,
                isDo15MinWindowActive = false
            )
        )

        // During active 15m DO typing-challenge debugging/update window -> LIFTED temporarily
        assertFalse(
            DeviceOwnerController.shouldEnforceUnknownSourcesRestriction(
                isDebugBuild = false,
                isDeviceOwner = true,
                isProtectionActive = true,
                isDo15MinWindowActive = true
            )
        )
        assertTrue(
            DeviceOwnerController.shouldLiftUnknownSourcesRestrictionForWindow(
                isDebugBuild = false,
                isDeviceOwner = true,
                isDo15MinWindowActive = true
            )
        )

        // Debug build with DO & Protection active -> full strictness still enforced; non-DO -> NOT enforced
        assertTrue(
            DeviceOwnerController.shouldEnforceUnknownSourcesRestriction(
                isDebugBuild = true,
                isDeviceOwner = true,
                isProtectionActive = true,
                isDo15MinWindowActive = false
            )
        )
        assertFalse(
            DeviceOwnerController.shouldEnforceUnknownSourcesRestriction(
                isDebugBuild = false,
                isDeviceOwner = false,
                isProtectionActive = true,
                isDo15MinWindowActive = false
            )
        )
    }
}
