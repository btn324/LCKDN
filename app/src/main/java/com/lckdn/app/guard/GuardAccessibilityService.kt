package com.lckdn.app.guard

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import com.lckdn.app.Notifications
import com.lckdn.app.Prefs
import com.lckdn.app.Protection
import com.lckdn.app.R
import com.lckdn.app.filter.Blocklist
import com.lckdn.app.ui.BlockedActivity

/**
 * Screen-level guard. Only acts while locked in. It:
 *  - backs out of YouTube Shorts and Instagram Reels (the rest of each app keeps working)
 *  - closes TikTok (optional) and filter-bypassing apps such as Tor Browser
 *  - clears explicit searches and leaves explicit pages in browsers
 *  - stops LCKDN from being force-stopped, uninstalled, deactivated or replaced by another VPN
 * Nothing it reads is stored or sent anywhere.
 */
class GuardAccessibilityService : AccessibilityService() {

    private companion object {
        const val YOUTUBE = "com.google.android.youtube"
        const val INSTAGRAM = "com.instagram.android"
        const val VPN_DIALOGS = "com.android.vpndialogs"

        /** Facebook / Messenger: Reels live in these. */
        val FACEBOOK = setOf("com.facebook.katana", "com.facebook.lite", "com.facebook.orca")

        const val DISCORD = "com.discord"

        /**
         * Apps with a private-chat surface (Instagram Direct, Messenger, Discord) where
         * message history must not be judged like a feed: one flagged word in a
         * conversation used to lock that conversation away for good. On a chat surface
         * only a precise age gate or a clearly explicit message closes the screen
         * (see [FeedGuardPolicy] and [Blocklist.isExplicitChatMessage]); feeds, search
         * and Reels in the same apps keep the strict check.
         */
        /**
         * Chat-first apps: every screen is chat (channel list, settings, DMs), so the
         * chat rule always applies. Detecting a composer first failed on Discord
         * screens without one — a channel-list label containing "age-restricted"
         * was then judged by the feed rule and blocked at random.
         */
        val ALWAYS_CHAT_APPS = setOf(DISCORD, "com.facebook.orca")

        /** Feed apps with a chat surface inside them, recognised by composer / markers. */
        val CHAT_SURFACE_APPS = setOf(INSTAGRAM) + FACEBOOK

        /**
         * Social / content apps where explicit posts, captions and NSFW feeds appear. In these we
         * clear explicit searches, close explicit posts by their visible text, and back out of
         * "sensitive / 18+" age gates (which sit in front of explicit media).
         */
        /** Apps the user chose to block completely (sent home on sight while locked). */
        val SOCIAL_APPS = setOf(
            "com.reddit.frontpage", "com.reddit.scribe",
            "ml.docilealligator.infinityforreddit", "com.rubenmayayo.reddit", "me.ccrama.redditslide",
            "com.laurencedawson.reddit_sync", "com.andrewshu.android.reddit",
            "com.twitter.android", "com.twitter.android.lite",
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram",
            "org.telegram.plus", "nekox.messenger", "org.telegram.messenger.beta"
        )

        val FEED_APPS = setOf(
            "com.reddit.frontpage", "com.reddit.scribe",           // Reddit
            "ml.docilealligator.infinityforreddit", "com.rubenmayayo.reddit", "me.ccrama.redditslide",
            "com.twitter.android", "com.twitter.android.lite",     // X / Twitter
            "org.telegram.messenger", "org.telegram.messenger.web", "org.thunderdog.challegram", // Telegram
            "com.tumblr", "com.snapchat.android", "com.pinterest", "com.discord",
            "com.bsky.app", "com.zhiliaoapp.musically.go", "com.vkontakte.android", "com.imgur.mobile",
            "com.ninegag.android.app", "br.com.ifunny", "mobi.ifunny", "kik.android", "com.quora.android",
            "com.lemon.lvoverseas", "com.bereal.ft", "com.tellonym.android", "com.yubo.app",
            "com.azarlive.android", "com.wildec.meet24", "com.tinder", "com.bumble.app",
            "org.joinmastodon.android", "com.mastodon.android", "com.deviantart.android.damobile",
            "com.patreon.android", "com.fansly.app", "com.vsco.cam", "com.weheartit"
        )

        val YT_SHORTS_IDS = listOf(
            "reel_recycler", "reel_player_page_container", "reel_watch_player", "reel_watch_fragment_root",
            "reel_player_underlay", "reel_progress_bar", "shorts_player", "shorts_container",
            "shorts_video_cell", "reel_player_overlay", "reel_dyn_container"
        ).map { "$YOUTUBE:id/$it" }

        /** The regular video player (not Shorts). */
        val YT_PLAYER_IDS = listOf(
            "player_view", "watch_player", "player_fragment_container", "watch_player_fragment"
        ).map { "$YOUTUBE:id/$it" }

        /** Where the current video's title is rendered. */
        val YT_TITLE_IDS = listOf(
            "title", "watch_title", "expandable_title", "video_title", "player_video_title"
        ).map { "$YOUTUBE:id/$it" }

        val YT_SEARCH_IDS = listOf("search_edit_text", "big_header_search_edit_text").map { "$YOUTUBE:id/$it" }

        // Instagram calls Reels "clips" internally. (Its "reel_viewer" is the STORIES viewer, so it
        // must NOT be matched here, or Stories would be blocked too.)
        val IG_REELS_IDS = listOf(
            "clips_viewer_view_pager", "clips_viewer_root", "root_clips_layout",
            "clips_video_container", "clips_swipe_refresh_container", "clips_viewer_media_container",
            "clips_tab_root"
        ).map { "$INSTAGRAM:id/$it" }

        /** Bottom-bar tab buttons to hide. */
        val YT_TAB_IDS = listOf("$YOUTUBE:id/shorts_pivot_item", "$YOUTUBE:id/pivot_shorts")
        val IG_TAB_IDS = listOf("$INSTAGRAM:id/clips_tab")

        val TIKTOK = setOf(
            "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
            "com.ss.android.ugc.aweme", "com.zhiliaoapp.musically.go"
        )

        /** Apps that route around the DNS filter. */
        val BYPASS_APPS = setOf(
            "org.torproject.torbrowser", "org.torproject.torbrowser_alpha",
            "org.torproject.android", "info.guardianproject.orfox",
            // Cloud-rendered / built-in-proxy browsers: pages load on a remote server, so the
            // phone's DNS filter never sees them.
            "com.cloudmosa.puffin", "com.cloudmosa.puffinFree", "com.cloudmosa.puffinIncognito",
            "com.cloudmosa.puffinTV", "com.aloha.browser", "com.aloha.browser.lite",
            // Built-in-VPN browser: its traffic never reaches the phone DNS filter.
            "com.norton.neo"
        )

        /**
         * Apps that create or switch to another user / space / work profile. LCKDN's filter only
         * runs in the main user, so everything there would be unfiltered. Closed on sight.
         * com.miui.securitycore hosts Xiaomi Second space and Dual apps.
         */
        val SPACE_APPS = setOf(
            "com.miui.securitycore", "com.miui.securityspace", "com.miui.dualspace",
            "com.oasisfeng.island", "com.oasisfeng.island.fdroid", "com.oasisfeng.insular",
            "net.typeblog.shelter", "com.lbe.parallel.intl", "com.parallel.space.lite",
            "com.parallel.space.pro", "com.excelliance.multiaccounts", "com.ludashi.dualspace",
            "com.samsung.knox.securefolder", "com.samsung.android.knox.containercore",
            "com.huawei.privatespace", "com.coloros.childrenspace", "com.oplus.securityspace"
        )

        /** Settings screens for second space, extra users, guests and work / private profiles. */
        val SPACE_PAGES = listOf(
            "second space", "create second space", "switch to second space", "go to second space",
            "dual apps", "app twin", "clone app", "parallel apps", "secure folder", "private space",
            "multiple users", "add user", "add guest", "switch to guest", "guest mode", "new user",
            "add new user", "work profile", "set up work profile",
            "második tér", "masodik ter", "második terület", "masodik terulet",
            "kettős alkalmazás", "kettos alkalmazas", "dupla alkalmazás", "dupla alkalmazas",
            "alkalmazásklón", "alkalmazasklon", "privát tér", "privat ter", "biztonságos mappa",
            "több felhasználó", "tobb felhasznalo", "felhasználó hozzáadása", "felhasznalo hozzaadasa",
            "vendég hozzáadása", "vendeg hozzaadasa", "váltás vendégre", "valtas vendegre",
            "vendég mód", "vendeg mod", "új felhasználó", "uj felhasznalo", "munkahelyi profil"
        )

        /** System surfaces that never show web pages; skipped by the in-app WebView check. */
        val NON_WEB = setOf(
            "com.android.systemui", "com.google.android.inputmethod.latin", "com.android.vending",
            "com.google.android.gms", "com.android.phone", "com.google.android.dialer",
            "com.android.server.telecom", "com.miui.home", "com.mi.android.globallauncher",
            "com.google.android.apps.nexuslauncher", "com.sec.android.app.launcher"
        )

        /** Launchers: their recents long-press menu can clear an app's cache directly. */
        val LAUNCHERS = setOf(
            "com.miui.home", "com.mi.android.globallauncher",
            "com.google.android.apps.nexuslauncher", "com.android.launcher3",
            "com.sec.android.app.launcher", "com.oneplus.launcher",
            "com.oppo.launcher", "com.coloros.launcher", "com.huawei.android.launcher",
            "com.vivo.launcher", "com.bbk.launcher2"
        )

        val SETTINGS = setOf(
            "com.android.settings", "com.android.settings.intelligence",
            "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.permissioncontroller", "com.android.permissioncontroller",
            // Xiaomi / POCO HyperOS & MIUI
            "com.miui.securitycenter", "com.miui.packageinstaller",
            "com.miui.powerkeeper", "com.miui.powercenter",
            "com.xiaomi.market", "com.miui.cleanmaster", "com.miui.guardprovider",
            // Samsung, Oppo/Realme/OnePlus, Vivo, Huawei
            "com.samsung.android.lool", "com.samsung.android.packageinstaller",
            "com.coloros.safecenter", "com.oplus.safecenter", "com.coloros.phonemanager",
            "com.iqoo.secure", "com.vivo.permissionmanager", "com.vivo.appfilter",
            "com.huawei.systemmanager", "com.android.settings.overlay",
            // Autostart / background / battery managers (Xiaomi, Samsung, Oppo, Vivo, Huawei)
            "com.miui.powerkeeper", "com.miui.permcenter", "com.miui.notification", "com.xiaomi.misettings",
            "com.miui.securityadd", "com.miui.battery", "com.samsung.android.sm.devicesecurity",
            "com.samsung.android.sm", "com.samsung.android.sm_cn", "com.oplus.battery",
            "com.coloros.oppoguardelf", "com.oplus.startupapp", "com.coloros.startupapp",
            "com.vivo.abe", "com.iqoo.powersaving", "com.huawei.powergenie"
        )

        /**
         * Pages that let an app be stopped from starting or running in the background (Xiaomi
         * "Autostart", battery saver / restrictions, "pause app activity"...). Turning these off
         * for LCKDN kills the filter, so while locked they can only be used to turn it back ON.
         */
        val BACKGROUND_PAGES = listOf(
            "autostart", "auto-start", "auto start", "auto-launch", "auto launch", "startup",
            "run in background", "background activity", "background running", "background usage",
            "background restriction", "battery saver", "battery optimi", "battery usage",
            "app battery", "no restrictions", "restricted", "unrestricted", "optimized",
            "pause app activity", "manage app if unused", "sleeping apps", "deep sleeping",
            "app launch", "power management",
            // Notification settings: with LCKDN's notifications off, the phone may kill it.
            "notification", "show notifications", "allow notifications", "értesítés", "ertesites",
            "automatikus indítás", "automatikus inditas", "automatikus indulás", "automatikus indulas",
            "háttér", "hatter", "akkumulátor", "akkumulator", "energiatakarék", "energiatakarek",
            "korlátozás", "korlatozas", "korlátlan", "korlatlan", "optimalizál", "optimalizal",
            "alkalmazástevékenység", "szüneteltet", "szuneteltet", "indítás", "inditas"
        )

        /**
         * Battery-saver / power-saving modes (Xiaomi "Ultra battery saver", Samsung "Maximum power
         * saving", stock "Battery Saver"...). They freeze background apps and can switch off the
         * VPN and accessibility service, which lets the filter be bypassed. Matched on any
         * settings page, whether or not LCKDN is mentioned on it.
         */
        val POWER_SAVE_TERMS = listOf(
            "ultra battery", "ultra power", "extreme battery", "extreme power", "super battery",
            "super power saving", "maximum power saving", "max power saving",
            // Hungarian "ultra" names
            "ultra akkumul", "ultra energia", "ultra takar"
        )

        /**
         * Hints in a window's package or class name that identify a battery-saver / power-saving
         * screen in ANY language and on any phone (Xiaomi "Ultra battery saver", Samsung "Maximum
         * power saving", stock "Battery Saver"...). Any such window is closed on sight.
         */
        val POWER_SAVE_WINDOW_HINTS = listOf(
            "superpower", "super_power", "supersave", "super_save", "ultrapower", "ultra_power",
            "ultrabattery", "ultra_battery", "extremepower", "extreme_power"
        )

        val DANGER = listOf(
            // English
            "force stop", "uninstall", "deactivate", "turn off", "clear storage", "clear data", "clear cache",
            "disconnect", "forget", "always-on", "stop lckdn", "use lckdn", "lckdn shortcut",
            "disable", "remove app", "app info",
            // Hungarian (accented and plain forms)
            "eltávolít", "eltavolit", "törlés", "torles", "letilt", "kikapcsol", "leállít",
            "leallit", "kényszerített leállítás", "kenyszeritett leallitas", "kényszerleállítás",
            "adatok törlése", "adatok torlese", "tárhely törlése", "gyorsítótár törlése", "cache törlése",
            "deaktivál", "deaktival",
            "alkalmazás eltávolítása", "eltávolítása"
        )

        val FIREFOX = setOf(
            "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix",
            "org.mozilla.focus", "org.mozilla.klar"
        )

        val BROWSERS: Map<String, List<String>> = buildMap {
            listOf(
                "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
                "com.brave.browser", "com.brave.browser_beta", "com.microsoft.emmx",
                "com.vivaldi.browser", "com.kiwibrowser.browser", "com.yandex.browser"
            ).forEach { put(it, listOf("url_bar", "search_box_text")) }
            listOf("org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix", "org.mozilla.focus")
                .forEach { put(it, listOf("mozac_browser_toolbar_url_view", "url_bar_title", "display_url", "mozac_browser_toolbar_edit_url_view")) }
            put("com.sec.android.app.sbrowser", listOf("location_bar_edit_text", "custom_tab_toolbar_url_bar_text"))
            put("com.sec.android.app.sbrowser.beta", listOf("location_bar_edit_text"))
            put("com.opera.browser", listOf("url_field"))
            put("com.opera.mini.native", listOf("url_field"))
            put("com.opera.gx", listOf("url_field"))
            put("com.duckduckgo.mobile.android", listOf("omnibarTextInput"))
            put("com.mi.globalbrowser", listOf("url"))
            put("com.UCMobile.intl", listOf("titlebar_url"))
            put("com.google.android.googlequicksearchbox", listOf("search_box", "googleapp_search_box"))
            // Read by page content only (their address-bar ids aren't known).
            put("com.android.browser", listOf("url", "url_bar", "title"))
            put("com.google.android.apps.searchlite", listOf("search_box"))
            put("com.ecosia.android", listOf("url_bar"))
            put("org.mozilla.klar", listOf("display_url", "mozac_browser_toolbar_url_view"))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var cover: TabCover? = null
    private var censor: CensorOverlay? = null
    /** Covers only LCKDN's own row on autostart / battery lists, so other apps stay settable. */
    private var rowCover: TabCover? = null
    private var editCover: TabCover? = null
    private var clearAllCover: TabCover? = null
    private val lastCheck = HashMap<String, Long>()
    private var lastAction = 0L

    /** Installed web browsers that LCKDN can't read. They are closed while locked in. */
    @Volatile private var otherBrowsers: Set<String> = emptySet()
    private var lastBrowserScan = 0L

    /** Battery saver / power-saving mode was switched on: try to switch it straight back off. */
    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            revertPowerSave()
        }
    }

