package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.pubky.PubkyError
import com.github.jvsena42.loopky.data.storage.SecureSessionStore
import com.github.jvsena42.loopky.domain.model.KeySource
import com.github.jvsena42.loopky.domain.model.Session
import com.github.jvsena42.loopky.testing.FakeLocalKeyStore
import com.github.jvsena42.loopky.testing.FakePubkyClient
import com.github.jvsena42.loopky.testing.NoopSessionStore
import com.github.jvsena42.loopky.testing.SECOND_TEST_MNEMONIC
import com.github.jvsena42.loopky.testing.VALID_TEST_MNEMONIC
import com.github.jvsena42.loopky.testing.fakePubkyFor
import com.github.jvsena42.loopky.testing.fakeSecretKeyFor
import com.github.jvsena42.loopky.testing.homeserverLookupUnreachable
import com.github.jvsena42.loopky.testing.identityRepository
import com.github.jvsena42.loopky.testing.noHomeserverRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The key lifecycle across mint → register → retry.
 *
 * This layer had no tests, which is why two bugs lived here while the ViewModel tests above them
 * passed: the fakes returned success for whichever repository method was called, so the tests
 * never observed *which* key was registered.
 */
class IdentityRepositoryRegistrationTest {

    private val pubky = FakePubkyClient()
    private val keyStore = FakeLocalKeyStore()

    // Unconfined, so the fire-and-forget cleanup runs the moment it is launched rather than
    // waiting on a scheduler tick this test would then have to guess at.
    private fun TestScope.repository() = identityRepository(
        pubky = pubky,
        localKeyStore = keyStore,
        scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
    )

    @Test
    fun aMintedKeyIsStoredUnregisteredBeforeSignUpIsEvenAttempted() = runTest {
        // If signUp lands but its response is lost, this is the only record that the identity
        // exists at all.
        pubky.signUpFailure = PubkyError("signup failure: 500")

        val result = repository().createLocalAccount("homeserver-z32", "token-1")

        assertTrue(result.isFailure)
        val held = assertNotNull(keyStore.current(), "the key must survive a failed registration")
        assertFalse(held.registered, "it has no account yet")
    }

    @Test
    fun registeringTheHeldKeyAfterAFailureUsesTheSamePubky() = runTest {
        // The whole point. Minting again would strand the first identity — the Pubky Ring failure
        // mode this path exists to avoid.
        pubky.signUpFailure = PubkyError("signup failure: 500")
        val repo = repository()
        repo.createLocalAccount("homeserver-z32", "token-1")
        val mintedPubky = assertNotNull(keyStore.current()).pubky
        pubky.signUpFailure = null
        pubky.signUpCalls.clear()

        val session = repo.registerHeldKey("homeserver-z32", "token-1").getOrThrow()

        assertEquals(mintedPubky, session.identity.pubky)
        assertEquals(1, pubky.signUpCalls.size)
        assertEquals(assertNotNull(keyStore.current()).secretKeyHex, pubky.signUpCalls.single().secretKey)
    }

    @Test
    fun aSuccessfulRegistrationMarksTheKeyRegisteredSoItCannotBeRegisteredTwice() = runTest {
        val repo = repository()
        repo.createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        assertTrue(assertNotNull(keyStore.current()).registered)
        assertTrue(
            repo.registerHeldKey("homeserver-z32", "token-2").isFailure,
            "an account that already exists must not be registered again",
        )
    }

    @Test
    fun aRestoredPhraseWithNoAccountIsHeldSoItCanActuallyBeRegistered() = runTest {
        // Before this, nothing on restore→unregistered stored the key, so the screen's own
        // "Register this key" button threw on a missing key the user never caused.
        pubky.defaultHomeserverLookup = Result.failure(noHomeserverRecord())
        val repo = repository()

        val pubkyHeld = repo.holdKeyForRegistration(KeySource.Phrase(VALID_TEST_MNEMONIC)).getOrThrow()

        assertEquals(fakePubkyFor(fakeSecretKeyFor(VALID_TEST_MNEMONIC)), pubkyHeld)
        val held = assertNotNull(keyStore.current())
        assertFalse(held.registered)
        assertEquals(VALID_TEST_MNEMONIC, held.mnemonic)
    }

    @Test
    fun aHeldRestoredKeyCanThenBeRegisteredForThatSamePubky() = runTest {
        pubky.defaultHomeserverLookup = Result.failure(noHomeserverRecord())
        val repo = repository()
        repo.holdKeyForRegistration(KeySource.Phrase(VALID_TEST_MNEMONIC)).getOrThrow()

        val session = repo.registerHeldKey("homeserver-z32", "token-1").getOrThrow()

        assertEquals(fakePubkyFor(fakeSecretKeyFor(VALID_TEST_MNEMONIC)), session.identity.pubky)
    }

