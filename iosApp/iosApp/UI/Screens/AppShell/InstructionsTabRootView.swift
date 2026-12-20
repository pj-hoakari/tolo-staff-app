import SwiftUI
import SharedLogic

struct InstructionsTabRootView: View {
    private enum InstructionRoute: Hashable {
        case detail(String)
    }

    let state: InstructionsTabUiState
    let currentStaff: CurrentStaffUiModel
    var isLoading: Bool = false
    var onChangeTenant: () -> Void = {}
    var onInstructionSelected: (String) -> Void = { _ in }
    var onThreadOpened: () -> Void = {}
    var onDetailClosed: () -> Void = {}
    var onLogout: () -> Void = {}

    @State private var path: [InstructionRoute] = []
    @State private var cachedInstruction: InstructionDetailUiModel?

    var body: some View {
        ZStack {
            NavigationStack(path: $path) {
                InstructionListView(
                    featuredInstruction: state.featuredInstruction,
                    otherInstructions: state.otherInstructions,
                    onInstructionSelected: onInstructionSelected
                )
                .navigationTitle("app_shell_instructions_title")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    AppShellToolbarContent(
                        currentStaff: currentStaff,
                        onChangeTenant: onChangeTenant,
                        onRequestLogout: onLogout
                    )
                }
                .navigationDestination(for: InstructionRoute.self) { route in
                    switch route {
                    case .detail:
                        if let selectedInstruction = state.selectedInstruction ?? cachedInstruction {
                            InstructionDetailView(
                                instruction: selectedInstruction,
                                onOpenThread: onThreadOpened
                            )
                            .navigationTitle("app_shell_instruction_detail_title")
                            .navigationBarTitleDisplayMode(.inline)
                        } else {
                            ContentUnavailableView(
                                "app_shell_instructions_empty",
                                systemImage: "checklist"
                            )
                        }
                    }
                }
            }

            if isLoading {
                ProgressView()
                    .controlSize(.large)
            }
        }
        .onChange(of: desiredRoutes, initial: true) { _, newRoutes in
            if path != newRoutes {
                path = newRoutes
            }
        }
        .onChange(of: selectedInstructionCacheKey, initial: true) { _, _ in
            if let instruction = state.selectedInstruction {
                cachedInstruction = instruction
            }
        }
        .onChange(of: path) { oldPath, newPath in
            guard newPath.count < oldPath.count else { return }
            let removedRoutes = oldPath.dropFirst(newPath.count).reversed()
            for route in removedRoutes {
                switch route {
                case .detail:
                    if state.selectedInstruction != nil {
                        onDetailClosed()
                    }
                }
            }
        }
    }

    private var desiredRoutes: [InstructionRoute] {
        if let instruction = state.selectedInstruction {
            return [.detail(instruction.id)]
        }
        return []
    }

    private var selectedInstructionCacheKey: String {
        guard let instruction = state.selectedInstruction else { return "" }
        let lastThreadMessage = instruction.thread.last
        return [
            instruction.id,
            instruction.threadId ?? "",
            instruction.title,
            instruction.body,
            instruction.target.id,
            instruction.target.displayName,
            instruction.priorityLabel,
            instruction.statusLabel,
            instruction.locationLabel ?? "",
            instruction.attachmentSummary ?? "",
            String(instruction.thread.count),
            lastThreadMessage?.id ?? "",
            lastThreadMessage?.body ?? "",
        ].joined(separator: "|")
    }
}

private struct InstructionListView: View {
    let featuredInstruction: InstructionSummaryUiModel?
    let otherInstructions: [InstructionSummaryUiModel]
    let onInstructionSelected: (String) -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                if let featuredInstruction {
                    AppShellInstructionCard(
                        instruction: featuredInstruction.asInstructionCardModel(),
                        identifier: "featured_instruction_card",
                        action: { onInstructionSelected(featuredInstruction.id) }
                    )
                        .padding(.horizontal, 16)
                } else if otherInstructions.isEmpty {
                    AppShellInstructionCard(
                        instruction: nil,
                        identifier: "instruction_empty_state",
                        action: nil
                    )
                        .padding(.horizontal, 16)
                }

