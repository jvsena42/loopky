package com.github.jvsena42.loopky.data.storage

import java.io.IOException
import java.security.GeneralSecurityException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class VaultsTest {

    private var opens = 0
    private var resets = 0

    /** Fails the first [times] opens with [failure], then opens. */
    private fun openFailing(times: Int, failure: () -> Throwable): String? = openOrReset(
        service = "test",
        open = { if (opens++ < times) throw failure() else "vault" },
        reset = { resets++ },
    )

    @Test
    fun aTransientFailureIsRetriedAndNeverResets() {
        assertEquals("vault", openFailing(times = 1) { GeneralSecurityException() })
        assertEquals(0, resets)
    }

    @Test
    fun anUndecryptableVaultIsReset() {
        assertEquals("vault", openFailing(times = 2) { GeneralSecurityException() })
        assertEquals(1, resets)
    }

    @Test
    fun anUnparseableKeysetIsResetEvenWrapped() {
        assertEquals("vault", openFailing(times = 2) { RuntimeException(IOException()) })
        assertEquals(1, resets)
    }

    @Test
    fun aFailureThatIsNotTheFilesLeavesTheVaultAlone() {
        // What Tink's protobuf throws when R8 has renamed a field it looks up by name.
        assertNull(openFailing(times = 2) { RuntimeException("Field keySize_ not found") })
        assertEquals(0, resets)
    }

    @Test
    fun aMissingMethodIsThrownNotReadAsSignedOut() {
        assertFailsWith<NoSuchMethodError> { openFailing(times = 2) { NoSuchMethodError() } }
        assertEquals(0, resets)
    }

    @Test
    fun aVaultThatFailsAfterItsResetIsNull() {
        assertNull(openFailing(times = 3) { GeneralSecurityException() })
        assertEquals(1, resets)
    }
}
