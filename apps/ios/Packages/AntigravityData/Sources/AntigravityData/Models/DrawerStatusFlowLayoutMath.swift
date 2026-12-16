import Foundation

public struct DrawerStatusFlowItemSize: Equatable, Sendable {
    public let width: Double
    public let height: Double

    public init(width: Double, height: Double) {
        self.width = max(0, width)
        self.height = max(0, height)
    }
}

public struct DrawerStatusFlowPlacement: Equatable, Sendable {
    public let x: Double
    public let y: Double
    public let width: Double
    public let height: Double

    public var maxX: Double { x + width }
    public var maxY: Double { y + height }

    public init(x: Double, y: Double, width: Double, height: Double) {
        self.x = x
        self.y = y
        self.width = width
        self.height = height
    }
}

public struct DrawerStatusFlowLayoutResult: Equatable, Sendable {
    public let totalWidth: Double
    public let totalHeight: Double
    public let rowCount: Int
    public let placements: [DrawerStatusFlowPlacement]

    public init(
        totalWidth: Double,
        totalHeight: Double,
        rowCount: Int,
        placements: [DrawerStatusFlowPlacement]
    ) {
        self.totalWidth = totalWidth
        self.totalHeight = totalHeight
        self.rowCount = rowCount
        self.placements = placements
    }
}

/// Pure wrapping flow layout solver for compact sidebar status summary chips.
/// Keeps chips on a single line whenever they fit, wraps overflow items onto subsequent
/// lines without clipping, and clamps any single oversized item to `maxWidth`.
public enum DrawerStatusFlowLayoutMath {
    public static func layout(
        items: [DrawerStatusFlowItemSize],
        maxWidth: Double?,
        horizontalSpacing: Double = 2,
        verticalSpacing: Double = 4
    ) -> DrawerStatusFlowLayoutResult {
        guard !items.isEmpty else {
            return DrawerStatusFlowLayoutResult(
                totalWidth: 0,
                totalHeight: 0,
                rowCount: 0,
                placements: []
            )
        }

        let hSpacing = max(0, horizontalSpacing)
        let vSpacing = max(0, verticalSpacing)
        let effectiveMaxWidth: Double? = {
            guard let maxWidth, maxWidth.isFinite, maxWidth > 0 else { return nil }
            return maxWidth
        }()

        struct RowItem {
            let width: Double
            let height: Double
        }

        var rows: [[RowItem]] = []
        var currentRow: [RowItem] = []
        var currentRowWidth: Double = 0

        for item in items {
            let clampedWidth = effectiveMaxWidth.map { min(item.width, $0) } ?? item.width
            let proposedWidth = currentRow.isEmpty
                ? clampedWidth
                : currentRowWidth + hSpacing + clampedWidth

            if !currentRow.isEmpty, let limit = effectiveMaxWidth, proposedWidth > limit {
                rows.append(currentRow)
                currentRow = [RowItem(width: clampedWidth, height: item.height)]
                currentRowWidth = clampedWidth
            } else {
                currentRow.append(RowItem(width: clampedWidth, height: item.height))
                currentRowWidth = proposedWidth
            }
        }

        if !currentRow.isEmpty {
            rows.append(currentRow)
        }

        var placements: [DrawerStatusFlowPlacement] = []
        placements.reserveCapacity(items.count)

        var y: Double = 0
        var maxRowWidth: Double = 0

        for (rowIndex, row) in rows.enumerated() {
            if rowIndex > 0 {
                y += vSpacing
            }
            let rowHeight = row.map(\.height).max() ?? 0
            var x: Double = 0
            for item in row {
                let itemY = y + (rowHeight - item.height) / 2.0
                placements.append(
                    DrawerStatusFlowPlacement(
                        x: x,
                        y: itemY,
                        width: item.width,
                        height: item.height
                    )
                )
                x += item.width + hSpacing
            }
            let rowUsedWidth = row.isEmpty ? 0 : (x - hSpacing)
            maxRowWidth = max(maxRowWidth, rowUsedWidth)
            y += rowHeight
        }

        return DrawerStatusFlowLayoutResult(
            totalWidth: maxRowWidth,
            totalHeight: y,
            rowCount: rows.count,
            placements: placements
        )
    }
}
