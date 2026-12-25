import SwiftUI
import UIKit
import AntigravityData

private let tableColumnGap = CGFloat(MarkdownTableLayoutPolicy.columnGap)
private let tableCellAir = CGFloat(MarkdownTableLayoutPolicy.swipeCellAir)

// MARK: - A table's cells and what they measure

internal struct MarkdownTableData: Equatable {
    let headers: [[MarkdownInline]]
    let alignments: [MarkdownTableAlignment]
    let rows: [[[MarkdownInline]]]

    var columnCount: Int {
        max(headers.count, rows.reduce(0) { max($0, $1.count) })
    }

    func cell(row: Int, column: Int) -> [MarkdownInline] {
        column < rows[row].count ? rows[row][column] : []
    }

    func header(_ column: Int) -> [MarkdownInline] {
        column < headers.count ? headers[column] : []
    }

    /// Tabs between the cells: what a sheet, a note or a message takes as a table.
    var plainText: String {
        func line(_ cells: [[MarkdownInline]]) -> String {
            cells
                .map { $0.map(\.plainText).joined().replacingOccurrences(of: "\n", with: " ") }
                .joined(separator: "\t")
        }
        return ([headers] + rows).filter { !$0.isEmpty }.map(line).joined(separator: "\n")
    }
}

/// Everything about a table that needs its text read or measured. Worked out once per table, width and text size.
internal struct MarkdownTableLayout {
    let shape: MarkdownTableLayoutPolicy.Shape
    let alignments: [TextAlignment]
    let isNumeric: [Bool]
    /// GRID: every column with the gap after it, together as wide as the reply.
    let gridWidths: [CGFloat]
    let records: MarkdownTableLayoutPolicy.Records
    let naturalWidths: [CGFloat]
    let swipe: MarkdownTableLayoutPolicy.Swipe
    let stillWidth: CGFloat
    let movingWidths: [CGFloat]
    let leadingAir: [Double]
    /// SWIPE: cells that may take more than one line, by row. The still column is as tall as they are.
    let tallCells: [Int: [Int]]
}

@MainActor
internal enum MarkdownTableLayoutCache {
    private struct Entry {
        let table: MarkdownTableData
        let width: CGFloat
        let layout: MarkdownTableLayout
    }

    private static var entries: [Int: Entry] = [:]
    private static var order: [Int] = []
    private static let capacity = 48

    /// Width of the last table, so the next one is right in its first frame.
    static var lastWidth: CGFloat = 0

    static func layout(
        of table: MarkdownTableData,
        width: CGFloat,
        textSize: DynamicTypeSize
    ) -> MarkdownTableLayout {
        // The same reply gives the same arrays, and comparing an array with itself doesn't look at its cells.
        var hasher = Hasher()
        hasher.combine(table.rows.count)
        hasher.combine(table.headers.first)
        hasher.combine(table.rows.last?.last)
        hasher.combine(width)
        hasher.combine(textSize)
        let key = hasher.finalize()
        if let entry = entries[key], entry.width == width, entry.table == table {
            return entry.layout
        }
        let layout = make(table, width: width, textSize: textSize)
        if entries.updateValue(Entry(table: table, width: width, layout: layout), forKey: key) == nil {
            order.append(key)
            if order.count > capacity { entries.removeValue(forKey: order.removeFirst()) }
        }
        return layout
    }

    static func clear() {
        entries.removeAll()
        order.removeAll()
    }

