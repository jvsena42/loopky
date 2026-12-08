package com.github.jvsena42.loopky.presentation.community

import kotlin.test.Test
import kotlin.test.assertEquals

class CommunityTextTest {
    private val key = "o1gg96ewuojmopcjbz8895478wdtxtzzuxnfjjz8o8e77csa1ngo"

    @Test
    fun `joining the segments gives the post back`() {
        val text = "Try this: https://loopky.app/deck/?author=$key&id=0034A.\n\nThanks pk:$key!"
        val joined = CommunityText.segments(text).joinToString("") {
            when (it) {
                is PostSegment.Plain -> it.text
                is PostSegment.WebLink -> it.url
                is PostSegment.DeckLink -> it.text
                is PostSegment.Mention -> it.text
            }
        }
        assertEquals(text, joined)
    }

    @Test
    fun `a deck link is a deck and trailing punctuation stays text`() {
        val segments = CommunityText.segments("See https://loopky.app/deck/?author=$key&id=0034A.")

        assertEquals(PostSegment.DeckLink(key, "0034A", "https://loopky.app/deck/?author=$key&id=0034A"), segments[1])
        assertEquals(PostSegment.Plain("."), segments[2])
    }

    @Test
    fun `mentions use either prefix and a short key is plain text`() {
        val segments = CommunityText.segments("hi pubky$key and pk:$key and pk:short")

        assertEquals(PostSegment.Mention(key, "pubky$key"), segments[1])
        assertEquals(PostSegment.Mention(key, "pk:$key"), segments[3])
        assertEquals(PostSegment.Plain(" and pk:short"), segments[4])
    }

    @Test
    fun `an ordinary link is a web link`() {
        assertEquals(
            listOf(PostSegment.WebLink("https://example.com/a")),
            CommunityText.segments("https://example.com/a"),
        )
    }

    @Test
    fun `each linked deck is listed once`() {
        val link = "https://loopky.app/deck/?author=$key&id=0034A"
        assertEquals(1, CommunityText.deckLinks("$link $link").size)
    }

    @Test
    fun `a recap link stays a web link and is previewed once`() {
        val url = "https://loopky.app/recap/?pubky=$key&year=2026"
        val text = "My 2026 Loopky Recap\n\n$url\n\nAgain: $url."

        assertEquals(PostSegment.WebLink(url), CommunityText.segments(text)[1])
        assertEquals(listOf(RecapLinkPreview(url, key, 2026)), CommunityText.recapLinks(text))
    }

    @Test
    fun `a recap link without a real key or a four-digit year is not previewed`() {
        val text = listOf(
            "https://loopky.app/recap/?pubky=notakey&year=2026",
            "https://loopky.app/recap/?pubky=$key&year=26",
            "https://loopky.app/recap/?pubky=$key",
            "https://example.com/recap/?pubky=$key&year=2026",
        ).joinToString(" ")

        assertEquals(emptyList(), CommunityText.recapLinks(text))
    }
}
