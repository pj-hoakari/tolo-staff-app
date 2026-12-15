package dev.usbharu.tolo_staff.feature.contactchat

import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.unicodeCodePointCount
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import tolo.operation.v1.Audience
import tolo.operation.v1.SendStaffMessageRequest
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.invoke

class GrpcContactChatWriterTest {
    private val scope = OperationsScope(
        eventId = "event-1",
        tenantId = "tenant-1",
        accessToken = "event-token",
    )

    @Test
    fun `sends event-wide staff message and ignores room id`() = runTest {
        val requests = mutableListOf<SendStaffMessageRequest>()
        val writer = GrpcContactChatWriter(
            scopeProvider = { scope },
            sendMessage = { request ->
                requests += request
                StaffMessage { messageId = "message-1" }
            },
        )

        writer.sendSimpleMessage(
            roomId = "some-room",
            currentStaffId = "tanaka",
            text = " 配置につきました ",
        )

        val request = requests.single()
        assertEquals("event-1", request.eventId)
        assertEquals("tenant-1", request.tenantId)
        assertEquals(Audience.AUDIENCE_STAFF, request.audience)
        assertEquals("配置につきました", request.body)
    }

    @Test
    fun `rejects blank message text before calling the API`() = runTest {
        var called = false
        val writer = GrpcContactChatWriter(
            scopeProvider = { scope },
            sendMessage = {
                called = true
                StaffMessage {}
            },
        )

        assertFailsWith<IllegalArgumentException> {
            writer.sendSimpleMessage(
                roomId = "staff",
                currentStaffId = "tanaka",
                text = "   ",
            )
        }
        assertEquals(false, called)
    }

    @Test
    fun `rejects messages longer than 2000 characters`() = runTest {
        var called = false
        val writer = GrpcContactChatWriter(
            scopeProvider = { scope },
            sendMessage = {
                called = true
                StaffMessage {}
            },
        )

        assertFailsWith<IllegalArgumentException> {
            writer.sendSimpleMessage(
                roomId = "staff",
                currentStaffId = "tanaka",
                text = "a".repeat(2001),
            )
        }
        assertEquals(false, called)
    }

    @Test
    fun `counts emoji as one code point at the 2000 character boundary`() = runTest {
        val requests = mutableListOf<SendStaffMessageRequest>()
        val writer = GrpcContactChatWriter(
            scopeProvider = { scope },
            sendMessage = { request ->
                requests += request
                StaffMessage { messageId = "message-1" }
            },
        )

        writer.sendSimpleMessage(
            roomId = "staff",
            currentStaffId = "tanaka",
            text = "😀".repeat(2000),
        )

        assertEquals(2000, requests.single().body.unicodeCodePointCount())
    }

    @Test
    fun `rejects sending without a bound event session`() = runTest {
        var called = false
        val writer = GrpcContactChatWriter(
            scopeProvider = { OperationsScope() },
            sendMessage = {
                called = true
                StaffMessage {}
            },
        )

        assertFailsWith<IllegalArgumentException> {
            writer.sendSimpleMessage(
                roomId = "staff",
                currentStaffId = "tanaka",
                text = "hello",
            )
        }
        assertEquals(false, called)
    }
}
