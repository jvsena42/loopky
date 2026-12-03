package com.github.jvsena42.loopky.presentation.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.loopky.data.repository.KidsModeRepository
import com.github.jvsena42.loopky.data.repository.KidsPin
import com.github.jvsena42.loopky.data.repository.KidsPinLockedException
import com.github.jvsena42.loopky.data.repository.WrongKidsPinException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Kids mode switch and its PIN pad, and the flag the app's root reads to hide the social
 * surfaces. Turning it on asks for a PIN twice; turning it off asks for it once.
 */
class KidsModeViewModel(private val kidsMode: KidsModeRepository) : ViewModel() {
    private val _state = MutableStateFlow(KidsModeUiState(isOn = kidsMode.isOn.value))
    val state: StateFlow<KidsModeUiState> = _state.asStateFlow()

    /** Held here, never in [state]: the screen has no reason to see it again. */
    private var chosenPin: String? = null

    init {
        kidsMode.isOn
            .onEach { on -> _state.update { it.copy(isOn = on) } }
            .launchIn(viewModelScope)
    }

    fun onToggle() {
        chosenPin = null
        val step = if (_state.value.isOn) KidsPinStep.Unlock else KidsPinStep.Choose
        _state.update { it.copy(pinEntry = KidsPinEntry(step)) }
    }

    fun onPinEntered(pin: String) {
        val entry = _state.value.pinEntry ?: return
        if (entry.isWorking || !KidsPin.isValid(pin)) return
        when (entry.step) {
            KidsPinStep.Choose -> {
                chosenPin = pin
                _state.update { it.copy(pinEntry = KidsPinEntry(KidsPinStep.Confirm)) }
            }
            KidsPinStep.Confirm -> confirm(pin)
            KidsPinStep.Unlock -> unlock(pin)
        }
    }

    fun onDismiss() {
        chosenPin = null
        _state.update { it.copy(pinEntry = null) }
    }

    private fun confirm(pin: String) {
        if (pin != chosenPin) {
            chosenPin = null
            _state.update { it.copy(pinEntry = KidsPinEntry(KidsPinStep.Choose, KidsPinError.Mismatch)) }
            return
        }
        working()
        viewModelScope.launch {
            kidsMode.turnOn(pin)
                .onSuccess { onDismiss() }
                .onFailure { fail(KidsPinStep.Confirm, KidsPinError.Failed) }
        }
    }

    private fun unlock(pin: String) {
        working()
        viewModelScope.launch {
            kidsMode.turnOff(pin)
                .onSuccess { onDismiss() }
                .onFailure { error ->
                    val reason = when (error) {
                        is WrongKidsPinException -> KidsPinError.Wrong(error.attemptsLeft)
                        is KidsPinLockedException -> KidsPinError.Locked(error.retryInSeconds)
                        else -> KidsPinError.Failed
                    }
                    fail(KidsPinStep.Unlock, reason)
                }
        }
    }

    private fun working() {
        _state.update { state -> state.copy(pinEntry = state.pinEntry?.copy(isWorking = true, error = null)) }
    }

    private fun fail(step: KidsPinStep, error: KidsPinError) {
        _state.update { it.copy(pinEntry = KidsPinEntry(step, error)) }
    }
}

data class KidsModeUiState(
    val isOn: Boolean = false,
    /** Null while the PIN pad is closed. */
    val pinEntry: KidsPinEntry? = null,
)

data class KidsPinEntry(
    val step: KidsPinStep,
    val error: KidsPinError? = null,
    val isWorking: Boolean = false,
) {
    val pinLength: Int get() = KidsPin.LENGTH
}

enum class KidsPinStep { Choose, Confirm, Unlock }

sealed interface KidsPinError {
    /** The confirmation did not match; the parent starts again from [KidsPinStep.Choose]. */
    data object Mismatch : KidsPinError

    data class Wrong(val attemptsLeft: Int) : KidsPinError

    data class Locked(val retryInSeconds: Long) : KidsPinError

    data object Failed : KidsPinError
}
