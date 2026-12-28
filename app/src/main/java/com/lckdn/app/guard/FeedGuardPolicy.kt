package com.lckdn.app.guard

/**
 * Pure classification helpers for the screen guard's feed / chat check.
 *
 * The guard used to treat every editable field as a search box and every visible
 * word on the whole screen as one blob of text. In a chat that meant a normal
 * message draft containing a flagged word was wiped, and a single flagged word
 * anywhere in the message history (or two weak words in two different messages)
 * kicked the user out of the conversation — every time they opened it.
 *
 * These helpers let the guard tell apart:
 *  - a search field (explicit searches are still cleared),
 *  - a message / comment composer (a draft is never cleared), and
 *  - a chat surface such as Instagram Direct or a Discord channel, where only a
 *    precise age gate or a clearly explicit message closes the screen.
 *
 * Nothing here loosens the domain filter, the Reels/Shorts block, explicit
 * search clearing, or the strict per-post check on feed surfaces.
 */
object FeedGuardPolicy {

    /** Hints / labels that mark an editable field as a search box. */
    private val SEARCH_LABELS = listOf(
        "search", "keres", "buscar", "recherche", "suche", "cerca", "pesquisar",
        "szukaj", "hledat", "hladat", "cauta", "caută", "ara", "поиск", "zoeken"
    )

    /** Hints / labels that mark an editable field as a chat message composer. */
    private val MESSAGE_LABELS = listOf(
        "message", "üzenet", "uzenet", "nachricht", "mensaje", "messaggio",
        "mensagem", "bericht", "wiadomość", "wiadomosc", "zpráva", "zprava",
        "správa", "sprava", "mesaj", "сообщение", "chat with", "cseveg"
    )

    /**
     * Hints / labels for other draft composers (comments, replies, posts, captions).
     * A draft in one of these is the user's own text, not a search, so it is never
     * cleared — but the surface around it is still checked as a feed.
     */
    private val DRAFT_LABELS = listOf(
        "comment", "hozzászól", "hozzaszol", "reply", "válasz", "valasz",
        "what's happening", "whats happening", "mi történik", "mi tortenik",
        "add a caption", "caption", "képaláírás", "kepalairas",
        "write something", "írj valamit", "irj valamit", "tweet",
        "create a post", "write a post", "bejegyzés írása"
    )

    /**
     * Age-gate body phrases that guard a whole chat space. Deliberately precise
     * phrases only: a bare "nsfw", "sensitive content" or "age-restricted"
     * mentioned in a message, a channel label ("#x, age-restricted channel" in
     * the Discord channel list) or a settings toggle ("Age-Restricted Channel")
     * is not a gate and must not close the conversation. The Discord gate dialog
     * itself is recognised by [chatGateOnScreen] from its title + body + button
     * together, since its title alone is also the settings toggle's label.
     */
    private val CHAT_GATES = listOf(
        "this community is for adults", "adults-only community", "adults only community",
        "you must be at least 18", "you must be 18", "are you over 18",
        "i'm over 18", "im over 18",
        "csak 18 éven felülieknek", "csak 18 even felulieknek",
        "elmúltál 18", "elmultal 18", "betöltötted a 18", "betoltotted a 18"
    )

    /**
     * Age / content gates that precede explicit media on a feed or page. Matched
     * case-insensitively, per visible node. Bare "age-restricted" is deliberately
     * absent: it appears in Discord channel labels, settings toggles and ordinary
     * articles, and a real gate always carries one of the phrases below as well.
     */
    private val FEED_GATES = listOf(
        "sexually explicit", "contains nudity", "mature content", "sensitive content",
        "adult content", "nsfw content", "18+ content", "over 18 to view", "contains sensitive",
        "r/nsfw", "/r/nsfw", "marked as 18+", "view sensitive", "nsfw",
        "you must be 18", "are you over 18", "i'm over 18", "over 18 only",
        "explicit content", "graphic content", "this community is for adults",
        "felnőtt tartalom", "kényes tartalom", "18 éven felüli", "érzékeny tartalom"
    )

