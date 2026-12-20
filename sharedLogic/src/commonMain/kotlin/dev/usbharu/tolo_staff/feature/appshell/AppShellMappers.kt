package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.contactchat.toUiMessage
import dev.usbharu.tolo_staff.streaming.CurrentStaffMember
import dev.usbharu.tolo_staff.streaming.OperationInstruction
import dev.usbharu.tolo_staff.streaming.OperationInstructionStatus
import dev.usbharu.tolo_staff.streaming.OperationMessage
import dev.usbharu.tolo_staff.streaming.OperationMessageType
import dev.usbharu.tolo_staff.streaming.OperationPoint
import dev.usbharu.tolo_staff.streaming.OperationStaff
import dev.usbharu.tolo_staff.streaming.STAFF_CONVERSATION_THREAD_ID

internal fun CurrentStaffMember.toUiModel(): CurrentStaffUiModel =
    CurrentStaffUiModel(
        staffId = staffId,
        displayName = displayName,
        roleLabel = roleLabel,
    )

internal fun OperationInstructionStatus.toStatusLabel(): String =
    when (this) {
        OperationInstructionStatus.ACTIVE -> "対応中"
    }

internal fun defaultReportTypes(): List<ReportTypeUiModel> = listOf(
    ReportTypeUiModel(
        id = "crowding",
        title = "混雑報告",
        detailText = "ゲートや通路の混雑・列の状況を報告してください",
    ),
    ReportTypeUiModel(
        id = "safety",
        title = "安全報告",
        detailText = "転倒・接触・危険箇所などの安全上の問題を報告してください",
    ),
    ReportTypeUiModel(
        id = "facility",
        title = "設備報告",
        detailText = "設備の不具合・破損・使用できない場所を報告してください",
    ),
    ReportTypeUiModel(
        id = "other",
        title = "その他",
        detailText = "その他の気づいた点を報告してください",
    ),
)

internal fun OperationInstruction.toTarget(
    pointsById: Map<String, OperationPoint>,
    staffById: Map<String, OperationStaff>,
): ContactTargetUiModel {
    val resolvedSenderName = senderName
        .takeUnless { it.equals("null", ignoreCase = true) }
        ?.trim()
        .orEmpty()
    if (resolvedSenderName.isNotBlank()) {
        return ContactTargetUiModel(
            id = senderId.ifBlank { STAFF_CONVERSATION_THREAD_ID },
            type = ContactTargetType.USER,
            displayName = resolvedSenderName,
            subtitle = "全スタッフ",
        )
    }

    val pointNames = pointIds.mapNotNull { pointId -> pointsById[pointId]?.name }.distinct()
    if (pointNames.isNotEmpty()) {
        return ContactTargetUiModel(
            id = pointIds.first(),
            type = ContactTargetType.PLACE,
            displayName = pointNames.joinToString(" / "),
            subtitle = pointIds
                .mapNotNull { pointId -> pointsById[pointId]?.description?.ifBlank { null } }
                .distinct()
                .joinToString(" / ")
                .ifBlank { null },
        )
    }

    val staffNames = staffIds.map { staffId -> staffById[staffId]?.name ?: staffId }.distinct()
    return ContactTargetUiModel(
        id = senderId.ifBlank { staffIds.firstOrNull() ?: STAFF_CONVERSATION_THREAD_ID },
        type = ContactTargetType.USER,
        displayName = staffNames.joinToString(", ").ifBlank { "全スタッフ" },
        subtitle = "全スタッフ",
    )
}

internal fun RelevantReport.toUiModel(
    currentStaffId: String,
    currentThreadTitle: String?,
    availableStaff: List<CurrentStaffUiModel>,
): RelatedReportUiModel = RelatedReportUiModel(
    reportId = reportId,
    threadId = threadId,
    title = title,
    summary = summary,
    priorityLabel = priorityLabel,
    authorStaffId = authorStaffId,
    authorName = availableStaff.firstOrNull { it.staffId == authorStaffId }?.displayName ?: authorStaffId,
    targetLabel = currentThreadTitle ?: "全スタッフ",
    timeLabel = createdAtLabel,
    isAuthoredByCurrentStaff = authorStaffId == currentStaffId,
)

