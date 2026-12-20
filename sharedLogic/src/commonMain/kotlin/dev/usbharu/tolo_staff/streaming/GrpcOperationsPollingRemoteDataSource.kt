package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlin.time.Instant
import tolo.graph.v1.GetPublishedGraphRequest
import tolo.graph.v1.GetPublishedGraphResponse
import tolo.graph.v1.GraphDocument
import tolo.graph.v1.GraphEdge
import tolo.graph.v1.GraphNode
import tolo.graph.v1.invoke
import tolo.kernel.v1.GraphAnchor
import tolo.operation.v1.Audience
import tolo.operation.v1.ListReassignmentsRequest
import tolo.operation.v1.ListStaffMessagesRequest
import tolo.operation.v1.Reassignment
import tolo.operation.v1.ReassignmentStatus
import tolo.operation.v1.StaffMessage
import tolo.operation.v1.StaffMessageKind
import tolo.operation.v1.invoke
import tolo.relation.v1.ListMembershipsRequest
import tolo.relation.v1.Membership
import tolo.relation.v1.Role
import tolo.relation.v1.invoke

data class PagedResult<T>(
    val items: List<T>,
    val nextPageToken: String? = null,
)

data class StaffOperationsSnapshot(
    val staff: List<OperationStaff>,
    val messages: List<StaffMessage>,
)

