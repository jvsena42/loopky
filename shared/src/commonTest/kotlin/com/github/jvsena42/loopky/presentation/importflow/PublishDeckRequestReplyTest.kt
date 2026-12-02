package com.github.jvsena42.loopky.presentation.importflow

import com.github.jvsena42.loopky.domain.model.PubkyUri
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeCommunityRepository
import com.github.jvsena42.loopky.testing.FakeDeckRepository
import com.github.jvsena42.loopky.testing.FakeDiscoveryRepository
import com.github.jvsena42.loopky.testing.FakeIdentityRepository
import com.github.jvsena42.loopky.testing.FakeImportRepository
import com.github.jvsena42.loopky.testing.FakeMediaRepository
import com.github.jvsena42.loopky.testing.testDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A deck made from a Community request's "Make this deck" offers to answer that request. */
@OptIn(ExperimentalCoroutinesApi::class)
class PublishDeckRequestReplyTest {

    private val importRepo = FakeImportRepository(draft = testDraft("hola" to "hello"))
    private val deckRepo = FakeDeckRepository()
    private val communityRepo = FakeCommunityRepository()
    private val mainDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel() = PublishDeckViewModel(
        importRepository = importRepo,
        deckRepository = deckRepo,
        identityRepository = FakeIdentityRepository(),
        mediaRepository = FakeMediaRepository(),
        discoveryRepository = FakeDiscoveryRepository(),
        appPreferences = FakeAppPreferences(),
        communityRepository = communityRepo,
    )

    @Test
    fun anImportAnsweringARequestOffersTheReplyBeforeTheAnnouncement() = runTest(mainDispatcher) {
        val request = PubkyUri("pubky://asker/pub/pubky.app/posts/0034A")
        importRepo.answering = request
        val vm = viewModel()
        val effects = mutableListOf<PublishDeckEffect>()
        backgroundScope.launch { vm.effects.collect { effects.add(it) } }
        vm.onTitleChanged("Spanish")
        vm.onPublishClick()
        runCurrent()
        advanceTimeBy(11_000L)
        runCurrent()

        val prompt = assertNotNull(vm.state.value.requestReply)
        assertEquals(request, prompt.request)
        assertNull(vm.state.value.sharePrompt)
        assertNull(importRepo.answering, "the request must not outlive the import that answers it")

        vm.onRequestReplyConfirm("I made this deck for you:")
        runCurrent()

        assertEquals(listOf(request to "I made this deck for you:\n\n${prompt.deckUrl}"), communityRepo.replies)
        assertNull(vm.state.value.requestReply)
        assertNotNull(vm.state.value.sharePrompt)
        assertEquals(listOf<PublishDeckEffect>(PublishDeckEffect.RequestReplied), effects)
    }

    @Test
    fun decliningTheRequestReplyPostsNothingAndMovesOn() = runTest(mainDispatcher) {
        importRepo.answering = PubkyUri("pubky://asker/pub/pubky.app/posts/0034A")
        val vm = viewModel()
        vm.onTitleChanged("Spanish")
        vm.onPublishClick()
        runCurrent()
        advanceTimeBy(11_000L)
        runCurrent()

        vm.onRequestReplyDismiss()
        vm.onRequestReplyDismiss()
        runCurrent()

        assertTrue(communityRepo.replies.isEmpty())
        assertNull(vm.state.value.requestReply)
        assertNotNull(vm.state.value.sharePrompt)
    }

    @Test
    fun anOrdinaryImportOffersNoRequestReply() = runTest(mainDispatcher) {
        val vm = viewModel()
        vm.onTitleChanged("Spanish")
        vm.onPublishClick()
        runCurrent()
        advanceTimeBy(11_000L)
        runCurrent()

        assertNull(vm.state.value.requestReply)
        assertNotNull(vm.state.value.sharePrompt)
    }

    @Test
    fun aFailedRequestReplyStillLeavesTheDeckPublished() = runTest(mainDispatcher) {
        importRepo.answering = PubkyUri("pubky://asker/pub/pubky.app/posts/0034A")
        communityRepo.writeFailure = IllegalStateException("homeserver down")
        val vm = viewModel()
        val effects = mutableListOf<PublishDeckEffect>()
        backgroundScope.launch { vm.effects.collect { effects.add(it) } }
        vm.onTitleChanged("Spanish")
        vm.onPublishClick()
        runCurrent()
        advanceTimeBy(11_000L)
        runCurrent()

        vm.onRequestReplyConfirm("Here:")
        runCurrent()

        assertTrue(deckRepo.deleted.isEmpty())
        assertEquals(listOf<PublishDeckEffect>(PublishDeckEffect.RequestReplyFailed), effects)
        assertNotNull(vm.state.value.sharePrompt)
    }

    @Test
    fun doneAndUndoDoNothingBehindTheRequestReply() = runTest(mainDispatcher) {
        importRepo.answering = PubkyUri("pubky://asker/pub/pubky.app/posts/0034A")
        val vm = viewModel()
        vm.onTitleChanged("Spanish")
        vm.onPublishClick()
        runCurrent()
        advanceTimeBy(11_000L)
        runCurrent()

        vm.onDonePublish()
        vm.onUndoPublish()
        runCurrent()

        assertNotNull(vm.state.value.requestReply)
        assertNull(vm.state.value.sharePrompt, "a second settle would raise the share prompt over the reply")
        assertTrue(deckRepo.deleted.isEmpty(), "undo must not delete a deck the reply is about to link")
    }
}
