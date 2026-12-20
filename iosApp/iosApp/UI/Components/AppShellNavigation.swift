import SharedLogic

enum ReportRoute: Hashable {
    case draft
    case detail
}

enum ReportNavigation {
    /// Keeps report destinations mutually exclusive so the navigation stack can
    /// never contain both the draft form and a report detail screen at once.
    static func routes(step: ReportFlowStep, hasSelectedReport: Bool) -> [ReportRoute] {
        if hasSelectedReport {
            return [.detail]
        }
        switch step {
        case .draftInput:
            return [.draft]
        case .typeSelection:
            return []
        default:
            return []
        }
    }
}
