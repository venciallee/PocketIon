import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

public extension View {
    /// Gives the times on this page one clock. It runs only while the page is shown and the app is in front.
    /// A page inside another one uses the clock that is there. Pass `pageNow` where the page hands it on itself.
    func pageNow(_ pageNow: PageNow? = nil, isShown: Bool = true) -> some View {
        modifier(PageNowModifier(pageNow: pageNow, isShown: isShown))
    }
}

private struct PageNowModifier: ViewModifier {
    let isShown: Bool
    private let isGiven: Bool
    @State private var own: PageNow
    @Environment(PageNow.self) private var outer: PageNow?
    @State private var isOnScreen = false
    // Not `scenePhase`: a page in its own hosting controller, like the drawer, isn't told about it.
    @State private var isAppInFront = true

    init(pageNow: PageNow?, isShown: Bool) {
        self.isShown = isShown
        isGiven = pageNow != nil
        _own = State(initialValue: pageNow ?? PageNow())
    }

    private var usesOwn: Bool { isGiven || outer == nil }

    func body(content: Content) -> some View {
        content
            .environment(usesOwn ? own : outer)
            .onAppear { isOnScreen = true }
            .onDisappear { isOnScreen = false }
            #if canImport(UIKit)
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.didBecomeActiveNotification)) { _ in
                isAppInFront = true
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.willResignActiveNotification)) { _ in
                isAppInFront = false
            }
            .onReceive(NotificationCenter.default.publisher(for: UIApplication.significantTimeChangeNotification)) { _ in
                own.clockChanged()
            }
            #endif
            .onChange(of: usesOwn && isOnScreen && isShown && isAppInFront, initial: true) { _, runs in
                if runs { own.start() } else { own.stop() }
            }
    }
}

/// Draws its content again each minute. Put it around the words of a time only, so the rest of the row stays as it is.
public struct AtPageNow<Content: View>: View {
    @Environment(PageNow.self) private var pageNow: PageNow?
    private let content: (PageNow) -> Content

    public init(@ViewBuilder content: @escaping (PageNow) -> Content) {
        self.content = content
    }

    public var body: some View {
        content(pageNow ?? PageNow())
    }
}

/// Words with a time in them: `v2 · 5m ago`. For VoiceOver the time is in full.
public struct TimedText: View {
    private let words: (PageNow, PocketIonTime.Style) -> String

    public init(_ words: @escaping (PageNow, PocketIonTime.Style) -> String) {
        self.words = words
    }

    /// `words` gets how long ago `date` was, or nil when there is no time to show.
    public init(_ date: Date?, _ language: AppLanguage, words: @escaping (String?) -> String) {
        self.init { page, style in words(page.ago(date, style, language)) }
    }

    /// `parts` and then the time, with a dot between them.
    public init(_ parts: [String], _ date: Date?, _ language: AppLanguage) {
        self.init(date, language) { ago in
            (parts + [ago ?? ""]).filter { !$0.isEmpty }.joined(separator: " · ")
        }
    }

    public func string(at page: PageNow = PageNow(), _ style: PocketIonTime.Style = .line) -> String {
        words(page, style)
    }

    public var body: some View {
        AtPageNow { page in
            let text = string(at: page)
            if !text.isEmpty {
                Text(text)
                    .contentTransition(.identity)
                    .accessibilityLabel(string(at: page, .voice))
            }
        }
    }
}

public extension ContextCandidateItem {
    /// The project and how long ago, `ledger-svc · 2h ago`.
    @MainActor func timedSubtitle(_ language: AppLanguage) -> TimedText {
        TimedText { page, style in
            self.subtitleText(now: page.now, timeZone: page.timeZone, style: style, language)
        }
    }
}

/// The time at the right of a row: `5m`, or `0:42` while it runs. Without a time it takes no room.
public struct RowTime: View {
    private enum Source {
        case ago(Date?)
        case running(since: Date?)
    }

    private let id: String
    private let source: Source
    private let language: AppLanguage
    private let leading: CGFloat

    public init(id: String, at date: Date?, language: AppLanguage, leading: CGFloat = 0) {
        self.init(id: id, source: .ago(date), language: language, leading: leading)
    }

    public init(id: String, runningSince start: Date?, language: AppLanguage, leading: CGFloat = 0) {
        self.init(id: id, source: .running(since: start), language: language, leading: leading)
    }

    private init(id: String, source: Source, language: AppLanguage, leading: CGFloat) {
        self.id = id
        self.source = source
        self.language = language
        self.leading = leading
    }

    public var body: some View {
        switch source {
        case .ago(let date):
            AtPageNow { page in
                if let text = page.ago(date, .row, language) {
                    label(text, voice: page.ago(date, .voice, language) ?? text)
                }
            }
        case .running(let start):
            if let start, PocketIonTime.isKnown(start) {
                TimelineView(.periodic(from: .now, by: 1)) { context in
                    let seconds = Int(context.date.timeIntervalSince(start))
                    label(PocketIonTime.clock(seconds), voice: PocketIonTime.took(seconds, language))
                }
            }
        }
    }

    private func label(_ text: String, voice: String) -> some View {
        Text(text)
            .monospacedDigit()
            .pocketIonFont(.footnote)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .lineLimit(1)
            .fixedSize()
            .contentTransition(.identity)
            .padding(.leading, leading)
            .layoutPriority(1)
            .accessibilityLabel(voice)
            .accessibilityIdentifier("row-time-\(id)")
    }
}
