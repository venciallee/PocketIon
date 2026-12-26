import Foundation

/// Single-source-of-truth Watch v4 design kit manifest (`v2-ds-watch-standard`).
/// Mirrors `apps/ios/Watch/Theme/WatchTheme.swift` and `WatchComponents.swift` so unit tests
/// lock the closed token budget (9 colours + CTA ink, 3+mono Dynamic Type styles, 4 gaps,
/// 3 motion curves, 6 haptics, 8 parts) and enforce the watchOS `>= 12 pt` font floor.
public enum WatchKitTokenSpec {
    // MARK: - Colour (9 canonical tokens + CTA ink)

    public struct ColorToken: Equatable, Sendable {
        public let name: String
        public let spec: String
        public let hexes: [String]

        public init(name: String, spec: String, hexes: [String]) {
            self.name = name
            self.spec = spec
            self.hexes = hexes
        }
    }

    /// Exactly 9 canonical Watch kit colour tokens.
    public static let colors: [ColorToken] = [
        ColorToken(name: "ink", spec: "#F4F5F6", hexes: ["#F4F5F6"]),
        ColorToken(name: "soft", spec: "#9A9CA2", hexes: ["#9A9CA2"]),
        ColorToken(name: "platter", spec: "white 11% (pressed 16%)", hexes: []),
        ColorToken(name: "glass", spec: "white 10% -> 4% + border/specular", hexes: []),
        ColorToken(name: "backdrop", spec: "#1E2433 -> #0B0D12 -> #000000", hexes: ["#1E2433", "#0B0D12", "#000000"]),
        ColorToken(name: "amber", spec: "#F2B866", hexes: ["#F2B866"]),
        ColorToken(name: "emerald", spec: "#6FD8A6", hexes: ["#6FD8A6"]),
        ColorToken(name: "coral", spec: "#F48A81", hexes: ["#F48A81"]),
        ColorToken(name: "blue", spec: "#8EB4FF", hexes: ["#8EB4FF"]),
    ]

    /// High-contrast dark ink reserved exclusively for white primary CTA capsules.
    public static let primaryCTAInk = ColorToken(
        name: "v2InkOnPrimaryCTA",
        spec: "#08090A",
        hexes: ["#08090A"]
    )

    public static let platterOpacity: Double = 0.11
    public static let platterPressedOpacity: Double = 0.16
    public static let tileOpacity: Double = 0.10
    public static let glassTopOpacity: Double = 0.10
    public static let glassBottomOpacity: Double = 0.04

    // MARK: - Type (3 sizes + mono, all >= 12 pt at default)

    public struct TypeToken: Equatable, Sendable {
        public let name: String
        public let regularSizePt: Double
        public let compactSizePt: Double
        public let dynamicTypeRelativeTo: String
        public let isMonospaced: Bool

        public init(
            name: String,
            regularSizePt: Double,
            compactSizePt: Double,
            dynamicTypeRelativeTo: String,
            isMonospaced: Bool = false
        ) {
            self.name = name
            self.regularSizePt = regularSizePt
            self.compactSizePt = compactSizePt
            self.dynamicTypeRelativeTo = dynamicTypeRelativeTo
            self.isMonospaced = isMonospaced
        }
    }

    public static let minimumDefaultFontSizePt: Double = 12.0

    public static let typeStyles: [TypeToken] = [
        TypeToken(name: "read", regularSizePt: 17.0, compactSizePt: 16.0, dynamicTypeRelativeTo: "body"),
        TypeToken(name: "act", regularSizePt: 15.0, compactSizePt: 14.0, dynamicTypeRelativeTo: "caption2"),
        TypeToken(name: "glance", regularSizePt: 13.0, compactSizePt: 12.0, dynamicTypeRelativeTo: "footnote"),
        TypeToken(name: "mono", regularSizePt: 13.0, compactSizePt: 12.0, dynamicTypeRelativeTo: "footnote", isMonospaced: true),
    ]

    // MARK: - Space (4 gaps, 2 edges, 3 heights, 2 corners, frame bands)

    public static let gaps: [String: Double] = [
        "pair": 4.0,
        "sibling": 8.0,
        "padding": 12.0,
        "group": 16.0,
    ]

    public static let horizontalEdges: [String: Double] = [
        "shapeEdge": 10.0,
        "wordEdge": 16.0,
    ]

    public static let heights: [String: Double] = [
        "control": 32.0,
        "button": 40.0,
        "rowMinHeight": 54.0,
    ]

    public static let corners: [String: Double] = [
        "platter": 18.0,
        "command": 12.0,
    ]

    public static let clockBandY: Double = 18.0
    public static let controlRowY: Double = 40.0
    public static let contentStartY: Double = 88.0
    /// The page name ends here, so that it never runs under the clock.
    public static let pageNameMaxWidth: Double = 112.0
    /// A row: between the mark and the words.
    public static let rowMarkGap: Double = 9.0

    // MARK: - Motion (3 curves + 4 loop/press constants)

    public struct MotionCurveToken: Equatable, Sendable {
        public let name: String
        public let kind: String
        public let durationOrResponse: Double
        public let dampingFraction: Double?

        public init(name: String, kind: String, durationOrResponse: Double, dampingFraction: Double? = nil) {
            self.name = name
            self.kind = kind
            self.durationOrResponse = durationOrResponse
            self.dampingFraction = dampingFraction
        }
    }

    public static let motionCurves: [MotionCurveToken] = [
        MotionCurveToken(name: "move", kind: "spring", durationOrResponse: 0.35, dampingFraction: 0.86),
        MotionCurveToken(name: "leave", kind: "spring", durationOrResponse: 0.24, dampingFraction: 1.0),
        MotionCurveToken(name: "fade", kind: "easeOut", durationOrResponse: 0.20, dampingFraction: nil),
    ]

    public static let motionValues: [String: Double] = [
        "pressScale": 0.965,
        "ringSpinDuration": 1.0,
        "waveformFPS": 30.0,
        "holdToAllowDuration": 0.85,
    ]

    // MARK: - Haptics (6 semantic cues)

    public static let haptics: [String] = [
        "notification",
        "start",
        "stop",
        "click",
        "success",
        "failure",
    ]

    // MARK: - Parts (8 canonical UI parts)

    public static let parts: [String] = [
        "WatchFrame",
        "WatchRow",
        "WatchCard",
        "WatchWords",
        "WatchButton",
        "WatchAsk",
        "WatchMark",
        "WatchToast",
    ]

    public static let deletedLegacyComponents: [String] = [
        "WatchGlassPillButton",
        "WatchNavigationHeader",
        "WatchAmberHaloDot",
        "WatchBrandGlyphView",
    ]
}
