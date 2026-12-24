import SwiftUI
import SharedLogic

@MainActor
private final class DeliveryWatcherHolder: ObservableObject {
    let watcher: FirestoreDeliveryWatcher

    init() {
        self.watcher = FirestoreDeliveryWatcher()
    }
}

struct SessionRootView: View {
    @Environment(\.scenePhase) private var scenePhase
    @StateObject private var wrapper = SessionViewModelWrapper()
    @StateObject private var auth = AuthCoordinatorHolder()
    @StateObject private var deliveryWatcherHolder = DeliveryWatcherHolder()
    private var deliveryWatcher: FirestoreDeliveryWatcher { deliveryWatcherHolder.watcher }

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
                    onRetry: wrapper.onRetry,
                    onLogout: { auth.logout() },
                    onChangeTenant: wrapper.showTenantInput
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
                    onLogout: { auth.logout() },
                    onChangeTenant: wrapper.showTenantInput
                )
            default:
                EmptyView()
            }
        }
        .task(id: eventExchangeTaskId) {
            guard let eventId = wrapper.state.pendingEventId, !eventId.isEmpty else { return }
            let tenantId = wrapper.state.tenantId
            do {
                let token = try await auth.exchangeEventAccess(
                    tenantId: tenantId,
                    eventId: eventId
                )
                guard !Task.isCancelled else { return }
                wrapper.completeEventExchange(eventId, accessToken: token)
            } catch is CancellationError {
                return
            } catch {
                guard !Task.isCancelled else { return }
                wrapper.failEventExchange(error.localizedDescription)
            }
        }
        .task(id: wrapper.state.phase == .ready) {
            guard wrapper.state.phase == .ready else { return }
            await PushNotificationAppDelegate.requestAuthorization()
        }
        .onChange(of: wrapper.state.tenantResolved, initial: true) { _, resolved in
            guard resolved else { return }
            auth.restore(tenantId: wrapper.state.tenantId)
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

    private var eventExchangeTaskId: String {
        "\(wrapper.state.tenantId)|\(wrapper.state.pendingEventId ?? "")"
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
            Text(loadingMessage)
                .font(.headline)
            if !state.environmentName.isEmpty {
                Text(state.environmentName)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding()
    }

    private var loadingMessage: String {
        switch state.phase {
        case .restoring:
            return "ログイン状態を確認しています"
        case .authorizing:
            return "ログインを完了しています"
        case .exchangingEvent:
            return "イベントへの接続を準備しています"
        case .loading:
            return "接続先とイベント情報を読み込んでいます"
        default:
            return "読み込んでいます"
        }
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

    private var trimmedTenantUrl: String {
        tenantUrl.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    TextField("https://example.trycloudflare.com", text: $tenantUrl)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                        .keyboardType(.URL)
                        .textContentType(.URL)
                        .submitLabel(.go)
                        .onSubmit {
                            submitIfPossible()
                        }
                        .onChange(of: state.tenantUrlInput) { _, newValue in
                            if tenantUrl != newValue {
                                tenantUrl = newValue
                            }
                        }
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
                        submitIfPossible()
                    }
                    .disabled(trimmedTenantUrl.isEmpty)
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

    private func submitIfPossible() {
        guard !trimmedTenantUrl.isEmpty else { return }
        onSubmit(tenantUrl)
    }
}

private struct EventSelectionView: View {
    let state: SessionUiState
    let onEventSelected: (String) -> Void
    let onRetry: () -> Void
    let onLogout: () -> Void
    let onChangeTenant: () -> Void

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
                                    .foregroundStyle(.primary)
                                Text(event.status.sessionLabel)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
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
                        .accessibilityIdentifier("session_event_retry_button")
                    Button("接続先を変更", action: onChangeTenant)
                        .accessibilityIdentifier("session_event_change_tenant_button")
                    Button("ログアウト", role: .destructive, action: onLogout)
                        .accessibilityIdentifier("session_event_logout_button")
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
    let onLogout: () -> Void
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
            Button("ログアウト", role: .destructive, action: onLogout)
                .buttonStyle(.bordered)
                .accessibilityIdentifier("auth_error_logout_button")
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
