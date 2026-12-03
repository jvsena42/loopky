package com.github.jvsena42.loopky.presentation.settings

import com.github.jvsena42.loopky.data.repository.impl.KidsModeRepositoryImpl
import com.github.jvsena42.loopky.testing.FakeKidsModeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class KidsModeViewModelTest {

    private val repo = KidsModeRepositoryImpl(FakeKidsModeStore())

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(StandardTestDispatcher())
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun turningOnAsksForThePinTwice() = runTest {
        val vm = KidsModeViewModel(repo)

        vm.onToggle()
        assertEquals(KidsPinStep.Choose, vm.state.value.pinEntry?.step)
        vm.onPinEntered("2468")
        assertEquals(KidsPinStep.Confirm, vm.state.value.pinEntry?.step)
        vm.onPinEntered("2468")
        advanceUntilIdle()

        assertTrue(vm.state.value.isOn)
        assertNull(vm.state.value.pinEntry)
    }

    @Test
    fun aMismatchedConfirmationStartsOverAndTurnsNothingOn() = runTest {
        val vm = KidsModeViewModel(repo)

        vm.onToggle()
        vm.onPinEntered("2468")
        vm.onPinEntered("1357")
        advanceUntilIdle()

        val entry = vm.state.value.pinEntry
        assertEquals(KidsPinStep.Choose, entry?.step)
        assertEquals(KidsPinError.Mismatch, entry?.error)
        assertFalse(vm.state.value.isOn)
    }

    @Test
    fun turningOffAsksForThePinAndSaysHowManyTriesAreLeft() = runTest {
        repo.turnOn("2468")
        val vm = KidsModeViewModel(repo)

        vm.onToggle()
        assertEquals(KidsPinStep.Unlock, vm.state.value.pinEntry?.step)
        vm.onPinEntered("0000")
        advanceUntilIdle()
        assertEquals(KidsPinError.Wrong(attemptsLeft = 4), vm.state.value.pinEntry?.error)
        assertTrue(vm.state.value.isOn)

        vm.onPinEntered("2468")
        advanceUntilIdle()
        assertFalse(vm.state.value.isOn)
        assertNull(vm.state.value.pinEntry)
    }

    @Test
    fun anIncompletePinIsIgnored() = runTest {
        val vm = KidsModeViewModel(repo)

        vm.onToggle()
        vm.onPinEntered("24")

        assertEquals(KidsPinStep.Choose, vm.state.value.pinEntry?.step)
    }

    @Test
    fun dismissingTheConfirmStepTurnsNothingOn() = runTest {
        val vm = KidsModeViewModel(repo)

        vm.onToggle()
        vm.onPinEntered("2468")
        vm.onDismiss()
        advanceUntilIdle()

        assertFalse(vm.state.value.isOn)
        assertNull(vm.state.value.pinEntry)
    }
}
