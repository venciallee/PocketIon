import Foundation

/// Display parts for the compact composer model selector chip (`<model> · <effort>`).
public struct ComposerModelChipParts: Sendable, Equatable, Hashable {
    public let modelName: String
    public let effortLabel: String?

    public init(modelName: String, effortLabel: String?) {
        self.modelName = modelName
        self.effortLabel = effortLabel
    }
}

/// Pure formatting and state helpers for the two-state composer and its inline model chip.
public enum ComposerModelChipFormatting {
    /// Two-state composer expansion predicate:
    /// - Collapsed: empty draft, not focused, no attachments/workflow, and voice dictation inactive.
    /// - Expanded: focused, holding a non-blank draft, holding attachments/workflow, or voice active.
    public static func isComposerExpanded(
        isInputFocused: Bool,
        draftText: String,
        hasAttachmentsOrWorkflow: Bool,
        isVoiceActive: Bool
    ) -> Bool {
        if isVoiceActive || isInputFocused || hasAttachmentsOrWorkflow {
            return true
        }
        return !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    /// Returns `true` only when the composer input has neither committed draft content nor active IME
    /// marked text (e.g. Chinese Pinyin pre-edit composition) and voice dictation is inactive.
    public static func shouldShowPlaceholder(
        isDraftEmpty: Bool,
        hasMarkedText: Bool,
        isVoiceActive: Bool
    ) -> Bool {
        isDraftEmpty && !hasMarkedText && !isVoiceActive
    }

    /// Formats a model configuration into a truncatable model name and non-truncating effort label.
    public static func formatParts(
        for config: CascadeModelConfig,
        language: AppLanguage = .english
    ) -> ComposerModelChipParts {
        if config.isOrchestrator {
            let role = config.shortOrchestratorRoleLabel.trimmingCharacters(in: .whitespacesAndNewlines)
            return ComposerModelChipParts(
                modelName: "Orchestrator",
                effortLabel: role.isEmpty ? nil : role
            )
        }

        let name = config.canonicalDisplayName.trimmingCharacters(in: .whitespacesAndNewlines)
        let resolvedName = name.isEmpty ? "Gemini 4 Neon" : name

        let effort: String? = {
            guard config.supportsEffortAdjustment else { return nil }
            switch config.effort {
            case .low: return language.t("Low", "低")
            case .medium: return language.t("Medium", "中")
            case .high: return language.t("High", "高")
            case .extra: return language.t("Extra High", "极高")
            }
        }()

        return ComposerModelChipParts(modelName: resolvedName, effortLabel: effort)
    }

    /// VoiceOver accessibility label matching `v2-ds-composer-model`:
    /// `"Model: <model>, thinking <effort>. Change model"`.
    public static func accessibilityLabel(
        for parts: ComposerModelChipParts,
        language: AppLanguage = .english
    ) -> String {
        if let effort = parts.effortLabel?.trimmingCharacters(in: .whitespacesAndNewlines),
           !effort.isEmpty {
            return language.t(
                "Model: \(parts.modelName), thinking \(effort). Change model",
                "模型：\(parts.modelName)，思考强度 \(effort)。切换模型"
            )
        }
        return language.t(
            "Model: \(parts.modelName). Change model",
            "模型：\(parts.modelName)。切换模型"
        )
    }
}
