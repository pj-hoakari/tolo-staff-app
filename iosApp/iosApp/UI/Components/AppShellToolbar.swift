import SwiftUI
import SharedLogic

struct AppShellToolbarContent: ToolbarContent {
    let currentStaff: CurrentStaffUiModel
    let onChangeTenant: () -> Void
    let onRequestLogout: () -> Void

    var body: some ToolbarContent {
        ToolbarItem(id: "current-staff-header", placement: .topBarLeading) {
            Menu {
                Button("app_shell_change_tenant", systemImage: "building.2") {
                    onChangeTenant()
                }
                .accessibilityIdentifier("app_shell_change_tenant")
            } label: {
                CurrentStaffHeaderIconView(currentStaff: currentStaff)
            }
            .accessibilityIdentifier("app_shell_account_menu")
        }
        ToolbarItem(id: "logout-button", placement: .topBarTrailing) {
            Button("app_shell_logout", systemImage: "rectangle.portrait.and.arrow.right") {
                onRequestLogout()
            }
            .accessibilityIdentifier("auth_logout_button")
        }
    }
}
