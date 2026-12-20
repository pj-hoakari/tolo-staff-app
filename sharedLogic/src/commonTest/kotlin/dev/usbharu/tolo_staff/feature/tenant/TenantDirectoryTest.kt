package dev.usbharu.tolo_staff.feature.tenant

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import tolo.tenant.v1.*
import tolo.tenant.v1.invoke

class TenantDirectoryTest {
    @Test
    fun `maps every event status`() {
        val cases = mapOf(
            EventStatus.DRAFT to TenantEventStatus.DRAFT,
            EventStatus.OPEN to TenantEventStatus.OPEN,
            EventStatus.LOCKED to TenantEventStatus.LOCKED,
            EventStatus.CLOSED to TenantEventStatus.CLOSED,
            EventStatus.ARCHIVED to TenantEventStatus.ARCHIVED,
            EventStatus.UNSPECIFIED to TenantEventStatus.UNKNOWN,
        )

        cases.forEach { (protoStatus, expected) ->
            val event = Event {
                eventId = "event-1"
                name = "Event"
                status = protoStatus
            }

            assertEquals(expected, event.toTenantEvent().status)
        }
    }

    @Test
    fun `maps venue and schedule metadata from the event`() {
        val event = Event {
            eventId = "event-1"
            name = "Event"
            status = EventStatus.OPEN
            venueName = "東京ビッグサイト"
            startsAt = Timestamp { seconds = 1_750_320_000L }
            endsAt = Timestamp { seconds = 1_750_348_800L }
        }

        val mapped = event.toTenantEvent()

        assertEquals("東京ビッグサイト", mapped.venueName)
        assertEquals("2025-06-19T08:00:00Z", mapped.startTimeIso)
        assertEquals("2025-06-19T16:00:00Z", mapped.endTimeIso)
    }

    @Test
    fun `leaves unset venue and timestamps blank`() {
        val event = Event {
            eventId = "event-1"
            name = "Event"
            status = EventStatus.OPEN
        }

        val mapped = event.toTenantEvent()

        assertEquals("", mapped.venueName)
        assertEquals("", mapped.startTimeIso)
        assertEquals("", mapped.endTimeIso)
    }

    @Test
    fun `leaves out-of-range timestamps blank`() {
        val event = Event {
            eventId = "event-1"
            name = "Event"
            status = EventStatus.OPEN
            startsAt = Timestamp { seconds = Long.MAX_VALUE }
            endsAt = Timestamp { seconds = Long.MIN_VALUE }
        }

        val mapped = event.toTenantEvent()

        assertEquals("", mapped.startTimeIso)
        assertEquals("", mapped.endTimeIso)
    }

    @Test
    fun `normalizes the tenant subdomain before calling the rpc`() = runTest {
        val service = FakeTenantService()
        val client = object : ConnectCommunicationClient("https://gateway.example") {
            override val tenantService: TenantService = service
        }
        val directory = GrpcTenantDirectory(publicClient = client, tenantClient = client)

        val identity = directory.resolveTenant("  AcMe  ")

        assertEquals(listOf("acme"), service.requestedSubdomains)
        assertEquals(TenantIdentity(subdomain = "acme", tenantId = "tenant-1"), identity)
        assertFailsWith<IllegalArgumentException> {
            directory.resolveTenant("   ")
        }
    }
}

private class FakeTenantService : TenantService {
    val requestedSubdomains = mutableListOf<String>()

    override suspend fun resolveTenantSubdomain(
        message: ResolveTenantSubdomainRequest,
    ): ResolveTenantSubdomainResponse {
        requestedSubdomains += message.subdomain
        return ResolveTenantSubdomainResponse { tenantId = "tenant-1" }
    }

    override suspend fun startTenantRegistration(message: StartTenantRegistrationRequest): StartTenantRegistrationResponse =
        error("unused")

    override suspend fun claimTenantOwnership(message: ClaimTenantOwnershipRequest): ClaimTenantOwnershipResponse =
        error("unused")

    override suspend fun changeTenantContract(message: ChangeTenantContractRequest): ChangeTenantContractResponse =
        error("unused")

    override suspend fun archiveTenant(message: ArchiveTenantRequest): ArchiveTenantResponse =
        error("unused")

    override suspend fun createEvent(message: CreateEventRequest): CreateEventResponse =
        error("unused")

    override suspend fun transitionEventStatus(message: TransitionEventStatusRequest): TransitionEventStatusResponse =
        error("unused")

    override suspend fun updateEvent(message: UpdateEventRequest): UpdateEventResponse =
        error("unused")

    override suspend fun getEvent(message: GetEventRequest): GetEventResponse =
        error("unused")

    override suspend fun listEvents(message: ListEventsRequest): ListEventsResponse =
        error("unused")
}
