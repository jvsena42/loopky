package com.github.jvsena42.loopky.testing

import com.github.jvsena42.loopky.platform.ModelRequest
import com.github.jvsena42.loopky.platform.OnDeviceModel
import com.github.jvsena42.loopky.platform.OnDeviceModelError
import com.github.jvsena42.loopky.platform.OnDeviceModelException
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** Fails the way the real ones do: a Ready status promises nothing about the next request. */
class FakeOnDeviceModel(
    var status: OnDeviceModelStatus = OnDeviceModelStatus.Ready,
    var context: Int = 4096,
    var downloads: Flow<Int> = flowOf(50, 100),
    var answer: suspend (ModelRequest) -> String = { "Q ${it.prompt.substringAfter('\n')}? | A" },
) : OnDeviceModel {
    val requests = mutableListOf<ModelRequest>()

    override suspend fun status(): OnDeviceModelStatus = status
    override fun download(): Flow<Int> = downloads
    override suspend fun contextTokens(): Int = context
    override suspend fun write(request: ModelRequest): String {
        requests += request
        return answer(request)
    }
}

fun modelFailure(reason: OnDeviceModelError): Nothing = throw OnDeviceModelException(reason)
