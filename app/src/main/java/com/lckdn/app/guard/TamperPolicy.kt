package com.lckdn.app.guard

/**
 * Pure text rules for tamper screens, kept separate from the accessibility
 * service so they can be unit-tested.
 */
object TamperPolicy {

    /**
     * Labels on the recents / launcher long-press menu and the app-info storage
     * page that wipe an app's cache or data. Clearing LCKDN's cache from the
     * recents menu killed the VPN service, so these labels next to LCKDN's name
     * mean the screen is closed on sight (the Device Owner restriction
     * DISALLOW_APPS_CONTROL is the primary block; this covers normal installs).
     */
    val CLEAR_TERMS = listOf(
        "clear cache", "clear data", "clear storage", "clean cache",
        "clear app cache", "clear app data",
        // Hungarian (accented and plain forms; HyperOS uses "ürítése" too)
        "gyorsítótár törlése", "gyorsitotar torlese", "cache törlése", "cache torlese",
        "adatok törlése", "adatok torlese", "tárhely törlése", "tarhely torlese",
        "gyorsítótár ürítése", "gyorsitotar uritese", "cache ürítése", "cache uritese",
        "adatok ürítése", "adatok uritese", "tárhely ürítése", "tarhely uritese",
        "gyorsítótár ürítés", "cache ürítés"
    )

    /**
     * True when a launcher/recents screen shows a cache/data-clearing action.
     * The app name is NOT required: HyperOS's recents long-press menu does not
     * always expose "LCKDN" as text, and that gap let the clear-cache bypass
     * through (2026-12-31). This only runs in launcher packages while locked,
     * so the cost is that clearing ANY app's cache from recents is closed
     * while locked in — Settings app-info remains the route for other apps
     * once unlocked.
     */
    fun isClearTamper(screenTextLowercase: String): Boolean =
        CLEAR_TERMS.any { screenTextLowercase.contains(it) }

    /** Labels/descriptions of the recents "clear all" (big X) button. */
    val CLEAR_ALL_TERMS = listOf(
        "clear all", "close all", "clear-all", "close-all",
        "összes bezárása", "osszes bezarasa", "mindent bezár", "mindent bezar",
        "összes törlése", "osszes torlese", "alkalmazások bezárása"
    )

    /**
     * True when a launcher screen is the recents list: HyperOS shows the RAM
     * line ("6.6GB of 12GB available") above the clear-all X. Pressing that X
     * kills LCKDN and disconnects the VPN, so the button gets covered while
     * locked. Android/HyperOS offers no way to remove the button itself.
     */
    /** Android's disconnected always-on VPN notification (EN/HU). */
    val VPN_DISCONNECTED_TERMS = listOf(
        "disconnected from always-on vpn", "always-on vpn isn't connected",
        "always-on vpn is not connected", "change network or vpn settings",
        "leválasztva az állandó vpn", "állandó vpn nincs csatlakoztatva",
        "hálózati vagy vpn-beállítások módosítása"
    )

    fun isVpnDisconnectedNotification(screenTextLowercase: String): Boolean =
        VPN_DISCONNECTED_TERMS.any { screenTextLowercase.contains(it) }

    fun isRecentsScreen(screenTextLowercase: String): Boolean {
        if (CLEAR_ALL_TERMS.any { screenTextLowercase.contains(it) }) return true
        val ramLine = screenTextLowercase.contains("gb") &&
            (screenTextLowercase.contains("available") ||
                screenTextLowercase.contains("elérhető") ||
                screenTextLowercase.contains("elerheto") ||
                screenTextLowercase.contains("szabad"))
        return ramLine
    }
}
