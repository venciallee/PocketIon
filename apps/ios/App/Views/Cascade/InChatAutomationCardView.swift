import SwiftUI
import AntigravityData

/// Interactive in-chat automation card matching UE `v2-ds-auto-cards` (Antigravity 2.42.0 parity):
/// Off (Turn on · Edit), On (Next run · Run now · switch), Running (live line · Open run · Cancel),
/// Failed (reason · Retry · Edit).
struct InChatAutomationCardView: View {
    let item: AutomationItem
    let store: AntigravitySessionStore
    let lang: AppLanguage
    @State private var isStartingLocally = false
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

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
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            // Header: violet clock badge · title + schedule · state pill
            HStack(alignment: .top, spacing: PocketIonSpacing.s12) {
                AntigravityIconBadge(systemName: "clock.fill", slot: .violet)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(item.title)
                        .pocketIonFont(.subheadSemibold, maxPointSize: PocketIonRowText.title)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(isLargerText ? nil : 1)

                    Text(item.rowText(for: lang))
                        .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                        .monospacedDigit()
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(isLargerText ? nil : 1)

                    if dynamicTypeSize.isAccessibilitySize {
                        statePill
                            .padding(.top, PocketIonSpacing.s4)
                    }
                }

                Spacer(minLength: PocketIonSpacing.s6)

                if !dynamicTypeSize.isAccessibilitySize {
                    statePill
                }
            }

            if !promptPreview.isEmpty {
                Text(promptPreview)
                    .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)
                    .foregroundStyle(AntigravityTheme.inkReading.opacity(0.88))
                    .lineLimit(2)
            }

            statusLine
                .pocketIonFont(.footnote, maxPointSize: PocketIonRowText.subtitle)

            actionRow
                .padding(.top, PocketIonSpacing.s2)
        }
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.top, PocketIonSpacing.s16)
        .padding(.bottom, PocketIonSpacing.s12)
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

    private var isLargerText: Bool { dynamicTypeSize > .large }

    private var promptPreview: String {
        let p = item.prompt.trimmingCharacters(in: .whitespacesAndNewlines)
        return p.isEmpty ? item.descriptionText.trimmingCharacters(in: .whitespacesAndNewlines) : p
    }

    @ViewBuilder
    private var statePill: some View {
        switch visualState {
        case .off:
            Text(lang.t("Off", "已关闭"))
                .pocketIonFont(.footnoteSemibold, maxPointSize: PocketIonRowText.subtitle)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .padding(.horizontal, PocketIonSpacing.s8)
                .frame(minHeight: 24)
                .background(AntigravityTheme.surfaceElevated)
                .clipShape(Capsule())
        case .on:
            HStack(spacing: PocketIonSpacing.s4) {
                Circle()
                    .fill(PocketIonAccentSlot.emerald.swatchColor)
                    .frame(width: 6, height: 6)
                Text(lang.t("On", "已开启"))
            }
            .pocketIonFont(.footnoteSemibold, maxPointSize: PocketIonRowText.subtitle)
            .foregroundStyle(PocketIonAccentSlot.emerald.textColor)
            .padding(.horizontal, PocketIonSpacing.s8)
            .frame(minHeight: 24)
            .background(PocketIonAccentSlot.emerald.swatchColor.opacity(0.14))
            .clipShape(Capsule())
        case .starting, .running:
            HStack(spacing: PocketIonSpacing.s4) {
                PocketIonRingSpinner(size: PocketIonSpec.Ring.inline, tint: AntigravityTheme.inkReading)
                Text((visualState == .starting ? AutomationRunStatus.starting : .running).localizedTitle(for: lang))
            }
            .pocketIonFont(.footnoteSemibold, maxPointSize: PocketIonRowText.subtitle)
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s8)
            .frame(minHeight: 24)
            .background(AntigravityTheme.surfaceElevated)
            .clipShape(Capsule())
        case .failed:
            Text(AutomationRunStatus.failed.localizedTitle(for: lang))
                .pocketIonFont(.footnoteSemibold, maxPointSize: PocketIonRowText.subtitle)
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .padding(.horizontal, PocketIonSpacing.s8)
                .frame(minHeight: 24)
                .background(PocketIonAccentSlot.coral.swatchColor.opacity(0.14))
                .clipShape(Capsule())
        }
    }

    @ViewBuilder
    private var statusLine: some View {
        switch visualState {
        case .off:
            Text(lang.t("Created by the agent · not scheduled yet", "由 Agent 创建 · 尚未启用定时运行"))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .on:
            AtPageNow { page in
                Text(
                    item.nextRunText(for: lang, after: page.now).map { lang.t("Next run \($0)", "下次运行 \($0)") }
                        ?? lang.t("Scheduled", "已启用定时运行")
                )
                .monospacedDigit()
                .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        case .starting:
            Text(PocketIonComputerWords.fill(lang.t("Starting on {name}…", "正在 {name} 上启动…"), store.automationComputerName(item), lang))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .running:
            Text(PocketIonComputerWords.fill(lang.t("Running on {name}…", "正在 {name} 上运行…"), store.automationComputerName(item), lang))
                .foregroundStyle(AntigravityTheme.inkSecondary)
        case .failed:
            Text(item.lastError ?? lang.t("Last run failed", "上次运行失败"))
                .foregroundStyle(PocketIonAccentSlot.coral.textColor)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder
    private var actionRow: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            switch visualState {
            case .off:
                PocketIonCapsuleButton(lang.t("Turn on", "开启"), size: .compact) {
                    store.resumeAutomation(item)
                }

                PocketIonCapsuleButton(PocketIonWords.edit(lang), role: .secondary, size: .compact) {
                    store.openAutomationEdit(item)
                }

                Spacer()

            case .on:
                PocketIonCapsuleButton(
                    PocketIonWords.runNow(lang),
                    systemImage: "play.fill",
                    role: .secondary,
                    size: .compact
                ) {
                    isStartingLocally = true
                    store.triggerAutomationNow(item)
                }

                Spacer()

                Toggle(
                    "",
                    isOn: Binding(
                        get: { item.isEnabled },
                        set: { enabled in
                            AntigravityHaptics.changed()
                            if enabled {
                                store.resumeAutomation(item)
                            } else {
                                store.pauseAutomation(item)
                            }
                        }
                    )
                )
                .labelsHidden()
                .tint(AntigravityTheme.switchOn)

            case .starting, .running:
                PocketIonCapsuleButton(lang.t("Open run", "查看运行"), role: .quiet, size: .compact) {
                    if let cid = item.lastRunCascadeId, !cid.isEmpty {
                        store.selectCascade(cid)
                    } else {
                        store.openAutomationDetail(item)
                    }
                }

                Spacer()

                PocketIonCapsuleButton(PocketIonWords.cancel(lang), role: .quietDestructive, size: .compact) {
                    AntigravityHaptics.sent()
                    isStartingLocally = false
                    if let cid = item.lastRunCascadeId, !cid.isEmpty {
                        store.stopCascadeStreaming(cid)
                    } else {
                        store.pauseAutomation(item)
                    }
                }

            case .failed:
                PocketIonCapsuleButton(
                    PocketIonWords.retry(lang),
                    systemImage: "arrow.clockwise",
                    role: .secondary,
                    size: .compact
                ) {
                    isStartingLocally = true
                    store.triggerAutomationNow(item)
                }

                PocketIonCapsuleButton(PocketIonWords.edit(lang), role: .quiet, size: .compact) {
                    store.openAutomationEdit(item)
                }

                Spacer()
            }
        }
    }
}
