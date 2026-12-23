import SwiftUI
import SharedLogic

struct ContactsTabRootView: View {
    private enum ContactRoute: Hashable {
        case targetSelection
        case thread(String)
        case guestAnnouncements
    }

    let state: ContactsTabUiState
    let guestAnnouncements: GuestAnnouncementsUiState
    let currentStaff: CurrentStaffUiModel
    var isLoading: Bool = false
    var onChangeTenant: () -> Void = {}
    var onThreadSelected: (String) -> Void = { _ in }
    var onReportSelected: (String) -> Void = { _ in }
    var onBackToList: () -> Void = {}
    var onNewThreadStarted: () -> Void = {}
    var onTargetTypeSelected: (ContactTargetType) -> Void = { _ in }
    var onDraftChanged: (String) -> Void = { _ in }
    var onSendClicked: () -> Void = {}
    var onGuestAnnouncementsOpened: () -> Void = {}
    var onGuestAnnouncementDraftChanged: (String) -> Void = { _ in }
    var onGuestAnnouncementSendClicked: () -> Void = {}
    var onGuestAnnouncementRevokeConfirmed: (String) -> Void = { _ in }
    var onLogout: () -> Void = {}

    @State private var path: [ContactRoute] = []
    @State private var cachedThread: ContactThreadDetailUiModel?

