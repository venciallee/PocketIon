import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Device Threshold (Computed Once from Portrait Full Screen Height)

/// Computes the device's long-text line limit once from portrait full screen height
/// (`portraitScreenHeight * 0.382`) at default typography scale so keyboard show/hide,
/// rotation, split-screen, or Dynamic Type changes never cause cards to flicker into bubbles.
@MainActor
public enum LongTextDeviceThreshold {
    public static let lineLimit: Int = {
        #if canImport(UIKit)
        let bounds: CGRect
        if let windowScene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first {
            bounds = windowScene.screen.bounds
        } else {
            bounds = UIScreen.main.bounds
        }
        let portraitHeight = Double(max(bounds.width, bounds.height))
        #else
        let portraitHeight = 852.0
        #endif
        return LongText.lineLimit(
            portraitScreenHeight: portraitHeight,
            linePitch: LongText.iOSLinePitch
        )
    }()
}

// MARK: - Root Presentation Model & Environment Plumbing

/// Payload handed to the root `CascadeChatViewController` presentation host so long-text
/// reading pages are never presented from inside scrolling chat cells.
public struct LongTextPresentation: Identifiable, Equatable, Sendable {
    public let id: String
    public let sourceId: String
    public let card: LongTextCard
    public let composerChipId: String?

    public init(sourceId: String, card: LongTextCard, composerChipId: String? = nil) {
        self.id = "\(sourceId)-\(card.index)"
        self.sourceId = sourceId
        self.card = card
        self.composerChipId = composerChipId
    }
}

private struct AntigravityOpenLongTextKey: EnvironmentKey {
    static let defaultValue: (@MainActor (LongTextPresentation) -> Void)? = nil
}

private struct AntigravityLongTextNamespaceKey: EnvironmentKey {
    static let defaultValue: Namespace.ID? = nil
}

public extension EnvironmentValues {
    var antigravityOpenLongText: (@MainActor (LongTextPresentation) -> Void)? {
        get { self[AntigravityOpenLongTextKey.self] }
        set { self[AntigravityOpenLongTextKey.self] = newValue }
    }

    var antigravityLongTextNamespace: Namespace.ID? {
        get { self[AntigravityLongTextNamespaceKey.self] }
        set { self[AntigravityLongTextNamespaceKey.self] = newValue }
    }
}

// MARK: - Conversation Long-Text Card (`LongTextCardView`)

/// Compact right-aligned card shown in the conversation timeline for long user messages.
/// Never lays out the full body text inside the card.
public struct LongTextCardView: View, Equatable {
    public let card: LongTextCard
    public let sourceId: String
    public let opacity: Double
    public let editingOutlineColor: Color?
    public let lang: AppLanguage
    public let onTap: () -> Void

    @Environment(\.antigravityLongTextNamespace) private var longTextNamespace

    public static let cardMaxWidth: CGFloat = 264

    public static var cardShape: UnevenRoundedRectangle {
        UnevenRoundedRectangle(
            topLeadingRadius: 20,
            bottomLeadingRadius: 20,
            bottomTrailingRadius: 6,
            topTrailingRadius: 20,
            style: .continuous
        )
    }

    public init(
        card: LongTextCard,
        sourceId: String,
        opacity: Double = 1.0,
        editingOutlineColor: Color? = nil,
        lang: AppLanguage,
        onTap: @escaping () -> Void
    ) {
        self.card = card
        self.sourceId = sourceId
        self.opacity = opacity
        self.editingOutlineColor = editingOutlineColor
        self.lang = lang
        self.onTap = onTap
    }

    nonisolated public static func == (lhs: LongTextCardView, rhs: LongTextCardView) -> Bool {
        lhs.card == rhs.card
            && lhs.sourceId == rhs.sourceId
            && lhs.opacity == rhs.opacity
            && lhs.editingOutlineColor == rhs.editingOutlineColor
            && lhs.lang == rhs.lang
    }

    private var isChinese: Bool { lang == .zhHans }

