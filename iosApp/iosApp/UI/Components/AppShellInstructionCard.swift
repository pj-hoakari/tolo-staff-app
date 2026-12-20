import SwiftUI

struct InstructionCardModel {
    let id: String
    let title: String?
    let bodyText: String
    let targetName: String?
    let priorityLabel: String?
    let statusLabel: String?
    let locationLabel: String?
    let attachmentSummary: String?
    let unreadCount: Int
}

struct AppShellInstructionCard: View {
    let instruction: InstructionCardModel?
    let identifier: String
    let action: (() -> Void)?

    var body: some View {
        Group {
            if let instruction {
                Group {
                    if let action {
                        Button(action: action) {
                            AppleInstructionHeroCard(instruction: instruction)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    } else {
                        AppleInstructionHeroCard(instruction: instruction)
                    }
                }
            } else {
                AppShellEmptyInstructionCard()
            }
        }
        .accessibilityIdentifier(identifier)
    }
}

struct AppShellEmptyInstructionCard: View {
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("app_shell_home_instruction_card_title")
                .font(.headline)
                .foregroundStyle(.secondary)
            Text("app_shell_instruction_empty_title")
                .font(.title3)
                .fontWeight(.semibold)
            Text("app_shell_instruction_empty_description")
                .foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(20)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 24))
    }
}

struct AppleInstructionHeroCard: View {
    let instruction: InstructionCardModel

    var bodyView: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top, spacing: 12) {
                Label("app_shell_home_instruction_card_title", systemImage: "checklist")
                    .font(.headline)
                    .foregroundStyle(.secondary)
                Spacer(minLength: 8)
                HStack(spacing: 8) {
                    if let priorityLabel = optionalText(instruction.priorityLabel) {
                        InstructionStatusPill(
                            text: priorityLabel,
                            tint: priorityLabel == "高" ? .orange : .secondary
                        )
                    }
                    if let statusLabel = optionalText(instruction.statusLabel) {
                        InstructionStatusPill(
                            text: statusLabel,
                            tint: statusLabel == "対応中" ? .blue : statusLabel == "完了" ? .green : .secondary
                        )
                    }
                }
            }

            if let title = optionalText(instruction.title) {
                Text(title)
                    .font(.title3)
                    .bold()
                    .foregroundStyle(.primary)
                    .multilineTextAlignment(.leading)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            Text(instruction.bodyText)
                .font(.body)
                .foregroundStyle(.primary)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)

            InstructionMetaSummaryView(
                targetName: instruction.targetName,
                locationLabel: instruction.locationLabel,
                attachmentSummary: instruction.attachmentSummary,
                unreadCount: instruction.unreadCount
            )
        }
    }

    var body: some View {
        bodyView
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                Color(.secondarySystemGroupedBackground),
                in: RoundedRectangle(cornerRadius: 16)
            )
            .overlay {
                RoundedRectangle(cornerRadius: 16)
                    .strokeBorder(Color.primary.opacity(0.05), lineWidth: 1)
            }
    }
}

struct InstructionMetaSummaryView: View {
    let targetName: String?
    let locationLabel: String?
    let attachmentSummary: String?
    let unreadCount: Int

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                if let targetName = optionalText(targetName) {
                    InstructionInfoPill(text: targetName, systemImage: "person.crop.circle")
                }
                if let location = optionalText(locationLabel) {
                    InstructionInfoPill(text: location, systemImage: "mappin.circle")
                }
                if let attachment = optionalText(attachmentSummary) {
                    InstructionInfoPill(text: attachment, systemImage: "paperclip")
                }
                if unreadCount > 0 {
                    InstructionInfoPill(
                        text: AppShellLocalization.unreadCount(count: unreadCount),
                        systemImage: "envelope.badge",
                        tint: .red
                    )
                    .accessibilityLabel(Text(AppShellLocalization.unreadBadge(count: unreadCount)))
                }
            }
        }
    }
}

func optionalText(_ text: String?) -> String? {
    guard let text, !text.isEmpty else { return nil }
    return text
}

struct InstructionStatusPill: View {
    let text: String
    let tint: Color

    var body: some View {
        Text(text)
            .font(.subheadline)
            .foregroundStyle(tint)
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(tint.opacity(0.12), in: Capsule())
    }
}

struct InstructionInfoPill: View {
    let text: String
    let systemImage: String
    var tint: Color = .secondary

    var body: some View {
        Label(text, systemImage: systemImage)
            .font(.subheadline)
            .foregroundStyle(tint)
            .lineLimit(1)
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(Color(.systemBackground), in: Capsule())
            .overlay {
                Capsule()
                    .strokeBorder(Color.primary.opacity(0.06), lineWidth: 1)
            }
    }
}
