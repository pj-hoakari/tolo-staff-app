#if DEBUG
import Foundation
import SwiftUI
import SharedLogic

/// Deterministic fixture used only when the app is launched with `--uitesting`.
/// It mirrors the data used by `SampleViewTests` and the navigation scenarios in
/// `SampleScenarioTests`, without connecting to Firebase or the Koin backend.
struct UITestAppShellView: View {
    @State private var state: AppShellUiState = UITestFixture.makeState(selectedTab: .home)
    @State private var gateStarted = false
    @State private var isWaitingForRecording: Bool

    init() {
        let syncPath = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first?
            .appendingPathComponent("recording-sync").path
        let hasSyncRequest = syncPath.map { FileManager.default.fileExists(atPath: $0) } ?? false
        _isWaitingForRecording = State(initialValue: hasSyncRequest)
    }

    var body: some View {
        ZStack {
            content
            if !isWaitingForRecording {
                Text("recording-ready")
                    .font(.system(size: 1))
                    .foregroundStyle(.clear)
                    .frame(width: 1, height: 1)
                    .accessibilityIdentifier("recording_ready_indicator")
                    .allowsHitTesting(false)
            }
        }
        .onAppear {
            startRecordingGateIfNeeded()
        }
    }

    private var content: some View {
        AppShellContentView(
            state: state,
            onTabSelected: { tab in
                state = UITestFixture.makeState(
                    selectedTab: tab,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: state.contactsTab
                )
            },
            onHomeInstructionSelected: {
                state = UITestFixture.makeState(
                    selectedTab: .instructions,
                    instructionsTab: UITestFixture.makeInstructionsTab(
                        selectedInstruction: UITestFixture.instructionDetail
                    ),
                    reportsTab: state.reportsTab,
                    contactsTab: state.contactsTab
                )
            },
            onInstructionSelected: { instructionId in
                state = UITestFixture.makeState(
                    selectedTab: .instructions,
                    instructionsTab: UITestFixture.makeInstructionsTab(
                        selectedInstruction: UITestFixture.instructionDetail(for: instructionId)
                    ),
                    reportsTab: state.reportsTab,
                    contactsTab: state.contactsTab
                )
            },
            onInstructionThreadOpened: {
                state = UITestFixture.makeState(
                    selectedTab: .contacts,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: UITestFixture.makeContactsTab(
                        selectedThread: UITestFixture.contactThreadDetail
                    )
                )
            },
            onInstructionDetailClosed: {
                state = UITestFixture.makeState(
                    selectedTab: state.selectedTab,
                    instructionsTab: UITestFixture.makeInstructionsTab(selectedInstruction: nil),
                    reportsTab: state.reportsTab,
                    contactsTab: state.contactsTab
                )
            },
            onReportTypeSelected: { typeId in
                let detailText = state.reportsTab.reportTypes.first { $0.id == typeId }?.detailText ?? ""
                state = UITestFixture.makeState(
                    selectedTab: .reports,
                    instructionsTab: state.instructionsTab,
                    reportsTab: UITestFixture.makeReportsTab(
                        step: .draftInput,
                        draft: UITestFixture.makeDraft(
                            selectedTypeId: typeId,
                            templateText: detailText
                        )
                    ),
                    contactsTab: state.contactsTab
                )
            },
            onReportSelected: { _ in
                state = UITestFixture.makeState(
                    selectedTab: .reports,
                    instructionsTab: state.instructionsTab,
                    reportsTab: UITestFixture.makeReportsTab(
                        selectedReport: UITestFixture.reportDetail
                    ),
                    contactsTab: state.contactsTab
                )
            },
            onReportDetailClosed: {
                state = UITestFixture.makeState(
                    selectedTab: state.selectedTab,
                    instructionsTab: state.instructionsTab,
                    reportsTab: UITestFixture.makeReportsTab(
                        step: state.reportsTab.step,
                        draft: state.reportsTab.draft,
                        selectedReport: nil
                    ),
                    contactsTab: state.contactsTab
                )
            },
            onReportThreadOpened: {
                state = UITestFixture.makeState(
                    selectedTab: .contacts,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: UITestFixture.makeContactsTab(
                        selectedThread: UITestFixture.reportThreadDetail
                    )
                )
            },
            onReportCommentChanged: { comment in
                self.updateDraft(comment: comment)
            },
            onReportUrgencySelected: { label in
                self.updateDraft(urgencyLabel: label)
            },
            onReportSubmitted: {
                state = UITestFixture.makeState(
                    selectedTab: .contacts,
                    instructionsTab: state.instructionsTab,
                    reportsTab: UITestFixture.makeReportsTab(
                        step: .typeSelection,
                        draft: UITestFixture.makeDraft()
                    ),
                    contactsTab: UITestFixture.makeContactsTab(
                        selectedThread: UITestFixture.submittedReportThreadDetail
                    )
                )
            },
            onReportBack: {
                state = UITestFixture.makeState(
                    selectedTab: state.selectedTab,
                    instructionsTab: state.instructionsTab,
                    reportsTab: UITestFixture.makeReportsTab(
                        step: .typeSelection,
                        draft: state.reportsTab.draft,
                        selectedReport: state.reportsTab.selectedReport
                    ),
                    contactsTab: state.contactsTab
                )
            },
            onContactThreadSelected: { threadId in
                let thread: ContactThreadDetailUiModel
                if threadId == UITestFixture.reportThreadDetail.id {
                    thread = UITestFixture.reportThreadDetail
                } else {
                    thread = UITestFixture.contactThreadDetail
                }
                state = UITestFixture.makeState(
                    selectedTab: .contacts,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: UITestFixture.makeContactsTab(selectedThread: thread)
                )
            },
            onContactReportMessageSelected: { _ in
                state = UITestFixture.makeState(
                    selectedTab: .reports,
                    instructionsTab: state.instructionsTab,
                    reportsTab: UITestFixture.makeReportsTab(
                        selectedReport: UITestFixture.reportDetail
                    ),
                    contactsTab: state.contactsTab
                )
            },
            onContactBackToList: {
                state = UITestFixture.makeState(
                    selectedTab: .contacts,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: UITestFixture.makeContactsTab()
                )
            },
            onContactNewThreadStarted: {
                let contactsTab = state.contactsTab
                if contactsTab.availableTargets.isEmpty {
                    state = UITestFixture.makeState(
                        selectedTab: .contacts,
                        instructionsTab: state.instructionsTab,
                        reportsTab: state.reportsTab,
                        contactsTab: UITestFixture.makeContactsTab(
                            selectedThread: UITestFixture.contactThreadDetail
                        )
                    )
                } else {
                    state = UITestFixture.makeState(
                        selectedTab: .contacts,
                        instructionsTab: state.instructionsTab,
                        reportsTab: state.reportsTab,
                        contactsTab: UITestFixture.makeContactsTab(
                            selectedThread: contactsTab.selectedThread,
                            isChoosingTargetType: true
                        )
                    )
                }
            },
            onContactTargetTypeSelected: { targetType in
                state = UITestFixture.makeState(
                    selectedTab: .contacts,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: UITestFixture.makeContactsTab(
                        selectedThread: state.contactsTab.selectedThread,
                        selectedTargetType: targetType,
                        isChoosingTargetType: state.contactsTab.isChoosingTargetType
                    )
                )
            },
            onContactDraftChanged: { text in
                guard let thread = state.contactsTab.selectedThread else { return }
                let updated = UITestFixture.makeContactThreadDetail(
                    from: thread,
                    draftMessage: text
                )
                state = UITestFixture.makeState(
                    selectedTab: state.selectedTab,
                    instructionsTab: state.instructionsTab,
                    reportsTab: state.reportsTab,
                    contactsTab: UITestFixture.makeContactsTab(
                        selectedThread: updated,
                        selectedTargetType: state.contactsTab.selectedTargetType,
                        isChoosingTargetType: state.contactsTab.isChoosingTargetType
                    )
                )
            },
            onGuestAnnouncementsOpened: {
                updateGuestAnnouncements()
            },
            onGuestAnnouncementDraftChanged: { text in
                updateGuestAnnouncements(draft: text)
            },
            onGuestAnnouncementSendClicked: {
                let sent = GuestAnnouncement(
                    id: "guest-announcement-sent",
                    body: state.guestAnnouncements.draft,
                    sentAtLabel: "2026-06-19T09:30:00Z"
                )
                updateGuestAnnouncements(
                    announcements: [sent] + state.guestAnnouncements.announcements,
                    draft: ""
                )
            },
            onGuestAnnouncementRevokeConfirmed: { announcementId in
                updateGuestAnnouncements(
                    announcements: state.guestAnnouncements.announcements.filter { $0.id != announcementId }
                )
            }
        )
    }

