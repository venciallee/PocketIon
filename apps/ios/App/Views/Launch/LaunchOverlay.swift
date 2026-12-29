import AntigravityData
import SwiftUI
import UIKit

/// The launch picture over the first page: the same one the system has just shown (`LaunchScreen.storyboard`), so nobody
/// sees where one ends and the other begins. `LaunchMotion` says when it goes; it is in the tree only until then.
struct LaunchOverlay: View {
    @Environment(LaunchMotion.self) private var launch: LaunchMotion?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let page: LaunchPage
    let isDataReady: Bool

    var body: some View {
        if let launch, launch.isOverlayShown {
            LaunchPicture(
                launch: launch,
                show: launch.show,
                cover: launch.cover,
                flight: launch.flight,
                waitingIon: launch.waitingIon
            )
            .ignoresSafeArea()
            // Home takes the finger from go on.
            .allowsHitTesting(launch.isWaiting)
            .accessibilityIdentifier("launch-overlay")
            .accessibilityHidden(true)
            .transition(.identity)
            .onAppear {
                launch.start(
                    page: page,
                    startedInBackground: UIApplication.shared.applicationState == .background,
                    reduceMotion: reduceMotion,
                    isDataReady: isDataReady
                )
            }
        }
    }
}

extension LaunchMotion {
    /// The one of this process, for what runs or writes without a page.
    static var ofThisProcess: LaunchMotion?

    /// To be called by all that the system can start the app for without a window.
    static func appWorks() {
        guard UIApplication.shared.applicationState == .background else { return }
        ofThisProcess?.worksWithoutWindow()
    }
}

struct LaunchPicture: UIViewRepresentable {
    /// `LaunchIcon` and `LaunchWordmark` as the storyboard places them.
    static let markSize = 96 * 0.58125
    static let wordsSize = CGSize(width: 200, height: 80)
    static let wordsBottom = 5.0

    private static let ringBounds = AntigravityBrandRing()
        .path(in: CGRect(x: 0, y: 0, width: markSize, height: markSize))
        .boundingRect
    static let ringRadius = Double(ringBounds.width / 2)
    static let ringLine = Double(AntigravityBrandRing.style(size: markSize).lineWidth)

    let launch: LaunchMotion
    let show: LaunchShow
    let cover: LaunchMotion.Cover
    let flight: LaunchFlight?
    let waitingIon: LaunchWaitingIon?

    func makeUIView(context: Context) -> LaunchPictureView {
        LaunchPictureView(launch: launch)
    }

    func updateUIView(_ view: LaunchPictureView, context: Context) {
        view.update(show: show, cover: cover, flight: flight, waitingIon: waitingIon)
    }
}

/// Draws the launch with Core Animation alone. The main thread is busiest just before and after go, and nothing here
/// waits for it: every movement is handed over in one piece, on the clock of `LaunchMotion`.
///
/// From below: a hole in the launch color, the launch color itself, the words, the ring, the ions, the prompt.
final class LaunchPictureView: UIView {
    private typealias Spec = PocketIonSpec.Motion.Launch
    private static let frameLength = 1.0 / 60
    /// The ring goes on turning for so long should the main thread not get to go in time.
    private static let waitingLength = Spec.latest + 1
    /// Core Animation reads a gradient from a table whose last place comes just before 1. With the launch color only at
    /// 1, everything outside the ring would let Home through a little.
    private static let holeOpaque = 0.99

    private let launch: LaunchMotion
    private let hole = CAGradientLayer()
    private let cover = CALayer()
    private let words = CALayer()
    private let ring = CAGradientLayer()
    private let arc = CAShapeLayer()
    private let ions = (0..<Spec.ionMost).map { _ in CALayer() }
    private let prompt = CAShapeLayer()
    private var statusBar: UIWindow?

    private var isColored = false
    private var isDrawn = false
    private var isTurning = false
    private var isOpening = false
    private var isFading = false
    private var show: LaunchShow = .nothing
    /// How much later than usual the computer's ion grows.
    private var late = 0.0

