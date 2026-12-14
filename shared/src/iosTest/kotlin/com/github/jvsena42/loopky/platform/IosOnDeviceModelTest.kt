package com.github.jvsena42.loopky.platform

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class IosOnDeviceModelTest {

    private val raw = FakeRawModel()
    private val model = IosOnDeviceModel(raw)
    private val greedy = ModelRequest("rules", "notes", maxOutputTokens = 100, sampling = Sampling.Greedy)

    @Test
    fun theRequestCrossesUnchanged() = runTest {
        raw.answer = { onText, _ -> onText("Q? | A") }

        assertEquals("Q? | A", model.write(greedy))
        assertEquals(greedy, raw.request)
    }

    @Test
    fun theReasonForAFailureSurvivesTheBridge() = runTest {
        raw.answer = { _, onError -> onError(OnDeviceModelError.TooLong) }

        assertEquals(OnDeviceModelError.TooLong, assertFailsWith<OnDeviceModelException> { model.write(greedy) }.reason)
    }

    @Test
    fun stoppingCancelsTheRequestAndALateAnswerIsIgnored() = runTest {
        var late: (String) -> Unit = {}
        raw.answer = { onText, _ -> late = onText }
        val request = async(start = CoroutineStart.UNDISPATCHED) { model.write(greedy) }
        request.cancelAndJoin()
        late("too late")

        assertTrue(raw.isCancelled)
    }

    @Test
    fun aModelTheSystemHasNotFetchedCannotBeDownloadedFromHere() = runTest {
        raw.status = OnDeviceModelStatus.Downloading

        assertFailsWith<OnDeviceModelException> { model.download().toList() }
    }
}

private class FakeRawModel : RawOnDeviceModel {
    var status = OnDeviceModelStatus.Ready
    var answer: (onText: (String) -> Unit, onError: (OnDeviceModelError) -> Unit) -> Unit = { _, _ -> }
    var request: ModelRequest? = null
    var isCancelled = false

    override fun status() = status
    override fun contextTokens() = 4096
    override fun write(
        request: ModelRequest,
        onText: (String) -> Unit,
        onError: (OnDeviceModelError) -> Unit,
    ): RawModelCall {
        this.request = request
        answer(onText, onError)
        return object : RawModelCall {
            override fun cancel() {
                isCancelled = true
            }
        }
    }
}
