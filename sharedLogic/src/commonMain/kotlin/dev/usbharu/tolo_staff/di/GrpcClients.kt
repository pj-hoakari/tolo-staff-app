package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.streaming.GrpcCommunicationClient

/**
 * The app talks to the same gateway with three different authorities:
 * unauthenticated tenant lookup, tenant-scoped reads, and event-scoped work.
 */
data class GrpcClients(
    val public: GrpcCommunicationClient,
    val tenant: GrpcCommunicationClient,
    val event: GrpcCommunicationClient,
)
