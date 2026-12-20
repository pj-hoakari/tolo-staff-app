package dev.usbharu.tolo_staff.viewmodel

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlin.coroutines.CoroutineContext

abstract class StateEffectViewModel<S, E>(
    initialState: S,
    coroutineContext: CoroutineContext = Dispatchers.Default
) {
    protected val viewModelScope = CoroutineScope(SupervisorJob() + coroutineContext)

    private val _uiState = MutableStateFlow(initialState)
    val uiState: StateFlow<S> = _uiState.asStateFlow()

    protected val currentState: S
        get() = _uiState.value

    private val effects = Channel<E>(Channel.BUFFERED)

    protected fun updateState(reducer: (S) -> S) {
        _uiState.update(reducer)
    }

    protected fun sendEffect(effect: E) {
        effects.trySend(effect)
    }

    fun observeUiState(onChange: (S) -> Unit): Job =
        uiState.onEach(onChange).launchIn(viewModelScope)

    fun observeEffect(onChange: (E) -> Unit): Job =
        effects.receiveAsFlow().onEach(onChange).launchIn(viewModelScope)

    open fun clear() {
        viewModelScope.cancel()
    }
}
