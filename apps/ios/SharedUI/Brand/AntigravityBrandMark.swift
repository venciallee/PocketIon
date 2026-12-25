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
/// Only where the system gives the color (tinted and clear icons, Lock Screen widgets, watch faces with one color) and
/// for "not connected". Everywhere else the mark has its colors: `AntigravityBrandMark`.
/// Pass an optional `statusDotColor` to place the status dot in the ring's gap.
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
            AntigravityBrandRing()
                .stroke(tint, style: AntigravityBrandRing.style(size: size))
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
                    .frame(width: size * 0.20430, height: size * 0.20430)
                    .position(x: size * 0.77162, y: size * 0.15294)
            }
        }
        .frame(width: size, height: size)
    }
}

/// The open ring of the mark. The status dot fits in its gap, so nothing has to be cut out round the dot
/// and it works on any background.
public struct AntigravityBrandRing: Shape {
    public init() {}

    public static func style(size: CGFloat) -> StrokeStyle {
        StrokeStyle(lineWidth: max(1.25, size * 0.11828), lineCap: .round, lineJoin: .round)
    }

    public func path(in rect: CGRect) -> Path {
        let size = min(rect.width, rect.height)
        return Path { path in
            path.addArc(
                center: CGPoint(x: rect.minX + size * 0.50011, y: rect.minY + size * 0.50025),
                radius: size * 0.44086,
                startAngle: .degrees(-25),
                endAngle: .degrees(280),
                clockwise: false
            )
        }
    }
}

/// The mark in its colors: the ring blue, and gold on both sides of its gap; the prompt in ink.
/// The ring never changes its color for a state. What is going on is said by `statusDotColor` alone: amber needs you,
/// emerald unread, coral failed. None while it runs and once it is read.
/// `appearance` is for surfaces that are always dark (Live Activity, widgets). `ringRotation` turns the ring and its
/// gradient, never the prompt.
public struct AntigravityBrandMark: View {
    @Environment(\.colorScheme) private var colorScheme

    public let size: CGFloat
    public let statusDotColor: Color?
    public let ringRotation: Angle
    public let appearance: ColorScheme?

    public static let ringStart = UnitPoint(x: 0.18828, y: 0.81208)
    public static let ringEnd = UnitPoint(x: 0.81194, y: 0.18842)
    public static let ringStopsLight: [Gradient.Stop] = [
        .init(color: Color(red: 0.0902, green: 0.2745, blue: 0.7686), location: 0),
        .init(color: Color(red: 0.1451, green: 0.3608, blue: 0.9020), location: 0.35),
        .init(color: Color(red: 0.4157, green: 0.6157, blue: 1.0000), location: 0.66),
        .init(color: Color(red: 0.9647, green: 0.8118, blue: 0.4510), location: 0.76),
        .init(color: Color(red: 0.9098, green: 0.6588, blue: 0.1176), location: 1),
    ]
    public static let ringStopsDark: [Gradient.Stop] = [
        .init(color: Color(red: 0.2471, green: 0.4353, blue: 0.9608), location: 0),
        .init(color: Color(red: 0.4353, green: 0.6157, blue: 1.0000), location: 0.35),
        .init(color: Color(red: 0.7647, green: 0.8392, blue: 1.0000), location: 0.66),
        .init(color: Color(red: 0.9843, green: 0.9059, blue: 0.7059), location: 0.76),
        .init(color: Color(red: 0.9686, green: 0.7804, blue: 0.3137), location: 1),
    ]

    private static let darkGlyph = Color(red: 0.9569, green: 0.9608, blue: 0.9647)
    private static let lightGlyph = Color(red: 0.0471, green: 0.0510, blue: 0.0627)

    public init(
        size: CGFloat,
        statusDotColor: Color? = nil,
        ringRotation: Angle = .zero,
        appearance: ColorScheme? = nil
    ) {
        self.size = size
        self.statusDotColor = statusDotColor
        self.ringRotation = ringRotation
        self.appearance = appearance
    }

    public var body: some View {
        let isDark = (appearance ?? colorScheme) == .dark
        ZStack {
            LinearGradient(
                stops: isDark ? Self.ringStopsDark : Self.ringStopsLight,
                startPoint: Self.ringStart,
                endPoint: Self.ringEnd
            )
            .mask(
                AntigravityBrandRing()
                    .stroke(Color.black, style: AntigravityBrandRing.style(size: size))
            )
            .rotationEffect(ringRotation, anchor: UnitPoint(x: 0.50011, y: 0.50025))
            prompt(tint: isDark ? Self.darkGlyph : Self.lightGlyph)
            if let statusDotColor {
                Circle()
                    .fill(statusDotColor)
                    .frame(width: size * 0.20430, height: size * 0.20430)
                    .position(x: size * 0.77162, y: size * 0.15294)
            }
        }
        .frame(width: size, height: size)
    }

    private func prompt(tint: Color) -> some View {
        ZStack {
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
        }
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
    public let ringRotation: Angle

    private static let darkBgTop = Color(red: 0.1020, green: 0.1059, blue: 0.1137)
    private static let darkBgBottom = Color(red: 0.0549, green: 0.0588, blue: 0.0667)
    private static let lightBg = Color(red: 1.0000, green: 1.0000, blue: 1.0000)
    private static let lightBorder = Color(red: 0.0471, green: 0.0510, blue: 0.0627)

    public init(size: CGFloat, cornerRadius: CGFloat? = nil, ringRotation: Angle = .zero) {
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
        self.ringRotation = ringRotation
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
            AntigravityBrandMark(size: size * 0.58125, ringRotation: ringRotation)
        }
        .frame(width: size, height: size)
        .overlay(alignment: .top) {
            if isDark {
                LinearGradient(
                    colors: [Color.white.opacity(0.14), Color.clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: max(1.0, size * 0.015))
            }
        }
        .clipShape(shape)
        .overlay(
            shape.strokeBorder(
                isDark ? Color.white.opacity(0.12) : Self.lightBorder.opacity(0.06),
                lineWidth: max(0.75, size * 0.0104)
            )
        )
    }
}

/// The app icon as a picture, for About. Its ring can't turn: Home, the sidebar and Welcome have `AntigravityBrandVectorBadge`.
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
                .accessibilityHidden(true)
        } else {
            AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        }
        #else
        AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        #endif
    }
}
