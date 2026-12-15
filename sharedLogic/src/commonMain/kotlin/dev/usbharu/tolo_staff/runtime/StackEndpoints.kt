package dev.usbharu.tolo_staff.runtime

/**
 * Holds the endpoints of the stack the app is currently connected to.
 *
 * Clients read the current value for every request, so selecting another stack
 * URL does not require rebuilding the dependency graph.
 */
class StackEndpointProvider(initial: DeploymentUrls? = null) {
    var current: DeploymentUrls? = initial
        private set

    fun update(urls: DeploymentUrls) {
        current = urls
    }
}
