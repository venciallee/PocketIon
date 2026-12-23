import Foundation

/// How a Markdown table is laid out in a reply. Pure numbers in, pure numbers out, so both platforms agree
/// (Kotlin twin: `shared/core-markdown MarkdownTableLayoutPolicy.kt`, same numbers, same test cases).
///
/// - It fits: a plain grid.
/// - Up to three columns, too wide: a list of records (title, a short column at the right, the rest under it).
/// - Four columns or more, too wide: the first column holds still and the others swipe; the last column in view is
///   always cut through its text, which is how you can tell there is more.
public enum MarkdownTableLayoutPolicy {

    // MARK: - Numbers

    public static let columnGap: Double = 16
    public static let swipeCellAir: Double = 12
    /// The still column never takes more than this share of the viewport.
    public static let stillColumnShare: Double = 0.4
    /// So many moving columns are in view at once: two whole ones and most of a third.
    public static let columnsInView: Double = 2.72
    /// A column edge closer than this to the viewport edge would look like the end of the table.
    public static let edgeTolerance: Double = 14
    /// A cell longer than this share of the viewport wraps instead of making its column wider.
    public static let longestCellShare: Double = 0.62

    // MARK: - Shape

    public enum Shape: String, Sendable, Equatable {
        case grid
        case records
        case swipe
    }

    /// `naturalWidths[j]` is the widest cell of column j, head included, on one line.
    public static func shape(naturalWidths: [Double], available: Double, gap: Double = columnGap) -> Shape {
        let count = naturalWidths.count
        guard count > 1 else { return .grid }
        let needed = naturalWidths.reduce(0, +) + gap * Double(count - 1)
        if needed <= available { return .grid }
        return count <= 3 ? .records : .swipe
    }

    // MARK: - Records

    public struct Records: Sendable, Equatable {
        /// The column at the right of the title, if one is short enough.
        public let side: Int?
        /// The columns under the title, in their own order.
        public let rest: [Int]

        public init(side: Int?, rest: [Int]) {
            self.side = side
            self.rest = rest
        }
    }

    public static func records(naturalWidths: [Double], available: Double) -> Records {
        guard naturalWidths.count > 1 else { return Records(side: nil, rest: []) }
        let others = Array(1..<naturalWidths.count)
        var narrowest = others[0]
        for column in others where naturalWidths[column] < naturalWidths[narrowest] {
            narrowest = column
        }
        let side: Int? = naturalWidths[narrowest] <= available / 3 ? narrowest : nil
        return Records(side: side, rest: others.filter { $0 != side })
    }

    // MARK: - Swipe

    public struct Swipe: Sendable, Equatable {
        /// Width of the still first column.
        public let first: Double
        /// Widths of the moving columns (table columns 1, 2, 3 ...).
        public let widths: [Double]

        public init(first: Double, widths: [Double]) {
            self.first = first
            self.widths = widths
        }

        public var contentWidth: Double { widths.reduce(0, +) }
    }

    public static func swipe(naturalWidths: [Double], viewport: Double) -> Swipe {
        guard let title = naturalWidths.first, viewport > 0 else { return Swipe(first: 0, widths: []) }
        let first = min(title, viewport * stillColumnShare)
        let track = viewport - first
        let moving = naturalWidths.dropFirst()

        func widths(base: Double) -> [Double] {
            moving.map { max(base, $0 + swipeCellAir) }
        }

        let base = track / columnsInView
        let plain = widths(base: base)
        if !hasEdge(near: track, widths: plain) { return Swipe(first: first, widths: plain) }
        // Widen point by point until the column at the edge is cut. Forty points move every edge out of the way unless a
        // single long column causes it, and that one can't be moved: then the plain widths stand.
        for extra in 1...40 {
            let wider = widths(base: base + Double(extra))
            if !hasEdge(near: track, widths: wider) { return Swipe(first: first, widths: wider) }
        }
        return Swipe(first: first, widths: plain)
    }

