package dev.usbharu.tolo_staff.feature.guestannouncement

import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.normalizeStaffMessageBody
import dev.usbharu.tolo_staff.streaming.toIsoString
import tolo.operation.v1.Audience
import tolo.operation.v1.ListStaffMessagesRequest
import tolo.operation.v1.RevokeStaffMessageRequest
import tolo.operation.v1.SendStaffMessageRequest
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.invoke

data class GuestAnnouncement(
    val id: String,
    val body: String,
    val sentAtLabel: String? = null,
)

interface GuestAnnouncementRepository {
    suspend fun list(): List<GuestAnnouncement>

    suspend fun send(text: String): GuestAnnouncement

    suspend fun revoke(announcementId: String)
}

class NoOpGuestAnnouncementRepository : GuestAnnouncementRepository {
    override suspend fun list(): List<GuestAnnouncement> = emptyList()

    override suspend fun send(text: String): GuestAnnouncement = error("Guest announcements are not available")

    override suspend fun revoke(announcementId: String): Unit = error("Guest announcements are not available")
}

class GrpcGuestAnnouncementRepository(
    private val eventClient: ConnectCommunicationClient,
    private val session: OperationsSession,
) : GuestAnnouncementRepository {
    override suspend fun list(): List<GuestAnnouncement> {
        val scope = requireScope()
        return eventClient.staffCommunicationService.listStaffMessages(
            ListStaffMessagesRequest {
                eventId = scope.eventId
                tenantId = scope.tenantId
                audience = Audience.GUEST
            }
        ).messages
            .sortedWith(
                compareByDescending<StaffMessage> { it.sentAt.seconds }
                    .thenByDescending { it.sentAt.nanos }
            )
            .map { it.toGuestAnnouncement() }
    }

    override suspend fun send(text: String): GuestAnnouncement {
        val body = normalizeStaffMessageBody(text)
        val scope = requireScope()
        return eventClient.staffCommunicationService.sendStaffMessage(
            SendStaffMessageRequest {
                eventId = scope.eventId
                tenantId = scope.tenantId
                audience = Audience.GUEST
                this.body = body
            }
        ).toGuestAnnouncement()
    }

    override suspend fun revoke(announcementId: String) {
        val scope = requireScope()
        eventClient.staffCommunicationService.revokeStaffMessage(
            RevokeStaffMessageRequest {
                eventId = scope.eventId
                tenantId = scope.tenantId
                messageId = announcementId
            }
        )
    }

    private fun requireScope(): OperationsScope = session.current.also { scope ->
        require(scope.eventId.isNotBlank() && scope.tenantId.isNotBlank()) {
            "イベントセッションが初期化されていません"
        }
    }
}

private fun StaffMessage.toGuestAnnouncement(): GuestAnnouncement = GuestAnnouncement(
    id = messageId,
    body = body,
    sentAtLabel = sentAt.toIsoString().takeIf { it.isNotBlank() },
)