    /** Exact header labels of a chat inbox / DM list. */
    private val CHAT_HEADERS = setOf(
        "messages", "üzenetek", "uzenetek", "direct messages",
        "közvetlen üzenetek", "kozvetlen uzenetek", "chats", "csevegések",
        "csevegesek", "inbox", "beérkező üzenetek", "beerkezo uzenetek"
    )

    private fun labelOf(hint: String?, description: String?): String =
        listOfNotNull(hint, description).joinToString(" ").lowercase()

    /** A search box, by view id or by its hint / description. Checked first: "Search messages" is a search. */
    fun isSearchField(viewId: String?, hint: String?, description: String?): Boolean {
        val id = viewId?.lowercase().orEmpty()
        if ("search" in id || "query" in id || "keres" in id) return true
        val label = labelOf(hint, description)
        return SEARCH_LABELS.any { it in label }
    }

    /** A chat message composer (Instagram Direct, Discord, Messenger, Telegram...). */
    fun isMessageComposer(viewId: String?, hint: String?, description: String?): Boolean {
        if (isSearchField(viewId, hint, description)) return false
        val id = viewId?.lowercase().orEmpty()
        if ("comment" in id) return false
        if ("message" in id || "direct_composer" in id || "thread_composer" in id ||
            "chat_input" in id || "message_input" in id
        ) return true
        val label = labelOf(hint, description)
        return MESSAGE_LABELS.any { it in label }
    }

    /** Any draft composer: message, comment, reply, post or caption. Drafts are never cleared. */
    fun isDraftComposer(viewId: String?, hint: String?, description: String?): Boolean {
        if (isSearchField(viewId, hint, description)) return false
        if (isMessageComposer(viewId, hint, description)) return true
        val id = viewId?.lowercase().orEmpty()
        if ("comment" in id || "reply" in id || "composer" in id || "caption" in id) return true
        val label = labelOf(hint, description)
        return DRAFT_LABELS.any { it in label }
    }

    /** A view id that belongs to a chat thread / inbox rather than a feed. */
    fun isChatViewId(viewId: String?): Boolean {
        val id = viewId?.lowercase().orEmpty()
        return "direct" in id || "inbox" in id || "thread_title" in id ||
            "message_list" in id || "chat_list" in id || "conversation" in id
    }

    /** An exact chat-inbox header label ("Messages", "Direct Messages", "Üzenetek"...). */
    fun isChatHeader(text: String): Boolean = text.trim().lowercase() in CHAT_HEADERS

    /** The precise age-gate phrase in [text] (already lowercased), if any. */
    fun chatGateIn(text: String): String? = CHAT_GATES.firstOrNull { it in text }

    /** The feed / page gate phrase in [text] (already lowercased), if any. */
    fun feedGateIn(text: String): String? = FEED_GATES.firstOrNull { it in text }

    /**
     * Gate phrases that are a gate wherever they appear on a web page: they ask
     * the visitor to confirm their age, or offer to reveal the gated media.
     */
    private val PAGE_GATE_PHRASES = listOf(
        "over 18 to view", "marked as 18+", "view sensitive", "you must be 18",
        "are you over 18", "i'm over 18", "over 18 only", "this community is for adults"
    )

    /**
     * Gate labels that only count as a gate on a web page when the whole node is
     * label-like (a badge, a warning title, a button). The same words inside a
     * long paragraph are an article *mentioning* sensitive / mature / explicit
     * content — a news report, a policy page, a parental-control guide — not a
     * gate in front of explicit media, and must not make the site unusable.
     * Together with [PAGE_GATE_PHRASES] this is exactly [FEED_GATES]; no gate
     * phrase is dropped, only long-prose mentions of the label phrases stop
     * counting. Feed apps keep the strict [feedGateIn] on every node.
     */
    private val PAGE_GATE_LABELS = listOf(
        "sexually explicit", "contains nudity", "mature content", "sensitive content",
        "adult content", "nsfw content", "18+ content", "contains sensitive",
        "r/nsfw", "/r/nsfw", "nsfw", "explicit content", "graphic content",
        "felnőtt tartalom", "kényes tartalom", "18 éven felüli", "érzékeny tartalom"
    )

    /** Longest node text (chars) that still reads as a gate label, not prose. */
    private const val PAGE_GATE_LABEL_MAX = 80