    init(launch: LaunchMotion) {
        self.launch = launch
        super.init(frame: .zero)
        backgroundColor = .clear
        accessibilityElementsHidden = true
        hole.isHidden = true
        ring.mask = arc
        for layer in [hole, cover, words, ring] + ions + [prompt] { self.layer.addSublayer(layer) }
        registerForTraitChanges([UITraitUserInterfaceStyle.self]) { (view: LaunchPictureView, _: UITraitCollection) in
            view.holdStatusBar()
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    private var middle: CGPoint { CGPoint(x: bounds.midX, y: bounds.midY) }

    // MARK: The still picture

    override func didMoveToWindow() {
        super.didMoveToWindow()
        guard window != nil else {
            letStatusBarGo()
            return
        }
        guard !isColored else { return }
        isColored = true
        colorize()
        holdStatusBar()
        // This frame is the system's own picture. The ring starts from it, however long it takes to draw.
        LaunchFrame.next { [weak self] in
            guard let self else { return }
            isDrawn = true
            let framesPerSecond = window?.windowScene?.screen.maximumFramesPerSecond ?? 60
            launch.firstPicture(frameLength: 1 / Double(framesPerSecond))
            startTurning()
        }
    }

    private static let waitingRingBox = ceil(LaunchPicture.markSize + LaunchPicture.ringLine * 4)

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 0, !isOpening else { return }
        withoutAnimation {
            for layer in [hole, cover] { layer.frame = bounds }
            let box = Self.waitingRingBox
            ring.transform = CATransform3DIdentity
            ring.bounds = CGRect(x: 0, y: 0, width: box, height: box)
            ring.position = middle
            arc.frame = ring.bounds
            let size = LaunchPicture.wordsSize
            let safeBottom = window?.safeAreaInsets.bottom ?? safeAreaInsets.bottom
            words.frame = CGRect(
                x: (bounds.width - size.width) / 2,
                y: bounds.height - safeBottom - LaunchPicture.wordsBottom - size.height,
                width: size.width,
                height: size.height
            )
            let markBounds = CGRect(x: 0, y: 0, width: LaunchPicture.markSize, height: LaunchPicture.markSize)
            prompt.bounds = markBounds
            prompt.position = middle
            prompt.path = AntigravityBrandPrompt().path(in: markBounds).cgPath
            let still = still
            arc.path = waitingPath(center: CGPoint(x: box / 2, y: box / 2))
            arc.lineWidth = still.line(0)
            (ring.startPoint, ring.endPoint) = still.axis(0, size: ring.bounds.size)
        }
        if isTurning { turn() }
    }

    private func waitingPath(center: CGPoint) -> CGPath {
        let path = CGMutablePath()
        path.addRelativeArc(
            center: center,
            radius: LaunchPicture.ringRadius,
            startAngle: LaunchPlan.ringStart * .pi / 180,
            delta: LaunchPlan.ringSweep * .pi / 180
        )
        return path
    }

    private var still: LaunchRing {
        LaunchRing(
            startRadius: LaunchPicture.ringRadius,
            startLine: LaunchPicture.ringLine,
            reach: 0,
            go: nil,
            startsAfter: Spec.ringAfter
        )
    }

    /// The phone's appearance, like the system's picture. The app's own is chosen in Settings and may be the other one.
    private var phone: UITraitCollection { window?.windowScene?.screen.traitCollection ?? traitCollection }

    private func colorize() {
        let phone = phone
        let isDark = phone.userInterfaceStyle == .dark
        let scale = window?.windowScene?.screen.scale ?? traitCollection.displayScale
        let color = (UIColor(named: "LaunchBackground") ?? .systemBackground).resolvedColor(with: phone)
        let stops = isDark ? AntigravityBrandMark.ringStopsDark : AntigravityBrandMark.ringStopsLight
        withoutAnimation {
            cover.backgroundColor = color.cgColor
            hole.type = .radial
            hole.startPoint = CGPoint(x: 0.5, y: 0.5)
            let clear = color.withAlphaComponent(0).cgColor
            hole.colors = [clear, clear, color.cgColor, color.cgColor]
            words.contents = UIImage(named: "LaunchWordmark", in: nil, compatibleWith: phone)?.cgImage
            words.contentsGravity = .resizeAspect
            ring.type = .axial
            ring.colors = stops.map { UIColor($0.color).cgColor }
            ring.locations = stops.map { NSNumber(value: Double($0.location)) }
            arc.fillColor = nil
            arc.strokeColor = UIColor.black.cgColor
            arc.lineCap = .round
            prompt.fillColor = nil
            prompt.strokeColor = UIColor(AntigravityBrandPrompt.tint(isDark: isDark)).cgColor
            prompt.lineWidth = LaunchPicture.ringLine
            prompt.lineCap = .round
            prompt.lineJoin = .round
            for layer in [hole, cover, words, ring, arc, prompt] { layer.contentsScale = scale }
            for ion in ions {
                ion.bounds = CGRect(x: 0, y: 0, width: Spec.ion, height: Spec.ion)
                ion.cornerRadius = Spec.ion / 2
                ion.opacity = 0
            }
        }
    }

    /// Clock, signal and battery follow the app's appearance from its first picture on, but the launch color, which is
    /// the phone's, still lies under them. Until the ring has passed them they stay as they were.
    private func holdStatusBar() {
        guard statusBar == nil, !isOpening, !isFading, let scene = window?.windowScene,
              phone.userInterfaceStyle != traitCollection.userInterfaceStyle else { return }
        let bar = UIWindow(windowScene: scene)
        bar.windowLevel = .normal + 1
        bar.backgroundColor = .clear
        bar.isUserInteractionEnabled = false
        bar.accessibilityElementsHidden = true
        bar.rootViewController = LaunchStatusBarController(
            style: phone.userInterfaceStyle == .dark ? .lightContent : .darkContent
        )
        bar.isHidden = false
        statusBar = bar
    }

    private func letStatusBarGo() {
        statusBar?.isHidden = true
        statusBar = nil
    }

    /// `time` is on the clock of the launch.
    private func letStatusBarGo(at time: Double) {
        guard statusBar != nil else { return }
        LaunchMotion.sleep(max(0, time - launch.time)) { [weak self] in self?.letStatusBarGo() }
    }

    // MARK: What `LaunchMotion` says

    func update(show: LaunchShow, cover: LaunchMotion.Cover, flight: LaunchFlight?, waitingIon: LaunchWaitingIon?) {
        self.show = show
        if let flight {
            if isOpening { colorIons(of: flight) } else { open(flight) }
        } else if !isOpening {
            showComputer(waitingIon)
        }
        startTurning()
        if case .fading(let since) = cover, !isFading { fade(since: since) }
    }

    /// The computer's ion before go.
    private func showComputer(_ ion: LaunchWaitingIon?) {
        withoutAnimation {
            ions[0].isHidden = ion == nil
            if let ion { ions[0].backgroundColor = color(ion.tint) }
        }
        guard let ion, ion.late != late else { return }
        late = ion.late
        if isTurning { play(from: 0, to: Self.waitingLength) { growComputer(still, $0) } }
    }

    private func growComputer(_ ring: LaunchRing, _ move: Move) {
        let late = late
        move(ions[0], "transform.scale") { ring.ionScale(0, $0, landsAt: nil, late: late) }
    }

    private func colorIons(of flight: LaunchFlight) {
        withoutAnimation {
            for ion in flight.ions { ions[ion.number].backgroundColor = color(ion.tint) }
        }
    }

    /// Reduce Motion and every other page than Home and Welcome keep the still picture.
    private func startTurning() {
        guard isDrawn, !isTurning, !isOpening, show == .open else { return }
        isTurning = true
        turn()
    }

    /// The ring turns and its mark is pressed until it goes, the computer's ion in its gap.
    /// Uses GPU layer transform (`rotation.z` + `scale`) on a compact bounding box instead of re-rasterizing
    /// a full-screen `CAShapeLayer` mask path every frame.
    private func turn() {
        let still = still
        let middle = middle
        play(from: 0, to: Self.waitingLength) { move in
            move(ring, "transform.rotation.z") { still.turn($0) * .pi / 180 }
            move(ring, "transform.scale") { LaunchPlan.press($0, startsAfter: still.startsAfter) }
            move(ions[0], "position") { time in
                let ion = still.waitingIon(time)
                return CGPoint(x: middle.x + ion.x, y: middle.y + ion.y)
            }
            growComputer(still, move)
            move(prompt, "transform.scale") { still.promptScale($0) }
            withoutAnimation { ions[0].opacity = 1 }
        }
    }

    /// The ring comes off and opens the page.
    private func open(_ flight: LaunchFlight) {
        isOpening = true
        let go = flight.go
        let middle = middle
        let size = bounds.size
        // The app's own appearance reaches the window only after the first picture.
        let clear = LaunchPlan.holeClear(sameAppearance: phone.userInterfaceStyle == traitCollection.userInterfaceStyle)
        withoutAnimation {
            ring.removeAnimation(forKey: "transform.rotation.z")
            ring.removeAnimation(forKey: "transform.scale")
            ring.transform = CATransform3DIdentity
            ring.frame = bounds
            arc.frame = ring.bounds
            hole.locations = [0, NSNumber(value: clear), NSNumber(value: Self.holeOpaque), 1]
            hole.isHidden = false
            for (number, layer) in ions.enumerated() {
                layer.isHidden = !flight.ions.contains { $0.number == number }
                layer.opacity = 1
            }
        }
        colorIons(of: flight)
        play(from: go, to: go + Spec.widen) { move in
            drawRing(flight.ring, move)
            move(hole, "endPoint") { time in
                let radius = flight.ring.radius(time)
                return CGPoint(x: 0.5 + radius / size.width, y: 0.5 + radius / size.height)
            }
            move(cover, "opacity") { LaunchPlan.colour($0 - go) }
            move(words, "opacity") { LaunchPlan.words($0 - go) }
            move(prompt, "opacity") { LaunchPlan.prompt($0 - go) }
            move(prompt, "transform.scale") { flight.ring.promptScale($0) }
            for ion in flight.ions {
                let layer = ions[ion.number]
                move(layer, "position") { time in
                    let place = flight.ring.ion(ion.number, time, x: ion.x, y: ion.y, landsAt: ion.landsAt)
                    return CGPoint(x: middle.x + place.x, y: middle.y + place.y)
                }
                move(layer, "transform.scale") {
                    flight.ring.ionScale(ion.number, $0, landsAt: ion.landsAt, late: ion.late)
                }
            }
        }
        // Clock and battery stand about a quarter of the width from the edges.
        let barHeight = window?.safeAreaInsets.top ?? 0
        if let passed = flight.ring.landsAt(x: size.width / 4, y: barHeight / 2 - middle.y) { letStatusBarGo(at: passed) }
    }

    private func fade(since: Double) {
        isFading = true
        play(from: since, to: since + Spec.fade) { move in
            move(layer, "opacity") { LaunchPlan.fade($0 - since) }
        }
        letStatusBarGo(at: since + Spec.fade / 2)
    }

    // MARK: Drawing

    private typealias Move = (CALayer, String, (Double) -> Any) -> Void

    /// The open arc and its gradient. No layer turns: the ring is drawn anew for every frame.
    private func drawRing(_ ring: LaunchRing, _ move: Move) {
        move(arc, "path") { self.path(ring, $0) }
        move(arc, "lineWidth") { ring.line($0) }
        let size = bounds.size
        move(self.ring, "startPoint") { ring.axis($0, size: size).start }
        move(self.ring, "endPoint") { ring.axis($0, size: size).end }
    }

    private func path(_ ring: LaunchRing, _ time: Double) -> CGPath {
        let start = ring.turn(time) + LaunchPlan.ringStart
        let path = CGMutablePath()
        path.addRelativeArc(
            center: middle,
            radius: ring.radius(time),
            startAngle: start * .pi / 180,
            delta: LaunchPlan.ringSweep * .pi / 180
        )
        return path
    }

    /// Hands over movements with one value per frame, all in one piece. `from` and `to` are on the clock of the launch.
    private func play(from: Double, to: Double, _ moves: (Move) -> Void) {
        guard let startedAt = launch.startedAt else { return }
        let count = Int(((to - from) / Self.frameLength).rounded())
        let times = (0...count).map { from + (to - from) * Double($0) / Double(count) }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        moves { layer, keyPath, value in
            let animation = CAKeyframeAnimation(keyPath: keyPath)
            animation.values = times.map(value)
            animation.calculationMode = .linear
            animation.duration = to - from
            animation.beginTime = layer.convertTime(startedAt + from, from: nil)
            animation.fillMode = .both
            animation.isRemovedOnCompletion = false
            // One key per property: what the ring does at go takes the place of its waiting.
            layer.add(animation, forKey: keyPath)
        }
        CATransaction.commit()
    }

    private func withoutAnimation(_ change: () -> Void) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        change()
        CATransaction.commit()
    }

    private func color(_ tint: LaunchTint) -> CGColor {
        switch tint {
        case .own(let red, let green, let blue, let opacity):
            CGColor(srgbRed: red, green: green, blue: blue, alpha: opacity)
        case .ring:
            UIColor(AntigravityTheme.brandRingStroke).resolvedColor(with: phone).cgColor
        }
    }
}

/// The system asks the window on top how the status bar looks. Nothing else of this one can be seen or touched.
private final class LaunchStatusBarController: UIViewController {
    private let style: UIStatusBarStyle

    init(style: UIStatusBarStyle) {
        self.style = style
        super.init(nibName: nil, bundle: nil)
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override var preferredStatusBarStyle: UIStatusBarStyle { style }
}
