import SwiftUI
import UIKit
import AntigravityData

private let tableColumnGap = CGFloat(MarkdownTableLayoutPolicy.columnGap)
private let tableRowAir = PocketIonSpec.Table.row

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

    /// The table as it was written, tabs between the cells: what a sheet, a note or a message takes as a table.
    var plainText: String {
        func line(_ cells: [[MarkdownInline]]) -> String {
            cells
                .map { $0.map(\.plainText).joined().replacingOccurrences(of: "\n", with: " ") }
                .joined(separator: "\t")
        }
        return ([headers] + rows).filter { !$0.isEmpty }.map(line).joined(separator: "\n")
    }
}

/// A table as it is shown. If its first column has one name for several rows, that column is taken out: `name` gives the
/// name above a row, and the columns count from the next one.
internal struct MarkdownTableShown {
    let table: MarkdownTableData
    let texts: [[String]]
    let writtenRows: Int
    private let nameHead: String
    private let names: [Int: [MarkdownInline]]?

    init(_ written: MarkdownTableData) {
        let texts = MarkdownTableMeasure.texts(of: written)
        self.writtenRows = MarkdownTableLayoutPolicy.writtenRows(texts)
        guard let starts = MarkdownTableLayoutPolicy.groupStarts(rows: texts, columns: written.columnCount) else {
            self.table = written
            self.texts = texts
            self.nameHead = ""
            self.names = nil
            return
        }
        self.table = MarkdownTableData(
            headers: Array(written.headers.dropFirst()),
            alignments: Array(written.alignments.dropFirst()),
            rows: written.rows.map { Array($0.dropFirst()) }
        )
        self.texts = texts.map { Array($0.dropFirst()) }
        self.nameHead = written.header(0).map(\.plainText).joined()
        self.names = Dictionary(uniqueKeysWithValues: starts.map { ($0, written.cell(row: $0, column: 0)) })
    }

    var isGrouped: Bool { names != nil }

    /// The name above this row, for it and the rows under it.
    func name(_ row: Int) -> [MarkdownInline]? { names?[row] }

    /// "Area: Build": out of its column, a name is read with the head it had there.
    func nameLabel(_ row: Int, chinese: Bool) -> String {
        MarkdownTableLayoutPolicy.groupLabel(
            head: nameHead,
            name: (name(row) ?? []).map(\.plainText).joined(),
            chinese: chinese
        )
    }

    /// Some tables give a name a row of its own. Without the name nothing is left of it.
    func hasCells(_ row: Int) -> Bool {
        name(row) == nil || texts[row].contains { !$0.allSatisfy(\.isWhitespace) }
    }

    /// Lines are between rows, and with names only between the rows of one name.
    func hasLineBelow(_ row: Int) -> Bool {
        row < table.rows.count - 1 && name(row + 1) == nil
    }
}

