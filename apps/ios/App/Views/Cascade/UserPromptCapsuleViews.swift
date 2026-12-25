import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Unified `/` Slash Command & `@` Mention Capsule Styling (iOS)

/// Semantic palette for `/` command and `@` context capsules across user bubbles and composer chips.
/// Strictly backed by Stage 1 PocketIon v2 tokens (Obsidian × Porcelain, 85/8/7 accent budget).
internal enum PromptCapsuleColors {
    static let slashFill: Color = PocketIonAccentSlot.ionBlue.softCarrierFill
    static let slashBorder: Color = PocketIonAccentSlot.ionBlue.swatchColor.opacity(0.30)
    static let slashForeground: Color = PocketIonAccentSlot.ionBlue.textColor

    static let mentionFill: Color = AntigravityTheme.attachmentChipFill
    static let mentionBorder: Color = AntigravityTheme.attachmentChipBorder
    static let mentionForeground: Color = AntigravityTheme.inkReading

    static func inlineForeground(for kind: PromptCapsuleKind) -> Color {
        if kind.isSlashStyle {
            return slashForeground
        }
        if kind.isNavigable {
            return AntigravityTheme.accentPeriwinkle
        }
        return AntigravityTheme.inkReading
    }

    static func iconColor(for kind: PromptCapsuleKind) -> Color {
        if kind.isSlashStyle {
            return PocketIonAccentSlot.ionBlue.glyphColor
        }
        if kind.isNavigable {
            return AntigravityTheme.accentPeriwinkle
        }
        return AntigravityTheme.inkSecondary
    }

    #if canImport(UIKit)
    static func resolvedUIColors(for kind: PromptCapsuleKind, isDark: Bool) -> (
        fill: UIColor,
        border: UIColor,
        foreground: UIColor,
        icon: UIColor,
        drawPillChrome: Bool
    ) {
        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        if kind.isSlashStyle {
            return (
                fill: UIColor(slashFill).resolvedColor(with: traits),
                border: UIColor(slashBorder).resolvedColor(with: traits),
                foreground: UIColor(slashForeground).resolvedColor(with: traits),
                icon: UIColor(PocketIonAccentSlot.ionBlue.glyphColor).resolvedColor(with: traits),
                drawPillChrome: true
            )
        } else {
            return (
                fill: .clear,
                border: .clear,
                foreground: UIColor(inlineForeground(for: kind)).resolvedColor(with: traits),
                icon: UIColor(iconColor(for: kind)).resolvedColor(with: traits),
                drawPillChrome: false
            )
        }
    }
    #endif
}

/// Standalone SwiftUI pill view used for remaining (non-inline) bubble context chips and composer chips.
/// Matches Board 002 / Board 041: `30pt` (`r=15`) glass-on-glass chip in composer with MIT Material Icon Theme
/// vectors for file/folder references and monospaced `12.5pt` file labels.
internal struct PromptCapsulePillView: View {
    let capsule: PromptCapsule
    var showRemoveIcon: Bool = false

    private var isFileOrFolder: Bool {
        capsule.kind == .file || capsule.kind == .folder
    }

    private var filePathCandidate: String {
        let raw = capsule.rawToken.trimmingCharacters(in: .whitespacesAndNewlines)
        if !raw.isEmpty {
            return raw.hasPrefix("@") ? String(raw.dropFirst()) : raw
        }
        return capsule.label
    }

    var body: some View {
        let isSlash = capsule.kind.isSlashStyle
        let pillHeight: CGFloat = showRemoveIcon
            ? PocketIonMetrics.AttachmentChip.height
            : 26

        HStack(spacing: PocketIonMetrics.AttachmentChip.contentGap) {
            if isFileOrFolder {
                AntigravityFileIconView(
                    path: filePathCandidate,
                    isDirectory: capsule.kind == .folder,
                    size: PocketIonMetrics.FileIcon.compactGlyphPt,
                    style: .bare
                )
            } else if let symbol = capsule.kind.sfSymbolName {
                Image(systemName: symbol)
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 0.5, weight: .semibold))
                    .foregroundStyle(PromptCapsuleColors.iconColor(for: capsule.kind))
                    .accessibilityHidden(true)
            }

            Text(capsule.label)
                .pocketIonFont(isFileOrFolder ? .monoSmall : .footnoteSemibold, maxPointSize: 15)
                .fontWeight(isSlash ? .semibold : .medium)
                .foregroundStyle(
                    showRemoveIcon
                        ? (isSlash ? PromptCapsuleColors.slashForeground : PromptCapsuleColors.mentionForeground)
                        : PromptCapsuleColors.inlineForeground(for: capsule.kind)
                )
                .lineLimit(1)

