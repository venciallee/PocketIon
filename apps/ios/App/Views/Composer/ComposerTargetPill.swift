import SwiftUI
import AntigravityData

/// The pill is as wide as its name, so the grey bar takes its share of a usual one.
private let usualNameWidth: CGFloat = 160

/// Where something new will go, above the composer: what kind of place, its name, and that a tap opens a list.
/// The same on Home and on a page that wasn't sent yet.
struct ComposerTargetPill<Mark: View>: View {
    @Environment(\.appLanguage) private var lang

    /// nil: the name is still on its way, and a grey bar stands in its place.
    let title: String?
    /// What VoiceOver says is loading while `title` is nil.
    var loadingWhat = ""
    @ViewBuilder let mark: () -> Mark

    var body: some View {
        HStack(spacing: PocketIonSpacing.s6) {
            mark()
            if let title {
                Text(title)
                    .pocketIonFont(.footnoteSemibold, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .lineLimit(1)
                    .truncationMode(.tail)
            } else {
                PocketIonSkeletonBar(width: PocketIonSpec.Bars.oneWidths[1] * usualNameWidth)
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(PocketIonWords.loading(loadingWhat, lang))
            }
            Image(systemName: "chevron.down")
                .pocketIonFont(.caption2, maxPointSize: 11)
                .fontWeight(.semibold)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .fixedSize()
        }
        .padding(.horizontal, PocketIonSpacing.s10)
        .frame(height: PocketIonMetrics.FilterPill.height)
        .antigravityFlatLiquidGlass(in: Capsule(), isInteractive: true)
        .frame(height: PocketIonMetrics.minTouchTargetPt)
        .contentShape(Rectangle())
    }
}

extension View {
    /// For the row of `ComposerTargetPill`s: it is as high as they look, not as high as they can be touched.
    /// Outside of the menus, because a menu takes no touch beside the frame of its label.
    func composerTargetRow() -> some View {
        padding(.vertical, (PocketIonMetrics.FilterPill.height - PocketIonMetrics.minTouchTargetPt) / 2)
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
