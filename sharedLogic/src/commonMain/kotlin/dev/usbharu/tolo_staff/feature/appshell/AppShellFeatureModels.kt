package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.feature.guestannouncement.GuestAnnouncement
import dev.usbharu.tolo_staff.streaming.MAX_STAFF_MESSAGE_CODE_POINTS
import dev.usbharu.tolo_staff.streaming.unicodeCodePointCount

enum class ContactTargetType {
    PLACE,
    ROLE,
    HEADQUARTERS,
    USER
}

enum class ReportFlowStep {
    TYPE_SELECTION,
    DRAFT_INPUT
}

data class ContactTargetUiModel(
    val id: String,
    val type: ContactTargetType,
    val displayName: String,
    val subtitle: String? = null,
)

data class CurrentStaffUiModel(
    val staffId: String,
    val displayName: String,
    val roleLabel: String? = null,
)

data class ThreadMessageUiModel(
    val id: String,
    val senderName: String,
    val senderRoleLabel: String? = null,
    val body: String,
    val timeLabel: String? = null,
    val isCurrentUser: Boolean = false,
    val isSystemEvent: Boolean = false,
    val reportId: String? = null,
    val reportTitle: String? = null,
    val reportSummary: String? = null,
    val reportPriorityLabel: String? = null,
    val reportAuthorName: String? = null,
    val reportTargetLabel: String? = null,
    val reportTimeLabel: String? = null,
    val reportIsAuthoredByCurrentStaff: Boolean = false,
)

data class InstructionSummaryUiModel(
    val id: String,
    val title: String,
    val targetName: String,
    val priorityLabel: String,
    val statusLabel: String,
    val preview: String,
    val locationLabel: String? = null,
    val attachmentSummary: String? = null,
    val unreadCount: Int = 0,
)

data class InstructionDetailUiModel(
    val id: String,
    val threadId: String? = null,
    val title: String,
    val body: String,
    val target: ContactTargetUiModel,
    val priorityLabel: String,
    val statusLabel: String,
    val locationLabel: String? = null,
    val attachmentSummary: String? = null,
    val thread: List<ThreadMessageUiModel> = emptyList(),
)

data class InstructionsTabUiState(
    val instructions: List<InstructionSummaryUiModel> = emptyList(),
    val featuredInstruction: InstructionSummaryUiModel? = null,
    val otherInstructions: List<InstructionSummaryUiModel> = emptyList(),
    val selectedInstruction: InstructionDetailUiModel? = null,
    val isShowingThread: Boolean = false,
)

data class ReportTypeUiModel(
    val id: String,
    val title: String,
    val detailText: String,
)

data class ReportDraftUiModel(
    val selectedTypeId: String? = null,
    val templateText: String = "",
    val comment: String = "",
    val urgencyLabel: String = "通常",
)

data class RelatedReportUiModel(
    val reportId: String,
    val threadId: String,
    val title: String,
    val summary: String,
    val priorityLabel: String,
    val authorStaffId: String,
    val authorName: String,
    val targetLabel: String,
    val timeLabel: String? = null,
    val isAuthoredByCurrentStaff: Boolean = false,
)

data class ReportDetailUiModel(
    val reportId: String,
    val threadId: String,
    val title: String,
    val summary: String,
    val priorityLabel: String,
    val authorName: String,
    val targetLabel: String,
    val timeLabel: String? = null,
    val isAuthoredByCurrentStaff: Boolean = false,
    val detailPlaceholderMessage: String,
)

data class ReportsTabUiState(
    val reportTypes: List<ReportTypeUiModel> = emptyList(),
    val draft: ReportDraftUiModel = ReportDraftUiModel(),
    val step: ReportFlowStep = ReportFlowStep.TYPE_SELECTION,
    val relatedReports: List<RelatedReportUiModel> = emptyList(),
    val selectedReport: ReportDetailUiModel? = null,
    val isLoadingRelatedReports: Boolean = false,
    val reportsErrorMessage: String? = null,
    val isSubmittingReport: Boolean = false,
    val reportSubmitErrorMessage: String? = null,
)

data class ContactThreadSummaryUiModel(
    val id: String,
    val title: String,
    val target: ContactTargetUiModel,
    val lastMessagePreview: String,
    val unreadCount: Int = 0,
    val isFormerAssignment: Boolean = false,
)

data class ContactThreadDetailUiModel(
    val id: String,
    val title: String,
    val target: ContactTargetUiModel,
    val messages: List<ThreadMessageUiModel> = emptyList(),
    val draftMessage: String = "",
    val canReply: Boolean = true,
    val isFormerAssignment: Boolean = false,
)

data class FormerAssignmentUiModel(
    val id: String,
    val name: String,
    val summary: String,
    val canReply: Boolean = true,
)

data class ContactsTabUiState(
    val threads: List<ContactThreadSummaryUiModel> = emptyList(),
    val selectedThread: ContactThreadDetailUiModel? = null,
    val availableTargets: List<ContactTargetUiModel> = emptyList(),
    val selectedTargetType: ContactTargetType? = null,
    val isChoosingTargetType: Boolean = false,
    val formerAssignments: List<FormerAssignmentUiModel> = emptyList(),
)

data class GuestAnnouncementsUiState(
    val isOpen: Boolean = false,
    val announcements: List<GuestAnnouncement> = emptyList(),
    val isLoading: Boolean = false,
    val loadErrorMessage: String? = null,
    val draft: String = "",
    val isSending: Boolean = false,
    val sendErrorMessage: String? = null,
    val revokingId: String? = null,
    val revokeErrorMessage: String? = null,
) {
    val draftLength: Int = draft.trim().unicodeCodePointCount()
    val maxDraftLength: Int = MAX_STAFF_MESSAGE_CODE_POINTS
    val canSend: Boolean = !isSending && draftLength in 1..maxDraftLength
}
