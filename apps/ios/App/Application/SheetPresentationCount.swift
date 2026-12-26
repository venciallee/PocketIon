#if DEBUG
import SwiftUI
import UIKit

/// `--ui-sheet-count`: says how many controllers are presented on top of one another, so that a test can tell that no
/// sheet opened a second one. It stands in a window of its own, because a sheet hides what is behind it from
/// accessibility.
struct SheetPresentationCount: UIViewRepresentable {
    func makeUIView(context: Context) -> Probe { Probe() }

    func updateUIView(_ view: Probe, context: Context) {}

    final class Probe: UIView {
        private static let isWanted = ProcessInfo.processInfo.arguments.contains("--ui-sheet-count")
        private static let pause: Duration = .milliseconds(100)

        private var overlay: UIWindow?
        private var counting: Task<Void, Never>?

        override func didMoveToWindow() {
            super.didMoveToWindow()
            counting?.cancel()
            guard Self.isWanted, let window, let scene = window.windowScene else {
                overlay = nil
                return
            }
            let count = UILabel()
            count.isAccessibilityElement = true
            count.accessibilityIdentifier = "sheet-presentation-count"
            let holder = UIViewController()
            holder.view = count

            let overlay = UIWindow(windowScene: scene)
            overlay.frame = CGRect(x: 0, y: 0, width: 1, height: 1)
            overlay.windowLevel = .alert + 1
            overlay.isUserInteractionEnabled = false
            overlay.rootViewController = holder
            overlay.isHidden = false
            self.overlay = overlay

            counting = Task { [weak window] in
                while !Task.isCancelled, let window {
                    count.accessibilityLabel = String(Self.presented(on: window.rootViewController))
                    do { try await Task.sleep(for: Self.pause) } catch { return }
                }
            }
        }

        private static func presented(on root: UIViewController?) -> Int {
            sequence(first: root?.presentedViewController) { $0?.presentedViewController }
                .prefix { $0 != nil }
                .count
        }
    }
}
#endif