    /**
     * The age / content gate in one visible web-page node (already lowercased),
     * if any. Judged per node, never on the whole page glued together: a gate
     * label in a footer and an unrelated word in the article are not a gate.
     */
    fun pageGateIn(text: String): String? {
        PAGE_GATE_PHRASES.firstOrNull { it in text }?.let { return it }
        if (text.trim().length <= PAGE_GATE_LABEL_MAX) {
            return PAGE_GATE_LABELS.firstOrNull { it in text }
        }
        return null
    }

    /**
     * An age gate on a chat screen, from all its visible texts together.
     *
     * Discord's age-restricted channel dialog is a title ("Age-Restricted
     * Channel"), a body asking whether you are over 18 / willing to view adult
     * content, and a Continue button. The same title alone is the channel
     * settings toggle and a channel-list label, so it only counts as a gate
     * with the body and the button beside it.
     */
    fun chatGateOnScreen(texts: List<String>): String? {
        for (text in texts) chatGateIn(text)?.let { return it }
        val joined = texts.joinToString("\n")
        val gateTitle = "age-restricted channel" in joined || "age restricted channel" in joined ||
            "korhatáros csatorna" in joined || "korhataros csatorna" in joined
        val gateBody = "over 18" in joined || "adult content" in joined ||
            "18 éven felüli" in joined || "felnőtt tartalom" in joined
        val gateButton = texts.any {
            it.trim() in setOf("continue", "folytatás", "folytatas", "yes", "igen")
        }
        return if (gateTitle && gateBody && gateButton) "age-restricted channel gate" else null
    }

    /**
     * Adult-creator markers that identify an Instagram profile (or post) on
     * their own, even when no single explicit keyword appears: the profile is
     * a funnel to paid adult content. Deliberately phrases, not bare words —
     * "model", "link in bio" or a link aggregator alone are ordinary
     * fashion / fitness / influencer profiles and stay usable.
     */
    private val ADULT_CREATOR_MARKERS = listOf(
        "🔞", "onlyfans", "fansly", "manyvids", "chaturbate",
        "stripchat", "camgirl", "cam girl", "pornstar", "porn star",
        "adult model", "adult creator", "adult content creator", "adult film",
        "adult actress", "adult actor", "erotic model", "nsfw model",
        "nsfw creator", "spicy link", "spicy content", "exclusive content",
        "vip content", "vip access", "private pics", "private photos",
        "exclusive pics", "exclusive photos", "exclusive videos",
        "uncensored content", "my of:", "adults only",
        "18+ only", "minors dni", "dni minors", "no minors",
        "xxx creator", "xxx model", "porn creator", "adult entertainment",
        "sex worker", "dominatrix", "fetish model",
        "nude model", "playboy model", "onlyfans creator",
        "felnőtt modell", "felnott modell", "erotikus modell",
        "csak felnőtteknek", "csak felnottoknek", "kiskorúaknak tilos"
    )

    /** Funnel cues: the profile sends visitors off-platform to subscribe / pay. */
    private val CREATOR_FUNNEL_CUES = listOf(
        "link in bio", "link below", "dm for", "subscribe",
        "linktr.ee", "beacons.ai", "allmylinks.com", "bio.link",
        "campsite.bio", "hoo.be", "link.me"
    )

    /** Adult cues that, beside a funnel cue on a profile, mark it adult-type. */
    private val CREATOR_ADULT_CUES = listOf(
        "18+", "uncensored", "bikini", "lingerie",
        "sexy", "thong", "🍑", "🥵", "💋", "😈"
    )

    /**
     * Markers that are ordinary words, matched as patterns instead of plain
     * substrings (the "of link" lesson): "escort" must not fire inside
     * "escorted tours", spaced "only fans" must not fire in the innocent
     * grammar "only fans of the band", and the "xxx" funnel cue must not
     * fire inside the clothing size "xxxl". The intended forms — a bio
     * saying "escort", "only fans 👇", or bare "xxx" beside a funnel cue —
     * still block exactly as before.
     */
    private val ESCORT = Regex("""\bescorts?\b""")
    private val ONLY_FANS_SPACED = Regex("""\bonly fans\b(?!\s+of\b)""")
    private val BARE_XXX = Regex("""(?<![a-z0-9])xxx(?![a-z0-9])""")

