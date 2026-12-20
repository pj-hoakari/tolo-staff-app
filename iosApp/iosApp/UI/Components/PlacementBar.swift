import SwiftUI
import SharedLogic

struct PlacementBar: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let placementStatus: PlacementStatusUiModel
    var fallbackPlacementName: String = ""
    var onPlacementChangeConfirmed: () -> Void = {}
    var onPlacementArrivalConfirmed: () -> Void = {}
    var onPlacementReportRequested: () -> Void = {}

    var body: some View {
        HStack(spacing: 12) {
            statusIcon

            VStack(alignment: .leading, spacing: 4) {
                Text(placementStatus.headline)
                    .font(.subheadline.weight(.semibold))
                    .foregroundStyle(.primary)
                Text(displayPlacementName)
                    .font(placementStatus.phase == .active ? .footnote.weight(.medium) : .footnote)
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier("app_shell_placement_name")
            }

            Spacer(minLength: 12)

            if placementStatus.showsActionButton, let buttonLabel = placementStatus.buttonLabel {
                Button(action: handleButtonTap) {
                    Label(buttonLabel, systemImage: buttonSymbolName)
                        .font(.footnote.weight(.semibold))
                }
                .buttonStyle(PlacementActionButtonStyle(phase: placementStatus.phase))
                .accessibilityIdentifier("app_shell_placement_action_button")
                .transition(placementTransition)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .background(backgroundStyle)
        .overlay(alignment: .top) {
            Rectangle()
                .fill(borderColor)
                .frame(height: 1)
        }
        .contentShape(Rectangle())
        .transition(placementTransition)
        .animation(reduceMotion ? nil : .spring(duration: 0.45, bounce: 0.14), value: placementStatus.phase)
    }

    private var displayPlacementName: String {
        let primary = placementStatus.placementName.trimmingCharacters(in: .whitespacesAndNewlines)
        if !primary.isEmpty {
            return primary
        }
        return fallbackPlacementName.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    @ViewBuilder
    private var statusIcon: some View {
        if reduceMotion {
            statusIconBase
        } else {
            statusIconBase
                .symbolEffect(.bounce, value: placementStatus.phase)
        }
    }

    private var statusIconBase: some View {
        Image(systemName: symbolName)
            .font(.title3.weight(.semibold))
            .foregroundStyle(iconColor)
            .accessibilityHidden(true)
    }

    private var placementTransition: AnyTransition {
        if reduceMotion {
            return .opacity
        }
        return .asymmetric(
            insertion: .move(edge: .bottom).combined(with: .opacity),
            removal: .opacity
        )
    }

    private var symbolName: String {
        switch placementStatus.phase {
        case .pendingChange:
            return "bell.badge"
        case .enRoute:
            return "figure.walk.motion"
        case .active:
            return "mappin.circle.fill"
        }
    }

    private var buttonSymbolName: String {
        switch placementStatus.phase {
        case .pendingChange:
            return "checkmark.circle.fill"
        case .enRoute:
            return "flag.checkered.circle.fill"
        case .active:
            return "doc.badge.plus"
        }
    }

    private var iconColor: Color {
        switch placementStatus.phase {
        case .pendingChange:
            return Color.orange
        case .enRoute:
            return Color.accentColor
        case .active:
            return Color.accentColor
        }
    }

    private var backgroundStyle: AnyShapeStyle {
        switch placementStatus.phase {
        case .pendingChange:
            return AnyShapeStyle(Color.orange.opacity(0.16))
        case .enRoute:
            return AnyShapeStyle(Color.accentColor.opacity(0.14))
        case .active:
            return AnyShapeStyle(Color.clear)
        }
    }

    private var borderColor: Color {
        switch placementStatus.phase {
        case .pendingChange:
            return Color.orange.opacity(0.18)
        case .enRoute:
            return Color.accentColor.opacity(0.16)
        case .active:
            return Color.primary.opacity(0.08)
        }
    }

    func handleButtonTap() {
        switch placementStatus.phase {
        case .pendingChange:
            onPlacementChangeConfirmed()
        case .enRoute:
            onPlacementArrivalConfirmed()
        case .active:
            onPlacementReportRequested()
        }
    }
}

private struct PlacementActionButtonStyle: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let phase: PlacementPhase

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(buttonBackground, in: Capsule())
            .foregroundStyle(buttonForeground)
            .scaleEffect(reduceMotion ? 1.0 : (configuration.isPressed ? 0.96 : 1.0))
            .animation(reduceMotion ? nil : .spring(duration: 0.22, bounce: 0.28), value: configuration.isPressed)
    }

    private var buttonBackground: Color {
        switch phase {
        case .pendingChange:
            return Color.orange
        case .enRoute:
            return Color.accentColor
        case .active:
            return Color.accentColor
        }
    }

    private var buttonForeground: Color {
        Color.white
    }
}
