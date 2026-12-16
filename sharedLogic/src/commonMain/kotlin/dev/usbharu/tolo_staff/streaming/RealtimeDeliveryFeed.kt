package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.Buffer
import kotlinx.io.bytestring.ByteString
import kotlinx.io.write
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import tolo.operation.v1.DeliveryCoordinationService
import tolo.operation.v1.DeliveryPayload
import tolo.operation.v1.DeliveryPayloadInternal
import tolo.realtime.v1.Envelope
import tolo.realtime.v1.FetchDeliveriesRequest
import tolo.realtime.v1.RealtimeFetchService
import tolo.realtime.v1.invoke

data class RealtimeDelivery(
    val deliveryId: String,
    val sentAt: String,
    val payload: DeliveryPayload,
)

sealed interface RealtimeFeedEvent {
    data object Connected : RealtimeFeedEvent

    data class Delivered(val delivery: RealtimeDelivery) : RealtimeFeedEvent
}

@OptIn(ExperimentalCoroutinesApi::class, ExperimentalUuidApi::class)
class RealtimeDeliveryFeed constructor(
    private val realtime: RealtimeFetchService,
    private val deliveryCoordination: DeliveryCoordinationService,
    private val scopeFlow: Flow<OperationsScope>,
    private val latestDeliveryIds: (eventId: String) -> Flow<String>,
    private val deviceId: String = Uuid.random().toString(),
    private val retryDelay: kotlin.time.Duration = 5.seconds,
    private val foregroundFlow: Flow<Boolean> = flowOf(true),
    private val scopedDeliveryCoordination: ((OperationsScope) -> DeliveryCoordinationService)? = null,
    private val longPollTimeout: UInt = DEFAULT_LONG_POLL_TIMEOUT_SECONDS,
    private val fallbackPollInterval: kotlin.time.Duration = DEFAULT_FALLBACK_POLL_INTERVAL,
) {
    constructor(
        realtime: RealtimeFetchService,
        deliveryCoordination: DeliveryCoordinationService,
        scope: OperationsScope,
        latestDeliveryIds: (eventId: String) -> Flow<String>,
        deviceId: String = Uuid.random().toString(),
        retryDelay: kotlin.time.Duration = 5.seconds,
    ) : this(
        realtime = realtime,
        deliveryCoordination = deliveryCoordination,
        scopeFlow = flowOf(scope),
        latestDeliveryIds = latestDeliveryIds,
        deviceId = deviceId,
        retryDelay = retryDelay,
    )

    constructor(
        realtime: RealtimeFetchService,
        deliveryCoordination: DeliveryCoordinationService,
        session: OperationsSession,
        latestDeliveryIds: (eventId: String) -> Flow<String>,
        deviceId: String = Uuid.random().toString(),
        retryDelay: kotlin.time.Duration = 5.seconds,
    ) : this(
        realtime = realtime,
        deliveryCoordination = deliveryCoordination,
        scopeFlow = session.scope,
        latestDeliveryIds = latestDeliveryIds,
        deviceId = deviceId,
        retryDelay = retryDelay,
    )

    constructor(
        realtime: RealtimeFetchService,
        deliveryCoordination: DeliveryCoordinationService,
        scope: StateFlow<OperationsScope>,
        latestDeliveryIds: (eventId: String) -> Flow<String>,
        deviceId: String = Uuid.random().toString(),
        retryDelay: kotlin.time.Duration = 5.seconds,
    ) : this(
        realtime = realtime,
        deliveryCoordination = deliveryCoordination,
        scopeFlow = scope,
        latestDeliveryIds = latestDeliveryIds,
        deviceId = deviceId,
        retryDelay = retryDelay,
    )

    private val logger = AppLogger.withTag("RealtimeDeliveryFeed")

    fun events(): Flow<RealtimeFeedEvent> = scopeFlow
        .map { scope -> scope.takeIf { it.isBound } }
        .distinctUntilChanged()
        .flatMapLatest { scope ->
            if (scope == null) {
                logger.debug { "Realtime delivery feed is idle because the operations scope is incomplete" }
                emptyFlow()
            } else {
                boundEvents(scope)
            }
        }

    private sealed interface DeliveryFetchTrigger {
        data object Initial : DeliveryFetchTrigger
        data class Notification(val latestDeliveryId: String) : DeliveryFetchTrigger
        data object Fallback : DeliveryFetchTrigger
    }

    private fun deliveryTriggers(scope: OperationsScope): Flow<DeliveryFetchTrigger> = channelFlow {
        send(DeliveryFetchTrigger.Initial)
        val fallbackJob = launch {
            while (isActive) {
                delay(fallbackPollInterval)
                send(DeliveryFetchTrigger.Fallback)
            }
        }
        suspend fun collectNotifications(): Boolean = try {
            latestDeliveryIds(scope.eventId)
                .filter { it.isNotBlank() }
                .distinctUntilChanged()
                .collect { latest ->
                    send(DeliveryFetchTrigger.Notification(latest))
                }
            true
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Throwable) {
            logger.warn(throwable) {
                "Firestore delivery notifications unavailable; using long-poll fallback: eventId=${scope.eventId}"
            }
            false
        }

        var completed = collectNotifications()
        while (!completed && isActive) {
            delay(retryDelay)
            completed = collectNotifications()
        }
        fallbackJob.cancelAndJoin()
    }

    private fun boundEvents(scope: OperationsScope): Flow<RealtimeFeedEvent> = channelFlow {
        val connectionCoordination = scopedDeliveryCoordination?.invoke(scope) ?: deliveryCoordination
        var reportedState: Boolean? = null
        suspend fun reportForegroundState(foreground: Boolean) {
            if (reportedState == foreground) {
                return
            }
            reportedState = foreground
            try {
                reportConnectionState(
                    deliveryCoordination = connectionCoordination,
                    scope = scope,
                    deviceId = deviceId,
                    connected = foreground,
                )
                logger.info {
                    "Reported connection state: connected=$foreground, deviceId=$deviceId, eventId=${scope.eventId}"
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) {
                    "Failed to report connection state: connected=$foreground, deviceId=$deviceId, eventId=${scope.eventId}"
                }
            }
        }

        var cursor: String? = null
        val seenDeliveryIds = LinkedHashSet<String>()
        suspend fun emitEnvelopes(envelopes: List<Envelope>) {
            envelopes.forEach { envelope ->
                if (!seenDeliveryIds.add(envelope.deliveryId)) {
                    logger.debug { "Skipping already handled delivery: deliveryId=${envelope.deliveryId}" }
                    return@forEach
                }
                while (seenDeliveryIds.size > MAX_SEEN_DELIVERY_IDS) {
                    val oldest = seenDeliveryIds.firstOrNull() ?: break
                    seenDeliveryIds.remove(oldest)
                }
                val delivery = try {
                    envelope.toRealtimeDelivery()
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    logger.warn(throwable) {
                        "Skipping malformed realtime delivery: deliveryId=${envelope.deliveryId}"
                    }
                    return@forEach
                }
                send(RealtimeFeedEvent.Delivered(delivery))
            }
        }

        suspend fun drainDeliveries(trigger: DeliveryFetchTrigger) {
            val targetLatest = (trigger as? DeliveryFetchTrigger.Notification)?.latestDeliveryId
            if (targetLatest != null && cursor == targetLatest) {
                return
            }
            var longPoll = trigger is DeliveryFetchTrigger.Fallback
            while (targetLatest == null || cursor != targetLatest) {
                val resumeAfter = cursor
                val response = realtime.fetchDeliveries(
                    FetchDeliveriesRequest {
                        eventId = scope.eventId
                        if (!resumeAfter.isNullOrBlank()) {
                            resumeAfterDeliveryId = resumeAfter
                        }
                        if (longPoll && longPollTimeout > 0u) {
                            longPollTimeoutSeconds = longPollTimeout
                        }
                    }
                )
                emitEnvelopes(response.envelopes)
                val next = response.latestDeliveryId
                if (next.isBlank() || next == cursor) break
                cursor = next
                longPoll = false
                if (targetLatest == null && response.envelopes.size < MAX_FETCH_PAGE_SIZE) {
                    break
                }
            }
        }

        suspend fun drainDeliveriesWithRetry(trigger: DeliveryFetchTrigger) {
            while (isActive) {
                try {
                    drainDeliveries(trigger)
                    return
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    if (throwable is ConnectRpcException && throwable.code.equals("out_of_range", ignoreCase = true)) {
                        logger.warn(throwable) {
                            "Realtime delivery cursor is out of range; restarting from the latest page"
                        }
                        cursor = null
                    } else {
                        logger.warn(throwable) { "Realtime delivery feed failed; retrying in $retryDelay" }
                    }
                    delay(retryDelay)
                }
            }
        }

        var reportingJob: Job? = null
        try {
            reportForegroundState(foregroundFlow.first())
            reportingJob = launch {
                foregroundFlow.distinctUntilChanged().collect { foreground ->
                    reportForegroundState(foreground)
                }
            }
            send(RealtimeFeedEvent.Connected)
            deliveryTriggers(scope).collectLatest { trigger ->
                drainDeliveriesWithRetry(trigger)
            }
        } finally {
            withContext(NonCancellable) {
                reportingJob?.cancelAndJoin()
                runCatching {
                    reportConnectionState(
                        deliveryCoordination = connectionCoordination,
                        scope = scope,
                        deviceId = deviceId,
                        connected = false,
                    )
                    logger.info {
                        "Reported connection state: connected=false, deviceId=$deviceId, eventId=${scope.eventId}"
                    }
                }.onFailure { logger.warn(it) { "Failed to report disconnection" } }
            }
        }
    }

    private companion object {
        const val MAX_SEEN_DELIVERY_IDS = 500
        const val MAX_FETCH_PAGE_SIZE = 100
        const val DEFAULT_LONG_POLL_TIMEOUT_SECONDS = 20u
        val DEFAULT_FALLBACK_POLL_INTERVAL = 25.seconds
    }
}