    private var accessibilityLabelText: String {
        let sizeText = card.size.formatted(isChinese: isChinese)
        return isChinese
            ? "\(card.title)。文本，\(sizeText)。"
            : "\(card.title). Text, \(sizeText)."
    }

    public var body: some View {
        let button = Button {
            onTap()
        } label: {
            cardSurface
        }
        .buttonStyle(.pocketIonRow)
        .accessibilityElement(children: .ignore)
        .accessibilityAddTraits(.isButton)
        .accessibilityLabel(accessibilityLabelText)
        .accessibilityHint(lang.t("Opens the text", "打开文本"))
        .accessibilityIdentifier("card-long-text-\(sourceId)")

        button.pocketIonZoomTransitionSource(id: sourceId, in: longTextNamespace)
    }

    private var cardSurface: some View {
        HStack(alignment: .center, spacing: PocketIonSpacing.s12) {
            ZStack {
                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                    .fill(AntigravityTheme.inkReading.opacity(0.08 * opacity))
                    .frame(
                        width: PocketIonMetrics.GlassControl.iconButtonSize,
                        height: PocketIonMetrics.GlassControl.iconButtonSize
                    )
                Image(systemName: "doc.text")
                    .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                    .foregroundStyle(AntigravityTheme.inkReading.opacity(opacity))
            }
            .accessibilityHidden(true)

            VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                Text(card.title)
                    .pocketIonFont(.subheadSemibold)
                    .foregroundStyle(AntigravityTheme.inkReading.opacity(opacity))
                    .lineLimit(2)
                    .truncationMode(.tail)
                    .multilineTextAlignment(.leading)

                Text(card.size.subtitle(isChinese: isChinese))
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary.opacity(opacity))
                    .lineLimit(1)
                    .truncationMode(.tail)
            }
            .frame(maxWidth: .infinity, alignment: .leading)

            Image(systemName: "chevron.right")
                .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkMuted.opacity(opacity))
                .accessibilityHidden(true)
        }
        .padding(.leading, PocketIonSpacing.s12)
        .padding(.trailing, PocketIonSpacing.s16)
        .padding(.vertical, PocketIonSpacing.s12)
        .frame(maxWidth: Self.cardMaxWidth, minHeight: 60, alignment: .leading)
        .background(AntigravityTheme.surfaceBubble.opacity(opacity), in: Self.cardShape)
        .overlay {
            if let editingOutlineColor {
                Self.cardShape
                    .strokeBorder(editingOutlineColor, lineWidth: 1.5)
            }
        }
        .contentShape(Self.cardShape)
    }
}

// MARK: - Lazy Chunking & File-Link Sanitization

internal enum LongTextViewerChunker {
    static let defaultChunkLines = 50

    struct TextChunk: Identifiable, Equatable {
        let id: Int
        let text: String

        var startsWithHeading: Bool {
            text.drop(while: \.isWhitespace).range(of: #"^#{1,6} "#, options: .regularExpression) != nil
        }
    }

    /// Splits large plain/monospace text into fixed line-count chunks so `LazyVStack`
    /// renders only visible slices and 5,000+ line logs scroll smoothly.
    static func lineChunks(_ text: String, linesPerChunk: Int = defaultChunkLines) -> [TextChunk] {
        guard !text.isEmpty else { return [] }
        let limit = max(1, linesPerChunk)
        let lines = text.split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
        var chunks: [TextChunk] = []
        chunks.reserveCapacity((lines.count + limit - 1) / limit)
        var start = 0
        var chunkIndex = 0
        while start < lines.count {
            let end = min(start + limit, lines.count)
            chunks.append(TextChunk(id: chunkIndex, text: lines[start..<end].joined(separator: "\n")))
            start = end
            chunkIndex += 1
        }
        return chunks
    }

