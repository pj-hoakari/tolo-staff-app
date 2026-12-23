package dev.usbharu.tolo_staff

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.usbharu.tolo_staff.feature.appshell.AppShellUiState
import dev.usbharu.tolo_staff.feature.appshell.AppTab
import dev.usbharu.tolo_staff.feature.appshell.ContactTargetType
import dev.usbharu.tolo_staff.feature.appshell.displayedSelectedTab

@Composable
fun ToloStaffAndroidContent(
    state: AppShellUiState,
    onTabSelected: (AppTab) -> Unit = {},
    onHomeInstructionSelected: () -> Unit = {},
    onInstructionSelected: (String) -> Unit = {},
    onInstructionThreadOpened: () -> Unit = {},
    onInstructionDetailClosed: () -> Unit = {},
    onReportTypeSelected: (String) -> Unit = {},
    onReportSelected: (String) -> Unit = {},
    onReportDetailClosed: () -> Unit = {},
    onReportThreadOpened: () -> Unit = {},
    onReportCommentChanged: (String) -> Unit = {},
    onReportUrgencySelected: (String) -> Unit = {},
    onReportSubmitted: () -> Unit = {},
    onReportBack: () -> Unit = {},
    onPlacementChangeConfirmed: () -> Unit = {},
    onPlacementArrivalConfirmed: () -> Unit = {},
    onPlacementReportSelected: () -> Unit = {},
    onContactThreadSelected: (String) -> Unit = {},
    onContactReportMessageSelected: (String) -> Unit = {},
    onContactBackToList: () -> Unit = {},
    onContactNewThreadStarted: () -> Unit = {},
    onContactTargetTypeSelected: (ContactTargetType) -> Unit = {},
    onContactDraftChanged: (String) -> Unit = {},
    onContactSendClicked: () -> Unit = {},
    onGuestAnnouncementsOpened: () -> Unit = {},
    onGuestAnnouncementDraftChanged: (String) -> Unit = {},
    onGuestAnnouncementSendClicked: () -> Unit = {},
    onGuestAnnouncementRevokeConfirmed: (String) -> Unit = {},
    onCurrentStaffSelected: (String) -> Unit = {},
    onLogout: () -> Unit = {},
    onChangeTenant: () -> Unit = {},
) {
    ToloStaffTheme {
        val navController = rememberNavController()
        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val currentTab = routeToTab(currentRoute)
        val displayedSelectedTab = state.displayedSelectedTab
        val targetRoute = state.navigationRoute()
        val placementStatus = state.homeOverview.placementStatus.let { status ->
            if (status.placementName.isBlank() && state.currentPlacementName.isNotBlank()) {
                status.copy(placementName = state.currentPlacementName)
            } else {
                status
            }
        }
        var showLogoutDialog by remember { mutableStateOf(false) }

        val navigateBack: () -> Unit = {
            when (currentRoute) {
                AppShellRoutes.INSTRUCTIONS_DETAIL -> onInstructionDetailClosed()
                AppShellRoutes.REPORTS_DRAFT -> onReportBack()
                AppShellRoutes.REPORTS_DETAIL -> onReportDetailClosed()
                AppShellRoutes.CONTACTS_TARGET,
                AppShellRoutes.CONTACTS_DETAIL,
                AppShellRoutes.CONTACTS_GUEST_ANNOUNCEMENTS -> onContactBackToList()
                else -> if (currentTab != AppTab.HOME) onTabSelected(AppTab.HOME)
            }
        }

        LaunchedEffect(targetRoute) {
            if (navController.currentDestination == null) {
                return@LaunchedEffect
            }
            val activeRoute = navController.currentDestination?.route
            if (activeRoute == targetRoute) {
                return@LaunchedEffect
            }
            val targetTab = routeToTab(targetRoute)
            val activeTab = routeToTab(activeRoute)
            if (activeTab == targetTab) {
                if (isRootRoute(targetRoute)) {
                    val popped = navController.popBackStack(targetRoute, inclusive = false)
                    if (!popped) {
                        navController.navigate(targetRoute) {
                            launchSingleTop = true
                        }
                    }
                } else {
                    navController.navigate(targetRoute) {
                        launchSingleTop = true
                    }
                }
            } else {
                val rootRoute = rootRouteForTab(targetTab)
                navController.navigate(rootRoute) {
                    launchSingleTop = true
                    popUpTo(navController.graph.findStartDestination().id)
                }
                if (rootRoute != targetRoute) {
                    navController.navigate(targetRoute) {
                        launchSingleTop = true
                    }
                }
            }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = appBarTitle(
                                route = currentRoute,
                                state = state,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    navigationIcon = {
                        if (isRootRoute(currentRoute)) {
                            CurrentStaffHeaderIcon(
                                currentStaff = state.currentStaff,
                                onChangeTenant = onChangeTenant,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        } else {
                            IconButton(
                                onClick = navigateBack,
                                modifier = Modifier.testTag("app_shell_back_button"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.app_bar_back_content_description),
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showLogoutDialog = true },
                            modifier = Modifier.testTag("app_shell_logout_button"),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout,
                                contentDescription = stringResource(R.string.app_bar_logout_content_description),
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            floatingActionButton = {
                if (currentRoute == AppShellRoutes.CONTACTS_LIST) {
                    FloatingActionButton(
                        onClick = onContactNewThreadStarted,
                        modifier = Modifier.testTag("contact_new_thread_button"),
                    ) {
                        Icon(
                            Icons.Default.AddComment,
                            contentDescription = stringResource(R.string.contact_new_thread_content_description)
                        )
                    }
                }
            },
            bottomBar = {
                Column {
                    if (displayedSelectedTab != AppTab.CONTACTS) {
                        PlacementFooter(
                            placementStatus = placementStatus,
                            onPlacementChangeConfirmed = onPlacementChangeConfirmed,
                            onPlacementArrivalConfirmed = onPlacementArrivalConfirmed,
                            onPlacementReportRequested = onPlacementReportSelected,
                        )
                    }
                    NavigationBar {
                        appShellTabs.forEach { item ->
                            NavigationBarItem(
                                selected = displayedSelectedTab == item.tab,
                                onClick = { onTabSelected(item.tab) },
                                modifier = Modifier.testTag("app_shell_tab_${item.tab.name.lowercase()}"),
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(stringResource(item.labelRes)) }
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                state.errorMessage?.takeIf { it.isNotBlank() }?.let { errorMessage ->
                    Text(
                        text = errorMessage,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                            .testTag("app_shell_error_banner")
                    )
                }
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    color = MaterialTheme.colorScheme.background
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = AppShellRoutes.HOME,
                    ) {
                        composable(AppShellRoutes.HOME) {
                            HomeOverviewContent(
                                overview = state.homeOverview,
                                isLoading = state.isLoading,
                                onOpenInstruction = onHomeInstructionSelected,
                                onOpenContactThread = onContactThreadSelected,
                            )
                        }
                        composable(AppShellRoutes.INSTRUCTIONS_LIST) {
                            InstructionsListScreen(
                                state = state.instructionsTab,
                                onInstructionSelected = onInstructionSelected,
                                isLoading = state.isLoading,
                            )
                        }
                        composable(AppShellRoutes.INSTRUCTIONS_DETAIL) {
                            val instruction = state.instructionsTab.selectedInstruction
                            if (instruction != null) {
                                InstructionDetailScreen(
                                    instruction = instruction,
                                    onThreadOpened = onInstructionThreadOpened,
                                )
                            } else {
                                DetailUnavailableContent()
                            }
                        }
                        composable(AppShellRoutes.REPORTS_TYPE) {
                            ReportTypeSelectionScreen(
                                state = state.reportsTab,
                                onTypeSelected = onReportTypeSelected,
                                onReportSelected = onReportSelected,
                                isLoading = state.isLoading,
                            )
                        }
                        composable(AppShellRoutes.REPORTS_DETAIL) {
                            val report = state.reportsTab.selectedReport
                            if (report != null) {
                                ReportDetailScreen(
                                    report = report,
                                    onOpenThread = onReportThreadOpened,
                                )
                            } else {
                                DetailUnavailableContent()
                            }
                        }
                        composable(AppShellRoutes.REPORTS_DRAFT) {
                            ReportDraftInputScreen(
                                state = state.reportsTab,
                                onCommentChanged = onReportCommentChanged,
                                onUrgencySelected = onReportUrgencySelected,
                                onReportSubmitted = onReportSubmitted,
                            )
                        }
                        composable(AppShellRoutes.CONTACTS_LIST) {
                            ContactThreadListScreen(
                                state = state.contactsTab,
                                onThreadSelected = onContactThreadSelected,
                                onGuestAnnouncementsOpened = onGuestAnnouncementsOpened,
                                isLoading = state.isLoading,
                            )
                        }
                        composable(AppShellRoutes.CONTACTS_TARGET) {
                            ContactTargetSelectionScreen(
                                state = state.contactsTab,
                                onTargetTypeSelected = onContactTargetTypeSelected,
                                isLoading = state.isLoading,
                            )
                        }
                        composable(AppShellRoutes.CONTACTS_DETAIL) {
                            val thread = state.contactsTab.selectedThread
                            if (thread != null) {
                                ContactThreadDetailScreen(
                                    thread = thread,
                                    onReportSelected = onContactReportMessageSelected,
                                    onDraftChanged = onContactDraftChanged,
                                    onSendClicked = onContactSendClicked,
                                )
                            } else {
                                DetailUnavailableContent()
                            }
                        }
                        composable(AppShellRoutes.CONTACTS_GUEST_ANNOUNCEMENTS) {
                            GuestAnnouncementsScreen(
                                state = state.guestAnnouncements,
                                onDraftChanged = onGuestAnnouncementDraftChanged,
                                onSendClicked = onGuestAnnouncementSendClicked,
                                onRevokeConfirmed = onGuestAnnouncementRevokeConfirmed,
                                onRetry = onGuestAnnouncementsOpened,
                            )
                        }
                    }
                }
                // Compose this after NavHost so this callback handles system back before
                // NavHost's built-in back handling and keeps the UI state in sync with the route.
                BackHandler(
                    enabled = currentRoute != null && currentRoute != AppShellRoutes.HOME,
                    onBack = navigateBack,
                )
            }
        }

        if (showLogoutDialog) {
            AlertDialog(
                onDismissRequest = { showLogoutDialog = false },
                title = { Text(stringResource(R.string.logout_dialog_title)) },
                text = { Text(stringResource(R.string.logout_dialog_message)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLogoutDialog = false
                            onLogout()
                        },
                        modifier = Modifier.testTag("logout_confirm_button"),
                    ) {
                        Text(stringResource(R.string.logout_dialog_confirm))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showLogoutDialog = false },
                        modifier = Modifier.testTag("logout_cancel_button"),
                    ) {
                        Text(stringResource(R.string.logout_dialog_cancel))
                    }
                },
            )
        }
    }
}

@Composable
private fun DetailUnavailableContent() {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.detail_unavailable),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun isRootRoute(route: String?): Boolean =
    route == AppShellRoutes.HOME ||
        route == AppShellRoutes.INSTRUCTIONS_LIST ||
        route == AppShellRoutes.REPORTS_TYPE ||
        route == AppShellRoutes.CONTACTS_LIST

@Composable
private fun appBarTitle(
    route: String?,
    state: AppShellUiState,
): String =
    when (route) {
        AppShellRoutes.HOME -> stringResource(R.string.home_title)
        AppShellRoutes.INSTRUCTIONS_LIST -> stringResource(R.string.instructions_title)
        AppShellRoutes.INSTRUCTIONS_DETAIL -> stringResource(R.string.instruction_detail_title)
        AppShellRoutes.REPORTS_TYPE -> stringResource(R.string.reports_title)
        AppShellRoutes.REPORTS_DETAIL -> stringResource(R.string.report_detail_title)
        AppShellRoutes.REPORTS_DRAFT -> reportTitleForStep(state.reportsTab.step)
        AppShellRoutes.CONTACTS_LIST -> stringResource(R.string.contacts_title)
        AppShellRoutes.CONTACTS_TARGET -> stringResource(R.string.contact_target_title)
        AppShellRoutes.CONTACTS_DETAIL -> state.contactsTab.selectedThread?.title
            ?: stringResource(R.string.contacts_title)
        AppShellRoutes.CONTACTS_GUEST_ANNOUNCEMENTS -> stringResource(R.string.guest_announcements_title)
        else -> stringResource(R.string.app_name)
    }

@Preview
@Composable
private fun PreviewToloStaffAndroidContent() {
    ToloStaffAndroidContent(state = AppShellUiState())
}
