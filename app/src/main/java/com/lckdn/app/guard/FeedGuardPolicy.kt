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
     * Age gates that guard a whole chat space (a Discord age-restricted channel, an
     * adults-only community). Deliberately precise phrases only: a bare "nsfw" or
     * "sensitive content" mentioned in a message, a channel name or a settings
     * toggle is not a gate and must not close the conversation.
     */
    private val CHAT_GATES = listOf(
        "age-restricted channel", "age restricted channel",
        "age-restricted community", "age restricted community",
        "age-restricted server", "age restricted server",
        "this channel is age-restricted", "this channel is age restricted",
        "this community is for adults", "adults-only community", "adults only community",
        "you must be at least 18", "you must be 18", "are you over 18",
        "i'm over 18", "im over 18", "over 18 only", "18+ channel", "nsfw channel",
        "confirm your age", "verify your age to view",
        "korhatáros csatorna", "korhataros csatorna",
        "csak 18 éven felülieknek", "csak 18 even felulieknek",
        "elmúltál 18", "elmultal 18", "betöltötted a 18", "betoltotted a 18"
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

    /**
     * A Discord channel label such as "#nsfw-talk". A label in the channel list is
     * not content; entering an age-restricted channel still hits its age gate.
     */
    fun isChannelLabel(text: String): Boolean =
        text.trim().matches(Regex("^#[a-z0-9_-]+$"))
}