internal fun RelatedReportUiModel.withResolvedMetadata(
    currentStaffId: String,
    currentThreadTitle: String?,
    availableStaff: List<OperationStaff>,
): RelatedReportUiModel = copy(
    authorName = availableStaff.firstOrNull { it.staffId == authorStaffId }?.name ?: authorName,
    targetLabel = currentThreadTitle ?: targetLabel,
    isAuthoredByCurrentStaff = authorStaffId == currentStaffId,
)

internal fun mergeRelatedReports(
    remote: List<RelatedReportUiModel>,
    local: List<RelatedReportUiModel>,
): List<RelatedReportUiModel> = (local + remote).distinctBy { it.reportId }

internal fun RelatedReportUiModel.toDetailUiModel(): ReportDetailUiModel = ReportDetailUiModel(
    reportId = reportId,
    threadId = threadId,
    title = title,
    summary = summary,
    priorityLabel = priorityLabel,
    authorName = authorName,
    targetLabel = targetLabel,
    timeLabel = timeLabel,
    isAuthoredByCurrentStaff = isAuthoredByCurrentStaff,
    detailPlaceholderMessage = "",
)

internal fun OperationMessage.toThreadMessageUiModel(
    currentStaffId: String,
    staffById: Map<String, OperationStaff>,
): ThreadMessageUiModel {
    val chatMessage = toUiMessage(currentStaffId, staffById)
    return ThreadMessageUiModel(
        id = chatMessage.id,
        senderName = chatMessage.senderName,
        body = chatMessage.body,
        timeLabel = chatMessage.timeLabel,
        isCurrentUser = chatMessage.isFromCurrentUser,
        isSystemEvent = chatMessage.isSystemEvent,
        reportId = reportId.takeIf { messageType == OperationMessageType.REPORT },
    )
}

internal fun Map<String, ContactThreadDetailUiModel>.withResolvedReportMessages(
    reports: List<RelatedReportUiModel>,
): Map<String, ContactThreadDetailUiModel> {
    val reportsById = reports.associateBy { it.reportId }
    return mapValues { (_, detail) ->
        detail.copy(
            messages = detail.messages.map { message ->
                message.withResolvedReportReference(reportsById[message.reportId])
            }
        )
    }
}

internal fun ThreadMessageUiModel.withResolvedReportReference(
    report: RelatedReportUiModel?,
): ThreadMessageUiModel {
    if (report == null) {
        return copy(
            reportTitle = null,
            reportSummary = null,
            reportPriorityLabel = null,
            reportAuthorName = null,
            reportTargetLabel = null,
            reportTimeLabel = null,
            reportIsAuthoredByCurrentStaff = false,
        )
    }
    return copy(
        reportId = report.reportId,
        reportTitle = report.title,
        reportSummary = report.summary,
        reportPriorityLabel = report.priorityLabel,
        reportAuthorName = report.authorName,
        reportTargetLabel = report.targetLabel,
        reportTimeLabel = report.timeLabel,
        reportIsAuthoredByCurrentStaff = report.isAuthoredByCurrentStaff,
    )
}

internal fun InstructionsTabUiState.withInstructions(
    instructions: List<InstructionSummaryUiModel>,
    featuredInstructionId: String?,
): InstructionsTabUiState {
    val featured = instructions.firstOrNull { it.id == featuredInstructionId } ?: instructions.firstOrNull()
    val featuredId = featured?.id
    return copy(
        instructions = instructions,
        featuredInstruction = featured,
        otherInstructions = instructions.filterNot { it.id == featuredId },
    )
}

internal fun InstructionsTabUiState.withSelection(
    selectedInstruction: InstructionDetailUiModel?,
    isShowingThread: Boolean,
): InstructionsTabUiState = copy(
    selectedInstruction = selectedInstruction,
    isShowingThread = isShowingThread,
)

internal fun mergeLocalContactThreads(
    baseThreads: List<ContactThreadSummaryUiModel>,
    localThreads: Map<String, ContactThreadDetailUiModel>,
): List<ContactThreadSummaryUiModel> {
    val baseOrder = baseThreads.mapIndexed { index, summary -> summary.id to index }.toMap()
    val merged = baseThreads.associateBy { it.id }.toMutableMap()
    localThreads.values.forEach { detail ->
        if (detail.id !in merged) {
            merged[detail.id] = ContactThreadSummaryUiModel(
                id = detail.id,
                title = detail.title,
                target = detail.target,
                lastMessagePreview = detail.messages.lastOrNull()?.body.orEmpty(),
                unreadCount = 0,
                isFormerAssignment = detail.isFormerAssignment,
            )
        }
    }
    return merged.values.sortedWith(
        compareBy<ContactThreadSummaryUiModel> { summary ->
            baseOrder[summary.id] ?: Int.MAX_VALUE
        }.thenBy { it.id }
    )
}

