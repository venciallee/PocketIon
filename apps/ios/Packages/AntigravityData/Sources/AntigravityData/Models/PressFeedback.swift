import CoreGraphics

/// How a button or a row looks while a finger is on it. The values are in `PocketIonSpec.Press`; Android has the ripple.
public struct PressFeedback: Equatable, Sendable {
    public static let button = PressFeedback(
        scale: PocketIonSpec.Press.buttonScale,
        opacity: PocketIonSpec.Press.buttonOpacity
    )
    public static let row = PressFeedback(
        scale: PocketIonSpec.Press.rowScale,
        opacity: PocketIonSpec.Press.rowOpacity
    )

    private let pressedScale: CGFloat
    private let pressedOpacity: Double

    public init(scale: CGFloat, opacity: Double) {
        pressedScale = scale
        pressedOpacity = opacity
    }

    /// With Reduce Motion it only gets fainter.
    public func scale(isPressed: Bool, reduceMotion: Bool) -> CGFloat {
        isPressed && !reduceMotion ? pressedScale : 1
    }

    public func opacity(isPressed: Bool) -> Double {
        isPressed ? pressedOpacity : 1
    }
}
