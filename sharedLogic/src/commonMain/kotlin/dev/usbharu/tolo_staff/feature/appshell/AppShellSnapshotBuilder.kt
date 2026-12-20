package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.contactchat.deriveTitle
import dev.usbharu.tolo_staff.feature.contactchat.sortedByLatestMessage
import dev.usbharu.tolo_staff.streaming.AppShellOperationsProjection
import dev.usbharu.tolo_staff.streaming.CurrentStaffMember
import dev.usbharu.tolo_staff.streaming.OperationAssignment
import dev.usbharu.tolo_staff.streaming.OperationAssignmentStatus
import dev.usbharu.tolo_staff.streaming.OperationInstruction
import dev.usbharu.tolo_staff.streaming.OperationInstructionStatus
import dev.usbharu.tolo_staff.streaming.OperationMessage
import dev.usbharu.tolo_staff.streaming.OperationPoint
import dev.usbharu.tolo_staff.streaming.OperationStaff
import dev.usbharu.tolo_staff.streaming.OperationThread
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_THREAD_ID
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_TITLE
import dev.usbharu.tolo_staff.streaming.compareIsoTimestamps
import dev.usbharu.tolo_staff.streaming.formatEventTimeLabel
import dev.usbharu.tolo_staff.streaming.relevantTo
import dev.usbharu.tolo_staff.streaming.sortedOperationMessages
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

internal data class AppShellStreamSource(
    val points: List<OperationPoint>,
    val staff: List<OperationStaff>,
    val assignments: List<OperationAssignment>,
    val instructions: List<OperationInstruction>,
    val threads: List<OperationThread>,
    val messages: List<OperationMessage>,
)

private data class PartialStreamSource(
    val points: List<OperationPoint>,
    val staff: List<OperationStaff>,
    val assignments: List<OperationAssignment>,
    val instructions: List<OperationInstruction>,
    val threads: List<OperationThread>,
)

internal data class OverviewFrame(
    val projection: AppShellOperationsProjection,
    val source: AppShellStreamSource,
)

internal data class AppShellSnapshot(
    val homeOverview: AppShellHomeOverview,
    val currentPlacementName: String,
    val instructionsTab: InstructionsTabUiState,
    val contactsTab: ContactsTabUiState,
    val reportTypes: List<ReportTypeUiModel>,
    val instructionDetailsById: Map<String, InstructionDetailUiModel>,
    val contactDetailsById: Map<String, ContactThreadDetailUiModel>,
)

private data class BuiltInstructionModels(
    val instructionsTab: InstructionsTabUiState,
    val detailsById: Map<String, InstructionDetailUiModel>,
)

private data class BuiltContactModels(
    val contactsTab: ContactsTabUiState,
    val detailsById: Map<String, ContactThreadDetailUiModel>,
)

internal fun buildInitialAppShellUiState(
    currentStaff: CurrentStaffMember,
    availableStaff: List<CurrentStaffMember>,
): AppShellUiState = AppShellUiState(
    currentStaff = currentStaff.toUiModel(),
    availableStaff = availableStaff.map { it.toUiModel() },
    reportsTab = ReportsTabUiState(),
    contactsTab = ContactsTabUiState(),
    instructionsTab = InstructionsTabUiState(),
    isLoading = true,
)

internal fun combineStreamSource(
    points: Flow<List<OperationPoint>>,
    staff: Flow<List<OperationStaff>>,
    assignments: Flow<List<OperationAssignment>>,
    instructions: Flow<List<OperationInstruction>>,
    threads: Flow<List<OperationThread>>,
    messages: Flow<List<OperationMessage>>,
): Flow<AppShellStreamSource> {
    val partialFlow = combine(
        points,
        staff,
        assignments,
        instructions,
        threads,
    ) { currentPoints, currentStaff, currentAssignments, currentInstructions, currentThreads ->
        PartialStreamSource(
            points = currentPoints,
            staff = currentStaff,
            assignments = currentAssignments,
            instructions = currentInstructions,
            threads = currentThreads,
        )
    }
    return combine(partialFlow, messages) { partial, currentMessages ->
        AppShellStreamSource(
            points = partial.points,
            staff = partial.staff,
            assignments = partial.assignments,
            instructions = partial.instructions,
            threads = partial.threads,
            messages = currentMessages,
        )
    }
}

internal fun resolveCurrentPlacementName(projection: AppShellOperationsProjection): String =
    projection.currentPlacementName
        .ifBlank { projection.homeOverview.placementStatus.placementName }
        .ifBlank { projection.homeOverview.placementName }

