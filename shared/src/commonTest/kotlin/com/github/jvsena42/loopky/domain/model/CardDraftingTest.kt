package com.github.jvsena42.loopky.domain.model

import com.github.jvsena42.loopky.platform.Sampling
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class CardDraftingTest {

    private val notes = "The Bastille was stormed in 1789."

    @Test
    fun aRequestIsDecidedByTheMaterialAlone() {
        assertEquals(CardDrafting.requestFor(notes, 4096), CardDrafting.requestFor(notes, 4096))
        assertEquals(Sampling.Greedy, CardDrafting.requestFor(notes, 4096).sampling)
        assertEquals(
            CardDrafting.requestFor(notes, 4096, retry = true),
            CardDrafting.requestFor(notes, 4096, retry = true),
        )
        assertNotEquals(CardDrafting.requestFor(notes, 4096), CardDrafting.requestFor(notes, 4096, retry = true))
    }

    @Test
    fun aRoomierModelIsAskedTheSameThing() {
        assertEquals(CardDrafting.requestFor(notes, 4096), CardDrafting.requestFor(notes, 8192))
        assertEquals(CardDrafting.sectionTokens(4096), CardDrafting.sectionTokens(8192))
    }

    @Test
    fun everyRequestLeavesRoomForItsAnswer() {
        listOf(2048, 4096, 8192).forEach { context ->
            val densest = "字".repeat(CardDrafting.sectionTokens(context))
            val request = CardDrafting.requestFor(densest, context)
            val input = StudyMaterial.estimateTokens(request.instructions + request.prompt)

            assertTrue(input + request.maxOutputTokens <= context, "context $context: $input in")
        }
    }

    @Test
    fun theExampleFollowsTheMaterial() {
        val request = CardDrafting.requestFor("富士山は日本で最も高い山である。", 4096)

        assertTrue(MaterialLanguage.Japanese.cards in request.instructions)
        assertTrue("富士山" in request.prompt)
    }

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

    @Test
    fun aTopicIsAskedForInItsOwnLanguageAndTheSameWayEachTime() {
        val request = CardDrafting.topicRequestFor("Os planetas do sistema solar", 4096)

        assertEquals(request, CardDrafting.topicRequestFor("Os planetas do sistema solar", 4096))
        assertEquals(Sampling.Greedy, request.sampling)
        assertTrue("Qual é a altura do monte Quênia?" in request.instructions)
        assertTrue("Request:\nOs planetas do sistema solar" == request.prompt)
    }
}
