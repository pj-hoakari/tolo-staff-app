import SwiftUI
import SharedLogic

struct SessionRootView: View {
    @StateObject private var wrapper = SessionViewModelWrapper()

    var body: some View {
        Group {
            switch wrapper.state.phase {
            case .loading:
                SessionLoadingView(state: wrapper.state)
            case .eventSelection:
                EventSelectionView(
                    state: wrapper.state,
                    onEventSelected: wrapper.onEventSelected,
                    onRetry: wrapper.onRetry
                )
            case .ready:
                AppShellScreen()
            case .error:
                SessionErrorView(
                    state: wrapper.state,
                    onRetry: wrapper.onRetry
                )
            default:
                EmptyView()
            }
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