internal fun buildOverviewProjection(
    currentStaffId: String,
    source: AppShellStreamSource,
    currentEvent: OperationEvent,
): AppShellOperationsProjection {
    val pointsById = source.points.associateBy { it.pointId }
    val relevantInstructions = source.instructions.relevantTo(
        currentStaffId = currentStaffId,
        assignments = source.assignments,
    )
    val currentAssignment = source.assignments
        .filter { it.staffId == currentStaffId }
        .sortedBy { it.status.assignmentStatusPriority }
        .firstOrNull()
    val currentPoint = currentAssignment?.pointId?.let(pointsById::get)
    val activeInstruction = relevantInstructions
        .filter { it.status == OperationInstructionStatus.ACTIVE }
        .maxWithOrNull { a, b ->
            val timestampOrder = compareIsoTimestamps(a.updatedAt, b.updatedAt)
            if (timestampOrder != 0) timestampOrder else a.instructionId.compareTo(b.instructionId)
        }

    val placementName = currentPoint?.name?.takeIf { it.isNotBlank() }
        ?: currentAssignment?.pointId.orEmpty()
    val placementDetail = currentPoint?.description.orEmpty()
    val instructionText = activeInstruction?.let { instruction ->
        if (instruction.description.isBlank()) {
            instruction.title
        } else {
            "${instruction.title}: ${instruction.description}"
        }
    }.orEmpty()
    val instructionTargetName = activeInstruction
        ?.pointIds
        ?.mapNotNull { pointId -> pointsById[pointId]?.name }
        ?.distinct()
        ?.joinToString(" / ")
        ?.ifBlank { null }
        ?: activeInstruction
            ?.senderName
            ?.takeUnless { it.equals("null", ignoreCase = true) }
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    val instructionLocationLabel = activeInstruction
        ?.pointIds
        ?.mapNotNull { pointId -> pointsById[pointId]?.description?.ifBlank { null } }
        ?.distinct()
        ?.joinToString(" / ")
        ?.ifBlank { null }

    return AppShellOperationsProjection(
        homeOverview = AppShellHomeOverview(
            eventName = currentEvent.name,
            eventTime = formatEventTimeLabel(currentEvent.startTimeIso, currentEvent.endTimeIso),
            placementName = placementName,
            placementDetail = placementDetail,
            currentInstruction = instructionText,
            currentInstructionTitle = activeInstruction?.title,
            currentInstructionTargetName = instructionTargetName,
            currentInstructionStatusLabel = activeInstruction?.status?.toStatusLabel(),
            currentInstructionLocationLabel = instructionLocationLabel,
            mapState = AppShellMapState(
                venueName = currentEvent.venueName,
                latitude = currentEvent.latitude,
                longitude = currentEvent.longitude,
                latitudeDelta = currentEvent.latitudeDelta,
                longitudeDelta = currentEvent.longitudeDelta,
            ),
            currentInstructionId = activeInstruction?.instructionId,
        ),
        currentPlacementName = placementName,
        currentAssignmentId = currentAssignment?.assignId,
        currentAssignmentStatus = currentAssignment?.status,
    )
}

internal fun buildAppShellSnapshot(
    currentStaffId: String,
    projection: AppShellOperationsProjection,
    placementStatus: PlacementStatusUiModel,
    currentPlacementName: String,
    points: List<OperationPoint>,
    staff: List<OperationStaff>,
    assignments: List<OperationAssignment>,
    instructions: List<OperationInstruction>,
    threads: List<OperationThread>,
    messages: List<OperationMessage>,
): AppShellSnapshot {
    val relevantInstructions = instructions.relevantTo(
        currentStaffId = currentStaffId,
        assignments = assignments,
    )
    val staffById = staff.associateBy { it.staffId }
    val messagesByThreadUi = messages
        .groupBy { it.threadId }
        .mapValues { (_, threadMessages) ->
            threadMessages
                .sortedOperationMessages()
                .map { message -> message.toThreadMessageUiModel(currentStaffId, staffById) }
        }
    val instructionModels = buildInstructionModels(
        points = points,
        staffById = staffById,
        instructions = relevantInstructions,
        messagesByThreadUi = messagesByThreadUi,
    )
    val contactModels = buildContactModels(
        currentStaffId = currentStaffId,
        staffById = staffById,
        threads = threads,
        messages = messages,
        messagesByThreadUi = messagesByThreadUi,
    )
    val homeOverview = projection.homeOverview.copy(
        placementName = projection.homeOverview.placementName.ifBlank { currentPlacementName },
        placementStatus = placementStatus,
        currentInstructionUnreadCount = 0,
        relatedContacts = contactModels.contactsTab.threads,
    )
    val fallbackSummary = instructionModels.instructionsTab.instructions
        .takeIf { it.isEmpty() }
        ?.let { homeOverview.toFallbackInstructionSummary() }
    val fallbackDetail = fallbackSummary?.let { homeOverview.toFallbackInstructionDetail(it) }
    val instructionSummaries = instructionModels.instructionsTab.instructions.ifEmpty {
        fallbackSummary?.let(::listOf).orEmpty()
    }
    val instructionDetailsById = if (fallbackDetail == null) {
        instructionModels.detailsById
    } else {
        instructionModels.detailsById + (fallbackDetail.id to fallbackDetail)
    }
    return AppShellSnapshot(
        homeOverview = homeOverview,
        currentPlacementName = currentPlacementName,
        instructionsTab = instructionModels.instructionsTab.withInstructions(
            instructions = instructionSummaries,
            featuredInstructionId = homeOverview.currentInstructionId,
        ),
        contactsTab = contactModels.contactsTab,
        reportTypes = defaultReportTypes(),
        instructionDetailsById = instructionDetailsById,
        contactDetailsById = contactModels.detailsById,
    )
}

