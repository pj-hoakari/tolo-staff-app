import FirebaseAuth
import FirebaseFirestore
import Foundation
import SharedLogic
import os

/// Keeps a Firestore snapshot listener on
/// `deliveryNotifications/{eventId}.latestDeliveryId` alive while an event is
/// selected.
///
/// The Firebase custom token and the event access token are both short-lived,
/// so the watcher reissues them, signs in again and recreates the listener
/// before either expires. Tokens are never written to the log.
@MainActor
final class FirestoreDeliveryWatcher {
    typealias EventAccessRefresher = @MainActor (_ tenantId: String, _ eventId: String) async throws -> String

    private static let collectionName = "deliveryNotifications"
    private static let latestDeliveryIdField = "latestDeliveryId"
    private static let refreshLeeway: TimeInterval = 60
    private static let minimumRefreshDelay: TimeInterval = 5
    private static let defaultEventAccessLifetime: TimeInterval = 15 * 60
    private static let initialRetryDelay: TimeInterval = 1
    private static let maximumRetryDelay: TimeInterval = 30
    private static let fallbackRefreshInterval: TimeInterval = 25

    private let tokenIssuer: FirestoreTokenIssuer
    private let notifier: FirestoreOperationsChangeNotifier
    private let operationsSession: OperationsSession
    private let connectionReporter: ConnectionStateReporter
    private let logger = Logger(
        subsystem: Bundle.main.bundleIdentifier ?? "ToloStaff",
        category: "FirestoreDeliveryWatcher"
    )

    private struct ConnectionReport {
        let connected: Bool
        let scope: OperationsScope
    }

    nonisolated(unsafe) private var runTask: Task<Void, Never>?
    nonisolated(unsafe) private var fallbackTask: Task<Void, Never>?
    nonisolated(unsafe) private var listener: ListenerRegistration?
    private var listenerGeneration = 0
    private var eventAccessExpiresAt: Date?
    private var activeEventId: String?
    private var isAppActive = false
    private var isListenerConnected = false
    private var watchedScope: OperationsScope?
    private var reportedConnectionStates: [String: Bool] = [:]
    private var lastRequestedConnectionStates: [String: Bool] = [:]
    private var pendingConnectionReports: [ConnectionReport] = []
    nonisolated(unsafe) private var connectionReportTask: Task<Void, Never>?
    private var connectionReportGeneration = 0

    init(
        tokenIssuer: FirestoreTokenIssuer = KoinHelper().getFirestoreTokenIssuer(),
        notifier: FirestoreOperationsChangeNotifier = KoinHelper().getFirestoreOperationsChangeNotifier(),
        operationsSession: OperationsSession = KoinHelper().getOperationsSession(),
        connectionReporter: ConnectionStateReporter = KoinHelper().getConnectionStateReporter()
    ) {
        self.tokenIssuer = tokenIssuer
        self.notifier = notifier
        self.operationsSession = operationsSession
        self.connectionReporter = connectionReporter
    }

    func setAppActive(_ isActive: Bool) {
        guard isAppActive != isActive else { return }
        isAppActive = isActive
        updateReportedConnectionState()
    }

    func start(
        eventId: String,
        tenantId: String,
        refreshEventAccess: @escaping EventAccessRefresher
    ) {
        let eventId = eventId.trimmingCharacters(in: .whitespacesAndNewlines)
        let tenantId = tenantId.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !eventId.isEmpty, !tenantId.isEmpty, !eventId.contains("/") else {
            stop()
            return
        }
        if activeEventId == eventId, watchedScope?.tenantId == tenantId, runTask != nil {
            return
        }

        stop()
        let currentScope = operationsSession.current
        watchedScope = OperationsScope(
            eventId: eventId,
            eventName: currentScope.eventName,
            tenantId: tenantId,
            tenantAccessToken: currentScope.tenantAccessToken,
            accessToken: currentScope.accessToken,
            venueName: currentScope.venueName,
            eventStartsAtIso: currentScope.eventStartsAtIso,
            eventEndsAtIso: currentScope.eventEndsAtIso
        )
        activeEventId = eventId
        updateReportedConnectionState()
        runTask = Task { [weak self] in
            guard let self else { return }
            await self.runLoop(
                eventId: eventId,
                tenantId: tenantId,
                refreshEventAccess: refreshEventAccess
            )
        }
        fallbackTask = Task { [weak self] in
            await self?.runFallbackLoop()
        }
        logger.info("Started Firestore delivery watcher: eventId=\(eventId, privacy: .public)")
    }

    func stop() {
        if let activeEventId {
            logger.info("Stopping Firestore delivery watcher: eventId=\(activeEventId, privacy: .public)")
        }
        runTask?.cancel()
        runTask = nil
        fallbackTask?.cancel()
        fallbackTask = nil
        connectionReportTask?.cancel()
        connectionReportTask = nil
        connectionReportGeneration += 1
        listener?.remove()
        listener = nil
        eventAccessExpiresAt = nil
        if activeEventId != nil {
            notifier.onDisconnected()
        }
        activeEventId = nil
        isListenerConnected = false
        updateReportedConnectionState()
        watchedScope = nil
    }

