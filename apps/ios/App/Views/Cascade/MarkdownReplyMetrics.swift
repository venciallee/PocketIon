import SwiftUI
import UIKit
import AntigravityData

// MARK: - Text sizes of a reply

/// Every text size a reply uses: Body 17/26 for words, Subhead 15/22 for small rows and 15/20 for table cells, Footnote
/// 13/18 for heads, captions and footnotes, 13/20 mono for code. All of them follow the reader's text size.
internal enum MarkdownTextStyle: Int, Hashable, Sendable, CaseIterable {
    case body
    case bubble
    case title2
    case title3
    case headline
    case fold
    case cell
    case label
    /// Name of a file, a plugin or a key on a surface.
    case rowTitle
    case footnote
    case code
    case formula
    case tableCell
    /// A table on its own screen: small, so twice as many columns show.
    case wideCell

    var pointSize: CGFloat {
        switch self {
        case .body, .bubble, .headline, .fold, .rowTitle: return 17
        case .title2: return 22
        case .title3, .formula: return 20
        case .cell, .label, .tableCell: return 15
        case .footnote, .code, .wideCell: return 13
        }
    }

    /// Distance between two baselines at the default text size.
    var lineHeight: CGFloat {
        switch self {
        case .body, .fold: return 26
        case .bubble, .headline: return 24
        case .title2: return 28
        case .title3: return 25
        case .cell, .label, .rowTitle: return 22
        case .footnote: return 18
        case .code, .tableCell: return 20
        case .formula: return 32
        case .wideCell: return 17.4
        }
    }

    /// The lines of a cell are so near each other that the chips behind code would touch.
    var hasTightLines: Bool { self == .tableCell || self == .wideCell }

    var weight: Font.Weight {
        switch self {
        case .title2: return .bold
        case .title3, .headline, .label: return .semibold
        case .fold: return .medium
        default: return .regular
        }
    }

    var design: Font.Design {
        switch self {
        case .code: return .monospaced
        case .formula: return .serif
        default: return .default
        }
    }

    private var uiTextStyle: UIFont.TextStyle {
        switch self {
        case .body, .bubble, .fold, .rowTitle: return .body
        case .title2: return .title2
        case .title3, .formula: return .title3
        case .headline: return .headline
        case .cell, .label, .tableCell: return .subheadline
        case .footnote, .code, .wideCell: return .footnote
        }
    }

    /// Sizes at the reader's text size. Worked out once per style and text size (a closed set), then read from a table.
    @MainActor
    func metrics(at textSize: DynamicTypeSize) -> MarkdownTextMetrics {
        let key = MetricsKey(style: self, textSize: textSize)
        if let known = MarkdownTextStyle.metricsTable[key] { return known }
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(textSize))
        let scaled = max(
            PocketIonTypography.minimumPointSize,
            UIFontMetrics(forTextStyle: uiTextStyle).scaledValue(for: pointSize, compatibleWith: traits)
        )
        let font: UIFont = design == .monospaced
            ? .monospacedSystemFont(ofSize: scaled, weight: .regular)
            : .systemFont(ofSize: scaled)
        let target = lineHeight * scaled / pointSize
        let made = MarkdownTextMetrics(
            style: self,
            pointSize: scaled,
            lineHeight: target,
            lineSpacing: max(0, target - font.lineHeight)
        )
        MarkdownTextStyle.metricsTable[key] = made
        return made
    }

    private struct MetricsKey: Hashable {
        let style: MarkdownTextStyle
        let textSize: DynamicTypeSize
    }

    @MainActor
    private static var metricsTable: [MetricsKey: MarkdownTextMetrics] = [:]
}

internal struct MarkdownTextMetrics: Equatable, Sendable {
    let style: MarkdownTextStyle
    let pointSize: CGFloat
    let lineHeight: CGFloat
    /// What SwiftUI adds between lines to get `lineHeight`.
    let lineSpacing: CGFloat

    /// Half of it belongs above the first line and half below the last, so a block is as tall as its lines.
    var halfLeading: CGFloat { lineSpacing / 2 }

    /// How much bigger than designed the reader's text is.
    var scale: CGFloat { pointSize / style.pointSize }

    var font: Font { font(weight: style.weight) }

    func font(weight: Font.Weight) -> Font {
        .system(size: pointSize, weight: weight, design: style.design)
    }
}

// MARK: - Plain text in one of the reply's sizes

private struct MarkdownTextModifier: ViewModifier {
    let style: MarkdownTextStyle
    let weight: Font.Weight?
    @Environment(\.dynamicTypeSize) private var textSize

    func body(content: Content) -> some View {
        let metrics = style.metrics(at: textSize)
        content
            .font(metrics.font(weight: weight ?? style.weight))
            .lineSpacing(metrics.lineSpacing)
            .padding(.vertical, metrics.halfLeading)
    }
}

internal extension View {
    /// Size, weight and line distance of a reply's text style, at the reader's text size.
    func markdownText(_ style: MarkdownTextStyle, weight: Font.Weight? = nil) -> some View {
        modifier(MarkdownTextModifier(style: style, weight: weight))
    }
}

// MARK: - Space between blocks

internal enum MarkdownSpacing {
    static let block: CGFloat = 16
    static let listItem: CGFloat = 8
    static let aboveHeading: CGFloat = 28
    static let belowHeading: CGFloat = 8
    static let caption: CGFloat = 8

    /// Where a list's text starts.
    static let listTextEdge: CGFloat = 24
    static let taskTextEdge: CGFloat = 30
}
