import SwiftUI
import SharedLogic

struct SessionRootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var wrapper = SessionViewModelWrapper()
    @StateObject private var auth = AuthCoordinatorHolder()
    @State private var deliveryWatcher = FirestoreDeliveryWatcher()

    var body: some View {
        Group {
            switch wrapper.state.phase {
            case .restoring, .loading, .authorizing, .exchangingEvent:
                SessionLoadingView(state: wrapper.state)
            case .tenantInput:
                TenantInputView(
                    state: wrapper.state,
                    onSubmit: wrapper.submitTenantUrl
                )
            case .authRequired:
                AuthRequiredView(
                    state: wrapper.state,
                    onLogin: { auth.login(tenantId: wrapper.state.tenantId) },
                    onChangeTenant: wrapper.showTenantInput
                )
            case .eventSelection:
                EventSelectionView(
                    state: wrapper.state,
                    onEventSelected: wrapper.beginEventExchange,
                    onRetry: wrapper.onRetry
                )
            case .ready:
                AppShellScreen(
                    onLogout: { auth.logout() },
                    onChangeTenant: wrapper.showTenantInput
                )
            case .error:
                SessionErrorView(
                    state: wrapper.state,
                    onRetry: wrapper.onRetry,
                    onChangeTenant: wrapper.showTenantInput
                )
            default:
                EmptyView()
            }
        }
        .task(id: wrapper.state.pendingEventId) {
            guard let eventId = wrapper.state.pendingEventId else { return }
            do {
                let token = try await auth.exchangeEventAccess(
                    tenantId: wrapper.state.tenantId,
                    eventId: eventId
                )
                wrapper.completeEventExchange(eventId, accessToken: token)
            } catch {
                wrapper.failEventExchange(error.localizedDescription)
            }
        }
        .onChange(of: deliveryWatcherKey, initial: true) { _, _ in
            updateDeliveryWatcher()
        }
        .onChange(of: scenePhase, initial: true) { _, phase in
            deliveryWatcher.setAppActive(phase == .active)
        }
        .onDisappear {
            deliveryWatcher.setAppActive(false)
            deliveryWatcher.stop()
        }
    }

    private var deliveryWatcherKey: String {
        guard wrapper.state.phase == .ready else { return "" }
        return "\(wrapper.state.tenantId)|\(wrapper.state.selectedEventId ?? "")"
    }

    private func updateDeliveryWatcher() {
        guard wrapper.state.phase == .ready,
              let eventId = wrapper.state.selectedEventId,
              !eventId.isEmpty else {
            deliveryWatcher.stop()
            return
        }
        deliveryWatcher.start(
            eventId: eventId,
            tenantId: wrapper.state.tenantId
        ) { tenantId, eventId in
            try await auth.exchangeEventAccess(tenantId: tenantId, eventId: eventId)
        }
    }
}

private struct SessionLoadingView: View {
    let state: SessionUiState

    var body: some View {
        VStack(spacing: 16) {
            ProgressView()
            Text("接続先を確認しています")
                .font(.headline)
            if !state.environmentName.isEmpty {
                Text(state.environmentName)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding()
    }
}

private struct AuthRequiredView: View {
    let state: SessionUiState
    let onLogin: () -> Void
    let onChangeTenant: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Image(systemName: "person.badge.key.fill")
                .font(.largeTitle)
                .foregroundStyle(.tint)
            Text("Tolo Staff")
                .font(.largeTitle)
                .bold()
            Text("イベントの情報を見るにはログインしてください。")
                .multilineTextAlignment(.center)
                .foregroundStyle(.secondary)
            if let error = state.errorMessage, !error.isEmpty {
                Text(error)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
            }
            Button("ログイン", action: onLogin)
                .buttonStyle(.borderedProminent)
                .disabled(state.tenantId.isEmpty)
                .accessibilityIdentifier("auth_login_button")
            Button("接続先を変更", action: onChangeTenant)
                .buttonStyle(.bordered)
                .accessibilityIdentifier("auth_change_tenant_button")
        }
        .padding()
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }
}

private struct TenantInputView: View {
    let state: SessionUiState
    let onSubmit: (String) -> Void
    @State private var tenantUrl = ""

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("https://example.trycloudflare.com", text: $tenantUrl)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .accessibilityIdentifier("tenant_input_field")
                } header: {
                    Text("接続先URL")
                } footer: {
                    Text("接続するスタックのURLを入力してください。local は単一オリジンのURL、staging はテナントのサブドメインを含むURLです。")
                }

                if let error = state.errorMessage, !error.isEmpty {
                    Section {
                        Text(error)
                            .foregroundStyle(.red)
                    }
                }

                Section {
                    Button("接続する") {
                        onSubmit(tenantUrl)
                    }
                    .disabled(tenantUrl.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    .accessibilityIdentifier("tenant_input_submit")
                }
            }
            .navigationTitle("接続先を選択")
            .navigationBarTitleDisplayMode(.inline)
            .onAppear {
                if tenantUrl.isEmpty {
                    tenantUrl = state.tenantUrlInput
                }
            }
        }
    }
}

private struct EventSelectionView: View {
    let state: SessionUiState
    let onEventSelected: (String) -> Void
    let onRetry: () -> Void

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(state.events, id: \.eventId) { event in
                        Button {
                            onEventSelected(event.eventId)
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(event.name.isEmpty ? event.eventId : event.name)
                                    .font(.headline)
                                Text(event.status.sessionLabel)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        .accessibilityIdentifier("session_event_\(event.eventId)")
                    }
                } footer: {
                    Text("担当するイベントを選ぶと、現場の情報を読み込みます。")
                }

                if let error = state.errorMessage, !error.isEmpty {
                    Section {
                        Text(error)
                            .foregroundStyle(.red)
                    }
                }

                Section {
                    Button("再読み込み", action: onRetry)
                }
            }
            .navigationTitle("イベントを選択")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

private struct SessionErrorView: View {
    let state: SessionUiState
    let onRetry: () -> Void
    let onChangeTenant: () -> Void

    var body: some View {
        VStack(spacing: 16) {
            Text(state.errorMessage ?? "接続できませんでした")
                .font(.headline)
                .multilineTextAlignment(.center)
            if !state.environmentName.isEmpty {
                Text(state.environmentName)
                    .foregroundStyle(.secondary)
            }
            Button("再試行", action: onRetry)
                .buttonStyle(.borderedProminent)
                .accessibilityIdentifier("auth_error_retry_button")
            Button("接続先を変更", action: onChangeTenant)
                .buttonStyle(.bordered)
                .accessibilityIdentifier("auth_error_change_tenant_button")
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding()
    }
}

private extension TenantEventStatus {
    var sessionLabel: String {
        switch self {
        case .draft: return "下書き"
        case .open: return "公開中"
        case .locked: return "ロック中"
        case .closed: return "終了"
        case .archived: return "アーカイブ"
        default: return "不明"
        }
    }
}
