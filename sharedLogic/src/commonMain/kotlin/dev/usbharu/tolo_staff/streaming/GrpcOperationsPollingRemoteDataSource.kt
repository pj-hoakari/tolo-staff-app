package dev.usbharu.tolo_staff.streaming

import com.google.protobuf.kotlin.Timestamp
import com.google.protobuf.kotlin.invoke
import dev.usbharu.tolo_staff.logging.AppLogger
import kotlinx.coroutines.CancellationException
import kotlin.time.Instant
import tolo.graph.v1.GetGraphRequest
import tolo.graph.v1.GetGraphResponse
import tolo.graph.v1.GraphEdge
import tolo.graph.v1.GraphNode
import tolo.graph.v1.ObservationPointMapping
import tolo.graph.v1.QrLocation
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

open class GrpcOperationsPollingRemoteDataSource(
    private val grpcClient: ConnectCommunicationClient,
    private val session: OperationsSession,
    private val tenantClient: ConnectCommunicationClient = grpcClient,
) : OperationsPollingRemoteDataSource {
    private val logger = AppLogger.withTag("GrpcOperationsPollingRemoteDataSource")

    override suspend fun listPoints(): List<OperationPoint> {
        val scope = session.current
        if (scope.eventId.isBlank()) {
            logger.warn { "Skipping GetGraph because the operations session has no event bound" }
            return emptyList()
        }
        val response = safeCall("GetGraph") {
            grpcClient.graphAuthoringService.GetGraph(
                GetGraphRequest { eventId = scope.eventId }
            )
        } ?: return emptyList()
        return response.toOperationPoints()
            .also { logger.debug { "Mapped graph points: eventId=${scope.eventId}, count=${it.size}" } }
    }

    override suspend fun listStaff(): List<OperationStaff> {
        val scope = session.current
        val memberships = if (scope.tenantId.isBlank()) {
            logger.warn { "Skipping ListMemberships because the operations session has no tenant bound" }
            emptyList()
        } else {
            safeCall("ListMemberships") {
                tenantClient.relationAdminService.ListMemberships(
                    ListMembershipsRequest {
                        filter = ListMembershipsRequest.Filter.TenantId(scope.tenantId)
                    }
                ).memberships
            }.orEmpty()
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
        val staffNames = listStaff().associate { it.staffId to it.name }
        return fetchStaffMessages()
            .mapNotNull { message ->
                message.toOperationInstructionOrNull(staffIds = emptyList(), staffNames = staffNames)
            }
            .also { logger.debug { "Fetched instructions via Connect: count=${it.size}" } }
    }

    override suspend fun listRelevantInstructions(staffId: String): List<OperationInstruction> {
        val staffNames = listStaff().associate { it.staffId to it.name }
        return fetchStaffMessages()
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
        val staffNames = listStaff().associate { it.staffId to it.name }
        return fetchStaffMessages()
            .map { message -> message.toOperationMessage(staffNames) }
            .also { logger.debug { "Fetched staff messages via Connect: count=${it.size}" } }
    }

    override suspend fun listThreadMessages(threadId: String): List<OperationMessage> =
        listMessages().filter { it.threadId == threadId }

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
        val reassignments = safeCall("ListReassignments") {
            grpcClient.operationControlService.ListReassignments(
                ListReassignmentsRequest {
                    this.eventId = scope.eventId
                    this.tenantId = scope.tenantId
                }
            ).reassignments
        }.orEmpty()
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
        return listOf(Audience.AUDIENCE_STAFF, Audience.AUDIENCE_BOTH)
            .flatMap { audience ->
                safeCall("ListStaffMessages[$audience]") {
                    grpcClient.staffCommunicationService.ListStaffMessages(
                        ListStaffMessagesRequest {
                            this.eventId = scope.eventId
                            this.tenantId = scope.tenantId
                            this.audience = audience
                        }
                    ).messages
                }.orEmpty()
            }
            .oldestStaffMessagesFirst()
    }

    private suspend fun <T> safeCall(
        operation: String,
        block: suspend () -> T,
    ): T? = try {
        block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (throwable: Throwable) {
        logger.warn(throwable) { "Connect RPC call failed: operation=$operation" }
        null
    }

    private companion object {
        const val DEFAULT_PAGE_SIZE = 100
    }
}

internal fun Reassignment.toOperationAssignment(): OperationAssignment = OperationAssignment(
    updatedAt = "",
    reason = "grpc.listReassignments",
    entityId = reassignmentId,
    assignId = reassignmentId,
    pointId = target.toPointId().orEmpty(),
    staffId = staffUserId,
    status = when (status) {
        ReassignmentStatus.REASSIGNMENT_STATUS_DIRECTED -> OperationAssignmentStatus.PENDING
        ReassignmentStatus.REASSIGNMENT_STATUS_ACKNOWLEDGED -> OperationAssignmentStatus.EN_ROUTE
        ReassignmentStatus.REASSIGNMENT_STATUS_ARRIVED -> OperationAssignmentStatus.ACTIVE
        ReassignmentStatus.REASSIGNMENT_STATUS_UNSPECIFIED,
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
    Role.ROLE_OWNER -> "オーナー"
    Role.ROLE_STAFF -> "スタッフ"
    Role.ROLE_ADMIN -> "管理者"
    Role.ROLE_UNSPECIFIED,
    is Role.UNRECOGNIZED,
    -> null
}

internal fun GetGraphResponse.toOperationPoints(): List<OperationPoint> {
    val nodes = document.nodes
    val edges = document.edges
    val nodeNames = nodes.associate { it.nodeId to it.displayName() }
    val edgeNames = edges.associate { edge -> edge.edgeId to edge.displayName(nodeNames) }
    val displayNames = nodeNames + edgeNames

    fun anchorLabel(anchor: GraphAnchor?): String? = when (val target = anchor?.target) {
        is GraphAnchor.Target.PointId -> displayNames[target.value] ?: target.value
        is GraphAnchor.Target.RouteId -> displayNames[target.value] ?: target.value
        null -> null
    }

    val points = buildList {
        nodes.forEach { node ->
            add(
                OperationPoint(
                    updatedAt = "",
                    reason = REASON_GET_GRAPH,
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
                    reason = REASON_GET_GRAPH,
                    entityId = edge.edgeId,
                    pointId = edge.edgeId,
                    name = edge.displayName(nodeNames),
                    description = "通路",
                )
            )
        }
        observationPointMappings.forEach { mapping ->
            add(mapping.toOperationPoint(anchorLabel(mapping.anchor)))
        }
        qrLocations.forEach { qrLocation ->
            add(qrLocation.toOperationPoint(anchorLabel(qrLocation.anchor)))
        }
    }
    return points.filter { it.pointId.isNotBlank() }
}

private fun GraphNode.displayName(): String =
    labels.preferredDisplayLabel().takeIf { it.isNotBlank() } ?: nodeId

private fun GraphEdge.displayName(nodeNames: Map<String, String>): String {
    label?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val source = nodeNames[sourceNodeId]?.takeIf { it.isNotBlank() } ?: sourceNodeId
    val target = nodeNames[targetNodeId]?.takeIf { it.isNotBlank() } ?: targetNodeId
    return "$source → $target"
}

private fun ObservationPointMapping.toOperationPoint(anchorLabel: String?): OperationPoint =
    OperationPoint(
        updatedAt = "",
        reason = REASON_GET_GRAPH,
        entityId = observationPointId,
        pointId = observationPointId,
        name = anchorLabel?.trim()?.takeIf { it.isNotEmpty() } ?: observationPointId,
        description = "観測点",
    )

private fun QrLocation.toOperationPoint(anchorLabel: String?): OperationPoint =
    OperationPoint(
        updatedAt = "",
        reason = REASON_GET_GRAPH,
        entityId = qrLocationId,
        pointId = qrLocationId,
        name = name.trim().takeIf { it.isNotEmpty() }
            ?: anchorLabel?.trim()?.takeIf { it.isNotEmpty() }
            ?: qrLocationId,
        description = "QR設置箇所",
    )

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
    if (kind == StaffMessageKind.STAFF_MESSAGE_KIND_REPORT) {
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
    val isReport = kind == StaffMessageKind.STAFF_MESSAGE_KIND_REPORT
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

internal fun Timestamp?.toIsoString(): String = this
    ?.let { Instant.fromEpochSeconds(it.seconds, it.nanos).toString() }
    .orEmpty()

private const val REASON_GET_GRAPH = "graph.getGraph"
private const val DEFAULT_INSTRUCTION_TITLE = "本部からの連絡"
internal const val STAFF_CONVERSATION_TITLE = "スタッフ連絡"
private val PREFERRED_LABEL_KEYS = listOf("ja", "ja-JP", "ja_JP", "en", "en-US")
