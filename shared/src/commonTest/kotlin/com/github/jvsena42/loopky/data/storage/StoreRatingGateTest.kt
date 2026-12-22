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
        assertFalse(gate.isOpen())

        gate.recordFinishedSession()
        assertTrue(gate.isOpen())
    }

    @Test
    fun staysShutBetweenAsksEvenAcrossARestart() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        assertTrue(gate.isOpen())
        assertTrue(gate.isOpen(), "looking spent the ask")
        gate.markAsked()
        assertFalse(gate.isOpen())

        day += DAYS_BETWEEN_ASKS - 1
        assertFalse(StoreRatingGate(preferences, kidsMode) { day }.isOpen())

        day += 1
        assertTrue(gate.isOpen())
    }

    @Test
    fun kidsModeNeitherAsksNorCounts() = runTest {
        kidsMode.turnOn("1234").getOrThrow()
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        assertFalse(gate.isOpen())

        kidsMode.turnOff("1234").getOrThrow()
        assertFalse(gate.isOpen(), "a child's sessions counted")
    }

    @Test
    fun kidsModeShutsAGateThatWasReady() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        kidsMode.turnOn("1234").getOrThrow()

        assertFalse(gate.isOpen())
    }

    @Test
    fun aClockSetBackDoesNotShutTheGateForYears() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        day = 2000
        gate.markAsked()

        day = 1999
        assertFalse(gate.isOpen(), "flying west asked twice")
        day = 100
        assertTrue(gate.isOpen())
    }

    @Test
    fun aGoalIsAskedAboutOnceAndOnlyOnItsOwnDay() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        assertFalse(gate.isOpenAfterGoal())

        gate.noteGoalReached()
        assertTrue(gate.isOpenAfterGoal())
        day += 1
        assertFalse(gate.isOpenAfterGoal(), "yesterday's goal was still owed")

        gate.noteGoalReached()
        gate.withdrawGoal()
        assertFalse(gate.isOpenAfterGoal())

        gate.noteGoalReached()
        gate.markAsked()
        assertFalse(gate.isOpenAfterGoal())
    }

    @Test
    fun aGoalMetInKidsModeIsNotOwedOnceItIsTurnedOff() = runTest {
        repeat(SESSIONS_BEFORE_ASKING) { gate.recordFinishedSession() }
        kidsMode.turnOn("1234").getOrThrow()
        gate.noteGoalReached()
        kidsMode.turnOff("1234").getOrThrow()

        assertFalse(gate.isOpenAfterGoal())
    }
}
