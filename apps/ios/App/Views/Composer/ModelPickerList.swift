import AntigravityData
import SwiftUI

// The models to pick from. Each part looks up the chosen model itself, so that a tap redraws the part and not the sheet.

/// A model that plans and hands the work to others.
struct ModelOrchestratorBox: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let orchestrators: [CascadeModelConfig]
    let onSelect: (CascadeModelConfig) -> Void

    var body: some View {
        let chosen = store.effectiveModelConfig(for: conversationCascadeId)
        let isChosen = chosen.isOrchestrator
        if let shown = orchestrators.first(where: { $0.containsModelId(chosen.modelId) }) ?? orchestrators.first {
            PocketIonSheetSection(isLazy: false) {
                Button {
                    withAnimation(AntigravityMotion.modelCardMove(reduceMotion: reduceMotion)) { onSelect(shown) }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "sparkles", slot: .ionBlue),
                        title: lang.t("Orchestrator", "编排器"),
                        titleLines: 2,
                        subtitle: shown.orchestratorSubtitle,
                        subtitleLineLimit: 2,
                        showsChevron: !isChosen,
                        isSelected: isChosen
                    )
                }
                .buttonStyle(.pocketIonRow)
                .accessibilityIdentifier("model-row-orchestrator")

                if isChosen && orchestrators.count > 1 {
                    ModelChoiceBar(
                        choices: orchestrators.map { model in
                            ModelChoiceBar.Choice(
                                id: model.modelId,
                                title: model.shortOrchestratorRoleLabel,
                                identifier: "orchestrator-chip-\(model.shortOrchestratorRoleLabel.lowercased())",
                                isChosen: model.containsModelId(chosen.modelId)
                            ) {
                                onSelect(model)
                            }
                        }
                    )
                    .padding(.horizontal, PocketIonSpec.Distance.inset)
                    .padding(.bottom, PocketIonSpacing.s12)
                    .transition(.opacity)
                }
            }
        }
    }
}

/// The chosen model in a box of its own, with its levels. The others stand together, in the order the computer sent.
struct ModelListSection: View {
    @Environment(\.appLanguage) private var lang
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let store: AntigravitySessionStore
    let conversationCascadeId: String?
    let primaries: [CascadeModelConfig]
    let extras: [CascadeModelConfig]
    @Binding var showsMore: Bool
    let onSelect: (CascadeModelConfig) -> Void
    let onSelectEffort: (ThinkingEffortLevel) -> Void

    private enum Box: Identifiable {
        case chosen(CascadeModelConfig)
        case others([CascadeModelConfig], endsWithMore: Bool)

        var id: String {
            switch self {
            case .chosen(let model): "chosen-\(model.modelId)"
            case .others(let models, _): "others-\(models.first?.modelId ?? "more")-\(models.count)"
            }
        }
    }

    var body: some View {
        let chosen = store.effectiveModelConfig(for: conversationCascadeId)

        PocketIonSheetBoxes(lang.t("Models", "模型")) {
            ForEach(boxes(chosen: chosen)) { box in
                switch box {
                case .chosen(let model):
                    ChosenModelCard(
                        model: model,
                        effort: chosen.effort,
                        language: lang,
                        colorScheme: colorScheme,
                        onSelect: { select(model) },
                        onSelectEffort: { effort in
                            withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) {
                                onSelectEffort(effort)
                            }
                        }
                    )
                    .equatable()
                case .others(let models, let endsWithMore):
                    PocketIonSheetSection(isLazy: false) {
                        ForEach(models, id: \.modelId) { model in
                            OtherModelRow(model: model, language: lang) { select(model) }
                                .equatable()
                        }
                        if endsWithMore { moreRow }
                    }
                }
            }
        }
    }

    private func select(_ model: CascadeModelConfig) {
        withAnimation(AntigravityMotion.modelCardMove(reduceMotion: reduceMotion)) { onSelect(model) }
    }

    private func boxes(chosen: CascadeModelConfig) -> [Box] {
        let models = showsMore ? primaries + extras : primaries
        guard let index = models.firstIndex(where: { $0.containsModelId(chosen.modelId) }) else {
            return [.others(models, endsWithMore: !extras.isEmpty)]
        }
        let before = Array(models[..<index])
        let after = Array(models[(index + 1)...])
        return (before.isEmpty ? [] : [.others(before, endsWithMore: false)])
            + [.chosen(models[index])]
            + (after.isEmpty && extras.isEmpty ? [] : [.others(after, endsWithMore: !extras.isEmpty)])
    }

    private var moreRow: some View {
        Button {
            withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) { showsMore.toggle() }
        } label: {
            HStack(spacing: PocketIonSpec.Distance.iconGap) {
                Text(showsMore ? lang.t("Fewer models", "收起更多模型") : lang.t("More models", "更多模型"))
                    .pocketIonFont(.subhead)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: showsMore ? "chevron.up" : "chevron.down")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .accessibilityHidden(true)
            }
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier("btn-more-models")
    }
}

