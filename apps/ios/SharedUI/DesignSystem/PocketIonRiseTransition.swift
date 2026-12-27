import SwiftUI

/// How what the app itself lays over a page comes and goes: a toast, the suggestions and the banner over a chat rise a
/// little and fade in. A banner that is part of a page only fades, and with Reduce Motion so does everything.
public enum PocketIonRise {
    public static let animation = Animation.easeOut(duration: PocketIonPopupSpec.contentFade)

    public static func transition(reduceMotion: Bool) -> AnyTransition {
        reduceMotion ? .opacity : .offset(y: PocketIonPopupSpec.rise).combined(with: .opacity)
    }
}
