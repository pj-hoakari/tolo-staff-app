package dev.usbharu.tolo_staff.feature.appshell

import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import dev.usbharu.tolo_staff.streaming.ConnectCommunicationClient
import dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus
import dev.usbharu.tolo_staff.streaming.OperationsSession
import tolo.operation.v1.AcknowledgeReassignmentRequest
import tolo.operation.v1.ArriveReassignmentRequest
import tolo.operation.v1.invoke

class GrpcAssignmentStatusService(
    private val grpcClient: ConnectCommunicationClient,
    private val session: OperationsSession,
) : AssignmentStatusService {
    private val logger = AppLogger.withTag("GrpcAssignmentStatusService")

    override suspend fun updateStatus(assignId: String, status: OperationAssignmentStatus) {
        logger.trace { "updateStatus started: assignId=$assignId, status=$status" }
        val scope = session.current
        if (scope.eventId.isBlank() || scope.tenantId.isBlank()) {
            logger.warn {
                "Skipping assignment status update because the operations session is not bound: assignId=$assignId"
            }
            return
        }
        val service = grpcClient.operationControlService
        when (status) {
            OperationAssignmentStatus.EN_ROUTE -> service.acknowledgeReassignment(
                AcknowledgeReassignmentRequest {
                    reassignmentId = assignId
                    this.eventId = scope.eventId
                    this.tenantId = scope.tenantId
                }
            )

            OperationAssignmentStatus.ACTIVE -> service.arriveReassignment(
                ArriveReassignmentRequest {
                    reassignmentId = assignId
                    this.eventId = scope.eventId
                    this.tenantId = scope.tenantId
                }
            )

            OperationAssignmentStatus.PENDING -> {
                logger.debug {
                    "Skipping assignment status update because a reassignment cannot return to the directed state: assignId=$assignId"
                }
                return
            }
        }
        logger.info { "updateStatus completed: assignId=$assignId, status=$status" }
    }
}