    deinit {
        runTask?.cancel()
        fallbackTask?.cancel()
        connectionReportTask?.cancel()
        listener?.remove()
    }

    private func runFallbackLoop() async {
        while !Task.isCancelled {
            try? await Task.sleep(for: .seconds(Self.fallbackRefreshInterval))
            guard !Task.isCancelled else { return }
            guard isAppActive, !isListenerConnected, let eventId = activeEventId else { continue }
            notifier.onFallbackRefresh()
            logger.info(
                "Firestore listener unavailable; emitted fallback refresh: eventId=\(eventId, privacy: .public)"
            )
        }
    }

    private func runLoop(
        eventId: String,
        tenantId: String,
        refreshEventAccess: @escaping EventAccessRefresher
    ) async {
        var retryDelay = Self.initialRetryDelay

        while !Task.isCancelled {
            do {
                try await connectOnce(
                    eventId: eventId,
                    tenantId: tenantId,
                    refreshEventAccess: refreshEventAccess
                )
                retryDelay = Self.initialRetryDelay
            } catch is CancellationError {
                break
            } catch {
                guard !Task.isCancelled else { break }
                notifier.onDisconnected()
                setListenerConnected(false)
                logger.warning(
                    "Firestore delivery watcher failed: eventId=\(eventId, privacy: .public), retryIn=\(retryDelay)s, error=\(error.localizedDescription, privacy: .public)"
                )
                try? await Task.sleep(for: .seconds(retryDelay))
                retryDelay = min(retryDelay * 2, Self.maximumRetryDelay)
            }
        }

        listener?.remove()
        listener = nil
    }

    private func connectOnce(
        eventId: String,
        tenantId: String,
        refreshEventAccess: @escaping EventAccessRefresher
    ) async throws {
        try Task.checkCancellation()

        if eventAccessExpiresAt == nil {
            eventAccessExpiresAt = Self.expiration(
                ofJWT: operationsSession.current.accessToken
            )
        }
        if needsEventAccessRefresh {
            let token = try await refreshEventAccess(tenantId, eventId)
            try Task.checkCancellation()
            operationsSession.updateEventAccessToken(token: token)
            if let scope = watchedScope, scope.eventId == eventId {
                watchedScope = OperationsScope(
                    eventId: scope.eventId,
                    eventName: scope.eventName,
                    tenantId: scope.tenantId,
                    tenantAccessToken: scope.tenantAccessToken,
                    accessToken: token,
                    venueName: scope.venueName,
                    eventStartsAtIso: scope.eventStartsAtIso,
                    eventEndsAtIso: scope.eventEndsAtIso
                )
            }
            eventAccessExpiresAt = Self.expiration(ofJWT: token)
                ?? Date().addingTimeInterval(Self.defaultEventAccessLifetime)
            logger.info(
                "Refreshed event access for Firestore: eventId=\(eventId, privacy: .public), expiresAt=\(self.eventAccessExpiresAt?.description ?? "unknown", privacy: .public)"
            )
        }

        let token = try await tokenIssuer.issue(eventId: eventId)
        try Task.checkCancellation()
        try await signIn(withCustomToken: token.customToken)

        let firestoreExpiry = Date(
            timeIntervalSince1970: TimeInterval(token.expiresAtEpochSeconds)
        )
        let refreshAt = min(firestoreExpiry, eventAccessExpiresAt ?? firestoreExpiry)
            .addingTimeInterval(-Self.refreshLeeway)
        let refreshDelay = max(
            refreshAt.timeIntervalSinceNow,
            Self.minimumRefreshDelay
        )

        logger.info(
            "Listening for delivery notifications: eventId=\(eventId, privacy: .public), refreshIn=\(Int(refreshDelay))s"
        )

        let (signals, continuation) = AsyncStream<Result<Void, Error>>.makeStream()
        var connected = false
        listener?.remove()
        listener = nil
        listenerGeneration += 1
        let generation = listenerGeneration
        let registration = Firestore.firestore()
            .collection(Self.collectionName)
            .document(eventId)
            .addSnapshotListener { [weak self] snapshot, error in
                Task { @MainActor in
                    guard let self,
                          self.activeEventId == eventId,
                          self.listenerGeneration == generation else { return }
                    if let error {
                        self.setListenerConnected(false)
                        self.logger.warning(
                            "Firestore listener failed: eventId=\(eventId, privacy: .public), error=\(error.localizedDescription, privacy: .public)"
                        )
                        continuation.yield(.failure(error))
                        return
                    }
                    if !connected {
                        connected = true
                        self.notifier.onConnected()
                        self.setListenerConnected(true)
                    }
                    guard let snapshot, snapshot.exists else { return }
                    guard let latestDeliveryId = snapshot.data()?[Self.latestDeliveryIdField] as? String,
                          !latestDeliveryId.isEmpty else {
                        return
                    }
                    self.notifier.onLatestDeliveryId(latestDeliveryId: latestDeliveryId)
                }
            }
        listener = registration

        defer {
            registration.remove()
            if listenerGeneration == generation {
                listener = nil
            }
            continuation.finish()
        }

        let refreshTask = Task {
            try? await Task.sleep(for: .seconds(refreshDelay))
            continuation.yield(.success(()))
        }
        defer { refreshTask.cancel() }

        try await withTaskCancellationHandler {
            for await result in signals {
                if case .failure(let error) = result {
                    throw error
                }
                break
            }
        } onCancel: {
            continuation.finish()
        }
        try Task.checkCancellation()
    }

