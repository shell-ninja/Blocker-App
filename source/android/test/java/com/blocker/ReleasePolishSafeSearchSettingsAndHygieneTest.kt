package com.blocker

import com.blocker.SafeSearchGuard.SearchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReleasePolishSafeSearchSettingsAndHygieneTest {

    private fun resolveAppFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("project/android/app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Missing file $relativePath from ${File(".").absolutePath}")
    }

    @Test
    fun enforceStrictSafeSearchUrl_addsStrictParamAcrossAllSevenEngines_andStopsWhenStrictOrBare() {
        // Absent parameter -> silent rewrite (wasExplicitlyRelaxed = false)
        val casesMissing = listOf(
            "https://www.google.com/search?q=cats" to ("safe=active" to SearchEngine.GOOGLE),
            "www.bing.com/search?q=cats" to ("adlt=strict" to SearchEngine.BING),
            "https://duckduckgo.com/?q=cats" to ("kp=1" to SearchEngine.DUCKDUCKGO),
            "https://search.brave.com/search?q=cats" to ("safesearch=strict" to SearchEngine.BRAVE),
            "https://search.yahoo.com/search?p=cats" to ("vm=r" to SearchEngine.YAHOO),
            "https://yandex.com/search/?text=cats" to ("family=yes" to SearchEngine.YANDEX),
            "https://www.ecosia.org/search?q=cats" to ("safesearch=2" to SearchEngine.ECOSIA),
            "https://www.qwant.com/?q=cats" to ("s=2" to SearchEngine.QWANT)
        )
        for ((url, expected) in casesMissing) {
            val details = SafeSearchGuard.enforceStrictSafeSearchDetails(url)
            assertNotNull("Expected rewrite for $url", details)
            assertEquals(expected.second, details!!.engine)
            assertFalse("Absent param must rewrite silently without HUD for $url", details.wasExplicitlyRelaxed)
            assertTrue("Expected '${expected.first}' in ${details.strictUrl}", details.strictUrl.contains(expected.first))
            // Re-running on rewritten strict URL MUST return null (loop-free)
            assertNull("Strict URL must not loop: ${details.strictUrl}", SafeSearchGuard.enforceStrictSafeSearchUrl(details.strictUrl))
        }

        // Explicitly relaxed or disabled -> rewrites strict AND sets wasExplicitlyRelaxed = true
        val relaxedCases = listOf(
            "https://www.google.com/search?q=cats&safe=off" to "safe=active",
            "https://www.google.com/search?q=cats&safe=images" to "safe=active",
            "https://www.bing.com/search?q=cats&adlt=demote" to "adlt=strict",
            "https://duckduckgo.com/?q=cats&kp=-1" to "kp=1",
            "https://duckduckgo.com/?q=cats&kp=-2" to "kp=1",
            "https://search.brave.com/search?q=cats&safesearch=moderate" to "safesearch=strict",
            "https://search.yahoo.com/search?p=cats&vm=p" to "vm=r",
            "https://search.yahoo.com/search?p=cats&vm=m" to "vm=r",
            "https://yandex.ru/search/?text=cats&family=no" to "family=yes",
            "https://www.ecosia.org/search?q=cats&safesearch=1" to "safesearch=2",
            "https://www.ecosia.org/search?q=cats&safesearch=0" to "safesearch=2"
        )
        for ((url, expectedParam) in relaxedCases) {
            val details = SafeSearchGuard.enforceStrictSafeSearchDetails(url)
            assertNotNull("Expected relaxed rewrite for $url", details)
            assertTrue("Explicitly relaxed param should trigger SafeSearch HUD for $url", details!!.wasExplicitlyRelaxed)
            assertTrue(details.strictUrl.contains(expectedParam))
            assertNull(SafeSearchGuard.enforceStrictSafeSearchUrl(details.strictUrl))
        }

        // Bare domains, empty queries, and non-search domains return null
        assertNull(SafeSearchGuard.enforceStrictSafeSearchUrl("https://www.google.com/"))
        assertNull(SafeSearchGuard.enforceStrictSafeSearchUrl("google.com"))
        assertNull(SafeSearchGuard.enforceStrictSafeSearchUrl("https://duckduckgo.com/?q="))
        assertNull(SafeSearchGuard.enforceStrictSafeSearchUrl("https://en.wikipedia.org/wiki/Search?q=cats"))
    }

    @Test
    fun safeSearchSettingsUrlsAndNativeDnsUi_detectSettingsWithoutArticleFalsePositives() {
        val blockedSettings = listOf(
            "https://www.google.com/safesearch",
            "https://www.google.co.uk/preferences?hl=en",
            "https://www.bing.com/account/general",
            "https://bing.com/account",
            "https://duckduckgo.com/settings",
            "https://search.brave.com/settings",
            "https://search.yahoo.com/preferences",
            "https://yandex.com/tune/search",
            "https://www.ecosia.org/settings",
            "https://www.qwant.com/settings",
            "https://www.startpage.com/do/settings"
        )
        for (url in blockedSettings) {
            assertTrue("Expected SafeSearch settings URL block for $url", SafeSearchGuard.isBlockedSettingsUrl(url))
        }

        assertFalse(SafeSearchGuard.isBlockedSettingsUrl("https://www.google.com/search?q=ecosia+settings"))
        assertFalse(SafeSearchGuard.isBlockedSettingsUrl("https://www.google.com/search?q=safesearch"))

        // Genuine Chrome/Edge/Brave/Opera/Samsung/Firefox Secure DNS or SafeSearch Settings UI -> blocked
        assertTrue(
            SafeSearchGuard.evaluateNativeBrowserSettingsScreen(
                hasHttpWebPageUrl = false,
                hasWebViewArticle = false,
                hasNativeSettingsStructure = true,
                candidateLabels = listOf("Privacy and security", "Use secure DNS", "With your current service provider", "Choose another provider", "Off")
            )
        )
        assertTrue(
            SafeSearchGuard.evaluateNativeBrowserSettingsScreen(
                hasHttpWebPageUrl = false,
                hasWebViewArticle = false,
                hasNativeSettingsStructure = true,
                candidateLabels = listOf("Search settings", "Enable SafeSearch", "Strict", "Moderate", "Off")
            )
        )

        // Normal web article discussing DNS-over-HTTPS / SafeSearch -> NEVER false positive
        assertFalse(
            SafeSearchGuard.evaluateNativeBrowserSettingsScreen(
                hasHttpWebPageUrl = true,
                hasWebViewArticle = true,
                hasNativeSettingsStructure = false,
                candidateLabels = listOf("Use secure DNS", "DNS-over-HTTPS", "SafeSearch")
            )
        )
        assertFalse(
            SafeSearchGuard.evaluateNativeBrowserSettingsScreen(
                hasHttpWebPageUrl = true,
                hasWebViewArticle = false,
                hasNativeSettingsStructure = true,
                candidateLabels = listOf("Use secure DNS", "Choose another provider")
            )
        )
    }

    @Test
    fun dualSourceSettingsLockGate_catchesEvAndRootPkgAcrossOems_neverCallsLockNow() {
        // Case 1: eventPackage is android/null overlay while activeRootPackage is Samsung Settings -> KICK!
        val rootDecision = TamperKickDispatcher.evaluateDualSourceSettingsLockGate(
            isScreenInteractive = true,
            isKeyguardLocked = false,
            isProtectionActive = true,
            isSettingsLockActive = true,
            isPhoneLockoutActive = false,
            eventPackage = null,
            activeRootPackage = "com.samsung.android.settings",
            nowElapsedMs = 10_000L,
            lastDirectHomeElapsedMs = 0L
        )
        assertTrue(rootDecision.shouldKickAndConsumeEvent)
        assertEquals("com.samsung.android.settings", rootDecision.matchedSettingsPackage)
        assertTrue(rootDecision.shouldPerformDirectHomeNow)
        assertFalse(rootDecision.shouldCallLockNow)
        assertEquals(600L, rootDecision.curtainDurationMs)
        assertEquals(160L, rootDecision.verifyStep1DelayMs)
        assertEquals(260L, rootDecision.bgKillDelayMs)
        assertEquals(380L, rootDecision.verifyStep2DelayMs)
        assertTrue(rootDecision.killTargets.contains("com.android.settings"))
        assertTrue(rootDecision.killTargets.contains("com.samsung.android.settings"))

        // Case 2: direct Xiaomi / ColorOS / Transsion event within 250ms still consumes event & keeps 600ms curtain + verification
        val throttledHomeDecision = TamperKickDispatcher.evaluateDualSourceSettingsLockGate(
            isScreenInteractive = true,
            isKeyguardLocked = false,
            isProtectionActive = true,
            isSettingsLockActive = true,
            isPhoneLockoutActive = false,
            eventPackage = "com.oplus.settings",
            activeRootPackage = "com.transsion.XOSLauncher",
            nowElapsedMs = 10_100L,
            lastDirectHomeElapsedMs = 10_000L
        )
        assertTrue(throttledHomeDecision.shouldKickAndConsumeEvent)
        assertEquals("com.oplus.settings", throttledHomeDecision.matchedSettingsPackage)
        assertFalse(throttledHomeDecision.shouldPerformDirectHomeNow)
        assertFalse(throttledHomeDecision.shouldCallLockNow)

        // Case 3: Keyguard locked or APK installer update dialog -> never kicks
        val keyguardDecision = TamperKickDispatcher.evaluateDualSourceSettingsLockGate(
            isScreenInteractive = true,
            isKeyguardLocked = true,
            isProtectionActive = true,
            isSettingsLockActive = true,
            isPhoneLockoutActive = false,
            eventPackage = "com.android.settings",
            activeRootPackage = "com.android.settings",
            nowElapsedMs = 20_000L,
            lastDirectHomeElapsedMs = 0L
        )
        assertFalse(keyguardDecision.shouldKickAndConsumeEvent)

        val installerDecision = TamperKickDispatcher.evaluateDualSourceSettingsLockGate(
            isScreenInteractive = true,
            isKeyguardLocked = false,
            isProtectionActive = true,
            isSettingsLockActive = true,
            isPhoneLockoutActive = false,
            eventPackage = "com.google.android.packageinstaller",
            activeRootPackage = "com.google.android.packageinstaller",
            isEventInstallOrUpdateDialog = true,
            isRootInstallOrUpdateDialog = true,
            nowElapsedMs = 20_500L,
            lastDirectHomeElapsedMs = 0L
        )
        assertFalse(installerDecision.shouldKickAndConsumeEvent)
    }

    @Test
    fun virusTotalHeuristicHygiene_verifiedAcrossConfigManifestCodeAndGradle() {
        val a11yXml = resolveAppFile("src/main/res/xml/accessibility_service_config.xml").readText()
        assertFalse(a11yXml.contains("canTakeScreenshot"))
        assertFalse(a11yXml.contains("typeWindowsChanged"))
        assertFalse(a11yXml.contains("flagRetrieveInteractiveWindows"))

        val serviceKt = resolveAppFile("src/main/java/com/blocker/AccessibilityService.kt").readText()
        assertFalse(serviceKt.contains("StatusBarManager"))
        assertFalse(serviceKt.contains("collapsePanels"))
        assertFalse(serviceKt.contains("ACTION_CLOSE_SYSTEM_DIALOGS"))

        val manifestXml = resolveAppFile("src/main/AndroidManifest.xml").readText()
        assertTrue(manifestXml.contains("android:allowBackup=\"false\""))
        assertFalse(manifestXml.contains("android.permission.EXPAND_STATUS_BAR"))
        val httpsQueriesCount = Regex("""android:scheme="https"""").findAll(manifestXml).count()
        assertEquals("Duplicate HTTPS <queries> blocks found", 1, httpsQueriesCount)
        assertFalse(
            Regex("""android:name="\.ProtectionWatchdogService"[^>]*android:exported="true"""")
                .containsMatchIn(manifestXml)
        )

        val buildGradle = resolveAppFile("build.gradle").readText()
        assertTrue(Regex("""\bminifyEnabled\s+true\b""").containsMatchIn(buildGradle))
        assertTrue(Regex("""\bshrinkResources\s+true\b""").containsMatchIn(buildGradle))
        assertTrue(buildGradle.contains("enableV2Signing true"))
        assertTrue(buildGradle.contains("enableV3Signing true"))
        assertTrue(buildGradle.contains("signingConfig signingConfigs.release"))
        assertTrue(buildGradle.contains("keystorePropsFile"))

        val proguard = resolveAppFile("proguard-rules.pro").readText()
        assertTrue(proguard.contains("com.blocker.BlockerAccessibilityService"))
        assertTrue(proguard.contains("com.blocker.BlockerDeviceAdminReceiver"))
        assertTrue(proguard.contains("com.blocker.BlockerVpnService"))
        assertTrue(proguard.contains("com.blocker.NativeBlockerBridge"))
        assertTrue(proguard.contains("enum com.blocker.BlockCategory"))
    }

    @Test
    fun incognitoAndPrivateBrowsing_alwaysAllowedAcrossFirefoxBraveOperaAndVivaldi() {
        val browsers = listOf(
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "org.mozilla.firefox_beta",
            "com.brave.browser",
            "com.opera.browser",
            "com.vivaldi.browser",
            "com.vivaldi.browser.snapshot",
            "com.android.chrome"
        )
        for (pkg in browsers) {
            assertFalse(
                "Incognito / Private browsing must be allowed for $pkg",
                IncognitoDetector.isActiveIncognitoSession(null, emptyList(), pkg, 2400)
            )
        }
        val blocklistScreenSrc = resolveAppFile("src/main/java/com/blocker/ui/screens/BlocklistScreen.kt").readText()
        assertFalse(blocklistScreenSrc.contains("Incognito & Private Tab Blocker"))
    }

    @Test
    fun vivaldiSafeSearchPickersAndOffBannersBlocked_withoutArticleFalsePositives() {
        // 1. Google Filter / Blur / Off picker sheet open in Vivaldi (even if URL bar did not change to /safesearch) -> BLOCK
        assertEquals(
            InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS,
            SafeSearchGuard.evaluateInPageSafeSearchLabels(
                currentUrl = "https://www.google.com/search?q=nature",
                visibleLabels = listOf("SafeSearch", "Filter", "Blur", "Off")
            )
        )
        assertEquals(
            InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS,
            SafeSearchGuard.evaluateInPageSafeSearchLabels(
                currentUrl = "",
                visibleLabels = listOf("SafeSearch", "Filter", "Blur", "Off")
            )
        )

        // 2. Tapping "SafeSearch", "SafeSearch: Filter", "Manage SafeSearch", or "Off" inside SafeSearch context -> BLOCK
        assertEquals(
            InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS,
            SafeSearchGuard.evaluateInPageSafeSearchLabels(
                currentUrl = "https://www.google.com/search?q=nature",
                isInteractiveEvent = true,
                clickedLabel = "SafeSearch: Filter",
                visibleLabels = listOf("SafeSearch", "All", "Images")
            )
        )
        assertEquals(
            InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS,
            SafeSearchGuard.evaluateInPageSafeSearchLabels(
                currentUrl = "https://www.google.com/search?q=nature",
                isInteractiveEvent = true,
                clickedLabel = "Manage SafeSearch",
                visibleLabels = listOf("SafeSearch")
            )
        )

        // 3. Explicit "SafeSearch is off" / "SafeSearch: Blur" banner -> ENFORCE_STRICT_SEARCH_URL + rewrite to safe=active
        assertEquals(
            InPageSafeSearchAction.ENFORCE_STRICT_SEARCH_URL,
            SafeSearchGuard.evaluateInPageSafeSearchLabels(
                currentUrl = "https://www.google.com/search?q=nature",
                visibleLabels = listOf("SafeSearch is off", "All", "Images")
            )
        )
        assertEquals(
            "https://www.google.com/search?q=nature&safe=active",
            SafeSearchGuard.enforceStrictSafeSearchUrl("https://www.google.com/search?q=nature&safe=off")
        )
        assertTrue(SafeSearchGuard.isBlockedSettingsUrl("https://www.google.com/safesearch"))

        // 4. Normal article on Wikipedia/blog discussing SafeSearch -> ZERO false positives
        assertEquals(
            InPageSafeSearchAction.NONE,
            SafeSearchGuard.evaluateInPageSafeSearchLabels(
                currentUrl = "https://en.wikipedia.org/wiki/SafeSearch",
                visibleLabels = listOf("SafeSearch", "History", "Wikipedia"),
                hasLongArticleBody = true
            )
        )

        // 5. Verify Vivaldi URL bar IDs and approved browser packages are configured
        assertTrue(BrowserRegistry.isDefaultApprovedPackage("com.vivaldi.browser"))
        assertTrue(BrowserRegistry.isDefaultApprovedPackage("com.vivaldi.browser.snapshot"))
        val serviceSrc = resolveAppFile("src/main/java/com/blocker/AccessibilityService.kt").readText()
        assertTrue(serviceSrc.contains("com.vivaldi.browser:id/url_bar"))
        assertTrue(serviceSrc.contains("com.vivaldi.browser.snapshot:id/url_bar"))
    }

    @Test
    fun deviceOwnerBrowserPolicies_enforceSafeSearchForVivaldiWithoutIncognitoRestriction() {
        assertTrue(DeviceOwnerController.MANAGED_BROWSER_PACKAGES.contains("com.vivaldi.browser"))
        assertTrue(DeviceOwnerController.MANAGED_BROWSER_PACKAGES.contains("com.vivaldi.browser.snapshot"))
        assertTrue(DeviceOwnerController.MANAGED_BROWSER_PACKAGES.contains("com.brave.browser"))
        assertTrue(DeviceOwnerController.MANAGED_BROWSER_PACKAGES.contains("com.opera.browser"))
        assertTrue(DeviceOwnerController.MANAGED_BROWSER_PACKAGES.contains("org.mozilla.firefox"))

        val policies = DeviceOwnerController.buildManagedBrowserRestrictionsMap(enforceSafeSearch = true)
        assertEquals(true, policies["ForceGoogleSafeSearch"])
        assertEquals(true, policies["ForceBingSafeSearch"])
        assertEquals(2, policies["ForceYouTubeRestrict"])
        assertEquals("off", policies["DnsOverHttpsMode"])
        assertFalse(
            "IncognitoModeAvailability must never be pushed to managed browsers",
            policies.containsKey("IncognitoModeAvailability")
        )
        assertTrue(DeviceOwnerController.buildManagedBrowserRestrictionsMap(enforceSafeSearch = false).isEmpty())
    }
}
