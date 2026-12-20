import SwiftUI
import SharedLogic

struct CurrentStaffHeaderIconView: View {
    let currentStaff: CurrentStaffUiModel

    var body: some View {
        Image(systemName: "person.crop.circle")
            .font(.title3)
            .frame(width: 28, height: 28)
            .foregroundStyle(Color.accentColor)
            .contentTransition(.identity)
            .transaction { transaction in
                transaction.animation = nil
            }
            .accessibilityIdentifier("current_staff_\(currentStaff.staffId)")
            .accessibilityLabel(staffAccessibilityLabel)
    }

    private var staffAccessibilityLabel: String {
        let displayName = currentStaff.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let name = displayName.isEmpty ? String(localized: "app_shell_staff_fallback") : displayName
        if let roleLabel = currentStaff.roleLabel?.trimmingCharacters(in: .whitespacesAndNewlines),
           !roleLabel.isEmpty {
            return AppShellLocalization.staffLabel(name: name, role: roleLabel)
        }
        return AppShellLocalization.staffLabel(name: name)
    }
}
