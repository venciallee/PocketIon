#if canImport(WidgetKit) && !ANTIGRAVITY_LIVE_ACTIVITY_EXTENSION
import AntigravityData
import SwiftUI
import WidgetKit

/// The mark in every state, and the widgets with it: connected, not connected, and in the one colour of the system.
/// Only for pictures and UI tests (`--ui-showcase UE13D_WIDGETS`), with made-up conversations.
struct PocketIonWidgetSpecShowcaseView: View {
    private typealias Phase = AntigravityActivityAttributes.Phase

    private static let phases: [Phase] = [.waitingApproval, .unread, .failed, .running, .completed]
    private static let sizeRows: [[CGFloat]] = [[18, 22], [40]]

    var body: some View {
        ScrollView(.vertical, showsIndicators: false) {
            VStack(alignment: .leading, spacing: PocketIonSpacing.s16) {
                markRow("connected")
                markRow("offline", isOffline: true)
                markRow("one-color", isOneColor: true)
                markRow("offline-one-color", isOffline: true, isOneColor: true)

                medium("connected", snapshot())
                medium("offline", snapshot(isOnline: false))
                medium("offline-chinese", snapshot(isOnline: false, language: "zh-Hans"))
                medium("offline-empty", snapshot(isOnline: false, phases: []))
                medium("one-color", snapshot(), mode: .accented)

                smallPair("waiting", .waitingApproval)
                smallPair("unread", .unread)
                smallPair("failed", .failed)
                smallPair("running", .running)
                smallPair("read", .completed)
                smallPair("failure-opened", .completed, hasFailed: true)
                smallPair("empty", nil)

                HStack(spacing: PocketIonSpacing.s16) {
                    widget("circular", snapshot(phases: [.unread]), .accessoryCircular, 64, 64, .vibrant)
                    widget("rectangular", snapshot(phases: [.unread]), .accessoryRectangular, 160, 64, .vibrant)
                }
            }
            .padding(PocketIonSpacing.s16)
        }
        .frame(maxWidth: .infinity)
        .background(Color.black.ignoresSafeArea())
        .environment(\.colorScheme, .dark)
    }

    // MARK: Marks

    private func markRow(_ look: String, isOffline: Bool = false, isOneColor: Bool = false) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            ForEach(Self.sizeRows, id: \.self) { sizes in
                HStack(spacing: PocketIonSpacing.s8) {
                    ForEach(sizes, id: \.self) { size in
                        ForEach(Self.phases, id: \.self) { phase in
                            PocketIonLiveStatusMark(
                                phase: phase,
                                size: size,
                                isOfflineOrStale: isOffline,
                                isVibrantMonochrome: isOneColor
                            )
                            .overlay { anchor("mark-spec-\(look)-\(phase.rawValue)-\(Int(size))") }
                        }
                    }
                }
            }
        }
    }

    // MARK: Widgets

    private func smallPair(_ name: String, _ phase: Phase?, hasFailed: Bool = false) -> some View {
        let phases = phase.map { [$0] } ?? []
        let online = snapshot(phases: phases, hasFailed: hasFailed)
        let offline = snapshot(isOnline: false, phases: phases, hasFailed: hasFailed)
        return HStack(spacing: PocketIonSpacing.s16) {
            widget("small-\(name)-connected", online, .systemSmall, 158, 158)
            widget("small-\(name)-offline", offline, .systemSmall, 158, 158)
        }
    }

    private func medium(
        _ name: String,
        _ snapshot: PocketIonWidgetSnapshot,
        mode: WidgetRenderingMode = .fullColor
    ) -> some View {
        widget("medium-\(name)", snapshot, .systemMedium, 338, 158, mode)
    }

    private func widget(
        _ name: String,
        _ snapshot: PocketIonWidgetSnapshot,
        _ family: WidgetFamily,
        _ width: CGFloat,
        _ height: CGFloat,
        _ mode: WidgetRenderingMode = .fullColor
    ) -> some View {
        PocketIonAgentsWidgetView(
            entry: PocketIonAgentsWidgetEntry(date: Self.now, snapshot: snapshot),
            showcaseFamily: family
        )
        .environment(\.widgetRenderingMode, mode)
        .frame(width: width, height: height)
        .background(PocketIonPalette.cardDark.swiftUIColor)
        .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.popover, style: .continuous))
        .overlay { anchor("widget-spec-\(name)") }
    }

    /// Where something is, for the UI test that reads its colours. The mark itself is hidden from accessibility.
    private func anchor(_ identifier: String) -> some View {
        Color.clear
            .allowsHitTesting(false)
            .accessibilityElement()
            .accessibilityIdentifier(identifier)
    }

    // MARK: Made-up conversations

    private static let now = Date(timeIntervalSince1970: 1_760_000_000)

    private func snapshot(
        isOnline: Bool = true,
        phases: [Phase] = [.waitingApproval, .unread, .failed],
        hasFailed: Bool = false,
        language: String? = nil
    ) -> PocketIonWidgetSnapshot {
        PocketIonWidgetSnapshot(
            generatedAt: Self.now,
            activeHostName: "MacBook Pro",
            isHostOnline: isOnline,
            hostOfflineSince: isOnline ? nil : Self.now.addingTimeInterval(-12 * 60),
            runningCount: phases.filter { $0 == .running }.count,
            waitingCount: phases.filter { $0 == .waitingApproval }.count,
            items: phases.map { phase in
                PocketIonWidgetConversationItem(
                    id: "spec-\(phase.rawValue)",
                    title: Self.title(for: phase),
                    shortTitle: Self.title(for: phase),
                    phase: phase,
                    hasFailed: hasFailed,
                    currentStepIndex: 4,
                    totalSteps: 7,
                    isCloud: false,
                    hostName: "MacBook Pro",
                    workspaceName: "ledger-svc",
                    updatedAt: Self.now
                )
            },
            preferredLanguageCode: language
        )
    }

    private static func title(for phase: Phase) -> String {
        switch phase {
        case .waitingApproval: "Add rate limiter"
        case .unread: "Fix flaky test"
        case .failed: "Upgrade to Go 1.25"
        case .running: "Dark mode for settings"
        case .completed: "Rename the config keys"
        }
    }
}
#endif
