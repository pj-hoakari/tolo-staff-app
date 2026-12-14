import Foundation
import SharedLogic

final class SessionViewModelWrapper: ObservableObject {
    @Published var state: SessionUiState

    private let viewModel: SessionViewModel
    private var stateJob: Kotlinx_coroutines_coreJob?

    init(viewModel: SessionViewModel = KoinHelper().getSessionViewModel()) {
        self.viewModel = viewModel
        guard let initialState = viewModel.uiState.value else {
            fatalError("SessionViewModel.uiState.value was unexpectedly nil")
        }
        self.state = initialState

        self.stateJob = viewModel.observeUiState { [weak self] state in
            guard let state else { return }
            DispatchQueue.main.async {
                self?.state = state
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
        stateJob?.cancel(cause: nil)
        viewModel.clear()
    }
}
