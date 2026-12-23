package dev.usbharu.tolo_staff.feature.appshell

import dev.usbharu.tolo_staff.streaming.unknownCurrentStaffMember

data class AppShellUiState(
    val homeOverview: AppShellHomeOverview = AppShellHomeOverview(),
    val currentPlacementName: String = homeOverview.placementName,
    val currentStaff: CurrentStaffUiModel = unknownCurrentStaffMember().toUiModel(),
    val availableStaff: List<CurrentStaffUiModel> = emptyList(),
    val selectedTab: AppTab = AppTab.HOME,
    val instructionsTab: InstructionsTabUiState = InstructionsTabUiState(),
    val reportsTab: ReportsTabUiState = ReportsTabUiState(),
    val contactsTab: ContactsTabUiState = ContactsTabUiState(),
    val guestAnnouncements: GuestAnnouncementsUiState = GuestAnnouncementsUiState(),
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
)

val AppShellUiState.displayedSelectedTab: AppTab
    get() = selectedTab