    private static func make(
        _ table: MarkdownTableData,
        width: CGFloat,
        textSize: DynamicTypeSize
    ) -> MarkdownTableLayout {
        let count = table.columnCount
        let cell = MarkdownTextStyle.cell.metrics(at: textSize)
        let head = MarkdownTextStyle.footnote.metrics(at: textSize)
        let texts = MarkdownTableMeasure.texts(of: table)
        let numeric = MarkdownTableLayoutPolicy.numericColumns(rows: texts, count: count)
        let longest: CGFloat = width * CGFloat(MarkdownTableLayoutPolicy.longestCellShare)
        let measured: [CGFloat] = MarkdownTableMeasure.naturalWidths(
            of: table,
            texts: texts,
            count: count,
            cell: cell,
            head: head
        )
        let natural: [CGFloat] = measured.map { min($0, longest) }
        let available = Double(width)
        let shape = MarkdownTableLayoutPolicy.shape(naturalWidths: measured.map { Double($0) }, available: available)
        let swipe = shape == .swipe
            ? MarkdownTableLayoutPolicy.swipe(naturalWidths: natural.map { Double($0) }, viewport: available)
            : MarkdownTableLayoutPolicy.Swipe(first: 0, widths: [])
        let movingWidths: [CGFloat] = swipe.widths.map { CGFloat($0) }
        let alignments = (0..<count).map { column in
            MarkdownTableMeasure.alignment(of: table, column: column, isNumeric: numeric[column])
        }

        var tallCells: [Int: [Int]] = [:]
        for (index, columnWidth) in movingWidths.enumerated() where measured[index + 1] > natural[index + 1] {
            let column = index + 1
            let room: CGFloat = (columnWidth - tableCellAir) * 0.8
            for (row, cells) in texts.enumerated() where column < cells.count {
                let rough = MarkdownTableMeasure.roughWidth(cells[column], pointSize: cell.pointSize)
                if rough > room || cells[column].contains("\n") {
                    tallCells[row, default: []].append(column)
                }
            }
        }

        var leadingAir: [Double] = []
        for (index, columnWidth) in movingWidths.enumerated() {
            let free = Double(columnWidth - natural[index + 1])
            switch alignments[index + 1] {
            case .leading: leadingAir.append(MarkdownTableLayoutPolicy.swipeCellAir)
            case .center: leadingAir.append(max(MarkdownTableLayoutPolicy.swipeCellAir, free / 2))
            case .trailing: leadingAir.append(free)
            }
        }

        return MarkdownTableLayout(
            shape: shape,
            alignments: alignments,
            isNumeric: numeric,
            gridWidths: shape == .grid ? gridWidths(natural: measured, available: width) : [],
            records: shape == .records
                ? MarkdownTableLayoutPolicy.records(naturalWidths: measured.map { Double($0) }, available: available)
                : MarkdownTableLayoutPolicy.Records(side: nil, rest: []),
            naturalWidths: natural,
            swipe: swipe,
            stillWidth: CGFloat(swipe.first),
            movingWidths: movingWidths,
            leadingAir: leadingAir,
            tallCells: tallCells
        )
    }

    /// What is left over goes to the columns by their size, as on the web.
    private static func gridWidths(natural: [CGFloat], available: CGFloat) -> [CGFloat] {
        guard !natural.isEmpty else { return [] }
        let gaps: CGFloat = tableColumnGap * CGFloat(natural.count - 1)
        let text: CGFloat = natural.reduce(0, +)
        guard text > 0, natural.count > 1 else { return [available] }
        let extra: CGFloat = max(0, available - text - gaps)
        var widths: [CGFloat] = natural.map { floor($0 + extra * $0 / text) + tableColumnGap }
        widths[widths.count - 1] = max(1, available - widths.dropLast().reduce(0, +))
        return widths
    }
}

internal enum MarkdownTableMeasure {
    static func texts(of table: MarkdownTableData) -> [[String]] {
        table.rows.map { row in row.map { $0.map(\.plainText).joined() } }
    }

    /// The widest cell of each column on one line. Only the few cells that look longest are measured, and each of those
    /// once: a cell keeps its width while the rest of the table still streams in.
    @MainActor
    static func naturalWidths(
        of table: MarkdownTableData,
        texts: [[String]],
        count: Int,
        cell: MarkdownTextMetrics,
        head: MarkdownTextMetrics
    ) -> [CGFloat] {
        (0..<count).map { column in
            var widest = MarkdownInlineMeasure.width(table.header(column), metrics: head)
            var candidates: [(rough: CGFloat, row: Int)] = []
            for (row, cells) in texts.enumerated() where column < cells.count {
                let rough = roughWidth(cells[column], pointSize: cell.pointSize)
                if candidates.count == 3 {
                    guard rough > candidates[2].rough else { continue }
                    candidates.removeLast()
                }
                let place = candidates.firstIndex { rough > $0.rough } ?? candidates.count
                candidates.insert((rough, row), at: place)
            }
            for candidate in candidates {
                widest = max(widest, MarkdownInlineMeasure.width(table.cell(row: candidate.row, column: column), metrics: cell))
            }
            return widest
        }
    }

