import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Native SwiftUI `TextRenderer` Rounded Inline Code Pill Renderer (`RichMarkdownInlineBlockView`)
// Renders crisp rounded inline-code, `<kbd>`, and `<mark>` pills directly inside SwiftUI's native
// `Text` display list (`TextRenderer` on iOS 18+) — eliminating per-block `UITextView` allocations,
// synchronous CPU `CALayer` backing-store rasterization, and `NSNotificationCenter` teardown hitches
// during fast chat scrolling while keeping pure clipboard copy (zero `U+200A`) and native `openURL` links.

internal struct RichMarkdownInlineBlockView: View, Equatable {
    let inlines: [MarkdownInline]
    let baseSize: CGFloat
    let baseWeight: Font.Weight
    let defaultColor: Color
    let lineSpacing: CGFloat
    let textAlignment: TextAlignment
    let expandsToProposedWidth: Bool
    let maxLayoutWidth: CGFloat?

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled

    nonisolated static func == (lhs: RichMarkdownInlineBlockView, rhs: RichMarkdownInlineBlockView) -> Bool {
        lhs.baseSize == rhs.baseSize
            && lhs.baseWeight == rhs.baseWeight
            && lhs.defaultColor == rhs.defaultColor
            && lhs.lineSpacing == rhs.lineSpacing
            && lhs.textAlignment == rhs.textAlignment
            && lhs.expandsToProposedWidth == rhs.expandsToProposedWidth
            && lhs.maxLayoutWidth == rhs.maxLayoutWidth
            && lhs.inlines == rhs.inlines
    }

    init(
        inlines: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment = .leading,
        expandsToProposedWidth: Bool = true,
        maxLayoutWidth: CGFloat? = nil
    ) {
        self.inlines = inlines
        self.baseSize = baseSize
        self.baseWeight = baseWeight
        self.defaultColor = defaultColor
        self.lineSpacing = lineSpacing
        self.textAlignment = textAlignment
        self.expandsToProposedWidth = expandsToProposedWidth
        self.maxLayoutWidth = maxLayoutWidth
    }

