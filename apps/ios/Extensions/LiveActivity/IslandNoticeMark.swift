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
                IslandNoticePart(notice: notice, arrival: .linear(duration: PocketIonSpec.Motion.Base.fade)) { _ in
                    // The old mark and the new one are there together: a black one would darken the ring for a moment.
                    ZStack {
                        ring(.seen)
                        dot(.seen)
                    }
                }
            } else {
                ForEach(0..<Island.pieces, id: \.self) { index in
                    IslandNoticePart(
                        notice: notice,
                        arrival: .linear(duration: Island.piece).delay(Island.leave + Double(index) * Island.step)
                    ) { copy in
                        // With a piece as wide as the ring below its soft edges, they would be hard.
                        IslandRingPiece(index: index, thinner: Island.thinner / displayScale)
                            .fill(copy == .gone ? .black : grey ?? Self.pieceColors[index])
                    }
                }
                IslandNoticePart(notice: notice, arrival: .linear(duration: Island.wholeIn).delay(Island.whole)) { copy in
                    ring(copy)
                }
                IslandNoticePart(
                    notice: notice,
                    arrival: .spring(
                        response: PocketIonSpec.Motion.Spring.dotResponse,
                        dampingFraction: PocketIonSpec.Motion.Spring.dotDamping
                    ).delay(Island.dot),
                    scale: Island.dotScale,
                    anchor: Self.dotCenter
                ) { copy in
                    dot(copy)
                }
            }
            AntigravityBrandPrompt()
                .stroke(grey ?? AntigravityBrandPrompt.tint(isDark: true), style: AntigravityBrandRing.style(size: size))
        }
        .frame(width: size, height: size)
    }

    // Every copy is drawn from the new state. What goes turns black on the black island, or it would take the new
    // colours while it can still be seen.

    private func ring(_ copy: IslandNoticeCopy) -> some View {
        let style = (copy == .gone ? .black : grey).map(AnyShapeStyle.init) ?? AnyShapeStyle(LinearGradient(
            stops: AntigravityBrandMark.ringStopsDark,
            startPoint: AntigravityBrandMark.ringStart,
            endPoint: AntigravityBrandMark.ringEnd
        ))
        return Rectangle()
            .fill(style)
            .mask(AntigravityBrandRing().stroke(Color.black, style: AntigravityBrandRing.style(size: size)))
    }

    /// Always there, also where the state has no dot. The system leaves a clear one out of its picture, and would then
    /// fade the next dot in at once instead of at its time.
    private func dot(_ copy: IslandNoticeCopy) -> some View {
        Circle()
            .fill(copy == .seen ? dotColor ?? .black : .black)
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
        ) { _ in
            content
        }
    }
}

private enum IslandNoticeCopy {
    case seen
    /// The one that is seen after the next notice.
    case next
    case gone
}

/// A part of the picture that goes and comes again, at its own time, when `notice` changes.
///
/// A Live Activity runs no code: the system compares the picture before with the one after and animates what differs. It
/// takes the time from the `.animation(_:value:)` around a part, never from a transition, and what wasn't in the picture
/// before it fades in at once. So the part is there several times, all but one unseen, and each notice shows the next
/// one: the one that was seen has the time to go, the one that is seen now the time to come.
private struct IslandNoticePart<Content: View>: View {
    /// Three, so that another one is seen also when the island missed a notice in between.
    private static var copies: Int { 3 }

    @Environment(\.isLuminanceReduced) private var isLuminanceReduced

    let notice: Int
    let arrival: Animation
    /// The size it comes from. It only fades when it goes.
    var scale: CGFloat = 1
    var anchor: UnitPoint = .center
    @ViewBuilder let content: (IslandNoticeCopy) -> Content

    var body: some View {
        ZStack {
            ForEach(0..<Self.copies, id: \.self) { index in
                let copy: IslandNoticeCopy = switch index {
                case notice % Self.copies: .seen
                case (notice + 1) % Self.copies: .next
                default: .gone
                }
                content(copy)
                    .scaleEffect(copy == .next ? scale : 1, anchor: anchor)
                    .opacity(copy == .seen ? 1 : 0)
                    .animation(isLuminanceReduced ? nil : copy == .seen ? arrival : Self.leave, value: notice)
                    .accessibilityHidden(copy != .seen)
            }
        }
    }

    private static var leave: Animation { .linear(duration: PocketIonSpec.Motion.Island.leave) }
}
