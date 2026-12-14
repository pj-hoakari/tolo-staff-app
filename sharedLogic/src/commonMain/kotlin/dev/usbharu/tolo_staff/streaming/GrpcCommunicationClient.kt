package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.rpc.grpc.GrpcMetadata
import kotlinx.rpc.grpc.append
import kotlinx.rpc.grpc.client.GrpcCallCredentials
import kotlinx.rpc.grpc.client.GrpcClient
import kotlinx.rpc.grpc.client.plus
import kotlinx.rpc.withService
import tolo.operation.v1.DeliveryCoordinationService
import tolo.operation.v1.DigestService
import tolo.operation.v1.OperationControlService
import tolo.operation.v1.StaffCommunicationService
import tolo.realtime.v1.RealtimeFetchService
import tolo.relation.v1.RelationAdminService
import tolo.tenant.v1.TenantService

class GrpcCommunicationClient(
    host: String,
    port: Int,
    secure: Boolean = false,
    private val metadataProvider: GrpcMetadataProvider = NoOpGrpcMetadataProvider,
) {
    private val logger = AppLogger.withTag("GrpcCommunicationClient")
    private val client = GrpcClient(host, port) {
        val transport = if (secure) tls {} else plaintext()
        credentials = transport + MetadataCallCredentials(metadataProvider)
    }

    init {
        logger.info { "Configured gRPC client: host=$host, port=$port, secure=$secure" }
    }

    val staffCommunicationService: StaffCommunicationService by lazy {
        client.withService<StaffCommunicationService>()
    }
    val operationControlService: OperationControlService by lazy {
        client.withService<OperationControlService>()
    }
    val deliveryCoordinationService: DeliveryCoordinationService by lazy {
        client.withService<DeliveryCoordinationService>()
    }
    val digestService: DigestService by lazy {
        client.withService<DigestService>()
    }
    val realtimeFetchService: RealtimeFetchService by lazy {
        client.withService<RealtimeFetchService>()
    }
    val tenantService: TenantService by lazy {
        client.withService<TenantService>()
    }
    val relationAdminService: RelationAdminService by lazy {
        client.withService<RelationAdminService>()
    }
}

private class MetadataCallCredentials(
    private val provider: GrpcMetadataProvider,
) : GrpcCallCredentials {
    override suspend fun GrpcCallCredentials.Context.getRequestMetadata(): GrpcMetadata {
        val values = provider.metadata()
        return GrpcMetadata {
            values.forEach { (name, value) -> append(name, value) }
        }
    }

    override val requiresTransportSecurity: Boolean = false
}