    /// Splits Markdown into lazy blocks while keeping fenced code blocks intact,
    /// and rewrites local file links so only the filename (never the full path) is displayed.
    static func markdownBlocks(_ text: String, maxLinesPerBlock: Int = defaultChunkLines) -> [TextChunk] {
        guard !text.isEmpty else { return [] }
        let sanitized = sanitizeMarkdownFileLinks(text)
        let lines = sanitized.split(separator: "\n", omittingEmptySubsequences: false).map(String.init)
        var blocks: [TextChunk] = []
        var current: [String] = []
        var inFence = false
        var blockIndex = 0

        func flush() {
            guard !current.isEmpty else { return }
            let joined = current.joined(separator: "\n")
            if !joined.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                blocks.append(TextChunk(id: blockIndex, text: joined))
                blockIndex += 1
            }
            current.removeAll(keepingCapacity: true)
        }

        for line in lines {
            let trimmed = line.trimmingCharacters(in: .whitespaces)
            if trimmed.hasPrefix("```") {
                if !inFence && current.count >= maxLinesPerBlock / 2 {
                    flush()
                }
                inFence.toggle()
                current.append(line)
                continue
            }
            if !inFence && trimmed.isEmpty && current.count >= 8 {
                flush()
                continue
            }
            current.append(line)
            if !inFence && current.count >= maxLinesPerBlock {
                flush()
            }
        }
        flush()
        return blocks
    }

    /// Ensures Markdown file links display the file name rather than an absolute or relative path.
    static func sanitizeMarkdownFileLinks(_ text: String) -> String {
        guard text.contains("](") else { return text }
        let pattern = #"\[([^\]]+)\]\(([^)\s]+)\)"#
        guard let regex = try? NSRegularExpression(pattern: pattern) else { return text }
        let nsText = text as NSString
        let matches = regex.matches(in: text, range: NSRange(location: 0, length: nsText.length))
        guard !matches.isEmpty else { return text }

        var result = text
        for match in matches.reversed() {
            guard match.numberOfRanges >= 3 else { continue }
            let labelRange = match.range(at: 1)
            let urlRange = match.range(at: 2)
            let label = nsText.substring(with: labelRange)
            let url = nsText.substring(with: urlRange)
            let lowerUrl = url.lowercased()
            let isFileTarget = lowerUrl.hasPrefix("file://")
                || url.hasPrefix("/")
                || (!lowerUrl.hasPrefix("http://")
                    && !lowerUrl.hasPrefix("https://")
                    && !lowerUrl.hasPrefix("mailto:")
                    && url.contains("/"))
            guard isFileTarget else { continue }
            let fileName = extractFileName(from: url) ?? extractFileName(from: label) ?? label
            if let swiftRange = Range(match.range, in: result) {
                result.replaceSubrange(swiftRange, with: "`\(fileName)`")
            }
        }
        return result
    }

    private static func extractFileName(from raw: String) -> String? {
        var cleaned = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.lowercased().hasPrefix("file://") {
            cleaned = String(cleaned.dropFirst("file://".count))
        }
        if let hashIdx = cleaned.firstIndex(of: "#") {
            cleaned = String(cleaned[..<hashIdx])
        }
        if let queryIdx = cleaned.firstIndex(of: "?") {
            cleaned = String(cleaned[..<queryIdx])
        }
        let lastComponent = (cleaned as NSString).lastPathComponent
        return lastComponent.isEmpty || lastComponent == "/" ? nil : lastComponent
    }
}

// MARK: - Dedicated Long-Text Reading Page (`LongTextViewerView`)

/// The page for reading a long message of yours, in the same frame as everything else that has a whole screen. The text
/// never goes through `activeArtifacts` or a file.
public struct LongTextViewerView: View {
    public let card: LongTextCard
    public let store: AntigravitySessionStore?
    public let onClose: () -> Void
    public let onEdit: (() -> Void)?

    @Environment(\.appLanguage) private var lang
    @ScaledMetric(relativeTo: .callout) private var proseSize: CGFloat = 16
    @ScaledMetric(relativeTo: .footnote) private var monoSize: CGFloat = 13
    @State private var didCopy: Bool = false
    @State private var sharedText: String?
    @State private var copyResetTask: Task<Void, Never>? = nil

