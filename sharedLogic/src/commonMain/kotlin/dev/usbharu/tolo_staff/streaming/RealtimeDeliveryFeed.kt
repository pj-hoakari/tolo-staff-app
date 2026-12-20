package dev.usbharu.tolo_staff.streaming

import dev.usbharu.tolo_staff.logging.AppLogger
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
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

    fun events(): Flow<RealtimeFeedEvent> {
        val latestScopes = mutableMapOf<Pair<String, String>, OperationsScope>()
        return scopeFlow
            .map { scope -> scope.takeIf { it.isBound } }
            .onEach { scope ->
                if (scope != null) {
                    latestScopes[scope.tenantId to scope.eventId] = scope
                }
            }
            .distinctUntilChangedBy { scope ->
                scope?.let { it.tenantId to it.eventId }
            }
            .flatMapLatest { scope ->
                if (scope == null) {
                    logger.debug { "Realtime delivery feed is idle because the operations scope is incomplete" }
                    emptyFlow()
                } else {
                    boundEvents(scope) {
                        latestScopes[scope.tenantId to scope.eventId] ?: scope
                    }
                }
            }
    }

    private sealed interface DeliveryFetchTrigger {
        data object Initial : DeliveryFetchTrigger
        data class Notification(val latestDeliveryId: String) : DeliveryFetchTrigger
        data object Fallback : DeliveryFetchTrigger
    }

    private fun deliveryTriggers(scope: OperationsScope): Flow<DeliveryFetchTrigger> = channelFlow {
        send(DeliveryFetchTrigger.Initial)
        val notificationsAvailable = MutableStateFlow(false)
        val notificationBackoff = BoundedBackoff(retryDelay)
        val fallbackJob = launch {
            while (isActive) {
                delay(fallbackPollInterval)
                if (!notificationsAvailable.value) {
                    send(DeliveryFetchTrigger.Fallback)
                }
            }
        }
        try {
            while (isActive) {
                notificationsAvailable.value = true
                var failure: Throwable? = null
                try {
                    latestDeliveryIds(scope.eventId)
                        .filter { it.isNotBlank() }
                        .distinctUntilChanged()
                        .collect { latest ->
                            notificationBackoff.reset()
                            send(DeliveryFetchTrigger.Notification(latest))
                        }
                } catch (cancellation: CancellationException) {
                    throw cancellation
                } catch (throwable: Throwable) {
                    failure = throwable
                    logger.warn(throwable) {
                        "Firestore delivery notifications unavailable; using long-poll fallback: eventId=${scope.eventId}"
                    }
                } finally {
                    notificationsAvailable.value = false
                }
                val retryAfter = retryDelayFor(failure, notificationBackoff)
                logger.debug {
                    "Retrying Firestore delivery notifications in $retryAfter: eventId=${scope.eventId}"
                }
                delay(retryAfter)
            }
        } finally {
            fallbackJob.cancelAndJoin()
        }
    }

    private fun boundEvents(
        scope: OperationsScope,
        latestScope: () -> OperationsScope,
    ): Flow<RealtimeFeedEvent> = channelFlow {
        var reportedState: Boolean? = null

        fun reportingScope(): OperationsScope {
            val latest = latestScope()
            return if (latest.tenantId == scope.tenantId && latest.eventId == scope.eventId) {
                latest
            } else {
                scope
            }
        }

        fun reportingCoordination(reportScope: OperationsScope) =
            scopedDeliveryCoordination?.invoke(reportScope) ?: deliveryCoordination

        suspend fun reportForegroundState(foreground: Boolean) {
            if (reportedState == foreground) {
                return
            }
            val reportScope = reportingScope()
            try {
                reportConnectionState(
                    deliveryCoordination = reportingCoordination(reportScope),
                    scope = reportScope,
                    deviceId = deviceId,
                    connected = foreground,
                )
                reportedState = foreground
                logger.info {
                    "Reported connection state: connected=$foreground, deviceId=$deviceId, eventId=${reportScope.eventId}"
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Throwable) {
                logger.warn(throwable) {
                    "Failed to report connection state: connected=$foreground, deviceId=$deviceId, eventId=${reportScope.eventId}"
                }
            }
        }

        var cursor: String? = null
        val seenDeliveryIds = LinkedHashSet<String>()
        val handledNotificationIds = LinkedHashSet<String>()
        fun markHandledNotification(id: String) {
            handledNotificationIds.add(id)
            while (handledNotificationIds.size > MAX_SEEN_DELIVERY_IDS) {
                val oldest = handledNotificationIds.firstOrNull() ?: break
                handledNotificationIds.remove(oldest)
            }
        }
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
            if (targetLatest != null) {
                if (targetLatest in handledNotificationIds) {
                    return
                }
                markHandledNotification(targetLatest)
                if (cursor == targetLatest) {
                    return
                }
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
            val backoff = BoundedBackoff(retryDelay)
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
                        logger.warn(throwable) { "Realtime delivery feed failed; retrying" }
                    }
                    delay(retryDelayFor(throwable, backoff))
                }
            }
        }

        var reportingJob: Job? = null
        var foregroundJob: Job? = null
        try {
            val foregroundStates = Channel<Boolean>(Channel.BUFFERED)
            foregroundJob = launch {
                foregroundFlow.collect { foreground ->
                    foregroundStates.send(foreground)
                }
            }
            reportForegroundState(foregroundStates.receive())
            reportingJob = launch {
                for (foreground in foregroundStates) {
                    reportForegroundState(foreground)
                }
            }
            send(RealtimeFeedEvent.Connected)
            deliveryTriggers(scope).collect { trigger ->
                drainDeliveriesWithRetry(trigger)
            }
        } finally {
            withContext(NonCancellable) {
                reportingJob?.cancelAndJoin()
                foregroundJob?.cancelAndJoin()
                val reportScope = reportingScope()
                runCatching {
                    reportConnectionState(
                        deliveryCoordination = reportingCoordination(reportScope),
                        scope = reportScope,
                        deviceId = deviceId,
                        connected = false,
                    )
                    logger.info {
                        "Reported connection state: connected=false, deviceId=$deviceId, eventId=${reportScope.eventId}"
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
        val MAX_RETRY_DELAY = 30.seconds
        val MIN_RETRY_DELAY = 1.milliseconds
        val PERMANENT_AUTH_RETRY_DELAY = 30.seconds

        fun retryDelayFor(throwable: Throwable?, backoff: BoundedBackoff): Duration {
            val next = backoff.next()
            return if (throwable.isPermanentAuthFailure()) {
                maxOf(next, PERMANENT_AUTH_RETRY_DELAY)
            } else {
                next
            }
        }

        fun Throwable?.isPermanentAuthFailure(): Boolean {
            val rpcFailure = this as? ConnectRpcException ?: return false
            return rpcFailure.code.equals("unauthenticated", ignoreCase = true) ||
                rpcFailure.code.equals("permission_denied", ignoreCase = true)
        }
    }
}

internal class BoundedBackoff(
    initialDelay: Duration,
    private val maxDelay: Duration = 30.seconds,
) {
    private val initial = initialDelay.coerceIn(MIN_DELAY, maxDelay)
    private var nextDelay = initial

    fun next(): Duration {
        val current = nextDelay
        nextDelay = (current * 2).coerceAtMost(maxDelay)
        return current
    }

    fun reset() {
        nextDelay = initial
    }

    private companion object {
        val MIN_DELAY = 1.milliseconds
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
internal fun subjectOf(jwt: String): String = runCatching {
    val payload = jwt.split('.').getOrNull(1) ?: return@runCatching ""
    val json = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT_OPTIONAL).decode(payload).decodeToString()
    Json.parseToJsonElement(json).jsonObject["sub"]?.jsonPrimitive?.content.orEmpty()
}.getOrDefault("")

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
