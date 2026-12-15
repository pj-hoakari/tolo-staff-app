package dev.usbharu.tolo_staff.feature.tenant

import kotlin.test.Test
import kotlin.test.assertEquals
import tolo.tenant.v1.Event
import tolo.tenant.v1.EventStatus
import tolo.tenant.v1.invoke

class TenantDirectoryTest {
    @Test
    fun `maps every event status`() {
        val cases = mapOf(
            EventStatus.EVENT_STATUS_DRAFT to TenantEventStatus.DRAFT,
            EventStatus.EVENT_STATUS_OPEN to TenantEventStatus.OPEN,
            EventStatus.EVENT_STATUS_LOCKED to TenantEventStatus.LOCKED,
            EventStatus.EVENT_STATUS_CLOSED to TenantEventStatus.CLOSED,
            EventStatus.EVENT_STATUS_ARCHIVED to TenantEventStatus.ARCHIVED,
            EventStatus.EVENT_STATUS_UNSPECIFIED to TenantEventStatus.UNKNOWN,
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
}
