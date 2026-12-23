@file:OptIn(ExperimentalRpcApi::class, InternalRpcApi::class)

package dev.usbharu.tolo_staff.feature.guestannouncement

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.io.Buffer
import kotlinx.io.readByteArray
import kotlinx.io.write
import kotlinx.rpc.internal.utils.ExperimentalRpcApi
import kotlinx.rpc.internal.utils.InternalRpcApi
import tolo.operation.v1.Audience
import tolo.operation.v1.ListStaffMessagesRequestInternal
import tolo.operation.v1.ListStaffMessagesResponse
import tolo.operation.v1.ListStaffMessagesResponseInternal
import tolo.operation.v1.RevokeStaffMessageRequestInternal
import tolo.operation.v1.RevokeStaffMessageResponse
import tolo.operation.v1.RevokeStaffMessageResponseInternal
import tolo.operation.v1.SendStaffMessageRequestInternal
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageInternal
import tolo.operation.v1.invoke

class GuestAnnouncementRepositoryTest {
    private val requests = mutableListOf<Pair<String, ByteArray>>()

    @Test
    fun `sends the trimmed body to the guest audience only`() = runTest {
        val repository = createRepository(
            StaffMessageInternal.MARSHALLER.encode(message("message-1", "北口が混雑しています", 1_000L), null).readByteArray()
        )

        val sent = repository.send("  北口が混雑しています\n")

        val (path, bytes) = requests.single()
        val request = SendStaffMessageRequestInternal.MARSHALLER.decode(bytes.toSource(), null)
        assertTrue(path.endsWith("/tolo.operation.v1.StaffCommunicationService/SendStaffMessage"))
        assertEquals(Audience.GUEST, request.audience)
        assertEquals("event-1", request.eventId)
        assertEquals("tenant-1", request.tenantId)
        assertEquals("北口が混雑しています", request.body)
        assertEquals(GuestAnnouncement("message-1", "北口が混雑しています", "1970-01-01T00:16:40Z"), sent)
    }

    @Test
    fun `accepts 2000 emoji and rejects blank or longer text before calling the API`() = runTest {
        val repository = createRepository(
            StaffMessageInternal.MARSHALLER.encode(message("message-1", "ok", 1_000L), null).readByteArray()
        )

        assertFailsWith<IllegalArgumentException> { repository.send(" \n ") }
        assertFailsWith<IllegalArgumentException> { repository.send("😀".repeat(2001)) }
        assertTrue(requests.isEmpty())

        repository.send("😀".repeat(2000))
        assertEquals(1, requests.size)
    }

    @Test
    fun `lists guest messages newest first`() = runTest {
        val repository = createRepository(
            ListStaffMessagesResponseInternal.MARSHALLER.encode(
                ListStaffMessagesResponse {
                    messages = listOf(message("old", "先", 1_000L), message("new", "後", 2_000L))
                },
                null,
            ).readByteArray()
        )

        val announcements = repository.list()

        val request = ListStaffMessagesRequestInternal.MARSHALLER.decode(requests.single().second.toSource(), null)
        assertEquals(Audience.GUEST, request.audience)
        assertEquals("event-1", request.eventId)
        assertEquals("tenant-1", request.tenantId)
        assertEquals(listOf("new", "old"), announcements.map { it.id })
    }

    @Test
    fun `revokes the message by id`() = runTest {
        val repository = createRepository(
            RevokeStaffMessageResponseInternal.MARSHALLER.encode(RevokeStaffMessageResponse {}, null).readByteArray()
        )

        repository.revoke("message-1")

        val (path, bytes) = requests.single()
        val request = RevokeStaffMessageRequestInternal.MARSHALLER.decode(bytes.toSource(), null)
        assertTrue(path.endsWith("/RevokeStaffMessage"))
        assertEquals("message-1", request.messageId)
        assertEquals("event-1", request.eventId)
        assertEquals("tenant-1", request.tenantId)
    }

    @Test
    fun `rejects calls without a bound event session`() = runTest {
        val repository = createRepository(ByteArray(0), OperationsScope())

        assertFailsWith<IllegalArgumentException> { repository.list() }
        assertFailsWith<IllegalArgumentException> { repository.send("hello") }
        assertFailsWith<IllegalArgumentException> { repository.revoke("message-1") }
        assertTrue(requests.isEmpty())
    }

    private fun createRepository(
        response: ByteArray,
        scope: OperationsScope = OperationsScope(
            eventId = "event-1",
            tenantId = "tenant-1",
            accessToken = "event-token",
        ),
    ) = GrpcGuestAnnouncementRepository(
        eventClient = ConnectCommunicationClient(
            gatewayUrl = "https://gateway.example",
            httpClient = HttpClient(
                MockEngine { request ->
                    requests += request.url.encodedPath to request.body.toByteArray()
                    respond(
                        content = ByteReadChannel(response),
                        status = HttpStatusCode.OK,
                        headers = headersOf(HttpHeaders.ContentType, "application/proto"),
                    )
                }
            ),
        ),
        session = OperationsSession(scope),
    )

    private fun message(id: String, text: String, sentAtSeconds: Long) = StaffMessage {
        messageId = id
        body = text
        audience = Audience.GUEST
        sentAt = Timestamp { seconds = sentAtSeconds }
    }

    private fun ByteArray.toSource() = Buffer().also { it.write(this) }
}
