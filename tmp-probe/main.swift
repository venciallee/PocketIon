import SwiftUI
import UIKit

struct Pill: TextAttribute { let group: Int; let isSpace: Bool; let kern: CGFloat }
struct EdgeRoom: TextAttribute { let width: CGFloat }

nonisolated(unsafe) var drawn: [String] = []
nonisolated(unsafe) var sizing: [String] = []
func f(_ v: CGFloat) -> String { String(format: "%.1f", v) }

struct Renderer: TextRenderer {
    var leading: CGFloat, trailing: CGFloat
    var shrinks = false
    var startsOnMargin = true
    var isNew = false
    var displayPadding: EdgeInsets { EdgeInsets(top: 4, leading: leading, bottom: 4, trailing: trailing) }

    func sizeThatFits(proposal: ProposedViewSize, text: TextProxy) -> CGSize {
        let plain = text.sizeThatFits(proposal)
        guard shrinks, let width = proposal.width, width.isFinite else {
            sizing.append("\(proposal.width.map(f) ?? "nil")->\(f(plain.width))x\(f(plain.height))")
            return plain
        }
        let less = text.sizeThatFits(ProposedViewSize(width: max(0, width - leading - trailing), height: proposal.height))
        sizing.append("\(f(width))->\(f(plain.width))x\(f(plain.height)) less \(f(less.width))x\(f(less.height))")
        return less
    }

    func chip(_ run: Text.Layout.Run?) -> Int? { run?[Pill.self]?.group }

    func draw(layout: Text.Layout, in ctx: inout GraphicsContext) {
        let room = layout.map(\.typographicBounds.rect.maxX).max() ?? 0
        drawn = ["clip \(f(ctx.clipBoundingRect.minX))...\(f(ctx.clipBoundingRect.maxX)) h\(f(ctx.clipBoundingRect.height)) lines"
            + layout.map { " \(f($0.typographicBounds.rect.minX))...\(f($0.typographicBounds.rect.maxX))" }.joined()]
        for (index, line) in layout.enumerated() {
            var target = ctx
            let starts = chip(line.first) != nil
            let goesOn = index + 1 < layout.count && chip(line.last) != nil && chip(line.last) == chip(layout[index + 1].first)
            let rect = line.typographicBounds.rect
            if isNew {
                let shift: CGFloat = starts ? (startsOnMargin ? 4 : max(0, 4 - rect.minX)) : 0
                let spare = line.last?[EdgeRoom.self]?.width ?? 0
                let right = rect.maxX - spare + shift + (goesOn ? 4 : 0)
                if right > room, room / right > 0.95 { target.scaleBy(x: room / right, y: 1) }
                target.translateBy(x: shift, y: 0)
            } else if startsOnMargin {
                let shift: CGFloat = starts ? 4 : 0
                let over = shift + (goesOn ? 4 : 0)
                if over > 0, layout.count > 1 {
                    let fit = room / (rect.maxX + over)
                    if fit < 1, fit > 0.95 { target.scaleBy(x: fit, y: 1) }
                }
                target.translateBy(x: shift, y: 0)
            }
            fills(line, &target)
            target.draw(line)
        }
    }

    func fills(_ line: Text.Layout.Line, _ ctx: inout GraphicsContext) {
        var group: Int?, covered = CGRect.null, kern: CGFloat = 0
        func flush() {
            defer { covered = .null }
            guard !covered.isNull else { return }
            let right = kern > 0 ? covered.maxX - (kern - 4) : covered.maxX + 4
            ctx.fill(Path(CGRect(x: covered.minX - 4, y: covered.minY - 2.5, width: right - covered.minX + 4, height: covered.height + 5)), with: .color(Color(red: 1, green: 0, blue: 0)))
        }
        for run in line {
            guard let a = run[Pill.self] else { flush(); group = nil; continue }
            if a.group != group { flush(); group = a.group; kern = 0 }
            guard !a.isSpace else { continue }
            covered = covered.union(run.typographicBounds.rect)
            kern = a.kern
        }
        flush()
    }
}

/// Offers the text less width than there is.
struct LessRoom: Layout {
    let less: CGFloat
    func offer(_ p: ProposedViewSize) -> ProposedViewSize { ProposedViewSize(width: p.width.map { max(0, $0 - less) }, height: p.height) }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let size = subviews[0].sizeThatFits(offer(proposal))
        return CGSize(width: min(size.width, proposal.width ?? .infinity), height: size.height)
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews[0].place(at: bounds.origin, proposal: offer(proposal))
    }
}

let look = 17.0
func piece(_ s: String, code: Bool, kern: CGFloat) -> AttributedString {
    var a = AttributedString(s)
    a.font = code ? .system(size: look * 0.86, design: .monospaced) : .system(size: look)
    a.foregroundColor = Color(red: 0, green: 0, blue: 1)
    if kern > 0, !a.characters.isEmpty {
        let last = a.characters.index(before: a.characters.endIndex)
        a[last..<a.endIndex].kern = kern
    }
    return a
}