    private func updateGuestAnnouncements(
        announcements: [GuestAnnouncement]? = nil,
        draft: String? = nil
    ) {
        state = UITestFixture.makeState(
            selectedTab: .contacts,
            instructionsTab: state.instructionsTab,
            reportsTab: state.reportsTab,
            contactsTab: state.contactsTab,
            guestAnnouncements: UITestFixture.makeGuestAnnouncements(
                isOpen: true,
                announcements: announcements ?? state.guestAnnouncements.announcements,
                draft: draft ?? state.guestAnnouncements.draft
            )
        )
    }

    private func startRecordingGateIfNeeded() {
        guard !gateStarted else { return }
        gateStarted = true
        guard let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return
        }
        let syncFile = documents.appendingPathComponent("recording-sync")
        guard FileManager.default.fileExists(atPath: syncFile.path) else {
            return
        }
        try? FileManager.default.removeItem(at: syncFile)
        let launchedFile = documents.appendingPathComponent("recording-launched")
        let startedFile = documents.appendingPathComponent("recording-started")
        try? Data().write(to: launchedFile)
        isWaitingForRecording = true
        Task {
            for _ in 0..<600 {
                if FileManager.default.fileExists(atPath: startedFile.path) {
                    break
                }
                try? await Task.sleep(nanoseconds: 100_000_000)
            }
            await MainActor.run {
                isWaitingForRecording = false
            }
        }
    }

    private func updateDraft(
        comment: String? = nil,
        urgencyLabel: String? = nil
    ) {
        let current = state.reportsTab.draft
        let updated = ReportDraftUiModel(
            selectedTypeId: current.selectedTypeId,
            templateText: current.templateText,
            comment: comment ?? current.comment,
            urgencyLabel: urgencyLabel ?? current.urgencyLabel
        )
        state = UITestFixture.makeState(
            selectedTab: state.selectedTab,
            instructionsTab: state.instructionsTab,
            reportsTab: UITestFixture.makeReportsTab(
                step: state.reportsTab.step,
                draft: updated,
                selectedReport: state.reportsTab.selectedReport
            ),
            contactsTab: state.contactsTab
        )
    }
}

