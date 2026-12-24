#if canImport(UIKit) && os(iOS)
import AntigravityData
import SwiftUI
import UIKit

/// The dot, the halo and the ring of a computer. It is one dot for every state: it fades from one colour to the
/// next, turns into the ring and comes back out of it. Core Animation runs all of it, so no view is updated for a frame.
struct PocketIonHostMark: View {
    let shown: HostStatusShown
    let slot: PocketIonAccentSlot
    @State private var savesPower = ProcessInfo.processInfo.isLowPowerModeEnabled

    var body: some View {
        HostMarkLayers(shown: shown, tint: slot.swatchColor, savesPower: savesPower)
            .frame(width: PocketIonSpec.Computer.mark, height: PocketIonSpec.Computer.mark)
            .onReceive(
                NotificationCenter.default.publisher(for: .NSProcessInfoPowerStateDidChange).receive(on: DispatchQueue.main)
            ) { _ in
                savesPower = ProcessInfo.processInfo.isLowPowerModeEnabled
            }
            .accessibilityHidden(true)
    }
}

private struct HostMarkLayers: UIViewRepresentable {
    let shown: HostStatusShown
    let tint: Color
    let savesPower: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase

    func makeUIView(context: Context) -> HostMarkView { HostMarkView() }

    func updateUIView(_ view: HostMarkView, context: Context) {
        let style = UITraitCollection(userInterfaceStyle: colorScheme == .dark ? .dark : .light)
        func color(_ color: Color) -> CGColor { UIColor(color).resolvedColor(with: style).cgColor }
        view.show(HostMarkView.Look(
            mark: HostMarkView.Mark(shown.state),
            isLost: shown.state == .offline,
            tint: color(tint),
            ringTrack: color(AntigravityTheme.brandRingTrack),
            ringArc: color(AntigravityTheme.brandRingStroke),
            isDark: colorScheme == .dark,
            moves: !reduceMotion,
            allowsHalo: !reduceMotion && !savesPower && scenePhase != .background
        ))
    }
}

/// Every change starts from where the last one is, so nothing jumps when a computer changes its mind.
final class HostMarkView: UIView {
    /// A dot is how the computer is, a halo is connected and catching up, a ring is trying.
    enum Mark {
        case dot, halo, ring

        init(_ state: HostShown) {
            switch state {
            case .trying: self = .ring
            case .catchingUp, .syncing: self = .halo
            case .online, .delayed, .offline: self = .dot
            }
        }
    }

    struct Look: Equatable {
        var mark: Mark
        /// The computer can't be reached. Only a connection that was made closes the ring.
        var isLost: Bool
        var tint: CGColor
        var ringTrack: CGColor
        var ringArc: CGColor
        var isDark: Bool
        var moves: Bool
        var allowsHalo: Bool
    }

    private typealias Motion = PocketIonSpec.Motion.Computer
    private static let breath = Motion.haloIn + Motion.haloOut
    private static let dotOfRing = PocketIonSpec.Computer.dot / PocketIonSpec.Computer.mark

    let halo = CAGradientLayer()
    let ring = CALayer()
    let dot = CALayer()
    private let track = CAShapeLayer()
    private let arc = CAShapeLayer()
    private var look: Look?
    private var haloStart: CFTimeInterval?
    private var closings = 0