/// `code` between backticks, as in Markdown.
func build(_ source: String, edgeRoom: Bool) -> Text {
    var fragments: [Text] = []
    let parts = source.components(separatedBy: "`")
    let startsWithChip = parts.count > 1 && parts[0].isEmpty
    let lastPart = parts.lastIndex { !$0.isEmpty }
    for (i, part) in parts.enumerated() where !part.isEmpty {
        let isCode = i % 2 == 1
        let extra: CGFloat = edgeRoom && startsWithChip && i == lastPart ? 4 : 0
        if isCode {
            let next = i + 1 < parts.count ? parts[i + 1].first : nil
            let kern: CGFloat = 4 + (next.map { $0.isWhitespace || $0.isPunctuation ? 0 : 3 } ?? 0) + extra
            var word = "", space = false
            func add(_ s: String, _ isSpace: Bool, _ kern: CGFloat) {
                guard !s.isEmpty else { return }
                let t = Text(piece(s, code: true, kern: kern)).customAttribute(Pill(group: i, isSpace: isSpace, kern: kern))
                fragments.append(kern > 0 && extra > 0 ? t.customAttribute(EdgeRoom(width: extra)) : t)
            }
            for c in part.dropLast() {
                if c.isWhitespace != space { add(word, space, 0); word = ""; space = c.isWhitespace }
                word.append(c)
            }
            add(word, space, 0)
            add(String(part.suffix(1)), false, kern)
        } else {
            let before = i + 1 < parts.count ? 4 + (part.last!.isWhitespace || part.last!.isPunctuation ? 0 : 3) : 0 as CGFloat
            if extra > 0 {
                fragments.append(Text(piece(String(part.dropLast()), code: false, kern: 0)))
                fragments.append(Text(piece(String(part.suffix(1)), code: false, kern: extra)).customAttribute(EdgeRoom(width: extra)))
            } else {
                fragments.append(Text(piece(part, code: false, kern: before)))
            }
        }
    }
    return fragments.dropFirst().reduce(fragments[0]) { Text("\($0)\($1)") }
}

nonisolated(unsafe) var textFrame = CGRect.zero

struct Sample: View {
    let source: String, variant: String, width: CGFloat, alignment: TextAlignment
    @ViewBuilder var text: some View {
        let lead = alignment == .leading
        switch variant {
        case "plain": build(source, edgeRoom: false)
        case "cur": build(source, edgeRoom: false).textRenderer(Renderer(leading: 4, trailing: 10, startsOnMargin: lead))
        case "zero": build(source, edgeRoom: false).textRenderer(Renderer(leading: 0, trailing: 0, startsOnMargin: lead))
        case "shrink": build(source, edgeRoom: false).textRenderer(Renderer(leading: 4, trailing: 10, shrinks: true, startsOnMargin: lead))
        case "new": build(source, edgeRoom: true).textRenderer(Renderer(leading: 0, trailing: 0, startsOnMargin: lead, isNew: true))
        default: LessRoom(less: 14) { build(source, edgeRoom: false).textRenderer(Renderer(leading: 4, trailing: 10, startsOnMargin: lead)) }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            text
                .multilineTextAlignment(alignment)
                .lineSpacing(5)
                .fixedSize(horizontal: false, vertical: true)
                .background(GeometryReader { g in Color.clear.onAppear { textFrame = g.frame(in: .named("column")) } })
                .frame(maxWidth: .infinity, alignment: alignment == .leading ? .leading : alignment == .center ? .center : .trailing)
        }
        .frame(width: width)
        .coordinateSpace(name: "column")
        .padding(.leading, 60)
        .padding(.top, 20)
        .frame(width: 520, height: 420, alignment: .topLeading)
        .background(Color.white)
        .ignoresSafeArea()
    }
}

