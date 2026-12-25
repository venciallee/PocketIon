import AntigravityData
import SwiftUI

/// Models the account can't use. A tap says why, inside the same sheet.
struct LockedModelsSection: View {
    let models: [CascadeModelConfig]
    let language: AppLanguage
    let onOpen: (CascadeModelConfig) -> Void

    var body: some View {
        PocketIonSheetSection(OfficialGoogleSubscriptionLinks.paidModelsSectionHeader(language: language)) {
            ForEach(models, id: \.modelId) { model in
                row(model)
            }
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("disabled-models-section")
    }

    private func row(_ model: CascadeModelConfig) -> some View {
        HStack(spacing: PocketIonSpec.Distance.iconGap) {
            Image(systemName: "lock.fill")
                .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .accessibilityHidden(true)
            Text(model.canonicalDisplayName)
                .pocketIonFont(.callout)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(2)
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(model.resolvedDisabledBadge(language: language))
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .fixedSize()
            Button {
                open(model)
            } label: {
                Image(systemName: "info.circle")
                    .font(.system(size: PocketIonMetrics.IconSize.row))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(width: PocketIonMetrics.minTouchTargetPt, height: PocketIonMetrics.minTouchTargetPt)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            // The glyph lines up with the ends of the other rows, the finger still gets 44.
            .padding(.trailing, -PocketIonSpacing.s12)
            .padding(.vertical, -PocketIonSpacing.s10)
            .accessibilityLabel(language.t("Why unavailable", "查看不可用说明"))
            .accessibilityIdentifier("btn-disabled-model-info-\(model.modelId)")
        }
        .pocketIonSheetRow(lines: 1, hasIcon: false)
        .onTapGesture { open(model) }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-row-disabled-\(model.modelId)")
    }

    private func open(_ model: CascadeModelConfig) {
        AntigravityHaptics.selection()
        onOpen(model)
    }
}

/// Why a model can't be used, and where to change that.
struct LockedModelPage: View {
    @Environment(\.openURL) private var openURL

    let model: CascadeModelConfig
    let language: AppLanguage
    let onRefresh: () -> Void

    var body: some View {
        PocketIonModalSheet(
            .list,
            header: .title(
                model.canonicalDisplayName, subtitle: model.resolvedDisabledBadge(language: language), wayOut: .back
            )
        ) {
            PocketIonSheetSection {
                HStack(alignment: .top, spacing: PocketIonSpec.Distance.iconGap) {
                    AntigravityIconBadge(systemName: "info.circle.fill", slot: .ionBlue)
                        .accessibilityHidden(true)
                    Text(OfficialGoogleSubscriptionLinks.thirdPartyPurchaseNotice(language: language))
                        .pocketIonFont(.callout)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .pocketIonSheetRow()
            }

            VStack(spacing: PocketIonSpacing.s12) {
                PocketIonCapsuleButton(
                    language.t("Get Google App on App Store", "前往 App Store 下载 Google"),
                    systemImage: "arrow.up.right.square.fill",
                    role: .prominent,
                    size: .large,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-sheet-google-app"
                ) {
                    if let url = OfficialGoogleSubscriptionLinks.iosGoogleAppStoreURL { openURL(url) }
                }
                PocketIonCapsuleButton(
                    language.t("Already subscribed? Refresh models", "已购买？刷新模型列表"),
                    role: .secondary,
                    size: .regular,
                    isFullWidth: true,
                    accessibilityIdentifier: "btn-sheet-refresh-models",
                    action: onRefresh
                )
            }
        }
        .accessibilityIdentifier("third-party-subscription-sheet")
    }
}
