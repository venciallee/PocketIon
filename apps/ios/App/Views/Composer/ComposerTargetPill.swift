import SwiftUI
import AntigravityData

/// Where something new will go, above the composer: what kind of place, its name, and that a tap opens a list.
/// The same on Home and on a page that wasn't sent yet.
struct ComposerTargetPill<Mark: View>: View {
    let title: String
    @ViewBuilder let mark: () -> Mark

    var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            mark()
            Text(title)
                .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                .foregroundStyle(AntigravityTheme.inkReading)
                .lineLimit(1)
                .truncationMode(.tail)
            Image(systemName: "chevron.down")
                .pocketIonFont(.caption2, maxPointSize: 11)
                .fontWeight(.semibold)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize()
        }
        .padding(.horizontal, PocketIonSpacing.s10)
        .frame(height: PocketIonMetrics.FilterPill.height)
        .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
        .composerTargetTouch()
    }
}

private extension View {
    /// Something to touch as high as the platform asks for, without a higher frame that would move the row.
    func composerTargetTouch() -> some View {
        let more = (PocketIonMetrics.minTouchTargetPt - PocketIonMetrics.FilterPill.height) / 2
        return padding(.vertical, more).contentShape(Rectangle()).padding(.vertical, -more)
    }
}

/// A folder, a cloud, or the folder that is crossed out: no project.
struct ComposerProjectMark: View {
    let hasProject: Bool
    var isCloud = false

    var body: some View {
        Image(systemName: hasProject ? (isCloud ? "cloud" : "folder") : "folder.badge.minus")
            .font(.system(size: PocketIonMetrics.IconSize.inline - 2, weight: .semibold))
            .foregroundStyle(hasProject && isCloud ? PocketIonAccentSlot.ionBlue.textColor : AntigravityTheme.inkSecondary)
            .fixedSize()
    }
}