    private static func hasEdge(near track: Double, widths: [Double]) -> Bool {
        var edge = 0.0
        for width in widths {
            edge += width
            if abs(edge - track) < edgeTolerance { return true }
            if edge > track + edgeTolerance { return false }
        }
        return false
    }

    // MARK: - What is in view

    /// 1-based range of the columns whose text is fully in view. The still first column counts only at the start, so an
    /// eight-column table reads "1–3 of 8" there and "6–8 of 8" at the end.
    ///
    /// - Parameter leadingAir: blank points at the left of each moving column's cells. Numbers sit at the right of their
    ///   column, so a column slightly under the still one is still readable. Missing values count as 0.
    public static func visibleRange(
        offset: Double,
        first: Double,
        widths: [Double],
        viewport: Double,
        leadingAir: [Double] = []
    ) -> ClosedRange<Int> {
        guard !widths.isEmpty else { return 1...1 }
        let track = viewport - first
        let farthest = max(0, widths.reduce(0, +) - track)
        let start = min(max(0, offset), farthest)
        let end = start + track

        var lowest: Int?
        var highest: Int?
        var nearest = 0
        var nearestOverlap = -1.0
        var left = 0.0
        for (index, width) in widths.enumerated() {
            let right = left + width
            let air = index < leadingAir.count ? min(max(0, leadingAir[index]), width) : 0
            if left + air >= start - 0.5 && right <= end + 0.5 {
                if lowest == nil { lowest = index }
                highest = index
            }
            let overlap = min(right, end) - max(left, start)
            if overlap > nearestOverlap {
                nearestOverlap = overlap
                nearest = index
            }
            left = right
        }

        if start <= 0.5 { return 1...((highest ?? -1) + 2) }
        // Moving column 0 is table column 2.
        return ((lowest ?? nearest) + 2)...((highest ?? nearest) + 2)
    }

    /// "1–3 of 8 columns".
    public static func caption(_ range: ClosedRange<Int>, count: Int, chinese: Bool) -> String {
        if range.lowerBound == range.upperBound {
            return chinese
                ? "第 \(range.lowerBound) 列，共 \(count) 列"
                : "\(range.lowerBound) of \(count) columns"
        }
        return chinese
            ? "第 \(range.lowerBound)–\(range.upperBound) 列，共 \(count) 列"
            : "\(range.lowerBound)–\(range.upperBound) of \(count) columns"
    }

    // MARK: - Numbers go right

    /// Columns whose every filled body cell is a number or a measure (`1,204`, `38 ms`, `99.95%`, `$3.20`, `2m 14s`).
    /// A dash or an empty cell says nothing either way.
    public static func numericColumns(rows: [[String]], count: Int) -> [Bool] {
        (0..<max(0, count)).map { column in
            var found = false
            for row in rows where column < row.count {
                let text = row[column].trimmingCharacters(in: .whitespacesAndNewlines)
                if text.isEmpty || text == "—" || text == "–" || text == "-" { continue }
                guard isMetric(text) else { return false }
                found = true
            }
            return found
        }
    }

    public static func isMetric(_ text: String) -> Bool {
        let tokens = text.split(whereSeparator: \.isWhitespace)
        guard let head = tokens.first, tokens.count <= 3, isMetricToken(head) else { return false }
        return tokens.dropFirst().allSatisfy { isUnit($0) || isMetricToken($0) }
    }

    private static func isUnit(_ token: Substring) -> Bool {
        token == "%" || (token.count <= 4 && token.allSatisfy { $0.isLetter || $0 == "/" })
    }

    private static func isMetricToken(_ token: Substring) -> Bool {
        var rest = token
        while let mark = rest.first, "+-−±~≈<>≤≥$€£¥".contains(mark) { rest = rest.dropFirst() }
        guard let digit = rest.first, digit.isASCII, digit.isNumber else { return false }
        var letters = 0
        for mark in rest {
            if mark.isASCII && mark.isNumber { continue }
            if ".,:/%_×".contains(mark) { continue }
            guard mark.isLetter else { return false }
            letters += 1
            if letters > 4 { return false }
        }
        return true
    }
}
