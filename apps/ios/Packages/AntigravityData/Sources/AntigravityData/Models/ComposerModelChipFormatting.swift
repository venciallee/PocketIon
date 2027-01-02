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

/// Pure horizontal-sizing, height-clamping, and TextKit 2 container-sync policy for the iOS inline
/// composer text view. Keeps `UIViewRepresentable.sizeThatFits` from falling back to UIKit's built-in
/// `UITextView.sizeThatFits` on non-finite/zero probes and keeps `NSTextContainer.size.width` aligned
/// with the text view's real laid-out bounds width.
public enum ComposerInlineSizingPolicy {
    /// Safe unconstrained container height matching UIKit/TextKit's default (`1e7`) without
    /// risking `CGFloat.greatestFiniteMagnitude` arithmetic issues in TextKit 2 layout passes.
    public static let unconstrainedContainerHeight: Double = 10_000_000

    /// Layout proposal classification for `UIViewRepresentable.sizeThatFits(_:uiView:context:)`.
    /// Never returns `nil` to SwiftUI so UIKit's default `UITextView.sizeThatFits` / Auto Layout
    /// fallback cannot run on zero/unspecified probes and corrupt `NSTextContainer.size`.
    public enum ProposalResolution: Equatable, Sendable {
        /// Concrete finite width `> 1pt` proposed by SwiftUI layout.
        case concrete(Double)
        /// Collapsed/zero min-size probe (`<= 1pt` and finite) — report flexible zero width and min height.
        case collapsedMinimum
        /// Unspecified (`nil`), `.infinity`, or `NaN` probe — measure at a safe full-width fallback.
        case fallbackFullWidth(Double)
    }

    /// Resolves any SwiftUI `ProposedViewSize.width` into a concrete sizing strategy without ever
    /// falling back to `nil` / UIKit's built-in `UITextView.sizeThatFits`.
    public static func resolveProposal(
        proposalWidth: Double?,
        boundsWidth: Double,
        fallbackWindowWidth: Double?
    ) -> ProposalResolution {
        if let proposed = proposalWidth, proposed.isFinite {
            if proposed > 1 {
                return .concrete(proposed)
            }
            return .collapsedMinimum
        }
        let fallback = resolvedLiveMeasurementWidth(
            boundsWidth: boundsWidth,
            fallbackWindowWidth: fallbackWindowWidth
        )
        return .fallbackFullWidth(fallback)
    }

    /// Returns a concrete measurement width only when SwiftUI offers a finite width `> 1pt`.
    /// Non-finite (`nil`, `.infinity`, `NaN`) or zero/collapsed (`<= 1pt`) probes return `nil`.
    public static func resolvedProposalWidth(_ proposalWidth: Double?) -> Double? {
        guard let proposed = proposalWidth, proposed.isFinite, proposed > 1 else {
            return nil
        }
        return proposed
    }

    /// Returns the usable `NSTextContainer` width for a given view bounds width and horizontal insets,
    /// or `nil` before the view has a valid laid-out width.
    public static func resolvedContainerWidth(
        boundsWidth: Double,
        horizontalInsets: Double
    ) -> Double? {
        guard boundsWidth.isFinite, horizontalInsets.isFinite else { return nil }
        let usable = boundsWidth - horizontalInsets
        guard usable.isFinite, usable > 1 else { return nil }
        return usable
    }

    /// True when `NSTextContainer.size.width` has drifted from the view's real usable width.
    public static func needsContainerWidthSync(
        currentContainerWidth: Double,
        targetContainerWidth: Double,
        tolerance: Double = 0.5
    ) -> Bool {
        guard targetContainerWidth.isFinite, targetContainerWidth > 1 else { return false }
        if !currentContainerWidth.isFinite {
            return true
        }
        return abs(currentContainerWidth - targetContainerWidth) > tolerance
    }

    /// True when SwiftUI is probing a width that differs from the already-laid-out `bounds.width`.
    public static func isSpeculativeWidthProbe(
        probeWidth: Double,
        boundsWidth: Double,
        tolerance: Double = 0.5
    ) -> Bool {
        guard probeWidth.isFinite, boundsWidth.isFinite, boundsWidth > 1 else { return false }
        return abs(probeWidth - boundsWidth) > tolerance
    }

    /// Width used by live `UITextViewDelegate` height checks when measuring outside SwiftUI's
    /// `sizeThatFits` pass. Prefers real laid-out `bounds.width`, falling back to a conservative
    /// window-based estimate only before first layout.
    public static func resolvedLiveMeasurementWidth(
        boundsWidth: Double,
        fallbackWindowWidth: Double?
    ) -> Double {
        if boundsWidth.isFinite, boundsWidth > 1 {
            return boundsWidth
        }
        let windowWidth = (fallbackWindowWidth.flatMap { $0.isFinite && $0 > 1 ? $0 : nil }) ?? 320
        return max(180, windowWidth - 96)
    }

    /// Pure height clamping and overflow-scroll decision from an offscreen `NSAttributedString`
    /// measurement, accounting for trailing newlines (`\n` / `\r`) that `boundingRect` omits.
    public static func resolvedClampedHeight(
        measuredTextHeight: Double,
        hasTrailingNewline: Bool,
        lineHeight: Double,
        verticalInsets: Double,
        maxVisibleLines: Int
    ) -> (clampedHeight: Double, shouldScroll: Bool) {
        let safeLineH = (lineHeight.isFinite && lineHeight > 0) ? lineHeight : 21
        let safeInsets = (verticalInsets.isFinite && verticalInsets >= 0) ? verticalInsets : 0
        let minHeight = ceil(safeLineH + safeInsets)
        let maxHeight = ceil(safeLineH * Double(max(1, maxVisibleLines)) + safeInsets)
        let safeMeasured = (measuredTextHeight.isFinite && measuredTextHeight > 0) ? measuredTextHeight : safeLineH
        let rawTotal = max(safeLineH, safeMeasured) + (hasTrailingNewline ? safeLineH : 0) + safeInsets
        let ceiled = ceil(max(0, rawTotal - 0.01))
        let shouldScroll = rawTotal > maxHeight + 0.5
        let clamped = min(max(minHeight, ceiled), maxHeight)
        return (clampedHeight: clamped, shouldScroll: shouldScroll)
    }
}