    /// What the Markdown says, or by what is in the column: numbers go right.
    static func alignment(of table: MarkdownTableData, column: Int, isNumeric: Bool) -> TextAlignment {
        switch column < table.alignments.count ? table.alignments[column] : .automatic {
        case .automatic: return isNumeric ? .trailing : .leading
        case .leading: return .leading
        case .center: return .center
        case .trailing: return .trailing
        }
    }

    /// Longest line by counting characters: a full-width one is an em, any other 0.6 em.
    static func roughWidth(_ text: String, pointSize: CGFloat) -> CGFloat {
        var longest: CGFloat = 0
        var line: CGFloat = 0
        for scalar in text.unicodeScalars {
            if scalar == "\n" {
                longest = max(longest, line)
                line = 0
            } else {
                line += scalar.value >= 0x2E80 ? 1 : 0.6
            }
        }
        return max(longest, line) * pointSize
    }
}

// MARK: - Table in a reply

/// No frame, no fill. Fits: a grid. Up to three columns that don't fit: a list of records. More: the first column holds
/// still and the rest swipes.
internal struct MarkdownTableCardView: View {
    let table: MarkdownTableData
    let title: String?

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.antigravityOpenTableFullScreen) private var parentOpenTableFullScreen
    @State private var width: CGFloat = MarkdownTableLayoutCache.lastWidth
    @State private var showsWholeTable = false
    @Namespace private var tableZoomNamespace

    private static let tableZoomSourceID = "markdown-table-card"

    init(
        headers: [[MarkdownInline]],
        alignments: [MarkdownTableAlignment],
        rows: [[[MarkdownInline]]],
        title: String? = nil
    ) {
        self.table = MarkdownTableData(headers: headers, alignments: alignments, rows: rows)
        self.title = title
    }

    private func openFullScreenTable() {
        let resolvedTitle = title ?? lang.t("Table", "表格")
        if let parentOpenTableFullScreen {
            parentOpenTableFullScreen(
                MarkdownTableFullScreenPresentation(
                    headers: table.headers,
                    alignments: table.alignments,
                    rows: table.rows,
                    title: resolvedTitle
                )
            )
        } else {
            showsWholeTable = true
        }
    }

    var body: some View {
        if table.columnCount > 0 {
            // 360: a phone's reply, until the first table has told its width.
            let layout = MarkdownTableLayoutCache.layout(of: table, width: width > 1 ? width : 360, textSize: textSize)
            let tableContent = Group {
                switch layout.shape {
                case .grid:
                    MarkdownTableGridView(table: table, layout: layout)
                case .records:
                    MarkdownTableRecordsView(table: table, layout: layout)
                case .swipe:
                    MarkdownTableSwipeView(table: table, layout: layout, viewport: width > 1 ? width : 360) {
                        openFullScreenTable()
                    }
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .onGeometryChange(for: CGFloat.self) { proxy in
                floor(proxy.size.width)
            } action: { newWidth in
                guard newWidth > 1, abs(newWidth - width) > 0.5 else { return }
                width = newWidth
                MarkdownTableLayoutCache.lastWidth = newWidth
            }
            .contentShape(Rectangle())
            .contextMenu {
                Button {
                    MarkdownClipboardHelper.copyText(table.plainText)
                } label: {
                    Label(lang.t("Copy table", "拷贝表格"), systemImage: "doc.on.doc")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("markdown-table-card")

            if parentOpenTableFullScreen != nil {
                tableContent
            } else {
                tableContent
                    .pocketIonZoomTransitionSource(id: Self.tableZoomSourceID, in: tableZoomNamespace)
                    .fullScreenCover(isPresented: $showsWholeTable) {
                        MarkdownTableFullScreenView(table: table, title: title ?? lang.t("Table", "表格"))
                            .pocketIonZoomTransitionDestination(sourceID: Self.tableZoomSourceID, in: tableZoomNamespace)
                    }
            }
        }
    }
}

private struct MarkdownTableRule: View {
    let isStrong: Bool

    var body: some View {
        Rectangle()
            .fill(isStrong ? AntigravityTheme.hairlineStrong : AntigravityTheme.glassHairline)
            .frame(height: 1)
            .accessibilityHidden(true)
    }
}

/// One cell: Subhead for the body, Footnote for the head.
private struct MarkdownTableCell: View {
    let inlines: [MarkdownInline]
    let style: MarkdownTextStyle
    let color: Color
    var alignment: TextAlignment = .leading
    var isNumeric = false
    var lineLimit: Int?

    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        RichMarkdownInlineBlockView(
            inlines: inlines,
            style: style,
            color: color,
            textAlignment: alignment,
            lineLimit: lineLimit,
            tabularDigits: isNumeric
        )
        .equatable()
        // An empty cell is one line tall too.
        .frame(minHeight: style.metrics(at: textSize).lineHeight, alignment: .top)
    }
}

private extension View {
    /// Name and frame of a whole row for VoiceOver and the UI tests, not only of the letters in it.
    func markdownTableRow(_ identifier: String) -> some View {
        contentShape(.accessibility, Rectangle())
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(identifier)
    }
}

// MARK: Grid

private struct MarkdownTableGridView: View {
    let table: MarkdownTableData
    let layout: MarkdownTableLayout

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !table.headers.isEmpty {
                row { column in
                    MarkdownTableCell(
                        inlines: table.header(column),
                        style: .footnote,
                        color: AntigravityTheme.inkMuted,
                        alignment: layout.alignments[column]
                    )
                }
                .padding(.bottom, 8)
                .markdownTableRow("markdown-table-header")
                MarkdownTableRule(isStrong: true)
            }
            ForEach(table.rows.indices, id: \.self) { index in
                let isLast = index == table.rows.count - 1
                row { column in
                    MarkdownTableCell(
                        inlines: table.cell(row: index, column: column),
                        style: .cell,
                        color: column == 0 ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
                        alignment: layout.alignments[column],
                        isNumeric: layout.isNumeric[column]
                    )
                }
                .padding(.top, 10)
                .padding(.bottom, isLast ? 0 : 10)
                .markdownTableRow("markdown-table-row-\(index)")
                if !isLast { MarkdownTableRule(isStrong: false) }
            }
        }
    }

    private func row<Cell: View>(@ViewBuilder cell: @escaping (Int) -> Cell) -> some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(layout.gridWidths.indices, id: \.self) { column in
                cell(column)
                    .padding(.trailing, column == layout.gridWidths.count - 1 ? 0 : tableColumnGap)
                    .frame(width: layout.gridWidths[column])
            }
        }
    }
}

