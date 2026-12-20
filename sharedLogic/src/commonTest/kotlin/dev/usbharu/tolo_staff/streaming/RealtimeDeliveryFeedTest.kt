package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.readByteArray
import kotlinx.io.readByteString
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import tolo.operation.v1.DeliveryCoordinationService
import tolo.operation.v1.DeliveryPayload
import tolo.operation.v1.DeliveryPayloadInternal
import tolo.operation.v1.LineGuidance
import tolo.operation.v1.Reassignment
import tolo.operation.v1.RecordFeedbackValuesRequest
import tolo.operation.v1.RecordFeedbackValuesResponse
import tolo.operation.v1.RequestProposalDeliveryRequest
import tolo.operation.v1.RequestProposalDeliveryResponse
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageKind
import tolo.operation.v1.UpdateConnectionStateRequest
import tolo.operation.v1.UpdateConnectionStateResponse
import tolo.operation.v1.invoke
import tolo.realtime.v1.Envelope
import tolo.realtime.v1.FetchDeliveriesRequest
import tolo.realtime.v1.FetchDeliveriesRequestInternal
import tolo.realtime.v1.FetchDeliveriesResponse
import tolo.realtime.v1.IssueFirestoreTokenRequest
import tolo.realtime.v1.IssueFirestoreTokenResponse
import tolo.realtime.v1.RealtimeFetchService
import tolo.realtime.v1.invoke
import tolo.realtime.v1.presence

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class RealtimeDeliveryFeedTest {
    private val scope = OperationsScope(
        eventId = "fedcba9876543210",
        tenantId = "0123456789abcdef",
        accessToken = jwtWithSubject("staff-user-1"),
    )

    @Test
    fun `fetches deliveries after each notified id and decodes payloads`() = runTest {
        val realtime = FakeRealtime(
            pages = mapOf(
                "" to page("d2", envelope("d1", "first"), envelope("d2", "second")),
                "d2" to page("d3", envelope("d3", "third")),
            )
        )
        val coordination = FakeCoordination()

        val events = feed(realtime, coordination, flowOf("d2", "d2", "d3")).events().take(4).toList()
        val deliveries = events.deliveries()

        assertEquals(RealtimeFeedEvent.Connected, events.first())

        assertEquals(listOf("d1", "d2", "d3"), deliveries.map { it.deliveryId })
        assertEquals(
            listOf("first", "second", "third"),
            deliveries.map { (it.payload.kind as DeliveryPayload.Kind.StaffMessage).value.body },
        )
        assertEquals(listOf("", "d2"), realtime.cursors)
        assertEquals(listOf(true, false), coordination.requests.map { it.connected })
        assertTrue(coordination.requests.all { it.userId == "staff-user-1" && it.tenantId == scope.tenantId })
    }

    @Test
    @OptIn(InternalRpcApi::class, ExperimentalRpcApi::class)
    fun `omits resumeAfterDeliveryId on initial fetch and sends cursor on subsequent fetch`() = runTest {
        val realtime = FakeRealtime(
            pages = mapOf(
                "" to page("d2", envelope("d1", "first"), envelope("d2", "second")),
                "d2" to page("d3", envelope("d3", "third")),
            )
        )

        val deliveries = feed(realtime, FakeCoordination(), flowOf("d2", "d3"))
            .events()
            .take(4)
            .toList()
            .deliveries()

        assertEquals(listOf("d1", "d2", "d3"), deliveries.map { it.deliveryId })
        assertEquals(2, realtime.requests.size)

        val initial = realtime.requests[0]
        assertEquals(scope.eventId, initial.eventId)
        assertEquals("", initial.resumeAfterDeliveryId)
        assertFalse(initial.presence.hasResumeAfterDeliveryId)
        val initialBytes = FetchDeliveriesRequestInternal.MARSHALLER
            .encode(initial, null)
            .readByteArray()
            .map { it.toInt() and 0xff }
        assertFalse(
            initialBytes.contains(0x12),
            "initial request must not serialize resume_after_delivery_id (field 2)",
        )

        val followUp = realtime.requests[1]
        assertEquals(scope.eventId, followUp.eventId)
        assertEquals("d2", followUp.resumeAfterDeliveryId)
        assertTrue(followUp.presence.hasResumeAfterDeliveryId)
    }

    @Test
    fun `stops paging when notified id is not addressed to the staff`() = runTest {
        val realtime = FakeRealtime(pages = mapOf("" to page("d1", envelope("d1", "first"))))
        val events = mutableListOf<RealtimeFeedEvent>()
        val latest = flow {
            emit("d1")
            emit("d9")
            kotlinx.coroutines.awaitCancellation()
        }
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed(realtime, FakeCoordination(), latest).events().collect { events += it }
        }
        runCurrent()
        job.cancel()

        val deliveries = events.deliveries()

        assertEquals(listOf("d1"), deliveries.map { it.deliveryId })
        assertEquals(listOf("", "d1"), realtime.cursors)
    }

    @Test
    fun `feed is empty without access token`() = runTest {
        val coordination = FakeCoordination()

        val deliveries = RealtimeDeliveryFeed(
            realtime = FakeRealtime(emptyMap()),
            deliveryCoordination = coordination,
            scope = scope.copy(accessToken = ""),
            latestDeliveryIds = { flowOf("d1") },
        ).events().toList().deliveries()

        assertEquals(emptyList(), deliveries)
        assertEquals(emptyList(), coordination.requests)
    }

    @Test
    fun `connection staff messages and reassignments refresh lists while proposals do not`() {
        val staffMessage = RealtimeFeedEvent.Delivered(
            RealtimeDelivery(
                "d1",
                "",
                DeliveryPayload {
                    kind = DeliveryPayload.Kind.StaffMessage(
                        StaffMessage { kind = StaffMessageKind.NORMAL }
                    )
                },
            )
        )
        val reportMessage = RealtimeFeedEvent.Delivered(
            RealtimeDelivery(
                "d4",
                "",
                DeliveryPayload {
                    kind = DeliveryPayload.Kind.StaffMessage(
                        StaffMessage { kind = StaffMessageKind.REPORT }
                    )
                },
            )
        )
        val reassignment = RealtimeFeedEvent.Delivered(
            RealtimeDelivery("d3", "", DeliveryPayload { kind = DeliveryPayload.Kind.Reassignment(Reassignment {}) })
        )
        val guidance = RealtimeFeedEvent.Delivered(
            RealtimeDelivery("d2", "", DeliveryPayload { kind = DeliveryPayload.Kind.LineGuidance(LineGuidance {}) })
        )

        assertEquals(OperationEntityType.UNKNOWN, RealtimeFeedEvent.Connected.toChangeHead()?.entityType)
        assertEquals(OperationEntityType.INSTRUCTION, staffMessage.toChangeHead()?.entityType)
        assertEquals(OperationEntityType.REPORT, reportMessage.toChangeHead()?.entityType)
        assertEquals(OperationEntityType.ASSIGNMENT, reassignment.toChangeHead()?.entityType)
        assertEquals(null, guidance.toChangeHead())
    }

    @Test
    fun `foreground state toggles connection reporting while the scope stays bound`() = runTest {
        val coordination = FakeCoordination()
        val foreground = MutableStateFlow(true)
        val feed = RealtimeDeliveryFeed(
            realtime = FakeRealtime(emptyMap()),
            deliveryCoordination = coordination,
            scopeFlow = flowOf(scope),
            latestDeliveryIds = { MutableStateFlow("") },
            deviceId = "device-1",
            foregroundFlow = foreground,
        )
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed.events().collect { }
        }

        runCurrent()
        assertEquals(listOf(true), coordination.requests.map { it.connected })
        assertTrue(coordination.requests.all { it.deviceId == "device-1" })

        foreground.value = false
        runCurrent()
        assertEquals(listOf(true, false), coordination.requests.map { it.connected })

        foreground.value = true
        runCurrent()
        assertEquals(listOf(true, false, true), coordination.requests.map { it.connected })
        job.cancel()
    }

    @Test
    fun `delivery fetching continues when reporting connected fails`() = runTest {
        val realtime = FakeRealtime(
            pages = mapOf("" to page("d1", envelope("d1", "first")))
        )
        val coordination = FakeCoordination(failConnected = true)

        val events = feed(realtime, coordination, flowOf("d1")).events().take(2).toList()

        assertEquals(listOf("d1"), events.deliveries().map { it.deliveryId })
        assertEquals(2, coordination.requests.size)
        assertEquals(true, coordination.requests.first().connected)
        assertEquals(false, coordination.requests.last().connected)
    }

    @Test
    fun `cursor survives transient fetch failures and duplicate deliveries are not re-emitted`() = runTest {
        val realtime = SequenceRealtime(
            responses = ArrayDeque(
                listOf(
                    Result.success(page("d1", envelope("d1", "first"))),
                    Result.failure(IllegalStateException("temporary")),
                    Result.success(page("d2", envelope("d1", "first"), envelope("d2", "second"))),
                )
            )
        )
        val coordination = FakeCoordination()

        val events = feed(realtime, coordination, flowOf("d1", "d2")).events().take(3).toList()

        assertEquals(listOf("d1", "d2"), events.deliveries().map { it.deliveryId })
        assertEquals(listOf("", "d1", "d1"), realtime.cursors)
    }

    @Test
    fun `malformed delivery is skipped while following deliveries are kept`() = runTest {
        val malformed = Envelope {
            deliveryId = "bad"
            sentAt = Timestamp { seconds = 1_750_324_800L }
            payload = kotlinx.io.bytestring.ByteString(byteArrayOf(0x7f.toByte(), 0x7f.toByte(), 0x7f.toByte()))
        }
        val realtime = FakeRealtime(
            pages = mapOf("" to page("d2", malformed, envelope("d2", "good")))
        )

        val events = feed(realtime, FakeCoordination(), flowOf("d2")).events().take(2).toList()

        assertEquals(listOf("d2"), events.deliveries().map { it.deliveryId })
    }

    @Test
    fun `falls back to long polling when Firestore notifications fail`() = runTest {
        val realtime = SequenceRealtime(
            responses = ArrayDeque(
                listOf(
                    Result.success(page("")),
                    Result.success(page("d1", envelope("d1", "fallback"))),
                )
            )
        )
        val coordination = FakeCoordination()
        val feed = RealtimeDeliveryFeed(
            realtime = realtime,
            deliveryCoordination = coordination,
            scopeFlow = flowOf(scope),
            latestDeliveryIds = { flow { error("firestore unavailable") } },
            retryDelay = 1.seconds,
            longPollTimeout = 3u,
            fallbackPollInterval = 10.milliseconds,
        )

        val events = feed.events().take(2).toList()

        assertEquals(listOf("d1"), events.deliveries().map { it.deliveryId })
        assertEquals(listOf(0u, 3u), realtime.longPollTimeouts)
        assertEquals(listOf(true, false), coordination.requests.map { it.connected })
    }

    @Test
    fun `feed follows the live scope and reports connection state on scope changes`() = runTest {
        val coordination = FakeCoordination()
        val realtime = FakeRealtime(emptyMap())
        val scopes = MutableStateFlow(OperationsScope())
        val latestFlows = mutableMapOf<String, MutableStateFlow<String>>()
        val feed = RealtimeDeliveryFeed(
            realtime = realtime,
            deliveryCoordination = coordination,
            scopeFlow = scopes,
            latestDeliveryIds = { eventId ->
                latestFlows.getOrPut(eventId) { MutableStateFlow("") }
            },
            retryDelay = Duration.ZERO,
        )
        val events = mutableListOf<RealtimeFeedEvent>()
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed.events().collect { events += it }
        }

        assertEquals(emptyList(), coordination.requests)
        assertEquals(emptyList(), events)

        scopes.value = scope.copy(eventId = "event-a")
        runCurrent()

        assertEquals(listOf<RealtimeFeedEvent>(RealtimeFeedEvent.Connected), events)
        assertEquals(listOf(true), coordination.requests.map { it.connected })
        assertEquals(listOf("event-a"), coordination.requests.map { it.eventId })

        scopes.value = scope.copy(eventId = "event-b")
        runCurrent()

        assertEquals(listOf(true, false, true), coordination.requests.map { it.connected })
        assertEquals(listOf("event-a", "event-a", "event-b"), coordination.requests.map { it.eventId })
        assertEquals(2, events.count { it == RealtimeFeedEvent.Connected })

        scopes.value = OperationsScope()
        runCurrent()

        assertEquals(listOf(true, false, true, false), coordination.requests.map { it.connected })
        assertEquals(listOf("event-a", "event-a", "event-b", "event-b"), coordination.requests.map { it.eventId })
        job.cancel()
    }

    @Test
    fun `updating the access token keeps the bound stream and cursor alive`() = runTest {
        val coordination = FakeCoordination()
        val realtime = FakeRealtime(
            pages = mapOf(
                "" to page("d1", envelope("d1", "first")),
                "d1" to page("d2", envelope("d2", "second")),
            )
        )
        val scopes = MutableStateFlow(scope)
        var latestFlowCalls = 0
        val latest = MutableStateFlow("")
        val feed = RealtimeDeliveryFeed(
            realtime = realtime,
            deliveryCoordination = coordination,
            scopeFlow = scopes,
            latestDeliveryIds = {
                latestFlowCalls += 1
                latest
            },
            retryDelay = Duration.ZERO,
        )
        val events = mutableListOf<RealtimeFeedEvent>()
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed.events().collect { events += it }
        }
        runCurrent()

        assertEquals(1, latestFlowCalls)
        assertEquals(listOf("d1"), events.deliveries().map { it.deliveryId })
        assertEquals(listOf(""), realtime.cursors)
        assertEquals(listOf(true), coordination.requests.map { it.connected })

        scopes.value = scope.copy(accessToken = jwtWithSubject("staff-user-2"))
        runCurrent()

        assertEquals(1, latestFlowCalls)
        assertEquals(listOf(true), coordination.requests.map { it.connected })
        assertEquals(1, events.count { it == RealtimeFeedEvent.Connected })

        latest.value = "d2"
        runCurrent()

        assertEquals(listOf("d1", "d2"), events.deliveries().map { it.deliveryId })
        assertEquals(listOf("", "d1"), realtime.cursors)
        assertEquals(listOf(true), coordination.requests.map { it.connected })
        job.cancel()
    }

    @Test
    fun `fallback long poll stays idle while Firestore notifications are active`() = runTest {
        val realtime = FakeRealtime(pages = mapOf("" to page("")))
        val feed = RealtimeDeliveryFeed(
            realtime = realtime,
            deliveryCoordination = FakeCoordination(),
            scopeFlow = flowOf(scope),
            latestDeliveryIds = {
                flow { kotlinx.coroutines.awaitCancellation() }
            },
            retryDelay = 1.seconds,
            fallbackPollInterval = 10.milliseconds,
        )
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed.events().collect { }
        }
        runCurrent()

        advanceTimeBy(100)
        runCurrent()

        assertEquals(1, realtime.requests.size)
        assertEquals(listOf(0u), realtime.longPollTimeouts)
        job.cancel()
    }

    @Test
    fun `fallback ticks do not cancel an in-flight notification drain`() = runTest {
        val realtime = NotificationDrainRealtime()
        val feed = RealtimeDeliveryFeed(
            realtime = realtime,
            deliveryCoordination = FakeCoordination(),
            scopeFlow = flowOf(scope),
            latestDeliveryIds = {
                flow {
                    emit("d1")
                    error("firestore unavailable after notification")
                }
            },
            retryDelay = 1.seconds,
            fallbackPollInterval = 10.milliseconds,
        )

        val events = feed.events().take(2).toList()

        assertEquals(listOf("d1"), events.deliveries().map { it.deliveryId })
        assertEquals(0u, realtime.requests[1].longPollTimeoutSeconds)
    }

    @Test
    fun `notification completion retries without disconnecting`() = runTest {
        val realtime = FakeRealtime(
            pages = mapOf("" to page("d1", envelope("d1", "first")))
        )
        val coordination = FakeCoordination()
        var latestCalls = 0
        val feed = RealtimeDeliveryFeed(
            realtime = realtime,
            deliveryCoordination = coordination,
            scopeFlow = flowOf(scope),
            latestDeliveryIds = {
                latestCalls += 1
                flowOf("d1")
            },
            retryDelay = 1.seconds,
        )
        val events = mutableListOf<RealtimeFeedEvent>()
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed.events().collect { events += it }
        }
        runCurrent()

        assertEquals(1, latestCalls)
        assertEquals(1, events.count { it == RealtimeFeedEvent.Connected })
        assertEquals(listOf(true), coordination.requests.map { it.connected })

        advanceTimeBy(999)
        runCurrent()
        assertEquals(1, latestCalls)

        advanceTimeBy(1)
        runCurrent()
        assertEquals(2, latestCalls)
        assertEquals(1, events.count { it == RealtimeFeedEvent.Connected })
        assertEquals(listOf(true), coordination.requests.map { it.connected })
        job.cancel()
    }

    @Test
    fun `connection report failure is retried on the next foreground emission`() = runTest {
        val coordination = FakeCoordination(failConnectedAttempts = 1)
        val feed = RealtimeDeliveryFeed(
            realtime = FakeRealtime(emptyMap()),
            deliveryCoordination = coordination,
            scopeFlow = flowOf(scope),
            latestDeliveryIds = { flow { kotlinx.coroutines.awaitCancellation() } },
            foregroundFlow = flow { emit(true); emit(true); kotlinx.coroutines.awaitCancellation() },
            retryDelay = 1.seconds,
        )
        val job = backgroundScope.launch(start = CoroutineStart.UNDISPATCHED) {
            feed.events().collect { }
        }
        runCurrent()

        assertEquals(2, coordination.requests.size)
        assertEquals(listOf(true, true), coordination.requests.map { it.connected })
        job.cancel()
    }

    @Test
    fun `subjectOf returns empty for malformed tokens`() {
        assertEquals("", subjectOf("not-a-jwt"))
        assertEquals("", subjectOf("header.!!!.signature"))
        assertEquals("staff-user-1", subjectOf(jwtWithSubject("staff-user-1")))
    }

    private fun List<RealtimeFeedEvent>.deliveries() =
        filterIsInstance<RealtimeFeedEvent.Delivered>().map { it.delivery }

    private fun feed(
        realtime: RealtimeFetchService,
        coordination: DeliveryCoordinationService,
        latest: Flow<String>,
    ) = RealtimeDeliveryFeed(
        realtime = realtime,
        deliveryCoordination = coordination,
        scope = scope,
        latestDeliveryIds = { eventId ->
            assertEquals(scope.eventId, eventId)
            latest
        },
        retryDelay = Duration.ZERO,
    )

    private class FakeRealtime(
        private val pages: Map<String, FetchDeliveriesResponse>,
    ) : RealtimeFetchService {
        val requests = mutableListOf<FetchDeliveriesRequest>()
        val cursors = mutableListOf<String>()
        val longPollTimeouts = mutableListOf<UInt>()

        override suspend fun fetchDeliveries(message: FetchDeliveriesRequest): FetchDeliveriesResponse {
            requests += message
            cursors += message.resumeAfterDeliveryId
            longPollTimeouts += message.longPollTimeoutSeconds
            return pages[message.resumeAfterDeliveryId] ?: page(message.resumeAfterDeliveryId)
        }

        override suspend fun issueFirestoreToken(message: IssueFirestoreTokenRequest): IssueFirestoreTokenResponse =
            error("not used")
    }

    private class SequenceRealtime(
        private val responses: ArrayDeque<Result<FetchDeliveriesResponse>>,
    ) : RealtimeFetchService {
        val cursors = mutableListOf<String>()
        val longPollTimeouts = mutableListOf<UInt>()

        override suspend fun fetchDeliveries(message: FetchDeliveriesRequest): FetchDeliveriesResponse {
            cursors += message.resumeAfterDeliveryId
            longPollTimeouts += message.longPollTimeoutSeconds
            val result = responses.removeFirstOrNull()
                ?: return page(message.resumeAfterDeliveryId)
            return result.getOrThrow()
        }

        override suspend fun issueFirestoreToken(message: IssueFirestoreTokenRequest): IssueFirestoreTokenResponse =
            error("not used")
    }

    private class NotificationDrainRealtime : RealtimeFetchService {
        val requests = mutableListOf<FetchDeliveriesRequest>()

        override suspend fun fetchDeliveries(message: FetchDeliveriesRequest): FetchDeliveriesResponse {
            requests += message
            return when (requests.size) {
                1 -> page("")
                2 -> {
                    delay(50)
                    page("d1", envelope("d1", "delayed"))
                }

                else -> page(message.resumeAfterDeliveryId)
            }
        }

        override suspend fun issueFirestoreToken(message: IssueFirestoreTokenRequest): IssueFirestoreTokenResponse =
            error("not used")
    }

    private class FakeCoordination(
        failConnected: Boolean = false,
        private val failConnectedAttempts: Int = if (failConnected) Int.MAX_VALUE else 0,
    ) : DeliveryCoordinationService {
        val requests = mutableListOf<UpdateConnectionStateRequest>()
        private var connectedFailures = 0

        override suspend fun updateConnectionState(message: UpdateConnectionStateRequest): UpdateConnectionStateResponse {
            requests += message
            if (message.connected && connectedFailures < failConnectedAttempts) {
                connectedFailures += 1
                error("connection state unavailable")
            }
            return UpdateConnectionStateResponse {}
        }

        override suspend fun requestProposalDelivery(message: RequestProposalDeliveryRequest): RequestProposalDeliveryResponse =
            error("not used")

        override suspend fun recordFeedbackValues(message: RecordFeedbackValuesRequest): RecordFeedbackValuesResponse =
            error("not used")
    }
}

private fun page(latest: String, vararg envelopes: Envelope) = FetchDeliveriesResponse {
    this.envelopes = envelopes.toList()
    latestDeliveryId = latest
}

@OptIn(InternalRpcApi::class, ExperimentalRpcApi::class)
private fun envelope(id: String, body: String) = Envelope {
    deliveryId = id
    sentAt = Timestamp { seconds = 1_750_324_800L }
    payload = DeliveryPayloadInternal.MARSHALLER.encode(
        DeliveryPayload { kind = DeliveryPayload.Kind.StaffMessage(StaffMessage { this.body = body }) },
        null,
    ).readByteString()
}

@OptIn(ExperimentalEncodingApi::class)
private fun jwtWithSubject(subject: String): String {
    val encode = { text: String -> Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(text.encodeToByteArray()) }
    return "${encode("""{"alg":"none"}""")}.${encode("""{"sub":"$subject"}""")}.signature"
}