    /** Instagram profile-header labels (English / Hungarian), as whole nodes. */
    private fun isProfileScreen(texts: List<String>): Boolean {
        val joined = texts.joinToString("\n")
        val counts = ("followers" in joined && "following" in joined) ||
            ("követő" in joined && "követés" in joined) ||
            ("koveto" in joined && "kovetes" in joined)
        val actions = texts.any {
            it.trim() in setOf(
                "follow", "following", "message", "követés", "követem",
                "üzenet", "uzenet"
            )
        }
        return counts && actions
    }

    /**
     * An adult / OnlyFans-type Instagram profile, from its visible texts
     * (already lowercased), or null. A strong marker blocks anywhere on
     * Instagram; the weaker funnel + adult-cue combination only counts on a
     * profile screen, so a feed caption saying "link in bio" next to an
     * unrelated post cannot combine into a block. Photos themselves cannot
     * be read by accessibility — this catches the profile's own text funnel,
     * which is how these profiles advertise.
     */
    /**
     * "OF link" meaning an OnlyFans link, as a bio actually writes it: at the
     * start of a node, or after "my". A bare substring search for "of link"
     * also fires inside innocent text ("proof link", "kind of link"), which
     * blocked all of Instagram — so this one marker is a pattern, not a
     * substring.
     */
    private val OF_LINK = Regex("""(^|\bmy\s+)of\s+link\b""", RegexOption.MULTILINE)

    fun adultCreatorProfileIn(texts: List<String>): String? {
        // Profile markers only count on an actual profile screen. The same
        // word in a story sticker, caption or comment on a harmless post is
        // a mention, not a profile describing itself — blocking the whole
        // app for it was a false block (2026-12-25 screenshot).
        if (!isProfileScreen(texts)) return null
        val joined = texts.joinToString("\n")
        ADULT_CREATOR_MARKERS.firstOrNull { it in joined }?.let { return it }
        if (ESCORT.containsMatchIn(joined)) return "escort"
        if (ONLY_FANS_SPACED.containsMatchIn(joined)) return "only fans"
        if (texts.any { OF_LINK.containsMatchIn(it.trim()) }) return "of link"
        val funnel = CREATOR_FUNNEL_CUES.firstOrNull { it in joined } ?: return null
        val cue = CREATOR_ADULT_CUES.firstOrNull { it in joined }
            ?: if (BARE_XXX.containsMatchIn(joined)) "xxx" else null
            ?: return null
        return "$funnel + $cue"
    }

    /**
     * A Discord channel label such as "#nsfw-talk". A label in the channel list is
     * not content; entering an age-restricted channel still hits its age gate.
     */
    /**
     * A Discord NSFW server/channel, by its title node: a channel name
     * ("#nsfw", "#18-plus-media") or a short server/channel title carrying
     * an adult marker as a whole word. Sentences mentioning nsfw ("don't
     * post nsfw here") are talk, not a server, and stay open. Requested
     * stricter 2026-12-28: entering such a server/channel blocks.
     */
    private val DISCORD_NSFW_TITLE = Regex(
        """^(#)?[a-z0-9 _\-]{0,40}\b(nsfw|18\+|18-plus|porn|porno|hentai|xxx|adult|adults-only|adult-only|lewd|ecchi|erotic|erotica|fetish|bdsm|nude|nudes|nudity|sex|sexy|onlyfans|fansly|camgirl|cam-girl|rule34|gonewild|thicc|ahegao|futanari|age-restricted|korhataros)\b[a-z0-9 _\-]{0,24}$"""
    )

    fun discordNsfwTitleIn(texts: List<String>): String? {
        for (text in texts) {
            val t = text.trim()
            if (t.length > 48 || t.split(' ').size > 5) continue
            if (t.contains("don't") || t.contains("dont") || t.contains("no nsfw") ||
                t.contains("nsfw-free") || Regex("""\bsfw\b""").containsMatchIn(t)
            ) continue
            DISCORD_NSFW_TITLE.find(t)?.let { return "discord nsfw: $t" }
        }
        return null
    }

    fun isChannelLabel(text: String): Boolean =
        text.trim().matches(Regex("^#[a-z0-9_-]+$"))
}
