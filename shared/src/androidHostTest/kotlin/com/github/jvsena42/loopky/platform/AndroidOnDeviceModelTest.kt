package com.github.jvsena42.loopky.platform

import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.common.GenAiException.ErrorCode
import kotlin.test.Test
import kotlin.test.assertEquals

class AndroidOnDeviceModelTest {

    @Test
    fun greedyLeavesTheModelOneWordToChooseFrom() {
        assertEquals(NanoSettings(temperature = 0f, topK = 1, seed = 0), Sampling.Greedy.toNanoSettings())
    }

    @Test
    fun aSeedReachesTheModel() {
        val settings = Sampling.Seeded(seed = 7, temperature = 0.6).toNanoSettings()

        assertEquals(7, settings.seed)
        assertEquals(0.6f, settings.temperature)
    }

    @Test
    fun onlyAnUsableModelIsReady() {
        assertEquals(OnDeviceModelStatus.Ready, nanoStatus(FeatureStatus.AVAILABLE))
        assertEquals(OnDeviceModelStatus.Downloadable, nanoStatus(FeatureStatus.DOWNLOADABLE))
        assertEquals(OnDeviceModelStatus.Downloading, nanoStatus(FeatureStatus.DOWNLOADING))
        assertEquals(OnDeviceModelStatus.Unavailable, nanoStatus(FeatureStatus.UNAVAILABLE))
    }

    @Test
    fun theErrorsThatDecideWhatHappensNextAreToldApart() {
        assertEquals(OnDeviceModelError.Busy, nanoErrorReason(ErrorCode.BUSY))
        assertEquals(OnDeviceModelError.Busy, nanoErrorReason(ErrorCode.BACKGROUND_USE_BLOCKED))
        assertEquals(OnDeviceModelError.QuotaReached, nanoErrorReason(ErrorCode.PER_APP_BATTERY_USE_QUOTA_EXCEEDED))
        assertEquals(OnDeviceModelError.TooLong, nanoErrorReason(ErrorCode.REQUEST_TOO_LARGE))
        assertEquals(OnDeviceModelError.Unavailable, nanoErrorReason(ErrorCode.FEATURE_NOT_FOUND))
        assertEquals(OnDeviceModelError.Unknown, nanoErrorReason(ErrorCode.UNKNOWN))
    }
}