private fun buildInstructionModels(
    points: List<OperationPoint>,
    staffById: Map<String, OperationStaff>,
    instructions: List<OperationInstruction>,
    messagesByThreadUi: Map<String, List<ThreadMessageUiModel>>,
): BuiltInstructionModels {
    val pointsById = points.associateBy { it.pointId }

    val details = instructions
        .sortedBy { it.instructionId }
        .map { instruction ->
            val target = instruction.toTarget(pointsById, staffById)
            val instructionThreadId = instruction.threadId
            val threadMessages = instructionThreadId
                ?.let(messagesByThreadUi::get)
                .orEmpty()
            InstructionDetailUiModel(
                id = instruction.instructionId,
                threadId = instructionThreadId,
                title = instruction.title,
                body = instruction.description,
                target = target,
                priorityLabel = "",
                statusLabel = instruction.status.toStatusLabel(),
                locationLabel = instruction.pointIds
                    .mapNotNull { pointId -> pointsById[pointId]?.description?.ifBlank { null } }
                    .distinct()
                    .joinToString(" / ")
                    .ifBlank { null },
                attachmentSummary = null,
                thread = threadMessages,
            )
        }

    val detailsById = details.associateBy { it.id }
    val summaries = details.map { detail ->
        InstructionSummaryUiModel(
            id = detail.id,
            title = detail.title,
            targetName = detail.target.displayName,
            priorityLabel = detail.priorityLabel,
            statusLabel = detail.statusLabel,
            preview = detail.body.ifBlank { detail.title },
            locationLabel = detail.locationLabel,
            attachmentSummary = detail.attachmentSummary,
            unreadCount = 0,
        )
    }
    return BuiltInstructionModels(
        instructionsTab = InstructionsTabUiState(
            instructions = summaries,
            featuredInstruction = null,
            otherInstructions = emptyList(),
            selectedInstruction = null,
            isShowingThread = false,
        ),
        detailsById = detailsById,
    )
}

private fun buildContactModels(
    currentStaffId: String,
    staffById: Map<String, OperationStaff>,
    threads: List<OperationThread>,
    messages: List<OperationMessage>,
    messagesByThreadUi: Map<String, List<ThreadMessageUiModel>>,
): BuiltContactModels {
    val staffThreadFallback = if (
        threads.none { it.threadId == STAFF_CONVERSATION_THREAD_ID } &&
        messages.any { it.threadId == STAFF_CONVERSATION_THREAD_ID }
    ) {
        listOf(
            OperationThread(
                updatedAt = messages
                    .filter { it.threadId == STAFF_CONVERSATION_THREAD_ID }
                    .maxWithOrNull { a, b -> compareIsoTimestamps(a.updatedAt, b.updatedAt) }
                    ?.updatedAt
                    .orEmpty(),
                reason = "operations.stream",
                entityId = STAFF_CONVERSATION_THREAD_ID,
                threadId = STAFF_CONVERSATION_THREAD_ID,
                members = listOf(currentStaffId),
                displayTitle = STAFF_CONVERSATION_TITLE,
            )
        )
    } else {
        emptyList()
    }
    val visibleThreads = (threads + staffThreadFallback)
        .filter { it.threadId == STAFF_CONVERSATION_THREAD_ID || currentStaffId in it.members }
        .distinctBy { it.threadId }
        .sortedByLatestMessage(messages)

    val details = visibleThreads.map { thread ->
        val title = thread.deriveTitle(currentStaffId, staffById)
        val target = ContactTargetUiModel(
            id = thread.threadId,
            type = if (thread.members.count { it != currentStaffId } <= 1) ContactTargetType.USER else ContactTargetType.ROLE,
            displayName = title,
            subtitle = null,
        )
        ContactThreadDetailUiModel(
            id = thread.threadId,
            title = title,
            target = target,
            messages = messagesByThreadUi[thread.threadId].orEmpty(),
            canReply = true,
            isFormerAssignment = false,
        )
    }
    val detailsById = details.associateBy { it.id }
    val summaries = details.map { detail ->
        ContactThreadSummaryUiModel(
            id = detail.id,
            title = detail.title,
            target = detail.target,
            lastMessagePreview = detail.messages.lastOrNull()?.body.orEmpty(),
            unreadCount = 0,
            isFormerAssignment = false,
        )
    }
    return BuiltContactModels(
        contactsTab = ContactsTabUiState(
            threads = summaries,
            selectedThread = null,
            availableTargets = emptyList(),
            selectedTargetType = null,
            isChoosingTargetType = false,
            formerAssignments = emptyList(),
        ),
        detailsById = detailsById,
    )
}

private val OperationAssignmentStatus.assignmentStatusPriority: Int
    get() = when (this) {
        OperationAssignmentStatus.ACTIVE -> 0
        OperationAssignmentStatus.EN_ROUTE -> 1
        OperationAssignmentStatus.PENDING -> 2
    }
