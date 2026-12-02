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
}
