package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import tolo.realtime.v1.FetchDeliveriesRequest
import tolo.realtime.v1.FetchDeliveriesResponse
import tolo.realtime.v1.IssueFirestoreTokenRequest
import tolo.realtime.v1.IssueFirestoreTokenResponse
import tolo.realtime.v1.RealtimeFetchService
import tolo.realtime.v1.invoke

class FirestoreTokenIssuerTest {
    @Test
    fun `maps the issued custom token and expiry`() = runTest {
        val realtime = FakeRealtime()
        val token = FirestoreTokenIssuer(realtime).issue("event-1")

        assertEquals("custom-token", token.customToken)
        assertEquals(1_800_000_000L, token.expiresAtEpochSeconds)
        assertEquals(listOf("event-1"), realtime.requestedEventIds)
    }

    @Test
    fun `rejects a blank event id without calling the service`() = runTest {
        val realtime = FakeRealtime()

        assertFailsWith<IllegalArgumentException> {
            FirestoreTokenIssuer(realtime).issue(" ")
        }
        assertEquals(emptyList(), realtime.requestedEventIds)
    }

    @Test
    fun `rejects a blank custom token returned by the service`() = runTest {
        val realtime = FakeRealtime(customToken = " ")

        assertFailsWith<IllegalArgumentException> {
            FirestoreTokenIssuer(realtime).issue("event-1")
        }
        assertEquals(listOf("event-1"), realtime.requestedEventIds)
    }

    @Test
    fun `rejects a missing or past expiry returned by the service`() = runTest {
        val realtime = FakeRealtime(expiresAtSeconds = 0L)

        assertFailsWith<IllegalArgumentException> {
            FirestoreTokenIssuer(realtime).issue("event-1")
        }
        assertEquals(listOf("event-1"), realtime.requestedEventIds)
    }

    private class FakeRealtime(
        private val customToken: String = "custom-token",
        private val expiresAtSeconds: Long = 1_800_000_000L,
    ) : RealtimeFetchService {
        val requestedEventIds = mutableListOf<String>()

        override suspend fun fetchDeliveries(message: FetchDeliveriesRequest): FetchDeliveriesResponse =
            error("not used")

        override suspend fun issueFirestoreToken(message: IssueFirestoreTokenRequest): IssueFirestoreTokenResponse {
            requestedEventIds += message.eventId
            return IssueFirestoreTokenResponse {
                firebaseCustomToken = customToken
                expiresAt = Timestamp {
                    seconds = expiresAtSeconds
                    nanos = 123
                }
            }
        }
    }
}
