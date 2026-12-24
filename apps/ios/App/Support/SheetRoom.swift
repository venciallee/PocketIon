import UIKit

/// How tall a full-height sheet gets: the window below the status bar.
@MainActor
enum SheetRoom {
    static var fullHeight: CGFloat? {
        let window = UIApplication.shared.connectedScenes
            .compactMap { ($0 as? UIWindowScene)?.keyWindow }
            .first
        return window.map { $0.bounds.height - $0.safeAreaInsets.top }
    }
}
