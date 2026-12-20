package dev.usbharu.tolo_staff.runtime

import kotlin.concurrent.Volatile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds the endpoints of the stack the app is currently connected to.
 *
 * Clients read the current value for every request, so selecting another stack
 * URL does not require rebuilding the dependency graph.
 */
class StackEndpointProvider(initial: DeploymentUrls? = null) {
    private val _urls = MutableStateFlow(initial)
    val urls: StateFlow<DeploymentUrls?> = _urls.asStateFlow()

    @Volatile
    var current: DeploymentUrls? = initial
        private set

    fun update(urls: DeploymentUrls) {
        current = urls
        _urls.value = urls
    }
}
