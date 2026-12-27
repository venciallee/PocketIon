import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// What stands at the right of the hint: nothing, a ring while more is on its way, or Retry.
enum PocketIonSuggestionTrailing {
    case nothing
    case working(on: String, identifier: String)
    case retry(identifier: String, action: () -> Void)
}

/// One line about the computer, above the rows. What the phone has itself stays in the list.
struct PocketIonSuggestionNotice {
    let message: String
    let identifier: String
    var retryIdentifier: String = ""
    var onRetry: (() -> Void)?
}

/// What stands where the rows would be: one line, or grey rows while it isn't known whether there are any.
enum PocketIonSuggestionEmptyLine {
    case says(String, identifier: String)
    case waiting(for: String, identifier: String)
}

/// The list right above the composer while you type `/` or `@`: a quiet hint, then the rows. It grows upward as high as
/// its rows, at most `maxHeight`; then the rows scroll inside. It has no title and no ×: it closes by a swipe down, a pull
/// past its top, or whatever its host does. The callers bring only the rows.
struct PocketIonSuggestionPanel<Rows: View>: View {
    let hint: String
    let hintIdentifier: String
    var trailing: PocketIonSuggestionTrailing = .nothing
    var notice: PocketIonSuggestionNotice?
    let rowCount: Int
    let emptyLine: PocketIonSuggestionEmptyLine
    let language: AppLanguage
    let maxHeight: CGFloat
    let accessibilityIdentifier: String
    let onDismiss: () -> Void
    @ViewBuilder let rows: Rows

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var measuredChromeHeight: CGFloat = 0
    @State private var measuredContentHeight: CGFloat = 0
    @State private var hasPulledPastTop = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 0) {
                hintLine
                if let notice { noticeLine(notice) }
            }
            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
                if height > 1, abs(measuredChromeHeight - height) > 1 { measuredChromeHeight = height }
            }
            // Retry reaches a little over the first row.
            .zIndex(1)

            if rowCount == 0 {
                noRows
                    .contentShape(Rectangle())
                    .gesture(swipeDown)
            } else {
                scrollingRows
            }
        }
        .antigravityLiquidGlassPopover()
        .accessibilityElement(children: .contain)
        .accessibilityAction(.escape, onDismiss)
        .accessibilityIdentifier(accessibilityIdentifier)
        // Waits for a pause in the typing, so VoiceOver doesn't talk over every letter.
        .task(id: announcement) {
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.hold))
            guard !Task.isCancelled else { return }
            #if canImport(UIKit)
            UIAccessibility.post(notification: .announcement, argument: announcement)
            #endif
        }
    }

    private var announcement: String {
        guard rowCount > 0 else {
            return switch emptyLine {
            case .says(let text, _): text
            case .waiting(let what, _): PocketIonWords.loading(what, language)
            }
        }
        return language.t(rowCount == 1 ? "1 suggestion" : "\(rowCount) suggestions", "\(rowCount) 条建议")
    }

    // MARK: Above the rows

    private var hintLine: some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            Text(hint)
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .lineLimit(dynamicTypeSize.isAccessibilitySize ? nil : 1)
                .truncationMode(.tail)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier(hintIdentifier)
            switch trailing {
            case .nothing:
                EmptyView()
            case .working(let what, let identifier):
                // Without rows, what stands in their place says it already.
                if rowCount > 0 || !isGrey {
                    PocketIonRingSpinner(
                        size: PocketIonSpec.Ring.inline,
                        label: rowCount > 0 ? PocketIonWords.loading(what, language) : nil
                    )
                    .accessibilityIdentifier(identifier)
                }
            case .retry(let identifier, let action):
                retryButton(identifier: identifier, action: action)
            }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .padding(.top, PocketIonSpacing.s12)
        .padding(.bottom, PocketIonSpacing.s8)
        .contentShape(Rectangle())
        .gesture(swipeDown)
    }

    private func noticeLine(_ notice: PocketIonSuggestionNotice) -> some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            Circle()
                .fill(PocketIonAccentSlot.amber.glyphColor)
                .frame(width: PocketIonSpec.Row.dot, height: PocketIonSpec.Row.dot)
                .accessibilityHidden(true)
            Text(notice.message)
                .pocketIonFont(.footnote)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let onRetry = notice.onRetry {
                retryButton(identifier: notice.retryIdentifier, action: onRetry)
            }
        }
        .padding(.horizontal, PocketIonSpacing.s12)
        .padding(.vertical, PocketIonSpacing.s8)
        .background(
            PocketIonAccentSlot.amber.softCarrierFill,
            in: RoundedRectangle(cornerRadius: PocketIonSpec.Corner.content, style: .continuous)
        )
        .padding(.horizontal, PocketIonSpacing.s8)
        .padding(.bottom, PocketIonSpacing.s4)
        .gesture(swipeDown)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(notice.identifier)
    }

    /// As big as a finger, without making its line higher.
    private func retryButton(identifier: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(PocketIonWords.retry(language))
                .pocketIonFont(.footnoteSemibold)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize()
                .frame(minWidth: PocketIonSpec.Button.bar, minHeight: PocketIonSpec.Button.bar)
                .contentShape(Rectangle())
                .padding(.vertical, -PocketIonSpacing.s14)
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityIdentifier(identifier)
    }

    // MARK: The rows

    private var isGrey: Bool {
        if case .waiting = emptyLine { rowCount == 0 } else { false }
    }

    @ViewBuilder
    private var noRows: some View {
        switch emptyLine {
        case .says(let text, let identifier):
            Text(text)
                .pocketIonFont(.subhead)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, PocketIonSpec.Distance.inset)
                .padding(.bottom, PocketIonSpec.Distance.inset)
                .accessibilityIdentifier(identifier)
        case .waiting(let what, let identifier):
            PocketIonSkeletonListCard(
                label: what,
                lines: 2,
                hasLead: true,
                isInBox: false,
                minHeight: PocketIonSpec.Suggestion.row,
                identifier: identifier
            )
            .frame(height: min(guessedHeight(of: PocketIonSpec.Limit.skeletonRows), room), alignment: .top)
            .clipped()
        }
    }

    private var scrollingRows: some View {
        ScrollView(.vertical, showsIndicators: true) {
            LazyVStack(alignment: .leading, spacing: PocketIonSpec.Distance.lines) { rows }
                .padding(.horizontal, PocketIonSpacing.s6)
                .padding(.bottom, PocketIonSpacing.s6)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
                    if height > 1, abs(measuredContentHeight - height) > 1 { measuredContentHeight = height }
                }
        }
        .frame(height: scrollHeight)
        .onScrollGeometryChange(for: Bool.self) { geometry in
            geometry.contentOffset.y < -44
        } action: { _, isPastTop in
            if isPastTop, !hasPulledPastTop { onDismiss() }
            hasPulledPastTop = isPastTop
        }
        .antigravitySoftVerticalScrollEdges()
    }

    /// As high as the rows, at most what is left up to the bar. Before the first measuring it is guessed from their number.
    private var scrollHeight: CGFloat {
        min(measuredContentHeight > 1 ? measuredContentHeight : guessedHeight(of: rowCount), room)
    }

    private var room: CGFloat {
        let chrome = measuredChromeHeight > 1 ? measuredChromeHeight : 36
        return max(PocketIonSpec.Suggestion.row, maxHeight - chrome)
    }

    private func guessedHeight(of rows: Int) -> CGFloat {
        CGFloat(rows) * (PocketIonSpec.Suggestion.row + PocketIonSpec.Distance.lines)
    }

    private var swipeDown: some Gesture {
        DragGesture(minimumDistance: 18, coordinateSpace: .local)
            .onEnded { value in
                if value.translation.height > 28, value.translation.height > abs(value.translation.width) {
                    onDismiss()
                }
            }
    }
}