// MARK: Records

private struct MarkdownTableRecordsView: View {
    let table: MarkdownTableData
    let layout: MarkdownTableLayout

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !table.headers.isEmpty {
                HStack(alignment: .top, spacing: tableColumnGap) {
                    MarkdownTableCell(inlines: table.header(0), style: .footnote, color: AntigravityTheme.inkMuted)
                    if let side = layout.records.side {
                        MarkdownTableCell(
                            inlines: table.header(side),
                            style: .footnote,
                            color: AntigravityTheme.inkMuted,
                            alignment: .trailing
                        )
                        .frame(width: layout.naturalWidths[side])
                    }
                }
                .padding(.bottom, 8)
                .markdownTableRow("markdown-table-header")
                MarkdownTableRule(isStrong: true)
            }
            ForEach(table.rows.indices, id: \.self) { index in
                let isLast = index == table.rows.count - 1
                record(index)
                    .padding(.top, 10)
                    .padding(.bottom, isLast ? 0 : 10)
                    .markdownTableRow("markdown-table-row-\(index)")
                if !isLast { MarkdownTableRule(isStrong: false) }
            }
        }
    }

    private func record(_ index: Int) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(alignment: .top, spacing: tableColumnGap) {
                MarkdownTableCell(
                    inlines: table.cell(row: index, column: 0),
                    style: .cell,
                    color: AntigravityTheme.inkReading
                )
                if let side = layout.records.side {
                    MarkdownTableCell(
                        inlines: table.cell(row: index, column: side),
                        style: .cell,
                        color: AntigravityTheme.inkLabel,
                        alignment: .trailing,
                        isNumeric: layout.isNumeric[side]
                    )
                    .frame(width: layout.naturalWidths[side])
                }
            }
            ForEach(layout.records.rest, id: \.self) { column in
                let cell = table.cell(row: index, column: column)
                if !cell.isEmpty {
                    MarkdownTableCell(inlines: cell, style: .cell, color: AntigravityTheme.inkSecondary)
                }
            }
        }
    }
}

