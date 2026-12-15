package dev.usbharu.tolo_staff.streaming

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest
import tolo.operation.v1.DeliveryCoordinationService
import tolo.operation.v1.RecordFeedbackValuesRequest
import tolo.operation.v1.RecordFeedbackValuesResponse
import tolo.operation.v1.RequestProposalDeliveryRequest
import tolo.operation.v1.RequestProposalDeliveryResponse
import tolo.operation.v1.UpdateConnectionStateRequest
import tolo.operation.v1.UpdateConnectionStateResponse
import tolo.operation.v1.invoke

class ConnectionStateReporterTest {
    @Test
    fun `reports connected and disconnected for the bound session`() = runTest {
        val session = OperationsSession(
            OperationsScope(
                eventId = "event-1",
                tenantId = "tenant-1",
                accessToken = jwtWithSubject("staff-1"),
            )
        )
        val coordination = RecordingCoordination()
        val reporter = ConnectionStateReporter(
            session = session,
            deliveryCoordination = coordination,
            deviceId = "device-1",
        )

        reporter.reportConnected()
        reporter.reportDisconnected()

        assertEquals(listOf(true, false), coordination.requests.map { it.connected })
        coordination.requests.forEach { request ->
            assertEquals("staff-1", request.userId)
            assertEquals("device-1", request.deviceId)
            assertEquals("event-1", request.eventId)
            assertEquals("tenant-1", request.tenantId)
            assertEquals(true, request.at.seconds > 0)
        }
    }

    @Test
    fun `does nothing when the session scope is incomplete`() = runTest {
        val coordination = RecordingCoordination()
        val reporter = ConnectionStateReporter(
            session = OperationsSession(OperationsScope(eventId = "event-1")),
            deliveryCoordination = coordination,
        )

        reporter.reportConnected()
        reporter.reportDisconnected()

        assertEquals(emptyList(), coordination.requests)
    }

    @Test
    fun `uses the latest session scope after binding`() = runTest {
        val session = OperationsSession(OperationsScope())
        val coordination = RecordingCoordination()
        val reporter = ConnectionStateReporter(
            session = session,
            deliveryCoordination = coordination,
            deviceId = "device-1",
        )

        reporter.reportConnected()
        session.bind(tenantId = "tenant-1", eventId = "event-1")
        session.updateEventAccessToken(jwtWithSubject("staff-1"))
        reporter.reportConnected()

        assertEquals(1, coordination.requests.size)
        assertEquals("event-1", coordination.requests.single().eventId)
        assertEquals("staff-1", coordination.requests.single().userId)
    }
}

private class RecordingCoordination : DeliveryCoordinationService {
    val requests = mutableListOf<UpdateConnectionStateRequest>()

    override suspend fun UpdateConnectionState(message: UpdateConnectionStateRequest): UpdateConnectionStateResponse {
        requests += message
        return UpdateConnectionStateResponse {}
    }

    override suspend fun RequestProposalDelivery(message: RequestProposalDeliveryRequest): RequestProposalDeliveryResponse =
        error("not used")

    override suspend fun RecordFeedbackValues(message: RecordFeedbackValuesRequest): RecordFeedbackValuesResponse =
        error("not used")
}

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
private fun jwtWithSubject(subject: String): String {
    val encode = { text: String ->
        kotlin.io.encoding.Base64.UrlSafe.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT)
            .encode(text.encodeToByteArray())
    }
    return "${encode("""{"alg":"none"}""")}.${encode("""{"sub":"$subject"}""")}.signature"
}
