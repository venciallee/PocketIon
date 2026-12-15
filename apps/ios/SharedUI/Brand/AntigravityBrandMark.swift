// Auto-generated from assets/brand/app-icon-monochrome.svg & assets/brand/icon-spec.json
// by scripts/render-brand-icons.py. Do not edit manually.

import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Single-Source-of-Truth Brand Icon Primitives (iOS, Live Activity, Share, Watch & Complications)

/// Pure-vector monochrome PocketIon brand mark derived directly from `assets/brand/app-icon-monochrome.svg`.
/// Safe for all Apple targets (iOS App, WidgetKit Live Activity, Share Extension, watchOS App & Complications)
/// with zero raster memory overhead and zero `UIApplication.shared` usage.
/// Pass an optional `statusDotColor` (e.g. Amber `#F2B866` for Needs You) to place the Board 003
/// indicator dot cleanly inside the open ring's top-right gap.
public struct AntigravityBrandMonochromeMark: View {
    public let tint: Color
    public let size: CGFloat
    public let statusDotColor: Color?

    public init(tint: Color, size: CGFloat, statusDotColor: Color? = nil) {
        self.tint = tint
        self.size = size
        self.statusDotColor = statusDotColor
    }

    public var body: some View {
        ZStack {
            Path { path in
                path.move(to: CGPoint(x: size * 0.89957, y: size * 0.31369))
                path.addCurve(
                    to: CGPoint(x: size * 0.77601, y: size * 0.84382),
                    control1: CGPoint(x: size * 0.98542, y: size * 0.49777),
                    control2: CGPoint(x: size * 0.93440, y: size * 0.71667)
                )
                path.addCurve(
                    to: CGPoint(x: size * 0.23171, y: size * 0.84983),
                    control1: CGPoint(x: size * 0.61762, y: size * 0.97096),
                    control2: CGPoint(x: size * 0.39287, y: size * 0.97345)
                )
                path.addCurve(
                    to: CGPoint(x: size * 0.09646, y: size * 0.32257),
                    control1: CGPoint(x: size * 0.07055, y: size * 0.72621),
                    control2: CGPoint(x: size * 0.01471, y: size * 0.50849)
                )
                path.addCurve(
                    to: CGPoint(x: size * 0.57646, y: size * 0.06584),
                    control1: CGPoint(x: size * 0.17822, y: size * 0.13664),
                    control2: CGPoint(x: size * 0.37642, y: size * 0.03063)
                )
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.11828),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
            Path { path in
                path.move(to: CGPoint(x: size * 0.32269, y: size * 0.36584))
                path.addLine(to: CGPoint(x: size * 0.45710, y: size * 0.50025))
                path.addLine(to: CGPoint(x: size * 0.32269, y: size * 0.63466))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.11828),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
            Path { path in
                path.move(to: CGPoint(x: size * 0.53237, y: size * 0.64541))
                path.addLine(to: CGPoint(x: size * 0.69366, y: size * 0.64541))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.11828),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
            if let statusDotColor {
                Circle()
                    .fill(statusDotColor)
                    .frame(width: size * 0.22581, height: size * 0.22581)
                    .position(x: size * 0.77162, y: size * 0.15294)
            }
        }
        .frame(width: size, height: size)
    }
}

/// Ultra-compact inner core glyph (`data-role="core"` in `assets/brand/app-icon-monochrome.svg`)
/// for tiny 9–14pt slots such as inside Dynamic Island's determinate progress ring.
public struct AntigravityBrandCoreGlyph: View {
    public let tint: Color
    public let size: CGFloat

    public init(tint: Color, size: CGFloat) {
        self.tint = tint
        self.size = size
    }