private enum UITestFixture {
    static let currentStaff = CurrentStaffUiModel(
        staffId: "tanaka",
        displayName: "田中",
        roleLabel: "導線担当"
    )

    static let featuredInstruction = InstructionSummaryUiModel(
        id: "instruction-1",
        title: "南口の導線を整理",
        targetName: "南口",
        priorityLabel: "高",
        statusLabel: "対応中",
        preview: "開場前に列整理を開始してください",
        locationLabel: nil,
        attachmentSummary: nil,
        unreadCount: 1
    )

    static let otherInstruction = InstructionSummaryUiModel(
        id: "instruction-2",
        title: "備品確認",
        targetName: "本部",
        priorityLabel: "",
        statusLabel: "対応中",
        preview: "予備バッテリーの残数を共有",
        locationLabel: nil,
        attachmentSummary: nil,
        unreadCount: 0
    )

    static let instructionDetail = InstructionDetailUiModel(
        id: otherInstruction.id,
        threadId: "instruction-thread-2",
        title: otherInstruction.title,
        body: "予備バッテリーの残数を確認して本部へ共有してください",
        target: ContactTargetUiModel(
            id: "hq",
            type: .headquarters,
            displayName: "本部",
            subtitle: nil
        ),
        priorityLabel: "",
        statusLabel: "対応中",
        locationLabel: nil,
        attachmentSummary: nil,
        thread: []
    )

    static let reportTypes = [
        ReportTypeUiModel(
            id: "report-1",
            title: "巡回報告",
            detailText: "一定時間ごとの現場報告"
        )
    ]

    static let reportPlaces = [
        ContactTargetUiModel(
            id: "place-1",
            type: .place,
            displayName: "南口",
            subtitle: "入場導線"
        )
    ]

    static let availableTargets = reportPlaces + [
        ContactTargetUiModel(
            id: "user-1",
            type: .user,
            displayName: "佐藤",
            subtitle: "本部"
        )
    ]

    static let relatedReport = RelatedReportUiModel(
        reportId: "report-1",
        threadId: "report-thread-1",
        title: "巡回報告",
        summary: "南口の入場列は安定しています",
        priorityLabel: "通常",
        authorStaffId: "tanaka",
        authorName: "田中",
        targetLabel: "南口",
        timeLabel: "2026-06-19T09:00:00Z",
        isAuthoredByCurrentStaff: true
    )

    static let reportDetail = ReportDetailUiModel(
        reportId: relatedReport.reportId,
        threadId: relatedReport.threadId,
        title: relatedReport.title,
        summary: relatedReport.summary,
        priorityLabel: relatedReport.priorityLabel,
        authorName: relatedReport.authorName,
        targetLabel: relatedReport.targetLabel,
        timeLabel: relatedReport.timeLabel,
        isAuthoredByCurrentStaff: true,
        detailPlaceholderMessage: ""
    )

