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
        "clear cache", "clear data", "clear storage",
        // Hungarian (accented and plain forms)
        "gyorsítótár törlése", "gyorsitotar torlese", "cache törlése", "cache torlese",
        "adatok törlése", "adatok torlese", "tárhely törlése", "tarhely torlese"
    )

    /** True when a screen names LCKDN together with a cache/data-clearing action. */
    fun isClearTamper(screenTextLowercase: String): Boolean =
        screenTextLowercase.contains("lckdn") &&
            CLEAR_TERMS.any { screenTextLowercase.contains(it) }
}
