package com.lckdn.app

import com.lckdn.app.guard.TamperPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TamperPolicyTest {

    @Test
    fun recentsClearCacheMenuForLckdnBlocks() {
        assertTrue(TamperPolicy.isClearTamper("lckdn\nclear cache\napp info"))
        assertTrue(TamperPolicy.isClearTamper("lckdn\ngyorsítótár törlése"))
        assertTrue(TamperPolicy.isClearTamper("storage\nlckdn\nclear storage"))
    }

    @Test
    fun recentsClearMenuWithoutAppNameBlocks() {
        // HyperOS recents menu may not expose the app name as text.
        assertTrue(TamperPolicy.isClearTamper("clear cache\napp info"))
        assertTrue(TamperPolicy.isClearTamper("gyorsítótár ürítése"))
        assertTrue(TamperPolicy.isClearTamper("cache ürítése\nalkalmazásinfó"))
    }

    @Test
    fun recentsClearAllScreenDetected() {
        assertTrue(TamperPolicy.isRecentsScreen("settings\n6.6gb of 12gb available"))
        assertTrue(TamperPolicy.isRecentsScreen("clear all"))
        assertTrue(TamperPolicy.isRecentsScreen("összes bezárása"))
        assertFalse(TamperPolicy.isRecentsScreen("clock\ncamera\nsettings"))
    }

    @Test
    fun vpnDisconnectedNotificationDetected() {
        assertTrue(
            TamperPolicy.isVpnDisconnectedNotification(
                "android system\ndisconnected from always-on vpn\nchange network or vpn settings"
            )
        )
        assertFalse(TamperPolicy.isVpnDisconnectedNotification("lckdn\nlocked in"))
    }

    @Test
    fun otherAppsAndNormalScreensStayOpen() {
        // LCKDN's icon/name alone (home screen, recents card) is fine.
        assertFalse(TamperPolicy.isClearTamper("lckdn\nclock\ncamera"))
        assertFalse(TamperPolicy.isClearTamper(""))
    }
}
