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
    fun bareSpicyAndMinorsProfilesStayOpen() {
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("spicy recipes daily", "link in bio")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                profile("protecting minors online", "resources link in bio")
            )
        )
        // The adult phrasings still block.
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("spicy link 👇")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("minors dni")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("no minors")))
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

    private fun famousProfile(followers: String, vararg bio: String): List<String> = listOf(
        "jane.doe", "1,200 posts", followers, "123 following",
        "follow", "message"
    ) + bio

    @Test
    fun famousRegularModelStaysOpen() {
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("256k followers", "fashion model | paris")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("1.2m followers", "model")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("100k followers", "fitness model")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("1,234,567 followers", "modell")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                listOf(
                    "jane.doe", "256 ezer követő", "123 követés",
                    "követés", "üzenet", "modell"
                )
            )
        )
    }

    @Test
    fun smallModelAndFamousNonModelStayOpen() {
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("99.9k followers", "fashion model | paris")
            )
        )
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("2.5m followers", "footballer | striker")
            )
        )
        // "model" as a username fragment is not a model profile.
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                famousProfile("500k followers", "modeltrain enthusiast")
            )
        )
    }

    @Test
    fun xxxCreatorMarkersBlock() {
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("xxx creator")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(famousProfile("2m followers", "adult model")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("fetish model")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("playboy model")))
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

    @Test
    fun innocentOfLinkPhrasesStayOpen() {
        // Regression: bare substring "of link" fired inside innocent text
        // and blocked all of Instagram (reported 2026-12-20).
        assertNull(FeedGuardPolicy.adultCreatorProfileIn(profile("proof link in bio")))
        assertNull(FeedGuardPolicy.adultCreatorProfileIn(profile("what kind of link is that")))
        assertNull(FeedGuardPolicy.adultCreatorProfileIn(profile("copy of link below")))
    }

    @Test
    fun innocentSubstringPhrasesStayOpen() {
        // Same substring class as "of link": ordinary words containing a
        // marker must not block, while the marker itself still does.
        assertNull(FeedGuardPolicy.adultCreatorProfileIn(profile("escorted tours daily", "link in bio")))
        assertNull(FeedGuardPolicy.adultCreatorProfileIn(profile("sizes xs-xxxl", "link in bio")))
        assertNull(
            FeedGuardPolicy.adultCreatorProfileIn(
                listOf("only fans of the band will get this joke")
            )
        )
    }

    @Test
    fun patternedMarkersStillBlock() {
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("escort | dm for rates")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("only fans 👇")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("xxx", "link in bio")))
    }

    @Test
    fun onlyFansLinkBioStillBlocks() {
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("of link in bio")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("my of link below")))
        assertNotNull(FeedGuardPolicy.adultCreatorProfileIn(profile("of link")))
    }
}

