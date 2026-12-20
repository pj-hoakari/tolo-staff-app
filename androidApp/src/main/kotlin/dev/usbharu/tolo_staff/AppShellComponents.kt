package dev.usbharu.tolo_staff

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.usbharu.tolo_staff.feature.appshell.CurrentStaffUiModel
import dev.usbharu.tolo_staff.feature.appshell.PlacementPhase
import dev.usbharu.tolo_staff.feature.appshell.PlacementStatusUiModel

@Composable
internal fun CurrentStaffHeaderIcon(
    currentStaff: CurrentStaffUiModel,
    onChangeTenant: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .widthIn(max = 148.dp)
                .clip(RoundedCornerShape(999.dp))
                .clickable { expanded = true }
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .testTag("current_staff_${currentStaff.staffId}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.AccountCircle,
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Column(
                modifier = Modifier.widthIn(max = 96.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = currentStaff.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                currentStaff.roleLabel?.takeIf { it.isNotBlank() }?.let { roleLabel ->
                    Text(
                        text = roleLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.change_tenant)) },
                onClick = {
                    expanded = false
                    onChangeTenant()
                },
                modifier = Modifier.testTag("app_shell_change_tenant"),
            )
        }
    }
}

@Composable
internal fun PlacementFooter(
    placementStatus: PlacementStatusUiModel,
    onPlacementChangeConfirmed: () -> Unit = {},
    onPlacementArrivalConfirmed: () -> Unit = {},
    onPlacementReportRequested: () -> Unit = {},
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    placementStatus.headline,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    placementStatus.placementName,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("app_shell_placement_name")
                )
            }
            if (placementStatus.showsActionButton) {
                placementStatus.buttonLabel?.takeIf { it.isNotBlank() }?.let { buttonLabel ->
                    Button(
                        onClick = {
                            when (placementStatus.phase) {
                                PlacementPhase.PENDING_CHANGE -> onPlacementChangeConfirmed()
                                PlacementPhase.EN_ROUTE -> onPlacementArrivalConfirmed()
                                PlacementPhase.ACTIVE -> onPlacementReportRequested()
                            }
                        },
                        modifier = Modifier.testTag("app_shell_placement_action_button")
                    ) {
                        Text(buttonLabel)
                    }
                }
            }
        }
    }
}
