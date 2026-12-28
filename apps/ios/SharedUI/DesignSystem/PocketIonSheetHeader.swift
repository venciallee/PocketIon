import AntigravityData
import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

/// Glyphs of the header, as the boards draw them. Their buttons are `PocketIonPopupSpec.headerHeight`.
private enum HeaderGlyph {
    static let close: CGFloat = 17
    static let back: CGFloat = 20
    static let action: CGFloat = PocketIonSpec.Icon.row
    static let weight: Font.Weight = .semibold
}

/// Text in the header's buttons grows up to here. Beyond that the system shows it large while a finger rests on it.
private let headerButtonMaxPointSize: CGFloat = 20

// MARK: - Title

/// Way out · title · action. The title stays in the middle of the sheet, whatever stands beside it.
struct PocketIonSheetTitleHeader: View {
    @Environment(\.dynamicTypeSize) private var dynamicTypeSize

    let title: String
    let subtitle: String?
    let wayOut: PocketIonSheetWayOut
    let action: PocketIonSheetAction?
    /// Its action is the one thing the sheet is for (Save, Create).
    let isForm: Bool
    let identifiers: PocketIonSheetIdentifiers
    let leave: () -> Void

    @AccessibilityFocusState private var isTitleFocused: Bool

    var body: some View {
        PocketIonSheetHeaderColumns(gap: PocketIonSpec.Distance.inline) {
            PocketIonSheetWayOutButton(kind: wayOut.kind, identifier: identifiers.wayOut(wayOut.kind), action: leave)

            titles

            if let action {
                PocketIonSheetActionButton(action: action, isMain: isForm, identifier: identifiers.action)
            }
        }
        .frame(minHeight: PocketIonPopupSpec.headerHeight)
        .task {
            #if canImport(UIKit)
            guard UIAccessibility.isVoiceOverRunning else { return }
            #endif
            // VoiceOver moves to the sheet when it has come up; before that the focus would be lost.
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.hold))
            if !Task.isCancelled { isTitleFocused = true }
        }
    }

    /// One line as the boards have it. From the first larger text size on a title may take two.
    private var lines: Int { dynamicTypeSize > .large ? 2 : 1 }

    private var titles: some View {
        VStack(spacing: 0) {
            Text(title)
                .pocketIonFont(.headline)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(lines)
                .minimumScaleFactor(dynamicTypeSize.isAccessibilitySize ? 0.6 : 1)
                .multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
                .accessibilityFocused($isTitleFocused)
                .accessibilityIdentifier(identifiers.title)

            if let subtitle, !subtitle.isEmpty {
                Text(subtitle)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.inkSecondary)
                    .lineLimit(lines)
                    .multilineTextAlignment(.center)
            }
        }
    }
}

/// Words in a capsule, or a glyph in a circle.
private struct PocketIonSheetActionButton: View {
    let action: PocketIonSheetAction
    /// Save and Create, the one thing a form is for: solid once it can run, quiet before.
    let isMain: Bool
    let identifier: String

    private var ink: Color {
        action.isEnabled ? AntigravityTheme.inkReading : AntigravityTheme.inkMuted
    }

    private var isSolid: Bool { isMain && action.isEnabled }

    var body: some View {
        let isWorking = action.isWorking()
        Group {
            if let systemImage = action.systemImage {
                PocketIonSheetNestedIconButton(
                    systemImage: systemImage,
                    diameter: PocketIonPopupSpec.headerHeight,
                    iconSize: HeaderGlyph.action,
                    iconWeight: HeaderGlyph.weight,
                    iconTint: ink,
                    isLoading: isWorking,
                    workingLabel: action.workingLabel,
                    accessibilityLabel: action.title,
                    accessibilityIdentifier: identifier,
                    action: action.run
                )
            } else {
                PocketIonSheetNestedPillButton(
                    action.title,
                    foregroundColor: isSolid ? AntigravityTheme.monochromeCTAForeground : ink,
                    isProminent: isSolid,
                    textStyle: .calloutSemibold,
                    maxPointSize: headerButtonMaxPointSize,
                    height: PocketIonPopupSpec.headerHeight,
                    isLoading: isWorking,
                    workingLabel: action.workingLabel,
                    accessibilityIdentifier: identifier,
                    action: action.run
                )
            }
        }
        .disabled(!action.isEnabled)
        .accessibilityShowsLargeContentViewer()
    }
}

/// Close and Back are round, Cancel says what it does. VoiceOver says all three.
struct PocketIonSheetWayOutButton: View {
    @Environment(\.appLanguage) private var lang

    let kind: PocketIonSheetWayOut.Kind
    let identifier: String
    let action: () -> Void

    var body: some View {
        switch kind {
        case .close:
            round("xmark", size: HeaderGlyph.close, says: PocketIonWords.close(lang))
        case .back:
            round("chevron.left", size: HeaderGlyph.back, says: PocketIonWords.back(lang))
        case .cancel:
            PocketIonSheetNestedPillButton(
                PocketIonWords.cancel(lang),
                textStyle: .calloutSemibold,
                maxPointSize: headerButtonMaxPointSize,
                height: PocketIonPopupSpec.headerHeight,
                accessibilityIdentifier: identifier,
                action: action
            )
            .accessibilityShowsLargeContentViewer()
        }
    }

