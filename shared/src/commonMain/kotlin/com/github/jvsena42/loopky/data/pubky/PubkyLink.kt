package com.github.jvsena42.loopky.data.pubky

import com.github.jvsena42.loopky.domain.model.Pubky
import com.github.jvsena42.loopky.util.decodeUriComponent
import com.github.jvsena42.loopky.util.encodeUriComponent

/**
 * Something a `pubky://` or `https://loopky.app` address can open to inside Loopky.
 *
 * Sharing a deck or a profile writes one of these URIs into a message; tapping it has to land on
 * the screen it names. [PubkyLinks] is the one place that decides which screen that is, so the
 * deep-link intake, the add-friend sheet and the QR scanner all agree on what a pasted string is.
 */
sealed interface PubkyLink {
    /** The account the address belongs to — the first segment of every `pubky://` URI. */
    val pubky: String

    /** Someone's profile: `pubky://{pubky}`, or their `pub/pubky.app/profile.json` record. */
    data class Profile(override val pubky: String) : PubkyLink

    /** One published deck: `pubky://{pubky}/pub/loopky/decks/{deckId}/manifest.json`. */
    data class Deck(override val pubky: String, val deckId: String) : PubkyLink
}

/** Whose recap a [PubkyLinks.recapWebUrl] shows, and for which year. */
data class RecapWebLink(val pubky: String, val year: Int)

/**
 * Recognises the addresses Loopky hands out, in the shapes they come back in.
 *
 * Deliberately forgiving, because everything here arrives from a human: a link tapped in a chat, a
 * QR code, a paste of the whole share message ("Spanish Verbs on Loopky" + the URI on the next
 * line), a bare pubky copied off a profile chip. The strict parser next door ([PubkyUris]) answers
 * a different question — whether a URI *is* exactly a deck manifest, for verifying tags that any
 * account can point anywhere — and must stay strict. This one only has to get the user to the
 * right screen.
 */
object PubkyLinks {

    private const val SCHEME = "pubky://"

    /** The `pk:` prefix pubky.app uses when a pubky travels as text rather than as a URI. */
    private const val PK_PREFIX = "pk:"

    private const val DECKS_PREFIX = "pub/loopky/decks/"

    /**
     * Where a shared link points. An `https` address is clickable in every chat client and in a
     * pubky.app post, where `pubky://` is plain text, and a phone with Loopky installed opens it as
     * a verified App Link; one without lands on a web page that shows the deck and the store link.
     * Query parameters rather than path segments because the site is static GitHub Pages, where a
     * path route would only exist as a `404.html` fallback served with status 404.
     */
    private const val WEB_ORIGIN = "https://loopky.app"
    private val WEB_HOSTS = listOf("loopky.app", "www.loopky.app")
    private const val WEB_DECK_PATH = "deck"
    private const val WEB_PROFILE_PATH = "profile"
    private const val WEB_RECAP_PATH = "recap"
    private const val PARAM_YEAR = "year"
    private const val PARAM_AUTHOR = "author"
    private const val PARAM_DECK = "id"
    private const val PARAM_PUBKY = "pubky"

    /** Punctuation a link keeps when it ends a sentence, which would otherwise join the deck id. */
    private const val TRAILING_PUNCTUATION = ".,;:!?)]}"

