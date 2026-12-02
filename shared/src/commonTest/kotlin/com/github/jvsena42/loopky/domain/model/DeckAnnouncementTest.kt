package com.github.jvsena42.loopky.domain.model

import com.github.jvsena42.loopky.testing.TEST_PUBKY
import com.github.jvsena42.loopky.testing.testCoverImage
import com.github.jvsena42.loopky.testing.testDeck
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeckAnnouncementTest {

    @Test
    fun `created announcement names the deck and links it on the web`() {
        val deck = testDeck(id = "d1", title = "Kanji N5")
        val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).content

        assertTrue(content.startsWith("📚 I published a new deck on Loopky: \"Kanji N5\""), content)
        // pubky.app linkifies only http(s), so the pubky:// address would be dead text there.
        assertTrue(content.endsWith("https://loopky.app/deck/?author=$TEST_PUBKY&id=d1"), content)
        assertFalse(content.contains("pubky://"), content)
    }

    @Test
    fun `follow and clone mention the original author`() {
        val deck = testDeck(title = "Kanji N5")
        val followed = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Followed, AUTHOR).content
        val cloned = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Cloned, AUTHOR).content

        // "pubky" + the whole key is what Nexus indexes as a mention and pubky.app renders as a
        // link to the profile — so the author hears about it, not just the announcer's followers.
        assertTrue(
            followed.contains("Now following \"Kanji N5\" by pubky$AUTHOR"),
            followed,
        )
        assertTrue(
            cloned.contains("Cloned \"Kanji N5\" by pubky$AUTHOR into my library"),
            cloned,
        )
    }

    @Test
    fun `the deck URI is not read as a second mention of its author`() {
        val deck = testDeck(id = "d1", authorPubky = AUTHOR, title = "Kanji N5")

        val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Followed, AUTHOR).content

        // `pubky://` carries the mention prefix too, so the post is scanned the way Nexus scans
        // it: every occurrence of the prefix, keyed on whether a whole key follows. One credit in,
        // one mention out — a second would notify the author twice for one follow.
        assertEquals(listOf(AUTHOR), mentionsIn(content), content)
    }

    @Test
    fun `an unknown author is omitted rather than leaving a dangling by`() {
        val deck = testDeck(title = "Kanji N5")
        val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Followed, authorPubky = "  ").content

        assertTrue(content.contains("following \"Kanji N5\"\n"), content)
        assertTrue(!content.contains(" by "), content)
    }

    @Test
    fun `anything that is not a whole key is dropped rather than half-mentioned`() {
        val deck = testDeck(title = "Kanji N5")
        // A prefix, an over-long string, and 52 characters outside z-base-32: "pubky" in front of
        // any of them mentions nobody while looking like it should.
        val notKeys = listOf(AUTHOR.take(20), "z".repeat(200), "L".repeat(Pubky.LENGTH))

        notKeys.forEach { candidate ->
            val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Followed, candidate).content
            assertTrue(!content.contains(" by "), content)
        }
    }

    @Test
    fun `the cover emoji opens the post`() {
        val deck = testDeck(title = "Kanji N5").copy(coverEmoji = "🇯🇵")
        assertTrue(
            DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).content.startsWith("🇯🇵 "),
        )
    }

    @Test
    fun `a title initial saved as the cover emoji falls back to the icon`() {
        listOf("K", "k", " K ", "ä").forEach { initial ->
            val deck = testDeck(title = "Kanji N5").copy(coverEmoji = initial)
            val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).content
            assertTrue(content.startsWith("📚 I published"), content)
        }
    }

    @Test
    fun `any emoji the deck carries still opens the post`() {
        listOf("🇯🇵", "📚", "1️⃣", "⭐", "™️", "ℹ️", "👩‍🔬", "🅰️").forEach { emoji ->
            val deck = testDeck(title = "Kanji N5").copy(coverEmoji = emoji)
            val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Followed).content
            assertTrue(content.startsWith("$emoji Now following"), content)
        }
    }

    @Test
    fun `a web cover goes in the body where a reader's client will look for it`() {
        val deck = testDeck(
            coverImageRef = testCoverImage().copy(path = "", sha256 = "", url = "https://img.test/c.jpg"),
        )

        val announcement = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created)

        assertEquals("https://img.test/c.jpg", announcement.coverImageUrl)
        // pubky.app previews only the first http(s) link, so the cover has to precede the deck's.
        val content = announcement.content
        assertTrue(content.indexOf("https://img.test/c.jpg") in 0 until content.indexOf(deck.webUrl), content)
    }

    @Test
    fun `a homeserver cover is dropped rather than linked to a URL nobody can fetch`() {
        // Only a Pubky client could resolve pubky://…/media/cafe.png, and the OpenGraph probe on
        // the other end is an ordinary HTTP fetch. Announcing without an image beats a dead link.
        val deck = testDeck(id = "d1", coverImageRef = testCoverImage(sha = "cafe"))

        val announcement = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created)

        assertNull(announcement.coverImageUrl)
        assertTrue(announcement.content.endsWith(deck.webUrl), announcement.content)
    }

    @Test
    fun `a cloned cover pinned to its origin is dropped for the same reason`() {
        val origin = "pubky://otherpk/pub/loopky/decks/src/media/cafe.png"
        val deck = testDeck(coverImageRef = testCoverImage(sha = "cafe").copy(uri = origin))

        assertNull(DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).coverImageUrl)
    }

    @Test
    fun `no cover means no image link`() {
        assertNull(DeckAnnouncement.of(testDeck(), DeckAnnouncement.Kind.Created).coverImageUrl)
    }

    @Test
    fun `an unsplash cover url just over 200 characters is kept`() {
        val deck = testDeck(coverImageRef = testCoverImage().copy(path = "", sha256 = "", url = UNSPLASH_COVER))

        val announcement = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created)

        assertEquals(UNSPLASH_COVER, announcement.coverImageUrl)
        assertTrue(announcement.content.contains(UNSPLASH_COVER), announcement.content)
    }

    @Test
    fun `an over-long cover url is dropped rather than swamping the post`() {
        val long = "https://img.test/" + "q".repeat(500)
        val deck = testDeck(coverImageRef = testCoverImage().copy(path = "", sha256 = "", url = long))

        assertNull(DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).coverImageUrl)
    }

    @Test
    fun `topics never appear in the body`() {
        val deck = testDeck(title = "Kanji N5", tags = listOf(Tag("kanji"), Tag("japanese")))

        val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).content

        // The tag records put chips under the post already; hashtags said it twice.
        assertFalse(content.contains("#"), content)
    }

    @Test
    fun `a deck with no topics still announces itself as a Loopky deck in the community`() {
        val announcement = DeckAnnouncement.of(testDeck(), DeckAnnouncement.Kind.Created)

        assertEquals(listOf(ReservedTags.DECK, ReservedTags.COMMUNITY), announcement.tags)
    }

    @Test
    fun `topics are capped so a post does not trail twenty hashtags`() {
        val many = (1..12).map { Tag("topic$it") }
        val announcement = DeckAnnouncement.of(testDeck(tags = many), DeckAnnouncement.Kind.Created)

        // Five topics plus the two reserved labels; each costs a homeserver write of its own.
        assertEquals(expected = 7, actual = announcement.tags.size)
        assertEquals(listOf(ReservedTags.DECK, ReservedTags.COMMUNITY), announcement.tags.takeLast(2))
    }

    @Test
    fun `a reserved label smuggled onto a deck is not re-announced`() {
        val deck = testDeck(tags = listOf(Tag("loopky-user"), Tag("kanji")))

        assertEquals(
            listOf(Tag("kanji"), ReservedTags.DECK, ReservedTags.COMMUNITY),
            DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Created).tags,
        )
    }

    @Test
    fun `a foreign title is truncated to stay inside the content limit`() {
        val deck = testDeck(title = "x".repeat(500))
        val content = DeckAnnouncement.of(deck, DeckAnnouncement.Kind.Followed, TEST_PUBKY).content

        assertTrue(content.contains("…"), content)
        assertTrue(content.length < SHORT_CONTENT_LIMIT, "was ${content.length}")
    }

    /**
     * Nexus's `find_mentioned_ids`: every occurrence of the prefix whose next 52 characters are a
     * whole key. Mirrored rather than approximated, since that scan is what decides whether the
     * post mentions anyone at all.
     */
    private fun mentionsIn(content: String): List<String> =
        content.windowedSequence(MENTION_PREFIX.length + Pubky.LENGTH)
            .filter { it.startsWith(MENTION_PREFIX) }
            .map { it.drop(MENTION_PREFIX.length) }
            .filter(Pubky::isKey)
            .toList()

    private companion object {
        const val MENTION_PREFIX = "pubky"

        /** A real 52-character z-base-32 key: a mention only renders for an exact one. */
        const val AUTHOR = "3jubjyq4fkh4dq38exrpuo8we6xta8a6rhxnjjzyoo7j4r3f4rjo"

        /** A real deck's cover, 201 characters — one over the cap that used to drop it. */
        const val UNSPLASH_COVER = "https://images.unsplash.com/photo-1455540904194-fc101941273a" +
            "?crop=entropy&cs=tinysrgb&fit=max&fm=jpg" +
            "&ixid=M3w5Nzk3NzV8MHwxfHNlYXJjaHw2fHxlbmdsaXNofGVufDB8fHx8MTc4ODI2MDk1NXww" +
            "&ixlib=rb-4.1.0&q=80&w=1080"

        /** `post_short_content_max_length` in pubky-app-specs. */
        const val SHORT_CONTENT_LIMIT = 2_000
    }
}
