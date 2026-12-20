import SwiftUI
import SharedLogic

struct ReportsTabRootView: View {
    let state: ReportsTabUiState
    let currentStaff: CurrentStaffUiModel
    var isLoading: Bool = false
    var onChangeTenant: () -> Void = {}
    var onTypeSelected: (String) -> Void = { _ in }
    var onReportSelected: (String) -> Void = { _ in }
    var onReportDetailClosed: () -> Void = {}
    var onReportThreadOpened: () -> Void = {}
    var onCommentChanged: (String) -> Void = { _ in }
    var onUrgencySelected: (String) -> Void = { _ in }
    var onSubmitted: () -> Void = {}
    var onBack: () -> Void = {}
    var onLogout: () -> Void = {}

    @State private var draftComment: String = ""
    @State private var draftUrgencyLabel: String = "通常"
    @State private var path: [ReportRoute] = []
    @State private var cachedReport: ReportDetailUiModel?

    var body: some View {
        ZStack {
            NavigationStack(path: $path) {
                reportTypeSelection
                    .navigationTitle("app_shell_reports_title")
                    .navigationBarTitleDisplayMode(.inline)
                    .toolbar {
                        AppShellToolbarContent(
                            currentStaff: currentStaff,
                            onChangeTenant: onChangeTenant,
                            onRequestLogout: onLogout
                        )
                    }
                    .navigationDestination(for: ReportRoute.self) { route in
                        switch route {
                        case .draft:
                            reportDraftInput
                                .navigationTitle("app_shell_reports_draft_title")
                                .navigationBarTitleDisplayMode(.inline)
                        case .detail:
                            if let selectedReport = state.selectedReport ?? cachedReport {
                                ReportDetailView(
                                    report: selectedReport,
                                    onOpenThread: onReportThreadOpened
                                )
                                .navigationTitle("app_shell_reports_detail_title")
                                .navigationBarTitleDisplayMode(.inline)
                            } else {
                                ContentUnavailableView(
                                    "app_shell_reports_empty",
                                    systemImage: "doc.text"
                                )
                            }
                        }
                    }
            }

            if isLoading {
                ProgressView()
                    .controlSize(.large)
            }
        }
        .onChange(of: desiredRoutes, initial: true) { _, newRoutes in
            if path != newRoutes {
                path = newRoutes
            }
        }
        .onChange(of: selectedReportCacheKey, initial: true) { _, _ in
            if let report = state.selectedReport {
                cachedReport = report
            }
        }
        .onChange(of: path) { oldPath, newPath in
            guard newPath.count < oldPath.count else { return }
            let removedRoutes = oldPath.dropFirst(newPath.count).reversed()
            for route in removedRoutes {
                switch route {
                case .draft:
                    if state.step == .draftInput {
                        onBack()
                    }
                case .detail:
                    if state.selectedReport != nil {
                        onReportDetailClosed()
                    }
                }
            }
        }
    }

    private var desiredRoutes: [ReportRoute] {
        ReportNavigation.routes(
            step: state.step,
            hasSelectedReport: state.selectedReport != nil
        )
    }

    private var selectedReportCacheKey: String {
        guard let report = state.selectedReport else { return "" }
        return [
            report.reportId,
            report.threadId,
            report.title,
            report.summary,
            report.priorityLabel,
            report.authorName,
            report.targetLabel,
            report.timeLabel ?? "",
            report.detailPlaceholderMessage,
        ].joined(separator: "|")
    }

