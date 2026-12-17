package dev.usbharu.tolo_staff

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    onReportImageToggleChanged: (Boolean) -> Unit = {},
    onReportLocationToggleChanged: (Boolean) -> Unit = {},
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
    onContactTargetSelected: (String) -> Unit = {},
    onContactDraftChanged: (String) -> Unit = {},
    onContactSendClicked: () -> Unit = {},
    onCurrentStaffSelected: (String) -> Unit = {},
    onLogout: () -> Unit = {},
    onChangeTenant: () -> Unit = {},
) {
    MaterialTheme {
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
        var previousRoute by remember { mutableStateOf<String?>(null) }

        LaunchedEffect(targetRoute, currentRoute) {
            if (navController.currentDestination == null) {
                return@LaunchedEffect
            }
            if (currentRoute != null && currentRoute == targetRoute) {
                return@LaunchedEffect
            }
            val targetTab = routeToTab(targetRoute)
            if (currentTab == targetTab) {
                navController.navigate(targetRoute) {
                    launchSingleTop = true
                }
            } else {
                val rootRoute = rootRouteForTab(targetTab)
                navController.navigate(rootRoute) {
                    launchSingleTop = true
                    restoreState = true
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                }
                if (rootRoute != targetRoute) {
                    navController.navigate(targetRoute) {
                        launchSingleTop = true
                    }
                }
            }
        }

        LaunchedEffect(currentRoute) {
            val lastRoute = previousRoute
            if (lastRoute != null && currentRoute != null) {
                when {
                    lastRoute == AppShellRoutes.INSTRUCTIONS_DETAIL && currentRoute == AppShellRoutes.INSTRUCTIONS_LIST -> {
                        onInstructionDetailClosed()
                    }
                    lastRoute == AppShellRoutes.REPORTS_DRAFT && currentRoute == AppShellRoutes.REPORTS_TYPE -> {
                        onReportBack()
                    }
                    lastRoute == AppShellRoutes.REPORTS_DETAIL && currentRoute == AppShellRoutes.REPORTS_TYPE -> {
                        onReportDetailClosed()
                    }
                    lastRoute == AppShellRoutes.CONTACTS_DETAIL && currentRoute == AppShellRoutes.CONTACTS_LIST -> {
                        onContactBackToList()
                    }
                    lastRoute == AppShellRoutes.CONTACTS_TARGET && currentRoute == AppShellRoutes.CONTACTS_LIST -> {
                        onContactBackToList()
                    }
                }
            }
            previousRoute = currentRoute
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
                                availableStaff = state.availableStaff,
                                onCurrentStaffSelected = onCurrentStaffSelected,
                                onChangeTenant = onChangeTenant,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        } else {
                            IconButton(
                                onClick = {
                                    when (currentRoute) {
                                        else -> navController.navigateUp()
                                    }
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "戻る")
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = onLogout) {
                            Icon(
                                Icons.AutoMirrored.Filled.Logout,
                                contentDescription = "ログアウト",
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
                    FloatingActionButton(onClick = onContactNewThreadStarted) {
                        Icon(
                            Icons.Default.AddComment,
                            contentDescription = "contact_new_thread_button"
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
                        appShellTabs().forEach { item ->
                            NavigationBarItem(
                                selected = displayedSelectedTab == item.tab,
                                onClick = { onTabSelected(item.tab) },
                                modifier = Modifier.testTag("app_shell_tab_${item.tab.name.lowercase()}"),
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(item.label) }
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
                            .semantics { contentDescription = "app_shell_error_banner" }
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
                                errorMessage = null,
                                isLoading = state.isLoading,
                                onOpenInstruction = onHomeInstructionSelected,
                                onOpenReport = { onTabSelected(AppTab.REPORTS) },
                                onOpenContacts = { onTabSelected(AppTab.CONTACTS) },
                            )
                        }
                    composable(AppShellRoutes.INSTRUCTIONS_LIST) {
                        InstructionsListScreen(
                            state = state.instructionsTab,
                            onInstructionSelected = onInstructionSelected,
                        )
                    }
                    composable(AppShellRoutes.INSTRUCTIONS_DETAIL) {
                        state.instructionsTab.selectedInstruction?.let { instruction ->
                            InstructionDetailScreen(
                                instruction = instruction,
                                onThreadOpened = onInstructionThreadOpened,
                            )
                        }
                    }
                    composable(AppShellRoutes.REPORTS_TYPE) {
                        ReportTypeSelectionScreen(
                            state = state.reportsTab,
                            onTypeSelected = onReportTypeSelected,
                            onReportSelected = onReportSelected,
                        )
                    }
                    composable(AppShellRoutes.REPORTS_DETAIL) {
                        state.reportsTab.selectedReport?.let { report ->
                            ReportDetailScreen(
                                report = report,
                                onOpenThread = onReportThreadOpened,
                            )
                        }
                    }
                    composable(AppShellRoutes.REPORTS_DRAFT) {
                        ReportDraftInputScreen(
                            state = state.reportsTab,
                            onCommentChanged = onReportCommentChanged,
                            onUrgencySelected = onReportUrgencySelected,
                            onImageToggleChanged = onReportImageToggleChanged,
                            onLocationToggleChanged = onReportLocationToggleChanged,
                            onReportSubmitted = onReportSubmitted,
                        )
                    }
                    composable(AppShellRoutes.CONTACTS_LIST) {
                        ContactThreadListScreen(
                            state = state.contactsTab,
                            onThreadSelected = onContactThreadSelected,
                        )
                    }
                    composable(AppShellRoutes.CONTACTS_TARGET) {
                        ContactTargetSelectionScreen(
                            state = state.contactsTab,
                            onTargetTypeSelected = onContactTargetTypeSelected,
                            onTargetSelected = onContactTargetSelected,
                        )
                    }
                    composable(AppShellRoutes.CONTACTS_DETAIL) {
                        state.contactsTab.selectedThread?.let { thread ->
                            ContactThreadDetailScreen(
                                thread = thread,
                                onReportSelected = onContactReportMessageSelected,
                                onDraftChanged = onContactDraftChanged,
                                onSendClicked = onContactSendClicked,
                            )
                        }
                    }
                }
            }
        }
    }
}
}

private fun isRootRoute(route: String?): Boolean =
        route == AppShellRoutes.HOME ||
        route == AppShellRoutes.INSTRUCTIONS_LIST ||
        route == AppShellRoutes.REPORTS_TYPE ||
        route == AppShellRoutes.CONTACTS_LIST

private fun appBarTitle(
    route: String?,
    state: AppShellUiState,
): String =
    when (route) {
        AppShellRoutes.HOME -> "ホーム"
        AppShellRoutes.INSTRUCTIONS_LIST -> "指示"
        AppShellRoutes.INSTRUCTIONS_DETAIL -> "指示詳細"
        AppShellRoutes.REPORTS_TYPE -> "報告"
        AppShellRoutes.REPORTS_DETAIL -> "報告詳細"
        AppShellRoutes.REPORTS_DRAFT -> reportTitleForStep(state.reportsTab.step)
        AppShellRoutes.CONTACTS_LIST -> "連絡"
        AppShellRoutes.CONTACTS_TARGET -> "宛先を選択"
        AppShellRoutes.CONTACTS_DETAIL -> state.contactsTab.selectedThread?.title ?: "連絡"
        else -> "ToloStaff"
    }

@Preview
@Composable
private fun PreviewToloStaffAndroidContent() {
    ToloStaffAndroidContent(state = AppShellUiState())
}
