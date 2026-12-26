import AntigravityData
import SwiftUI

/// A model the account can't use, as a page to open.
struct LockedModel: Hashable {
    let model: CascadeModelConfig

    func hash(into hasher: inout Hasher) {
        hasher.combine(model.modelId)
    }
}

/// Models the account can't use. A tap says why, inside the same sheet.
struct LockedModelsSection: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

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
        let badge = model.resolvedDisabledBadge(language: language)
        return Button {
            onOpen(model)
        } label: {
            HStack(spacing: PocketIonSpec.Distance.iconGap) {
                Image(systemName: "lock.fill")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                PocketIonRowValueLayout {
                    name(model)
                        .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 2)
                    Text(badge)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                    // Only measured: whether the whole name fits beside the badge.
                    name(model).hidden()
                }
                Image(systemName: "info.circle")
                    .font(.system(size: PocketIonMetrics.IconSize.row))
                    .foregroundStyle(AntigravityTheme.inkSecondary)
            }
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityLabel(model.canonicalDisplayName)
        .accessibilityValue(badge)
        .accessibilityHint(language.t("Why unavailable", "查看不可用说明"))
        .accessibilityIdentifier("btn-disabled-model-info-\(model.modelId)")
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("model-row-disabled-\(model.modelId)")
    }

    private func name(_ model: CascadeModelConfig) -> some View {
        Text(model.canonicalDisplayName)
            .pocketIonFont(.callout)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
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
                    PocketIonWords.alreadySubscribed(language),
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
