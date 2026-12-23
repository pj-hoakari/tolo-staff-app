import SwiftUI
import SharedLogic

@MainActor
struct AppShellScreen: View {
    @StateObject private var wrapper: AppShellViewModelWrapper
    private let onLogout: () -> Void
    private let onChangeTenant: () -> Void

    init(
        onLogout: @escaping () -> Void = {},
        onChangeTenant: @escaping () -> Void = {},
        wrapper: @autoclosure @escaping () -> AppShellViewModelWrapper = MainActor.assumeIsolated { AppShellViewModelWrapper() }
    ) {
        self.onLogout = onLogout
        self.onChangeTenant = onChangeTenant
        _wrapper = StateObject(wrappedValue: wrapper())
    }

    var body: some View {
        AppShellContentView(
            state: wrapper.state,
            onLogout: onLogout,
            onChangeTenant: onChangeTenant,
            onTabSelected: wrapper.onTabSelected,
            onHomeInstructionSelected: wrapper.onHomeInstructionSelected,
            onPlacementChangeConfirmed: wrapper.onPlacementChangeConfirmed,
            onPlacementArrivalConfirmed: wrapper.onPlacementArrivalConfirmed,
            onPlacementReportRequested: { wrapper.onPlacementReportSelected() },
            onInstructionSelected: wrapper.onInstructionSelected,
            onInstructionThreadOpened: wrapper.onInstructionThreadOpened,
            onInstructionDetailClosed: wrapper.onInstructionDetailClosed,
            onReportTypeSelected: wrapper.onReportTypeSelected,
            onReportSelected: wrapper.onReportSelected,
            onReportDetailClosed: wrapper.onReportDetailClosed,
            onReportThreadOpened: wrapper.onReportThreadOpened,
            onReportCommentChanged: wrapper.onReportCommentChanged,
            onReportUrgencySelected: wrapper.onReportUrgencySelected,
            onReportSubmitted: wrapper.onReportSubmitted,
            onReportBack: wrapper.onReportBack,
            onContactThreadSelected: wrapper.onContactThreadSelected,
            onContactReportMessageSelected: wrapper.onContactReportMessageSelected,
            onContactBackToList: wrapper.onContactBackToList,
            onContactNewThreadStarted: wrapper.onContactNewThreadStarted,
            onContactTargetTypeSelected: wrapper.onContactTargetTypeSelected,
            onContactDraftChanged: wrapper.onContactDraftChanged,
            onContactSendClicked: wrapper.onContactSendClicked,
            onGuestAnnouncementsOpened: wrapper.onGuestAnnouncementsOpened,
            onGuestAnnouncementDraftChanged: wrapper.onGuestAnnouncementDraftChanged,
            onGuestAnnouncementSendClicked: wrapper.onGuestAnnouncementSendClicked,
            onGuestAnnouncementRevokeConfirmed: wrapper.onGuestAnnouncementRevokeConfirmed
        )
    }
}

struct AppShellContentView: View {
    let state: AppShellUiState
    var onLogout: () -> Void = {}
    var onChangeTenant: () -> Void = {}
    var onTabSelected: (AppTab) -> Void = { _ in }
    var onHomeInstructionSelected: () -> Void = {}
    var onPlacementChangeConfirmed: () -> Void = {}
    var onPlacementArrivalConfirmed: () -> Void = {}
    var onPlacementReportRequested: () -> Void = {}
    var onInstructionSelected: (String) -> Void = { _ in }
    var onInstructionThreadOpened: () -> Void = {}
    var onInstructionDetailClosed: () -> Void = {}
    var onReportTypeSelected: (String) -> Void = { _ in }
    var onReportSelected: (String) -> Void = { _ in }
    var onReportDetailClosed: () -> Void = {}
    var onReportThreadOpened: () -> Void = {}
    var onReportCommentChanged: (String) -> Void = { _ in }
    var onReportUrgencySelected: (String) -> Void = { _ in }
    var onReportSubmitted: () -> Void = {}
    var onReportBack: () -> Void = {}
    var onContactThreadSelected: (String) -> Void = { _ in }
    var onContactReportMessageSelected: (String) -> Void = { _ in }
    var onContactBackToList: () -> Void = {}
    var onContactNewThreadStarted: () -> Void = {}
    var onContactTargetTypeSelected: (ContactTargetType) -> Void = { _ in }
    var onContactDraftChanged: (String) -> Void = { _ in }
    var onContactSendClicked: () -> Void = {}
    var onGuestAnnouncementsOpened: () -> Void = {}
    var onGuestAnnouncementDraftChanged: (String) -> Void = { _ in }
    var onGuestAnnouncementSendClicked: () -> Void = {}
    var onGuestAnnouncementRevokeConfirmed: (String) -> Void = { _ in }

    @State private var selectedTab: AppTab = .home
    @State private var isShowingLogoutConfirmation = false