                if !otherInstructions.isEmpty {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("app_shell_instructions_other")
                            .font(.headline)
                            .foregroundStyle(.secondary)
                            .accessibilityIdentifier("instruction_other_list")

                        VStack(spacing: 10) {
                            ForEach(otherInstructions, id: \.id) { instruction in
                                compactInstructionRow(instruction)
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                }
            }
            .padding(.vertical, 16)
        }
        .background(Color(.systemGroupedBackground))
    }

    private func compactInstructionRow(_ instruction: InstructionSummaryUiModel) -> some View {
        Button {
            onInstructionSelected(instruction.id)
        } label: {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 8) {
                    Text(instruction.title)
                        .font(.subheadline)
                        .fontWeight(.semibold)
                        .foregroundStyle(.primary)
                    Spacer()
                    Text(instruction.priorityLabel)
                        .font(.caption2)
                        .foregroundStyle(.orange)
                }

                if !instruction.preview.isEmpty {
                    Text(instruction.preview)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                        .multilineTextAlignment(.leading)
                }

                HStack(spacing: 8) {
                    Text(instruction.targetName)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Text(instruction.statusLabel)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    if instruction.unreadCount > 0 {
                        Text(AppShellLocalization.unreadBadge(count: Int(instruction.unreadCount)))
                            .font(.caption2.weight(.semibold))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 8)
                            .padding(.vertical, 3)
                            .background(.red, in: Capsule())
                            .accessibilityLabel(Text(AppShellLocalization.unreadBadge(count: Int(instruction.unreadCount))))
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .frame(minHeight: 44, alignment: .center)
            .padding(12)
            .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("instruction_row_\(instruction.id)")
    }
}

private extension InstructionSummaryUiModel {
    func asInstructionCardModel() -> InstructionCardModel {
        InstructionCardModel(
            id: id,
            title: title,
            bodyText: preview,
            targetName: targetName,
            priorityLabel: priorityLabel,
            statusLabel: statusLabel,
            locationLabel: locationLabel,
            attachmentSummary: attachmentSummary,
            unreadCount: Int(unreadCount)
        )
    }
}

private struct InstructionDetailView: View {
    let instruction: InstructionDetailUiModel
    let onOpenThread: () -> Void

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                InstructionDetailHeroCard(instruction: instruction)
                InstructionDetailBodyCard(instruction: instruction)

                Button(action: onOpenThread) {
                    Label("app_shell_instruction_open_thread", systemImage: "bubble.left.and.text.bubble.right.fill")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(instruction.threadId == nil)
                .accessibilityIdentifier("instruction_detail_open_thread_button")
            }
            .padding(20)
        }
        .background(
            LinearGradient(
                colors: [
                    Color(uiColor: .systemGroupedBackground),
                    Color(uiColor: .secondarySystemGroupedBackground)
                ],
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
        )
        .accessibilityIdentifier("instruction_detail")
    }
}

private struct InstructionDetailHeroCard: View {
    let instruction: InstructionDetailUiModel

    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 8) {
                    Text(instruction.title)
                        .font(.title2)
                        .bold()
                        .fixedSize(horizontal: false, vertical: true)
                }

                Spacer(minLength: 0)

                InstructionBadge(
                    text: instruction.statusLabel,
                    tint: statusTint(for: instruction.statusLabel)
                )
            }

            HStack(spacing: 10) {
                InstructionBadge(
                    text: instruction.target.displayName,
                    tint: .teal
                )

                if !instruction.priorityLabel.isEmpty {
                    InstructionBadge(
                        text: instruction.priorityLabel,
                        tint: .orange
                    )
                }
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 28)
                .fill(.thinMaterial)
        )
        .overlay {
            RoundedRectangle(cornerRadius: 28)
                .strokeBorder(Color.primary.opacity(0.08), lineWidth: 1)
        }
    }
}

private struct InstructionDetailBodyCard: View {
    let instruction: InstructionDetailUiModel

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text("app_shell_instruction_body_title")
                .font(.headline)

            Text(instruction.body)
                .font(.body)
                .fixedSize(horizontal: false, vertical: true)

            VStack(alignment: .leading, spacing: 12) {
                InstructionMetaRow(label: String(localized: "app_shell_instruction_meta_target"), value: instruction.target.displayName)

                if let locationLabel = instruction.locationLabel {
                    InstructionMetaRow(label: String(localized: "app_shell_instruction_meta_location"), value: locationLabel)
                }

                if let attachmentSummary = instruction.attachmentSummary {
                    InstructionMetaRow(label: String(localized: "app_shell_instruction_meta_attachments"), value: attachmentSummary)
                }
            }
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 24)
                .fill(.background)
        )
        .overlay {
            RoundedRectangle(cornerRadius: 24)
                .strokeBorder(.quaternary, lineWidth: 1)
        }
    }
}

private struct InstructionBadge: View {
    let text: String
    let tint: Color

    var body: some View {
        Text(text)
            .font(.subheadline)
            .bold()
            .padding(.horizontal, 12)
            .padding(.vertical, 8)
            .background(tint.opacity(0.15), in: Capsule())
            .foregroundStyle(tint)
    }
}

private struct InstructionMetaRow: View {
    let label: String
    let value: String

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(label)
                .font(.subheadline)
                .foregroundStyle(.secondary)

            Text(value)
                .font(.body)
        }
    }
}

private func statusTint(for label: String) -> Color {
    switch label {
    case "対応中":
        return .blue
    case "完了":
        return .green
    case "了解":
        return .teal
    default:
        return .orange
    }
}
