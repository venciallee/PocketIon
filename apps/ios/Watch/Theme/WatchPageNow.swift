import AntigravityData
import SwiftUI

extension View {
    /// Gives the times on this page one clock. It runs only while the page is shown and the app is in front.
    func watchPageNow() -> some View {
        modifier(WatchPageNowModifier())
    }
}

private struct WatchPageNowModifier: ViewModifier {
    @State private var pageNow = PageNow()
    @State private var isOnScreen = false
    @Environment(\.scenePhase) private var scenePhase

    func body(content: Content) -> some View {
        content
            .environment(pageNow)
            .onAppear { isOnScreen = true }
            .onDisappear { isOnScreen = false }
            .onChange(of: isOnScreen && scenePhase == .active, initial: true) { _, runs in
                if runs { pageNow.start() } else { pageNow.stop() }
            }
    }
}

/// `Cached · 8m ago`: words and how long ago the iPhone sent this. Without a known time only the words.
struct WatchCachedText: View {
    let words: String
    let snapshot: WatchCompanionSnapshot
    var separator = " · "
    var showsAge = true
    @Environment(PageNow.self) private var pageNow: PageNow?
    @Environment(\.watchLanguage) private var language

    var body: some View {
        let page = pageNow ?? PageNow()
        Text(text(page, .line))
            .contentTransition(.identity)
            .accessibilityLabel(text(page, .voice))
    }

    private func text(_ page: PageNow, _ style: PocketIonTime.Style) -> String {
        guard showsAge,
              let age = snapshot.cachedAgeLabel(now: page.now, timeZone: page.timeZone, style: style, language) else {
            return words
        }
        return words + separator + age
    }
}
