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

    func onEventSelected(_ eventId: String) {
        viewModel.selectEvent(eventId: eventId)
    }

    func onRetry() {
        viewModel.retry()
    }

    deinit {
        stateJob?.cancel(cause: nil)
        viewModel.clear()
    }
}
