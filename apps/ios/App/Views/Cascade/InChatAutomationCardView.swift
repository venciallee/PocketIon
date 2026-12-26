import SwiftUI
import AntigravityData

/// Matches live automations referenced inside an assistant message (UE `v2-ds-auto-cards`).
enum InChatAutomationMatcher {
    static func matchedAutomations(
        in prose: String,
        from automations: [AutomationItem],
        maxCount: Int = 2
    ) -> [AutomationItem] {
        guard !prose.isEmpty, !automations.isEmpty else { return [] }
        let lowerProse = prose.lowercased()
        var matched: [AutomationItem] = []
        var seen = Set<String>()
        for item in automations {
            guard !seen.contains(item.id) else { continue }
            let trimmedTitle = item.title.trimmingCharacters(in: .whitespacesAndNewlines)
            let matchesId = item.id.count >= 6 && lowerProse.contains(item.id.lowercased())
            let matchesTitle = trimmedTitle.count >= 4 && lowerProse.contains(trimmedTitle.lowercased())
            if matchesId || matchesTitle {
                matched.append(item)
                seen.insert(item.id)
                if matched.count >= maxCount { break }
            }
        }
        return matched
    }
}

/// Interactive in-chat automation card matching UE `v2-ds-auto-cards` (Antigravity 2.42.0 parity):
/// Off (Turn on · Edit), On (Next run · Run now · switch), Running (live line · Open run · Cancel),
/// Failed (reason · Retry · Edit).
struct InChatAutomationCardView: View {
    let item: AutomationItem
    let store: AntigravitySessionStore
    let lang: AppLanguage
    @State private var isStartingLocally = false

    private enum CardVisualState {
        case off
        case on
        case starting
        case running
        case failed
    }

