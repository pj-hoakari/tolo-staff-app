package dev.usbharu.tolo_staff

import dev.usbharu.tolo_staff.feature.appshell.AppShellUiState
import dev.usbharu.tolo_staff.feature.appshell.AppTab
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetType
import dev.usbharu.tolo_staff.feature.appshell.ContactThreadDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.ContactsTabUiState
import dev.usbharu.tolo_staff.feature.appshell.GuestAnnouncementsUiState
import dev.usbharu.tolo_staff.feature.appshell.InstructionDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.InstructionsTabUiState
import dev.usbharu.tolo_staff.feature.appshell.ReportDetailUiModel
import dev.usbharu.tolo_staff.feature.appshell.ReportFlowStep
import dev.usbharu.tolo_staff.feature.appshell.ReportsTabUiState
import org.junit.Test
import kotlin.test.assertEquals

class AppShellRoutesTest {
    @Test
    fun navigationRouteReflectsSelectedTabAndDetailState() {
        assertEquals(
            AppShellRoutes.HOME,
            AppShellUiState(selectedTab = AppTab.HOME).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.INSTRUCTIONS_LIST,
            AppShellUiState(selectedTab = AppTab.INSTRUCTIONS).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.INSTRUCTIONS_DETAIL,
            AppShellUiState(
                selectedTab = AppTab.INSTRUCTIONS,
                instructionsTab = InstructionsTabUiState(
                    selectedInstruction = InstructionDetailUiModel(
                        id = "instruction-1",
                        title = "Title",
                        body = "Body",
                        target = ContactTargetUiModel("target", ContactTargetType.HEADQUARTERS, "All"),
                        priorityLabel = "Normal",
                        statusLabel = "Open",
                    ),
                ),
            ).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.REPORTS_TYPE,
            AppShellUiState(selectedTab = AppTab.REPORTS).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.REPORTS_DETAIL,
            AppShellUiState(
                selectedTab = AppTab.REPORTS,
                reportsTab = ReportsTabUiState(
                    selectedReport = ReportDetailUiModel(
                        reportId = "report-1",
                        threadId = "thread-1",
                        title = "Title",
                        summary = "Summary",
                        priorityLabel = "Normal",
                        authorName = "Author",
                        targetLabel = "All",
                        detailPlaceholderMessage = "",
                    ),
                ),
            ).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.REPORTS_DRAFT,
            AppShellUiState(
                selectedTab = AppTab.REPORTS,
                reportsTab = ReportsTabUiState(step = ReportFlowStep.DRAFT_INPUT),
            ).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.CONTACTS_LIST,
            AppShellUiState(selectedTab = AppTab.CONTACTS).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.CONTACTS_TARGET,
            AppShellUiState(
                selectedTab = AppTab.CONTACTS,
                contactsTab = ContactsTabUiState(isChoosingTargetType = true),
            ).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.CONTACTS_DETAIL,
            AppShellUiState(
                selectedTab = AppTab.CONTACTS,
                contactsTab = ContactsTabUiState(
                    selectedThread = ContactThreadDetailUiModel(
                        id = "thread-1",
                        title = "Thread",
                        target = ContactTargetUiModel("target", ContactTargetType.HEADQUARTERS, "All"),
                    ),
                ),
            ).navigationRoute(),
        )
        assertEquals(
            AppShellRoutes.CONTACTS_GUEST_ANNOUNCEMENTS,
            AppShellUiState(
                selectedTab = AppTab.CONTACTS,
                guestAnnouncements = GuestAnnouncementsUiState(isOpen = true),
            ).navigationRoute(),
        )
    }

    @Test
    fun routeToTabMapsRoutePrefixes() {
        assertEquals(AppTab.HOME, routeToTab(null))
        assertEquals(AppTab.HOME, routeToTab("unknown"))
        assertEquals(AppTab.INSTRUCTIONS, routeToTab(AppShellRoutes.INSTRUCTIONS_LIST))
        assertEquals(AppTab.REPORTS, routeToTab(AppShellRoutes.REPORTS_TYPE))
        assertEquals(AppTab.CONTACTS, routeToTab(AppShellRoutes.CONTACTS_LIST))
    }

    @Test
    fun rootRouteForTabReturnsEachTabRoot() {
        assertEquals(AppShellRoutes.HOME, rootRouteForTab(AppTab.HOME))
        assertEquals(AppShellRoutes.INSTRUCTIONS_LIST, rootRouteForTab(AppTab.INSTRUCTIONS))
        assertEquals(AppShellRoutes.REPORTS_TYPE, rootRouteForTab(AppTab.REPORTS))
        assertEquals(AppShellRoutes.CONTACTS_LIST, rootRouteForTab(AppTab.CONTACTS))
    }
}