    /**
     * The link [text] carries, or `null` if it carries none.
     *
     * Accepts the address on its own or embedded in surrounding prose, so pasting the whole
     * shared message works as well as pasting the link out of it.
     */
    fun parse(text: String): PubkyLink? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return parseExact(trimmed) ?: findIn(trimmed)
    }

    /** [text] as a single address, with nothing around it. */
    private fun parseExact(text: String): PubkyLink? {
        parseWeb(text)?.let { return it }
        val bare = text.removePrefix(PK_PREFIX).trim()
        if (!bare.startsWith(SCHEME)) {
            return Pubky.keyIn(bare)?.let(PubkyLink::Profile)
        }
        val rest = bare.removePrefix(SCHEME)
        val owner = rest.substringBefore('/', missingDelimiterValue = rest)
        if (owner.isEmpty() || owner.any { it.isWhitespace() }) return null
        return fromPath(Pubky.keyIn(owner) ?: owner, path = rest.removePrefix(owner).trim('/'))
    }

    /**
     * Which screen a path under one account points at.
     *
     * An unrecognised path falls back to that account's profile rather than to nothing: the URI
     * still names a person, and landing on them beats a tap that does nothing.
     */
    private fun fromPath(owner: String, path: String): PubkyLink {
        if (!path.startsWith(DECKS_PREFIX)) return PubkyLink.Profile(owner)
        // Anything below the deck root — the manifest, a card chunk, a media blob — is that deck.
        val deckId = path.removePrefix(DECKS_PREFIX).substringBefore('/')
        return if (deckId.isEmpty()) PubkyLink.Profile(owner) else PubkyLink.Deck(owner, deckId)
    }

    /**
     * A `loopky.app` share link. Stricter than the `pubky://` path: the account must be a real key,
     * because a web address is one anybody can hand-edit into a link that opens Loopky.
     */
    private fun parseWeb(text: String): PubkyLink? {
        val (path, params) = webPathAndParams(text) ?: return null
        return when (path) {
            WEB_DECK_PATH -> {
                val author = params[PARAM_AUTHOR]?.takeIf(::isPubky) ?: return null
                val deckId = params[PARAM_DECK]
                    ?.takeIf { id -> id.isNotEmpty() && id.none { it == '/' || it.isWhitespace() } }
                    ?: return null
                PubkyLink.Deck(author, deckId)
            }

            WEB_PROFILE_PATH -> params[PARAM_PUBKY]?.takeIf(::isPubky)?.let(PubkyLink::Profile)
            else -> null
        }
    }

    /** A `loopky.app` address split into its path, without slashes, and its decoded query. */
    private fun webPathAndParams(text: String): Pair<String, Map<String, String>>? {
        val afterHost = WEB_HOSTS.firstNotNullOfOrNull { host ->
            listOf("https://", "http://").firstNotNullOfOrNull { scheme ->
                val prefix = scheme + host
                text.takeIf { it.startsWith(prefix, ignoreCase = true) }?.drop(prefix.length)
            }
        } ?: return null
        if (afterHost.isNotEmpty() && afterHost.first() !in "/?#") return null
        val path = afterHost.substringBefore('#').substringBefore('?').trim('/')
        val params = afterHost.substringBefore('#').substringAfter('?', missingDelimiterValue = "")
            .split('&')
            .mapNotNull { pair ->
                val value = decodeUriComponent(pair.substringAfter('=', missingDelimiterValue = ""))
                value?.let { pair.substringBefore('=') to it }
            }
            .toMap()
        return path to params
    }

    /**
     * The first address embedded in [text].
     *
     * Splitting on whitespace is not enough on its own: a link at the end of a sentence keeps its
     * punctuation, and a trailing `.` or `)` would otherwise become part of a deck id.
     *
     * A `pubky<key>` counts only when there is nothing else: that is how a post mentions someone, and
     * Loopky's own posts about a deck mention its author before linking the deck.
     */
    private fun findIn(text: String): PubkyLink? {
        val tokens = text
            .split(' ', '\t', '\n', '\r', '<', '>', '"', '\'')
            .map { token -> token.trim { it in TRAILING_PUNCTUATION } }
        return tokens
            .filter { it.startsWith(SCHEME) || it.startsWith(PK_PREFIX) || isPubky(it) || isWebLink(it) }
            .firstNotNullOfOrNull(::parseExact)
            ?: tokens.firstNotNullOfOrNull(Pubky::keyIn)?.let(PubkyLink::Profile)
    }

    private fun isWebLink(token: String): Boolean =
        WEB_HOSTS.any { host -> token.contains("://$host", ignoreCase = true) }

    /** True when [candidate] is shaped like a bare pubky. */
    fun isPubky(candidate: String): Boolean = Pubky.isKey(candidate)

    /** True when [candidate] could be the *beginning* of a pubky. See [Pubky.isKeyPrefix]. */
    fun isPubkyPrefix(candidate: String, minLength: Int): Boolean =
        Pubky.isKeyPrefix(candidate, minLength)

    /** The link Loopky shares for someone's profile. The deck equivalent is `Deck.webUrl`. */
    fun profileWebUrl(pubky: String): String =
        "$WEB_ORIGIN/$WEB_PROFILE_PATH/?$PARAM_PUBKY=${encodeUriComponent(pubky)}"

    /**
     * The page that draws [pubky]'s recap for [year] from their public records. Deliberately not a
     * path [parse] recognises: it is for people who do not have the app.
     */
    fun recapWebUrl(pubky: String, year: Int): String =
        "${recapWebUrlPrefix(pubky)}$year"

    /** Whether [url] is a [recapWebUrl] of [pubky]'s, for any year. */
    fun isRecapWebUrlOf(url: String, pubky: String): Boolean {
        val year = url.removePrefix(recapWebUrlPrefix(pubky))
        return year != url && year.isNotEmpty() && year.all { it.isDigit() }
    }

    /**
     * The account and year a [recapWebUrl] names, from any of the shapes [parse] accepts for a
     * `loopky.app` link, or null when [url] is not one. The account must be a real key and the year
     * four ASCII digits, because the Community feed draws a card for whatever this accepts.
     * `isDigit` would also take `２０２６`, which the page cannot read.
     */
    fun parseRecapWebUrl(url: String): RecapWebLink? {
        val (path, params) = webPathAndParams(url.trim()) ?: return null
        if (path != WEB_RECAP_PATH) return null
        val pubky = params[PARAM_PUBKY]?.takeIf(::isPubky) ?: return null
        val year = params[PARAM_YEAR]?.takeIf { it.length == YEAR_DIGITS && it.all { c -> c in '0'..'9' } } ?: return null
        return RecapWebLink(pubky, year.toInt())
    }

    private const val YEAR_DIGITS = 4

    private fun recapWebUrlPrefix(pubky: String): String =
        "$WEB_ORIGIN/$WEB_RECAP_PATH/?$PARAM_PUBKY=${encodeUriComponent(pubky)}&$PARAM_YEAR="
}
