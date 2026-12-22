package com.github.jvsena42.loopky.presentation.importflow

import com.github.jvsena42.loopky.data.repository.impl.CardDraftingRepositoryImpl
import com.github.jvsena42.loopky.data.repository.impl.ImportRepositoryImpl
import com.github.jvsena42.loopky.domain.model.AgentPrompt
import com.github.jvsena42.loopky.domain.model.StudyMaterial
import com.github.jvsena42.loopky.platform.OnDeviceModelError
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import com.github.jvsena42.loopky.testing.FakeOnDeviceModel
import com.github.jvsena42.loopky.testing.modelFailure
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class MaterialImportViewModelTest {

    private val model = FakeOnDeviceModel()
    private val importRepo = ImportRepositoryImpl()

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = MaterialImportViewModel(CardDraftingRepositoryImpl(model), importRepo)

    private suspend fun MaterialImportViewModel.settled() = state.first { !it.isBusy }

    @Test
    fun aHugeFileIsCutBeforeItReachesTheTextField() = runTest {
        val viewModel = viewModel()
        viewModel.onReadStarted()
        viewModel.onTextRead("a".repeat(StudyMaterial.MAX_CHARS * 3), fileName = "huge.txt")

        assertEquals(StudyMaterial.MAX_CHARS + 1, viewModel.state.value.text.length)
        assertTrue(viewModel.state.value.isOverLimit)
    }

    @Test
    fun draftedCardsWaitInTheReviewQueue() = runTest {
        val viewModel = viewModel()
        viewModel.onTextChanged("photosynthesis")
        viewModel.onCreateCards()
        viewModel.settled()

        assertEquals(listOf("Q photosynthesis?", "A"), importRepo.currentDraft()?.rows?.single()?.fields)
    }

    @Test
    fun partOfTheMaterialFailingIsSaidBeforeTheReview() = runTest {
        model.answer = {
            if (model.requests.size > 1) modelFailure(OnDeviceModelError.Refused)
            "Q | A"
        }
        val viewModel = viewModel()
        viewModel.onTextChanged("word ".repeat(1000))
        viewModel.onCreateCards()
        val state = viewModel.settled()

        assertTrue(assertNotNull(state.skipped).skippedSections > 0)
        assertEquals(1, state.skipped.cards)
    }

    @Test
    fun aRefusalSaysSoAndKeepsTheMaterial() = runTest {
        model.answer = { modelFailure(OnDeviceModelError.Refused) }
        val viewModel = viewModel()
        viewModel.onTextChanged("text")
        viewModel.onCreateCards()
        val state = viewModel.settled()

        assertEquals(MaterialImportError.Refused, state.error)
        assertEquals("text", state.text)
    }

    @Test
    fun anAnswerWithNoCardsIsAnError() = runTest {
        model.answer = { "I cannot help with that." }
        val viewModel = viewModel()
        viewModel.onTextChanged("text")
        viewModel.onCreateCards()

        assertEquals(MaterialImportError.NoCards, viewModel.settled().error)
    }

    @Test
    fun stoppingDiscardsTheRunAndKeepsTheText() = runTest {
        model.answer = { CompletableDeferred<String>().await() }
        val viewModel = viewModel()
        viewModel.onTextChanged("text")
        viewModel.onCreateCards()
        assertTrue(viewModel.state.value.isBusy)

        viewModel.onStop()

        assertFalse(viewModel.state.value.isBusy)
        assertNull(viewModel.state.value.error)
        assertEquals("text", viewModel.state.value.text)
        assertNull(importRepo.currentDraft())
    }

    @Test
    fun readFilesAddUpAndTheFirstNamesTheDeck() = runTest {
        val viewModel = viewModel()
        viewModel.onReadStarted()
        assertFalse(viewModel.state.value.canCreate)
        viewModel.onTextRead("chapter\r\none", fileName = "cell_biology.pdf")
        viewModel.onReadStarted()
        viewModel.onTextRead("chapter two", fileName = "more.pdf")
        assertEquals("chapter\none\n\nchapter two", viewModel.state.value.text)

        viewModel.onCreateCards()
        viewModel.settled()

        assertEquals("cell biology", importRepo.currentDraft()?.suggestedTitle)
    }

    @Test
    fun aStoppedReadIsNotAddedWhenItFinishes() = runTest {
        val viewModel = viewModel()
        viewModel.onReadStarted()
        viewModel.onStop()
        viewModel.onTextRead("late", fileName = null)

        assertEquals("", viewModel.state.value.text)
    }

    @Test
    fun aPictureWithNoWordsSaysSo() = runTest {
        val viewModel = viewModel()
        viewModel.onTextChanged("kept")
        viewModel.onReadStarted()
        viewModel.onTextRead(" \n", fileName = "beach.jpg")

        assertEquals(MaterialImportError.NoText, viewModel.state.value.error)
        assertEquals("kept", viewModel.state.value.text)
    }

    @Test
    fun theModelHasToBeFetchedFirst() = runTest {
        model.status = OnDeviceModelStatus.Downloadable
        val viewModel = viewModel()
        viewModel.onTextChanged("text")
        assertTrue(viewModel.state.value.needsDownload)
        assertFalse(viewModel.state.value.canCreate)

        model.status = OnDeviceModelStatus.Ready
        viewModel.onDownloadModel()

        assertTrue(viewModel.settled().canCreate)
    }

    @Test
    fun aFailedDownloadCanBeTriedAgain() = runTest {
        model.status = OnDeviceModelStatus.Downloadable
        model.downloads = flow { error("no space") }
        val viewModel = viewModel()
        viewModel.onDownloadModel()
        val state = viewModel.settled()

        assertEquals(MaterialImportError.DownloadFailed, state.error)
        assertTrue(state.needsDownload)
    }

    @Test
    fun onlyTheBeginningOfOverlongMaterialIsReadAndTheScreenKnows() = runTest {
        val viewModel = viewModel()
        viewModel.onTextChanged("a".repeat(StudyMaterial.MAX_CHARS + 1))

        assertTrue(viewModel.state.value.isOverLimit)
    }

    @Test
    fun aPastedAgentPromptIsDraftedAsItsRequest() = runTest {
        model.status = OnDeviceModelStatus.Ready
        val viewModel = viewModel()
        viewModel.onTextChanged(AgentPrompt.build("Spanish verbs, 20 cards"))

        assertEquals("Spanish verbs, 20 cards", viewModel.state.value.agentRequest)
        viewModel.onCreateCards()
        // The parse runs on Dispatchers.Default. Left running, it resumes on a Main that teardown
        // already reset, and the crash is blamed on whichever test comes next.
        viewModel.settled()

        assertEquals("Request:\nSpanish verbs, 20 cards", model.requests.single().prompt)
    }

    @Test
    fun aPastedPromptWithNoRequestCannotBeDrafted() = runTest {
        model.status = OnDeviceModelStatus.Ready
        val viewModel = viewModel()
        viewModel.onTextChanged(AgentPrompt.build(""))

        assertTrue(viewModel.state.value.isAgentPrompt)
        assertFalse(viewModel.state.value.canCreate)
        viewModel.onCreateCards()
        assertTrue(model.requests.isEmpty())
    }
}
