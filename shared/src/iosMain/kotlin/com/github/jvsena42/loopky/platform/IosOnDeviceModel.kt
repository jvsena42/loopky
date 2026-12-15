package com.github.jvsena42.loopky.platform

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Apple's on-device model as Swift can implement it: Foundation Models is a Swift-only framework,
 * and Swift can implement neither suspend functions nor `Result`.
 */
interface RawOnDeviceModel {
    fun status(): OnDeviceModelStatus

    fun contextTokens(): Int

    /** Calls back exactly once, from any thread. */
    fun write(
        request: ModelRequest,
        onText: (String) -> Unit,
        onError: (OnDeviceModelError) -> Unit,
    ): RawModelCall
}

interface RawModelCall {
    fun cancel()
}

class IosOnDeviceModel(private val raw: RawOnDeviceModel) : OnDeviceModel {

    override suspend fun status(): OnDeviceModelStatus = raw.status()

    /** The system fetches Apple's model by itself, with no progress and no way for an app to ask. */
    override fun download(): Flow<Int> = flow {
        if (raw.status() != OnDeviceModelStatus.Ready) throw OnDeviceModelException(OnDeviceModelError.Unavailable)
    }

    override suspend fun contextTokens(): Int = raw.contextTokens()

    override suspend fun write(request: ModelRequest): String = suspendCancellableCoroutine { continuation ->
        val call = raw.write(
            request = request,
            onText = { continuation.resume(it) },
            onError = { continuation.resumeWithException(OnDeviceModelException(it)) },
        )
        continuation.invokeOnCancellation { call.cancel() }
    }
}
