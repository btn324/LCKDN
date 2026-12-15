package com.lckdn.app

import com.lckdn.app.guard.FeedGuardPolicy
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Adult / OnlyFans-type Instagram profiles: the profile's text funnel blocks
 * even without an explicit keyword, while ordinary model / influencer
 * profiles and non-profile feed screens stay usable.
 */
class AdultCreatorProfileTest {

    private fun profile(vararg bio: String): List<String> = listOf(
        "jane.doe", "1,200 posts", "56k followers", "123 following",
        "follow", "message"
    ) + bio

    @Test
    fun strongMarkersBlock() {
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("🔞 | link below")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("spicy link in bio")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("adult model | la")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("porn star")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("exclusive content 👇")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("minors dni")))
    }

    @Test
    fun funnelPlusAdultCueBlocksOnProfile() {
        assertNotNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("model 🍑", "linktr.ee/janedoe")
            )
        )
        assertNotNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("bikini pics daily", "link in bio")
            )
        )
        assertNotNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("18+ | subscribe to see more")
            )
        )
    }

    @Test
    fun ordinaryModelProfileStaysOpen() {
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("fashion model | paris", "agency: xyz", "linktr.ee/janedoe")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("fitness coach", "link in bio for my cookbook")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("content creator", "subscribe to my channel")
            )
        )
    }

    @Test
    fun funnelComboNeedsAProfileScreen() {
        // Feed screen (no profile header): cues in different posts must not combine.
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                listOf("link in bio", "🍑", "liked by anna and others")
            )
        )
    }
}