// MARK: Swipe

private struct MarkdownTableWindow: Equatable {
    var columns: ClosedRange<Int>
    var isScrolled: Bool
    var isAtEnd: Bool
}

private struct MarkdownTableSwipeView: View {
    let table: MarkdownTableData
    let layout: MarkdownTableLayout
    let viewport: CGFloat
    let onExpand: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var window: MarkdownTableWindow?

    private var movingColumns: Range<Int> { 0..<layout.movingWidths.count }

    var body: some View {
        let shown = window ?? Self.window(offset: 0, layout: layout, viewport: viewport)
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .top, spacing: 0) {
                stillColumn
                    .frame(width: layout.stillWidth)
                    .overlay(alignment: .trailing) {
                        Rectangle()
                            .fill(AntigravityTheme.hairlineStrong)
                            .frame(width: 1)
                            .opacity(shown.isScrolled ? 1 : 0)
                    }
                ScrollView(.horizontal) {
                    movingPart
                }
                .scrollIndicators(.visible)
                .scrollIndicatorsFlash(onAppear: true)
                .onScrollGeometryChange(for: MarkdownTableWindow.self) { [layout, viewport] geometry in
                    Self.window(offset: geometry.contentOffset.x, layout: layout, viewport: viewport)
                } action: { _, new in
                    window = new
                }
                .mask { edges(shown) }
            }
            MarkdownFootLine(
                text: MarkdownTableLayoutPolicy.caption(shown.columns, count: layout.alignments.count, chinese: lang == .zhHans),
                accessibilityLabel: lang.t("Expand table", "展开表格"),
                accessibilityIdentifier: "markdown-table-expand",
                onExpand: onExpand
            )
        }
    }

    nonisolated private static func window(
        offset: CGFloat,
        layout: MarkdownTableLayout,
        viewport: CGFloat
    ) -> MarkdownTableWindow {
        let position = Double(offset)
        let width = Double(viewport)
        let farthest = layout.swipe.contentWidth - (width - layout.swipe.first)
        return MarkdownTableWindow(
            columns: MarkdownTableLayoutPolicy.visibleRange(
                offset: position,
                first: layout.swipe.first,
                widths: layout.swipe.widths,
                viewport: width,
                leadingAir: layout.leadingAir
            ),
            isScrolled: position > 0.5,
            isAtEnd: position >= farthest - 0.5
        )
    }

    /// Still gradients: only their end colours change, when the scroll starts and when it reaches the end.
    private func edges(_ window: MarkdownTableWindow) -> some View {
        HStack(spacing: 0) {
            LinearGradient(
                colors: [.black.opacity(window.isScrolled ? 0 : 1), .black],
                startPoint: .leading,
                endPoint: .trailing
            )
            .frame(width: 14)
            Color.black
            LinearGradient(
                colors: [.black, .black.opacity(window.isAtEnd ? 1 : 0)],
                startPoint: .leading,
                endPoint: .trailing
            )
            .frame(width: 34)
        }
    }

    private var stillColumn: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !table.headers.isEmpty {
                MarkdownTableCell(
                    inlines: table.header(0),
                    style: .footnote,
                    color: AntigravityTheme.inkMuted,
                    lineLimit: 1
                )
                .padding(.bottom, 8)
                .markdownTableRow("markdown-table-header")
                MarkdownTableRule(isStrong: true)
            }
            ForEach(table.rows.indices, id: \.self) { row in
                ZStack(alignment: .topLeading) {
                    MarkdownTableCell(
                        inlines: table.cell(row: row, column: 0),
                        style: .cell,
                        color: AntigravityTheme.inkReading,
                        lineLimit: 1
                    )
                    // The row's long cells again, unseen and no wider than nothing: this side gets as tall as the other.
                    ForEach(layout.tallCells[row] ?? [], id: \.self) { column in
                        movingCell(row: row, column: column)
                            .hidden()
                            .accessibilityHidden(true)
                            .frame(width: 0, alignment: .leading)
                    }
                }
                .padding(.vertical, 10)
                .markdownTableRow("markdown-table-row-\(row)")
                if row < table.rows.count - 1 { MarkdownTableRule(isStrong: false) }
            }
        }
    }

    private var movingPart: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !table.headers.isEmpty {
                HStack(alignment: .top, spacing: 0) {
                    ForEach(movingColumns, id: \.self) { index in
                        MarkdownTableCell(
                            inlines: table.header(index + 1),
                            style: .footnote,
                            color: AntigravityTheme.inkMuted,
                            alignment: layout.alignments[index + 1],
                            lineLimit: 1
                        )
                        .padding(.leading, tableCellAir)
                        .frame(width: layout.movingWidths[index])
                    }
                }
                .padding(.bottom, 8)
                MarkdownTableRule(isStrong: true)
            }
            ForEach(table.rows.indices, id: \.self) { row in
                HStack(alignment: .top, spacing: 0) {
                    ForEach(movingColumns, id: \.self) { index in
                        movingCell(row: row, column: index + 1)
                    }
                }
                .padding(.vertical, 10)
                if row < table.rows.count - 1 { MarkdownTableRule(isStrong: false) }
            }
        }
        .frame(width: layout.movingWidths.reduce(0, +), alignment: .leading)
    }

    private func movingCell(row: Int, column: Int) -> some View {
        MarkdownTableCell(
            inlines: table.cell(row: row, column: column),
            style: .cell,
            color: AntigravityTheme.inkLabel,
            alignment: layout.alignments[column],
            isNumeric: layout.isNumeric[column]
        )
        .padding(.leading, tableCellAir)
        .frame(width: layout.movingWidths[column - 1])
    }
}