    /**
     * Turns battery saver back off while locked in. Needs the one-time permission
     * WRITE_SECURE_SETTINGS (granted over adb); without it this does nothing and the settings
     * page / tile blocks remain the protection. Best effort: some OEM "ultra" modes use their
     * own switch rather than Android's standard one.
     */
    private fun revertPowerSave() {
        if (!Prefs.isLocked(this)) return
        // Only Ultra battery saver is switched back off; the simple battery saver is left alone.
        if (!Prefs.xiaomiUltraOn(this)) return
        // Xiaomi / HyperOS Ultra battery saver ("SuperPower"). The flag lives in the system table,
        // which also needs the WRITE_SETTINGS app-op (granted over adb together with the other one).
        for (key in listOf("power_supersave_mode_open", "superpower_switching_state")) {
            try {
                Settings.System.putInt(contentResolver, key, 0)
            } catch (_: Exception) {
            }
        }
        try {
            Settings.Secure.putInt(contentResolver, "pc_security_center_super_power_mode_enter_local", 0)
        } catch (_: Exception) {
        }
        performGlobalAction(GLOBAL_ACTION_HOME)
        toast(getString(R.string.tamper_blocked))
    }

    /**
     * Watches the system settings Xiaomi / Android flip when battery saver or Ultra battery saver
     * is switched on, and the Quick Settings tile list. Reacts the instant they change, instead
     * of waiting for the next watchdog tick, so there is no timing window to slip through.
     */
    private val powerObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            revertPowerSave()
            scrubPowerTiles()
        }
    }

    private fun registerPowerObservers() {
        try {
            val cr = contentResolver
            cr.registerContentObserver(Settings.System.getUriFor("power_supersave_mode_open"), false, powerObserver)
            cr.registerContentObserver(Settings.System.getUriFor("superpower_switching_state"), false, powerObserver)
            cr.registerContentObserver(Settings.Secure.getUriFor("pc_security_center_super_power_mode_enter_local"), false, powerObserver)
            cr.registerContentObserver(Settings.Secure.getUriFor("sysui_qs_tiles"), false, powerObserver)
        } catch (_: Exception) {
        }
    }

    /**
     * Keeps the battery-saver and Ultra battery saver tiles out of Quick Settings altogether, so
     * there is nothing to tap. Needs the adb grant; if the system re-adds them they are removed
     * again within a few seconds.
     */
    private fun scrubPowerTiles() {
        if (!Prefs.isLocked(this) || !canRevertPowerSave()) return
        try {
            val tiles = Settings.Secure.getString(contentResolver, "sysui_qs_tiles") ?: return
            val kept = tiles.split(",").filterNot {
                val t = it.lowercase()
                t.contains("superpower")
            }
            if (kept.size != tiles.split(",").size) {
                Settings.Secure.putString(contentResolver, "sysui_qs_tiles", kept.joinToString(","))
            }
        } catch (_: Exception) {
        }
    }

    private var watchdogTicks = 0

    private val watchdog = object : Runnable {
        override fun run() {
            // The reconnect check runs every 200ms; the heavier housekeeping
            // (policy re-assert, tile scrub) only every ~5s.
            Protection.ensureRunning(this@GuardAccessibilityService)
            if (++watchdogTicks % 20 == 0) {
                com.lckdn.app.DeviceOwner.syncAppsControl(this@GuardAccessibilityService)
                scrubPowerTiles()
                revertPowerSave()
                Notifications.refreshStatusIfDue(this@GuardAccessibilityService)
                if (SystemClock.uptimeMillis() - lastBrowserScan > 60_000) scanBrowsers()
            }
            handler.postDelayed(this, 250L)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        cover = TabCover(this)
        censor = CensorOverlay(this)
        rowCover = TabCover(this)
        editCover = TabCover(this)
        clearAllCover = TabCover(this)
        try {
            registerReceiver(powerSaveReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
        } catch (_: Exception) {
        }
        registerPowerObservers()
        scanBrowsers()
        handler.removeCallbacks(watchdog)
        handler.post(watchdog)
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchdog)
        try {
            unregisterReceiver(powerSaveReceiver)
        } catch (_: Exception) {
        }
        try {
            contentResolver.unregisterContentObserver(powerObserver)
        } catch (_: Exception) {
        }
        cover?.hide()
        editCover?.hide()
        clearAllCover?.hide()
        censor?.hide()
        rowCover?.hide()
        super.onDestroy()
    }

    override fun onInterrupt() {
        cover?.hide()
        rowCover?.hide()
        censor?.hide()
    }

    private var lastEnsure = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        // Any interaction at all re-checks the filter (throttled): if the VPN was
        // just killed, the very next tap/scroll/window change restarts it, so
        // there is no usable unfiltered window to slip through.
        val t = SystemClock.uptimeMillis()
        if (!com.lckdn.app.vpn.BlockerVpnService.running || t - lastEnsure > 250L) {
            lastEnsure = t
            Protection.ensureRunning(this)
        }
        if (!Prefs.isLocked(this)) {
            cover?.hide()
            return
        }
        val pkg = event.packageName?.toString() ?: return

        // Taps are only interesting inside the system UI (Control Center); ignore them elsewhere.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED) {
            if (pkg == SYSTEM_UI) handleSystemUiClick(event)
            return
        }

        // Another app came to the front: take the tab cover down.
        val covered = cover?.coveredPackage
        if (covered != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val front = rootInActiveWindow?.packageName?.toString()
            if (front != null && front != covered) cover?.hide()
        }
        val rowCovered = rowCover?.coveredPackage
        if (rowCovered != null && event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val front = rootInActiveWindow?.packageName?.toString()
            if (front != null && front != rowCovered) rowCover?.hide()
        }

        if (pkg !in LAUNCHERS) {
            clearAllCover?.hide()
        } else if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString()?.lowercase().orEmpty()
            if (cls.contains("recent") || cls.contains("overview") || cls.contains("task")) {
                val dm = resources.displayMetrics
                clearAllCover?.show(
                    pkg,
                    Rect(
                        (dm.widthPixels * 0.32f).toInt(), (dm.heightPixels * 0.86f).toInt(),
                        (dm.widthPixels * 0.68f).toInt(), dm.heightPixels
                    ),
                    0xFF000000.toInt()
                )
            }
        }
        if (pkg == packageName) return
        if (pkg != SYSTEM_UI && isPowerSaveWindow(pkg, event)) {
            // No cooldown, no text needed: the window's own name gives it away.
            rowCover?.hide()
            lastAction = SystemClock.uptimeMillis()
            performGlobalAction(GLOBAL_ACTION_BACK)
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast(getString(R.string.tamper_blocked))
            return
        }
        if (pkg == SYSTEM_UI) {
            if (editScreenShowing()) {
                // HOME first so the screen is gone as fast as possible, then BACK.
                performGlobalAction(GLOBAL_ACTION_HOME)
                performGlobalAction(GLOBAL_ACTION_BACK)
                val t = SystemClock.uptimeMillis()
                if (t - lastShadeToast > 3_000) {
                    lastShadeToast = t
                    toast(getString(R.string.tamper_blocked))
                }
                return
            }
            coverEditFast()
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && isEditScreen(event)) {
                closeShade()
                return
            }
            checkShadeTiles()
            checkVpnDisconnectedNotification()
            checkNotificationShade()
            return
        }
        if (!isInteresting(pkg)) {
            // Any other app: if it is showing a web page (an in-app browser / WebView), read it.
            checkInAppWebView(pkg)
            return
        }

        // Uninstall / force-stop / deactivate screens must be reacted to on EVERY event with no
        // cooldown, otherwise they can be won by spamming the screen open faster than the guard.
        val isTamper = pkg in SETTINGS || pkg in LAUNCHERS || pkg in BYPASS_APPS || pkg in SPACE_APPS || pkg == VPN_DIALOGS

        val now = SystemClock.uptimeMillis()
        val frequent = event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED
        if (!isTamper && frequent) {
            // Browsers (Firefox above all) slow down and crash if their page tree is read too
            // often, so they are checked less frequently than other apps.
            val gap = when {
                pkg in FIREFOX -> 1000L
                isBrowser(pkg) -> 800L
                else -> 300L
            }
            if (now - (lastCheck[pkg] ?: 0L) < gap) return
            lastCheck[pkg] = now
        }

        // Tab-cover must never be able to throw past this point, or it would stop the
        // Shorts / Reels blocking below from ever running.
        if (pkg == YOUTUBE || pkg == INSTAGRAM || pkg in FACEBOOK) {
            try {
                updateTabCover()
            } catch (_: Exception) {
                cover?.hide()
            }
        }
        if (!isTamper && now - lastAction < 600) return

        // Whole-app blocks don't need the view tree.
        if (pkg in BYPASS_APPS) return act(GLOBAL_ACTION_HOME, getString(R.string.app_blocked))
        if (pkg in SPACE_APPS) {
            performGlobalAction(GLOBAL_ACTION_BACK)
            return act(GLOBAL_ACTION_HOME, getString(R.string.space_blocked))
        }
        if (pkg in TIKTOK && Prefs.flag(this, Prefs.BLOCK_TIKTOK)) {
            return act(GLOBAL_ACTION_HOME, getString(R.string.app_blocked))
        }
        if (pkg in SOCIAL_APPS && Prefs.flag(this, Prefs.BLOCK_SOCIAL)) {
            return act(GLOBAL_ACTION_HOME, getString(R.string.app_blocked))
        }

        val root = rootInActiveWindow ?: return
        val rootPkg = root.packageName?.toString() ?: pkg
        try {
            when {
                rootPkg == YOUTUBE -> {
                    if (Prefs.flag(this, Prefs.BLOCK_SHORTS) && !shortsReelsAllowedNow() &&
                        (hasVisibleId(root, YT_SHORTS_IDS) || isImmersiveShortVideo(root, "short"))
                    ) {
                        act(GLOBAL_ACTION_BACK, getString(R.string.shorts_blocked))
                    } else {
                        checkYouTube(root)
                    }
                }

                rootPkg == INSTAGRAM && Prefs.flag(this, Prefs.BLOCK_REELS) && !shortsReelsAllowedNow() ->
                    // clips_* ids only. No "reel" content fallback here, since Instagram Stories
                    // are also internally "reels" and must stay usable.
                    if (hasFullScreenId(root, IG_REELS_IDS)) {
                        act(GLOBAL_ACTION_BACK, getString(R.string.reels_blocked))
                    } else {
                        checkFeedApp(root)
                    }

                rootPkg == INSTAGRAM -> checkFeedApp(root)

                rootPkg in FACEBOOK && Prefs.flag(this, Prefs.BLOCK_REELS) -> {
                    if (!shortsReelsAllowedNow() && isImmersiveReel(root)) act(GLOBAL_ACTION_BACK, getString(R.string.reels_blocked))
                    else checkFeedApp(root)
                }

                rootPkg in FACEBOOK -> checkFeedApp(root)

                rootPkg in FEED_APPS -> checkFeedApp(root)

                isBrowser(rootPkg) -> checkBrowser(root, rootPkg)

                rootPkg == VPN_DIALOGS -> {
                    if (!collectText(root).contains("lckdn")) act(GLOBAL_ACTION_BACK, getString(R.string.vpn_blocked))
                }

                rootPkg in SETTINGS -> checkTamper(root)

                rootPkg in LAUNCHERS -> checkLauncherTamper(root)
            }
        } catch (_: Exception) {
            // The view tree can change under us; just wait for the next event.
        }
    }

    /** Covers the Shorts / Reels tab button while that app is on screen. */
    private fun updateTabCover() {
        val c = cover ?: return
        val root = rootInActiveWindow ?: return
        val front = root.packageName?.toString() ?: return
        val (label, ids, dark, enabled) = when {
            front == YOUTUBE -> TabSpec("Shorts", YT_TAB_IDS, 0xFF0F0F0F.toInt(), Prefs.flag(this, Prefs.BLOCK_SHORTS) && !shortsReelsAllowedNow())
            front == INSTAGRAM -> TabSpec("Reels", IG_TAB_IDS, 0xFF000000.toInt(), Prefs.flag(this, Prefs.BLOCK_REELS) && !shortsReelsAllowedNow())
            front in FACEBOOK -> TabSpec("Reels", emptyList(), 0xFF18191A.toInt(), Prefs.flag(this, Prefs.BLOCK_REELS) && !shortsReelsAllowedNow())
            else -> return
        }
        if (!enabled) {
            c.hide()
            return
        }
        val bounds = findTabBounds(root, label, ids)
        if (bounds == null) c.hide() else c.show(front, bounds, dark)
    }

    private data class TabSpec(val label: String, val ids: List<String>, val dark: Int, val enabled: Boolean)

    /** Bounds of a bottom-bar tab: by view id first, then by its label/description. */
    private fun findTabBounds(root: AccessibilityNodeInfo, label: String, ids: List<String>): Rect? {
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels
        val screenH = dm.heightPixels
        val candidates = ids.flatMap { root.findAccessibilityNodeInfosByViewId(it).orEmpty() } +
            root.findAccessibilityNodeInfosByText(label).orEmpty()
        for (node in candidates) {
            if (!node.isVisibleToUser) continue
            val matchesLabel = node.viewIdResourceName in ids ||
                node.text?.toString().equals(label, ignoreCase = true) ||
                node.contentDescription?.toString()?.startsWith(label, ignoreCase = true) == true
            if (!matchesLabel) continue
            var target: AccessibilityNodeInfo = node
            var hops = 0
            while (!target.isClickable && hops < 3) {
                target = target.parent ?: break
                hops++
            }
            val r = Rect()
            target.getBoundsInScreen(r)
            val inBottomBar = r.centerY() > screenH * 0.78f
            val tabSized = r.width() in 1 until screenW / 2 && r.height() in 1 until screenH / 6
            if (inBottomBar && tabSized) return r
        }
        return null
    }

    /** A battery-saver / power-saving screen, recognised by its package or window class name. */
    private fun isPowerSaveWindow(pkg: String, event: AccessibilityEvent): Boolean {
        val name = (pkg + "/" + (event.className?.toString() ?: "")).lowercase()
        // Our own settings-related apps and the launcher/keyboard are never power-saver screens.
        return POWER_SAVE_WINDOW_HINTS.any { name.contains(it) }
    }

    private fun isInteresting(pkg: String) =
        pkg == YOUTUBE || pkg == INSTAGRAM || pkg == VPN_DIALOGS || pkg in TIKTOK ||
            pkg in FACEBOOK || pkg in FEED_APPS || pkg in SOCIAL_APPS || pkg in BYPASS_APPS ||
            pkg in SETTINGS || pkg in LAUNCHERS || pkg in SPACE_APPS || isBrowser(pkg)

    /** Known browsers, every app that opens web links like a browser, and anything named "browser". */
    private fun isBrowser(pkg: String) =
        pkg in BROWSERS || pkg in otherBrowsers || pkg.contains("browser", ignoreCase = true)

    /** Visible texts from one screen scan, plus whether it looks like a chat surface. */
    private data class ScreenScan(
        val texts: List<String>,
        val hasMessageComposer: Boolean,
        val hasChatMarker: Boolean
    )

    /**
     * Visible text only, one entry per node, editable fields excluded.
     *
     * The old check concatenated the whole view tree — hidden nodes, the user's own
     * draft, usernames, channel lists and every message on screen — into one blob,
     * so two weak words in two different messages, or a word in a screen that was
     * not even showing, closed the app. Each post / message / label now stands or
     * falls on its own text.
     */
    private fun scanScreen(root: AccessibilityNodeInfo): ScreenScan {
        val texts = ArrayList<String>()
        var hasMessageComposer = false
        var hasChatMarker = false
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < 600) {
            val node = stack.removeLast()
            seen++
            if (node.isVisibleToUser) {
                val id = node.viewIdResourceName
                if (FeedGuardPolicy.isChatViewId(id)) hasChatMarker = true
                if (node.isEditable) {
                    if (FeedGuardPolicy.isMessageComposer(
                            id, node.hintText?.toString(), node.contentDescription?.toString()
                        )
                    ) hasMessageComposer = true
                } else if (!node.isPassword) {
                    val text = listOfNotNull(
                        node.text?.toString(), node.contentDescription?.toString()
                    ).joinToString("\n").trim()
                    if (text.isNotEmpty()) {
                        val lower = text.lowercase()
                        texts.add(lower)
                        if (FeedGuardPolicy.isChatHeader(lower)) hasChatMarker = true
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return ScreenScan(texts, hasMessageComposer, hasChatMarker)
    }

    /**
     * Reddit, X, Telegram and other feed apps: clear explicit searches, close explicit posts by
     * their visible text, and back out of "sensitive / 18+" gates. Chat surfaces (Instagram
     * Direct, Discord, Messenger) use the narrower chat rule in [FeedGuardPolicy] so normal
     * conversation is not falsely blocked. Image-only content with no text cannot be read by
     * accessibility, so this is a strong filter, not a perfect one.
     */
    private fun checkFeedApp(root: AccessibilityNodeInfo) {
        val pkg = root.packageName?.toString().orEmpty()
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (focused?.isEditable == true) {
            // Only a search field is cleared. A message / comment / reply draft is the
            // user's own text: wiping it because it contains a flagged word (common
            // slang included) was a false block, not a search. An unlabelled field
            // keeps the old behaviour, so an unknown app's search box stays covered.
            val isDraft = FeedGuardPolicy.isDraftComposer(
                focused.viewIdResourceName,
                focused.hintText?.toString(),
                focused.contentDescription?.toString()
            )
            val typed = focused.text?.toString()
            if (!isDraft && typed != null && Blocklist.isExplicitText(typed)) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                // Name the matched terms so a false positive can be reported and fixed.
                toast(getString(R.string.search_blocked) + " · " + Blocklist.explain(typed))
                lastAction = SystemClock.uptimeMillis()
                return
            }
        }
        val scan = scanScreen(root)
        val chatSurface = pkg in ALWAYS_CHAT_APPS ||
            (pkg in CHAT_SURFACE_APPS && (scan.hasMessageComposer || scan.hasChatMarker))
        if (chatSurface) {
            // Chat (Instagram Direct, Discord, Messenger): normal conversation
            // stays usable. Only a precise age gate for the whole space, or a
            // clearly explicit message (adult link / two strong terms), closes it.
            if (pkg == "com.discord") {
                FeedGuardPolicy.discordNsfwTitleIn(scan.texts)?.let { title ->
                    blockPage(getString(R.string.content_blocked), "chat · $pkg · $title")
                    return
                }
            }
            FeedGuardPolicy.chatGateOnScreen(scan.texts)?.let { gate ->
                blockPage(getString(R.string.content_blocked), "chat · $pkg · $gate")
                return
            }
            for (text in scan.texts) {
                if (Blocklist.isExplicitChatMessage(text)) {
                    blockPage(
                        getString(R.string.content_blocked),
                        "chat · $pkg · ${Blocklist.explain(text)}"
                    )
                    return
                }
            }
            return
        }
        // Adult / OnlyFans-type Instagram profiles: the profile's own text
        // funnel (markers, or a subscribe/link cue beside an adult cue on a
        // profile screen) closes it, even when no explicit keyword appears.
        // Normal model / influencer profiles without adult markers stay open,
        // and DMs keep the chat rule above.
        if (pkg == INSTAGRAM) {
            FeedGuardPolicy.adultCreatorProfileIn(scan.texts)?.let { marker ->
                blockPage(
                    getString(R.string.content_blocked),
                    "instagram profile · $pkg · $marker"
                )
                return
            }
        }
        for (text in scan.texts) {
            val gate = FeedGuardPolicy.feedGateIn(text)
            if (gate != null || Blocklist.isExplicitFeedContent(text)) {
                blockPage(
                    getString(R.string.content_blocked),
                    "feed · $pkg · ${gate ?: Blocklist.explain(text)}"
                )
                return
            }
        }
    }

    /**
     * Facebook hides its view ids, so a Reel is recognised by its full-screen immersive video:
     * a tall node (most of the screen) whose description mentions a reel or its overlay controls.
     */
    private fun isImmersiveReel(root: AccessibilityNodeInfo): Boolean = isImmersiveShortVideo(root, "reel")

    /**
     * A full-screen vertical short-video player, recognised by a tall node (most of the screen)
     * whose description mentions the feed name ([keyword] = "reel" or "short"). Used as a fallback
     * when the app's view ids change, and for apps (Facebook) that hide their ids entirely.
     */
    private fun isImmersiveShortVideo(root: AccessibilityNodeInfo, keyword: String): Boolean {
        val screenH = resources.displayMetrics.heightPixels
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        var tallVideo = false
        var words = 0
        val rect = Rect()
        while (stack.isNotEmpty() && seen < 500) {
            val node = stack.removeLast()
            seen++
            val desc = (node.contentDescription?.toString() ?: node.text?.toString())?.lowercase()
            if (desc != null && node.isVisibleToUser) {
                node.getBoundsInScreen(rect)
                val tall = rect.height() > screenH * 0.6f
                if (tall && (desc.contains(keyword) || (node.className?.contains("TextureView") == true))) tallVideo = true
                if (desc.contains(keyword)) words++
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return tallVideo && words >= 1
    }

    /**
     * On a real school day (Mon–Fri, not a public holiday or school break) between 07:00 and 14:10,
     * Shorts and Reels are allowed, if the user turned that exception on. On weekends, holidays,
     * breaks (autumn / winter / spring / summer) and outside those hours they stay blocked — and
     * everything else (porn, etc.) stays blocked at all times.
     */
    private fun shortsReelsAllowedNow(): Boolean {
        if (!Prefs.flag(this, Prefs.ALLOW_SHORTS_SCHOOL)) return false
        if (!com.lckdn.app.Holidays.isSchoolDay(java.time.LocalDate.now())) return false
        val now = java.time.LocalTime.now()
        return !now.isBefore(java.time.LocalTime.of(7, 0)) && !now.isAfter(java.time.LocalTime.of(14, 10))
    }

    /**
     * Like [hasVisibleId], but only counts a view that fills most of the screen. A real Reels
     * viewer is full-screen; a small Reel preview inside the feed, Stories or a DM is not, so
     * those no longer kick you out of the app.
     */
    private fun hasFullScreenId(root: AccessibilityNodeInfo, ids: List<String>): Boolean {
        val minHeight = resources.displayMetrics.heightPixels * 0.6f
        val rect = Rect()
        return ids.any { id ->
            root.findAccessibilityNodeInfosByViewId(id)?.any { node ->
                if (!node.isVisibleToUser) return@any false
                node.getBoundsInScreen(rect)
                rect.height() > minHeight
            } == true
        }
    }

    private fun hasVisibleId(root: AccessibilityNodeInfo, ids: List<String>): Boolean =
        ids.any { id ->
            root.findAccessibilityNodeInfosByViewId(id)?.any { it.isVisibleToUser } == true
        }

    /** Clears explicit YouTube searches and closes any video whose title is explicit. */
    private fun checkYouTube(root: AccessibilityNodeInfo) {
        // Explicit search query: clear it in place.
        for (id in YT_SEARCH_IDS) {
            for (node in root.findAccessibilityNodeInfosByViewId(id).orEmpty()) {
                val text = node.text?.toString()?.takeIf { it.isNotBlank() } ?: continue
                if (!Blocklist.isExplicitText(text)) continue
                if (node.isEditable) {
                    val args = Bundle().apply {
                        putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                    }
                    node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                    toast(getString(R.string.search_blocked) + " · " + Blocklist.explain(text))
                    lastAction = SystemClock.uptimeMillis()
                } else {
                    act(GLOBAL_ACTION_BACK, getString(R.string.search_blocked))
                }
                return
            }
        }
        // Watching a regular video: if its title is explicit, leave the player.
        if (hasVisibleId(root, YT_PLAYER_IDS)) {
            val title = firstTextOf(root, YT_TITLE_IDS)
            if (title != null && Blocklist.isExplicitText(title)) {
                blockPage(getString(R.string.video_blocked), "youtube · ${Blocklist.explain(title)}")
            }
        }
    }

    private fun firstTextOf(root: AccessibilityNodeInfo, ids: List<String>): String? {
        for (id in ids) {
            for (node in root.findAccessibilityNodeInfosByViewId(id).orEmpty()) {
                if (!node.isVisibleToUser) continue
                val text = (node.text ?: node.contentDescription)?.toString()?.takeIf { it.isNotBlank() }
                if (text != null) return text
            }
        }
        return null
    }

    private fun checkBrowser(root: AccessibilityNodeInfo, pkg: String) {
        // e-KRÉTA apps can register as link handlers and land here; their login is trusted.
        if (isSchoolApp(pkg)) return
        // Strict mode is always on while locked: words in addresses and searches count, not only
        // known sites, and the rendered page itself is read.
        val blockSocial = Prefs.flag(this, Prefs.BLOCK_SOCIAL)
        var url: String? = null
        val bar = addressBarNodes(root, pkg)
        // The school system (e-KRÉTA) is trusted: if the browser shows its address anywhere in
        // its own toolbar, the page is not scanned for words at all.
        if (bar.any {
                Blocklist.isTrustedHost(it.text?.toString().orEmpty()) ||
                    Blocklist.isTrustedHost(it.contentDescription?.toString().orEmpty())
            }
        ) return
        for (node in bar) {
            val text = node.text?.toString()?.takeIf { it.isNotBlank() } ?: continue
            if (url == null) url = text
            if (blockSocial && Blocklist.isSocialHost(text)) {
                return blockPage(getString(R.string.page_blocked), "social site · $pkg")
            }
            if (Blocklist.isUnsafeMediaSearch(text)) {
                return blockPage(getString(R.string.page_blocked), "unsafe image search · $pkg")
            }
            if (!Blocklist.isExplicitText(text)) continue
            if (node.isFocused && node.isEditable) {
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                }
                node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
                toast(getString(R.string.search_blocked))
                lastAction = SystemClock.uptimeMillis()
            } else {
                blockPage(getString(R.string.page_blocked), "address · $pkg · ${Blocklist.explain(text)}")
            }
            return
        }
        // Read the rendered page (title, visible text, image alt text), so explicit pages, image
        // results and NSFW posts are closed even on sites the domain list doesn't know.
        // Each visible node is judged on its own, exactly like a feed post: the old
        // check glued the whole page — hidden nodes, menus, footer, cookie banner
        // and article — into one blob, so two innocent words in two unrelated
        // corners of an ordinary page, or a word in text that was not even
        // showing, closed the site and made it unusable.
        val scan = scanScreen(root)
        // Reddit's NSFW markers are strict, but only on Reddit itself: an article
        // elsewhere that merely mentions Reddit and the word "nsfw" is not Reddit.
        if (url != null && Blocklist.isRedditHost(url) &&
            Blocklist.isRedditNsfw(url + "\n" + scan.texts.joinToString("\n"))
        ) {
            return blockPage(getString(R.string.page_blocked), "reddit nsfw · $pkg")
        }
        for (text in scan.texts) {
            val g = FeedGuardPolicy.pageGateIn(text)
            if (g != null || Blocklist.isExplicitWebPageNode(text)) {
                blockPage(
                    getString(R.string.page_blocked),
                    "page · $pkg · url=${url ?: "?"} · ${g ?: Blocklist.explain(text)}"
                )
                return
            }
        }
    }

    /**
     * The address bar (and search box) of any browser: by its known view id first, then by
     * looking for an editable field or a view whose id names a URL / address / omnibox, so
     * browsers LCKDN has never seen are read too.
     */
    private fun addressBarNodes(root: AccessibilityNodeInfo, pkg: String): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        for (id in BROWSERS[pkg].orEmpty()) {
            root.findAccessibilityNodeInfosByViewId("$pkg:id/$id")?.let { out.addAll(it) }
        }
        // Known address bar showing an address: no need to walk the tree (keeps it responsive).
        if (out.any { URL_LIKE.matches(it.text?.toString()?.trim()?.lowercase().orEmpty()) }) return out
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < 500) {
            val node = stack.removeLast()
            seen++
            val id = node.viewIdResourceName?.lowercase()
            val looksLikeBar = id != null && ADDRESS_ID_HINTS.any { id.contains(it) }
            val t = node.text?.toString()
            val d = node.contentDescription?.toString()
            val looksLikeUrl = (t != null && URL_LIKE.matches(t.trim().lowercase())) ||
                (d != null && URL_LIKE.matches(d.trim().lowercase()))
            if ((looksLikeBar || node.isEditable) && !t.isNullOrBlank()) out.add(node)
            else if (looksLikeUrl) out.add(node)
            // Don't descend into the web page itself here; that is read separately.
            if (isWebContent(node)) continue
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return out
    }

    /** Text shaped like a web address ("idp.e-kreta.hu/...", "https://x.com"), no spaces. */
    private val URL_LIKE = Regex("^(https?://)?([a-z0-9-]+\\.)+[a-z]{2,}(:[0-9]+)?(/\\S*)?$")

    private val ADDRESS_ID_HINTS = listOf(
        "url", "address", "omnibox", "location", "search_box", "searchbox", "search_edit",
        "search_src", "titlebar", "title_bar", "toolbar_text", "query"
    )

    /**
     * In-app browsers (links opened inside Gmail, Messenger, Discord, Snapchat, news apps...)
     * render in a WebView. If any app shows one, its page is read and closed when explicit.
     */
    private fun checkInAppWebView(pkg: String) {
        if (pkg in NON_WEB || pkg.contains("launcher") || pkg.contains("inputmethod") ||
            pkg.contains("keyboard") || isSchoolApp(pkg)
        ) return
        val now = SystemClock.uptimeMillis()
        if (now - (lastCheck[pkg] ?: 0L) < 300 || now - lastAction < 600) return
        lastCheck[pkg] = now
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != pkg) return
            val web = findWebView(root) ?: return
            // Visible nodes only, each judged on its own — same rule as a browser
            // page. Gluing the whole WebView (hidden nodes included) into one blob
            // let unrelated innocent words combine into a false block, and a page
            // that merely mentioned Reddit next to the word "explicit" was closed
            // as if it were Reddit NSFW. A real NSFW badge or age gate is its own
            // visible label node and still blocks below.
            val scan = scanScreen(web)
            for (text in scan.texts) {
                val g = FeedGuardPolicy.pageGateIn(text)
                if (g != null || Blocklist.isExplicitWebPageNode(text)) {
                    blockPage(
                        getString(R.string.page_blocked),
                        "in-app · $pkg · ${g ?: Blocklist.explain(text)}"
                    )
                    return
                }
            }
        } catch (_: Exception) {
        }
    }

    /** A rendered web page: Android WebView (Chrome engine) or GeckoView (Firefox engine). */
    private fun isWebContent(node: AccessibilityNodeInfo): Boolean {
        val c = node.className?.toString() ?: return false
        return c.contains("WebView") || c.contains("GeckoView", ignoreCase = true)
    }

    private val SYSTEM_UI = "com.android.systemui"

    /** "Turn off notifications" controls shown when a notification is long-pressed / swiped. */
    private val SHADE_DANGER = listOf(
        "turn off notifications", "stop notifications", "don't show notifications",
        "dont show notifications", "block notifications", "disable notifications",
        "értesítések kikapcsolása", "ertesitesek kikapcsolasa", "értesítések letiltása",
        "ertesitesek letiltasa", "ne jelenjenek meg", "értesítések leállítása",
        "ertesitesek leallitasa"
    )

    /**
     * The notification shade: long-pressing or swiping LCKDN's notification offers to turn its
     * notifications off (which lets the phone kill the filter). Close those controls.
     */
    private var lastVpnNotifAction = 0L

    /**
     * Android's "Disconnected from always-on VPN" notification: pressing or
     * holding it fast opens VPN settings and delays reconnection. It cannot
     * be made unpressable or hidden (it is the system's, incl. on the lock
     * screen, where no overlay can sit), so the moment it is visible while
     * locked the filter reconnects immediately (no throttle) and the shade
     * is closed, so a press/hold has nothing to hold onto.
     */
    private fun checkVpnDisconnectedNotification() {
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != SYSTEM_UI) return
            val text = collectText(root, limit = 400)
            if (!TamperPolicy.isVpnDisconnectedNotification(text)) return
            Protection.ensureRunning(this)
            val now = SystemClock.uptimeMillis()
            if (now - lastVpnNotifAction > 1_000) {
                lastVpnNotifAction = now
                lastAction = now
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        } catch (_: Exception) {
        }
    }

    private fun checkNotificationShade() {
        val now = SystemClock.uptimeMillis()
        if (now - (lastCheck[SYSTEM_UI] ?: 0L) < 200) return
        lastCheck[SYSTEM_UI] = now
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != SYSTEM_UI) return
            val labels = root.findAccessibilityNodeInfosByText("LCKDN").orEmpty()
            if (labels.none { it.isVisibleToUser }) return
            val text = collectText(root, limit = 400)
            if (SHADE_DANGER.any { text.contains(it) }) {
                lastAction = now
                performGlobalAction(GLOBAL_ACTION_BACK)
                toast(getString(R.string.tamper_blocked))
            }
        } catch (_: Exception) {
        }
    }

    private val schoolAppCache = HashMap<String, Boolean>()

    /**
     * e-KRÉTA school apps (official and the Filc / reFilc clients). Their built-in login page is
     * the trusted school system, so it is not scanned. Recognised by package or by the app's
     * name on the phone. Only in-app pages of these apps; browsers are filtered as always.
     */
    private fun isSchoolApp(pkg: String): Boolean = schoolAppCache.getOrPut(pkg) {
        if (pkg.contains("kreta") || pkg.contains("filc")) return@getOrPut true
        val label = try {
            val info = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(info).toString()
        } catch (_: Exception) {
            ""
        }
        val l = java.text.Normalizer.normalize(label.lowercase(), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        l.contains("kreta") || l.contains("filc")
    }

    private fun findWebView(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < 400) {
            val node = stack.removeLast()
            seen++
            if (isWebContent(node) && node.isVisibleToUser) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return null
    }

    /**
     * Every installed app that opens any web address is a browser, and is filtered like one.
     */
    private fun scanBrowsers() {
        lastBrowserScan = SystemClock.uptimeMillis()
        try {
            val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://lckdn-probe.example/"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val found = packageManager.queryIntentActivities(probe, PackageManager.MATCH_ALL)
                .mapNotNull { it.activityInfo?.packageName }
                .filter {
                    it != packageName && it !in BROWSERS && it !in SETTINGS && it != "android" &&
                        it != YOUTUBE && it != INSTAGRAM && it !in FACEBOOK && it !in FEED_APPS &&
                        !it.contains("intentresolver") && !it.contains("resolver")
                }
                .toSet()
            otherBrowsers = found
        } catch (_: Exception) {
        }
    }

    /**
     * The recents long-press menu can clear LCKDN's cache without ever opening
     * Settings, which kills the VPN service. If that menu is up for LCKDN,
     * leave immediately. Other apps' menus and the plain recents list stay open.
     */
    private fun checkLauncherTamper(root: AccessibilityNodeInfo) {
        val text = collectText(root)
        if (TamperPolicy.isClearTamper(text)) {
            lastAction = SystemClock.uptimeMillis()
            performGlobalAction(GLOBAL_ACTION_BACK)
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast(getString(R.string.tamper_blocked))
            return
        }
        // Recents list: cover the clear-all X at the bottom so it cannot be
        // pressed while locked — pressing it kills LCKDN and disconnects the
        // VPN (the "Disconnected from always-on VPN" notification). HyperOS
        // gives no way to remove the button, so an invisible tap-eating cover
        // sits exactly over it; the rest of recents stays usable.
        if (TamperPolicy.isRecentsScreen(text)) {
            val dm = resources.displayMetrics
            val w = dm.widthPixels
            val h = dm.heightPixels
            val bounds = findClearAllBounds(root) ?: Rect(
                (w * 0.32f).toInt(), (h * 0.86f).toInt(),
                (w * 0.68f).toInt(), h
            )
            clearAllCover?.show(root.packageName?.toString() ?: "launcher", bounds, 0xFF000000.toInt())
        } else {
            clearAllCover?.hide()
        }
    }

    /** Exact bounds of the recents clear-all button, if its label is exposed. */
    private fun findClearAllBounds(root: AccessibilityNodeInfo): Rect? {
        for (term in TamperPolicy.CLEAR_ALL_TERMS) {
            for (node in root.findAccessibilityNodeInfosByText(term).orEmpty()) {
                if (!node.isVisibleToUser) continue
                val r = Rect()
                node.getBoundsInScreen(r)
                if (!r.isEmpty) return r
            }
        }
        return null
    }

    private fun checkTamper(root: AccessibilityNodeInfo) {
        if (guardPowerSave(root)) return
        val text = collectText(root)
        val aboutUs = text.contains("lckdn")

        // Autostart / background / battery pages that show LCKDN.
        //  - A list of many apps: only LCKDN's row is covered, so other apps stay settable. The
        //    cover only comes off when LCKDN's switch is definitely OFF (to turn it back on).
        //  - Anything else (LCKDN's own app-info / battery page, unknown layouts): closed.
        //  - The one exception: the "let LCKDN run in background" prompt that LCKDN itself opens
        //    from its setup screen (a dialog with no switches), for 30 seconds.
        if (aboutUs && BACKGROUND_PAGES.any { text.contains(it) }) {
            val switches = countCheckables(root)
            val row = lckdnRow(root)
            if (switches >= 3 && row != null && row.listRow) {
                if (row.switchOn == false) rowCover?.hide()
                else rowCover?.show(root.packageName?.toString() ?: "settings", row.bounds, 0xFF000000.toInt())
                return
            } else {
                rowCover?.hide()
                val ownPrompt = switches == 0 && Prefs.settingsGrantActive(this)
                if (!ownPrompt) {
                    lastAction = SystemClock.uptimeMillis()
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    toast(getString(R.string.tamper_blocked))
                    return
                }
            }
        } else {
            rowCover?.hide()
        }

        if (aboutUs && DANGER.any { text.contains(it) }) {
            // Dismiss the dialog and leave to the home screen, immediately.
            lastAction = SystemClock.uptimeMillis()
            performGlobalAction(GLOBAL_ACTION_BACK)
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast(getString(R.string.tamper_blocked))
            return
        }
        // Second space, dual apps, extra users / guests and work profiles run outside the filter.
        if (SPACE_PAGES.any { text.contains(it) }) {
            lastAction = SystemClock.uptimeMillis()
            performGlobalAction(GLOBAL_ACTION_BACK)
            performGlobalAction(GLOBAL_ACTION_HOME)
            toast(getString(R.string.space_blocked))
            return
        }
        // A custom Private DNS hostname would route lookups around the filter.
        if (text.contains("private dns provider hostname") || text.contains("private dns hostname")) {
            act(GLOBAL_ACTION_BACK, getString(R.string.tamper_blocked))
        }
    }

    /**
     * Battery-saver pages: closed on sight. Returns true if the page was closed. Needs no mention
     * of LCKDN on the page, because the system-wide power-saving screens never show it.
     */
    private fun guardPowerSave(root: AccessibilityNodeInfo): Boolean {
        val hit = POWER_SAVE_TERMS.any { term ->
            root.findAccessibilityNodeInfosByText(term).orEmpty().any { it.isVisibleToUser }
        }
        if (!hit) return false
        rowCover?.hide()
        lastAction = SystemClock.uptimeMillis()
        performGlobalAction(GLOBAL_ACTION_BACK)
        performGlobalAction(GLOBAL_ACTION_HOME)
        toast(getString(R.string.tamper_blocked))
        return true
    }

    /** Where the Edit button was last seen, so it can be covered the instant the panel opens. */
    private var lastEditBounds: Rect? = null

    /** Cover the remembered Edit position straight away, before any slow tree search finishes. */
    private fun coverEditFast() {
        val b = lastEditBounds ?: return
        val c = editCover ?: return
        if (rootInActiveWindow?.packageName?.toString() == SYSTEM_UI) {
            c.show(SYSTEM_UI, b, 0xFF000000.toInt(), solid = true)
        } else if (c.coveredPackage == SYSTEM_UI) {
            c.hide()
        }
    }

    /** Text that only appears on the Control Center's "Edit and sort" screen. */
    private val EDIT_SCREEN_TEXTS = listOf(
        "edit and sort", "icon labels in control center", "system toggles"
    )

    /**
     * True if the Control Center's edit screen is showing, judged by its on-screen text.
     * Sends you home at once, before anything on it can be tapped.
     */
    private fun editScreenShowing(): Boolean {
        return try {
            val root = rootInActiveWindow ?: return false
            if (root.packageName?.toString() != SYSTEM_UI) return false
            EDIT_SCREEN_TEXTS.any { t ->
                root.findAccessibilityNodeInfosByText(t).orEmpty().any { it.isVisibleToUser }
            }
        } catch (_: Exception) {
            false
        }
    }

    /** The Control Center's tile-editing screen, recognised by its window class name. */
    private fun isEditScreen(event: AccessibilityEvent): Boolean {
        val name = event.className?.toString()?.lowercase() ?: return false
        return listOf("customiz", "qsedit", "tileedit", "editmode", "edit_mode", "tilecustom")
            .any { name.contains(it) }
    }

    /** Closes the Control Center / shade at once. */
    private fun closeShade() {
        performGlobalAction(GLOBAL_ACTION_BACK)
        performGlobalAction(GLOBAL_ACTION_HOME)
        val now = SystemClock.uptimeMillis()
        if (now - lastShadeToast > 3_000) {
            lastShadeToast = now
            toast(getString(R.string.tamper_blocked))
        }
    }

    /**
     * A tap inside the system UI. If it landed on "Edit" or on a battery-saver control, the panel
     * is closed immediately and any battery saver is switched back off. This reacts to the tap
     * itself, so even a perfectly timed tap that beats the black bar gets undone within a moment.
     */
    private fun handleSystemUiClick(event: AccessibilityEvent) {
        val src = event.source
        val label = buildString {
            append(src?.text ?: "").append(' ')
            append(src?.contentDescription ?: "").append(' ')
            append(event.contentDescription ?: "").append(' ')
            event.text?.forEach { append(it).append(' ') }
        }.lowercase()
        // Also match by position: a tap whose view sits on the remembered Edit button counts as
        // Edit even when the tapped view has no usable label.
        val atEdit = try {
            val known = lastEditBounds
            val r = Rect()
            src?.getBoundsInScreen(r)
            known != null && !r.isEmpty && Rect.intersects(known, r) &&
                r.height() < resources.displayMetrics.heightPixels / 4
        } catch (_: Exception) {
            false
        }
        val edit = Regex("\\bedit\\b").containsMatchIn(label) || label.contains("szerkeszt") || atEdit
        val saver = POWER_SAVE_TERMS.any { label.contains(it) }
        if (edit || saver) {
            closeShade()
            if (saver) {
                handler.postDelayed({ revertPowerSave() }, 300)
                handler.postDelayed({ revertPowerSave() }, 1_500)
            }
        }
    }

    /**
     * Covers the Control Center's "Edit" button with a solid black bar, so tiles (such as the
     * battery-saver ones) can't be added back or rearranged while locked in.
     */
    private fun coverEditButton(root: AccessibilityNodeInfo) {
        val c = editCover ?: return
        val labels = setOf("edit", "szerkesztés", "szerkesztes", "szerkesztés")
        val screenH = resources.displayMetrics.heightPixels
        val rect = Rect()
        for (term in listOf("edit", "szerkeszt")) {
            val nodes = root.findAccessibilityNodeInfosByText(term).orEmpty()
            for (node in nodes) {
                if (!node.isVisibleToUser) continue
                val label = (node.text ?: node.contentDescription)?.toString()?.trim()?.lowercase()
                if (label == null || label !in labels) continue
                var target: AccessibilityNodeInfo = node
                var cur: AccessibilityNodeInfo = node
                for (level in 0 until 3) {
                    cur.getBoundsInScreen(rect)
                    if (rect.height() >= screenH / 8) break
                    if (cur.isClickable) target = cur
                    cur = cur.parent ?: break
                }
                val bounds = Rect()
                target.getBoundsInScreen(bounds)
                lastEditBounds = Rect(bounds)
                c.show(SYSTEM_UI, bounds, 0xFF000000.toInt(), solid = true)
                return
            }
        }
        if (c.coveredPackage == SYSTEM_UI) c.hide()
    }

    /** True once WRITE_SECURE_SETTINGS has been granted over adb, so battery saver can be undone. */
    private fun canRevertPowerSave(): Boolean = try {
        checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    /**
     * Quick-settings / Control Center and the battery-saver tile.
     *
     * With the adb grant (battery saver can be switched straight back off): an invisible,
     * tap-swallowing panel follows the tile, re-placed every ~40 ms so it keeps up while the
     * panel is swiped, and the rest of the Control Center works normally.
     *
     * Without the grant there is no way to undo a tap, so the whole panel is closed instead.
     */
    private fun checkShadeTiles() {
        val now = SystemClock.uptimeMillis()
        if (now - (lastCheck["shade_tiles"] ?: 0L) < 40) return
        lastCheck["shade_tiles"] = now
        try {
            val root = rootInActiveWindow ?: return
            if (root.packageName?.toString() != SYSTEM_UI) {
                editCover?.hide()
                return
            }
            coverEditButton(root)
            val c = rowCover
            val maxTile = resources.displayMetrics.heightPixels / 6
            val rect = Rect()
            for (term in POWER_SAVE_TERMS) {
                val node = root.findAccessibilityNodeInfosByText(term).orEmpty()
                    .firstOrNull { it.isVisibleToUser } ?: continue
                if (c == null || !canRevertPowerSave()) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    if (now - lastShadeToast > 3_000) {
                        lastShadeToast = now
                        toast(getString(R.string.tamper_blocked))
                    }
                    return
                }
                var cur: AccessibilityNodeInfo = node
                var target: AccessibilityNodeInfo? = null
                for (level in 0 until 4) {
                    cur.getBoundsInScreen(rect)
                    if (rect.height() >= maxTile) break
                    if (cur.isClickable || cur.isLongClickable) target = cur
                    cur = cur.parent ?: break
                }
                val bounds = Rect()
                (target ?: node).getBoundsInScreen(bounds)
                c.show(SYSTEM_UI, bounds, 0, invisible = true)
                return
            }
            if (rowCover?.coveredPackage == SYSTEM_UI) rowCover?.hide()
        } catch (_: Exception) {
        }
    }

    private var lastShadeToast = 0L

    private data class RowInfo(val bounds: Rect, val switchOn: Boolean?, val listRow: Boolean)

    /**
     * LCKDN's row on a settings screen: its bounds, the state of the switch in it (null if
     * none), and whether it is a row in a list of apps (as opposed to LCKDN's own page).
     */
    private fun lckdnRow(root: AccessibilityNodeInfo): RowInfo? {
        val screenH = resources.displayMetrics.heightPixels
        val maxRow = screenH / 4
        val rect = Rect()
        for (label in root.findAccessibilityNodeInfosByText("LCKDN").orEmpty()) {
            if (!label.isVisibleToUser) continue
            var state: Boolean? = null
            var rowNode: AccessibilityNodeInfo? = null
            var cur: AccessibilityNodeInfo = label
            for (level in 0 until 4) {
                val parent = cur.parent ?: break
                parent.getBoundsInScreen(rect)
                if (rect.height() >= maxRow) break  // reached the whole list: stop
                cur = parent
                if (rowNode == null && cur.isClickable) rowNode = cur
                val control = findCheckable(cur, 60)
                if (control != null) {
                    state = control.isChecked
                    rowNode = cur
                    break
                }
            }
            val target = rowNode ?: label
            val bounds = Rect()
            target.getBoundsInScreen(bounds)
            return RowInfo(bounds, state, rowNode != null && bounds.height() in 1 until maxRow)
        }
        return null
    }

    /** Number of visible switches / checkboxes / radio buttons on screen (bounded). */
    private fun countCheckables(root: AccessibilityNodeInfo): Int {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        var count = 0
        while (stack.isNotEmpty() && seen < 800) {
            val node = stack.removeLast()
            seen++
            if (node.isCheckable && node.isVisibleToUser) count++
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return count
    }

    private fun findCheckable(start: AccessibilityNodeInfo, limit: Int): AccessibilityNodeInfo? {
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(start)
        var seen = 0
        while (stack.isNotEmpty() && seen < limit) {
            val node = stack.removeLast()
            seen++
            if (node.isCheckable) return node
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return null
    }

    /** Lower-cased text + content descriptions of the visible tree (bounded). */
    private fun collectText(root: AccessibilityNodeInfo, limit: Int = 600): String {
        val sb = StringBuilder()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.addLast(root)
        var seen = 0
        while (stack.isNotEmpty() && seen < limit) {
            val node = stack.removeLast()
            seen++
            node.text?.let { sb.append(it).append('\n') }
            node.contentDescription?.let { sb.append(it).append('\n') }
            for (i in 0 until node.childCount) node.getChild(i)?.let { stack.addLast(it) }
        }
        return sb.toString().lowercase()
    }

    private fun act(action: Int, message: String) {
        lastAction = SystemClock.uptimeMillis()
        performGlobalAction(action)
        toast(message)
    }

    /** Black the screen out first (so nothing can be seen), then leave the page. */
    private fun blockPage(reason: String, why: String = "") {
        lastAction = SystemClock.uptimeMillis()
        censor?.flash()
        performGlobalAction(GLOBAL_ACTION_BACK)
        showBlocked(reason, why)
    }

    private fun showBlocked(reason: String, why: String = "") {
        lastAction = SystemClock.uptimeMillis()
        censor?.flash()   // instantly black out the screen before anything else can be seen
        try {
            startActivity(
                Intent(this, BlockedActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(BlockedActivity.EXTRA_REASON, reason)
                    .putExtra(BlockedActivity.EXTRA_DETAIL, why)
            )
        } catch (_: Exception) {
            // The block screen could not open (background launches can be restricted), so the
            // reason and the matched terms go into the toast instead.
            toast(if (why.isNotEmpty()) "$reason ($why)" else reason)
        }
    }

    private fun toast(message: String) {
        val length = if (message.length > 40) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
        Toast.makeText(this, message, length).show()
    }
}
