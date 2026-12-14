package dev.usbharu.tolo_staff.streaming

data class OperationsScope(
    val eventId: String = "",
    val eventName: String = "",
    val tenantId: String = "",
    val tenantAccessToken: String = "",
    val accessToken: String = "",
)

fun OperationsScope.eventGrpcMetadataProvider(): GrpcMetadataProvider =
    if (accessToken.isBlank()) {
        NoOpGrpcMetadataProvider
    } else {
        GrpcMetadataProvider { mapOf("authorization" to "Bearer $accessToken") }
    }

fun OperationsScope.tenantGrpcMetadataProvider(): GrpcMetadataProvider =
    if (tenantAccessToken.isBlank()) {
        NoOpGrpcMetadataProvider
    } else {
        GrpcMetadataProvider { mapOf("authorization" to "Bearer $tenantAccessToken") }
    }

fun OperationsScope.grpcMetadataProvider(): GrpcMetadataProvider =
    eventGrpcMetadataProvider()
