import SwiftUI
import SharedLogic

struct ReportsTabRootView: View {
    let state: ReportsTabUiState
    let currentStaff: CurrentStaffUiModel
    var onTypeSelected: (String) -> Void = { _ in }
    var onReportSelected: (String) -> Void = { _ in }
    var onReportDetailClosed: () -> Void = {}
    var onReportThreadOpened: () -> Void = {}
    var onCommentChanged: (String) -> Void = { _ in }
    var onUrgencySelected: (String) -> Void = { _ in }
    var onImageToggleChanged: (Bool) -> Void = { _ in }
    var onLocationToggleChanged: (Bool) -> Void = { _ in }
    var onSubmitted: () -> Void = {}
    var onBack: () -> Void = {}
    var onLogout: () -> Void = {}

    @State private var draftComment: String = ""
    @State private var draftUrgencyLabel: String = "通常"
    @State private var draftIncludesImage: Bool = false
    @State private var draftIncludesLocation: Bool = false
    @State private var path: [ReportRoute] = []
    @State private var cachedReport: ReportDetailUiModel?

    var body: some View {
        NavigationStack(path: $path) {
            reportTypeSelection
                .navigationTitle("app_shell_reports_title")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(id: "current-staff-header", placement: .topBarLeading) {
                        CurrentStaffHeaderIconView(currentStaff: currentStaff)
                    }
                    ToolbarItem(id: "logout-button", placement: .topBarTrailing) {
                        Button("ログアウト", systemImage: "rectangle.portrait.and.arrow.right", action: onLogout)
                            .accessibilityIdentifier("auth_logout_button")
                    }
                }
                .navigationDestination(for: ReportRoute.self) { route in
                    switch route {
                    case .draft:
                        reportDraftInput
                            .navigationTitle("報告内容入力")
                            .navigationBarTitleDisplayMode(.inline)
                    case .detail:
                        if let selectedReport = state.selectedReport ?? cachedReport {
                            ReportDetailView(
                                report: selectedReport,
                                onOpenThread: onReportThreadOpened
                            )
                            .navigationTitle("報告詳細")
                            .navigationBarTitleDisplayMode(.inline)
                        } else {
                            ContentUnavailableView(
                                "関連する報告はまだありません",
                                systemImage: "doc.text"
                            )
                        }
                    }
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
            Section("報告種別") {
                if state.reportTypes.isEmpty {
                    Text("報告機能は現在利用できません")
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

            Section("関連報告一覧") {
                if state.isLoadingRelatedReports {
                    ProgressView("関連報告を読み込んでいます")
                } else if let reportsErrorMessage = state.reportsErrorMessage {
                    Text(reportsErrorMessage)
                        .foregroundStyle(.red)
                } else if state.relatedReports.isEmpty {
                    Text("関連する報告はまだありません")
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
                                        Text("自分の報告")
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
                                Text("\(report.targetLabel) / \(report.authorName)")
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                                if let timeLabel = report.timeLabel {
                                    Text(timeLabel)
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
                Text("定型文")
                    .font(.headline)
                Text(state.draft.templateText)
                    .foregroundStyle(.secondary)

                Text("コメント")
                    .font(.headline)
                TextField(
                    "現場の状況を入力",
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

                Text("緊急度")
                    .font(.headline)
                Picker(
                    "緊急度",
                    selection: $draftUrgencyLabel
                ) {
                    Text("低").tag("低")
                    Text("通常").tag("通常")
                    Text("高").tag("高")
                    Text("緊急").tag("緊急")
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

                Toggle("画像を添付", isOn: $draftIncludesImage)
                    .onChange(of: state.draft.includesImage, initial: true) { _, newValue in
                        if draftIncludesImage != newValue {
                            draftIncludesImage = newValue
                        }
                    }
                    .onChange(of: draftIncludesImage) { _, newValue in
                        if newValue != state.draft.includesImage {
                            onImageToggleChanged(newValue)
                        }
                    }
                Toggle("位置情報を添付", isOn: $draftIncludesLocation)
                    .onChange(of: state.draft.includesLocation, initial: true) { _, newValue in
                        if draftIncludesLocation != newValue {
                            draftIncludesLocation = newValue
                        }
                    }
                    .onChange(of: draftIncludesLocation) { _, newValue in
                        if newValue != state.draft.includesLocation {
                            onLocationToggleChanged(newValue)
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
                        Text("報告を送信しています")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                    .accessibilityIdentifier("report_submitting_indicator")
                }

                Button("本部へ送信", action: onSubmitted)
                    .buttonStyle(.borderedProminent)
                    .controlSize(.large)
                    .frame(maxWidth: .infinity)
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
            Section("概要") {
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
                    Text("\(report.targetLabel) / \(report.authorName)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    if let timeLabel = report.timeLabel {
                        Text(timeLabel)
                            .font(.caption2)
                            .foregroundStyle(.secondary)
                    }
                }
                .padding(.vertical, 6)
            }

            if let placeholder = trimmedText(report.detailPlaceholderMessage) {
                Section("補足") {
                    Text(placeholder)
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("report_detail_placeholder")
                }
            }

            Section {
                Button("連絡スレッドを開く", action: onOpenThread)
                    .accessibilityIdentifier("report_detail_open_thread_button")
            }
        }
        .accessibilityIdentifier("report_detail_screen")
    }
}
