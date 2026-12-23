import SwiftUI
import SharedLogic

struct GuestAnnouncementsView: View {
    let state: GuestAnnouncementsUiState
    let onDraftChanged: (String) -> Void
    let onSendClicked: () -> Void
    let onRevokeConfirmed: (String) -> Void
    let onRetry: () -> Void

    @State private var draft = ""
    @State private var confirmingRevokeId: String?

    var body: some View {
        List {
            Section {
                GuestAudienceBadge()
                Text("app_shell_guest_announcements_description")
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                TextField("app_shell_guest_announcement_input_label", text: $draft, axis: .vertical)
                    .lineLimit(3 ... 8)
                    .disabled(state.isSending)
                    .onChange(of: state.draft, initial: true) { _, newValue in
                        if draft != newValue {
                            draft = newValue
                        }
                    }
                    .onChange(of: draft) { _, newValue in
                        if newValue != state.draft {
                            onDraftChanged(newValue)
                        }
                    }
                    .accessibilityIdentifier("guest_announcement_input")
                Text(AppShellLocalization.guestAnnouncementLength(
                    count: Int(state.draftLength),
                    max: Int(state.maxDraftLength)
                ))
                .font(.caption)
                .foregroundStyle(state.draftLength > state.maxDraftLength ? Color.red : Color.secondary)
                if let message = state.sendErrorMessage {
                    errorText(message, identifier: "guest_announcement_send_error")
                }
                Button(action: onSendClicked) {
                    Text(state.isSending ? "app_shell_guest_announcement_sending" : "app_shell_guest_announcement_send")
                        .fontWeight(.semibold)
                        .frame(maxWidth: .infinity, minHeight: 32)
                }
                .buttonStyle(.borderedProminent)
                .disabled(!state.canSend)
                .accessibilityIdentifier("guest_announcement_send_button")
            }
            .listRowSeparator(.hidden)

            Section("app_shell_guest_announcements_sent") {
                if let message = state.revokeErrorMessage {
                    errorText(message, identifier: "guest_announcement_revoke_error")
                }
                if let message = state.loadErrorMessage {
                    errorText(message, identifier: "guest_announcements_load_error")
                    Button("app_shell_guest_announcements_retry", action: onRetry)
                        .accessibilityIdentifier("guest_announcements_retry_button")
                } else if state.announcements.isEmpty {
                    if state.isLoading {
                        ProgressView()
                            .frame(maxWidth: .infinity)
                    } else {
                        Text("app_shell_guest_announcements_empty")
                            .foregroundStyle(.secondary)
                    }
                }
                ForEach(state.announcements, id: \.id) { announcement in
                    announcementRow(announcement)
                }
            }
        }
        .accessibilityIdentifier("guest_announcements_screen")
        .alert(
            "app_shell_guest_announcement_revoke_confirm_title",
            isPresented: Binding(
                get: { confirmingRevokeId != nil },
                set: { if !$0 { confirmingRevokeId = nil } }
            ),
            presenting: confirmingRevokeId
        ) { announcementId in
            Button("app_shell_guest_announcement_revoke", role: .destructive) {
                onRevokeConfirmed(announcementId)
            }
            Button("app_shell_cancel", role: .cancel) {}
        } message: { _ in
            Text("app_shell_guest_announcement_revoke_confirm_message")
        }
    }

    private func announcementRow(_ announcement: GuestAnnouncement) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(announcement.body)
            HStack {
                if let sentAt = AppTimestampFormatter.formatOptional(announcement.sentAtLabel) {
                    Text(sentAt)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
                Spacer()
                Button(role: .destructive) {
                    confirmingRevokeId = announcement.id
                } label: {
                    Text(state.revokingId == announcement.id
                        ? "app_shell_guest_announcement_revoking"
                        : "app_shell_guest_announcement_revoke")
                        .frame(minHeight: 44)
                }
                .buttonStyle(.borderless)
                .disabled(state.revokingId != nil)
                .accessibilityIdentifier("guest_announcement_revoke_\(announcement.id)")
            }
        }
    }

    private func errorText(_ message: String, identifier: String) -> some View {
        Text(message)
            .foregroundStyle(.red)
            .accessibilityIdentifier(identifier)
    }
}

struct GuestAudienceBadge: View {
    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "globe")
                .accessibilityHidden(true)
            Text("app_shell_guest_announcements_audience")
        }
        .font(.caption.weight(.semibold))
        .foregroundStyle(.orange)
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(.orange.opacity(0.12), in: Capsule())
    }
}