private struct ChosenModelCard: View, Equatable {
    let model: CascadeModelConfig
    let effort: ThinkingEffortLevel
    let language: AppLanguage
    let colorScheme: ColorScheme
    let onSelect: () -> Void
    let onSelectEffort: (ThinkingEffortLevel) -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.model.modelId == rhs.model.modelId
            && lhs.model.displayName == rhs.model.displayName
            && lhs.model.badgeTitle == rhs.model.badgeTitle
            && lhs.model.isNewBadge == rhs.model.isNewBadge
            && lhs.model.supportedEfforts == rhs.model.supportedEfforts
            && lhs.effort == rhs.effort
            && lhs.language == rhs.language
            && lhs.colorScheme == rhs.colorScheme
    }

    var body: some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous)

        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            Button(action: onSelect) {
                HStack(spacing: PocketIonSpacing.s8) {
                    Text(model.canonicalDisplayName)
                        .pocketIonFont(.headline)
                        .fontWeight(.bold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(2)
                    ModelBadge(model: model, language: language)
                    Spacer(minLength: PocketIonSpacing.s8)
                    Image(systemName: "checkmark")
                        .font(.system(size: PocketIonMetrics.IconSize.row, weight: .bold))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .accessibilityHidden(true)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityValue(spokenLevel)
            .accessibilityAddTraits(.isSelected)
            .accessibilityIdentifier(model.pickerRowIdentifier)

            if model.supportsEffortAdjustment { levels }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .padding(.vertical, PocketIonSpacing.s12)
        .background(
            shape
                .fill(AntigravityTheme.surfaceSheetFloatingCard)
                .overlay(shape.strokeBorder(AntigravityTheme.borderSheetFloatingCard, lineWidth: 1))
        )
    }

    private var levels: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s12) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(language.t("Thinking", "思考深度"))
                Spacer(minLength: PocketIonSpacing.s8)
                if let hint { Text(hint).multilineTextAlignment(.trailing) }
            }
            .pocketIonFont(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)

            ModelChoiceBar(
                choices: model.supportedEfforts.map { level in
                    ModelChoiceBar.Choice(
                        id: level.rawValue,
                        title: title(of: level),
                        identifier: "effort-chip-\(level.rawValue.lowercased())",
                        isChosen: level == effort
                    ) {
                        onSelectEffort(level)
                    }
                }
            )
        }
        .transition(.opacity)
    }

    private var spokenLevel: String {
        guard model.supportsEffortAdjustment else { return "" }
        return "\(language.t("Thinking", "思考深度")), \(title(of: effort))"
    }

    private var hint: String? {
        switch effort {
        case .high, .extra: language.t("Uses more quota", "消耗更多额度")
        case .low: language.t("Faster responses", "更快响应")
        case .medium: nil
        }
    }

    private func title(of level: ThinkingEffortLevel) -> String {
        switch level {
        case .low: language.t("Low", "低")
        case .medium: language.t("Medium", "中")
        case .high: language.t("High", "高")
        case .extra: language.t("Extra High", "极高")
        }
    }
}

private struct OtherModelRow: View, Equatable {
    let model: CascadeModelConfig
    let language: AppLanguage
    let onSelect: () -> Void

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.model.modelId == rhs.model.modelId
            && lhs.model.displayName == rhs.model.displayName
            && lhs.model.badgeTitle == rhs.model.badgeTitle
            && lhs.model.isNewBadge == rhs.model.isNewBadge
            && lhs.language == rhs.language
    }

    var body: some View {
        Button(action: onSelect) {
            HStack(spacing: PocketIonSpacing.s8) {
                Text(model.canonicalDisplayName)
                    .pocketIonFont(.callout)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(2)
                ModelBadge(model: model, language: language)
                Spacer(minLength: 0)
            }
            .pocketIonSheetRow(lines: 1, hasIcon: false)
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityIdentifier(model.pickerRowIdentifier)
    }
}

