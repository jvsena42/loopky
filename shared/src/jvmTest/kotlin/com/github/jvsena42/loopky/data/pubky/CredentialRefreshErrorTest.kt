package com.github.jvsena42.loopky.data.pubky

import com.github.jvsena42.loopky.domain.model.ErrorReason
import uniffi.pubkycore.PubkyCoreException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CredentialRefreshErrorTest {
    private fun error(status: Int?) = PubkyCoreException.CredentialRefresh(status?.toUShort()).toPubkyError()

    @Test
    fun aRefusedRefreshIsAnExpiredSessionAndNeverAnAbsentRecord() {
        for (status in listOf(401, 403, 404)) {
            assertTrue(error(status).isSessionExpired(), "$status")
            assertFalse(error(status).isNotFound(), "$status")
        }
    }

    @Test
    fun aRefreshThatNeverArrivedIsOffline() {
        assertEquals(ErrorReason.Offline, error(null).toErrorReason())
        assertFalse(error(null).isSessionExpired())
    }

    @Test
    fun aServerFailureKeepsItsStatusAndTheSession() {
        assertEquals(500, error(500).status)
        assertFalse(error(500).isSessionExpired())
        assertTrue(error(429).isRateLimited())
    }
}