open class GrpcOperationsPollingRemoteDataSource(
    private val grpcClient: ConnectCommunicationClient,
    private val session: OperationsSession,
    private val tenantClient: ConnectCommunicationClient = grpcClient,
) : OperationsPollingRemoteDataSource {
    private val logger = AppLogger.withTag("GrpcOperationsPollingRemoteDataSource")

    override suspend fun listPoints(): List<OperationPoint> {
        val scope = session.current
        if (scope.eventId.isBlank()) {
            logger.warn { "Skipping GetPublishedGraph because the operations session has no event bound" }
            return emptyList()
        }
        val response = rpcCall("GetPublishedGraph") {
            grpcClient.graphAuthoringService.getPublishedGraph(
                GetPublishedGraphRequest { eventId = scope.eventId }
            )
        }
        return response.toOperationPoints()
            .also { logger.debug { "Mapped published graph points: eventId=${scope.eventId}, count=${it.size}" } }
    }

    override suspend fun listStaff(): List<OperationStaff> {
        val scope = session.current
        val memberships = if (scope.tenantId.isBlank()) {
            logger.warn { "Skipping ListMemberships because the operations session has no tenant bound" }
            emptyList()
        } else {
            rpcCall("ListMemberships") {
                tenantClient.relationAdminService.listMemberships(
                    ListMembershipsRequest {
                        filter = ListMembershipsRequest.Filter.TenantId(scope.tenantId)
                    }
                ).memberships
            }
        }
        val assignments = listAssignmentsPage().items
        return mergeOperationStaff(memberships, assignments)
            .also {
                logger.debug {
                    "Fetched staff via Connect: tenantId=${scope.tenantId}, memberships=${memberships.size}, count=${it.size}"
                }
            }
    }

    override suspend fun listAssignments(): List<OperationAssignment> =
        listAssignmentsPage().items
            .also { logger.debug { "Fetched assignments via Connect: count=${it.size}" } }

    override suspend fun listInstructions(): List<OperationInstruction> {
        val snapshot = fetchStaffSnapshot()
        val staffNames = snapshot.staff.associate { it.staffId to it.name }
        return snapshot.messages
            .mapNotNull { message ->
                message.toOperationInstructionOrNull(staffIds = emptyList(), staffNames = staffNames)
            }
            .also { logger.debug { "Fetched instructions via Connect: count=${it.size}" } }
    }

    override suspend fun listRelevantInstructions(staffId: String): List<OperationInstruction> {
        val snapshot = fetchStaffSnapshot()
        val staffNames = snapshot.staff.associate { it.staffId to it.name }
        return snapshot.messages
            .mapNotNull { message ->
                message.toOperationInstructionOrNull(staffIds = listOf(staffId), staffNames = staffNames)
            }
            .also {
                logger.debug {
                    "Fetched relevant instructions via Connect: staffId=$staffId, count=${it.size}"
                }
            }
    }

    override suspend fun listThreads(): List<OperationThread> {
        val scope = session.current
        if (scope.eventId.isBlank() || scope.tenantId.isBlank()) {
            logger.warn { "Skipping ListStaffMessages thread because the operations session is not bound" }
            return emptyList()
        }
        return listOf(buildStaffThread(fetchStaffMessages()))
    }

    override suspend fun listMessages(): List<OperationMessage> {
        val snapshot = fetchStaffSnapshot()
        return snapshot.toOperationMessages()
            .also { logger.debug { "Fetched staff messages via Connect: count=${it.size}" } }
    }

    override suspend fun listThreadMessages(threadId: String): List<OperationMessage> =
        fetchStaffSnapshot().toOperationMessages().filter { it.threadId == threadId }

    /**
     * Fetches the staff list and staff messages once so callers can refresh
     * instructions, threads and thread messages without repeating RPCs.
     */
    open suspend fun fetchStaffSnapshot(): StaffOperationsSnapshot =
        StaffOperationsSnapshot(
            staff = listStaff(),
            messages = fetchStaffMessages(),
        )

    open suspend fun listAssignmentsPage(
        pageSize: Int = DEFAULT_PAGE_SIZE,
        pageToken: String = "",
    ): PagedResult<OperationAssignment> {
        val scope = session.current
        if (scope.eventId.isBlank() || scope.tenantId.isBlank()) {
            logger.warn {
                "Skipping ListReassignments because the operations session is not bound: eventIdBlank=${scope.eventId.isBlank()}, tenantIdBlank=${scope.tenantId.isBlank()}"
            }
            return PagedResult(items = emptyList())
        }
        val reassignments = rpcCall("ListReassignments") {
            grpcClient.operationControlService.listReassignments(
                ListReassignmentsRequest {
                    this.eventId = scope.eventId
                    this.tenantId = scope.tenantId
                }
            ).reassignments
        }
        return PagedResult(items = reassignments.map { it.toOperationAssignment() })
    }

    open suspend fun listRelevantInstructionsPage(
        staffId: String,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        pageToken: String = "",
    ): PagedResult<OperationInstruction> = PagedResult(
        items = listRelevantInstructions(staffId),
    )

    open suspend fun listThreadsPage(
        pageSize: Int = DEFAULT_PAGE_SIZE,
        pageToken: String = "",
    ): PagedResult<OperationThread> = PagedResult(items = listThreads())

    open suspend fun listMessagesPage(
        pageSize: Int = DEFAULT_PAGE_SIZE,
        pageToken: String = "",
    ): PagedResult<OperationMessage> = PagedResult(items = listMessages())

    open suspend fun listThreadMessagesPage(
        threadId: String,
        pageSize: Int = DEFAULT_PAGE_SIZE,
        pageToken: String = "",
    ): PagedResult<OperationMessage> = PagedResult(items = listThreadMessages(threadId))

    private suspend fun fetchStaffMessages(): List<StaffMessage> {
        val scope = session.current
        if (scope.eventId.isBlank() || scope.tenantId.isBlank()) {
            logger.warn {
                "Skipping ListStaffMessages because the operations session is not bound: eventIdBlank=${scope.eventId.isBlank()}, tenantIdBlank=${scope.tenantId.isBlank()}"
            }
            return emptyList()
        }
        return listOf(Audience.STAFF, Audience.BOTH)
            .flatMap { audience ->
                rpcCall("ListStaffMessages[$audience]") {
                    grpcClient.staffCommunicationService.listStaffMessages(
                        ListStaffMessagesRequest {
                            this.eventId = scope.eventId
                            this.tenantId = scope.tenantId
                            this.audience = audience
                        }
                    ).messages
                }
            }
            .oldestStaffMessagesFirst()
    }

    private suspend fun <T> rpcCall(
        operation: String,
        block: suspend () -> T,
    ): T = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        logger.warn(throwable) { "Connect RPC call failed: operation=$operation" }
        throw throwable
    }

    private companion object {
        const val DEFAULT_PAGE_SIZE = 100
    }
}

private fun StaffOperationsSnapshot.toOperationMessages(): List<OperationMessage> {
    val staffNames = staff.associate { it.staffId to it.name }
    return messages.map { message -> message.toOperationMessage(staffNames) }
}