            if showRemoveIcon {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonMetrics.AttachmentChip.removeGlyphSize, weight: .bold))
                    .foregroundStyle(
                        isSlash
                            ? PromptCapsuleColors.slashForeground.opacity(0.75)
                            : AntigravityTheme.inkSecondary
                    )
                    .frame(
                        width: PocketIonMetrics.AttachmentChip.removeButtonSize,
                        height: PocketIonMetrics.AttachmentChip.removeButtonSize
                    )
                    .accessibilityHidden(true)
            }
        }
        .padding(.leading, showRemoveIcon ? ((isFileOrFolder || capsule.kind.sfSymbolName != nil) ? PocketIonMetrics.AttachmentChip.leadingPadding : PocketIonSpacing.s10) : (isSlash ? PocketIonSpacing.s10 : PocketIonSpacing.s4))
        .padding(.trailing, showRemoveIcon ? PocketIonMetrics.AttachmentChip.trailingPadding : (isSlash ? PocketIonSpacing.s10 : PocketIonSpacing.s4))
        .frame(height: pillHeight)
        .modifier(PromptCapsuleSurfaceModifier(isSlash: isSlash, isBorderlessInline: !showRemoveIcon && !isSlash))
        .fixedSize(horizontal: true, vertical: false)
    }
}

private struct PromptCapsuleSurfaceModifier: ViewModifier {
    let isSlash: Bool
    var isBorderlessInline: Bool = false

    func body(content: Content) -> some View {
        if isSlash {
            content
                .background(PromptCapsuleColors.slashFill, in: Capsule())
                .overlay(
                    Capsule()
                        .strokeBorder(PromptCapsuleColors.slashBorder, lineWidth: 1)
                )
        } else if isBorderlessInline {
            content
        } else {
            content
                .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
        }
    }
}

#if canImport(UIKit)
/// Thread-safe cache of crisp CoreGraphics-rendered inline capsule images for SwiftUI `Text` embedding.
private final class InlinePromptCapsuleImageCache: @unchecked Sendable {
    static let shared = InlinePromptCapsuleImageCache()

    struct RenderedCapsule {
        let image: UIImage
        let baselineOffset: CGFloat
    }

    private let cache = NSCache<NSString, CacheEntry>()

    private final class CacheEntry: NSObject {
        let rendered: RenderedCapsule
        init(_ rendered: RenderedCapsule) {
            self.rendered = rendered
        }
    }

    init() {
        cache.countLimit = 256
    }

    func render(
        capsule: PromptCapsule,
        bodyFontSize: CGFloat,
        isDark: Bool,
        displayScale: CGFloat,
        maxPillWidth: CGFloat = 236
    ) -> RenderedCapsule {
        let scale = max(displayScale, 2.0)
        let key = "\(capsule.kind.rawValue)|\(capsule.label)|\(Int(bodyFontSize * 10))|\(isDark ? 1 : 0)|\(Int(scale))|\(Int(maxPillWidth))" as NSString
        if let hit = cache.object(forKey: key) {
            return hit.rendered
        }

        let palette = PromptCapsuleColors.resolvedUIColors(for: capsule.kind, isDark: isDark)
        let drawChrome = palette.drawPillChrome
        let pillFontSize = drawChrome ? max(11.5, bodyFontSize - 2.0) : max(13.0, bodyFontSize - 0.5)
        let pillFont = UIFont.systemFont(
            ofSize: pillFontSize,
            weight: capsule.kind.isSlashStyle ? .semibold : .medium
        )
        let attrs: [NSAttributedString.Key: Any] = [
            .font: pillFont,
            .foregroundColor: palette.foreground,
        ]

        let symbolImage: UIImage? = capsule.kind.sfSymbolName.flatMap { name in
            let cfg = UIImage.SymbolConfiguration(pointSize: max(11.0, pillFontSize - 1.5), weight: .medium)
            return UIImage(systemName: name, withConfiguration: cfg)?.withTintColor(palette.icon, renderingMode: .alwaysOriginal)
        }

        let leftPad: CGFloat = drawChrome ? (symbolImage != nil ? 7.0 : 8.5) : 1.5
        let rightPad: CGFloat = drawChrome ? 8.5 : 2.0
        let iconGap: CGFloat = symbolImage != nil ? (drawChrome ? 4.5 : 3.5) : 0.0
        let outerHorizontalInset: CGFloat = drawChrome ? 2.0 : 1.0
        let outerVerticalInset: CGFloat = drawChrome ? 1.5 : 0.5
        let iconSize = symbolImage?.size ?? .zero
        let maxTextWidth = max(44.0, maxPillWidth - leftPad - rightPad - iconSize.width - iconGap)

        let rawTextSize = (capsule.label as NSString).size(withAttributes: attrs)
        let textWidth = min(ceil(rawTextSize.width), maxTextWidth)
        let pillHeight = drawChrome
            ? ceil(max(pillFont.lineHeight + 5.5, iconSize.height + 6.5))
            : ceil(max(pillFont.lineHeight + 2.0, iconSize.height + 2.0))
        let pillWidth = ceil(leftPad + iconSize.width + iconGap + textWidth + rightPad)
        let canvasSize = CGSize(
            width: pillWidth + outerHorizontalInset * 2.0,
            height: pillHeight + outerVerticalInset * 2.0
        )

        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = false

        let image = UIGraphicsImageRenderer(size: canvasSize, format: format).image { _ in
            if drawChrome {
                let strokeInset: CGFloat = 0.5
                let pillRect = CGRect(
                    x: outerHorizontalInset + strokeInset,
                    y: outerVerticalInset + strokeInset,
                    width: pillWidth - strokeInset * 2.0,
                    height: pillHeight - strokeInset * 2.0
                )
                let path = UIBezierPath(roundedRect: pillRect, cornerRadius: pillRect.height / 2.0)

                palette.fill.setFill()
                path.fill()

                palette.border.setStroke()
                path.lineWidth = 0.85
                path.stroke()
            }

            var cursorX = outerHorizontalInset + leftPad
            if let symbolImage {
                let iconY = outerVerticalInset + (pillHeight - iconSize.height) / 2.0
                symbolImage.draw(in: CGRect(x: cursorX, y: iconY, width: iconSize.width, height: iconSize.height))
                cursorX += iconSize.width + iconGap
            }

            let textY = outerVerticalInset + (pillHeight - pillFont.lineHeight) / 2.0
            let textRect = CGRect(x: cursorX, y: textY, width: textWidth, height: pillFont.lineHeight)
            let paragraph = NSMutableParagraphStyle()
            paragraph.lineBreakMode = .byTruncatingTail
            var drawAttrs = attrs
            drawAttrs[.paragraphStyle] = paragraph
            (capsule.label as NSString).draw(
                with: textRect,
                options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine],
                attributes: drawAttrs,
                context: nil
            )
        }

