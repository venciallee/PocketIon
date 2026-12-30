import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - What You Add to a Message

internal extension PromptCapsuleGlyph {
    /// The one colour of a chip. The name beside it is always ink.
    var color: Color {
        switch self {
        case .automation: return PocketIonAccentSlot.violet.glyphColor
        case .skill, .plugin: return PocketIonAccentSlot.cyan.glyphColor
        case .browser: return PocketIonAccentSlot.emerald.glyphColor
        case .command: return AntigravityTheme.inkReading
        case .file, .other: return AntigravityTheme.inkSecondary
        }
    }
}

internal extension PromptCapsule {
    /// What the icon of a file goes by: its address, which has the ending even when the label is shortened.
    var filePath: String { targetUri ?? label }
}

internal extension EnvironmentValues {
    /// Tells a skill from a command, and a command in the middle of a message from a path.
    @Entry var knownCommands: KnownCommands = .builtIn
}

private struct KnownCommandsModifier: ViewModifier {
    let store: AntigravitySessionStore

    func body(content: Content) -> some View {
        content.environment(\.knownCommands, store.knownCommands)
    }
}

internal extension View {
    /// Messages below show the skills and commands that `store` knows, also when it hears of them later.
    func knowsCommands(of store: AntigravitySessionStore) -> some View {
        modifier(KnownCommandsModifier(store: store))
    }
}

/// The glyph of a command, a skill, a plugin, a file or anything else that is added to a message. The icon of some
/// files is wider than it is high.
internal struct PromptCapsuleGlyphView: View {
    let capsule: PromptCapsule
    let size: CGFloat

    private var symbol: String {
        switch capsule.glyph {
        case .automation: return "clock.fill"
        case .skill: return "sparkles"
        case .plugin: return "puzzlepiece.extension.fill"
        case .browser: return "globe"
        case .command: return "terminal"
        case .file, .other: return capsule.kind.sfSymbolName ?? "at"
        }
    }

    private var glyphColor: Color {
        if capsule.glyph == .other && capsule.webURLString != nil {
            return AntigravityTheme.accentPeriwinkle
        }
        return capsule.glyph.color
    }

    var body: some View {
        Group {
            if capsule.glyph == .file {
                AntigravityFileIconView(path: capsule.filePath, isDirectory: capsule.kind == .folder, size: size)
            } else {
                Image(systemName: symbol)
                    .resizable()
                    .scaledToFit()
                    .fontWeight(.medium)
                    .foregroundStyle(glyphColor)
                    .frame(width: size, height: size)
            }
        }
        .accessibilityHidden(true)
    }
}

/// What you add to a message: a quiet chip without a border, only its glyph has a colour. With `onRemove` it has a ✕,
/// and nothing but the ✕ takes it away.
internal struct PromptCapsulePillView: View {
    let capsule: PromptCapsule
    /// Names the ✕, or the whole chip when it has none. The name of a chip with a ✕ is `<identifier>-name`.
    var identifier: String?
    var onRemove: (() -> Void)?

    @Environment(\.appLanguage) private var lang

    /// At this size `PocketIonSpec.Limit.chipName` characters still fit beside glyph and ✕ on the narrowest iPhone.
    private static let largestName: CGFloat = {
        let narrowestScreen: CGFloat = 320
        let aroundTheBox = 2 * (PocketIonSpec.Distance.inset + PocketIonMetrics.Composer.textInset)
        let widestGlyph = PocketIonMaterialFileGlyph.go.opticalWidth(for: PocketIonSpec.Chip.glyph)
        let besideTheName = PocketIonSpec.Chip.before + widestGlyph + 3 * PocketIonSpec.Chip.between
            + PocketIonSpec.Chip.removeRoom
        let widthOfACharacter: CGFloat = 0.62
        let room = narrowestScreen - aroundTheBox - besideTheName
        return (room / (CGFloat(PocketIonSpec.Limit.chipName) * widthOfACharacter)).rounded(.down)
    }()

    var body: some View {
        HStack(spacing: PocketIonSpec.Chip.between) {
            PromptCapsuleGlyphView(capsule: capsule, size: PocketIonSpec.Chip.glyph)
            Text(capsule.label)
                .pocketIonFont(.subhead, maxPointSize: Self.largestName)
                .fontWeight(.medium)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .truncationMode(.middle)
                .accessibilityLabel(capsule.spokenName(lang))
                .accessibilityIdentifier(nameIdentifier)
            if let onRemove {
                removeButton(onRemove)
            }
        }
        .padding(.leading, PocketIonSpec.Chip.before)
        .padding(.trailing, onRemove == nil ? PocketIonSpec.Chip.before : PocketIonSpec.Chip.between)
        .frame(minHeight: PocketIonSpec.Button.chip)
        .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
    }

    private var nameIdentifier: String {
        guard let identifier else { return "" }
        return onRemove == nil ? identifier : "\(identifier)-name"
    }