    init() {
        let size = PocketIonSpec.Computer.mark
        super.init(frame: CGRect(x: 0, y: 0, width: size, height: size))
        isUserInteractionEnabled = false
        let center = CGPoint(x: size / 2, y: size / 2)

        halo.type = .radial
        halo.startPoint = CGPoint(x: 0.5, y: 0.5)
        halo.endPoint = CGPoint(x: 1, y: 1)
        halo.locations = [Motion.haloInner, Motion.haloMiddle, 1].map { NSNumber(value: Double($0)) }
        halo.opacity = 0

        for part in [track, arc] {
            part.fillColor = nil
            part.lineWidth = Motion.ringLine
            part.lineCap = .round
            part.path = UIBezierPath(
                arcCenter: center, radius: (size - Motion.ringLine) / 2, startAngle: -.pi / 2, endAngle: .pi * 1.5, clockwise: true
            ).cgPath
            part.frame = bounds
            ring.addSublayer(part)
        }
        arc.strokeEnd = Motion.ringArc
        ring.opacity = 0
        dot.cornerRadius = PocketIonSpec.Computer.dot / 2

        for (part, width) in [(halo, Motion.halo), (ring, size), (dot, PocketIonSpec.Computer.dot)] as [(CALayer, CGFloat)] {
            part.bounds = CGRect(x: 0, y: 0, width: width, height: width)
            part.position = center
            layer.addSublayer(part)
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    func show(_ next: Look) {
        guard next != look else { return }
        let before = look
        look = next
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        paint(next, before: before)
        if let before, before.moves == next.moves {
            if before.mark != .ring, next.mark == .ring { openRing(next) }
            if before.mark == .ring, next.mark != .ring { closeRing(next) }
        } else {
            settle(next)
        }
        updateHalo()
        CATransaction.commit()
    }

    /// Layers lose what moves when the view leaves the window, also when a page covers it.
    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard let look else { return }
        haloStart = nil
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        settle(look)
        updateHalo()
        CATransaction.commit()
    }

    // MARK: Colour

    private func paint(_ next: Look, before: Look?) {
        track.strokeColor = next.ringTrack
        // Nobody sees the dot while the ring turns: it keeps its colour on the way out and has the new one when it comes back.
        guard next.mark != .ring || before == nil else { return }
        let isFading = before.map { $0.mark != .ring && $0.isDark == next.isDark } ?? false
        let time = next.moves ? Motion.colour : PocketIonSpec.Motion.Base.fade
        change(dot, "backgroundColor", to: next.tint, in: isFading ? time : 0)
        halo.colors = [Motion.haloInnerLight, Motion.haloMiddleLight, 0].compactMap { next.tint.copy(alpha: $0) }
    }

    // MARK: Ring

    /// Without anything on the way: the first time, and after the view was away.
    private func settle(_ look: Look) {
        let isRing = look.mark == .ring
        for part in [dot, ring, arc] as [CALayer] { part.removeAllAnimations() }
        dot.opacity = isRing ? 0 : 1
        dot.setValue(1, forKeyPath: "transform.scale")
        ring.opacity = isRing ? 1 : 0
        ring.setValue(isRing ? 1 : Self.dotOfRing, forKeyPath: "transform.scale")
        arc.strokeEnd = Motion.ringArc
        arc.strokeColor = look.ringArc
        if isRing { keepTrying(look) }
    }

    private func openRing(_ look: Look) {
        let time = look.moves ? Motion.dotToRing : PocketIonSpec.Motion.Base.fade
        change(dot, "opacity", to: 0, in: time)
        change(ring, "opacity", to: 1, in: time)
        change(dot, "transform.scale", to: look.moves ? Motion.dotAway : 1, in: look.moves ? time : 0)
        change(ring, "transform.scale", to: 1, in: look.moves ? time : 0)
        change(arc, "strokeEnd", to: Motion.ringArc, in: look.moves ? time : 0)
        change(arc, "strokeColor", to: look.ringArc, in: look.moves ? time : 0)
        keepTrying(look)
    }

    private func closeRing(_ look: Look) {
        closings += 1
        let closing = closings
        // On its own, so that this doesn't wait for a halo that starts at the same time.
        CATransaction.begin()
        defer { CATransaction.commit() }
        CATransaction.setDisableActions(true)
        CATransaction.setCompletionBlock { [weak self] in
            MainActor.assumeIsolated {
                guard let self, self.closings == closing, self.look?.mark != .ring else { return }
                self.arc.removeAllAnimations()
            }
        }
        guard look.moves else {
            change(dot, "opacity", to: 1, in: PocketIonSpec.Motion.Base.fade)
            change(ring, "opacity", to: 0, in: PocketIonSpec.Motion.Base.fade)
            return
        }
        var wait = 0.0
        if !look.isLost {
            wait = Motion.ringGrow
            change(arc, "strokeEnd", to: 1, in: wait, curve: .linear)
            change(arc, "strokeColor", to: look.tint, in: wait, curve: .linear)
        }
        let isDotGone = (dot.presentation() ?? dot).opacity == 0
        change(ring, "opacity", to: 0, in: Motion.ringShrink, after: wait)
        change(ring, "transform.scale", to: Self.dotOfRing, in: Motion.ringShrink, after: wait)
        change(dot, "opacity", to: 1, in: Motion.ringShrink, after: wait)
        change(dot, "transform.scale", from: isDotGone ? Motion.dotBack : nil, to: 1, in: Motion.ringShrink, after: wait)
    }

    /// Without motion nothing turns, so a slow pulse says that it is still trying.
    private func keepTrying(_ look: Look) {
        guard arc.animation(forKey: "trying") == nil else { return }
        let trying: CABasicAnimation
        if look.moves {
            trying = CABasicAnimation(keyPath: "transform.rotation.z")
            trying.toValue = Double.pi * 2
            trying.duration = Motion.ringRound
        } else {
            trying = CABasicAnimation(keyPath: "opacity")
            trying.toValue = PocketIonMotionSpec.stepSegmentPulseMinOpacity
            trying.duration = Motion.haloIn
            trying.autoreverses = true
            trying.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        }
        trying.repeatCount = .infinity
        trying.isRemovedOnCompletion = false
        arc.add(trying, forKey: "trying")
    }

    // MARK: Halo

    private func updateHalo() {
        guard let look, window != nil else { return }
        let isWanted = look.mark == .halo && look.allowsHalo
        if isWanted, haloStart == nil {
            let now = halo.convertTime(CACurrentMediaTime(), from: nil)
            haloStart = now
            breathe(Motion.haloMost, since: now)
        } else if !isWanted, let start = haloStart {
            haloStart = nil
            let isFinishing = look.mark == .dot && !look.isLost && look.allowsHalo
            if isFinishing, halo.convertTime(CACurrentMediaTime(), from: nil) - start < Double(Motion.haloLeast) * Self.breath {
                breathe(Motion.haloLeast, since: start)
            } else {
                closeHalo(from: halo.presentation() ?? halo)
            }
        }
    }

    /// The whole life of the halo at once, so that the system runs it without this view.
    private func breathe(_ times: Int, since start: CFTimeInterval) {
        let breathing = CAAnimationGroup()
        breathing.animations = [
            Self.part("transform.scale", from: Motion.haloScale, to: 1, in: Motion.haloIn),
            Self.part("opacity", from: Motion.haloLow, to: Motion.haloHigh, in: Motion.haloIn),
        ]
        breathing.beginTime = start
        breathing.duration = Motion.haloIn
        breathing.autoreverses = true
        breathing.repeatCount = Float(times)
        breathing.timingFunction = CAMediaTimingFunction(name: .easeInEaseOut)
        breathing.preferredFrameRateRange = CAFrameRateRange(minimum: 10, maximum: 30, preferred: 30)
        halo.add(breathing, forKey: "breath")
        closeHalo(scale: Motion.haloScale, opacity: Motion.haloLow, at: start + Double(times) * Self.breath)
    }

    private func closeHalo(from layer: CALayer) {
        let scale = layer.value(forKeyPath: "transform.scale") as? CGFloat ?? 1
        let opacity = CGFloat(layer.opacity)
        halo.removeAllAnimations()
        closeHalo(scale: scale, opacity: opacity, at: halo.convertTime(CACurrentMediaTime(), from: nil))
    }

    private func closeHalo(scale: CGFloat, opacity: CGFloat, at time: CFTimeInterval) {
        let closing = CAAnimationGroup()
        closing.animations = [
            Self.part("transform.scale", from: scale, to: Motion.haloAway, in: Motion.haloClose),
            Self.part("opacity", from: opacity, to: 0, in: Motion.haloClose),
        ]
        closing.beginTime = time
        closing.duration = Motion.haloClose
        closing.timingFunction = CAMediaTimingFunction(name: .easeOut)
        halo.add(closing, forKey: "close")
    }

    private static func part(_ key: String, from start: CGFloat, to end: CGFloat, in time: Double) -> CABasicAnimation {
        let part = CABasicAnimation(keyPath: key)
        part.fromValue = start
        part.toValue = end
        part.duration = time
        return part
    }

    // MARK: One change

    private func change(
        _ layer: CALayer, _ key: String, from start: Any? = nil, to end: Any, in time: Double, after wait: Double = 0,
        curve: CAMediaTimingFunctionName = .easeOut
    ) {
        let isMoving = layer.animation(forKey: key) != nil
        let now = (isMoving ? layer.presentation() : nil)?.value(forKeyPath: key) ?? layer.value(forKeyPath: key)
        layer.removeAnimation(forKey: key)
        layer.setValue(end, forKeyPath: key)
        guard time > 0 else { return }
        let change = CABasicAnimation(keyPath: key)
        change.fromValue = start ?? now
        change.toValue = end
        change.beginTime = layer.convertTime(CACurrentMediaTime(), from: nil) + wait
        change.duration = time
        change.fillMode = .backwards
        change.timingFunction = CAMediaTimingFunction(name: curve)
        layer.add(change, forKey: key)
    }
}
#endif
