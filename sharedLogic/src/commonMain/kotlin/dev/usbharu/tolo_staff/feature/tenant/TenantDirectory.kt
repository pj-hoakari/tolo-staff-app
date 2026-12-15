package dev.usbharu.tolo_staff.feature.tenant

import com.google.protobuf.kotlin.Timestamp
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import kotlin.time.Instant
import tolo.tenant.v1.Event
import tolo.tenant.v1.EventStatus
import tolo.tenant.v1.ListEventsRequest
import tolo.tenant.v1.ResolveTenantSubdomainRequest
import tolo.tenant.v1.invoke

data class TenantIdentity(
    val subdomain: String,
    val tenantId: String,
)

data class TenantEvent(
    val eventId: String,
    val name: String,
    val status: TenantEventStatus,
    val venueName: String = "",
    val startTimeIso: String = "",
    val endTimeIso: String = "",
)

enum class TenantEventStatus {
    DRAFT,
    OPEN,
    LOCKED,
    CLOSED,
    ARCHIVED,
    UNKNOWN,
}

interface TenantDirectory {
    suspend fun resolveTenant(subdomain: String): TenantIdentity
    suspend fun listEvents(tenantId: String): List<TenantEvent>
}

class GrpcTenantDirectory(
    private val publicClient: ConnectCommunicationClient,
    private val tenantClient: ConnectCommunicationClient,
) : TenantDirectory {
    private val logger = AppLogger.withTag("GrpcTenantDirectory")

    override suspend fun resolveTenant(subdomain: String): TenantIdentity {
        require(subdomain.isNotBlank()) { "subdomain must not be blank" }
        logger.info { "Resolving tenant subdomain: subdomain=$subdomain" }
        val response = publicClient.tenantService.ResolveTenantSubdomain(
            ResolveTenantSubdomainRequest {
                this.subdomain = subdomain
            }
        )
        val tenantId = response.tenantId
        require(tenantId.isNotBlank()) { "Tenant Management returned a blank tenant id" }
        logger.info { "Resolved tenant subdomain: subdomain=$subdomain, tenantId=$tenantId" }
        return TenantIdentity(subdomain = subdomain, tenantId = tenantId)
    }

    override suspend fun listEvents(tenantId: String): List<TenantEvent> {
        require(tenantId.isNotBlank()) { "tenantId must not be blank" }
        logger.info { "Listing tenant events: tenantId=$tenantId" }
        val response = tenantClient.tenantService.ListEvents(
            ListEventsRequest {
                this.tenantId = tenantId
                includeArchived = false
            }
        )
        return response.events
            .map(Event::toTenantEvent)
            .also { logger.info { "Listed tenant events: tenantId=$tenantId, count=${it.size}" } }
    }
}

internal fun Event.toTenantEvent(): TenantEvent =
    TenantEvent(
        eventId = eventId,
        name = name,
        status = when (status) {
            EventStatus.EVENT_STATUS_DRAFT -> TenantEventStatus.DRAFT
            EventStatus.EVENT_STATUS_OPEN -> TenantEventStatus.OPEN
            EventStatus.EVENT_STATUS_LOCKED -> TenantEventStatus.LOCKED
            EventStatus.EVENT_STATUS_CLOSED -> TenantEventStatus.CLOSED
            EventStatus.EVENT_STATUS_ARCHIVED -> TenantEventStatus.ARCHIVED
            else -> TenantEventStatus.UNKNOWN
        },
        venueName = venueName,
        startTimeIso = startsAt.toIsoStringOrEmpty(),
        endTimeIso = endsAt.toIsoStringOrEmpty(),
    )

private fun Timestamp.toIsoStringOrEmpty(): String {
    if (seconds == 0L && nanos == 0) {
        return ""
    }
    return Instant.fromEpochSeconds(seconds, nanos).toString()
}
