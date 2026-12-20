import SwiftUI
import SharedLogic

struct HomeTabContentView: View {
    let overview: AppShellHomeOverview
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
            Label("app_shell_home_related_contacts_title", systemImage: "message")
                .font(.headline)
                .foregroundStyle(.secondary)

            if relatedContacts.isEmpty {
                Text("app_shell_no_contacts")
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
                                    .accessibilityLabel(Text(AppShellLocalization.unreadBadge(count: Int(thread.unreadCount))))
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
