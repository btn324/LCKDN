package com.lckdn.app

import com.lckdn.app.filter.Blocklist
import com.lckdn.app.guard.FeedGuardPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A bare "xxx" in incidental feed metadata (a song title) must not block
 * the whole app; "xxx" as adult advertising still must.
 */
class FeedXxxFalsePositiveTest {

    @Test
    fun bareXxxInSongTitleStaysOpen() {
        assertFalse(Blocklist.isExplicitFeedContent("xxx"))
        assertFalse(Blocklist.isExplicitFeedContent("XXX. · Kendrick Lamar"))
        assertFalse(Blocklist.isExplicitFeedContent("my xxx song (official video)"))
        assertFalse(Blocklist.isExplicitFeedContent("triple xxx skateboard edit"))
    }

    @Test
    fun xxxAsAdultAdvertisingStillBlocks() {
        assertTrue(Blocklist.isExplicitFeedContent("xxx model"))
        assertTrue(Blocklist.isExplicitFeedContent("xxx girls near you"))
        assertTrue(Blocklist.isExplicitFeedContent("xxx content, link in bio"))
        assertTrue(Blocklist.isExplicitFeedContent("xxx porn"))
        assertTrue(Blocklist.isExplicitFeedContent("xxxvideo"))
        assertTrue(Blocklist.isExplicitFeedContent("onlyfans"))
    }

    @Test
    fun longCaptionMentioningGateLabelStaysOpenShortLabelBlocks() {
        assertFalse(
            Blocklist.isExplicitFeedContent(
                "this documentary about content moderation explains why platforms " +
                    "label posts nsfw and what sensitive content warnings actually mean"
            )
        )
        assertTrue(Blocklist.isExplicitFeedContent("nsfw"))
        assertTrue(Blocklist.isExplicitFeedContent("sensitive content"))
    }

    @Test
    fun searchesAndDomainsWithXxxStillBlock() {
        assertTrue(Blocklist.isExplicitText("xxx"))
        assertTrue(Blocklist.isAdultDomain("example.xxx"))
    }

    @Test
    fun xxxFunnelProfileStillBlocksRegularProfileStaysOpen() {
        val base = listOf(
            "jane.doe", "1,200 posts", "56k followers", "123 following",
            "follow", "message"
        )
        assertNotNull(
            FeedGuardPolicy.adultCreatorProfileIn(base + listOf("xxx", "link in bio"))
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                base + listOf("fashion model | paris", "linktr.ee/janedoe")
            )
        )
    }
}
