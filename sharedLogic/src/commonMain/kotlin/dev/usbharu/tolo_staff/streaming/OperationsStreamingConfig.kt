package dev.usbharu.tolo_staff.streaming

data class OperationsStreamingConfig(
    val enabled: Boolean,
    val host: String,
    val port: Int,
    val authPort: Int = 9099,
    val projectId: String = "demo-tolo",
    val applicationId: String = "1:1234567890:tolostaff:streaming",
    val apiKey: String = "fake-api-key",
    val senderId: String = "1234567890",
)

expect fun defaultOperationsStreamingConfig(): OperationsStreamingConfig