    var body: some View {
        tabContainer
            .onChange(of: state.selectedTab, initial: true) { _, newTab in
                if selectedTab != newTab {
                    selectedTab = newTab
                }
            }
            .onChange(of: selectedTab) { _, newTab in
                if newTab != state.selectedTab {
                    onTabSelected(newTab)
                }
            }
            .safeAreaInset(edge: .top, spacing: 0) {
                if let errorMessage = state.errorMessage?
                    .trimmingCharacters(in: .whitespacesAndNewlines),
                   !errorMessage.isEmpty {
                    Text(errorMessage)
                        .font(.footnote.weight(.medium))
                        .foregroundStyle(Color.white)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 16)
                        .padding(.vertical, 10)
                        .background(Color.red.opacity(0.9))
                        .accessibilityIdentifier("app_shell_error_banner")
                }
            }
            .alert("app_shell_logout_confirm_title", isPresented: $isShowingLogoutConfirmation) {
                Button("app_shell_logout", role: .destructive) {
                    onLogout()
                }
                Button("app_shell_cancel", role: .cancel) {}
            } message: {
                Text("app_shell_logout_confirm_message")
            }
    }

    private var displayedSelectedTab: AppTab { selectedTab }

    private var placementBar: some View {
        PlacementBar(
            placementStatus: state.homeOverview.placementStatus,
            fallbackPlacementName: state.currentPlacementName,
            onPlacementChangeConfirmed: onPlacementChangeConfirmed,
            onPlacementArrivalConfirmed: onPlacementArrivalConfirmed,
            onPlacementReportRequested: onPlacementReportRequested
        )
    }

    private func requestLogout() {
        isShowingLogoutConfirmation = true
    }

    @ViewBuilder
    private func tabContent<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        if #available(iOS 26.0, *) {
            content()
        } else {
            content()
                .safeAreaInset(edge: .bottom, spacing: 0) {
                    if displayedSelectedTab != AppTab.contacts {
                        placementBar
                    }
                }
        }
    }

    @ViewBuilder
    private var tabContainer: some View {
        if #available(iOS 26.1, *) {
            tabs
                .tabViewBottomAccessory(isEnabled: displayedSelectedTab != AppTab.contacts) {
                    placementBar
                }
        } else if #available(iOS 26.0, *) {
            tabs
                .tabViewBottomAccessory {
                    if displayedSelectedTab != AppTab.contacts {
                        placementBar
                    }
                }
        } else {
            tabs
        }
    }

    private var tabs: some View {
        TabView(selection: $selectedTab) {
            Tab("app_shell_tab_home", systemImage: "house.fill", value: AppTab.home) {
                tabContent {
                    NavigationStack {
                        HomeTabContentView(
                            overview: state.homeOverview,
                            isLoading: state.isLoading,
                            onOpenInstruction: onHomeInstructionSelected,
                            onOpenContactThread: onContactThreadSelected
                        )
                        .navigationTitle("app_shell_home_title")
                        .navigationBarTitleDisplayMode(.inline)
                        .toolbar {
                            AppShellToolbarContent(
                                currentStaff: state.currentStaff,
                                onChangeTenant: onChangeTenant,
                                onRequestLogout: requestLogout
                            )
                        }
                    }
                }
            }

            Tab("app_shell_tab_instructions", systemImage: "checklist", value: AppTab.instructions) {
                tabContent {
                    InstructionsTabRootView(
                        state: state.instructionsTab,
                        currentStaff: state.currentStaff,
                        isLoading: state.isLoading,
                        onChangeTenant: onChangeTenant,
                        onInstructionSelected: onInstructionSelected,
                        onThreadOpened: onInstructionThreadOpened,
                        onDetailClosed: onInstructionDetailClosed,
                        onLogout: requestLogout
                    )
                }
            }

            Tab("app_shell_tab_reports", systemImage: "doc.text.fill", value: AppTab.reports) {
                tabContent {
                    ReportsTabRootView(
                        state: state.reportsTab,
                        currentStaff: state.currentStaff,
                        isLoading: state.isLoading,
                        onChangeTenant: onChangeTenant,
                        onTypeSelected: onReportTypeSelected,
                        onReportSelected: onReportSelected,
                        onReportDetailClosed: onReportDetailClosed,
                        onReportThreadOpened: onReportThreadOpened,
                        onCommentChanged: onReportCommentChanged,
                        onUrgencySelected: onReportUrgencySelected,
                        onSubmitted: onReportSubmitted,
                        onBack: onReportBack,
                        onLogout: requestLogout
                    )
                }
            }

            Tab("app_shell_tab_contacts", systemImage: "message.fill", value: AppTab.contacts) {
                tabContent {
                    ContactsTabRootView(
                        state: state.contactsTab,
                        guestAnnouncements: state.guestAnnouncements,
                        currentStaff: state.currentStaff,
                        isLoading: state.isLoading,
                        onChangeTenant: onChangeTenant,
                        onThreadSelected: onContactThreadSelected,
                        onReportSelected: onContactReportMessageSelected,
                        onBackToList: onContactBackToList,
                        onNewThreadStarted: onContactNewThreadStarted,
                        onTargetTypeSelected: onContactTargetTypeSelected,
                        onDraftChanged: onContactDraftChanged,
                        onSendClicked: onContactSendClicked,
                        onGuestAnnouncementsOpened: onGuestAnnouncementsOpened,
                        onGuestAnnouncementDraftChanged: onGuestAnnouncementDraftChanged,
                        onGuestAnnouncementSendClicked: onGuestAnnouncementSendClicked,
                        onGuestAnnouncementRevokeConfirmed: onGuestAnnouncementRevokeConfirmed,
                        onLogout: requestLogout
                    )
                }
            }
        }
    }
}
