package com.github.jvsena42.loopky.domain.model

import kotlin.test.Test
import kotlin.test.assertEquals

class CardDraftingTest {

    @Test
    fun readsOneCardPerLine() {
        val answer = "When did it begin? | 1789\nWho led it? | Robespierre"

        assertEquals(
            listOf(GeneratedCard("When did it begin?", "1789"), GeneratedCard("Who led it?", "Robespierre")),
            CardDrafting.parse(answer),
        )
    }

    @Test
    fun readsPastTheDecorationASmallModelAdds() {
        val answer = """
            Here are your flashcards:
            front | back
            --- | ---
            1. **When?** | 1789
            - Front: Who? | Back: Robespierre
            | Where? | Paris |
        """.trimIndent()

        assertEquals(
            listOf(GeneratedCard("When?", "1789"), GeneratedCard("Who?", "Robespierre"), GeneratedCard("Where?", "Paris")),
            CardDrafting.parse(answer),
        )
    }

    @Test
    fun aNumberedYearIsNotAListMarker() {
        assertEquals(listOf(GeneratedCard("1789", "Revolution")), CardDrafting.parse("1789 | Revolution"))
    }

    @Test
    fun dropsALineCutOffByTheOutputLimit() {
        assertEquals(listOf(GeneratedCard("A?", "b")), CardDrafting.parse("A? | b\nWhat is the capi"))
        assertEquals(emptyList(), CardDrafting.parse("What is it? |"))
    }

    @Test
    fun keepsTheFirstCardThatAsksAQuestion() {
        val kept = CardDrafting.keep(listOf(GeneratedCard("capital", "Lima"), GeneratedCard("Capital ", "Bogotá")))

        assertEquals(listOf(GeneratedCard("capital", "Lima")), kept)
    }

    @Test
    fun dropsAFrontThatGivesItsAnswerAway() {
        assertEquals(
            emptyList(),
            CardDrafting.keep(listOf(GeneratedCard("Robespierre led the Terror. Who was it?", "Robespierre"))),
        )
    }

    @Test
    fun aShortAnswerInTheFrontAndACognateAreFair() {
        val cards = listOf(GeneratedCard("Is 7 odd or even?", "odd"), GeneratedCard("hotel", "hotel"))

        assertEquals(cards, CardDrafting.keep(cards))
    }
}
