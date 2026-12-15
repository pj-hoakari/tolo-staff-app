package dev.usbharu.tolo_staff.feature.contactchat

import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.MAX_STAFF_MESSAGE_CODE_POINTS
import dev.usbharu.tolo_staff.streaming.OperationsScope
import dev.usbharu.tolo_staff.streaming.OperationsSession
import dev.usbharu.tolo_staff.streaming.unicodeCodePointCount
import tolo.operation.v1.Audience
import tolo.operation.v1.SendStaffMessageRequest
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.invoke

/**
 * Sends event-wide staff messages through `StaffCommunicationService`.
 *
 * The operation API has no per-thread messaging, so `roomId` is accepted for
 * UI compatibility but ignored.
 */
class GrpcContactChatWriter(
    private val scopeProvider: () -> OperationsScope,
    private val sendMessage: suspend (SendStaffMessageRequest) -> StaffMessage,
) {
    constructor(
        grpcClient: ConnectCommunicationClient,
        session: OperationsSession,
    ) : this(
        scopeProvider = { session.current },
        sendMessage = { request -> grpcClient.staffCommunicationService.SendStaffMessage(request) },
    )

    private val logger = AppLogger.withTag("GrpcContactChatWriter")

    suspend fun sendSimpleMessage(roomId: String, currentStaffId: String, text: String) {
        val body = text.trim()
        require(body.isNotEmpty()) { "メッセージを入力してください" }
        val length = body.unicodeCodePointCount()
        require(length <= MAX_STAFF_MESSAGE_CODE_POINTS) {
            "メッセージは${MAX_STAFF_MESSAGE_CODE_POINTS}文字以内で入力してください"
        }
        val scope = scopeProvider()
        require(scope.eventId.isNotBlank() && scope.tenantId.isNotBlank()) {
            "イベントセッションが初期化されていません"
        }
        logger.debug {
            "Sending event-wide staff message: roomId=$roomId, currentStaffId=$currentStaffId, textLength=$length"
        }
        sendMessage(
            SendStaffMessageRequest {
                eventId = scope.eventId
                tenantId = scope.tenantId
                audience = Audience.AUDIENCE_STAFF
                this.body = body
            }
        )
    }
}
