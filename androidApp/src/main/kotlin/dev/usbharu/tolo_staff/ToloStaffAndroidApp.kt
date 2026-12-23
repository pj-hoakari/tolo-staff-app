package dev.usbharu.tolo_staff

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.usbharu.tolo_staff.di.KoinHelper
import dev.usbharu.tolo_staff.feature.appshell.AppShellViewModel

internal class AppShellAndroidViewModel(
    val viewModel: AppShellViewModel,
) : ViewModel() {
    override fun onCleared() {
        viewModel.clear()
    }
}

private fun appShellViewModelFactory() = viewModelFactory {
    initializer {
        AppShellAndroidViewModel(KoinHelper().getAppShellViewModel())
    }
}

@Composable
fun ToloStaffAndroidApp(
    onLogout: () -> Unit = {},
    onChangeTenant: () -> Unit = {},
    previewViewModel: AppShellViewModel? = null,
) {
    val shellViewModel = if (previewViewModel != null) {
        previewViewModel
    } else {
        val factory = remember { appShellViewModelFactory() }
        val holder: AppShellAndroidViewModel = viewModel(factory = factory)
        holder.viewModel
    }
    val state by shellViewModel.uiState.collectAsStateWithLifecycle()

    ToloStaffAndroidContent(
        state = state,
        onTabSelected = shellViewModel::onTabSelected,
        onHomeInstructionSelected = shellViewModel::onHomeInstructionSelected,
        onInstructionSelected = shellViewModel::onInstructionSelected,
        onInstructionThreadOpened = shellViewModel::onInstructionThreadOpened,
        onInstructionDetailClosed = shellViewModel::onInstructionDetailClosed,
        onReportTypeSelected = shellViewModel::onReportTypeSelected,
        onReportSelected = shellViewModel::onReportSelected,
        onReportDetailClosed = shellViewModel::onReportDetailClosed,
        onReportThreadOpened = shellViewModel::onReportThreadOpened,
        onReportCommentChanged = shellViewModel::onReportCommentChanged,
        onReportUrgencySelected = shellViewModel::onReportUrgencySelected,
        onReportSubmitted = shellViewModel::onReportSubmitted,
        onReportBack = shellViewModel::onReportBack,
        onPlacementChangeConfirmed = shellViewModel::onPlacementChangeConfirmed,
        onPlacementArrivalConfirmed = shellViewModel::onPlacementArrivalConfirmed,
        onPlacementReportSelected = shellViewModel::onPlacementReportSelected,
        onContactThreadSelected = shellViewModel::onContactThreadSelected,
        onContactReportMessageSelected = shellViewModel::onContactReportMessageSelected,
        onContactBackToList = shellViewModel::onContactBackToList,
        onContactNewThreadStarted = shellViewModel::onContactNewThreadStarted,
        onContactTargetTypeSelected = shellViewModel::onContactTargetTypeSelected,
        onContactDraftChanged = shellViewModel::onContactDraftChanged,
        onContactSendClicked = shellViewModel::onContactSendClicked,
        onGuestAnnouncementsOpened = shellViewModel::onGuestAnnouncementsOpened,
        onGuestAnnouncementDraftChanged = shellViewModel::onGuestAnnouncementDraftChanged,
        onGuestAnnouncementSendClicked = shellViewModel::onGuestAnnouncementSendClicked,
        onGuestAnnouncementRevokeConfirmed = shellViewModel::onGuestAnnouncementRevokeConfirmed,
        onCurrentStaffSelected = shellViewModel::onCurrentStaffSelected,
        onLogout = onLogout,
        onChangeTenant = onChangeTenant,
    )
}
