package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.time.Clock
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import tolo.operation.v1.DeliveryCoordinationService
import tolo.operation.v1.UpdateConnectionStateRequest
import tolo.operation.v1.invoke

/**
 * Reports the current device's realtime connection state for the event bound
 * in [session].
 *
 * The Android realtime feed reports state automatically; iOS uses this class
 * from its Firestore listener bridge. Calls are no-ops (with a debug log) when
 * the session does not have an event, tenant and event token bound yet.
 */
class ConnectionStateReporter(
    private val session: OperationsSession,
    private val deliveryCoordination: DeliveryCoordinationService,
    private val deviceId: String = randomUuidString(),
) {
    private val logger = AppLogger.withTag("ConnectionStateReporter")

    suspend fun reportConnected() {
        report(connected = true)
    }

    suspend fun reportDisconnected() {
        report(connected = false)
    }

    private suspend fun report(connected: Boolean) {
        val scope = session.current
        if (!scope.isBound) {
            logger.debug {
                "Skipping connection state report because the operations scope is incomplete: connected=$connected, eventIdBlank=${scope.eventId.isBlank()}, tenantIdBlank=${scope.tenantId.isBlank()}, accessTokenBlank=${scope.accessToken.isBlank()}"
            }
            return
        }
        reportConnectionState(
            deliveryCoordination = deliveryCoordination,
            scope = scope,
            deviceId = deviceId,
            connected = connected,
        )
        logger.info {
            "Reported connection state: connected=$connected, deviceId=$deviceId, eventId=${scope.eventId}"
        }
    }
}

internal suspend fun reportConnectionState(
    deliveryCoordination: DeliveryCoordinationService,
    scope: OperationsScope,
    deviceId: String,
    connected: Boolean,
) {
    val now = Clock.System.now()
    deliveryCoordination.UpdateConnectionState(
        UpdateConnectionStateRequest {
            userId = subjectOf(scope.accessToken)
            this.deviceId = deviceId
            this.connected = connected
            at = Timestamp {
                seconds = now.epochSeconds
                nanos = now.nanosecondsOfSecond
            }
            eventId = scope.eventId
            tenantId = scope.tenantId
        }
    )
}

@OptIn(ExperimentalUuidApi::class)
fun randomUuidString(): String = Uuid.random().toString()
