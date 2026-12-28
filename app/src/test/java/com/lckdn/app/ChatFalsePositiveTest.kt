package com.lckdn.app

import com.lckdn.app.filter.Blocklist
import com.lckdn.app.guard.FeedGuardPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * False blocks in chat (Instagram DMs, Discord): normal conversation must stay
 * usable, while explicit searches, feed posts and age gates stay blocked.
 */
class ChatFalsePositiveTest {

    // --- One word is one hit, not several overlapping ones ---

    @Test
    fun singleWeakWordDoesNotBlockFeed() {
        // "sexy" used to count as both "sex" and "sexy" and trip the two-hit rule.
        assertFalse(Blocklist.isExplicitContent("that outfit is sexy"))
        assertFalse(Blocklist.isExplicitContent("she wore a bikini at the beach"))
    }

    @Test
    fun twoDistinctWeakWordsStillBlockFeed() {
        assertTrue(Blocklist.isExplicitContent("sexy bikini photos"))
    }

    @Test
    fun strongWordStillBlocksFeed() {
        assertTrue(Blocklist.isExplicitContent("nsfw"))
        assertTrue(Blocklist.isExplicitContent("free porn videos"))
    }

    // --- Chat messages are judged on their own ---

    @Test
    fun singleStrongWordInChatIsNotBlocked() {
        assertFalse(Blocklist.isExplicitChatMessage("please don't send nsfw stuff here"))
        assertFalse(Blocklist.isExplicitChatMessage("that erotica book for literature class"))
        assertFalse(Blocklist.isExplicitChatMessage("fasza volt a meccs"))
    }

    @Test
    fun overlappingStrongTermsCountOnce() {
        assertEquals(1, Blocklist.strongHitCount("erotica"))
        assertFalse(Blocklist.isExplicitChatMessage("erotica"))
    }

    @Test
    fun clearlyExplicitChatMessageIsBlocked() {
        assertTrue(Blocklist.isExplicitChatMessage("free porn, full nudes here"))
        assertTrue(Blocklist.isExplicitChatMessage("check pornhub.com tonight"))
        assertTrue(Blocklist.isExplicitChatMessage("go to example.xxx"))
    }

    @Test
    fun innocentChatLinkIsNotBlocked() {
        assertFalse(Blocklist.isExplicitChatMessage("homework is on classroom.google.com"))
        assertFalse(Blocklist.isExplicitChatMessage("see you at discord.com"))
        assertFalse(Blocklist.containsAdultLink("we talked about onlyfans in class"))
    }

    // --- Search fields vs composers ---

    @Test
    fun searchFieldsAreSearches() {
        assertTrue(FeedGuardPolicy.isSearchField("com.instagram.android:id/search_edit_text", null, null))
        assertTrue(FeedGuardPolicy.isSearchField(null, "Search", null))
        assertTrue(FeedGuardPolicy.isSearchField(null, "Search messages", null))
        assertTrue(FeedGuardPolicy.isSearchField(null, "Keresés", null))
        assertFalse(FeedGuardPolicy.isDraftComposer(null, "Search messages", null))
    }

    @Test
    fun messageComposersAreDraftsNotSearches() {
        assertTrue(FeedGuardPolicy.isMessageComposer(null, "Message...", null))
        assertTrue(FeedGuardPolicy.isMessageComposer(null, "Message #general", null))
        assertTrue(FeedGuardPolicy.isMessageComposer(null, "Üzenet...", null))
        assertTrue(
            FeedGuardPolicy.isMessageComposer(
                "com.instagram.android:id/row_thread_composer_edittext", null, null
            )
        )
        assertTrue(FeedGuardPolicy.isDraftComposer(null, "Message...", null))
    }

    @Test
    fun commentComposerIsDraftButNotChat() {
        assertTrue(FeedGuardPolicy.isDraftComposer(null, "Add a comment...", null))
        assertFalse(FeedGuardPolicy.isMessageComposer(null, "Add a comment...", null))
        assertFalse(
            FeedGuardPolicy.isMessageComposer(
                "com.instagram.android:id/comment_composer_edittext", null, null
            )
        )
    }

    // --- Chat age gates are precise ---

    @Test
    fun chatGateNeedsAPrecisePhrase() {
        assertNull(FeedGuardPolicy.chatGateIn("don't post nsfw here"))
        assertNull(FeedGuardPolicy.chatGateIn("sensitive content warning for the news"))
        assertNull(FeedGuardPolicy.chatGateIn("#nsfw-talk"))
        // A label / settings toggle, not a gate dialog.
        assertNull(FeedGuardPolicy.chatGateIn("age-restricted channel"))
        assertNull(FeedGuardPolicy.chatGateIn("#general, age-restricted channel"))
        assertNotNull(FeedGuardPolicy.chatGateIn("are you over 18 and willing to view adult content?"))
    }

    @Test
    fun discordAgeGateDialogBlocksButLabelsAndSettingsDoNot() {
        // Channel list: an age-restricted channel label is not content.
        assertNull(
            FeedGuardPolicy.chatGateOnScreen(
                listOf("#general", "#media, age-restricted channel", "#announcements")
            )
        )
        // Channel settings: the toggle and its description, no gate button.
        assertNull(
            FeedGuardPolicy.chatGateOnScreen(
                listOf(
                    "age-restricted channel",
                    "users will need to confirm they are over 18 to view this channel"
                )
            )
        )
        // The real gate dialog: title + body + Continue.
        assertNotNull(
            FeedGuardPolicy.chatGateOnScreen(
                listOf(
                    "age-restricted channel",
                    "this channel is marked as age-restricted. are you over 18 and willing to view adult content?",
                    "nope", "continue"
                )
            )
        )
    }

    @Test
    fun bareAgeRestrictedIsNotAFeedGate() {
        assertNull(FeedGuardPolicy.feedGateIn("age-restricted"))
        assertNull(FeedGuardPolicy.feedGateIn("new age-restricted content policy announced"))
        assertNotNull(FeedGuardPolicy.feedGateIn("sensitive content"))
        assertNotNull(FeedGuardPolicy.feedGateIn("nsfw"))
    }

    @Test
    fun chatMarkersAndChannelLabels() {
        assertTrue(FeedGuardPolicy.isChatHeader("Messages"))
        assertTrue(FeedGuardPolicy.isChatHeader("Üzenetek"))
        assertFalse(FeedGuardPolicy.isChatHeader("Explore"))
        assertTrue(FeedGuardPolicy.isChatViewId("com.instagram.android:id/direct_thread_title"))
        assertTrue(FeedGuardPolicy.isChannelLabel("#nsfw-talk"))
        assertFalse(FeedGuardPolicy.isChannelLabel("nsfw"))
    }

    @Test
    fun discordNsfwServerTitlesBlockMentionsStayOpen() {
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#nsfw")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#18-plus-media")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("hentai haven")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("nsfw server")))
        assertNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("don't post nsfw here")))
        assertNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("please don't send nsfw stuff here")))
        assertNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#general", "sfw only please")))
        assertNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#homework-help")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#lewd-posting")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("adult lounge")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#nudes")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("erotica corner")))
        assertNotNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#age-restricted")))
        assertNull(FeedGuardPolicy.discordNsfwTitleIn(listOf("#sex-education-help".replace("sex-education", "biology"))))
    }
}