// MARK: - Table on its own screen

/// Every column as wide as its longest cell, small text, and both ways to scroll. The head and the first column hold
/// still. Only the rows in view exist.
internal struct MarkdownTableFullScreenView: View {
    let table: MarkdownTableData
    let title: String

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @State private var width: CGFloat = 0
    @State private var hasMoreAtRight = false
    @State private var sharedText: String?

    private struct Plan {
        let style: MarkdownTextStyle
        let gap: CGFloat
        let widths: [CGFloat]
        let alignments: [TextAlignment]
        let isNumeric: [Bool]
    }

    private struct PlanKey: Equatable {
        let width: CGFloat
        let isWide: Bool
        let textSize: DynamicTypeSize
    }

    private static let sideMargin: CGFloat = 16
    nonisolated private static let space = "markdown-table-screen"

    /// Turned to landscape, or an iPad: room for the size of the reply.
    private var isWide: Bool { verticalSizeClass == .compact || width > 700 }

    @State private var plan: Plan?

    private func makePlan() -> Plan {
        let style: MarkdownTextStyle = isWide ? .cell : .wideCell
        let gap: CGFloat = isWide ? 16 : 13
        let metrics = style.metrics(at: textSize)
        let count = table.columnCount
        let texts = MarkdownTableMeasure.texts(of: table)
        let numeric = MarkdownTableLayoutPolicy.numericColumns(rows: texts, count: count)
        let natural = MarkdownTableMeasure.naturalWidths(
            of: table,
            texts: texts,
            count: count,
            cell: metrics,
            head: metrics
        )
        // A paragraph in a cell wraps; a name in the first column leaves room for the rest.
        let longestFirst: CGFloat = max(120, width * 0.45)
        let longest: CGFloat = max(160, width * 0.8)
        var widths: [CGFloat] = []
        for (column, size) in natural.enumerated() {
            widths.append(column == 0 ? min(size, longestFirst) : min(size, longest) + gap)
        }
        let free: CGFloat = width - Self.sideMargin * 2 - widths.reduce(0, +)
        if free > 0, count > 1 {
            let share = free / CGFloat(count - 1)
            for column in 1..<count { widths[column] += share }
        }
        return Plan(
            style: style,
            gap: gap,
            widths: widths,
            alignments: (0..<count).map { column in
                MarkdownTableMeasure.alignment(of: table, column: column, isNumeric: numeric[column])
            },
            isNumeric: numeric
        )
    }