/// Everything about a table that needs its text read or measured. Worked out once per table, width and text size.
internal struct MarkdownTableLayout {
    let shown: MarkdownTableShown
    let shape: MarkdownTableLayoutPolicy.Shape
    let alignments: [TextAlignment]
    let isNumeric: [Bool]
    /// GRID: every column with the gap after it, together as wide as the reply.
    let gridWidths: [CGFloat]
    let records: MarkdownTableLayoutPolicy.Records
    let naturalWidths: [CGFloat]
    let swipe: MarkdownTableLayoutPolicy.Swipe
    let leadingAir: [Double]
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
        _ written: MarkdownTableData,
        width: CGFloat,
        textSize: DynamicTypeSize
    ) -> MarkdownTableLayout {
        let shown = MarkdownTableShown(written)
        let table = shown.table
        let count = table.columnCount
        let numeric = MarkdownTableLayoutPolicy.numericColumns(rows: shown.texts, count: count)
        let measured: [CGFloat] = MarkdownTableMeasure.naturalWidths(
            of: table,
            texts: shown.texts,
            count: count,
            cell: MarkdownTextStyle.tableCell.metrics(at: textSize),
            head: MarkdownTextStyle.footnote.metrics(at: textSize)
        )
        let longest: CGFloat = width * CGFloat(MarkdownTableLayoutPolicy.longestCellShare)
        let natural: [CGFloat] = measured.map { min($0, longest) }
        let available = Double(width)
        let shape = MarkdownTableLayoutPolicy.shape(
            naturalWidths: measured.map { Double($0) },
            available: available,
            rows: shown.writtenRows
        )
        let alignments = (0..<count).map { column in
            MarkdownTableMeasure.alignment(of: table, column: column, isNumeric: numeric[column])
        }
        let swipe = shape == .swipe
            ? MarkdownTableLayoutPolicy.swipe(
                naturalWidths: natural.map { Double($0) },
                viewport: available,
                widensFirst: !numeric[0] && alignments[0] == .leading
            )
            : MarkdownTableLayoutPolicy.Swipe(widths: [])
        let leadingAir: [Double] = swipe.widths.enumerated().map { column, columnWidth in
            let gap = column == 0 ? 0 : MarkdownTableLayoutPolicy.columnGap
            let free = columnWidth - Double(natural[column])
            switch alignments[column] {
            case .leading: return gap
            case .center: return max(gap, free / 2)
            case .trailing: return free
            }
        }

        return MarkdownTableLayout(
            shown: shown,
            shape: shape,
            alignments: alignments,
            isNumeric: numeric,
            gridWidths: shape == .grid ? gridWidths(natural: measured, available: width) : [],
            records: shape == .records
                ? MarkdownTableLayoutPolicy.records(naturalWidths: measured.map { Double($0) }, available: available)
                : MarkdownTableLayoutPolicy.Records(side: nil, rest: []),
            naturalWidths: natural,
            swipe: swipe,
            leadingAir: leadingAir
        )
    }

    /// On whole points; the last column takes what that leaves.
    private static func gridWidths(natural: [CGFloat], available: CGFloat) -> [CGFloat] {
        let exact = MarkdownTableLayoutPolicy.gridWidths(naturalWidths: natural.map { Double($0) }, available: Double(available))
        guard exact.count > 1 else { return exact.map { CGFloat($0) } }
        let before: [CGFloat] = exact.dropLast().map { floor(CGFloat($0)) + tableColumnGap }
        return before + [max(1, available - before.reduce(0, +))]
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
            var widest = MarkdownInlineMeasure.width(table.header(column), metrics: head, weight: MarkdownTableHead.weight)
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

/// Idle prewarmer that builds block render plans off the main thread and warms `MarkdownTableLayoutCache`
/// plus one-time `MarkdownTableCardView` SwiftUI generic metadata before the user scrolls into heavy replies.
/// Never retains views or tasks across disappearances and always yields while the user is actively scrolling.
@MainActor
internal enum ChatMarkdownPrewarmer {
    private struct PreparedReply: Sendable {
        let markdown: String
        let blocks: [MarkdownBlock]
        let plan: MarkdownBlockRenderPlan
        let tables: [MarkdownTableData]
    }

    private nonisolated static let maxRepliesToPrepare = 40
    private nonisolated static let maxTablesToPrewarm = 12
    private static var hasWarmedTableViewMetadata = false

    static func prewarmIfNeeded(
        for steps: [CascadeStep],
        textSize: DynamicTypeSize,
        isBusy: @escaping @MainActor () -> Bool
    ) async {
        let candidateMarkdowns: [String] = steps.suffix(maxRepliesToPrepare * 2).compactMap { step in
            guard step.type == .plannerResponse || step.type == .notifyUser,
                  !step.showsStepError,
                  !step.isErrorMessageStep,
                  let text = step.plannerResponse?.response,
                  !text.isEmpty else {
                return nil
            }
            return text
        }.suffix(maxRepliesToPrepare).map { $0 }

        guard !candidateMarkdowns.isEmpty else { return }

        // Pause briefly so initial paint finishes cleanly before background parsing begins.
        do {
            try await Task.sleep(for: .milliseconds(160))
        } catch {
            return
        }
        guard !Task.isCancelled else { return }

        let prepared: [PreparedReply] = await Task.detached(priority: .utility) {
            var results: [PreparedReply] = []
            results.reserveCapacity(candidateMarkdowns.count)
            var totalTables = 0
            for markdown in candidateMarkdowns {
                if Task.isCancelled { return [] }
                let blocks = AntigravityMarkdownParser.parse(markdown)
                let plan = MarkdownBlockRenderPlan.build(blocks: blocks, variant: .assistant)
                var tables: [MarkdownTableData] = []
                if totalTables < maxTablesToPrewarm {
                    for item in plan.items {
                        if case .block(let block, _, _) = item.content,
                           case .table(_, let headers, let alignments, let rows) = block,
                           !headers.isEmpty {
                            tables.append(MarkdownTableData(headers: headers, alignments: alignments, rows: rows))
                            totalTables += 1
                            if totalTables >= maxTablesToPrewarm { break }
                        }
                    }
                }
                results.append(PreparedReply(markdown: markdown, blocks: blocks, plan: plan, tables: tables))
            }
            return results
        }.value

        guard !Task.isCancelled, !prepared.isEmpty else { return }

        let width = MarkdownTableLayoutCache.lastWidth > 1 ? MarkdownTableLayoutCache.lastWidth : 360
        var firstTableToWarmMetadata: MarkdownTableData?

        for reply in prepared {
            while isBusy() {
                do {
                    try await Task.sleep(for: .milliseconds(120))
                } catch {
                    return
                }
            }
            guard !Task.isCancelled else { return }

            if MarkdownASTCache.peek(reply.markdown) == nil {
                MarkdownASTCache.store(reply.blocks, for: reply.markdown)
            }
            MarkdownBlockRenderPlanCache.store(reply.plan, for: reply.markdown, variant: .assistant)

            for table in reply.tables {
                guard !Task.isCancelled else { return }
                if isBusy() { break }
                _ = MarkdownTableLayoutCache.layout(of: table, width: width, textSize: textSize)
                if firstTableToWarmMetadata == nil {
                    firstTableToWarmMetadata = table
                }
                await Task.yield()
            }
        }

        #if canImport(UIKit)
        if !hasWarmedTableViewMetadata, let sampleTable = firstTableToWarmMetadata, !Task.isCancelled, !isBusy() {
            hasWarmedTableViewMetadata = true
            // Measure a single off-screen SwiftUI table view once per process so DynamicPropertyCache
            // and generic type metadata are resolved while idle instead of on the first scroll frame.
            let host = UIHostingController(
                rootView: MarkdownTableCardView(
                    headers: sampleTable.headers,
                    alignments: sampleTable.alignments,
                    rows: sampleTable.rows
                )
                .environment(\.dynamicTypeSize, textSize)
            )
            _ = host.sizeThatFits(in: CGSize(width: width, height: 600))
        }
        #endif
    }
}

// MARK: - Table in a reply

/// No frame, no fill. Fits: a grid. Up to three columns that don't fit: a list of records. More: the whole table swipes as
/// one. One name for several rows goes above them.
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

    private func openFullScreenTable(_ shown: MarkdownTableShown) {
        if let parentOpenTableFullScreen {
            parentOpenTableFullScreen(
                MarkdownTableFullScreenPresentation(
                    written: table,
                    shown: shown,
                    title: title ?? PocketIonWords.table(lang),
                    zoomSource: PocketIonZoomSource(id: Self.tableZoomSourceID, namespace: tableZoomNamespace)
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
                    MarkdownTableGridView(layout: layout)
                case .records:
                    MarkdownTableRecordsView(layout: layout)
                case .swipe:
                    MarkdownTableSwipeView(layout: layout, viewport: width > 1 ? width : 360) {
                        openFullScreenTable(layout.shown)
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
                    Label(lang.t("Copy table", "复制表格"), systemImage: "doc.on.doc")
                }
            }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("markdown-table-card")
            .pocketIonZoomTransitionSource(id: Self.tableZoomSourceID, in: tableZoomNamespace)

            if parentOpenTableFullScreen != nil {
                tableContent
            } else {
                tableContent
                    .fullScreenCover(isPresented: $showsWholeTable) {
                        MarkdownTableFullScreenView(written: table, shown: layout.shown, title: title ?? PocketIonWords.table(lang))
                            .pocketIonZoomTransitionDestination(sourceID: Self.tableZoomSourceID, in: tableZoomNamespace)
                    }
                    .pocketIonCoverFadesUnderReduceMotion(value: showsWholeTable)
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

/// One cell. Its text wraps, it is never cut.
private struct MarkdownTableCell: View {
    let inlines: [MarkdownInline]
    let style: MarkdownTextStyle
    var weight: Font.Weight = .regular
    let color: Color
    var strongColor: Color = AntigravityTheme.inkReading
    var alignment: TextAlignment = .leading
    var isNumeric = false

    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        RichMarkdownInlineBlockView(
            inlines: inlines,
            style: style,
            weight: weight,
            color: color,
            strongColor: strongColor,
            textAlignment: alignment,
            tabularDigits: isNumeric
        )
        .equatable()
        // An empty cell is one line tall too.
        .frame(minHeight: style.metrics(at: textSize).lineHeight, alignment: .top)
    }
}

/// Head of a column.
private struct MarkdownTableHead: View {
    static let weight = Font.Weight.semibold

    let inlines: [MarkdownInline]
    var style: MarkdownTextStyle = .footnote
    var alignment: TextAlignment = .leading

    var body: some View {
        MarkdownTableCell(
            inlines: inlines,
            style: style,
            weight: Self.weight,
            color: AntigravityTheme.inkSecondary,
            strongColor: AntigravityTheme.inkSecondary,
            alignment: alignment
        )
    }
}

/// The name above a row, if one starts there: a heading, read with the head its column had.
private struct MarkdownTableName: View {
    let shown: MarkdownTableShown
    let row: Int
    var style: MarkdownTextStyle = .tableCell
    var identifier: String?

    @Environment(\.appLanguage) private var lang

    var body: some View {
        if let name = shown.name(row) {
            MarkdownTableCell(inlines: name, style: style, weight: .semibold, color: AntigravityTheme.inkReading)
                .padding(.top, PocketIonSpec.Table.nameAbove)
                .padding(.bottom, PocketIonSpec.Table.nameBelow)
                .accessibilityElement(children: .combine)
                .accessibilityLabel(shown.nameLabel(row, chinese: lang == .zhHans))
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier(identifier ?? "markdown-table-name-\(row)")
        }
    }
}

/// Every row under the name it has, with the lines between them.
private struct MarkdownTableRows<Name: View, Cells: View>: View {
    let shown: MarkdownTableShown
    /// Under the last row.
    var lastAir: CGFloat = 0
    @ViewBuilder let name: (Int) -> Name
    @ViewBuilder let cells: (Int) -> Cells

    var body: some View {
        ForEach(shown.table.rows.indices, id: \.self) { row in
            name(row)
            if shown.hasCells(row) {
                cells(row)
                    .padding(.top, tableRowAir)
                    .padding(.bottom, row == shown.table.rows.count - 1 ? lastAir : tableRowAir)
                    .markdownTableRow("markdown-table-row-\(row)")
                if shown.hasLineBelow(row) { MarkdownTableRule(isStrong: false) }
            }
        }
    }
}

private extension View {
    /// Name and frame of a whole row for VoiceOver and the UI tests, not only of the letters in it.
    func markdownTableRow(_ identifier: String) -> some View {
        contentShape(.accessibility, Rectangle())
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier(identifier)
    }

    /// Moves against the scroll, so it holds still. Runs for the rows in view only, outside the body.
    func holdsStillSideways(in space: String) -> some View {
        visualEffect { content, proxy in
            content.offset(x: max(0, -proxy.frame(in: .named(space)).minX))
        }
    }
}

// MARK: Grid

private struct MarkdownTableGridView: View {
    let layout: MarkdownTableLayout

    var body: some View {
        let table = layout.shown.table
        VStack(alignment: .leading, spacing: 0) {
            if !table.headers.isEmpty {
                line { column in
                    MarkdownTableHead(inlines: table.header(column), alignment: layout.alignments[column])
                }
                .padding(.bottom, PocketIonSpacing.s8)
                .markdownTableRow("markdown-table-header")
                MarkdownTableRule(isStrong: true)
            }
            MarkdownTableRows(shown: layout.shown) { row in
                MarkdownTableName(shown: layout.shown, row: row)
            } cells: { row in
                line { column in
                    MarkdownTableCell(
                        inlines: table.cell(row: row, column: column),
                        style: .tableCell,
                        color: column == 0 ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
                        alignment: layout.alignments[column],
                        isNumeric: layout.isNumeric[column]
                    )
                }
            }
        }
    }

    private func line<Cell: View>(@ViewBuilder cell: @escaping (Int) -> Cell) -> some View {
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
    let layout: MarkdownTableLayout

    private var table: MarkdownTableData { layout.shown.table }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !table.headers.isEmpty {
                HStack(alignment: .top, spacing: tableColumnGap) {
                    MarkdownTableHead(inlines: table.header(0))
                    if let side = layout.records.side {
                        MarkdownTableHead(inlines: table.header(side), alignment: .trailing)
                            .frame(width: layout.naturalWidths[side])
                    }
                }
                .padding(.bottom, PocketIonSpacing.s8)
                .markdownTableRow("markdown-table-header")
                MarkdownTableRule(isStrong: true)
            }
            MarkdownTableRows(shown: layout.shown) { row in
                MarkdownTableName(shown: layout.shown, row: row)
            } cells: { row in
                record(row)
            }
        }
    }

    private func record(_ index: Int) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
            HStack(alignment: .top, spacing: tableColumnGap) {
                MarkdownTableCell(
                    inlines: table.cell(row: index, column: 0),
                    style: .tableCell,
                    color: AntigravityTheme.inkReading
                )
                if let side = layout.records.side {
                    MarkdownTableCell(
                        inlines: table.cell(row: index, column: side),
                        style: .tableCell,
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
                    MarkdownTableCell(inlines: cell, style: .tableCell, color: AntigravityTheme.inkSecondary)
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

/// Where a name is in its table, from the top.
private struct MarkdownTableBand: Equatable {
    let top: CGFloat
    let height: CGFloat
}

private struct MarkdownTableSwipeView: View {
    let layout: MarkdownTableLayout
    let viewport: CGFloat
    let onExpand: () -> Void

    @Environment(\.appLanguage) private var lang
    @State private var window: MarkdownTableWindow?
    @State private var nameBands: [Int: MarkdownTableBand] = [:]

    var body: some View {
        let window = window ?? Self.window(offset: 0, layout: layout, viewport: viewport)
        VStack(alignment: .leading, spacing: 0) {
            ScrollView(.horizontal) {
                content
            }
            .scrollIndicators(.visible)
            .scrollIndicatorsFlash(onAppear: true)
            .onScrollGeometryChange(for: MarkdownTableWindow.self) { [layout, viewport] geometry in
                Self.window(offset: geometry.contentOffset.x, layout: layout, viewport: viewport)
            } action: { _, new in
                self.window = new
            }
            .mask(alignment: .topLeading) { edges(window) }
            MarkdownFootLine(
                text: caption(window.columns),
                longestText: caption(max(1, layout.alignments.count - 1)...layout.alignments.count),
                accessibilityLabel: lang.t("Expand table", "展开表格"),
                accessibilityIdentifier: "markdown-table-expand",
                onExpand: onExpand
            )
        }
    }

    private func caption(_ columns: ClosedRange<Int>) -> String {
        MarkdownTableLayoutPolicy.caption(columns, count: layout.alignments.count, chinese: lang == .zhHans)
    }

    nonisolated private static func window(
        offset: CGFloat,
        layout: MarkdownTableLayout,
        viewport: CGFloat
    ) -> MarkdownTableWindow {
        let position = Double(offset)
        let width = Double(viewport)
        return MarkdownTableWindow(
            columns: MarkdownTableLayoutPolicy.visibleRange(
                offset: position,
                widths: layout.swipe.widths,
                viewport: width,
                leadingAir: layout.leadingAir
            ),
            isScrolled: position > 0.5,
            isAtEnd: position >= layout.swipe.contentWidth - width - 0.5
        )
    }

    /// Still gradients: only their end colours change, when the scroll starts and when it reaches the end. The names don't
    /// move, so nothing of them fades.
    private func edges(_ window: MarkdownTableWindow) -> some View {
        ZStack(alignment: .topLeading) {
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
            ForEach(nameBands.keys.sorted(), id: \.self) { row in
                // A name reports its band when it changes, not when it comes back into view: the band of one that is gone stays.
                if let band = nameBands[row], layout.shown.name(row) != nil {
                    Color.black
                        .frame(height: band.height)
                        .offset(y: band.top)
                }
            }
        }
    }

    private var content: some View {
        VStack(alignment: .leading, spacing: 0) {
            let table = layout.shown.table
            if !table.headers.isEmpty {
                line { column in
                    MarkdownTableHead(inlines: table.header(column), alignment: layout.alignments[column])
                }
                .padding(.bottom, PocketIonSpacing.s8)
                .markdownTableRow("markdown-table-header")
                MarkdownTableRule(isStrong: true)
            }
            MarkdownTableRows(shown: layout.shown, lastAir: tableRowAir) { row in
                if layout.shown.name(row) != nil { stillName(row) }
            } cells: { row in
                line { column in
                    MarkdownTableCell(
                        inlines: table.cell(row: row, column: column),
                        style: .tableCell,
                        color: column == 0 ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
                        alignment: layout.alignments[column],
                        isNumeric: layout.isNumeric[column]
                    )
                }
            }
        }
        .frame(width: CGFloat(layout.swipe.contentWidth), alignment: .leading)
    }

    private func line<Cell: View>(@ViewBuilder cell: @escaping (Int) -> Cell) -> some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(layout.swipe.widths.indices, id: \.self) { column in
                cell(column)
                    .padding(.leading, column == 0 ? 0 : tableColumnGap)
                    .frame(width: CGFloat(layout.swipe.widths[column]))
            }
        }
    }

    /// While its table moves sideways, a name holds still at the left edge of what is in view.
    private func stillName(_ row: Int) -> some View {
        MarkdownTableName(shown: layout.shown, row: row)
            .frame(width: viewport, alignment: .leading)
            .onGeometryChange(for: MarkdownTableBand.self) { proxy in
                MarkdownTableBand(top: proxy.frame(in: .scrollView(axis: .horizontal)).minY, height: proxy.size.height)
            } action: { band in
                nameBands[row] = band
            }
            .onDisappear { nameBands[row] = nil }
            .visualEffect { content, proxy in
                content.offset(x: max(0, -proxy.frame(in: .scrollView(axis: .horizontal)).minX))
            }
    }
}

// MARK: - Table on its own screen

/// Every column as wide as its longest cell, small text, and both ways to scroll. All columns swipe together; the head and
/// the names above their rows hold still. Only the rows in view exist.
internal struct MarkdownTableFullScreenView: View {
    let written: MarkdownTableData
    let shown: MarkdownTableShown
    let title: String

    @Environment(\.appLanguage) private var lang
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.layoutDirection) private var layoutDirection
    @Environment(\.verticalSizeClass) private var verticalSizeClass
    @State private var width: CGFloat = 0
    @State private var edges = ScrollEdges()
    @State private var sharedText: String?

    private struct ScrollEdges: Equatable {
        var hasMoreAtLeft = false
        var hasMoreAtRight = false
    }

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
        /// It can still be written while it is open, and its second row can take the first column away.
        let table: MarkdownTableData
    }

    private static let sideMargin: CGFloat = 16
    private static let fadeLeft: CGFloat = 14
    private static let fadeRight: CGFloat = 34
    nonisolated private static let space = "markdown-table-screen"

    /// Turned to landscape, or an iPad: room for the size of the reply.
    private var isWide: Bool { verticalSizeClass == .compact || width > 700 }

    @State private var plan: Plan?

    private var table: MarkdownTableData { shown.table }

    private func makePlan() -> Plan {
        let style: MarkdownTextStyle = isWide ? .tableCell : .wideCell
        let gap: CGFloat = isWide ? tableColumnGap : 13
        let metrics = style.metrics(at: textSize)
        let count = table.columnCount
        let numeric = MarkdownTableLayoutPolicy.numericColumns(rows: shown.texts, count: count)
        let natural = MarkdownTableMeasure.naturalWidths(
            of: table,
            texts: shown.texts,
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
                "\(table.columnCount) columns, \(table.rows.count) \(table.rows.count == 1 ? "row" : "rows")",
                "\(table.columnCount) 列，\(table.rows.count) 行"
            ),
            standsBelowBar: true,
            closeIdentifier: "markdown-table-close",
            shareIdentifier: "markdown-table-share",
            onShare: { sharedText = written.plainText },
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
                // Measured once for each table, way the phone is held and text size, never while scrolling, and before the
                // next frame: a plan and its table always have the same columns.
                .onChange(of: PlanKey(width: width, isWide: isWide, textSize: textSize, table: table), initial: true) {
                    guard width > 1 else { return }
                    plan = makePlan()
                }
                .padding(.top, TopBarPolicy.contentTop())
            }
        )
        .sharesText($sharedText)
    }

    private func sheet(_ plan: Plan) -> some View {
        ScrollView([.horizontal, .vertical]) {
            LazyVStack(alignment: .leading, spacing: 0, pinnedViews: [.sectionHeaders]) {
                Section {
                    ForEach(table.rows.indices, id: \.self) { row in
                        VStack(alignment: .leading, spacing: 0) {
                            if shown.name(row) != nil {
                                MarkdownTableName(shown: shown, row: row, style: plan.style, identifier: "markdown-table-full-name-\(row)")
                                    .frame(width: max(0, width - Self.sideMargin * 2 - Self.fadeRight), alignment: .leading)
                                    .padding(.leading, Self.sideMargin)
                                    .holdsStillSideways(in: Self.space)
                            }
                            if shown.hasCells(row) { cells(plan, row: row) }
                        }
                    }
                } header: {
                    VStack(spacing: 0) {
                        line(plan) { column in
                            MarkdownTableHead(
                                inlines: table.header(column),
                                style: plan.style,
                                alignment: plan.alignments[column]
                            )
                            .padding(.bottom, PocketIonSpacing.s8)
                        }
                        MarkdownTableRule(isStrong: true)
                            .padding(.horizontal, Self.sideMargin)
                    }
                    .markdownTableRow("markdown-table-full-header")
                    .background(AntigravityTheme.canvasObsidian)
                    .overlay(alignment: .leading) { viewportEdgeFades }
                }
            }
            .frame(width: max(width, plan.widths.reduce(0, +) + Self.sideMargin * 2), alignment: .leading)
        }
        .defaultScrollAnchor(.topLeading)
        .scrollIndicatorsFlash(onAppear: true)
        .onScrollGeometryChange(for: ScrollEdges.self) { geometry in
            ScrollEdges(
                hasMoreAtLeft: geometry.contentOffset.x > 0.5,
                hasMoreAtRight: geometry.contentOffset.x + geometry.containerSize.width < geometry.contentSize.width - 0.5
            )
        } action: { _, newEdges in
            edges = newEdges
        }
        .coordinateSpace(.named(Self.space))
        .clipped()
    }

    /// Gone before each edge of the screen, where the page has its margin. Placed on the header and data rows so fixed group
    /// names never fade.
    private var viewportEdgeFades: some View {
        let isRTL = layoutDirection == .rightToLeft
        let viewportWidth = width
        return HStack(spacing: 0) {
            HStack(spacing: 0) {
                AntigravityTheme.canvasObsidian.frame(width: Self.sideMargin)
                LinearGradient(
                    colors: [AntigravityTheme.canvasObsidian, AntigravityTheme.canvasObsidian.opacity(0)],
                    startPoint: .leading,
                    endPoint: .trailing
                )
                .frame(width: Self.fadeLeft)
            }
            .opacity(edges.hasMoreAtLeft ? 1 : 0)

            Spacer(minLength: 0)

            HStack(spacing: 0) {
                LinearGradient(
                    colors: [AntigravityTheme.canvasObsidian.opacity(0), AntigravityTheme.canvasObsidian],
                    startPoint: .leading,
                    endPoint: .trailing
                )
                .frame(width: Self.fadeRight)
                AntigravityTheme.canvasObsidian.frame(width: Self.sideMargin)
            }
            .opacity(edges.hasMoreAtRight ? 1 : 0)
        }
        .frame(width: viewportWidth)
        .visualEffect { content, proxy in
            let frame = proxy.frame(in: .named(Self.space))
            let shift = isRTL ? frame.maxX - viewportWidth : -frame.minX
            return content.offset(x: shift)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func cells(_ plan: Plan, row: Int) -> some View {
        VStack(spacing: 0) {
            line(plan) { column in
                MarkdownTableCell(
                    inlines: table.cell(row: row, column: column),
                    style: plan.style,
                    color: column == 0 ? AntigravityTheme.inkReading : AntigravityTheme.inkLabel,
                    alignment: plan.alignments[column],
                    isNumeric: plan.isNumeric[column]
                )
                .padding(.vertical, PocketIonSpec.Table.row)
            }
            if !shown.isGrouped || shown.hasLineBelow(row) {
                MarkdownTableRule(isStrong: false)
                    .padding(.horizontal, Self.sideMargin)
            }
        }
        .markdownTableRow("markdown-table-full-row-\(row)")
        .overlay(alignment: .leading) { viewportEdgeFades }
    }

    private func line<Cell: View>(_ plan: Plan, @ViewBuilder cell: @escaping (Int) -> Cell) -> some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(plan.widths.indices, id: \.self) { column in
                cell(column)
                    .padding(.leading, column == 0 ? 0 : plan.gap)
                    .frame(width: plan.widths[column])
            }
        }
        .padding(.horizontal, Self.sideMargin)
    }
}
