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
    val deviceId: String = randomUuidString(),
    private val scopedDeliveryCoordination: ((OperationsScope) -> DeliveryCoordinationService)? = null,
) {
    private val logger = AppLogger.withTag("ConnectionStateReporter")

    suspend fun reportConnected() {
        report(connected = true, scope = session.current)
    }

    suspend fun reportDisconnected() {
        report(connected = false, scope = session.current)
    }

    /**
     * Reports for an explicit scope. The iOS Firestore watcher captures the
     * event scope when it starts watching so a disconnect for an old event is
     * not sent against a newer or cleared session scope.
     */
    suspend fun reportConnectedFor(scope: OperationsScope) {
        report(connected = true, scope = scope)
    }

    suspend fun reportDisconnectedFor(scope: OperationsScope) {
        report(connected = false, scope = scope)
    }

    private suspend fun report(connected: Boolean, scope: OperationsScope) {
        if (!scope.isBound) {
            logger.debug {
                "Skipping connection state report because the operations scope is incomplete: connected=$connected, eventIdBlank=${scope.eventId.isBlank()}, tenantIdBlank=${scope.tenantId.isBlank()}, accessTokenBlank=${scope.accessToken.isBlank()}"
            }
            return
        }
        val coordination = if (scope.accessToken == session.current.accessToken) {
            deliveryCoordination
        } else {
            scopedDeliveryCoordination?.invoke(scope) ?: deliveryCoordination
        }
        reportConnectionState(
            deliveryCoordination = coordination,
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
    val userId = subjectOf(scope.accessToken)
    require(userId.isNotBlank()) {
        "Cannot report connection state because the event access token has no subject"
    }
    val now = Clock.System.now()
    deliveryCoordination.updateConnectionState(
        UpdateConnectionStateRequest {
            this.userId = userId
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