    private var visualState: CardVisualState {
        if isStartingLocally && !item.isRunningNow {
            return .starting
        }
        if item.isRunningNow {
            return .running
        }
        if let err = item.lastError?.trimmingCharacters(in: .whitespacesAndNewlines), !err.isEmpty {
            return .failed
        }
        return item.isEnabled ? .on : .off
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            // Header: violet clock badge · title + schedule · state pill
            HStack(alignment: .top, spacing: 12) {
                ZStack {
                    RoundedRectangle(cornerRadius: 9, style: .continuous)
                        .fill(Color.purple.opacity(0.16))
                        .frame(width: 34, height: 34)
                    Image(systemName: "clock.fill")
                        .font(.system(size: 15, weight: .semibold))
                        .foregroundStyle(Color.purple)
                }

                VStack(alignment: .leading, spacing: 2) {
                    Text(item.title)
                        .font(.system(size: 15.5, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)

                    Text(scheduleLine)
                        .font(.system(size: 13).monospacedDigit())
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }

                Spacer(minLength: 6)

                statePill
            }

            if !promptPreview.isEmpty {
                Text(promptPreview)
                    .font(.system(size: 13.5))
                    .foregroundStyle(AntigravityTheme.inkReading.opacity(0.88))
                    .lineLimit(2)
            }

            statusLine

            actionRow
                .padding(.top, 2)
        }
        .padding(.horizontal, 14)
        .padding(.top, 14)
        .padding(.bottom, 12)
        .background(AntigravityTheme.surfaceCard)
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                .stroke(AntigravityTheme.glassHairline, lineWidth: 1)
        )
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        .onChange(of: item.isRunningNow) { _, running in
            if running {
                isStartingLocally = false
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-inchat-automation-\(item.id)")
    }

    private var scheduleLine: String {
        let base = item.scheduleSummary.trimmingCharacters(in: .whitespacesAndNewlines)
        let slug = item.projectSlug.trimmingCharacters(in: .whitespacesAndNewlines)
        if !base.isEmpty && !slug.isEmpty && !base.localizedCaseInsensitiveContains(slug) {
            return "\(base) · \(slug)"
        }
        return base.isEmpty ? slug : base
    }

    private var promptPreview: String {
        let p = item.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        return p.isEmpty ? item.descriptionText.trimmingCharacters(in: .whitespacesAndNewlines) : p
    }

    @ViewBuilder
    private var statePill: some View {
        switch visualState {
        case .off:
            Text(lang.t("Off", "已关闭"))
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, 9)
                .frame(minHeight: 24)
                .background(AntigravityTheme.surfaceElevated)
                .clipShape(Capsule())
        case .on:
            HStack(spacing: 5) {
                Circle()
                    .fill(Color(red: 0.06, green: 0.73, blue: 0.51))
                    .frame(width: 6, height: 6)
                Text(lang.t("On", "已开启"))
            }
            .font(.system(size: 12.5, weight: .semibold))
            .foregroundStyle(Color(red: 0.06, green: 0.73, blue: 0.51))
            .padding(.horizontal, 9)
            .frame(minHeight: 24)
            .background(Color(red: 0.06, green: 0.73, blue: 0.51).opacity(0.14))
            .clipShape(Capsule())
        case .starting, .running:
            HStack(spacing: 5) {
                ProgressView()
                    .controlSize(.mini)
                Text((visualState == .starting ? AutomationRunStatus.starting : .running).localizedTitle(for: lang))
            }
            .font(.system(size: 12.5, weight: .semibold))
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, 9)
            .frame(minHeight: 24)
            .background(AntigravityTheme.surfaceElevated)
            .clipShape(Capsule())
        case .failed:
            Text(AutomationRunStatus.failed.localizedTitle(for: lang))
                .font(.system(size: 12.5, weight: .semibold))
                .foregroundStyle(Color(red: 0.94, green: 0.34, blue: 0.34))
                .padding(.horizontal, 9)
                .frame(minHeight: 24)
                .background(Color(red: 0.94, green: 0.34, blue: 0.34).opacity(0.14))
                .clipShape(Capsule())
        }
    }

    @ViewBuilder
    private var statusLine: some View {
        switch visualState {
        case .off:
            Text(lang.t("Created by the agent · not scheduled yet", "由 Agent 创建 · 尚未启用定时运行"))
                .font(.system(size: 13))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .on:
            let next = item.nextRunText.trimmingCharacters(in: .whitespacesAndNewlines)
            Text(next.isEmpty ? lang.t("Scheduled", "已启用定时运行") : lang.t("Next run \(next)", "下次运行 \(next)"))
                .font(.system(size: 13).monospacedDigit())
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .starting:
            Text(PocketIonComputerWords.fill(lang.t("Starting on {name}…", "正在 {name} 上启动…"), store.automationComputerName(item), lang))
                .font(.system(size: 13))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .running:
            Text(PocketIonComputerWords.fill(lang.t("Running on {name}…", "正在 {name} 上运行…"), store.automationComputerName(item), lang))
                .font(.system(size: 13))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .failed:
            Text(item.lastError ?? lang.t("Last run failed", "上次运行失败"))
                .font(.system(size: 13))
                .foregroundStyle(Color(red: 0.94, green: 0.34, blue: 0.34))
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder
    private var actionRow: some View {
        HStack(spacing: 8) {
            switch visualState {
            case .off:
                Button {
                    AntigravityHaptics.selection()
                    store.resumeAutomation(item.id)
                } label: {
                    Text(lang.t("Turn on", "开启"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 14)
                        .frame(height: 36)
                        .background(AntigravityTheme.accentPrimary)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    AntigravityHaptics.selection()
                    store.openAutomationEdit(item.id)
                } label: {
                    Text(PocketIonWords.edit(lang))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 14)
                        .frame(height: 36)
                        .background(AntigravityTheme.surfaceElevated)
                        .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Spacer()

            case .on:
                Button {
                    AntigravityHaptics.selection()
                    isStartingLocally = true
                    store.triggerAutomationNow(item.id)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "play.fill")
                            .font(.system(size: 12, weight: .semibold))
                        Text(PocketIonWords.runNow(lang))
                    }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 14)
                    .frame(height: 36)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Spacer()

                Toggle(
                    "",
                    isOn: Binding(
                        get: { item.isEnabled },
                        set: { enabled in
                            AntigravityHaptics.selection()
                            if enabled {
                                store.resumeAutomation(item.id)
                            } else {
                                store.pauseAutomation(item.id)
                            }
                        }
                    )
                )
                .labelsHidden()
                .tint(Color(red: 0.06, green: 0.73, blue: 0.51))

            case .starting, .running:
                Button {
                    AntigravityHaptics.selection()
                    if let cid = item.lastRunCascadeId, !cid.isEmpty {
                        store.selectCascade(cid)
                    } else {
                        store.openAutomationDetail(item.id)
                    }
                } label: {
                    Text(lang.t("Open run", "查看运行"))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 10)
                        .frame(height: 36)
                }
                .buttonStyle(.plain)

                Spacer()

                Button {
                    AntigravityHaptics.selection()
                    isStartingLocally = false
                    if let cid = item.lastRunCascadeId, !cid.isEmpty {
                        store.stopCascadeStreaming(cid)
                    } else {
                        store.pauseAutomation(item.id)
                    }
                } label: {
                    Text(PocketIonWords.cancel(lang))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(Color(red: 0.94, green: 0.34, blue: 0.34))
                        .padding(.horizontal, 10)
                        .frame(height: 36)
                }
                .buttonStyle(.plain)

            case .failed:
                Button {
                    AntigravityHaptics.selection()
                    isStartingLocally = true
                    store.triggerAutomationNow(item.id)
                } label: {
                    HStack(spacing: 6) {
                        Image(systemName: "arrow.clockwise")
                            .font(.system(size: 12.5, weight: .semibold))
                        Text(PocketIonWords.retry(lang))
                    }
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .padding(.horizontal, 14)
                    .frame(height: 36)
                    .background(AntigravityTheme.surfaceElevated)
                    .clipShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    AntigravityHaptics.selection()
                    store.openAutomationEdit(item.id)
                } label: {
                    Text(PocketIonWords.edit(lang))
                        .font(.system(size: 14, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.horizontal, 10)
                        .frame(height: 36)
                }
                .buttonStyle(.plain)

                Spacer()
            }
        }
    }
}
