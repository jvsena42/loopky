package com.github.jvsena42.loopky.presentation.importflow

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.github.jvsena42.loopky.data.repository.CardDraftingRepository
import com.github.jvsena42.loopky.platform.OnDeviceModelStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Decides whether "Create your deck" offers drafting on the device. */
class CreateDeckViewModel(private val cardDrafting: CardDraftingRepository) : ViewModel() {

    private val _state = MutableStateFlow(CreateDeckUiState())
    val state: StateFlow<CreateDeckUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val offered = cardDrafting.status() != OnDeviceModelStatus.Unavailable
            _state.update { it.copy(canDraftOnDevice = offered) }
        }
    }
}

data class CreateDeckUiState(val canDraftOnDevice: Boolean = false)