/// One suggestion: its sign, its name, one quiet line and what it is. The whole row is one button.
struct PocketIonSuggestionRow<Sign: View>: View {
    let title: String
    /// What was typed. It stands out in the name; the rest of the name gets quieter.
    var typed: String = ""
    /// Files and commands, because you type them.
    var isMono = false
    /// A short word beside the name, like Pro.
    var badge: String?
    /// A time in it counts on, and VoiceOver reads it in full.
    var line: TimedText?
    var lineTruncation: Text.TruncationMode = .tail
    let kind: String
    let isHighlighted: Bool
    let identifier: String
    let action: () -> Void
    @ViewBuilder let sign: Sign

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @ScaledMetric(relativeTo: .callout) private var titleSize: CGFloat = 16

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            action()
        } label: {
            HStack(spacing: PocketIonSpec.Distance.iconGap) {
                sign.accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 1) {
                    HStack(spacing: PocketIonSpacing.s6) {
                        styledTitle
                            .lineLimit(textLines)
                            .truncationMode(.tail)
                        if let badge { badgeText(badge) }
                    }
                    if let line, !line.isEmpty {
                        line
                            .pocketIonFont(.footnote)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(textLines)
                            .truncationMode(lineTruncation)
                    }
                    if dynamicTypeSize.isAccessibilitySize { kindText }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if !dynamicTypeSize.isAccessibilitySize { kindText.fixedSize() }
            }
            .padding(.horizontal, PocketIonSpacing.s10)
            .padding(.vertical, PocketIonSpacing.s4)
            .frame(minHeight: PocketIonSpec.Suggestion.row, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box - PocketIonSpacing.s6, style: .continuous)
                    .fill(isHighlighted ? highlight : .clear)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityIdentifier(identifier)
    }

    /// Large text makes the row higher instead of cutting its words.
    private var textLines: Int? { dynamicTypeSize.isAccessibilitySize ? nil : 1 }

    private var styledTitle: Text {
        let typed = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !typed.isEmpty,
              let found = title.range(of: typed, options: [.caseInsensitive, .diacriticInsensitive]) else {
            return titlePart(title, weight: .medium, color: AntigravityTheme.inkReading)
        }
        let before = titlePart(String(title[..<found.lowerBound]), weight: .regular, color: AntigravityTheme.inkSecondary)
        let match = titlePart(String(title[found]), weight: .semibold, color: AntigravityTheme.inkReading)
        let after = titlePart(String(title[found.upperBound...]), weight: .regular, color: AntigravityTheme.inkSecondary)
        return Text("\(before)\(match)\(after)")
    }

    private func titlePart(_ text: String, weight: Font.Weight, color: Color) -> Text {
        Text(text)
            .font(.system(size: titleSize, weight: weight, design: isMono ? .monospaced : .default))
            .foregroundStyle(color)
    }

    private func badgeText(_ text: String) -> some View {
        Text(text)
            .pocketIonFont(.caption2, maxPointSize: 13)
            .fontWeight(.semibold)
            .foregroundStyle(PocketIonAccentSlot.ionBlue.textColor)
            .padding(.horizontal, PocketIonSpacing.s6)
            .padding(.vertical, PocketIonSpacing.s2)
            .background(PocketIonAccentSlot.ionBlue.softCarrierFill, in: Capsule())
            .fixedSize()
    }

    private var kindText: some View {
        Text(kind)
            .pocketIonFont(.footnote)
            .foregroundStyle(AntigravityTheme.inkMuted)
    }

    private var highlight: Color {
        colorScheme == .dark ? Color.white.opacity(0.08) : Color.black.opacity(0.07)
    }
}

/// The 30 wide tile a file, a conversation or a plugin has in the list.
struct PocketIonSuggestionTile<Sign: View>: View {
    @ViewBuilder let sign: Sign

    var body: some View {
        sign
            .frame(width: 30, height: 30)
            .background(
                AntigravityTheme.surfaceWell,
                in: RoundedRectangle(cornerRadius: PocketIonSpec.Corner.content, style: .continuous)
            )
    }
}