internal fun Envelope.toRealtimeDelivery(): RealtimeDelivery = RealtimeDelivery(
    deliveryId = deliveryId,
    sentAt = sentAt.toIsoString(),
    payload = decodeDeliveryPayload(payload),
)

@OptIn(InternalRpcApi::class, ExperimentalRpcApi::class)
internal fun decodeDeliveryPayload(bytes: ByteString): DeliveryPayload =
    DeliveryPayloadInternal.MARSHALLER.decode(Buffer().apply { write(bytes) }, null)

@OptIn(ExperimentalEncodingApi::class)
internal fun subjectOf(jwt: String): String {
    val payload = jwt.split('.').getOrNull(1) ?: return ""
    val json = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(payload).decodeToString()
    return Json.parseToJsonElement(json).jsonObject["sub"]?.jsonPrimitive?.content.orEmpty()
}

class RealtimeDeliveryRepository(events: Flow<RealtimeFeedEvent>, scope: CoroutineScope) {
    val deliveries: StateFlow<List<RealtimeDelivery>> = events
        .filterIsInstance<RealtimeFeedEvent.Delivered>()
        .runningFold(emptyList<RealtimeDelivery>()) { received, event ->
            (received.filterNot { it.deliveryId == event.delivery.deliveryId } + event.delivery)
                .takeLast(MAX_RETAINED_DELIVERIES)
        }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    private companion object {
        const val MAX_RETAINED_DELIVERIES = 100
    }
}
