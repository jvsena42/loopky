package com.github.jvsena42.loopky.data.nexus

import com.github.jvsena42.loopky.data.pubky.toErrorReason
import com.github.jvsena42.loopky.domain.model.ErrorReason
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class JvmHttpFetcherTest {

    @Test
    fun aHostThatDoesNotResolveReadsAsOffline() = runTest {
        // `.invalid` never resolves (RFC 6761).
        val error = JvmHttpFetcher().get("https://nexus.invalid/v0/tags/hot").exceptionOrNull()

        assertEquals(ErrorReason.Offline, assertNotNull(error).toErrorReason())
    }
}