    static let contactThreadDetail = ContactThreadDetailUiModel(
        id: "thread-1",
        title: "本部連絡",
        target: ContactTargetUiModel(
            id: "target-1",
            type: .headquarters,
            displayName: "本部",
            subtitle: nil
        ),
        messages: [
            ThreadMessageUiModel(
                id: "message-1",
                senderName: "本部",
                senderRoleLabel: nil,
                body: "状況を共有してください",
                timeLabel: "10:30",
                isCurrentUser: false,
                isSystemEvent: false,
                reportId: nil,
                reportTitle: nil,
                reportSummary: nil,
                reportPriorityLabel: nil,
                reportAuthorName: nil,
                reportTargetLabel: nil,
                reportTimeLabel: nil,
                reportIsAuthoredByCurrentStaff: false
            )
        ],
        draftMessage: "",
        canReply: true,
        isFormerAssignment: false
    )

    static let reportThreadDetail = ContactThreadDetailUiModel(
        id: relatedReport.threadId,
        title: relatedReport.title,
        target: ContactTargetUiModel(
            id: relatedReport.threadId,
            type: .headquarters,
            displayName: relatedReport.targetLabel,
            subtitle: nil
        ),
        messages: [
            ThreadMessageUiModel(
                id: "report-message-1",
                senderName: relatedReport.authorName,
                senderRoleLabel: nil,
                body: relatedReport.summary,
                timeLabel: relatedReport.timeLabel,
                isCurrentUser: true,
                isSystemEvent: false,
                reportId: relatedReport.reportId,
                reportTitle: relatedReport.title,
                reportSummary: relatedReport.summary,
                reportPriorityLabel: relatedReport.priorityLabel,
                reportAuthorName: relatedReport.authorName,
                reportTargetLabel: relatedReport.targetLabel,
                reportTimeLabel: relatedReport.timeLabel,
                reportIsAuthoredByCurrentStaff: true
            )
        ],
        draftMessage: "",
        canReply: true,
        isFormerAssignment: false
    )

    static let submittedReportThreadDetail = ContactThreadDetailUiModel(
        id: "report-report-1-place-1",
        title: "巡回報告 / 南口",
        target: ContactTargetUiModel(
            id: "place-1",
            type: .place,
            displayName: "南口",
            subtitle: "本部"
        ),
        messages: [
            ThreadMessageUiModel(
                id: "report-message-submitted",
                senderName: "田中",
                senderRoleLabel: nil,
                body: "巡回報告 [通常]",
                timeLabel: nil,
                isCurrentUser: true,
                isSystemEvent: false,
                reportId: "report-report-1-place-1",
                reportTitle: "巡回報告",
                reportSummary: "巡回報告 [通常]",
                reportPriorityLabel: "通常",
                reportAuthorName: "田中",
                reportTargetLabel: "南口",
                reportTimeLabel: nil,
                reportIsAuthoredByCurrentStaff: true
            )
        ],
        draftMessage: "",
        canReply: true,
        isFormerAssignment: false
    )

    static let contactThreadSummary = ContactThreadSummaryUiModel(
        id: contactThreadDetail.id,
        title: contactThreadDetail.title,
        target: contactThreadDetail.target,
        lastMessagePreview: "状況を共有してください",
        unreadCount: 1,
        isFormerAssignment: false
    )

    static let homeOverview = AppShellHomeOverview(
        eventName: "夏祭り",
        eventTime: "10:00 - 18:00",
        placementName: "南口",
        placementDetail: "導線整理担当",
        currentInstruction: featuredInstruction.preview,
        currentInstructionTitle: featuredInstruction.title,
        currentInstructionTargetName: featuredInstruction.targetName,
        currentInstructionPriorityLabel: featuredInstruction.priorityLabel,
        currentInstructionStatusLabel: featuredInstruction.statusLabel,
        currentInstructionLocationLabel: nil,
        currentInstructionAttachmentSummary: nil,
        currentInstructionUnreadCount: 1,
        mapState: AppShellMapState(
            venueName: "会場 南口",
            latitude: 35.0,
            longitude: 139.0,
            latitudeDelta: 0.01,
            longitudeDelta: 0.01
        ),
        currentInstructionId: featuredInstruction.id,
        relatedContacts: [contactThreadSummary],
        placementStatus: PlacementStatusUiModel(
            assignId: "assign-1",
            placementName: "南口",
            phase: .active,
            headline: "現在の配置",
            buttonLabel: nil,
            showsActionButton: false
        )
    )