    private var needsEventAccessRefresh: Bool {
        guard let eventAccessExpiresAt else { return true }
        return eventAccessExpiresAt.timeIntervalSinceNow <= Self.refreshLeeway
    }

    private func setListenerConnected(_ isConnected: Bool) {
        guard isListenerConnected != isConnected else { return }
        isListenerConnected = isConnected
        updateReportedConnectionState()
    }

    private func updateReportedConnectionState() {
        guard let scope = watchedScope, scope.isBound else { return }
        // Android reports connected while the app is in the foreground with a
        // bound event scope; fallback refreshes keep updates flowing when the
        // Firestore listener itself is unavailable.
        let desired = isAppActive && activeEventId != nil
        enqueueConnectionReport(connected: desired, scope: scope)
    }

    private func enqueueConnectionReport(connected: Bool, scope: OperationsScope) {
        let key = connectionScopeKey(scope)
        if lastRequestedConnectionStates[key] == connected {
            return
        }
        lastRequestedConnectionStates[key] = connected
        pendingConnectionReports.removeAll { connectionScopeKey($0.scope) == key }
        pendingConnectionReports.append(ConnectionReport(connected: connected, scope: scope))
        startConnectionReportLoopIfNeeded()
    }

    private func startConnectionReportLoopIfNeeded() {
        guard connectionReportTask == nil else { return }
        connectionReportGeneration += 1
        let generation = connectionReportGeneration
        connectionReportTask = Task { @MainActor [weak self] in
            await self?.runConnectionReportLoop(generation: generation)
        }
    }

    private func runConnectionReportLoop(generation: Int) async {
        defer {
            if connectionReportGeneration == generation {
                connectionReportTask = nil
            }
        }
        while !Task.isCancelled {
            guard !pendingConnectionReports.isEmpty else { return }
            var report = pendingConnectionReports.removeFirst()
            let key = connectionScopeKey(report.scope)
            if let latestScope = watchedScope, connectionScopeKey(latestScope) == key {
                report = ConnectionReport(connected: report.connected, scope: latestScope)
            }
            if reportedConnectionStates[key] == report.connected {
                continue
            }
            let success = await Self.reportConnectionState(
                connected: report.connected,
                scope: report.scope,
                reporter: connectionReporter,
                logger: logger
            )
            if Task.isCancelled {
                return
            }
            if success {
                reportedConnectionStates[key] = report.connected
            } else {
                reportedConnectionStates.removeValue(forKey: key)
                guard let latestScope = watchedScope,
                      connectionScopeKey(latestScope) == key else {
                    lastRequestedConnectionStates.removeValue(forKey: key)
                    continue
                }
                if !pendingConnectionReports.contains(where: { connectionScopeKey($0.scope) == key }) {
                    pendingConnectionReports.insert(
                        ConnectionReport(connected: report.connected, scope: latestScope),
                        at: 0
                    )
                }
                try? await Task.sleep(for: .seconds(5))
            }
        }
    }

    private func connectionScopeKey(_ scope: OperationsScope) -> String {
        "\(scope.tenantId)|\(scope.eventId)"
    }

    private static func reportConnectionState(
        connected: Bool,
        scope: OperationsScope,
        reporter: ConnectionStateReporter,
        logger: Logger
    ) async -> Bool {
        for attempt in 1...2 {
            do {
                if connected {
                    try await reporter.reportConnectedFor(scope: scope)
                } else {
                    try await reporter.reportDisconnectedFor(scope: scope)
                }
                return true
            } catch {
                logger.warning(
                    "Failed to report connection state: connected=\(connected, privacy: .public), eventId=\(scope.eventId, privacy: .public), attempt=\(attempt), error=\(error.localizedDescription, privacy: .public)"
                )
                if attempt < 2 {
                    try? await Task.sleep(for: .seconds(2))
                }
            }
        }
        return false
    }

    private func signIn(withCustomToken token: String) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            Auth.auth().signIn(withCustomToken: token) { _, error in
                if let error {
                    continuation.resume(throwing: error)
                } else {
                    continuation.resume()
                }
            }
        }
    }

    private static func expiration(ofJWT token: String) -> Date? {
        let segments = token.split(separator: ".")
        guard segments.count > 1 else { return nil }
        var payload = String(segments[1])
            .replacingOccurrences(of: "-", with: "+")
            .replacingOccurrences(of: "_", with: "/")
        let remainder = payload.count % 4
        if remainder > 0 {
            payload += String(repeating: "=", count: 4 - remainder)
        }
        guard let data = Data(base64Encoded: payload),
              let object = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let expiresAt = object["exp"] as? NSNumber else {
            return nil
        }
        return Date(timeIntervalSince1970: expiresAt.doubleValue)
    }
}
