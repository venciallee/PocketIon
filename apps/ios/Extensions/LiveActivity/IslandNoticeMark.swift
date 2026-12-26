import AntigravityData
import SwiftUI

/// `PocketIonLiveStatusMark` in the Dynamic Island, where something new can come in while it is on the screen.
///
/// When `notice` changes, the ring goes, is drawn again clockwise from its gap, and the dot in the gap lights up. So
/// nothing turns: the ring comes in pieces, each a little later than the one before, and at the end the whole ring lies
/// over them, so that the last picture is the mark itself. The prompt never moves.
struct IslandNoticeMark: View {
    private typealias Island = PocketIonSpec.Motion.Island

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.displayScale) private var displayScale

    let notice: Int
    let size: CGFloat
    /// The one colour of ring and prompt while the computer can't be reached.
    let grey: Color?
    let dotColor: Color?

    var body: some View {
        ZStack {
            if reduceMotion {
                IslandNoticePart(notice: notice, arrival: .linear(duration: PocketIonSpec.Motion.Base.fade)) {
                    ZStack {
                        ring
                        dot
                    }
                }
            } else {
                ForEach(0..<Island.pieces, id: \.self) { index in
                    IslandNoticePart(
                        notice: notice,
                        arrival: .linear(duration: Island.piece).delay(Island.leave + Double(index) * Island.step)
                    ) {
                        // One pixel thinner than the ring, or its soft edges would be harder with a piece below.
                        IslandRingPiece(index: index, thinner: 1 / displayScale)
                            .fill(grey ?? Self.pieceColors[index])
                    }
                }
                IslandNoticePart(notice: notice, arrival: .linear(duration: Island.wholeIn).delay(Island.whole)) {
                    ring
                }
                IslandNoticePart(
                    notice: notice,
                    arrival: .spring(
                        response: PocketIonSpec.Motion.Spring.dotResponse,
                        dampingFraction: PocketIonSpec.Motion.Spring.dotDamping
                    ).delay(Island.dot),
                    insertion: .scale(scale: Island.dotScale, anchor: Self.dotCenter).combined(with: .opacity)
                ) {
                    dot
                }
            }
            AntigravityBrandPrompt()
                .stroke(grey ?? AntigravityBrandPrompt.tint(isDark: true), style: AntigravityBrandRing.style(size: size))
        }
        .frame(width: size, height: size)
    }

    private var ring: some View {
        Rectangle()
            .fill(grey.map(AnyShapeStyle.init) ?? AnyShapeStyle(LinearGradient(
                stops: AntigravityBrandMark.ringStopsDark,
                startPoint: AntigravityBrandMark.ringStart,
                endPoint: AntigravityBrandMark.ringEnd
            )))
            .mask(AntigravityBrandRing().stroke(Color.black, style: AntigravityBrandRing.style(size: size)))
    }

    /// Always there, also without a colour: a dot that comes or goes with the next card must not wait for the ring.
    private var dot: some View {
        Circle()
            .fill(dotColor ?? .clear)
            .frame(width: size * Self.dotSize, height: size * Self.dotSize)
            .position(x: size * Self.dotCenter.x, y: size * Self.dotCenter.y)
    }

    // MARK: Shares of the mark's own box, which ends where the ring's line does

    private static let box = 2 * PocketIonSpec.Mark.radius + PocketIonSpec.Mark.line
    private static let dotSize = PocketIonSpec.Mark.dot / box
    private static let dotCenter = UnitPoint(
        x: 0.5 + (PocketIonSpec.Mark.dotX - PocketIonSpec.Mark.grid / 2) / box,
        y: 0.5 + (PocketIonSpec.Mark.dotY - PocketIonSpec.Mark.grid / 2) / box
    )

    /// The colour of the ring in the middle of each piece. Its gradient runs from the bottom left to the top right.
    private static let pieceColors: [Color] = (0..<Island.pieces).map { index in
        let degrees = PocketIonSpec.Mark.start
            + (CGFloat(index) + 0.5) * PocketIonSpec.Mark.sweep / CGFloat(Island.pieces)
        let angle = degrees * .pi / 180
        return color(at: 0.5 + (cos(angle) - sin(angle)) / (2 * 2.0.squareRoot()))
    }

    private static func color(at location: CGFloat) -> Color {
        let stops = AntigravityBrandMark.ringStopsDark
        guard let next = stops.firstIndex(where: { $0.location >= location }) else { return stops[stops.count - 1].color }
        guard next > 0 else { return stops[0].color }
        let (from, to) = (stops[next - 1], stops[next])
        let share = Float((location - from.location) / (to.location - from.location))
        let environment = EnvironmentValues()
        let (a, b) = (from.color.resolve(in: environment), to.color.resolve(in: environment))
        return Color(Color.Resolved(
            red: a.red + (b.red - a.red) * share,
            green: a.green + (b.green - a.green) * share,
            blue: a.blue + (b.blue - a.blue) * share
        ))
    }
}