internal fun Reassignment.toOperationAssignment(): OperationAssignment = OperationAssignment(
    updatedAt = "",
    reason = "grpc.listReassignments",
    entityId = reassignmentId,
    assignId = reassignmentId,
    pointId = target.toPointId().orEmpty(),
    staffId = staffUserId,
    status = when (status) {
        ReassignmentStatus.DIRECTED -> OperationAssignmentStatus.PENDING
        ReassignmentStatus.ACKNOWLEDGED -> OperationAssignmentStatus.EN_ROUTE
        ReassignmentStatus.ARRIVED -> OperationAssignmentStatus.ACTIVE
        ReassignmentStatus.UNSPECIFIED,
        is ReassignmentStatus.UNRECOGNIZED,
        -> OperationAssignmentStatus.PENDING
    },
)

internal fun Reassignment.Target?.toPointId(): String? = when (this) {
    is Reassignment.Target.ObservationPointId -> value
    is Reassignment.Target.GatePointId -> value
    is Reassignment.Target.Anchor -> when (val anchorTarget = value.target) {
        is GraphAnchor.Target.PointId -> anchorTarget.value
        is GraphAnchor.Target.RouteId -> anchorTarget.value
        null -> null
    }

    null -> null
}

internal fun mergeOperationStaff(
    memberships: List<Membership>,
    assignments: List<OperationAssignment>,
): List<OperationStaff> {
    val fromMemberships = memberships
        .mapNotNull { membership -> membership.toOperationStaffOrNull() }
        .distinctBy { it.staffId }
    val knownStaffIds = fromMemberships.map { it.staffId }.toMutableSet()
    val fromAssignments = buildList {
        assignments.forEach { assignment ->
            val staffId = assignment.staffId.takeIf { it.isNotBlank() } ?: return@forEach
            if (knownStaffIds.add(staffId)) {
                add(
                    OperationStaff(
                        reason = "grpc.listReassignments",
                        entityId = staffId,
                        staffId = staffId,
                        name = staffId,
                    )
                )
            }
        }
    }
    return fromMemberships + fromAssignments
}

internal fun Membership.toOperationStaffOrNull(): OperationStaff? {
    val staffId = userId.trim().takeIf { it.isNotEmpty() } ?: return null
    val name = displayName.trim()
        .takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        ?: staffId
    return OperationStaff(
        reason = "grpc.listMemberships",
        entityId = staffId,
        staffId = staffId,
        name = name,
        roles = roleLabelOrNull()?.let(::listOf).orEmpty(),
    )
}

private fun Membership.roleLabelOrNull(): String? = when (tenantRole) {
    Role.OWNER -> "オーナー"
    Role.STAFF -> "スタッフ"
    Role.ADMIN -> "管理者"
    Role.UNSPECIFIED,
    is Role.UNRECOGNIZED,
    -> null
}

internal fun GetPublishedGraphResponse.toOperationPoints(): List<OperationPoint> =
    document.toOperationPoints()

internal fun GraphDocument.toOperationPoints(): List<OperationPoint> {
    val nodeNames = nodes.associate { it.nodeId to it.displayName() }
    return buildList {
        nodes.forEach { node ->
            add(
                OperationPoint(
                    updatedAt = "",
                    reason = REASON_GET_PUBLISHED_GRAPH,
                    entityId = node.nodeId,
                    pointId = node.nodeId,
                    name = node.displayName(),
                    description = "地点",
                )
            )
        }
        edges.forEach { edge ->
            add(
                OperationPoint(
                    updatedAt = "",
                    reason = REASON_GET_PUBLISHED_GRAPH,
                    entityId = edge.edgeId,
                    pointId = edge.edgeId,
                    name = edge.displayName(nodeNames),
                    description = "通路",
                )
            )
        }
    }.filter { it.pointId.isNotBlank() }
}

private fun GraphNode.displayName(): String =
    labels.preferredDisplayLabel().takeIf { it.isNotBlank() } ?: nodeId

private fun GraphEdge.displayName(nodeNames: Map<String, String>): String {
    label?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val source = nodeNames[sourceNodeId]?.takeIf { it.isNotBlank() } ?: sourceNodeId
    val target = nodeNames[targetNodeId]?.takeIf { it.isNotBlank() } ?: targetNodeId
    return "$source → $target"
}

internal fun Map<String, String>.preferredDisplayLabel(): String {
    PREFERRED_LABEL_KEYS.forEach { key ->
        this[key]?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    }
    return entries.asSequence()
        .map { it.value.trim() }
        .firstOrNull { it.isNotEmpty() }
        .orEmpty()
}