        // Align the pill text's baseline exactly with the surrounding body text baseline.
        let textY = outerVerticalInset + (pillHeight - pillFont.lineHeight) / 2.0
        let baselineFromTop = textY + pillFont.ascender
        let baselineFromBottom = canvasSize.height - baselineFromTop
        let rendered = RenderedCapsule(image: image, baselineOffset: -baselineFromBottom)
        cache.setObject(CacheEntry(rendered), forKey: key)
        return rendered
    }
}
#endif

/// Renders a user prompt containing inline `/` slash command and `@` mention capsules seamlessly
/// inside wrapping multi-line SwiftUI `Text`, chunked via `SafeTextChunker` so tall prompts never
/// exceed iOS CoreAnimation's `8192px` `CGDrawingLayer` backing-store height limit.
internal struct UserPromptInlineTextView: View {
    let parsed: ParsedUserPrompt
    var allowsTextSelection: Bool = true
    var foregroundOpacity: Double = 1.0

    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled

    var body: some View {
        let metrics = MarkdownRenderVariant.userBubble.textStyle.metrics(at: textSize)
        let chunks = SafeTextChunker.splitPromptSegments(parsed.segments)
        Group {
            if chunks.count <= 1 {
                renderChunk(chunks.first ?? parsed.segments, metrics: metrics)
            } else {
                VStack(alignment: .leading, spacing: metrics.lineSpacing) {
                    ForEach(chunks.indices, id: \.self) { idx in
                        renderChunk(chunks[idx], metrics: metrics)
                    }
                }
            }
        }
        .padding(.vertical, metrics.halfLeading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(parsed.accessibilityText)
    }

    @ViewBuilder
    private func renderChunk(_ segments: [UserPromptInlineSegment], metrics: MarkdownTextMetrics) -> some View {
        let base = composedText(for: segments, fontSize: metrics.pointSize)
            .lineSpacing(metrics.lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .opacity(foregroundOpacity < 0.999 ? foregroundOpacity : 1.0)
        if allowsTextSelection && inlineTextSelectionEnabled {
            base.textSelection(.enabled)
        } else {
            base
        }
    }

    private func composedText(for segments: [UserPromptInlineSegment], fontSize: CGFloat) -> Text {
        let isDark = colorScheme == .dark
        var fragments: [Text] = []
        fragments.reserveCapacity(segments.count)
        for segment in segments {
            switch segment {
            case .text(let value):
                guard !value.isEmpty else { continue }
                fragments.append(
                    Text(value)
                        .font(.system(size: fontSize))
                        .foregroundStyle(AntigravityTheme.inkReading)
                )
            case .capsule(let capsule):
                #if canImport(UIKit)
                let rendered = InlinePromptCapsuleImageCache.shared.render(
                    capsule: capsule,
                    bodyFontSize: fontSize,
                    isDark: isDark,
                    displayScale: displayScale
                )
                fragments.append(
                    Text(Image(uiImage: rendered.image))
                        .baselineOffset(rendered.baselineOffset)
                )
                #else
                fragments.append(
                    Text(capsule.kind == .slashCommand ? capsule.label : "@\(capsule.label)")
                        .font(.system(size: fontSize - 1, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                )
                #endif
            }
        }
        return Self.mergeTextFragments(fragments)
    }

    private static func mergeTextFragments(_ fragments: [Text]) -> Text {
        guard !fragments.isEmpty else { return Text("") }
        if fragments.count == 1 { return fragments[0] }
        var level = fragments
        while level.count > 1 {
            var next: [Text] = []
            next.reserveCapacity((level.count + 1) / 2)
            var i = 0
            while i + 1 < level.count {
                next.append(Text("\(level[i])\(level[i + 1])"))
                i += 2
            }
            if i < level.count {
                next.append(level[i])
            }
            level = next
        }
        return level[0]
    }
}

/// Your message is at most 300 pt wide; bigger text gets a wider bubble, up to the screen's margins.
private struct UserBubbleWidthModifier: ViewModifier {
    @Environment(\.dynamicTypeSize) private var textSize

    func body(content: Content) -> some View {
        let scale = MarkdownRenderVariant.userBubble.textStyle.metrics(at: textSize).scale
        content.frame(maxWidth: 300 * max(1, scale), alignment: .trailing)
    }
}

internal extension View {
    /// Goes outside the fill, so a short message keeps a short bubble.
    func userBubbleWidth() -> some View {
        modifier(UserBubbleWidthModifier())
    }
}

// MARK: - PocketIon UE v3 Inline Queued Message Bubbles, Caption & Unsent Slot

/// Lightweight tombstone kept in the exact slot of an unsent queued message until the current turn ends.
/// Matches `docs/ue/ios/v2-ios-queued-unsent.png` (`"Unsent · Re-edit"` / `"已撤回 · 重新编辑"`).
public struct QueuedUnsentMessage: Identifiable, Equatable, Sendable {
    public let id: String
    public let text: String
    public let attachments: [ComposerAttachmentChip]
    public let unsentAt: Date

    public init(
        id: String = UUID().uuidString,
        text: String,
        attachments: [ComposerAttachmentChip] = [],
        unsentAt: Date = Date()
    ) {
        self.id = id
        self.text = text
        self.attachments = attachments
        self.unsentAt = unsentAt
    }

    public init(from item: QueuedMessageItem, unsentAt: Date = Date()) {
        self.id = item.id
        self.text = item.text
        self.attachments = item.attachments
        self.unsentAt = unsentAt
    }
}

/// Ordered slot in the inline queued tail of a conversation stream, preserving exact order
/// when an individual queued bubble is unsent in place.
public enum QueuedInlineSlot: Identifiable, Equatable, Sendable {
    case queued(QueuedMessageItem)
    case unsent(QueuedUnsentMessage)

    public var id: String {
        switch self {
        case .queued(let item):
            return "queued-\(item.id)"
        case .unsent(let entry):
            return "unsent-\(entry.id)"
        }
    }

    public var isQueued: Bool {
        if case .queued = self { return true }
        return false
    }
}

/// Right-aligned caption state shown directly below the last dimmed queued bubble.
/// Matches `v2-ios-queued.png`, `v2-ios-queued-edit.png`, and offline queue rules in `v2_queue.py`.
public enum QueuedInlineCaptionState: Equatable, Sendable {
    /// Online & idle for edits: `"Sends after this turn · "` + bold interactive **`"Send now"`**.
    case online
    /// A queued bubble is currently being edited in place: `"Waits for your edit"` (no `Send now`).
    case editingInPlace
    /// Target host is offline: `"Sends when <Host> is back"` (no `Send now`).
    case offline(hostName: String)
}

/// Single right-aligned dimmed queued user bubble rendered inline at the end of the chat stream.
///
/// Design contract (`v2-ios-queued.png`, `v2-ios-queued-menu.png`, `v2-ios-queued-edit.png`):
/// - Exact same `20/20/6/20` continuous bubble geometry and `surfaceBubble` fill as sent user messages.
/// - Dimmed at `0.58` opacity while waiting; rises to `0.88` opacity with a subtle `1.5pt` primary
///   outline border when edited in place (`isEditing == true`).
/// - Tap (`Menu`) and long-press (`.contextMenu` with full-opacity lifted preview) open a clean
///   2-action menu: **`Edit`** (`编辑`) · **`Unsend`** (`撤回`) — nothing else.
public struct QueuedDimmedUserBubbleView: View, Equatable {
    public let item: QueuedMessageItem
    public let isEditing: Bool
    public let lang: AppLanguage
    public let onEdit: (QueuedMessageItem) -> Void
    public let onUnsend: (QueuedMessageItem) -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.antigravityOpenLongText) private var parentOpenLongText

    public static let dimmedOpacity: Double = 0.58
    public static let editingOpacity: Double = 0.88

    public static var bubbleShape: UnevenRoundedRectangle {
        UnevenRoundedRectangle(
            topLeadingRadius: 20,
            bottomLeadingRadius: 20,
            bottomTrailingRadius: 6,
            topTrailingRadius: 20,
            style: .continuous
        )
    }

    public init(
        item: QueuedMessageItem,
        isEditing: Bool = false,
        lang: AppLanguage,
        onEdit: @escaping (QueuedMessageItem) -> Void,
        onUnsend: @escaping (QueuedMessageItem) -> Void
    ) {
        self.item = item
        self.isEditing = isEditing
        self.lang = lang
        self.onEdit = onEdit
        self.onUnsend = onUnsend
    }

    nonisolated public static func == (lhs: QueuedDimmedUserBubbleView, rhs: QueuedDimmedUserBubbleView) -> Bool {
        lhs.item == rhs.item
            && lhs.isEditing == rhs.isEditing
            && lhs.lang == rhs.lang
    }

    private var accessibilityText: String {
        let trimmed = item.text.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmed.isEmpty { return trimmed }
        let labels = item.attachments.map(\.label).filter { !$0.isEmpty }
        if !labels.isEmpty { return labels.joined(separator: ", ") }
        let count = item.attachments.count
        return count == 1
            ? lang.t("1 attachment", "1 个附件")
            : lang.t("\(count) attachments", "\(count) 个附件")
    }

    private var editingOutlineColor: Color {
        AntigravityTheme.inkReading.opacity(colorScheme == .dark ? 0.55 : 0.45)
    }

    public var body: some View {
        let longTextSplit = LongText.split(
            promptText: item.text,
            limit: LongTextDeviceThreshold.lineLimit
        )
        let activeOpacity = isEditing ? Self.editingOpacity : Self.dimmedOpacity
        let hasRemainingBubble = longTextSplit.hasBubbleContent || !item.attachments.isEmpty || !longTextSplit.hasCards

        HStack(spacing: 0) {
            Spacer(minLength: 0)

            VStack(alignment: .trailing, spacing: PocketIonSpacing.s6) {
                if longTextSplit.hasCards {
                    ForEach(longTextSplit.cards) { card in
                        let sourceId = "longtext-queued-\(item.id)-\(card.index)"
                        LongTextCardView(
                            card: card,
                            sourceId: sourceId,
                            opacity: activeOpacity,
                            editingOutlineColor: isEditing ? editingOutlineColor : nil,
                            lang: lang
                        ) {
                            parentOpenLongText?(LongTextPresentation(sourceId: sourceId, card: card))
                        }
                        .equatable()
                        .contentShape(.contextMenuPreview, LongTextCardView.cardShape)
                        .contextMenu {
                            bubbleMenuActions
                        } preview: {
                            LongTextCardView(
                                card: card,
                                sourceId: "preview-\(sourceId)",
                                opacity: 1.0,
                                lang: lang,
                                onTap: {}
                            )
                            .frame(maxWidth: LongTextCardView.cardMaxWidth, alignment: .trailing)
                        }
                    }
                }

                if hasRemainingBubble {
                    let bubbleDisplayText = longTextSplit.hasCards ? (longTextSplit.bubblePromptText ?? "") : item.text
                    Menu {
                        bubbleMenuActions
                    } label: {
                        bubbleCard(
                            text: bubbleDisplayText,
                            opacity: activeOpacity,
                            showEditingOutline: isEditing
                        )
                    }
                    .layoutPriority(1)
                    .buttonStyle(.plain)
                    .contentShape(.contextMenuPreview, Self.bubbleShape)
                    .contextMenu {
                        bubbleMenuActions
                    } preview: {
                        bubbleCard(text: bubbleDisplayText, opacity: 1.0, showEditingOutline: false)
                            .userBubbleWidth()
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityLabel(
                        isEditing
                            ? lang.t("Editing queued message: \(accessibilityText)", "正在编辑排队消息：\(accessibilityText)")
                            : lang.t("Queued message: \(accessibilityText)", "排队消息：\(accessibilityText)")
                    )
                    .accessibilityHint(
                        lang.t(
                            "Tap or hold to edit or unsend.",
                            "点按或长按以编辑或撤回。"
                        )
                    )
                    .accessibilityAction(named: Text(lang.t("Edit", "编辑"))) {
                        AntigravityHaptics.selection()
                        onEdit(item)
                    }
                    .accessibilityAction(named: Text(lang.t("Unsend", "撤回"))) {
                        AntigravityHaptics.lightImpact()
                        onUnsend(item)
                    }
                    .accessibilityIdentifier(
                        isEditing
                            ? "queued-inline-bubble-editing-\(item.id)"
                            : "queued-inline-bubble-\(item.id)"
                    )
                    .userBubbleWidth()
                }
            }
        }
        .animation(
            reduceMotion ? AntigravityMotion.reduceMotionCrossfade() : .easeOut(duration: 0.18),
            value: isEditing
        )
    }

    @ViewBuilder
    private var bubbleMenuActions: some View {
        Button {
            AntigravityHaptics.selection()
            onEdit(item)
        } label: {
            Label(lang.t("Edit", "编辑"), systemImage: "pencil")
        }
        .accessibilityIdentifier("btn-queued-bubble-edit-\(item.id)")

        Button(role: .destructive) {
            AntigravityHaptics.lightImpact()
            onUnsend(item)
        } label: {
            Label(lang.t("Unsend", "撤回"), systemImage: "arrow.uturn.backward")
        }
        .accessibilityIdentifier("btn-queued-bubble-unsend-\(item.id)")
    }

    @ViewBuilder
    private func bubbleCard(text: String, opacity: Double, showEditingOutline: Bool) -> some View {
        let trimmedText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let attachmentLabels = item.attachments.map(\.label)
        let parsedPrompt = UserPromptCapsuleParser.parse(
            promptText: trimmedText.isEmpty ? nil : trimmedText,
            attachedMentions: attachmentLabels
        )
        let explicitAttachmentCapsules: [PromptCapsule] = item.attachments.map {
            UserPromptCapsuleParser.fromComposerChip($0)
        }
        let inlineRawLower = Set(
            parsedPrompt.segments.compactMap { segment -> String? in
                if case .capsule(let capsule) = segment {
                    return capsule.label.lowercased()
                }
                return nil
            }
        )
        let remainingAttachmentCapsules = explicitAttachmentCapsules.filter {
            !inlineRawLower.contains($0.label.lowercased())
        }

        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            if !trimmedText.isEmpty {
                if parsedPrompt.hasInlineCapsules {
                    UserPromptInlineTextView(
                        parsed: parsedPrompt,
                        allowsTextSelection: false,
                        foregroundOpacity: opacity
                    )
                } else {
                    SafeChunkedPlainTextView(
                        text: trimmedText,
                        style: MarkdownRenderVariant.userBubble.textStyle,
                        color: AntigravityTheme.inkReading.opacity(opacity),
                        textAlignment: .leading,
                        allowsTextSelection: false
                    )
                }
            }

            if !remainingAttachmentCapsules.isEmpty {
                let capsulesRow = HStack(spacing: PocketIonSpacing.s6) {
                    ForEach(remainingAttachmentCapsules, id: \.self) { capsule in
                        PromptCapsulePillView(capsule: capsule)
                    }
                }
                ViewThatFits(in: .horizontal) {
                    capsulesRow
                    ScrollView(.horizontal, showsIndicators: false) {
                        capsulesRow
                    }
                }
                .opacity(opacity)
            } else if trimmedText.isEmpty {
                Text(accessibilityText)
                    .pocketIonFont(.subhead, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading.opacity(opacity))
                    .multilineTextAlignment(.leading)
            }
        }
        .multilineTextAlignment(.leading)
        .padding(.horizontal, PocketIonSpacing.s14)
        .padding(.vertical, PocketIonSpacing.s10)
        .background(AntigravityTheme.surfaceBubble.opacity(opacity), in: Self.bubbleShape)
        .overlay {
            Self.bubbleShape
                .strokeBorder(
                    showEditingOutline ? editingOutlineColor : Color.clear,
                    lineWidth: 1.5
                )
        }
        .contentShape(Self.bubbleShape)
    }
}

/// Lightweight right-aligned slot left briefly in place when a queued message is unsent
/// (auto-dismisses after a short grace window or when the turn ends).
/// Renders `"Unsent · "` + interactive **`"Re-edit"`** (`"已撤回 · "` + **`"重新编辑"`**).
/// Tapping `Re-edit` invokes `onReedit` with the unsent message text so the composer appends it
/// under any existing draft.
public struct QueuedUnsentSlotView: View, Equatable {
    public let id: String
    public let unsentText: String
    public let lang: AppLanguage
    public let onReedit: (String) -> Void

    public init(
        id: String,
        unsentText: String,
        lang: AppLanguage,
        onReedit: @escaping (String) -> Void
    ) {
        self.id = id
        self.unsentText = unsentText
        self.lang = lang
        self.onReedit = onReedit
    }

    public init(
        entry: QueuedUnsentMessage,
        lang: AppLanguage,
        onReedit: @escaping (String) -> Void
    ) {
        self.id = entry.id
        self.unsentText = entry.text
        self.lang = lang
        self.onReedit = onReedit
    }

    nonisolated public static func == (lhs: QueuedUnsentSlotView, rhs: QueuedUnsentSlotView) -> Bool {
        lhs.id == rhs.id && lhs.unsentText == rhs.unsentText && lhs.lang == rhs.lang
    }

    public var body: some View {
        HStack(spacing: 0) {
            Spacer(minLength: 0)

            HStack(spacing: PocketIonSpacing.s6) {
                Text(lang.t("Unsent", "已撤回"))
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkMuted)

                Text("·")
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkMuted.opacity(0.6))
                    .accessibilityHidden(true)

                Button {
                    AntigravityHaptics.selection()
                    onReedit(unsentText)
                } label: {
                    Text(lang.t("Re-edit", "重新编辑"))
                        .pocketIonFont(.caption1Bold, maxPointSize: 15)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .padding(.vertical, PocketIonSpacing.s4)
                        .padding(.horizontal, PocketIonSpacing.s2)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(lang.t("Re-edit unsent message", "重新编辑已撤回消息"))
                .accessibilityIdentifier("btn-queued-unsent-reedit-\(id)")
            }
            .padding(.trailing, PocketIonSpacing.s2)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("queued-unsent-slot-\(id)")
    }
}

/// Single right-aligned caption (`12pt inkMuted`) displayed directly under the last dimmed queued bubble.
/// - Online: `"Sends after this turn · "` + bold interactive **`"Send now"`**
/// - Editing in place: `"Waits for your edit"`
/// - Offline: `"Sends when <Host> is back"`
public struct QueuedInlineCaptionView: View, Equatable {
    public let state: QueuedInlineCaptionState
    public let lang: AppLanguage
    public let onSendNow: (() -> Void)?

    public init(
        state: QueuedInlineCaptionState,
        lang: AppLanguage,
        onSendNow: (() -> Void)? = nil
    ) {
        self.state = state
        self.lang = lang
        self.onSendNow = onSendNow
    }

    nonisolated public static func == (lhs: QueuedInlineCaptionView, rhs: QueuedInlineCaptionView) -> Bool {
        lhs.state == rhs.state && lhs.lang == rhs.lang
    }

    public var body: some View {
        HStack(spacing: 0) {
            Spacer(minLength: 0)

            HStack(spacing: PocketIonSpacing.s6) {
                switch state {
                case .online:
                    Text(lang.t("Sends after this turn", "本轮结束后发送"))
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkMuted)

                    if let onSendNow {
                        Text("·")
                            .pocketIonFont(.caption1, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkMuted.opacity(0.6))
                            .accessibilityHidden(true)

                        Button {
                            AntigravityHaptics.lightImpact()
                            onSendNow()
                        } label: {
                            Text(lang.t("Send now", "立即发送"))
                                .pocketIonFont(.caption1Bold, maxPointSize: 15)
                                .fontWeight(.semibold)
                                .foregroundStyle(AntigravityTheme.inkReading)
                                .padding(.vertical, PocketIonSpacing.s4)
                                .padding(.horizontal, PocketIonSpacing.s2)
                                .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel(lang.t("Send queued messages now", "立即发送排队消息"))
                        .accessibilityIdentifier(PocketIonAccessibilityID.Queued.inlineSendNow)
                    }

                case .editingInPlace:
                    Text(lang.t("Waits for your edit", "等待你完成编辑"))
                        .pocketIonFont(.caption1, maxPointSize: 15)
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .padding(.vertical, PocketIonSpacing.s2)

                case .offline(let rawHostName):
                    let host = rawHostName.trimmingCharacters(in: .whitespacesAndNewlines)
                    Text(
                        host.isEmpty
                            ? lang.t("Sends when host is back", "主机恢复连接后发送")
                            : lang.t("Sends when \(host) is back", "\(host) 恢复连接后发送")
                    )
                    .pocketIonFont(.caption1, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkMuted)
                    .padding(.vertical, PocketIonSpacing.s2)
                }
            }
            .padding(.trailing, PocketIonSpacing.s2)
        }
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(PocketIonAccessibilityID.Queued.inlineCaption)
    }
}

/// Complete PocketIon v3 inline queued messages tail section for the end of the chat timeline.
///
/// Renders each queued message as its own right-aligned dimmed user bubble in order (several stay
/// several: no stack, no `"N waiting"` counter/pill, no queue sheet/panel, no index numbers,
/// no `"Next"` badge, no Steer chip, no drag grips, no reorder, no help text, no Clear all),
/// keeps unsent tombstones (`"Unsent · Re-edit"`) in their exact slot until the turn ends,
/// and shows one right-aligned caption directly beneath the last dimmed bubble.
public struct QueuedInlineBubblesView: View, Equatable {
    public let slots: [QueuedInlineSlot]
    public let editingItemId: String?
    public let captionState: QueuedInlineCaptionState
    public let lang: AppLanguage
    public let onEdit: (QueuedMessageItem) -> Void
    public let onUnsend: (QueuedMessageItem) -> Void
    public let onSendNow: () -> Void
    public let onReedit: (QueuedUnsentMessage) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    public init(
        slots: [QueuedInlineSlot],
        editingItemId: String? = nil,
        captionState: QueuedInlineCaptionState = .online,
        lang: AppLanguage,
        onEdit: @escaping (QueuedMessageItem) -> Void,
        onUnsend: @escaping (QueuedMessageItem) -> Void,
        onSendNow: @escaping () -> Void,
        onReedit: @escaping (QueuedUnsentMessage) -> Void
    ) {
        self.slots = slots
        self.editingItemId = editingItemId
        self.captionState = captionState
        self.lang = lang
        self.onEdit = onEdit
        self.onUnsend = onUnsend
        self.onSendNow = onSendNow
        self.onReedit = onReedit
    }

    /// Convenience initializer when the caller passes queued items and optional unsent entries separately.
    public init(
        items: [QueuedMessageItem],
        unsentEntries: [QueuedUnsentMessage] = [],
        editingItemId: String? = nil,
        captionState: QueuedInlineCaptionState = .online,
        lang: AppLanguage,
        onEdit: @escaping (QueuedMessageItem) -> Void,
        onUnsend: @escaping (QueuedMessageItem) -> Void,
        onSendNow: @escaping () -> Void,
        onReedit: @escaping (QueuedUnsentMessage) -> Void
    ) {
        self.slots = items.map(QueuedInlineSlot.queued) + unsentEntries.map(QueuedInlineSlot.unsent)
        self.editingItemId = editingItemId
        self.captionState = captionState
        self.lang = lang
        self.onEdit = onEdit
        self.onUnsend = onUnsend
        self.onSendNow = onSendNow
        self.onReedit = onReedit
    }

    nonisolated public static func == (lhs: QueuedInlineBubblesView, rhs: QueuedInlineBubblesView) -> Bool {
        lhs.slots == rhs.slots
            && lhs.editingItemId == rhs.editingItemId
            && lhs.captionState == rhs.captionState
            && lhs.lang == rhs.lang
    }

    private var lastQueuedSlotIndex: Int? {
        slots.lastIndex(where: \.isQueued)
    }

    private var effectiveCaptionState: QueuedInlineCaptionState {
        if editingItemId != nil {
            return .editingInPlace
        }
        return captionState
    }

    public var body: some View {
        if !slots.isEmpty {
            VStack(alignment: .trailing, spacing: ChatRowSpacingPolicy.message) {
                ForEach(Array(slots.enumerated()), id: \.element.id) { index, slot in
                    switch slot {
                    case .queued(let item):
                        let isLastDimmed = (index == lastQueuedSlotIndex)
                        VStack(alignment: .trailing, spacing: PocketIonSpacing.s4) {
                            QueuedDimmedUserBubbleView(
                                item: item,
                                isEditing: editingItemId == item.id,
                                lang: lang,
                                onEdit: onEdit,
                                onUnsend: onUnsend
                            )
                            .equatable()

                            if isLastDimmed {
                                QueuedInlineCaptionView(
                                    state: effectiveCaptionState,
                                    lang: lang,
                                    onSendNow: effectiveCaptionState == .online ? onSendNow : nil
                                )
                                .equatable()
                            }
                        }

                    case .unsent(let entry):
                        QueuedUnsentSlotView(
                            entry: entry,
                            lang: lang,
                            onReedit: { _ in
                                onReedit(entry)
                            }
                        )
                        .equatable()
                        .transition(.opacity)
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .trailing)
            .animation(
                reduceMotion ? AntigravityMotion.reduceMotionCrossfade() : .easeOut(duration: 0.22),
                value: slots.map(\.id)
            )
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("queued-inline-bubbles-section")
        }
    }
}