internal fun mergeResolvedContactDetails(
    remoteDetails: Map<String, ContactThreadDetailUiModel>,
    localDetails: Map<String, ContactThreadDetailUiModel>,
): Map<String, ContactThreadDetailUiModel> = buildMap {
    putAll(localDetails)
    putAll(remoteDetails)
}

internal fun AppShellHomeOverview.toFallbackInstructionSummary(): InstructionSummaryUiModel? {
    if (currentInstruction.isBlank()) {
        return null
    }
    return InstructionSummaryUiModel(
        id = currentInstructionId ?: "home-overview-instruction",
        title = currentInstructionTitle ?: "あなたへの指示",
        targetName = currentInstructionTargetName ?: "",
        priorityLabel = currentInstructionPriorityLabel ?: "",
        statusLabel = currentInstructionStatusLabel ?: "",
        preview = currentInstruction,
        locationLabel = currentInstructionLocationLabel,
        attachmentSummary = currentInstructionAttachmentSummary,
        unreadCount = currentInstructionUnreadCount,
    )
}

internal fun AppShellHomeOverview.toFallbackInstructionDetail(
    summary: InstructionSummaryUiModel,
): InstructionDetailUiModel = InstructionDetailUiModel(
    id = summary.id,
    threadId = null,
    title = summary.title,
    body = summary.preview,
    target = ContactTargetUiModel(
        id = summary.id,
        type = ContactTargetType.HEADQUARTERS,
        displayName = summary.targetName.ifBlank { "全スタッフ" },
    ),
    priorityLabel = summary.priorityLabel,
    statusLabel = summary.statusLabel,
    locationLabel = summary.locationLabel,
    attachmentSummary = summary.attachmentSummary,
    thread = emptyList(),
)

internal fun buildRelatedReportContactThread(
    report: RelatedReportUiModel,
): ContactThreadDetailUiModel = buildRelatedReportContactThread(
    reportId = report.reportId,
    threadId = report.threadId,
    title = report.title,
    summary = report.summary,
    priorityLabel = report.priorityLabel,
    authorName = report.authorName,
    targetLabel = report.targetLabel,
    timeLabel = report.timeLabel,
    isAuthoredByCurrentStaff = report.isAuthoredByCurrentStaff,
)

internal fun buildRelatedReportContactThread(
    report: ReportDetailUiModel,
): ContactThreadDetailUiModel = buildRelatedReportContactThread(
    reportId = report.reportId,
    threadId = report.threadId,
    title = report.title,
    summary = report.summary,
    priorityLabel = report.priorityLabel,
    authorName = report.authorName,
    targetLabel = report.targetLabel,
    timeLabel = report.timeLabel,
    isAuthoredByCurrentStaff = report.isAuthoredByCurrentStaff,
)

private fun buildRelatedReportContactThread(
    reportId: String,
    threadId: String,
    title: String,
    summary: String,
    priorityLabel: String,
    authorName: String,
    targetLabel: String,
    timeLabel: String?,
    isAuthoredByCurrentStaff: Boolean,
): ContactThreadDetailUiModel = ContactThreadDetailUiModel(
    id = threadId,
    title = title,
    target = ContactTargetUiModel(
        id = threadId,
        type = ContactTargetType.HEADQUARTERS,
        displayName = targetLabel,
    ),
    messages = listOf(
        ThreadMessageUiModel(
            id = "$reportId-summary",
            senderName = authorName,
            body = summary,
            timeLabel = timeLabel,
            isCurrentUser = isAuthoredByCurrentStaff,
            reportId = reportId,
            reportTitle = title,
            reportSummary = summary,
            reportPriorityLabel = priorityLabel,
            reportAuthorName = authorName,
            reportTargetLabel = targetLabel,
            reportTimeLabel = timeLabel,
            reportIsAuthoredByCurrentStaff = isAuthoredByCurrentStaff,
        )
    ),
)