/// One piece of the ring, clockwise from the gap. Its ends are flat, so that the pieces join. Only the two ends of the
/// ring are round.
private struct IslandRingPiece: Shape {
    let index: Int
    let thinner: CGFloat

    func path(in rect: CGRect) -> Path {
        let count = PocketIonSpec.Motion.Island.pieces
        let overlap = PocketIonSpec.Motion.Island.overlap / Double(PocketIonSpec.Mark.sweep)
        let ring = AntigravityBrandRing().path(in: rect)
        var round = AntigravityBrandRing.style(size: min(rect.width, rect.height))
        round.lineWidth -= thinner
        let flat = StrokeStyle(lineWidth: round.lineWidth, lineCap: .butt)

        let start = Double(index) / Double(count)
        let end = min(1, Double(index + 1) / Double(count) + overlap)
        let piece = ring.trimmedPath(from: start, to: end).strokedPath(flat)
        guard index == 0 || index == count - 1 else { return piece }
        // As short as it can be: only its round line cap shows.
        let tip = index == 0 ? ring.trimmedPath(from: 0, to: 0.001) : ring.trimmedPath(from: 0.999, to: 1)
        return piece.union(tip.strokedPath(round))
    }
}

/// What stands on the other side of the island: it goes with the old ring and comes with the dot.
struct IslandNoticeSide<Content: View>: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    let notice: Int
    @ViewBuilder let content: Content

    var body: some View {
        let fade = Animation.linear(duration: PocketIonSpec.Motion.Island.rightIn)
        IslandNoticePart(
            notice: notice,
            arrival: reduceMotion ? fade : fade.delay(PocketIonSpec.Motion.Island.dot)
        ) {
            content
        }
    }
}

/// A part of the picture that goes and comes again, at its own time, when `notice` changes.
///
/// A Live Activity runs no code: the system compares the picture before with the one after and fades what is new. It
/// ignores the time given to a transition (`.transition(.opacity.animation(…))`) and takes that of the
/// `.animation(_:value:)` around it, one for what goes and what comes. So the part has several places and takes the next
/// one with each notice: the place it leaves has the time to go, the place it takes the time to come.
private struct IslandNoticePart<Content: View>: View {
    /// Three, so that the part also changes its place when the island never showed the notice in between.
    private static var places: Int { 3 }

    @Environment(\.isLuminanceReduced) private var isLuminanceReduced

    let notice: Int
    let arrival: Animation
    var insertion: AnyTransition = .opacity
    @ViewBuilder let content: Content

    var body: some View {
        ZStack {
            ForEach(0..<Self.places, id: \.self) { place in
                let isHere = notice % Self.places == place
                ZStack {
                    if isHere {
                        content.transition(.asymmetric(insertion: insertion, removal: .opacity))
                    }
                }
                .animation(isLuminanceReduced ? nil : isHere ? arrival : Self.leave, value: notice)
            }
        }
    }

    private static var leave: Animation { .linear(duration: PocketIonSpec.Motion.Island.leave) }
}
