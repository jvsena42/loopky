package com.github.jvsena42.loopky.platform

import kotlinx.coroutines.flow.Flow

enum class OnDeviceModelStatus {
    /** This device has no model Loopky can use, or it is switched off. The feature is hidden. */
    Unavailable,

    /** Supported, and the model has to be fetched first. */
    Downloadable,

    /** The system is already fetching it. */
    Downloading,
    Ready,
}

enum class OnDeviceModelError {
    LanguageUnsupported,

    /** The model's own safety filter declined the material. */
    Refused,

    /** The input and the answer together did not fit the model's context. */
    TooLong,

    /** Another request is running; the same one can succeed later. */
    Busy,

    /** The system's per-app allowance is spent. Retrying now cannot help. */
    QuotaReached,
    Unavailable,
    Unknown,
}

class OnDeviceModelException(
    val reason: OnDeviceModelError,
    cause: Throwable? = null,
) : Exception(reason.name, cause)

data class ModelRequest(
    val instructions: String,
    val prompt: String,
    /** Bounds a runaway answer, which otherwise fills the context and fails the whole request. */
    val maxOutputTokens: Int,
    val sampling: Sampling,
)

/**
 * How the model picks each word. Both are repeatable: one request gets one answer, for as long as
 * the device keeps the same model. There is no unseeded option, so nothing can ask for a guess.
 */
sealed interface Sampling {
    /** Always the likeliest word. */
    data object Greedy : Sampling

    /** A different answer from [Greedy]'s, and the same one each time for the same [seed]. */
    data class Seeded(val seed: Int, val temperature: Double) : Sampling
}

/**
 * The language model the device itself ships: Gemini Nano on Android, Apple Intelligence on iOS.
 *
 * Every request stands alone: an implementation must not carry one's conversation into the next, or
 * the order of requests would change the answers.
 *
 * [status] being [OnDeviceModelStatus.Ready] does not promise that a request succeeds — an iOS
 * simulator older than its Mac reports ready and fails every one.
 */
interface OnDeviceModel {
    suspend fun status(): OnDeviceModelStatus

    /** Fetches the model, emitting 0–100. Completes when it is usable and throws otherwise. */
    fun download(): Flow<Int>

    /** What one request may hold, instructions and answer included. */
    suspend fun contextTokens(): Int

    /** @throws OnDeviceModelException with the reason the model gave. */
    suspend fun write(request: ModelRequest): String
}
