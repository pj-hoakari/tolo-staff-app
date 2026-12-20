package dev.usbharu.tolo_staff.streaming

data class OperationsScope(
    val eventId: String = "",
    val eventName: String = "",
    val tenantId: String = "",
    val tenantAccessToken: String = "",
    val accessToken: String = "",
    val venueName: String = "",
    val eventStartsAtIso: String = "",
    val eventEndsAtIso: String = "",
) {
    val isBound: Boolean
        get() = eventId.isNotBlank() && tenantId.isNotBlank() && accessToken.isNotBlank()

    override fun toString(): String =
        "OperationsScope(eventId=$eventId, eventName=$eventName, tenantId=$tenantId, " +
            "tenantAccessToken=redacted, accessToken=redacted, venueName=$venueName, " +
            "eventStartsAtIso=$eventStartsAtIso, eventEndsAtIso=$eventEndsAtIso, isBound=$isBound)"
}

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
