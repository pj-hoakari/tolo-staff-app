package dev.usbharu.tolo_staff.feature.appshell

import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus
import dev.usbharu.tolo_staff.streaming.OperationsSession
import tolo.operation.v1.ApplyReassignmentRequest
import tolo.operation.v1.invoke

class GrpcAssignmentStatusService(
    private val grpcClient: ConnectCommunicationClient,
    private val session: OperationsSession,
) : AssignmentStatusService {
    private val logger = AppLogger.withTag("GrpcAssignmentStatusService")

    override suspend fun updateStatus(assignId: String, status: OperationAssignmentStatus) {
        logger.trace { "updateStatus started: assignId=$assignId, status=$status" }
        if (status != OperationAssignmentStatus.ACTIVE) {
            logger.debug {
                "Skipping assignment status update because the operation API only supports applying an assignment: assignId=$assignId, status=$status"
            }
            return
        }
        val scope = session.current
        if (scope.eventId.isBlank() || scope.tenantId.isBlank()) {
            logger.warn {
                "Skipping assignment status update because the operations session is not bound: assignId=$assignId"
            }
            return
        }
        grpcClient.operationControlService.ApplyReassignment(
            ApplyReassignmentRequest {
                reassignmentId = assignId
                this.eventId = scope.eventId
                this.tenantId = scope.tenantId
            }
        )
        logger.info { "updateStatus completed: assignId=$assignId, status=$status" }
    }
}
