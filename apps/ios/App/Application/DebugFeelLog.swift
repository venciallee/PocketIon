#if DEBUG
import AntigravityData
import UIKit

/// Shows a UI test what was played: the simulator has no motor, and a test can't feel. Only with `--ui-feel-log`.
///
/// An element of its own window, so that a sheet doesn't hide it. Its text is the names in their order: "changed sent".
@MainActor
enum DebugFeelLog {
    static let accessibilityId = "debug-feel-log"
    private static var window: UIWindow?
    private static var played: [PocketIonFeel] = []

    static func startIfAsked(arguments: [String] = ProcessInfo.processInfo.arguments) {
        guard window == nil, arguments.contains("--ui-feel-log"),
              let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        let text = UILabel(frame: CGRect(x: 0, y: 0, width: 2, height: 2))
        text.isAccessibilityElement = true
        text.accessibilityIdentifier = accessibilityId
        text.accessibilityLabel = "nothing"
        let page = UIViewController()
        page.view.backgroundColor = .clear
        page.view.addSubview(text)
        let log = UIWindow(windowScene: scene)
        log.windowLevel = .alert + 1
        log.isUserInteractionEnabled = false
        log.rootViewController = page
        log.isHidden = false
        window = log

        let motor = AntigravityHaptics.player
        AntigravityHaptics.player = { what in
            motor(what)
            played.append(what)
            text.accessibilityLabel = played.map(\.rawValue).joined(separator: " ")
        }
    }
}
#endif
