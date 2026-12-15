import SwiftUI
import SharedLogic

struct ReportsTabRootView: View {
    private enum ReportRoute: Hashable {
        case draft
        case placeSelection
        case detail
    }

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
    var onContinueToPlaceSelection: () -> Void = {}
    var onPlaceSelected: (String) -> Void = { _ in }
    var onSubmitted: () -> Void = {}
    var onBack: () -> Void = {}

    var body: some View {
        NavigationStack(path: navigationPath) {
            reportTypeSelection
                .navigationTitle("app_shell_reports_title")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(id: "current-staff-header", placement: .topBarLeading) {
                        CurrentStaffHeaderIconView(currentStaff: currentStaff)
                    }
                }
                .navigationDestination(for: ReportRoute.self) { route in
                    switch route {
                    case .draft:
                        reportDraftInput
                            .navigationTitle("報告内容入力")
                            .navigationBarTitleDisplayMode(.inline)
                    case .placeSelection:
                        reportPlaceSelection
                            .navigationTitle("対象場所")
                            .navigationBarTitleDisplayMode(.inline)
                    case .detail:
                        if let selectedReport = state.selectedReport {
                            ReportDetailView(
                                report: selectedReport,
                                onOpenThread: onReportThreadOpened
                            )
                            .navigationTitle("報告詳細")
                            .navigationBarTitleDisplayMode(.inline)
                        }
                    }
                }
        }
    }

    private var navigationPath: Binding<[ReportRoute]> {
        Binding(
            get: { navigationRoutes },
            set: { newValue in
                guard newValue.count < navigationRoutes.count else { return }
                let removedRoutes = navigationRoutes.dropFirst(newValue.count).reversed()
                for route in removedRoutes {
                    switch route {
                    case .draft, .placeSelection:
                        onBack()
                    case .detail:
                        onReportDetailClosed()
                    }
                }
            }
        )
    }

    private var navigationRoutes: [ReportRoute] {
        var routes: [ReportRoute] = []

        switch state.step {
        case .typeSelection:
            break
        case .draftInput:
            routes.append(.draft)
        case .placeSelection:
            routes.append(.draft)
            routes.append(.placeSelection)
        }

        if state.selectedReport != nil {
            routes.append(.detail)
        }

        return routes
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
                    text: Binding(
                        get: { state.draft.comment },
                        set: onCommentChanged
                    ),
                    axis: .vertical
                )
                .textFieldStyle(.roundedBorder)

                Text("緊急度")
                    .font(.headline)
                Picker(
                    "緊急度",
                    selection: Binding(
                        get: { state.draft.urgencyLabel },
                        set: onUrgencySelected
                    )
                ) {
                    Text("低").tag("低")
                    Text("通常").tag("通常")
                    Text("高").tag("高")
                    Text("緊急").tag("緊急")
                }
                .pickerStyle(.segmented)

                Toggle("画像を添付", isOn: Binding(
                    get: { state.draft.includesImage },
                    set: onImageToggleChanged
                ))
                Toggle("位置情報を添付", isOn: Binding(
                    get: { state.draft.includesLocation },
                    set: onLocationToggleChanged
                ))

                if let selectedPlaceName = state.draft.selectedPlaceName,
                   !selectedPlaceName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                    Label(selectedPlaceName, systemImage: "mappin.and.ellipse")
                        .font(.subheadline.weight(.medium))
                        .foregroundStyle(.secondary)
                        .accessibilityIdentifier("report_draft_selected_place")
                }

                if !state.availablePlaces.isEmpty {
                    Button("対象場所を選ぶ（任意）", action: onContinueToPlaceSelection)
                        .buttonStyle(.bordered)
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

    private var reportPlaceSelection: some View {
        List(state.availablePlaces, id: \.id) { place in
            Button {
                onPlaceSelected(place.id)
            } label: {
                VStack(alignment: .leading, spacing: 6) {
                    Text(place.displayName)
                        .font(.headline)
                        .foregroundStyle(.primary)
                    if let subtitle = place.subtitle {
                        Text(subtitle)
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .frame(minHeight: 44, alignment: .center)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: 8) {
                if let errorMessage = trimmedText(state.reportSubmitErrorMessage) {
                    Text(errorMessage)
                        .font(.subheadline)
                        .foregroundStyle(.red)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityIdentifier("report_error_message")
                }
                HStack(spacing: 8) {
                    if state.isSubmittingReport {
                        ProgressView()
                            .accessibilityIdentifier("report_submitting_indicator")
                    }
                    Button("本部へ送信", action: onSubmitted)
                        .buttonStyle(.borderedProminent)
                        .disabled(state.isSubmittingReport)
                        .accessibilityIdentifier("report_draft_submit_button")
                }
            }
            .padding()
            .background(.thinMaterial)
        }
        .accessibilityIdentifier("report_place_selection")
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