    public var body: some View {
        ZStack {
            Path { path in
                path.move(to: CGPoint(x: size * 0.12088, y: size * 0.21429))
                path.addLine(to: CGPoint(x: size * 0.39560, y: size * 0.48901))
                path.addLine(to: CGPoint(x: size * 0.12088, y: size * 0.76374))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.24176),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
            Path { path in
                path.move(to: CGPoint(x: size * 0.54945, y: size * 0.78571))
                path.addLine(to: CGPoint(x: size * 0.87912, y: size * 0.78571))
            }
            .stroke(
                tint,
                style: StrokeStyle(
                    lineWidth: max(1.25, size * 0.24176),
                    lineCap: .round,
                    lineJoin: .round
                )
            )
        }
        .frame(width: size, height: size)
    }
}

/// Self-contained adaptive vector brand icon tile using the canonical `assets/brand/icon-spec.json` palette
/// (Board 003 iOS Dark `#1A1B1D -> #0E0F11` with 1px top rim in Dark Mode; iOS Light `#FFFFFF` in Light Mode).
/// Works seamlessly inside extensions (Share, Watch, Complications) without duplicating PNG catalogs.
public struct AntigravityBrandVectorBadge: View {
    @Environment(\.colorScheme) private var colorScheme

    public let size: CGFloat
    public let cornerRadius: CGFloat

    private static let darkBgTop = Color(red: 0.1020, green: 0.1059, blue: 0.1137)
    private static let darkBgBottom = Color(red: 0.0549, green: 0.0588, blue: 0.0667)
    private static let darkGlyph = Color(red: 0.9569, green: 0.9608, blue: 0.9647)
    private static let lightBg = Color(red: 1.0000, green: 1.0000, blue: 1.0000)
    private static let lightGlyph = Color(red: 0.0471, green: 0.0510, blue: 0.0627)
    private static let lightBorder = Color(red: 0.0471, green: 0.0510, blue: 0.0627)

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }

    public var body: some View {
        let isDark = colorScheme == .dark
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        ZStack {
            if isDark {
                LinearGradient(
                    colors: [Self.darkBgTop, Self.darkBgBottom],
                    startPoint: .top,
                    endPoint: .bottom
                )
            } else {
                Self.lightBg
            }
            AntigravityBrandMonochromeMark(
                tint: isDark ? Self.darkGlyph : Self.lightGlyph,
                size: size * 0.43594
            )
        }
        .frame(width: size, height: size)
        .clipShape(shape)
        .overlay(
            shape.strokeBorder(
                isDark ? Color.white.opacity(0.12) : Self.lightBorder.opacity(0.06),
                lineWidth: max(0.75, size * 0.0104)
            )
        )
        .overlay(alignment: .top) {
            if isDark {
                LinearGradient(
                    colors: [Color.white.opacity(0.14), Color.clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: max(1.0, size * 0.015))
                .clipShape(shape)
            }
        }
    }
}

/// Unified in-app PocketIon icon badge (Welcome hero, Settings About card, Drawer header, etc.).
/// Loads the appearance-matched `AntigravityAppIconPreview` asset when present in the main app bundle,
/// and falls back cleanly to `AntigravityBrandVectorBadge` in extensions or previews.
public struct AntigravityBrandAppIconView: View {
    @Environment(\.colorScheme) private var colorScheme

    public let size: CGFloat
    public let cornerRadius: CGFloat

    private static let lightBorder = Color(red: 0.0471, green: 0.0510, blue: 0.0627)

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }

    public var body: some View {
        #if canImport(UIKit) && !os(watchOS)
        let isDark = colorScheme == .dark
        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        if let uiImage = UIImage(named: "AntigravityAppIconPreview", in: .main, compatibleWith: traits) {
            Image(uiImage: uiImage)
                .resizable()
                .interpolation(.high)
                .scaledToFill()
                .frame(width: size, height: size)
                .clipShape(shape)
                .overlay(
                    shape.strokeBorder(
                        isDark ? Color.white.opacity(0.12) : Self.lightBorder.opacity(0.06),
                        lineWidth: max(0.75, size * 0.0104)
                    )
                )
        } else {
            AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        }
        #else
        AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        #endif
    }
}
