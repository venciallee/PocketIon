import SwiftUI
import AntigravityData

/// How what the app itself lays over a page comes and goes: a toast, the suggestions and the banner over a chat rise a
/// little and fade in. A banner that is part of a page only fades, and with Reduce Motion so does everything.
public enum PocketIonRise {
    public static let animation = Animation.easeOut(duration: PocketIonSpec.Motion.Base.fade)

    public static func transition(reduceMotion: Bool) -> AnyTransition {
        reduceMotion ? .opacity : .offset(y: PocketIonSpec.Motion.Base.rise).combined(with: .opacity)
    }
}
