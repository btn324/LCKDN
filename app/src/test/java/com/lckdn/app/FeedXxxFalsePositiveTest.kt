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
        assertTrue(Blocklist.isExplicitFeedContent("onlyfans link in bio"))
        assertFalse(Blocklist.isExplicitFeedContent("erotic"))
        assertFalse(Blocklist.isExplicitFeedContent("erotica book club, new chapter friday"))
        assertTrue(Blocklist.isExplicitFeedContent("erotic model, link in bio"))
        assertTrue(Blocklist.isExplicitFeedContent("erotica content 18+"))
    }

    @Test
    fun platformNameMentionOnHarmlessPostStaysOpen() {
        // 2026-12-25 screenshot: a harmless story/post blocked as
        // "instagram profile · onlyfans" for a mere mention.
        assertFalse(Blocklist.isExplicitFeedContent("onlyfans"))
        assertFalse(Blocklist.isExplicitFeedContent("lol she really said onlyfans"))
        assertFalse(Blocklist.isExplicitFeedContent("we talked about fansly in class"))
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                listOf("bitc...", "we are the people", "onlyfans", "send message")
            )
        )
        // The same word in an actual profile bio still blocks.
        assertNotNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                listOf(
                    "jane.doe", "56k followers", "123 following",
                    "follow", "message", "onlyfans 👇"
                )
            )
        )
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
    fun xxxInLongInstagramDescriptionStaysOpen() {
        // 2026-12-31 screenshot: random whole-app block, trigger "!xxx, xxx".
        // A long IG content description mentioning xxx beside everyday words
        // (link/photos/content/model) is incidental, not adult advertising.
        assertFalse(
            Blocklist.isExplicitFeedContent(
                "photo by someone. may be an image of text that says xxx. " +
                    "link in comments, more photos on the profile, fashion model content"
            )
        )
        assertFalse(Blocklist.isExplicitFeedContent("xxx · original audio · creator"))
        // Adult-advertising phrasing still blocks.
        assertTrue(Blocklist.isExplicitFeedContent("xxx photos, link in bio"))
        assertTrue(Blocklist.isExplicitFeedContent("xxx creator 18+"))
    }

    @Test
    fun starSearchStaysOpenPornSearchBlocks() {
        // 2027-01-01 report: typing "star" in Instagram flagged.
        assertFalse(Blocklist.isExplicitText("star"))
        assertFalse(Blocklist.isExplicitText("star wars"))
        assertFalse(Blocklist.isExplicitFeedContent("star"))
        assertFalse(Blocklist.isExplicitFeedContent("shooting star photography"))
        // Porn / soft-porn searches stay impossible.
        assertTrue(Blocklist.isExplicitText("porn"))
        assertTrue(Blocklist.isExplicitText("soft porn"))
        assertTrue(Blocklist.isExplicitText("softporn"))
        assertTrue(Blocklist.isExplicitText("pornstar"))
        assertTrue(Blocklist.isExplicitText("free porn sites"))
    }

    @Test
    fun searchesAndDomainsWithXxxStillBlock() {
        assertTrue(Blocklist.isExplicitText("xxx"))
        assertTrue(Blocklist.isAdultDomain("example.xxx"))
    }

    @Test
    fun reportedAdultDomainsBlockInnocentDomainsStayOpen() {
        assertTrue(Blocklist.isAdultDomain("thisvid.com"))
        assertTrue(Blocklist.isAdultDomain("www.thisvid.com"))
        assertTrue(Blocklist.isAdultDomain("faphouse.com"))
        assertTrue(Blocklist.isAdultDomain("fapvid.example.com"))
        assertFalse(Blocklist.isAdultDomain("fapiao.com.cn"))
        assertFalse(Blocklist.isAdultDomain("example.com"))
        assertFalse(Blocklist.isAdultDomain("wikipedia.org"))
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
