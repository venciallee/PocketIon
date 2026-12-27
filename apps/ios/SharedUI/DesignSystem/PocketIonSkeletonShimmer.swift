#if canImport(UIKit) && os(iOS)
import AntigravityData
import SwiftUI
import UIKit

/// The light that runs over a grey bar, drawn by Core Animation: once a bar is there, the main thread has nothing to do
/// for it. All bars run with the clock of the screen, so their lights are at the same place.
struct PocketIonSkeletonShimmer: UIViewRepresentable {
    let ink: Color
    let light: Color

    func makeUIView(context: Context) -> Bar { Bar() }

    func updateUIView(_ bar: Bar, context: Context) {
        bar.show(ink: ink.resolve(in: context.environment).cgColor, light: light.resolve(in: context.environment).cgColor)
    }

    final class Bar: UIView {
        private static let run = "run"

        override static var layerClass: AnyClass { CAGradientLayer.self }

        private var gradient: CAGradientLayer? { layer as? CAGradientLayer }

        override init(frame: CGRect) {
            super.init(frame: frame)
            isUserInteractionEnabled = false
            layer.masksToBounds = true
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) {
            fatalError("init(coder:) has not been implemented")
        }

        func show(ink: CGColor, light: CGColor) {
            withoutActions { gradient?.colors = [ink, light, ink] }
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            withoutActions {
                layer.cornerRadius = min(bounds.width, bounds.height) / 2
                gradient?.startPoint = SkeletonShimmerPath.start
                gradient?.endPoint = SkeletonShimmerPath.end(in: bounds.size)
            }
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            gradient?.removeAnimation(forKey: Self.run)
            guard window != nil else { return }
            let run = CAKeyframeAnimation(keyPath: "locations")
            run.values = SkeletonShimmerPath.steps.map { $0.locations.map { NSNumber(value: $0) } }
            run.keyTimes = SkeletonShimmerPath.steps.map { NSNumber(value: $0.at) }
            run.duration = PocketIonMotionSpec.skeletonShimmerDuration
            // Any moment in the past that is the same for every bar.
            run.beginTime = PocketIonMotionSpec.skeletonShimmerDuration
            run.repeatCount = .infinity
            run.isRemovedOnCompletion = false
            run.preferredFrameRateRange = CAFrameRateRange(minimum: 24, maximum: 60, preferred: 30)
            gradient?.add(run, forKey: Self.run)
        }

        private func withoutActions(_ change: () -> Void) {
            CATransaction.begin()
            CATransaction.setDisableActions(true)
            change()
            CATransaction.commit()
        }
    }
}
#endif
