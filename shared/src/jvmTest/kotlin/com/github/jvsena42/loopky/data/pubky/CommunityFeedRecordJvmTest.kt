package com.github.jvsena42.loopky.data.pubky

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The feed ids through the real `libpubkycore`, against blake3 of the spec inputs computed
 * independently (first 16 bytes, Crockford). pubky.app rejects a feed whose id is not its own
 * derivation, so a drift here is a record pubky.app never shows.
 */
class CommunityFeedRecordJvmTest {
    private val client = UniffiPubkyClient()

    private fun id(layout: SocialLayout) =
        CommunityFeedRecord.id(layout) { uri, label -> client.createTagId(uri, label).getOrThrow() }

    @Test
    fun `the pubky-app-specs id`() {
        assertEquals("JH9ENBSQP4MXTZXP47CD3SHR1M", id(SocialLayout.Legacy))
    }

    @Test
    fun `the pubky-social-specs id`() {
        assertEquals("ZKY006ZKT9P6TJGDE94TZS04QW", id(SocialLayout.SocialV1))
    }
}
