package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.repository.DraftingEvent
import com.github.jvsena42.loopky.platform.ModelRequest
import com.github.jvsena42.loopky.platform.OnDeviceModelError
import com.github.jvsena42.loopky.platform.OnDeviceModelException
import com.github.jvsena42.loopky.platform.Sampling
import com.github.jvsena42.loopky.testing.FakeOnDeviceModel
import com.github.jvsena42.loopky.testing.modelFailure
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CardDraftingRepositoryImplTest {

    private val model = FakeOnDeviceModel()
    private val repository = CardDraftingRepositoryImpl(model)

    /** Three sections at the 512-token size a 4096 context gives. */
    private val material = listOf("alpha", "beta", "gamma").joinToString("\n\n") { "$it ".repeat(250).trim() }

    private suspend fun drafted(): DraftingEvent.Done = assertIs(repository.draft(material).last())

    @Test
    fun everySectionIsDraftedAndReported() = runTest {
        val events = repository.draft(material).toList()

        val sections = events.filterIsInstance<DraftingEvent.Progress>()
        assertEquals(sections.indices.map { it + 1 }, sections.map { it.section })
        assertEquals(sections.size, model.requests.size)
        assertEquals(0, assertIs<DraftingEvent.Done>(events.last()).skippedSections)
    }

    @Test
    fun aFailedSectionIsSkippedAndCounted() = runTest {
        model.answer = {
            if ("beta" in it.prompt) modelFailure(OnDeviceModelError.Refused)
            "Q${model.requests.size} | A"
        }

        val done = drafted()

        assertTrue(done.skippedSections > 0)
        assertEquals(done.sections - done.skippedSections, done.cards.size)
    }

    @Test
    fun aTopicIsOneRequestRetriedOnceWithAFixedSeed() = runTest {
        var first = true
        model.answer = {
            if (first) { first = false; modelFailure(OnDeviceModelError.TooLong) }
            "Who wrote Dom Casmurro? | Machado de Assis"
        }

        val done = assertIs<DraftingEvent.Done>(repository.draftTopic("Brazilian novels").last())

        assertEquals(listOf("Who wrote Dom Casmurro?"), done.cards.map { it.front })
        assertEquals(model.requests[0].prompt, model.requests[1].prompt)
        assertIs<Sampling.Seeded>(model.requests[1].sampling)
    }

    @Test
    fun aRunawaySectionIsRetriedInHalvesWithAFixedSeed() = runTest {
        var first = true
        model.answer = {
            if (first) { first = false; modelFailure(OnDeviceModelError.TooLong) }
            "Q${model.requests.size} | A"
        }

        assertEquals(0, drafted().skippedSections)
        assertTrue(model.requests[1].prompt.length < model.requests[0].prompt.length)
        assertEquals(Sampling.Greedy, model.requests[0].sampling)
        val retry = assertIs<Sampling.Seeded>(model.requests[1].sampling)
        assertEquals(retry, model.requests[2].sampling)
    }

    @Test
    fun theSameMaterialGivesTheSameRequestsAndTheSameCards() = runTest {
        suspend fun run(): Pair<List<ModelRequest>, DraftingEvent.Done> {
            val fresh = FakeOnDeviceModel()
            var calls = 0
            fresh.answer = { request ->
                if (++calls == 2) modelFailure(OnDeviceModelError.TooLong)
                "Q ${request.hashCode()}? | A"
            }
            val done = CardDraftingRepositoryImpl(fresh).draft(material).last()
            return fresh.requests.toList() to assertIs<DraftingEvent.Done>(done)
        }

        assertEquals(run(), run())
    }

    @Test
    fun aBusyModelIsAskedTheSameThingAgain() = runTest {
        var refusals = 1
        model.answer = { if (refusals-- > 0) modelFailure(OnDeviceModelError.Busy) else "Q? | A" }
        drafted()

        assertEquals(model.requests[0], model.requests[1])
    }

    @Test
    fun aBusyModelIsWaitedFor() = runTest {
        var refusals = 2
        model.answer = {
            if (refusals-- > 0) modelFailure(OnDeviceModelError.Busy)
            "Q${model.requests.size} | A"
        }

        assertEquals(0, drafted().skippedSections)
    }

    @Test
    fun aSpentQuotaKeepsWhatWasDraftedAndStopsAsking() = runTest {
        model.answer = {
            if (model.requests.size > 1) modelFailure(OnDeviceModelError.QuotaReached)
            "Q | A"
        }

        val done = drafted()

        assertEquals(1, done.cards.size)
        assertEquals(2, model.requests.size)
        assertEquals(done.sections - 1, done.skippedSections)
    }

    @Test
    fun noCardsAtAllFailsWithTheFirstReason() = runTest {
        model.answer = { modelFailure(OnDeviceModelError.LanguageUnsupported) }

        val failure = assertFailsWith<OnDeviceModelException> { repository.draft(material).toList() }

        assertEquals(OnDeviceModelError.LanguageUnsupported, failure.reason)
    }

    @Test
    fun aQuestionRepeatedAcrossSectionsIsKeptOnce() = runTest {
        model.answer = { "Same? | A" }

        assertEquals(1, drafted().cards.size)
    }
}