    var body: some View {
        ZStack {
            NavigationStack(path: $path) {
                ContactThreadListView(
                    state: state,
                    onThreadSelected: onThreadSelected,
                    onGuestAnnouncementsOpened: onGuestAnnouncementsOpened
                )
                .navigationTitle("app_shell_contacts_title")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    AppShellToolbarContent(
                        currentStaff: currentStaff,
                        onChangeTenant: onChangeTenant,
                        onRequestLogout: onLogout
                    )
                    ToolbarItem(id: "contact-new-thread", placement: .topBarTrailing) {
                        Button("app_shell_contacts_new", systemImage: "square.and.pencil", action: onNewThreadStarted)
                            .accessibilityIdentifier("contact_new_thread_button")
                    }
                }
                .navigationDestination(for: ContactRoute.self) { route in
                    switch route {
                    case .targetSelection:
                        ContactTargetSelectionView(
                            state: state,
                            onTargetTypeSelected: onTargetTypeSelected
                        )
                        .navigationTitle("app_shell_contacts_select_target")
                        .navigationBarTitleDisplayMode(.inline)
                    case .thread:
                        if let thread = state.selectedThread ?? cachedThread {
                            ContactThreadDetailView(
                                thread: thread,
                                onReportSelected: onReportSelected,
                                onDraftChanged: onDraftChanged,
                                onSendClicked: onSendClicked
                            )
                            .navigationTitle(thread.title)
                            .navigationBarTitleDisplayMode(.inline)
                        } else {
                            ContentUnavailableView(
                                "app_shell_no_contacts",
                                systemImage: "message"
                            )
                        }
                    case .guestAnnouncements:
                        GuestAnnouncementsView(
                            state: guestAnnouncements,
                            onDraftChanged: onGuestAnnouncementDraftChanged,
                            onSendClicked: onGuestAnnouncementSendClicked,
                            onRevokeConfirmed: onGuestAnnouncementRevokeConfirmed,
                            onRetry: onGuestAnnouncementsOpened
                        )
                        .navigationTitle("app_shell_guest_announcements_title")
                        .navigationBarTitleDisplayMode(.inline)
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
        .onChange(of: selectedThreadCacheKey, initial: true) { _, _ in
            if let thread = state.selectedThread {
                cachedThread = thread
            }
        }
        .onChange(of: path) { oldPath, newPath in
            guard newPath.count < oldPath.count else { return }
            let removedRoutes = oldPath.dropFirst(newPath.count).reversed()
            for route in removedRoutes {
                switch route {
                case .targetSelection:
                    if state.isChoosingTargetType {
                        onBackToList()
                    }
                case .thread:
                    if state.selectedThread != nil {
                        onBackToList()
                    }
                case .guestAnnouncements:
                    if guestAnnouncements.isOpen {
                        onBackToList()
                    }
                }
            }
        }
    }

    private var desiredRoutes: [ContactRoute] {
        if state.isChoosingTargetType {
            return [.targetSelection]
        }
        if let thread = state.selectedThread {
            return [.thread(thread.id)]
        }
        if guestAnnouncements.isOpen {
            return [.guestAnnouncements]
        }
        return []
    }

    private var selectedThreadCacheKey: String {
        guard let thread = state.selectedThread else { return "" }
        let lastMessage = thread.messages.last
        return [
            thread.id,
            thread.title,
            thread.draftMessage,
            String(thread.messages.count),
            lastMessage?.id ?? "",
            lastMessage?.body ?? "",
            String(thread.canReply),
            String(thread.isFormerAssignment),
        ].joined(separator: "|")
    }
}

private struct ContactThreadListView: View {
    let state: ContactsTabUiState
    let onThreadSelected: (String) -> Void
    let onGuestAnnouncementsOpened: () -> Void

    var body: some View {
        let currentThreads = state.threads.filter { !$0.isFormerAssignment }
        List {
            Section {
                guestAnnouncementsRow
            }

            if currentThreads.isEmpty && state.formerAssignments.isEmpty {
                Section {
                    Text("app_shell_no_contacts")
                        .foregroundStyle(.secondary)
                }
            }

            if !currentThreads.isEmpty {
                Section("app_shell_contacts_current") {
                    ForEach(currentThreads, id: \.id) { thread in
                        contactThreadRow(thread)
                    }
                }
            }

            if !state.formerAssignments.isEmpty || state.threads.contains(where: \.isFormerAssignment) {
                Section("app_shell_contacts_former") {
                    ForEach(state.threads.filter(\.isFormerAssignment), id: \.id) { thread in
                        contactThreadRow(thread)
                    }
                    ForEach(state.formerAssignments, id: \.id) { assignment in
                        Text(assignment.summary)
                            .font(.footnote)
                            .foregroundStyle(.secondary)
                    }
                }
            }
        }
        .accessibilityIdentifier("contact_thread_list")
    }

    private var guestAnnouncementsRow: some View {
        Button(action: onGuestAnnouncementsOpened) {
            VStack(alignment: .leading, spacing: 6) {
                GuestAudienceBadge()
                Text("app_shell_guest_announcements_title")
                    .font(.headline)
                    .foregroundStyle(.primary)
                Text("app_shell_guest_announcements_row_description")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("guest_announcements_open")
    }

    private func contactThreadRow(_ thread: ContactThreadSummaryUiModel) -> some View {
        Button {
            onThreadSelected(thread.id)
        } label: {
            HStack(alignment: .top, spacing: 12) {
                VStack(alignment: .leading, spacing: 6) {
                    Text(thread.title)
                        .font(.headline)
                        .foregroundStyle(.primary)
                    Text(thread.lastMessagePreview)
                        .font(.subheadline)
                        .foregroundStyle(.secondary)
                        .lineLimit(2)
                }
                Spacer()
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
        .accessibilityIdentifier("contact_thread_\(thread.id)")
    }
}

private struct ContactTargetSelectionView: View {
    let state: ContactsTabUiState
    let onTargetTypeSelected: (ContactTargetType) -> Void

    private var filteredTargets: [ContactTargetUiModel] {
        guard let selectedTargetType = state.selectedTargetType else {
            return []
        }
        return state.availableTargets.filter { $0.type == selectedTargetType }
    }

    var body: some View {
        List {
            Section("app_shell_contacts_target_types") {
                targetTypeRow(String(localized: "app_shell_contacts_target_place"), systemImage: "mappin.and.ellipse", type: .place)
                targetTypeRow(String(localized: "app_shell_contacts_target_role"), systemImage: "person.2", type: .role)
                targetTypeRow(String(localized: "app_shell_contacts_target_headquarters"), systemImage: "building.2", type: .headquarters)
                targetTypeRow(String(localized: "app_shell_contacts_target_user"), systemImage: "person", type: .user)
            }

            if let selectedTargetType = state.selectedTargetType {
                Section("app_shell_contacts_target_candidates") {
                    if filteredTargets.isEmpty {
                        Text("app_shell_contacts_target_empty")
                            .foregroundStyle(.secondary)
                            .frame(minHeight: 44, alignment: .center)
                            .accessibilityIdentifier("contact_target_empty_state")
                    } else {
                        ForEach(filteredTargets, id: \.id) { target in
                            VStack(alignment: .leading, spacing: 4) {
                                Text(target.displayName)
                                if let subtitle = target.subtitle {
                                    Text(subtitle)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .frame(minHeight: 44, alignment: .center)
                            .accessibilityIdentifier("contact_target_\(target.id)")
                        }
                    }
                }
            } else {
                Section {
                    Text("app_shell_contacts_target_prompt")
                        .foregroundStyle(.secondary)
                        .frame(minHeight: 44, alignment: .center)
                        .accessibilityIdentifier("contact_target_empty_state")
                }
            }
        }
        .accessibilityIdentifier("contact_target_selection")
    }

    private func targetTypeRow(
        _ title: String,
        systemImage: String,
        type: ContactTargetType
    ) -> some View {
        let isSelected = state.selectedTargetType == type
        return Button {
            onTargetTypeSelected(type)
        } label: {
            HStack(spacing: 12) {
                Label(title, systemImage: systemImage)
                Spacer()
                if isSelected {
                    Image(systemName: "checkmark")
                        .font(.body.weight(.semibold))
                        .foregroundStyle(.tint)
                        .accessibilityHidden(true)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .frame(minHeight: 44, alignment: .center)
            .contentShape(Rectangle())
        }
        .accessibilityAddTraits(isSelected ? .isSelected : [])
        .accessibilityIdentifier("contact_target_type_\(targetTypeIdentifier(type))")
    }

    private func targetTypeIdentifier(_ type: ContactTargetType) -> String {
        switch type {
        case .place:
            return "place"
        case .role:
            return "role"
        case .headquarters:
            return "headquarters"
        case .user:
            return "user"
        }
    }
}

struct ContactThreadDetailView: View {
    let thread: ContactThreadDetailUiModel
    let onReportSelected: (String) -> Void
    let onDraftChanged: (String) -> Void
    let onSendClicked: () -> Void

    @State private var draftMessage: String = ""

    var body: some View {
        VStack(spacing: 0) {
            ScrollView {
                LazyVStack(alignment: .leading, spacing: 16) {
                    HStack {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(thread.title)
                                .font(.title3)
                                .fontWeight(.bold)
                            Text(thread.target.displayName)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        if thread.isFormerAssignment {
                            Text("app_shell_contacts_former")
                                .font(.caption)
                                .padding(.horizontal, 8)
                                .padding(.vertical, 4)
                                .background(.secondary.opacity(0.12), in: Capsule())
                        }
                    }

                    ForEach(thread.messages, id: \.id) { message in
                        ThreadMessageBubble(
                            message: message,
                            onReportSelected: onReportSelected
                        )
                    }
                }
                .padding(16)
            }
            .defaultScrollAnchor(.bottom)
            .scrollIndicators(.hidden)

            HStack {
                TextField(
                    "app_shell_contacts_message_placeholder",
                    text: $draftMessage,
                    axis: .vertical
                )
                .lineLimit(1 ... 4)
                .onChange(of: thread.id, initial: true) { _, _ in
                    if draftMessage != thread.draftMessage {
                        draftMessage = thread.draftMessage
                    }
                }
                .onChange(of: thread.draftMessage) { _, newValue in
                    if draftMessage != newValue {
                        draftMessage = newValue
                    }
                }
                .onChange(of: draftMessage) { _, newValue in
                    if newValue != thread.draftMessage {
                        onDraftChanged(newValue)
                    }
                }
                .padding(.horizontal, 14)
                .padding(.vertical, 12)
                .background(
                    RoundedRectangle(cornerRadius: 18)
                        .fill(Color(uiColor: .systemBackground))
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 18)
                        .strokeBorder(.quaternary, lineWidth: 1)
                )
                .disabled(!thread.canReply)
                .accessibilityIdentifier("contact_chat_message_input")

                Button("Send", systemImage: "paperplane.fill", action: onSendClicked)
                    .labelStyle(.iconOnly)
                    .frame(width: 44, height: 44)
                    .background(Color.accentColor, in: Circle())
                    .foregroundStyle(.white)
                    .disabled(!thread.canReply || draftMessage.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .opacity(!thread.canReply || draftMessage.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? 0.55 : 1)
                    .accessibilityIdentifier("contact_chat_send_button")
            }
            .padding()
            .background(.thinMaterial)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("contact_thread_detail")
    }
}

struct ThreadMessageBubble: View {
    let message: ThreadMessageUiModel
    let onReportSelected: (String) -> Void

    var body: some View {
        HStack {
            if message.isCurrentUser {
                Spacer(minLength: 48)
            }

            VStack(alignment: message.isCurrentUser ? .trailing : .leading, spacing: 4) {
                HStack(spacing: 6) {
                    Text(message.senderName)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    if let senderRoleLabel = message.senderRoleLabel {
                        Text(senderRoleLabel)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }

                if let reportId = message.reportId,
                   let reportTitle = message.reportTitle,
                   let reportSummary = message.reportSummary,
                   let reportAuthorName = message.reportAuthorName,
                   let reportTargetLabel = message.reportTargetLabel {
                    Button {
                        onReportSelected(reportId)
                    } label: {
                        VStack(alignment: .leading, spacing: 8) {
                            HStack {
                                Text("app_shell_report_message_label")
                                    .font(.caption)
                                    .fontWeight(.semibold)
                                    .foregroundStyle(.tint)
                                Spacer()
                                Image(systemName: "chevron.right")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                    .accessibilityHidden(true)
                            }
                            Text(reportTitle)
                                .font(.headline)
                                .foregroundStyle(.primary)
                            if let reportPriorityLabel = message.reportPriorityLabel,
                               !reportPriorityLabel.isEmpty {
                                Text(reportPriorityLabel)
                                    .font(.caption)
                                    .fontWeight(.semibold)
                                    .foregroundStyle(.orange)
                            }
                            Text(reportSummary)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                                .lineLimit(3)
                            Text(AppShellLocalization.targetAuthor(target: reportTargetLabel, author: reportAuthorName))
                                .font(.caption)
                                .foregroundStyle(.secondary)
                            if let reportTimeLabel = message.reportTimeLabel {
                                Text(AppTimestampFormatter.format(reportTimeLabel))
                                    .font(.caption2)
                                    .foregroundStyle(.secondary)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(12)
                        .background(
                            RoundedRectangle(cornerRadius: 16)
                                .fill(Color.blue.opacity(0.08))
                        )
                        .overlay(
                            RoundedRectangle(cornerRadius: 16)
                                .stroke(Color.blue.opacity(0.18), lineWidth: 1)
                        )
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("contact_report_message_\(reportId)")
                } else {
                    Text(message.body)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .foregroundStyle(
                            message.isCurrentUser
                                ? AnyShapeStyle(.white)
                                : message.isSystemEvent
                                    ? AnyShapeStyle(.secondary)
                                    : AnyShapeStyle(.primary)
                        )
                        .background(
                            RoundedRectangle(cornerRadius: 12)
                                .fill(
                                    message.isSystemEvent
                                        ? AnyShapeStyle(Color.secondary.opacity(0.12))
                                        : message.isCurrentUser
                                            ? AnyShapeStyle(Color.accentColor)
                                            : AnyShapeStyle(Color.blue.opacity(0.10))
                                )
                        )
                }

                if message.reportId == nil, let timeLabel = message.timeLabel {
                    Text(AppTimestampFormatter.format(timeLabel))
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                }
            }

            if !message.isCurrentUser {
                Spacer(minLength: 48)
            }
        }
    }
}