    var body: some View {
        PocketIonFullScreenFrame(
            title: title,
            subtitle: lang.t(
                "\(table.columnCount) columns, \(table.rows.count) rows",
                "\(table.columnCount) 列，\(table.rows.count) 行"
            ),
            closeIdentifier: "markdown-table-close",
            shareIdentifier: "markdown-table-share",
            onShare: { sharedText = table.plainText },
            content: {
                ZStack {
                    Color.clear
                    if let plan {
                        sheet(plan)
                    }
                }
                .onGeometryChange(for: CGFloat.self) { proxy in
                    floor(proxy.size.width)
                } action: { newWidth in
                    width = newWidth
                }
                // Measured once for each way the phone is held and each text size, never while scrolling.
                .task(id: PlanKey(width: width, isWide: isWide, textSize: textSize)) {
                    guard width > 1 else { return }
                    plan = makePlan()
                }
                .padding(.top, ProcessInfo.processInfo.arguments.contains("--nopad") ? 0 : 12)
            }
        )
        .sharesText($sharedText)
        .overlay(alignment: .bottom) { // TEMPDEBUG
            if ProcessInfo.processInfo.arguments.contains("--dbg") {
                Text(verbatim: "w=\(width) plan=\(plan.map { $0.widths.map { Int($0) }.description } ?? "nil") rows=\(table.rows.count)")
                    .font(.system(size: 12)).foregroundStyle(.red).padding(40)
            }
        }
    }

    private func sheet(_ plan: Plan) -> some View {
        ScrollView(ProcessInfo.processInfo.arguments.contains("--vert") ? [.vertical] : [.horizontal, .vertical]) {
            LazyVStack(alignment: .leading, spacing: 0, pinnedViews: [.sectionHeaders]) {
                Section {
                    ForEach(table.rows.indices, id: \.self) { row in
                        VStack(spacing: 0) {
                            line(plan) { column in
                                MarkdownTableCell(
                                    inlines: table.cell(row: row, column: column),
                                    style: plan.style,
                                    color: column == 0 ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
                                    alignment: plan.alignments[column],
                                    isNumeric: plan.isNumeric[column]
                                )
                                .padding(.vertical, 11)
                            }
                            MarkdownTableRule(isStrong: false)
                                .padding(.horizontal, Self.sideMargin)
                        }
                        .markdownTableRow("markdown-table-full-row-\(row)")
                    }
                } header: {
                    VStack(spacing: 0) {
                        line(plan) { column in
                            MarkdownTableCell(
                                inlines: table.header(column),
                                style: plan.style,
                                color: AntigravityTheme.inkMuted,
                                alignment: plan.alignments[column]
                            )
                            .padding(.bottom, 10)
                        }
                        MarkdownTableRule(isStrong: true)
                            .padding(.horizontal, Self.sideMargin)
                    }
                    .background(AntigravityTheme.canvasObsidian)
                }
            }
            .frame(width: plan.widths.reduce(0, +) + Self.sideMargin * 2, alignment: .leading)
        }
        .defaultScrollAnchor(ProcessInfo.processInfo.arguments.contains("--noanchor") ? nil : .topLeading)
        .onScrollGeometryChange(for: Bool.self) { geometry in
            geometry.contentOffset.x + geometry.containerSize.width < geometry.contentSize.width - 0.5
        } action: { _, more in
            hasMoreAtRight = more
        }
        .coordinateSpace(.named(Self.space))
        .overlay(alignment: .trailing) {
            LinearGradient(
                colors: [AntigravityTheme.canvasObsidian.opacity(0), AntigravityTheme.canvasObsidian],
                startPoint: .leading,
                endPoint: .trailing
            )
            .frame(width: 34)
            .opacity(hasMoreAtRight ? 1 : 0)
            .allowsHitTesting(false)
        }
        .clipped()
    }

    private func line<Cell: View>(_ plan: Plan, @ViewBuilder cell: @escaping (Int) -> Cell) -> some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(plan.widths.indices, id: \.self) { column in
                if column == 0 {
                    cell(0)
                        .frame(width: plan.widths[0])
                        .padding(.leading, Self.sideMargin)
                        // As tall as the row, or a long cell would show under it.
                        .frame(maxHeight: .infinity, alignment: .top)
                        .background(AntigravityTheme.canvasObsidian)
                        // Moves against the scroll, so it holds still. Runs for the rows in view only, outside the body.
                        .visualEffect { content, proxy in
                            content.offset(x: max(0, -proxy.frame(in: .named(Self.space)).minX))
                        }
                        .zIndex(1)
                } else {
                    cell(column)
                        .padding(.leading, plan.gap)
                        .frame(width: plan.widths[column])
                }
            }
        }
        .padding(.trailing, Self.sideMargin)
        .fixedSize(horizontal: false, vertical: true)
    }
}
