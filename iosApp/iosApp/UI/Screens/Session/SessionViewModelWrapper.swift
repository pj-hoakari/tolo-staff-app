import Combine
import Foundation
import SharedLogic

extension SessionUiState {
    var tenantResolved: Bool {
        !tenantId.isEmpty && phase != .tenantInput
    }
}

@MainActor
final class SessionViewModelWrapper: ObservableObject {
    @Published var state: SessionUiState

    private let viewModel: SessionViewModel
    private var stateTask: Task<Void, Never>?

    init(viewModel: SessionViewModel = KoinHelper().getSessionViewModel()) {
        self.viewModel = viewModel
        self.state = viewModel.uiState.value ?? SessionUiState(
            phase: .loading,
            environmentName: "",
            tenantSubdomain: "",
            tenantId: "",
            tenantUrlInput: "",
            events: [],
            selectedEventId: nil,
            pendingEventId: nil,
            errorMessage: nil
        )

        self.stateTask = Task { @MainActor [weak self] in
            for await next in viewModel.uiState {
                guard !Task.isCancelled else { return }
                guard let self, let next else { continue }
                self.state = next
            }
        }
    }

    func beginEventExchange(_ eventId: String) {
        viewModel.beginEventExchange(eventId: eventId)
    }

    func completeEventExchange(_ eventId: String, accessToken: String) {
        viewModel.completeEventExchange(eventId: eventId, accessToken: accessToken)
    }

    func failEventExchange(_ message: String) {
        viewModel.failEventExchange(message: message)
    }

    func onRetry() {
        viewModel.retry()
    }

    func showTenantInput() {
        viewModel.showTenantInput()
    }

    func submitTenantUrl(_ tenantUrl: String) {
        viewModel.submitTenantUrl(input: tenantUrl)
    }

    deinit {
        stateTask?.cancel()
        viewModel.clear()
    }
}
