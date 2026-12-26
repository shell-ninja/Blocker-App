package com.blocker

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.database.ContentObserver
import java.nio.ByteBuffer
import java.nio.ByteOrder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Browser
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

class BlockerAccessibilityService : AccessibilityService() {

    private val engineScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, _ -> }
    )

    private data class ScanRequest(
        val eventType: Int,
        val packageName: String,
        val className: String,
        val textSnapshot: String,
        val timestampMs: Long
    )

    private val scanChannel = Channel<ScanRequest>(
        capacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    companion object {
        const val TAG = "BlockerA11y"
        // package -> URL bar view IDs (all 27 approved browser families)
        val BROWSER_URL_IDS: Map<String, List<String>> = mapOf(
            // Chrome
            "com.android.chrome" to listOf(
                "com.android.chrome:id/url_bar",
                "com.android.chrome:id/search_box_text",
                "com.android.chrome:id/omnibox_text",
                "com.android.chrome:id/custom_tabs_toolbar_url_bar"
            ),
            "com.chrome.beta" to listOf(
                "com.chrome.beta:id/url_bar",
                "com.chrome.beta:id/search_box_text",
                "com.chrome.beta:id/omnibox_text"
            ),
            "com.chrome.dev" to listOf(
                "com.chrome.dev:id/url_bar",
                "com.chrome.dev:id/search_box_text",
                "com.chrome.dev:id/omnibox_text"
            ),
            "com.chrome.canary" to listOf(
                "com.chrome.canary:id/url_bar",
                "com.chrome.canary:id/search_box_text",
                "com.chrome.canary:id/omnibox_text"
            ),
            // Samsung Internet
            "com.sec.android.app.sbrowser" to listOf(
                "com.sec.android.app.sbrowser:id/location_bar_edit_text",
                "com.sec.android.app.sbrowser:id/url_bar"
            ),
            "com.sec.android.app.sbrowser.beta" to listOf(
                "com.sec.android.app.sbrowser.beta:id/location_bar_edit_text",
                "com.sec.android.app.sbrowser.beta:id/url_bar"
            ),
            // Opera & Opera Mini
            "com.opera.browser" to listOf("com.opera.browser:id/url_field", "com.opera.browser:id/url_bar"),
            "com.opera.browser.beta" to listOf("com.opera.browser.beta:id/url_field", "com.opera.browser.beta:id/url_bar"),
            "com.opera.gx" to listOf("com.opera.gx:id/url_field", "com.opera.gx:id/url_bar"),
            "com.opera.touch" to listOf("com.opera.touch:id/url_field", "com.opera.touch:id/url_bar"),
            "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field", "com.opera.mini.native:id/url_bar"),
            "com.opera.mini.native.beta" to listOf("com.opera.mini.native.beta:id/url_field", "com.opera.mini.native.beta:id/url_bar"),
            // Firefox & Fenix
            "org.mozilla.firefox" to listOf("org.mozilla.firefox:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox:id/url_bar_title", "org.mozilla.firefox:id/url_bar"),
            "org.mozilla.firefox_beta" to listOf("org.mozilla.firefox_beta:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox_beta:id/url_bar_title"),
            "org.mozilla.fenix" to listOf("org.mozilla.fenix:id/mozac_browser_toolbar_url_view", "org.mozilla.fenix:id/url_bar_title"),
            "org.mozilla.firefox_nightly" to listOf("org.mozilla.firefox_nightly:id/mozac_browser_toolbar_url_view", "org.mozilla.firefox_nightly:id/url_bar_title"),
            // Microsoft Edge
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar", "com.microsoft.emmx:id/omnibox_text"),
            "com.microsoft.emmx.beta" to listOf("com.microsoft.emmx.beta:id/url_bar"),
            "com.microsoft.emmx.canary" to listOf("com.microsoft.emmx.canary:id/url_bar"),
            // Brave
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar", "com.brave.browser:id/search_box_text", "com.brave.browser:id/omnibox_text"),
            "com.brave.browser_beta" to listOf("com.brave.browser_beta:id/url_bar"),
            "com.brave.browser_nightly" to listOf("com.brave.browser_nightly:id/url_bar"),
            // DuckDuckGo & Ecosia & Kiwi & Vivaldi
            "com.duckduckgo.mobile.android" to listOf(
                "com.duckduckgo.mobile.android:id/omnibarTextInput",
                "com.duckduckgo.mobile.android:id/omnibar_text_input",
                "com.duckduckgo.mobile.android:id/address_bar"
            ),
            "com.ecosia.android" to listOf("com.ecosia.android:id/url_bar", "com.ecosia.android:id/search_box_text"),
            // Chrome Dev/Chromium & Firefox Focus
            "org.chromium.chrome" to listOf("org.chromium.chrome:id/url_bar", "org.chromium.chrome:id/search_box_text"),
            "org.mozilla.focus" to listOf("org.mozilla.focus:id/mozac_browser_toolbar_url_view", "org.mozilla.focus:id/urlView"),
            // Vivaldi
            "com.vivaldi.browser" to listOf(
                "com.vivaldi.browser:id/url_bar",
                "com.vivaldi.browser:id/omnibox_text",
                "com.vivaldi.browser:id/url_field",
                "com.vivaldi.browser:id/location_bar_edit_text",
                "com.vivaldi.browser:id/search_box_text"
            ),
            "com.vivaldi.browser.snapshot" to listOf(
                "com.vivaldi.browser.snapshot:id/url_bar",
                "com.vivaldi.browser.snapshot:id/omnibox_text",
                "com.vivaldi.browser.snapshot:id/url_field",
                "com.vivaldi.browser.snapshot:id/location_bar_edit_text",
                "com.vivaldi.browser.snapshot:id/search_box_text"
            ),
            "com.kiwibrowser.browser" to listOf("com.kiwibrowser.browser:id/url_bar", "com.kiwibrowser.browser:id/search_box_text"),
            // Tor & Spin
            "org.torproject.torbrowser" to listOf("org.torproject.torbrowser:id/mozac_browser_toolbar_url_view", "org.torproject.torbrowser:id/url_bar_title"),
            "org.torproject.torbrowser_alpha" to listOf("org.torproject.torbrowser_alpha:id/mozac_browser_toolbar_url_view", "org.torproject.torbrowser_alpha:id/url_bar_title"),
            "com.nationaledtech.spinbrowser" to listOf("com.nationaledtech.spinbrowser:id/mozac_browser_toolbar_url_view", "com.nationaledtech.spinbrowser:id/url_bar"),
            // Dolphin
            "mobi.mgeek.TunnyBrowser" to listOf("mobi.mgeek.TunnyBrowser:id/url_bar", "mobi.mgeek.TunnyBrowser:id/search_text"),
            "com.dolphin.browser.zero" to listOf("com.dolphin.browser.zero:id/url_bar"),
            "com.dolphin.browser.express.web" to listOf("com.dolphin.browser.express.web:id/url_bar"),
            // UC Browser
            "com.ucmobile.intl" to listOf("com.ucmobile.intl:id/url_bar", "com.ucmobile.intl:id/address_bar"),
            "com.uc.browser.en" to listOf("com.uc.browser.en:id/url_bar"),
            "com.uc.browser.hd" to listOf("com.uc.browser.hd:id/url_bar"),
            "com.uc.browser.mini" to listOf("com.uc.browser.mini:id/url_bar"),
            // Phoenix / QQ / 360 / Mi / Huawei / Baidu / Yandex / Maxthon / Aloha / Via
            "com.transsion.phoenix" to listOf("com.transsion.phoenix:id/url", "com.transsion.phoenix:id/url_bar", "com.transsion.phoenix:id/address_bar", "com.transsion.phoenix:id/search_box_text"),
            "com.tencent.mtt" to listOf("com.tencent.mtt:id/url", "com.tencent.mtt:id/url_bar"),
            "com.qihoo.browser" to listOf("com.qihoo.browser:id/url", "com.qihoo.browser:id/url_bar"),
            "com.qihoo.contents" to listOf("com.qihoo.contents:id/url", "com.qihoo.contents:id/url_bar"),
            "com.mi.globalbrowser" to listOf("com.mi.globalbrowser:id/url", "com.mi.globalbrowser:id/url_bar"),
            "com.android.browser" to listOf("com.android.browser:id/url", "com.android.browser:id/url_bar"),
            "com.huawei.browser" to listOf("com.huawei.browser:id/url_bar", "com.huawei.browser:id/url"),
            "com.baidu.browser.apps" to listOf("com.baidu.browser.apps:id/url_bar"),
            "com.baidu.searchbox" to listOf("com.baidu.searchbox:id/url_bar"),
            "com.yandex.browser" to listOf("com.yandex.browser:id/bro_omnibar_address_title_text", "com.yandex.browser:id/url_bar"),
            "com.yandex.browser.beta" to listOf("com.yandex.browser.beta:id/bro_omnibar_address_title_text", "com.yandex.browser.beta:id/url_bar"),
            "com.yandex.browser.lite" to listOf("com.yandex.browser.lite:id/bro_omnibar_address_title_text", "com.yandex.browser.lite:id/url_bar"),
            "com.mx.browser" to listOf("com.mx.browser:id/url", "com.mx.browser:id/url_bar"),
            "com.mx.browser.star" to listOf("com.mx.browser.star:id/url", "com.mx.browser.star:id/url_bar"),
            "com.aloha.browser" to listOf("com.aloha.browser:id/url_bar", "com.aloha.browser:id/url_field"),
            "com.alohamobile.browser" to listOf("com.alohamobile.browser:id/url_bar", "com.alohamobile.browser:id/url_field"),
            "com.alohamobile.browser.lite" to listOf("com.alohamobile.browser.lite:id/url_bar", "com.alohamobile.browser.lite:id/url_field"),
            "mark.via.gp" to listOf("mark.via.gp:id/url", "mark.via.gp:id/url_bar"),
            "mark.via" to listOf("mark.via:id/url", "mark.via:id/url_bar")
        )

        val BROWSER_URL_IDS_LOWER: Map<String, List<String>> =
            BROWSER_URL_IDS.entries.associate { (k, v) -> k.lowercase() to v }

        val GENERIC_URL_BAR_SHORT_IDS: List<String> = listOf(
            "url_bar",
            "mozac_browser_toolbar_url_view",
            "location_bar_edit_text",
            "omnibox_text",
            "omniboxTextInput",
            "address_bar",
            "search_box_text",
            "url_field",
            "url_bar_title",
            "custom_tabs_toolbar_url_bar",
            "url"
        )

        private val EMERGENCY_CALL_PKGS = setOf(
            "com.android.server.telecom",
            "com.android.incallui",
            "com.google.android.dialer",
            "com.samsung.android.incallui",
            "com.android.phone",
            "com.samsung.android.dialer",
            "com.android.emergency"
        )

        private val SETTINGS_PKGS = setOf(
            "com.android.settings",
            "com.samsung.android.settings",
            "com.miui.securitycenter",
            "com.coloros.safecenter",
            "com.coloros.settings",
            "com.oplus.safecenter",
            "com.oplus.settings",
            "com.vivo.settings",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.transsion.phonemaster",
            "com.transsion.phonemanager",
            "com.transsion.settings",
            "com.transsion.ossettingsext",
            "com.transsion.powercenter",
            "com.transsion.batterylab",
            "com.transsion.applock",
            "com.scorpio.securitycom",
            "com.android.storagemanager",
            "com.android.managedprovisioning",
            "com.mediatek.engineermode",
            "com.debug.loggerui",
            "com.coloros.securitypermission",
            "com.oplus.securitypermission",
            "com.xui.xhide",
            "com.transsion.freezer",
            "com.vivo.permissionmanager",
            "com.vivo.safecenter",
            "com.iqoo.secure",
            "com.huawei.systemmanager",
            "com.hihonor.systemmanager"
        )
        private val HIDE_FREEZER_TERMS = listOf(
            "hide apps on home and apps screens",
            "hide apps", "hide app", "hidden apps", "hidden app",
            "hide app icons", "hidden app icons", "hidden icons", "hide icons",
            "hide applications", "hidden applications", "unhide apps", "unhide app",
            "app hiding", "app hide", "view hidden apps", "hidden space",
            "app freezer", "freezer", "freeze apps", "freeze app", "frozen apps",
            "add to freezer", "send to freezer", "to freezer",
            "xhide", "x-hide", "private space"
        )
        private val HIDE_FREEZER_CLASS_HINTS = listOf(
            "freezer", "xhide", "hideapp", "hiddenapp", "apphide", "apphidden",
            "hide_app", "hidden_app", "softhide", "freeze", "privatespace",
            "hiddenicon", "hideicon", "secretapp"
        )
        private val DEV_OPTIONS_CLASSES = setOf(
            "com.android.settings.Settings\$DevelopmentSettingsDashboardActivity",
            "com.android.settings.Settings\$DevelopmentSettingsActivity",
            "com.android.settings.development.DevelopmentSettingsDashboardActivity",
            "com.android.settings.DevelopmentSettings",
            "com.samsung.android.settings.development.DevelopmentSettings"
        )
        private val DIRECT_TERMS = listOf(
            "device admin apps", "special app access", "device administrators",
            "device admin", "device administrator", "admin apps",
            "developer options", "development settings"
        )
        private val APP_RISK_TERMS = listOf(
            "deactivate", "uninstall", "force stop", "turn off", "remove", "disable", "clear data",
            "clear storage", "manage space", "modify system settings",
            "stop service", "stop blocker", "deactivate this device admin app", "deactivate this device administrator",
            "remove active admin"
        )

        private val GRANULAR_TARGET_PKGS = setOf(
            "com.facebook.katana",
            "com.facebook.lite",
            "com.instagram.android",
            "com.instagram.lite",
            "com.google.android.youtube"
        )

        private val YT_SHORTS_PLAYER_IDS = listOf(
            "com.google.android.youtube:id/shorts_player_container",
            "com.google.android.youtube:id/reel_player_page_container",
            "com.google.android.youtube:id/shorts_container",
            "com.google.android.youtube:id/reel_watch_fragment",
            "com.google.android.youtube:id/shorts_video_feed",
            "com.google.android.youtube:id/reel_recycler"
        )
        private val INSTA_REELS_PLAYER_IDS = listOf(
            "com.instagram.android:id/clips_viewer_view_pager",
            "com.instagram.android:id/clips_viewer_container",
            "com.instagram.android:id/clips_swipe_refresh_layout",
            "com.instagram.android:id/clips_viewer_root",
            "com.instagram.lite:id/clips_viewer_view_pager",
            "com.instagram.lite:id/clips_viewer_container",
            "com.instagram.lite:id/clips_swipe_refresh_layout",
            "com.instagram.lite:id/clips_viewer_root"
        )
        private val INSTA_STORY_IDS = listOf(
            "com.instagram.android:id/reel_viewer_progress_bar",
            "com.instagram.android:id/story_item_container",
            "com.instagram.android:id/toolbar_container",
            "com.instagram.android:id/reel_viewer_tall_story_container",
            "com.instagram.android:id/reel_viewer_root",
            "com.instagram.lite:id/story_item_container"
        )
        private val INSTA_HOME_FEED_IDS = listOf(
            "com.instagram.android:id/main_feed_recycler_view",
            "com.instagram.android:id/refreshable_container",
            "com.instagram.android:id/sticky_header_list",
            "com.instagram.android:id/action_bar_home",
            "com.instagram.android:id/action_bar_container",
            "com.instagram.android:id/action_bar_title_chevron",
            "com.instagram.android:id/action_bar_inbox_button",
            "com.instagram.android:id/newsfeed_action_bar",
            "com.instagram.android:id/stories_tray",
            "com.instagram.android:id/reel_recycler_view",
            "com.instagram.android:id/tray_recycler_view",
            "com.instagram.android:id/tray_container",
            "com.instagram.android:id/story_tray_avatar",
            "com.instagram.android:id/feed_reel_viewer"
        )
        private val INSTA_SEARCH_INPUT_IDS = listOf(
            "com.instagram.android:id/action_bar_search_edit_text",
            "com.instagram.android:id/search_edit_text",
            "com.instagram.lite:id/action_bar_search_edit_text",
            "com.instagram.lite:id/search_edit_text"
        )
        private val INSTA_DM_THREAD_IDS = listOf(
            "com.instagram.android:id/row_thread_composer_edittext",
            "com.instagram.android:id/row_thread_composer_textarea",
            "com.instagram.android:id/direct_thread_composer_edittext",
            "com.instagram.android:id/direct_thread_recycler_view",
            "com.instagram.android:id/direct_thread_content",
            "com.instagram.android:id/message_list",
            "com.instagram.lite:id/row_thread_composer_edittext",
            "com.instagram.lite:id/direct_thread_recycler_view"
        )
        private val FB_STORY_IDS = listOf(
            "com.facebook.katana:id/stories",
            "com.facebook.katana:id/story_viewer",
            "com.facebook.katana:id/stories_viewer",
            "com.facebook.katana:id/stories_tray",
            "com.facebook.katana:id/story_tray",
            "com.facebook.katana:id/stories_view_pager",
            "com.facebook.katana:id/stories_carousel",
            "com.facebook.katana:id/story_reply",
            "com.facebook.katana:id/story_message",
            "com.facebook.katana:id/story_header",
            "com.facebook.katana:id/fb_story",
            "com.facebook.katana:id/tray_story",
            "com.facebook.katana:id/story_tile",
            "com.facebook.katana:id/story_bucket",
            "com.facebook.katana:id/story_progress",
            "com.facebook.katana:id/stories_progress",
            "com.facebook.katana:id/story_message_composer",
            "com.facebook.katana:id/story_reaction",
            "com.facebook.katana:id/story_options",
            "com.facebook.katana:id/story_card",
            "com.facebook.katana:id/stories_card",
            "com.facebook.katana:id/story_view",
            "com.facebook.katana:id/stories_tray_container",
            "com.facebook.lite:id/story",
            "com.facebook.lite:id/stories",
            "com.facebook.lite:id/stories_tray"
        )
        val BANKING_PACKAGES = setOf(
            "com.bKash.customerapp",
            "com.konasl.nagad",
            "bd.com.upay.customer",
            "com.dbbl.mbs.apps.holder",
            "com.ibbl.cellfin"
        )
        private val FB_VIDEO_REELS_PLAYER_IDS = listOf(
            // Dedicated full-screen Facebook Katana Reels viewers (NEVER include inline newsfeed shelf IDs here)
            "com.facebook.katana:id/fb_shorts_viewer_container",
            "com.facebook.katana:id/fb_shorts_viewer_view_pager",
            "com.facebook.katana:id/fb_shorts_unified_viewer",
            "com.facebook.katana:id/fb_shorts_viewer_fragment",
            "com.facebook.katana:id/reels_viewer_root",
            "com.facebook.katana:id/watch_and_go_reels_container",
            "com.facebook.katana:id/fb_shorts_player_fragment",
            "com.facebook.katana:id/reels_audio_pill",
            "com.facebook.katana:id/reels_audio_title",
            "com.facebook.katana:id/reels_ufi_container",
            "com.facebook.katana:id/fb_shorts_ufi_container",
            "com.facebook.katana:id/fb_shorts_remix_button",
            "com.facebook.katana:id/reels_remix_button",
            "com.facebook.katana:id/reels_viewer",
            // Channel Feed & Warion full-screen video overlay
            "com.facebook.katana:id/warion_root_container",
            "com.facebook.katana:id/warion_container",
            "com.facebook.katana:id/warion_video_view",
            "com.facebook.katana:id/fullscreen_video",
            "com.facebook.katana:id/fullscreen_video_player",
            "com.facebook.katana:id/video_fullscreen_player",
            "com.facebook.katana:id/unified_video_viewer",
            // Dedicated Facebook Lite Reels & Video viewers
            "com.facebook.lite:id/reels_screen",
            "com.facebook.lite:id/reels_player",
            "com.facebook.lite:id/video_player_reels",
            "com.facebook.lite:id/watch_screen"
        )
        private val FB_REELS_AND_VIDEO_TAB_IDS = listOf(
            "com.facebook.katana:id/reels_tab",
            "com.facebook.katana:id/tab_reels",
            "com.facebook.katana:id/fb_shorts_tab",
            "com.facebook.katana:id/video_tab",
            "com.facebook.katana:id/tab_video",
            "com.facebook.katana:id/watch_tab",
            "com.facebook.katana:id/tab_watch",
            "com.facebook.katana:id/video_home_tab"
        )
        private val FB_NEWSFEED_IDS = listOf(
            "com.facebook.katana:id/feed_composer",
            "com.facebook.katana:id/feed_recycler_view",
            "com.facebook.katana:id/newsfeed_fragment",
            "com.facebook.katana:id/primary_feed",
            "com.facebook.katana:id/feed_list",
            "com.facebook.lite:id/feed_list",
            "com.facebook.lite:id/composer"
        )
        // The AOSP list screen only ever means "browse admins to possibly deactivate one" — block outright.
        private val DEVICE_ADMIN_LIST_CLASSES = setOf(
            "com.android.settings.DeviceAdminSettings",
            "com.android.settings.Settings\$DeviceAdminSettingsActivity",
            "com.samsung.android.settings.security.DeviceAdminSettings",
            "com.android.settings.applications.DeviceAdminSettings"
        )
        // This same activity is also how Blocker's own onboarding grants admin the first time, so it's only
        // blocked once admin is already active (i.e. this view can only be for managing/deactivating it).
        private val DEVICE_ADMIN_DETAIL_CLASSES = setOf(
            "com.android.settings.DeviceAdminAdd",
            "com.samsung.android.settings.security.DeviceAdminAdd",
            "com.android.settings.applications.DeviceAdminAdd"
        )
        // App Info & Storage screens — blocked the instant they open for Blocker's own package
        private val APP_INFO_CLASSES = setOf(
            "com.android.settings.Settings\$AppInfoDashboardActivity",
            "com.android.settings.applications.AppInfoDashboardFragment",
            "com.android.settings.applications.AppInfoDashboard",
            "com.android.settings.applications.InstalledAppDetailsTop",
            "com.android.settings.applications.InstalledAppDetails",
            "com.samsung.android.settings.applications.AppInfoDashboardActivity",
            "com.samsung.android.settings.application.ApplicationsDetailsActivity"
        )
        private val APP_STORAGE_CLASSES = setOf(
            "com.android.settings.deviceinfo.StorageItemPreferenceController",
            "com.android.settings.applications.AppStorageSettings",
            "com.android.settings.Settings\$StorageUseActivity",
            "com.android.settings.applications.manageapplications.ManageApplications"
        )
        // packages that must keep working during focus mode (calls, permission/share/file dialogs, Google services)
        private val FOCUS_SYSTEM_PKGS = setOf(
            "com.android.incallui", "com.android.server.telecom", "com.android.permissioncontroller",
            "com.google.android.permissioncontroller", "com.android.intentresolver", "com.android.documentsui",
            "com.google.android.documentsui", "com.google.android.providers.media.module", "com.google.android.gms"
        )
        private val RELOAD_KEYS = setOf("domains", "keywords", "tlds", "whitelist", "apps", "scan_exempt", "focus_apps", "block_fb_reels", "block_insta_reels", "block_insta_search", "block_yt_shorts", "block_incognito_mode", "enforce_safesearch_guard", "suppress_notifications_in_focus", "enforce_browser_whitelist", "approved_browsers", "active", "shield", "admin_disable_requested", "app_limits")
        // Window titles (as shown on screen) that signal a dangerous settings screen — OEM-agnostic
        private val ADMIN_SCREEN_TITLES = setOf(
            "device admin apps", "device administrators", "device admin",
            "device admin app", "device administrator", "admin apps",
            "administrator", "device management"
        )
        private val STORAGE_SCREEN_TITLES = setOf(
            "storage", "storage & cache", "storage and cache",
            "clear storage", "clear data", "manage storage", "app storage"
        )
        private val DATE_TIME_CLASSES = setOf(
            "com.android.settings.datetime.DateTimeSettings",
            "com.android.settings.DateTimeSettings",
            "com.android.settings.DateTimeSettingsSetupWizard",
            "com.android.settings.ZonePicker",
            "com.android.settings.Settings\$DateTimeSettingsActivity",
            "com.android.settings.Settings\$DateTimeSettingsSetupWizardActivity",
            "com.android.settings.Settings\$ZonePickerActivity",
            "com.samsung.android.settings.datetime.DateTimeSettings",
            "com.samsung.android.settings.DateTimeSettings",
            "com.android.settings.MiuiDateTimeSettings",
            "com.oplus.settings.feature.datetime.DateTimeSettings",
            "com.coloros.settings.feature.datetime.DateTimeSettings"
        )
        private val DATE_TIME_SCREEN_TITLES = setOf(
            "date & time", "date and time", "date & time settings",
            "automatic date & time", "automatic date and time", "change date", "change time"
        )
        private const val SCAN_GAP_MS = 250L
        private const val MAX_SCAN_CHARS = 20_000
        private const val REDIRECT_URL = "https://www.google.com"

        // ── Blocker App Info guard ──
        // Static OS button labels, matched case-insensitively. Add another UI language here if you ever need one.
        // "Deactivate" covers the "Deactivate & uninstall" device-admin page that Uninstall leads to.
        private val APP_INFO_ACTION_TEXTS = listOf(
            "Uninstall", "Force stop", "Deactivate", "Disable", "Storage & cache", "Storage", "Clear storage", "Clear data", "Manage space"
        )
        // Activity class fragments of the Device admin screens (list and "Deactivate & uninstall" page)
        private val DEVICE_ADMIN_CLASS_HINTS = listOf("deviceadmin")
        // Phrases that used to ship as blocked keywords. Ignored even if an older saved list still contains them.
        private val RETIRED_KEYWORDS = setOf(
            "usb debugging",
            "wireless debugging",
            "wireless adb",
            "usb debug",
            "wireless debug",
            "oem unlocking",
            "oem unlock",
            "bare"
        )
        // Activity / fragment class-name fragments that announce "this window is an App Info screen"
        private val APP_INFO_CLASS_HINTS = listOf("appinfo", "installedapp", "appdetail", "applicationdetail", "applicationsdetail")
        private const val APP_INFO_FAST_TICK_MS = 15L      // scan cadence right after a window opens
        private const val APP_INFO_SLOW_TICK_MS = 60L      // scan cadence while merely sitting in Settings
        private const val APP_INFO_FRESH_MS = 1_500L       // how long after an opening the fast cadence lasts
        private const val APP_INFO_IMMEDIATE_GAP_MS = 20L  // min gap between event-triggered scans
        private const val APP_INFO_HOLD_OPEN_MS = 2_500L   // keep scanning this long after a window opens
        private const val APP_INFO_HOLD_ACTIVE_MS = 600L   // ...and this long after any other Settings activity
        private const val APP_INFO_DEEP_EVERY = 6          // every Nth scan also allows the fallback walk
        private const val APP_INFO_KICK_GAP_MS = 500L      // min gap between popup/stat updates
        private const val APP_INFO_WALK_BUDGET = 200       // max nodes the fallback walk will ever visit
        private const val APP_INFO_WALK_DEPTH = 25
        private const val APP_INFO_MAX_TEXT = 120          // longer strings can't be a name / version / button label
        // Settings.Global flags that let a computer talk to the phone over adb (USB, and Wireless debugging)
        private val ADB_SETTING_KEYS = listOf(Settings.Global.ADB_ENABLED, "adb_wifi_enabled")
        private const val ADB_ENFORCE_GAP_MS = 1_000L
        // No-computer fallback: drive Developer options itself and flip the USB/Wireless debugging switch off
        private const val ADB_ROW_LABEL = "USB debugging"
        private const val ADB_WIFI_ROW_LABEL = "Wireless debugging"
        private const val ADB_FIX_WINDOW_MS = 14_000L      // hard limit for one attempt
        private const val ADB_FIX_MAX_PER_10MIN = 3        // attempts per 10 minutes, so it can never loop
        private const val ADB_FIX_MAX_SCROLLS = 20
        private const val ADB_FIX_STEP_GAP_MS = 250L
        private const val ADB_FIX_CLICK_GAP_MS = 1_500L
        private const val BIT_ACTION = 1
        private const val BIT_NAME = 2
        private const val BITS_ALL = BIT_ACTION or BIT_NAME
        private val DATE_TIME_CLICK_REGEX = Regex(
            "\\b(date\\s*&\\s*time|date\\s+and\\s+time|time\\s*&\\s*date|set\\s+date|set\\s+time|set\\s+time\\s+automatically|auto[-\\s]set\\s+time|automatic\\s+date\\s*&\\s*time|automatic\\s+date\\s+and\\s+time|time\\s*zone|timezone|select\\s+time\\s+zone)\\b"
        )
        private val DATE_TIME_SCREEN_NODE_REGEX = Regex(
            "\\b(set\\s+time\\s+automatically|auto[-\\s]set\\s+time|automatic\\s+date\\s*&\\s*time|automatic\\s+date\\s+and\\s+time|use\\s+network[-\\s]provided\\s+time(?:\\s+zone)?|set\\s+time\\s+zone\\s+automatically|set\\s+timezone\\s+automatically|auto[-\\s]set\\s+time\\s+zone|automatic\\s+time\\s*zone|use\\s+24[-\\s]hour\\s+format|24[-\\s]hour\\s+format)\\b"
        )
        private val DEV_CLICK_FOCUS_REGEX = Regex(
            "\\b(developer\\s+options)\\b"
        )
        private val SEARCH_DEV_SUBSTRINGS = ScopedTamperGuard.SEARCH_DEV_SUBSTRINGS
        private val SEARCH_DATE_TIME_SUBSTRINGS = listOf("date & time", "date and time", "time & date", "set time", "set date", "time zone")

        /** Set by BlockerDeviceAdminReceiver.onDisableRequested() to signal an instant kick. */
        @Volatile
        var pendingAdminKick = false

        @Volatile
        var instance: BlockerAccessibilityService? = null

        @Volatile
        var isServiceConnected: Boolean = false
            private set

        @Volatile
        var lastConnectedElapsedMs: Long = 0L
            private set

        fun isBlockingOverlayVisible(): Boolean = BlockedFullPageOverlay.isVisible()

        @Volatile
        var autoDisableAdbInProgress: Boolean = false
            private set

        @Volatile
        private var autoDisableAdbDeadlineElapsedMs = 0L

        @Volatile
        private var lastAutoDisableEndElapsedMs = 0L

        @Volatile
        private var autoDisableAttemptCount = 0

        @Volatile
        private var autoDisableScrollCount = 0

        @Volatile
        private var wasInAutoDisableAdbSession = false

        @Volatile
        private var autoDisableSawSettings = false

        @Volatile
        private var autoDisableLaunchedIntent = false

        fun isAutoDisableAdbModeActive(): Boolean {
            if (!autoDisableAdbInProgress) return false
            if (SystemClock.elapsedRealtime() >= autoDisableAdbDeadlineElapsedMs) {
                autoDisableAdbInProgress = false
                autoDisableAdbDeadlineElapsedMs = 0L
                autoDisableSawSettings = false
                autoDisableLaunchedIntent = false
                return false
            }
            return true
        }

        fun stopAutoDisableAdbFlow(recordCooldown: Boolean = false) {
            autoDisableAdbInProgress = false
            autoDisableAdbDeadlineElapsedMs = 0L
            wasInAutoDisableAdbSession = false
            autoDisableSawSettings = false
            autoDisableLaunchedIntent = false
            if (recordCooldown) {
                lastAutoDisableEndElapsedMs = SystemClock.elapsedRealtime()
            }
            instance?.cancelAutoDisableRetries()
        }

        fun startAutoDisableAdbFlow(context: Context, forceImmediate: Boolean = true) {
            if (!TamperGuardPolicy.isDebuggingLockActive(context)) return
            val svc = instance
            if (svc != null && svc.isProtectedSelfTamperContextNow()) return
            val now = SystemClock.elapsedRealtime()
            if (isAutoDisableAdbModeActive()) {
                svc?.triggerAutoDisableAdbStep()
                return
            }
            // Tier 3 B: if user is already viewing Developer options / Wireless debugging, flip switches OFF in-place
            if (svc != null && svc.isUserCurrentlyOnDebuggingScreenNow()) {
                svc.enforceDebuggingInPlaceNow()
                return
            }
            if (!forceImmediate && (now - lastAutoDisableEndElapsedMs) < 30_000L) {
                return
            }
            if (lastAutoDisableEndElapsedMs > 0L && (now - lastAutoDisableEndElapsedMs) < 8_500L) {
                return
            }
            autoDisableAdbInProgress = true
            autoDisableAdbDeadlineElapsedMs = now + ScopedTamperGuard.AUTO_DISABLE_ADB_PASS_TIMEOUT_MS
            autoDisableAttemptCount = 0
            autoDisableScrollCount = 0
            wasInAutoDisableAdbSession = true
            autoDisableSawSettings = false
            autoDisableLaunchedIntent = true
            TamperCurtainOverlay.dismissAdbLockdownShield(context)
            runCatching {
                val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                }
                context.startActivity(devIntent)
            }
            svc?.startAutoDisableRetryLoop()
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private var powerManager: PowerManager? = null
    private var keyguardManager: KeyguardManager? = null
    @Volatile
    private var pendingStrikeLockRunnable: Runnable? = null
    @Volatile
    private var pendingUserPresentCleanupRunnable: Runnable? = null
    @Volatile
    private var pendingUserPresentVerifyRunnable: Runnable? = null
    @Volatile
    private var pendingSettingsVerify1Runnable: Runnable? = null
    @Volatile
    private var pendingSettingsVerify2Runnable: Runnable? = null
    @Volatile
    private var pendingSettingsBgKillRunnable: Runnable? = null
    @Volatile
    private var lastDirectSettingsLockHomeElapsedMs: Long = 0L
    private var overlay: View? = null
    private var lastHit = 0L
    private val lastScan = HashMap<String, Long>()
    private val quietUntil = HashMap<String, Long>() // after a redirect, wait briefly before re-scanning that browser
    // Strict 5s buttonless full-page overlay managed via BlockedFullPageOverlay

    // system UI and launchers are never scanned or blocked (blocking the launcher would trap the user)
    private var neverBlock: Set<String> = setOf("com.android.systemui", "android", "com.blocker") + BANKING_PACKAGES
    @Volatile private var cachedImePackages: Set<String> = emptySet()
    private var discoveredSettingsPkgs: Set<String> = emptySet()
    @Volatile private var viewingBlockerSettingsUntil: Long = 0L
    @Volatile private var lastPollKick = 0L
    private var outsideSettingsCount = 0

    // App Info guard state. Scanning runs on its own thread so it never queues behind the main-thread
    // handlers (which can spend 100+ ms walking Settings trees); everything shared is @Volatile or locked.
    @Volatile private var appLabel: String = "Blocker"   // what Settings shows as the app's name
    @Volatile private var appVersionName: String = ""    // what Settings shows as the app's version
    @Volatile private var lastAppInfoKick = 0L
    @Volatile private var lastHideKick = 0L
    @Volatile private var lastBlockerLongPressUp = 0L
    @Volatile private var lastBlockerLongPressElapsed = 0L
    @Volatile private var lastBlockerExitTime = 0L
    @Volatile private var lastBlockerExitElapsed = 0L
    @Volatile private var lastFbPlayerEscapeElapsed = 0L
    private val lastFacebookBackMs = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var blockIncognitoMode = false
    @Volatile private var enforceSafeSearchGuard = true
    @Volatile private var lastIncognitoKickElapsed = 0L
    @Volatile private var lastSafeSearchSettingsKickElapsed = 0L
    private val lastBrowserUrlMap = HashMap<String, String>()
    @Volatile private var activeSiteLimitPattern: String? = null
    @Volatile private var activeSiteLimitBrowserPkg: String? = null
    @Volatile private var activeSiteLimitLastTickElapsedMs: Long = 0L
    @Volatile private var activeSiteLimitPendingFlushSec: Long = 0L
    @Volatile private var siteLimitTickerRunning: Boolean = false
    private val siteLimitTickerRunnable = object : Runnable {
        override fun run() {
            runCatching {
                val pattern = activeSiteLimitPattern ?: return
                val bPkg = activeSiteLimitBrowserPkg ?: return
                val interactive = powerManager?.isInteractive != false
                if (!interactive || isDeviceKeyguardLocked() || currentFgPkg != bPkg) {
                    stopAndFlushSiteUsageLimit()
                    return
                }
                val nowEl = SystemClock.elapsedRealtime()
                val deltaSec = if (activeSiteLimitLastTickElapsedMs > 0L) {
                    ((nowEl - activeSiteLimitLastTickElapsedMs) / 1000L).coerceIn(0L, 5L)
                } else 0L
                if (deltaSec > 0L) {
                    activeSiteLimitLastTickElapsedMs += deltaSec * 1000L
                    activeSiteLimitPendingFlushSec += deltaSec
                }
                val limits = BlockerStore.getSiteUsageLimits(this@BlockerAccessibilityService)
                val matched = limits.firstOrNull { it.pattern == pattern }
                if (matched == null) {
                    stopAndFlushSiteUsageLimit()
                    return
                }
                val totalUsed = matched.usedSecondsToday + activeSiteLimitPendingFlushSec
                if (totalUsed >= matched.limitSeconds) {
                    val flush = activeSiteLimitPendingFlushSec
                    activeSiteLimitPendingFlushSec = 0L
                    if (flush > 0L) {
                        BlockerStore.addSiteUsageSeconds(this@BlockerAccessibilityService, pattern, flush)
                    }
                    stopAndFlushSiteUsageLimit()
                    blockSiteForDailyLimit(bPkg, matched)
                    return
                }
                when (BlockerStore.evaluateSiteLimitThresholdWarning(matched, totalUsed)) {
                    SiteLimitThresholdWarning.WARNING_75 -> {
                        val flush = activeSiteLimitPendingFlushSec
                        activeSiteLimitPendingFlushSec = 0L
                        if (flush > 0L) {
                            BlockerStore.addSiteUsageSeconds(this@BlockerAccessibilityService, pattern, flush)
                        }
                        BlockerStore.markSiteUsageThresholdNotified(this@BlockerAccessibilityService, pattern, isSeventyFive = true)
                        val remainingSec = (matched.limitSeconds - totalUsed).coerceAtLeast(1L)
                        val remFmt = BlockerStore.formatHalfwayRemainingTime(remainingSec)
                        SiteLimitHalfwayToastOverlay.showWarning(
                            service = this@BlockerAccessibilityService,
                            message = "75% used on ${matched.pattern} \u2022 $remFmt left today"
                        )
                    }
                    SiteLimitThresholdWarning.HALFWAY_50 -> {
                        val flush = activeSiteLimitPendingFlushSec
                        activeSiteLimitPendingFlushSec = 0L
                        if (flush > 0L) {
                            BlockerStore.addSiteUsageSeconds(this@BlockerAccessibilityService, pattern, flush)
                        }
                        BlockerStore.markSiteUsageThresholdNotified(this@BlockerAccessibilityService, pattern, isSeventyFive = false)
                        val remainingSec = (matched.limitSeconds - totalUsed).coerceAtLeast(1L)
                        val remFmt = BlockerStore.formatHalfwayRemainingTime(remainingSec)
                        SiteLimitHalfwayToastOverlay.showWarning(
                            service = this@BlockerAccessibilityService,
                            message = "50% used on ${matched.pattern} \u2022 $remFmt left today"
                        )
                    }
                    SiteLimitThresholdWarning.NONE -> Unit
                }
                if (activeSiteLimitPendingFlushSec >= 10L) {
                    val flush = activeSiteLimitPendingFlushSec
                    activeSiteLimitPendingFlushSec = 0L
                    BlockerStore.addSiteUsageSeconds(this@BlockerAccessibilityService, pattern, flush)
                }
                main.postDelayed(this, 1_000L)
            }.onFailure {
                stopAndFlushSiteUsageLimit()
            }
        }
    }

    private fun stopAndFlushSiteUsageLimit() {
        main.removeCallbacks(siteLimitTickerRunnable)
        val pat = activeSiteLimitPattern
        val pending = activeSiteLimitPendingFlushSec
        activeSiteLimitPattern = null
        activeSiteLimitBrowserPkg = null
        activeSiteLimitLastTickElapsedMs = 0L
        activeSiteLimitPendingFlushSec = 0L
        siteLimitTickerRunning = false
        if (!pat.isNullOrEmpty() && pending > 0L) {
            runCatching { BlockerStore.addSiteUsageSeconds(this, pat, pending) }
        }
    }

    private fun blockSiteForDailyLimit(pkg: String, limit: SiteUsageLimit) {
        val reason = BlockReason(
            BlockCategory.DOMAIN_URL,
            "Daily limit reached (${limit.dailyLimitMinutes}m) for ${limit.pattern}",
            "${limit.pattern} এর দৈনিক সীমা (${limit.dailyLimitMinutes} মি.) শেষ হয়েছে"
        )
        TamperShieldManager.showInstantShield(this)
        redirectBrowser(
            pkg,
            limit.pattern,
            if (isBangla()) "দৈনিক সাইট সীমা শেষ" else "Daily Site Limit Reached",
            if (isBangla()) reason.banglaValue else reason.triggerValue,
            getProtectionActiveSubheading(),
            reason
        )
        BlockerStore.incr(this, "sites")
        WeeklyInsightsStore.recordBlock(this, siteLimitPattern = limit.pattern)
    }

    private fun checkAndTrackSiteUsageLimit(pkg: String, rawUrl: String): Boolean {
        if (rawUrl.isBlank()) {
            stopAndFlushSiteUsageLimit()
            return false
        }
        val limits = BlockerStore.getSiteUsageLimits(this)
        if (limits.isEmpty()) {
            stopAndFlushSiteUsageLimit()
            return false
        }
        val matched = limits
            .filter { BlockerStore.matchesSiteLimitPattern(rawUrl, it.pattern) }
            .maxByOrNull { it.pattern.length }
        if (matched == null) {
            stopAndFlushSiteUsageLimit()
            return false
        }
        val pendingForSame = if (activeSiteLimitPattern == matched.pattern) activeSiteLimitPendingFlushSec else 0L
        if (matched.usedSecondsToday + pendingForSame >= matched.limitSeconds) {
            stopAndFlushSiteUsageLimit()
            blockSiteForDailyLimit(pkg, matched)
            return true
        }
        if (activeSiteLimitPattern != matched.pattern || activeSiteLimitBrowserPkg != pkg) {
            stopAndFlushSiteUsageLimit()
            activeSiteLimitPattern = matched.pattern
            activeSiteLimitBrowserPkg = pkg
            activeSiteLimitLastTickElapsedMs = SystemClock.elapsedRealtime()
            activeSiteLimitPendingFlushSec = 0L
        }
        if (!siteLimitTickerRunning) {
            siteLimitTickerRunning = true
            main.removeCallbacks(siteLimitTickerRunnable)
            main.postDelayed(siteLimitTickerRunnable, 1_000L)
        }
        return false
    }
    private val lastSafeSearchEnforcedMap = HashMap<String, Long>()
    private var previousEventPkg = ""
    private val appInfoLock = Any()
    private var appInfoCandidatePkg = ""                 // guarded by appInfoLock
    private var appInfoHotUntil = 0L                     // guarded by appInfoLock (uptime ms)
    private var appInfoFreshUntil = 0L                   // guarded by appInfoLock (uptime ms)
    private var appInfoLoopRunning = false               // guarded by appInfoLock
    private var appInfoThread: HandlerThread? = null     // guarded by appInfoLock
    private var appInfoBg: Handler? = null               // guarded by appInfoLock
    private var appInfoTick = 0                          // scan thread only
    @Volatile private var appInfoNowPending = false      // an event-triggered scan is already queued
    @Volatile private var lastImmediateUp = 0L
    private var lastWindowOpenUp = 0L                    // main thread only: last TYPE_WINDOW_STATE_CHANGED in Settings
    private var appInfoWatchPkg = ""                     // main thread only
    private var appInfoWatchUntil = 0L                   // main thread only
    @Volatile private var currentSettingsScreenTitle = "" // main thread only: title of current settings screen
    @Volatile private var lastSettingsWindowClass = ""
    private var lastTamperStatIncrElapsedMs = 0L
    private var lastDevUsbToggleElapsedMs = 0L
    private var lastDevWifiToggleElapsedMs = 0L
    private var lastAutoDisableScrollElapsedMs = 0L
    private val appInfoLoop = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val pkg: String
            val next: Long
            synchronized(appInfoLock) {
                if (now >= appInfoHotUntil || !shieldEngaged()) {
                    appInfoLoopRunning = false
                    return
                }
                pkg = appInfoCandidatePkg
                next = if (now < appInfoFreshUntil) APP_INFO_FAST_TICK_MS else APP_INFO_SLOW_TICK_MS
            }
            scanAppInfoOnce(pkg, deep = (++appInfoTick % APP_INFO_DEEP_EVERY == 0))
            appInfoBg?.postDelayed(this, next)
        }
    }

    private val appInfoNow = Runnable {
        appInfoNowPending = false
        val pkg = synchronized(appInfoLock) { appInfoCandidatePkg }
        if (shieldEngaged()) scanAppInfoOnce(pkg, deep = false)
    }

    // USB/Wireless-debugging lock & OS ContentObserver state (main thread)
    private var lastAdbEnforce = 0L
    private var lastAdbNotice = 0L
    private var adbPermWarned = false

    private val autoDisableRetryRunnable = object : Runnable {
        override fun run() {
            if (!autoDisableAdbInProgress) return
            if (!shouldProtectDebugging()) {
                stopAutoDisableAdbFlow()
                return
            }
            if (!TamperGuardPolicy.isUsbDebuggingOn(this@BlockerAccessibilityService) &&
                !TamperGuardPolicy.isWirelessDebuggingOn(this@BlockerAccessibilityService)
            ) {
                completeAutoDisableAdbSuccess()
                return
            }
            if (SystemClock.elapsedRealtime() >= autoDisableAdbDeadlineElapsedMs || autoDisableAttemptCount >= 12) {
                handleAutoDisableTimeoutFailSafe()
                return
            }
            autoDisableAttemptCount++
            val r = runCatching { rootInActiveWindow }.getOrNull()
            try {
                if (r != null) {
                    val rPkg = r.packageName?.toString().orEmpty()
                    if (isProtectedSelfTamperContext(r, null, rPkg)) {
                        stopAutoDisableAdbFlow()
                        return
                    }
                    if (rPkg != packageName && isSettingsPkg(rPkg)) {
                        autoDisableSawSettings = true
                        stepAutoDisableAdbOnRoot(r)
                    } else if (autoDisableSawSettings &&
                        rPkg.isNotEmpty() &&
                        rPkg != packageName &&
                        rPkg != "android" &&
                        rPkg != "com.android.systemui"
                    ) {
                        stopAutoDisableAdbFlow(recordCooldown = true)
                        return
                    }
                }
            } finally {
                recycleNode(r)
            }
            if (autoDisableAdbInProgress) {
                if (!TamperGuardPolicy.isUsbDebuggingOn(this@BlockerAccessibilityService) &&
                    !TamperGuardPolicy.isWirelessDebuggingOn(this@BlockerAccessibilityService)
                ) {
                    completeAutoDisableAdbSuccess()
                } else if (SystemClock.elapsedRealtime() >= autoDisableAdbDeadlineElapsedMs || autoDisableAttemptCount >= 12) {
                    handleAutoDisableTimeoutFailSafe()
                } else {
                    main.postDelayed(this, 250L)
                }
            }
        }
    }

    fun startAutoDisableRetryLoop() {
        main.post {
            main.removeCallbacks(autoDisableRetryRunnable)
            if (isAutoDisableAdbModeActive()) {
                main.postDelayed(autoDisableRetryRunnable, 250L)
            }
        }
    }

    fun cancelAutoDisableRetries() {
        main.post {
            main.removeCallbacks(autoDisableRetryRunnable)
        }
    }
    private var tamperObserver: SystemSettingsTamperObserver? = null

    fun kickToHomeAndCancel() {
        main.post {
            if (!DeviceOwnerController.isDeviceOwner(this) && ProtectionStateCache.isProtectionActiveNow(this)) {
                AccessibilityKickCurtain.showAndAutoDismiss(this, AccessibilityKickCurtain.DEFAULT_DURATION_MS)
            }
            runCatching { autoCancelDialog(rootInActiveWindow) }
            kickToHome()
        }
    }

    private fun autoCancelDialog(root: android.view.accessibility.AccessibilityNodeInfo?) {
        val targets = mutableListOf<android.view.accessibility.AccessibilityNodeInfo>()
        if (root != null) targets.add(root)
        runCatching {
            for (win in windows) {
                if (win.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                win.root?.let { targets.add(it) }
            }
        }
        for (node in targets) {
            val nPkg = node.packageName?.toString().orEmpty()
            // Strictly guard: Cancel dialogs in Settings, Installer, Android system dialogs, OR explicit third-party uninstaller popups targeting Blocker.
            // NEVER search or click anything in launchers, system UI, or normal third-party apps!
            val nodeTextPreview = StringBuilder()
            collectText(node, nodeTextPreview, 0, intArrayOf(60))
            val nTxt = nodeTextPreview.toString().lowercase()
            val appNameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
            val isThirdPartyUninstaller = !isSettingsPkg(nPkg) && !isInstallerPkg(nPkg) && nPkg != "android" &&
                nPkg != "com.android.systemui" && nPkg != packageName &&
                !isBrowserForScanning(nPkg) && !isLauncherPkg(nPkg) &&
                ScopedTamperGuard.isThirdPartyUninstallBlockerDialog(
                    combinedLower = nTxt,
                    appLabelLower = appNameLower,
                    appPkgLower = packageName.lowercase()
                )
            if (nPkg.isEmpty() || nPkg == "com.android.systemui" || nPkg == packageName ||
                (!isSettingsPkg(nPkg) && !isInstallerPkg(nPkg) && nPkg != "android" && !isThirdPartyUninstaller)) {
                continue
            }
            if (!isSettingsPkg(nPkg) && !isThirdPartyUninstaller && isInstallOrUpdateDialog(root = node)) {
                continue // Do not cancel installer buttons for installation or update
            }
            // Double check: if node contains Install or Update or Staging, NEVER cancel unless it's in Settings!
            if (isLegitimatePermissionScreen(node, nTxt)) {
                continue
            }
            if (!isSettingsPkg(nPkg) && "uninstall" !in nTxt && ("install" in nTxt || "update" in nTxt || "staging" in nTxt)) {
                continue
            }

            // Standard AlertDialog button2 is the Negative/Cancel button
            val cancelById = node.findAccessibilityNodeInfosByViewId("android:id/button2").firstOrNull { it.isClickable }
                ?: node.findAccessibilityNodeInfosByViewId("android:id/button3").firstOrNull {
                    it.isClickable && it.text?.toString()?.trim()?.equals("Cancel", ignoreCase = true) == true
                }

            if (cancelById != null) {
                cancelById.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                cancelById.safeRecycle()
                break
            }

            // If finding by text, REQUIRE EXACT FULL STRING MATCH (e.g. text must be exactly "Cancel" or "No", NEVER a substring matching "Notes"!)
            val cancelByText = node.findAccessibilityNodeInfosByText("Cancel")
                ?.firstOrNull {
                    val t = it.text?.toString()?.trim()
                    it.isClickable && t.equals("Cancel", ignoreCase = true)
                } ?: node.findAccessibilityNodeInfosByText("No")
                ?.firstOrNull {
                    val t = it.text?.toString()?.trim()
                    it.isClickable && t.equals("No", ignoreCase = true)
                } ?: node.findAccessibilityNodeInfosByText("বাতিল")
                ?.firstOrNull {
                    val t = it.text?.toString()?.trim()
                    it.isClickable && t.equals("বাতিল", ignoreCase = true)
                } ?: node.findAccessibilityNodeInfosByText("Cancelar")
                ?.firstOrNull {
                    val t = it.text?.toString()?.trim()
                    it.isClickable && t.equals("Cancelar", ignoreCase = true)
                }

            if (cancelByText != null) {
                cancelByText.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
                cancelByText.safeRecycle()
                break
            }
        }
    }

    private fun kickToHome() {
        val nowElapsed = SystemClock.elapsedRealtime()
        TamperGuardPolicy.lastTamperHomeKickElapsedMs = nowElapsed
        SystemExemptions.lastFocusHomeKickElapsedMs = nowElapsed
        performGlobalAction(GLOBAL_ACTION_HOME)
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
        }
        runCatching { startActivity(homeIntent) }
    }

    // Continuous settings guard: polls every 150 ms while the user is inside any settings app
    private var settingsPollActive = false
    private val settingsPollRunnable = object : Runnable {
        override fun run() {
            val isDeviceOwner = DeviceOwnerController.isDeviceOwner(this@BlockerAccessibilityService)
            val guardActive = !isDeviceOwner && (shouldBlockDateTime() || shouldBlockScheduledPower() ||
                selfProtectionActive() || shouldProtectDebugging())

            if (!guardActive) {
                settingsPollActive = false
                outsideSettingsCount = 0
                return
            }

            // React to static pendingAdminKick signal from DeviceAdminReceiver
            if (pendingAdminKick) {
                pendingAdminKick = false
                viewingBlockerSettingsUntil = SystemClock.elapsedRealtime() + 30_000L
                pollKick("Device Admin deactivation is locked while Protection Mode is active.")
            }

            val root = rootInActiveWindow
            try {
                val pkg = root?.packageName?.toString()

                // Inside Blocker itself - unconditionally halt poll and clear any timers
                if (pkg == packageName) {
                    settingsPollActive = false
                    outsideSettingsCount = 0
                    viewingBlockerSettingsUntil = 0L
                    main.removeCallbacks(this)
                    return
                }

                // Polling is active while in Settings/Installer OR while the timer is live (covers
                // the case where device admin was deactivated and the uninstall dialog is about to appear).
                val nowTs = SystemClock.elapsedRealtime()
                val inSettings = pkg != null && (isSettingsPkg(pkg) || isInstallerPkg(pkg) || pkg == "android" || pkg == "com.android.systemui")
                val timerActive = nowTs < viewingBlockerSettingsUntil
                if (!inSettings && !timerActive) {
                    outsideSettingsCount++
                    if (outsideSettingsCount >= 2) {
                        settingsPollActive = false
                        outsideSettingsCount = 0
                    } else {
                        main.postDelayed(this, 250)
                    }
                    return
                }

                outsideSettingsCount = 0
                if (root != null) {
                    performSettingsScreenGuard(root)
                }

                // Scan all windows in Z-order for overlay / confirmation dialogs
                val wins = runCatching { windows }.getOrNull()
                if (wins != null) {
                    for (w in wins) {
                        // Never scan our own accessibility overlay
                        if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                        val r = runCatching { w.root }.getOrNull() ?: continue
                        val rPkg = r.packageName?.toString().orEmpty()
                        if (rPkg == packageName) {
                            runCatching { r.safeRecycle() }
                            continue
                        }
                        if (rPkg.isNotEmpty() && !isSettingsPkg(rPkg) && !isInstallerPkg(rPkg) && rPkg != "android") {
                            runCatching { r.safeRecycle() }
                            continue
                        }
                        val winText = StringBuilder()
                        collectText(r, winText, 0, intArrayOf(150))
                        val rawWt = winText.toString().lowercase()
                        if ("tamper protection" in rawWt || "uninstall protected" in rawWt || "power off locked" in rawWt || "focus mode" in rawWt || "নিরাপত্তা সুরক্ষা" in rawWt) {
                            runCatching { r.safeRecycle() }
                            continue
                        }
                        val wt = rawWt.replace("prevents blocker from being uninstalled.", "")
                        val isOurApp = "blocker" in wt || packageName.lowercase() in wt
                        val recentlyActive = SystemClock.elapsedRealtime() < viewingBlockerSettingsUntil

                        // Skip installer windows if they are not uninstall attempts on Blocker
                        if (!isSettingsPkg(rPkg) && (isInstallerPkg(rPkg) || isInstallOrUpdateDialog(root = r))) {
                            val isUninstall = "uninstall" in wt || "do you want to uninstall" in wt
                            if (!isUninstall || !isOurApp) {
                                runCatching { r.safeRecycle() }
                                continue
                            }
                        }

                        // Uninstall dialog: only catch when targeting Blocker!
                        val isUninstallDialog = "do you want to uninstall" in wt ||
                            ("uninstall" in wt && ("cancel" in wt || "ok" in wt || "app" in wt))
                        val isUninstall = isUninstallDialog && isOurApp
                        val isClearStorage = ("delete app data" in wt || "all this app" in wt || "all of this app" in wt ||
                            ("clear" in wt && ("data" in wt || "storage" in wt))) && isOurApp
                        val isDeactivate = ("deactivate" in wt && ("admin" in wt || "device" in wt)) || "deactivate this device admin" in wt

                        if (isUninstall || isClearStorage || isDeactivate) {
                            viewingBlockerSettingsUntil = SystemClock.elapsedRealtime() + 30_000L
                            autoCancelDialog(r)
                            runCatching { r.safeRecycle() }
                            pollKick("Action is locked while Protection Mode is active.")
                            break
                        }
                        runCatching { r.safeRecycle() }
                    }
                }
                main.postDelayed(this, 250)
            } finally {
                runCatching { root?.safeRecycle() }
            }
        }
    }

    private fun startSettingsPoll() {
        outsideSettingsCount = 0
        if (!settingsPollActive) {
            settingsPollActive = true
            main.postDelayed(settingsPollRunnable, 50)
        }
    }

    /** Direct kick used by the poll loop — auto-cancels any dialog and forces Home immediately. */
    private fun pollKick(message: String) {
        if (DeviceOwnerController.isDeviceOwner(this)) return
        if (!shieldEngaged() && !shouldBlockDateTime() && !shouldBlockScheduledPower()) return
        val now = SystemClock.elapsedRealtime()
        runCatching { autoCancelDialog(rootInActiveWindow) }
        kickToHome()
        main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }, 120L)
        runCatching { TamperShieldManager.showInstantShield(this@BlockerAccessibilityService, 700L) }
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching { performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }
        }
        if (now - lastPollKick < 1000L) return
        lastPollKick = now
        BlockerStore.incr(this, "tamper")
        showOverlay(getTamperHeading(), formatTamperCovenantBody(message), 5000, getTamperSubheading(), getUnderstoodButton())
    }

    /**
     * Called every ~250 ms while the foreground window belongs to a settings package.
     * Scans the root node tree directly — no event timing dependency.
     */
    private fun performSettingsScreenGuard(root: android.view.accessibility.AccessibilityNodeInfo) {
        val rootPkg = root.packageName?.toString().orEmpty()
        if (rootPkg == packageName) return
        if (rootPkg.isNotEmpty() && !isSettingsPkg(rootPkg) && !isInstallerPkg(rootPkg) && rootPkg != "android" && rootPkg != "com.android.systemui") {
            return
        }
        val shieldOn = shieldEngaged()
        val dtOn = shouldBlockDateTime()
        val schOn = shouldBlockScheduledPower()
        val dbgOn = shouldProtectDebugging()
        if (!shieldOn && !dtOn && !schOn && !dbgOn) return

        val cls = root.className?.toString().orEmpty()

        // 0. Top-priority: ADB confirmation AlertDialog rejection & Date & Time / Dev Debugging guards
        if (dbgOn && checkAdbConfirmationDialog(null, rootPkg)) {
            return
        }
        if (dtOn && enforceDateTimeScreenBlock(root, "", cls)) {
            return
        }
        if (dbgOn && enforceDevOrDebuggingScreenBlock(null, rootPkg, root)) {
            return
        }

        // Allow Android's legitimate Do Not Disturb access grant flow (Rule A & Rule B)
        val (isDndFlow, dndAllowed) = evaluateDndFlowAccess(rootPkg, null, root)
        if (isDndFlow) {
            if (dndAllowed) return
            if (shieldOn || BlockerStore.studyActive(this)) {
                autoCancelDialog(root)
                pollKick(if (isBangla()) "সুরক্ষা বা স্টাডি মোড চলাকালীন DND অনুমতি বন্ধ করা যাবে না।" else "Do Not Disturb access for Blocker cannot be modified while Protection or Study Mode is active.")
                return
            }
        }

        // Allow Android's legitimate Notification Access grant flow (Rule A & Rule B)
        val (isNotifFlow, notifAllowed) = evaluateNotificationAccessFlowAccess(rootPkg, null, root)
        if (isNotifFlow) {
            if (notifAllowed) return
            if (shieldOn || BlockerStore.studyActive(this) || BlockerStore.focusActive(this)) {
                autoCancelDialog(root)
                pollKick(if (isBangla()) "সুরক্ষা বা ফোকাস মোড চলাকালীন নোটিফিকেশন অ্যাক্সেস পরিবর্তন করা যাবে না।" else "Notification access for Blocker cannot be modified while Protection or Focus Mode is active.")
                return
            }
        }

        // If an install or update dialog is in foreground, allow it:
        if (isInstallOrUpdateDialog(root = root)) {
            return
        }

        // Keeps the App Info scanner alive for as long as the user is sitting inside Settings, even if no
        // accessibility event arrives (e.g. when a slow handler delayed it).
        if (rootPkg.isNotEmpty() && shieldOn) armAppInfoScan(rootPkg, fresh = false, holdMs = APP_INFO_HOLD_ACTIVE_MS)

        // ── Device Admin: ONLY block if our admin is ALREADY active AND this is an explicit deactivation attempt! ──
        if (shieldOn && isOurAdminActive()) {
            val isDeactCls = DEVICE_ADMIN_DETAIL_CLASSES.any { cls.contains(it, ignoreCase = true) } ||
                cls.contains("DeviceAdminAdd", ignoreCase = true) || cls.contains("DeviceAdmin", ignoreCase = true)
            if (isDeactCls && isExplicitDeviceAdminDeactivation(root, "")) {
                viewingBlockerSettingsUntil = SystemClock.elapsedRealtime() + 30_000L
                autoCancelDialog(root)
                pollKick("Device Admin deactivation is locked while Protection Mode is active.")
                return
            }
        }

        // ── Full text scan ──
        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(2500))
        val rawT = sb.toString().lowercase()
        if ("tamper protection" in rawT || "uninstall protected" in rawT || "power off locked" in rawT || "focus mode" in rawT || "নিরাপত্তা সুরক্ষা" in rawT) return
        val t = rawT.replace("prevents blocker from being uninstalled.", "")

        // Device Admin List Screen: ALWAYS ALLOW 100% (user is viewing/scrolling admin apps list)
        if (isDeviceAdminListScreen(root, cls, t)) {
            return
        }

        // Device Admin Detail / Deactivation Screen:
        if (isDeviceAdminDetailScreen(root, cls, t)) {
            val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
            val isOurAppDetail = matchesSelfIdentity(t) || "blocker" in t || "prachir" in t ||
                "com.blocker" in t || "com.prachir.app" in t || "ব্লকার" in t || "প্রাচীর" in t ||
                (nameLower.isNotEmpty() && nameLower in t)
            if (!isOurAppDetail) {
                return // Another app's admin: ALLOW 100%
            }
            if (!isOurAdminActive()) {
                return // Activating Blocker's admin: ALLOW 100%
            }
            if (shieldOn && isExplicitDeviceAdminDeactivation(root, t)) {
                viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
                autoCancelDialog(root)
                pollKick("Device Admin deactivation is locked while Protection Mode is active.")
                return
            }
            return
        }

        // Scheduled Power Off guard: strictly blocks scheduled shutdown configuration
        if (schOn && isScheduledPowerSettingsScreen(root, t, "", rootPkg)) {
            pollKick("Scheduled power off is locked while protection is active.")
            return
        }

        // Exclude Device Admin screens from App Info check:
        if (isDeviceAdminScreenOrSetup(root, cls, t)) {
            return
        }

        // Blocker-specific: check if screen is Blocker's App Info, Storage, or Settings
        val nameLowerForPoll = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
        val isOurApp = matchesSelfIdentity(t) || "blocker" in t || "prachir" in t ||
            packageName.lowercase() in t || "com.blocker" in t || "com.prachir.app" in t ||
            "ব্লকার" in t || "প্রাচীর" in t || (nameLowerForPoll.isNotEmpty() && nameLowerForPoll in t)

        // Blocker-specific: kick the instant ANY settings screen mentions our app with destructive actions,
        // EXCEPT legitimate permission grant screens (DND access, unknown apps, usage access, battery optimization).
        if (isOurApp && shieldEngaged()) {
            if (!isInstallOrUpdateDialog(root = root)) {
                val hasDestructiveAction = "force stop" in t || ("uninstall" in t && ("open" in t || "disable" in t || "storage" in t || "permissions" in t || "details" in t)) || "disable" in t ||
                    "clear storage" in t || "clear data" in t || "manage space" in t || "storage & cache" in t ||
                    "delete app data" in t || "clear app data" in t || "app info" in t || "application info" in t || "app details" in t ||
                    cls.contains("installedappdetails", ignoreCase = true) || cls.contains("spaactivity", ignoreCase = true) || cls.contains("appinfo", ignoreCase = true)
                if (hasDestructiveAction) {
                    viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
                    autoCancelDialog(root)
                    kickFromAppInfo()
                    return
                }
            }
        }

        // ── Uninstall attempt in package installer / outside settings ──
        val nowForUninstall = System.currentTimeMillis()
        val hasUninstallRisk = ("do you want to uninstall" in t || "uninstallation" in t || "uninstalling" in t ||
            (("uninstall" in t || "delete" in t) && ("ok" in t || "cancel" in t)))
        if (hasUninstallRisk && shieldEngaged()) {
            if (isOurApp && !isInstallOrUpdateDialog(root = root)) {
                viewingBlockerSettingsUntil = nowForUninstall + 30_000L
                autoCancelDialog(root)
                kickFromAppInfo()
                return
            }
        }

        // If we recently saw Blocker's App Info, block any storage/clear sub-screen too.
        // Also independently detect storage screen content mentioning Blocker.
        val nowTs2 = System.currentTimeMillis()
        val storageRisk = STORAGE_SCREEN_TITLES.any { it in t } ||
            "clear storage" in t || "clear data" in t || "clear cache" in t ||
            "delete app data" in t || "manage space" in t || "storage & cache" in t
        if (storageRisk) {
            // Always block if Blocker content is detected on a storage screen
            if (nowTs2 < viewingBlockerSettingsUntil) {
                viewingBlockerSettingsUntil = nowTs2 + 30_000L
                autoCancelDialog(root)
                if (isActualSettingsPkg(rootPkg)) {
                    kickFromAppInfo()
                } else {
                    pollKick("App storage for Blocker is locked while Protection Mode is active.")
                }
            }
        }
    }

    @Volatile private var domains: Set<String> = emptySet()
    @Volatile private var keywords: Set<String> = emptySet()
    @Volatile private var tlds: Set<String> = emptySet()
    @Volatile private var whitelist: Set<String> = emptySet()
    @Volatile private var apps: Set<String> = emptySet()
    @Volatile private var exempt: Set<String> = emptySet()
    @Volatile private var focusAllowed: Set<String> = emptySet()
    @Volatile private var appLimits: Map<String, Int> = emptyMap()
    @Volatile private var currentFgPkg: String? = null
    @Volatile private var fgStartTime: Long = 0L

    private val isScanningAtomic = AtomicBoolean(false)
    @Volatile private var lastEventProcessedElapsedMs = 0L
    @Volatile private var isScreenInteractive = true
    @Volatile private var lastContentChangedScanTime = 0L
    @Volatile private var lastActiveAppPackage: String? = null

    private fun ensureQuietNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel("blocker_protection_channel") == null) {
                val channel = NotificationChannel(
                    "blocker_protection_channel",
                    "Blocker Protection",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Keeps Blocker running reliably in the background."
                    setShowBadge(false)
                    lockscreenVisibility = android.app.Notification.VISIBILITY_SECRET
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildQuietOngoingNotification(): Notification {
        ensureQuietNotificationChannel()
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = if (launchIntent != null) PendingIntent.getActivity(this, 0, launchIntent, flags) else null

        return NotificationCompat.Builder(this, "blocker_protection_channel")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Blocker Active")
            .setContentText("Content protection & focus guard active")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setShowWhen(false)
            .apply {
                if (pendingIntent != null) setContentIntent(pendingIntent)
            }
            .build()
    }

    private val appLimitWatchdog = object : Runnable {
        override fun run() {
            try {
                val pkg = currentFgPkg
                if (!com.blocker.engine.tamper.AccessibilityPauseState.isPausedNow(this@BlockerAccessibilityService) &&
                    pkg != null && pkg != packageName && pkg !in neverBlock &&
                    !isSettingsPkg(pkg) && !isInstallerPkg(pkg) &&
                    !SystemExemptions.isNeverBlockPackage(this@BlockerAccessibilityService, pkg)
                ) {
                    checkAppUsageLimit(pkg)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error in appLimitWatchdog", t)
            } finally {
                main.postDelayed(this, 5000L)
            }
        }
    }

    private val appBlockWatchdog = object : Runnable {
        override fun run() {
            try {
                val pm = powerManager ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)
                if (pm?.isInteractive == false || !isScreenInteractive) return

                val nowElapsed = SystemClock.elapsedRealtime()
                if (nowElapsed - lastEventProcessedElapsedMs < 300L || isScanningAtomic.get()) {
                    return
                }

                if (BlockerStore.active(this@BlockerAccessibilityService) &&
                    !com.blocker.engine.tamper.AccessibilityPauseState.isPausedNow(this@BlockerAccessibilityService)
                ) {
                    val root = runCatching { rootInActiveWindow }.getOrNull()
                    val rootPkg = root?.packageName?.toString()
                    val activePkg = if (!rootPkg.isNullOrEmpty()) rootPkg else getActiveApplicationPackage() ?: currentFgPkg
                    if (activePkg != null && activePkg in apps && !isEssentialSystemOrNavigationPackage(activePkg, labelOf(activePkg)) && !SystemExemptions.isNeverBlockPackage(this@BlockerAccessibilityService, activePkg)) {
                        hit(
                            "apps",
                            getFearAllahHeading(),
                            formatBlockedAppBody(activePkg),
                            getFearAllahSubheading(),
                            activePkg,
                            getAstaghfirullahButton(),
                            BlockReason(BlockCategory.BLOCKED_APP, labelOf(activePkg))
                        )
                    }
                    recycleNode(root)
                }
            } catch (t: Throwable) {
                Log.e(TAG, "Error in appBlockWatchdog", t)
            } finally {
                main.postDelayed(this, 350L)
            }
        }
    }

    @Volatile private var isProtectionActive = false
    @Volatile private var blockFbReels = false
    @Volatile private var blockInstaReels = false
    @Volatile private var blockInstaSearch = false
    @Volatile private var blockYtShorts = false

    private fun isProtectionActiveNow(): Boolean {
        val active = ProtectionStateCache.isProtectionActiveNow(this)
        if (isProtectionActive != active) {
            isProtectionActive = active
        }
        return active
    }
    private val lastGranularHit = HashMap<String, Long>()
    private val lastGranularEventTime = HashMap<String, Long>()
    private var lastRedditEventTime = 0L
    @Volatile private var lastInstaKeywordHitElapsedMs = 0L
    @Volatile private var lastInstaKeywordScanElapsedMs = 0L

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key != null && key in RELOAD_KEYS) reloadKey(key)
        if (key == "active" || key == "initial_setup_activated" || key == "has_completed_permissions" || key == "focus_active" || key == "study_active" || key == "shield") {
            ProtectionStateCache.isProtectionActiveNow(this@BlockerAccessibilityService)
            main.post {
                if ((TamperGuardPolicy.isDebuggingLockActive(this@BlockerAccessibilityService) ||
                        TamperGuardPolicy.isTimeLockActive(this@BlockerAccessibilityService)) &&
                    !isProtectedSelfTamperContextNow()
                ) {
                    tamperObserver?.evaluateNow(fromStartupOrUnlock = true, fromObserverChange = false)
                }
            }
        }
        // Instant kick when DeviceAdminReceiver signals a deactivation attempt
        if (key == "admin_disable_requested") {
            val elapsed = prefs.getLong("admin_disable_requested_elapsed", 0L)
            val nowElapsed = SystemClock.elapsedRealtime()
            val recent = elapsed > 0L && (nowElapsed >= elapsed) && (nowElapsed - elapsed < 15_000L)
            if (selfProtectionActive() && !DeviceOwnerController.isDeviceOwner(this@BlockerAccessibilityService) && recent) {
                main.post {
                    lockOutOfSettings("Device Admin deactivation is locked while Protection Mode is active.")
                }
            }
        }
    }

    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val changedPkg = intent?.data?.schemeSpecificPart?.trim()
            com.blocker.data.AdultAppBlockEngine.invalidatePackage(changedPkg)
            BrowserRegistry.invalidateCache()
            OemPackageResolver.invalidateCaches()
            main.post {
                val svc = this@BlockerAccessibilityService
                OemPackageResolver.refreshAll(svc)
                discoveredSettingsPkgs = OemPackageResolver.getSettingsPackages(svc)
                BrowserRegistry.refresh(svc)
                updateMonitoredPackages()
                if ((intent?.action == Intent.ACTION_PACKAGE_ADDED || intent?.action == Intent.ACTION_PACKAGE_REPLACED) &&
                    !changedPkg.isNullOrEmpty() &&
                    ProtectionStateCache.isProtectionActiveNow(svc) &&
                    DeviceOwnerController.isDeviceOwner(svc) &&
                    com.blocker.data.AdultAppBlockEngine.isPackageBlocked(svc, changedPkg)
                ) {
                    DeviceOwnerController.syncBlockedPackages(svc, setOf(changedPkg), suspend = true)
                }
            }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    stopAndFlushSiteUsageLimit()
                    cancelPendingStrikeAndUnlockRunnables()
                    MonotonicClockGuard.checkpointAll(this@BlockerAccessibilityService, fromShutdown = true)
                    TamperCurtainOverlay.dismissImmediately(this@BlockerAccessibilityService)
                    AccessibilityToggleMuteOverlay.hide()
                    AccessibilityKickCurtain.dismissImmediately()
                    BlockedFullPageOverlay.dismissImmediately()
                    if (currentFgPkg != null && fgStartTime > 0L) {
                        val delta = (SystemClock.elapsedRealtime() - fgStartTime).coerceAtLeast(0L)
                        if (delta > 0L) {
                            BlockerStore.addAppUsageMillis(this@BlockerAccessibilityService, currentFgPkg!!, minOf(delta, 60_000L))
                        }
                    }
                    currentFgPkg = null
                    fgStartTime = 0L
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    fgStartTime = SystemClock.elapsedRealtime()
                }
                Intent.ACTION_USER_UNLOCKED -> {
                    isScreenInteractive = true
                    engineScope.launch(Dispatchers.IO) {
                        loadUnlockedProtectionEnginesAsync()
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    pendingStrikeLockRunnable?.let { main.removeCallbacks(it) }
                    pendingStrikeLockRunnable = null
                    fgStartTime = SystemClock.elapsedRealtime()
                    if (instance == null) {
                        instance = this@BlockerAccessibilityService
                    }
                    MonotonicClockGuard.checkpointAll(this@BlockerAccessibilityService)
                    AccessibilityPenaltyController.reconcile(this@BlockerAccessibilityService)
                    enforceAdbOff(notify = false, forceWrite = true)
                    if (AccessibilityPenaltyController.isPhoneLockoutActive(this@BlockerAccessibilityService)) {
                        val unlockRoot = runCatching { rootInActiveWindow }.getOrNull()
                        val unlockRootPkg = try {
                            unlockRoot?.packageName?.toString().orEmpty()
                        } finally {
                            recycleNode(unlockRoot)
                        }
                        val decision = AccessibilityPenaltyController.enforceStage4PhoneLockoutIfNeeded(
                            context = this@BlockerAccessibilityService,
                            isScreenInteractive = true,
                            isKeyguardLocked = isDeviceKeyguardLocked(),
                            foregroundPkg = unlockRootPkg,
                            performHomeKick = {
                                if (unlockRootPkg.isNotEmpty()) {
                                    TamperKickDispatcher.dispatchKick(
                                        service = this@BlockerAccessibilityService,
                                        currentForegroundPkg = unlockRootPkg,
                                        isConfirmationDialog = false,
                                        imePackagesLower = cachedImePackages
                                    )
                                } else {
                                    runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                                }
                            }
                        )
                        if (decision == AccessibilityPenaltyController.Stage4RelockDecision.RELOCK_NOW ||
                            decision == AccessibilityPenaltyController.Stage4RelockDecision.DEBOUNCED_KICK_ONLY
                        ) {
                            return
                        }
                    }
                    val pendingUnlockBanner = AccessibilityPenaltyController.consumePendingPostUnlockBanner(this@BlockerAccessibilityService)
                    val settingsLockedOnUnlock = AccessibilityPenaltyController.isSettingsLockActive(this@BlockerAccessibilityService)
                    if (settingsLockedOnUnlock || pendingUnlockBanner != null) {
                        pendingUserPresentCleanupRunnable?.let { main.removeCallbacks(it) }
                        pendingUserPresentVerifyRunnable?.let { main.removeCallbacks(it) }
                        pendingUserPresentVerifyRunnable = null

                        fun runUnlockSettingsCleanup(showBannerIfPending: Boolean) {
                            val pm = powerManager ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.also {
                                powerManager = it
                            }
                            if (!isScreenInteractive || pm?.isInteractive == false || isDeviceKeyguardLocked()) {
                                return
                            }
                            if (AccessibilityPenaltyController.isPhoneLockoutActive(this@BlockerAccessibilityService)) {
                                return
                            }
                            var closedSettingsOnUnlock = false
                            if (AccessibilityPenaltyController.isSettingsLockActive(this@BlockerAccessibilityService)) {
                                val unlockRoot = runCatching { rootInActiveWindow }.getOrNull()
                                val (unlockRootPkg, shouldKickUnlockRoot) = try {
                                    val p = unlockRoot?.packageName?.toString().orEmpty()
                                    val target = p.isNotEmpty() && (
                                        OemPackageResolver.isSettingsPackage(this@BlockerAccessibilityService, p) ||
                                            isSettingsLockTargetPkg(p, ev = null, root = unlockRoot)
                                        )
                                    p to target
                                } finally {
                                    recycleNode(unlockRoot)
                                }
                                if (shouldKickUnlockRoot) {
                                    AccessibilityToggleMuteOverlay.hide()
                                    val remMs = AccessibilityPenaltyController.getSettingsLockRemainingMs(this@BlockerAccessibilityService)
                                    val remFormatted = AccessibilityPenaltyController.formatRemainingTime(remMs)
                                    AccessibilityKickCurtain.showAndAutoDismiss(
                                        service = this@BlockerAccessibilityService,
                                        durationMs = TamperKickDispatcher.SETTINGS_LOCK_CURTAIN_DURATION_MS,
                                        message = "Settings Locked — $remFormatted remaining"
                                    )
                                    lastDirectSettingsLockHomeElapsedMs = SystemClock.elapsedRealtime()
                                    runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                                    closedSettingsOnUnlock = true
                                    val killTargets = OemPackageResolver.settingsProcessesToKill(
                                        liveSettingsPkg = unlockRootPkg,
                                        ownPackage = packageName,
                                        dynamicSettingsLower = OemPackageResolver.getSettingsPackages(this@BlockerAccessibilityService)
                                    )
                                    if (killTargets.isNotEmpty()) {
                                        main.postDelayed({ closeSettingsAfterKick(killTargets) }, TamperKickDispatcher.SETTINGS_BG_KILL_DELAY_MS)
                                    }
                                }
                            }
                            if (showBannerIfPending && pendingUnlockBanner != null) {
                                TamperCurtainOverlay.showBriefly(
                                    context = this@BlockerAccessibilityService,
                                    title = pendingUnlockBanner.first,
                                    message = pendingUnlockBanner.second,
                                    onGoHome = { runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }
                                )
                            } else if (closedSettingsOnUnlock) {
                                val remMs = AccessibilityPenaltyController.getSettingsLockRemainingMs(this@BlockerAccessibilityService)
                                if (remMs > 0L) {
                                    val remFormatted = AccessibilityPenaltyController.formatRemainingTime(remMs)
                                    TamperCurtainOverlay.showBriefly(
                                        context = this@BlockerAccessibilityService,
                                        title = "Settings Locked (15m Penalty)",
                                        message = "Settings Locked — $remFormatted remaining",
                                        onGoHome = { runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }
                                    )
                                }
                            }
                        }

                        val unlockCleanupTask = Runnable {
                            pendingUserPresentCleanupRunnable = null
                            runUnlockSettingsCleanup(showBannerIfPending = true)
                        }
                        pendingUserPresentCleanupRunnable = unlockCleanupTask
                        main.postDelayed(unlockCleanupTask, TamperKickDispatcher.USER_PRESENT_SETTLE_DELAY_MS)

                        if (settingsLockedOnUnlock) {
                            val secondVerifyTask = Runnable {
                                pendingUserPresentVerifyRunnable = null
                                runUnlockSettingsCleanup(showBannerIfPending = false)
                            }
                            pendingUserPresentVerifyRunnable = secondVerifyTask
                            main.postDelayed(secondVerifyTask, TamperKickDispatcher.USER_PRESENT_SECOND_CHECK_DELAY_MS)
                        }
                    }
                    tamperObserver?.evaluateNow(fromStartupOrUnlock = true)
                    runCatching {
                        main.removeCallbacks(appBlockWatchdog)
                        main.post(appBlockWatchdog)
                        main.removeCallbacks(appLimitWatchdog)
                        main.post(appLimitWatchdog)
                    }
                    runCatching {
                        BlockerNotificationListenerService.checkAndRebindIfDisconnected(this@BlockerAccessibilityService)
                    }
                    runCatching {
                        BlockerForegroundService.start(this@BlockerAccessibilityService)
                    }
                    if (BlockerStore.studyActive(this@BlockerAccessibilityService)) {
                        main.postDelayed({ bringBlockerToForeground() }, 150)
                    }
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            super.onStartCommand(intent, flags, startId)
        } catch (_: Throwable) {}
        runCatching {
            val notif = buildQuietOngoingNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    1001,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(1001, notif)
            }
        }
        return android.app.Service.START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        runCatching {
            val notif = buildQuietOngoingNotification()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    1001,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(1001, notif)
            }
        }
        runCatching { BlockerForegroundService.start(this) }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isServiceConnected = false
        AccessibilityAutoRestoreWatchdog.onServiceDisconnected(this)
        runCatching {
            if (ProtectionStateCache.isProtectionActiveNow(this)) {
                AccessibilityAutoRestoreWatchdog.checkAndHeal(this)
            }
        }
        try {
            cancelPendingStrikeAndUnlockRunnables()
            pendingFocusVerifyRunnable?.let { main.removeCallbacks(it) }
            pendingFocusVerifyRunnable = null
            stopAutoDisableAdbFlow()
            tamperObserver?.unregister()
            tamperObserver = null
            TamperCurtainOverlay.dismissImmediately(this)
            TamperCurtainOverlay.cleanup(this)
            OverlayHudManager.cleanup()
            AccessibilityToggleMuteOverlay.cleanup()
            AccessibilityKickCurtain.cleanup()
            BlockedFullPageOverlay.dismissImmediately()
            BlockedFullPageOverlay.cleanup()
            runCatching { scanChannel.close() }
            runCatching { engineScope.cancel() }
            TamperShieldManager.cleanup()
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onUnbind", t)
        }
        return super.onUnbind(intent)
    }

    override fun onServiceConnected() {
        try {
            super.onServiceConnected()
            instance = this
            isServiceConnected = true
            lastConnectedElapsedMs = SystemClock.elapsedRealtime()
            hasExitedSettingsSinceConnect = false
            val bootState = DirectBootState.load(this)
            isProtectionActive = bootState.protectionEnabled
            AccessibilityAutoRestoreWatchdog.onServiceConnected(this)
            keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager

            // Arm Settings/App Info/PackageInstaller tamper guard FIRST with zero blocking disk I/O
            runCatching {
                val info = serviceInfo ?: AccessibilityServiceInfo()
                info.notificationTimeout = 50L
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or
                    AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED or
                    AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED or
                    AccessibilityEvent.TYPE_VIEW_FOCUSED or
                    AccessibilityEvent.TYPE_VIEW_CLICKED or
                    AccessibilityEvent.TYPE_VIEW_LONG_CLICKED or
                    AccessibilityEvent.TYPE_VIEW_SCROLLED
                info.flags = AccessibilityServiceInfo.DEFAULT or
                    AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                info.packageNames = null
                serviceInfo = info
            }

            engineScope.launch {
                for (req in scanChannel) {
                    runCatching {
                        processScanRequest(req)
                    }
                }
            }

            runCatching {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                    addAction(Intent.ACTION_USER_UNLOCKED)
                }
                registerReceiver(screenReceiver, filter)
            }

            engineScope.launch(Dispatchers.IO) {
                loadUnlockedProtectionEnginesAsync()
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onServiceConnected", t)
        }
    }

    private fun loadUnlockedProtectionEnginesAsync() {
        if (!DirectBootState.isUserUnlocked(this)) return
        runCatching {
            val pendingA11yReturn = PermissionAutoReturnMonitor.consumeIfWaitingFor(PermissionType.ACCESSIBILITY)
            MonotonicClockGuard.onBootCompleted(this)
            com.blocker.data.EncryptedBlocklistLoader.initAsync(this)
            com.blocker.data.AdultAppBlockEngine.initAsync(this)
            com.blocker.engine.tamper.AccessibilityPauseController.cancelExpiryAlarm(this)
            val snap = com.blocker.engine.tamper.AccessibilityPauseState.load(this)
            if (!snap.isPausedNow()) {
                com.blocker.engine.tamper.AccessibilityPauseState.clearAllOnAccessibilityReconnected(this)
            }
            ProtectionStateCache.ensureLoaded(this)
            isProtectionActive = ProtectionStateCache.isProtectionActiveNow(this)
            com.blocker.engine.tamper.AccessibilityPauseGuardService.stop(this)
            SystemExemptions.init(this)
            DirectBootState.syncFromCredentialProtected(this)

            main.post {
                runCatching {
                    val notif = buildQuietOngoingNotification()
                    if (Build.VERSION.SDK_INT >= 34) {
                        startForeground(
                            1001,
                            notif,
                            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                        )
                    } else {
                        startForeground(1001, notif)
                    }
                }
                runCatching {
                    val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
                    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                        Log.e(TAG, "Uncaught exception on thread ${thread.name}", throwable)
                        runCatching { BlockerForegroundService.start(this@BlockerAccessibilityService) }
                        originalHandler?.uncaughtException(thread, throwable)
                    }
                }
                BlockerForegroundService.start(this@BlockerAccessibilityService)
                OverlayHudManager.init(this@BlockerAccessibilityService)
                TamperShieldManager.init(this@BlockerAccessibilityService)
                BlockerStore.prefs(this@BlockerAccessibilityService).registerOnSharedPreferenceChangeListener(prefListener)
                tamperObserver?.unregister()
                tamperObserver = SystemSettingsTamperObserver(applicationContext, main).also {
                    it.register()
                    it.evaluateNow(fromStartupOrUnlock = true)
                }
                enforceAdbOff(notify = false, forceWrite = true)
                main.post(appLimitWatchdog)
                main.post(appBlockWatchdog)
                if (pendingA11yReturn != null) {
                    PermissionAutoReturnMonitor.launchReturnToBlocker(this@BlockerAccessibilityService, pendingA11yReturn)
                }
            }

            runCatching {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(BlockerStore.NOTIFICATION_ID_BANKING_MODE)
                BlockerStore.setBankingMode(this, false)
            }
            DeviceOwnerHelper.enforceDisallowSafeBoot(this)
            DeviceOwnerController.applyMaxLockdown(this)
            loadAppIdentity()
            BlockerStore.seedDefaultApps(this)
            BlockerStore.seedDefaultKeywordsMigration(this)
            refreshLauncherPackages()
            refreshImePackages()
            neverBlock = neverBlock + launcherPackages() + cameraPackages()
            reload()
            runCatching {
                val pkgFilter = IntentFilter().apply {
                    addAction(Intent.ACTION_PACKAGE_ADDED)
                    addAction(Intent.ACTION_PACKAGE_REMOVED)
                    addAction(Intent.ACTION_PACKAGE_REPLACED)
                    addDataScheme("package")
                }
                registerReceiver(packageChangeReceiver, pkgFilter)
            }
            BrowserRegistry.refresh(this)
            com.blocker.data.MappedBlocklistEngine.load(this)
        }.onFailure { t ->
            Log.e(TAG, "Error in loadUnlockedProtectionEnginesAsync", t)
        }
    }

    override fun onDestroy() {
        isServiceConnected = false
        AccessibilityAutoRestoreWatchdog.onServiceDisconnected(this)
        runCatching {
            if (ProtectionStateCache.isProtectionActiveNow(this)) {
                AccessibilityAutoRestoreWatchdog.checkAndHeal(this)
            }
        }
        try {
            main.removeCallbacks(appLimitWatchdog)
            main.removeCallbacks(appBlockWatchdog)
            pendingFocusVerifyRunnable?.let { main.removeCallbacks(it) }
            pendingFocusVerifyRunnable = null
            cancelPendingStrikeAndUnlockRunnables()
            stopAutoDisableAdbFlow()
            if (instance === this) instance = null
            BlockerStore.prefs(this).unregisterOnSharedPreferenceChangeListener(prefListener)
            runCatching { unregisterReceiver(screenReceiver) }
            runCatching { unregisterReceiver(packageChangeReceiver) }
            tamperObserver?.unregister()
            tamperObserver = null
            synchronized(appInfoLock) {
                appInfoBg?.removeCallbacks(appInfoLoop)
                appInfoThread?.quitSafely()
                appInfoThread = null
                appInfoBg = null
                appInfoLoopRunning = false
            }
            stopAndFlushSiteUsageLimit()
            SiteLimitHalfwayToastOverlay.cleanup()
            BlockedFullPageOverlay.dismissImmediately()
            BlockedFullPageOverlay.cleanup()
            TamperCurtainOverlay.dismissImmediately(this)
            TamperCurtainOverlay.cleanup(this)
            OverlayHudManager.cleanup()
            AccessibilityToggleMuteOverlay.cleanup()
            AccessibilityKickCurtain.cleanup()
            runCatching { scanChannel.close() }
            runCatching { engineScope.cancel() }
            TamperShieldManager.cleanup()
            NativeBlockerBridge.unload()
            super.onDestroy()
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onDestroy", t)
        }
    }

    override fun onInterrupt() {
        try {
            stopAndFlushSiteUsageLimit()
            SiteLimitHalfwayToastOverlay.dismissImmediately()
            AccessibilityToggleMuteOverlay.hide()
            TamperCurtainOverlay.dismissImmediately(this)
            AccessibilityKickCurtain.dismissImmediately()
            BlockedFullPageOverlay.dismissImmediately()
            OverlayHudManager.hide()
            TamperShieldManager.hideShield()
        } catch (t: Throwable) {
            Log.e(TAG, "Error in onInterrupt", t)
        }
    }

    fun updateMonitoredPackages() {
        runCatching {
            val info = serviceInfo ?: return
            info.packageNames = null // Global monitoring across all system and OEM packages
            serviceInfo = info
        }
    }

    private fun refreshLauncherPackages(): Set<String> = SystemExemptions.refreshHomePackages(this)

    private fun launcherPackages(): Set<String> = SystemExemptions.getHomePackages(this)

    private fun isLauncherPkg(pkg: String): Boolean = SystemExemptions.isLauncherPackage(this, pkg)

    private fun cameraPackages(): Set<String> = runCatching {
        val pm = packageManager
        val img = pm.queryIntentActivities(Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE), 0)
            .mapNotNull { it.activityInfo?.packageName }
        val vid = pm.queryIntentActivities(Intent(android.provider.MediaStore.ACTION_VIDEO_CAPTURE), 0)
            .mapNotNull { it.activityInfo?.packageName }
        (img + vid).toSet()
    }.getOrDefault(emptySet())

    private fun settingsPackages(): Set<String> = OemPackageResolver.refreshSettingsPackages(this)

    private fun isInstallerPkg(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower.contains("packageinstaller") ||
            lower.contains("packagemanager") ||
            (lower.contains("installer") && !lower.contains("permission")) ||
            lower == "com.huawei.appmarket"
    }

    private fun isInstallOrUpdateDialog(ev: AccessibilityEvent? = null, root: AccessibilityNodeInfo? = null): Boolean {
        val evPkg = ev?.packageName?.toString().orEmpty()
        val rootPkg = root?.packageName?.toString().orEmpty()
        val pkg = if (evPkg.isNotEmpty()) evPkg else rootPkg

        // Pure settings (e.g. com.android.settings, com.transsion.settings) is NEVER an install/update dialog
        val lowerPkg = pkg.lowercase()
        if (lowerPkg == "com.android.settings" ||
            lowerPkg == "com.samsung.android.settings" ||
            ScopedTamperGuard.isVerifiedSettingsPackage(lowerPkg)
        ) return false

        val evCls = ev?.className?.toString().orEmpty().lowercase()
        val rootCls = root?.className?.toString().orEmpty().lowercase()

        val sb = StringBuilder()
        if (root != null) collectText(root, sb, 0, intArrayOf(120))
        if (ev != null) {
            for (t in ev.text) if (t != null) sb.append(' ').append(t)
            ev.contentDescription?.let { sb.append(' ').append(it) }
        }
        val text = sb.toString().lowercase()

        // If it explicitly asks to uninstall or deactivate, or has App Info controls, it is NOT an install/update dialog
        if ("uninstall" in text || "deactivate" in text || "do you want to uninstall" in text ||
            "force stop" in text || "clear data" in text || "clear storage" in text ||
            "storage & cache" in text || "manage space" in text || "permissions" in text) return false

        // Check text hints
        val hasInstallText = "do you want to update" in text ||
            "do you want to install" in text ||
            "update this app" in text ||
            "install this app" in text ||
            "update this application" in text ||
            "install this application" in text ||
            "staging app" in text ||
            "staging" in text ||
            "installing…" in text ||
            "installing..." in text ||
            "app installed" in text ||
            "scanning for risks" in text ||
            "install anyway" in text ||
            (("install" in text || "update" in text) && ("cancel" in text || "done" in text || "open" in text))

        if (hasInstallText) return true

        val isInstallClass = evCls.contains("install") || rootCls.contains("install") ||
            evCls.contains("staging") || rootCls.contains("staging")
        if (isInstallClass && ("update" in text || "install" in text || "cancel" in text)) return true

        return false
    }

    private fun isDeviceAdminScreenOrSetup(root: AccessibilityNodeInfo?, cls: String = "", text: String = ""): Boolean {
        val c = cls.lowercase()
        val rootC = root?.className?.toString()?.lowercase().orEmpty()
        if (c.contains("deviceadmin") || rootC.contains("deviceadmin") ||
            c.contains("adminsettings") || rootC.contains("adminsettings") ||
            c.contains("deviceadminadd") || rootC.contains("deviceadminadd") ||
            c.contains("deviceadminsettings") || rootC.contains("deviceadminsettings") ||
            c.contains("deviceadmindetail") || rootC.contains("deviceadmindetail") ||
            c.contains("deviceadminui") || rootC.contains("deviceadminui") ||
            c.contains("devicepolicy") || rootC.contains("devicepolicy") ||
            DEVICE_ADMIN_LIST_CLASSES.any { c.contains(it.lowercase()) || rootC.contains(it.lowercase()) } ||
            DEVICE_ADMIN_DETAIL_CLASSES.any { c.contains(it.lowercase()) || rootC.contains(it.lowercase()) }) {
            return true
        }
        val sb = StringBuilder(text.lowercase())
        if (root != null) {
            collectText(root, sb, 0, intArrayOf(250))
        }
        val t = sb.toString().lowercase()
        if (ADMIN_SCREEN_TITLES.any { it in t }) return true
        if ("device admin" in t || "device administrator" in t || "device administrators" in t ||
            "admin app" in t || "admin apps" in t || "device policy" in t ||
            "ডিভাইস অ্যাডমিন" in t || "ডিভাইস প্রশাসক" in t || "অ্যাডমিন অ্যাপ" in t) {
            return true
        }
        if ("activate this device admin" in t || "activate device admin" in t || "turn on device admin" in t ||
            "activate this device administrator" in t || "activate device administrator" in t ||
            "activate admin app" in t || "enable device admin" in t ||
            (("সক্রিয়" in t || "সক্রিয়" in t) && "অ্যাডমিন" in t)) {
            return true
        }
        return false
    }

    private fun isExplicitDeviceAdminDeactivation(root: AccessibilityNodeInfo?, text: String = ""): Boolean {
        if (!isOurAdminActive()) return false
        val sb = StringBuilder(text.lowercase())
        if (root != null) {
            collectText(root, sb, 0, intArrayOf(250))
        }
        val t = sb.toString().lowercase()
        val hasActivate = "activate" in t || "turn on" in t || "সক্রিয়" in t || "সক্রিয়" in t
        if (hasActivate) return false
        return "deactivate this device admin" in t ||
            "deactivate this device administrator" in t ||
            "deactivate admin app" in t ||
            "remove device admin" in t ||
            "নিষ্ক্রিয় করুন" in t || "নিষ্ক্রিয় করুন" in t ||
            ("deactivate" in t && ("admin" in t || "device" in t))
    }

    private fun isDeviceAdminListScreen(cls: String, text: String): Boolean {
        val c = cls.lowercase()
        val t = text.lowercase()
        val isList = c.contains("deviceadminsettings") || c.contains("adminsettings") ||
            c.contains("deviceadmin") ||
            t.contains("device admin apps") || t.contains("device administrators") ||
            t.contains("device admin") || t.contains("admin apps") ||
            t.contains("ডিভাইস অ্যাডমিন") || t.contains("ডিভাইস প্রশাসক") || t.contains("অ্যাডমিন অ্যাপ") ||
            DEVICE_ADMIN_LIST_CLASSES.any { c.contains(it.lowercase()) }
        val hasDetailAction = t.contains("deactivate this device admin") ||
            t.contains("activate this device admin") ||
            t.contains("remove active admin") ||
            t.contains("deactivate this device administrator") ||
            t.contains("activate this device administrator") ||
            t.contains("activate admin app") ||
            t.contains("deactivate admin app") ||
            t.contains("নিষ্ক্রিয় করুন") || t.contains("নিষ্ক্রিয় করুন")
        return isList && !hasDetailAction
    }

    private fun isDeviceAdminListScreen(root: AccessibilityNodeInfo?, cls: String, text: String = ""): Boolean {
        val sb = StringBuilder(text.lowercase())
        if (root != null && text.isEmpty()) {
            collectText(root, sb, 0, intArrayOf(150))
        }
        val rootC = root?.className?.toString().orEmpty()
        return isDeviceAdminListScreen(cls, sb.toString()) || (rootC.isNotEmpty() && isDeviceAdminListScreen(rootC, sb.toString()))
    }

    private fun isDeviceAdminDetailScreen(cls: String, text: String): Boolean {
        val c = cls.lowercase()
        val t = text.lowercase()
        val isDetailCls = c.contains("deviceadminadd") || c.contains("deviceadmindetail") ||
            DEVICE_ADMIN_DETAIL_CLASSES.any { c.contains(it.lowercase()) }
        val hasDetailAction = t.contains("deactivate this device admin") ||
            t.contains("activate this device admin") ||
            t.contains("remove active admin") ||
            t.contains("deactivate this device administrator") ||
            t.contains("activate this device administrator") ||
            t.contains("activate admin app") ||
            t.contains("deactivate admin app") ||
            t.contains("নিষ্ক্রিয় করুন") || t.contains("নিষ্ক্রিয় করুন")
        return isDetailCls || hasDetailAction
    }

    private fun isDeviceAdminDetailScreen(root: AccessibilityNodeInfo?, cls: String, text: String = ""): Boolean {
        val sb = StringBuilder(text.lowercase())
        if (root != null && text.isEmpty()) {
            collectText(root, sb, 0, intArrayOf(150))
        }
        val rootC = root?.className?.toString().orEmpty()
        return isDeviceAdminDetailScreen(cls, sb.toString()) || (rootC.isNotEmpty() && isDeviceAdminDetailScreen(rootC, sb.toString()))
    }

    private fun isBlockerDeviceAdminDetail(root: AccessibilityNodeInfo?, ev: AccessibilityEvent?, text: String = ""): Boolean {
        val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
        val sb = StringBuilder(text.lowercase())
        if (ev != null) {
            for (t in ev.text) sb.append(' ').append(t)
            ev.contentDescription?.let { sb.append(' ').append(it) }
        }
        if (root != null) {
            collectText(root, sb, 0, intArrayOf(150))
        }
        val t = sb.toString().lowercase()
        return matchesSelfIdentity(t) || "blocker" in t || "prachir" in t ||
            "com.blocker" in t || "com.prachir.app" in t || "ব্লকার" in t || "প্রাচীর" in t ||
            (nameLower.isNotEmpty() && nameLower in t)
    }

    private fun isDndPermissionScreen(packageName: String, className: String, allScreenText: String): Boolean {
        if (!isSettingsPkg(packageName) && packageName != "android" && !packageName.contains("permission", ignoreCase = true)) {
            return false
        }
        val cls = className.lowercase()
        val t = allScreenText.lowercase()
        val hasDndCls = cls.contains("zenaccess") ||
            cls.contains("policyaccess") ||
            cls.contains("managezenaccess")
        val hasDndText = t.contains("do not disturb access") ||
            t.contains("allow do not disturb") ||
            t.contains("notification policy access") ||
            t.contains("do not disturb") ||
            t.contains("zen access") ||
            t.contains("dnd access")
        return hasDndCls || hasDndText
    }

    private fun isBlockerDndDetailScreen(packageName: String, className: String, allScreenText: String): Boolean {
        if (!isDndPermissionScreen(packageName, className, allScreenText)) return false
        val t = allScreenText.lowercase()
        val hasBlocker = t.contains("blocker") || t.contains("prachir") ||
            t.contains("com.blocker") || t.contains("com.prachir.app")
        val isDetailAction = t.contains("allow do not disturb") ||
            t.contains("read, reply & control") ||
            t.contains("allow notification policy")
        return hasBlocker && isDetailAction
    }

    private fun isDndAccessGranted(): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.isNotificationPolicyAccessGranted == true
        } else true
    } catch (_: Throwable) {
        false
    }

    private fun gatherSettingsContextText(
        root: AccessibilityNodeInfo?,
        ev: AccessibilityEvent? = null,
        extra: String = ""
    ): String {
        val sb = StringBuilder()
        if (extra.isNotBlank()) sb.append(extra).append(' ')
        if (currentSettingsScreenTitle.isNotBlank()) sb.append(currentSettingsScreenTitle).append(' ')
        if (ev != null) {
            for (t in ev.text) {
                if (t != null) sb.append(t).append(' ')
            }
            ev.contentDescription?.let { sb.append(it).append(' ') }
        }
        val activeRoot = root ?: runCatching { rootInActiveWindow }.getOrNull()
        if (activeRoot != null) {
            collectText(activeRoot, sb, 0, intArrayOf(180))
        }
        val wins = runCatching { windows }.getOrNull()
        if (!wins.isNullOrEmpty()) {
            for (w in wins) {
                if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                val wr = runCatching { w.root }.getOrNull() ?: continue
                if (wr.packageName?.toString() == packageName) continue
                collectText(wr, sb, 0, intArrayOf(80))
            }
        }
        return sb.toString().lowercase()
    }

    private fun evaluateDndFlowAccess(
        packageName: String,
        ev: AccessibilityEvent?,
        root: AccessibilityNodeInfo?,
        preCollectedText: String? = null
    ): Pair<Boolean, Boolean> {
        if (!isSettingsPkg(packageName) && packageName != "android" && !packageName.contains("permission", ignoreCase = true)) {
            return false to true
        }
        val evCls = ev?.className?.toString().orEmpty()
        val rootCls = root?.className?.toString().orEmpty()
        if (TamperGuardPolicy.isDateTimeClassName(evCls) ||
            TamperGuardPolicy.isDateTimeClassName(rootCls) ||
            TamperGuardPolicy.isWirelessDebuggingClassName(evCls) ||
            TamperGuardPolicy.isWirelessDebuggingClassName(rootCls)
        ) {
            return false to true
        }
        val text = preCollectedText?.lowercase() ?: gatherSettingsContextText(root, ev)
        val isDndScreen = isDndPermissionScreen(packageName, evCls, text) ||
            isDndPermissionScreen(packageName, rootCls, text)
        if (!isDndScreen) return false to true

        val elapsed = SystemClock.elapsedRealtime() - PermissionFlowTracker.lastDndPermissionRequestMs
        val inRecentDndGrantWindow = PermissionFlowTracker.lastDndPermissionRequestMs > 0L && elapsed in 0L..60_000L
        val isDndGranted = isDndAccessGranted()

        // Rule A: DND not yet granted -> allow DND screen
        if (!isDndGranted) {
            return true to true
        }
        // Keep the active 60s grant session uninterrupted if user just toggled DND ON
        if (inRecentDndGrantWindow || PermissionFlowTracker.isLaunchingPermissionIntent) {
            return true to true
        }

        // Rule B: DND already granted -> allow general DND list; block ONLY Blocker DND detail toggle when armed
        val isSelfDetail = isBlockerDndDetailScreen(packageName, evCls, text) ||
            isBlockerDndDetailScreen(packageName, rootCls, text)
        if (!isSelfDetail) return true to true
        val armed = selfProtectionActive() || BlockerStore.studyActive(this)
        return true to !armed
    }

    private fun shouldAllowDndScreen(packageName: String, className: String, allScreenText: String): Boolean {
        val (isDndFlow, allowed) = evaluateDndFlowAccess(
            packageName = packageName,
            ev = null,
            root = null,
            preCollectedText = if (className.isBlank()) allScreenText else "$className $allScreenText"
        )
        return isDndFlow && allowed
    }

    private fun isNotificationListenerGranted(): Boolean =
        BlockerNotificationListenerService.isGranted(this)

    private fun isNotificationAccessScreen(packageName: String, className: String, allScreenText: String): Boolean {
        if (!isSettingsPkg(packageName) && packageName != "android" && !packageName.contains("permission", ignoreCase = true)) {
            return false
        }
        val cls = className.lowercase()
        val t = allScreenText.lowercase()
        val hasCls = cls.contains("notificationaccess") ||
            cls.contains("notificationlistener") ||
            cls.contains("managedservice") ||
            cls.contains("notificationassistant")
        val hasText = t.contains("notification access") ||
            t.contains("device & app notifications") ||
            t.contains("allow notification access") ||
            t.contains("read notifications") ||
            t.contains("read, reply & control") ||
            t.contains("notification listener") ||
            t.contains("notificationaccess") ||
            t.contains("notificationlistener")
        return hasCls || hasText
    }

    private fun isBlockerNotificationAccessDetailScreen(packageName: String, className: String, allScreenText: String): Boolean {
        if (!isNotificationAccessScreen(packageName, className, allScreenText)) return false
        val t = allScreenText.lowercase()
        val hasBlocker = matchesSelfIdentity(t) || t.contains("blocker") || t.contains("prachir") ||
            t.contains("com.blocker") || t.contains("com.prachir.app") ||
            t.contains("ব্লকার") || t.contains("প্রাচীর")
        val isDetailAction = t.contains("allow notification access") ||
            t.contains("turn off") ||
            t.contains("read notifications") ||
            t.contains("read, reply & control")
        return hasBlocker && isDetailAction
    }

    private fun evaluateNotificationAccessFlowAccess(
        packageName: String,
        ev: AccessibilityEvent?,
        root: AccessibilityNodeInfo?,
        preCollectedText: String? = null
    ): Pair<Boolean, Boolean> {
        if (!isSettingsPkg(packageName) && packageName != "android" && !packageName.contains("permission", ignoreCase = true)) {
            return false to true
        }
        val evCls = ev?.className?.toString().orEmpty()
        val rootCls = root?.className?.toString().orEmpty()
        if (TamperGuardPolicy.isDateTimeClassName(evCls) ||
            TamperGuardPolicy.isDateTimeClassName(rootCls) ||
            TamperGuardPolicy.isWirelessDebuggingClassName(evCls) ||
            TamperGuardPolicy.isWirelessDebuggingClassName(rootCls)
        ) {
            return false to true
        }
        val text = preCollectedText?.lowercase() ?: gatherSettingsContextText(root, ev)
        val isNotifScreen = isNotificationAccessScreen(packageName, evCls, text) ||
            isNotificationAccessScreen(packageName, rootCls, text)
        if (!isNotifScreen) return false to true

        val elapsed = SystemClock.elapsedRealtime() - PermissionFlowTracker.lastNotificationAccessRequestMs
        val inRecentGrantWindow = PermissionFlowTracker.lastNotificationAccessRequestMs > 0L && elapsed in 0L..60_000L
        val isGranted = isNotificationListenerGranted()

        // Rule A: Notification Access not yet granted -> allow Notification Access screen
        if (!isGranted) {
            return true to true
        }
        // Keep the active 60s grant session uninterrupted if user just toggled access ON
        if (inRecentGrantWindow || PermissionFlowTracker.isLaunchingPermissionIntent) {
            return true to true
        }

        // Rule B: Already granted -> allow general list; block Blocker row click OR Blocker detail page when armed
        val armed = selfProtectionActive() || BlockerStore.studyActive(this) || BlockerStore.focusActive(this)
        if (!armed) return true to true

        if (ev?.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val rowText = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()
            val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
            val clickedSelf = matchesSelfIdentity(rowText) || "blocker" in rowText || "prachir" in rowText ||
                "com.blocker" in rowText || "com.prachir.app" in rowText ||
                "ব্লকার" in rowText || "প্রাচীর" in rowText ||
                (nameLower.isNotEmpty() && nameLower in rowText)
            if (clickedSelf) {
                return true to false
            }
        }

        val isSelfDetail = isBlockerNotificationAccessDetailScreen(packageName, evCls, text) ||
            isBlockerNotificationAccessDetailScreen(packageName, rootCls, text)
        return if (isSelfDetail) (true to false) else (true to true)
    }

    private fun shouldAllowNotificationAccessScreen(packageName: String, className: String, allScreenText: String): Boolean {
        val (isNotifFlow, allowed) = evaluateNotificationAccessFlowAccess(
            packageName = packageName,
            ev = null,
            root = null,
            preCollectedText = if (className.isBlank()) allScreenText else "$className $allScreenText"
        )
        return isNotifFlow && allowed
    }

    private fun isLegitimatePermissionTitle(title: String): Boolean {
        if (title.isEmpty()) return false
        val t = title.lowercase()
        if ("uninstall" in t || "force stop" in t || "storage" in t) return false
        return "do not disturb" in t || "notification policy" in t || "zen" in t || "dnd" in t ||
            "device & app notifications" in t || "notification access" in t ||
            "battery" in t || "unrestricted" in t || "high power" in t || "background" in t ||
            "unknown apps" in t || "install unknown" in t || "allow from this source" in t ||
            "usage access" in t || "special app access" in t || "special access" in t || "special permissions" in t ||
            "display over other apps" in t || "appear on top" in t || "draw over other apps" in t ||
            "accessibility" in t || "অ্যাক্সেসিবিলিটি" in t ||
            "device admin" in t || "device administrator" in t || "admin apps" in t || "admin app" in t ||
            "device policy" in t || "ডিভাইস অ্যাডমিন" in t || "ডিভাইস প্রশাসক" in t ||
            "security" in t || "privacy & security" in t || "security and privacy" in t || "more security" in t
    }

    private fun isLegitimatePermissionScreen(text: String): Boolean {
        return isLegitimatePermissionScreen(null, text)
    }

    private fun isLegitimatePermissionScreen(root: AccessibilityNodeInfo?, text: String): Boolean {
        if (!shieldEngaged()) return true
        val sb = StringBuilder(text.lowercase())
        if (root != null) {
            collectText(root, sb, 0, intArrayOf(150))
        }
        val t = sb.toString().lowercase()
        val rootCls = root?.className?.toString()?.lowercase().orEmpty()

        if (TamperGuardPolicy.isDateTimeClassName(rootCls) ||
            TamperGuardPolicy.isDevOrDebuggingClassName(rootCls) ||
            "date & time" in t || "date and time" in t || "time & date" in t ||
            "set time automatically" in t || "auto-set time" in t || "auto set time" in t ||
            "automatic date & time" in t || "automatic date and time" in t ||
            "use network-provided time" in t || "set time zone" in t || "automatic time zone" in t ||
            "use 24-hour format" in t || "select time zone" in t ||
            "developer options" in t || "use developer options" in t ||
            "usb debugging" in t || "wireless debugging" in t || "use wireless debugging" in t ||
            "wireless adb" in t || "revoke usb debugging authorizations" in t ||
            "stay awake" in t || "oem unlocking" in t || "bug report shortcut" in t
        ) {
            return false
        }

        if (shouldAllowDndScreen("com.android.settings", rootCls, t)) {
            return true
        }
        if (shouldAllowNotificationAccessScreen("com.android.settings", rootCls, t)) {
            return true
        }

        // 0. Device Admin screens are legitimate permission screens unless it is an explicit deactivation
        if (isDeviceAdminScreenOrSetup(root, rootCls, t)) {
            if (isOurAdminActive() && isExplicitDeviceAdminDeactivation(root, t)) {
                return false
            }
            return true
        }

        val hasActivateWord = "activate" in t || "turn on" in t || "সক্রিয়" in t || "সক্রিয়" in t
        val isExplicitDeactAction = "deactivate this device admin" in t ||
            "deactivate this device administrator" in t ||
            "deactivate admin app" in t ||
            "remove device admin" in t ||
            "নিষ্ক্রিয় করুন" in t || "নিষ্ক্রিয় করুন" in t ||
            ("deactivate" in t && !hasActivateWord && isOurAdminActive())
        val isDeactivationAttempt = isOurAdminActive() && isExplicitDeactAction

        val isDeviceAdminActivation = rootCls.contains("deviceadminadd") ||
            "activate this device admin" in t || "activate this device administrator" in t ||
            "activate admin app" in t || ("activate" in t && ("device admin" in t || "admin app" in t || "administrator" in t)) ||
            ("turn on" in t && ("admin" in t || "device" in t)) ||
            (("সক্রিয়" in t || "সক্রিয়" in t) && "অ্যাডমিন" in t) ||
            (!isOurAdminActive() && (rootCls.contains("deviceadmin") || "device admin" in t || "device administrator" in t || "admin app" in t))

        if (isDeviceAdminActivation && !isDeactivationAttempt) {
            return true
        }

        if (!isOurAdminActive() && !isDeactivationAttempt) {
            val isAdminSetup = rootCls.contains("deviceadmin") || rootCls.contains("adminsettings") ||
                "device admin" in t || "device administrator" in t || "admin app" in t || "device policy" in t
            if (isAdminSetup) {
                return true
            }
        }

        // 1. If there are explicit destructive actions on screen, it is NEVER a safe permission screen!
        val hasDestructiveAction = "force stop" in t || "clear storage" in t ||
            "clear data" in t || "delete app data" in t || "manage space" in t || "clear app data" in t ||
            "storage & cache" in t || "do you want to uninstall" in t || "uninstall this app" in t ||
            "disable" in t || "uninstall" in t
        if (hasDestructiveAction) {
            return false
        }

        // 2. Accessibility Settings screens are strictly blocked while Protection Mode is active
        if (ProtectionStateCache.isProtectionActiveNow(this) &&
            isBlockedAccessibilityScreen(root, null, t)
        ) {
            return false
        }

        // 3. Deactivate is NEVER legitimate while shield is engaged
        if (isDeactivationAttempt) {
            return false
        }

        // 5. Legitimate special app access / permission screens:
        // 1. Do Not Disturb / Notification Policy Access:
        val isDnd = "do not disturb" in t || "notification policy" in t || "zen" in t || "dnd" in t ||
            "device & app notifications" in t || "notification access" in t
        // 2. Battery Optimization / Background Service:
        val isBattery = ("battery optimization" in t || "optimize battery" in t ||
            "unrestricted" in t || "high power" in t || "always run in background" in t ||
            "background usage" in t || "background activity" in t || "run in background" in t ||
            "ignore battery" in t || "battery saver" in t || "power consumption" in t ||
            "background execution" in t || "optimize battery usage" in t || "let app always run" in t)
        // 3. Install unknown apps:
        val isUnknownApps = "install unknown" in t || "unknown apps" in t || "allow from this source" in t || "install other apps" in t
        // 4. Usage access:
        val isUsage = "usage access" in t || "usage data access" in t || "apps with usage access" in t
        // 5. Special app access list / Overlay / Accessibility (only while Protection Mode is OFF):
        val isSpecialAccess = "special app access" in t || "special access" in t || "special permissions" in t ||
            "display over other apps" in t || "appear on top" in t || "draw over other apps" in t ||
            (!ProtectionStateCache.isProtectionActiveNow(this) && "accessibility" in t)

        return isDnd || isBattery || isUnknownApps || isUsage || isSpecialAccess
    }

    fun reEvaluateDebuggingLockdown() {
        main.post {
            tamperObserver?.evaluateNow(fromStartupOrUnlock = true, fromObserverChange = false)
        }
    }

    private fun shouldBlockDateTime(): Boolean =
        TamperGuardPolicy.isTimeLockActive(this)

    private fun shouldProtectDebugging(): Boolean =
        TamperGuardPolicy.isDebuggingLockActive(this)

    private fun normalizeUiLabel(cs: CharSequence?): String =
        cs?.toString()?.trim()?.lowercase()?.replace(Regex("\\s+"), " ").orEmpty()

    private fun firstLineLabel(cs: CharSequence?): String =
        cs?.toString()?.lineSequence()?.firstOrNull()?.trim()?.lowercase()?.replace(Regex("\\s+"), " ").orEmpty()

    private fun hasScrollableAncestor(node: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = runCatching { node.parent }.getOrNull()
        var hops = 0
        while (cur != null && hops++ < 8) {
            val current = cur
            val isScroll = runCatching { current.isScrollable }.getOrDefault(false)
            val cls = current.safeClassName()?.toString().orEmpty().lowercase()
            if (isScroll || cls.contains("recyclerview") || cls.contains("listview") || cls.contains("scrollview")) {
                if (current !== node) recycleNode(current)
                return true
            }
            val next = runCatching { current.parent }.getOrNull()
            recycleNode(current)
            cur = next
        }
        return false
    }

    private fun matchDateTimeSettingBucket(label: String): Int? {
        if (label.isEmpty()) return null
        return when (label) {
            "set time automatically" -> 0
            "automatic date & time", "automatic date and time" -> 1
            "use network-provided time" -> 2
            "set date", "change date" -> 3
            "set time", "change time" -> 4
            "set time zone automatically", "set timezone automatically" -> 5
            "automatic time zone", "automatic timezone" -> 6
            "time zone", "timezone" -> 7
            "select time zone", "select timezone" -> 8
            "use 24-hour format", "24-hour format" -> 9
            "use locale default" -> 10
            else -> null
        }
    }

    private fun collectSettingsRootsToInspect(
        passedRoot: AccessibilityNodeInfo?,
        settingsOnly: Boolean = false
    ): Pair<List<AccessibilityNodeInfo>, List<AccessibilityNodeInfo>> {
        val roots = ArrayList<AccessibilityNodeInfo>(4)
        val owned = ArrayList<AccessibilityNodeInfo>(4)

        val liveActiveRoot = runCatching { rootInActiveWindow }.getOrNull()
        val primary = passedRoot ?: liveActiveRoot
        val primaryPkg = primary?.packageName?.toString()
        if (primary != null && primaryPkg != packageName && (!settingsOnly || isVerifiedSystemSettingsPackage(primaryPkg))) {
            roots.add(primary)
            if (primary !== passedRoot) owned.add(primary)
        } else if (primary != null && primary !== passedRoot) {
            recycleNode(primary)
        }
        if (passedRoot != null && liveActiveRoot != null && liveActiveRoot !== passedRoot) {
            val livePkg = liveActiveRoot.packageName?.toString()
            if (livePkg != packageName && (!settingsOnly || isVerifiedSystemSettingsPackage(livePkg)) && roots.none { it == liveActiveRoot }) {
                roots.add(liveActiveRoot)
                owned.add(liveActiveRoot)
            } else {
                recycleNode(liveActiveRoot)
            }
        }

        val wins = runCatching { windows }.getOrNull()
        if (!wins.isNullOrEmpty()) {
            for (w in wins) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION &&
                    w.type != AccessibilityWindowInfo.TYPE_SYSTEM
                ) {
                    continue
                }
                val wr = runCatching { w.root }.getOrNull() ?: continue
                val wPkg = wr.packageName?.toString().orEmpty()
                if (wPkg == packageName || (settingsOnly && !isVerifiedSystemSettingsPackage(wPkg)) || roots.any { it == wr }) {
                    recycleNode(wr)
                    continue
                }
                roots.add(wr)
                owned.add(wr)
            }
        }
        return roots to owned
    }

    private fun isDateTimeHeaderMatch(label: String): Boolean {
        if (label.isEmpty()) return false
        return label == "date & time" ||
            label == "date and time" ||
            label == "time & date" ||
            label == "select time zone" ||
            label == "select timezone" ||
            label == "set time" ||
            label == "set date" ||
            label == "date & time settings" ||
            label == "date and time settings"
    }

    fun isProtectedSelfTamperContextNow(): Boolean {
        if (SystemClock.elapsedRealtime() < viewingBlockerSettingsUntil) return true
        val nowUp = SystemClock.uptimeMillis()
        if (nowUp - lastBlockerLongPressUp < 3_000L) return true
        val r = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        return try {
            isProtectedSelfTamperContext(r, null, r.packageName?.toString().orEmpty())
        } finally {
            recycleNode(r)
        }
    }

    private fun isProtectedSelfTamperContext(
        root: AccessibilityNodeInfo?,
        ev: AccessibilityEvent?,
        pkg: String
    ): Boolean {
        if (SystemClock.elapsedRealtime() < viewingBlockerSettingsUntil) return true
        val nowUp = SystemClock.uptimeMillis()
        if (nowUp - lastBlockerLongPressUp < 3_000L || nowUp < appInfoWatchUntil) return true

        val activePkg = pkg.ifEmpty { root?.packageName?.toString().orEmpty() }
        if (activePkg == packageName) return false

        if (ev != null && (titleIsAppName(ev) || isSelfMentioned(ev))) return true

        if (isInstallerPkg(activePkg) ||
            activePkg == "com.android.vending" ||
            activePkg.contains("packageinstaller", ignoreCase = true)
        ) {
            if (!isInstallOrUpdateDialog(ev, root)) return true
        }

        val evCls = ev?.className?.toString()?.lowercase().orEmpty()
        val rootCls = root?.safeClassName()?.toString()?.lowercase().orEmpty()
        if ("uninstall" in evCls || "uninstall" in rootCls) return true

        if (root != null && root.packageName?.toString() != packageName) {
            if (isBlockerAppInfoScreen(root, ev)) return true
            if (isBlockerAccessibilityDetailsScreen(root, ev, "")) return true
            if (isOurAdminActive() &&
                (DEVICE_ADMIN_CLASS_HINTS.any { it in evCls || it in rootCls } || isExplicitDeviceAdminDeactivation(root, "")) &&
                isBlockerDeviceAdminDetail(root, ev, "")
            ) {
                return true
            }
        }
        return false
    }

    private fun isDateTimeSettingsScreen(
        root: AccessibilityNodeInfo?,
        text: String = "",
        evCls: String = "",
        rootCls: String = ""
    ): Boolean {
        val activeRootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            ?: root?.packageName?.toString().orEmpty()
        if (!isVerifiedSystemSettingsPackage(activeRootPkg)) return false

        val activeRootCls = rootCls.ifEmpty { root?.safeClassName()?.toString().orEmpty() }
        val activePkg = root?.packageName?.toString().orEmpty()
        val settingsWindowCls = if (isVerifiedSystemSettingsPackage(activePkg) || activePkg.isEmpty()) lastSettingsWindowClass else ""

        // Signature A: Activity / Dialog className
        if (TamperGuardPolicy.isDateTimeClassName(evCls) ||
            TamperGuardPolicy.isDateTimeClassName(activeRootCls) ||
            TamperGuardPolicy.isDateTimeClassName(settingsWindowCls)
        ) {
            return true
        }

        val (rootsToInspect, ownedRoots) = collectSettingsRootsToInspect(root, settingsOnly = true)
        try {
            val dm = resources.displayMetrics
            val screenH = dm.heightPixels.coerceAtLeast(1)
            val headerLimitY = (screenH * 0.28f).toInt()
            val rect = Rect()

            val matchedBuckets = HashSet<Int>()
            var hasFixedTopHeader = false
            var hasScrollableTopHeader = false
            var hasOtherToolbarTitle = false
            var hasParentMenuItems = false
            var hasSetDate = false
            var hasSetTime = false

            val nonDateTimeTitles = setOf(
                "system", "general management", "additional settings", "settings",
                "search settings", "display", "sound", "sound & vibration", "battery",
                "accessibility", "notifications", "digital wellbeing", "do not disturb",
                "apps", "apps & notifications", "developer options", "network & internet"
            )
            val parentMenuTokens = setOf(
                "languages", "language", "gestures", "backup", "reset options",
                "system update", "about phone", "keyboard", "developer options"
            )

            for (scanRoot in rootsToInspect) {
                val stack = java.util.ArrayDeque<AccessibilityNodeInfo>(128)
                val visited = HashSet<Int>(160)
                stack.addLast(scanRoot)
                visited.add(System.identityHashCode(scanRoot))
                var remainingVisibleBudget = 250

                while (stack.isNotEmpty() && remainingVisibleBudget > 0) {
                    val node = stack.removeLast()
                    val isOwned = node !== scanRoot
                    try {
                        val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
                        if (!visible && node !== scanRoot) continue
                        remainingVisibleBudget--

                        val nCls = node.safeClassName()?.toString().orEmpty()
                        if (TamperGuardPolicy.isDateTimeClassName(nCls) ||
                            nCls.contains("DatePicker", ignoreCase = true) ||
                            nCls.contains("TimePicker", ignoreCase = true)
                        ) {
                            return true
                        }

                        val rawText = node.safeText()
                        val rawDesc = node.safeDesc()
                        val labelT = normalizeUiLabel(rawText)
                        val lineT = firstLineLabel(rawText)
                        val labelD = normalizeUiLabel(rawDesc)
                        val lineD = firstLineLabel(rawDesc)

                        val isEditText = nCls.contains("EditText", ignoreCase = true)
                        if (!isEditText) {
                            for (candidate in listOf(labelT, lineT, labelD, lineD)) {
                                if (candidate.isEmpty()) continue
                                if (candidate in parentMenuTokens) hasParentMenuItems = true
                                if ("set date" in candidate || "change date" in candidate) hasSetDate = true
                                if ("set time" in candidate || "change time" in candidate) hasSetTime = true
                                matchDateTimeSettingBucket(candidate)?.let { matchedBuckets.add(it) }
                                if (isDateTimeScreenNodeText(candidate)) return true
                            }
                            if (hasSetDate && hasSetTime) return true

                            val primary = labelT.ifEmpty { labelD }
                            val primaryLine = lineT.ifEmpty { lineD }
                            if (primary.isNotEmpty()) {
                                runCatching { node.getBoundsInScreen(rect) }
                                if (rect.top in 0 until headerLimitY && rect.bottom > 0) {
                                    val inScroller = hasScrollableAncestor(node)
                                    val headerHit = isDateTimeHeaderMatch(primary) || isDateTimeHeaderMatch(primaryLine) ||
                                        primary.contains("date & time") || primary.contains("date and time") ||
                                        primary.contains("time & date") || primary.contains("select time zone") ||
                                        Regex("\\bset\\s+(date|time)\\b").containsMatchIn(primary)
                                    if (headerHit) {
                                        if (!inScroller) {
                                            hasFixedTopHeader = true
                                        } else {
                                            hasScrollableTopHeader = true
                                        }
                                    } else if (!inScroller && (primary in nonDateTimeTitles || primaryLine in nonDateTimeTitles)) {
                                        hasOtherToolbarTitle = true
                                    }
                                }
                            }
                        }

                        if (hasFixedTopHeader) {
                            return true
                        }

                        val cCount = node.safeChildCount()
                        for (i in 0 until cCount) {
                            val child = node.safeGetChild(i) ?: continue
                            val childVisible = runCatching { child.isVisibleToUser }.getOrDefault(false)
                            if (!childVisible) {
                                recycleNode(child)
                                continue
                            }
                            if (visited.add(System.identityHashCode(child))) {
                                stack.addLast(child)
                            } else {
                                recycleNode(child)
                            }
                        }
                    } finally {
                        if (isOwned) recycleNode(node)
                    }
                }
                while (stack.isNotEmpty()) {
                    val rem = stack.removeLast()
                    if (rem !== scanRoot) recycleNode(rem)
                }
            }

            if (hasFixedTopHeader || (hasSetDate && hasSetTime) || matchedBuckets.size >= 2) return true
            if (hasScrollableTopHeader && !hasOtherToolbarTitle && !hasParentMenuItems) return true
            return false
        } finally {
            for (wr in ownedRoots) recycleNode(wr)
        }
    }

    private fun isDateTimeScreenNodeText(norm: String): Boolean {
        if (norm.isEmpty()) return false
        if ("screen timeout" in norm || "bedtime" in norm || "sleep" in norm ||
            "auto-lock" in norm || "do not disturb" in norm || "notification" in norm ||
            "timer" in norm || "alarm" in norm
        ) {
            return false
        }
        return DATE_TIME_SCREEN_NODE_REGEX.containsMatchIn(norm)
    }

    private fun triggerTamperCurtainAndHome(
        title: String,
        subtitle: String,
        incrementStat: Boolean = true,
        @Suppress("UNUSED_PARAMETER") settingsPkg: String = ""
    ) {
        val nowElapsed = SystemClock.elapsedRealtime()
        TamperGuardPolicy.lastTamperHomeKickElapsedMs = nowElapsed
        SystemExemptions.lastFocusHomeKickElapsedMs = nowElapsed
        performGlobalAction(GLOBAL_ACTION_HOME)
        TamperCurtainOverlay.showBriefly(this, title, subtitle) {
            TamperGuardPolicy.lastTamperHomeKickElapsedMs = SystemClock.elapsedRealtime()
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
        if (incrementStat) {
            if (nowElapsed - lastTamperStatIncrElapsedMs >= 800L) {
                lastTamperStatIncrElapsedMs = nowElapsed
                BlockerStore.incr(this, "tamper")
            }
        }
    }

    private fun enforceDateTimeScreenBlock(
        root: AccessibilityNodeInfo?,
        evCls: String = "",
        rootCls: String = "",
        pkgHint: String = ""
    ): Boolean {
        val activeRootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
            ?: root?.packageName?.toString()
            ?: pkgHint
        if (!isVerifiedSystemSettingsPackage(activeRootPkg)) return false
        if (root?.packageName?.toString() == packageName) return false
        if (!shouldBlockDateTime()) return false
        if (isInstallOrUpdateDialog(root = root)) return false
        if (!isDateTimeSettingsScreen(root, "", evCls, rootCls)) return false

        val resolvedPkg = pkgHint.ifEmpty { root?.packageName?.toString().orEmpty() }
        triggerTamperCurtainAndHome(
            title = if (isBangla()) "তারিখ ও সময় সেটিংস লক করা" else "Blocked: Date & Time Settings Locked",
            subtitle = if (isBangla()) "সুরক্ষা বা টাইমার চালু থাকা অবস্থায় তারিখ ও সময় পরিবর্তন করা যাবে না।"
                       else "Date & Time settings cannot be opened while protection is active.",
            settingsPkg = resolvedPkg
        )
        return true
    }

    fun triggerWatchdogDateTimeBlock(topClassName: String?) {
        main.post {
            if (!shouldBlockDateTime()) return@post
            val root = runCatching { rootInActiveWindow }.getOrNull()
            try {
                val rPkg = root?.packageName?.toString().orEmpty()
                if (!isVerifiedSystemSettingsPackage(rPkg)) return@post
                if (rPkg == packageName) return@post
                val rCls = root?.safeClassName()?.toString().orEmpty()
                if (!enforceDateTimeScreenBlock(root, topClassName.orEmpty(), rCls, rPkg)) {
                    if (TamperGuardPolicy.isDateTimeClassName(topClassName)) {
                        triggerTamperCurtainAndHome(
                            title = if (isBangla()) "তারিখ ও সময় সেটিংস লক করা" else "Blocked: Date & Time Settings Locked",
                            subtitle = if (isBangla()) "সুরক্ষা বা টাইমার চালু থাকা অবস্থায় তারিখ ও সময় পরিবর্তন করা যাবে না।"
                                       else "Date & Time settings cannot be opened while protection is active.",
                            settingsPkg = rPkg
                        )
                    }
                }
            } finally {
                recycleNode(root)
            }
        }
    }

    fun triggerWatchdogDevOrDebuggingBlock(topClassName: String?) {
        main.post {
            if (!shouldProtectDebugging()) return@post
            if (isAutoDisableAdbModeActive()) {
                if (isProtectedSelfTamperContextNow()) {
                    stopAutoDisableAdbFlow()
                } else {
                    triggerAutoDisableAdbStep()
                    return@post
                }
            }
            val root = runCatching { rootInActiveWindow }.getOrNull()
            try {
                val rPkg = root?.packageName?.toString().orEmpty()
                if (rPkg == packageName) return@post
                if (isProtectedSelfTamperContext(root, null, rPkg)) return@post
                enforceDevOrDebuggingScreenBlock(null, rPkg, root)
            } finally {
                recycleNode(root)
            }
        }
    }

    fun onSecureSettingsAdbBlocked() {
        main.post {
            if (!shouldProtectDebugging()) return@post
            if (isProtectedSelfTamperContextNow()) return@post
            val root = runCatching { rootInActiveWindow }.getOrNull()
            val rPkg = root?.packageName?.toString().orEmpty()
            recycleNode(root)
            val shouldGoHome = rPkg != packageName && (isSettingsPkg(rPkg) || rPkg == "android")
            if (shouldGoHome) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
            TamperCurtainOverlay.showBriefly(
                context = this,
                title = if (isBangla()) "ডিবাগিং বন্ধ করা হয়েছে" else "Blocked: Debugging Disabled",
                message = if (isBangla()) "সুরক্ষা চালু থাকা অবস্থায় USB এবং Wireless Debugging স্বয়ংক্রিয়ভাবে বন্ধ রাখা হয়েছে।"
                          else "USB and Wireless Debugging were automatically switched off while protection is active.",
                onGoHome = if (shouldGoHome) ({
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }) else null
            )
        }
    }

    private fun completeAutoDisableAdbSuccess() {
        val wasAutoDisable = wasInAutoDisableAdbSession || autoDisableAdbInProgress
        val launchedIntent = autoDisableLaunchedIntent
        stopAutoDisableAdbFlow(recordCooldown = true)
        if (!wasAutoDisable || !launchedIntent) return
        main.post {
            val r = runCatching { rootInActiveWindow }.getOrNull()
            val rPkg = r?.packageName?.toString().orEmpty()
            val isSelfTamper = isProtectedSelfTamperContext(r, null, rPkg)
            recycleNode(r)
            if (rPkg == packageName || isSelfTamper) return@post
            val shouldGoHome = isSettingsPkg(rPkg) || rPkg == "android"
            if (shouldGoHome) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
            TamperCurtainOverlay.showBriefly(
                context = this,
                title = if (isBangla()) "ডিবাগিং স্বয়ংক্রিয়ভাবে বন্ধ" else "Debugging Auto-Disabled",
                message = if (isBangla()) "USB ও ওয়্যারলেস ডিবাগিং স্বয়ংক্রিয়ভাবে বন্ধ করা হয়েছে।"
                          else "USB & Wireless debugging were automatically turned off.",
                onGoHome = if (shouldGoHome) ({
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }) else null
            )
        }
    }

    fun reLockDeveloperOptionsAfterShutoff() {
        main.post {
            val r = runCatching { rootInActiveWindow }.getOrNull()
            val rPkg = r?.packageName?.toString().orEmpty()
            val rCls = r?.safeClassName()?.toString().orEmpty()
            val isDev = isCurrentlyDevOrDebuggingScreen(r, rCls, rCls) ||
                TamperGuardPolicy.isDevOrDebuggingClassName(rCls)
            recycleNode(r)
            if (rPkg != packageName && (isDev || isSettingsPkg(rPkg) || rPkg == "android")) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                TamperCurtainOverlay.showBriefly(
                    context = this,
                    title = if (isBangla()) "ডিবাগিং বন্ধ করা হয়েছে" else "Debugging Disabled & Locked",
                    message = if (isBangla()) "USB এবং Wireless Debugging বন্ধ হওয়ায় Developer Options পুনরায় লক করা হয়েছে।"
                              else "USB and Wireless debugging are OFF. Developer Options is now locked again.",
                    onGoHome = { performGlobalAction(GLOBAL_ACTION_HOME) }
                )
            }
        }
    }

    private fun handleAutoDisableTimeoutFailSafe() {
        val wasAutoDisable = wasInAutoDisableAdbSession || autoDisableAdbInProgress
        stopAutoDisableAdbFlow()
        lastAutoDisableEndElapsedMs = SystemClock.elapsedRealtime()
        if (!wasAutoDisable) return
        if (DebuggingEnforcementController.isAnyDebuggingOn(this) &&
            TamperGuardPolicy.isDebuggingLockActive(this)
        ) {
            DebuggingEnforcementController.showUnbypassableEnforcementGate(this)
            return
        }
        main.post {
            val r = runCatching { rootInActiveWindow }.getOrNull()
            val rPkg = r?.packageName?.toString().orEmpty()
            val isSelfTamper = isProtectedSelfTamperContext(r, null, rPkg)
            recycleNode(r)
            if (rPkg == packageName || isSelfTamper) return@post
            val shouldGoHome = isSettingsPkg(rPkg) || rPkg == "android"
            if (shouldGoHome) {
                performGlobalAction(GLOBAL_ACTION_HOME)
                TamperCurtainOverlay.showBriefly(
                    context = this,
                    title = if (isBangla()) "ডেভেলপার ও ডিবাগিং লক করা" else "Blocked: Developer & Debugging Settings Locked",
                    message = if (isBangla()) "সুরক্ষা চালু থাকা অবস্থায় Developer Options ও USB/Wireless ডিবাগিং লক করা।"
                              else "Developer Options and USB/Wireless debugging are locked while protection is active.",
                    onGoHome = { performGlobalAction(GLOBAL_ACTION_HOME) }
                )
            }
        }
    }

    fun onDebuggingDisabledObserved() {
        completeAutoDisableAdbSuccess()
    }

    fun triggerAutoDisableAdbStep() {
        main.post {
            if (!isAutoDisableAdbModeActive()) {
                if (wasInAutoDisableAdbSession) handleAutoDisableTimeoutFailSafe()
                return@post
            }
            if (!TamperGuardPolicy.isUsbDebuggingOn(this) &&
                !TamperGuardPolicy.isWirelessDebuggingOn(this)
            ) {
                completeAutoDisableAdbSuccess()
                return@post
            }
            val r = runCatching { rootInActiveWindow }.getOrNull() ?: return@post
            try {
                val rPkg = r.packageName?.toString().orEmpty()
                if (isProtectedSelfTamperContext(r, null, rPkg)) {
                    stopAutoDisableAdbFlow()
                    return@post
                }
                if (rPkg != packageName && isSettingsPkg(rPkg)) {
                    stepAutoDisableAdbOnRoot(r)
                }
            } finally {
                recycleNode(r)
            }
        }
    }

    private fun isAccessibilityMainListScreen(root: AccessibilityNodeInfo?, textOrEv: Any? = null): Boolean {
        val fullText = when (textOrEv) {
            is String -> textOrEv.lowercase()
            is AccessibilityEvent -> {
                val sb = StringBuilder()
                for (x in textOrEv.text) if (x != null) sb.append(' ').append(x)
                if (root != null) collectText(root, sb, 0, intArrayOf(200))
                sb.toString().lowercase()
            }
            else -> {
                val sb = StringBuilder()
                if (root != null) collectText(root, sb, 0, intArrayOf(200))
                sb.toString().lowercase()
            }
        }

        // If the screen lists other services, or has standard accessibility category headers, it is 100% Page 1:
        val hasListHeader = "downloaded apps" in fullText || "downloaded services" in fullText ||
            "installed apps" in fullText || "installed services" in fullText ||
            "interaction controls" in fullText || "system controls" in fullText ||
            "display and text" in fullText || "text and display" in fullText || "screen readers" in fullText ||
            "accessibility shortcuts" in fullText || "more downloaded services" in fullText ||
            "general" in fullText || "vision" in fullText || "hearing" in fullText || "physical" in fullText

        val hasOtherServices = "talkback" in fullText || "accessibility menu" in fullText ||
            "select to speak" in fullText || "switch access" in fullText || "alarmo" in fullText ||
            "guided vision" in fullText || "microsoft launcher" in fullText || "magnification" in fullText ||
            "color correction" in fullText || "high contrast text" in fullText

        if (hasListHeader || hasOtherServices) {
            return true
        }

        // Main Accessibility header with "accessibility" as title:
        val isA11yHeader = "accessibility" in fullText || "অ্যাক্সেসিবিলিটি" in fullText
        val isStopDialog = fullText.contains("stop") || fullText.contains("turn off") || fullText.contains("বন্ধ")
        val isToggleScreen = fullText.contains("use blocker") || fullText.contains("use prachir") ||
            (fullText.contains("use service") && !hasOtherServices)

        if (isA11yHeader && !isStopDialog && !isToggleScreen) {
            return true
        }

        return false
    }

    private fun isBlockerAccessibilityDetailsScreen(root: AccessibilityNodeInfo?, ev: AccessibilityEvent?, text: String = ""): Boolean {
        if (!selfProtectionActive()) return false
        val pkg = ev?.packageName?.toString() ?: root?.packageName?.toString().orEmpty()
        if (pkg == packageName) return false
        if (pkg.isNotEmpty() && !isSettingsPkg(pkg) && pkg != "android") return false

        // Check if this is Page 1 (main list): if so, NEVER block!
        if (isAccessibilityMainListScreen(root, ev)) return false

        val fullText = if (text.isNotEmpty()) text.lowercase() else {
            val sb = StringBuilder()
            if (root != null) collectText(root, sb, 0, intArrayOf(200))
            if (ev != null) for (x in ev.text) if (x != null) sb.append(' ').append(x)
            sb.toString().lowercase()
        }

        // Device Admin setup or other unrelated settings must never be misclassified as Blocker A11y
        if ("device admin" in fullText || "device administrator" in fullText || "admin app" in fullText) return false

        val name = if (appLabel.isNotEmpty()) appLabel.lowercase() else "blocker"
        val hasAppName = name in fullText || "prachir" in fullText || "blocker" in fullText ||
            "প্রাচীর" in fullText || "ব্লকার" in fullText || packageName.lowercase() in fullText

        // 1. Accessibility stop/disable confirmation dialog specifically targeting Prachir / Blocker
        val isStopDialog = (fullText.contains("stop $name") || fullText.contains("stop blocker") || fullText.contains("stop prachir") ||
            fullText.contains("turn off $name") || fullText.contains("turn off blocker") || fullText.contains("turn off prachir") ||
            fullText.contains("turning off $name") || fullText.contains("turning off blocker") || fullText.contains("turning off prachir") ||
            (fullText.contains("stop") && (fullText.contains("service") || fullText.contains("accessibility")) && hasAppName) ||
            (fullText.contains("turn off") && (fullText.contains("service") || fullText.contains("accessibility")) && hasAppName) ||
            (fullText.contains("disable") && (fullText.contains("service") || fullText.contains("accessibility")) && hasAppName) ||
            (fullText.contains("বন্ধ") && hasAppName))

        if (isStopDialog) return true

        if (!hasAppName) return false

        // 2. Specific toggle text on Page 2:
        val hasToggleText = fullText.contains("use $name") ||
            fullText.contains("use blocker") ||
            fullText.contains("use prachir") ||
            fullText.contains("$name shortcut") ||
            fullText.contains("blocker shortcut") ||
            fullText.contains("prachir shortcut") ||
            fullText.contains("ব্যবহার করুন") ||
            (fullText.contains("use service") && hasAppName)

        // 3. Android framework fragment class hints
        val cls1 = ev?.className?.toString().orEmpty()
        val cls2 = root?.className?.toString().orEmpty()
        val isA11yToggleClass = cls1.contains("ToggleAccessibilityService", ignoreCase = true) ||
            cls2.contains("ToggleAccessibilityService", ignoreCase = true) ||
            cls1.contains("ToggleFeaturePreferenceFragment", ignoreCase = true) ||
            cls2.contains("ToggleFeaturePreferenceFragment", ignoreCase = true) ||
            cls1.contains("AccessibilityDetailsSettings", ignoreCase = true) ||
            cls2.contains("AccessibilityDetailsSettings", ignoreCase = true) ||
            cls1.contains("AccessibilityServiceWarning", ignoreCase = true) ||
            cls2.contains("AccessibilityServiceWarning", ignoreCase = true)

        if ((hasToggleText || isA11yToggleClass) && hasAppName) {
            return true
        }

        return false
    }

    private fun isBlockedAccessibilityScreen(
        root: AccessibilityNodeInfo?,
        ev: AccessibilityEvent?,
        preCollectedText: String = ""
    ): Boolean {
        if (!ProtectionStateCache.isProtectionActiveNow(this)) return false
        val evPkg = ev?.packageName?.toString()?.trim()?.lowercase().orEmpty()
        val rootPkg = root?.packageName?.toString()?.trim()?.lowercase().orEmpty()
        if (evPkg == packageName.lowercase() || rootPkg == packageName.lowercase()) return false
        val inSettings = ScopedTamperGuard.isVerifiedSettingsPackage(evPkg) ||
            ScopedTamperGuard.isVerifiedSettingsPackage(rootPkg) ||
            isActualSettingsPkg(evPkg) || isActualSettingsPkg(rootPkg)
        val isSystemPrompt = evPkg == "android" || rootPkg == "android" ||
            evPkg == "com.android.systemui" || rootPkg == "com.android.systemui"
        if (!inSettings && !isSystemPrompt) return false

        val evCls = ev?.className?.toString().orEmpty().lowercase()
        val rootCls = root?.className?.toString().orEmpty().lowercase()
        val clsLower = evCls.ifEmpty { rootCls }
        val titleLower = buildString {
            if (ev != null) {
                for (t in ev.text) if (t != null) append(t).append(' ')
                ev.contentDescription?.let { append(it) }
            }
        }.trim().lowercase()
        val nodeTextLower = if (preCollectedText.isNotEmpty()) {
            preCollectedText.lowercase()
        } else {
            collectPriorityWindowText(root, maxNodes = 160).lowercase()
        }
        val appNameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
        if (isSystemPrompt && !inSettings) {
            return ScopedTamperGuard.isStopAccessibilityConfirmation("$titleLower $nodeTextLower", appNameLower)
        }
        return ScopedTamperGuard.isAccessibilitySettingsPage(
            classNameLower = clsLower,
            titleLower = titleLower,
            nodeTextLower = nodeTextLower,
            appLabelLower = appNameLower,
            appPkgLower = packageName.lowercase()
        )
    }

    private fun isVerifiedSystemSettingsPackage(pkg: String?): Boolean =
        ScopedTamperGuard.isVerifiedSettingsPackage(pkg)

    private fun isSettingsPkg(pkg: String): Boolean =
        TamperGuardPolicy.isSettingsPackage(pkg, discoveredSettingsPkgs)

    private fun isActualSettingsPkg(pkg: String): Boolean =
        OemPackageResolver.isSettingsPackagePure(pkg, discoveredSettingsPkgs, packageName) ||
            pkg in SETTINGS_PKGS

    private fun isDeviceKeyguardLocked(): Boolean {
        val km = keyguardManager ?: (getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.also {
            keyguardManager = it
        } ?: return false
        return runCatching { km.isKeyguardLocked }.getOrDefault(false)
    }

    private fun cancelPendingStrikeAndUnlockRunnables() {
        pendingStrikeLockRunnable?.let { main.removeCallbacks(it) }
        pendingStrikeLockRunnable = null
        pendingUserPresentCleanupRunnable?.let { main.removeCallbacks(it) }
        pendingUserPresentCleanupRunnable = null
        pendingUserPresentVerifyRunnable?.let { main.removeCallbacks(it) }
        pendingUserPresentVerifyRunnable = null
        pendingSettingsVerify1Runnable?.let { main.removeCallbacks(it) }
        pendingSettingsVerify1Runnable = null
        pendingSettingsVerify2Runnable?.let { main.removeCallbacks(it) }
        pendingSettingsVerify2Runnable = null
        pendingSettingsBgKillRunnable?.let { main.removeCallbacks(it) }
        pendingSettingsBgKillRunnable = null
    }

    private fun scheduleFreshStrikeDelayedLock(outcome: AccessibilityPenaltyController.PenaltyOutcome) {
        cancelPendingStrikeAndUnlockRunnables()
        val lockTask = Runnable {
            pendingStrikeLockRunnable = null
            val pm = powerManager ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.also {
                powerManager = it
            }
            val interactiveNow = isScreenInteractive && (pm?.isInteractive != false)
            val locked = if (TamperKickDispatcher.shouldExecuteDelayedStrikeLock(interactiveNow, isDeviceKeyguardLocked())) {
                AccessibilityPenaltyController.lockScreenNowIfAdminActive(
                    context = this@BlockerAccessibilityService,
                    nowElapsedMs = SystemClock.elapsedRealtime()
                )
            } else {
                false
            }
            if (!locked) {
                AccessibilityPenaltyController.bannerForOutcome(outcome)?.let { (t, m) ->
                    TamperCurtainOverlay.showBriefly(
                        context = this@BlockerAccessibilityService,
                        title = t,
                        message = m,
                        onGoHome = { runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }
                    )
                }
            }
        }
        pendingStrikeLockRunnable = lockTask
        main.postDelayed(lockTask, TamperKickDispatcher.FRESH_STRIKE_LOCK_DELAY_MS)
    }

    private fun isSettingsLockTargetPkg(
        pkg: String,
        ev: AccessibilityEvent? = null,
        root: AccessibilityNodeInfo? = null
    ): Boolean {
        val p = pkg.trim()
        if (p.isEmpty()) return false
        val lower = p.lowercase()
        if (lower == packageName.lowercase() ||
            lower == "com.android.systemui" ||
            lower == "android" ||
            isLauncherPkg(p) ||
            isImePkg(p) ||
            lower in EMERGENCY_CALL_PKGS ||
            lower in SystemExemptions.DIALER_PACKAGES
        ) {
            return false
        }
        val matchesSettings = isSettingsPkg(p) || isActualSettingsPkg(p) || lower.contains("settings")
        if (!matchesSettings) return false
        if (!ScopedTamperGuard.isVerifiedSettingsPackage(lower) && isInstallOrUpdateDialog(ev, root)) {
            return false
        }
        return true
    }

    private fun reloadKey(key: String?) {
        if (key == null) {
            reload()
            return
        }
        when (key) {
            "domains" -> domains = BlockerStore.set(this, "domains")
            "keywords" -> keywords = BlockerStore.set(this, "keywords") - RETIRED_KEYWORDS
            "tlds" -> tlds = BlockerStore.set(this, "tlds")
            "whitelist" -> whitelist = BlockerStore.set(this, "whitelist")
            "apps" -> apps = BlockerStore.set(this, "apps")
            "scan_exempt" -> exempt = BlockerStore.set(this, "scan_exempt")
            "focus_apps" -> focusAllowed = BlockerStore.focusApps(this) + neverBlock + FOCUS_SYSTEM_PKGS + imePackages() + packageName
            "block_fb_reels" -> {
                blockFbReels = BlockerStore.granularToggle(this, "block_fb_reels")
                if (!blockFbReels) {
                    FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
                    FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
                }
                com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            }
            "block_insta_reels" -> {
                blockInstaReels = BlockerStore.granularToggle(this, "block_insta_reels")
                com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            }
            "block_insta_search" -> {
                blockInstaSearch = BlockerStore.granularToggle(this, "block_insta_search")
                com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            }
            "block_yt_shorts" -> {
                blockYtShorts = BlockerStore.granularToggle(this, "block_yt_shorts")
                com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            }
            "block_incognito_mode" -> {
                blockIncognitoMode = false
            }
            "enforce_safesearch_guard" -> {
                enforceSafeSearchGuard = BlockerStore.enforceSafeSearchGuard(this)
                com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            }
            "suppress_notifications_in_focus" -> com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            "enforce_browser_whitelist", "approved_browsers" -> {
                BrowserRegistry.refresh(this)
                updateMonitoredPackages()
            }
            "app_limits" -> appLimits = BlockerStore.appLimits(this)
            "active", "initial_setup_activated" -> {
                isProtectionActive = ProtectionStateCache.isProtectionActiveNow(this)
                com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
            }
            "shield", "admin_disable_requested" -> { /* state flags don't invalidate package sets */ }
            else -> {
                if (key.startsWith("sec_") || key.startsWith("tamper") || key.startsWith("admin_") ||
                    key.startsWith("today_usage_") || key.startsWith("open_") || key.startsWith("pending_") ||
                    key.startsWith("study_") || key.startsWith("stat_") || key == "state_integrity_hmac") {
                    return
                }
                reload()
            }
        }
    }

    private fun reload() {
        discoveredSettingsPkgs = settingsPackages()
        cachedImePackages = imePackages()
        neverBlock = setOf("com.android.systemui", "android", packageName) + BANKING_PACKAGES + launcherPackages() + cameraPackages() + cachedImePackages
        domains = BlockerStore.set(this, "domains")
        keywords = BlockerStore.set(this, "keywords") - RETIRED_KEYWORDS
        tlds = BlockerStore.set(this, "tlds")
        whitelist = BlockerStore.set(this, "whitelist")
        apps = BlockerStore.set(this, "apps")
        exempt = BlockerStore.set(this, "scan_exempt")
        focusAllowed = BlockerStore.focusApps(this) + neverBlock + FOCUS_SYSTEM_PKGS + imePackages() + packageName
        blockFbReels = BlockerStore.granularToggle(this, "block_fb_reels")
        blockInstaReels = BlockerStore.granularToggle(this, "block_insta_reels")
        blockInstaSearch = BlockerStore.granularToggle(this, "block_insta_search")
        blockYtShorts = BlockerStore.granularToggle(this, "block_yt_shorts")
        blockIncognitoMode = false
        enforceSafeSearchGuard = BlockerStore.enforceSafeSearchGuard(this)
        appLimits = BlockerStore.appLimits(this)
        isProtectionActive = BlockerStore.active(this)
        com.blocker.data.RuleSnapshotHolder.syncFromStore(this)
        enforceAdbOff(notify = false)
        updateMonitoredPackages()
    }

    private val todayUsageCache = HashMap<String, Pair<Long, Long>>() // pkg -> (timestamp, usageMs)
    private val lastEventTime = HashMap<String, Long>()
    private val lastUsageCheck = HashMap<String, Long>()

    private fun getEffectiveUsageMillis(pkg: String): Long {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val isInteractive = pm?.isInteractive ?: true
        val nowElapsed = SystemClock.elapsedRealtime()
        val cached = todayUsageCache[pkg]
        val base = if (cached != null && (nowElapsed - cached.first in 0L..4000L)) {
            cached.second
        } else {
            val fresh = BlockerStore.getTodayUsageMillis(this, pkg)
            todayUsageCache[pkg] = Pair(nowElapsed, fresh)
            fresh
        }
        val nowWall = System.currentTimeMillis()
        val activeSession = if (isInteractive && currentFgPkg == pkg && fgStartTime > 0L) {
            (nowWall - fgStartTime).coerceAtLeast(0L)
        } else 0L
        return base + activeSession
    }

    private fun formatLimitDuration(min: Int): String = when {
        min >= 60 -> {
            val h = min / 60
            val m = min % 60
            if (m > 0) "${h}h ${m}m" else "${h}h"
        }
        else -> "${min}m"
    }

    private fun checkAppUsageLimit(pkg: String): Boolean {
        val limitMin = appLimits[pkg] ?: return false
        if (limitMin <= 0) return false
        val usedMs = getEffectiveUsageMillis(pkg)
        val limitMs = limitMin * 60_000L
        if (usedMs >= limitMs) {
            val limitStr = formatLimitDuration(limitMin)
            hit(
                "apps",
                getFearAllahHeading(),
                formatAppUsageLimitBody(pkg, limitStr),
                getFearAllahSubheading(),
                pkg,
                getAstaghfirullahButton(),
                BlockReason(BlockCategory.BLOCKED_APP, labelOf(pkg))
            )
            return true
        }
        return false
    }

    private fun imePackages(): Set<String> = runCatching {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager)
            .enabledInputMethodList.map { it.packageName }.toSet()
    }.getOrDefault(emptySet())

    private fun isImePkg(pkg: String): Boolean {
        if (cachedImePackages.contains(pkg)) return true
        val lower = pkg.lowercase()
        return lower.contains("inputmethod") || lower.contains("keyboard") ||
            lower.contains("ime") || lower.contains("honeyboard") ||
            lower.contains("swiftkey") || lower.contains("gboard") ||
            lower.contains("ridmik")
    }

    private fun refreshImePackages() {
        val imes = imePackages()
        cachedImePackages = imes
        neverBlock = neverBlock + imes + packageName
    }

    private val directBuffer: ByteBuffer = ByteBuffer.allocateDirect(128 * 1024).order(ByteOrder.nativeOrder())
    private val queueNodes = ArrayList<AccessibilityNodeInfo>(200)
    private val passNodes = ArrayList<AccessibilityNodeInfo>(200)
    private val tmpRect = Rect()
    @Volatile private var lastNativeEvalTime = 0L

    private fun isBlockedAppTarget(t: String, root: AccessibilityNodeInfo?): Boolean {
        val lower = t.lowercase()
        for (appPkg in apps) {
            val appLower = appPkg.lowercase()
            if (appLower in lower) return true
        }
        return false
    }

    private var lastTamperEjectionTime = 0L

    private fun evaluateScreenWithNativeEngine(ev: AccessibilityEvent?, pkg: String): Boolean {
        if (pkg == packageName || isLauncherPkg(pkg) ||
            (pkg in BANKING_PACKAGES && !AccessibilityPenaltyController.isStrictPenaltyFocusActive(this)) ||
            MessagingAppExclusions.isExcludedMessagingApp(this, pkg)
        ) return false
        val rootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (rootPkg == packageName) return false
        val isShieldActive = selfProtectionActive()
        if (DeviceOwnerController.isActiveMaxLockdown(this) &&
            (isSettingsPkg(pkg) || isInstallerPkg(pkg))
        ) return false
        val blockDateTime = shouldBlockDateTime()
        val blockSchedPower = shouldBlockScheduledPower()
        if (!BlockerStore.active(this) && !isShieldActive && !blockDateTime && !blockSchedPower) return false

        val (isDndFlowNative, dndAllowedNative) = evaluateDndFlowAccess(pkg, ev, runCatching { rootInActiveWindow }.getOrNull())
        if (isDndFlowNative && dndAllowedNative) return false
        val (isNotifFlowNative, notifAllowedNative) = evaluateNotificationAccessFlowAccess(pkg, ev, runCatching { rootInActiveWindow }.getOrNull())
        if (isNotifFlowNative && notifAllowedNative) return false

        // 0-microsecond fast-path filter: Skip 99% of apps that have no native rules
        val isTargetApp = isSettingsPkg(pkg) || isInstallerPkg(pkg) || pkg == "android" ||
            pkg == "com.facebook.katana" || pkg == "com.facebook.lite" ||
            pkg == "com.instagram.android" || pkg == "com.google.android.youtube" ||
            pkg == "com.android.systemui" || isClockPkg(pkg)
        if (!isTargetApp) return false

        val eventType = ev?.eventType ?: 0
        val now = SystemClock.uptimeMillis()
        if (eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (now - lastNativeEvalTime < 250L) return false
            lastNativeEvalTime = now
        }

        val snapshot = com.blocker.data.RuleSnapshotHolder.snapshot
        if (pkg == "com.facebook.katana" || pkg == "com.facebook.lite") {
            if (!snapshot.blockFacebookReels) {
                FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
                FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
                return false
            }
        }

        val isOnboardingArmed = isShieldActive
        val blockFbReels = snapshot.blockFacebookReels
        val blockInstaReels = snapshot.blockInstagramReels
        val blockInstaSearch = snapshot.blockInstagramExplore
        val blockYtShorts = snapshot.blockYoutubeShorts

        var configFlags = 0
        if (isShieldActive) configFlags = configFlags or 1
        if (blockFbReels) configFlags = configFlags or 2
        if (blockInstaReels) configFlags = configFlags or 4
        if (blockInstaSearch) configFlags = configFlags or 8
        if (blockYtShorts) configFlags = configFlags or 16
        if (isOnboardingArmed) configFlags = configFlags or 32
        if (blockDateTime) configFlags = configFlags or 64
        if (blockSchedPower) configFlags = configFlags or 128
        if (isOurAdminActive()) configFlags = configFlags or 256

        if (configFlags == 0) return false

        if (pkg == "com.facebook.katana" || pkg == "com.facebook.lite") {
            if (!snapshot.blockFacebookReels) {
                FacebookReelsDetector.pendingFacebookPlayerCheckUntilMs = 0L
                FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
                FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
                return false
            }
            val r = runCatching { rootInActiveWindow }.getOrNull() ?: ev?.source
            if (r != null) {
                val dm = resources.displayMetrics
                val sW = dm.widthPixels.coerceAtLeast(1)
                val sH = dm.heightPixels.coerceAtLeast(1)
                val verdict = FacebookReelsDetector.evaluateFacebook(r, ev, sW, sH, snapshot)
                runCatching { r.safeRecycle() }
                if (verdict.action != FacebookReelsDetector.FacebookBlockAction.NONE) {
                    handleFacebookBlock(pkg, verdict)
                    return true
                }
            }
            return false // Always return false for FB when not reels, NEVER fall through to C++ native engine!
        }

        queueNodes.clear()
        passNodes.clear()

        try {
            val isMultiWindowContext = isSettingsPkg(pkg) || pkg == "com.android.systemui"
            val wins = if (isMultiWindowContext) runCatching { windows }.getOrNull() else null
            if (!wins.isNullOrEmpty()) {
                for (w in wins) {
                    if (w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                    val r = runCatching { w.root }.getOrNull() ?: continue
                    if (r.packageName?.toString() == packageName) continue
                    queueNodes.add(r)
                }
            } else {
                val r = rootInActiveWindow ?: ev?.source
                if (r != null && r.packageName?.toString() != packageName) queueNodes.add(r)
            }

            var nodeCount = 0
            while (queueNodes.isNotEmpty() && nodeCount < 120) {
                val curr = queueNodes.removeAt(0)
                if (!curr.isVisibleToUser && nodeCount > 0) {
                    curr.safeRecycle()
                    continue
                }
                passNodes.add(curr)
                nodeCount++
                val childCount = curr.childCount
                for (i in 0 until childCount) {
                    if (nodeCount + queueNodes.size >= 120) break
                    val child = curr.getChild(i) ?: continue
                    if (!child.isVisibleToUser) {
                        child.safeRecycle()
                        continue
                    }
                    queueNodes.add(child)
                }
            }

            if (nodeCount == 0) return false

            val dm = resources.displayMetrics
            val screenWidth = dm.widthPixels.coerceAtLeast(1)
            val screenHeight = dm.heightPixels.coerceAtLeast(1)

            val clsName = ev?.className?.toString().orEmpty()
            val selfPkgName = packageName
            val selfAppLabel = getString(R.string.app_name)

            val pkgBytes = pkg.toByteArray(Charsets.UTF_8)
            val clsBytes = clsName.toByteArray(Charsets.UTF_8)
            val selfPkgBytes = selfPkgName.toByteArray(Charsets.UTF_8)
            val selfLblBytes = selfAppLabel.toByteArray(Charsets.UTF_8)

            directBuffer.clear()
            directBuffer.putInt(0x424C4B52) // SCREEN_EVAL_MAGIC
            directBuffer.putShort(nodeCount.toShort())
            directBuffer.putShort((ev?.eventType ?: 0).toShort())
            directBuffer.putInt(screenWidth)
            directBuffer.putInt(screenHeight)
            directBuffer.putInt(configFlags)
            directBuffer.putShort(pkgBytes.size.toShort())
            directBuffer.putShort(clsBytes.size.toShort())
            directBuffer.putShort(selfPkgBytes.size.toShort())
            directBuffer.putShort(selfLblBytes.size.toShort())

            directBuffer.put(pkgBytes)
            directBuffer.put(clsBytes)
            directBuffer.put(selfPkgBytes)
            directBuffer.put(selfLblBytes)

            for (i in 0 until nodeCount) {
                val n = passNodes[i]
                n.getBoundsInScreen(tmpRect)
                val left = ((tmpRect.left.toFloat() / screenWidth) * 1000).toInt().coerceIn(0, 1000)
                val top = ((tmpRect.top.toFloat() / screenHeight) * 1000).toInt().coerceIn(0, 1000)
                val right = ((tmpRect.right.toFloat() / screenWidth) * 1000).toInt().coerceIn(0, 1000)
                val bottom = ((tmpRect.bottom.toFloat() / screenHeight) * 1000).toInt().coerceIn(0, 1000)

                var nFlags = 0
                if (n.isSelected) nFlags = nFlags or 1
                if (n.isChecked) nFlags = nFlags or 2
                if (n.isClickable) nFlags = nFlags or 4
                if (n.isScrollable) nFlags = nFlags or 8
                if (n.isFocused) nFlags = nFlags or 16
                if (n.isVisibleToUser) nFlags = nFlags or 32
                if (Build.VERSION.SDK_INT >= 30 && n.stateDescription?.toString()?.contains("selected", ignoreCase = true) == true) {
                    nFlags = nFlags or 64
                }

                val tBytes = n.text?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                val cdBytes = n.contentDescription?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                val idBytes = n.viewIdResourceName?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)
                val cBytes = n.className?.toString()?.toByteArray(Charsets.UTF_8) ?: ByteArray(0)

                if (directBuffer.remaining() < 20 + tBytes.size + cdBytes.size + idBytes.size + cBytes.size) {
                    break
                }

                directBuffer.putShort(left.toShort())
                directBuffer.putShort(top.toShort())
                directBuffer.putShort(right.toShort())
                directBuffer.putShort(bottom.toShort())
                directBuffer.putInt(nFlags)
                directBuffer.putShort(tBytes.size.toShort())
                directBuffer.putShort(cdBytes.size.toShort())
                directBuffer.putShort(idBytes.size.toShort())
                directBuffer.putShort(cBytes.size.toShort())

                directBuffer.put(tBytes)
                directBuffer.put(cdBytes)
                directBuffer.put(idBytes)
                directBuffer.put(cBytes)
            }

            val verdict = NativeBlockerBridge.evaluateScreenFast(directBuffer, directBuffer.position())
            val action = (verdict and 0xFF).toInt()
            val reason = ((verdict shr 8) and 0xFF).toInt()
            val targetClickIdx = ((verdict shr 16) and 0xFFFF).toInt()
            val showHud = ((verdict shr 32) and 0xFF).toInt() != 0

            when (action) {
                3 -> { // ACTION_TAMPER_DETECTED
                    val nowMs = SystemClock.uptimeMillis()
                    if (nowMs - lastTamperEjectionTime < 1500L) {
                        return true // Throttle rapid-fire duplicate tamper events during home transition
                    }
                    lastTamperEjectionTime = nowMs

                    if (!isLauncherPkg(pkg)) {
                        TamperShieldManager.showInstantShield(this)
                    }
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    if (Build.VERSION.SDK_INT >= 31) {
                        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                    }
                    runCatching { autoCancelDialog(rootInActiveWindow) }
                    BlockerStore.incr(this, "tamper")
                    val msg = getTamperHudMessage(reason)
                    BlockedFullPageOverlay.show(
                        service = this,
                        heading = getTamperHeading(),
                        subtitle = msg,
                        subheading = getProtectionActiveSubheading(),
                        blockReason = BlockReason(BlockCategory.TAMPER_GUARD, msg),
                        isWarningAccent = true,
                        isLockIcon = true,
                        foregroundPackage = pkg
                    )
                    return true
                }
                2 -> { // ACTION_BLOCK_REELS
                    var switchedViaClick = false
                    if (targetClickIdx != 0xFFFF && targetClickIdx < passNodes.size) {
                        switchedViaClick = passNodes[targetClickIdx].performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                    if (!switchedViaClick) {
                        escapeClickedFacebookPlayer()
                    }
                    main.postDelayed({ verifyAndEscapeFacebookReels(pkg) }, 220L)
                    if (showHud) {
                        val fbTitle = if (isBangla()) "রিলস ব্লক করা হয়েছে" else "Access Blocked"
                        val fbSub = if (isBangla()) "ফেসবুক রিলস ব্লক করা হয়েছে" else "Facebook Reels & Video feed is blocked."
                        BlockedFullPageOverlay.show(
                            service = this,
                            heading = fbTitle,
                            subtitle = fbSub,
                            subheading = getProtectionActiveSubheading(),
                            blockReason = BlockReason(BlockCategory.SHORT_FORM_VIDEO, "Facebook Reels"),
                            isWarningAccent = true,
                            isLockIcon = false,
                            foregroundPackage = pkg
                        )
                    }
                    return true
                }
                4 -> { // ACTION_CLICK_NODE
                    if (targetClickIdx != 0xFFFF && targetClickIdx < passNodes.size) {
                        passNodes[targetClickIdx].performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                    return true
                }
                else -> return false
            }
        } finally {
            passNodes.clear()
            queueNodes.clear()
        }
    }

    private fun getTamperHudMessage(reason: Int): String {
        return if (isBangla()) {
            when (reason) {
                2 -> "ব্লকার আনইনস্টল সুরক্ষিত"
                3 -> "ডেভেলপার অপশন সুরক্ষিত"
                4 -> "ডিভাইস অ্যাডমিন সুরক্ষিত"
                9 -> "তারিখ ও সময় সেটিংস সুরক্ষিত"
                10 -> "অ্যাপ মেনু অ্যাকশন সুরক্ষিত"
                else -> "ব্লকার সেটিংস সুরক্ষিত"
            }
        } else {
            when (reason) {
                2 -> "Blocker uninstall is protected"
                3 -> "Developer options are protected"
                4 -> "Device admin is protected"
                9 -> "Date & Time settings are protected"
                10 -> "Blocker app menu is protected"
                else -> "Blocker settings are protected"
            }
        }
    }

    private fun handleFacebookBlock(pkg: String, verdict: FacebookReelsDetector.FacebookVerdict) {
        if (BuildConfig.DEBUG) {
            android.util.Log.d("FB_REELS_GUARD", "trigger=${verdict.reason} action=${verdict.action}")
        }

        val now = SystemClock.elapsedRealtime()
        val last = lastFacebookBackMs.get()
        if (now - last < 1500L) {
            verdict.pauseNode?.safeRecycle()
            return
        }
        if (!lastFacebookBackMs.compareAndSet(last, now)) {
            verdict.pauseNode?.safeRecycle()
            return
        }

        val isBn = isBangla()
        val msg = if (isBn) "ফেসবুক ভিডিও এবং রিলস ব্লক করা হয়েছে" else "Facebook Video & Reels is blocked."
        BlockedFullPageOverlay.show(
            service = this,
            heading = if (isBn) "রিলস ব্লক করা হয়েছে" else "Access Blocked",
            subtitle = msg,
            subheading = getProtectionActiveSubheading(),
            blockReason = BlockReason(BlockCategory.SHORT_FORM_VIDEO, "Facebook Video & Reels"),
            isWarningAccent = true,
            isLockIcon = false,
            foregroundPackage = pkg
        )
        BlockerStore.incr(this, "blocked_apps")

        when (verdict.action) {
            FacebookReelsDetector.FacebookBlockAction.PAUSE_INLINE -> {
                var paused = false
                val pn = verdict.pauseNode
                if (pn != null) {
                    try {
                        paused = pn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } finally {
                        pn.safeRecycle()
                    }
                }
                if (!paused) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            }
            FacebookReelsDetector.FacebookBlockAction.EXIT_BACK -> {
                verdict.pauseNode?.safeRecycle()
                performGlobalAction(GLOBAL_ACTION_BACK)

                // Single 550ms follow-up check: if still in Reels/Video view, escalate once to HOME
                main.postDelayed({
                    val checkRoot = runCatching { rootInActiveWindow }.getOrNull()
                    if (checkRoot != null) {
                        try {
                            val dm = resources.displayMetrics
                            val sW = dm.widthPixels.coerceAtLeast(1)
                            val sH = dm.heightPixels.coerceAtLeast(1)
                            val currentSnapshot = com.blocker.data.RuleSnapshotHolder.snapshot
                            if (currentSnapshot.blockFacebookReels) {
                                val postVerdict = FacebookReelsDetector.evaluateFacebook(checkRoot, null, sW, sH, currentSnapshot)
                                postVerdict.pauseNode?.safeRecycle()
                                if (postVerdict.action == FacebookReelsDetector.FacebookBlockAction.EXIT_BACK) {
                                    performGlobalAction(GLOBAL_ACTION_HOME)
                                }
                            }
                        } finally {
                            runCatching { checkRoot.safeRecycle() }
                        }
                    }
                }, 550L)
            }
            else -> {
                verdict.pauseNode?.safeRecycle()
            }
        }
    }

    private fun handleFacebookVideoOrReelBlock(pkg: String) {
        handleFacebookBlock(
            pkg,
            FacebookReelsDetector.FacebookVerdict(FacebookReelsDetector.FacebookBlockAction.EXIT_BACK, "Legacy FB Exit")
        )
    }

    private fun escapeClickedFacebookPlayer() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastFbPlayerEscapeElapsed < 450L) return
        lastFbPlayerEscapeElapsed = now
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun verifyAndEscapeFacebookReels(pkg: String) {
        if (currentFgPkg != pkg) return
        val r = runCatching { rootInActiveWindow }.getOrNull() ?: return
        try {
            val stillInReels = isFacebookVideoOrReels(r, null)
            if (stillInReels) {
                val homeTab = findHomeTabNode(r)
                if (homeTab != null) {
                    clickNodeOrParent(homeTab)
                    homeTab.safeRecycle()
                } else {
                    escapeClickedFacebookPlayer()
                }
            }
        } finally {
            runCatching { r.safeRecycle() }
        }
    }

    fun getLiveRootWindowPackage(): String? {
        val r = runCatching { rootInActiveWindow }.getOrNull() ?: return null
        return try {
            r.packageName?.toString()
        } finally {
            recycleNode(r)
        }
    }

    private fun resetSelfWindowTrackingState() {
        lastBlockerExitTime = 0L
        lastBlockerExitElapsed = 0L
        viewingBlockerSettingsUntil = 0L
        settingsPollActive = false
        outsideSettingsCount = 0
        lastSettingsWindowClass = ""
        main.removeCallbacks(settingsPollRunnable)
        previousEventPkg = packageName
        currentFgPkg = packageName
        if (isDndAccessGranted()) {
            PermissionFlowTracker.lastDndPermissionRequestMs = 0L
            PermissionFlowTracker.isLaunchingPermissionIntent = false
        }
        if (isNotificationListenerGranted()) {
            PermissionFlowTracker.lastNotificationAccessRequestMs = 0L
            PermissionFlowTracker.isLaunchingPermissionIntent = false
        }
    }

    @Volatile
    private var hasExitedSettingsSinceConnect: Boolean = false

    private fun isTamperEngineArmedNow(): Boolean {
        if (!DirectBootState.isUserUnlocked(this)) {
            return DirectBootState.load(this).protectionEnabled
        }
        val isSetupComplete = ProtectionStateCache.hasCompletedPermissionsNow(this)
        val isProtActive = ProtectionStateCache.isProtectionActiveNow(this)
        val nowElapsed = SystemClock.elapsedRealtime()
        val elapsedSinceConnect = (nowElapsed - lastConnectedElapsedMs).coerceAtLeast(0L)
        return ScopedTamperGuard.isTamperEngineArmedPure(
            isSetupComplete = isSetupComplete,
            isProtectionActive = isProtActive,
            hasExitedSettingsSinceConnect = hasExitedSettingsSinceConnect,
            elapsedSinceConnectMs = elapsedSinceConnect,
            elapsedRealtimeMs = nowElapsed
        )
    }

    @Volatile
    private var pendingFocusVerifyRunnable: Runnable? = null

    private fun scheduleFocusVerifyKick() {
        pendingFocusVerifyRunnable?.let { main.removeCallbacks(it) }
        val verify = Runnable {
            pendingFocusVerifyRunnable = null
            runCatching {
                val interactive = powerManager?.isInteractive != false
                if (!interactive || isDeviceKeyguardLocked()) return@runCatching
                val liveFg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
                if (!liveFg.isNullOrBlank() && FocusEnforcer.isPackageBlockedByFocusNow(this@BlockerAccessibilityService, liveFg)) {
                    runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                }
            }
        }
        pendingFocusVerifyRunnable = verify
        main.postDelayed(verify, 160L)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        try {
            val ev = e ?: return
            if (ev.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
                return
            }
            if (powerManager == null) {
                powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            }
            val interactive = powerManager?.isInteractive != false
            if (!interactive || isDeviceKeyguardLocked()) {
                AccessibilityToggleMuteOverlay.hide()
                AccessibilityKickCurtain.dismissImmediately()
                BlockedFullPageOverlay.dismissImmediately()
                return
            }

            if (!DirectBootState.isUserUnlocked(this)) {
                val bootSnap = DirectBootState.load(this)
                if (!bootSnap.protectionEnabled) return
                val evPkgDirect = ev.packageName?.toString().orEmpty()
                if (evPkgDirect.isNotEmpty() &&
                    (ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                        ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                        ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED)
                ) {
                    val evClsDirect = ev.className?.toString().orEmpty()
                    val txtDirect = ev.text.joinToString(" ").take(512)
                    evaluatePriorityTamperSync(ev, evPkgDirect, evClsDirect, txtDirect)
                }
                return
            }

            val evPkg = ev.packageName?.toString()
            if (!evPkg.isNullOrBlank() && !isSettingsPkg(evPkg) && evPkg != "android" && evPkg != "com.android.systemui") {
                hasExitedSettingsSinceConnect = true
            }
            if (!evPkg.isNullOrBlank()) {
                val evLower = evPkg.trim().lowercase()
                if (evLower !in ScopedTamperGuard.EXPLICIT_SYSTEM_TAMPER_PACKAGES &&
                    evLower != "android" &&
                    evLower != "com.android.systemui"
                ) {
                    AccessibilityPenaltyController.markLeftTamperTarget(this)
                }
            }
            if ((evPkg != null && OemPackageResolver.isEmergencyOrActiveCallPackage(this, evPkg)) ||
                OemPackageResolver.isVoiceCallInProgressNow(this)
            ) {
                BlockedFullPageOverlay.dismissImmediately()
            }
            val activeNow = ProtectionStateCache.isProtectionActiveNow(this)
            val tamperArmedNow = isTamperEngineArmedNow()
            val studyActiveNow = BlockerStore.studyActive(this)
            val settingsLockActiveNow = tamperArmedNow && AccessibilityPenaltyController.isSettingsLockActive(this)

            var liveRootPkgCache: String? = null
            var isRootInstallerDialog = false
            val needsRootLookup = AccessibilityToggleMuteOverlay.isShowing ||
                evPkg == null ||
                settingsLockActiveNow ||
                studyActiveNow
            if (needsRootLookup) {
                val liveRoot = runCatching { rootInActiveWindow }.getOrNull()
                liveRootPkgCache = try {
                    val rp = liveRoot?.packageName?.toString()
                    if (rp != null && rp.contains("installer", ignoreCase = true)) {
                        isRootInstallerDialog = isInstallOrUpdateDialog(ev, liveRoot)
                    }
                    rp
                } finally {
                    recycleNode(liveRoot)
                }
            }
            if (studyActiveNow) {
                val studyCheckPkg = liveRootPkgCache?.takeIf { it.isNotBlank() } ?: evPkg.orEmpty()
                if (studyCheckPkg.isNotBlank()) {
                    val evClsLower = ev.className?.toString()?.lowercase().orEmpty()
                    val isRecentsUi = evClsLower.contains("recents") || evClsLower.contains("overview")
                    val isSystemUiNonRecents = (studyCheckPkg == "com.android.systemui" && !isRecentsUi)
                    val isIme = isImePkg(studyCheckPkg)
                    val inCallNow = OemPackageResolver.isVoiceCallInProgressNow(this)
                    val isEmergencyUi = OemPackageResolver.isEmergencyOrActiveCallPackage(this, studyCheckPkg)
                    val isDialer = OemPackageResolver.isDialerPackage(this, studyCheckPkg)
                    val studyDecision = StudyModeEmergencyState.evaluateStudyForeground(
                        rawPkg = studyCheckPkg,
                        ownPackage = packageName,
                        isSystemUiOrIme = isSystemUiNonRecents || isIme || studyCheckPkg == "android",
                        isEmergencyOrCallUi = isEmergencyUi,
                        isDialerApp = isDialer,
                        isVoiceCallInProgress = inCallNow
                    )
                    if (studyDecision == StudyModeEmergencyState.StudyForegroundDecision.ALLOW_SELF) {
                        // Staying inside Blocker Study Mode: reset emergency phone access when call isn't active
                    } else if (studyDecision == StudyModeEmergencyState.StudyForegroundDecision.BLOCK_AND_BRING_BLOCKER_TO_FRONT) {
                        val isSettingsGrant = isSettingsPkg(studyCheckPkg) && PermissionFlowTracker.isGrantWindowActive()
                        if (!isSettingsGrant) {
                            val nowStudyEl = SystemClock.elapsedRealtime()
                            if ((nowStudyEl - lastStudyResumeElapsedMs) >= StudyModeEmergencyState.STUDY_RESUME_COOLDOWN_MS) {
                                lastStudyResumeElapsedMs = nowStudyEl
                                bringBlockerToForeground()
                            }
                            return
                        }
                    }
                }
            }
            if (AccessibilityToggleMuteOverlay.isShowing) {
                if (AccessibilityMuteOverlayPolicy.shouldDismissAtEventEntry(
                        isScreenInteractive = interactive,
                        eventPackage = evPkg,
                        activeRootPackage = liveRootPkgCache,
                        appPackage = packageName
                    )
                ) {
                    AccessibilityToggleMuteOverlay.hide()
                }
            }

            if (settingsLockActiveNow) {
                val isEvInstallerDialog = evPkg != null &&
                    evPkg.contains("installer", ignoreCase = true) &&
                    isInstallOrUpdateDialog(ev, null)
                val settingsDecision = TamperKickDispatcher.evaluateDualSourceSettingsLockGate(
                    isScreenInteractive = interactive,
                    isKeyguardLocked = isDeviceKeyguardLocked(),
                    isProtectionActive = true,
                    isSettingsLockActive = true,
                    isPhoneLockoutActive = AccessibilityPenaltyController.isPhoneLockoutActive(this),
                    eventPackage = evPkg,
                    activeRootPackage = liveRootPkgCache,
                    isEventInstallOrUpdateDialog = isEvInstallerDialog,
                    isRootInstallOrUpdateDialog = isRootInstallerDialog,
                    nowElapsedMs = SystemClock.elapsedRealtime(),
                    lastDirectHomeElapsedMs = lastDirectSettingsLockHomeElapsedMs,
                    ownPackage = packageName,
                    imePackagesLower = cachedImePackages,
                    discoveredSettingsPkgsLower = OemPackageResolver.getSettingsPackages(this)
                )
                if (settingsDecision.shouldKickAndConsumeEvent) {
                    kickSettingsDuringPenaltyCooldown(
                        settingsPkg = settingsDecision.matchedSettingsPackage,
                        decision = settingsDecision
                    )
                    return
                }
            }

            val pkg = evPkg ?: liveRootPkgCache ?: return
            if (pkg == packageName) {
                if (!ScopedTamperGuard.isVerifiedSettingsPackage(liveRootPkgCache)) {
                    AccessibilityToggleMuteOverlay.hide()
                }
                AccessibilityKickCurtain.dismissImmediately()
                resetSelfWindowTrackingState()
                return
            }
            if (siteLimitTickerRunning && pkg != activeSiteLimitBrowserPkg && !isImePkg(pkg)) {
                stopAndFlushSiteUsageLimit()
            }
            if (isImePkg(pkg)) return

            val eventType = ev.eventType
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                lastEventProcessedElapsedMs = SystemClock.elapsedRealtime()
            }

            if (activeNow && AccessibilityPenaltyController.isPhoneLockoutActive(this)) {
                val relockDecision = AccessibilityPenaltyController.enforceStage4PhoneLockoutIfNeeded(
                    context = this,
                    isScreenInteractive = interactive,
                    isKeyguardLocked = isDeviceKeyguardLocked(),
                    foregroundPkg = pkg,
                    performHomeKick = {
                        TamperKickDispatcher.dispatchKick(
                            service = this@BlockerAccessibilityService,
                            currentForegroundPkg = pkg,
                            isConfirmationDialog = false,
                            imePackagesLower = cachedImePackages
                        )
                    }
                )
                if (relockDecision == AccessibilityPenaltyController.Stage4RelockDecision.ALLOW_EMERGENCY_OR_CALL ||
                    relockDecision == AccessibilityPenaltyController.Stage4RelockDecision.RELOCK_NOW ||
                    relockDecision == AccessibilityPenaltyController.Stage4RelockDecision.DEBOUNCED_KICK_ONLY
                ) {
                    return
                }
            }

            val isPenaltyFocusTop = activeNow && AccessibilityPenaltyController.isStrictPenaltyFocusActive(this)
            if (!isPenaltyFocusTop && pkg in BANKING_PACKAGES) return

            val cls = ev.className?.toString() ?: ""
            val textSnap = runCatching {
                buildString {
                    for (t in ev.text) {
                        if (!t.isNullOrBlank()) {
                            if (isNotEmpty()) append(' ')
                            append(t)
                        }
                    }
                    val cd = ev.contentDescription
                    if (!cd.isNullOrBlank()) {
                        if (isNotEmpty()) append(' ')
                        append(cd)
                    }
                }.take(1024)
            }.getOrDefault("")

            val req = ScanRequest(
                eventType = eventType,
                packageName = pkg,
                className = cls,
                textSnapshot = textSnap,
                timestampMs = SystemClock.elapsedRealtime()
            )
            val isDeviceOwner = DeviceOwnerController.isDeviceOwner(this@BlockerAccessibilityService)
            if (isDeviceOwner && activeNow) {
                TamperGuardPolicy.enforceDeviceOwnerTransitionLockdown(this@BlockerAccessibilityService)
                if (!DeviceOwnerController.isActiveMaxLockdown(this@BlockerAccessibilityService)) {
                    DeviceOwnerController.applyMaxLockdown(this@BlockerAccessibilityService)
                }
            }
            if (activeNow &&
                (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                    eventType == AccessibilityEvent.TYPE_VIEW_CLICKED)
            ) {
                if (evaluatePriorityTamperSync(ev, pkg, cls, textSnap)) {
                    return
                }
            }
            if (FocusEnforcer.evaluateMainThreadFastPath(
                    service = this,
                    evPkg = evPkg,
                    cachedRootPkg = liveRootPkgCache,
                    scheduleVerifyKick = { scheduleFocusVerifyKick() }
                )
            ) {
                return
            }
            if (activeNow && isDeviceOwner) {
                if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                    eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED ||
                    eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
                ) {
                    handleDeviceOwnerInPlaceMuteOverlay(ev, pkg)
                }
            } else {
                AccessibilityToggleMuteOverlay.hide()
            }
            scanChannel.trySend(req)
        } catch (t: Throwable) {
            Log.e(TAG, "Safely handled AccessibilityEvent error", t)
        }
    }

    @Volatile
    private var lastStopDialogBackElapsedMs = 0L

    /**
     * Device Owner + Protection Mode in-place mute overlay:
     * Never kicks to Home. Places a touch-absorbing mute pill over the "Use Blocker" switch
     * ONLY when viewing Blocker's Accessibility detail screen in verified System Settings.
     * Dismisses ONLY a "Stop Blocker" confirmation dialog via a single GLOBAL_ACTION_BACK if opened.
     */
    private fun handleDeviceOwnerInPlaceMuteOverlay(ev: AccessibilityEvent, evPkg: String) {
        evaluateMuteOverlayState(allowBackOnStopDialog = true)
    }

    fun verifyMuteOverlayActiveOnWatchdog(): Boolean =
        evaluateMuteOverlayState(allowBackOnStopDialog = false)

    private fun evaluateMuteOverlayState(allowBackOnStopDialog: Boolean): Boolean {
        val interactive = (powerManager ?: (getSystemService(Context.POWER_SERVICE) as? PowerManager)?.also {
            powerManager = it
        })?.isInteractive != false
        val activeNow = ProtectionStateCache.isProtectionActiveNow(this)
        val isDeviceOwner = DeviceOwnerController.isDeviceOwner(this)
        if (!activeNow || !isDeviceOwner || !interactive) {
            AccessibilityToggleMuteOverlay.hide()
            return false
        }

        val activeRoot = runCatching { rootInActiveWindow }.getOrNull()
        try {
            if (activeRoot == null) {
                AccessibilityToggleMuteOverlay.hide()
                return false
            }
            val rootPkg = runCatching { activeRoot.packageName?.toString() }.getOrNull()?.trim()?.lowercase().orEmpty()
            if (!ScopedTamperGuard.isVerifiedSettingsPackage(rootPkg)) {
                AccessibilityToggleMuteOverlay.hide()
                return false
            }

            val rootText = collectPriorityWindowText(activeRoot, maxNodes = 160).lowercase()
            val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
            val mentionsSelf = "blocker" in rootText || "prachir" in rootText ||
                packageName.lowercase() in rootText || "ব্লকার" in rootText || nameLower in rootText

            // Safety net: if a Stop/Turn off confirmation dialog appeared, dismiss ONLY that dialog
            val isStopDialog = mentionsSelf && (
                "stop blocker" in rootText || "turn off blocker" in rootText ||
                    "turning off blocker" in rootText || "stop $nameLower" in rootText ||
                    "turn off $nameLower" in rootText || "turning off $nameLower" in rootText
                )
            if (isStopDialog) {
                AccessibilityToggleMuteOverlay.hide()
                if (allowBackOnStopDialog) {
                    val nowEl = SystemClock.elapsedRealtime()
                    if (nowEl - lastStopDialogBackElapsedMs > 350L) {
                        lastStopDialogBackElapsedMs = nowEl
                        runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                    }
                }
                return false
            }

            val targetBounds = findBlockerAccessibilityToggleBounds(activeRoot, nameLower)
            val shouldShow = AccessibilityMuteOverlayPolicy.shouldShowMuteOverlay(
                isDebugBuild = BuildConfig.DEBUG,
                isProtectionActive = activeNow,
                isDeviceOwner = isDeviceOwner,
                isScreenInteractive = interactive,
                hasActiveRoot = true,
                activeRootPackage = rootPkg,
                rootTextLower = rootText,
                appLabelLower = nameLower,
                appPackageLower = packageName,
                isToggleVisibleOnScreen = targetBounds != null
            )
            if (!shouldShow || targetBounds == null) {
                AccessibilityToggleMuteOverlay.hide()
                return false
            }

            AccessibilityToggleMuteOverlay.showOrUpdate(this@BlockerAccessibilityService, targetBounds)
            return true
        } finally {
            recycleNode(activeRoot)
        }
    }

    private fun findBlockerAccessibilityToggleBounds(root: AccessibilityNodeInfo, nameLower: String): Rect? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        var primarySwitchRect: Rect? = null
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels

        try {
            while (queue.isNotEmpty() && visited < 180) {
                val node = queue.removeFirst()
                visited++
                try {
                    val nodeVisible = runCatching { node.isVisibleToUser }.getOrDefault(false)
                    val cls = runCatching { node.className?.toString().orEmpty().lowercase() }.getOrDefault("")
                    val isCheckable = runCatching { node.isCheckable }.getOrDefault(false)
                    val txt = runCatching { node.text?.toString().orEmpty().lowercase() }.getOrDefault("")
                    val cd = runCatching { node.contentDescription?.toString().orEmpty().lowercase() }.getOrDefault("")
                    val combined = "$txt $cd"

                    if ("navigate up" in combined || combined.trim() == "back") {
                        continue
                    }

                    // Match visible Switch / CheckBox or row explicitly labeled "Use Blocker" / "Use service"
                    val isToggleWidget = isCheckable || "switch" in cls || "checkbox" in cls || "toggle" in cls
                    val matchesUseLabel = "use $nameLower" in combined || "use blocker" in combined ||
                        "use service" in combined || "ব্লকার ব্যবহার" in combined

                    if (nodeVisible && (isToggleWidget || matchesUseLabel)) {
                        val rowNode = findNearestClickableRowAncestor(node) ?: node
                        try {
                            val rowVisible = runCatching { rowNode.isVisibleToUser }.getOrDefault(false)
                            if (rowVisible) {
                                val r = Rect()
                                rowNode.getBoundsInScreen(r)
                                if (!r.isEmpty &&
                                    r.width() > 36 &&
                                    r.height() > 24 &&
                                    r.top >= 0 &&
                                    r.bottom <= screenH &&
                                    r.right > 0 &&
                                    r.left < screenW
                                ) {
                                    // Prefer explicitly labeled "Use Blocker" toggle, else keep top-most Switch
                                    if (matchesUseLabel) {
                                        return r
                                    }
                                    if (isToggleWidget && (primarySwitchRect == null || r.top < primarySwitchRect!!.top)) {
                                        primarySwitchRect = r
                                    }
                                }
                            }
                        } finally {
                            if (rowNode !== node && rowNode !== root) {
                                recycleNode(rowNode)
                            }
                        }
                    }

                    val count = node.childCount
                    for (i in 0 until count) {
                        node.getChild(i)?.let { queue.add(it) }
                    }
                } finally {
                    if (node !== root) {
                        recycleNode(node)
                    }
                }
            }
        } finally {
            while (queue.isNotEmpty()) {
                val left = queue.removeFirst()
                if (left !== root) recycleNode(left)
            }
        }
        return primarySwitchRect
    }

    private fun findNearestClickableRowAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var cur: AccessibilityNodeInfo? = runCatching { node.parent }.getOrNull()
        var depth = 0
        while (cur != null && depth++ < 3) {
            val current = cur
            val isScrollable = runCatching { current.isScrollable }.getOrDefault(false)
            if (isScrollable) {
                recycleNode(current)
                return null
            }
            val isClickable = runCatching { current.isClickable }.getOrDefault(false)
            if (isClickable) {
                return current
            }
            val next = runCatching { current.parent }.getOrNull()
            recycleNode(current)
            cur = next
        }
        cur?.let { recycleNode(it) }
        return null
    }

    private fun evaluatePriorityTamperSync(
        ev: AccessibilityEvent,
        evPkg: String,
        evCls: String,
        textSnap: String
    ): Boolean {
        if (!isTamperEngineArmedNow()) return false
        val evPkgLower = evPkg.trim().lowercase()
        if (ScopedTamperGuard.isIgnoredTamperEventPure(ev.eventType, evPkgLower, null, evCls)) return false
        val rootNow = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        try {
            val rootPkg = runCatching { rootNow.packageName?.toString() }.getOrNull().orEmpty()
            val rootPkgLower = rootPkg.trim().lowercase()
            if (rootPkgLower.isEmpty() || rootPkgLower == packageName.lowercase() || evPkgLower == packageName.lowercase()) {
                AccessibilityKickCurtain.dismissImmediately()
                resetSelfWindowTrackingState()
                return false
            }
            val rootClsForIgnore = runCatching { rootNow.className?.toString().orEmpty() }.getOrDefault("")
            if (ScopedTamperGuard.isIgnoredTamperEventPure(ev.eventType, evPkgLower, rootPkgLower, rootClsForIgnore.ifEmpty { evCls })) {
                return false
            }

            val quickLower = textSnap.lowercase()
            if (ScopedTamperGuard.hasApkFileReference(quickLower)) return false
            val isTamperHost = ScopedTamperGuard.isExplicitSystemTamperHost(
                eventPkg = evPkgLower,
                rootPkg = rootPkgLower,
                className = evCls,
                textLower = quickLower
            )
            if (!isTamperHost) return false

            val appNameLower = appLabel.ifBlank { "blocker" }.lowercase()
            val adminActive = isOurAdminActive()
            val checkPkg = if (ScopedTamperGuard.isVerifiedSettingsPackage(rootPkgLower)) rootPkgLower else evPkgLower

            val clickedText = if (ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val cb = StringBuilder(textSnap)
                val src = ev.source
                if (src != null) {
                    try {
                        val sCls = src.safeClassName()?.toString().orEmpty().lowercase()
                        val scrollable = runCatching { src.isScrollable }.getOrDefault(false) ||
                            "recyclerview" in sCls || "listview" in sCls || "scrollview" in sCls
                        if (!scrollable) {
                            collectText(src, cb, 0, intArrayOf(12))
                        }
                    } finally {
                        recycleNode(src)
                    }
                }
                cb.toString()
            } else ""

            val rootCls = runCatching { rootNow?.className?.toString().orEmpty() }.getOrDefault("")
            val evClsLower = evCls.lowercase()
            val rootClsLower = rootCls.lowercase()

            // Layer 1: 0 ms Tap-Level Pre-Emption inside Settings before fragment transitions complete
            if (ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val clickedLower = clickedText.lowercase()
                val quickContextLower = "$evClsLower $rootClsLower ${textSnap.lowercase()}"
                val isStopTap = ScopedTamperGuard.isStopAccessibilityConfirmation(clickedLower, appNameLower) ||
                    ScopedTamperGuard.isStopAccessibilityConfirmation(quickContextLower, appNameLower)
                val quickGrantSafe = PermissionFlowTracker.isGrantWindowActive() &&
                    PermissionFlowTracker.isAllowedGrantScreen(
                        pkg = checkPkg,
                        cls = rootCls.ifEmpty { evCls },
                        textSnapshot = "$quickContextLower $clickedLower",
                        adminActive = adminActive
                    )
                    val isA11yTap = !quickGrantSafe && (isStopTap || ScopedTamperGuard.isBlockedAccessibilityTap(
                        clickedTextLower = clickedLower,
                        windowContextLower = quickContextLower,
                        appLabelLower = appNameLower,
                        appPkgLower = packageName.lowercase()
                    ))
                    val isAdminTap = !quickGrantSafe && adminActive && ScopedTamperGuard.isBlockedDeviceAdminTap(
                        clickedTextLower = clickedLower,
                        windowContextLower = quickContextLower,
                        appLabelLower = appNameLower,
                        appPkgLower = packageName.lowercase()
                    )
                    val isAdminStopTap = isAdminTap && (
                        ScopedTamperGuard.isDeviceAdminDeactivateConfirmation(clickedLower, appNameLower, packageName.lowercase()) ||
                            ScopedTamperGuard.isDeviceAdminDeactivateConfirmation(quickContextLower, appNameLower, packageName.lowercase())
                        )
                    val isAppInfoTap = !quickGrantSafe && !isA11yTap && !isAdminTap &&
                        ScopedTamperGuard.isBlockedAppInfoTap(
                            clickedTextLower = clickedLower,
                            windowContextLower = quickContextLower,
                            classNameLower = rootClsLower.ifEmpty { evClsLower },
                            appLabelLower = appNameLower,
                            appPkgLower = packageName.lowercase()
                        )
                    val isAppInfoStopTap = isAppInfoTap && (
                        ScopedTamperGuard.isAppInfoDestructiveDialog(clickedLower, appNameLower, packageName.lowercase()) ||
                            ScopedTamperGuard.isAppInfoDestructiveDialog(quickContextLower, appNameLower, packageName.lowercase()) ||
                            ScopedTamperGuard.isResetAppPreferencesConfirmation(quickContextLower)
                        )
                    if (isA11yTap || isAdminTap || isAppInfoTap) {
                        val isDetailTap = if (isAdminTap) {
                            "deviceadminadd" in rootClsLower || "deviceadminadd" in evClsLower ||
                                "deactivate" in clickedLower || "device admin" in quickContextLower
                        } else if (isAppInfoTap) {
                            true
                        } else {
                            "use blocker" in clickedLower || "use $appNameLower" in clickedLower ||
                                "toggleaccessibilityservice" in rootClsLower || "toggleaccessibilityservice" in evClsLower ||
                                "accessibilitydetails" in rootClsLower || "accessibilitydetails" in evClsLower ||
                                "togglefeaturepreferencefragment" in rootClsLower || "togglefeaturepreferencefragment" in evClsLower
                        }
                        val isSubTap = isAdminTap || isAppInfoTap || isDetailTap || "downloaded" in clickedLower ||
                            "installed services" in clickedLower || "accessibilityservices" in quickContextLower ||
                            "installedservices" in quickContextLower
                        val liveClickPkg = when {
                            isSettingsLockTargetPkg(evPkg, ev = ev, root = rootNow) -> evPkg
                            rootPkg.isNotEmpty() && isSettingsLockTargetPkg(rootPkg, ev = ev, root = rootNow) -> rootPkg
                            else -> rootPkg.ifEmpty { evPkg }
                        }
                        kickFromAccessibilityHard(
                            settingsPkg = liveClickPkg,
                            isStopDialog = isStopTap || isAdminStopTap || isAppInfoStopTap,
                            isBlockerDetailPage = isDetailTap,
                            isSubPage = isSubTap,
                            curtainLabel = when {
                                isAdminTap -> "Device Admin Locked"
                                isAppInfoTap -> "App Info Locked"
                                else -> null
                            }
                        )
                        return true
                    }
            }

            val rootText = collectPriorityWindowText(rootNow, maxNodes = 220)
            val combinedForGrant = "$textSnap $rootText $clickedText"
            val grantAllowed = PermissionFlowTracker.isGrantWindowActive() &&
                PermissionFlowTracker.isAllowedGrantScreen(
                    pkg = checkPkg,
                    cls = rootCls.ifEmpty { evCls },
                    textSnapshot = combinedForGrant,
                    adminActive = adminActive
                )

            val isDeviceOwner = DeviceOwnerController.isDeviceOwner(this)
            val shieldNow = BlockerStore.shield(this)
            val decision = ScopedTamperGuard.evaluate(
                ScopedTamperGuard.TamperEvalInput(
                    isDebugBuild = BuildConfig.DEBUG,
                    isProtectionActive = ProtectionStateCache.isProtectionActiveNow(this),
                    isDeviceOwnerLocked = isDeviceOwner && DeviceOwnerController.isActiveMaxLockdown(this),
                    isDeviceAdminActive = adminActive,
                    isFilteringPaused = com.blocker.engine.tamper.AccessibilityPauseState.isPausedNow(this),
                    isAdbSetupWindowActive = TamperGuardPolicy.isAdbSetupWindowActive(this),
                    isGrantWindowAllowed = grantAllowed,
                    eventPackage = evPkg,
                    rootPackage = rootPkg.ifEmpty { evPkg },
                    eventType = ev.eventType,
                    className = evCls.ifEmpty { rootCls },
                    windowTitle = textSnap,
                    nodeText = rootText,
                    clickedText = clickedText,
                    appPackage = packageName,
                    appLabel = appLabel.ifBlank { "Blocker" }
                )
            )
            if (decision is ScopedTamperGuard.TamperDecision.Block) {
                if (decision.rule == ScopedTamperGuard.TamperRule.RULE_C_ACCESSIBILITY ||
                    decision.rule == ScopedTamperGuard.TamperRule.RULE_D_DEVICE_ADMIN ||
                    decision.rule == ScopedTamperGuard.TamperRule.RULE_A_APP_INFO ||
                    decision.rule == ScopedTamperGuard.TamperRule.RULE_B_UNINSTALL
                ) {
                    val combinedLower = combinedForGrant.lowercase()
                    val isAdminRule = decision.rule == ScopedTamperGuard.TamperRule.RULE_D_DEVICE_ADMIN
                    val isAppInfoOrUninstallRule = decision.rule == ScopedTamperGuard.TamperRule.RULE_A_APP_INFO ||
                        decision.rule == ScopedTamperGuard.TamperRule.RULE_B_UNINSTALL
                    val isResetPrefs = decision.rule == ScopedTamperGuard.TamperRule.RULE_A_APP_INFO &&
                        ScopedTamperGuard.isResetAppPreferencesConfirmation(combinedLower)
                    val isStopDialog = when {
                        isAdminRule -> ScopedTamperGuard.isDeviceAdminDeactivateConfirmation(
                            combinedLower = combinedLower,
                            appLabelLower = appNameLower,
                            appPkgLower = packageName.lowercase()
                        )
                        isAppInfoOrUninstallRule -> isResetPrefs ||
                            ScopedTamperGuard.isAppInfoDestructiveDialog(
                                combinedLower = combinedLower,
                                appLabelLower = appNameLower,
                                appPkgLower = packageName.lowercase()
                            ) ||
                            ScopedTamperGuard.isThirdPartyUninstallBlockerDialog(
                                combinedLower = combinedLower,
                                classNameLower = evClsLower.ifEmpty { rootClsLower },
                                appLabelLower = appNameLower,
                                appPkgLower = packageName.lowercase()
                            ) ||
                            decision.rule == ScopedTamperGuard.TamperRule.RULE_B_UNINSTALL
                        else -> ScopedTamperGuard.isStopAccessibilityConfirmation(
                            combinedLower = combinedLower,
                            appLabelLower = appNameLower
                        )
                    }
                    val isDetail = if (isAdminRule || isAppInfoOrUninstallRule) {
                        true
                    } else {
                        "use blocker" in combinedLower || "use $appNameLower" in combinedLower ||
                            "ব্লকার ব্যবহার" in combinedLower ||
                            "toggleaccessibilityservice" in rootClsLower || "toggleaccessibilityservice" in evClsLower ||
                            "accessibilitydetails" in rootClsLower || "accessibilitydetails" in evClsLower ||
                            "togglefeaturepreferencefragment" in rootClsLower || "togglefeaturepreferencefragment" in evClsLower ||
                            "accessibilityservicewarning" in rootClsLower || "accessibilityservicewarning" in evClsLower
                    }
                    val isSubPage = isAdminRule || isAppInfoOrUninstallRule || isDetail ||
                        "downloaded apps" in combinedLower || "downloaded services" in combinedLower ||
                        "installed services" in combinedLower || ("installed apps" in combinedLower && "accessibility" in combinedLower) ||
                        "installedservices" in rootClsLower || "installedservices" in evClsLower ||
                        "accessibilityshortcut" in rootClsLower || "accessibilityshortcut" in evClsLower ||
                        ("subsettings" in rootClsLower && "accessibilitysettings" !in rootClsLower) ||
                        ("subsettings" in evClsLower && "accessibilitysettings" !in evClsLower)
                    val liveDecisionPkg = when {
                        isSettingsLockTargetPkg(evPkg, ev = ev, root = rootNow) -> evPkg
                        rootPkg.isNotEmpty() && isSettingsLockTargetPkg(rootPkg, ev = ev, root = rootNow) -> rootPkg
                        else -> rootPkg.ifEmpty { evPkg }
                    }
                    kickFromAccessibilityHard(
                        settingsPkg = liveDecisionPkg,
                        isStopDialog = isStopDialog,
                        isBlockerDetailPage = isDetail,
                        isSubPage = isSubPage,
                        curtainLabel = when {
                            isAdminRule -> "Device Admin Locked"
                            isResetPrefs -> "Reset Options Locked"
                            isAppInfoOrUninstallRule -> "App Info Locked"
                            else -> null
                        }
                    )
                    return true
                }
                if (decision.rule == ScopedTamperGuard.TamperRule.RULE_F_DEBUGGING) {
                    return handleDebuggingRuleInPlace(rootNow, rootPkg.ifEmpty { evPkg }, ev)
                }
                if (isDeviceOwner || !shieldNow) {
                    return false
                }
                val combinedLowerForTamper = combinedForGrant.lowercase()
                val isResetPrefs = decision.rule == ScopedTamperGuard.TamperRule.RULE_A_APP_INFO &&
                    ScopedTamperGuard.isResetAppPreferencesConfirmation(combinedLowerForTamper)
                val isFinalDialog = ScopedTamperGuard.isFinalDestructiveTamperDialog(
                    rule = decision.rule,
                    combinedLower = combinedLowerForTamper,
                    appLabelLower = appNameLower,
                    appPkgLower = packageName.lowercase()
                )
                BlockerStore.incr(this, "tamper")
                val isBn = isBangla()
                val (title, msg) = when (decision.rule) {
                    ScopedTamperGuard.TamperRule.RULE_A_APP_INFO ->
                        if (isResetPrefs) {
                            (if (isBn) "অ্যাপ পছন্দ রিসেট লক করা" else "Reset App Preferences Locked") to
                                (if (isBn) "সুরক্ষা মোড চালু থাকা অবস্থায় অ্যাপ পছন্দ রিসেট করা যাবে না।"
                                else "Resetting app preferences is locked while Protection Mode is active.")
                        } else {
                            (if (isBn) "অ্যাপ তথ্য সুরক্ষিত" else "App Info Protected") to
                                (if (isBn) "সুরক্ষা মোড চালু থাকা অবস্থায় Blocker অ্যাপ সেটিংস খোলা যাবে না।"
                                else "Blocker App Info is locked while Protection Mode is active.")
                        }
                    ScopedTamperGuard.TamperRule.RULE_B_UNINSTALL ->
                        (if (isBn) "আনইনস্টল সুরক্ষা সক্রিয়" else "Uninstall Protected") to
                            (if (isBn) "সুরক্ষা মোড চালু থাকা অবস্থায় Blocker আনইনস্টল করা যাবে না।"
                            else "Blocker cannot be uninstalled while Protection Mode is active.")
                    ScopedTamperGuard.TamperRule.RULE_C_ACCESSIBILITY ->
                        (if (isBn) "অ্যাক্সেসিবিলিটি সুরক্ষিত" else "Accessibility Protected") to
                            (if (isBn) "সুরক্ষা মোড চালু থাকা অবস্থায় Accessibility বন্ধ করা যাবে না।"
                            else "Accessibility Service cannot be turned off while Protection Mode is active.")
                    ScopedTamperGuard.TamperRule.RULE_D_DEVICE_ADMIN ->
                        (if (isBn) "ডিভাইস অ্যাডমিন সুরক্ষিত" else "Device Admin Protected") to
                            (if (isBn) "সুরক্ষা মোড চালু থাকা অবস্থায় Device Admin নিষ্ক্রিয় করা যাবে না।"
                            else "Device Administrator cannot be deactivated while Protection Mode is active.")
                    ScopedTamperGuard.TamperRule.RULE_E_DATE_TIME ->
                        (if (isBn) "তারিখ ও সময় সেটিংস লক করা" else "Date & Time Settings Locked") to
                            (if (isBn) "সুরক্ষা চালু থাকা অবস্থায় তারিখ ও সময় পরিবর্তন করা যাবে না।"
                            else "Date & Time settings cannot be opened while Protection Mode is active.")
                    ScopedTamperGuard.TamperRule.RULE_F_DEBUGGING ->
                        (if (isBn) "ডেভেলপার ও ডিবাগিং লক করা" else "Developer & Debugging Locked") to
                            (if (isBn) "সুরক্ষা চালু থাকা অবস্থায় Developer Options ও ডিবাগিং লক করা।"
                            else "Developer Options and debugging are locked while Protection Mode is active.")
                }
                executePriorityTamperKick(
                    title = title,
                    message = msg,
                    cancelAndBackFirst = isResetPrefs || isFinalDialog || decision.rule == ScopedTamperGuard.TamperRule.RULE_B_UNINSTALL || decision.rule == ScopedTamperGuard.TamperRule.RULE_D_DEVICE_ADMIN,
                    triggerPanicLock = isFinalDialog
                )
                return true
            }
        } finally {
            recycleNode(rootNow)
        }
        return false
    }

    private fun collectPriorityWindowText(root: AccessibilityNodeInfo?, maxNodes: Int = 220): String {
        if (root == null) return ""
        val sb = StringBuilder()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < maxNodes) {
            val node = queue.removeFirst()
            visited++
            runCatching {
                val t = node.text?.toString()
                if (!t.isNullOrBlank()) sb.append(t).append(' ')
                val cd = node.contentDescription?.toString()
                if (!cd.isNullOrBlank()) sb.append(cd).append(' ')
                val count = node.childCount
                for (i in 0 until count) {
                    node.getChild(i)?.let { queue.add(it) }
                }
            }
            if (node !== root) {
                runCatching { node.safeRecycle() }
            }
        }
        while (queue.isNotEmpty()) {
            val leftover = queue.removeFirst()
            if (leftover !== root) runCatching { leftover.safeRecycle() }
        }
        return sb.toString()
    }

    private fun triggerImmediateTouchShieldHome() {
        val action = Runnable {
            runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
            main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }, 120L)
            runCatching {
                TamperShieldManager.showInstantShield(this@BlockerAccessibilityService, 700L)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            main.post(action)
        }
    }

    private fun executePriorityTamperKick(
        title: String,
        message: String,
        cancelAndBackFirst: Boolean = false,
        triggerPanicLock: Boolean = false
    ) {
        val action = Runnable {
            val stdActive = !DeviceOwnerController.isDeviceOwner(this@BlockerAccessibilityService) &&
                ProtectionStateCache.isProtectionActiveNow(this@BlockerAccessibilityService)
            if (stdActive) {
                AccessibilityKickCurtain.showAndAutoDismiss(
                    service = this@BlockerAccessibilityService,
                    durationMs = AccessibilityKickCurtain.DEFAULT_DURATION_MS
                )
            }
            if (cancelAndBackFirst) {
                runCatching { autoCancelDialog(rootInActiveWindow) }
                runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
            }
            runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
            main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }, 120L)
            runCatching {
                TamperShieldManager.showInstantShield(this@BlockerAccessibilityService, 700L)
            }
            runCatching {
                TamperCurtainOverlay.showBriefly(
                    context = this@BlockerAccessibilityService,
                    title = title,
                    message = message,
                    onGoHome = { runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }
                )
            }
            if (triggerPanicLock && stdActive) {
                StandardModePanicLock.triggerIfAllowed(this@BlockerAccessibilityService)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            main.post(action)
        }
    }

    @Volatile
    private var lastA11yKickElapsedMs = 0L

    private fun isUserCurrentlyOnDebuggingScreenNow(): Boolean {
        if (!isSettingsPkg(currentFgPkg.orEmpty())) return false
        val root = runCatching { rootInActiveWindow }.getOrNull()
        try {
            if (root != null) {
                val rPkg = root.packageName?.toString().orEmpty()
                val rCls = root.safeClassName()?.toString().orEmpty()
                if (isSettingsPkg(rPkg) && isCurrentlyDevOrDebuggingScreen(root, "", rCls)) {
                    return true
                }
            }
        } finally {
            recycleNode(root)
        }
        return TamperGuardPolicy.isDevOrDebuggingClassName(lastSettingsWindowClass)
    }

    private fun enforceDebuggingInPlaceNow() {
        val action = Runnable {
            if (!shouldProtectDebugging() || isProtectedSelfTamperContextNow()) return@Runnable
            val root = runCatching { rootInActiveWindow }.getOrNull() ?: return@Runnable
            try {
                val rPkg = root.packageName?.toString().orEmpty()
                if (rPkg == packageName || isProtectedSelfTamperContext(root, null, rPkg)) return@Runnable
                handleDebuggingRuleInPlace(root, rPkg, null)
            } finally {
                recycleNode(root)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            main.post(action)
        }
    }

    private fun handleDebuggingRuleInPlace(
        rootNow: AccessibilityNodeInfo?,
        activePkg: String,
        ev: AccessibilityEvent?
    ): Boolean {
        if (!shouldProtectDebugging()) return false
        if (checkAdbConfirmationDialog(ev, activePkg)) {
            if (isAutoDisableAdbModeActive() && !isProtectedSelfTamperContext(rootNow, ev, activePkg)) {
                autoDisableSawSettings = true
                triggerAutoDisableAdbStep()
            }
            return true
        }
        if (isAutoDisableAdbModeActive()) {
            if (isSettingsPkg(activePkg)) autoDisableSawSettings = true
            if (rootNow != null && !isProtectedSelfTamperContext(rootNow, ev, activePkg)) {
                stepAutoDisableAdbOnRoot(rootNow)
            }
            return true
        }
        if (DebuggingEnforcementController.shouldTemporarilyAllowDeveloperOptionsForShutoff(this)) {
            return false
        }
        TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
        if (rootNow != null && !isProtectedSelfTamperContext(rootNow, ev, activePkg)) {
            enforceDevOrDebuggingScreenBlock(ev, activePkg, rootNow)
        }
        return true
    }

    private fun clickStopDialogCancelOnActiveRoot() {
        val active = runCatching { rootInActiveWindow }.getOrNull() ?: return
        try {
            val cancelById = active.findAccessibilityNodeInfosByViewId("android:id/button2")
                ?.firstOrNull { it.isClickable }
            if (cancelById != null) {
                cancelById.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                cancelById.safeRecycle()
                return
            }
            for (label in arrayOf("Cancel", "No", "বাতিল", "Cancelar")) {
                val match = active.findAccessibilityNodeInfosByText(label)?.firstOrNull {
                    it.isClickable && it.text?.toString()?.trim()?.equals(label, ignoreCase = true) == true
                }
                if (match != null) {
                    match.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    match.safeRecycle()
                    return
                }
            }
            autoCancelDialog(active)
        } finally {
            recycleNode(active)
        }
    }

    private fun closeSettingsAfterKick(packagesToKill: List<String>) {
        val fgRoot = runCatching { rootInActiveWindow }.getOrNull()
        val fgPkgLower = try {
            fgRoot?.packageName?.toString()?.trim()?.lowercase().orEmpty()
        } finally {
            recycleNode(fgRoot)
        }
        if (fgPkgLower.isNotEmpty() &&
            (ScopedTamperGuard.isVerifiedSettingsPackage(fgPkgLower) || isSettingsLockTargetPkg(fgPkgLower))
        ) {
            return
        }
        val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        for (pkg in packagesToKill) {
            runCatching { am.killBackgroundProcesses(pkg) }
        }
    }

    @Volatile
    private var lastSettingsPenaltyBannerElapsedMs = 0L

    private fun kickSettingsDuringPenaltyCooldown(
        settingsPkg: String,
        decision: TamperKickDispatcher.DualSourceSettingsLockDecision? = null
    ) {
        val livePkg = settingsPkg.trim()
        if (livePkg.isEmpty()) return
        val action = Runnable {
            if (!isScreenInteractive || isDeviceKeyguardLocked()) return@Runnable
            if (!AccessibilityPenaltyController.isSettingsLockActive(this@BlockerAccessibilityService)) return@Runnable

            val nowEl = SystemClock.elapsedRealtime()
            val remMs = AccessibilityPenaltyController.getSettingsLockRemainingMs(this@BlockerAccessibilityService, nowEl)
            if (remMs <= 0L) return@Runnable
            val remFormatted = AccessibilityPenaltyController.formatRemainingTime(remMs)
            val lockBannerText = "Settings Locked — $remFormatted remaining"
            val curtainDur = decision?.curtainDurationMs ?: TamperKickDispatcher.SETTINGS_LOCK_CURTAIN_DURATION_MS

            AccessibilityKickCurtain.showAndAutoDismiss(
                service = this@BlockerAccessibilityService,
                durationMs = curtainDur,
                message = lockBannerText
            )
            AccessibilityToggleMuteOverlay.hide()

            val canDirectHomeNow = decision?.shouldPerformDirectHomeNow ?: (
                lastDirectSettingsLockHomeElapsedMs <= 0L ||
                    nowEl < lastDirectSettingsLockHomeElapsedMs ||
                    (nowEl - lastDirectSettingsLockHomeElapsedMs) >= TamperKickDispatcher.DIRECT_SETTINGS_HOME_COOLDOWN_MS
                )

            if (canDirectHomeNow) {
                lastDirectSettingsLockHomeElapsedMs = nowEl
                runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
            }

            val killTargets = decision?.killTargets?.takeIf { it.isNotEmpty() } ?: OemPackageResolver.settingsProcessesToKill(
                liveSettingsPkg = livePkg,
                ownPackage = packageName,
                dynamicSettingsLower = OemPackageResolver.getSettingsPackages(this@BlockerAccessibilityService)
            )

            fun verifyAndKickIfStillSettings() {
                if (!isScreenInteractive || isDeviceKeyguardLocked()) return
                if (!AccessibilityPenaltyController.isSettingsLockActive(this@BlockerAccessibilityService)) return
                val checkRoot = runCatching { rootInActiveWindow }.getOrNull()
                val stillSettings = try {
                    val fg = checkRoot?.packageName?.toString()?.trim().orEmpty()
                    fg.isNotEmpty() && (
                        OemPackageResolver.isSettingsPackage(this@BlockerAccessibilityService, fg) ||
                            isSettingsLockTargetPkg(fg, ev = null, root = checkRoot)
                        )
                } finally {
                    recycleNode(checkRoot)
                }
                if (stillSettings) {
                    val vRem = AccessibilityPenaltyController.getSettingsLockRemainingMs(this@BlockerAccessibilityService)
                    val vMsg = "Settings Locked — ${AccessibilityPenaltyController.formatRemainingTime(vRem)} remaining"
                    AccessibilityKickCurtain.showAndAutoDismiss(
                        service = this@BlockerAccessibilityService,
                        durationMs = TamperKickDispatcher.SETTINGS_LOCK_CURTAIN_DURATION_MS,
                        message = vMsg
                    )
                    lastDirectSettingsLockHomeElapsedMs = SystemClock.elapsedRealtime()
                    runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                    if (killTargets.isNotEmpty()) {
                        main.postDelayed({ closeSettingsAfterKick(killTargets) }, 180L)
                    }
                }
            }

            pendingSettingsVerify1Runnable?.let { main.removeCallbacks(it) }
            pendingSettingsVerify2Runnable?.let { main.removeCallbacks(it) }
            pendingSettingsBgKillRunnable?.let { main.removeCallbacks(it) }

            val v1 = Runnable {
                pendingSettingsVerify1Runnable = null
                verifyAndKickIfStillSettings()
            }
            pendingSettingsVerify1Runnable = v1
            main.postDelayed(v1, decision?.verifyStep1DelayMs ?: TamperKickDispatcher.SETTINGS_VERIFY_STEP1_DELAY_MS)

            if (killTargets.isNotEmpty()) {
                val killTask = Runnable {
                    pendingSettingsBgKillRunnable = null
                    closeSettingsAfterKick(killTargets)
                }
                pendingSettingsBgKillRunnable = killTask
                main.postDelayed(killTask, decision?.bgKillDelayMs ?: TamperKickDispatcher.SETTINGS_BG_KILL_DELAY_MS)
            }

            val v2 = Runnable {
                pendingSettingsVerify2Runnable = null
                verifyAndKickIfStillSettings()
            }
            pendingSettingsVerify2Runnable = v2
            main.postDelayed(v2, decision?.verifyStep2DelayMs ?: TamperKickDispatcher.SETTINGS_VERIFY_STEP2_DELAY_MS)

            if (lastSettingsPenaltyBannerElapsedMs <= 0L || (nowEl - lastSettingsPenaltyBannerElapsedMs) >= 1_500L) {
                lastSettingsPenaltyBannerElapsedMs = nowEl
                TamperCurtainOverlay.showBriefly(
                    context = this@BlockerAccessibilityService,
                    title = "Settings Locked (15m Penalty)",
                    message = lockBannerText,
                    onGoHome = { runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }
                )
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            main.post(action)
        }
    }

    private fun kickFromAccessibilityHard(
        settingsPkg: String = "",
        isStopDialog: Boolean = false,
        isBlockerDetailPage: Boolean = false,
        isSubPage: Boolean = isBlockerDetailPage,
        curtainLabel: String? = null
    ) {
        val action = Runnable {
            if (!isScreenInteractive || isDeviceKeyguardLocked()) return@Runnable
            val nowEl = SystemClock.elapsedRealtime()
            val liveSettingsPkg = settingsPkg.trim().ifEmpty {
                val liveRoot = runCatching { rootInActiveWindow }.getOrNull()
                try {
                    liveRoot?.packageName?.toString()?.trim().orEmpty()
                } finally {
                    recycleNode(liveRoot)
                }
            }
            val remBefore = AccessibilityPenaltyController.getSettingsLockRemainingMs(this@BlockerAccessibilityService, nowEl)
            val resolvedCurtainMsg = when {
                remBefore > 0L -> "Settings Locked — ${AccessibilityPenaltyController.formatRemainingTime(remBefore)} remaining"
                !curtainLabel.isNullOrBlank() -> curtainLabel
                else -> "Accessibility Settings Locked"
            }
            val nextTs = ScopedTamperGuard.executeAccessibilitySettingsKick(
                isStopDialog = isStopDialog,
                isSubPage = isBlockerDetailPage || isSubPage,
                settingsPkg = liveSettingsPkg,
                ownPackage = packageName,
                nowElapsedMs = nowEl,
                lastKickElapsedMs = lastA11yKickElapsedMs,
                showCurtain = {
                    AccessibilityKickCurtain.showAndAutoDismiss(
                        service = this@BlockerAccessibilityService,
                        durationMs = TamperKickDispatcher.SETTINGS_LOCK_CURTAIN_DURATION_MS,
                        message = resolvedCurtainMsg
                    )
                },
                clickStopDialogCancel = {
                    runCatching { clickStopDialogCancelOnActiveRoot() }
                },
                performBack = {
                    AccessibilityToggleMuteOverlay.hide()
                    runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                },
                performHome = {
                    AccessibilityToggleMuteOverlay.hide()
                    val kickTarget = liveSettingsPkg.ifEmpty { "com.android.settings" }
                    TamperKickDispatcher.dispatchKick(
                        service = this@BlockerAccessibilityService,
                        currentForegroundPkg = kickTarget,
                        isConfirmationDialog = isStopDialog,
                        imePackagesLower = cachedImePackages
                    )
                    val strikeBefore = AccessibilityPenaltyController.getWarningCount(this@BlockerAccessibilityService, nowEl)
                    val outcome = AccessibilityPenaltyController.onAccessibilityTamperDetected(
                        context = this@BlockerAccessibilityService,
                        nowElapsedMs = nowEl
                    )
                    val strikeAfter = AccessibilityPenaltyController.getWarningCount(this@BlockerAccessibilityService, nowEl)
                    AccessibilityPenaltyController.recordDiagnostic(
                        context = this@BlockerAccessibilityService,
                        entry = AccessibilityPenaltyController.TamperDiagnosticEntry(
                            timestamp = System.currentTimeMillis(),
                            packageName = kickTarget,
                            windowClass = runCatching { rootInActiveWindow?.className?.toString().orEmpty() }.getOrDefault(""),
                            windowType = -1,
                            eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                            detectionRule = if (isStopDialog) "STOP_ACCESSIBILITY_DIALOG" else "SETTINGS_TAMPER_KICK",
                            reason = "Settings/Accessibility tamper kick",
                            strikeBefore = strikeBefore,
                            strikeAfter = strikeAfter,
                            actionTaken = outcome.javaClass.simpleName
                        )
                    )
                    when (outcome) {
                        is AccessibilityPenaltyController.PenaltyOutcome.INITIAL_LOCK_15M,
                        is AccessibilityPenaltyController.PenaltyOutcome.WARNING_1_OF_3,
                        is AccessibilityPenaltyController.PenaltyOutcome.WARNING_2_OF_3,
                        is AccessibilityPenaltyController.PenaltyOutcome.WARNING_3_OF_3,
                        is AccessibilityPenaltyController.PenaltyOutcome.ACTIVATE_STRICT_FOCUS_1H -> {
                            BlockerStore.incr(this@BlockerAccessibilityService, "tamper")
                            AccessibilityPenaltyController.savePendingPostUnlockBanner(
                                context = this@BlockerAccessibilityService,
                                outcome = outcome
                            )
                            scheduleFreshStrikeDelayedLock(outcome)
                        }
                        is AccessibilityPenaltyController.PenaltyOutcome.SETTINGS_ALREADY_LOCKED -> {
                            val remFormatted = AccessibilityPenaltyController.formatRemainingTime(outcome.remainingMs)
                            BlockedFullPageOverlay.show(
                                service = this@BlockerAccessibilityService,
                                heading = if (isBangla()) "সেটিংস লক করা" else "Settings Locked",
                                subtitle = "Settings Locked — $remFormatted remaining",
                                subheading = getProtectionActiveSubheading(),
                                blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "Settings Locked ($remFormatted)"),
                                isWarningAccent = true,
                                isLockIcon = true,
                                foregroundPackage = kickTarget
                            )
                        }
                        else -> Unit
                    }

                    // Mirror launch-animation verification checks (160ms / 380ms) & background reset (260ms)
                    val verifyTargets = OemPackageResolver.settingsProcessesToKill(
                        liveSettingsPkg = kickTarget,
                        ownPackage = packageName,
                        dynamicSettingsLower = OemPackageResolver.getSettingsPackages(this@BlockerAccessibilityService)
                    )
                    fun verifyNotStillInSettings() {
                        if (!isScreenInteractive || isDeviceKeyguardLocked()) return
                        if (!ProtectionStateCache.isProtectionActiveNow(this@BlockerAccessibilityService)) return
                        val checkRoot = runCatching { rootInActiveWindow }.getOrNull()
                        val stillInSettings = try {
                            val fg = checkRoot?.packageName?.toString()?.trim().orEmpty()
                            fg.isNotEmpty() && isSettingsLockTargetPkg(fg, ev = null, root = checkRoot)
                        } finally {
                            recycleNode(checkRoot)
                        }
                        if (stillInSettings) {
                            lastDirectSettingsLockHomeElapsedMs = SystemClock.elapsedRealtime()
                            runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                            if (verifyTargets.isNotEmpty()) {
                                main.postDelayed({ closeSettingsAfterKick(verifyTargets) }, 180L)
                            }
                        }
                    }
                    pendingSettingsVerify1Runnable?.let { main.removeCallbacks(it) }
                    pendingSettingsVerify2Runnable?.let { main.removeCallbacks(it) }
                    pendingSettingsVerify1Runnable = Runnable {
                        pendingSettingsVerify1Runnable = null
                        verifyNotStillInSettings()
                    }.also { main.postDelayed(it, TamperKickDispatcher.SETTINGS_VERIFY_STEP1_DELAY_MS) }
                    pendingSettingsVerify2Runnable = Runnable {
                        pendingSettingsVerify2Runnable = null
                        verifyNotStillInSettings()
                    }.also { main.postDelayed(it, TamperKickDispatcher.SETTINGS_VERIFY_STEP2_DELAY_MS) }
                },
                scheduleBackgroundKill = { _, pkgsToKill ->
                    pendingSettingsBgKillRunnable?.let { main.removeCallbacks(it) }
                    pendingSettingsBgKillRunnable = Runnable {
                        pendingSettingsBgKillRunnable = null
                        closeSettingsAfterKick(pkgsToKill)
                    }.also { main.postDelayed(it, TamperKickDispatcher.SETTINGS_BG_KILL_DELAY_MS) }
                }
            )
            lastA11yKickElapsedMs = nextTs
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            action.run()
        } else {
            main.post(action)
        }
    }

    private fun kickAccessibilitySettingsToHome(isStopDialog: Boolean, settingsPkg: String = "") {
        kickFromAccessibilityHard(
            settingsPkg = settingsPkg,
            isStopDialog = isStopDialog,
            isBlockerDetailPage = isStopDialog,
            isSubPage = true
        )
    }

    private fun processScanRequest(req: ScanRequest) {
        try {
            val pkg = req.packageName
            @Suppress("DEPRECATION")
            val ev = AccessibilityEvent.obtain(req.eventType).apply {
                packageName = pkg
                className = req.className
                if (req.textSnapshot.isNotEmpty()) {
                    text.add(req.textSnapshot)
                }
            }

            // Track last active non-system application package
            if (!isEssentialSystemOrNavigationPackage(pkg, labelOf(pkg))) {
                lastActiveAppPackage = pkg
            }

            // 0. Top-priority defense: Check if Power Menu Dialog is showing over any app
            if (checkPowerMenuDialog(ev, pkg)) return

            // 1. Absolute zero-lag safety boundary:
            // If foreground active window belongs to Blocker:
            // The user is inside Blocker! NEVER kick, evaluate, or tamper-check our own app!
            val activeRootPkg = runCatching {
                val r = rootInActiveWindow
                val p = r?.packageName?.toString()
                recycleNode(r)
                p
            }.getOrNull()
            if (activeRootPkg == packageName) {
                resetSelfWindowTrackingState()
                return
            }

            if (previousEventPkg == packageName) {
                lastBlockerExitTime = SystemClock.uptimeMillis()
                lastBlockerExitElapsed = SystemClock.elapsedRealtime()
            }
            previousEventPkg = pkg

            if (isAutoDisableAdbModeActive() &&
                autoDisableSawSettings &&
                ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                !isSettingsPkg(pkg) &&
                pkg != packageName &&
                pkg != "android" &&
                pkg != "com.android.systemui"
            ) {
                stopAutoDisableAdbFlow(recordCooldown = true)
            }

            val isPenaltyFocusActive = AccessibilityPenaltyController.isStrictPenaltyFocusActive(this)
            if (isPenaltyFocusActive) {
                if (!OemPackageResolver.isStage4FocusExemptPackage(this, pkg) &&
                    FocusEnforcer.evaluateAndEnforce(this, ev)
                ) {
                    return
                }
            }

            // Zero-Kick Permission Grant Window (strictly scoped to allowed grant screens;
            // HARD SECURITY BOUNDARY inside isAllowedGrantScreen blocks Uninstall, PackageInstaller,
            // Device Admin deactivation, Blocker App Info/Clear Data/Force Stop, Dev Options, Date & Time)
            if (PermissionFlowTracker.isGrantWindowActive() &&
                PermissionFlowTracker.isAllowedGrantScreen(pkg, req.className, req.textSnapshot, isOurAdminActive())
            ) {
                return
            }

            // LAYER 1 ZERO-RACE ANTI-TAMPER FAST-PATH:
            // Skipped when Device Owner is active (mute buttons in-place instead).
            if (!DeviceOwnerController.isDeviceOwner(this)) {
                if (isSettingsPkg(pkg) || pkg == "android" || pkg == "com.android.systemui") {
                    if (handleZeroRaceSettingsFastPath(ev, pkg)) {
                        return
                    }
                    if (ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                        ev.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
                        ev.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                        return
                    }
                }
            }

            val isFilteringPaused = runCatching {
                com.blocker.engine.tamper.AccessibilityPauseState.isPausedNow(this)
            }.getOrDefault(false)

            // --- CRITICAL ZERO-LAG FOCUS MODE ENFORCEMENT ON EVERY EVENT ---
            val focusExemptNow = if (isPenaltyFocusActive) {
                OemPackageResolver.isStage4FocusExemptPackage(this, pkg)
            } else {
                SystemExemptions.isNeverBlockPackage(this, pkg) || isFilteringPaused
            }
            if (focusExemptNow) {
                // Exempt
            } else if (FocusEnforcer.evaluateAndEnforce(this, ev)) {
                return
            }

            // 2b. Fast-path scroll handling: outside Settings, ignore TYPE_VIEW_SCROLLED completely
            if (ev.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && !isSettingsPkg(pkg)) {
                return
            }

            // 2c. Instant Instagram search keyword interception BEFORE TYPE_VIEW_TEXT_CHANGED is dropped
            val isInstagramPkg = (pkg == "com.instagram.android" || pkg == "com.instagram.lite")
            if (!isFilteringPaused &&
                isInstagramPkg &&
                ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED &&
                BlockerStore.active(this)
            ) {
                if (checkInstagramKeywordSearch(pkg, ev)) return
            }

            // Determine foreground browser candidate from either event package or active root window package
            val browserPkg = when {
                isBrowserForScanning(pkg) -> pkg
                !activeRootPkg.isNullOrBlank() &&
                    !MessagingAppExclusions.isExcludedMessagingApp(this, pkg) &&
                    isBrowserForScanning(activeRootPkg) -> activeRootPkg
                else -> null
            }

            // 3. Drop low-value text/focus/selection events outside Settings & Browsers
            if (ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED ||
                ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_TRAVERSED_AT_MOVEMENT_GRANULARITY ||
                ev.eventType == AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) {
                return
            }
            if ((ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                    ev.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) &&
                browserPkg == null
            ) {
                return
            }

            // Fast-path throttling on TYPE_WINDOW_CONTENT_CHANGED:
            // Never throttle TYPE_WINDOW_STATE_CHANGED, TYPE_VIEW_TEXT_CHANGED, TYPE_VIEW_FOCUSED, TYPE_VIEW_CLICKED, etc.
            // Never throttle active browser windows, social media, settings, installer, or launcher.
            if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
                val isExemptFromContentThrottle = browserPkg != null ||
                    isBrowserForScanning(pkg) ||
                    BrowserRegistry.isDefaultApprovedPackage(pkg) ||
                    pkg == "com.facebook.katana" || pkg == "com.facebook.lite" ||
                    pkg == "com.instagram.android" || pkg == "com.instagram.lite" ||
                    pkg == "com.google.android.youtube" ||
                    pkg == "com.reddit.frontpage" || pkg in GRANULAR_TARGET_PKGS ||
                    isSettingsPkg(pkg) || isInstallerPkg(pkg) || isLauncherPkg(pkg) ||
                    pkg.contains("permissioncontroller") || pkg == "android"
                if (!isExemptFromContentThrottle) {
                    val nowUptime = SystemClock.uptimeMillis()
                    if (nowUptime - lastContentChangedScanTime < 150L) {
                        return
                    }
                    lastContentChangedScanTime = nowUptime
                }
            }

            // Clear tracked settings window class whenever leaving Settings
            if (!isSettingsPkg(pkg) && pkg != "android" && pkg != "com.android.systemui") {
                lastSettingsWindowClass = ""
            }

            // Cleanly dismiss shield whenever we are settled on a launcher screen
            if (isLauncherPkg(pkg)) {
                if (!TamperShieldManager.isWithinShieldHoldWindow()) {
                    TamperShieldManager.hideShield()
                }
                lastSettingsWindowClass = ""
            }

            // --- BANKING APPS EXEMPTION (overridden during Stage 4 Total Focus Mode) ---
            if (pkg in BANKING_PACKAGES && !isPenaltyFocusActive) {
                return
            }

            // --- TOP-PRIORITY DND ACCESS GATE (Before Scoped Tamper Guard, Native Engine, and AppInfo checks) ---
            val (isDndFlow, dndAllowed) = evaluateDndFlowAccess(pkg, ev, runCatching { rootInActiveWindow }.getOrNull())
            if (isDndFlow) {
                if (dndAllowed) return
                if (selfProtectionActive() || BlockerStore.studyActive(this)) {
                    autoCancelDialog(rootInActiveWindow)
                    pollKick(if (isBangla()) "সুরক্ষা বা স্টাডি মোড চলাকালীন DND অনুমতি বন্ধ করা যাবে না।" else "Do Not Disturb access for Blocker cannot be modified while Protection or Study Mode is active.")
                    return
                }
            }

            // --- TOP-PRIORITY NOTIFICATION ACCESS GATE (Before Scoped Tamper Guard, Native Engine, and AppInfo checks) ---
            val (isNotifFlow, notifAllowed) = evaluateNotificationAccessFlowAccess(pkg, ev, runCatching { rootInActiveWindow }.getOrNull())
            if (isNotifFlow) {
                if (notifAllowed) return
                if (selfProtectionActive() || BlockerStore.studyActive(this) || BlockerStore.focusActive(this)) {
                    TamperShieldManager.showInstantShield(this)
                    autoCancelDialog(rootInActiveWindow)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    kickToHome()
                    BlockerStore.incr(this, "tamper")
                    BlockedFullPageOverlay.show(
                        service = this,
                        heading = getTamperHeading(),
                        subtitle = if (isBangla()) "নোটিফিকেশন অ্যাক্সেস সুরক্ষিত" else "Notification access is protected.",
                        subheading = getProtectionActiveSubheading(),
                        blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "Notification Access"),
                        isWarningAccent = true,
                        isLockIcon = true,
                        foregroundPackage = pkg
                    )
                    pollKick(if (isBangla()) "সুরক্ষা বা ফোকাস মোড চলাকালীন নোটিফিকেশন অ্যাক্সেস পরিবর্তন করা যাবে না।" else "Notification access for Blocker cannot be modified while Protection or Focus Mode is active.")
                    return
                }
            }

            // --- 0MS TOP-PRIORITY DEFENSE: Scoped Tamper Guard for Blocker / Prachir ---
            if (selfProtectionActive()) {
                if (checkScopedTamperGuard(ev, pkg)) return
            }

            // --- 0MS TOP-PRIORITY INTERCEPT: Launcher press-and-hold & shortcut protection ---
            if (guardLauncherInstant(ev, pkg)) return

            // --- NATIVE C++20 ZERO-GC ENGINE: Microsecond UI Tree & Tamper Evaluation ---
            if (!isFilteringPaused && evaluateScreenWithNativeEngine(ev, pkg)) return

            // INSTANT PRIORITY INTERCEPT: Blocked apps, adult APKs/clones/PWAs & Unapproved Browsers (paused during 10-min filtering pause)
            val protectionActiveNow = isProtectionActiveNow()
            if (!isFilteringPaused && protectionActiveNow &&
                (pkg in apps || com.blocker.data.AdultAppBlockEngine.isPackageBlocked(this, pkg))
            ) {
                hit(
                    "apps",
                    getFearAllahHeading(),
                    formatBlockedAppBody(pkg),
                    getFearAllahSubheading(),
                    pkg,
                    getAstaghfirullahButton(),
                    BlockReason(BlockCategory.BLOCKED_APP, labelOf(pkg))
                )
                return
            }
            val disallowedTargetPkg = when {
                BrowserRegistry.isDisallowedBrowser(this, pkg) -> pkg
                browserPkg != null && BrowserRegistry.isDisallowedBrowser(this, browserPkg) -> browserPkg
                else -> null
            }
            if (!isFilteringPaused && disallowedTargetPkg != null) {
                hit(
                    "apps",
                    if (isBangla()) "অননুমোদিত ব্রাউজার ব্লক করা হয়েছে" else "Unapproved Browser Blocked",
                    if (isBangla()) "${labelOf(disallowedTargetPkg)} অনুমোদিত ব্রাউজার তালিকায় নেই। সুরক্ষা মোড চালু থাকা অবস্থায় কেবল অনুমোদিত ব্রাউজার ব্যবহার করা যাবে।"
                    else "${labelOf(disallowedTargetPkg)} is not in your Approved Browsers list. Only whitelisted browsers are allowed while Protection Mode is active.",
                    getFearAllahSubheading(),
                    disallowedTargetPkg,
                    getAstaghfirullahButton(),
                    BlockReason(BlockCategory.BLOCKED_APP, "Unapproved Browser Blocked")
                )
                return
            }

            // --- 0MS ZERO-LATENCY BROWSER GATEKEEPER: Instant URL + Keyword + SafeSearch check ---
            var browserAlreadyChecked = false
            if (!isFilteringPaused && protectionActiveNow) {
                if (browserPkg != null) {
                    browserAlreadyChecked = true
                    if (checkBrowserFast(browserPkg, ev)) return
                }
                // Keystroke & focus events on browsers have been fully inspected by checkBrowserFast; exit cleanly
                if (browserPkg != null &&
                    (ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                        ev.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED)
                ) {
                    return
                }
            }

            val isClickOrState = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                ev.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED ||
                ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED

            // --- TOP-PRIORITY DEFENSE: Intercept Reddit & Granular Targets directly ---
            if (!isFilteringPaused && pkg == "com.reddit.frontpage") {
                if (checkRedditInterception(ev)) return
            }
            if (!isFilteringPaused && pkg in GRANULAR_TARGET_PKGS) {
                if (checkGranularInterception(pkg, ev)) return
                if (isInstagramPkg && BlockerStore.active(this)) {
                    if (checkInstagramKeywordSearch(pkg, ev)) return
                }
            }

            val now = System.currentTimeMillis()
            // Throttle rapid WINDOW_CONTENT_CHANGED events outside settings to eliminate scroll/animation lag
            if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED && !isSettingsPkg(pkg) && !isInstallerPkg(pkg)) {
                val lastEv = lastEventTime[pkg] ?: 0L
                val throttleMs = when (pkg) {
                    "com.reddit.frontpage" -> 150L
                    in GRANULAR_TARGET_PKGS -> 120L
                    else -> 200L
                }
                if (now - lastEv < throttleMs) return
            }
            lastEventTime[pkg] = now

            if (pkg != packageName && pkg !in neverBlock && !isSettingsPkg(pkg) && !isInstallerPkg(pkg)) {
                if (currentFgPkg != pkg) {
                    if (currentFgPkg != null && fgStartTime > 0L) {
                        val delta = (now - fgStartTime).coerceAtLeast(0L)
                        BlockerStore.addAppUsageMillis(this, currentFgPkg!!, minOf(delta, 60_000L))
                    }
                    currentFgPkg = pkg
                    fgStartTime = now
                }
            } else if (pkg in neverBlock) {
                if (currentFgPkg != null && fgStartTime > 0L) {
                    val delta = (now - fgStartTime).coerceAtLeast(0L)
                    BlockerStore.addAppUsageMillis(this, currentFgPkg!!, minOf(delta, 60_000L))
                }
                currentFgPkg = null
                fgStartTime = 0L
            }

        if (pkg == packageName) {
            lastBlockerExitTime = 0L
            viewingBlockerSettingsUntil = 0L
            settingsPollActive = false
            outsideSettingsCount = 0
            main.removeCallbacks(settingsPollRunnable)
            return
        }
        if (pkg != packageName && previousEventPkg == packageName) {
            lastBlockerExitTime = SystemClock.uptimeMillis()
        }
        previousEventPkg = pkg

        // The App Info / device-admin guard runs FIRST and never stands aside, not even while Blocker is switching
        // USB debugging off (a 14 s window in which every other Settings guard pauses). It also runs before the
        // neverBlock bail-out: some OEMs host app-info pages inside packages that also answer the HOME intent.
        guardBlockerAppInfo(ev, pkg)
        if (checkAdbConfirmationDialog(ev, pkg)) return
        if (checkPowerMenuDialog(ev, pkg)) return
        if (checkScheduledPowerOff(ev, pkg)) return

        // Proactive Date & Time & Settings poll start (never gated by PermissionFlowTracker or Focus Mode)
        if (shouldBlockDateTime() && (isSettingsPkg(pkg) || pkg == "android" || pkg == "com.android.systemui")) {
            val rootNow = rootInActiveWindow ?: ev.source
            if (!isInstallOrUpdateDialog(ev, rootNow)) {
                startSettingsPoll()
                val evCls = ev.className?.toString().orEmpty()
                val rootCls = runCatching { rootNow?.className?.toString().orEmpty() }.getOrDefault(evCls)
                if (enforceDateTimeScreenBlock(rootNow, evCls, rootCls)) {
                    return
                }
            }
        }
        if (isSettingsPkg(pkg) && (shouldProtectDebugging() || shouldBlockDateTime() || shouldBlockScheduledPower() || selfProtectionActive())) {
            startSettingsPoll()
        }
        if (BlockerStore.studyActive(this) && studyBlocks(ev, pkg)) return

        // Proactive App Hiding & Freezer Guard: Protects against hiding or freezing Blocker from native launchers, XHide, Freezer, or settings
        if (guardAppHidingAndFreezer(ev, pkg)) return

        if (isSettingsPkg(pkg) || isInstallerPkg(pkg) || pkg == "android") {
            if (checkDangerDialog(pkg, ev)) return
        }
        if (!isFilteringPaused && BlockerStore.focusActive(this) && focusBlocks(ev, pkg)) return
        if (pkg in neverBlock) return
        if (!BlockerStore.active(this)) return

        // OEM-agnostic proactive intercept: fires on the window-open event BEFORE the screen is visible
        if (selfProtectionActive() && isSettingsPkg(pkg)) {
            val evCls = ev.className?.toString().orEmpty()
            val rootCls = runCatching { rootInActiveWindow?.className?.toString().orEmpty() }.getOrDefault(evCls)
            val winTitle = ev.text.joinToString(" ").trim().lowercase()  // screen title Samsung/AOSP use ev.text[0]
            val now = System.currentTimeMillis()

            // ── 0. Accessibility Settings Full-Page Block ────────────────────────
            val rootNow = rootInActiveWindow ?: ev.source
            if (isBlockedAccessibilityScreen(rootNow, ev, winTitle) || isBlockerAccessibilityDetailsScreen(rootNow, ev)) {
                val appLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
                val stopDlg = ScopedTamperGuard.isStopAccessibilityConfirmation(winTitle, appLower)
                kickFromA11yDetails(stopDlg, settingsPkg = pkg)
                return
            }

            // ── 0b. DND / Notification Policy Access Screen ────────────────────────
            if (shouldAllowDndScreen(pkg, rootCls, winTitle) || shouldAllowDndScreen(pkg, evCls, winTitle)) {
                return
            }

            // ── 1. Device Admin list screen (OEM-agnostic by title) ─────────────────
            if (isDeviceAdminListScreen(rootNow, evCls, winTitle) || isDeviceAdminListScreen(rootNow, rootCls, winTitle)) {
                // List screen: ALWAYS ALLOW here (individual item row clicks are handled specifically in checkSettings)
                return
            }

            // ── 2. Device Admin detail / deactivate screen (title-based) ───────────
            if (isDeviceAdminDetailScreen(rootNow, evCls, winTitle) || isDeviceAdminDetailScreen(rootNow, rootCls, winTitle)) {
                if (!isBlockerDeviceAdminDetail(rootNow, ev, winTitle) || !isOurAdminActive()) {
                    return // Another app's admin or activating Blocker: ALLOW 100%
                }
                if (isExplicitDeviceAdminDeactivation(rootNow, winTitle)) {
                    lockOutOfSettings("Device Admin deactivation is locked while Protection Mode is active.")
                    return
                }
                return
            }

            // ── 3. App Info screen: detect by title OR root-window scan ─────────────
            val appLabelName = if (appLabel.isNotEmpty()) appLabel else "Blocker"
            val titleMatchesBlocker = isAppNameText(winTitle, appLabelName, appVersionName) ||
                ev.text.any { t -> t != null && isAppNameText(t.toString(), appLabelName, appVersionName) }

            // Direct root scan for Blocker App Info / Settings
            val rootForScan = rootInActiveWindow
            if (rootForScan != null) {
                val sb = StringBuilder()
                collectText(rootForScan, sb, 0, intArrayOf(300))
                val txt = sb.toString().lowercase()
                val isOurApp = "blocker" in txt || packageName.lowercase() in txt
                val isDevAdmin = isDeviceAdminScreenOrSetup(rootForScan, rootCls, txt) || isDeviceAdminListScreen(rootForScan, rootCls, txt)
                if (isOurApp && !isDevAdmin) {
                    if (!isLegitimatePermissionScreen(rootForScan, txt) && !isInstallOrUpdateDialog(ev, rootForScan)) {
                        val hasDestructiveAction = "force stop" in txt || ("uninstall" in txt && ("open" in txt || "disable" in txt || "storage" in txt || "permissions" in txt)) || "disable" in txt ||
                            "clear storage" in txt || "clear data" in txt || "manage space" in txt || "storage & cache" in txt
                        if (hasDestructiveAction) {
                            viewingBlockerSettingsUntil = now + 30_000L
                            autoCancelDialog(rootForScan)
                            if (isActualSettingsPkg(pkg)) {
                                kickFromAppInfo()
                            } else {
                                lockOutOfSettings("Blocker app settings and storage are locked while Protection Mode is active.")
                            }
                            return
                        }
                    }
                }
            } else if (titleMatchesBlocker && !isInstallOrUpdateDialog(ev, null)) {
                if (!isLegitimatePermissionScreen(null, winTitle)) {
                    val hasDestructiveAction = "force stop" in winTitle || ("uninstall" in winTitle && ("open" in winTitle || "disable" in winTitle || "storage" in winTitle)) || "disable" in winTitle
                    if (hasDestructiveAction) {
                        viewingBlockerSettingsUntil = now + 30_000L
                        if (isActualSettingsPkg(pkg)) {
                            kickFromAppInfo()
                        } else {
                            lockOutOfSettings("Blocker app settings and storage are locked while Protection Mode is active.")
                        }
                        return
                    }
                }
            }

            // ── 4. Storage sub-screen: always scan content, also check recent timer ──
            val isStorageTitle = STORAGE_SCREEN_TITLES.any { it in winTitle }
            val isStorageCls   = evCls in APP_STORAGE_CLASSES || rootCls in APP_STORAGE_CLASSES ||
                evCls.contains("StorageSetting", ignoreCase = true) || rootCls.contains("StorageSetting", ignoreCase = true) ||
                evCls.contains("AppStorage", ignoreCase = true) || rootCls.contains("AppStorage", ignoreCase = true)

            if (isStorageTitle || isStorageCls) {
                if (now < viewingBlockerSettingsUntil) {
                    // We were recently on Blocker's App Info — block any storage screen immediately
                    lockOutOfSettings("App storage for Blocker is locked while Protection Mode is active.")
                    return
                }
                // Even without prior context, always scan the screen content for Blocker
                val root = rootInActiveWindow
                if (root != null) {
                    val sb = StringBuilder()
                    collectText(root, sb, 0, intArrayOf(300))
                    val txt = sb.toString().lowercase()
                    if ("blocker" in txt || packageName.lowercase() in txt) {
                        viewingBlockerSettingsUntil = now + 30_000L
                        lockOutOfSettings("App storage for Blocker is locked while Protection Mode is active.")
                        return
                    }
                }
            }

            // ── 5. Any confirmation dialog for clearing app data ────────────────────
            //    These dialogs appear on top of Settings and might come from system UI
            val isDangerDialog = !ScopedTamperGuard.hasApkFileReference(winTitle) &&
                ("clear" in winTitle || "erase" in winTitle || "delete app data" in winTitle) &&
                "tamper" !in winTitle && "shield" !in winTitle
            if (isDangerDialog && now < viewingBlockerSettingsUntil) {
                lockOutOfSettings("App data deletion for Blocker is locked while Protection Mode is active.")
                return
            }

            // ── 6. Date & Time settings screen: prevent clock advance bypass ─────────
            if (shouldBlockDateTime()) {
                val rootNow = rootInActiveWindow ?: ev.source
                if (enforceDateTimeScreenBlock(rootNow, evCls, rootCls)) {
                    return
                }
            }

            // ── 7. Scheduled Power Off settings screen: prevent scheduled shutdown bypass ───
            if (shouldBlockScheduledPower()) {
                val rootNow = rootInActiveWindow ?: ev.source
                if (isScheduledPowerSettingsScreen(rootNow, winTitle, evCls, pkg)) {
                    kickToHome()
                    BlockerStore.incr(this, "tamper")
                    showOverlay(getTamperHeading(), formatScheduledPowerLockedBody(), 5000, getProtectionActiveSubheading(), getUnderstoodButton())
                    return
                }
            }
        }

        when {
            !isFilteringPaused && (pkg in apps || com.blocker.data.AdultAppBlockEngine.isPackageBlocked(this, pkg)) -> {
                hit(
                    "apps",
                    getFearAllahHeading(),
                    formatBlockedAppBody(pkg),
                    getFearAllahSubheading(),
                    pkg,
                    getAstaghfirullahButton(),
                    BlockReason(BlockCategory.BLOCKED_APP, labelOf(pkg))
                )
                return
            }
            !isFilteringPaused && BrowserRegistry.isDisallowedBrowser(this, pkg) -> {
                hit(
                    "apps",
                    if (isBangla()) "অননুমোদিত ব্রাউজার ব্লক করা হয়েছে" else "Unapproved Browser Blocked",
                    if (isBangla()) "${labelOf(pkg)} অনুমোদিত ব্রাউজার তালিকায় নেই।"
                    else "${labelOf(pkg)} is not in your Approved Browsers list.",
                    getFearAllahSubheading(),
                    pkg,
                    getAstaghfirullahButton(),
                    BlockReason(BlockCategory.BLOCKED_APP, "Unapproved Browser Blocked")
                )
                return
            }
            !isFilteringPaused && !browserAlreadyChecked && browserPkg != null -> {
                if (checkBrowserFast(browserPkg, ev)) return
            }
            isSettingsPkg(pkg) -> {
                startSettingsPoll()   // start continuous 200-ms guard whenever we enter settings
                checkSettings(ev)
                return
            }
            !isFilteringPaused && pkg in GRANULAR_TARGET_PKGS -> {
                if (checkGranularInterception(pkg, ev)) return
            }
            !isFilteringPaused && pkg == "com.reddit.frontpage" -> {
                if (checkRedditInterception(ev)) return
            }
        }
        if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || now - (lastUsageCheck[pkg] ?: 0L) > 5000L) {
            lastUsageCheck[pkg] = now
            if (!isFilteringPaused && checkAppUsageLimit(pkg)) return
        }
        if (!isFilteringPaused && !browserAlreadyChecked &&
            pkg != packageName && !isSettingsPkg(pkg) && !isActualSettingsPkg(pkg) && pkg !in exempt &&
            !isInstagramPkg &&
            !MessagingAppExclusions.isExcludedMessagingApp(this, pkg)
        ) {
            scanScreen(pkg)
        }
    } catch (_: Throwable) {
        // Safe guard against any unexpected framework or node lifecycle exceptions
    }
}

    fun bringBlockerToForeground() {
        runCatching {
            val resumeIntent = Intent(this, MainActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
                putExtra("resume_study_mode", true)
            }
            startActivity(resumeIntent)
        }
    }

    // ---------- Study mode (Aggressive Pomodoro Phone Lockout) ----------

    private var lastStudyRedirect = 0L
    @Volatile
    private var lastStudyResumeElapsedMs = 0L
    private var lastShadeDismiss = 0L

    private fun collapseNotificationShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }
        }
    }

    private fun studyBlocks(ev: AccessibilityEvent, pkg: String): Boolean {
        val inCallNow = OemPackageResolver.isVoiceCallInProgressNow(this)
        val isEmergencyUi = OemPackageResolver.isEmergencyOrActiveCallPackage(this, pkg)
        val isDialer = OemPackageResolver.isDialerPackage(this, pkg)
        val isIme = pkg in imePackages() || isImePkg(pkg)
        val decision = StudyModeEmergencyState.evaluateStudyForeground(
            rawPkg = pkg,
            ownPackage = packageName,
            isSystemUiOrIme = pkg == "com.android.systemui" || pkg == "android" || isIme,
            isEmergencyOrCallUi = isEmergencyUi,
            isDialerApp = isDialer,
            isVoiceCallInProgress = inCallNow
        )

        if (decision == StudyModeEmergencyState.StudyForegroundDecision.ALLOW_SELF ||
            decision == StudyModeEmergencyState.StudyForegroundDecision.ALLOW_EMERGENCY_OR_CALL_UI ||
            decision == StudyModeEmergencyState.StudyForegroundDecision.ALLOW_EMERGENCY_PHONE
        ) {
            return false
        }

        val now = System.currentTimeMillis()
        val nowEl = SystemClock.elapsedRealtime()

        // 3. SystemUI handling (Notification shade collapses cleanly without blocking nav gestures)
        if (decision == StudyModeEmergencyState.StudyForegroundDecision.ALLOW_SYSTEM_UI_OR_IME) {
            val cls = ev.className?.toString().orEmpty()
            val isRecentsUi = cls.contains("Recents", ignoreCase = true) || cls.contains("Overview", ignoreCase = true)
            if (!isRecentsUi) {
                val label = labelOf(pkg).lowercase()
                val isNavBar = cls.contains("NavigationBar", ignoreCase = true) || cls.contains("Navigation", ignoreCase = true) ||
                    label.contains("navigation") || label.contains("gesture")
                if (!isNavBar && pkg == "com.android.systemui" && now - lastShadeDismiss >= 400L) {
                    lastShadeDismiss = now
                    collapseNotificationShade()
                }
                return false
            }
        }

        // 4. Home launcher / Recents: return cleanly to Blocker's Study Mode screen (400 ms cooldown)
        if (isLauncherPkg(pkg)) {
            if (nowEl - lastStudyResumeElapsedMs >= StudyModeEmergencyState.STUDY_RESUME_COOLDOWN_MS) {
                lastStudyResumeElapsedMs = nowEl
                bringBlockerToForeground()
            }
            return true
        }

        // 4b. Allow legitimate permission granting screens (specifically DND settings for Study Mode)
        if (isSettingsPkg(pkg) && PermissionFlowTracker.isGrantWindowActive()) {
            val root = rootInActiveWindow ?: ev.source
            val cls = root?.className?.toString().orEmpty().ifEmpty { ev.className?.toString().orEmpty() }
            val sb = StringBuilder()
            if (root != null) collectText(root, sb, 0, intArrayOf(150))
            if (shouldAllowDndScreen(pkg, cls, sb.toString()) ||
                shouldAllowNotificationAccessScreen(pkg, cls, sb.toString())
            ) {
                return false
            }
        }

        // 5. All other unauthorized apps, Contacts, Messages, Settings, Browsers -> back to Blocker Study Mode
        SystemExemptions.lastFocusHomeKickElapsedMs = nowEl
        if (nowEl - lastStudyResumeElapsedMs >= StudyModeEmergencyState.STUDY_RESUME_COOLDOWN_MS) {
            lastStudyResumeElapsedMs = nowEl
            BlockerStore.incr(this, "study")
            bringBlockerToForeground()
            if (now - lastStudyRedirect >= 1_200L) {
                lastStudyRedirect = now
                val isBreak = BlockerStore.studyIsBreak(this)
                val cur = BlockerStore.studyCurrentRound(this)
                val tot = BlockerStore.studyTotalRounds(this)
                val phase = if (isBreak) (if (isBangla()) "বিরতির সময়" else "Break Time") else (if (isBangla()) "রাউন্ড $cur / $tot" else "Round $cur of $tot")
                showOverlay(
                    if (isBangla()) "স্টাডি মোড সক্রিয়" else "Study Mode Active",
                    formatStudyModeBody(phase, studyLeftText()),
                    3500,
                    if (isBangla()) "আপনার অধ্যয়নে মনোযোগী থাকুন" else "Stay dedicated to your session",
                    if (isBangla()) "পড়াশোনায় ফিরুন" else "Back to Study"
                )
            }
        }
        return true
    }

    private fun studyLeftText(): String {
        val ms = BlockerStore.studyRemainingMs(this)
        val m = ms.coerceAtLeast(0L) / 60_000L + 1
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }

    // ---------- Focus mode & Navigation Whitelist ----------

    /**
     * Permanent core system & navigation whitelist in Focus / Prayer / App enforcers.
     * ALWAYS returns true (ALLOWED) during Focus Mode, Scheduled Focus, and Prayer Mode for:
     * - System Navigation, System UI, Navigation bar, Status bar, Android System
     * - com.android.systemui, android, com.google.android.ext.services, com.android.providers.*
     * - Default Home Launcher + common OEM launchers
     * - Keyboards / IMEs
     * - Permission, credential, autofill & share overlays
     * - Essential Telecom, In-Call UI, Dialer
     */
    fun isEssentialSystemOrNavigationPackage(pkg: String, label: String = ""): Boolean {
        if (SystemExemptions.isAppStorePackage(pkg)) return false
        if (BackupRestoreFlowGuard.isAllowedSafPackage(pkg)) return true
        if (SystemExemptions.isNeverBlockPackage(this, pkg)) return true
        if (pkg.isEmpty() || pkg == packageName) return true
        val lowerPkg = pkg.lowercase()
        val lowerLabel = label.lowercase()

        // 1. Label or window title matching system navigation / UI
        if (lowerLabel.isNotEmpty()) {
            if (lowerLabel.contains("system navigation") ||
                lowerLabel.contains("system ui") ||
                lowerLabel.contains("navigation bar") ||
                lowerLabel.contains("status bar") ||
                lowerLabel.contains("gesture navigation") ||
                lowerLabel.contains("3-button navigation") ||
                lowerLabel.contains("2-button navigation") ||
                lowerLabel.contains("android system")
            ) {
                return true
            }
        }

        // 2. Core system packages
        if (lowerPkg == "com.android.systemui" ||
            lowerPkg == "android" ||
            lowerPkg == "com.google.android.ext.services" ||
            lowerPkg.startsWith("com.android.providers.") ||
            lowerPkg.startsWith("com.google.android.providers.") ||
            lowerPkg.contains(".systemui.") ||
            lowerPkg.contains("navigationbar")
        ) {
            return true
        }

        // 3. Home launchers (default launcher + common OEM launchers)
        if (isLauncherPkg(lowerPkg)) {
            return true
        }

        // 4. Input Methods / Keyboards
        if (isImePkg(lowerPkg) || lowerPkg in imePackages()) {
            return true
        }

        // 5. System permission, credential, autofill & share overlays
        if (lowerPkg.contains("permissioncontroller") ||
            lowerPkg == "com.android.intentresolver" ||
            lowerPkg == "com.google.android.gms" ||
            lowerPkg == "com.android.settings.intelligence" ||
            lowerPkg.contains("autofill") ||
            lowerPkg.contains("credentialmanager") ||
            lowerPkg == "com.android.documentsui" ||
            lowerPkg == "com.google.android.documentsui"
        ) {
            return true
        }

        // 6. Essential Telecom / In-Call UI / Dialer
        if (lowerPkg == "com.android.server.telecom" ||
            lowerPkg == "com.android.incallui" ||
            lowerPkg == "com.samsung.android.incallui" ||
            lowerPkg == "com.android.dialer" ||
            lowerPkg == "com.google.android.dialer" ||
            lowerPkg in EMERGENCY_CALL_PKGS
        ) {
            return true
        }

        return false
    }

    /**
     * Inspects active windows filtering strictly for TYPE_APPLICATION windows.
     * Completely ignores TYPE_SYSTEM, TYPE_INPUT_METHOD, TYPE_ACCESSIBILITY_OVERLAY,
     * and TYPE_SPLIT_SCREEN_DIVIDER.
     */
    fun getActiveApplicationPackage(): String? {
        val wins = runCatching { windows }.getOrNull()
        if (!wins.isNullOrEmpty()) {
            // First pass: Active application window
            for (w in wins) {
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION && w.isActive) {
                    val root = runCatching { w.root }.getOrNull()
                    val p = root?.packageName?.toString()
                    recycleNode(root)
                    if (!p.isNullOrEmpty()) return p
                }
            }
            // Second pass: Top-most application window in Z-order
            for (w in wins) {
                if (w.type == AccessibilityWindowInfo.TYPE_APPLICATION) {
                    val root = runCatching { w.root }.getOrNull()
                    val p = root?.packageName?.toString()
                    recycleNode(root)
                    if (!p.isNullOrEmpty()) return p
                }
            }
        }
        val root = runCatching { rootInActiveWindow }.getOrNull()
        val p = root?.packageName?.toString()
        recycleNode(root)
        return p
    }

    fun isStrictCoreSystemExempt(pkg: String): Boolean = SystemExemptions.isNeverBlockPackage(this, pkg)

    fun getAllowedFocusPackages(): Set<String> {
        val now = SecureTime.now(this)
        val isManualFocusActive = BlockerStore.focusUntil(this) > now
        val activeSchedules = BlockerStore.schedules(this).filter { BlockerStore.scheduleIsActiveNow(it, this) }
        val activePrayer = BlockerStore.activePrayerSlot(this)

        val allowed = mutableSetOf<String>()
        if (isManualFocusActive || activePrayer != null) {
            allowed.addAll(BlockerStore.focusApps(this))
        }
        for (s in activeSchedules) {
            allowed.addAll(s.allowedApps)
            allowed.addAll(s.allowedPackages)
        }
        return allowed
    }

    fun isAppAllowedInFocus(targetPkg: String): Boolean {
        if (SystemExemptions.isNeverBlockPackage(this, targetPkg)) return true
        val isAnyFocusActive = BlockerStore.focusActive(this)
        if (!isAnyFocusActive) return true
        return targetPkg in getAllowedFocusPackages()
    }

    /** During focus mode everything outside the essential apps / system helpers is kicked to the home screen. */
    private fun focusBlocks(ev: AccessibilityEvent, pkg: String): Boolean {
        if (SystemExemptions.isNeverBlockPackage(this, pkg)) return false
        return FocusEnforcer.evaluateAndEnforce(this, ev)
    }

    private fun leftText(): String {
        val ms = BlockerStore.focusRemainingMs(this)
        val m = ms.coerceAtLeast(0L) / 60_000L + 1
        return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
    }

    // ---------- Incognito & URL bar ----------

    private var lastCleanUrlHash = 0
    private var lastCleanUrlElapsedMs = 0L
    private var lastFallbackScanElapsedMs = 0L
    private var lastBrowserBlockElapsedMs = 0L
    private var lastBrowserBlockPkg: String = ""
    private val reusableCharBuffer = CharArray(4096)

    @Suppress("UNUSED_PARAMETER")
    private fun checkIncognitoFast(pkg: String): Boolean = false

    private fun nativeMatchTextForSearch(query: String): String? {
        if (query.isBlank()) return null
        if (NativeBlockerBridge.isEngineReady()) {
            val len = minOf(query.length, 2048)
            val buf = CharArray(len)
            for (i in 0 until len) {
                buf[i] = query[i]
            }
            NativeBlockerBridge.matchTextRule(buf, len)?.let { rule ->
                val lower = query.lowercase()
                if (!com.blocker.data.EncryptedBlocklistLoader.isExcludedKeyword(rule) &&
                    !isMatchShieldedByWhitelist(lower, rule)
                ) {
                    return rule
                }
            }
        }
        return com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInText(
            textLower = query.lowercase(),
            customKeywords = keywords,
            whitelist = whitelist
        )
    }

    private fun isApprovedBrowserForScanning(pkg: String): Boolean = isBrowserForScanning(pkg)

    private fun isBrowserForScanning(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == packageName) return false
        if (pkg in BANKING_PACKAGES) return false
        if (MessagingAppExclusions.isExcludedMessagingApp(this, pkg)) return false
        val lower = pkg.lowercase()
        if (lower.startsWith("com.mxtech.videoplayer")) return false
        if (isSettingsPkg(pkg) || isInstallerPkg(pkg) || isLauncherPkg(pkg)) return false
        if (BrowserRegistry.isWebApkPackage(lower)) return true
        if (lower in BROWSER_URL_IDS_LOWER || BrowserRegistry.isDefaultApprovedPackage(lower)) return true
        return BrowserRegistry.isDetectedBrowser(this, pkg)
    }

    private fun findBrowserWindowRoot(pkg: String): AccessibilityNodeInfo? {
        val active = runCatching { rootInActiveWindow }.getOrNull()
        if (active != null) {
            if (active.packageName?.toString().equals(pkg, ignoreCase = true)) {
                return active
            }
            recycleNode(active)
        }
        val wins = runCatching { windows }.getOrNull() ?: return null
        for (w in wins) {
            if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
            val wr = runCatching { w.root }.getOrNull() ?: continue
            if (wr.packageName?.toString().equals(pkg, ignoreCase = true)) {
                return wr
            }
            recycleNode(wr)
        }
        return null
    }

    private fun checkBrowserFast(pkg: String, ev: AccessibilityEvent): Boolean {
        if (MessagingAppExclusions.isExcludedMessagingApp(this, pkg)) return false
        val nowElapsed = SystemClock.elapsedRealtime()
        if (pkg == lastBrowserBlockPkg && (nowElapsed - lastBrowserBlockElapsedMs) < 180L) {
            return true
        }

        com.blocker.data.EncryptedBlocklistLoader.ensureLoadedBlocking(this)

        // 0. Instant event-text check (captures TYPE_VIEW_TEXT_CHANGED / announcement directly at 0ms)
        val isTextEditEvent = ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
            ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        val evPkg = ev.packageName?.toString().orEmpty()
        if (evPkg.equals(pkg, ignoreCase = true)) {
            val evCombined = buildString {
                for (t in ev.text) {
                    if (!t.isNullOrBlank()) {
                        if (isNotEmpty()) append(' ')
                        append(t)
                    }
                }
                val cd = ev.contentDescription
                if (!cd.isNullOrBlank()) {
                    if (isNotEmpty()) append(' ')
                    append(cd)
                }
            }.trim()
            if (evCombined.isNotEmpty() && checkUrlText(
                    text = evCombined,
                    pkg = pkg,
                    bypassDedup = true,
                    allowSafeSearchRewrite = !isTextEditEvent
                )) {
                return true
            }
        }

        // 1. Inspect browser window via known URL bar IDs + mandatory generic fallback tree scan
        val root = findBrowserWindowRoot(pkg) ?: return false
        try {
            val lowerPkg = pkg.lowercase()
            val candidateIds = LinkedHashSet<String>(16).apply {
                BROWSER_URL_IDS_LOWER[lowerPkg]?.let { addAll(it) }
                for (shortId in GENERIC_URL_BAR_SHORT_IDS) {
                    add("$pkg:id/$shortId")
                }
            }

            val isUrgentEvent = ev.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED ||
                ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                ev.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED ||
                ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED

            for (id in candidateIds) {
                val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull()
                if (!nodes.isNullOrEmpty()) {
                    var matched = false
                    for (node in nodes) {
                        if (!matched) {
                            val nodeFocusedEditable = runCatching { node.isEditable && node.isFocused }.getOrDefault(false)
                            val allowRewrite = !isTextEditEvent && !nodeFocusedEditable
                            val t = node.safeText()
                            if (!t.isNullOrBlank() && checkUrlText(t, pkg, bypassDedup = isUrgentEvent, allowSafeSearchRewrite = allowRewrite)) {
                                matched = true
                            }
                            if (!matched) {
                                val cd = node.safeDesc()
                                if (!cd.isNullOrBlank() && checkUrlText(cd, pkg, bypassDedup = isUrgentEvent, allowSafeSearchRewrite = allowRewrite)) {
                                    matched = true
                                }
                            }
                        }
                        recycleNode(node)
                    }
                    if (matched) return true
                }
            }

            // 2. Mandatory generic fallback scan across address bars, EditText inputs, WebView titles, and visible results.
            // Runs unconditionally if known URL bars didn't match; only lightly coalesced (50ms) on rapid content bursts.
            val fallbackElapsed = SystemClock.elapsedRealtime()
            val runFallback = isUrgentEvent || (fallbackElapsed - lastFallbackScanElapsedMs) >= 50L
            if (runFallback) {
                lastFallbackScanElapsedMs = fallbackElapsed
                if (scanBrowserFallbackTree(root, pkg, allowUrlBarSafeSearchRewrite = !isTextEditEvent)) return true
            }

            // 3. SafeSearch Settings & Native Browser DNS/SafeSearch Guard:
            // Blocks attempts to select Off/Blur/Moderate, in-page SafeSearch pickers (even in Vivaldi/Firefox
            // when the URL bar does not expose `/safesearch`), AND native browser Secure DNS / SafeSearch UI.
            val isSettingsInteract = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                ev.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED ||
                ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            val extractedUrl = extractAddressBarTextFromRoot(root, pkg)
            val currentUrl = extractedUrl.ifEmpty { lastBrowserUrlMap[pkg].orEmpty() }
            if (currentUrl.isNotEmpty()) {
                lastBrowserUrlMap[pkg] = currentUrl
                if (checkAndTrackSiteUsageLimit(pkg, currentUrl)) {
                    return true
                }
            } else {
                stopAndFlushSiteUsageLimit()
            }
            if (enforceSafeSearchGuard && isSettingsInteract) {
                val inPageAction = SafeSearchGuard.evaluateInPageSafeSearchAction(ev, root, currentUrl)
                val nativeSettingsAttempt = SafeSearchGuard.isNativeBrowserSafeSearchOrDnsSettingsOpen(ev, root, pkg)
                val isSearchResultsUrl = currentUrl.isNotEmpty() && SafeSearchGuard.parseSearchEngineUrl(currentUrl) != null

                if (inPageAction == InPageSafeSearchAction.ENFORCE_STRICT_SEARCH_URL && isSearchResultsUrl) {
                    val rewrite = SafeSearchGuard.enforceStrictSafeSearchDetails(currentUrl)
                    if (rewrite != null) {
                        if (enforceSafeSearchRewriteWithCooldown(pkg, rewrite, SystemClock.elapsedRealtime())) {
                            return true
                        }
                        // Within 3-second cooldown while strict search URL reloads; wait calmly without kicking
                        return false
                    }
                    // Cookie override forced "SafeSearch is off" while URL bar omitted relaxed params or hadn't settled;
                    // allow recent reload settle before falling back to back-kick
                    val parsed = SafeSearchGuard.parseSearchEngineUrl(currentUrl)
                    val queryMatch = parsed != null && recentStrictEnforceActive(pkg, parsed.host, SystemClock.elapsedRealtime())
                    if (queryMatch) {
                        return false
                    }
                }

                if (nativeSettingsAttempt ||
                    inPageAction == InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS ||
                    inPageAction == InPageSafeSearchAction.ENFORCE_STRICT_SEARCH_URL
                ) {
                    val nowSafeElapsed = SystemClock.elapsedRealtime()
                    if (nowSafeElapsed - lastSafeSearchSettingsKickElapsed >= 450L) {
                        lastSafeSearchSettingsKickElapsed = nowSafeElapsed
                        quietUntil[pkg] = System.currentTimeMillis() + 600L
                        val reason = BlockReason(
                            BlockCategory.SAFESEARCH,
                            "SafeSearch Is Locked",
                            "সেফসার্চ লক করা আছে"
                        )
                        TamperShieldManager.showInstantShield(this)
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        BlockerStore.incr(this, "sites")
                        showOverlay(
                            getFearAllahHeading(),
                            if (isBangla()) reason.banglaValue else reason.triggerValue,
                            5000,
                            getFearAllahSubheading(),
                            getAstaghfirullahButton(),
                            reason
                        )
                        main.postDelayed({ verifyAndCloseSafeSearchIfStillOpen(pkg) }, 140L)
                        return true
                    }
                }
            }
        } finally {
            recycleNode(root)
        }
        return false
    }

    private fun extractAddressBarTextFromRoot(root: AccessibilityNodeInfo, pkg: String): String {
        val lowerPkg = pkg.lowercase()
        val candidateIds = LinkedHashSet<String>(16).apply {
            BROWSER_URL_IDS_LOWER[lowerPkg]?.let { addAll(it) }
            for (shortId in GENERIC_URL_BAR_SHORT_IDS) {
                add("$pkg:id/$shortId")
            }
        }
        for (id in candidateIds) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull() ?: continue
            var found = ""
            for (node in nodes) {
                if (found.isEmpty()) {
                    val t = node.safeText()?.toString()?.trim().orEmpty()
                    if (t.isNotEmpty() && ' ' !in t && ('.' in t || "://" in t)) {
                        found = t
                    } else {
                        val cd = node.safeDesc()?.toString()?.trim().orEmpty()
                        if (cd.isNotEmpty() && ' ' !in cd && ('.' in cd || "://" in cd)) {
                            found = cd
                        }
                    }
                }
                recycleNode(node)
            }
            if (found.isNotEmpty()) return found
        }
        return ""
    }

    private fun recentStrictEnforceActive(pkg: String, host: String, nowElapsed: Long): Boolean {
        val prefix = "${pkg.lowercase()}|$host|"
        return lastSafeSearchEnforcedMap.any { (k, ts) -> k.startsWith(prefix) && (nowElapsed - ts) < 3_000L }
    }

    private fun enforceSafeSearchRewriteWithCooldown(
        pkg: String,
        rewrite: StrictSearchRewrite,
        nowElapsed: Long
    ): Boolean {
        val loopKey = "${pkg.lowercase()}|${rewrite.host}|${rewrite.querySignature}"
        val prevEnforced = lastSafeSearchEnforcedMap[loopKey] ?: 0L
        if (nowElapsed - prevEnforced < 3_000L) {
            return false
        }
        lastSafeSearchEnforcedMap[loopKey] = nowElapsed
        if (lastSafeSearchEnforcedMap.size > 64) {
            lastSafeSearchEnforcedMap.entries.removeIf { nowElapsed - it.value > 15_000L }
        }
        lastBrowserUrlMap[pkg] = rewrite.strictUrl
        val reloadIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(rewrite.strictUrl)).apply {
            setPackage(pkg)
            putExtra(Browser.EXTRA_APPLICATION_ID, pkg)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { startActivity(reloadIntent) }
        if (rewrite.wasExplicitlyRelaxed) {
            BlockedFullPageOverlay.show(
                service = this,
                heading = if (isBangla()) "সেফসার্চ লক করা আছে" else "SafeSearch Locked",
                subtitle = if (isBangla()) "কঠোর সেফসার্চ সুরক্ষিত রয়েছে এবং বন্ধ করা যাবে না।" else "Strict SafeSearch is locked ON and cannot be disabled.",
                subheading = getProtectionActiveSubheading(),
                blockReason = BlockReason(
                    BlockCategory.SAFESEARCH,
                    "Strict SafeSearch restored",
                    "কঠোর সেফসার্চ পুনরায় চালু হয়েছে"
                ),
                isWarningAccent = true,
                isLockIcon = true,
                foregroundPackage = pkg
            )
        }
        return true
    }

    private fun verifyAndCloseSafeSearchIfStillOpen(pkg: String) {
        if (!enforceSafeSearchGuard || !isProtectionActiveNow()) return
        val r = runCatching { rootInActiveWindow }.getOrNull() ?: return
        try {
            val activePkg = r.packageName?.toString().orEmpty()
            if (!activePkg.equals(pkg, ignoreCase = true)) return
            val currentUrl = extractAddressBarTextFromRoot(r, pkg).ifEmpty { lastBrowserUrlMap[pkg].orEmpty() }
            val stillOpen = (currentUrl.isNotEmpty() && SafeSearchGuard.isBlockedSettingsUrl(currentUrl)) ||
                SafeSearchGuard.evaluateInPageSafeSearchAction(null, r, currentUrl) == InPageSafeSearchAction.BLOCK_PICKER_OR_SETTINGS ||
                SafeSearchGuard.isNativeBrowserSafeSearchOrDnsSettingsOpen(null, r, pkg)
            if (stillOpen) {
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        } finally {
            recycleNode(r)
        }
    }

    /**
     * Bounded BFS (<15ms, max 160 nodes) across any browser window scanning:
     * - all EditText inputs (even in-page Google/Bing search boxes & bottom toolbars),
     * - all toolbar/address/title view IDs and WebView titles/URLs,
     * - visible TextView & contentDescription text across search/page results.
     */
    private fun scanBrowserFallbackTree(
        root: AccessibilityNodeInfo,
        pkg: String,
        allowUrlBarSafeSearchRewrite: Boolean = false
    ): Boolean {
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>(160)
        val visited = HashSet<Int>(160)
        val visibleText = StringBuilder(2048)
        queue.add(root)
        visited.add(System.identityHashCode(root))
        var visitedCount = 0
        val maxNodes = 160

        try {
            while (queue.isNotEmpty() && visitedCount < maxNodes) {
                val n = queue.removeFirst()
                val owned = n !== root
                visitedCount++
                try {
                    val isVisible = runCatching { n.isVisibleToUser }.getOrDefault(true)
                    if (owned && !isVisible) {
                        continue
                    }
                    val isPassword = runCatching { n.isPassword }.getOrDefault(false)
                    if (!isPassword) {
                        val id = n.safeViewId()?.lowercase().orEmpty()
                        val cls = n.safeClassName()?.toString().orEmpty()
                        val isEditable = runCatching { n.isEditable }.getOrDefault(false) ||
                            cls.endsWith("EditText", ignoreCase = true)
                        val isWebView = cls.contains("WebView", ignoreCase = true)
                        val isAddressOrTitleId = "url" in id || "omnibox" in id || "address" in id ||
                            "location_bar" in id || "search_box" in id || "toolbar_title" in id || "title" in id

                        val txt = n.safeText()?.toString()?.trim().orEmpty()
                        val desc = n.safeDesc()?.toString()?.trim().orEmpty()

                        if (isEditable || isAddressOrTitleId || isWebView) {
                            val nodeFocusedEditable = isEditable && runCatching { n.isFocused }.getOrDefault(false)
                            val allowRewrite = allowUrlBarSafeSearchRewrite &&
                                !nodeFocusedEditable &&
                                (isAddressOrTitleId || isEditable)
                            if (txt.isNotEmpty() && checkUrlText(txt, pkg, bypassDedup = isEditable, allowSafeSearchRewrite = allowRewrite)) {
                                return true
                            }
                            if (desc.isNotEmpty() && checkUrlText(desc, pkg, bypassDedup = isEditable, allowSafeSearchRewrite = allowRewrite)) {
                                return true
                            }
                        } else {
                            if (txt.isNotEmpty() && ('.' in txt || "://" in txt || '?' in txt)) {
                                if (checkUrlText(txt, pkg, bypassDedup = false, allowSafeSearchRewrite = false)) {
                                    return true
                                }
                            }
                            if (desc.isNotEmpty() && ('.' in desc || "://" in desc || '?' in desc)) {
                                if (checkUrlText(desc, pkg, bypassDedup = false, allowSafeSearchRewrite = false)) {
                                    return true
                                }
                            }
                        }

                        if (txt.isNotEmpty() && visibleText.length < 6000) {
                            visibleText.append(txt).append(' ')
                        }
                        if (desc.isNotEmpty() && desc != txt && visibleText.length < 6000) {
                            visibleText.append(desc).append(' ')
                        }
                    }

                    val count = n.safeChildCount()
                    for (i in 0 until count) {
                        if (visitedCount + queue.size >= maxNodes) break
                        val c = n.safeGetChild(i) ?: continue
                        if (visited.add(System.identityHashCode(c))) {
                            queue.add(c)
                        } else {
                            recycleNode(c)
                        }
                    }
                } finally {
                    if (owned) recycleNode(n)
                }
            }

            if (visibleText.isNotEmpty()) {
                val combined = visibleText.toString()
                val lower = combined.lowercase()
                if (NativeBlockerBridge.isEngineReady()) {
                    val len = minOf(combined.length, reusableCharBuffer.size)
                    for (i in 0 until len) {
                        reusableCharBuffer[i] = combined[i]
                    }
                    val matchedRule = NativeBlockerBridge.matchTextRule(reusableCharBuffer, len)
                    if (matchedRule != null && !isMatchShieldedByWhitelist(lower, matchedRule)) {
                        val reason = BlockReason(BlockCategory.KEYWORD, matchedRule)
                        redirectBrowser(
                            pkg,
                            "keywords",
                            getFearAllahHeading(),
                            formatBlockedKeywordBody(matchedRule),
                            getFearAllahSubheading(),
                            reason
                        )
                        return true
                    }
                }

                val kw = com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInText(
                    textLower = lower,
                    customKeywords = keywords,
                    whitelist = whitelist
                )
                if (kw != null) {
                    val reason = BlockReason(BlockCategory.KEYWORD, kw)
                    redirectBrowser(
                        pkg,
                        "keywords",
                        getFearAllahHeading(),
                        formatBlockedKeywordBody(kw),
                        getFearAllahSubheading(),
                        reason
                    )
                    return true
                }
            }
            return false
        } finally {
            while (queue.isNotEmpty()) {
                val rem = queue.removeFirst()
                if (rem !== root) recycleNode(rem)
            }
        }
    }

    private fun checkUrlText(
        text: CharSequence,
        pkg: String,
        bypassDedup: Boolean = false,
        allowSafeSearchRewrite: Boolean = false
    ): Boolean {
        if (MessagingAppExclusions.isExcludedMessagingApp(this, pkg)) return false
        val str = text.toString().trim()
        if (str.isEmpty()) return false
        if (' ' !in str && ('.' in str || "://" in str) && BlockerStore.parseNormalizedHostAndPath(str) != null) {
            lastBrowserUrlMap[pkg] = str
            if (checkAndTrackSiteUsageLimit(pkg, str)) {
                return true
            }
        }
        val textHash = str.hashCode()
        val nowElapsed = SystemClock.elapsedRealtime()
        if (!bypassDedup && textHash == lastCleanUrlHash && (nowElapsed - lastCleanUrlElapsedMs) < 120L) {
            return false
        }

        val len = minOf(str.length, reusableCharBuffer.size)
        for (i in 0 until len) {
            reusableCharBuffer[i] = str[i]
        }

        if (enforceSafeSearchGuard) {
            // 1. Check decoded search query keywords BEFORE SafeSearch URL rewriting so adult searches are immediately blocked
            val searchKeywordViolation = SafeSearchGuard.inspectSearchUrl(
                rawUrl = str,
                nativeMatcher = ::nativeMatchTextForSearch,
                customKeywordHit = ::wholeWordHit,
                whitelistShieldedCheck = ::isMatchShieldedByWhitelist,
                includeUnsafeParamCheck = false
            )
            if (searchKeywordViolation != null) {
                val reason = BlockReason(
                    BlockCategory.SAFESEARCH,
                    searchKeywordViolation.englishReason,
                    searchKeywordViolation.banglaReason
                )
                TamperShieldManager.showInstantShield(this)
                redirectBrowser(
                    pkg,
                    "sites",
                    getFearAllahHeading(),
                    if (isBangla()) searchKeywordViolation.banglaReason else searchKeywordViolation.englishReason,
                    getFearAllahSubheading(),
                    reason
                )
                return true
            }

            // 2. Block SafeSearch settings URLs across Google, Bing, DuckDuckGo, Brave, Yahoo, Yandex & Ecosia
            if (allowSafeSearchRewrite && SafeSearchGuard.isBlockedSettingsUrl(str)) {
                val nowSafeElapsed = SystemClock.elapsedRealtime()
                if (nowSafeElapsed - lastSafeSearchSettingsKickElapsed >= 450L) {
                    lastSafeSearchSettingsKickElapsed = nowSafeElapsed
                    val reason = BlockReason(
                        BlockCategory.SAFESEARCH,
                        "SafeSearch settings cannot be modified",
                        "সেফসার্চ সেটিংস পরিবর্তন করা যাবে না"
                    )
                    redirectBrowser(
                        pkg,
                        "sites",
                        getFearAllahHeading(),
                        if (isBangla()) reason.banglaValue else reason.triggerValue,
                        getFearAllahSubheading(),
                        reason
                    )
                }
                return true
            }

            // 3. Enforce strict SafeSearch query params across all allowed browsers with 3,000ms per-query loop protection
            if (allowSafeSearchRewrite) {
                val rewrite = SafeSearchGuard.enforceStrictSafeSearchDetails(str)
                if (rewrite != null && enforceSafeSearchRewriteWithCooldown(pkg, rewrite, nowElapsed)) {
                    return true
                }
            }
        }

        var exactTrigger: String? = null
        var isDomain = false
        val h = hostOf(str.lowercase())

        // C++ Zero-Heap mmap engine check (custom user rules)
        if (NativeBlockerBridge.isEngineReady()) {
            val matchedRule = NativeBlockerBridge.matchUrlRule(reusableCharBuffer, len)
            if (matchedRule != null) {
                val lowerRule = matchedRule.lowercase()
                val isKw = keywords.contains(lowerRule) ||
                    com.blocker.data.EncryptedBlocklistLoader.current.keywordSet.contains(lowerRule)
                if (!isKw || !isMatchShieldedByWhitelist(str.lowercase(), matchedRule)) {
                    isDomain = !isKw
                    exactTrigger = if (isDomain) (h ?: matchedRule) else matchedRule
                }
            }
        }
        if (exactTrigger == null) {
            val matched = matchAddress(str)
            if (matched != null) {
                exactTrigger = matched.first
                isDomain = matched.second
                if (isDomain && h != null) {
                    exactTrigger = h
                }
            }
        }

        if (exactTrigger != null) {
            lastCleanUrlHash = 0
            lastCleanUrlElapsedMs = 0L
            val reason = if (isDomain) {
                BlockReason(BlockCategory.DOMAIN_URL, exactTrigger)
            } else {
                BlockReason(BlockCategory.KEYWORD, exactTrigger)
            }
            redirectBrowser(
                pkg,
                if (isDomain) "sites" else "keywords",
                getFearAllahHeading(),
                if (isDomain) formatBlockedUrlBody(exactTrigger) else formatBlockedKeywordBody(exactTrigger),
                getFearAllahSubheading(),
                reason
            )
            return true
        }
        lastCleanUrlHash = textHash
        lastCleanUrlElapsedMs = nowElapsed
        return false
    }

    /**
     * Checks normalized hosts (including subdomains -> parent registrable domain),
     * decoded search queries (?q=, ?query=, ?p=, search?, %20 / +), and text keywords.
     */
    private fun matchAddress(raw: String): Pair<String, Boolean>? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val t = trimmed.lowercase()
        com.blocker.data.EncryptedBlocklistLoader.ensureLoadedBlocking(this)
        val hosts = com.blocker.data.EncryptedBlocklistLoader.extractCandidateHosts(t)
        for (host in hosts) {
            com.blocker.data.EncryptedBlocklistLoader.findMatchingDomain(host, domains)?.let {
                return Pair(it, true)
            }
            if (tlds.any { tld -> tld.isNotEmpty() && host.endsWith(tld.lowercase()) }) {
                return Pair(host, true)
            }
            com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInHost(host, keywords, whitelist)?.let {
                return Pair(it, false)
            }
        }
        val decodedQueries = com.blocker.data.EncryptedBlocklistLoader.extractDecodedSearchQueries(trimmed)
        for (q in decodedQueries) {
            val qLower = q.lowercase()
            wholeWordHit(qLower)?.let { return Pair(it, false) }
            com.blocker.data.EncryptedBlocklistLoader.findBlockedDomainInInput(qLower, domains)?.let {
                return Pair(it, true)
            }
        }
        val decodedFullLower = com.blocker.data.EncryptedBlocklistLoader
            .safeUrlDecode(trimmed, plusAsSpace = true)
            .lowercase()
        wholeWordHit(decodedFullLower)?.let { return Pair(it, false) }
        return null
    }

    private fun hostOf(t: String): String? =
        com.blocker.data.EncryptedBlocklistLoader.normalizeHost(t)

    // ---------- Screen content monitor ----------

    private fun scanScreen(pkg: String) {
        if (pkg == packageName || isSettingsPkg(pkg) || isActualSettingsPkg(pkg) || pkg in exempt ||
            pkg == "com.instagram.android" || pkg == "com.instagram.lite" ||
            MessagingAppExclusions.isExcludedMessagingApp(this, pkg)
        ) return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != pkg) {
            recycleNode(root)
            return
        }
        val now = System.currentTimeMillis()
        if (now < (quietUntil[pkg] ?: 0L)) {
            recycleNode(root)
            return
        }
        if (now - (lastScan[pkg] ?: 0L) < SCAN_GAP_MS) {
            recycleNode(root)
            return
        }
        lastScan[pkg] = now
        isScanningAtomic.set(true)

        try {
            val sb = StringBuilder()
            collectText(root, sb, 0, intArrayOf(100))
            if (sb.isEmpty()) return

            if (NativeBlockerBridge.isEngineReady()) {
                val len = minOf(sb.length, reusableCharBuffer.size)
                for (i in 0 until len) {
                    reusableCharBuffer[i] = sb[i]
                }
                val matchedRule = NativeBlockerBridge.matchTextRule(reusableCharBuffer, len)
                if (matchedRule != null) {
                    val fullText = sb.toString().lowercase()
                    if (!isMatchShieldedByWhitelist(fullText, matchedRule)) {
                        screenHit(pkg, matchedRule)
                        return
                    }
                }
            }

            val kw = wholeWordHit(sb.toString().lowercase()) ?: return
            screenHit(pkg, kw)
        } finally {
            isScanningAtomic.set(false)
            recycleNode(root)
        }
    }

    private fun isMatchShieldedByWhitelist(fullText: String, matchedRule: String): Boolean =
        com.blocker.data.EncryptedBlocklistLoader.isExcludedKeyword(matchedRule) ||
            com.blocker.data.EncryptedBlocklistLoader.isMatchShieldedByWhitelist(fullText, matchedRule, whitelist) ||
            com.blocker.data.EncryptedBlocklistLoader.isCoveredOnlyByExcludedDebuggingPhrases(fullText, matchedRule)

    private fun wholeWordHit(t: String): String? {
        com.blocker.data.EncryptedBlocklistLoader.ensureLoadedBlocking(this)
        return com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInText(t, keywords, whitelist)
    }

    private fun screenHit(pkg: String, kw: String) {
        val reason = BlockReason(BlockCategory.KEYWORD, kw)
        if (isApprovedBrowserForScanning(pkg)) {
            redirectBrowser(
                pkg = pkg,
                kind = "screen",
                heading = getFearAllahHeading(),
                body = formatBlockedKeywordBody(kw),
                subheading = getFearAllahSubheading(),
                blockReason = reason
            )
            return
        }
        quietUntil[pkg] = System.currentTimeMillis() + 600L
        BlockerStore.incr(this, "screen")
        showOverlay(
            getFearAllahHeading(),
            formatBlockedKeywordBody(kw),
            5000,
            getFearAllahSubheading(),
            getAstaghfirullahButton(),
            reason
        )
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    /**
     * Immediately ejects the blocked browser page and displays Blocker's Royal Purple frosted-glass Warning overlay.
     * Escalates from GLOBAL_ACTION_BACK to GLOBAL_ACTION_HOME if repeated within 1.5s so the user cannot stay on the page.
     */
    private fun redirectBrowser(
        pkg: String,
        kind: String,
        heading: String,
        body: String,
        subheading: String? = null,
        blockReason: BlockReason? = null
    ) {
        val nowElapsed = SystemClock.elapsedRealtime()
        val repeatedWithinWindow = pkg == lastBrowserBlockPkg && (nowElapsed - lastBrowserBlockElapsedMs) in 180L..1500L
        lastBrowserBlockElapsedMs = nowElapsed
        lastBrowserBlockPkg = pkg
        lastCleanUrlHash = 0
        lastCleanUrlElapsedMs = 0L
        quietUntil[pkg] = System.currentTimeMillis() + 180L
        BlockerStore.incr(this, kind)
        WeeklyInsightsStore.recordBlock(this)
        TamperShieldManager.showInstantShield(this)
        showOverlay(heading, body, 5000, subheading, getAstaghfirullahButton(), blockReason)
        val isWebApk = BrowserRegistry.isWebApkPackage(pkg)
        main.post {
            runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
            if (isWebApk || repeatedWithinWindow) {
                runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
            }
            main.postDelayed({
                runCatching { performGlobalAction(GLOBAL_ACTION_BACK) }
                if (isWebApk || repeatedWithinWindow) {
                    runCatching { performGlobalAction(GLOBAL_ACTION_HOME) }
                }
            }, 90L)
        }
    }

    private fun labelOf(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    // ---------- Settings shield ----------

    private fun isOurAdminActive(): Boolean = runCatching {
        val dpm = getSystemService(DEVICE_POLICY_SERVICE) as? android.app.admin.DevicePolicyManager ?: return false
        val blockerAdmin = android.content.ComponentName(this, BlockerDeviceAdminReceiver::class.java)
        dpm.isAdminActive(blockerAdmin)
    }.getOrDefault(false)

    private fun delayTimerWindowOpen(): Boolean =
        BlockerStore.guardOpen(this, "protection") || BlockerStore.guardOpen(this, "shield")

    private fun collectNodeTextAndDesc(n: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int, budget: IntArray) {
        if (n == null || depth > 20 || budget[0]-- <= 0) return
        val visible = runCatching { n.isVisibleToUser }.getOrDefault(true)
        if (!visible && depth > 0) return
        n.safeText()?.let { if (it.isNotEmpty()) sb.append(it).append(' ') }
        n.safeDesc()?.let { if (it.isNotEmpty()) sb.append(it).append(' ') }
        val count = n.safeChildCount()
        for (i in 0 until count) {
            if (budget[0] <= 0) break
            val c = n.safeGetChild(i) ?: continue
            collectNodeTextAndDesc(c, sb, depth + 1, budget)
            recycleNode(c)
        }
    }

    private fun findAdbCancelButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val byId = runCatching { root.findAccessibilityNodeInfosByViewId("android:id/button2") }.getOrNull()
        if (!byId.isNullOrEmpty()) {
            val picked = byId.firstOrNull { runCatching { it.isVisibleToUser }.getOrDefault(true) } ?: byId.first()
            for (n in byId) if (n !== picked) recycleNode(n)
            return picked
        }
        val labels = listOf("Cancel", "CANCEL", "Deny", "বাতিল")
        for (lbl in labels) {
            val list = runCatching { root.findAccessibilityNodeInfosByText(lbl) }.getOrNull() ?: continue
            var picked: AccessibilityNodeInfo? = null
            for (n in list) {
                val vis = runCatching { n.isVisibleToUser }.getOrDefault(true)
                val nt = normalizeUiLabel(n.safeText()).ifEmpty { normalizeUiLabel(n.safeDesc()) }
                val isBtn = n.safeClassName()?.toString()?.contains("Button", ignoreCase = true) == true || n.isClickable
                if (picked == null && vis && isBtn && (nt == "cancel" || nt == "deny" || nt == "don't allow" || nt == "বাতিল")) {
                    picked = n
                } else {
                    recycleNode(n)
                }
            }
            if (picked != null) return picked
        }
        return null
    }

    private fun checkAdbConfirmationDialog(ev: AccessibilityEvent?, pkg: String): Boolean {
        if (pkg == packageName) return false
        if (!shouldProtectDebugging()) return false
        if (pkg != "com.android.systemui" && pkg != "android" && !isSettingsPkg(pkg)) return false

        val roots = ArrayList<AccessibilityNodeInfo>(4)
        val owned = ArrayList<AccessibilityNodeInfo>(4)
        runCatching { rootInActiveWindow }.getOrNull()?.let { r ->
            if (r.packageName?.toString() == packageName) {
                recycleNode(r)
            } else {
                roots.add(r)
                owned.add(r)
            }
        }
        ev?.source?.let { s ->
            if (s.packageName?.toString() != packageName && roots.none { it == s }) roots.add(s)
        }

        try {
            var matchedRoot: AccessibilityNodeInfo? = null
            for (r in roots) {
                val rCls = r.safeClassName()?.toString().orEmpty()
                val sb = StringBuilder()
                collectNodeTextAndDesc(r, sb, 0, intArrayOf(120))
                val t = sb.toString().lowercase()
                val isUsbAuth = "allow usb debugging" in t ||
                    ("usb debugging" in t && ("fingerprint" in t || "rsa" in t || "always allow" in t || "this computer" in t))
                val isWifiAuth = "allow wireless debugging" in t ||
                    ("wireless debugging" in t && ("this network" in t || "fingerprint" in t || "always allow" in t || ("pair" in t && "network" in t)))
                val isAdbCls = rCls.contains("AdbDialog", ignoreCase = true) ||
                    rCls.contains("EnableAdb", ignoreCase = true)
                if (isUsbAuth || isWifiAuth || isAdbCls) {
                    matchedRoot = r
                    break
                }
            }
            if (matchedRoot == null) return false

            TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)

            val cancelBtn = findAdbCancelButton(matchedRoot)
            if (cancelBtn != null) {
                runCatching {
                    if (cancelBtn.isClickable) {
                        cancelBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    } else {
                        var p: AccessibilityNodeInfo? = cancelBtn.parent
                        var hops = 0
                        while (p != null && hops++ < 3) {
                            val currentP = p
                            if (currentP.isClickable) {
                                currentP.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                                recycleNode(currentP)
                                p = null
                                break
                            }
                            val next = currentP.parent
                            recycleNode(currentP)
                            p = next
                        }
                        if (p != null) recycleNode(p)
                    }
                    Unit
                }
                recycleNode(cancelBtn)
            }

            if (isAutoDisableAdbModeActive()) {
                triggerAutoDisableAdbStep()
            } else {
                main.postDelayed({ enforceDebuggingInPlaceNow() }, 120L)
            }
            return true
        } finally {
            for (r in owned) recycleNode(r)
        }
    }

    private fun collectPowerTokens(n: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int, budget: IntArray) {
        if (n == null || depth > 20 || budget[0]-- <= 0) return
        n.text?.let { sb.append(it).append(' ') }
        n.contentDescription?.let { sb.append(it).append(' ') }
        n.viewIdResourceName?.let { sb.append(it).append(' ') }
        val count = n.childCount
        for (i in 0 until count) {
            if (budget[0] <= 0) break
            val c = n.getChild(i) ?: continue
            collectPowerTokens(c, sb, depth + 1, budget)
            runCatching { c.safeRecycle() }
        }
    }

    private fun isPowerNodeOrTree(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val cls = node.className?.toString().orEmpty()
        if (cls.contains("GlobalActions", ignoreCase = true) ||
            cls.contains("PowerDialog", ignoreCase = true) ||
            cls.contains("ShutdownActivity", ignoreCase = true) ||
            cls.contains("RestartActivity", ignoreCase = true) ||
            cls.contains("PowerActivity", ignoreCase = true) ||
            cls.contains("PowerMenu", ignoreCase = true) ||
            cls.contains("PowerUI", ignoreCase = true)) {
            return true
        }

        val sb = StringBuilder()
        collectPowerTokens(node, sb, 0, intArrayOf(120))
        val text = sb.toString().lowercase()

        // Absolute safeguard: if this node mentions Blocker or our own settings toggles, do NOT block
        if ("prevent power off" in text || (packageName.lowercase() in text && "system" !in text)) return false

        val hasPowerOff = "power off" in text || "shut down" in text || "shutdown" in text ||
            "power down" in text || "slide down to power off" in text ||
            "swipe down to power off" in text || "পাওয়ার অফ" in text || "পাওয়ার বন্ধ" in text ||
            "বন্ধ করুন" in text || "action_power" in text || "btn_power" in text
        val hasRestart = "restart" in text || "reboot" in text || "slide up to reboot" in text ||
            "swipe up to restart" in text || "রিস্টার্ট" in text || "পুনরায় চালু" in text ||
            "action_reboot" in text || "btn_reboot" in text
        val hasEmergency = "emergency" in text || "lockdown" in text || "safe mode" in text || "জরুরি" in text

        return (hasPowerOff && (hasRestart || hasEmergency))
    }

    private var lastPowerMenuHit = 0L

    private fun checkPowerMenuDialog(ev: AccessibilityEvent?, pkg: String): Boolean {
        if (!BlockerStore.preventPowerOff(this)) return false
        if (BlockerStore.guardOpen(this, "power_menu")) return false
        if (pkg == packageName || isLauncherPkg(pkg)) return false

        // Check if any interactive window is a power dialog / global actions
        var detectedPowerNode: AccessibilityNodeInfo? = null
        val wins = runCatching { windows }.getOrNull()
        if (!wins.isNullOrEmpty()) {
            for (w in wins) {
                if (w.type != AccessibilityWindowInfo.TYPE_SYSTEM) continue
                val r = runCatching { w.root }.getOrNull() ?: continue
                if (r.packageName?.toString() == packageName) {
                    runCatching { r.safeRecycle() }
                    continue
                }
                if (isPowerNodeOrTree(r)) {
                    detectedPowerNode = r
                    break
                }
                runCatching { r.safeRecycle() }
            }
        }

        // Fallback: check event source only if it belongs to system UI or android framework
        if (detectedPowerNode == null && (pkg == "android" || pkg == "com.android.systemui")) {
            val src = ev?.source
            if (src != null && isPowerNodeOrTree(src)) {
                detectedPowerNode = src
            } else {
                runCatching { src?.safeRecycle() }
                val root = rootInActiveWindow
                if (root != null && isPowerNodeOrTree(root)) {
                    detectedPowerNode = root
                } else {
                    runCatching { root?.safeRecycle() }
                }
            }
        }

        if (detectedPowerNode != null) {
            try {
                val now = System.currentTimeMillis()
                if (now - lastPowerMenuHit < 500L) return true
                lastPowerMenuHit = now

                // 1. INSTANT BLACKOUT SHIELD: Block touches to "Power off" immediately!
                TamperShieldManager.showInstantShield(this)

                // 2. DISMISS / CANCEL ACTIONS
                performGlobalAction(GLOBAL_ACTION_HOME)
                performGlobalAction(GLOBAL_ACTION_BACK)
                if (Build.VERSION.SDK_INT >= 31) {
                    performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
                }
                collapseNotificationShade()
                BlockerStore.incr(this, "tamper")

                // 3. Floating HUD & bilingual dialog overlay
                OverlayHudManager.show(
                    this,
                    if (isBangla()) "পাওয়ার অফ লক করা" else "Powering off is locked",
                    4
                )
                showOverlay(
                    if (isBangla()) "পাওয়ার অফ লক করা" else "Power Off Locked",
                    formatPowerOffLockedBody(),
                    4000,
                    getProtectionActiveSubheading(),
                    getUnderstoodButton()
                )
                return true
            } finally {
                runCatching { detectedPowerNode.safeRecycle() }
            }
        }
        return false
    }

    private var lastScheduledPowerHit = 0L

    private fun shouldBlockScheduledPower(): Boolean {
        // If power off protection is toggled OFF, or the 2-hour delay unlock window is open, NEVER block power actions!
        if (!BlockerStore.preventPowerOff(this) || BlockerStore.guardOpen(this, "power_menu")) {
            return false
        }
        return true
    }

    private fun clickCancelOrDismiss(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false
        val cancelLabels = listOf("cancel", "dismiss", "stop", "postpone", "later", "abort", "close")
        for (label in cancelLabels) {
            val nodes = runCatching { root.findAccessibilityNodeInfosByText(label) }.getOrNull() ?: continue
            for (node in nodes) {
                if (node == null) continue
                if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
                val parent = node.parent
                if (parent != null && parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true
                }
            }
        }
        return false
    }

    private fun isScheduledPowerSettingsScreen(root: AccessibilityNodeInfo?, text: String, evCls: String, pkg: String): Boolean {
        var t = text.lowercase()
        if (t.isEmpty() && root != null) {
            val sb = StringBuilder()
            collectText(root, sb, 0, intArrayOf(100))
            t = sb.toString().lowercase()
        }
        val cls = evCls.lowercase()
        val pkgLower = pkg.lowercase()

        // 1. MediaTek or OEM scheduled power package
        if (pkgLower == "com.mediatek.schpwronoff" || pkgLower.contains("schpwronoff")) return true

        // 2. Class names across Android skins
        if (cls.contains("schedulepower") || cls.contains("schpwronoff") ||
            cls.contains("scheduledpower") || cls.contains("autopoweronoff") ||
            cls.contains("poweronoffschedule")) {
            return true
        }

        // Parent menu exclusion (so we don't accidentally block the top-level System or Settings menu)
        val isParentMenu = "language" in t || "gesture" in t || "backup" in t || "reset" in t ||
            "keyboard" in t || "system update" in t || "about phone" in t || "battery" in t ||
            "display" in t || "sound" in t || "network & internet" in t || "wallpaper" in t ||
            "accessibility" in t || "apps & notifications" in t
        if (isParentMenu) return false

        // 3. Screen content phrases indicating the scheduled power subpage
        if ("scheduled power" in t || "schedule power" in t || "auto power on/off" in t ||
            "auto power off" in t || "power on/off schedule" in t || "automatic power on/off" in t ||
            "scheduled shutdown" in t || "schedule shutdown" in t) {
            return true
        }

        // 4. Samsung Auto restart at set times subpage
        if ("auto restart at set times" in t || ("auto restart" in t && ("restart when needed" in t || "schedule" in t))) {
            return true
        }

        return false
    }

    private fun checkScheduledPowerOff(ev: AccessibilityEvent, pkg: String): Boolean {
        if (!shouldBlockScheduledPower()) return false
        if (pkg == packageName) return false

        val pkgLower = pkg.lowercase()
        val evCls = runCatching { ev.className?.toString().orEmpty().lowercase() }.getOrDefault("")
        val isMtkSch = pkgLower == "com.mediatek.schpwronoff" || pkgLower.contains("schpwronoff")

        val root = ev.source ?: rootInActiveWindow
        val rootPkg = runCatching { root?.packageName?.toString().orEmpty().lowercase() }.getOrDefault("")
        if (rootPkg == packageName.lowercase()) return false

        val sb = StringBuilder()
        if (root != null) {
            collectText(root, sb, 0, intArrayOf(200))
        }
        val text = sb.toString().lowercase()

        // Never trigger on Blocker settings
        if ("blocker" in text || "prevent power off" in text || packageName.lowercase() in text) return false

        // A. Countdown / Scheduled Shutdown Dialog: when a scheduled shutdown alarm actually fires!
        val isShutdownAlert = (isMtkSch || isSettingsPkg(pkgLower) || pkgLower == "android" || pkgLower == "com.android.systemui") &&
            (evCls.contains("shutdown") || evCls.contains("alert") || evCls.contains("dialog")) &&
            ("scheduled power" in text || "auto power off" in text || "schedule power" in text || "schedule shutdown" in text ||
             (isMtkSch && ("shut down" in text || "shutdown" in text || "power off" in text)))

        if (isShutdownAlert || (isMtkSch && (evCls.contains("shutdown") || "cancel" in text))) {
            val now = System.currentTimeMillis()
            if (now - lastScheduledPowerHit < 800L) return true
            lastScheduledPowerHit = now

            // Immediately abort the scheduled shutdown by pressing Cancel
            clickCancelOrDismiss(root)

            // Dismiss dialog via back action, collapse shade, kick to home
            performGlobalAction(GLOBAL_ACTION_BACK)
            collapseNotificationShade()
            kickToHome()
            BlockerStore.incr(this, "tamper")

            showOverlay(
                if (isBangla()) "পাওয়ার অফ লক করা" else "Power Off Locked",
                if (isBangla()) "আপনার সুরক্ষার জন্য স্বয়ংক্রিয় পাওয়ার অফ বাতিল করা হয়েছে।\n\nঅবিচল থাকুন।" else "Scheduled power off was cancelled for your protection.\n\nRemain steadfast.",
                5000,
                getProtectionActiveSubheading(),
                getUnderstoodButton()
            )
            return true
        }

        // B. Scheduled Power On/Off settings screen: prevent user from scheduling a shutdown
        if (isScheduledPowerSettingsScreen(root, text, evCls, pkgLower)) {
            val now = System.currentTimeMillis()
            if (now - lastScheduledPowerHit < 800L) return true
            lastScheduledPowerHit = now

            kickToHome()
            BlockerStore.incr(this, "tamper")

            showOverlay(
                getTamperHeading(),
                formatScheduledPowerLockedBody(),
                5000,
                getProtectionActiveSubheading(),
                getUnderstoodButton()
            )
            return true
        }

        return false
    }

    private fun checkDangerDialog(pkg: String, ev: AccessibilityEvent): Boolean {
        if (pkg == packageName) return false
        if (!isTamperEngineArmedNow()) return false
        if (ScopedTamperGuard.isIgnoredTamperEventPure(ev.eventType, pkg, null, ev.className?.toString().orEmpty())) return false
        if (!ScopedTamperGuard.isExplicitSystemTamperHost(pkg, null, ev.className?.toString().orEmpty())) return false
        if (!selfProtectionActive()) return false
        val root = rootInActiveWindow ?: return false
        val rootPkg = root.packageName?.toString().orEmpty()
        if (rootPkg.isEmpty() || rootPkg == packageName) return false
        if (ScopedTamperGuard.isIgnoredTamperEventPure(ev.eventType, pkg, rootPkg, root.className?.toString().orEmpty())) return false
        if (!ScopedTamperGuard.isExplicitSystemTamperHost(pkg, rootPkg, root.className?.toString().orEmpty())) return false

        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(250))
        val rawT = sb.toString().lowercase()
        if (ScopedTamperGuard.hasApkFileReference(rawT)) return false
        if ("tamper protection" in rawT || "uninstall protected" in rawT || "power off locked" in rawT || "focus mode" in rawT || "নিরাপত্তা সুরক্ষা" in rawT) return false
        val t = rawT.replace("prevents blocker from being uninstalled.", "")
        val rootCls = root.className?.toString()?.lowercase().orEmpty()
        val evCls = ev.className?.toString()?.lowercase().orEmpty()

        if (shouldAllowDndScreen(pkg, rootCls, t) || shouldAllowDndScreen(pkg, evCls, t)) {
            return false
        }

        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val isOurApp = matchesSelfIdentity(t) || isSelfMentioned(ev)

        // If this is PackageInstaller or an install/update dialog, strictly distinguish between Uninstall vs Update/Install:
        if (isInstallerPkg(pkg) || isInstallerPkg(rootPkg) || (!isSettingsPkg(pkg) && isInstallOrUpdateDialog(ev, root))) {
            val evCls = ev.className?.toString().orEmpty().lowercase()
            val isUninstall = "do you want to uninstall" in t || "uninstall this app" in t ||
                ("uninstall" in t && ("cancel" in t || "ok" in t || "app" in t || "বাতিল" in t)) ||
                "uninstall" in evCls
            if (!isUninstall) {
                // This is an install or update dialog (e.g. "Do you want to update this app?")
                // ALWAYS ALLOW IT! Never block or auto-cancel updates!
                return false
            }
            if (!isOurApp) {
                // Scoped identity check: Not targeting Blocker, ALLOW uninstalling freely!
                return false
            }
        }

        // 0. Accessibility Settings (all pages + Stop Blocker confirmation dialog)
        if (isBlockedAccessibilityScreen(root, ev, t) || isBlockerAccessibilityDetailsScreen(root, ev, t)) {
            val appLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
            kickFromA11yDetails(ScopedTamperGuard.isStopAccessibilityConfirmation(t, appLower), settingsPkg = pkg)
            return true
        }

        // Exempt legitimate Device Admin Activation screen and other apps' Device Admin
        val isDeviceAdminActivation = isDeviceAdminScreenOrSetup(root, rootCls, t)
        val hasActivate = "activate" in t || "turn on" in t || "সক্রিয়" in t || "সক্রিয়" in t
        if (isDeviceAdminActivation) {
            if (isOurAdminActive() && isExplicitDeviceAdminDeactivation(root, t) && isBlockerDeviceAdminDetail(root, ev, t)) {
                autoCancelDialog(root)
                lockOutOfSettings("Device Admin settings are locked while Protection Mode is active.")
                return true
            }
            return false // Legitimate device admin setup / activation OR other app deactivation! NEVER block!
        }

        // 1. Uninstall attempt (package installer or confirmation dialog)
        val isUninstallDialog = ("do you want to uninstall" in t || "uninstall this app" in t ||
            ("uninstall" in t && ("cancel" in t || "ok" in t || "app" in t || "বাতিল" in t))) && !isDeviceAdminActivation
        val isUninstall = isUninstallDialog && isOurApp
        if (isUninstall) {
            viewingBlockerSettingsUntil = now + 45_000L
            autoCancelDialog(root)
            TamperShieldManager.showInstantShield(this)
            performGlobalAction(GLOBAL_ACTION_HOME)
            kickToHome()
            BlockerStore.incr(this, "tamper")
            OverlayHudManager.show(this, if (isBangla()) "ব্লকার আনইনস্টল সুরক্ষিত" else "Blocker uninstall is protected", 2)
            showOverlay(
                if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                formatTamperCovenantBody(if (isBangla()) "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকার আনইনস্টল করা সম্ভব নয়।" else "Blocker cannot be uninstalled while Protection Mode is active."),
                5000,
                getProtectionActiveSubheading(),
                getUnderstoodButton()
            )
            return true
        }

        // 2. Clear data / delete app data / storage clearing
        val isStorageDanger = "delete app data" in t || "all this app" in t || "all of this app" in t ||
            ("delete" in t && "permanently" in t) ||
            ("clear" in t && ("storage" in t || "data" in t))
        if (isStorageDanger && isOurApp) {
            viewingBlockerSettingsUntil = now + 45_000L
            autoCancelDialog(root)
            TamperShieldManager.showInstantShield(this)
            performGlobalAction(GLOBAL_ACTION_HOME)
            BlockerStore.incr(this, "tamper")
            OverlayHudManager.show(this, if (isBangla()) "অ্যাপ ডেটা মোছা সুরক্ষিত" else "Clearing Blocker storage is protected", 1)
            return true
        }

        // 3. Device Admin deactivation attempt (strictly requires our admin active, targeting Blocker, and explicit deactivation action)
        val isAdminDeactivate = isOurAdminActive() && isBlockerDeviceAdminDetail(root, ev, t) && (
            "deactivate this device admin" in t || "deactivate this device administrator" in t ||
            "deactivate admin app" in t || "remove device admin" in t ||
            ("deactivate" in t && ("admin" in t || "device" in t) && !hasActivate)
        )
        if (isAdminDeactivate && !isLegitimatePermissionScreen(root, t)) {
            autoCancelDialog(root)
            lockOutOfSettings("Device Admin settings are locked while Protection Mode is active.")
            return true
        }

        // 4. App Info screen for Blocker (Open / Uninstall / Force stop / Storage / Permissions)
        val isAppInfoScreen = isOurApp && !isDeviceAdminActivation && !isLegitimatePermissionScreen(root, t) && (
            "app info" in t || "application info" in t || "app details" in t ||
            "force stop" in t || "storage" in t || "clear" in t || "storage & cache" in t ||
            "uninstall" in t || "disable" in t ||
            ("notifications" in t && "permissions" in t) ||
            ("mobile data" in t && "battery" in t) ||
            ("open" in t && ("uninstall" in t || "disable" in t || "permissions" in t || "force stop" in t))
        ) && !("all apps" in t && "force stop" !in t && "storage" !in t)
        if (isAppInfoScreen) {
            viewingBlockerSettingsUntil = now + 45_000L
            autoCancelDialog(root)
            kickFromAppInfo()
            return true
        }

        return false
    }

    private fun checkSettings(ev: AccessibilityEvent) {
        val shieldOn = shieldEngaged()
        val dtOn = shouldBlockDateTime()
        val schOn = shouldBlockScheduledPower()
        val dbgOn = shouldProtectDebugging()
        if (!shieldOn && !dtOn && !schOn && !dbgOn) {
            return
        }
        val root = rootInActiveWindow ?: ev.source ?: return
        val pkg = root.packageName?.toString().orEmpty().ifEmpty { ev.packageName?.toString().orEmpty() }
        val cls = root.className?.toString().orEmpty()
        val evCls = ev.className?.toString().orEmpty()
        val evText = ev.text.joinToString(" ").lowercase()

        if (dbgOn && checkAdbConfirmationDialog(ev, pkg)) {
            return
        }
        if (dtOn && enforceDateTimeScreenBlock(root, evCls, cls)) {
            return
        }
        if (dbgOn && enforceDevOrDebuggingScreenBlock(ev, pkg, root)) {
            return
        }

        if (shouldAllowDndScreen("com.android.settings", cls, evText) ||
            shouldAllowDndScreen("com.android.settings", evCls, evText) ||
            shouldAllowNotificationAccessScreen("com.android.settings", cls, evText) ||
            shouldAllowNotificationAccessScreen("com.android.settings", evCls, evText)
        ) {
            return
        }

        if (shieldOn && isOurAdminActive() && !isLegitimatePermissionScreen(root, evText)) {
            if (cls in DEVICE_ADMIN_LIST_CLASSES) {
                viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
                autoCancelDialog(root)
                lockOutOfSettings()
                return
            }
            if (cls in DEVICE_ADMIN_DETAIL_CLASSES ||
                cls.contains("DeviceAdminAdd", ignoreCase = true) ||
                cls.contains("DeviceAdmin", ignoreCase = true)) {
                viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
                autoCancelDialog(root)
                lockOutOfSettings()
                return
            }

            // Generic uninstall-confirmation dialog, independent of exact class/package: catches
            // "Do you want to uninstall this app?" whether it names Blocker explicitly or not, as long
            // as we recently saw Blocker-specific admin/app-info content (viewingBlockerSettingsUntil).
            // This is what actually catches the follow-up install-confirmation screen that appears
            // right after the device-admin "disable and uninstall" step.
            run {
                val evTextNow = ev.text.joinToString(" ").lowercase()
                val quickSb = StringBuilder()
                collectText(root, quickSb, 0, intArrayOf(300))
                val quickT = "${quickSb.toString().lowercase()} $evTextNow"
                val looksLikeUninstall = "do you want to uninstall" in quickT ||
                    ("uninstall" in quickT && ("cancel" in quickT || "ok" in quickT))
                val nowMs = System.currentTimeMillis()
                if (looksLikeUninstall && (nowMs < viewingBlockerSettingsUntil || "blocker" in quickT)) {
                    viewingBlockerSettingsUntil = nowMs + 30_000L
                    autoCancelDialog(root)
                    lockOutOfSettings("Blocker cannot be uninstalled while Protection Mode is active.")
                    return
                }
            }
        }

        if (root.packageName?.toString() == packageName) return
        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(800))
        val rawT = sb.toString().lowercase()
        if ("tamper protection" in rawT || "uninstall protected" in rawT || "power off locked" in rawT || "focus mode" in rawT || "নিরাপত্তা সুরক্ষা" in rawT) return
        // Strip Blocker's own device-admin explanation text before matching: it legitimately contains
        // "blocker" + "uninstalled" together, which would otherwise look identical to a real attempt.
        val t = rawT.replace("prevents blocker from being uninstalled.", "")
        val fullText = "$t $evText"

        if (shieldOn) {
            // Accessibility Settings Full-Page Block
            if (isBlockedAccessibilityScreen(root, ev, fullText) || isBlockerAccessibilityDetailsScreen(root, ev, fullText)) {
                val appLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
                kickFromA11yDetails(ScopedTamperGuard.isStopAccessibilityConfirmation(fullText, appLower), settingsPkg = pkg)
                return
            }
        }

        // Scheduled Power Off guard: strictly blocks scheduled shutdown configuration
        if (schOn && isScheduledPowerSettingsScreen(root, fullText, evCls, root.packageName?.toString().orEmpty())) {
            kickToHome()
            BlockerStore.incr(this, "tamper")
            showOverlay(getTamperHeading(), formatScheduledPowerLockedBody(), 5000, getProtectionActiveSubheading(), getUnderstoodButton())
            return
        }

        if (!shieldOn) return

        // 3. App Storage Clearing & App Info Protection for Blocker (even if Device Admin was removed)
        val storageRiskTerms = listOf(
            "clear storage", "clear data", "manage space", "clear cache", "delete app data", "clear all data",
            "delete data", "clear app data", "all of this app's data will be deleted", "all this app's data will be deleted"
        )
        val isStorageRisk = storageRiskTerms.any { it in fullText }
        val isOurApp = "blocker" in fullText || packageName.lowercase() in fullText
        val hasRiskAction = APP_RISK_TERMS.any { it in fullText } || isStorageRisk

        // If currently viewing Blocker's settings or app details
        if (isOurApp && !isLegitimatePermissionScreen(root, fullText) && !isInstallOrUpdateDialog(ev, root)) {
            val hasDestructiveAction = "force stop" in fullText || "uninstall" in fullText || "disable" in fullText ||
                "clear storage" in fullText || "clear data" in fullText || "manage space" in fullText || "storage & cache" in fullText
            if (hasDestructiveAction) {
                viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
                lockOutOfSettings("Blocker app settings and storage are locked while Protection Mode is active.")
                return
            }
        }

        // If viewing storage screen/dialog: requires storage-specific terms + timer context or our app name
        val nowTs = System.currentTimeMillis()
        val isOnStorageScreen = isStorageRisk || "storage & cache" in fullText || "user data" in fullText
        if (isOnStorageScreen && (nowTs < viewingBlockerSettingsUntil || isOurApp)) {
            viewingBlockerSettingsUntil = nowTs + 30_000L
            lockOutOfSettings("Clearing app storage for Blocker is locked while Protection Mode is active.")
            return
        }

        // Independent check for system "Delete app data?" confirmation dialog
        if (("delete app data" in fullText || "clear app data" in fullText || "all this app's data will be deleted" in fullText || "all of this app's data will be deleted" in fullText) &&
            (nowTs < viewingBlockerSettingsUntil || isOurApp)) {
            lockOutOfSettings("Clearing app storage for Blocker is locked while Protection Mode is active.")
            return
        }

        if (isOurApp && hasRiskAction) {
            viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
            lockOutOfSettings("Blocker app settings and storage are locked while Protection Mode is active.")
            return
        }
    }

    // ---------- Blocker App Info guard ----------
    //
    // Closes the Settings > Apps > App management > App list > Blocker route (the page with Open / Uninstall /
    // Force stop) and the "Deactivate & uninstall" page that Uninstall leads to. A page is recognised when BOTH
    // are on screen at the same moment:
    //   1. the app's name   - resolved at runtime from the app's own label (= @string/app_name), exact match
    //   2. an action label  - "Uninstall", "Force stop" or "Deactivate" (static OS strings)
    // The version is deliberately NOT required: it is the last row Settings draws (bottom of the list) and the
    // Deactivate & uninstall page does not show it at all, so waiting for it only delayed or missed the block.
    //
    // Four layers, fastest first:
    //   a. Row tap: tapping a row labelled exactly "Blocker" inside Settings sends Home BEFORE the page opens.
    //   b. Device admin screens: the window class (DeviceAdminAdd etc.) is checked on the event itself, no IPC.
    //   c. Event-triggered scan: every window-open / content event queues one scan at the front of the scanner
    //      thread's queue instead of waiting for the next tick.
    //   d. Ticker: the scanner polls every 25 ms for 1.5 s after a window opens (60 ms afterwards).
    //
    // Latency model: the accessibility callback only ARMS the scanner (a few field writes, no IPC). The scanner
    // runs on its own HandlerThread, so it is never stuck behind the heavier main-thread Settings handlers. Each
    // poll is ONE targeted findAccessibilityNodeInfosByText lookup for the usual non-match (2 worst case). A
    // bounded early-exit walk is kept as a fallback for screens whose framework doesn't answer text lookups
    // (e.g. Compose) and only runs on every 6th poll.

    private fun selfProtectionActive(): Boolean {
        if (!ProtectionStateCache.isProtectionActiveNow(this)) return false
        if (!BlockerStore.shield(this)) return false
        if (DeviceOwnerController.isDeviceOwner(this)) return false
        if (BlockerStore.guardOpen(this, "protection") || BlockerStore.guardOpen(this, "shield")) return false
        return true
    }

    private fun shieldEngaged(): Boolean = selfProtectionActive()

    @Suppress("DEPRECATION")
    private fun loadAppIdentity() {
        appLabel = runCatching { applicationInfo.loadLabel(packageManager).toString().trim() }.getOrDefault("")
        if (appLabel.isEmpty()) appLabel = "Blocker"
        appVersionName = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName.orEmpty().trim()
        }.getOrDefault("")
    }

    private fun looksLikeAppInfoClass(cls: CharSequence?): Boolean {
        val c = cls?.toString()?.lowercase() ?: return false
        return APP_INFO_CLASS_HINTS.any { it in c }
    }

    /** Window title (event text or content description) equal to the app's name - the title bar of Blocker's own App Info page. */
    private fun titleIsAppName(ev: AccessibilityEvent): Boolean {
        val label = if (appLabel.isNotEmpty()) appLabel else "Blocker"
        for (t in ev.text) if (t != null && isAppNameText(t.toString(), label, appVersionName)) return true
        val cd = ev.contentDescription?.toString()
        if (cd != null && isAppNameText(cd, label, appVersionName)) return true
        return false
    }

    private fun matchesSelfIdentity(text: CharSequence?): Boolean {
        if (text.isNullOrBlank()) return false
        val s = text.toString().trim()
        if (s.endsWith(".apk", ignoreCase = true) || s.contains(".apk", ignoreCase = true)) return false
        val lower = s.lowercase()
        val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
        val aliases = listOf(nameLower, "blocker", "prachir", "প্রাচীর", "ব্লকার", packageName.lowercase())

        for (alias in aliases) {
            if (isAppNameText(s, alias, appVersionName)) return true
            if (lower == alias) return true
            if (lower.startsWith("$alias ") || lower.endsWith(" $alias") || lower.contains(" $alias ")) return true
            if (lower.contains("use $alias") || lower.contains("stop $alias") || lower.contains("turn off $alias")) return true
            if (lower.contains("uninstall $alias") || lower.contains("uninstall this app? $alias")) return true
            if (alias.length > 5 && lower.contains(alias)) return true
        }
        return false
    }

    private fun isSelfMentioned(ev: AccessibilityEvent?): Boolean {
        if (ev != null) {
            val evPkg = ev.packageName?.toString().orEmpty()
            if (evPkg == packageName) return false

            for (t in ev.text) {
                if (matchesSelfIdentity(t)) return true
            }
            if (matchesSelfIdentity(ev.contentDescription)) return true

            val src = runCatching { ev.source }.getOrNull()
            if (src != null) {
                try {
                    if (src.packageName?.toString() != packageName) {
                        if (matchesSelfIdentity(src.text) || matchesSelfIdentity(src.contentDescription)) return true
                        val parent = src.parent
                        if (parent != null) {
                            try {
                                if (matchesSelfIdentity(parent.text) || matchesSelfIdentity(parent.contentDescription)) return true
                            } finally {
                                runCatching { parent.safeRecycle() }
                            }
                        }
                    }
                } finally {
                    runCatching { src.safeRecycle() }
                }
            }
        }

        return false
    }

    private fun isBlockerAppInfoScreen(root: AccessibilityNodeInfo, ev: AccessibilityEvent?): Boolean {
        if (!selfProtectionActive()) return false
        val rootPkg = root.packageName?.toString().orEmpty()
        val evPkg = ev?.packageName?.toString().orEmpty()
        if (rootPkg == packageName || evPkg == packageName) return false
        if (rootPkg.isNotEmpty() && !isSettingsPkg(rootPkg) && !isActualSettingsPkg(rootPkg) && rootPkg != "android") {
            return false
        }
        val rootCls = root.className?.toString()?.lowercase().orEmpty()
        val evCls = ev?.className?.toString()?.lowercase().orEmpty()
        if (rootCls.contains("deviceadminadd") || evCls.contains("deviceadminadd")) return false

        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(250))
        if (ev != null) {
            for (t in ev.text) sb.append(' ').append(t)
            ev.contentDescription?.let { sb.append(' ').append(it) }
        }
        val t = sb.toString().lowercase()

        // Device admin screens are NEVER App Info screens
        if (isDeviceAdminScreenOrSetup(root, rootCls, t)) return false

        // Accessibility main list is NOT App Info
        if (isAccessibilityMainListScreen(root, t)) return false

        // Must not block legitimate install/update dialogs
        if (isInstallOrUpdateDialog(ev, root)) return false

        // Check if the screen identity belongs to Blocker/Prachir:
        val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
        val isTargetSelf = matchesSelfIdentity(t) || isSelfMentioned(ev) ||
            "blocker" in t || "prachir" in t || "com.blocker" in t || "com.prachir.app" in t ||
            "প্রাচীর" in t || "ব্লকার" in t || (nameLower.isNotEmpty() && nameLower in t)

        if (!isTargetSelf) return false

        // App Info class or destructive action markers:
        val isAppInfoClass = rootCls.contains("installedappdetails") || evCls.contains("installedappdetails") ||
            rootCls.contains("appinfo") || evCls.contains("appinfo") ||
            rootCls.contains("spaactivity") || evCls.contains("spaactivity") ||
            rootCls.contains("manageapplications")

        val hasAppInfoMarker = isAppInfoClass ||
            "app info" in t || "application info" in t || "app details" in t ||
            "অ্যাপের তথ্য" in t || "অ্যাপ বিবরণ" in t ||
            "force stop" in t || "জোরপূর্বক থামান" in t ||
            "uninstall" in t || "আনইনস্টল" in t ||
            "disable" in t || "নিষ্ক্রিয়" in t ||
            "clear storage" in t || "clear data" in t || "manage space" in t || "storage & cache" in t ||
            "delete app data" in t || "clear app data" in t || "মুছুন" in t

        return hasAppInfoMarker
    }

    private fun checkScopedTamperGuard(ev: AccessibilityEvent, pkg: String): Boolean {
        if (pkg == packageName) return false
        val activeRootPkg = runCatching { rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (activeRootPkg == packageName) return false

        val isSettings = isSettingsPkg(pkg) || isActualSettingsPkg(pkg)
        val isInstaller = isInstallerPkg(pkg)
        val isLauncher = isLauncherPkg(pkg)
        val isSystem = pkg == "android" || pkg == "com.android.systemui"

        if (!isSettings && !isInstaller && !isLauncher && !isSystem) {
            return false
        }

        val eventType = ev.eventType
        val nowElapsed = SystemClock.elapsedRealtime()
        val nowUp = SystemClock.uptimeMillis()

        // =========================================================================
        // VECTOR 1: Launcher Press-and-Hold & App Shortcut Menu Protection
        // =========================================================================
        if (isLauncher || isSystem) {
            // Case 1A: Long-press on launcher icon
            if (eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
                val hit = isSelfMentioned(ev)
                if (hit) {
                    lastBlockerLongPressElapsed = nowElapsed
                    lastBlockerLongPressUp = nowUp
                    lastBlockerExitElapsed = nowElapsed
                    viewingBlockerSettingsUntil = System.currentTimeMillis() + 45_000L

                    AccessibilityKickCurtain.showAndAutoDismiss(this, 450L, "App Info Locked")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_BACK) } }, 25L)
                    main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }, 50L)

                    BlockerStore.incr(this, "tamper")
                    OverlayHudManager.show(this, if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected", 2)
                    showOverlay(
                        if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                        formatLauncherPressHoldBody(),
                        5000,
                        getProtectionActiveSubheading(),
                        getUnderstoodButton()
                    )
                    return true
                }
            }

            // Case 1B: Clicking destructive shortcut on launcher popup menu
            if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val clickText = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()
            val isDestructiveShortcut = !ScopedTamperGuard.hasApkFileReference(clickText) && (
                clickText.contains("app info") || clickText.contains("app details") ||
                    clickText.contains("application info") || clickText.contains("application details") ||
                    clickText.contains("uninstall") || clickText.contains("disable") ||
                    clickText.contains("freeze") || clickText.contains("hide") ||
                    clickText.contains("remove") ||
                    clickText.contains("আনইনস্টল") || clickText.contains("অ্যাপের বিবরণ") ||
                    clickText.contains("অ্যাপ তথ্য")
                )

                if (isDestructiveShortcut) {
                    val recentlyLongPressedSelf = (nowElapsed - lastBlockerLongPressElapsed < 3000L)
                    val isTargetSelf = isSelfMentioned(ev) || (recentlyLongPressedSelf && isTargetBlocker(ev, appLabel))
                    if (isTargetSelf) {
                        lastBlockerLongPressElapsed = nowElapsed
                        viewingBlockerSettingsUntil = System.currentTimeMillis() + 45_000L
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        BlockerStore.incr(this, "tamper")
                        OverlayHudManager.show(this, if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected", 2)
                        return true
                    }
                }
            }

            // Case 1C: Launcher popup window state changed after long press on self
            if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                if (nowElapsed - lastBlockerLongPressElapsed < 2500L) {
                    val cls = ev.className?.toString()?.lowercase().orEmpty()
                    if (cls.contains("popup") || cls.contains("shortcut") || cls.contains("action") || cls.contains("menu")) {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        return true
                    }
                }
            }
        }

        // =========================================================================
        // VECTOR 1D: Device Administrator Smart Gate (Allow Other Apps, Protect Blocker Only)
        // =========================================================================
        if (isSettings) {
            val root = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
            val evCls = ev.className?.toString().orEmpty()
            val rootCls = runCatching { root?.className?.toString().orEmpty() }.getOrDefault(evCls)
            val winTitle = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()

            val allScreenText = runCatching {
                val sb = StringBuilder(winTitle)
                if (root != null) collectText(root, sb, 0, intArrayOf(150))
                sb.toString().lowercase()
            }.getOrDefault(winTitle)

            val isListScreen = isDeviceAdminListScreen(evCls, allScreenText) || isDeviceAdminListScreen(rootCls, allScreenText)
            val isDetailScreen = isDeviceAdminDetailScreen(evCls, allScreenText) || isDeviceAdminDetailScreen(rootCls, allScreenText)
            val isDeviceAdmin = isListScreen || isDetailScreen ||
                isDeviceAdminScreenOrSetup(root, evCls, allScreenText) || isDeviceAdminScreenOrSetup(root, rootCls, allScreenText)

            if (isDeviceAdmin) {
                // Case 1: General "Device Admin Apps" List Screen (DeviceAdminSettings)
                if (isListScreen && !isDetailScreen) {
                    if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                        // Inspect ONLY the clicked node and its immediate row container
                        val name = if (appLabel.isNotEmpty()) appLabel else "Blocker"
                        val isBlockerRowClick = isTargetBlocker(ev, name)
                        if (isBlockerRowClick && isOurAdminActive() && !delayTimerWindowOpen()) {
                            TamperShieldManager.showInstantShield(this)
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            performGlobalAction(GLOBAL_ACTION_HOME)
                            kickToHome()
                            BlockerStore.incr(this, "tamper")
                            BlockedFullPageOverlay.show(
                                service = this,
                                heading = getTamperHeading(),
                                subtitle = if (isBangla()) "ডিভাইস অ্যাডমিন সুরক্ষিত" else "Device Admin deactivation is locked.",
                                subheading = getProtectionActiveSubheading(),
                                blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "Device Admin"),
                                isWarningAccent = true,
                                isLockIcon = true,
                                foregroundPackage = pkg
                            )
                            return true
                        }
                    }
                    // Viewing, scrolling, or clicking ANY other app row in the Device Admin list is 100% ALLOWED!
                    return false
                }

                // Case 2: Device Admin Detail / Activation / Deactivation Screen (DeviceAdminAdd)
                if (isDetailScreen) {
                    val isBlockerDetail = isBlockerDeviceAdminDetail(root, ev, allScreenText)
                    if (!isBlockerDetail) {
                        // Viewing, activating, or deactivating Device Admin for OTHER apps: ALLOW 100%!
                        return false
                    }

                    // This detail screen belongs to Blocker:
                    if (!isOurAdminActive()) {
                        // User is ACTIVATING Blocker's Device Admin: ALLOW 100%!
                        return false
                    }

                    // Blocker's Device Admin is already active, and user is viewing its detail/deactivation screen:
                    if (!delayTimerWindowOpen()) {
                        TamperShieldManager.showInstantShield(this)
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        kickToHome()
                        BlockerStore.incr(this, "tamper")
                        BlockedFullPageOverlay.show(
                            service = this,
                            heading = getTamperHeading(),
                            subtitle = if (isBangla()) "ডিভাইস অ্যাডমিন সুরক্ষিত" else "Device Admin deactivation is locked.",
                            subheading = getProtectionActiveSubheading(),
                            blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "Device Admin"),
                            isWarningAccent = true,
                            isLockIcon = true,
                            foregroundPackage = pkg
                        )
                        return true
                    }
                    return false
                }

                // Case 3: Other Device Admin Screens / Setup
                if (!isOurAdminActive()) {
                    return false // Always allow activation
                }
                if (isBlockerDeviceAdminDetail(root, ev, winTitle) && !delayTimerWindowOpen()) {
                    TamperShieldManager.showInstantShield(this)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    kickToHome()
                    BlockerStore.incr(this, "tamper")
                    BlockedFullPageOverlay.show(
                        service = this,
                        heading = getTamperHeading(),
                        subtitle = if (isBangla()) "ডিভাইস অ্যাডমিন সুরক্ষিত" else "Device Admin deactivation is locked.",
                        subheading = getProtectionActiveSubheading(),
                        blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "Device Admin"),
                        isWarningAccent = true,
                        isLockIcon = true,
                        foregroundPackage = pkg
                    )
                    return true
                }
                return false
            }
        }

        // =========================================================================
        // VECTOR 2: Accessibility Settings (Full Page & Stop Dialogs Blocked)
        // =========================================================================
        if (isSettings) {
            val root = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
            if (root != null && root.packageName?.toString() != packageName) {
                try {
                    if (isBlockedAccessibilityScreen(root, ev) || isBlockerAccessibilityDetailsScreen(root, ev)) {
                        val txtLower = collectPriorityWindowText(root, maxNodes = 120).lowercase()
                        val appLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
                        kickFromA11yDetails(ScopedTamperGuard.isStopAccessibilityConfirmation(txtLower, appLower), settingsPkg = pkg)
                        return true
                    }
                } catch (_: Throwable) {}
            }
        }

        // =========================================================================
        // VECTOR 3: Settings App Info & Destructive Button Clicks
        // =========================================================================
        if (isSettings) {
            if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                val rowText = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()
                val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"

                // Check if user is clicking "Blocker" in Settings -> Apps -> All apps list
                val isSelfRowClick = matchesSelfIdentity(rowText) || "blocker" in rowText || "prachir" in rowText ||
                    "com.blocker" in rowText || "com.prachir.app" in rowText || "ব্লকার" in rowText || "প্রাচীর" in rowText ||
                    (nameLower.isNotEmpty() && nameLower in rowText)

                val rootForClick = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
                val rootClsForClick = runCatching { rootForClick?.className?.toString().orEmpty() }.getOrDefault("")
                val (clickDndFlow, clickDndAllowed) = evaluateDndFlowAccess(pkg, ev, rootForClick)
                if (clickDndFlow && clickDndAllowed) return false

                val (clickNotifFlow, clickNotifAllowed) = evaluateNotificationAccessFlowAccess(pkg, ev, rootForClick)
                if (clickNotifFlow) {
                    if (clickNotifAllowed) return false
                    TamperShieldManager.showInstantShield(this)
                    autoCancelDialog(rootInActiveWindow)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    kickToHome()
                    BlockerStore.incr(this, "tamper")
                    BlockedFullPageOverlay.show(
                        service = this,
                        heading = getTamperHeading(),
                        subtitle = if (isBangla()) "নোটিফিকেশন অ্যাক্সেস সুরক্ষিত" else "Notification access is protected.",
                        subheading = getProtectionActiveSubheading(),
                        blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "Notification Access"),
                        isWarningAccent = true,
                        isLockIcon = true,
                        foregroundPackage = pkg
                    )
                    return true
                }

                if (isSelfRowClick && !isDeviceAdminScreenOrSetup(rootForClick, rootClsForClick, rowText)) {
                    triggerImmediateTouchShieldHome()
                    autoCancelDialog(rootInActiveWindow)
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    kickToHome()
                    BlockerStore.incr(this, "tamper")
                    BlockedFullPageOverlay.show(
                        service = this,
                        heading = getTamperHeading(),
                        subtitle = if (isBangla()) "ব্লকার পরিবর্তন সুরক্ষিত" else "Blocker settings are protected.",
                        subheading = getProtectionActiveSubheading(),
                        blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "App Info Protection"),
                        isWarningAccent = true,
                        isLockIcon = true,
                        foregroundPackage = pkg
                    )
                    return true
                }

                // Tap on Destructive Button inside App Info ("Uninstall", "Force Stop", "Clear Data")
                val isDestructiveClick = rowText.contains("force stop") || rowText.contains("uninstall") ||
                    rowText.contains("disable") || rowText.contains("clear storage") ||
                    rowText.contains("clear data") || rowText.contains("manage space") ||
                    rowText.contains("deactivate") || rowText.contains("storage & cache") ||
                    rowText.contains("delete app data") || rowText.contains("clear app data") ||
                    rowText.contains("আনইনস্টল") || rowText.contains("জোরপূর্বক থামান")
                if (isDestructiveClick) {
                    val root = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
                    val selfTarget = isSelfMentioned(ev) || (root != null && root.packageName?.toString() != packageName && isBlockerAppInfoScreen(root, ev))
                    if (selfTarget) {
                        triggerImmediateTouchShieldHome()
                        autoCancelDialog(rootInActiveWindow)
                        performGlobalAction(GLOBAL_ACTION_BACK)
                        kickToHome()
                        BlockerStore.incr(this, "tamper")
                        BlockedFullPageOverlay.show(
                            service = this,
                            heading = getTamperHeading(),
                            subtitle = if (isBangla()) "ব্লকার পরিবর্তন সুরক্ষিত" else "Blocker cannot be modified.",
                            subheading = getProtectionActiveSubheading(),
                            blockReason = BlockReason(BlockCategory.TAMPER_GUARD, "App Info Protection"),
                            isWarningAccent = true,
                            isLockIcon = true,
                            foregroundPackage = pkg
                        )
                        return true
                    }
                }
            }

            // Case 3C: Current screen is Blocker App Info page
            val root = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
            if (root != null && root.packageName?.toString() != packageName) {
                try {
                    val rootCls = root.className?.toString().orEmpty()
                    if (!isDeviceAdminScreenOrSetup(root, rootCls, "") && isBlockerAppInfoScreen(root, ev)) {
                        autoCancelDialog(root)
                        kickFromAppInfo()
                        kickToHome()
                        return true
                    }
                } catch (_: Throwable) {}
            }
        }

        // =========================================================================
        // VECTOR 4: Uninstallation & Package Installer Protection
        // =========================================================================
        if (isInstaller || pkg == "android") {
            val root = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
            if (root != null && root.packageName?.toString() == packageName) {
                return false
            }
            try {
                if (isInstallOrUpdateDialog(ev, root)) {
                    // Update / Install of APK is ALWAYS allowed
                    return false
                }

                val sb = StringBuilder()
                if (root != null) collectText(root, sb, 0, intArrayOf(150))
                for (t in ev.text) sb.append(' ').append(t)
                ev.contentDescription?.let { sb.append(' ').append(it) }
                val dialogText = sb.toString().lowercase()

                val isUninstallDialog = !ScopedTamperGuard.hasApkFileReference(dialogText) && (
                    "do you want to uninstall" in dialogText ||
                        "uninstall this app" in dialogText ||
                        "আনইনস্টল করতে চান" in dialogText ||
                        ("uninstall" in dialogText && ("cancel" in dialogText || "ok" in dialogText || "বাতিল" in dialogText)) ||
                        ("আনইনস্টল" in dialogText && ("বাতিল" in dialogText || "ঠিক আছে" in dialogText))
                    )

                if (isUninstallDialog) {
                    val nameLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
                    val targetIsSelf = isSelfMentioned(ev) ||
                        matchesSelfIdentity(dialogText) || "blocker" in dialogText || "prachir" in dialogText ||
                        "com.blocker" in dialogText || "com.prachir.app" in dialogText || "ব্লকার" in dialogText || "প্রাচীর" in dialogText ||
                        (nameLower.isNotEmpty() && nameLower in dialogText)

                    if (targetIsSelf) {
                        triggerImmediateTouchShieldHome()
                        autoCancelDialog(root)
                        kickToHome()
                        BlockerStore.incr(this, "tamper")
                        val reason = BlockReason(BlockCategory.TAMPER_GUARD, "Uninstall Protection")
                        OverlayHudManager.show(this, if (isBangla()) "ব্লকার আনইনস্টল সুরক্ষিত" else "Blocker uninstall is protected", 2, reason)
                        showOverlay(
                            if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                            formatTamperCovenantBody(if (isBangla()) "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকার আনইনস্টল করা সম্ভব নয়।" else "Blocker cannot be uninstalled while Protection Mode is active."),
                            5000,
                            getProtectionActiveSubheading(),
                            getUnderstoodButton(),
                            reason
                        )
                        return true
                    } else {
                        // Uninstalling ANOTHER APP (e.g. WhatsApp, Chrome): ALLOW 100%!
                        return false
                    }
                }
            } finally {
                runCatching { root?.safeRecycle() }
            }
        }

        return false
    }

    /** Accessibility-callback side: instant kick if title is Blocker, otherwise arm the scanner. */
    private fun guardBlockerAppInfo(ev: AccessibilityEvent, pkg: String) {
        if (pkg == "com.android.systemui") return
        val nowUp = SystemClock.uptimeMillis()
        val settingsLike = isSettingsPkg(pkg) || isInstallerPkg(pkg) || pkg == "android"
        val watched = pkg == appInfoWatchPkg && nowUp < appInfoWatchUntil
        if (!settingsLike && !watched) return

        if (isInstallOrUpdateDialog(ev, null)) return
        if (ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (guardDateTimeRowClick(ev, pkg)) return
            if (guardScheduledPowerRowClick(ev, pkg)) return
            if (guardDestructiveAppInfoClick(ev, pkg)) return
            guardBlockerRowClick(ev, pkg)
            return
        }
        val stateChange = ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (stateChange && isSettingsPkg(pkg)) {
            val winTitle = ev.text.joinToString(" ").trim().lowercase()
            if (winTitle.isNotEmpty() && !titleIsAppName(ev)) {
                currentSettingsScreenTitle = winTitle
            }
        }
        if (!isSettingsPkg(pkg) && pkg != "android") {
            currentSettingsScreenTitle = ""
        }
        if (!stateChange && ev.eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) return

        val titleMatches = titleIsAppName(ev) || matchesSelfIdentity(ev.text.joinToString(" "))
        val announced = stateChange && (looksLikeAppInfoClass(ev.className) || titleMatches)
        if (announced) {
            appInfoWatchPkg = pkg
            appInfoWatchUntil = nowUp + 5_000L
        }
        if (settingsLike && shouldProtectDebugging() && TamperGuardPolicy.hasWriteSecureSettings(this)) {
            TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
        }
        if (!selfProtectionActive()) return

        val rootNow = rootInActiveWindow ?: ev.source
        if (settingsLike && (isBlockedAccessibilityScreen(rootNow, ev) || isBlockerAccessibilityDetailsScreen(rootNow, ev))) {
            val txtLower = collectPriorityWindowText(rootNow, maxNodes = 120).lowercase()
            val appLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
            kickFromA11yDetails(ScopedTamperGuard.isStopAccessibilityConfirmation(txtLower, appLower), settingsPkg = pkg)
            return
        }

        if (stateChange) {
            lastWindowOpenUp = nowUp
            val cls = ev.className?.toString()?.lowercase().orEmpty()
            if (settingsLike && DEVICE_ADMIN_CLASS_HINTS.any { it in cls } && isOurAdminActive() && isExplicitDeviceAdminDeactivation(rootNow, "")) {
                if (isBlockerDeviceAdminDetail(rootNow, ev, "")) {
                    pollKick("Device Admin settings are locked while Protection Mode is active.")
                    return
                }
            }
            if (isDeviceAdminScreenOrSetup(rootNow, cls, currentSettingsScreenTitle)) {
                return // Exclude Device Admin screens! NEVER kick during setup or activation!
            }
            if (titleMatches && !isInstallOrUpdateDialog(ev, rootInActiveWindow)) {
                if (isDeviceAdminScreenOrSetup(rootNow, cls, currentSettingsScreenTitle)) {
                    return // NEVER kick device admin setup!
                }
                if (!isLegitimatePermissionTitle(currentSettingsScreenTitle)) {
                    if (isActualSettingsPkg(pkg)) {
                        kickFromAppInfo()
                    } else {
                        autoCancelDialog(rootInActiveWindow)
                        pollKick("Blocker cannot be uninstalled while Protection Mode is active.")
                    }
                    return
                }
            }
        }

        // Direct root content check on window open / content change: fires immediately if Blocker App Info or Uninstall is visible
        val root = rootInActiveWindow
        if (root != null) {
            val rootCls = root.className?.toString().orEmpty()
            val sb = StringBuilder()
            collectText(root, sb, 0, intArrayOf(300))
            val t = sb.toString().lowercase()
            if (isDeviceAdminScreenOrSetup(root, rootCls, t)) {
                return // Exclude Device Admin screens!
            }
            val isOurApp = "blocker" in t || packageName.lowercase() in t
            if (isOurApp) {
                if (!isLegitimatePermissionScreen(root, t) && !isInstallOrUpdateDialog(ev, root)) {
                    val hasDestructiveAction = "force stop" in t || ("uninstall" in t && ("open" in t || "storage" in t || "disable" in t)) || "disable" in t ||
                        "clear storage" in t || "clear data" in t || "manage space" in t || "storage & cache" in t
                    if (hasDestructiveAction) {
                        viewingBlockerSettingsUntil = System.currentTimeMillis() + 30_000L
                        autoCancelDialog(root)
                        kickFromAppInfo()
                        return
                    }
                }
            }
        }

        if (settingsLike) startSettingsPoll()
        armAppInfoScan(
            pkg, fresh = stateChange,
            holdMs = if (stateChange) APP_INFO_HOLD_OPEN_MS else APP_INFO_HOLD_ACTIVE_MS,
            immediate = stateChange || nowUp - lastWindowOpenUp < APP_INFO_FRESH_MS
        )
    }

    /**
     * Layer a: the tap on the "Blocker" row of an app list (or search result) inside Settings. The click event
     * arrives while the App Info page is still being launched, so Home goes out before it is ever drawn.
     * Only taps inside Settings count; Blocker's own screens and PackageInstaller never reach this.
     */
    private fun guardBlockerRowClick(ev: AccessibilityEvent, pkg: String) {
        if (!(isSettingsPkg(pkg) || isInstallerPkg(pkg))) return
        if (!selfProtectionActive()) return
        if (isInstallOrUpdateDialog(ev, null)) return
        val name = if (appLabel.isNotEmpty()) appLabel else "Blocker"
        val ver = appVersionName
        var hit = false
        for (t in ev.text) {
            val s = t?.toString().orEmpty()
            if (s.endsWith(".apk", ignoreCase = true) || s.contains(".apk", ignoreCase = true)) return
            if (matchesSelfIdentity(s) || isAppNameText(s, name, ver)) {
                hit = true; break
            }
        }
        if (!hit) {
            val cd = ev.contentDescription?.toString().orEmpty()
            if (cd.endsWith(".apk", ignoreCase = true) || cd.contains(".apk", ignoreCase = true)) return
            hit = matchesSelfIdentity(cd) || isAppNameText(cd, name, ver)
        }
        if (!hit) {
            val src = ev.source
            if (src != null) {
                // Native fast lookup across row subtree
                val nodes = src.findAccessibilityNodeInfosByText(name) ?: src.findAccessibilityNodeInfosByText("Blocker")
                if (!nodes.isNullOrEmpty()) {
                    for (n in nodes) {
                        val nt = n.text?.toString().orEmpty()
                        val nd = n.contentDescription?.toString().orEmpty()
                        if (nt.contains(".apk", ignoreCase = true) || nd.contains(".apk", ignoreCase = true)) {
                            return
                        }
                        if (nt.contains(name, ignoreCase = true) || nd.contains(name, ignoreCase = true) ||
                            nt.contains("Blocker", ignoreCase = true) || nd.contains("Blocker", ignoreCase = true)) {
                            hit = true
                        }
                        if (hit) break
                    }
                }
                if (!hit) {
                    hit = rowShowsName(src, name, ver, 0, intArrayOf(30))
                }
            }
        }
        if (!hit) return

        // Blocker row was clicked inside Settings!
        // If user is inside a legitimate permission grant screen (e.g. Do Not Disturb access, Battery optimization, Device Admin), allow it:
        val (rowDndFlow, rowDndAllowed) = evaluateDndFlowAccess(pkg, ev, runCatching { rootInActiveWindow }.getOrNull())
        if (rowDndFlow && rowDndAllowed) return
        val (rowNotifFlow, rowNotifAllowed) = evaluateNotificationAccessFlowAccess(pkg, ev, runCatching { rootInActiveWindow }.getOrNull())
        if (rowNotifFlow && rowNotifAllowed) return
        if (isLegitimatePermissionTitle(currentSettingsScreenTitle)) return

        val root = rootInActiveWindow ?: ev.source
        val rootCls = root?.className?.toString().orEmpty()
        if (isDeviceAdminScreenOrSetup(root, rootCls, currentSettingsScreenTitle)) {
            if (!isOurAdminActive() || !isExplicitDeviceAdminDeactivation(root, currentSettingsScreenTitle)) {
                return // Legitimate device admin setup / activation! NEVER kick!
            }
        }
        if (isAccessibilityMainListScreen(root, null)) {
            kickFromA11yDetails(settingsPkg = pkg)
            return
        }
        if (isBlockerAccessibilityDetailsScreen(root, ev)) {
            kickFromA11yDetails(settingsPkg = pkg)
            return
        }

        kickFromAppInfo()
    }

    /**
     * Intercepts taps on "Date & time" or "Date and time" rows inside Settings before the page ever opens.
     */
    private fun matchesDateTimeClickLabel(norm: String): Boolean {
        if (norm.isEmpty()) return false
        if ("screen timeout" in norm || "bedtime" in norm || "sleep" in norm ||
            "auto-lock" in norm || "do not disturb" in norm || "notification" in norm ||
            "ambient" in norm || "always-on" in norm
        ) {
            return false
        }
        return DATE_TIME_CLICK_REGEX.containsMatchIn(norm)
    }

    private fun matchClickOrFocusTamperKind(
        raw: CharSequence?,
        allowDevDebug: Boolean,
        allowDateTime: Boolean,
        strictSysUiOnly: Boolean
    ): Int {
        val full = normalizeUiLabel(raw)
        if (full.isEmpty()) return 0
        val first = firstLineLabel(raw)

        fun evalSingle(norm: String): Int {
            if (norm.isEmpty()) return 0
            if (allowDevDebug &&
                "revoke" !in norm && "authorization" !in norm && "authorisation" !in norm &&
                "allow usb" !in norm && "allow wireless" !in norm
            ) {
                if (DEV_CLICK_FOCUS_REGEX.containsMatchIn(norm)) {
                    return 1
                }
            }
            if (allowDateTime && !strictSysUiOnly) {
                if (matchesDateTimeClickLabel(norm)) {
                    return 2
                }
            }
            return 0
        }

        val k1 = evalSingle(first)
        if (k1 != 0) return k1
        return if (full != first) evalSingle(full) else 0
    }

    private fun inspectShallowForTamperKindAndSwitch(
        rootNode: AccessibilityNodeInfo,
        maxNodes: Int,
        allowDevDebug: Boolean,
        allowDateTime: Boolean,
        strictSysUiOnly: Boolean
    ): Int {
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>(maxNodes + 2)
        queue.add(rootNode)
        var budget = maxNodes
        try {
            while (queue.isNotEmpty() && budget-- > 0) {
                val n = queue.removeFirst()
                val owned = n !== rootNode
                try {
                    val cls = n.safeClassName()?.toString().orEmpty().lowercase()
                    if (cls.contains("recyclerview") || cls.contains("listview") || cls.contains("scrollview") ||
                        (n !== rootNode && runCatching { n.isScrollable }.getOrDefault(false))
                    ) {
                        continue
                    }
                    if (!cls.contains("edittext")) {
                        val kText = matchClickOrFocusTamperKind(n.safeText(), allowDevDebug, allowDateTime, strictSysUiOnly)
                        if (kText != 0) return kText
                        val kDesc = matchClickOrFocusTamperKind(n.safeDesc(), allowDevDebug, allowDateTime, strictSysUiOnly)
                        if (kDesc != 0) return kDesc
                    }
                    val cCount = n.safeChildCount()
                    for (i in 0 until cCount) {
                        if (budget - queue.size <= 0) break
                        val child = n.safeGetChild(i) ?: continue
                        queue.add(child)
                    }
                } finally {
                    if (owned) recycleNode(n)
                }
            }
            return 0
        } finally {
            while (queue.isNotEmpty()) {
                val rem = queue.removeFirst()
                if (rem !== rootNode) recycleNode(rem)
            }
        }
    }

    private fun handlePreemptiveClickOrFocusTamper(ev: AccessibilityEvent, pkg: String): Boolean {
        if (pkg == packageName) return false
        val allowDateTime = shouldBlockDateTime()
        val allowDevDebug = shouldProtectDebugging() && !isAutoDisableAdbModeActive()
        if (!allowDateTime && !allowDevDebug) return false
        if (isInstallOrUpdateDialog(ev, null)) return false

        val strictSysUiOnly = (pkg == "com.android.systemui")

        var hitKind = 0
        for (item in ev.text) {
            hitKind = matchClickOrFocusTamperKind(item, allowDevDebug, allowDateTime, strictSysUiOnly)
            if (hitKind != 0) break
        }
        if (hitKind == 0) {
            hitKind = matchClickOrFocusTamperKind(ev.contentDescription, allowDevDebug, allowDateTime, strictSysUiOnly)
        }

        val src = ev.source
        var inspectedContainer: AccessibilityNodeInfo? = null
        if (src != null) {
            try {
                val srcCls = src.safeClassName()?.toString().orEmpty().lowercase()
                val srcScrollable = runCatching { src.isScrollable }.getOrDefault(false) ||
                    "recyclerview" in srcCls || "listview" in srcCls || "scrollview" in srcCls
                if (!srcScrollable) {
                    if (hitKind == 0) {
                        hitKind = inspectShallowForTamperKindAndSwitch(src, 12, allowDevDebug, allowDateTime, strictSysUiOnly)
                        if (hitKind != 0) inspectedContainer = src
                    }
                    // Inspect up to 2 parents so clicking an inner Switch/icon still hits row title
                    var anc: AccessibilityNodeInfo? = if (hitKind == 0) runCatching { src.parent }.getOrNull() else null
                    var hops = 0
                    while (anc != null && hops++ < 2) {
                        val currentAnc = anc
                        val aCls = currentAnc.safeClassName()?.toString().orEmpty().lowercase()
                        val aScroll = runCatching { currentAnc.isScrollable }.getOrDefault(false) ||
                            "recyclerview" in aCls || "listview" in aCls || "scrollview" in aCls
                        if (aScroll) {
                            recycleNode(currentAnc)
                            anc = null
                            break
                        }
                        val k = inspectShallowForTamperKindAndSwitch(currentAnc, 8, allowDevDebug, allowDateTime, strictSysUiOnly)
                        if (k != 0) {
                            hitKind = k
                            inspectedContainer = currentAnc
                            break
                        }
                        val next = runCatching { currentAnc.parent }.getOrNull()
                        recycleNode(currentAnc)
                        anc = next
                    }
                }
                // Also if hitKind == 1 from ev.text on a Switch click, click switch OFF before HOME kick
                if (hitKind == 1) {
                    val rowNode = inspectedContainer ?: walkUpToRowContainer(src) ?: src
                    val sw = findSwitchInRow(rowNode)
                    try {
                        if (sw != null && runCatching { sw.isChecked }.getOrDefault(false)) {
                            performSwitchToggleOff(sw, rowNode)
                        }
                    } finally {
                        recycleNode(sw)
                        if (rowNode !== inspectedContainer && rowNode !== src) recycleNode(rowNode)
                    }
                }
            } finally {
                if (inspectedContainer != null && inspectedContainer !== src) recycleNode(inspectedContainer)
                recycleNode(src)
            }
        }

        if (hitKind == 0) return false

        if (hitKind == 1) {
            TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
            main.postDelayed({ enforceDebuggingInPlaceNow() }, 120L)
            return false
        } else {
            triggerTamperCurtainAndHome(
                title = if (isBangla()) "তারিখ ও সময় সেটিংস লক করা" else "Blocked: Date & Time Settings Locked",
                subtitle = if (isBangla()) "সুরক্ষা বা টাইমার চালু থাকা অবস্থায় তারিখ ও সময় পরিবর্তন করা যাবে না।"
                           else "Date & Time settings are locked to prevent timer bypass."
            )
        }
        return true
    }

    private fun handlePreemptiveSettingsSearchTextChanged(ev: AccessibilityEvent, pkg: String): Boolean {
        if (pkg == packageName) return false
        if (!isSettingsPkg(pkg)) return false
        val allowDateTime = shouldBlockDateTime()
        val allowDevDebug = shouldProtectDebugging() && !isAutoDisableAdbModeActive()
        if (!allowDateTime && !allowDevDebug) return false

        val src = ev.source
        try {
            val evCls = ev.className?.toString().orEmpty()
            val srcCls = src?.safeClassName()?.toString().orEmpty()
            val isPassword = src != null && runCatching { src.isPassword }.getOrDefault(false)
            if (isPassword) return false

            val isTextInput = evCls.contains("EditText", ignoreCase = true) ||
                evCls.contains("Search", ignoreCase = true) ||
                srcCls.contains("EditText", ignoreCase = true) ||
                srcCls.contains("Search", ignoreCase = true) ||
                (src != null && runCatching { src.isEditable }.getOrDefault(false))
            if (!isTextInput) return false

            val query = buildString {
                for (t in ev.text) {
                    if (t != null) append(t).append(' ')
                }
                src?.safeText()?.let { append(it) }
            }.lowercase()
            if (query.isBlank()) return false

            if (allowDevDebug && SEARCH_DEV_SUBSTRINGS.any { it in query }) {
                TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
                triggerTamperCurtainAndHome(
                    title = if (isBangla()) "ডেভেলপার ও ডিবাগিং লক করা" else "Blocked: Developer & Debugging Settings Locked",
                    subtitle = if (isBangla()) "সুরক্ষা চালু থাকা অবস্থায় Developer Options বা ডিবাগিং অনুসন্ধান করা যাবে না।"
                               else "Searching Developer Options or Debugging settings is blocked while protection is active."
                )
                return true
            }
            if (allowDateTime && SEARCH_DATE_TIME_SUBSTRINGS.any { it in query }) {
                triggerTamperCurtainAndHome(
                    title = if (isBangla()) "তারিখ ও সময় সেটিংস লক করা" else "Blocked: Date & Time Settings Locked",
                    subtitle = if (isBangla()) "সুরক্ষা বা টাইমার চালু থাকা অবস্থায় তারিখ ও সময় অনুসন্ধান করা যাবে না।"
                               else "Searching Date & Time settings is blocked while protection is active."
                )
                return true
            }
            return false
        } finally {
            recycleNode(src)
        }
    }

    private fun guardDateTimeRowClick(ev: AccessibilityEvent, pkg: String): Boolean {
        if (!isSettingsPkg(pkg) || !shouldBlockDateTime()) return false
        return handlePreemptiveClickOrFocusTamper(ev, pkg)
    }

    /**
     * Intercepts taps on "Scheduled power on/off" rows inside Settings before the page ever opens.
     */
    private fun guardScheduledPowerRowClick(ev: AccessibilityEvent, pkg: String): Boolean {
        if (!isSettingsPkg(pkg) && pkg != "com.mediatek.schpwronoff") return false
        if (!shouldBlockScheduledPower()) return false
        if (isInstallOrUpdateDialog(ev, null)) return false

        val text = ev.text.joinToString(" ").lowercase()
        val cd = ev.contentDescription?.toString()?.lowercase().orEmpty()
        val combined = "$text $cd".trim()
        if (isLegitimatePermissionScreen(combined)) return false

        val isHit = combined.contains("scheduled power") ||
            combined.contains("schedule power") ||
            combined.contains("auto power on/off") ||
            combined.contains("auto power off") ||
            combined.contains("auto restart") ||
            combined.contains("power on/off schedule") ||
            combined.contains("scheduled shutdown") ||
            combined.contains("schedule shutdown")

        if (isHit) {
            kickToHome()
            BlockerStore.incr(this, "tamper")
            showOverlay(getTamperHeading(), formatScheduledPowerLockedBody(), 5000, getProtectionActiveSubheading(), getUnderstoodButton())
            return true
        }

        val src = ev.source
        if (src != null) {
            val sb = StringBuilder()
            collectText(src, sb, 0, intArrayOf(50))
            val srcText = sb.toString().lowercase()
            if (isScheduledPowerSettingsScreen(src, srcText, "", pkg)) {
                kickToHome()
                BlockerStore.incr(this, "tamper")
                showOverlay(getTamperHeading(), formatScheduledPowerLockedBody(), 5000, getProtectionActiveSubheading(), getUnderstoodButton())
                return true
            }
        }
        return false
    }

    private fun isClockPkg(pkg: String): Boolean {
        val lower = pkg.lowercase()
        return lower.contains("deskclock") || lower.contains("clockpackage") || lower.contains("clock")
    }

    /** Looks for the app's exact name in a tapped row: the node itself and a few levels of children. */
    @Suppress("DEPRECATION")
    private fun rowShowsName(n: AccessibilityNodeInfo?, name: String, ver: String, depth: Int, budget: IntArray): Boolean {
        if (n == null || depth > 5 || budget[0]-- <= 0) return false
        val t = n.text?.toString()
        val d = n.contentDescription?.toString()
        if ((t != null && isAppNameText(t, name, ver)) || (d != null && isAppNameText(d, name, ver))) return true
        for (i in 0 until n.childCount) {
            val c = n.getChild(i)
            val done = rowShowsName(c, name, ver, depth + 1, budget)
            c?.safeRecycle()
            if (done) return true
        }
        return false
    }

    // ---------- App Hiding & Freezer Guard ----------
    //
    // Prevents hiding or freezing Blocker via native OEM launchers, XHide (com.xui.xhide),
    // App Freezer (com.transsion.freezer), or launcher desktop popups/gestures.
    // Freezing or hiding suspends the package and kills the accessibility service, so it is strictly blocked.

    private fun isTargetBlocker(ev: AccessibilityEvent, name: String): Boolean {
        val ver = appVersionName

        fun matchesBlockerText(raw: String): Boolean {
            val s = raw.trim()
            if (s.isEmpty() || s.contains(".apk", ignoreCase = true)) return false
            if (s.equals(name, ignoreCase = true) || s.equals("Blocker", ignoreCase = true)) return true
            if (isAppNameText(s, name, ver) || isAppNameText(s, "Blocker", ver)) return true
            val lower = s.lowercase()
            for (prefix in listOf(name.lowercase(), "blocker")) {
                if (lower.startsWith(prefix)) {
                    if (lower.length == prefix.length) return true
                    val sep = lower[prefix.length]
                    if (sep in listOf(' ', ',', ':', '-', '·', '•', '\n', '\r', '(', '.')) {
                        return true
                    }
                }
            }
            return false
        }

        for (t in ev.text) {
            val s = t?.toString().orEmpty()
            if (matchesBlockerText(s)) return true
        }
        val cd = ev.contentDescription?.toString().orEmpty()
        if (matchesBlockerText(cd)) return true

        val src = ev.source ?: return false
        try {
            // Direct row / node check
            if (rowShowsName(src, name, ver, 0, intArrayOf(25))) return true

            // Ascend to parent item view within the same row/card (never ascend into list/recycler container)
            var curr: AccessibilityNodeInfo? = src.parent
            var depth = 0
            while (curr != null && depth < 2) {
                val node = curr
                val cls = node.className?.toString().orEmpty().lowercase()
                // Stop if we hit a list/recycler container that holds multiple rows
                if (node.isScrollable || cls.contains("recycler") || cls.contains("listview") || cls.contains("gridview")) {
                    runCatching { node.safeRecycle() }
                    curr = null
                    break
                }
                val budget = intArrayOf(25)
                if (rowShowsName(node, name, ver, 0, budget)) {
                    runCatching { node.safeRecycle() }
                    curr = null
                    return true
                }
                val next = node.parent
                runCatching { node.safeRecycle() }
                curr = next
                depth++
            }
            curr?.let { runCatching { it.safeRecycle() } }
        } catch (_: Throwable) {
        } finally {
            runCatching { src.safeRecycle() }
        }
        return false
    }

    /** Returns true if the screen is a launcher settings / customization menu (e.g. Desktop Settings, Home Screen Settings). */
    private fun isLauncherSettingsMenu(cls: String, title: String, text: String): Boolean {
        val t = text.lowercase()
        val tit = title.lowercase()
        val c = cls.lowercase()

        val isSettingsTitle = tit.contains("desktop setting") || tit.contains("desktop settings") ||
            tit.contains("home screen setting") || tit.contains("home screen settings") ||
            tit.contains("launcher setting") || tit.contains("launcher settings") ||
            tit.contains("home settings") || tit.contains("home setting") ||
            tit.contains("preferences")

        val hasLauncherControls =
            ("desktop grid" in t || "home screen grid" in t || "app screen grid" in t || "icon size" in t ||
             "page effect" in t || "page effects" in t || "gestures" in t || "gesture" in t ||
             "folder style" in t || "folder arrangement" in t || "auto arrange" in t ||
             "switch style" in t || "appearance" in t || "dock" in t || "transition effect" in t ||
             "columns" in t || "rows" in t)

        return (isSettingsTitle || c.contains("desktopsettings") || c.contains("launchersettings") || c.contains("homescreensettings")) &&
            (hasLauncherControls || (!tit.contains("hide") && !tit.contains("freez")))
    }

    /** Returns true if the screen is dedicated to hiding or freezing apps. */
    private fun isHideOrFreezerScreen(pkg: String, cls: String, title: String, text: String): Boolean {
        // 1. Dedicated Freezer package: 100% purpose is freezing apps
        if (pkg == "com.transsion.freezer" || (pkg.contains("freezer") && !isLauncherPkg(pkg))) {
            return true
        }

        // 2. Dedicated XHide package: 100% purpose is hiding apps/files
        if (pkg == "com.xui.xhide" || pkg.contains(".xhide")) {
            return true
        }

        // 3. If this is a launcher settings customization menu (desktop grid, icon size, etc.), NEVER treat as hide screen!
        if (isLauncherSettingsMenu(cls, title, text)) {
            return false
        }

        val tit = title.lowercase()
        val c = cls.lowercase()
        val t = text.lowercase()

        // 4. Class matches known hide/freezer activity patterns
        if (HIDE_FREEZER_CLASS_HINTS.any { it in c }) {
            return true
        }

        // 5. Title matches hide/freezer terms exactly or starts/ends with them
        val titleMatches = HIDE_FREEZER_TERMS.any { term ->
            tit == term || tit.startsWith(term) || tit.endsWith(term) || tit.contains("hide app") || tit.contains("hidden app") || tit.contains("xhide") || tit.contains("freezer")
        }
        if (titleMatches) {
            return true
        }

        // 6. In launcher or settings, detect hide/freeze picker subscreen
        val isLauncher = isLauncherPkg(pkg)
        val isSettings = isSettingsPkg(pkg)
        if (isLauncher || isSettings) {
            val hasHideTitle = tit.contains("hide") || tit.contains("hidden") || tit.contains("freez") || tit.contains("private space")
            if (hasHideTitle) {
                return true
            }

            // In picker/vault opened from launcher or security manager
            if ("hidden apps" in t || "hide apps" in t || "xhide" in t || "app freezer" in t) {
                val isPicker = ("select" in t || "add" in t || "done" in t || "confirm" in t || "checkbox" in t) &&
                    ("hide" in t || "hidden" in t || "freeze" in t || "freezer" in t)
                if (isPicker && !isLauncherSettingsMenu(cls, title, text)) {
                    return true
                }
            }
        }

        return false
    }

    /**
     * 0MS ZERO-LATENCY LAUNCHER INTERCEPT:
     * Directly intercepts long-press on Blocker icon and destructive shortcuts (App info, Uninstall, Delete)
     * on launchers in under a millisecond, using pure in-memory string matching without synchronous Binder IPC.
     */
    private fun guardLauncherInstant(ev: AccessibilityEvent, pkg: String): Boolean {
        val eventType = ev.eventType
        if (eventType != AccessibilityEvent.TYPE_VIEW_LONG_CLICKED &&
            eventType != AccessibilityEvent.TYPE_VIEW_CLICKED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            eventType != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return false
        }

        if (!isLauncherPkg(pkg) && pkg != "com.android.systemui" && pkg != "android") {
            return false
        }

        if (!shieldEngaged()) return false

        val nowUp = SystemClock.uptimeMillis()
        val name = if (appLabel.isNotEmpty()) appLabel else "Blocker"
        val nameLower = name.lowercase()

        fun matchesBlockerFast(cs: CharSequence?): Boolean {
            if (cs.isNullOrBlank()) return false
            val s = cs.toString().trim()
            if (s.contains(".apk", ignoreCase = true)) return false
            val lower = s.lowercase()
            if (lower == nameLower || lower == "blocker" || lower == "prachir" || lower == "ব্লকার" || lower == "প্রাচীর") return true
            if ("blocker" in lower || "prachir" in lower || "com.blocker" in lower || "com.prachir.app" in lower ||
                "ব্লকার" in lower || "প্রাচীর" in lower || (nameLower.isNotEmpty() && nameLower in lower)) return true
            return false
        }

        // Case A: Long-press on Launcher icon (TYPE_VIEW_LONG_CLICKED) -> Dismiss immediately in 0ms!
        if (eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            var hit = false
            for (t in ev.text) {
                if (matchesBlockerFast(t)) { hit = true; break }
            }
            if (!hit && matchesBlockerFast(ev.contentDescription)) {
                hit = true
            }
            if (!hit) {
                val src = runCatching { ev.source }.getOrNull()
                if (src != null) {
                    try {
                        hit = matchesBlockerFast(src.text) || matchesBlockerFast(src.contentDescription)
                    } finally {
                        runCatching { src.safeRecycle() }
                    }
                }
            }

            if (hit) {
                lastBlockerLongPressUp = nowUp
                appInfoWatchUntil = nowUp + 20_000L
                viewingBlockerSettingsUntil = System.currentTimeMillis() + 45_000L

                // 0ms DISMISS: Execute back & home actions immediately
                performGlobalAction(GLOBAL_ACTION_BACK)
                performGlobalAction(GLOBAL_ACTION_HOME)
                main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_BACK) } }, 25L)
                main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_HOME) } }, 50L)

                val nowWall = System.currentTimeMillis()
                if (nowWall - lastHideKick > 1000L) {
                    lastHideKick = nowWall
                    BlockerStore.incr(this, "tamper")
                    main.post {
                        showOverlay(
                            if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                            formatLauncherPressHoldBody(),
                            5000,
                            getProtectionActiveSubheading(),
                            getUnderstoodButton()
                        )
                    }
                }
                return true
            }
        }

        // Case B: Destructive shortcut clicked on launcher (App info, Uninstall, Disable)
        if (eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val recentlyLongPressed = (nowUp - lastBlockerLongPressUp < 3000L)
            fun isDestructiveWord(cs: CharSequence?): Boolean {
                if (cs.isNullOrBlank()) return false
                val lower = cs.toString().lowercase()
                if (ScopedTamperGuard.hasApkFileReference(lower)) return false
                return lower.contains("app info") || lower.contains("app details") ||
                    lower.contains("application info") || lower.contains("application details") ||
                    lower.contains("uninstall") || lower.contains("disable") ||
                    lower.contains("freeze") || lower.contains("hide") ||
                    lower.contains("remove") ||
                    lower.contains("আনইনস্টল") || lower.contains("অ্যাপের বিবরণ") ||
                    lower.contains("অ্যাপ তথ্য")
            }

            var isDestructiveShortcut = false
            for (t in ev.text) {
                if (isDestructiveWord(t)) { isDestructiveShortcut = true; break }
            }
            if (!isDestructiveShortcut && isDestructiveWord(ev.contentDescription)) {
                isDestructiveShortcut = true
            }

            if (isDestructiveShortcut) {
                val isTarget = matchesBlockerFast(ev.text.joinToString(" ")) ||
                    matchesBlockerFast(ev.contentDescription) ||
                    (recentlyLongPressed && isTargetBlocker(ev, name))

                if (isTarget) {
                    lastBlockerLongPressUp = nowUp
                    appInfoWatchUntil = nowUp + 20_000L
                    viewingBlockerSettingsUntil = System.currentTimeMillis() + 45_000L

                    AccessibilityKickCurtain.showAndAutoDismiss(this, 450L, "App Info Locked")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_BACK) } }, 25L)

                    val nowWall = System.currentTimeMillis()
                    if (nowWall - lastHideKick > 1000L) {
                        lastHideKick = nowWall
                        BlockerStore.incr(this, "tamper")
                        main.post {
                            showOverlay(
                                if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                                formatTamperCovenantBody(if (isBangla()) "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকার আনইনস্টল করা সম্ভব নয়।" else "Blocker cannot be uninstalled while Protection Mode is active."),
                                5000,
                                getProtectionActiveSubheading(),
                                getUnderstoodButton()
                            )
                        }
                    }
                    return true
                }
            }
        }

        // Case C: Launcher shortcut popup explicitly naming "Blocker" + App info / Uninstall (strictly scoped to Blocker)
        if (eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        ) {
            val cls = ev.className?.toString()?.lowercase().orEmpty()
            val recentlyLongPressed = (nowUp - lastBlockerLongPressUp < 2500L)
            val isPopupLike = "popup" in cls || "shortcut" in cls || "menu" in cls || "bubble" in cls || "deep" in cls
            val evJoined = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()
            if (recentlyLongPressed || isPopupLike || matchesBlockerFast(evJoined) || "app info" in evJoined || "uninstall" in evJoined) {
                val r = runCatching { rootInActiveWindow }.getOrNull()
                val popupTexts = if (r != null) {
                    try {
                        collectPriorityWindowText(r, maxNodes = 24)
                            .split(' ')
                            .filter { it.isNotBlank() }
                    } finally {
                        recycleNode(r)
                    }
                } else emptyList()
                val rawPopupLines = if (evJoined.isNotEmpty()) popupTexts + evJoined else popupTexts
                if (ScopedTamperGuard.isLauncherPopupTargetingSelf(
                        popupTexts = rawPopupLines,
                        clickedTextLower = evJoined,
                        appLabelLower = nameLower,
                        appPkgLower = packageName.lowercase()
                    )
                ) {
                    lastBlockerLongPressUp = nowUp
                    AccessibilityKickCurtain.showAndAutoDismiss(this, 450L, "App Info Locked")
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    return true
                }
            }
            if (recentlyLongPressed && eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isPopupLike) {
                AccessibilityKickCurtain.showAndAutoDismiss(this, 450L, "App Info Locked")
                performGlobalAction(GLOBAL_ACTION_BACK)
                return true
            }
        }

        return false
    }

    /**
     * Intercepts clicking destructive buttons (Uninstall, Force stop, Disable, Clear storage, Deactivate)
     * inside Settings App Info in 0ms!
     */
    private fun guardDestructiveAppInfoClick(ev: AccessibilityEvent, pkg: String): Boolean {
        if (!shieldEngaged()) return false
        val clickText = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()
        val isDestructive = clickText.contains("uninstall") || clickText.contains("force stop") ||
            clickText.contains("disable") || clickText.contains("clear storage") ||
            clickText.contains("clear data") || clickText.contains("manage space") ||
            clickText.contains("deactivate") || clickText.contains("storage & cache") ||
            clickText.contains("delete app data") || clickText.contains("clear app data") ||
            clickText.contains("আনইনস্টল")
        if (!isDestructive) return false

        val now = System.currentTimeMillis()
        val root = runCatching { rootInActiveWindow ?: ev.source }.getOrNull()
        var isOurApp = matchesSelfIdentity(clickText)
        if (!isOurApp && root != null) {
            try {
                isOurApp = isBlockerAppInfoScreen(root, ev)
            } finally {
                runCatching { root.safeRecycle() }
            }
        }

        if (isOurApp) {
            viewingBlockerSettingsUntil = now + 45_000L
            runCatching { autoCancelDialog(rootInActiveWindow) }
            performGlobalAction(GLOBAL_ACTION_BACK)
            performGlobalAction(GLOBAL_ACTION_HOME)
            kickToHome()
            BlockerStore.incr(this, "tamper")
            main.post {
                showOverlay(
                    getTamperHeading(),
                    if (isBangla()) "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকার আনইনস্টল বা পরিবর্তন করা যাবে না।" else "Blocker cannot be uninstalled or modified while Protection Mode is active.",
                    5000,
                    getProtectionActiveSubheading(),
                    getUnderstoodButton()
                )
            }
            return true
        }
        return false
    }

    private fun guardAppHidingAndFreezer(ev: AccessibilityEvent, pkg: String): Boolean {
        if (!shieldEngaged() && !BlockerStore.active(this)) return false

        val now = System.currentTimeMillis()
        val isLauncher = isLauncherPkg(pkg)
        val isHidePkg = pkg == "com.xui.xhide" || pkg == "com.transsion.freezer" || pkg.contains(".xhide") || pkg.contains(".freezer")
        val isRelevantPkg = isLauncher || isHidePkg || isSettingsPkg(pkg)

        if (!isRelevantPkg) return false

        val name = if (appLabel.isNotEmpty()) appLabel else "Blocker"
        val evCls = ev.className?.toString().orEmpty().lowercase()

        // 1. Desktop / Drawer long-press intercept on Blocker icon:
        // Blocks press-and-hold ONLY on Blocker, preventing the launcher context menu (App info / Uninstall / Drag) from appearing
        if (ev.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED && isLauncher) {
            if (shieldEngaged() && isTargetBlocker(ev, name)) {
                val nowUp = SystemClock.uptimeMillis()
                lastBlockerLongPressUp = nowUp
                appInfoWatchUntil = nowUp + 15_000L
                viewingBlockerSettingsUntil = now + 30_000L

                // Unconditionally dismiss long press and any popup immediately
                performGlobalAction(GLOBAL_ACTION_BACK)
                main.postDelayed({ runCatching { performGlobalAction(GLOBAL_ACTION_BACK) } }, 60L)
                kickToHome()

                if (now - lastHideKick > 1000L) {
                    lastHideKick = now
                    BlockerStore.incr(this, "tamper")
                    showOverlay(
                        if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                        formatLauncherPressHoldBody(),
                        5000,
                        getProtectionActiveSubheading(),
                        getUnderstoodButton()
                    )
                }
                return true
            }
        }

        // 2. Click events:
        if (ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val clickText = (ev.text.joinToString(" ") + " " + (ev.contentDescription ?: "")).trim().lowercase()

            // 2A. Clicking "Hide apps", "Hidden apps", "Freezer", "XHide" menu items:
            val isHideMenuItem = (clickText == "hide apps" || clickText == "hide app" ||
                clickText == "hidden apps" || clickText == "hidden app" ||
                clickText == "xhide" || clickText == "app freezer" ||
                clickText == "freezer" || clickText == "freeze apps" ||
                clickText == "hide apps on home and apps screens")
            if (isHideMenuItem && (isLauncher || isSettingsPkg(pkg))) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                if (now - lastHideKick > 1000L) {
                    lastHideKick = now
                    BlockerStore.incr(this, "tamper")
                    showOverlay(
                        getTamperHeading(),
                        formatAppHidingBody(),
                        5000,
                        getProtectionActiveSubheading(),
                        getUnderstoodButton()
                    )
                }
                return true
            }

            // 2B. Destructive popup actions (App info / Uninstall / Disable) on Blocker:
            val isDestructiveAction = clickText.contains("app info") || clickText.contains("app details") ||
                clickText.contains("application info") || clickText.contains("application details") ||
                clickText.contains("uninstall") || clickText.contains("disable") ||
                clickText.contains("hide") || clickText.contains("freeze") ||
                clickText.contains("freezer")

            if (isDestructiveAction && isLauncher && shieldEngaged()) {
                val nowUp = SystemClock.uptimeMillis()
                val recentlyLongPressed = (nowUp - lastBlockerLongPressUp < 3000L)
                val isTarget = isTargetBlocker(ev, name)
                if (isTarget || (recentlyLongPressed && isTargetBlocker(ev, name))) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    kickToHome()
                    if (now - lastHideKick > 1000L) {
                        lastHideKick = now
                        BlockerStore.incr(this, "tamper")
                        showOverlay(
                            if (isBangla()) "আনইনস্টল সুরক্ষা" else "Uninstall Protected",
                            if (isBangla()) "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকারের অ্যাপ ইনফো ও আনইনস্টল শর্টকাট লক করা রয়েছে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)" else "Blocker's app info and uninstallation shortcuts are locked while Protection Mode is active.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)",
                            5000,
                            getProtectionActiveSubheading(),
                            getUnderstoodButton()
                        )
                    }
                    return true
                }
            }
        }

        // 3. Screen / Window intercept: Detects entering the actual Hide Apps, Hidden Apps, Freezer, or XHide screen
        if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            val root = rootInActiveWindow ?: ev.source
            val sb = StringBuilder()
            if (root != null) collectText(root, sb, 0, intArrayOf(80))
            val winText = sb.toString().lowercase()
            val winTitle = ev.text.joinToString(" ").trim().lowercase()

            if (isHideOrFreezerScreen(pkg, evCls, winTitle, winText)) {
                if (now - lastHideKick > 500L) {
                    lastHideKick = now
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    main.postDelayed({ performGlobalAction(GLOBAL_ACTION_HOME) }, 120L)
                    BlockerStore.incr(this, "tamper")
                    showOverlay(
                        getTamperHeading(),
                        if (isBangla()) "ব্লকার নিষ্ক্রিয় করা রোধ করতে অ্যাপ হাইড ও ফ্রিজিং সেটিংস লক করা রয়েছে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)" else "App hiding and freezing is locked while Protection Mode is active to prevent disabling Blocker.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)",
                        5000,
                        getTamperSubheading(),
                        getUnderstoodButton()
                    )
                }
                return true
            }
        }

        return false
    }

    /** Extends the scanner's active window (starting its thread / loop if needed). Cheap and thread-safe. */
    private fun armAppInfoScan(pkg: String, fresh: Boolean, holdMs: Long, immediate: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        val h: Handler
        synchronized(appInfoLock) {
            appInfoCandidatePkg = pkg
            if (now + holdMs > appInfoHotUntil) appInfoHotUntil = now + holdMs
            if (fresh && now + APP_INFO_FRESH_MS > appInfoFreshUntil) appInfoFreshUntil = now + APP_INFO_FRESH_MS
            h = appInfoBg ?: Handler(HandlerThread("BlockerAppInfoGuard").also {
                it.start()
                appInfoThread = it
            }.looper).also { appInfoBg = it }
            if (!appInfoLoopRunning) {
                appInfoLoopRunning = true
                h.post(appInfoLoop)
            }
        }
        if (immediate) requestImmediateAppInfoScan(h, now)
    }

    /** Layer c: one scan at the FRONT of the scanner queue, so an event never waits for the next tick. */
    private fun requestImmediateAppInfoScan(h: Handler, now: Long) {
        if (appInfoNowPending || now - lastImmediateUp < APP_INFO_IMMEDIATE_GAP_MS) return
        lastImmediateUp = now
        appInfoNowPending = true
        h.postAtFrontOfQueue(appInfoNow)
    }

    /** One scan of the active window (scanner thread). */
    private fun scanAppInfoOnce(pkg: String, deep: Boolean) {
        if (!shieldEngaged() && !BlockerStore.studyActive(this) && !BlockerStore.focusActive(this)) return
        if (pkg.isEmpty() || !isSettingsPkg(pkg)) return

        main.post {
            val root = runCatching { rootInActiveWindow }.getOrNull() ?: return@post
            try {
                val rPkg = root.packageName?.toString().orEmpty()
                if (rPkg.isNotEmpty() && !isSettingsPkg(rPkg)) return@post
                if (isBlockedAccessibilityScreen(root, null) || isBlockerAccessibilityDetailsScreen(root, null)) {
                    val txtLower = collectPriorityWindowText(root, maxNodes = 120).lowercase()
                    val appLower = if (appLabel.isNotBlank()) appLabel.lowercase() else "blocker"
                    kickFromA11yDetails(
                        isStopDialog = ScopedTamperGuard.isStopAccessibilityConfirmation(txtLower, appLower),
                        settingsPkg = rPkg.ifEmpty { pkg }
                    )
                    return@post
                }
                val sbScan = StringBuilder()
                collectText(root, sbScan, 0, intArrayOf(150))
                val tScan = sbScan.toString().lowercase()
                val rootClsScan = root.className?.toString().orEmpty()
                if (shouldAllowDndScreen(pkg, rootClsScan, tScan)) return@post

                if (!matchesBlockerAppInfo(root, deep)) return@post
                val activePkg = rPkg.ifEmpty { pkg }
                if (isActualSettingsPkg(activePkg)) {
                    kickFromAppInfo()
                } else {
                    autoCancelDialog(root)
                    pollKick("Blocker cannot be uninstalled while Protection Mode is active.")
                }
                val now = SystemClock.uptimeMillis()
                synchronized(appInfoLock) {
                    appInfoHotUntil = now + 400L
                    appInfoFreshUntil = 0L
                }
            } finally {
                // Background scan pass complete
            }
        }
    }

    /**
     * The name + action test. Rarest lookup first, so ordinary screens leave after a single lookup.
     * [deep] additionally allows the bounded walk (used for post-open settle passes only).
     */
    private fun matchesBlockerAppInfo(root: AccessibilityNodeInfo, deep: Boolean): Boolean {
        val rootCls = root.className?.toString().orEmpty()
        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(300))
        val t = sb.toString().lowercase()

        // 1. NEVER match Device Admin screens as App Info!
        if (isDeviceAdminScreenOrSetup(root, rootCls, t)) return false

        // 2. Legitimate permission screens / A11y main list / Installer
        if (isAccessibilityMainListScreen(root, t)) return false
        if (isInstallOrUpdateDialog(root = root)) return false
        if (shouldAllowDndScreen(packageName, rootCls, t)) return false

        val name = if (appLabel.isNotEmpty()) appLabel else "Blocker"
        val ver = appVersionName      // only used to recognise "Name  version" shown inside a single node

        val isOurApp = name.lowercase() in t || "blocker" in t || "prachir" in t ||
            packageName.lowercase() in t || "com.blocker" in t || "com.prachir.app" in t ||
            "ব্লকার" in t || "প্রাচীর" in t
        if (!isOurApp) return false

        val isUninstallDialog = ("do you want to uninstall" in t || "uninstall this app" in t || "আনইনস্টল করতে চান" in t) &&
            "force stop" !in t && "storage" !in t
        if (isUninstallDialog) return true

        val isUnknownApps = ("install unknown" in t || "unknown apps" in t || "allow from this source" in t) &&
            "force stop" !in t && "clear" !in t && "storage" !in t && "uninstall" !in t
        if (isUnknownApps) return false

        val isAppInfoClass = rootCls.contains("installedappdetails", ignoreCase = true) ||
            rootCls.contains("spaactivity", ignoreCase = true) ||
            rootCls.contains("appinfo", ignoreCase = true)

        val hasDestructiveAction = isAppInfoClass || "app info" in t || "application info" in t ||
            "app details" in t || "force stop" in t || ("uninstall" in t && ("open" in t || "disable" in t || "storage" in t || "permissions" in t)) || "disable" in t ||
            "clear storage" in t || "clear data" in t || "manage space" in t || "storage & cache" in t ||
            "delete app data" in t || "clear app data" in t
        if (!hasDestructiveAction) return false

        if (runCatching { fastMatch(root, name, ver) || (deep && walkMatch(root, name, ver)) }.getOrDefault(false)) {
            return true
        }

        return true
    }

    private fun fastMatch(root: AccessibilityNodeInfo, name: String, ver: String): Boolean {
        // name first: it is the rarest text, so ordinary screens leave after this single lookup
        if (!anyNodeMatches(root, name) { isAppNameText(it, name, ver) }) return false
        return APP_INFO_ACTION_TEXTS.any { a -> anyNodeMatches(root, a) { it.contains(a, ignoreCase = true) } }
    }

    /** One framework-side text search (a single IPC). */
    @Suppress("DEPRECATION")
    private fun anyNodeMatches(root: AccessibilityNodeInfo, query: String, accept: (String) -> Boolean): Boolean {
        val nodes = root.findAccessibilityNodeInfosByText(query) ?: return false
        var hit = false
        for (n in nodes) {
            if (!hit) {
                val t = n.text?.toString()
                val d = n.contentDescription?.toString()
                hit = (t != null && accept(t)) || (d != null && accept(d))
            }
        }
        return hit
    }

    private fun walkMatch(root: AccessibilityNodeInfo, name: String, ver: String): Boolean {
        val found = intArrayOf(0)
        return walkAppInfo(root, 0, intArrayOf(APP_INFO_WALK_BUDGET), found, name, ver)
    }

    /** Depth-first, node-budgeted, allocation-light; stops the moment the name and an action label have both been seen. */
    @Suppress("DEPRECATION")
    private fun walkAppInfo(
        n: AccessibilityNodeInfo?, depth: Int, budget: IntArray, found: IntArray, name: String, ver: String
    ): Boolean {
        if (n == null || depth > APP_INFO_WALK_DEPTH || budget[0]-- <= 0) return false
        found[0] = found[0] or keywordBits(n.text, name, ver) or keywordBits(n.contentDescription, name, ver)
        if (found[0] == BITS_ALL) return true
        for (i in 0 until n.childCount) {
            val c = n.getChild(i)
            val done = walkAppInfo(c, depth + 1, budget, found, name, ver)
            if (done) return true
        }
        return false
    }

    private fun keywordBits(cs: CharSequence?, name: String, ver: String): Int {
        if (cs == null || cs.isEmpty() || cs.length > APP_INFO_MAX_TEXT) return 0
        val s = cs.toString()
        var bits = 0
        if (APP_INFO_ACTION_TEXTS.any { s.contains(it, ignoreCase = true) }) bits = bits or BIT_ACTION
        if (isAppNameText(s, name, ver)) bits = bits or BIT_NAME
        return bits
    }

    /** Whole-number match: "1.0.1" is found in "Version 1.0.1" but not in "11.0.1", "1.0.10" or "1.0.1.4". */
    private fun containsVersion(text: String, ver: String): Boolean {
        var from = 0
        while (true) {
            val i = text.indexOf(ver, from, ignoreCase = true)
            if (i < 0) return false
            val end = i + ver.length
            val before = if (i >= 1) text[i - 1] else ' '
            val before2 = if (i >= 2) text[i - 2] else ' '
            val after = if (end < text.length) text[end] else ' '
            val after2 = if (end + 1 < text.length) text[end + 1] else ' '
            val startOk = !before.isDigit() && !(before == '.' && before2.isDigit())
            val endOk = !after.isDigit() && !(after == '.' && after2.isDigit())
            if (startOk && endOk) return true
            from = i + 1
        }
    }

    /** Exact name, or name followed by newline/version/size (e.g. "Blocker\n56.56 MB"). Never matches "Ad Blocker". */
    private fun isAppNameText(text: String, name: String, ver: String): Boolean {
        val t = text.trim()
        if (t.endsWith(".apk", ignoreCase = true) || t.contains(".apk", ignoreCase = true)) return false
        if (t.equals(name, ignoreCase = true)) return true
        val firstLine = t.lines().firstOrNull()?.trim().orEmpty()
        if (firstLine.endsWith(".apk", ignoreCase = true) || firstLine.contains(".apk", ignoreCase = true)) return false
        if (firstLine.equals(name, ignoreCase = true)) return true
        if (t.length > name.length && t.startsWith(name, ignoreCase = true)) {
            val sep = t[name.length]
            if (sep == '\n' || sep == '\r' || sep == '·' || sep == '•' || sep == '-' || sep == '(' || sep == ':' || sep == ',' || sep == '.') {
                return true
            }
            if (sep == ' ') {
                val rem = t.substring(name.length).trim()
                if (rem.isEmpty() || containsVersion(rem, ver) ||
                    rem.matches(Regex("""^(v?\d+(\.\d+)*|[0-9.]+\s*(kb|mb|gb|b)|installed|app|package|double).*""", RegexOption.IGNORE_CASE))) {
                    return true
                }
            }
        }
        return false
    }

    private fun kickFromAppInfo() {
        if (!shieldEngaged()) return
        val now = System.currentTimeMillis()
        viewingBlockerSettingsUntil = now + 30_000L
        if (!DeviceOwnerController.isDeviceOwner(this) && ProtectionStateCache.isProtectionActiveNow(this)) {
            AccessibilityKickCurtain.showAndAutoDismiss(this, AccessibilityKickCurtain.DEFAULT_DURATION_MS)
        }
        runCatching { autoCancelDialog(rootInActiveWindow) }
        triggerImmediateTouchShieldHome()
        if (Build.VERSION.SDK_INT >= 31) {
            runCatching { performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE) }
        }
        kickToHome()

        if (now - lastAppInfoKick < 400L) return
        lastAppInfoKick = now

        // Pause continuous polling & scanner thread during the kick transition to prevent flicker loop
        settingsPollActive = false
        main.removeCallbacks(settingsPollRunnable)
        synchronized(appInfoLock) {
            appInfoHotUntil = 0L
            appInfoFreshUntil = 0L
        }

        // Just like reels/shorts blocking: immediately exit back to the previous page
        performGlobalAction(GLOBAL_ACTION_BACK)

        // Safety check: if App Info is still displayed after a moment (e.g. if the first BACK only closed a dialog/sheet),
        // send a second BACK to ensure the user returns to the previous page
        main.postDelayed({
            val currentRoot = runCatching { rootInActiveWindow }.getOrNull()
            if (currentRoot != null) {
                val currentPkg = currentRoot.packageName?.toString().orEmpty()
                if (isActualSettingsPkg(currentPkg)) {
                    val sb = StringBuilder()
                    collectText(currentRoot, sb, 0, intArrayOf(100))
                    val curText = sb.toString().lowercase()
                    if ("blocker" in curText || packageName.lowercase() in curText) {
                        performGlobalAction(GLOBAL_ACTION_BACK)
                    }
                }
            }

            // Resume settings poll once settled
            main.postDelayed({
                if (!settingsPollActive) startSettingsPoll()
            }, 500L)
        }, 120L)

        Log.i("BlockerGuard", "App Info screen blocked (pkg=$appInfoCandidatePkg)")
        BlockerStore.incr(this, "tamper")
        showOverlay(
            getTamperHeading(),
            if (isBangla()) "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকারের অ্যাপ ইনফো পেজ লক করা থাকে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)" else "Blocker's app info page is locked while Protection Mode is active.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)",
            5000,
            getTamperSubheading(),
            getUnderstoodButton()
        )
    }

    private fun kickFromA11yDetails(isStopDialog: Boolean = false, settingsPkg: String = "") {
        if (!ProtectionStateCache.isProtectionActiveNow(this)) return
        val livePkg = settingsPkg.trim().ifEmpty {
            val liveRoot = runCatching { rootInActiveWindow }.getOrNull()
            try {
                liveRoot?.packageName?.toString()?.trim().orEmpty()
            } finally {
                recycleNode(liveRoot)
            }
        }
        kickAccessibilitySettingsToHome(isStopDialog = isStopDialog, settingsPkg = livePkg)
    }

    // ---------- USB & Wireless debugging lock ----------
    //
    // While Protection Mode + the uninstall shield are on, USB and Wireless debugging must stay off. Two levels:
    //
    //  1. Works out of the box, no computer: Developer options screens are blocked (see the settings guards), and
    //     if USB or Wireless debugging is ever found switched on, Blocker opens Developer options itself, finds the
    //     "USB debugging" or "Wireless debugging" row, taps it off, and returns Home (a few seconds; at most 3 attempts per 10 minutes).
    //  2. Optional instant lock: one adb command, run once from any computer while USB debugging is on:
    //         adb shell pm grant com.blocker android.permission.WRITE_SECURE_SETTINGS
    //     After that USB and Wireless debugging are switched back off the instant anything turns them on.
    //
    // Both stand down while the shield is off or its confirmation window is open, so a confirmed shield change
    // lets you use adb again.

    private fun hasSecureSettingsPermission(): Boolean =
        checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    private fun usbAdbIsOn(): Boolean = TamperGuardPolicy.isUsbDebuggingOn(this)

    private fun wifiAdbIsOn(): Boolean = TamperGuardPolicy.isWirelessDebuggingOn(this)

    private fun adbIsOn(): Boolean = usbAdbIsOn() || wifiAdbIsOn()

    private fun enforceAdbOff(notify: Boolean, forceWrite: Boolean = false) {
        if (!shouldProtectDebugging()) return
        if (TamperGuardPolicy.hasWriteSecureSettings(this)) {
            val wasOn = TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = forceWrite)
            if (!usbAdbIsOn() && !wifiAdbIsOn()) {
                val now = SystemClock.uptimeMillis()
                if (wasOn && notify && !isProtectedSelfTamperContextNow() &&
                    now - lastAdbNotice > 2_000L && !TamperCurtainOverlay.isCurrentlyShowing()
                ) {
                    lastAdbNotice = now
                    BlockerStore.incr(this, "tamper")
                    TamperCurtainOverlay.showBriefly(
                        context = this,
                        title = if (isBangla()) "ডিবাগিং বন্ধ করা হয়েছে" else "Blocked: Debugging Disabled",
                        message = if (isBangla()) "সুরক্ষা চালু থাকা অবস্থায় USB ও ওয়্যারলেস ডিবাগিং লক করা হয়েছে।"
                                  else "USB & Wireless debugging are locked while protection is active."
                    )
                }
                return
            }
        }
        if (!adbPermWarned) {
            adbPermWarned = true
            Log.i("BlockerGuard", "USB/Wireless debugging lock: OS observer + Accessibility auto-disable active")
        }
        if (adbIsOn() && !isProtectedSelfTamperContextNow()) {
            tamperObserver?.evaluateNow(fromStartupOrUnlock = false, fromObserverChange = false)
        }
    }

    private fun findCheckedSwitchInRow(row: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (row == null) return null
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>(20)
        queue.add(row)
        var budget = 24
        try {
            while (queue.isNotEmpty() && budget-- > 0) {
                val n = queue.removeFirst()
                val owned = n !== row
                var returned = false
                try {
                    val visible = runCatching { n.isVisibleToUser }.getOrDefault(true)
                    val isCheckable = runCatching { n.isCheckable }.getOrDefault(false)
                    val isChecked = runCatching { n.isChecked }.getOrDefault(false)
                    if (visible && isCheckable && isChecked && n !== row) {
                        returned = true
                        return n
                    }
                    val cCount = n.safeChildCount()
                    for (i in 0 until cCount) {
                        if (budget - queue.size <= 0) break
                        val c = n.safeGetChild(i) ?: continue
                        queue.add(c)
                    }
                } finally {
                    if (owned && !returned) recycleNode(n)
                }
            }
            return null
        } finally {
            while (queue.isNotEmpty()) {
                val rem = queue.removeFirst()
                if (rem !== row) recycleNode(rem)
            }
        }
    }

    private fun tryClickCheckedSwitchForRow(root: AccessibilityNodeInfo, labels: List<String>): Boolean {
        val isUsbTarget = labels.any { it.contains("usb", ignoreCase = true) || it.contains("android", ignoreCase = true) }
        val nowElapsed = SystemClock.elapsedRealtime()
        val lastClick = if (isUsbTarget) lastDevUsbToggleElapsedMs else lastDevWifiToggleElapsedMs
        if (ScopedTamperGuard.shouldThrottleDebuggingSwitchClick(nowElapsed, lastClick)) return false

        for (label in labels) {
            val matches = runCatching { root.findAccessibilityNodeInfosByText(label) }.getOrNull() ?: continue
            try {
                for (node in matches) {
                    if (!runCatching { node.isVisibleToUser }.getOrDefault(false)) continue
                    val nodeText = normalizeUiLabel(node.safeText()).ifEmpty { normalizeUiLabel(node.safeDesc()) }
                    if ("revoke" in nodeText || "authorization" in nodeText || "authorisation" in nodeText ||
                        "allow" in nodeText || "pair" in nodeText || "qr code" in nodeText ||
                        "ip address" in nodeText || "shortcut" in nodeText
                    ) {
                        continue
                    }

                    // Walk up to 3 parent levels to find the list row container
                    val rowCandidates = ArrayList<AccessibilityNodeInfo>(3)
                    var cur: AccessibilityNodeInfo? = runCatching { node.parent }.getOrNull()
                    var level = 0
                    while (cur != null && level++ < 3) {
                        val parentNode = cur
                        val cls = parentNode.safeClassName()?.toString().orEmpty().lowercase()
                        if (runCatching { parentNode.isScrollable }.getOrDefault(false) ||
                            "recyclerview" in cls || "listview" in cls || "scrollview" in cls
                        ) {
                            recycleNode(parentNode)
                            cur = null
                            break
                        }
                        rowCandidates.add(parentNode)
                        cur = runCatching { parentNode.parent }.getOrNull()
                    }
                    if (cur != null && rowCandidates.none { it === cur }) {
                        recycleNode(cur)
                    }

                    var clicked = false
                    try {
                        for (rowContainer in rowCandidates) {
                            val checkedSw = findCheckedSwitchInRow(rowContainer)
                            if (checkedSw != null) {
                                try {
                                    clicked = if (runCatching { checkedSw.isClickable }.getOrDefault(false)) {
                                        runCatching { checkedSw.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                                    } else {
                                        false
                                    }
                                    if (!clicked && runCatching { rowContainer.isClickable }.getOrDefault(false)) {
                                        clicked = runCatching { rowContainer.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                                    }
                                    if (!clicked) {
                                        clicked = performSwitchToggleOff(checkedSw, rowContainer)
                                    }
                                } finally {
                                    recycleNode(checkedSw)
                                }
                                if (clicked) break
                            }
                        }
                    } finally {
                        for (rc in rowCandidates) recycleNode(rc)
                    }

                    if (clicked) {
                        if (isUsbTarget) lastDevUsbToggleElapsedMs = nowElapsed else lastDevWifiToggleElapsedMs = nowElapsed
                        return true
                    }
                }
            } finally {
                for (m in matches) recycleNode(m)
            }
        }
        return false
    }

    private fun isUsbDebuggingRowLabel(firstLine: String, full: String): Boolean {
        if ("revoke" in full || "authorization" in full || "authorisation" in full || "allow" in full) return false
        return firstLine == "usb debugging" || full == "usb debugging"
    }

    private fun isWifiDebuggingRowLabel(firstLine: String, full: String): Boolean {
        if ("revoke" in full || "authorization" in full || "authorisation" in full ||
            "pair" in full || "qr code" in full || "ip address" in full ||
            "allow" in full || "shortcut" in full
        ) {
            return false
        }
        return firstLine == "wireless debugging" || firstLine == "wireless adb" || firstLine == "use wireless debugging" ||
            full == "wireless debugging" || full == "wireless adb" || full == "use wireless debugging"
    }

    private fun findSwitchInRow(row: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (row == null) return null
        val queue = java.util.ArrayDeque<AccessibilityNodeInfo>(20)
        queue.add(row)
        var budget = 24
        try {
            while (queue.isNotEmpty() && budget-- > 0) {
                val n = queue.removeFirst()
                val owned = n !== row
                var returned = false
                try {
                    val visible = runCatching { n.isVisibleToUser }.getOrDefault(true)
                    val cls = n.safeClassName()?.toString().orEmpty()
                    val isSw = runCatching { n.isCheckable }.getOrDefault(false) ||
                        cls.contains("Switch", ignoreCase = true) ||
                        cls.contains("CompoundButton", ignoreCase = true) ||
                        cls.contains("ToggleButton", ignoreCase = true) ||
                        cls.contains("CheckBox", ignoreCase = true)
                    if (visible && isSw && n !== row) {
                        returned = true
                        return n
                    }
                    val cCount = n.safeChildCount()
                    for (i in 0 until cCount) {
                        if (budget - queue.size <= 0) break
                        val c = n.safeGetChild(i) ?: continue
                        queue.add(c)
                    }
                } finally {
                    if (owned && !returned) recycleNode(n)
                }
            }
            return null
        } finally {
            while (queue.isNotEmpty()) {
                val rem = queue.removeFirst()
                if (rem !== row) recycleNode(rem)
            }
        }
    }

    private fun walkUpToRowContainer(titleNode: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val dm = resources.displayMetrics
        val maxRowH = (dm.heightPixels * 0.30f).toInt().coerceAtLeast(160)
        val rect = Rect()
        var cur: AccessibilityNodeInfo? = runCatching { titleNode.parent }.getOrNull()
        var best: AccessibilityNodeInfo? = null
        var hops = 0

        try {
            while (cur != null && hops++ < 5) {
                val current = cur
                val cls = current.safeClassName()?.toString().orEmpty().lowercase()
                val isList = runCatching { current.isScrollable }.getOrDefault(false) ||
                    "recyclerview" in cls || "listview" in cls || "scrollview" in cls
                if (isList) {
                    recycleNode(current)
                    cur = null
                    break
                }
                runCatching { current.getBoundsInScreen(rect) }
                if (rect.height() in 1..maxRowH) {
                    val parent = runCatching { current.parent }.getOrNull()
                    val parentCls = parent?.safeClassName()?.toString().orEmpty().lowercase()
                    val parentIsList = parent != null && (
                        runCatching { parent.isScrollable }.getOrDefault(false) ||
                            "recyclerview" in parentCls || "listview" in parentCls || "scrollview" in parentCls
                        )
                    if (parentIsList) {
                        recycleNode(parent)
                        recycleNode(best)
                        return current
                    }
                    val sw = findSwitchInRow(current)
                    val hasSwitch = sw != null
                    recycleNode(sw)
                    if (hasSwitch || (best == null && current.isClickable)) {
                        recycleNode(best)
                        best = current
                    } else {
                        recycleNode(current)
                    }
                    cur = parent
                } else {
                    recycleNode(current)
                    cur = null
                    break
                }
            }
        } finally {
            if (cur != null && cur !== best) recycleNode(cur)
        }
        return best
    }

    private fun findEnclosingScrollViewport(node: AccessibilityNodeInfo, screenW: Int, screenH: Int): Rect? {
        var cur: AccessibilityNodeInfo? = runCatching { node.parent }.getOrNull()
        var hops = 0
        while (cur != null && hops++ < 8) {
            val current = cur
            val cls = current.safeClassName()?.toString().orEmpty().lowercase()
            val isList = runCatching { current.isScrollable }.getOrDefault(false) ||
                "recyclerview" in cls || "listview" in cls || "scrollview" in cls
            if (isList && runCatching { current.isVisibleToUser }.getOrDefault(true)) {
                val r = Rect()
                runCatching { current.getBoundsInScreen(r) }
                recycleNode(current)
                if (r.intersect(0, 0, screenW, screenH) && r.height() > 0 && r.width() > 0) {
                    return r
                }
                return null
            }
            val next = runCatching { current.parent }.getOrNull()
            recycleNode(current)
            cur = next
        }
        return null
    }

    private fun performSwitchToggleOff(switchNode: AccessibilityNodeInfo?, rowContainer: AccessibilityNodeInfo?): Boolean {
        if (switchNode != null) {
            if (runCatching { switchNode.isClickable }.getOrDefault(false) &&
                runCatching { switchNode.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
            ) {
                return true
            }
            var anc: AccessibilityNodeInfo? = runCatching { switchNode.parent }.getOrNull()
            var hops = 0
            while (anc != null && hops++ < 3) {
                val currentAnc = anc
                val clickable = runCatching { currentAnc.isClickable }.getOrDefault(false)
                if (clickable && currentAnc !== rowContainer) {
                    val ok = runCatching { currentAnc.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                    recycleNode(currentAnc)
                    if (ok) return true
                    anc = null
                    break
                }
                val next = if (currentAnc === rowContainer) null else runCatching { currentAnc.parent }.getOrNull()
                recycleNode(currentAnc)
                anc = next
            }
            recycleNode(anc)
        }
        if (rowContainer != null && runCatching { rowContainer.isClickable }.getOrDefault(false)) {
            if (runCatching { rowContainer.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)) {
                return true
            }
        }
        var target: AccessibilityNodeInfo? = rowContainer ?: switchNode
        var hops = 0
        while (target != null && hops++ < 5) {
            val currentTarget = target
            if (runCatching { currentTarget.isClickable }.getOrDefault(false)) {
                val ok = runCatching { currentTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK) }.getOrDefault(false)
                if (currentTarget !== rowContainer && currentTarget !== switchNode) recycleNode(currentTarget)
                return ok
            }
            val next = runCatching { currentTarget.parent }.getOrNull()
            if (currentTarget !== rowContainer && currentTarget !== switchNode) recycleNode(currentTarget)
            target = next
        }
        if (target != null && target !== rowContainer && target !== switchNode) recycleNode(target)
        return false
    }

    private fun isDevOrDebuggingNodeHit(firstLine: String, primary: String): Boolean {
        if (primary.isEmpty()) return false
        if ("use developer options" in primary ||
            "usb debugging" in primary ||
            "wireless debugging" in primary ||
            "wireless adb" in primary ||
            "allow usb debugging" in primary ||
            "allow wireless debugging" in primary ||
            "pair device with qr code" in primary ||
            "pair device with pairing code" in primary ||
            "revoke usb debugging authorizations" in primary ||
            "revoke usb debugging authorisations" in primary ||
            "stay awake" in primary ||
            "oem unlocking" in primary ||
            "bug report shortcut" in primary
        ) {
            return true
        }
        return isUsbDebuggingRowLabel(firstLine, primary) || isWifiDebuggingRowLabel(firstLine, primary)
    }

    private fun isCurrentlyDevOrDebuggingScreen(
        root: AccessibilityNodeInfo?,
        evCls: String,
        rootCls: String
    ): Boolean {
        if (TamperGuardPolicy.isDevOrDebuggingClassName(evCls) ||
            TamperGuardPolicy.isDevOrDebuggingClassName(rootCls)
        ) {
            return true
        }
        if (root == null || root.packageName?.toString() == packageName) return false
        for (q in arrayOf("Use developer options", "USB debugging", "Wireless debugging", "Allow USB debugging", "Allow wireless debugging")) {
            val matches = runCatching { root.findAccessibilityNodeInfosByText(q) }.getOrNull() ?: continue
            var hit = false
            for (n in matches) {
                if (!hit && runCatching { n.isVisibleToUser }.getOrDefault(false)) {
                    val cls = n.safeClassName()?.toString().orEmpty()
                    if (!cls.contains("EditText", ignoreCase = true)) {
                        hit = true
                    }
                }
                recycleNode(n)
            }
            if (hit) return true
        }
        return false
    }

    private fun handleZeroRaceSettingsFastPath(ev: AccessibilityEvent, pkg: String): Boolean {
        if (pkg == packageName) return false
        val evType = ev.eventType
        val evCls = ev.className?.toString().orEmpty()

        if (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isSettingsPkg(pkg)) {
            if (evCls.isNotBlank() &&
                !evCls.startsWith("android.widget.") &&
                !evCls.startsWith("android.view.") &&
                !evCls.startsWith("androidx.")
            ) {
                lastSettingsWindowClass = evCls
            }
            // Synchronous Tier 1 background enforcement only; Tier 2 never hijacks App Info / Uninstall
            if (shouldProtectDebugging() && TamperGuardPolicy.hasWriteSecureSettings(this)) {
                TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
            }
        }

        val dtOn = shouldBlockDateTime()
        val dbgOn = shouldProtectDebugging()
        if (!dtOn && !dbgOn) {
            return false
        }

        if (dbgOn && checkAdbConfirmationDialog(ev, pkg)) {
            if (isAutoDisableAdbModeActive() && !isProtectedSelfTamperContext(null, ev, pkg)) {
                triggerAutoDisableAdbStep()
                return false
            }
            return true
        }

        if (evType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
            if (handlePreemptiveSettingsSearchTextChanged(ev, pkg)) {
                return true
            }
        }

        if (evType == AccessibilityEvent.TYPE_VIEW_CLICKED || evType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
            if (handlePreemptiveClickOrFocusTamper(ev, pkg)) {
                return true
            }
            if (evType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
                return false
            }
        }

        val shouldScanTree = evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            evType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            evType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            evType == AccessibilityEvent.TYPE_VIEW_SCROLLED

        val isRelevantPkg = pkg != "com.android.systemui" ||
            evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            evType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            evType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            TamperGuardPolicy.isDateTimeClassName(evCls) ||
            TamperGuardPolicy.isDevOrDebuggingClassName(evCls)

        if (isRelevantPkg && shouldScanTree) {
            val rootNow = runCatching { rootInActiveWindow }.getOrNull() ?: ev.source
            val ownsRootNow = rootNow != null && rootNow !== ev.source
            try {
                if (rootNow?.packageName?.toString() == packageName) return false
                val rootCls = rootNow?.safeClassName()?.toString().orEmpty()
                if (dtOn && enforceDateTimeScreenBlock(rootNow, evCls, rootCls, pkg)) {
                    startSettingsPoll()
                    return true
                }
                if (dbgOn && (isSettingsPkg(pkg) || pkg == "android" || pkg == "com.android.systemui" || TamperGuardPolicy.isDevOrDebuggingClassName(evCls))) {
                    if (isAutoDisableAdbModeActive()) {
                        if (isProtectedSelfTamperContext(rootNow, ev, pkg)) {
                            stopAutoDisableAdbFlow()
                            lastSettingsWindowClass = ""
                            return false
                        }
                        if (rootNow != null &&
                            isCurrentlyDevOrDebuggingScreen(rootNow, evCls, rootCls) &&
                            (evType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                                evType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
                                evType == AccessibilityEvent.TYPE_VIEW_SCROLLED)
                        ) {
                            if (isSettingsPkg(pkg)) {
                                autoDisableSawSettings = true
                            }
                            stepAutoDisableAdbOnRoot(rootNow)
                        }
                        return false
                    } else if (enforceDevOrDebuggingScreenBlock(ev, pkg, rootNow)) {
                        startSettingsPoll()
                        return true
                    }
                }
            } finally {
                if (ownsRootNow) recycleNode(rootNow)
            }
        }

        return false
    }

    private fun stepAutoDisableAdbOnRoot(root: AccessibilityNodeInfo): Boolean {
        val rPkg = root.packageName?.toString().orEmpty()
        if (rPkg == packageName || isProtectedSelfTamperContext(root, null, rPkg)) {
            if (isProtectedSelfTamperContext(root, null, rPkg)) {
                stopAutoDisableAdbFlow()
            }
            return false
        }
        if (!usbAdbIsOn() && !wifiAdbIsOn()) {
            completeAutoDisableAdbSuccess()
            return true
        }
        if (SystemClock.elapsedRealtime() >= autoDisableAdbDeadlineElapsedMs) {
            handleAutoDisableTimeoutFailSafe()
            return false
        }

        checkAdbConfirmationDialog(null, rPkg)

        var toggledAny = false
        if (usbAdbIsOn()) {
            if (tryClickCheckedSwitchForRow(root, listOf("USB debugging", "Android debugging"))) {
                toggledAny = true
            }
        }
        if (wifiAdbIsOn()) {
            if (tryClickCheckedSwitchForRow(root, listOf("Wireless debugging", "Use wireless debugging"))) {
                toggledAny = true
            }
        }

        if (!usbAdbIsOn() && !wifiAdbIsOn()) {
            completeAutoDisableAdbSuccess()
            return true
        }

        if (!toggledAny && adbIsOn() && autoDisableScrollCount < 6) {
            val nowElapsed = SystemClock.elapsedRealtime()
            if (nowElapsed - lastAutoDisableScrollElapsedMs >= 220L) {
                lastAutoDisableScrollElapsedMs = nowElapsed
                val scroller = findScrollable(root, 0, intArrayOf(150))
                if (scroller != null) {
                    try {
                        if (runCatching { scroller.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }.getOrDefault(false)) {
                            autoDisableScrollCount++
                        }
                    } finally {
                        recycleNode(scroller)
                    }
                }
            }
        }
        return toggledAny
    }

    private fun enforceDevOrDebuggingScreenBlock(
        ev: AccessibilityEvent?,
        pkg: String,
        passedRoot: AccessibilityNodeInfo?
    ): Boolean {
        if (pkg == packageName) return false
        if (!shouldProtectDebugging()) return false
        if (pkg.isNotEmpty() && !isSettingsPkg(pkg) && pkg != "android" && pkg != "com.android.systemui") {
            return false
        }

        val root = passedRoot ?: runCatching { rootInActiveWindow }.getOrNull() ?: return false
        val ownsRoot = root !== passedRoot
        if (root.packageName?.toString() == packageName) {
            if (ownsRoot) recycleNode(root)
            return false
        }

        val evCls = ev?.className?.toString().orEmpty()
        val rootCls = root.safeClassName()?.toString().orEmpty()
        val activePkg = pkg.ifEmpty { root.packageName?.toString().orEmpty() }
        val settingsWindowCls = if (isSettingsPkg(activePkg) || activePkg.isEmpty()) lastSettingsWindowClass else ""

        if (isInstallOrUpdateDialog(ev, root)) {
            if (ownsRoot) recycleNode(root)
            return false
        }

        if (isProtectedSelfTamperContext(root, ev, activePkg)) {
            if (isAutoDisableAdbModeActive()) stopAutoDisableAdbFlow()
            if (ownsRoot) recycleNode(root)
            return false
        }

        // Tier 2 & Step B isolation:
        // 1) During active <= 10s auto-disable, keep Developer Options accessible ONLY for Accessibility auto-toggle.
        // 2) During manual enforcement shutoff ("Open Developer Options"), allow ONLY Developer Options while debugging is STILL ON.
        // Never allow stale lastSettingsWindowClass to skip Device Admin, App Info, or Accessibility guards.
        if (isAutoDisableAdbModeActive()) {
            val isDevNow = isCurrentlyDevOrDebuggingScreen(root, evCls, rootCls)
            if (isDevNow) {
                stepAutoDisableAdbOnRoot(root)
                if (!adbIsOn()) {
                    DebuggingEnforcementController.onDebuggingFlagObservedChanged(this)
                    tamperObserver?.evaluateNow(fromStartupOrUnlock = false, fromObserverChange = false)
                }
                if (ownsRoot) recycleNode(root)
                return true
            }
            if (ownsRoot) recycleNode(root)
            return false
        }
        if (DebuggingEnforcementController.shouldTemporarilyAllowDeveloperOptionsForShutoff(this) &&
            isCurrentlyDevOrDebuggingScreen(root, evCls, rootCls)
        ) {
            if (ownsRoot) recycleNode(root)
            return false
        }

        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val headerLimitY = (screenH * 0.28f).toInt()
        val tmpRect = Rect()

        var devHit = TamperGuardPolicy.isDevOrDebuggingClassName(evCls) ||
            TamperGuardPolicy.isDevOrDebuggingClassName(rootCls) ||
            TamperGuardPolicy.isDevOrDebuggingClassName(settingsWindowCls)

        var usbTitleNode: AccessibilityNodeInfo? = null
        var wifiTitleNode: AccessibilityNodeInfo? = null

        val (rootsToInspect, ownedWinRoots) = collectSettingsRootsToInspect(root)

        try {
            for (scanRoot in rootsToInspect) {
                val stack = java.util.ArrayDeque<AccessibilityNodeInfo>(128)
                val visited = HashSet<Int>(160)
                stack.addLast(scanRoot)
                visited.add(System.identityHashCode(scanRoot))
                var remainingVisibleBudget = 250

                while (stack.isNotEmpty() && remainingVisibleBudget > 0) {
                    val node = stack.removeLast()
                    val isOwned = node !== scanRoot
                    var retained = false
                    try {
                        val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
                        if (!visible && node !== scanRoot) continue
                        remainingVisibleBudget--

                        val nCls = node.safeClassName()?.toString().orEmpty()
                        if (TamperGuardPolicy.isDevOrDebuggingClassName(nCls)) {
                            devHit = true
                        }
                        if (!nCls.contains("EditText", ignoreCase = true)) {
                            val rawT = node.safeText()
                            val rawD = node.safeDesc()
                            val labelT = normalizeUiLabel(rawT)
                            val lineT = firstLineLabel(rawT)
                            val labelD = normalizeUiLabel(rawD)
                            val lineD = firstLineLabel(rawD)

                            val primary = labelT.ifEmpty { labelD }
                            val primaryLine = lineT.ifEmpty { lineD }

                            for (candidate in listOf(labelT, lineT, labelD, lineD)) {
                                if (candidate.isEmpty()) continue
                                if (isDevOrDebuggingNodeHit(candidate, candidate)) {
                                    devHit = true
                                }
                            }

                            if (primary.isNotEmpty()) {
                                runCatching { node.getBoundsInScreen(tmpRect) }
                                if (tmpRect.top in 0 until headerLimitY && tmpRect.bottom > 0) {
                                    if ("developer options" in primary || "wireless debugging" in primary ||
                                        "developer options" in labelD || "wireless debugging" in labelD
                                    ) {
                                        if (!hasScrollableAncestor(node) ||
                                            primaryLine == "developer options" ||
                                            primaryLine == "wireless debugging"
                                        ) {
                                            devHit = true
                                        }
                                    }
                                }
                                if (usbTitleNode == null && (isUsbDebuggingRowLabel(lineT, labelT) || isUsbDebuggingRowLabel(lineD, labelD))) {
                                    usbTitleNode = node
                                    if (isOwned) retained = true
                                } else if (wifiTitleNode == null && (isWifiDebuggingRowLabel(lineT, labelT) || isWifiDebuggingRowLabel(lineD, labelD))) {
                                    wifiTitleNode = node
                                    if (isOwned) retained = true
                                }
                            }
                        }

                        val cCount = node.safeChildCount()
                        for (i in 0 until cCount) {
                            val child = node.safeGetChild(i) ?: continue
                            val childVis = runCatching { child.isVisibleToUser }.getOrDefault(false)
                            if (!childVis) {
                                recycleNode(child)
                                continue
                            }
                            if (visited.add(System.identityHashCode(child))) {
                                stack.addLast(child)
                            } else {
                                recycleNode(child)
                            }
                        }
                    } finally {
                        if (isOwned && !retained) recycleNode(node)
                    }
                }
                while (stack.isNotEmpty()) {
                    val rem = stack.removeLast()
                    if (rem !== scanRoot) recycleNode(rem)
                }
            }

            if (!devHit) return false

            if (!TamperGuardPolicy.hasWriteSecureSettings(this)) {
                var toggledViaText = false
                val usbCheckedOrOn = usbAdbIsOn() || ev?.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
                val wifiCheckedOrOn = wifiAdbIsOn() || ev?.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
                if (usbCheckedOrOn) {
                    toggledViaText = tryClickCheckedSwitchForRow(root, listOf("USB debugging", "Android debugging"))
                }
                if (wifiCheckedOrOn) {
                    if (tryClickCheckedSwitchForRow(root, listOf("Wireless debugging", "Use wireless debugging", "Wireless ADB"))) {
                        toggledViaText = true
                    }
                }
                if (!toggledViaText) {
                    val nowEl = SystemClock.elapsedRealtime()
                    for ((isUsbNode, titleNode) in listOf(true to usbTitleNode, false to wifiTitleNode)) {
                        if (titleNode == null) continue
                        val titleTxt = normalizeUiLabel(titleNode.safeText()).ifEmpty { normalizeUiLabel(titleNode.safeDesc()) }
                        if ("revoke" in titleTxt || "authorization" in titleTxt || "authorisation" in titleTxt || "pair" in titleTxt) {
                            continue
                        }
                        val lastTs = if (isUsbNode) lastDevUsbToggleElapsedMs else lastDevWifiToggleElapsedMs
                        if (ScopedTamperGuard.shouldThrottleDebuggingSwitchClick(nowEl, lastTs)) continue
                        val rowC = walkUpToRowContainer(titleNode) ?: titleNode
                        val sw = findSwitchInRow(rowC)
                        try {
                            if (sw != null && runCatching { sw.isChecked }.getOrDefault(false)) {
                                if (performSwitchToggleOff(sw, rowC)) {
                                    if (isUsbNode) lastDevUsbToggleElapsedMs = nowEl else lastDevWifiToggleElapsedMs = nowEl
                                }
                            }
                        } finally {
                            recycleNode(sw)
                            if (rowC !== titleNode) recycleNode(rowC)
                        }
                    }
                }
            }

            TamperGuardPolicy.enforceAdbOffViaSecureSettings(this, forceWrite = true)
            return true
        } finally {
            if (usbTitleNode != null && usbTitleNode !in rootsToInspect) recycleNode(usbTitleNode)
            if (wifiTitleNode != null && wifiTitleNode !in rootsToInspect) recycleNode(wifiTitleNode)
            for (wr in ownedWinRoots) recycleNode(wr)
            if (ownsRoot) recycleNode(root)
        }
    }

    private fun findSwitchInNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        val cls = node.className?.toString() ?: ""
        if (node.isCheckable || cls.contains("Switch", ignoreCase = true) || cls.contains("CompoundButton", ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            val s = findSwitchInNode(child)
            if (s != null) return s
            runCatching { child.safeRecycle() }
        }
        return null
    }

    private fun findScrollable(n: AccessibilityNodeInfo?, depth: Int, budget: IntArray): AccessibilityNodeInfo? {
        if (n == null || depth > 16 || budget[0]-- <= 0) return null
        if (n.isScrollable) return n
        for (i in 0 until n.childCount) {
            val child = runCatching { n.getChild(i) }.getOrNull() ?: continue
            val found = findScrollable(child, depth + 1, budget)
            if (found != null) return found
            runCatching { child.safeRecycle() }
        }
        return null
    }

    private fun lockOutOfSettings(message: String = "Device Admin & app settings for Blocker are locked while Protection Mode is active.") {
        val now = System.currentTimeMillis()
        if (now - lastHit < 1000L) return
        lastHit = now
        val root = runCatching { rootInActiveWindow }.getOrNull()
        try {
            val rootPkg = root?.packageName?.toString().orEmpty()
            if (rootPkg.isNotEmpty() && isActualSettingsPkg(rootPkg)) {
                kickFromAppInfo()
                return
            }
            TamperShieldManager.showInstantShield(this)
            if (!DeviceOwnerController.isDeviceOwner(this) && ProtectionStateCache.isProtectionActiveNow(this)) {
                AccessibilityKickCurtain.showAndAutoDismiss(this, AccessibilityKickCurtain.DEFAULT_DURATION_MS)
            }
            runCatching { autoCancelDialog(root) }
            kickToHome()
            if (Build.VERSION.SDK_INT >= 31) {
                performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
            }
            BlockerStore.incr(this, "tamper")
            AccessibilityPenaltyController.recordDiagnostic(
                context = this,
                entry = AccessibilityPenaltyController.TamperDiagnosticEntry(
                    timestamp = System.currentTimeMillis(),
                    packageName = rootPkg.ifEmpty { currentFgPkg.orEmpty() },
                    windowClass = runCatching { root?.className?.toString().orEmpty() }.getOrDefault(""),
                    windowType = -1,
                    eventType = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
                    detectionRule = "LOCK_OUT_OF_SETTINGS",
                    reason = message,
                    strikeBefore = AccessibilityPenaltyController.getWarningCount(this),
                    strikeAfter = AccessibilityPenaltyController.getWarningCount(this),
                    actionTaken = "HOME_KICK_AND_OVERLAY"
                )
            )
            showOverlay(getTamperHeading(), formatTamperCovenantBody(message), 5000, getTamperSubheading(), getUnderstoodButton())
        } finally {
            // cleanup complete
        }
    }

    // ---------- Granular focus interception (Reels / Shorts / Search) ----------

    private fun checkGranularInterception(pkg: String, ev: AccessibilityEvent): Boolean {
        val isClickOrState = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            ev.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED ||
            ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val now = System.currentTimeMillis()

        if (now - (lastGranularHit[pkg] ?: 0L) < 700L) return true

        if (!isClickOrState && now - (lastGranularEventTime[pkg] ?: 0L) < 100L) {
            return false
        }
        lastGranularEventTime[pkg] = now

        val root = runCatching { rootInActiveWindow }.getOrNull() ?: ev.source ?: return false
        try {
            if (root.packageName?.toString() != pkg && !root.packageName?.toString().orEmpty().contains("facebook")) {
                if (!pkg.contains("facebook")) return false
            }

            val evCls = ev.className?.toString().orEmpty().lowercase()
            val rootCls = root.className?.toString().orEmpty().lowercase()

            val snapshot = com.blocker.data.RuleSnapshotHolder.snapshot
            when (pkg) {
                "com.google.android.youtube" -> {
                    if (!snapshot.blockYoutubeShorts) return false
                    val isShortsTab = isTabSelectedById(root, "com.google.android.youtube:id/pivot_shorts") ||
                        scanSelectedTab(root, listOf("shorts"))
                    val isShortsPlayer = hasAnyNodeId(root, YT_SHORTS_PLAYER_IDS) ||
                        evCls.contains("reelwatch") || rootCls.contains("reelwatch")
                    if (isShortsTab || isShortsPlayer) {
                        exitSubFeature(pkg, "YouTube Shorts")
                        return true
                    }
                }
                "com.instagram.android", "com.instagram.lite" -> {
                    if (ShortFormDetector.checkInstagram(this, root, ev, pkg, snapshot)) {
                        return true
                    }
                }
                "com.facebook.katana", "com.facebook.lite" -> {
                    if (!snapshot.blockFacebookReels) {
                        FacebookReelsDetector.pendingFacebookPlayerCheckUntilMs = 0L
                        FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
                        FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
                        return false
                    }

                    val dm = resources.displayMetrics
                    val sW = dm.widthPixels.coerceAtLeast(1)
                    val sH = dm.heightPixels.coerceAtLeast(1)
                    val verdict = FacebookReelsDetector.evaluateFacebook(root, ev, sW, sH, snapshot)
                    if (verdict.action != FacebookReelsDetector.FacebookBlockAction.NONE) {
                        handleFacebookBlock(pkg, verdict)
                        return true
                    }
                    return false
                }
            }
            return false
        } finally {
            runCatching { root.safeRecycle() }
        }
    }

    // ---------- Instagram Search Keyword Interception (Skips DM Threads) ----------

    private fun checkInstagramKeywordSearch(pkg: String, ev: AccessibilityEvent?): Boolean {
        if (pkg != "com.instagram.android" && pkg != "com.instagram.lite") return false
        val nowElapsed = SystemClock.elapsedRealtime()
        if (nowElapsed - lastInstaKeywordHitElapsedMs < 650L) return true

        val evType = ev?.eventType ?: 0
        if (evType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) {
            if (nowElapsed - lastInstaKeywordScanElapsedMs < 100L) return false
            lastInstaKeywordScanElapsedMs = nowElapsed
        }

        // Fast-path for keystrokes & search suggestion clicks using ev.source / ev.text
        if (evType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED || evType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val src = runCatching { ev?.source }.getOrNull()
            try {
                if (src != null && isInstagramDmComposerNodeOrAncestor(src)) {
                    return false
                }
                val root = runCatching { rootInActiveWindow }.getOrNull()
                try {
                    if (root != null && isInstagramDmThread(root)) {
                        return false
                    }
                    val isSearchSrc = (src != null && isInstagramSearchEditTextOrAncestor(src)) ||
                        (root != null && isInstagramSearchContext(root))
                    if (isSearchSrc) {
                        val candidate = buildString {
                            ev?.text?.forEach { t -> if (!t.isNullOrBlank()) append(t).append(' ') }
                            if (evType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                                ev?.contentDescription?.let { if (it.isNotBlank()) append(it).append(' ') }
                                src?.contentDescription?.let { if (it.isNotBlank()) append(it).append(' ') }
                            }
                            src?.text?.let { if (it.isNotBlank()) append(it).append(' ') }
                        }.trim()
                        val hitKw = matchInstagramSearchKeyword(candidate)
                        if (hitKw != null) {
                            triggerInstagramSearchKeywordBlock(pkg, hitKw, src)
                            return true
                        }
                    }
                } finally {
                    root?.safeRecycle()
                }
            } finally {
                src?.safeRecycle()
            }
            if (evType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                return false
            }
        }

        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return false
        if (root.packageName?.toString() != pkg) {
            root.safeRecycle()
            return false
        }
        var activeSearchEdit: AccessibilityNodeInfo? = null
        try {
            if (isInstagramDmThread(root)) return false

            var hasExploreGrid = false
            var hasFocusedOrFilledSearch = false
            var hasSearchResultsChrome = false
            val suggestionTexts = StringBuilder(512)

            val queue = java.util.ArrayDeque<AccessibilityNodeInfo>(96)
            queue.add(root)
            var budget = 240
            try {
                while (queue.isNotEmpty() && budget-- > 0) {
                    val node = queue.removeFirst()
                    val isRoot = (node === root)
                    var retained = false
                    try {
                        val visible = runCatching { node.isVisibleToUser }.getOrDefault(true)
                        if (!visible && !isRoot) continue

                        if (isInstagramDmComposerNode(node)) {
                            return false
                        }

                        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
                        if ("explore_grid" in viewId || "media_grid" in viewId) {
                            hasExploreGrid = true
                        }

                        val isEdit = runCatching { node.isEditable }.getOrDefault(false) ||
                            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
                        if (isEdit && isInstagramSearchEditText(node)) {
                            val txt = node.text?.toString().orEmpty()
                            if (txt.isNotBlank()) {
                                matchInstagramSearchKeyword(txt)?.let { hitKw ->
                                    triggerInstagramSearchKeywordBlock(pkg, hitKw, node)
                                    return true
                                }
                                hasFocusedOrFilledSearch = true
                            }
                            if (node.isFocused) {
                                hasFocusedOrFilledSearch = true
                            }
                            if (activeSearchEdit == null) {
                                activeSearchEdit = node
                                retained = true
                            }
                        } else if (!isEdit) {
                            val t = node.text?.toString().orEmpty()
                            val cd = node.contentDescription?.toString().orEmpty()
                            val tl = t.trim().lowercase()
                            if (tl == "recent" || tl == "recent searches" || tl == "see all results" ||
                                tl == "for you" || tl == "accounts" || tl == "audio" ||
                                tl == "tags" || tl == "places" || "search_row" in viewId ||
                                "search_result" in viewId || "keyword" in viewId
                            ) {
                                hasSearchResultsChrome = true
                            }
                            if (t.isNotBlank() && t.length <= 140 && suggestionTexts.length < 3072) {
                                suggestionTexts.append(t).append(' ')
                            }
                            if (cd.isNotBlank() && cd.length <= 140 && suggestionTexts.length < 3072) {
                                suggestionTexts.append(cd).append(' ')
                            }
                        }

                        val count = node.safeChildCount()
                        for (i in 0 until count) {
                            if (budget - queue.size <= 0) break
                            val c = node.safeGetChild(i) ?: continue
                            queue.add(c)
                        }
                    } finally {
                        if (!isRoot && !retained) node.safeRecycle()
                    }
                }
            } finally {
                while (queue.isNotEmpty()) {
                    val rem = queue.removeFirst()
                    if (rem !== root) rem.safeRecycle()
                }
            }

            // Inspect suggestion/result rows whenever user is actively searching or viewing search results
            val isTypingOrViewingSearchResults = hasFocusedOrFilledSearch || hasSearchResultsChrome ||
                (activeSearchEdit != null && !hasExploreGrid)
            if (isTypingOrViewingSearchResults && suggestionTexts.isNotEmpty()) {
                matchInstagramSearchKeyword(suggestionTexts.toString())?.let { hitKw ->
                    triggerInstagramSearchKeywordBlock(pkg, hitKw, activeSearchEdit)
                    return true
                }
            }
            return false
        } finally {
            activeSearchEdit?.let { if (it !== root) it.safeRecycle() }
            root.safeRecycle()
        }
    }

    private fun isInstagramDmComposerNode(node: AccessibilityNodeInfo): Boolean {
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        if ("row_thread_composer" in viewId || "thread_composer" in viewId ||
            "direct_thread" in viewId || "message_composer" in viewId ||
            "direct_inbox" in viewId || "message_list" in viewId
        ) {
            return true
        }
        val isEdit = runCatching { node.isEditable }.getOrDefault(false) ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
        if (!isEdit) return false

        val hint = if (Build.VERSION.SDK_INT >= 26) runCatching { node.hintText?.toString() }.getOrNull().orEmpty().lowercase() else ""
        val cd = node.contentDescription?.toString()?.lowercase().orEmpty()
        val combined = "$hint $cd"
        if ("search" in combined || "meta ai" in combined) return false
        return "message..." in combined || "send message" in combined ||
            "type a message" in combined || "reply" in combined ||
            (combined.contains("message") && "search" !in viewId)
    }

    private inline fun matchesNodeOrAncestor(
        node: AccessibilityNodeInfo,
        maxDepth: Int = 5,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth++ < maxDepth) {
            val current = cur
            if (predicate(current)) {
                if (current !== node) current.safeRecycle()
                return true
            }
            val nextParent = runCatching { current.parent }.getOrNull()
            if (current !== node) current.safeRecycle()
            cur = nextParent
        }
        if (cur != null && cur !== node) cur.safeRecycle()
        return false
    }

    private fun isInstagramDmComposerNodeOrAncestor(node: AccessibilityNodeInfo): Boolean =
        matchesNodeOrAncestor(node) { isInstagramDmComposerNode(it) }

    private fun isInstagramDmThread(root: AccessibilityNodeInfo): Boolean {
        if (hasAnyNodeId(root, INSTA_DM_THREAD_IDS)) return true
        val cls = root.className?.toString()?.lowercase().orEmpty()
        if ("directthread" in cls || "inbox" in cls) return true
        return false
    }

    private fun isInstagramSearchEditText(node: AccessibilityNodeInfo): Boolean {
        if (isInstagramDmComposerNode(node)) return false
        val viewId = node.viewIdResourceName?.lowercase().orEmpty()
        if (viewId in INSTA_SEARCH_INPUT_IDS ||
            "action_bar_search" in viewId ||
            "search_edit_text" in viewId ||
            "search_bar" in viewId ||
            "search" in viewId
        ) {
            return true
        }
        val isEdit = runCatching { node.isEditable }.getOrDefault(false) ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
        if (!isEdit) return false
        val hint = if (Build.VERSION.SDK_INT >= 26) runCatching { node.hintText?.toString() }.getOrNull().orEmpty().lowercase() else ""
        val cd = node.contentDescription?.toString()?.lowercase().orEmpty()
        return "search" in hint || "ask meta ai" in hint || "search" in cd || "ask meta ai" in cd
    }

    private fun isInstagramSearchEditTextOrAncestor(node: AccessibilityNodeInfo): Boolean =
        matchesNodeOrAncestor(node) { cur ->
            val viewId = cur.viewIdResourceName?.lowercase().orEmpty()
            isInstagramSearchEditText(cur) || "search_row" in viewId || "search_result" in viewId || "typeahead" in viewId
        }

    private fun isInstagramSearchContext(root: AccessibilityNodeInfo): Boolean {
        for (id in INSTA_SEARCH_INPUT_IDS) {
            val list = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull()
            if (!list.isNullOrEmpty()) {
                for (n in list) n.safeRecycle()
                return true
            }
        }
        return isTabSelectedById(root, "com.instagram.android:id/search_tab") ||
            isTabSelectedById(root, "com.instagram.lite:id/search_tab")
    }

    private fun matchInstagramSearchKeyword(rawText: String): String? {
        if (rawText.isBlank()) return null
        com.blocker.data.EncryptedBlocklistLoader.ensureLoadedBlocking(this)
        val norm = rawText.trim().lowercase(java.util.Locale.ROOT)
        nativeMatchTextForSearch(rawText)?.let { kw ->
            if (!isMatchShieldedByWhitelist(norm, kw)) return kw
        }
        return com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInText(
            textLower = norm,
            customKeywords = keywords,
            whitelist = whitelist
        )
    }

    private fun hasActiveBlockedInstagramSearch(root: AccessibilityNodeInfo): Boolean {
        if (isInstagramDmThread(root)) return false
        for (id in INSTA_SEARCH_INPUT_IDS) {
            val list = runCatching { root.findAccessibilityNodeInfosByViewId(id) }.getOrNull()
            if (!list.isNullOrEmpty()) {
                var matched = false
                for (n in list) {
                    if (runCatching { n.isVisibleToUser }.getOrDefault(true)) {
                        val txt = n.text?.toString().orEmpty()
                        if (txt.isNotBlank() && matchInstagramSearchKeyword(txt) != null) {
                            matched = true
                        }
                    }
                    n.safeRecycle()
                }
                if (matched) return true
            }
        }
        return false
    }

    private fun triggerInstagramSearchKeywordBlock(
        pkg: String,
        matchedKeyword: String,
        searchNode: AccessibilityNodeInfo?
    ) {
        lastInstaKeywordHitElapsedMs = SystemClock.elapsedRealtime()
        quietUntil[pkg] = System.currentTimeMillis() + 650L
        BlockerStore.incr(this, "keywords")

        if (searchNode != null && runCatching { searchNode.isEditable }.getOrDefault(false) &&
            !isInstagramDmComposerNode(searchNode)
        ) {
            runCatching {
                val args = android.os.Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                searchNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
        }

        performGlobalAction(GLOBAL_ACTION_BACK)
        val reason = BlockReason(BlockCategory.KEYWORD, matchedKeyword)
        BlockedFullPageOverlay.show(
            service = this,
            heading = if (isBangla()) "অ্যাক্সেস ব্লক করা হয়েছে" else "Access Blocked",
            subtitle = if (isBangla()) "নিষিদ্ধ কীওয়ার্ড অনুসন্ধান ব্লক করা হয়েছে" else "Restricted keyword search blocked.",
            subheading = getProtectionActiveSubheading(),
            blockReason = reason,
            isWarningAccent = true,
            isLockIcon = false,
            foregroundPackage = pkg
        )

        main.postDelayed({
            val r = runCatching { rootInActiveWindow }.getOrNull() ?: return@postDelayed
            try {
                if (r.packageName?.toString() == pkg && hasActiveBlockedInstagramSearch(r)) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            } finally {
                r.safeRecycle()
            }
        }, 250L)
    }

    private fun isTabSelectedById(root: AccessibilityNodeInfo, tabId: String): Boolean {
        val list = root.findAccessibilityNodeInfosByViewId(tabId)
        if (list.isNullOrEmpty()) return false
        var selected = false
        for (node in list) {
            val cd = node.contentDescription?.toString()?.lowercase()
            val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) node.stateDescription?.toString()?.lowercase() else null
            if (node.isSelected ||
                cd?.contains("selected") == true ||
                cd?.contains("active") == true ||
                stateDesc?.contains("selected") == true ||
                stateDesc?.contains("active") == true) {
                selected = true
            }
            node.safeRecycle()
        }
        return selected
    }

    private fun isSearchInputFocused(root: AccessibilityNodeInfo, ids: List<String>): Boolean {
        for (id in ids) {
            val list = root.findAccessibilityNodeInfosByViewId(id)
            if (!list.isNullOrEmpty()) {
                var active = false
                for (n in list) {
                    if (n.isFocused || n.text?.isNotEmpty() == true) active = true
                    n.safeRecycle()
                }
                if (active) return true
            }
        }
        return false
    }

    private fun clickNodeOrParent(node: AccessibilityNodeInfo?): Boolean {
        var cur = node
        var count = 0
        while (cur != null && count++ < 6) {
            if (cur.isClickable) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            val p = cur.parent
            if (cur !== node) cur.safeRecycle()
            cur = p
        }
        cur?.safeRecycle()
        return false
    }

    private fun exitSubFeature(pkg: String, featureName: String) {
        if (pkg == "com.facebook.katana" || pkg == "com.facebook.lite") {
            handleFacebookVideoOrReelBlock(pkg)
            return
        }

        val now = System.currentTimeMillis()
        lastGranularHit[pkg] = now
        // 1. Immediately send Back action
        performGlobalAction(GLOBAL_ACTION_BACK)
        BlockedFullPageOverlay.show(
            service = this,
            heading = if (isBangla()) "অ্যাক্সেস ব্লক করা হয়েছে" else "Access Blocked",
            subtitle = if (isBangla()) "$featureName ব্লক করা হয়েছে" else "$featureName is blocked.",
            subheading = getProtectionActiveSubheading(),
            blockReason = BlockReason(BlockCategory.SHORT_FORM_VIDEO, featureName),
            isWarningAccent = true,
            isLockIcon = false,
            foregroundPackage = pkg
        )

        // 2. Return user safely to the app's Home feed / tab without kicking off the app
        main.postDelayed({
            val r = runCatching { rootInActiveWindow }.getOrNull() ?: return@postDelayed
            try {
                when (pkg) {
                    "com.facebook.katana", "com.facebook.lite" -> {
                        val homeTab = findHomeTabNode(r)
                        if (homeTab != null) {
                            clickNodeOrParent(homeTab)
                            homeTab.safeRecycle()
                        }
                    }
                    "com.instagram.android", "com.instagram.lite" -> {
                        val homeTab = findInstaHomeTabNode(r)
                        if (homeTab != null) {
                            clickNodeOrParent(homeTab)
                            homeTab.safeRecycle()
                        }
                    }
                    "com.google.android.youtube" -> {
                        val homeTab = findYtHomeTabNode(r)
                        if (homeTab != null) {
                            clickNodeOrParent(homeTab)
                            homeTab.safeRecycle()
                        }
                    }
                }
            } finally {
                runCatching { r.safeRecycle() }
            }
        }, 50L)

        // 3. Stage 1 retry at 110ms: if still in sub-feature, press Back again
        main.postDelayed({
            if (currentFgPkg == pkg) {
                val r = runCatching { rootInActiveWindow }.getOrNull()
                if (r != null) {
                    try {
                        val snapshot = com.blocker.data.RuleSnapshotHolder.snapshot
                        val stillInSubFeature = when (pkg) {
                            "com.facebook.katana", "com.facebook.lite" -> {
                                snapshot.blockFacebookReels && isDedicatedFullScreenReelsOrVideoViewer(r, null)
                            }
                            "com.google.android.youtube" -> {
                                snapshot.blockYoutubeShorts && (hasAnyNodeId(r, YT_SHORTS_PLAYER_IDS) || isTabSelectedById(r, "com.google.android.youtube:id/pivot_shorts"))
                            }
                            "com.instagram.android", "com.instagram.lite" -> {
                                snapshot.blockInstagramReels && isInstagramDedicatedReelsViewer(r, "", "")
                            }
                            else -> false
                        }
                        if (stillInSubFeature) {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                        }
                    } finally {
                        runCatching { r.safeRecycle() }
                    }
                }
            }
        }, 110L)

        // 4. Stage 2 retry at 200ms: if STILL in Reels/Shorts/Explore, press Back again and click home tab
        main.postDelayed({
            if (currentFgPkg == pkg) {
                val r = runCatching { rootInActiveWindow }.getOrNull()
                if (r != null) {
                    try {
                        val snapshot = com.blocker.data.RuleSnapshotHolder.snapshot
                        val stillInSubFeature = when (pkg) {
                            "com.facebook.katana", "com.facebook.lite" -> {
                                snapshot.blockFacebookReels && isDedicatedFullScreenReelsOrVideoViewer(r, null)
                            }
                            "com.google.android.youtube" -> {
                                snapshot.blockYoutubeShorts && (hasAnyNodeId(r, YT_SHORTS_PLAYER_IDS) || isTabSelectedById(r, "com.google.android.youtube:id/pivot_shorts"))
                            }
                            "com.instagram.android", "com.instagram.lite" -> {
                                snapshot.blockInstagramReels && isInstagramDedicatedReelsViewer(r, "", "")
                            }
                            else -> false
                        }
                        if (stillInSubFeature) {
                            performGlobalAction(GLOBAL_ACTION_BACK)
                            when (pkg) {
                                "com.facebook.katana", "com.facebook.lite" -> {
                                    val homeTab = findHomeTabNode(r)
                                    homeTab?.let { clickNodeOrParent(it); it.safeRecycle() }
                                }
                                "com.instagram.android", "com.instagram.lite" -> {
                                    val homeTab = findInstaHomeTabNode(r)
                                    homeTab?.let { clickNodeOrParent(it); it.safeRecycle() }
                                }
                                "com.google.android.youtube" -> {
                                    val homeTab = findYtHomeTabNode(r)
                                    homeTab?.let { clickNodeOrParent(it); it.safeRecycle() }
                                }
                            }
                        }
                    } finally {
                        runCatching { r.safeRecycle() }
                    }
                }
            }
        }, 200L)
    }

    private fun findInstaHomeTabNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val ids = listOf(
            "com.instagram.android:id/feed_tab",
            "com.instagram.lite:id/feed_tab",
            "com.instagram.android:id/tab_home",
            "com.instagram.lite:id/tab_home",
            "com.instagram.android:id/action_bar_home"
        )
        for (id in ids) {
            val list = root.findAccessibilityNodeInfosByViewId(id)
            if (!list.isNullOrEmpty()) {
                val node = list[0]
                for (i in 1 until list.size) list[i].safeRecycle()
                return node
            }
        }
        return findNodeMatchingText(root, listOf("home, tab", "home tab", "home", "feed", "feeds", "হোম"))
    }

    private fun isInstagramStory(root: AccessibilityNodeInfo): Boolean {
        if (hasAnyNodeId(root, INSTA_STORY_IDS)) return true
        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(100))
        val t = sb.toString().lowercase()
        return "pause story" in t || "next story" in t ||
               "send message" in t || "reply to" in t || "send a message" in t
    }

    private fun isInstagramHomeFeedChromeVisible(root: AccessibilityNodeInfo): Boolean {
        val dm = resources.displayMetrics
        return ShortFormDetector.isInstagramHomeFeedVisible(
            root = root,
            screenWidth = dm.widthPixels.coerceAtLeast(1),
            screenHeight = dm.heightPixels.coerceAtLeast(1)
        )
    }

    private fun isInstagramDedicatedReelsViewer(root: AccessibilityNodeInfo, evCls: String, rootCls: String): Boolean {
        val dm = resources.displayMetrics
        return ShortFormDetector.isInstagramDedicatedReelsViewer(
            root = root,
            screenWidth = dm.widthPixels.coerceAtLeast(1),
            screenHeight = dm.heightPixels.coerceAtLeast(1),
            evCls = evCls,
            rootCls = rootCls
        )
    }

    private fun findYtHomeTabNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val ids = listOf(
            "com.google.android.youtube:id/pivot_home",
            "com.google.android.youtube:id/tab_home"
        )
        for (id in ids) {
            val list = root.findAccessibilityNodeInfosByViewId(id)
            if (!list.isNullOrEmpty()) {
                val node = list[0]
                for (i in 1 until list.size) list[i].safeRecycle()
                return node
            }
        }
        return findNodeMatchingText(root, listOf("home, tab", "home tab", "home", "হোম"))
    }

    private fun findHomeTabNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val ids = listOf(
            "com.facebook.katana:id/home_tab",
            "com.facebook.katana:id/tab_home",
            "com.facebook.katana:id/feed_tab",
            "com.facebook.lite:id/home_tab"
        )
        for (id in ids) {
            val list = root.findAccessibilityNodeInfosByViewId(id)
            if (!list.isNullOrEmpty()) {
                val node = list[0]
                for (i in 1 until list.size) list[i].safeRecycle()
                return node
            }
        }
        return findNodeMatchingText(root, listOf("home, tab", "home tab", "news feed", "home", "feeds", "হোম"))
    }

    private fun isFacebookStory(root: AccessibilityNodeInfo, ev: AccessibilityEvent?): Boolean {
        val evCls = ev?.className?.toString().orEmpty().lowercase()
        val rootCls = root.className?.toString().orEmpty().lowercase()

        // Absolute blacklist: If it's a Reels / Shorts activity or view, IT IS NEVER A STORY
        if (evCls.contains("fbshorts") || rootCls.contains("fbshorts") ||
            evCls.contains("reelsviewer") || rootCls.contains("reelsviewer") ||
            evCls.contains("reelwatch") || rootCls.contains("reelwatch") ||
            evCls.contains("warion") || rootCls.contains("warion") ||
            evCls.contains("channelfeed") || rootCls.contains("channelfeed") ||
            hasAnyNodeId(root, FB_VIDEO_REELS_PLAYER_IDS)) {
            return false
        }

        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(1500))
        val t = sb.toString().lowercase()

        // If screen has clear Reels / Video text, NEVER whitelist as a story
        if ("original audio" in t || "original sound" in t || "remix" in t ||
            "reels audio" in t || "use template" in t || "watch more reels" in t ||
            "fbshorts" in t || "fb shorts" in t || "swipe up" in t ||
            ("reels" in t && ("audio" in t || "remix" in t || "sound" in t || "music" in t))) {
            return false
        }

        if (evCls.contains("story") || evCls.contains("stories") ||
            rootCls.contains("story") || rootCls.contains("stories")) {
            return true
        }

        if (hasAnyNodeId(root, FB_STORY_IDS)) {
            return true
        }

        if ("reply to " in t || "send message to " in t || "stories tray" in t ||
            "story tray" in t || "view story" in t || "seen story" in t || "unseen story" in t ||
            "story by " in t || "'s story" in t || "স্টোরিজ" in t) {
            return true
        }

        return false
    }

    private fun isFacebookStoryClick(ev: AccessibilityEvent, src: AccessibilityNodeInfo?): Boolean {
        val evCd = ev.contentDescription?.toString()?.lowercase().orEmpty()
        val evText = ev.text.joinToString(" ").lowercase()
        val evCls = ev.className?.toString()?.lowercase().orEmpty()
        val srcCd = src?.contentDescription?.toString()?.lowercase().orEmpty()
        val srcText = src?.text?.toString()?.lowercase().orEmpty()
        val srcId = src?.viewIdResourceName?.toString()?.lowercase().orEmpty()
        val srcCls = src?.className?.toString()?.lowercase().orEmpty()

        fun isStoryStr(s: String): Boolean {
            if (s.isEmpty()) return false
            return s.contains("story") || s.contains("stories") || s.contains("স্টোরি") ||
                   s.contains("reply to") || s.contains("send message") || s.contains("your story")
        }

        if (isStoryStr(evCd) || isStoryStr(evText) || isStoryStr(srcCd) || isStoryStr(srcText) ||
            isStoryStr(srcId) || evCls.contains("story") || srcCls.contains("story")) {
            return true
        }

        if (src != null) {
            for (i in 0 until src.childCount) {
                val c = src.getChild(i) ?: continue
                val ct = c.text?.toString()?.lowercase().orEmpty()
                val ccd = c.contentDescription?.toString()?.lowercase().orEmpty()
                val cid = c.viewIdResourceName?.toString()?.lowercase().orEmpty()
                val isStory = isStoryStr(ct) || isStoryStr(ccd) || isStoryStr(cid)
                c.safeRecycle()
                if (isStory) return true
            }
        }
        return false
    }

    private fun isFacebookVideoOrReelClick(ev: AccessibilityEvent): Boolean {
        val snapshot = com.blocker.data.RuleSnapshotHolder.snapshot
        if (!snapshot.blockFacebookReels) {
            FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
            FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
            return false
        }
        if (ev.eventType != AccessibilityEvent.TYPE_VIEW_CLICKED) {
            return false
        }

        val dm = resources.displayMetrics
        val sW = dm.widthPixels.coerceAtLeast(1)
        val sH = dm.heightPixels.coerceAtLeast(1)
        return FacebookReelsDetector.isFacebookVideoOrReelClick(ev, sW, sH, snapshot)
    }

    private fun isFacebookHomeTabSelected(root: AccessibilityNodeInfo): Boolean {
        val homeTabIds = listOf(
            "com.facebook.katana:id/home_tab",
            "com.facebook.katana:id/tab_home",
            "com.facebook.katana:id/feed_tab",
            "com.facebook.lite:id/home_tab"
        )
        for (id in homeTabIds) {
            if (isTabSelectedById(root, id)) return true
        }
        return scanSelectedTab(root, listOf("home, tab", "home tab", "news feed", "feeds", "হোম", "home"))
    }

    private fun isFacebookReelsOrVideoTabSelected(root: AccessibilityNodeInfo): Boolean {
        // If the Home tab is selected, we are definitely NOT on the Reels or Video tab
        if (isFacebookHomeTabSelected(root)) return false

        for (id in FB_REELS_AND_VIDEO_TAB_IDS) {
            if (isTabSelectedById(root, id)) return true
        }
        return scanSelectedTab(root, listOf(
            "reels, tab", "reels tab", "tab reels", "facebook reels",
            "video, tab", "video tab", "tab video", "watch, tab", "watch tab", "tab watch",
            "shorts, tab", "shorts tab", "রিলস", "ভিডিও", "ওয়াচ"
        ))
    }

    private fun isNormalFacebookFeedScreen(root: AccessibilityNodeInfo?): Boolean {
        if (root == null) return false

        // If Reels or Video tab is explicitly selected, this is definitely NOT the normal feed
        if (isFacebookReelsOrVideoTabSelected(root)) return false

        // Check if Home tab is selected
        if (isFacebookHomeTabSelected(root)) return true

        // Check common Facebook Newsfeed container IDs
        val feedIds = listOf(
            "com.facebook.katana:id/feed_composer",
            "com.facebook.katana:id/composer_entry_point",
            "com.facebook.katana:id/feed_recycler_view",
            "com.facebook.katana:id/newsfeed_fragment",
            "com.facebook.katana:id/primary_feed",
            "com.facebook.katana:id/feed_list",
            "com.facebook.katana:id/stories_tray",
            "com.facebook.katana:id/stories_carousel",
            "com.facebook.katana:id/story_tray",
            "com.facebook.katana:id/stories_tray_container",
            "com.facebook.katana:id/search_button",
            "com.facebook.katana:id/search_edit_text",
            "com.facebook.katana:id/messages_jewel",
            "com.facebook.katana:id/jewel_inbox",
            "com.facebook.lite:id/feed_list",
            "com.facebook.lite:id/composer"
        )
        if (hasAnyNodeId(root, feedIds)) return true

        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val rect = Rect()

        var hasTopBarChrome = false
        var hasComposerOrFeedText = false

        fun scanFeedChrome(node: AccessibilityNodeInfo?, depth: Int, budget: IntArray) {
            if (node == null || depth > 20 || budget[0]-- <= 0) return
            val text = node.text?.toString()?.lowercase().orEmpty()
            val cd = node.contentDescription?.toString()?.lowercase().orEmpty()

            // 1. Top bar chrome: Facebook logo, Search, Messenger in top 18% of screen
            node.getBoundsInScreen(rect)
            if (rect.top < screenH * 0.18f && rect.bottom < screenH * 0.24f) {
                if (text == "facebook" || cd == "facebook" ||
                    text.contains("search") || cd.contains("search") ||
                    text.contains("messages") || cd.contains("messages") ||
                    text.contains("chats") || cd.contains("messenger")) {
                    hasTopBarChrome = true
                }
            }

            // 2. Composer / Feed text
            if (text.contains("what's on your mind") || cd.contains("what's on your mind") ||
                text.contains("কী ভাবছেন") || cd.contains("কী ভাবছেন") ||
                text.contains("create a post") || text.contains("stories") || cd.contains("stories") ||
                text.contains("স্টোরিজ") || cd.contains("স্টোরিজ") ||
                text.contains("write something") || text.contains("write something here") ||
                text.contains("news feed") || text.contains("feeds")) {
                hasComposerOrFeedText = true
            }

            for (i in 0 until node.childCount) {
                if (hasTopBarChrome && hasComposerOrFeedText) break
                val child = node.getChild(i) ?: continue
                scanFeedChrome(child, depth + 1, budget)
                child.safeRecycle()
            }
        }

        scanFeedChrome(root, 0, intArrayOf(180))
        return hasTopBarChrome || hasComposerOrFeedText
    }

    private fun isFacebookHomeFeed(root: AccessibilityNodeInfo): Boolean {
        return isNormalFacebookFeedScreen(root)
    }

    private fun isFacebookLithoReelsRail(root: AccessibilityNodeInfo): Boolean {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.coerceAtLeast(1)
        val screenH = dm.heightPixels.coerceAtLeast(1)

        val rect = Rect()
        var likeX = -1; var likeY = -1
        var commentX = -1; var commentY = -1
        var shareX = -1; var shareY = -1

        fun scan(node: AccessibilityNodeInfo?, depth: Int, budget: IntArray) {
            if (node == null || depth > 20 || budget[0]-- <= 0) return
            val cd = node.contentDescription?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()

            val isLike = cd.startsWith("like") || cd.startsWith("react") || text == "like" || cd == "like button"
            val isComment = cd.startsWith("comment") || text == "comment" || cd == "comment button"
            val isShare = cd.startsWith("share") || cd.startsWith("send") || text == "share" || cd == "share button"

            if (isLike || isComment || isShare) {
                node.getBoundsInScreen(rect)
                val cx = rect.centerX()
                val cy = rect.centerY()
                // Must be on the far right edge (x >= 80% of screen width)
                if (cx >= 0.80 * screenW) {
                    if (isLike && likeY == -1) { likeX = cx; likeY = cy }
                    if (isComment && commentY == -1) { commentX = cx; commentY = cy }
                    if (isShare && shareY == -1) { shareX = cx; shareY = cy }
                }
            }

            for (i in 0 until node.childCount) {
                if (likeY != -1 && commentY != -1 && shareY != -1) break
                val child = node.getChild(i) ?: continue
                scan(child, depth + 1, budget)
                child.safeRecycle()
            }
        }

        scan(root, 0, intArrayOf(180))

        if (likeY != -1 && commentY != -1 && shareY != -1) {
            val minX = minOf(likeX, commentX, shareX)
            val maxX = maxOf(likeX, commentX, shareX)
            val colAligned = (maxX - minX) <= (0.08 * screenW)
            val verticalStacked = (likeY < commentY) && (commentY < shareY)
            val spaced = (commentY - likeY >= 0.04 * screenH) && (shareY - commentY >= 0.04 * screenH)
            if (colAligned && verticalStacked && spaced) {
                return true
            }
        }
        return false
    }

    private fun isFacebookPlayerControls(root: AccessibilityNodeInfo): Boolean {
        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val rect = Rect()

        var hasTopReelsOrWatchTitle = false
        var hasSeekBarOrTransport = false

        fun scan(node: AccessibilityNodeInfo?, depth: Int, budget: IntArray) {
            if (node == null || depth > 20 || budget[0]-- <= 0) return
            val cd = node.contentDescription?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.toString()?.lowercase().orEmpty()

            if (cd.contains("seek bar") || cd.contains("pause video") || cd.contains("play video") ||
                cd.contains("rewind 10") || cd.contains("fast forward 10") ||
                id.contains("seekbar") || id.contains("video_playback") || id.contains("inline_player")) {
                hasSeekBarOrTransport = true
            }

            if (text == "reels" || text == "watch" || cd == "reels" || cd == "watch") {
                node.getBoundsInScreen(rect)
                if (rect.top < 0.16 * screenH) {
                    hasTopReelsOrWatchTitle = true
                }
            }

            for (i in 0 until node.childCount) {
                if (hasSeekBarOrTransport || hasTopReelsOrWatchTitle) break
                val child = node.getChild(i) ?: continue
                scan(child, depth + 1, budget)
            }
        }

        scan(root, 0, intArrayOf(150))
        return hasTopReelsOrWatchTitle || hasSeekBarOrTransport
    }

    private fun isDedicatedFullScreenReelsOrVideoViewer(root: AccessibilityNodeInfo, ev: AccessibilityEvent?): Boolean {
        // Feed chrome MUST NOT be visible
        if (isNormalFacebookFeedScreen(root)) return false

        // 1. Dedicated player Activity class
        val evCls = ev?.className?.toString().orEmpty().lowercase()
        val rootCls = root.className?.toString().orEmpty().lowercase()
        val isPlayerActivity =
            evCls.contains("fbshorts") || rootCls.contains("fbshorts") ||
            evCls.contains("reelviewer") || rootCls.contains("reelviewer") ||
            evCls.contains("tahoeactivity") || rootCls.contains("tahoeactivity") ||
            evCls.contains("videohome") || rootCls.contains("videohome") ||
            evCls.contains("fullscreenvideo") || rootCls.contains("fullscreenvideo") ||
            evCls.contains("inspirationviewer") || rootCls.contains("inspirationviewer") ||
            evCls.contains("clipsviewer") || rootCls.contains("clipsviewer") ||
            evCls.contains("watchandmore") || rootCls.contains("watchandmore") ||
            evCls.contains("videoplayer") || rootCls.contains("videoplayer")
        if (isPlayerActivity) return true

        // 2. Dedicated Reels or Video Tab selected
        if (isFacebookReelsOrVideoTabSelected(root)) return true

        // 3. Full-screen surface fills >= 80% screen height with Reels overlay elements
        val dm = resources.displayMetrics
        val screenH = dm.heightPixels.coerceAtLeast(1)
        val rect = Rect()

        var hasFullScreenPlayerSurface = false
        val fullScreenPlayerIds = listOf(
            "com.facebook.katana:id/fb_shorts_viewer_container",
            "com.facebook.katana:id/fb_shorts_viewer_view_pager",
            "com.facebook.katana:id/fb_shorts_unified_viewer",
            "com.facebook.katana:id/fb_shorts_viewer_fragment",
            "com.facebook.katana:id/reels_viewer_root",
            "com.facebook.katana:id/watch_and_go_reels_container",
            "com.facebook.katana:id/warion_root_container",
            "com.facebook.katana:id/warion_container",
            "com.facebook.katana:id/warion_video_view",
            "com.facebook.katana:id/fullscreen_video",
            "com.facebook.katana:id/fullscreen_video_player",
            "com.facebook.katana:id/video_fullscreen_player",
            "com.facebook.katana:id/unified_video_viewer",
            "com.facebook.lite:id/reels_screen",
            "com.facebook.lite:id/reels_player",
            "com.facebook.lite:id/video_player_reels",
            "com.facebook.lite:id/watch_screen"
        )

        for (id in fullScreenPlayerIds) {
            val list = root.findAccessibilityNodeInfosByViewId(id)
            if (!list.isNullOrEmpty()) {
                for (n in list) {
                    n.getBoundsInScreen(rect)
                    if (rect.height() >= screenH * 0.80f) {
                        hasFullScreenPlayerSurface = true
                    }
                    n.safeRecycle()
                }
            }
            if (hasFullScreenPlayerSurface) break
        }

        if (hasFullScreenPlayerSurface) return true

        // 4. Litho Right Rail on full screen viewer
        if (isFacebookLithoReelsRail(root)) return true

        return false
    }

    private fun isFacebookVideoOrReels(root: AccessibilityNodeInfo, ev: AccessibilityEvent?): Boolean {
        val snapshot = com.blocker.data.RuleSnapshotHolder.snapshot
        if (!snapshot.blockFacebookReels) {
            FacebookReelsDetector.pendingFacebookReelCheckUntilMs = 0L
            FacebookReelsDetector.pendingFacebookVideoCheckUntilMs = 0L
            return false
        }
        val dm = resources.displayMetrics
        val sW = dm.widthPixels.coerceAtLeast(1)
        val sH = dm.heightPixels.coerceAtLeast(1)
        return FacebookReelsDetector.evaluate(root, ev, sW, sH, snapshot)
    }

    private fun hasActiveFacebookVideoControls(root: AccessibilityNodeInfo, screenH: Int): Boolean {
        var hasActiveControl = false
        val rect = Rect()

        fun isStoryReplyOrComposer(text: String, cd: String): Boolean {
            val l = (text + " " + cd).lowercase()
            return l.contains("send a message") || l.contains("reply to") ||
                   l.contains("write a reply") || l.contains("what's on your mind") ||
                   l.contains("কী ভাবছেন")
        }

        fun scan(node: AccessibilityNodeInfo?, depth: Int, budget: IntArray) {
            if (node == null || depth > 20 || budget[0]-- <= 0 || hasActiveControl) return
            if (!node.isVisibleToUser) return

            val cd = node.contentDescription?.toString()?.lowercase().orEmpty()
            val text = node.text?.toString()?.lowercase().orEmpty()
            val id = node.viewIdResourceName?.toString()?.lowercase().orEmpty()

            if (isStoryReplyOrComposer(text, cd)) return

            if (cd == "pause video" || cd == "pause" || text == "pause" ||
                cd.contains("pause video") || cd.contains("enter fullscreen") ||
                cd.contains("rewind 10 seconds") || cd.contains("rewind 10") ||
                cd.contains("fast forward 10") ||
                (id.contains("seekbar") && !id.contains("story"))) {
                node.getBoundsInScreen(rect)
                if (!rect.isEmpty && rect.centerY() > screenH * 0.20f) {
                    hasActiveControl = true
                    return
                }
            }

            for (i in 0 until node.childCount) {
                if (hasActiveControl) break
                val child = node.getChild(i) ?: continue
                scan(child, depth + 1, budget)
                child.safeRecycle()
            }
        }

        scan(root, 0, intArrayOf(120))
        return hasActiveControl
    }

    // -------------------------------------------------------------------------
    // Reddit Defense Engine (Forcefully turn off Mature Content & Block NSFW)
    // -------------------------------------------------------------------------

    @Volatile private var redditMatureVerifiedOff: Boolean = false
    private var lastRedditMatureHit = 0L
    private var lastRedditNsfwHit = 0L
    private var lastRedditToggleTime = 0L
    private var redditToggleRetryCount = 0

    private fun checkRedditInterception(ev: AccessibilityEvent): Boolean {
        val isClickOrState = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            ev.eventType == AccessibilityEvent.TYPE_VIEW_SELECTED ||
            ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        val now = System.currentTimeMillis()

        if (!isClickOrState && now - lastRedditEventTime < 100L) {
            return false
        }
        lastRedditEventTime = now

        val root = runCatching { rootInActiveWindow }.getOrNull() ?: ev.source ?: return false
        try {
            // 1. Enforce "Show mature content" OFF in Reddit Settings
            if (enforceRedditMatureContentOff(root, ev, now)) {
                return true
            }

            // 2. Block all NSFW Content on Reddit (Warning screens, NSFW subreddits, NSFW tagged posts)
            if (guardRedditNsfwContent(root, ev, now)) {
                return true
            }

            return false
        } finally {
            runCatching { root.safeRecycle() }
        }
    }

    private fun enforceRedditMatureContentOff(root: AccessibilityNodeInfo, ev: AccessibilityEvent, now: Long): Boolean {
        val isClickEvent = ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED

        // 1. Intercept attempts to click confirmation buttons on 18+ dialogs
        if (isClickEvent) {
            val evCd = ev.contentDescription?.toString().orEmpty().lowercase()
            val evText = ev.text.joinToString(" ").lowercase()
            val srcCd = ev.source?.contentDescription?.toString().orEmpty().lowercase()
            val srcText = ev.source?.text?.toString().orEmpty().lowercase()
            val isConfirmClick = isConfirmMatureDialogClick(evCd) || isConfirmMatureDialogClick(evText) ||
                isConfirmMatureDialogClick(srcCd) || isConfirmMatureDialogClick(srcText)
            if (isConfirmClick) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                showRedditMatureLockedOverlay()
                return true
            }
        }

        // 2. Auto-dismiss any visible 18+ confirmation dialog
        dismissRedditMatureConfirmDialog(root)

        // 3. Find "Show mature content (I'm over 18)" row in Reddit Settings
        val matureNode = findMatureSettingNode(root)
        if (matureNode != null) {
            val clickableTarget = findClickableRowOrToggle(matureNode) ?: matureNode
            val isRowTurnedOn = isMatureNodeTurnedOn(matureNode) || isMatureNodeTurnedOn(clickableTarget)

            if (isRowTurnedOn) {
                // Setting is ON! Force it OFF immediately!
                if (now - lastRedditToggleTime > 300L) {
                    lastRedditToggleTime = now
                    redditToggleRetryCount++
                    val clicked = clickableTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (!clicked) {
                        matureNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                    dismissRedditMatureConfirmDialog(root)
                }

                if (redditToggleRetryCount >= 2) {
                    // Stubbornly ON — exit settings screen to prevent leaving it enabled
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    redditToggleRetryCount = 0
                }

                if (now - lastRedditMatureHit >= 1000L) {
                    lastRedditMatureHit = now
                    showRedditMatureLockedOverlay()
                }
                if (clickableTarget !== matureNode) clickableTarget.safeRecycle()
                matureNode.safeRecycle()
                return true
            } else {
                // Setting is verified OFF
                redditMatureVerifiedOff = true
                redditToggleRetryCount = 0

                // If user just tapped the mature setting row/switch, intercept attempt to turn it ON
                if (isClickEvent && isMatureEventClick(ev)) {
                    main.postDelayed({
                        val r = runCatching { rootInActiveWindow }.getOrNull()
                        if (r != null) {
                            try {
                                dismissRedditMatureConfirmDialog(r)
                                val mNode = findMatureSettingNode(r)
                                if (mNode != null) {
                                    val target = findClickableRowOrToggle(mNode) ?: mNode
                                    if (isMatureNodeTurnedOn(mNode) || isMatureNodeTurnedOn(target)) {
                                        target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                                        dismissRedditMatureConfirmDialog(r)
                                    }
                                    if (target !== mNode) target.safeRecycle()
                                    mNode.safeRecycle()
                                }
                            } finally {
                                runCatching { r.safeRecycle() }
                            }
                        }
                    }, 50L)

                    main.postDelayed({
                        val r = runCatching { rootInActiveWindow }.getOrNull()
                        if (r != null) {
                            try {
                                dismissRedditMatureConfirmDialog(r)
                                val mNode = findMatureSettingNode(r)
                                if (mNode != null) {
                                    val target = findClickableRowOrToggle(mNode) ?: mNode
                                    if (isMatureNodeTurnedOn(mNode) || isMatureNodeTurnedOn(target)) {
                                        performGlobalAction(GLOBAL_ACTION_BACK)
                                    }
                                    if (target !== mNode) target.safeRecycle()
                                    mNode.safeRecycle()
                                }
                            } finally {
                                runCatching { r.safeRecycle() }
                            }
                        }
                    }, 250L)

                    if (now - lastRedditMatureHit >= 1000L) {
                        lastRedditMatureHit = now
                        showRedditMatureLockedOverlay()
                    }
                    if (clickableTarget !== matureNode) clickableTarget.safeRecycle()
                    matureNode.safeRecycle()
                    return true
                }
            }

            if (clickableTarget !== matureNode) clickableTarget.safeRecycle()
            matureNode.safeRecycle()
        }

        return false
    }

    private fun findMatureSettingNode(root: AccessibilityNodeInfo, depth: Int = 0, budget: IntArray = intArrayOf(250)): AccessibilityNodeInfo? {
        if (depth > 25 || budget[0]-- <= 0) return null
        val text = root.text?.toString().orEmpty().lowercase()
        val cd = root.contentDescription?.toString().orEmpty().lowercase()
        val isMature = (text.contains("show mature content") || cd.contains("show mature content") ||
            text.contains("show mature") || cd.contains("show mature") ||
            text.contains("mature content (i'm over 18)") || cd.contains("mature content (i'm over 18)") ||
            (text.contains("mature content") && (text.contains("18+") || text.contains("over 18")))) &&
            !text.contains("blur") && !cd.contains("blur")

        if (isMature) {
            return root
        }

        for (i in 0 until root.childCount) {
            val c = root.getChild(i) ?: continue
            val found = findMatureSettingNode(c, depth + 1, budget)
            if (found != null) {
                if (found !== c) c.safeRecycle()
                return found
            }
            c.safeRecycle()
        }
        return null
    }

    private fun isMatureNodeTurnedOn(node: AccessibilityNodeInfo): Boolean {
        if (node.isChecked || node.isSelected) return true

        val stateDesc = runCatching {
            val method = AccessibilityNodeInfo::class.java.getMethod("getStateDescription")
            (method.invoke(node) as? CharSequence)?.toString()?.lowercase()
        }.getOrNull().orEmpty()
        if (("on" in stateDesc && "off" !in stateDesc) || ("checked" in stateDesc && "not checked" !in stateDesc) || stateDesc == "true") {
            return true
        }

        val cd = node.contentDescription?.toString()?.lowercase().orEmpty()
        if (("on" in cd && "off" !in cd) || ("checked" in cd && "not checked" !in cd) || cd.endsWith(", on") || cd.endsWith(" on")) {
            return true
        }

        val t = node.text?.toString()?.lowercase().orEmpty()
        if (t == "on" || t == "checked") return true

        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            val on = isMatureNodeTurnedOn(c)
            c.safeRecycle()
            if (on) return true
        }

        return false
    }

    private fun findClickableRowOrToggle(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isClickable) return node

        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            if (c.isClickable) return c
            val sub = findClickableSubNode(c, 0)
            if (sub != null) {
                if (sub !== c) c.safeRecycle()
                return sub
            }
            c.safeRecycle()
        }

        var p = node.parent
        var depth = 0
        while (p != null && depth < 5) {
            if (p.isClickable) return p
            for (i in 0 until p.childCount) {
                val sib = p.getChild(i) ?: continue
                if (sib !== node && (sib.isClickable || sib.isCheckable)) {
                    p.safeRecycle()
                    return sib
                }
                sib.safeRecycle()
            }
            val nextP = p.parent
            p.safeRecycle()
            p = nextP
            depth++
        }
        p?.safeRecycle()
        return null
    }

    private fun findClickableSubNode(root: AccessibilityNodeInfo, depth: Int): AccessibilityNodeInfo? {
        if (depth > 4) return null
        if (root.isClickable || root.isCheckable) return root
        for (i in 0 until root.childCount) {
            val c = root.getChild(i) ?: continue
            val found = findClickableSubNode(c, depth + 1)
            if (found != null) {
                if (found !== c) c.safeRecycle()
                return found
            }
            c.safeRecycle()
        }
        return null
    }

    private fun dismissRedditMatureConfirmDialog(root: AccessibilityNodeInfo): Boolean {
        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(1500))
        val t = sb.toString().lowercase()

        val isConfirmDialog = ("are you over 18" in t || "mature content" in t || "view 18+ content" in t || "nsfw content" in t || "18+ content" in t) &&
            ("cancel" in t || "i am over 18" in t || "i'm over 18" in t || "continue" in t || "enable" in t || "not now" in t || "go back" in t)
        if (!isConfirmDialog) return false

        val cancelBtn = findNodeMatchingText(root, listOf("cancel", "go back", "no", "dismiss", "not now", "close"))
        if (cancelBtn != null) {
            val clickTarget = if (cancelBtn.isClickable) cancelBtn else findClickableRowOrToggle(cancelBtn) ?: cancelBtn
            clickTarget.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clickTarget !== cancelBtn) clickTarget.safeRecycle()
            cancelBtn.safeRecycle()
            return true
        }

        performGlobalAction(GLOBAL_ACTION_BACK)
        return true
    }

    private fun isConfirmMatureDialogClick(s: String): Boolean {
        if (s.isEmpty()) return false
        val low = s.lowercase()
        return low == "i'm over 18" || low == "i am over 18" || low == "continue" ||
            low.contains("over 18") || low.contains("enable mature") || low == "turn on"
    }

    private fun isMatureSettingText(s: String): Boolean {
        if (s.isEmpty()) return false
        val low = s.lowercase()
        if (low.contains("blur")) return false
        return low.contains("mature content") || low.contains("show mature") ||
            low.contains("show nsfw") || low.contains("see nsfw") ||
            low.contains("over 18") || low.contains("adult content")
    }

    private fun isMatureEventClick(ev: AccessibilityEvent): Boolean {
        val evCd = ev.contentDescription?.toString().orEmpty().lowercase()
        val evText = ev.text.joinToString(" ").lowercase()
        val src = ev.source
        val srcCd = src?.contentDescription?.toString().orEmpty().lowercase()
        val srcText = src?.text?.toString().orEmpty().lowercase()
        return isMatureSettingText(evCd) || isMatureSettingText(evText) ||
            isMatureSettingText(srcCd) || isMatureSettingText(srcText) ||
            hasMatureTextInHierarchy(src)
    }

    private fun hasMatureTextInHierarchy(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val t = node.text?.toString().orEmpty()
        val cd = node.contentDescription?.toString().orEmpty()
        if (isMatureSettingText(t) || isMatureSettingText(cd)) return true
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            val ct = c.text?.toString().orEmpty()
            val ccd = c.contentDescription?.toString().orEmpty()
            val hit = isMatureSettingText(ct) || isMatureSettingText(ccd)
            c.safeRecycle()
            if (hit) return true
        }
        var p = node.parent
        var depth = 0
        while (p != null && depth < 4) {
            val pt = p.text?.toString().orEmpty()
            val pcd = p.contentDescription?.toString().orEmpty()
            if (isMatureSettingText(pt) || isMatureSettingText(pcd)) {
                p.safeRecycle()
                return true
            }
            for (i in 0 until p.childCount) {
                val c = p.getChild(i) ?: continue
                val ct = c.text?.toString().orEmpty()
                val ccd = c.contentDescription?.toString().orEmpty()
                val hit = isMatureSettingText(ct) || isMatureSettingText(ccd)
                c.safeRecycle()
                if (hit) {
                    p.safeRecycle()
                    return true
                }
            }
            val nextP = p.parent
            p.safeRecycle()
            p = nextP
            depth++
        }
        p?.safeRecycle()
        return false
    }

    private fun findNodeMatchingText(root: AccessibilityNodeInfo, phrases: List<String>, depth: Int = 0): AccessibilityNodeInfo? {
        if (depth > 25) return null
        val text = root.text?.toString().orEmpty().lowercase()
        val cd = root.contentDescription?.toString().orEmpty().lowercase()
        for (p in phrases) {
            if (text.contains(p) || cd.contains(p)) {
                return root
            }
        }
        for (i in 0 until root.childCount) {
            val c = root.getChild(i) ?: continue
            val found = findNodeMatchingText(c, phrases, depth + 1)
            if (found != null) {
                if (found !== c) c.safeRecycle()
                return found
            }
            c.safeRecycle()
        }
        return null
    }

    private fun showRedditMatureLockedOverlay() {
        showOverlay(
            getTamperHeading(),
            if (isBangla()) "রেডিটে 'Show mature content' সেটিংটি বন্ধ রাখা আবশ্যক।" else "'Show mature content' in Reddit is locked OFF for your protection.",
            4500,
            getTamperSubheading(),
            getUnderstoodButton()
        )
    }

    private fun guardRedditNsfwContent(root: AccessibilityNodeInfo, ev: AccessibilityEvent, now: Long): Boolean {
        // A. Full-screen NSFW Warning / 18+ Interstitial Screens (budget 2500)
        val sb = StringBuilder()
        collectText(root, sb, 0, intArrayOf(2500))
        val t = sb.toString().lowercase()

        val isNsfwWarningScreen = ("this community is 18+" in t || "this community contains nsfw" in t ||
            "mature content warning" in t || "you must be 18+" in t || "you must be at least 18" in t ||
            "nsfw community" in t || "nsfw content" in t || "are you over 18" in t ||
            "view 18+ content" in t || "nsfw warning" in t || "show nsfw content" in t ||
            "unblur nsfw" in t || "18+ content" in t || "this subreddit is marked nsfw" in t ||
            "contains adult content" in t || "nsfw subreddit" in t ||
            ("mature (18+)" in t && ("continue" in t || "go back" in t)))

        val hasBlockedContent = (com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInText(
            t, keywords, whitelist
        )?.length ?: 0) >= 4

        if (isNsfwWarningScreen || hasBlockedContent) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (now - lastRedditNsfwHit < 400L) {
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
            if (now - lastRedditNsfwHit >= 800L) {
                lastRedditNsfwHit = now
                BlockerStore.incr(this, "reddit_nsfw")
                showOverlay(
                    getFearAllahHeading(),
                    if (isBangla()) "রেডিটের প্রাপ্তবয়স্ক ও নিষিদ্ধ কনটেন্ট আপনার সুরক্ষার জন্য ব্লক করা হয়েছে।" else "Blocked adult and NSFW content on Reddit is restricted for your protection.",
                    4000,
                    getFearAllahSubheading(),
                    getAstaghfirullahButton()
                )
            }
            return true
        }

        // B. Clicked on an NSFW post, image, tag, or unblur button
        if (ev.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            val evCd = ev.contentDescription?.toString().orEmpty().lowercase()
            val evText = ev.text.joinToString(" ").lowercase()
            val srcCd = ev.source?.contentDescription?.toString().orEmpty().lowercase()
            val srcText = ev.source?.text?.toString().orEmpty().lowercase()

            val isNsfwClick = isNsfwTagString(evCd) || isNsfwTagString(evText) ||
                isNsfwTagString(srcCd) || isNsfwTagString(srcText) ||
                hasNsfwInNodeHierarchy(ev.source)

            val combinedClick = "$evCd $evText $srcCd $srcText"
            val isBlockedClick = isNsfwClick ||
                (com.blocker.data.EncryptedBlocklistLoader.findBlockedKeywordInText(
                    combinedClick, keywords, whitelist
                )?.length ?: 0) >= 4

            if (isBlockedClick) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                if (now - lastRedditNsfwHit >= 800L) {
                    lastRedditNsfwHit = now
                    BlockerStore.incr(this, "reddit_nsfw")
                    showOverlay(
                        getFearAllahHeading(),
                        if (isBangla()) "রেডিটের প্রাপ্তবয়স্ক ও নিষিদ্ধ কনটেন্ট আপনার সুরক্ষার জন্য ব্লক করা হয়েছে।" else "Blocked adult and NSFW content on Reddit is restricted for your protection.",
                        4000,
                        getFearAllahSubheading(),
                        getAstaghfirullahButton()
                    )
                }
                return true
            }
        }

        // C. Opened NSFW Post / Detail View inspection
        val hasNsfwTag = hasNsfwBadgeOrTag(root, 0, intArrayOf(150))
        val isPostDetailScreen = ("upvote" in t || "downvote" in t) && ("add a comment" in t || "comments" in t || "share" in t)
        val isSubredditHeader = t.startsWith("r/") || "join community" in t || "joined" in t

        if (hasNsfwTag && (isPostDetailScreen || isSubredditHeader)) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            if (now - lastRedditNsfwHit >= 800L) {
                lastRedditNsfwHit = now
                BlockerStore.incr(this, "reddit_nsfw")
                showOverlay(
                    getFearAllahHeading(),
                    if (isBangla()) "রেডিটের প্রাপ্তবয়স্ক ও NSFW কনটেন্ট আপনার সুরক্ষার জন্য ব্লক করা হয়েছে।" else "NSFW and adult content on Reddit is blocked for your protection.",
                    4000,
                    getFearAllahSubheading(),
                    getAstaghfirullahButton()
                )
            }
            return true
        }

        return false
    }

    private fun isNsfwTagString(s: String): Boolean {
        if (s.isEmpty()) return false
        val trimmed = s.trim().lowercase()
        return trimmed == "nsfw" || trimmed == "18+" || trimmed == "mature" ||
            trimmed == "adult" || trimmed.contains("nsfw") || trimmed.contains("18+") ||
            trimmed.contains("mature content") || trimmed.contains("over 18") ||
            trimmed.contains("adult content") || trimmed.contains("unblur")
    }

    private fun hasNsfwInNodeHierarchy(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        val t = node.text?.toString().orEmpty()
        val cd = node.contentDescription?.toString().orEmpty()
        if (isNsfwTagString(t) || isNsfwTagString(cd)) return true
        for (i in 0 until node.childCount) {
            val c = node.getChild(i) ?: continue
            val ct = c.text?.toString().orEmpty()
            val ccd = c.contentDescription?.toString().orEmpty()
            val hit = isNsfwTagString(ct) || isNsfwTagString(ccd)
            c.safeRecycle()
            if (hit) return true
        }
        var p = node.parent
        var depth = 0
        while (p != null && depth < 2) {
            val pt = p.text?.toString().orEmpty()
            val pcd = p.contentDescription?.toString().orEmpty()
            val hit = isNsfwTagString(pt) || isNsfwTagString(pcd)
            val nextP = p.parent
            p.safeRecycle()
            if (hit) {
                nextP?.safeRecycle()
                return true
            }
            p = nextP
            depth++
        }
        p?.safeRecycle()
        return false
    }

    private fun hasNsfwBadgeOrTag(n: AccessibilityNodeInfo?, depth: Int, budget: IntArray): Boolean {
        if (n == null || depth > 12 || budget[0]-- <= 0) return false
        val text = n.text?.toString()?.trim().orEmpty().lowercase()
        val cd = n.contentDescription?.toString()?.trim().orEmpty().lowercase()
        if (isNsfwTagString(text) || isNsfwTagString(cd)) return true
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            val found = hasNsfwBadgeOrTag(c, depth + 1, budget)
            c.safeRecycle()
            if (found) return true
        }
        return false
    }

    private fun hasAnyNodeId(root: AccessibilityNodeInfo, ids: List<String>): Boolean {
        for (id in ids) {
            val list = root.findAccessibilityNodeInfosByViewId(id)
            if (!list.isNullOrEmpty()) {
                list.forEach { it.safeRecycle() }
                return true
            }
        }
        return false
    }

    private fun isNodeOrTabSelected(root: AccessibilityNodeInfo, descs: List<String>): Boolean {
        return scanSelectedTab(root, descs, 0, intArrayOf(250))
    }

    private fun scanSelectedTab(n: AccessibilityNodeInfo?, descs: List<String>, depth: Int = 0, budget: IntArray = intArrayOf(250)): Boolean {
        if (n == null || depth > 20 || budget[0]-- <= 0) return false
        val cd = n.safeDesc()?.toString()?.lowercase()
        val text = n.safeText()?.toString()?.lowercase()
        val stateDesc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) runCatching { n.stateDescription?.toString()?.lowercase() }.getOrNull() else null
        val isSelected = n.safeIsSelected() ||
            cd?.contains("selected") == true ||
            text?.contains("selected") == true ||
            stateDesc?.contains("selected") == true ||
            stateDesc?.contains("active") == true ||
            stateDesc?.contains("নির্বাচিত") == true ||
            cd?.contains("নির্বাচিত") == true
        if (isSelected) {
            if (cd != null && descs.any { cd.contains(it) }) return true
            if (text != null && descs.any { text.contains(it) }) return true
        }
        val count = n.safeChildCount()
        for (i in 0 until count) {
            val c = n.safeGetChild(i) ?: continue
            val found = scanSelectedTab(c, descs, depth + 1, budget)
            c.safeRecycle()
            if (found) return true
        }
        return false
    }

    private fun collectText(n: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int, budget: IntArray) {
        if (n == null || depth > 15 || budget[0]-- <= 0 || sb.length >= MAX_SCAN_CHARS) return
        if (!n.isVisibleToUser) return
        val isPassword = runCatching { n.isPassword }.getOrDefault(false)
        if (!isPassword) {
            n.safeText()?.let { sb.append(it).append(' ') }
            n.safeDesc()?.let { sb.append(it).append(' ') }
        }
        val count = n.safeChildCount()
        for (i in 0 until count) {
            if (budget[0] <= 0 || sb.length >= MAX_SCAN_CHARS) break
            val c = n.safeGetChild(i) ?: continue
            if (!c.isVisibleToUser) {
                recycleNode(c)
                continue
            }
            collectText(c, sb, depth + 1, budget)
            recycleNode(c)
        }
    }

    // ---------- Bilingual Popup Messaging (English / বাংলা) ----------

    private fun isBangla(): Boolean = BlockerStore.popupLanguage(this) == "bn"

    private fun getFearAllahHeading(): String =
        if (isBangla()) "আল্লাহকে ভয় করুন" else "Fear Allah"

    private fun getFearAllahSubheading(): String =
        if (isBangla()) "আপনার আখিরাত ধ্বংস করবেন না" else "Do not destroy your Akhirah"

    private fun getTamperHeading(): String =
        if (isBangla()) "নিরাপত্তা সুরক্ষা" else "Tamper Protection"

    private fun getTamperSubheading(): String =
        if (isBangla()) "আল্লাহকে ভয় করুন এবং অবিচল থাকুন" else "Fear Allah and remain steadfast"

    private fun getProtectionActiveSubheading(): String =
        if (isBangla()) "সুরক্ষা সক্রিয় রয়েছে" else "Protection Active"

    private fun getUnderstoodButton(): String =
        if (isBangla()) "বুঝেছি" else "Understood"

    private fun getAstaghfirullahButton(): String =
        if (isBangla()) "আস্তাগফিরুল্লাহ" else "Astaghfirullah"

    private fun formatBlockedAppBody(pkg: String): String {
        val app = labelOf(pkg)
        return if (isBangla()) {
            "$app আপনার ব্লক তালিকায় রয়েছে। নিজের সময় ও দ্বীনকে রক্ষা করুন।\n\n“নিশ্চয়ই কান, চোখ এবং অন্তর — এদের প্রত্যেকটি সম্পর্কেই তোমাদেরকে জবাবদিহি করতে হবে।”\n— সূরা আল-ইসরা (১৭:৩৬)"
        } else {
            "$app is on your block list. Guard your time and deen.\n\n“Indeed, the hearing, the sight and the heart — about all of these you will be questioned.”\n— Surah Al-Isra (17:36)"
        }
    }

    private fun formatBlockedUrlBody(rule: String): String {
        return if (isBangla()) {
            "আপনার লজ্জা ও পবিত্রতা রক্ষার জন্য “$rule” ব্লক করা হয়েছে।\n\n“সে কি জানে না যে, নিশ্চয়ই আল্লাহ সবকিছু দেখেন?”\n— সূরা আল-আলাক (৯৬:১৪)"
        } else {
            "“$rule” was blocked to safeguard your modesty and purity.\n\n“Does he not know that Allah sees?”\n— Surah Al-Alaq (96:14)"
        }
    }

    private fun formatBlockedKeywordBody(keyword: String): String {
        return if (isBangla()) {
            "নিষিদ্ধ কীওয়ার্ড “$keyword” শনাক্ত হওয়ায় এটি ব্লক করা হয়েছে।\n\n“সে কি জানে না যে, নিশ্চয়ই আল্লাহ সবকিছু দেখেন?”\n— সূরা আল-আলাক (৯৬:১৪)"
        } else {
            "Restricted keyword “$keyword” was detected and blocked.\n\n“Does he not know that Allah sees?”\n— Surah Al-Alaq (96:14)"
        }
    }

    private fun formatScreenHitBrowserBody(): String {
        return if (isBangla()) {
            "অনুপযুক্ত কনটেন্ট শনাক্ত হওয়ায় এটি বন্ধ করা হয়েছে।\n\n“মুমিন পুরুষদের বলুন, তারা যেন তাদের দৃষ্টি সংযত রাখে এবং নিজেদের লজ্জাস্থানের হেফাজত করে। এটি তাদের জন্য অধিকতর পবিত্র। নিশ্চয়ই তারা যা করে আল্লাহ সে বিষয়ে সম্যক অবগত।”\n— সূরা আন-নূর (২৪:৩০)"
        } else {
            "Inappropriate content was detected and closed.\n\n“Tell the believing men to lower their gaze and guard their modesty. That is purer for them. Indeed, Allah is aware of what they do.”\n— Surah An-Nur (24:30)"
        }
    }

    private fun formatScreenHitOtherAppBody(pkg: String): String {
        val app = labelOf(pkg)
        return if (isBangla()) {
            "$app অ্যাপে অনুপযুক্ত কনটেন্ট প্রদর্শিত হওয়ায় এটি বন্ধ করা হয়েছে।\n\n“নিশ্চয়ই আল্লাহ তোমাদের ওপর সর্বদা সতর্ক দৃষ্টি রাখেন।”\n— সূরা আন-নিসা (৪:১)"
        } else {
            "Inappropriate content appeared in $app, so it was closed.\n\n“Indeed, Allah is ever, over you, an Observer.”\n— Surah An-Nisa (4:1)"
        }
    }

    private fun formatTamperCovenantBody(baseMsg: String): String {
        val bnMsg = if (baseMsg.contains("Device Admin", ignoreCase = true)) {
            "ব্লকারের ডিভাইস অ্যাডমিন ও অ্যাপ সেটিংস সুরক্ষা মোড সক্রিয় থাকা অবস্থায় লক করা থাকে।"
        } else if (baseMsg.contains("USB", ignoreCase = true)) {
            "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ইউএসবি ও ওয়্যারলেস ডিবাগিং লক করা থাকে।"
        } else {
            baseMsg
        }
        return if (isBangla()) {
            "$bnMsg\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)"
        } else {
            "$baseMsg\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)"
        }
    }

    private fun formatA11yLockedBody(): String {
        return if (isBangla()) {
            "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ব্লকার অ্যাক্সেসিবিলিটি সেটিংস লক করা রয়েছে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)"
        } else {
            "Blocker Accessibility settings are locked while Protection Mode is active.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)"
        }
    }

    private fun formatDateTimeLockedBody(): String {
        return if (isBangla()) {
            "ঘড়ির সময় পরিবর্তন করে সুরক্ষা ফাঁকি দেওয়া রোধ করতে তারিখ ও সময় সেটিংস লক করা রয়েছে।"
        } else {
            "Date & Time settings are locked while protection is active to prevent clock tampering."
        }
    }

    private fun formatScheduledPowerLockedBody(): String {
        return if (isBangla()) {
            "সুরক্ষা সক্রিয় থাকা অবস্থায় স্বয়ংক্রিয় পাওয়ার অফ (নির্ধারিত বন্ধ) বন্ধ রাখা হয়েছে।"
        } else {
            "Scheduled power off is locked while protection is active."
        }
    }

    private fun formatAdbLockedBody(): String {
        return if (isBangla()) {
            "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় ডিবাগিং অনুমোদন লক করা রয়েছে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)"
        } else {
            "Debugging authorization is locked while Protection Mode is active.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)"
        }
    }

    private fun formatLauncherPressHoldBody(): String {
        return if (isBangla()) {
            "সুরক্ষা মোড সক্রিয় থাকা অবস্থায় আনইনস্টল রোধ করতে ব্লকারের উপর চেপে ধরা (প্রেস অ্যান্ড হোল্ড) নিষ্ক্রিয় করা রয়েছে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)"
        } else {
            "Press & hold is disabled for Blocker to prevent unauthorized uninstallation while Protection Mode is active.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)"
        }
    }

    private fun formatAppHidingBody(): String {
        return if (isBangla()) {
            "ব্লকার নিষ্ক্রিয় করা রোধ করতে অ্যাপ হাইড ও ফ্রিজার সেটিংস লক করা রয়েছে।\n\n“এবং অঙ্গীকার পূর্ণ করো। নিশ্চয়ই অঙ্গীকার সম্পর্কে জবাবদিহি করতে হবে।” — সূরা আল-ইসরা (১৭:৩৪)"
        } else {
            "App hiding is locked while Protection Mode is active to prevent disabling Blocker.\n\n“And fulfill your covenants. Indeed, covenants will be questioned.” — Surah Al-Isra (17:34)"
        }
    }

    private fun formatPowerOffLockedBody(): String {
        return if (isBangla()) {
            "আপনার সুরক্ষার জন্য পাওয়ার অফ এবং রিস্টার্ট লক করা রয়েছে।\n\nএকটু ভাবুন এবং অবিচল থাকুন।"
        } else {
            "Powering off and restarting are locked for your protection.\n\nTake a breather and remain steadfast."
        }
    }

    private fun formatStudyModeBody(phase: String, remainingText: String): String {
        return if (isBangla()) {
            "আপনার পোমোডোরো স্টাডি সেশনের জন্য ফোন লকডাউন সক্রিয় রয়েছে ($phase • $remainingText)।\n\nসেশন শেষ না হওয়া পর্যন্ত অন্য সব অ্যাপ, সেটিংস এবং নোটিফিকেশন বন্ধ থাকবে।\n\n“এমন দুটি নিয়ামত রয়েছে, যে দুটিতে অধিকাংশ মানুষ ক্ষতিগ্রস্ত: সুস্থতা এবং অবসর সময়।”\n— সহীহ আল-বুখারী (৬৪১২)"
        } else {
            "Full phone lockdown is active for your Pomodoro study session ($phase • $remainingText).\n\nAll other apps, settings, quick toggles, and notifications are blocked until you finish.\n\n“The two blessings which many people lose are: health and free time for doing good.”\n— Sahih al-Bukhari"
        }
    }

    private fun formatAppUsageLimitBody(pkg: String, limitStr: String): String {
        val app = labelOf(pkg)
        return if (isBangla()) {
            "$app আপনার দৈনিক ব্যবহারের সীমা $limitStr এ পৌঁছেছে। নিজের সময় ও দ্বীনকে রক্ষা করুন।\n\n“পাঁচটি বিষয়ের পূর্বে পাঁচটি বিষয়ের সদ্ব্যবহার করো: বার্ধক্যের পূর্বে যৌবনের, অসুস্থতার পূর্বে সুস্থতার, দারিদ্র্যের পূর্বে সচ্ছলতার, ব্যস্ততার পূর্বে অবসর সময়ের এবং মৃত্যুর পূর্বে জীবনের।”\n— সহীহ হাদিস (আল-হাকিম)"
        } else {
            "$app has reached your daily usage limit of $limitStr. Guard your time and deen.\n\n“Take advantage of five before five: your youth before your old age, your health before your sickness, your wealth before your poverty, your free time before your busyness, and your life before your death.”\n— Hadith"
        }
    }

    private fun formatFocusModeBody(remainingText: String): String {
        return if (isBangla()) {
            "শুধুমাত্র প্রয়োজনীয় অ্যাপ ব্যবহারের সুযোগ রয়েছে (বাকি সময় $remainingText)।\n\n“পাঁচটি বিষয়ের পূর্বে পাঁচটি বিষয়ের সদ্ব্যবহার করো: বার্ধক্যের পূর্বে যৌবনের, অসুস্থতার পূর্বে সুস্থতার, দারিদ্র্যের পূর্বে সচ্ছলতার, ব্যস্ততার পূর্বে অবসর সময়ের এবং মৃত্যুর পূর্বে জীবনের।”\n— সহীহ হাদিস (আল-হাকিম)"
        } else {
            "Only your essential apps are available ($remainingText remaining).\n\n“Take advantage of five before five: your youth before your old age, your health before your sickness, your wealth before your poverty, your free time before your busyness, and your life before your death.”\n— Hadith"
        }
    }

    private fun hit(
        kind: String,
        heading: String = getFearAllahHeading(),
        msg: String = "",
        subheading: String? = getFearAllahSubheading(),
        targetPkg: String? = null,
        btnText: String? = null,
        blockReason: BlockReason? = null
    ) {
        val checkPkg = targetPkg ?: currentFgPkg
        if (SystemExemptions.isNeverBlockPackage(this, checkPkg)) {
            return
        }
        val now = System.currentTimeMillis()

        // 1. Immediately display instant shield & overlay BEFORE triggering heavy launcher transitions!
        TamperShieldManager.showInstantShield(this)
        val btn = btnText ?: getAstaghfirullahButton()
        showOverlay(heading, msg, 5000, subheading, btn, blockReason)

        // 2. Unconditionally kick out of the blocked app
        performGlobalAction(GLOBAL_ACTION_BACK)
        kickToHome()

        // 3. Terminate background processes of the blocked app so it does not linger in memory/recents
        val killPkg = targetPkg ?: currentFgPkg
        if (!killPkg.isNullOrEmpty() && killPkg != packageName && killPkg !in neverBlock) {
            main.postDelayed({
                runCatching {
                    (getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)?.killBackgroundProcesses(killPkg)
                }
            }, 150L)
        }

        // 4. Update stats (debounced)
        if (now - lastHit >= 500L) {
            lastHit = now
            BlockerStore.incr(this, kind)
            WeeklyInsightsStore.recordBlock(this)
        }
    }

    // ---------- Popup ----------

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    private fun recycleNode(node: AccessibilityNodeInfo?) {
        if (node == null) return
        if (Build.VERSION.SDK_INT < 33) {
            runCatching { node.safeRecycle() }
        }
    }

    private fun showOverlay(
        heading: String,
        body: String,
        @Suppress("UNUSED_PARAMETER") ms: Long = BlockedFullPageOverlay.STRICT_DURATION_MS,
        subheading: String? = null,
        @Suppress("UNUSED_PARAMETER") buttonText: String = "",
        blockReason: BlockReason? = null
    ) {
        val isWarning = heading == "Fear Allah" ||
            heading == "আল্লাহকে ভয় করুন" ||
            blockReason?.category == BlockCategory.DOMAIN_URL ||
            blockReason?.category == BlockCategory.KEYWORD ||
            blockReason?.category == BlockCategory.SAFESEARCH
        val isLock = blockReason?.category == BlockCategory.TAMPER_GUARD ||
            heading.contains("Locked", ignoreCase = true) ||
            heading.contains("Tamper", ignoreCase = true) ||
            heading.contains("Protected", ignoreCase = true) ||
            heading.contains("Focus", ignoreCase = true)
        BlockedFullPageOverlay.show(
            service = this,
            heading = heading,
            subtitle = body,
            subheading = subheading,
            blockReason = blockReason,
            isWarningAccent = isWarning,
            isLockIcon = isLock,
            foregroundPackage = currentFgPkg
        )
    }
}

typealias PrachirAccessibilityService = BlockerAccessibilityService
