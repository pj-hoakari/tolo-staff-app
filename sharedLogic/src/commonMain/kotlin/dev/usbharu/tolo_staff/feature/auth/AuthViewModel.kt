package dev.usbharu.tolo_staff.feature.auth

import dev.usbharu.tolo_staff.viewmodel.StateEffectViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlin.coroutines.CoroutineContext

class AuthViewModel(
    repository: AuthRepository,
    coroutineContext: CoroutineContext = Dispatchers.Default,
) : StateEffectViewModel<AuthUiState, Unit>(repository.state.value, coroutineContext) {
    init {
        repository.state
            .onEach { next -> updateState { next } }
            .launchIn(viewModelScope)
    }
}
