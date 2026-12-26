import Foundation

/// How a Markdown table is laid out in a reply. Pure numbers in, pure numbers out, so both platforms agree
/// (Kotlin twin: `shared/core-markdown MarkdownTableLayoutPolicy.kt`, same numbers, same test cases).
///
/// - It fits, or only its first column has to wrap: a plain grid.
/// - Up to three columns, too wide: a list of records (title, a short column at the right, the rest under it).
/// - Four columns or more, too wide: the whole table swipes as one; the last column in view is always cut through its
///   text, which is how you can tell there is more.
/// - One name for several rows: the name goes above them, and the rest is laid out without that column.
public enum MarkdownTableLayoutPolicy {

    // MARK: - Numbers

    public static let columnGap = Double(PocketIonSpec.Table.column)
    /// In a table that swipes, the first column wraps in at most this share of the viewport.
    public static let firstColumnShare: Double = 0.5
    /// In a grid, a first column that has to wrap keeps at least this share of the width.
    public static let wrappedFirstShare: Double = 0.4
    /// The widest column of a table with one row keeps at least this share, if it wraps so that the table is a grid.
    public static let wrappedWidestShare: Double = 0.25
    /// Short names get this much of a table that moves: then the columns beside them are narrow enough for four at its end.
    public static let shortFirstShare: Double = 0.25
    /// So many columns are in view beside the first one: two whole ones and most of a third.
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
        let rest = naturalWidths.dropFirst().reduce(0, +) + gap * Double(count - 1)
        if naturalWidths[0] + rest <= available { return .grid }
        // Only the first column is too wide: it wraps in what is left.
        if rest <= available * (1 - wrappedFirstShare) { return .grid }
        return count <= 3 ? .records : .swipe
    }

    /// `shape` of a table with this many `rows` written. One row doesn't tell whether its name is for several rows, and then
    /// its column goes. If that leaves a grid, the table is one already and its widest column wraps, or it would begin to
    /// move with the first row and stop with the second.
    public static func shape(naturalWidths: [Double], available: Double, rows: Int, gap: Double = columnGap) -> Shape {
        let plain = shape(naturalWidths: naturalWidths, available: available, gap: gap)
        guard plain != .grid, rows <= 1, naturalWidths.count >= 3, let widest = naturalWidths.max() else { return plain }
        let left = available - gap * Double(naturalWidths.count - 1) - (naturalWidths.reduce(0, +) - widest)
        let withoutNames = shape(naturalWidths: Array(naturalWidths.dropFirst()), available: available, gap: gap)
        return withoutNames == .grid && left >= available * wrappedWidestShare ? .grid : plain
    }

    // MARK: - Grid

    /// Widths of the columns of a grid, without the gaps between them. With those they are as wide as `available`: what is
    /// left over goes to the columns by their size, as on the web. If they are too wide, one wraps in what the others leave:
    /// the first, or in a table with one row the widest.
    public static func gridWidths(naturalWidths: [Double], available: Double, gap: Double = columnGap) -> [Double] {
        let count = naturalWidths.count
        guard count > 1 else { return naturalWidths.map { _ in available } }
        let gaps = gap * Double(count - 1)
        let text = naturalWidths.reduce(0, +)
        guard text > 0 else { return naturalWidths.map { _ in max(0, available - gaps) / Double(count) } }
        let free = available - gaps - text
        if free >= 0 { return naturalWidths.map { $0 + free * $0 / text } }
        let rest = text - naturalWidths[0] + gaps
        let wrapsFirst = rest <= available * (1 - wrappedFirstShare)
        let wraps = wrapsFirst ? 0 : naturalWidths.indices.reduce(0) { naturalWidths[$1] > naturalWidths[$0] ? $1 : $0 }
        return naturalWidths.indices.map { $0 == wraps ? max(0, naturalWidths[$0] + free) : naturalWidths[$0] }
    }

    // MARK: - One name for several rows

    /// The rows where a new name starts, or nil. Once there it stays while rows are added: the names go up once at most.
    public static func groupStarts(firstColumn: [String], columns: Int) -> [Int]? {
        guard columns >= 3, let first = firstColumn.first, !isBlank(first) else { return nil }
        var names = 0
        var empty = 0
        let isGrouped = firstColumn.contains { cell in
            if isBlank(cell) { empty += 1 } else { names += 1 }
            return empty >= names
        }
        return isGrouped ? firstColumn.indices.filter { !isBlank(firstColumn[$0]) } : nil
    }

    /// `groupStarts` for whole rows.
    public static func groupStarts(rows: [[String]], columns: Int) -> [Int]? {
        groupStarts(firstColumn: rows.prefix(writtenRows(rows)).map { $0.first ?? "" }, columns: columns)
    }

    /// How many rows say something. A last row without a word in it is still being written, and doesn't yet.
    public static func writtenRows(_ rows: [[String]]) -> Int {
        rows.last?.allSatisfy(isBlank) == true ? rows.count - 1 : rows.count
    }

    private static func isBlank(_ text: String) -> Bool {
        text.allSatisfy(\.isWhitespace)
    }

    /// What VoiceOver and TalkBack say for a name above its rows, with the head its column had: "Area: Build".
    public static func groupLabel(head: String, name: String, chinese: Bool) -> String {
        if isBlank(head) { return name }
        return chinese ? "\(head)：\(name)" : "\(head): \(name)"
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
        /// Widths of all columns. The text of every column but the first starts `columnGap` into it.
        public let widths: [Double]

        public init(widths: [Double]) {
            self.widths = widths
        }

        public var contentWidth: Double { widths.reduce(0, +) }
    }

    /// - Parameter widensFirst: whether short cells of the first column get `shortFirstShare`. Not if they are numbers or
    ///   stand at the right of their column: that would be empty space at the left.
    public static func swipe(naturalWidths: [Double], viewport: Double, widensFirst: Bool = true) -> Swipe {
        guard let title = naturalWidths.first, viewport > 0 else { return Swipe(widths: []) }
        let least = widensFirst ? viewport * shortFirstShare : 0
        let first = min(max(title, least), viewport * firstColumnShare)
        let room = viewport - first
        let others = naturalWidths.dropFirst()

        func widths(base: Double) -> [Double] {
            others.map { max(base, $0 + columnGap) }
        }

        let base = room / columnsInView
        let plain = widths(base: base)
        if !hasEdge(near: room, widths: plain) { return Swipe(widths: [first] + plain) }
        // Widen point by point until the column at the edge is cut. Forty points move every edge out of the way unless a
        // single long column causes it, and that one can't be moved: then the plain widths stand.
        for extra in 1...40 {
            let wider = widths(base: base + Double(extra))
            if !hasEdge(near: room, widths: wider) { return Swipe(widths: [first] + wider) }
        }
        return Swipe(widths: [first] + plain)
    }

    private static func hasEdge(near room: Double, widths: [Double]) -> Bool {
        var edge = 0.0
        for width in widths {
            edge += width
            if abs(edge - room) < edgeTolerance { return true }
            if edge > room + edgeTolerance { return false }
        }
        return false
    }

    // MARK: - What is in view

    /// 1-based range of the columns whose text is fully in view, the first one counted like the others: an eight-column
    /// table reads "1–3 of 8" at the start and "5–8 of 8" at the end.
    ///
    /// - Parameter leadingAir: blank points at the left of each column's cells. Numbers sit at the right of their column,
    ///   so a column that is slightly out of view is still readable. Missing values count as 0.
    public static func visibleRange(
        offset: Double,
        widths: [Double],
        viewport: Double,
        leadingAir: [Double] = []
    ) -> ClosedRange<Int> {
        guard !widths.isEmpty else { return 1...1 }
        let farthest = max(0, widths.reduce(0, +) - viewport)
        let start = min(max(0, offset), farthest)
        let end = start + viewport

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

        // No column fits in the view: the one that fills most of it.
        return ((lowest ?? nearest) + 1)...((highest ?? nearest) + 1)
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