    @Test
    fun registeringWithNothingHeldFailsRatherThanMintingSomethingNew() = runTest {
        // Never mints. A "register" that quietly creates a different identity is the exact bug
        // this method exists to avoid.
        val result = repository().registerHeldKey("homeserver-z32", "token-1")

        assertTrue(result.isFailure)
        assertTrue(pubky.signUpCalls.isEmpty())
    }

    @Test
    fun aHomeserverThatAnswersAboutADifferentPubkyIsAFailureNotASession() = runTest {
        pubky.signUpReturnsPubky = "pksomeoneelse"

        val result = repository().createLocalAccount("homeserver-z32", "token-1")

        assertTrue(result.isFailure, "a session for a key we did not register must not be accepted")
    }

    @Test
    fun callingCreateLocalAccountAgainAfterAFailureKeepsTheSamePubky() = runTest {
        // The retry path, and the fix for the bug that made "Register this key" mint a stranger:
        // three routes re-enter this method with a key already on the device, and minting over it
        // published a different identity than the one the user confirmed.
        pubky.signUpFailure = PubkyError("signup failure: 500")
        val repo = repository()
        repo.createLocalAccount("homeserver-z32", "token-1")
        val first = assertNotNull(keyStore.current()).pubky
        pubky.signUpFailure = null

        val account = repo.createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        assertEquals(first, account.pubky, "the retry must register the key already held")
    }

    @Test
    fun anAlreadyRegisteredKeyIsNotReusedByANewSignup() = runTest {
        // The other side of it: a key with a working account is somebody's identity, and a fresh
        // signup must not re-register it.
        val repo = repository()
        repo.createLocalAccount("homeserver-z32", "token-1").getOrThrow()
        val registered = assertNotNull(keyStore.current()).pubky
        // The fake's RNG is deterministic, so the next mint is spelled out rather than assumed.
        pubky.mintedMnemonic = SECOND_TEST_MNEMONIC

        val second = repo.createLocalAccount("homeserver-z32", "token-2").getOrThrow()

        assertTrue(second.pubky != registered, "a registered key must not be re-registered")
    }

    @Test
    fun aKeyWhoseSessionCouldNotBeSavedIsKeptForTheRetry() = runTest {
        // createLocalAccount mints over a registered key, so marking it before the session is saved
        // would lose the identity on the next attempt.
        var storeIsBroken = true
        val store = object : SecureSessionStore by NoopSessionStore() {
            override suspend fun save(session: Session) = check(!storeIsBroken) { "keystore unavailable" }
        }
        val repo = identityRepository(
            pubky = pubky,
            localKeyStore = keyStore,
            sessionStore = store,
            scope = backgroundScope,
        )
        assertTrue(repo.createLocalAccount("homeserver-z32", "token-1").isFailure)
        val first = assertNotNull(keyStore.current())
        assertFalse(first.registered)
        storeIsBroken = false
        pubky.signUpFailure = PubkyError(USER_EXISTS)
        pubky.mintedMnemonic = SECOND_TEST_MNEMONIC

        val account = repo.createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        assertEquals(first.pubky, account.pubky)
        assertTrue(assertNotNull(keyStore.current()).registered)
    }

    @Test
    fun creatingAnAccountNeverAdoptsAKeyLeftBehindByAnAbandonedRestore() = runTest {
        // "Create an account in Loopky" means a new identity. Adopting whatever unregistered key
        // happened to be on the device meant a user who had earlier restored a phrase with no
        // account, and walked away, got *that* identity instead — and if it came from a recovery
        // file it carries no mnemonic, so the phrase backup step silently disappears too.
        pubky.defaultHomeserverLookup = Result.failure(noHomeserverRecord())
        val repo = repository()
        repo.holdKeyForRegistration(KeySource.Phrase(VALID_TEST_MNEMONIC)).getOrThrow()
        val restored = assertNotNull(keyStore.current()).pubky
        // The fake's RNG is deterministic, so the fresh mint is spelled out.
        pubky.mintedMnemonic = SECOND_TEST_MNEMONIC

        val created = repo.createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        assertTrue(created.pubky != restored, "a new account must not adopt a restored key")
        assertTrue(created.mnemonic.isNotEmpty(), "a minted account must carry its phrase")
    }

