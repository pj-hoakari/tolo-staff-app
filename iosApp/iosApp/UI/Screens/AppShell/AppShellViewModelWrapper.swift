import Combine
import Foundation
import SharedLogic

@MainActor
final class AppShellViewModelWrapper: ObservableObject {
    @Published var state: AppShellUiState

    private let viewModel: AppShellViewModel
    private var stateTask: Task<Void, Never>?

    init(viewModel: AppShellViewModel = KoinHelper().getAppShellViewModel()) {
        self.viewModel = viewModel
        self.state = viewModel.uiState.value ?? Self.makeFallbackState()

        self.stateTask = Task { @MainActor [weak self] in
            for await next in viewModel.uiState {
                guard !Task.isCancelled else { return }
                guard let self, let next else { continue }
                self.state = next
            }
        }
    }

    func onTabSelected(_ tab: AppTab) {
        viewModel.onTabSelected(tab: tab)
    }

    func onHomeInstructionSelected() {
        viewModel.onHomeInstructionSelected()
    }

    func onPlacementChangeConfirmed() {
        viewModel.onPlacementChangeConfirmed()
    }

    func onPlacementArrivalConfirmed() {
        viewModel.onPlacementArrivalConfirmed()
    }

    func onPlacementReportSelected() {
        viewModel.onPlacementReportSelected()
    }

    func onInstructionSelected(_ instructionId: String) {
        viewModel.onInstructionSelected(instructionId: instructionId)
    }

    func onInstructionThreadOpened() {
        viewModel.onInstructionThreadOpened()
    }

    func onInstructionDetailClosed() {
        viewModel.onInstructionDetailClosed()
    }

    func onReportTypeSelected(_ typeId: String) {
        viewModel.onReportTypeSelected(typeId: typeId)
    }

    func onReportSelected(_ reportId: String) {
        viewModel.onReportSelected(reportId: reportId)
    }

    func onReportDetailClosed() {
        viewModel.onReportDetailClosed()
    }

    func onReportThreadOpened() {
        viewModel.onReportThreadOpened()
    }

    func onReportCommentChanged(_ comment: String) {
        viewModel.onReportCommentChanged(comment: comment)
    }

    func onReportUrgencySelected(_ label: String) {
        viewModel.onReportUrgencySelected(label: label)
    }

    func onReportSubmitted() {
        viewModel.onReportSubmitted()
    }

    func onReportBack() {
        viewModel.onReportBack()
    }

    func onContactThreadSelected(_ threadId: String) {
        viewModel.onContactThreadSelected(threadId: threadId)
    }

    func onContactReportMessageSelected(_ reportId: String) {
        viewModel.onContactReportMessageSelected(reportId: reportId)
    }

    func onContactBackToList() {
        viewModel.onContactBackToList()
    }

    func onContactNewThreadStarted() {
        viewModel.onContactNewThreadStarted()
    }

    func onContactTargetTypeSelected(_ targetType: ContactTargetType) {
        viewModel.onContactTargetTypeSelected(type: targetType)
    }

    func onContactDraftChanged(_ text: String) {
        viewModel.onContactDraftChanged(text: text)
    }

    func onContactSendClicked() {
        viewModel.onContactSendClicked()
    }

    func onGuestAnnouncementsOpened() {
        viewModel.onGuestAnnouncementsOpened()
    }

    func onGuestAnnouncementDraftChanged(_ text: String) {
        viewModel.onGuestAnnouncementDraftChanged(text: text)
    }

    func onGuestAnnouncementSendClicked() {
        viewModel.onGuestAnnouncementSendClicked()
    }

    func onGuestAnnouncementRevokeConfirmed(_ announcementId: String) {
        viewModel.onGuestAnnouncementRevokeConfirmed(announcementId: announcementId)
    }

    deinit {
        stateTask?.cancel()
        viewModel.clear()
    }

    private static func makeFallbackState() -> AppShellUiState {
        AppShellUiState(
            homeOverview: AppShellHomeOverview(
                eventName: "",
                eventTime: "",
                placementName: "",
                placementDetail: "",
                currentInstruction: "",
                currentInstructionTitle: nil,
                currentInstructionTargetName: nil,
                currentInstructionPriorityLabel: nil,
                currentInstructionStatusLabel: nil,
                currentInstructionLocationLabel: nil,
                currentInstructionAttachmentSummary: nil,
                currentInstructionUnreadCount: 0,
                mapState: AppShellMapState(
                    venueName: "",
                    latitude: 0,
                    longitude: 0,
                    latitudeDelta: 0,
                    longitudeDelta: 0
                ),
                currentInstructionId: nil,
                relatedContacts: [],
                placementStatus: PlacementStatusUiModel(
                    assignId: nil,
                    placementName: "",
                    phase: .active,
                    headline: "現在の配置",
                    buttonLabel: nil,
                    showsActionButton: false
                )
            ),
            currentPlacementName: "",
            currentStaff: CurrentStaffUiModel(
                staffId: "",
                displayName: "",
                roleLabel: nil
            ),
            availableStaff: [],
            selectedTab: .home,
            instructionsTab: InstructionsTabUiState(
                instructions: [],
                featuredInstruction: nil,
                otherInstructions: [],
                selectedInstruction: nil,
                isShowingThread: false
            ),
            reportsTab: ReportsTabUiState(
                reportTypes: [],
                draft: ReportDraftUiModel(
                    selectedTypeId: nil,
                    templateText: "",
                    comment: "",
                    urgencyLabel: "通常"
                ),
                step: .typeSelection,
                relatedReports: [],
                selectedReport: nil,
                isLoadingRelatedReports: false,
                reportsErrorMessage: nil,
                isSubmittingReport: false,
                reportSubmitErrorMessage: nil
            ),
            contactsTab: ContactsTabUiState(
                threads: [],
                selectedThread: nil,
                availableTargets: [],
                selectedTargetType: nil,
                isChoosingTargetType: false,
                formerAssignments: []
            ),
            guestAnnouncements: GuestAnnouncementsUiState(
                isOpen: false,
                announcements: [],
                isLoading: false,
                loadErrorMessage: nil,
                draft: "",
                isSending: false,
                sendErrorMessage: nil,
                revokingId: nil,
                revokeErrorMessage: nil
            ),
            isLoading: true,
            errorMessage: nil
        )
    }
}