internal fun List<StaffMessage>.oldestStaffMessagesFirst(): List<StaffMessage> =
    distinctBy { it.messageId }
        .sortedWith(
            compareBy<StaffMessage> { it.sentAt.seconds }
                .thenBy { it.sentAt.nanos }
                .thenBy { it.messageId }
        )

internal fun StaffMessage.senderDisplayName(staffNames: Map<String, String>): String =
    resolveStaffDisplayName(senderUserId, staffNames)

internal fun resolveStaffDisplayName(staffId: String, staffNames: Map<String, String>): String =
    staffNames[staffId]
        ?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        ?: staffId

internal fun StaffMessage.toOperationInstructionOrNull(
    staffIds: List<String>,
    staffNames: Map<String, String> = emptyMap(),
    senderDisplayName: String? = null,
): OperationInstruction? {
    if (kind == StaffMessageKind.REPORT) {
        return null
    }
    return toOperationInstruction(
        staffIds = staffIds,
        staffNames = staffNames,
        senderDisplayName = senderDisplayName,
    )
}

internal fun StaffMessage.toOperationInstruction(
    staffIds: List<String>,
    staffNames: Map<String, String> = emptyMap(),
    senderDisplayName: String? = null,
): OperationInstruction {
    val resolvedSenderName = senderDisplayName
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: this.senderDisplayName(staffNames)
    val content = body.trim().ifBlank { DEFAULT_INSTRUCTION_TITLE }
    val lines = content.lines()
    val hasMultipleLines = lines.size > 1
    val title = if (hasMultipleLines) {
        lines.first().trim().ifBlank { DEFAULT_INSTRUCTION_TITLE }
    } else {
        DEFAULT_INSTRUCTION_TITLE
    }
    val description = if (hasMultipleLines) {
        lines.drop(1).joinToString("\n").trim()
    } else {
        content
    }
    return OperationInstruction(
        updatedAt = sentAt.toIsoString(),
        reason = "grpc.listStaffMessages",
        entityId = messageId,
        instructionId = messageId,
        pointIds = emptyList(),
        staffIds = staffIds,
        title = title,
        description = description,
        status = OperationInstructionStatus.ACTIVE,
        threadId = STAFF_CONVERSATION_THREAD_ID,
        senderId = senderUserId,
        senderName = resolvedSenderName,
    )
}

internal fun StaffMessage.toOperationMessage(
    staffNames: Map<String, String> = emptyMap(),
): OperationMessage {
    val isReport = kind == StaffMessageKind.REPORT
    return OperationMessage(
        updatedAt = sentAt.toIsoString(),
        reason = "grpc.listStaffMessages",
        entityId = messageId,
        messageId = messageId,
        threadId = STAFF_CONVERSATION_THREAD_ID,
        staffId = senderUserId,
        messageType = if (isReport) OperationMessageType.REPORT else OperationMessageType.SIMPLE,
        reportId = messageId.takeIf { isReport },
        text = body,
        senderName = senderDisplayName(staffNames),
    )
}

internal fun buildStaffThread(messages: List<StaffMessage>): OperationThread {
    val latestSentAt = messages
        .map { it.sentAt }
        .maxWithOrNull(compareBy<Timestamp> { it.seconds }.thenBy { it.nanos })
    return OperationThread(
        updatedAt = latestSentAt?.toIsoString().orEmpty(),
        reason = "grpc.listStaffMessages",
        entityId = STAFF_CONVERSATION_THREAD_ID,
        threadId = STAFF_CONVERSATION_THREAD_ID,
        members = emptyList(),
        displayTitle = STAFF_CONVERSATION_TITLE,
    )
}

internal fun Timestamp?.toIsoString(): String {
    val timestamp = this ?: return ""
    if (timestamp.seconds == 0L && timestamp.nanos == 0) {
        return ""
    }
    return Instant.fromEpochSeconds(timestamp.seconds, timestamp.nanos).toString()
}

private const val REASON_GET_PUBLISHED_GRAPH = "graph.getPublishedGraph"
private const val DEFAULT_INSTRUCTION_TITLE = "本部からの連絡"
internal const val STAFF_CONVERSATION_TITLE = "スタッフ連絡"
private val PREFERRED_LABEL_KEYS = listOf("ja", "ja-JP", "ja_JP", "en", "en-US")