/// "New", or what the computer says about a model.
private struct ModelBadge: View {
    let model: CascadeModelConfig
    let language: AppLanguage

    private var isNew: Bool { model.isNewBadge && !model.isDisabled }

    private var text: String? {
        if isNew { return language.t("New", "新") }
        guard let tag = model.badgeTitle, !tag.isEmpty, tag.caseInsensitiveCompare("New") != .orderedSame else { return nil }
        return tag
    }

    var body: some View {
        if let text {
            Text(text)
                .pocketIonFont(.caption1)
                .fontWeight(.semibold)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(1)
                .fixedSize()
                .padding(.horizontal, PocketIonSpacing.s6)
                .padding(.vertical, PocketIonSpacing.s2)
                .background { if !isNew { Capsule().fill(AntigravityTheme.surfaceWell) } }
                .overlay { if isNew { Capsule().strokeBorder(AntigravityTheme.hairlineStrong, lineWidth: 1) } }
        }
    }
}

/// A few choices side by side, one of them on a pill. With very large text they stand one under the other.
private struct ModelChoiceBar: View {
    struct Choice: Identifiable {
        let id: String
        let title: String
        let identifier: String
        let isChosen: Bool
        let onSelect: () -> Void
    }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @Namespace private var pill

    let choices: [Choice]

    private var isStacked: Bool { dynamicTypeSize.isAccessibilitySize }

    var body: some View {
        let layout = isStacked
            ? AnyLayout(VStackLayout(spacing: PocketIonSpacing.s2))
            : AnyLayout(HStackLayout(spacing: PocketIonSpacing.s2))
        let track = RoundedRectangle(
            cornerRadius: PocketIonSpec.Button.chip / 2 + PocketIonSpacing.s2, style: .continuous
        )

        layout {
            ForEach(choices) { choice in
                Button {
                    withAnimation(AntigravityMotion.selectionPill(reduceMotion: reduceMotion)) { choice.onSelect() }
                } label: {
                    label(of: choice)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(choice.isChosen ? .isSelected : [])
                .accessibilityIdentifier(choice.identifier)
            }
        }
        .padding(PocketIonSpacing.s2)
        .background(AntigravityTheme.surfaceEffortTrack, in: track)
    }

    /// 32 to look at, 44 to touch. One under the other they are 44 themselves, so that no two overlap.
    private func label(of choice: Choice) -> some View {
        let height = isStacked ? PocketIonMetrics.minTouchTargetPt : PocketIonSpec.Button.chip
        let around = (PocketIonMetrics.minTouchTargetPt - height) / 2

        return Text(choice.title)
            .pocketIonFont(.footnote)
            .fontWeight(choice.isChosen ? .semibold : .medium)
            .foregroundStyle(choice.isChosen ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .minimumScaleFactor(0.8)
            .padding(.horizontal, PocketIonSpacing.s6)
            .frame(maxWidth: .infinity, minHeight: height)
            .background {
                if choice.isChosen {
                    Capsule()
                        .fill(AntigravityTheme.surfaceActiveTabSlot)
                        .overlay(Capsule().strokeBorder(AntigravityTheme.cardBorder, lineWidth: 1))
                        .matchedGeometryEffect(id: "chosen", in: pill)
                }
            }
            .padding(.vertical, around)
            .contentShape(Rectangle())
            .padding(.vertical, -around)
    }
}

private extension CascadeModelConfig {
    /// Known to the UI tests.
    var pickerRowIdentifier: String {
        let lower = canonicalDisplayName.lowercased()
        if lower.contains("gemini 4 neon") { return "model-row-gemini-4-neon" }
        if lower.contains("gemini 4 carbon") { return "model-row-gemini-4-carbon" }
        if lower.contains("opus") { return "model-row-claude-opus" }
        if lower.contains("3.8 flash") { return "model-row-gemini-flash" }
        let slug = lower
            .components(separatedBy: CharacterSet.alphanumerics.inverted)
            .filter { !$0.isEmpty }
            .joined(separator: "-")
        return slug.isEmpty ? "model-row-\(modelId)" : "model-row-\(slug)"
    }
}
