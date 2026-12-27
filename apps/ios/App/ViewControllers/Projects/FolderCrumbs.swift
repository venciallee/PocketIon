import SwiftUI
import AntigravityData

/// Where a folder is, from the root down. Every name but the last one goes there; the last one is where we are.
struct FolderCrumbs: View {
    struct Crumb: Identifiable, Equatable {
        let id: String
        let label: String
    }

    let crumbs: [Crumb]
    let identifier: String
    /// `breadcrumb-` gives `breadcrumb-0`, `breadcrumb-1`, …
    let itemPrefix: String
    let onOpen: (Int) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: PocketIonSpacing.s6) {
                ForEach(Array(crumbs.enumerated()), id: \.element.id) { index, crumb in
                    if index > 0 {
                        Image(systemName: "chevron.right")
                            .font(.system(size: PocketIonSpec.Icon.inline, weight: .semibold))
                            .foregroundStyle(AntigravityTheme.inkMuted)
                            .accessibilityHidden(true)
                    }
                    name(crumb.label, index: index, isHere: index == crumbs.count - 1)
                }
            }
        }
        // A long path shows its end, a short one starts at the left edge.
        .defaultScrollAnchor(.trailing)
        .defaultScrollAnchor(.leading, for: .alignment)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier(identifier)
    }

    private func name(_ label: String, index: Int, isHere: Bool) -> some View {
        Button {
            onOpen(index)
        } label: {
            Text(label)
                .pocketIonFont(.monoRegular)
                .fontWeight(isHere ? .semibold : .regular)
                .foregroundStyle(isHere ? AntigravityTheme.inkReading : AntigravityTheme.inkSecondary)
                .frame(minWidth: PocketIonSpacing.s24, minHeight: PocketIonMetrics.minTouchTargetPt)
                .contentShape(Rectangle())
        }
        .buttonStyle(.pocketIonRow)
        .disabled(isHere)
        .accessibilityIdentifier("\(itemPrefix)\(index)")
    }
}
