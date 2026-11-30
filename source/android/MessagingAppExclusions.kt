package com.blocker

import android.content.Context
import android.os.SystemClock
import android.provider.Telephony
import java.util.Locale

/**
 * Excludes legitimate messaging/SMS apps from keyword, URL, content-watchdog scanning,
 * and unapproved-browser detection so normal chat messages or in-app links never kick
 * the user out of their conversations.
 * Manual Focus / Study / Prayer app-blocking rules are intentionally evaluated separately.
 */
object MessagingAppExclusions {
    private val MESSAGING_PACKAGES = setOf(
        // WhatsApp
        "com.whatsapp",
        "com.whatsapp.w4b",
        // Facebook Messenger
        "com.facebook.orca",
        "com.facebook.mlite",
        // Telegram & popular clients
        "org.telegram.messenger",
        "org.telegram.messenger.web",
        "org.thunderdog.challegram",
        "org.telegram.plus",
        "nekox.messenger",
        // Default & OEM SMS / MMS apps
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.samsung.android.messaging",
        "com.transsion.mms",
        "com.miui.mms",
        "com.oneplus.mms",
        "com.coloros.mms",
        "com.oplus.mms",
        "com.sonyericsson.conversations",
        "com.textra",
        // Other major messaging apps
        "org.thoughtcrime.securesms",       // Signal
        "com.viber.voip",                   // Viber
        "com.imo.android.imoim",            // imo
        "com.imo.android.imoimlite",        // imo Lite
        "com.imo.android.imoimhd",          // imo HD
        "jp.naver.line.android",            // LINE
        "com.tencent.mm",                   // WeChat
        "com.discord",                      // Discord
        "com.slack",                        // Slack
        "com.microsoft.teams",              // Microsoft Teams
        "com.snapchat.android",             // Snapchat
        "com.google.android.apps.dynamite", // Google Chat
        "im.thebot.messenger",              // Botim
        "com.turkcell.bip",                 // BiP
        "ch.threema.app",                   // Threema
        "network.loki.messenger"            // Session
    )

    @Volatile private var cachedDefaultSmsPkg: String? = null
    @Volatile private var cachedDefaultSmsAtElapsedMs: Long = 0L

    fun isExcludedMessagingApp(context: Context, rawPkg: String?): Boolean {
        val pkg = rawPkg?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (pkg in MESSAGING_PACKAGES) return true

        val nowElapsed = SystemClock.elapsedRealtime()
        val defaultSms = if (nowElapsed - cachedDefaultSmsAtElapsedMs < 10_000L && cachedDefaultSmsAtElapsedMs > 0L) {
            cachedDefaultSmsPkg
        } else {
            runCatching {
                Telephony.Sms.getDefaultSmsPackage(context)
            }.getOrNull()?.trim()?.lowercase(Locale.ROOT).also {
                cachedDefaultSmsPkg = it
                cachedDefaultSmsAtElapsedMs = nowElapsed
            }
        }
        return defaultSms != null && pkg == defaultSms
    }
}
