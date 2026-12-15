package com.lckdn.app

import com.lckdn.app.filter.Blocklist
import com.lckdn.app.guard.FeedGuardPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * False blocks on ordinary web pages: a page used to be glued into one blob
 * (hidden nodes included) and judged as a whole, so two innocent words in two
 * unrelated corners of a page, a gate word mentioned in an article, or an
 * innocent word containing a blocked fragment closed the site. Visible nodes
 * are now judged one by one; explicit titles, labels and age gates still block.
 */
class WebpageFalsePositiveTest {

    // --- Nodes are judged on their own, not glued into a page blob ---

    @Test
    fun weakWordsInDifferentNodesDoNotCombine() {
        val nodes = listOf("sexy outfit ideas for summer", "bikini sale now on")
        // Glued together these two weak words used to trip the two-hit rule.
        assertTrue(Blocklist.isExplicitContent(nodes.joinToString("\n")))
        for (node in nodes) assertFalse(Blocklist.isExplicitContent(node))
    }

    @Test
    fun weakWordsInTheSameNodeStillBlock() {
        assertTrue(Blocklist.isExplicitContent("sexy bikini photos"))
    }

    @Test
    fun explicitTitleStillBlocks() {
        assertTrue(Blocklist.isExplicitContent("free porn videos"))
        assertTrue(Blocklist.isExplicitContent("erotic stories"))
    }

    // --- A gate label is a gate; a prose mention of it is not ---

    @Test
    fun gateLabelsStillBlock() {
        assertNotNull(FeedGuardPolicy.pageGateIn("sensitive content"))
        assertNotNull(FeedGuardPolicy.pageGateIn("nsfw"))
        assertNotNull(FeedGuardPolicy.pageGateIn("felnőtt tartalom"))
        assertNotNull(
            FeedGuardPolicy.pageGateIn(
                "the following media includes potentially sensitive content."
            )
        )
    }

    @Test
    fun proseMentionOfGateWordsIsNotAGate() {
        assertNull(
            FeedGuardPolicy.pageGateIn(
                "the platform said the post had been labelled as sensitive content " +
                    "after users reported it to moderators earlier this week"
            )
        )
        assertNull(
            FeedGuardPolicy.pageGateIn(
                "the new policy explains how nsfw and explicit content rules will " +
                    "apply to every community on the site from next month onwards"
            )
        )
    }

    @Test
    fun proseMentionDoesNotBlockThroughTheStrongTermCheckEither() {
        // pageGateIn clears a long-prose mention, but "sensitive content" and
        // "nsfw" are also strong terms: the page check must not re-block the
        // same paragraph through that second door.
        val prose = "the platform said the post had been labelled as sensitive content " +
            "after users reported it to moderators earlier this week"
        assertTrue(Blocklist.isExplicitContent(prose))
        assertFalse(Blocklist.isExplicitWebPageNode(prose))
        assertFalse(
            Blocklist.isExplicitWebPageNode(
                "the new policy explains how nsfw and explicit content rules will " +
                    "apply to every community on the site from next month onwards"
            )
        )
    }

    @Test
    fun shortLabelAndOtherTermsInProseStillBlock() {
        assertTrue(Blocklist.isExplicitWebPageNode("sensitive content"))
        assertTrue(Blocklist.isExplicitWebPageNode("nsfw"))
        // Excusing the label phrase does not excuse the rest of the paragraph.
        assertTrue(
            Blocklist.isExplicitWebPageNode(
                "the report about sensitive content rules also linked to free porn " +
                    "videos that moderators had removed from the platform last week"
            )
        )
        assertTrue(
            Blocklist.isExplicitWebPageNode(
                "this long article paragraph is about erotic stories and the history " +
                    "of the genre across several centuries of printed literature"
            )
        )
    }

    @Test
    fun ageGatePhraseBlocksEvenInALongNode() {
        assertNotNull(
            FeedGuardPolicy.pageGateIn(
                "this channel is marked as age-restricted. are you over 18 and " +
                    "willing to view adult content?"
            )
        )
    }

    @Test
    fun feedGateStaysStrictOnProse() {
        // Feed apps keep the old strict rule; only web pages use pageGateIn.
        assertNotNull(
            FeedGuardPolicy.feedGateIn(
                "the platform said the post had been labelled as sensitive content " +
                    "after users reported it to moderators earlier this week"
            )
        )
    }

    // --- Innocent words containing a blocked fragment ---

    @Test
    fun innocentWordsWithBlockedFragmentsDoNotBlock() {
        assertFalse(Blocklist.isExplicitContent("xxxl hoodie, pinstripe suit"))
        assertFalse(Blocklist.isExplicitContent("spinal health and spinach recipes"))
        assertFalse(Blocklist.isExplicitContent("economy grows, iconoclasts debate figaro"))
        assertFalse(Blocklist.isExplicitContent("pussycat dolls reunion tour"))
        assertFalse(Blocklist.isExplicitContent("sex education and sexual health classes"))
        assertFalse(Blocklist.isExplicitContent("landing strip lights, weatherstrip seals"))
    }

    @Test
    fun excusedFragmentDoesNotExcuseTheRestOfTheNode() {
        assertTrue(Blocklist.isExplicitContent("xxxl porn"))
        assertTrue(Blocklist.isExplicitContent("economy of porn"))
    }

    // --- Reddit NSFW strictness applies to Reddit, not mentions of it ---

    @Test
    fun redditCheckIsByHostNotByMention() {
        assertTrue(Blocklist.isRedditHost("https://www.reddit.com/r/news"))
        assertFalse(Blocklist.isRedditHost("https://example.com/news/reddit-nsfw-policy"))
    }
}
