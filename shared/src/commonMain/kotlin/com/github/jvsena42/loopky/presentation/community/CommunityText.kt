package com.github.jvsena42.loopky.presentation.community

import com.github.jvsena42.loopky.data.pubky.PubkyLink
import com.github.jvsena42.loopky.data.pubky.PubkyLinks
import com.github.jvsena42.loopky.domain.model.Pubky

/** A run of a post's text as the screens draw it. */
sealed interface PostSegment {
    data class Plain(val text: String) : PostSegment

    /** An ordinary web link, opened in the browser. */
    data class WebLink(val url: String) : PostSegment

    /** A Loopky deck, by its `loopky.app` link or its `pubky://` address. Drawn as a deck card. */
    data class DeckLink(val authorPubky: String, val deckId: String, val text: String) : PostSegment

    /**
     * Another account, written `pubky{key}` or `pk:{key}` as pubky.app and Nexus read a mention, or
     * as a `pubky://` address or a `loopky.app` profile link.
     */
    data class Mention(val pubky: String, val text: String) : PostSegment
}

/**
 * Splits a post's text into [PostSegment]s. Whitespace is kept in the plain runs exactly as
 * written, so joining every segment's text gives the post back.
 */
object CommunityText {
    private val MENTION_PREFIXES = listOf("pubky", "pk:")
    private const val TRAILING_PUNCTUATION = ".,;:!?)]}\"'"

    fun segments(content: String): List<PostSegment> {
        val out = mutableListOf<PostSegment>()
        val plain = StringBuilder()
        fun flush() {
            if (plain.isNotEmpty()) out += PostSegment.Plain(plain.toString())
            plain.clear()
        }
        var index = 0
        while (index < content.length) {
            if (content[index].isWhitespace()) {
                plain.append(content[index])
                index++
                continue
            }
            val end = (index until content.length).firstOrNull { content[it].isWhitespace() } ?: content.length
            val word = content.substring(index, end)
            val token = word.trimEnd { it in TRAILING_PUNCTUATION }
            val special = token.takeIf { it.isNotEmpty() }?.let(::classify)
            if (special == null) {
                plain.append(word)
            } else {
                flush()
                out += special
                plain.append(word.substring(token.length))
            }
            index = end
        }
        flush()
        return out
    }

    /** The decks a post links to, in order, each once. */
    fun deckLinks(content: String): List<PostSegment.DeckLink> =
        segments(content).filterIsInstance<PostSegment.DeckLink>().distinctBy { it.authorPubky to it.deckId }

    /**
     * The yearly recaps a post links to, in order, each once. The text keeps the link as a
     * [PostSegment.WebLink]; this is what the screens draw a preview card for under it.
     */
    fun recapLinks(content: String): List<RecapLinkPreview> =
        segments(content)
            .filterIsInstance<PostSegment.WebLink>()
            .mapNotNull { web -> PubkyLinks.parseRecapWebUrl(web.url)?.let { RecapLinkPreview(web.url, it.pubky, it.year) } }
            .distinctBy { it.pubky to it.year }

    private fun classify(token: String): PostSegment? {
        mention(token)?.let { return PostSegment.Mention(it, token) }
        val isWeb = token.startsWith("https://", ignoreCase = true) || token.startsWith("http://", ignoreCase = true)
        if (!isWeb && !token.startsWith("pubky://")) return null
        return when (val link = PubkyLinks.parse(token)) {
            is PubkyLink.Deck -> PostSegment.DeckLink(link.pubky, link.deckId, token)
            is PubkyLink.Profile -> PostSegment.Mention(link.pubky, token)
            null -> if (isWeb) PostSegment.WebLink(token) else null
        }
    }

    private fun mention(token: String): String? = MENTION_PREFIXES.firstNotNullOfOrNull { prefix ->
        token.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { Pubky.isKey(it) }
    }
}

/**
 * A recap link drawn as a card: the page's own preview picture, with the year. Fixed rather than
 * read from the page, so showing it makes no request to the site beyond the picture itself.
 */
data class RecapLinkPreview(val url: String, val pubky: String, val year: Int) {
    /** The constants below as properties, which Swift reads plainly. */
    val imageUrl: String get() = IMAGE_URL
    val imageAspectRatio: Float get() = IMAGE_ASPECT_RATIO

    private companion object {
        /** The recap page's `og:image`, 1200×600. */
        const val IMAGE_URL = "https://loopky.app/assets/img/og-recap.png"
        const val IMAGE_ASPECT_RATIO = 2f
    }
}
