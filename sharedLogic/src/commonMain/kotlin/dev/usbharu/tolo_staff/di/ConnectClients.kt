package dev.usbharu.tolo_staff.di

import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.GrpcDpopProofProvider
import dev.usbharu.tolo_staff.streaming.GrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.NoOpGrpcMetadataProvider
import dev.usbharu.tolo_staff.streaming.createConnectHttpClient
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The app talks to the same gateway with three different authorities:
 * unauthenticated tenant lookup, tenant-scoped reads, and event-scoped work.
 */
data class ConnectClients(
    val public: ConnectCommunicationClient,
    val tenant: ConnectCommunicationClient,
    val event: ConnectCommunicationClient,
) {
    fun close() {
        public.close()
    }
}

internal fun createConnectClients(
    gatewayUrlProvider: () -> String,
    publicMetadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
    tenantMetadataProvider: GrpcMetadataProvider,
    eventMetadataProvider: GrpcMetadataProvider,
    dpopProofProvider: GrpcDpopProofProvider? = null,
    timeout: Duration = DEFAULT_CONNECT_TIMEOUT,
): ConnectClients {
    val httpClient = createConnectHttpClient(timeout.inWholeMilliseconds)
    fun client(
        metadataProvider: GrpcMetadataProvider,
        proofProvider: GrpcDpopProofProvider? = null,
    ) = ConnectCommunicationClient(
        gatewayUrlProvider = gatewayUrlProvider,
        metadataProvider = metadataProvider,
        timeout = timeout,
        dpopProofProvider = proofProvider,
        httpClient = httpClient,
    )

    return ConnectClients(
        public = client(publicMetadataProvider),
        tenant = client(tenantMetadataProvider, dpopProofProvider),
        event = client(eventMetadataProvider, dpopProofProvider),
    )
}

private val DEFAULT_CONNECT_TIMEOUT = 30.seconds
