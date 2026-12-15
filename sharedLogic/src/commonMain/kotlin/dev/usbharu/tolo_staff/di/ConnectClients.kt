package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient

/**
 * The app talks to the same gateway with three different authorities:
 * unauthenticated tenant lookup, tenant-scoped reads, and event-scoped work.
 */
data class ConnectClients(
    val public: ConnectCommunicationClient,
    val tenant: ConnectCommunicationClient,
    val event: ConnectCommunicationClient,
)
