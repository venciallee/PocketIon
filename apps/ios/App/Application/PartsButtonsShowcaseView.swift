import AntigravityData
import SwiftUI

/// `UE18_PARTS_BUTTONS`: every button part once, as it is and while it works. The Android gallery has the same order.
struct PartsButtonsShowcaseView: View {
    @Environment(\.appLanguage) private var lang
    @State private var taps = 0

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
                ForEach(Self.sizes, id: \.name) { size in
                    save(size.value, name: size.name)
                }
                small(PocketIonWords.retry(lang), role: .secondary, name: "retry")
                small(PocketIonWords.delete(lang), role: .destructive, name: "delete")
                refresh
                runNow
                small(PocketIonWords.edit(lang), role: .quiet, name: "quiet")
                small(PocketIonWords.delete(lang), role: .quietDestructive, name: "quiet-delete")
                pressed
                answers
                PocketIonCapsuleButton(
                    lang.t("Continue with GitHub", "连接 GitHub 并提交"),
                    size: .compact,
                    isFullWidth: true,
                    accessibilityIdentifier: "parts-button-long"
                ) {}
                .frame(width: 200)
                rowWithAButton
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(PocketIonSpacing.s16)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("parts-buttons-gallery")
    }

    private static let sizes: [(name: String, value: PocketIonButtonSize)] = [
        ("large", .large), ("regular", .regular), ("compact", .compact)
    ]

    private func save(_ size: PocketIonButtonSize, name: String) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpacing.s8) {
                PocketIonCapsuleButton(
                    lang.t("Save", "保存"),
                    size: size,
                    accessibilityIdentifier: "parts-button-save-\(name)"
                ) {}
                PocketIonCapsuleButton(
                    lang.t("Save", "保存"),
                    size: size,
                    isLoading: true,
                    accessibilityIdentifier: "parts-button-save-\(name)-working"
                ) {}
            }
            HStack(spacing: PocketIonSpacing.s8) {
                PocketIonCapsuleButton(
                    lang.t("Save", "保存"),
                    size: size,
                    accessibilityIdentifier: "parts-button-save-\(name)-off"
                ) {}
                .disabled(true)
                Text(lang.t("Write a prompt first", "先写提示词"))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
        }
    }

    private func small(_ title: String, role: PocketIonButtonRole, name: String) -> some View {
        HStack(spacing: PocketIonSpacing.s8) {
            ForEach([false, true], id: \.self) { isWorking in
                PocketIonCapsuleButton(
                    title,
                    role: role,
                    size: .compact,
                    isLoading: isWorking,
                    accessibilityIdentifier: "parts-button-\(name)" + (isWorking ? "-working" : "")
                ) {}
            }
        }
    }

    private var refresh: some View {
        HStack(spacing: PocketIonSpacing.s8) {
            ForEach([false, true], id: \.self) { isWorking in
                AntigravityGlassIconButton(
                    systemImage: "arrow.clockwise",
                    diameter: PocketIonMetrics.GlassControl.iconButtonSize,
                    isLoading: isWorking,
                    accessibilityLabel: lang.t("Refresh", "刷新"),
                    accessibilityIdentifier: "parts-button-refresh" + (isWorking ? "-working" : "")
                ) {}
            }
        }
    }

    private var runNow: some View {
        ForEach([false, true], id: \.self) { isWorking in
            PocketIonCapsuleButton(
                PocketIonWords.runNow(lang),
                systemImage: "play.fill",
                size: .large,
                isFullWidth: true,
                isLoading: isWorking,
                accessibilityIdentifier: "parts-button-full" + (isWorking ? "-working" : "")
            ) {}
        }
    }

    /// The second of each two is under a finger.
    private var pressed: some View {
        ForEach([false, true], id: \.self) { isPressed in
            VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
                PocketIonCapsuleButton(
                    lang.t("Save", "保存"),
                    isFullWidth: true,
                    accessibilityIdentifier: "parts-press-button" + (isPressed ? "-pressed" : "")
                ) {}
                PocketIonGroupedCard {
                    Button {} label: {
                        PocketIonListRow(title: lang.t("Notifications", "通知"), showsChevron: true)
                    }
                    .buttonStyle(.pocketIonRow)
                    .accessibilityIdentifier("parts-press-row" + (isPressed ? "-pressed" : ""))
                }
            }
            .environment(\.pocketIonHoldsPress, isPressed)
        }
    }

    /// An answer that is on its way: the ring is in the button that was tapped.
    private var answers: some View {
        ForEach([("deny", InteractionDecision.reject), ("allow", .allowOnce)], id: \.0) { name, decision in
            PocketIonApprovalActionPair(
                denyTitle: PocketIonWords.deny(lang),
                allowTitle: PocketIonWords.allow(lang),
                submitting: decision,
                denyWorkingLabel: lang.t("Denying…", "拒绝中…"),
                allowWorkingLabel: lang.t("Allowing…", "允许中…"),
                denyAccessibilityIdentifier: "parts-\(name)-deny",
                allowAccessibilityIdentifier: "parts-\(name)-allow",
                onDeny: {},
                onAllow: {}
            )
        }
    }

    /// A tap on the button that works must not open the row behind it.
    private var rowWithAButton: some View {
        PocketIonGroupedCard {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(lang.t("Taps", "点击次数"))
                    .pocketIonFont(.callout)
                    .accessibilityIdentifier("parts-buttons-row")
                Text(taps, format: .number)
                    .pocketIonFont(.callout)
                    .accessibilityIdentifier("parts-buttons-taps")
                Spacer(minLength: PocketIonSpacing.s8)
                PocketIonCapsuleButton(
                    PocketIonWords.retry(lang),
                    role: .secondary,
                    size: .compact,
                    isLoading: true,
                    accessibilityIdentifier: "parts-button-in-row-working"
                ) {
                    taps += 1
                }
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s8)
            .contentShape(Rectangle())
            .onTapGesture { taps += 1 }
        }
    }
}
