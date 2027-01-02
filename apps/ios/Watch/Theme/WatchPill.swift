import AntigravityData
import SwiftUI

/// Sizes of the pill beside the circle in the control row. The words end where the sign begins, so a long word gives way.
public enum WatchPillMetrics {
    public static let leading: CGFloat = 14
    public static let trailing: CGFloat = 8
    public static let sign: CGFloat = 16
    /// The system's signs fill their box, those of the boards have an edge around them.
    public static let glyph: CGFloat = 13
    /// Below this width the sentence has no room beside the circle.
    public static let shortWordsBelow: CGFloat = 190

    /// The pill is 32 high, a finger needs 44.
    static let touchOutset: CGFloat = -(44 - WatchMetrics.control) / 2
}

/// The sentence, or its short form where the sentence has no room.
struct WatchPillWords: View {
    /// Large letters get smaller before anything is cut.
    private static let smallestOfLarge: CGFloat = 0.6

    @Environment(\.dynamicTypeSize) private var textSize
    private let title: String
    private let shortTitle: String?

    init(_ title: String, short shortTitle: String? = nil) {
        self.title = title
        self.shortTitle = shortTitle
    }

    var body: some View {
        if let shortTitle {
            if WatchTypography.screenWidth < WatchPillMetrics.shortWordsBelow {
                line(shortTitle)
            } else {
                // At a large text size the sentence has no room here either.
                ViewThatFits(in: .horizontal) {
                    line(title)
                    line(shortTitle)
                }
            }
        } else {
            line(title)
        }
    }

    private func line(_ text: String) -> some View {
        Text(text)
            .watchFont(.act, weight: .semibold)
            .lineLimit(1)
            .minimumScaleFactor(textSize.isAccessibilitySize ? Self.smallestOfLarge : WatchTypography.shrink)
    }
}

/// How the pill looks: glass, or white when it is the thing to do.
public struct WatchPillLabel: View {
    private let title: String
    private let shortTitle: String?
    private let systemName: String
    private let isPrimary: Bool

    public init(_ title: String, shortTitle: String? = nil, systemName: String, isPrimary: Bool = false) {
        self.title = title
        self.shortTitle = shortTitle
        self.systemName = systemName
        self.isPrimary = isPrimary
    }

    private var ink: Color { isPrimary ? WatchTheme.v2InkOnPrimaryCTA : WatchTheme.ink }

    public var body: some View {
        HStack(spacing: WatchMetrics.pair) {
            WatchPillWords(title, short: shortTitle)
                .frame(maxWidth: .infinity, alignment: .leading)
            Image(systemName: systemName)
                .font(.system(size: WatchPillMetrics.glyph, weight: .semibold))
                .symbolRenderingMode(.monochrome)
                .frame(width: WatchPillMetrics.sign, height: WatchPillMetrics.sign)
        }
        .foregroundStyle(ink)
        .padding(.leading, WatchPillMetrics.leading)
        .padding(.trailing, WatchPillMetrics.trailing)
        .frame(maxWidth: .infinity)
        .frame(height: WatchMetrics.control)
        .background {
            if isPrimary {
                Capsule().fill(WatchTheme.ink)
            } else {
                WatchGlassCapsuleBackground()
            }
        }
        .frame(maxWidth: .infinity, minHeight: WatchMetrics.touchTarget, maxHeight: WatchMetrics.touchTarget)
        .contentShape(Rectangle())
    }
}

/// The tapped pill of the control row: Review, On iPhone. Double Tap does the same when it is the thing to do.
public struct WatchPill: View {
    private let title: String
    private let shortTitle: String?
    private let systemName: String
    private let isPrimary: Bool
    private let accessibilityId: String
    private let action: () -> Void

    public init(
        _ title: String,
        shortTitle: String? = nil,
        systemName: String,
        isPrimary: Bool = false,
        accessibilityId: String,
        action: @escaping () -> Void
    ) {
        self.title = title
        self.shortTitle = shortTitle
        self.systemName = systemName
        self.isPrimary = isPrimary
        self.accessibilityId = accessibilityId
        self.action = action
    }

    public var body: some View {
        Button(action: action) {
            WatchPillLabel(title, shortTitle: shortTitle, systemName: systemName, isPrimary: isPrimary)
        }
        .buttonStyle(WatchTactileButtonStyle())
        .watchPrimaryDoubleTap(enabled: isPrimary)
        .accessibilityLabel(title)
        .accessibilityIdentifier(accessibilityId)
    }
}