    @Test
    fun aRestoredKeyIsStillRegisterableDeliberatelyThroughRegisterHeldKey() = runTest {
        // The other half: adopting a restored key is a real thing to want — it is just something
        // the user confirms by name on the unregistered screen, not something inferred.
        pubky.defaultHomeserverLookup = Result.failure(noHomeserverRecord())
        val repo = repository()
        repo.holdKeyForRegistration(KeySource.Phrase(VALID_TEST_MNEMONIC)).getOrThrow()
        val restored = assertNotNull(keyStore.current()).pubky

        val session = repo.registerHeldKey("homeserver-z32", "token-1").getOrThrow()

        assertEquals(restored, session.identity.pubky)
    }

    @Test
    fun discardingDropsARestoredKeyAndSparesAMintedOne() = runTest {
        // A minted key exists nowhere else, so an interrupted signup is something to let the user
        // finish rather than clean up behind them. A restored one can be retyped.
        pubky.defaultHomeserverLookup = Result.failure(noHomeserverRecord())
        val repo = repository()
        repo.holdKeyForRegistration(KeySource.Phrase(VALID_TEST_MNEMONIC)).getOrThrow()

        repo.discardUnregisteredKey()
        assertNull(keyStore.current(), "an unregistered restored key is dropped")

        pubky.signUpFailure = PubkyError("signup failure: 500")
        repo.createLocalAccount("homeserver-z32", "token-1")
        assertNotNull(keyStore.current(), "the minted key survives its failed signup")

        repo.discardUnregisteredKey()
        assertNotNull(keyStore.current(), "and is never discarded, because nothing else holds it")
    }

    @Test
    fun anAccountCreatedBeforeItsSignInFailedIsSignedInTo() = runTest {
        pubky.signUpFailure = PubkyError("signup succeeded but sign in failed: HTTP transport error")

        repository().createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        val held = assertNotNull(keyStore.current())
        assertTrue(held.registered)
        assertEquals(listOf(held.secretKeyHex), pubky.signInCalls)
    }

    @Test
    fun retryingAfterTheAccountWasCreatedSignsInToTheSamePubky() = runTest {
        pubky.signUpFailure = PubkyError("signup succeeded but sign in failed: HTTP transport error")
        pubky.signInFailure = PubkyError("Failed to sign in: HTTP transport error")
        val repo = repository()
        assertTrue(repo.createLocalAccount("homeserver-z32", "token-1").isFailure)
        val first = assertNotNull(keyStore.current())
        assertFalse(first.registered, "a retry must still be able to pick this key up")
        pubky.signUpFailure = PubkyError(USER_EXISTS)
        pubky.signInFailure = null

        val account = repo.createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        assertEquals(first.pubky, account.pubky)
        assertTrue(assertNotNull(keyStore.current()).registered)
    }

    @Test
    fun anAccountWithNoHomeserverRecordHasItPublishedBeforeSigningIn() = runTest {
        pubky.signUpFailure = PubkyError(USER_EXISTS)
        pubky.defaultHomeserverLookup = Result.failure(noHomeserverRecord())

        repository().createLocalAccount("homeserver-z32", "token-1").getOrThrow()

        val secretKey = assertNotNull(keyStore.current()).secretKeyHex
        assertEquals(listOf(secretKey to "homeserver-z32"), pubky.republishCalls)
    }

    @Test
    fun anExistingHomeserverRecordIsNeverRepointed() = runTest {
        pubky.signUpFailure = PubkyError(USER_EXISTS)
        for (lookup in listOf(Result.success("another-homeserver"), Result.failure(homeserverLookupUnreachable()))) {
            keyStore.clear()
            pubky.defaultHomeserverLookup = lookup

            repository().createLocalAccount("homeserver-z32", "token-1").getOrThrow()

            assertTrue(pubky.republishCalls.isEmpty(), "lookup was $lookup")
        }
    }

    @Test
    fun aFailedRepublishLeavesTheKeyReadyForARetry() = runTest {
        pubky.signUpFailure = PubkyError(USER_EXISTS)
        pubky.republishFailure = PubkyError("Failed to republish homeserver: timed out")

        assertTrue(repository().createLocalAccount("homeserver-z32", "token-1").isFailure)

        assertFalse(assertNotNull(keyStore.current()).registered)
        assertTrue(pubky.signInCalls.isEmpty(), "sign-in needs the record to find the homeserver")
    }

    @Test
    fun aSignUpThatNeverCreatedTheAccountDoesNotTryToSignIn() = runTest {
        pubky.signUpFailure = PubkyError("signup failure: 401 Unauthorized - Invalid token")

        assertTrue(repository().createLocalAccount("homeserver-z32", "token-1").isFailure)

        assertTrue(pubky.signInCalls.isEmpty())
        assertTrue(pubky.republishCalls.isEmpty())
    }

    private companion object {
        const val USER_EXISTS =
            "signup failure: Request failed: Server responded with an error: 409 Conflict - User already exists"
    }
}
