package com.github.jvsena42.loopky.data.storage

import com.github.jvsena42.loopky.data.repository.impl.KidsModeRepositoryImpl
import com.github.jvsena42.loopky.data.storage.StoreRatingGate.Companion.DAYS_BETWEEN_ASKS
import com.github.jvsena42.loopky.data.storage.StoreRatingGate.Companion.SESSIONS_BEFORE_ASKING
import com.github.jvsena42.loopky.testing.FakeAppPreferences
import com.github.jvsena42.loopky.testing.FakeKidsModeStore
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoreRatingGateTest {

    private var day = 100
    private val preferences = FakeAppPreferences()
    private val kidsMode = KidsModeRepositoryImpl(FakeKidsModeStore())
    private val gate = StoreRatingGate(preferences, kidsMode) { day }

    @Test
    fun staysShutUntilEnoughSessionsAreFinished() = runTest {
        repeat(SESSIONS_BEFORE_ASKING - 1) { gate.recordFinishedSession() }
        assertFalse(gate.tryAcquire())

        gate.recordFinishedSession()
        assertTrue(gate.tryAcquire())
    }

    @Test
    fun staysShutBetweenAsksEvenAcrossARestart() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        assertTrue(gate.tryAcquire())
        assertFalse(gate.tryAcquire())

        day += DAYS_BETWEEN_ASKS - 1
        assertFalse(StoreRatingGate(preferences, kidsMode) { day }.tryAcquire())

        day += 1
        assertTrue(gate.tryAcquire())
    }

    @Test
    fun kidsModeNeitherAsksNorCounts() = runTest {
        kidsMode.turnOn("1234").getOrThrow()
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        assertFalse(gate.tryAcquire())

        kidsMode.turnOff("1234").getOrThrow()
        assertFalse(gate.tryAcquire(), "a child's sessions counted")
    }

    @Test
    fun kidsModeShutsAGateThatWasReady() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        kidsMode.turnOn("1234").getOrThrow()

        assertFalse(gate.tryAcquire())
    }
}
