package dev.usbharu.tolo_staff.feature.session

import dev.usbharu.tolo_staff.feature.appshell.EventRepository
import dev.usbharu.tolo_staff.feature.appshell.OperationEvent
import dev.usbharu.tolo_staff.streaming.OperationsSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Exposes the selected event from the session to the app shell.
 */
class SessionEventRepository(
    private val session: OperationsSession,
) : EventRepository {
    override fun observeCurrentEvent(): Flow<OperationEvent> =
        session.scope
            .map { scope ->
                OperationEvent(
                    eventId = scope.eventId,
                    name = scope.eventName,
                    venueName = scope.venueName,
                    startTimeIso = scope.eventStartsAtIso.takeIf { it.isNotBlank() },
                    endTimeIso = scope.eventEndsAtIso.takeIf { it.isNotBlank() },
                )
            }
            .distinctUntilChanged()
}