    private var frameAlignment: Alignment {
        switch textAlignment {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    private var horizontalAlignment: HorizontalAlignment {
        switch textAlignment {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    @ViewBuilder
    private func renderChunk(_ chunkInlines: [MarkdownInline]) -> some View {
        let needsPills = MarkdownInline.requiresPillLayoutManager(chunkInlines)
        let styled = Group {
            if needsPills {
                SwiftUIInlinePillTextBuilder.buildCached(
                    chunkInlines,
                    baseSize: baseSize,
                    baseWeight: baseWeight,
                    defaultColor: defaultColor
                )
                .textRenderer(InlinePillTextRenderer(colorScheme: colorScheme))
            } else if MarkdownInline.containsGitHubPullRequestLink(chunkInlines) {
                SwiftUIInlinePillTextBuilder.buildCached(
                    chunkInlines,
                    baseSize: baseSize,
                    baseWeight: baseWeight,
                    defaultColor: defaultColor
                )
            } else {
                Text(
                    MarkdownInlineBuilder.buildCached(
                        chunkInlines,
                        baseSize: baseSize,
                        baseWeight: baseWeight,
                        defaultColor: defaultColor
                    )
                )
            }
        }
        .multilineTextAlignment(textAlignment)
        .lineSpacing(lineSpacing)
        .fixedSize(horizontal: false, vertical: true)
        .frame(
            maxWidth: maxLayoutWidth ?? (expandsToProposedWidth ? .infinity : nil),
            alignment: frameAlignment
        )

        if inlineTextSelectionEnabled {
            styled.textSelection(.enabled)
        } else {
            styled
        }
    }

    var body: some View {
        let chunks = SafeTextChunker.splitInlineNodes(inlines)
        if chunks.count <= 1 {
            renderChunk(chunks.first ?? inlines)
        } else {
            VStack(alignment: horizontalAlignment, spacing: lineSpacing) {
                ForEach(chunks.indices, id: \.self) { idx in
                    renderChunk(chunks[idx])
                }
            }
            .frame(
                maxWidth: maxLayoutWidth ?? (expandsToProposedWidth ? .infinity : nil),
                alignment: frameAlignment
            )
        }
    }
}

/// Renders arbitrarily long plain text in bounded vertical chunks (`SafeTextChunker`) so no single
/// SwiftUI `Text` exceeds iOS CoreAnimation's `8192px` `CGDrawingLayer` backing-store height limit.
internal struct SafeChunkedPlainTextView: View {
    let text: String
    let font: Font
    let color: Color
    let lineSpacing: CGFloat
    var textAlignment: TextAlignment = .leading
    var allowsTextSelection: Bool = false

    private var horizontalAlignment: HorizontalAlignment {
        switch textAlignment {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    @ViewBuilder
    private func renderChunk(_ chunk: String) -> some View {
        let base = Text(chunk)
            .font(font)
            .foregroundStyle(color)
            .multilineTextAlignment(textAlignment)
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
        if allowsTextSelection {
            base.textSelection(.enabled)
        } else {
            base
        }
    }

    var body: some View {
        let chunks = SafeTextChunker.splitPlainText(text)
        if chunks.count <= 1 {
            renderChunk(chunks.first ?? text)
        } else {
            VStack(alignment: horizontalAlignment, spacing: lineSpacing) {
                ForEach(chunks.indices, id: \.self) { idx in
                    renderChunk(chunks[idx])
                }
            }
        }
    }
}

// MARK: - SwiftUI `TextAttribute` + `TextRenderer` Pill Implementation

internal struct InlinePillTextAttribute: TextAttribute, Hashable, Sendable {
    enum Kind: Hashable, Sendable {
        case code
        case codeLink
        case keyboardKey
        case highlight
    }

    let groupId: Int
    let kind: Kind
    let compactVertical: Bool
    let tightLeading: Bool
    let tightTrailing: Bool
    let isWhitespace: Bool
    let trailingKern: CGFloat
}

internal struct InlinePillTextRenderer: TextRenderer {
    private struct ResolvedPalette: Sendable {
        let codeFill: Color
        let codeBorder: Color
        let codeLinkFill: Color
        let codeLinkBorder: Color
        let kbdFill: Color
        let kbdBorder: Color
        let highlightFill: Color

        static let light: ResolvedPalette = makePalette(isDark: false)
        static let dark: ResolvedPalette = makePalette(isDark: true)

        private static func makePalette(isDark: Bool) -> ResolvedPalette {
            #if canImport(UIKit)
            let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
            let accent = AntigravityTheme.accentPeriwinkleUIColor.resolvedColor(with: traits)
            return ResolvedPalette(
                codeFill: Color(uiColor: AntigravityTheme.surfaceInlineCodeUIColor.resolvedColor(with: traits)),
                codeBorder: Color(uiColor: AntigravityTheme.borderInlineCodeUIColor.resolvedColor(with: traits)),
                codeLinkFill: Color(uiColor: accent.withAlphaComponent(0.14)),
                codeLinkBorder: Color(uiColor: accent.withAlphaComponent(0.22)),
                kbdFill: Color(uiColor: AntigravityTheme.surfaceKbdUIColor.resolvedColor(with: traits)),
                kbdBorder: Color(uiColor: AntigravityTheme.subtleBorderUIColor.resolvedColor(with: traits)),
                highlightFill: Color(uiColor: AntigravityTheme.surfaceMarkHighlightUIColor.resolvedColor(with: traits))
            )
            #else
            return ResolvedPalette(
                codeFill: AntigravityTheme.surfaceInlineCode,
                codeBorder: AntigravityTheme.borderInlineCode,
                codeLinkFill: AntigravityTheme.accentPeriwinkle.opacity(0.14),
                codeLinkBorder: AntigravityTheme.accentPeriwinkle.opacity(0.22),
                kbdFill: AntigravityTheme.surfaceKbd,
                kbdBorder: AntigravityTheme.subtleBorder,
                highlightFill: AntigravityTheme.surfaceMarkHighlight
            )
            #endif
        }
    }

    let colorScheme: ColorScheme
    private let palette: ResolvedPalette

    init(colorScheme: ColorScheme) {
        self.colorScheme = colorScheme
        self.palette = (colorScheme == .dark) ? .dark : .light
    }

    private var codeFill: Color { palette.codeFill }
    private var codeBorder: Color { palette.codeBorder }
    private var codeLinkFill: Color { palette.codeLinkFill }
    private var codeLinkBorder: Color { palette.codeLinkBorder }
    private var kbdFill: Color { palette.kbdFill }
    private var kbdBorder: Color { palette.kbdBorder }
    private var highlightFill: Color { palette.highlightFill }

    var displayPadding: EdgeInsets {
        EdgeInsets(top: 2, leading: 4, bottom: 2, trailing: 4)
    }

    func draw(layout: Text.Layout, in ctx: inout GraphicsContext) {
        for line in layout {
            drawPills(for: line, in: &ctx)
            ctx.draw(line)
        }
    }

    private func drawPills(for line: Text.Layout.Line, in ctx: inout GraphicsContext) {
        var currentGroupId: Int? = nil
        var groupRuns: [(run: Text.Layout.Run, attr: InlinePillTextAttribute)] = []

        func flushGroup() {
            guard !groupRuns.isEmpty else { return }
            defer { groupRuns.removeAll(keepingCapacity: true) }

            // Trim leading/trailing whitespace tokens on this line fragment so wrapped spaces
            // inside inline code never paint orphan background boxes.
            var startIdx = 0
            var endIdx = groupRuns.count - 1
            while startIdx <= endIdx && groupRuns[startIdx].attr.isWhitespace {
                startIdx += 1
            }
            while endIdx >= startIdx && groupRuns[endIdx].attr.isWhitespace {
                endIdx -= 1
            }
            guard startIdx <= endIdx else { return }

            let primaryAttr = groupRuns[startIdx].attr
            let lastAttr = groupRuns[endIdx].attr

            var minX = CGFloat.greatestFiniteMagnitude
            var maxX = -CGFloat.greatestFiniteMagnitude
            var minY = CGFloat.greatestFiniteMagnitude
            var maxY = -CGFloat.greatestFiniteMagnitude

            for idx in startIdx...endIdx {
                let bounds = groupRuns[idx].run.typographicBounds
                let rect = bounds.rect
                guard rect.width > 0.01 || rect.height > 0.01 else { continue }
                if rect.minX < minX { minX = rect.minX }
                if rect.maxX > maxX { maxX = rect.maxX }
                if rect.minY < minY { minY = rect.minY }
                if rect.maxY > maxY { maxY = rect.maxY }
            }
            guard minX < maxX, minY < maxY else { return }

            // Subtract synthetic trailing spacing kern applied on the last character of this pill
            // so the pill hugs the glyph symmetrically both mid-line and at wrapped line ends.
            if lastAttr.trailingKern > 0, (maxX - minX) > lastAttr.trailingKern + 1.5 {
                maxX -= lastAttr.trailingKern
            }

            let metrics = pillMetrics(for: primaryAttr)
            let pillRect = CGRect(
                x: minX - metrics.leftOutset,
                y: minY - metrics.verticalOutset,
                width: max(1.0, (maxX - minX) + metrics.leftOutset + metrics.rightOutset),
                height: max(1.0, (maxY - minY) + metrics.verticalOutset * 2.0)
            )
            let pillPath = Path(roundedRect: pillRect, cornerRadius: metrics.cornerRadius, style: .circular)
            ctx.fill(pillPath, with: .color(metrics.fillColor))
            if metrics.borderWidth > 0 {
                ctx.stroke(pillPath, with: .color(metrics.borderColor), lineWidth: metrics.borderWidth)
            }
        }

        for run in line {
            if let attr = run[InlinePillTextAttribute.self] {
                if currentGroupId != attr.groupId {
                    flushGroup()
                    currentGroupId = attr.groupId
                }
                groupRuns.append((run, attr))
            } else {
                flushGroup()
                currentGroupId = nil
            }
        }
        flushGroup()
    }

    private struct PillMetrics {
        let fillColor: Color
        let borderColor: Color
        let cornerRadius: CGFloat
        let leftOutset: CGFloat
        let rightOutset: CGFloat
        let verticalOutset: CGFloat
        let borderWidth: CGFloat
    }

    private func pillMetrics(for attr: InlinePillTextAttribute) -> PillMetrics {
        switch attr.kind {
        case .keyboardKey:
            return PillMetrics(
                fillColor: kbdFill,
                borderColor: kbdBorder,
                cornerRadius: 5.5,
                leftOutset: attr.tightLeading ? 3.2 : 3.6,
                rightOutset: attr.tightTrailing ? 3.2 : 3.6,
                verticalOutset: attr.compactVertical ? 0.6 : 0.85,
                borderWidth: 0.75
            )
        case .codeLink:
            return PillMetrics(
                fillColor: codeLinkFill,
                borderColor: codeLinkBorder,
                cornerRadius: 5.5,
                leftOutset: 3.2,
                rightOutset: 3.2,
                verticalOutset: attr.compactVertical ? 0.55 : 0.75,
                borderWidth: 0.5
            )
        case .code:
            return PillMetrics(
                fillColor: codeFill,
                borderColor: codeBorder,
                cornerRadius: 5.5,
                leftOutset: 3.2,
                rightOutset: 3.2,
                verticalOutset: attr.compactVertical ? 0.55 : 0.75,
                borderWidth: 0.5
            )
        case .highlight:
            return PillMetrics(
                fillColor: highlightFill,
                borderColor: .clear,
                cornerRadius: 4.5,
                leftOutset: 2.0,
                rightOutset: 2.0,
                verticalOutset: 0.6,
                borderWidth: 0.0
            )
        }
    }
}

// MARK: - Cached SwiftUI `Text` Builder with Custom Pill Attributes & Tight Kerning

internal enum SwiftUIInlinePillTextBuilder {
    private struct StyleState {
        var isBold: Bool = false
        var isItalic: Bool = false
        var isStrikethrough: Bool = false
        var isUnderline: Bool = false
        var isHighlight: Bool = false
        var isCode: Bool = false
        var isKeyboardKey: Bool = false
        var isMath: Bool = false
        var isSuperscript: Bool = false
        var isSubscript: Bool = false
        var isFootnoteRef: Bool = false
        var baseWeight: Font.Weight = .regular
        var linkDestination: String? = nil
        var linkLabel: String? = nil

        func resolvedFont(baseSize: CGFloat) -> Font {
            if isKeyboardKey {
                return Font.system(size: max(11.0, baseSize - 2.5), weight: .semibold, design: .monospaced)
            }
            if isCode {
                let codeSize = max(11.5, baseSize - 1.7)
                let codeWeight: Font.Weight = isBold ? .semibold : .medium
                return Font.system(size: codeSize, weight: codeWeight, design: .monospaced)
            }
            if isSuperscript || isSubscript {
                return Font.system(size: max(10.0, baseSize * 0.72), weight: isBold ? .semibold : .medium, design: .default)
            }
            if isMath {
                let mathFont = Font.system(size: max(12.5, baseSize - 0.5), weight: isBold ? .semibold : .regular, design: .serif)
                return mathFont.italic()
            }
            let weight: Font.Weight = isBold ? .semibold : baseWeight
            let font = Font.system(size: baseSize, weight: weight, design: .default)
            return isItalic ? font.italic() : font
        }

        func resolvedForeground(defaultColor: Color) -> Color {
            if isFootnoteRef || linkDestination != nil {
                return AntigravityTheme.accentPeriwinkle
            }
            if isKeyboardKey {
                #if canImport(UIKit)
                return Color(uiColor: AntigravityTheme.inkKbdUIColor)
                #else
                return AntigravityTheme.inkInlineCode
                #endif
            }
            if isCode || isMath {
                return AntigravityTheme.inkInlineCode
            }
            if isHighlight {
                return AntigravityTheme.inkMarkHighlight
            }
            return defaultColor
        }

        var pillKind: InlinePillTextAttribute.Kind? {
            if isKeyboardKey { return .keyboardKey }
            if isCode { return linkDestination != nil ? .codeLink : .code }
            if isHighlight { return .highlight }
            return nil
        }

        var resolvedLinkURL: URL? {
            guard let dest = linkDestination else { return nil }
            return MarkdownLinkFormatting.resolvedActionURL(for: dest, label: linkLabel)
        }
    }

    private struct StyledRun {
        var text: String
        var style: StyleState
        var pillGroupId: Int?
        var pillKind: InlinePillTextAttribute.Kind?
        var tightLeading: Bool = false
        var tightTrailing: Bool = false
        var trailingKern: CGFloat = 0
        var leadingGitHubPRIcon: Bool = false
    }

    private struct CacheKey: Hashable {
        let nodes: [MarkdownInline]
        let baseSizeTenths: Int
        let weightTag: Int
        let defaultColor: Color
    }

    @MainActor
    private static var cache: [CacheKey: Text] = [:]
    @MainActor
    private static var cacheOrder: [CacheKey] = []
    private static let cacheCapacity: Int = 384

    @MainActor
    static func clearCache() {
        cache.removeAll()
        cacheOrder.removeAll()
    }

    /// Full-width CJK punctuation whose glyph already carries trailing whitespace on its right half.
    private static let cjkTrailingSpacedPunctuation = CharacterSet(charactersIn: "：，。、；！？）】」』》〉”’")

    /// Full-width CJK opening punctuation whose glyph already carries leading whitespace on its left half.
    private static let cjkLeadingSpacedPunctuation = CharacterSet(charactersIn: "（【「『《〈“‘")

    @MainActor
    static func buildCached(
        _ nodes: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color
    ) -> Text {
        let key = CacheKey(
            nodes: nodes,
            baseSizeTenths: Int((baseSize * 10.0).rounded()),
            weightTag: weightTag(baseWeight),
            defaultColor: defaultColor
        )
        if let hit = cache[key] {
            return hit
        }
        let built = build(nodes, baseSize: baseSize, baseWeight: baseWeight, defaultColor: defaultColor)
        cache[key] = built
        cacheOrder.append(key)
        if cacheOrder.count > cacheCapacity {
            let evicted = cacheOrder.removeFirst()
            cache.removeValue(forKey: evicted)
        }
        return built
    }

    static func build(
        _ nodes: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color
    ) -> Text {
        var runs: [StyledRun] = []
        var nextGroupId = 1
        let initial = StyleState(baseWeight: baseWeight)
        flattenNodes(nodes, style: initial, nextGroupId: &nextGroupId, into: &runs)
        guard !runs.isEmpty else { return Text("") }

        applyTightPillSpacingKerns(on: &runs)

        let compactVertical = baseSize <= 13.5
        var fragments: [Text] = []
        fragments.reserveCapacity(runs.count * 2)

        for run in runs {
            guard !run.text.isEmpty else { continue }
            if run.leadingGitHubPRIcon {
                fragments.append(
                    Text(Image(systemName: "arrow.triangle.pull"))
                        .font(.system(size: max(10, baseSize * 0.78), weight: .medium))
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .kerning(2.0)
                        .accessibilityLabel("PR")
                )
            }
            if let groupId = run.pillGroupId, let kind = run.pillKind {
                appendPillFragments(
                    run: run,
                    groupId: groupId,
                    kind: kind,
                    compactVertical: compactVertical,
                    baseSize: baseSize,
                    defaultColor: defaultColor,
                    into: &fragments
                )
            } else {
                fragments.append(
                    makeTextFragment(
                        run.text,
                        style: run.style,
                        baseSize: baseSize,
                        defaultColor: defaultColor,
                        trailingKern: run.trailingKern
                    )
                )
            }
        }

        return mergeTextFragments(fragments)
    }

    private static func flattenNodes(
        _ nodes: [MarkdownInline],
        style: StyleState,
        nextGroupId: inout Int,
        into runs: inout [StyledRun]
    ) {
        for node in nodes {
            switch node {
            case .text(let s):
                guard !s.isEmpty else { continue }
                let groupId: Int? = style.pillKind != nil ? allocateGroup(&nextGroupId) : nil
                runs.append(StyledRun(text: s, style: style, pillGroupId: groupId, pillKind: style.pillKind))

            case .softBreak:
                runs.append(StyledRun(text: "\n", style: style, pillGroupId: nil, pillKind: nil))

            case .code(let codeText):
                guard !codeText.isEmpty else { continue }
                var codeStyle = style
                codeStyle.isCode = true
                let groupId = allocateGroup(&nextGroupId)
                runs.append(StyledRun(text: codeText, style: codeStyle, pillGroupId: groupId, pillKind: codeStyle.pillKind))

            case .keyboardKey(let keyText):
                guard !keyText.isEmpty else { continue }
                var kbdStyle = style
                kbdStyle.isKeyboardKey = true
                let groupId = allocateGroup(&nextGroupId)
                runs.append(StyledRun(text: keyText, style: kbdStyle, pillGroupId: groupId, pillKind: kbdStyle.pillKind))

            case .strong(let children):
                var boldStyle = style
                boldStyle.isBold = true
                flattenNodes(children, style: boldStyle, nextGroupId: &nextGroupId, into: &runs)

            case .emphasis(let children):
                var italicStyle = style
                italicStyle.isItalic = true
                flattenNodes(children, style: italicStyle, nextGroupId: &nextGroupId, into: &runs)

            case .strikethrough(let children):
                var strikeStyle = style
                strikeStyle.isStrikethrough = true
                flattenNodes(children, style: strikeStyle, nextGroupId: &nextGroupId, into: &runs)

            case .underline(let children):
                var underStyle = style
                underStyle.isUnderline = true
                flattenNodes(children, style: underStyle, nextGroupId: &nextGroupId, into: &runs)

            case .highlight(let children):
                var hiStyle = style
                hiStyle.isHighlight = true
                let startCount = runs.count
                flattenNodes(children, style: hiStyle, nextGroupId: &nextGroupId, into: &runs)
                if runs.count > startCount {
                    let sharedGroup = allocateGroup(&nextGroupId)
                    for idx in startCount..<runs.count where runs[idx].pillKind == .highlight {
                        runs[idx].pillGroupId = sharedGroup
                    }
                }

            case .superscript(let text):
                guard !text.isEmpty else { continue }
                var supStyle = style
                supStyle.isSuperscript = true
                let groupId: Int? = supStyle.pillKind != nil ? allocateGroup(&nextGroupId) : nil
                runs.append(StyledRun(text: text, style: supStyle, pillGroupId: groupId, pillKind: supStyle.pillKind))

            case .subscriptText(let text):
                guard !text.isEmpty else { continue }
                var subStyle = style
                subStyle.isSubscript = true
                let groupId: Int? = subStyle.pillKind != nil ? allocateGroup(&nextGroupId) : nil
                runs.append(StyledRun(text: text, style: subStyle, pillGroupId: groupId, pillKind: subStyle.pillKind))

            case .link(let labelNodes, let destination):
                var linkStyle = style
                linkStyle.linkDestination = destination
                linkStyle.linkLabel = labelNodes.map(\.plainText).joined()
                let startCount = runs.count
                flattenNodes(labelNodes, style: linkStyle, nextGroupId: &nextGroupId, into: &runs)
                if AntigravityMarkdownParser.isGitHubPullRequestURL(destination),
                   runs.count > startCount {
                    runs[startCount].leadingGitHubPRIcon = true
                }

            case .inlineMath(let latex):
                let rendered = MarkdownMathNormalizer.prettify(latex)
                guard !rendered.isEmpty else { continue }
                var mathStyle = style
                mathStyle.isMath = true
                let groupId: Int? = mathStyle.pillKind != nil ? allocateGroup(&nextGroupId) : nil
                runs.append(StyledRun(text: rendered, style: mathStyle, pillGroupId: groupId, pillKind: mathStyle.pillKind))

            case .inlineImage(let alt, let src):
                var linkStyle = style
                linkStyle.linkDestination = src
                linkStyle.isCode = true
                let label = alt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? MarkdownLinkFormatting.shortFileBadge(src)
                    : alt
                let groupId = allocateGroup(&nextGroupId)
                runs.append(StyledRun(text: "🖼 \(label)", style: linkStyle, pillGroupId: groupId, pillKind: linkStyle.pillKind))

            case .footnoteRef(let label):
                var fnStyle = style
                fnStyle.isSuperscript = true
                fnStyle.isFootnoteRef = true
                fnStyle.isBold = true
                runs.append(StyledRun(text: label, style: fnStyle, pillGroupId: nil, pillKind: nil))

            case .chatMention(let handle, let raw):
                let text = (raw?.isEmpty == false) ? raw! : (handle.hasPrefix("@") ? handle : "@\(handle)")
                var mentionStyle = style
                mentionStyle.isBold = true
                mentionStyle.linkDestination = "chat-mention://\(handle)"
                runs.append(StyledRun(text: text, style: mentionStyle, pillGroupId: nil, pillKind: nil))
            }
        }
    }

    private static func allocateGroup(_ nextGroupId: inout Int) -> Int {
        defer { nextGroupId += 1 }
        return nextGroupId
    }

    private static func applyTightPillSpacingKerns(on runs: inout [StyledRun]) {
        guard runs.count > 1 else { return }
        let wsSet = CharacterSet.whitespacesAndNewlines
        let breathingKern: CGFloat = 4.4

        for i in runs.indices {
            guard runs[i].pillGroupId != nil else { continue }

            // Check immediate preceding non-empty run
            if i > 0, let prevLast = runs[i - 1].text.last {
                runs[i].tightLeading = !prevLast.isWhitespace
                let prevAlreadySpaced = prevLast.unicodeScalars.allSatisfy {
                    wsSet.contains($0) || cjkTrailingSpacedPunctuation.contains($0)
                }
                if !prevAlreadySpaced && runs[i - 1].pillGroupId == nil {
                    runs[i - 1].trailingKern = breathingKern
                }
            }

            // Check immediate following non-empty run
            if i + 1 < runs.count, let nextFirst = runs[i + 1].text.first {
                runs[i].tightTrailing = !nextFirst.isWhitespace
                let nextAlreadySpaced = nextFirst.unicodeScalars.allSatisfy {
                    wsSet.contains($0) || cjkLeadingSpacedPunctuation.contains($0)
                }
                if !nextAlreadySpaced {
                    let nextHasPill = runs[i + 1].pillGroupId != nil
                    runs[i].trailingKern = nextHasPill ? 7.6 : breathingKern
                }
            }
        }
    }

    private static func appendPillFragments(
        run: StyledRun,
        groupId: Int,
        kind: InlinePillTextAttribute.Kind,
        compactVertical: Bool,
        baseSize: CGFloat,
        defaultColor: Color,
        into fragments: inout [Text]
    ) {
        // Tokenize into alternating whitespace / non-whitespace runs so wrapped spaces
        // at line edges never paint orphan background boxes, while interior spaces on the
        // same line merge smoothly into one continuous rounded pill.
        let tokens = splitWhitespaceTokens(run.text)
        guard !tokens.isEmpty else { return }

        var firstNonWS = 0
        while firstNonWS < tokens.count && tokens[firstNonWS].isWhitespace {
            firstNonWS += 1
        }
        var lastNonWS = tokens.count - 1
        while lastNonWS >= firstNonWS && tokens[lastNonWS].isWhitespace {
            lastNonWS -= 1
        }

        if firstNonWS > lastNonWS {
            fragments.append(
                makeTextFragment(
                    run.text,
                    style: run.style,
                    baseSize: baseSize,
                    defaultColor: defaultColor,
                    trailingKern: 0
                )
            )
            return
        }

        for idx in tokens.indices {
            let token = tokens[idx]
            let insideCore = idx >= firstNonWS && idx <= lastNonWS
            if !insideCore {
                fragments.append(
                    makeTextFragment(
                        token.text,
                        style: run.style,
                        baseSize: baseSize,
                        defaultColor: defaultColor,
                        trailingKern: 0
                    )
                )
                continue
            }

            let isLastCoreToken = (idx == lastNonWS)
            if isLastCoreToken && run.trailingKern > 0 {
                // Apply synthetic trailing kern ONLY to the last composed character so only
                // the final wrapped line fragment subtracts `trailingKern` from its pill width.
                let str = token.text
                if str.count > 1, let lastIdx = str.indices.last {
                    let prefix = String(str[..<lastIdx])
                    let lastChar = String(str[lastIdx...])
                    let bodyAttr = InlinePillTextAttribute(
                        groupId: groupId,
                        kind: kind,
                        compactVertical: compactVertical,
                        tightLeading: run.tightLeading,
                        tightTrailing: run.tightTrailing,
                        isWhitespace: false,
                        trailingKern: 0
                    )
                    let tailAttr = InlinePillTextAttribute(
                        groupId: groupId,
                        kind: kind,
                        compactVertical: compactVertical,
                        tightLeading: run.tightLeading,
                        tightTrailing: run.tightTrailing,
                        isWhitespace: false,
                        trailingKern: run.trailingKern
                    )
                    fragments.append(
                        makeTextFragment(prefix, style: run.style, baseSize: baseSize, defaultColor: defaultColor, trailingKern: 0)
                            .customAttribute(bodyAttr)
                    )
                    fragments.append(
                        makeTextFragment(lastChar, style: run.style, baseSize: baseSize, defaultColor: defaultColor, trailingKern: run.trailingKern)
                            .customAttribute(tailAttr)
                    )
                } else {
                    let tailAttr = InlinePillTextAttribute(
                        groupId: groupId,
                        kind: kind,
                        compactVertical: compactVertical,
                        tightLeading: run.tightLeading,
                        tightTrailing: run.tightTrailing,
                        isWhitespace: false,
                        trailingKern: run.trailingKern
                    )
                    fragments.append(
                        makeTextFragment(str, style: run.style, baseSize: baseSize, defaultColor: defaultColor, trailingKern: run.trailingKern)
                            .customAttribute(tailAttr)
                    )
                }
            } else {
                let attr = InlinePillTextAttribute(
                    groupId: groupId,
                    kind: kind,
                    compactVertical: compactVertical,
                    tightLeading: run.tightLeading,
                    tightTrailing: run.tightTrailing,
                    isWhitespace: token.isWhitespace,
                    trailingKern: 0
                )
                fragments.append(
                    makeTextFragment(token.text, style: run.style, baseSize: baseSize, defaultColor: defaultColor, trailingKern: 0)
                        .customAttribute(attr)
                )
            }
        }
    }

    private struct TextToken {
        let text: String
        let isWhitespace: Bool
    }

    private static func splitWhitespaceTokens(_ s: String) -> [TextToken] {
        guard !s.isEmpty else { return [] }
        var result: [TextToken] = []
        var chunkStart = s.startIndex
        var currentIsWS = s[chunkStart].isWhitespace
        var idx = s.index(after: chunkStart)
        while idx < s.endIndex {
            let isWS = s[idx].isWhitespace
            if isWS != currentIsWS {
                result.append(TextToken(text: String(s[chunkStart..<idx]), isWhitespace: currentIsWS))
                chunkStart = idx
                currentIsWS = isWS
            }
            idx = s.index(after: idx)
        }
        result.append(TextToken(text: String(s[chunkStart..<s.endIndex]), isWhitespace: currentIsWS))
        return result
    }

    private static func makeTextFragment(
        _ string: String,
        style: StyleState,
        baseSize: CGFloat,
        defaultColor: Color,
        trailingKern: CGFloat
    ) -> Text {
        let font = style.resolvedFont(baseSize: baseSize)
        let foreground = style.resolvedForeground(defaultColor: defaultColor)
        let linkURL = style.resolvedLinkURL

        func styledAttributed(_ text: String, kern: CGFloat) -> AttributedString {
            var seg = AttributedString(text)
            seg.swiftUI.font = font
            seg.swiftUI.foregroundColor = foreground
            if style.isStrikethrough {
                seg.swiftUI.strikethroughStyle = Text.LineStyle.single
            }
            if style.isUnderline {
                seg.swiftUI.underlineStyle = Text.LineStyle.single
            }
            if style.isSuperscript {
                seg.swiftUI.baselineOffset = baseSize * 0.28
            } else if style.isSubscript {
                seg.swiftUI.baselineOffset = -(baseSize * 0.16)
            }
            if kern > 0 {
                seg.swiftUI.kern = kern
            }
            if let linkURL {
                seg.link = linkURL
            }
            return seg
        }

        if trailingKern > 0, string.count > 1, let lastIdx = string.indices.last {
            var combined = styledAttributed(String(string[..<lastIdx]), kern: 0)
            combined.append(styledAttributed(String(string[lastIdx...]), kern: trailingKern))
            return Text(combined)
        }
        return Text(styledAttributed(string, kern: trailingKern))
    }

    /// Combines `Text` fragments in a balanced binary tree via non-deprecated string interpolation
    /// so long paragraphs keep `O(log N)` SwiftUI `Text` storage depth.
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

    private static func weightTag(_ weight: Font.Weight) -> Int {
        switch weight {
        case .ultraLight: return 1
        case .thin: return 2
        case .light: return 3
        case .medium: return 5
        case .semibold: return 6
        case .bold: return 7
        case .heavy: return 8
        case .black: return 9
        default: return 4
        }
    }
}

#if canImport(UIKit)
// MARK: - Lightweight Table Column Width Estimator (Zero `UITextView`)

internal enum UIKitInlineAttributedBuilder {
    private struct WidthCacheKey: Hashable {
        let inlines: [MarkdownInline]
        let baseSizeTenths: Int
        let weightTag: Int
        let isDarkMode: Bool
    }

    @MainActor
    private static var widthCache: [WidthCacheKey: CGFloat] = [:]
    @MainActor
    private static var widthCacheOrder: [WidthCacheKey] = []
    private static let widthCacheCapacity: Int = 1024

    @MainActor
    static func clearCache() {
        widthCache.removeAll()
        widthCacheOrder.removeAll()
    }

    @MainActor
    static func measureSingleLineWidth(
        _ nodes: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: Font.Weight,
        defaultColor: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment,
        traitCollection: UITraitCollection
    ) -> CGFloat {
        guard !nodes.isEmpty else { return 0 }
        let key = WidthCacheKey(
            inlines: nodes,
            baseSizeTenths: Int((baseSize * 10.0).rounded()),
            weightTag: weightTag(baseWeight),
            isDarkMode: traitCollection.userInterfaceStyle == .dark
        )
        if let hit = widthCache[key] {
            return hit
        }
        let attributed = buildMeasurementAttributedString(
            nodes,
            baseSize: baseSize,
            baseWeight: uiFontWeight(baseWeight)
        )
        guard attributed.length > 0 else { return 0 }
        let rect = attributed.boundingRect(
            with: CGSize(width: 10_000, height: 10_000),
            options: [.usesLineFragmentOrigin, .usesFontLeading],
            context: nil
        )
        let extraPillPadding: CGFloat = MarkdownInline.requiresPillLayoutManager(nodes) ? 7.5 : 2.0
        let width = ceil(rect.width) + extraPillPadding
        widthCache[key] = width
        widthCacheOrder.append(key)
        if widthCacheOrder.count > widthCacheCapacity {
            let evicted = widthCacheOrder.removeFirst()
            widthCache.removeValue(forKey: evicted)
        }
        return width
    }

    private static func buildMeasurementAttributedString(
        _ nodes: [MarkdownInline],
        baseSize: CGFloat,
        baseWeight: UIFont.Weight,
        isBold: Bool = false,
        isCode: Bool = false,
        isKbd: Bool = false
    ) -> NSMutableAttributedString {
        let output = NSMutableAttributedString()
        for node in nodes {
            switch node {
            case .text(let s):
                let font: UIFont = isKbd
                    ? .monospacedSystemFont(ofSize: max(11.0, baseSize - 2.5), weight: .semibold)
                    : isCode
                        ? .monospacedSystemFont(ofSize: max(11.5, baseSize - 1.7), weight: isBold ? .semibold : .medium)
                        : .systemFont(ofSize: baseSize, weight: isBold ? .semibold : baseWeight)
                output.append(NSAttributedString(string: s, attributes: [.font: font]))
            case .softBreak:
                output.append(NSAttributedString(string: "\n"))
            case .code(let codeText):
                let font = UIFont.monospacedSystemFont(ofSize: max(11.5, baseSize - 1.7), weight: isBold ? .semibold : .medium)
                output.append(NSAttributedString(string: codeText, attributes: [.font: font]))
            case .keyboardKey(let keyText):
                let font = UIFont.monospacedSystemFont(ofSize: max(11.0, baseSize - 2.5), weight: .semibold)
                output.append(NSAttributedString(string: keyText, attributes: [.font: font]))
            case .strong(let children):
                output.append(buildMeasurementAttributedString(children, baseSize: baseSize, baseWeight: baseWeight, isBold: true, isCode: isCode, isKbd: isKbd))
            case .emphasis(let children), .strikethrough(let children), .underline(let children), .highlight(let children):
                output.append(buildMeasurementAttributedString(children, baseSize: baseSize, baseWeight: baseWeight, isBold: isBold, isCode: isCode, isKbd: isKbd))
            case .superscript(let text), .subscriptText(let text):
                let font = UIFont.systemFont(ofSize: max(10.0, baseSize * 0.72), weight: isBold ? .semibold : .medium)
                output.append(NSAttributedString(string: text, attributes: [.font: font]))
            case .link(let labelNodes, let destination):
                if AntigravityMarkdownParser.isGitHubPullRequestURL(destination) {
                    let iconFont = UIFont.systemFont(ofSize: max(10.0, baseSize * 0.78), weight: .medium)
                    output.append(NSAttributedString(string: "⑂ ", attributes: [.font: iconFont]))
                }
                output.append(buildMeasurementAttributedString(labelNodes, baseSize: baseSize, baseWeight: baseWeight, isBold: isBold, isCode: isCode, isKbd: isKbd))
            case .inlineMath(let latex):
                let font = UIFont.systemFont(ofSize: max(12.5, baseSize - 0.5), weight: isBold ? .semibold : .regular)
                output.append(NSAttributedString(string: MarkdownMathNormalizer.prettify(latex), attributes: [.font: font]))
            case .inlineImage(let alt, let src):
                let label = alt.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                    ? MarkdownLinkFormatting.shortFileBadge(src)
                    : alt
                let font = UIFont.monospacedSystemFont(ofSize: max(11.5, baseSize - 1.7), weight: .medium)
                output.append(NSAttributedString(string: "🖼 \(label)", attributes: [.font: font]))
            case .footnoteRef(let label):
                let font = UIFont.systemFont(ofSize: max(10.0, baseSize * 0.72), weight: .semibold)
                output.append(NSAttributedString(string: label, attributes: [.font: font]))
            case .chatMention(let handle, let raw):
                let text = (raw?.isEmpty == false) ? raw! : (handle.hasPrefix("@") ? handle : "@\(handle)")
                let font = UIFont.systemFont(ofSize: baseSize, weight: .semibold)
                output.append(NSAttributedString(string: text, attributes: [.font: font]))
            }
        }
        return output
    }

    private static func uiFontWeight(_ weight: Font.Weight) -> UIFont.Weight {
        switch weight {
        case .ultraLight: return .ultraLight
        case .thin: return .thin
        case .light: return .light
        case .medium: return .medium
        case .semibold: return .semibold
        case .bold: return .bold
        case .heavy: return .heavy
        case .black: return .black
        default: return .regular
        }
    }

    private static func weightTag(_ weight: Font.Weight) -> Int {
        switch weight {
        case .ultraLight: return 1
        case .thin: return 2
        case .light: return 3
        case .medium: return 5
        case .semibold: return 6
        case .bold: return 7
        case .heavy: return 8
        case .black: return 9
        default: return 4
        }
    }
}
#endif
