package com.github.jvsena42.loopky.platform

import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException
import com.google.mlkit.genai.common.GenAiException.ErrorCode
import com.google.mlkit.genai.prompt.Candidate
import com.google.mlkit.genai.prompt.GenerateContentRequest
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.SystemInstruction
import com.google.mlkit.genai.prompt.TextPart
import com.google.mlkit.genai.prompt.generateContentRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Gemini Nano, through ML Kit and the system's AICore service. Nothing leaves the device. */
class AndroidOnDeviceModel : OnDeviceModel {

    private val model by lazy { Generation.getClient() }

    /**
     * The only answer worth trusting: on a device without AICore, [download] still reports success
     * and [contextTokens] still returns a number.
     */
    override suspend fun status(): OnDeviceModelStatus = nanoStatus(model.checkStatus())

    override fun download(): Flow<Int> = flow {
        var total = 0L
        model.download().collect { status ->
            when (status) {
                is DownloadStatus.DownloadStarted -> total = status.bytesToDownload
                is DownloadStatus.DownloadProgress ->
                    if (total > 0) emit((status.totalBytesDownloaded * PERCENT / total).toInt().coerceIn(0, PERCENT))
                is DownloadStatus.DownloadFailed -> throw status.e.toModelException()
                else -> emit(PERCENT)
            }
        }
    }

    override suspend fun contextTokens(): Int = mapped { model.getTokenLimit() }

    override suspend fun write(request: ModelRequest): String = mapped {
        // A system prompt is not supported by every Nano version, and is refused where it is not.
        val content = if (model.isSystemPromptAvailable()) {
            generateContentRequest(SystemInstruction(request.instructions), TextPart(request.prompt)) { configure(request) }
        } else {
            generateContentRequest(TextPart("${request.instructions}\n\n${request.prompt}")) { configure(request) }
        }
        val answer = model.generateContent(content).candidates.firstOrNull()
            ?: throw OnDeviceModelException(OnDeviceModelError.Refused)
        if (answer.finishReason == Candidate.FinishReason.MAX_TOKENS) {
            throw OnDeviceModelException(OnDeviceModelError.TooLong)
        }
        answer.text
    }

    private fun GenerateContentRequest.Builder.configure(request: ModelRequest) {
        val settings = request.sampling.toNanoSettings()
        temperature = settings.temperature
        topK = settings.topK
        seed = settings.seed
        maxOutputTokens = request.maxOutputTokens
        candidateCount = 1
    }

    private suspend fun <T> mapped(block: suspend () -> T): T = try {
        block()
    } catch (e: GenAiException) {
        throw e.toModelException()
    }

    private fun GenAiException.toModelException() = OnDeviceModelException(nanoErrorReason(errorCode), this)

    private companion object {
        const val PERCENT = 100
    }
}

internal data class NanoSettings(val temperature: Float, val topK: Int, val seed: Int)

/**
 * ML Kit has no greedy mode by name. One candidate word to choose from is the same thing, and the
 * seed is pinned as well so nothing is left to a default that a new version could change.
 */
internal fun Sampling.toNanoSettings(): NanoSettings = when (this) {
    Sampling.Greedy -> NanoSettings(temperature = 0f, topK = 1, seed = 0)
    is Sampling.Seeded -> NanoSettings(temperature = temperature.toFloat(), topK = SEEDED_TOP_K, seed = seed)
}

internal fun nanoErrorReason(@ErrorCode code: Int): OnDeviceModelError = when (code) {
    // Nano answers only the app on screen. Waiting covers a glance at another app.
    ErrorCode.BUSY, ErrorCode.BACKGROUND_USE_BLOCKED -> OnDeviceModelError.Busy
    ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED -> OnDeviceModelError.QuotaReached
    ErrorCode.REQUEST_TOO_LARGE -> OnDeviceModelError.TooLong
    ErrorCode.REQUEST_PROCESSING_ERROR,
    ErrorCode.RESPONSE_PROCESSING_ERROR,
    ErrorCode.RESPONSE_GENERATION_ERROR,
    -> OnDeviceModelError.Refused
    ErrorCode.NOT_AVAILABLE,
    ErrorCode.NOT_SUPPORTED,
    ErrorCode.NEEDS_SYSTEM_UPDATE,
    ErrorCode.AICORE_INCOMPATIBLE,
    ErrorCode.FEATURE_NOT_FOUND,
    -> OnDeviceModelError.Unavailable
    else -> OnDeviceModelError.Unknown
}

internal fun nanoStatus(@FeatureStatus status: Int): OnDeviceModelStatus = when (status) {
    FeatureStatus.AVAILABLE -> OnDeviceModelStatus.Ready
    FeatureStatus.DOWNLOADABLE -> OnDeviceModelStatus.Downloadable
    FeatureStatus.DOWNLOADING -> OnDeviceModelStatus.Downloading
    else -> OnDeviceModelStatus.Unavailable
}

private const val SEEDED_TOP_K = 40