func extents(_ image: UIImage) -> (chip: String, ink: String, bottom: String) {
    let cg = image.cgImage!, w = cg.width, h = cg.height
    var px = [UInt8](repeating: 0, count: w * h * 4)
    let ctx = CGContext(data: &px, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    ctx.draw(cg, in: CGRect(x: 0, y: 0, width: w, height: h))
    var c = (w, -1), t = (w, -1), low = 0
    for y in 0..<h { for x in 0..<w {
        let o = (y * w + x) * 4, r = px[o], g = px[o + 1], b = px[o + 2]
        if r > 200, g < 110, b < 110 { c = (min(c.0, x), max(c.1, x)); low = max(low, y) }
        if b > 140, r < 140, g < 140 { t = (min(t.0, x), max(t.1, x)); low = max(low, y) }
    } }
    func at(_ e: (Int, Int)) -> String { e.1 < 0 ? "none" : "\(f(CGFloat(e.0) / image.scale - 60))...\(f(CGFloat(e.1 + 1) / image.scale - 60))" }
    return (at(c), at(t), f(CGFloat(low) / image.scale - 20))
}

@MainActor func runAll(_ window: UIWindow) {
    let samples: [(String, String)] = [
        ("long", "修复已经合入 `main`，把 `isReadInLinearTime` 放进 `MarkdownHtmlTagsTest.kt`，然后运行 `./gradlew :core:jvmTest` 看结果；另外 `chipPadding` 现在是 4 点，右边的 `trailingKern` 也算在字宽里，所以 `width` 要小一点。"),
        ("english", "The `viewportHistoryPageSize` test reads `AdaptiveNetworkSmartPreload` after a `leftover` request, and `measureTime` was off by `400` when `delay` came back late."),
        ("chiponly", "`swift test`"),
        ("onechar", "`a`"),
        ("chipfirst", "`main` has it"),
        ("breaks", "Run `xcodebuild -project Demo.xcodeproj -scheme Demo build-for-testing -derivedDataPath .build/DerivedData` now"),
        ("onelong", "`AVeryLongIdentifierWithoutAnySpaces.thatDoesNotFitOnOneLine.becauseItGoesOn.forever()` is long"),
        ("newline", "one\n`second line`\nthree"),
        ("plainwords", "修复已经合入主干，把线性时间的检查放进测试文件，然后运行全部测试看结果；另外灰底左右各留四点，右边的间距也算在字宽里，所以宽度要小一点。"),
    ]
    func show(_ name: String, _ source: String, _ variant: String, _ width: CGFloat, _ alignment: TextAlignment) {
        drawn = ["not drawn"]; sizing = []; textFrame = .zero
        let host = UIHostingController(rootView: Sample(source: source, variant: variant, width: width, alignment: alignment))
        host.view.frame = CGRect(x: 0, y: 0, width: 520, height: 420)
        host.safeAreaRegions = []
        window.addSubview(host.view)
        host.view.layoutIfNeeded()
        RunLoop.current.run(until: Date().addingTimeInterval(0.04))
        let format = UIGraphicsImageRendererFormat(); format.scale = 3; format.preferredRange = .standard
        let image = UIGraphicsImageRenderer(size: CGSize(width: 520, height: 420), format: format).image { _ in
            _ = host.view.drawHierarchy(in: CGRect(x: 0, y: 0, width: 520, height: 420), afterScreenUpdates: true)
        }
        let e = extents(image)
        print("PROBE \(name) \(variant) w\(Int(width)) \(alignment == .leading ? "" : alignment == .center ? "center " : "trailing ")| text \(f(textFrame.minX))...\(f(textFrame.maxX)) h\(f(textFrame.height)) | chip \(e.chip) ink \(e.ink) low \(e.bottom) | \(drawn.joined()) | size \(sizing.joined(separator: ", "))")
        host.view.removeFromSuperview()
    }
    for (name, source) in samples {
        for variant in ["plain", "cur", "zero", "shrink", "wrap", "new"] {
            for width in (name == "long" || name == "english" ? [345, 300, 180] : [345, 150]) as [CGFloat] {
                show(name, source, variant, width, .leading)
            }
        }
    }
    for variant in ["cur", "zero", "new"] {
        for alignment in [TextAlignment.center, .trailing] {
            show("chiponly", samples[2].1, variant, 150, alignment)
            show("chipfirst", samples[4].1, variant, 150, alignment)
            show("long", samples[0].1, variant, 180, alignment)
        }
    }
}

final class ProbeScene: UIResponder, UIWindowSceneDelegate {
    var window: UIWindow?
    func scene(_ scene: UIScene, willConnectTo session: UISceneSession, options: UIScene.ConnectionOptions) {
        let window = UIWindow(windowScene: scene as! UIWindowScene)
        window.rootViewController = UIViewController()
        window.makeKeyAndVisible()
        self.window = window
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
            print("PROBE os \(UIDevice.current.systemVersion)")
            runAll(window)
            print("PROBE done")
            exit(0)
        }
    }
}

final class ProbeApp: UIResponder, UIApplicationDelegate {
    func application(_ a: UIApplication, configurationForConnecting s: UISceneSession, options: UIScene.ConnectionOptions) -> UISceneConfiguration {
        let c = UISceneConfiguration(name: nil, sessionRole: s.role); c.delegateClass = ProbeScene.self; return c
    }
}

setvbuf(stdout, nil, _IOLBF, 0)
UIApplicationMain(CommandLine.argc, CommandLine.unsafeArgv, nil, NSStringFromClass(ProbeApp.self))
