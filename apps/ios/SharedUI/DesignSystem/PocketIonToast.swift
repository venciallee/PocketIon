import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Says in one line that something is done, or that it failed: a sign, the words and one button at most.
/// With one line it is a capsule; with more lines its corner stays, so it becomes a box and no letter is cut.
public struct PocketIonToast: View {
    public let feedback: ActionFeedback
    public let language: AppLanguage
    /// With VoiceOver a toast that has a button stays, so it needs a way to be closed.
    public let showsClose: Bool
    public let onAction: () -> Void
    public let onDismiss: () -> Void

    @Environment(\.dynamicTypeSize) private var dynamicTypeSize
    @State private var dragOffsetY: CGFloat = 0

    public init(
        feedback: ActionFeedback,
        language: AppLanguage,
        showsClose: Bool = false,
        onAction: @escaping () -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.feedback = feedback
        self.language = language
        self.showsClose = showsClose
        self.onAction = onAction
        self.onDismiss = onDismiss
    }

    private var lineLimit: Int {
        dynamicTypeSize.isAccessibilitySize
            ? PocketIonSpec.Limit.toastLinesLargeText
            : PocketIonSpec.Limit.toastLines
    }

    private var isChinese: Bool { language == .zhHans }

    public var body: some View {
        Group {
            if dynamicTypeSize.isAccessibilitySize {
                ViewThatFits(in: .horizontal) {
                    inOneRow
                    buttonsUnderWords
                }
            } else {
                inOneRow
            }
        }
        .padding(.leading, PocketIonSpacing.s14)
        .padding(.trailing, showsClose ? 0 : PocketIonSpacing.s14)
        .frame(minHeight: Self.height)
        .background { surface }
        .overlay { shape.strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1) }
        .shadow(color: AntigravityTheme.glassShadow, radius: 14, x: 0, y: 6)
        .offset(y: max(0, dragOffsetY))
        .gesture(swipeDown)
        .accessibilityElement(children: .contain)
        .accessibilityAction(.escape, onDismiss)
        .accessibilityIdentifier("pocketion-action-toast")
        // With VoiceOver a toast with a button stays: a scrub with two fingers closes it, as the swipe does.
        .accessibilityAction(.escape, onDismiss)
    }

    private var inOneRow: some View {
        HStack(spacing: PocketIonSpec.Distance.inline) {
            sign
            words
            if let action = feedback.action {
                HStack(spacing: PocketIonSpec.Distance.inline) {
                    Rectangle()
                        .fill(AntigravityTheme.glassHairline)
                        .frame(width: 1, height: 18)
                        .accessibilityHidden(true)
                    button(action)
                }
            }
            if showsClose { closeButton }
        }
    }

    /// Large text: words that don't fit on one line beside the buttons get the whole width.
    private var buttonsUnderWords: some View {
        VStack(alignment: .trailing, spacing: 0) {
            HStack(spacing: PocketIonSpec.Distance.inline) {
                sign
                words.frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.trailing, showsClose ? PocketIonSpacing.s14 : 0)
            HStack(spacing: PocketIonSpec.Distance.inline) {
                if let action = feedback.action { button(action) }
                if showsClose { closeButton }
            }
            .padding(.bottom, feedback.action == nil && !showsClose ? 0 : PocketIonSpacing.s4)
        }
    }

    private var words: some View {
        Text(feedback.localizedText(isChinese: isChinese))
            .pocketIonFont(.chrome, maxPointSize: Self.largestText)
            .foregroundStyle(AntigravityTheme.inkReading)
            .lineLimit(lineLimit)
            .truncationMode(.tail)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.vertical, PocketIonSpacing.s10)
    }

    /// One line is this high, and the corner of a box is a little more than half of it.
    private static let height: CGFloat = 40
    /// Twice the usual size. Larger, one word would fill a line.
    private static let largestText: CGFloat = 28

    private var shape: RoundedRectangle {
        RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box, style: .continuous)
    }

    @ViewBuilder
    private var sign: some View {
        if feedback.tone == .progress {
            PocketIonRingSpinner(size: PocketIonSpec.Ring.row, tint: AntigravityTheme.inkReading)
                .frame(width: PocketIonSpec.Icon.badge, height: PocketIonSpec.Icon.badge)
        } else {
            Image(systemName: feedback.sfSymbolName)
                .font(.system(size: PocketIonSpec.Icon.badge, weight: .semibold))
                .foregroundStyle(feedback.tone == .error ? AntigravityTheme.statusError : AntigravityTheme.inkReading)
                .accessibilityHidden(true)
        }
    }

    private func button(_ action: ActionFeedbackAction) -> some View {
        Button(action: onAction) {
            Text(action.localizedLabel(isChinese: isChinese))
                .pocketIonFont(.chrome, maxPointSize: Self.largestText)
                .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                .lineLimit(1)
                .fixedSize()
                .frame(minHeight: PocketIonSpec.Button.row)
                // Its own height stays; the finger may miss it by a little above and below.
                .contentShape(Rectangle().inset(by: (PocketIonSpec.Button.row - PocketIonSpec.Button.bar) / 2))
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityIdentifier("pocketion-action-toast-button")
    }

    private var closeButton: some View {
        Button(action: onDismiss) {
            Image(systemName: "xmark")
                .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: PocketIonSpec.Button.bar, height: PocketIonSpec.Button.bar)
                .contentShape(Rectangle())
        }
        .buttonStyle(AntigravityTactileButtonStyle())
        .accessibilityLabel(PocketIonWords.close(language))
        .accessibilityIdentifier("pocketion-action-toast-close")
    }

    private var swipeDown: some Gesture {
        DragGesture(minimumDistance: 8)
            .onChanged { value in
                if value.translation.height > 0 {
                    dragOffsetY = value.translation.height
                }
            }
            .onEnded { value in
                if value.translation.height > 18 || value.predictedEndTranslation.height > 44 {
                    onDismiss()
                }
                dragOffsetY = 0
            }
    }

    @ViewBuilder
    private var surface: some View {
        #if os(iOS) && compiler(>=6.2)
        if #available(iOS 26.0, *) {
            shape
                .fill(.clear)
                .glassEffect(.regular, in: shape)
        } else {
            frosted
        }
        #else
        frosted
        #endif
    }

    private var frosted: some View {
        ZStack {
            shape.fill(.ultraThinMaterial)
            shape.fill(AntigravityTheme.surfacePopover.opacity(0.88))
        }
    }
}

