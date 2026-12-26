import AntigravityData
import SwiftUI

/// The two controls of Home: which computer, and Hold to speak. One of them has its words out, the other is a circle, and
/// they swap widths. Neither sign moves.
struct WatchHomeControlRow: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOverEnabled
    @Environment(\.watchLanguage) private var language
    let store: WatchAppStore

    @State private var nameWidth: CGFloat = 0
    @State private var isTouchInMiddle = false

    private enum Size {
        static let widest: CGFloat = 148
        static var gap: CGFloat { WatchTypography.isCompactWatch ? WatchMetrics.pair : 6 }
        static let edge: CGFloat = 7
        static var wordsEnd: CGFloat { WatchTypography.isCompactWatch ? WatchMetrics.pair : 12 }
        static let computer: CGFloat = 17
        static let brokenLink: CGFloat = 14
        static let chevron: CGFloat = 11
        static let dot: CGFloat = 6
        static let dotRing: CGFloat = 1.6
    }

    private var link: WatchLinkState { store.homeLinkState }
    private var isNameOut: Bool { store.hostControlState.shape == .nameOut }
    private var total: CGFloat { WatchTypography.screenWidth - 2 * WatchMetrics.shapeEdge }
    private var pillWidth: CGFloat { min(Size.widest, total - WatchMetrics.control - WatchMetrics.sibling) }

    var body: some View {
        HStack(spacing: 0) {
            computerControl
            Spacer(minLength: WatchMetrics.sibling)
            voiceControl
        }
        .frame(width: total, height: WatchMetrics.control)
        .animation(WatchMotion.adaptive(WatchMotion.move, reduceMotion: reduceMotion), value: isNameOut)
        .watchTouch(
            onMove: { value in
                guard !store.hostControlState.isPointerDown else { return }
                isTouchInMiddle = value.startLocation.x > WatchMetrics.control
                    && value.startLocation.x < total - WatchMetrics.control
                store.setHomeControlPointerDown(true)
            },
            onLift: { _ in store.setHomeControlPointerDown(false) },
            onLoss: { store.setHomeControlPointerDown(false) }
        )
    }

    // MARK: - Which computer

    private var name: String {
        if let broken = link.shortWords(language) { return broken }
        return store.snapshot.isShowingAllHosts ? PocketIonWords.allComputers(language) : store.snapshot.activeDeviceName
    }

    /// Nothing to choose from without a second computer, and nothing can be chosen over a broken link. On the smallest
    /// Watches the name needs its room.
    private var showsChevron: Bool {
        store.snapshot.concreteDevices.count > 1 && link.isOk && !WatchTypography.isCompactWatch
    }

    private var computerWidth: CGFloat {
        guard isNameOut else { return WatchMetrics.control }
        let sign = link.isPhoneLevelBreak ? Size.brokenLink : Size.computer
        let end = showsChevron ? WatchMetrics.pair + Size.chevron + Size.edge : Size.wordsEnd
        return min(pillWidth, Size.edge + sign + Size.gap + nameWidth + end)
    }

    private var isOnline: Bool { link.isOk && (store.snapshot.isShowingAllHosts || store.snapshot.activeDeviceOnline) }

    private var spokenName: String {
        guard !link.isPhoneLevelBreak else { return PocketIonWords.targetComputer(name, language) }
        let state = isOnline ? PocketIonWords.online(language) : PocketIonWords.offline(language)
        return PocketIonWords.targetComputer("\(name), \(state)", language)
    }

    private var computerControl: some View {
        HStack(spacing: 0) {
            Button(action: tapComputer) {
                sign
                    .padding(.leading, Size.edge)
                    .frame(width: WatchMetrics.control, height: WatchMetrics.control, alignment: .leading)
                    .contentShape(Rectangle().inset(by: WatchPillMetrics.touchOutset))
            }
            .buttonStyle(.plain)
            .accessibilityLabel(spokenName)
            .accessibilityIdentifier("watch.home.devicesButton")

            if isNameOut {
                Button(action: tapComputer) {
                    words
                        // The sign's button is wider than the sign.
                        .padding(.leading, wordsStart - WatchMetrics.control)
                        .frame(maxWidth: .infinity, minHeight: WatchMetrics.control, alignment: .leading)
                        .contentShape(Rectangle().inset(by: WatchPillMetrics.touchOutset))
                }
                .buttonStyle(.plain)
                .transition(.opacity.animation(wordsAnimation(isComing: isNameOut)))
                .accessibilityLabel(name)
                .accessibilityHidden(voiceOverEnabled)
                .accessibilityIdentifier("watch.home.activeDeviceLabel")
                .onChange(of: name, initial: true) { _, name in store.recordHostNameShown(name) }
            }
        }
        .frame(width: computerWidth, height: WatchMetrics.control, alignment: .leading)
        .background(WatchGlassCapsuleBackground())
        .clipShape(Capsule())
        .background(alignment: .leading) {
            Text(name)
                .watchFont(.act, weight: .semibold)
                .fixedSize()
                .onGeometryChange(for: CGFloat.self, of: \.size.width) { nameWidth = $0.rounded(.up) }
                .hidden()
                .accessibilityHidden(true)
        }
    }

    private var wordsStart: CGFloat {
        Size.edge + (link.isPhoneLevelBreak ? Size.brokenLink : Size.computer) + Size.gap
    }

    private var words: some View {
        HStack(spacing: WatchMetrics.pair) {
            Text(name)
                .watchFont(.act, weight: .semibold)
                .foregroundStyle(WatchTheme.ink)
                .lineLimit(1)
                .watchShrinkingName()
                .contentTransition(.identity)
            if showsChevron {
                Image(systemName: "chevron.down")
                    .watchSign(9, weight: .bold)
                    .foregroundStyle(WatchTheme.soft)
                    .frame(width: Size.chevron)
            }
        }
        .padding(.trailing, showsChevron ? Size.edge : Size.wordsEnd)
    }

    @ViewBuilder
    private var sign: some View {
        if let broken = link.topChipSymbolName, link.isPhoneLevelBreak {
            Image(systemName: broken)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(WatchTheme.coral)
                .frame(width: Size.brokenLink, height: Size.brokenLink)
        } else {
            Image(systemName: store.snapshot.isShowingAllHosts ? WatchDeviceKind.allHosts.sfSymbolName : store.snapshot.activeDeviceKind.sfSymbolName)
                .watchSign(11.5)
                .symbolRenderingMode(.monochrome)
                .foregroundStyle(WatchTheme.ink)
                .frame(width: Size.computer, height: Size.computer)
                .overlay(alignment: .bottomTrailing) {
                    if !store.snapshot.isShowingAllHosts {
                        Circle()
                            .fill(isOnline ? WatchTheme.emerald : WatchTheme.coral)
                            .frame(width: Size.dot, height: Size.dot)
                            .background { Circle().fill(WatchTheme.backdropEdge).padding(-Size.dotRing) }
                            .offset(x: 2, y: 1)
                    }
                }
        }
    }

    private func tapComputer() {
        store.handleHomeLeftControlTap(isVoiceOverRunning: voiceOverEnabled, isInMiddleStrip: isTouchInMiddle)
        isTouchInMiddle = false
    }

    // MARK: - Hold to speak

    private var voiceControl: some View {
        let width = isNameOut ? WatchMetrics.control : pillWidth
        return WatchHoldToSpeakButton(
            store.newTaskTarget,
            accessibilityName: PocketIonWords.newTaskByVoice(language),
            accessibilityId: "watch.home.voiceButton",
            // A late tap on the name must not start a recording.
            ignoresTouch: { point in
                !voiceOverEnabled && point.x < width - WatchMetrics.control && store.shouldIgnoreHomeMiddleStripTouch()
            }
        ) {
            ZStack(alignment: .trailing) {
                if !isNameOut {
                    WatchPillWords(PocketIonWords.holdToSpeak(language), short: PocketIonWords.speak(language))
                        .foregroundStyle(WatchTheme.ink)
                        .padding(.leading, WatchPillMetrics.leading)
                        .padding(.trailing, WatchPillMetrics.trailing + WatchPillMetrics.sign + WatchMetrics.pair)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .transition(.opacity.animation(wordsAnimation(isComing: !isNameOut)))
                }
                Image(systemName: "mic")
                    .font(.system(size: WatchPillMetrics.glyph, weight: .semibold))
                    .foregroundStyle(WatchTheme.ink)
                    .frame(width: WatchPillMetrics.sign, height: WatchPillMetrics.sign)
                    .padding(.trailing, WatchPillMetrics.trailing)
            }
            .frame(width: width, height: WatchMetrics.control, alignment: .trailing)
            .background(WatchGlassCapsuleBackground())
            .clipShape(Capsule())
        }
    }

    /// The old words are gone before the new ones come.
    private func wordsAnimation(isComing: Bool) -> Animation {
        guard !reduceMotion else { return WatchMotion.fade }
        return isComing ? .easeOut(duration: 0.20).delay(0.15) : .easeOut(duration: 0.12)
    }
}
