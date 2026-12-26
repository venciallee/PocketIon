import AntigravityData
import SwiftUI

/// Every state of the computer's capsule (`--ui-showcase host-status`). The one at the top goes through them by itself.
struct HostStatusShowcaseView: View {
    let lang: AppLanguage
    @State private var course = 0

    private static let everyState: [(id: String, shown: HostStatusShown)] = [
        ("online", .init(.online)), ("catching-up", .init(.catchingUp)), ("syncing", .init(.syncing)),
        ("delayed", .init(.delayed)), ("trying", .init(.trying)), ("offline", .init(.offline)),
        ("no-network", .init(.offline, .noNetwork)), ("sign-in", .init(.offline, .signIn)),
    ]

    /// Lost and back, then late and back. The time is how long each one stays.
    private static let course: [(HostStatusShown, Duration)] = [
        (.init(.online), .seconds(2)), (.init(.offline), .seconds(2)), (.init(.trying), .milliseconds(1_200)),
        (.init(.catchingUp), .seconds(2)), (.init(.syncing), .seconds(2)), (.init(.delayed), .seconds(2)),
    ]

    /// Between the two buttons of the bar on a phone that is 390 wide.
    private static let room: CGFloat = 254

    var body: some View {
        ScrollView {
            VStack(spacing: PocketIonSpacing.s12) {
                pill(Self.course[course].0, name: "MacBook Pro")
                    .accessibilityIdentifier("showcase-host-status-course")
                Divider()
                ForEach(Self.everyState, id: \.id) { state in
                    pill(state.shown, name: "MacBook Pro")
                        .accessibilityIdentifier("showcase-host-status-\(state.id)")
                }
                pill(.init(.delayed), name: "Studio MacBook Pro 16-inch")
                    .accessibilityIdentifier("showcase-host-status-long-name")
                // Made-up data is always in one language, so the words are here in the other one too.
                ForEach(Self.everyState.filter { $0.shown.hostPillWord(lang) != nil || $0.shown.reason != .none }, id: \.id) { state in
                    pill(state.shown, name: "MacBook Pro", in: otherLanguage)
                        .accessibilityIdentifier("showcase-host-status-\(state.id)-other-language")
                }
            }
            .frame(width: Self.room)
            .frame(maxWidth: .infinity)
            .padding(.vertical, PocketIonSpacing.s24)
        }
        .background(AntigravityTheme.canvasObsidian.ignoresSafeArea())
        .task {
            while !Task.isCancelled {
                do { try await Task.sleep(for: Self.course[course].1) } catch { return }
                course = (course + 1) % Self.course.count
            }
        }
    }

    private var otherLanguage: AppLanguage { lang == .english ? .zhHans : .english }

    private func pill(_ shown: HostStatusShown, name: String, in language: AppLanguage? = nil) -> some View {
        PocketIonGlassHostPillLabel(name: name, shown: shown, isInteractive: false, lang: language ?? lang)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(name)
            .accessibilityValue(shown.selectedHostStatusText(language ?? lang))
    }
}
