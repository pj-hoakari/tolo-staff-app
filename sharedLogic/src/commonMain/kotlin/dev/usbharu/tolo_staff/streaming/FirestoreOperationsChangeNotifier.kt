package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Bridges Firestore snapshot changes observed by the iOS app into the shared
 * operations change stream.
 *
 * Swift calls [onLatestDeliveryId], [onConnected] and [onDisconnected] from the
 * Firestore snapshot listener. The operations data source collects the changes
 * through [observeGlobal] and [observeStaff].
 */
class FirestoreOperationsChangeNotifier : OperationsChangeNotifier {
    private val logger = AppLogger.withTag("FirestoreOperationsChangeNotifier")
    private val changes = MutableSharedFlow<OperationsChangeHead>(
        replay = 0,
        extraBufferCapacity = CHANGE_BUFFER_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    private var lastLatestDeliveryId: String? = null
    private var version = 0L

    private val stream: Flow<OperationsChangeHead> = changes.asSharedFlow()

    override fun observeGlobal(): Flow<OperationsChangeHead> = stream

    override fun observeStaff(staffId: String): Flow<OperationsChangeHead> = stream

    fun onLatestDeliveryId(latestDeliveryId: String) {
        if (latestDeliveryId.isBlank()) {
            logger.debug { "Ignored a blank latest delivery id" }
            return
        }
        if (latestDeliveryId == lastLatestDeliveryId) {
            logger.trace { "Ignored a duplicate latest delivery id: latestDeliveryId=$latestDeliveryId" }
            return
        }
        lastLatestDeliveryId = latestDeliveryId
        emit(
            OperationsChangeHead(
                version = nextVersion(),
                entityId = latestDeliveryId,
                reason = LATEST_DELIVERY_ID_REASON,
                operation = OperationChangeType.UPDATED,
            )
        )
    }

    fun onConnected() {
        emit(
            OperationsChangeHead(
                version = nextVersion(),
                reason = CONNECTED_REASON,
            )
        )
    }

    /**
     * Emits a periodic refresh while the Firestore listener is unavailable,
     * mirroring the Android delivery feed's long-poll fallback.
     */
    fun onFallbackRefresh() {
        emit(
            OperationsChangeHead(
                version = nextVersion(),
                entityType = OperationEntityType.UNKNOWN,
                reason = FALLBACK_REFRESH_REASON,
                operation = OperationChangeType.UPDATED,
            )
        )
    }

    fun onDisconnected() {
        lastLatestDeliveryId = null
        logger.info { "Firestore delivery listener stopped" }
    }

    private fun emit(head: OperationsChangeHead) {
        val accepted = changes.tryEmit(head)
        logger.debug {
            "Emitted a Firestore operations change: reason=${head.reason}, entityId=${head.entityId}, version=${head.version}, accepted=$accepted"
        }
    }

    private fun nextVersion(): Long {
        version += 1
        return version
    }

    private companion object {
        const val CHANGE_BUFFER_CAPACITY = 16
        const val LATEST_DELIVERY_ID_REASON = "firestore.latestDeliveryId"
        const val CONNECTED_REASON = "firestore.connected"
        const val FALLBACK_REFRESH_REASON = "firestore.fallback"
    }
}
