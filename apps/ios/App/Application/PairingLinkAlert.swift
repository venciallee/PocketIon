import AntigravityData
import UIKit

/// Asks before a pairing link from outside the app connects.
///
/// It stands in a window of its own. The link can come while a sheet is open or closes, and an alert of the page under it
/// would not appear then.
@MainActor
enum PairingLinkAlert {
    private static var window: UIWindow?

    static func ask(
        _ question: PairingLinkQuestion,
        language: AppLanguage,
        isDark: Bool?,
        onConnect: @escaping @MainActor () -> Void
    ) {
        guard let scene = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first(where: { $0.activationState != .unattached }) else { return }
        // A second link takes the place of the first: only the last one was tapped just now.
        window?.isHidden = true

        let alert = UIAlertController(
            title: question.title(language), message: question.message(language), preferredStyle: .alert
        )
        alert.addAction(UIAlertAction(title: PocketIonWords.cancel(language), style: .cancel) { _ in close() })
        alert.addAction(UIAlertAction(title: PocketIonWords.connect(language), style: .default) { _ in
            close()
            onConnect()
        })

        let page = UIViewController()
        let window = UIWindow(windowScene: scene)
        window.rootViewController = page
        window.overrideUserInterfaceStyle = isDark.map { $0 ? .dark : .light } ?? .unspecified
        window.windowLevel = .alert
        window.makeKeyAndVisible()
        Self.window = window
        page.present(alert, animated: true)
    }

    private static func close() {
        window?.isHidden = true
        window = nil
    }
}