    static func instructionDetail(for instructionId: String) -> InstructionDetailUiModel {
        if instructionId == featuredInstruction.id {
            return InstructionDetailUiModel(
                id: featuredInstruction.id,
                threadId: "instruction-thread-1",
                title: featuredInstruction.title,
                body: featuredInstruction.preview,
                target: ContactTargetUiModel(
                    id: "place-1",
                    type: .place,
                    displayName: featuredInstruction.targetName,
                    subtitle: nil
                ),
                priorityLabel: featuredInstruction.priorityLabel,
                statusLabel: featuredInstruction.statusLabel,
                locationLabel: nil,
                attachmentSummary: nil,
                thread: []
            )
        }
        return instructionDetail
    }

    static func makeInstructionsTab(
        selectedInstruction: InstructionDetailUiModel?
    ) -> InstructionsTabUiState {
        InstructionsTabUiState(
            instructions: [featuredInstruction, otherInstruction],
            featuredInstruction: featuredInstruction,
            otherInstructions: [otherInstruction],
            selectedInstruction: selectedInstruction,
            isShowingThread: false
        )
    }

    static func makeDraft(
        selectedTypeId: String? = nil,
        templateText: String = "",
        comment: String = "",
        urgencyLabel: String = "通常"
    ) -> ReportDraftUiModel {
        ReportDraftUiModel(
            selectedTypeId: selectedTypeId,
            templateText: templateText,
            comment: comment,
            urgencyLabel: urgencyLabel
        )
    }

    static func makeReportsTab(
        step: ReportFlowStep = .typeSelection,
        draft: ReportDraftUiModel = makeDraft(),
        selectedReport: ReportDetailUiModel? = nil
    ) -> ReportsTabUiState {
        ReportsTabUiState(
            reportTypes: reportTypes,
            draft: draft,
            step: step,
            relatedReports: [relatedReport],
            selectedReport: selectedReport,
            isLoadingRelatedReports: false,
            reportsErrorMessage: nil,
            isSubmittingReport: false,
            reportSubmitErrorMessage: nil
        )
    }

    static func makeContactsTab(
        selectedThread: ContactThreadDetailUiModel? = nil,
        selectedTargetType: ContactTargetType? = nil,
        isChoosingTargetType: Bool = false
    ) -> ContactsTabUiState {
        ContactsTabUiState(
            threads: [contactThreadSummary],
            selectedThread: selectedThread,
            availableTargets: availableTargets,
            selectedTargetType: selectedTargetType,
            isChoosingTargetType: isChoosingTargetType,
            formerAssignments: []
        )
    }

    static func makeContactThreadDetail(
        from thread: ContactThreadDetailUiModel,
        draftMessage: String
    ) -> ContactThreadDetailUiModel {
        ContactThreadDetailUiModel(
            id: thread.id,
            title: thread.title,
            target: thread.target,
            messages: thread.messages,
            draftMessage: draftMessage,
            canReply: thread.canReply,
            isFormerAssignment: thread.isFormerAssignment
        )
    }

    static func makeGuestAnnouncements(
        isOpen: Bool = false,
        announcements: [GuestAnnouncement] = [
            GuestAnnouncement(
                id: "guest-announcement-1",
                body: "北口が混雑しています。南口をご利用ください。",
                sentAtLabel: "2026-06-19T09:00:00Z"
            )
        ],
        draft: String = ""
    ) -> GuestAnnouncementsUiState {
        GuestAnnouncementsUiState(
            isOpen: isOpen,
            announcements: announcements,
            isLoading: false,
            loadErrorMessage: nil,
            draft: draft,
            isSending: false,
            sendErrorMessage: nil,
            revokingId: nil,
            revokeErrorMessage: nil
        )
    }

    static func makeState(
        selectedTab: AppTab,
        instructionsTab: InstructionsTabUiState? = nil,
        reportsTab: ReportsTabUiState? = nil,
        contactsTab: ContactsTabUiState? = nil,
        guestAnnouncements: GuestAnnouncementsUiState = makeGuestAnnouncements()
    ) -> AppShellUiState {
        AppShellUiState(
            homeOverview: homeOverview,
            currentPlacementName: "南口",
            currentStaff: currentStaff,
            availableStaff: [currentStaff],
            selectedTab: selectedTab,
            instructionsTab: instructionsTab ?? makeInstructionsTab(selectedInstruction: nil),
            reportsTab: reportsTab ?? makeReportsTab(),
            contactsTab: contactsTab ?? makeContactsTab(),
            guestAnnouncements: guestAnnouncements,
            isLoading: false,
            errorMessage: nil
        )
    }
}
#endif
