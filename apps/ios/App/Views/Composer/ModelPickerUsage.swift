import AntigravityData
import SwiftUI

/// What is left, for the pool of the chosen model.
struct ModelQuotaSection: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let onOpenUsage: () -> Void

    private var isPartnerPool: Bool {
        let name = store.effectiveModelConfig(for: conversationCascadeId).canonicalDisplayName.lowercased()
        return ["claude", "gpt", "o1", "o3"].contains { name.contains($0) }
    }

    var body: some View {
        let quota = store.usageQuota
        let layout = dynamicTypeSize.isAccessibilitySize
            ? AnyLayout(VStackLayout(spacing: PocketIonSpacing.s12))
            : AnyLayout(HStackLayout(spacing: PocketIonSpacing.s12))

        PocketIonSheetBoxes(lang.t("Quota", "额度")) {
            layout {
                ModelQuotaTile(
                    title: lang.t("5h limit", "5 小时额度"),
                    percent: isPartnerPool ? quota.partnerFiveHourPercent : quota.geminiFiveHourPercent,
                    onOpen: onOpenUsage
                )
                ModelQuotaTile(
                    title: lang.t("Weekly", "每周额度"),
                    percent: isPartnerPool ? quota.partnerWeeklyPercent : quota.geminiWeeklyPercent,
                    onOpen: onOpenUsage
                )
            }
        } trailing: {
            Button(action: onOpenUsage) {
                HStack(spacing: PocketIonSpacing.s2) {
                    Text(lang.t("View usage", "查看用量"))
                        .pocketIonFont(.footnoteSemibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .accessibilityHidden(true)
                }
                // 44 for the finger, one line of the title for the eye.
                .padding(.vertical, PocketIonSpacing.s12)
                .contentShape(Rectangle())
                .padding(.vertical, -PocketIonSpacing.s12)
            }
            .buttonStyle(AntigravityTactileButtonStyle())
            .accessibilityIdentifier("btn-view-usage")
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-usage-quota-card")
    }
}

private struct ModelQuotaTile: View {
    private static let bar: CGFloat = 5

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let title: String
    let percent: Int
    let onOpen: () -> Void

    private var left: Int { max(0, min(100, percent)) }

    private var fill: Color {
        if left < 15 { return AntigravityTheme.statusError }
        if left < 30 { return AntigravityTheme.statusWaiting }
        return AntigravityTheme.inkReading.opacity(0.85)
    }

    var body: some View {
        Button(action: onOpen) {
            PocketIonGroupedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                    HStack(spacing: PocketIonSpacing.s4) {
                        Text(title)
                            .pocketIonFont(.subhead)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                        Spacer(minLength: PocketIonSpacing.s4)
                        Text("\(left)%")
                            .pocketIonFont(.subheadSemibold)
                            .monospacedDigit()
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .contentTransition(.numericText())
                    }
                    .lineLimit(1)

                    Capsule()
                        .fill(AntigravityTheme.surfaceProgressTrack)
                        .overlay(alignment: .leading) {
                            Capsule()
                                .fill(fill)
                                .scaleEffect(x: Double(left) / 100, anchor: .leading)
                                .animation(AntigravityMotion.quotaBarFill(reduceMotion: reduceMotion), value: left)
                        }
                        .clipShape(Capsule())
                        .frame(height: Self.bar)
                }
                .padding(.horizontal, PocketIonSpec.Distance.inset)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityElement(children: .combine)
    }
}

/// Both pools, with when they fill up again.
struct ModelUsagePage: View {
    @Environment(\.appLanguage) private var lang

    let store: AntigravitySessionStore
    let isLivePairedMode: Bool

    var body: some View {
        let quota = store.usageQuota
        let plan = store.accountPlanDisplayName ?? quota.planDisplayName

        PocketIonModalSheet(
            .list,
            header: .title(lang.t("Usage", "用量"), wayOut: .back),
            lastRow: .note(lang.t("Plan: \(plan)", "套餐：\(plan)")),
            identifiers: .init(back: "btn-usage-back")
        ) {
            if isLivePairedMode {
                ModelListNote(store: store)
            }
            pool(
                lang.t("Gemini models", "Gemini 模型"),
                identifier: "usage-gemini",
                weekly: (quota.geminiWeeklyPercent, quota.geminiWeeklyRemaining, quota.resolvedGeminiWeeklyResetText(for: lang)),
                fiveHour: (
                    quota.geminiFiveHourPercent,
                    quota.geminiFiveHourRemaining,
                    quota.resolvedGeminiFiveHourResetText(for: lang)
                )
            )
            pool(
                lang.t("Claude and GPT models", "Claude 与 GPT 模型"),
                identifier: "usage-partner",
                weekly: (
                    quota.partnerWeeklyPercent, quota.partnerWeeklyRemaining, quota.resolvedPartnerWeeklyResetText(for: lang)
                ),
                fiveHour: (
                    quota.partnerFiveHourPercent,
                    quota.partnerFiveHourRemaining,
                    quota.resolvedPartnerFiveHourResetText(for: lang)
                )
            )
            if isLivePairedMode {
                ModelUsageRefreshRow(store: store)
            }
        }
        .accessibilityIdentifier("model-usage-page")
    }

    private typealias Left = (percent: Int, fraction: Double, reset: String?)

    private func pool(_ title: String, identifier: String, weekly: Left, fiveHour: Left) -> some View {
        PocketIonSheetSection(title, isLazy: false) {
            row(lang.t("Weekly limit", "每周额度"), left: weekly)
                .accessibilityIdentifier("\(identifier)-weekly")
            row(lang.t("5h limit", "5 小时额度"), left: fiveHour)
                .accessibilityIdentifier("\(identifier)-5h")
        }
    }

    private func row(_ title: String, left: Left) -> some View {
        let percent = max(0, min(100, left.percent))
        return PocketIonListRow(
            title: title,
            titleWeight: .regular,
            subtitle: left.reset.flatMap { $0.isEmpty ? nil : $0 },
            subtitleLineLimit: 2,
            trailingValue: lang.t("\(percent)% left", "剩余 \(percent)%")
        ) {
            QuotaCircularProgressRing(fraction: left.fraction)
        }
        .accessibilityElement(children: .combine)
    }
}

/// A view of its own, so that only this row changes while it asks.
private struct ModelUsageRefreshRow: View {
    @Environment(\.appLanguage) private var lang
    let store: AntigravitySessionStore
    @State private var showsRing = false

    var body: some View {
        PocketIonSheetSection(isLazy: false) {
            Button {
                guard WorkingButton.takesTaps(isEnabled: true, isWorking: store.isRefreshingModels) else { return }
                Task { await ModelListNote.refresh(store) }
            } label: {
                HStack(spacing: PocketIonSpec.Distance.iconGap) {
                    Text(lang.t("Refresh", "刷新"))
                        .pocketIonFont(.callout)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    PocketIonWorkingLabel(showsRing: showsRing, tint: AntigravityTheme.inkSecondary) {
                        Image(systemName: "arrow.counterclockwise")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                    }
                    .accessibilityHidden(true)
                }
                .pocketIonSheetRow(lines: 1, hasIcon: false)
            }
            .buttonStyle(.pocketIonRow)
            .pocketIonWorking(store.isRefreshingModels, showsRing: $showsRing)
            .accessibilityLabel(lang.t("Refresh", "刷新"))
            .accessibilityIdentifier("btn-usage-refresh")
        }
    }
}

/// Circular progress ring rendered inside the Model sheet's `Usage` sub-page (`87% left ◯`).
public struct QuotaCircularProgressRing: View {
    public var fraction: Double
    public var size: CGFloat
    public var lineWidth: CGFloat

    public init(fraction: Double, size: CGFloat = 24, lineWidth: CGFloat = 2.8) {
        self.fraction = min(1.0, max(0.0, fraction))
        self.size = size
        self.lineWidth = lineWidth
    }

    private var strokeColor: Color {
        if fraction < 0.15 { return AntigravityTheme.statusError }
        if fraction < 0.30 { return AntigravityTheme.statusWaiting }
        return AntigravityTheme.statusDone
    }

    public var body: some View {
        ZStack {
            Circle()
                .stroke(AntigravityTheme.ringTrack, lineWidth: lineWidth)
            if fraction > 0 {
                Circle()
                    .trim(from: 0, to: CGFloat(fraction))
                    .stroke(
                        strokeColor,
                        style: StrokeStyle(lineWidth: lineWidth, lineCap: .round)
                    )
                    .rotationEffect(.degrees(-90))
            }
        }
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
}
