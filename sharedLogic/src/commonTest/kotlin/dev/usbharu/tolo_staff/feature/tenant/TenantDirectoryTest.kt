package dev.usbharu.tolo_staff.feature.tenant

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import kotlin.test.Test
import kotlin.test.assertEquals
import tolo.tenant.v1.Event
import tolo.tenant.v1.EventStatus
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
}