    private var reportTypeSelection: some View {
        List {
            Section("app_shell_reports_types_section") {
                if state.reportTypes.isEmpty {
                    Text("app_shell_reports_unavailable")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(state.reportTypes, id: \.id) { type in
                        Button {
                            onTypeSelected(type.id)
                        } label: {
                            VStack(alignment: .leading, spacing: 6) {
                                Text(type.title)
                                    .font(.headline)
                                    .foregroundStyle(.primary)
                                Text(type.detailText)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .frame(minHeight: 44, alignment: .center)
                            .padding(.vertical, 6)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("report_type_\(type.id)")
                    }
                }
            }

            Section("app_shell_reports_related_section") {
                if state.isLoadingRelatedReports {
                    ProgressView("app_shell_reports_loading_related")
                } else if let reportsErrorMessage = state.reportsErrorMessage {
                    Text(reportsErrorMessage)
                        .foregroundStyle(.red)
                } else if state.relatedReports.isEmpty {
                    Text("app_shell_reports_empty")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(state.relatedReports, id: \.reportId) { report in
                        Button {
                            onReportSelected(report.reportId)
                        } label: {
                            VStack(alignment: .leading, spacing: 8) {
                                HStack(alignment: .top) {
                                    Text(report.title)
                                        .font(.headline)
                                        .foregroundStyle(.primary)
                                    Spacer()
                                    if report.isAuthoredByCurrentStaff {
                                        Text("app_shell_reports_mine")
                                            .font(.caption)
                                            .foregroundStyle(.tint)
                                    }
                                }
                                if !report.priorityLabel.isEmpty {
                                    Text(report.priorityLabel)
                                        .font(.caption)
                                        .foregroundStyle(.tint)
                                }
                                Text(report.summary)
                                    .font(.subheadline)
                                    .foregroundStyle(.secondary)
                                Text(AppShellLocalization.targetAuthor(target: report.targetLabel, author: report.authorName))
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                if let timeLabel = report.timeLabel {
                                    Text(AppTimestampFormatter.format(timeLabel))
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .frame(minHeight: 44, alignment: .center)
                            .padding(.vertical, 6)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityIdentifier("related_report_\(report.reportId)")
                    }
                }
            }
        }
        .accessibilityIdentifier("report_type_queue")
    }

    private var reportDraftInput: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text("app_shell_reports_template")
                    .font(.headline)
                Text(state.draft.templateText)
                    .foregroundStyle(.secondary)

                Text("app_shell_reports_comment")
                    .font(.headline)
                TextField(
                    "app_shell_reports_comment_placeholder",
                    text: $draftComment,
                    axis: .vertical
                )
                .textFieldStyle(.roundedBorder)
                .onChange(of: state.draft.comment, initial: true) { _, newValue in
                    if draftComment != newValue {
                        draftComment = newValue
                    }
                }
                .onChange(of: draftComment) { _, newValue in
                    if newValue != state.draft.comment {
                        onCommentChanged(newValue)
                    }
                }

                Text("app_shell_reports_urgency")
                    .font(.headline)
                Picker(
                    "app_shell_reports_urgency",
                    selection: $draftUrgencyLabel
                ) {
                    Text("app_shell_urgency_low").tag("低")
                    Text("app_shell_urgency_normal").tag("通常")
                    Text("app_shell_urgency_high").tag("高")
                    Text("app_shell_urgency_urgent").tag("緊急")
                }
                .pickerStyle(.segmented)
                .onChange(of: state.draft.urgencyLabel, initial: true) { _, newValue in
                    if draftUrgencyLabel != newValue {
                        draftUrgencyLabel = newValue
                    }
                }
                .onChange(of: draftUrgencyLabel) { _, newValue in
                    if newValue != state.draft.urgencyLabel {
                        onUrgencySelected(newValue)
                    }
                }

                if let errorMessage = trimmedText(state.reportSubmitErrorMessage) {
                    Text(errorMessage)
                        .font(.subheadline)
                        .foregroundStyle(.red)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityIdentifier("report_error_message")
                }

                if state.isSubmittingReport {
                    HStack(spacing: 8) {
                        ProgressView()
                        Text("app_shell_reports_submitting")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .accessibilityIdentifier("report_submitting_indicator")
                }

                Button(action: onSubmitted) {
                    Text("app_shell_reports_submit")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
                .disabled(state.isSubmittingReport)
                .accessibilityIdentifier("report_draft_submit_button")
            }
            .padding(16)
        }
        .accessibilityIdentifier("report_draft_input")
    }

}

private func trimmedText(_ text: String?) -> String? {
    guard let text else { return nil }
    let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
    return trimmed.isEmpty ? nil : trimmed
}

struct ReportDetailView: View {
    let report: ReportDetailUiModel
    let onOpenThread: () -> Void

    var body: some View {
        List {
            Section("app_shell_report_detail_summary_section") {
                VStack(alignment: .leading, spacing: 8) {
                    Text(report.title)
                        .font(.headline)
                        .foregroundStyle(.primary)
                        .accessibilityIdentifier("report_detail_title")
                    if !report.priorityLabel.isEmpty {
                        Text(report.priorityLabel)
                            .font(.caption)
                            .foregroundStyle(.tint)
                    }
                    Text(report.summary)
                        .font(.body)
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("report_detail_summary")
                    Text(AppShellLocalization.targetAuthor(target: report.targetLabel, author: report.authorName))
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    if let timeLabel = report.timeLabel {
                        Text(AppTimestampFormatter.format(timeLabel))
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 6)
            }

            if let placeholder = trimmedText(report.detailPlaceholderMessage) {
                Section("app_shell_report_detail_extra_section") {
                    Text(placeholder)
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("report_detail_placeholder")
                }
            }

            Section {
                Button("app_shell_report_detail_open_thread", action: onOpenThread)
                    .accessibilityIdentifier("report_detail_open_thread_button")
            }
        }
        .accessibilityIdentifier("report_detail_screen")
    }
}