/// How high the composer and what stands on it are, on each page that has one. The page says it, and the toast over the
/// pages keeps clear of them.
@MainActor
@Observable
public final class PocketIonToastGround {
    public var home: CGFloat = 0
    public var chat: CGFloat = 0

    public init() {}
}

/// The app's one toast, wherever it has to be drawn: over the pages, and in a view that covers the whole screen and with
/// it the pages. Both show the same one from the store.
public struct PocketIonToastLayer: View {
    private let store: AntigravitySessionStore
    private let bottomPadding: CGFloat

    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// Over a page without a composer, and over a full-screen view.
    public static let restingBottomPadding: CGFloat = 18

    public static func bottomPadding(above composer: CGFloat) -> CGFloat {
        max(restingBottomPadding, composer + PocketIonSpec.Distance.inline)
    }

    public init(store: AntigravitySessionStore, bottomPadding: CGFloat = PocketIonToastLayer.restingBottomPadding) {
        self.store = store
        self.bottomPadding = bottomPadding
    }

    public var body: some View {
        // Under a sheet nobody would see it: it waits, and comes up when the sheet is closed.
        let feedback = store.isActionFeedbackHeld ? nil : store.currentActionFeedback
        let language = store.appearancePreferences.language
        ZStack(alignment: .bottom) {
            if let feedback {
                PocketIonToast(
                    feedback: feedback,
                    language: language,
                    showsClose: store.isScreenReaderOn && feedback.action != nil,
                    onAction: { store.invokeCurrentActionFeedbackAction() },
                    onDismiss: {
                        withAnimation(PocketIonRise.animation) {
                            store.dismissActionFeedback(id: feedback.id)
                        }
                    }
                )
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .padding(.bottom, bottomPadding)
                .transition(PocketIonRise.transition(reduceMotion: reduceMotion))
            }
        }
        .animation(PocketIonRise.animation, value: feedback?.id)
        // A moment later, so it isn't cut off by the button that was just pressed, and not at all while a sheet is
        // found to be in front.
        .task(id: feedback) {
            guard let feedback else { return }
            try? await Task.sleep(for: .seconds(PocketIonSpec.Wait.show))
            guard !Task.isCancelled else { return }
            PocketIonToastAnnouncer.announce(feedback, language: language)
        }
    }
}

/// Reads a toast aloud once, also when two layers show it.
@MainActor
enum PocketIonToastAnnouncer {
    private static var lastId: String?

    static func announce(_ feedback: ActionFeedback, language: AppLanguage) {
        guard lastId != feedback.id else { return }
        lastId = feedback.id
        #if canImport(UIKit)
        UIAccessibility.post(
            notification: .announcement,
            argument: feedback.localizedText(isChinese: language == .zhHans)
        )
        #endif
    }
}

private struct PocketIonToastStoreKey: EnvironmentKey {
    static let defaultValue: AntigravitySessionStore? = nil
}

public extension EnvironmentValues {
    /// The store whose toast a full-screen view shows. Set for the whole app, and again for the cells of the chat
    /// and of a long Markdown document, which don't inherit it.
    var pocketIonToastStore: AntigravitySessionStore? {
        get { self[PocketIonToastStoreKey.self] }
        set { self[PocketIonToastStoreKey.self] = newValue }
    }
}
