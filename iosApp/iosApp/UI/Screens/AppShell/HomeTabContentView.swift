import SwiftUI
import SharedLogic

struct HomeTabContentView: View {
    let overview: AppShellHomeOverview
    var errorMessage: String? = nil
    var isLoading: Bool = false
    var onOpenInstruction: () -> Void = {}
    var onOpenContactThread: (String) -> Void = { _ in }

    var body: some View {
        ZStack {
            homeContent
            if isLoading {
                ProgressView()
                    .controlSize(.large)
            }
        }
    }

    private var homeContent: some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                if let errorMessage {
                    Text(errorMessage)
                        .font(.subheadline)
                        .foregroundStyle(.red)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityIdentifier("app_shell_home_error")
                }

                HomeEventCard(
                    eventName: overview.eventName,
                    eventTime: overview.eventTime,
                    venueName: overview.mapState.venueName
                )
                .accessibilityIdentifier("app_shell_home_event_card")

                HomePlacementMapCard(overview: overview)
                    .accessibilityIdentifier("app_shell_home_placement_map_card")

                HomeInstructionCard(
                    overview: overview,
                    action: onOpenInstruction
                )

                HomeRelatedContactsCard(
                    relatedContacts: overview.relatedContacts,
                    onOpenContactThread: onOpenContactThread
                )
                .accessibilityIdentifier("app_shell_home_related_contacts")
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(Color(.systemGroupedBackground))
    }
}

private struct HomeInstructionCard: View {
    let overview: AppShellHomeOverview
    let action: () -> Void

    var body: some View {
        AppShellInstructionCard(
            instruction: overview.currentInstruction.isEmpty ? nil : overview.asInstructionCardModel(),
            identifier: "app_shell_home_instruction_card",
            action: action
        )
    }
}

private extension AppShellHomeOverview {
    func asInstructionCardModel() -> InstructionCardModel {
        InstructionCardModel(
            id: currentInstructionId ?? "home-current-instruction",
            title: currentInstructionTitle,
            bodyText: currentInstruction,
            targetName: currentInstructionTargetName,
            priorityLabel: currentInstructionPriorityLabel,
            statusLabel: currentInstructionStatusLabel,
            locationLabel: currentInstructionLocationLabel,
            attachmentSummary: currentInstructionAttachmentSummary,
            unreadCount: Int(currentInstructionUnreadCount)
        )
    }
}

private struct HomeRelatedContactsCard: View {
    let relatedContacts: [ContactThreadSummaryUiModel]
    let onOpenContactThread: (String) -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("あなたに関連する連絡", systemImage: "message")
                .font(.headline)
                .foregroundStyle(.secondary)

            if relatedContacts.isEmpty {
                Text("表示できる連絡はありません")
                    .foregroundStyle(.secondary)
            } else {
                ForEach(relatedContacts, id: \.id) { thread in
                    Button {
                        onOpenContactThread(thread.id)
                    } label: {
                        HStack(alignment: .top, spacing: 12) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(thread.title)
                                    .font(.headline)
                                    .foregroundStyle(.primary)
                                if !thread.lastMessagePreview.isEmpty {
                                    Text(thread.lastMessagePreview)
                                        .font(.subheadline)
                                        .foregroundStyle(.secondary)
                                        .lineLimit(2)
                                }
                            }
                            Spacer(minLength: 8)
                            if thread.unreadCount > 0 {
                                Text("\(thread.unreadCount)")
                                    .font(.caption.weight(.semibold))
                                    .foregroundStyle(.white)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 4)
                                    .background(.blue, in: Capsule())
                                    .accessibilityLabel(Text("未読 \(thread.unreadCount)件"))
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .frame(minHeight: 44, alignment: .center)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("app_shell_home_contact_\(thread.id)")
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
    }
}

private struct HomeEventCard: View {
    let eventName: String
    let eventTime: String?
    var venueName: String = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Label("app_shell_home_event_card_title", systemImage: "calendar")
                .font(.headline)
                .foregroundStyle(.secondary)

            Text(eventName)
                .font(.title3)
                .bold()
                .foregroundStyle(.primary)

            if let venueName = optionalText(venueName) {
                Label(venueName, systemImage: "mappin.and.ellipse")
                    .font(.subheadline.weight(.medium))
                    .foregroundStyle(.secondary)
                    .accessibilityIdentifier("app_shell_home_venue_name")
            }

            if let eventTime, !eventTime.isEmpty {
                EventTimeChip(text: eventTime)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
    }
}

private struct EventTimeChip: View {
    let text: String

    var body: some View {
        Label(text, systemImage: "clock.fill")
            .font(.subheadline.weight(.medium))
            .foregroundStyle(.blue)
            .lineLimit(1)
            .padding(.horizontal, 12)
            .padding(.vertical, 7)
            .background(Color.blue.opacity(0.12), in: Capsule())
    }
}

private struct HomePlacementMapCard: View {
    let overview: AppShellHomeOverview

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Label("app_shell_home_placement_card_title", systemImage: "mappin.and.ellipse")
                .font(.headline)
                .foregroundStyle(.secondary)

            VStack(alignment: .leading, spacing: 8) {
                Text(overview.placementName)
                    .font(.title3)
                    .bold()
                    .foregroundStyle(.primary)

                if !overview.placementDetail.isEmpty {
                    Text(overview.placementDetail)
                        .font(.body)
                        .foregroundStyle(.secondary)
                }
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
    }
}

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
            Text("あなたへの指示")
                .font(.headline)
                .foregroundStyle(.secondary)
            Text("表示できるような内容はありません")
                .font(.title3)
                .fontWeight(.semibold)
            Text("担当エリア向け、またはあなた宛ての指示が届くとここに表示されます。")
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
                Label("あなたへの指示", systemImage: "checklist")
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
                    InstructionInfoPill(text: "\(unreadCount) 件", systemImage: "envelope.badge", tint: .red)
                        .accessibilityLabel(Text("未読 \(unreadCount)件"))
                }
            }
        }
    }
}

private func optionalText(_ text: String?) -> String? {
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
