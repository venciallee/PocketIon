import CoreText
import SwiftUI
import UIKit
import AntigravityData

// MARK: - One paragraph of a reply

/// Text of a paragraph, a heading, a list item or a table cell. Native SwiftUI `Text`; code in a sentence gets its grey
/// chip from a `TextRenderer`, so there is no `UITextView` per block and nothing but the written characters in the string.
internal struct RichMarkdownInlineBlockView: View, Equatable {
    let inlines: [MarkdownInline]
    let style: MarkdownTextStyle
    let weight: Font.Weight
    let color: Color
    let strongColor: Color
    let textAlignment: TextAlignment
    let expandsToProposedWidth: Bool
    let maxLayoutWidth: CGFloat?
    let lineLimit: Int?
    let tabularDigits: Bool

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.antigravityInlineTextSelectionEnabled) private var inlineTextSelectionEnabled

    nonisolated static func == (lhs: RichMarkdownInlineBlockView, rhs: RichMarkdownInlineBlockView) -> Bool {
        lhs.style == rhs.style
            && lhs.weight == rhs.weight
            && lhs.color == rhs.color
            && lhs.strongColor == rhs.strongColor
            && lhs.textAlignment == rhs.textAlignment
            && lhs.expandsToProposedWidth == rhs.expandsToProposedWidth
            && lhs.maxLayoutWidth == rhs.maxLayoutWidth
            && lhs.lineLimit == rhs.lineLimit
            && lhs.tabularDigits == rhs.tabularDigits
            && lhs.inlines == rhs.inlines
    }

    init(
        inlines: [MarkdownInline],
        style: MarkdownTextStyle,
        weight: Font.Weight? = nil,
        color: Color,
        strongColor: Color = AntigravityTheme.inkReading,
        textAlignment: TextAlignment = .leading,
        expandsToProposedWidth: Bool = true,
        maxLayoutWidth: CGFloat? = nil,
        lineLimit: Int? = nil,
        tabularDigits: Bool = false
    ) {
        self.inlines = inlines
        self.style = style
        self.weight = weight ?? style.weight
        self.color = color
        self.strongColor = strongColor
        self.textAlignment = textAlignment
        self.expandsToProposedWidth = expandsToProposedWidth
        self.maxLayoutWidth = maxLayoutWidth
        self.lineLimit = lineLimit
        self.tabularDigits = tabularDigits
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

    private func text(_ nodes: [MarkdownInline], pointSize: CGFloat) -> Text {
        let look = MarkdownInlineLook(
            pointSize: pointSize,
            weight: weight,
            color: color,
            strongColor: strongColor,
            tabularDigits: tabularDigits
        )
        return MarkdownInline.requiresPillLayoutManager(nodes)
            ? SwiftUIInlinePillTextBuilder.buildCached(nodes, look: look)
            : Text(MarkdownInlineBuilder.buildCached(nodes, look: look))
    }

    @ViewBuilder
    private func renderChunk(_ nodes: [MarkdownInline], metrics: MarkdownTextMetrics) -> some View {
        let styled = Group {
            if MarkdownInline.requiresPillLayoutManager(nodes) {
                text(nodes, pointSize: metrics.pointSize)
                    .textRenderer(
                        InlinePillTextRenderer(
                            colorScheme: colorScheme,
                            startsOnMargin: textAlignment == .leading,
                            lineHeight: style.hasTightLines ? metrics.lineHeight : nil
                        )
                    )
            } else {
                text(nodes, pointSize: metrics.pointSize)
            }
        }
        .multilineTextAlignment(textAlignment)
        .lineSpacing(metrics.lineSpacing)
        .lineLimit(lineLimit)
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
        let metrics = style.metrics(at: textSize)
        let chunks = SafeTextChunker.splitInlineNodes(inlines)
        Group {
            if chunks.count <= 1 {
                renderChunk(chunks.first ?? inlines, metrics: metrics)
            } else {
                VStack(alignment: horizontalAlignment, spacing: metrics.lineSpacing) {
                    ForEach(chunks.indices, id: \.self) { idx in
                        renderChunk(chunks[idx], metrics: metrics)
                    }
                }
                .frame(
                    maxWidth: maxLayoutWidth ?? (expandsToProposedWidth ? .infinity : nil),
                    alignment: frameAlignment
                )
            }
        }
        .padding(.vertical, metrics.halfLeading)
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
    /// A reply's text style: follows the reader's text size and replaces `font` and `lineSpacing`.
    var style: MarkdownTextStyle?

    @Environment(\.dynamicTypeSize) private var textSize

    init(
        text: String,
        font: Font,
        color: Color,
        lineSpacing: CGFloat,
        textAlignment: TextAlignment = .leading,
        allowsTextSelection: Bool = false
    ) {
        self.text = text
        self.font = font
        self.color = color
        self.lineSpacing = lineSpacing
        self.textAlignment = textAlignment
        self.allowsTextSelection = allowsTextSelection
        self.style = nil
    }

    init(
        text: String,
        style: MarkdownTextStyle,
        color: Color,
        textAlignment: TextAlignment = .leading,
        allowsTextSelection: Bool = false
    ) {
        self.text = text
        self.font = .system(size: style.pointSize, weight: style.weight, design: style.design)
        self.color = color
        self.lineSpacing = 0
        self.textAlignment = textAlignment
        self.allowsTextSelection = allowsTextSelection
        self.style = style
    }

    private var horizontalAlignment: HorizontalAlignment {
        switch textAlignment {
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    @ViewBuilder
    private func renderChunk(_ chunk: String, font: Font, lineSpacing: CGFloat) -> some View {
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
        let metrics = style?.metrics(at: textSize)
        let activeFont = metrics?.font ?? font
        let activeSpacing = metrics?.lineSpacing ?? lineSpacing
        let chunks = SafeTextChunker.splitPlainText(text)
        Group {
            if chunks.count <= 1 {
                renderChunk(chunks.first ?? text, font: activeFont, lineSpacing: activeSpacing)
            } else {
                VStack(alignment: horizontalAlignment, spacing: activeSpacing) {
                    ForEach(chunks.indices, id: \.self) { idx in
                        renderChunk(chunks[idx], font: activeFont, lineSpacing: activeSpacing)
                    }
                }
            }
        }
        .padding(.vertical, metrics?.halfLeading ?? 0)
    }
}

// MARK: - Look of the words in a sentence

/// What the words of one block have in common. Part of every text cache key, so a cached text never outlives the
/// reader's text size.
internal struct MarkdownInlineLook: Hashable {
    let pointSize: CGFloat
    let weight: Font.Weight
    let color: Color
    /// Bold words are in ink, a step stronger than the text.
    let strongColor: Color
    var tabularDigits: Bool = false
}

/// Markup that applies to one run of words.
internal struct MarkdownInlineStyle {
    enum Script: Sendable {
        case superscript
        case subscripted
    }

    static let codeScale: CGFloat = 0.86
    static let scriptScale: CGFloat = 0.65

    var isBold = false
    var isItalic = false
    var isStrikethrough = false
    var isUnderline = false
    var isHighlight = false
    /// Code or a key. Inside a link it is only the link's own words.
    var isCode = false
    var isMath = false
    var script: Script?
    var isFootnoteRef = false
    var linkDestination: String?
    var linkLabel: String?

    var isLink: Bool { linkDestination != nil }

    var hasChip: Bool { isCode && !isLink }

    func pointSize(_ look: MarkdownInlineLook) -> CGFloat {
        if script != nil { return look.pointSize * Self.scriptScale }
        if hasChip { return look.pointSize * Self.codeScale }
        return look.pointSize
    }

    func weight(_ look: MarkdownInlineLook) -> Font.Weight {
        guard isBold else { return look.weight }
        return look.weight == .bold ? .bold : .semibold
    }

    func font(_ look: MarkdownInlineLook) -> Font {
        let design: Font.Design = hasChip ? .monospaced : isMath ? .serif : .default
        var font = Font.system(size: pointSize(look), weight: weight(look), design: design)
        if look.tabularDigits && !hasChip { font = font.monospacedDigit() }
        return (isItalic || isMath) ? font.italic() : font
    }

    /// Blue is only for what opens.
    func color(_ look: MarkdownInlineLook) -> Color {
        if isLink || isFootnoteRef { return AntigravityTheme.accentPeriwinkle }
        if isStrikethrough { return AntigravityTheme.inkMuted }
        if hasChip || isMath { return AntigravityTheme.inkReading }
        return isBold ? look.strongColor : look.color
    }

    func baselineOffset(_ look: MarkdownInlineLook) -> CGFloat {
        switch script {
        case .superscript: return look.pointSize * 0.33
        case .subscripted: return -look.pointSize * 0.1
        case nil: return 0
        }
    }

    var linkURL: URL? {
        guard let linkDestination else { return nil }
        return MarkdownLinkFormatting.resolvedActionURL(for: linkDestination, label: linkLabel)
    }
}

/// Words with one look, in reading order. The text builders and the table's measuring all start from these.
internal struct MarkdownInlineRun {
    var text: String
    var style: MarkdownInlineStyle
    /// Runs that share one chip.
    var chip: Int?
    /// Extra advance after the last character. Never a character of its own, so a copy is the text as written.
    var trailingKern: CGFloat = 0
}

internal enum MarkdownInlineRuns {
    /// Chip: 4 pt inside at both ends, 3 pt between it and a neighbouring character.
    static let chipPadding: CGFloat = 4
    static let chipAir: CGFloat = 3

    static func make(_ nodes: [MarkdownInline]) -> [MarkdownInlineRun] {
        var runs: [MarkdownInlineRun] = []
        runs.reserveCapacity(nodes.count)
        var nextChip = 1
        append(nodes, style: MarkdownInlineStyle(), nextChip: &nextChip, into: &runs)
        addChipAir(to: &runs)
        return runs
    }

    private static func append(
        _ nodes: [MarkdownInline],
        style: MarkdownInlineStyle,
        nextChip: inout Int,
        into runs: inout [MarkdownInlineRun]
    ) {
        func add(_ text: String, _ style: MarkdownInlineStyle) {
            guard !text.isEmpty else { return }
            var chip: Int?
            if style.hasChip {
                chip = nextChip
                nextChip += 1
            }
            runs.append(MarkdownInlineRun(text: text, style: style, chip: chip))
        }

        for node in nodes {
            var inner = style
            switch node {
            case .text(let text):
                add(text, style)

            case .softBreak:
                inner.isCode = false
                runs.append(MarkdownInlineRun(text: "\n", style: inner))

            case .code(let text), .keyboardKey(let text):
                inner.isCode = true
                add(text, inner)

            case .strong(let children):
                inner.isBold = true
                append(children, style: inner, nextChip: &nextChip, into: &runs)

            case .emphasis(let children):
                inner.isItalic = true
                append(children, style: inner, nextChip: &nextChip, into: &runs)

            case .strikethrough(let children):
                inner.isStrikethrough = true
                append(children, style: inner, nextChip: &nextChip, into: &runs)

            case .underline(let children):
                inner.isUnderline = true
                append(children, style: inner, nextChip: &nextChip, into: &runs)

            case .highlight(let children):
                inner.isHighlight = true
                append(children, style: inner, nextChip: &nextChip, into: &runs)

            case .superscript(let text):
                inner.script = .superscript
                add(text, inner)

            case .subscriptText(let text):
                inner.script = .subscripted
                add(text, inner)

            case .link(let label, let destination):
                inner.linkDestination = destination
                inner.linkLabel = label.map(\.plainText).joined()
                append(label, style: inner, nextChip: &nextChip, into: &runs)

            case .inlineMath(let latex):
                inner.isMath = true
                add(MarkdownMathNormalizer.prettify(latex), inner)

            case .inlineImage(let alt, let src):
                inner.linkDestination = src
                let name = alt.trimmingCharacters(in: .whitespacesAndNewlines)
                add(name.isEmpty ? MarkdownLinkFormatting.shortFileBadge(src) : name, inner)

            case .footnoteRef(let label):
                inner.script = .superscript
                inner.isFootnoteRef = true
                inner.isBold = false
                add(label, inner)

            case .chatMention(let handle, let raw):
                inner.linkDestination = "chat-mention://\(handle)"
                let written = raw.flatMap { $0.isEmpty ? nil : $0 }
                add(written ?? (handle.hasPrefix("@") ? handle : "@\(handle)"), inner)
            }
        }
    }

    /// Characters a chip needs no air beside: spaces, brackets that open, and full-width marks whose glyph is half empty.
    private static func bringsItsOwnAirBefore(_ character: Character) -> Bool {
        character.isWhitespace || "([{（【「『《〈“‘：，。、；！？）】」』》〉".contains(character)
    }

    /// No air before punctuation, so `code`. and `代码`。 read as one.
    private static func needsNoAirAfter(_ character: Character) -> Bool {
        character.isWhitespace || character.isPunctuation || "（【「『《〈“‘".contains(character)
    }

    private static func addChipAir(to runs: inout [MarkdownInlineRun]) {
        for index in runs.indices where runs[index].chip != nil {
            // Before: on the neighbour, so a chip that moves to a new line leaves the space behind.
            if index > 0, runs[index - 1].chip == nil, let last = runs[index - 1].text.last, last != "\n" {
                runs[index - 1].trailingKern = chipPadding + (bringsItsOwnAirBefore(last) ? 0 : chipAir)
            }
            // After: its own right padding, then the air.
            var after = chipPadding
            if index + 1 < runs.count, let next = runs[index + 1].text.first {
                if runs[index + 1].chip != nil {
                    after += chipAir + chipPadding
                } else if !needsNoAirAfter(next) {
                    after += chipAir
                }
            }
            runs[index].trailingKern = after
        }
    }
}

// MARK: - The grey chip

internal struct InlinePillTextAttribute: TextAttribute, Hashable, Sendable {
    enum Kind: Hashable, Sendable {
        case chip
        case highlight
    }

    let groupId: Int
    let kind: Kind
    let isWhitespace: Bool
    /// Advance added after the chip's last character: its right padding and the air after it.
    let trailingKern: CGFloat
}

/// Draws the chip behind code and the marker behind `<mark>`, line by line: a name that breaks gets a chip on each line.
internal struct InlinePillTextRenderer: TextRenderer {
    private struct Fills: Sendable {
        let chip: Color
        let highlight: Color

        static let light = Fills(isDark: false)
        static let dark = Fills(isDark: true)

        private init(isDark: Bool) {
            let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
            chip = Color(uiColor: AntigravityTheme.surfaceInlineCodeUIColor.resolvedColor(with: traits))
            highlight = Color(uiColor: AntigravityTheme.surfaceMarkHighlightUIColor.resolvedColor(with: traits))
        }
    }

    private static let verticalPadding: CGFloat = 2.5
    /// Nobody sees 5% less width. In a narrow column the padding is more than that, and the line stays as it is.
    private static let narrowestFit: CGFloat = 0.95

    private let fills: Fills
    /// Left-aligned text: a chip at the start of a line begins on the margin, and its line moves over by its padding.
    private let startsOnMargin: Bool
    /// Chips on two lines this far apart stay a point from each other.
    private let lineHeight: CGFloat?

    init(colorScheme: ColorScheme, startsOnMargin: Bool, lineHeight: CGFloat? = nil) {
        self.fills = colorScheme == .dark ? .dark : .light
        self.startsOnMargin = startsOnMargin
        self.lineHeight = lineHeight
    }

    /// No room at the sides: SwiftUI adds it to the width that lines wrap at, so full lines ran past the margin.
    /// A chip that reaches a little outside the text is still drawn whole.
    var displayPadding: EdgeInsets {
        EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0)
    }

    func draw(layout: Text.Layout, in ctx: inout GraphicsContext) {
        var widest: CGFloat?
        for (index, line) in layout.enumerated() {
            var target = ctx
            if startsOnMargin {
                let shift = chip(of: line.first) == nil ? 0 : MarkdownInlineRuns.chipPadding
                // The part of a long name before a line break has its right padding outside the line.
                let goesOn = index + 1 < layout.count
                    && chip(of: line.last).map { $0 == chip(of: layout[index + 1].first) } ?? false
                let overhang = shift + (goesOn ? MarkdownInlineRuns.chipPadding : 0)
                if overhang > 0, layout.count > 1 {
                    // A name that fills its line would reach into the margin: draw the line a little narrower. The layout
                    // stays as it is, and a line that isn't full is left alone.
                    let room = widest ?? layout.lazy.map(\.typographicBounds.rect.maxX).max() ?? 0
                    widest = room
                    let fit = room / (line.typographicBounds.rect.maxX + overhang)
                    if fit < 1, fit > Self.narrowestFit { target.scaleBy(x: fit, y: 1) }
                }
                if shift > 0 { target.translateBy(x: shift, y: 0) }
            }
            drawFills(for: line, in: &target)
            target.draw(line)
        }
    }

    private func chip(of run: Text.Layout.Run?) -> Int? {
        guard let attribute = run?[InlinePillTextAttribute.self], attribute.kind == .chip else { return nil }
        return attribute.groupId
    }

    private func drawFills(for line: Text.Layout.Line, in ctx: inout GraphicsContext) {
        var group: Int?
        var kind = InlinePillTextAttribute.Kind.chip
        var covered = CGRect.null
        var trailingKern: CGFloat = 0

        func flush() {
            defer { covered = .null }
            guard !covered.isNull, covered.width > 0 else { return }
            switch kind {
            case .highlight:
                ctx.fill(Path(covered), with: .color(fills.highlight))
            case .chip:
                let padding = MarkdownInlineRuns.chipPadding
                // The last character carries the padding and the air in its advance; a part that ends at a line break doesn't.
                let right = trailingKern > 0 ? covered.maxX - (trailingKern - padding) : covered.maxX + padding
                let left = covered.minX - padding
                let above = lineHeight.map { min(Self.verticalPadding, max(0, ($0 - covered.height - 1) / 2)) } ?? Self.verticalPadding
                let chip = CGRect(
                    x: left,
                    y: covered.minY - above,
                    width: max(1, right - left),
                    height: covered.height + above * 2
                )
                ctx.fill(
                    Path(roundedRect: chip, cornerRadius: PocketIonRadii.inlineChip, style: .continuous),
                    with: .color(fills.chip)
                )
            }
        }

        // A space at the end of a wrapped line gets no chip; one between two words of the same chip is covered by both.
        for run in line {
            guard let attribute = run[InlinePillTextAttribute.self] else {
                flush()
                group = nil
                continue
            }
            if attribute.groupId != group {
                flush()
                group = attribute.groupId
                kind = attribute.kind
                trailingKern = 0
            }
            guard !attribute.isWhitespace else { continue }
            covered = covered.union(run.typographicBounds.rect)
            trailingKern = attribute.trailingKern
        }
        flush()
    }
}

// MARK: - Text with chips

internal enum SwiftUIInlinePillTextBuilder {
    private struct CacheKey: Hashable {
        let nodes: [MarkdownInline]
        let look: MarkdownInlineLook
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

    @MainActor
    static func buildCached(_ nodes: [MarkdownInline], look: MarkdownInlineLook) -> Text {
        let key = CacheKey(nodes: nodes, look: look)
        if let hit = cache[key] {
            return hit
        }
        let built = build(nodes, look: look)
        cache[key] = built
        cacheOrder.append(key)
        if cacheOrder.count > cacheCapacity {
            let evicted = cacheOrder.removeFirst()
            cache.removeValue(forKey: evicted)
        }
        return built
    }

    static func build(_ nodes: [MarkdownInline], look: MarkdownInlineLook) -> Text {
        let runs = MarkdownInlineRuns.make(nodes)
        var fragments: [Text] = []
        fragments.reserveCapacity(runs.count)
        var pending = AttributedString()

        func flushPending() {
            guard !pending.characters.isEmpty else { return }
            fragments.append(Text(pending))
            pending = AttributedString()
        }

        for (index, run) in runs.enumerated() {
            if let chip = run.chip {
                flushPending()
                appendChip(run, id: chip, look: look, into: &fragments)
            } else if run.style.isHighlight {
                flushPending()
                fragments.append(
                    Text(MarkdownInlineBuilder.segment(run, look: look))
                        .customAttribute(
                            InlinePillTextAttribute(
                                // Far from the chips' own numbers.
                                groupId: -1 - index,
                                kind: .highlight,
                                isWhitespace: run.text == "\n",
                                trailingKern: 0
                            )
                        )
                )
            } else {
                pending.append(MarkdownInlineBuilder.segment(run, look: look))
            }
        }
        flushPending()
        return merge(fragments)
    }

    /// Words and the spaces between them are separate pieces, so a space left at a line's end paints nothing. The last
    /// character is a piece of its own: only it carries the space after the chip.
    private static func appendChip(
        _ run: MarkdownInlineRun,
        id: Int,
        look: MarkdownInlineLook,
        into fragments: inout [Text]
    ) {
        func add(_ text: Substring, isWhitespace: Bool, kern: CGFloat) {
            guard !text.isEmpty else { return }
            let piece = MarkdownInlineRun(text: String(text), style: run.style, chip: id, trailingKern: kern)
            fragments.append(
                Text(MarkdownInlineBuilder.segment(piece, look: look))
                    .customAttribute(
                        InlinePillTextAttribute(groupId: id, kind: .chip, isWhitespace: isWhitespace, trailingKern: kern)
                    )
            )
        }

        guard let last = run.text.indices.last else { return }
        var start = run.text.startIndex
        while start < last {
            let isSpace = run.text[start].isWhitespace
            var end = start
            while end < last, run.text[end].isWhitespace == isSpace { end = run.text.index(after: end) }
            add(run.text[start..<end], isWhitespace: isSpace, kern: 0)
            start = end
        }
        add(run.text[last...], isWhitespace: false, kern: run.trailingKern)
    }

    /// Combines `Text` fragments in a balanced binary tree via non-deprecated string interpolation
    /// so long paragraphs keep `O(log N)` SwiftUI `Text` storage depth.
    private static func merge(_ fragments: [Text]) -> Text {
        guard !fragments.isEmpty else { return Text(verbatim: "") }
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

// MARK: - Width of a table cell

/// Width of a cell on one line, from CoreText: no view, no layout pass, safe off the main thread.
internal enum MarkdownInlineMeasure {
    private struct WidthKey: Hashable {
        let nodes: [MarkdownInline]
        let sizeTenths: Int
        let weight: Font.Weight
    }

    @MainActor
    private static var widths: [WidthKey: CGFloat] = [:]
    @MainActor
    private static var order: [WidthKey] = []
    private static let capacity = 1024

    @MainActor
    static func clearCache() {
        widths.removeAll()
        order.removeAll()
    }

    @MainActor
    static func width(_ nodes: [MarkdownInline], metrics: MarkdownTextMetrics, weight: Font.Weight = .regular) -> CGFloat {
        guard !nodes.isEmpty else { return 0 }
        let key = WidthKey(nodes: nodes, sizeTenths: Int((metrics.pointSize * 10).rounded()), weight: weight)
        if let known = widths[key] { return known }
        let look = MarkdownInlineLook(
            pointSize: metrics.pointSize,
            weight: weight,
            color: .clear,
            strongColor: .clear,
            tabularDigits: true
        )
        let measured = measure(nodes, look: look)
        widths[key] = measured
        order.append(key)
        if order.count > capacity {
            widths.removeValue(forKey: order.removeFirst())
        }
        return measured
    }

    private static func measure(_ nodes: [MarkdownInline], look: MarkdownInlineLook) -> CGFloat {
        var widest: CGFloat = 0
        var line = NSMutableAttributedString()
        var startsWithChip = false

        func endLine() {
            defer {
                line = NSMutableAttributedString()
                startsWithChip = false
            }
            guard line.length > 0 else { return }
            let width = CTLineGetTypographicBounds(CTLineCreateWithAttributedString(line), nil, nil, nil)
            widest = max(widest, CGFloat(width) + (startsWithChip ? MarkdownInlineRuns.chipPadding : 0))
        }

        for run in MarkdownInlineRuns.make(nodes) {
            let parts = run.text.split(separator: "\n", omittingEmptySubsequences: false)
            for (index, part) in parts.enumerated() {
                if index > 0 { endLine() }
                guard !part.isEmpty else { continue }
                if line.length == 0 { startsWithChip = run.chip != nil }
                line.append(NSAttributedString(string: String(part), attributes: [.font: uiFont(run.style, look)]))
                if index == parts.count - 1, run.trailingKern > 0 {
                    // The renderer adds it after the last character.
                    line.addAttribute(.kern, value: run.trailingKern, range: NSRange(location: line.length - 1, length: 1))
                }
            }
        }
        endLine()
        // SwiftUI rounds a text's own size up to whole pixels.
        return ceil(widest) + 1
    }

    private static func uiFont(_ style: MarkdownInlineStyle, _ look: MarkdownInlineLook) -> UIFont {
        let size = style.pointSize(look)
        let weight: UIFont.Weight
        switch style.weight(look) {
        case .bold: weight = .bold
        case .semibold: weight = .semibold
        case .medium: weight = .medium
        default: weight = .regular
        }
        if style.hasChip { return .monospacedSystemFont(ofSize: size, weight: weight) }
        return look.tabularDigits
            ? .monospacedDigitSystemFont(ofSize: size, weight: weight)
            : .systemFont(ofSize: size, weight: weight)
    }
}

/// Kept for the memory-warning handler, which clears the text caches by these names.
internal enum UIKitInlineAttributedBuilder {
    @MainActor
    static func clearCache() {
        MarkdownInlineMeasure.clearCache()
        MarkdownTableLayoutCache.clear()
        MarkdownSyntaxHighlighter.clearCache()
        MarkdownDiffCache.clear()
    }
}
