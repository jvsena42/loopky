package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.repository.CardDraftingRepository
import com.github.jvsena42.loopky.data.repository.DraftingEvent
import com.github.jvsena42.loopky.domain.model.CardDrafting
import com.github.jvsena42.loopky.domain.model.GeneratedCard
import com.github.jvsena42.loopky.domain.model.StudyMaterial
import com.github.jvsena42.loopky.platform.ModelRequest
import com.github.jvsena42.loopky.platform.OnDeviceModel
import com.github.jvsena42.loopky.platform.OnDeviceModelError
import com.github.jvsena42.loopky.platform.OnDeviceModelException
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import com.github.jvsena42.loopky.util.Log
import com.github.jvsena42.loopky.util.runSuspendCatching
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

internal class CardDraftingRepositoryImpl(private val model: OnDeviceModel) : CardDraftingRepository {

    override suspend fun status(): OnDeviceModelStatus =
        runSuspendCatching { model.status() }.getOrElse {
            Log.e(TAG, "status: FAILED — ${it.message}", it)
            OnDeviceModelStatus.Unavailable
        }

    override fun download(): Flow<Int> = model.download()

    override fun draft(material: String): Flow<DraftingEvent> = flow {
        val context = model.contextTokens()
        val sections = StudyMaterial.sections(material.take(StudyMaterial.MAX_CHARS), sectionTokens(context))
        var cards = emptyList<GeneratedCard>()
        var skipped = 0
        var failure: OnDeviceModelException? = null

        for ((index, section) in sections.withIndex()) {
            emit(DraftingEvent.Progress(index + 1, sections.size, cards.size))
            runSuspendCatching { writeSection(section, context) }
                .onSuccess { cards = CardDrafting.keep(cards + it) }
                .onFailure { err ->
                    val known = err as? OnDeviceModelException
                        ?: OnDeviceModelException(OnDeviceModelError.Unknown, err)
                    Log.e(TAG, "draft: section ${index + 1}/${sections.size} skipped — ${known.reason}", err)
                    failure = failure ?: known
                    skipped++
                    if (known.reason in FATAL) {
                        skipped += sections.size - index - 1
                        break
                    }
                }
        }
        failure?.let { if (cards.isEmpty()) throw it }
        emit(DraftingEvent.Done(cards, sections.size, skipped))
    }

    /** One section, and its halves once if the whole of it did not fit or ran away. */
    private suspend fun writeSection(section: String, context: Int): List<GeneratedCard> =
        runSuspendCatching { request(section, context, FIRST_TEMPERATURE) }.getOrElse { err ->
            if ((err as? OnDeviceModelException)?.reason != OnDeviceModelError.TooLong) throw err
            StudyMaterial.halves(section).flatMap { request(it, context, RETRY_TEMPERATURE) }
        }

    private suspend fun request(section: String, context: Int, temperature: Double): List<GeneratedCard> {
        val request = ModelRequest(
            instructions = CardDrafting.instructionsFor(section),
            prompt = CardDrafting.promptFor(section),
            maxOutputTokens = context / OUTPUT_SHARE,
            temperature = temperature,
        )
        for (wait in BUSY_WAITS_MS) {
            val attempt = runSuspendCatching { model.write(request) }
            val busy = (attempt.exceptionOrNull() as? OnDeviceModelException)?.reason == OnDeviceModelError.Busy
            if (!busy) return CardDrafting.parse(attempt.getOrThrow())
            delay(wait)
        }
        return CardDrafting.parse(model.write(request))
    }

    /** Small even where the context is not: shorter sections leave fewer facts out. */
    private fun sectionTokens(context: Int): Int = (context / SECTION_SHARE).coerceIn(MIN_SECTION, MAX_SECTION)

    private companion object {
        const val TAG = "Loopky/CardDrafting"

        /** Every later section would fail the same way. */
        val FATAL = setOf(OnDeviceModelError.QuotaReached, OnDeviceModelError.Unavailable)

        val BUSY_WAITS_MS = listOf(1_000L, 3_000L, 8_000L)
        const val FIRST_TEMPERATURE = 0.2
        const val RETRY_TEMPERATURE = 0.6
        const val SECTION_SHARE = 8
        const val MIN_SECTION = 200
        const val MAX_SECTION = 600
        const val OUTPUT_SHARE = 3
    }
}