    private func removeButton(_ remove: @escaping () -> Void) -> some View {
        Button {
            remove()
        } label: {
            Image(systemName: "xmark")
                .font(.system(size: PocketIonSpec.Chip.remove, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted)
                .frame(width: PocketIonSpec.Chip.removeRoom, height: PocketIonSpec.Chip.removeRoom)
                .contentShape(
                    Rectangle().inset(by: (PocketIonSpec.Chip.removeRoom - PocketIonMetrics.minTouchTargetPt) / 2)
                )
        }
        .buttonStyle(.plain)
        .accessibilityLabel(PocketIonWords.removeWhat(capsule.label, lang))
        .accessibilityIdentifier(identifier ?? "")
    }
}

#if canImport(UIKit)
/// The glyphs that stand in the line of a sent message or composer capsule, each with the gap behind it,
/// drawn once for each size and look.
@MainActor
internal enum InlinePromptGlyphs {
    private static let images: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.countLimit = 256
        return cache
    }()

    static func image(
        for capsule: PromptCapsule,
        scale: CGFloat,
        colorScheme: ColorScheme,
        displayScale: CGFloat
    ) -> UIImage? {
        let size = PocketIonSpec.Chip.inMessage * scale
        let what = capsule.glyph == .file
            ? FileTypeIconResolver.drawingKey(for: capsule.filePath, isDirectory: capsule.kind == .folder)
            : ""
        let isWebLink = capsule.glyph == .other && capsule.webURLString != nil
        let look = "\(Int(size * 10))|\(colorScheme == .dark)|\(displayScale)"
        let key = "\(capsule.glyph)|\(capsule.kind.rawValue)|\(isWebLink)|\(what)|\(look)" as NSString
        if let drawn = images.object(forKey: key) { return drawn }
        let renderer = ImageRenderer(
            content: PromptCapsuleGlyphView(capsule: capsule, size: size)
                .padding(.trailing, PocketIonSpec.Chip.inMessageGap * scale)
                .environment(\.colorScheme, colorScheme)
        )
        renderer.scale = displayScale
        guard let image = renderer.uiImage else { return nil }
        images.setObject(image, forKey: key)
        return image
    }
}
#endif

/// A sent message. What was added to it is part of the sentence: its glyph and its name in medium, no box, so a line
/// with a command is as high as the others. Chunked via `SafeTextChunker` so tall prompts never
/// exceed iOS CoreAnimation's `8192px` `CGDrawingLayer` backing-store height limit.
internal struct UserPromptInlineTextView: View {
    let parsed: ParsedUserPrompt
    var spokenText: String?
    var allowsTextSelection: Bool = true
    var foregroundOpacity: Double = 1.0
    var opensWebLinks: Bool = true

    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled

    var body: some View {
        let metrics = MarkdownRenderVariant.userBubble.textStyle.metrics(at: textSize)
        let chunks = SafeTextChunker.splitPromptSegments(parsed.segments)
        let hasInteractiveLinks = opensWebLinks && parsed.hasWebLinks
        let content = Group {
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
        .tint(AntigravityTheme.accentPeriwinkle)

        if hasInteractiveLinks {
            content
        } else {
            content
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(spokenText ?? parsed.accessibilityText)
        }
    }

    @ViewBuilder
    private func renderChunk(_ segments: [UserPromptInlineSegment], metrics: MarkdownTextMetrics) -> some View {
        let base = composedText(for: segments, metrics: metrics)
            .lineSpacing(metrics.lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .opacity(foregroundOpacity < 0.999 ? foregroundOpacity : 1.0)
        if allowsTextSelection && inlineTextSelectionEnabled {
            base.textSelection(.enabled)
        } else {
            base
        }
    }

    private func composedText(for segments: [UserPromptInlineSegment], metrics: MarkdownTextMetrics) -> Text {
        var fragments: [Text] = []
        fragments.reserveCapacity(segments.count)
        for segment in segments {
            switch segment {
            case .text(let value):
                guard !value.isEmpty else { continue }
                fragments.append(
                    Text(value)
                        .font(metrics.font(weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkReading)
                )
            case .capsule(let capsule):
                fragments.append(contentsOf: glyph(of: capsule, metrics: metrics))
                if let webURL = capsule.webURL {
                    if opensWebLinks {
                        var linked = AttributedString(capsule.unbrokenLabel)
                        linked.swiftUI.font = metrics.font(weight: .medium)
                        linked.swiftUI.foregroundColor = AntigravityTheme.accentPeriwinkle
                        linked.link = webURL
                        fragments.append(Text(linked))
                    } else {
                        fragments.append(
                            Text(capsule.unbrokenLabel)
                                .font(metrics.font(weight: .medium))
                                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        )
                    }
                } else {
                    fragments.append(
                        Text(capsule.unbrokenLabel)
                            .font(metrics.font(weight: .medium))
                            .foregroundStyle(AntigravityTheme.inkReading)
                    )
                }
            }
        }
        return Self.mergeTextFragments(fragments)
    }

    /// The glyph with the small gap behind it. It grows with the text and never makes the line higher: each has a font
    /// of its own, because without one it takes the room of the system's body text, moved down by the offset.
    private func glyph(of capsule: PromptCapsule, metrics: MarkdownTextMetrics) -> [Text] {
        #if canImport(UIKit)
        guard let image = InlinePromptGlyphs.image(
            for: capsule,
            scale: metrics.scale,
            colorScheme: colorScheme,
            displayScale: displayScale
        ) else { return [] }
        return [
            Text(Image(uiImage: image)).font(Self.noRoomOfItsOwn).baselineOffset(-Self.glyphDrop * metrics.scale),
            // No line breaks here, so the glyph stays with its name.
            Text(PromptCapsule.wordJoiner).font(metrics.font(weight: .regular)),
        ]
        #else
        return []
        #endif
    }

    /// How far the glyph stands below the baseline, so that it is in the middle of the letters.
    private static let glyphDrop: CGFloat = 2
    /// The picture keeps its size, only the room for letters around it goes.
    private static let noRoomOfItsOwn = Font.system(size: 1)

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

/// What was added to a message without being in its text: on lines of its own under it, written the same way.
internal struct PromptCapsuleWordsView: View {
    let capsules: [PromptCapsule]
    var foregroundOpacity: Double = 1.0
    var opensWebLinks: Bool = true

    @Environment(\.appLanguage) private var lang

    var body: some View {
        UserPromptInlineTextView(
            parsed: ParsedUserPrompt(
                segments: capsules.enumerated().flatMap { index, capsule -> [UserPromptInlineSegment] in
                    index == 0 ? [.capsule(capsule)] : [.text("   "), .capsule(capsule)]
                },
                remainingChips: []
            ),
            spokenText: capsules.map { $0.spokenName(lang) }.joined(separator: "\n"),
            allowsTextSelection: false,
            foregroundOpacity: foregroundOpacity,
            opensWebLinks: opensWebLinks
        )
    }
}

/// A file that was sent: a word of the message like any other, and a tap opens it.
internal struct SentFileButton: View {
    let name: String
    let address: String
    var foregroundOpacity: Double = 1.0
    let open: () -> Void

    var body: some View {
        Button(action: open) {
            PromptCapsuleWordsView(
                capsules: [PromptCapsule(kind: .file, label: name, targetUri: address)],
                foregroundOpacity: foregroundOpacity,
                opensWebLinks: false
            )
            .contentShape(FingerHigh())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("step-user-file-\(name)")
    }
}

/// As high as a finger needs it, around whatever is drawn.
private struct FingerHigh: Shape {
    func path(in rect: CGRect) -> Path {
        Path(rect.insetBy(dx: 0, dy: min(0, (rect.height - PocketIonMetrics.minTouchTargetPt) / 2)))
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
    @Environment(\.knownCommands) private var knownCommands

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
                            "点击或长按以编辑或撤回。"
                        )
                    )
                    .accessibilityAction(named: Text(PocketIonWords.edit(lang))) {
                        onEdit(item)
                    }
                    .accessibilityAction(named: Text(lang.t("Unsend", "撤回"))) {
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
            onEdit(item)
        } label: {
            Label(PocketIonWords.edit(lang), systemImage: "pencil")
        }
        .accessibilityIdentifier("btn-queued-bubble-edit-\(item.id)")

        Button(role: .destructive) {
            onUnsend(item)
        } label: {
            Label(lang.t("Unsend", "撤回"), systemImage: "arrow.uturn.backward")
        }
        .accessibilityIdentifier("btn-queued-bubble-unsend-\(item.id)")
    }

    @ViewBuilder
    private func bubbleCard(text: String, opacity: Double, showEditingOutline: Bool) -> some View {
        let trimmedText = text.trimmingCharacters(in: .whitespacesAndNewlines)
        let aboveAttachments = item.attachments.filter(\.isAboveTextAttachment)
        let resolvedItems: [UserInputItem] = !item.draftParts.isEmpty
            ? item.resolvedDraft(known: knownCommands).toUserInputItems()
            : []
        let attachmentLabels = item.attachments.map(\.label)
        let parsedPrompt = UserPromptCapsuleParser.parse(
            promptText: trimmedText.isEmpty ? nil : trimmedText,
            attachedMentions: attachmentLabels,
            userInputItems: resolvedItems,
            known: knownCommands
        )
        let explicitAttachmentCapsules: [PromptCapsule] = aboveAttachments.map {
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
                        foregroundOpacity: opacity,
                        opensWebLinks: false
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
                PromptCapsuleWordsView(
                    capsules: remainingAttachmentCapsules,
                    foregroundOpacity: opacity,
                    opensWebLinks: false
                )
            } else if trimmedText.isEmpty {
                Text(accessibilityText)
                    .pocketIonFont(.subhead, maxPointSize: 20)
                    .foregroundStyle(AntigravityTheme.inkReading.opacity(opacity))
                    .multilineTextAlignment(.leading)
            }
        }
        .multilineTextAlignment(.leading)
        .padding(.horizontal, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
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
                            AntigravityHaptics.sent()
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

                case .offline(let hostName):
                    let sentence = PocketIonWords.sendsWhenBack(PocketIonComputerWords.place, lang)
                    Text(PocketIonComputerWords.fill(sentence, hostName, lang))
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
