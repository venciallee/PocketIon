/// How a group of rows in the sidebar opens or closes. Only rows near the screen move: a spring for hundreds of rows that
/// nobody sees costs frames.
public enum DisclosurePlan: Equatable, Sendable {
    /// All rows move.
    case all
    /// These many rows move, right under the header. The others come after the motion, or go before it.
    case first(Int)
    /// Nothing moves: the header sticks at the top, so the rows that go are the ones on the screen.
    case atOnce

    /// More than one screen has room for, on the largest iPhone too.
    public static let rowsNearTheScreen = 30

    public static func of(rows: Int, headerSticks: Bool) -> DisclosurePlan {
        guard rows > rowsNearTheScreen else { return .all }
        return headerSticks ? .atOnce : .first(rowsNearTheScreen)
    }
}