    private func round(_ systemImage: String, size: CGFloat, says label: String) -> some View {
        PocketIonSheetNestedIconButton(
            systemImage: systemImage,
            diameter: PocketIonPopupSpec.headerHeight,
            iconSize: size,
            iconWeight: HeaderGlyph.weight,
            accessibilityLabel: label,
            accessibilityIdentifier: identifier,
            action: action
        )
        .accessibilityShowsLargeContentViewer()
    }
}

/// `1fr auto 1fr`: both sides are as wide as the wider one, so what is between them is centred in the sheet.
private struct PocketIonSheetHeaderColumns: Layout {
    struct Cache {
        var sides: [CGSize] = []
        var maxSideWidth: CGFloat = 0
        var maxSideHeight: CGFloat = 0
    }

    let gap: CGFloat

    func makeCache(subviews: Subviews) -> Cache {
        var cache = Cache()
        updateCache(&cache, subviews: subviews)
        return cache
    }

    func updateCache(_ cache: inout Cache, subviews: Subviews) {
        cache.sides = subviews.indices.map { $0 == 1 ? .zero : subviews[$0].sizeThatFits(.unspecified) }
        cache.maxSideWidth = cache.sides.map(\.width).max() ?? 0
        cache.maxSideHeight = cache.sides.map(\.height).max() ?? 0
    }

    private func room(in width: CGFloat, maxSideWidth: CGFloat) -> CGFloat {
        max(0, width - 2 * (maxSideWidth + gap))
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Cache) -> CGSize {
        guard subviews.count > 1 else { return .zero }
        if cache.sides.count != subviews.count { updateCache(&cache, subviews: subviews) }
        let width = proposal.width ?? (subviews[1].sizeThatFits(.unspecified).width + 2 * (cache.maxSideWidth + gap))
        let title = subviews[1].sizeThatFits(.init(width: room(in: width, maxSideWidth: cache.maxSideWidth), height: nil))
        return CGSize(width: width, height: max(title.height, cache.maxSideHeight))
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Cache) {
        guard subviews.count > 1 else { return }
        if cache.sides.count != subviews.count { updateCache(&cache, subviews: subviews) }
        subviews[0].place(at: CGPoint(x: bounds.minX, y: bounds.midY), anchor: .leading, proposal: .unspecified)
        subviews[1].place(
            at: CGPoint(x: bounds.midX, y: bounds.midY),
            anchor: .center,
            proposal: .init(width: room(in: bounds.width, maxSideWidth: cache.maxSideWidth), height: nil)
        )
        if subviews.count > 2 {
            subviews[2].place(at: CGPoint(x: bounds.maxX, y: bounds.midY), anchor: .trailing, proposal: .unspecified)
        }
    }
}

// MARK: - Search

/// The field takes the whole row. Once the sheet is full there is nothing left to tap beside it, so Close joins it. On a
/// page deeper inside, Back is there from the start.
struct PocketIonSheetSearchHeader: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.appLanguage) private var lang

    let placeholder: String
    let text: Binding<String>
    let wayOut: PocketIonSheetWayOut
    let isFull: Bool
    let identifiers: PocketIonSheetIdentifiers
    let onFocus: () -> Void
    let leave: () -> Void

    @FocusState private var isFocused: Bool

    private var isDeeper: Bool { wayOut.kind == .back }
    private var showsClose: Bool { !isDeeper && (isFull || isFocused) }

    var body: some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            if isDeeper {
                PocketIonSheetWayOutButton(kind: .back, identifier: identifiers.back, action: leave)
            }

            field

            if showsClose {
                PocketIonSheetWayOutButton(kind: .close, identifier: identifiers.close, action: leave)
                    .transition(reduceMotion ? .opacity : .move(edge: .trailing).combined(with: .opacity))
            }
        }
        .animation(AntigravityMotion.sheetPresent(reduceMotion: reduceMotion), value: showsClose)
        .onChange(of: isFocused) { _, isFocused in
            if isFocused { onFocus() }
        }
    }

    private var field: some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: PocketIonSpec.Icon.row, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .accessibilityHidden(true)

            TextField(
                placeholder,
                text: text,
                prompt: Text(placeholder).foregroundStyle(AntigravityTheme.inkMuted)
            )
            .pocketIonFont(.body)
            .foregroundStyle(AntigravityTheme.inkReading)
            .tint(AntigravityTheme.accentPeriwinkle)
            .textInputAutocapitalization(.never)
            .autocorrectionDisabled(true)
            .submitLabel(.search)
            .focused($isFocused)
            .accessibilityIdentifier(identifiers.searchField)

            if !text.wrappedValue.isEmpty {
                clear
            }
        }
        .padding(.leading, PocketIonSpec.Distance.inset)
        .padding(.trailing, text.wrappedValue.isEmpty ? PocketIonSpec.Distance.inset : 0)
        .frame(minHeight: PocketIonPopupSpec.fieldHeight)
        .background(
            AntigravityTheme.attachmentChipFill,
            in: RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box, style: .continuous)
        )
        .contentShape(Rectangle())
        .onTapGesture { isFocused = true }
    }

    private var clear: some View {
        Button {
            text.wrappedValue = ""
        } label: {
            Image(systemName: "xmark.circle.fill")
                .font(.system(size: PocketIonSpec.Icon.row, weight: .medium))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: PocketIonMetrics.minTouchTargetPt, height: PocketIonMetrics.minTouchTargetPt)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(PocketIonWords.clearSearch(lang))
        .accessibilityIdentifier(identifiers.searchClear)
    }
}
