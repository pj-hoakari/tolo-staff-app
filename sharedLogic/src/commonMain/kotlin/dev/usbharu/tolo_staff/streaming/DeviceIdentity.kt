package dev.usbharu.tolo_staff.streaming

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Stable installation identifier shared by connection-state reporting and delivery. */
data class InstallationDeviceId(val value: String)

/** Tracks whether the app is currently in the foreground. */
class AppForegroundState(initialActive: Boolean = false) {
    private val _isActive = MutableStateFlow(initialActive)
    val isActive: StateFlow<Boolean> = _isActive.asStateFlow()

    fun setActive(active: Boolean) {
        _isActive.value = active
    }
}
