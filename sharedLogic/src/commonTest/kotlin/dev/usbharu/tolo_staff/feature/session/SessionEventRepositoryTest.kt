package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class SessionEventRepositoryTest {
    @Test
    fun `maps bound session scope metadata into the current event`() = runTest {
        val session = OperationsSession(OperationsScope())
        val repository = SessionEventRepository(session)

        val initial = repository.observeCurrentEvent().first()
        assertEquals("", initial.eventId)
        assertEquals("", initial.venueName)
        assertEquals(null, initial.startTimeIso)
        assertEquals(null, initial.endTimeIso)

        session.bind(
            tenantId = "tenant-1",
            eventId = "event-1",
            eventName = "Tolo 2026",
            venueName = "東京ビッグサイト",
            eventStartsAtIso = "2026-06-19T09:00:00Z",
            eventEndsAtIso = "2026-06-19T17:00:00Z",
        )

        val bound = repository.observeCurrentEvent().first()
        assertEquals("event-1", bound.eventId)
        assertEquals("Tolo 2026", bound.name)
        assertEquals("東京ビッグサイト", bound.venueName)
        assertEquals("2026-06-19T09:00:00Z", bound.startTimeIso)
        assertEquals("2026-06-19T17:00:00Z", bound.endTimeIso)
    }
}