    public init(
        card: LongTextCard,
        store: AntigravitySessionStore? = nil,
        onClose: @escaping () -> Void,
        onEdit: (() -> Void)? = nil
    ) {
        self.card = card
        self.store = store
        self.onClose = onClose
        self.onEdit = onEdit
    }

    private var isChinese: Bool { lang == .zhHans }

    private static let betweenParts: CGFloat = 12

    public var body: some View {
        PocketIonFullScreenFrame(
            title: card.title,
            subtitle: card.size.subtitle(isChinese: isChinese),
            closeIdentifier: "btn-long-text-close",
            shareIdentifier: "btn-long-text-share",
            accessibilityIdentifier: "sheet-long-text-viewer",
            onClose: onClose,
            onShare: { sharedText = card.text },
            bottomBar: {
                PocketIonFullScreenTextActions(
                    language: lang,
                    didCopy: didCopy,
                    copyIdentifier: "btn-long-text-copy",
                    onCopy: copyExactText,
                    editIdentifier: "btn-long-text-edit",
                    onEdit: onEdit
                )
            }
        ) {
            ScrollView { bodyContent }
        }
        .sharesText($sharedText)
        .onDisappear {
            copyResetTask?.cancel()
            copyResetTask = nil
        }
    }

    @ViewBuilder
    private var bodyContent: some View {
        switch card.layout {
        case .markdown:
            let blocks = LongTextViewerChunker.markdownBlocks(card.text)
            LazyVStack(alignment: .leading, spacing: Self.betweenParts) {
                ForEach(blocks) { block in
                    AntigravityMarkdownView(
                        markdown: block.text,
                        variant: .assistant,
                        store: store
                    )
                    .frame(maxWidth: .infinity, alignment: .leading)
                    // A part that starts with a heading has the room above it that a heading has inside a part.
                    .padding(.top, block.id > 0 && block.startsWithHeading ? MarkdownSpacing.aboveHeading - Self.betweenParts : 0)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s20)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s12)

        case .mono:
            let chunks = LongTextViewerChunker.lineChunks(card.text)
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(chunks) { chunk in
                    Text(chunk.text)
                        .font(.system(size: monoSize, weight: .regular, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(6)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .textSelection(.enabled)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s20)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s12)

        case .prose:
            let chunks = LongTextViewerChunker.lineChunks(card.text)
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(chunks) { chunk in
                    Text(chunk.text)
                        .font(.system(size: proseSize, weight: .regular))
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineSpacing(8)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .textSelection(.enabled)
                }
            }
            .padding(.horizontal, PocketIonSpacing.s20)
            .padding(.top, TopBarPolicy.contentTop())
            .padding(.bottom, PocketIonSpacing.s12)
        }
    }

    private func copyExactText() {
        MarkdownClipboardHelper.copyText(card.text)
        didCopy = true
        copyResetTask?.cancel()
        copyResetTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 1_500_000_000)
            guard !Task.isCancelled else { return }
            didCopy = false
        }
    }
}

#if os(iOS)
/// Root-hosted destination wrapper that applies iOS 18+ `.navigationTransition(.zoom)` from
/// the tapped `LongTextCardView`'s `matchedTransitionSource`, falling back to a 0.2 s fade
/// when Reduce Motion is enabled or on earlier OS versions.
internal struct LongTextZoomDestinationView: View {
    let presentation: LongTextPresentation
    let namespace: Namespace.ID
    let store: AntigravitySessionStore?
    let onClose: () -> Void
    var onEdit: (() -> Void)? = nil

    var body: some View {
        LongTextViewerView(
            card: presentation.card,
            store: store,
            onClose: onClose,
            onEdit: onEdit
        )
        .pocketIonZoomTransitionDestination(sourceID: presentation.sourceId, in: namespace)
    }
}
#endif
