package com.github.jvsena42.loopky.data.repository.impl

import com.github.jvsena42.loopky.data.repository.KidsPinLockedException
import com.github.jvsena42.loopky.data.repository.WrongKidsPinException
import com.github.jvsena42.loopky.testing.FakeKidsModeStore
import com.github.jvsena42.loopky.testing.FakePubkyClient
import com.github.jvsena42.loopky.testing.identityRepository
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KidsModeRepositoryImplTest {

    private var clock = 1_000_000L
    private val store = FakeKidsModeStore()
    private val repo = KidsModeRepositoryImpl(store, now = { clock })

    @Test
    fun turningOnStoresAHashNotThePin() = runTest {
        assertTrue(repo.turnOn("1234").isSuccess)

        assertTrue(repo.isOn.value)
        assertFalse(store.record.orEmpty().contains("1234"))
    }

    @Test
    fun aPinThatIsNotFourDigitsIsRefused() = runTest {
        listOf("", "123", "12345", "12a4", "１２３４").forEach { pin ->
            assertIs<IllegalArgumentException>(repo.turnOn(pin).exceptionOrNull(), pin)
        }
        assertFalse(repo.isOn.value)
        assertNull(store.record)
    }

    @Test
    fun theRightPinTurnsItOffAndForgetsIt() = runTest {
        repo.turnOn("1234")

        assertTrue(repo.turnOff("1234").isSuccess)
        assertFalse(repo.isOn.value)
        assertNull(store.record)
    }

    @Test
    fun aWrongPinLeavesItOnAndCountsDown() = runTest {
        repo.turnOn("1234")

        val error = repo.turnOff("0000").exceptionOrNull()

        assertIs<WrongKidsPinException>(error)
        assertEquals(4, error.attemptsLeft)
        assertTrue(repo.isOn.value)
    }

    @Test
    fun theFifthMissLocksEvenTheRightPinOutUntilTheWaitIsOver() = runTest {
        repo.turnOn("1234")
        repeat(5) { repo.turnOff("0000") }

        val locked = repo.turnOff("1234").exceptionOrNull()
        assertIs<KidsPinLockedException>(locked)
        assertEquals(30, locked.retryInSeconds)
        assertTrue(repo.isOn.value)

        clock += 30_000
        assertTrue(repo.turnOff("1234").isSuccess)
    }

    @Test
    fun eachMissAfterTheLockoutDoublesIt() = runTest {
        repo.turnOn("1234")
        repeat(5) { repo.turnOff("0000") }
        clock += 30_000
        repo.turnOff("0000")

        val locked = assertIs<KidsPinLockedException>(repo.turnOff("1234").exceptionOrNull())
        assertEquals(60, locked.retryInSeconds)
    }

    @Test
    fun theLockoutSurvivesAFreshProcess() = runTest {
        repo.turnOn("1234")
        repeat(5) { repo.turnOff("0000") }

        val restarted = KidsModeRepositoryImpl(store, now = { clock })

        assertTrue(restarted.isOn.value)
        assertIs<KidsPinLockedException>(restarted.turnOff("1234").exceptionOrNull())
    }

    @Test
    fun anUnreadableRecordTurnsOffRatherThanLockingTheParentOut() = runTest {
        val corrupt = FakeKidsModeStore(initial = "not json")
        val repo = KidsModeRepositoryImpl(corrupt, now = { clock })
        assertTrue(repo.isOn.value)

        assertTrue(repo.turnOff("9999").isSuccess)
        assertFalse(repo.isOn.value)
    }

    @Test
    fun signingOutWipesThePin() = runTest {
        repo.turnOn("1234")
        val identity = identityRepository(pubky = FakePubkyClient(), kidsMode = repo)

        assertTrue(identity.signOut().isSuccess)

        assertFalse(repo.isOn.value)
        assertNull(store.record)
    }
}
