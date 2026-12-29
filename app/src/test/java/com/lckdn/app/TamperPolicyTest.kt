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
    fun otherAppsAndNormalScreensStayOpen() {
        // Clearing another app's cache is not LCKDN tampering.
        assertFalse(TamperPolicy.isClearTamper("chrome\nclear cache\napp info"))
        // LCKDN's icon/name alone (home screen, recents card) is fine.
        assertFalse(TamperPolicy.isClearTamper("lckdn\nclock\ncamera"))
        assertFalse(TamperPolicy.isClearTamper(""))
    }
}
