import Foundation
import SharedLogic

@MainActor
final class AuthCoordinatorHolder: ObservableObject {
    let coordinator: IOSOidcCoordinator

    init() {
        let coordinator = IOSOidcCoordinator()
        self.coordinator = coordinator
        coordinator.restore()
    }

    init(coordinator: IOSOidcCoordinator) {
        self.coordinator = coordinator
        coordinator.restore()
    }

    func restore(tenantId: String? = nil) {
        coordinator.restore(tenantId: tenantId)
    }

    func login(tenantId: String) {
        coordinator.login(tenantId: tenantId)
    }

    func exchangeEventAccess(tenantId: String, eventId: String) async throws -> String {
        try await coordinator.exchangeEventAccess(tenantId: tenantId, eventId: eventId)
    }

    func logout() {
        coordinator.logout()
    }
}
