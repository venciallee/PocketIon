import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Zero-WebView native chat feed preview card for AGY Design workspaces and canvas HTML exports.
/// Displays a crisp snapshot thumbnail (or deterministic native vector artboard wireframe — never
/// a blank white box), title, board count capsule badge, and tap-to-open full-screen canvas.
internal struct DesignCanvasArtifactCardView: View {
    let descriptor: DesignCanvasArtifactDescriptor
    let store: AntigravitySessionStore?
    let onOpen: () -> Void

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.appLanguage) private var lang
    @State private var thumbnailImage: UIImage?

    private var boardBadgeText: String {
        if let count = descriptor.boardCountHint, count > 0 {
            return count == 1
                ? lang.t("1 board", "1 个画板")
                : lang.t("\(count) boards", "\(count) 个画板")
        }
        switch descriptor.kind {
        case .designWorkspace:
            return lang.t("Design", "设计画布")
        case .claudeCanvasHtml:
            return lang.t("Canvas", "画布")
        case .standaloneCanvasHtml:
            return lang.t("Design", "设计")
        }
    }

    var body: some View {
        Button {
            AntigravityHaptics.selection()
            onOpen()
        } label: {
            VStack(alignment: .leading, spacing: 0) {
                previewSurface
                    .frame(height: 156)
                    .frame(maxWidth: .infinity)
                    .clipped()

                Rectangle()
                    .fill(AntigravityTheme.glassHairline)
                    .frame(height: 1)

                HStack(spacing: PocketIonSpacing.s12) {
                    ZStack {
                        RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                            .fill(PocketIonAccentSlot.ionBlue.glyphColor.opacity(colorScheme == .dark ? 0.16 : 0.10))
                        Image(systemName: "square.on.square.dashed")
                            .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .semibold))
                            .foregroundStyle(PocketIonAccentSlot.ionBlue.glyphColor)
                    }
                    .frame(width: 36, height: 36)
                    .accessibilityHidden(true)

                    VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                        Text(verbatim: descriptor.title)
                            .pocketIonFont(.calloutSemibold, maxPointSize: 18)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .lineLimit(1)
                        Text(verbatim: descriptor.subtitle)
                            .pocketIonFont(.caption1, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkSecondary)
                            .lineLimit(1)
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)

                    Text(verbatim: boardBadgeText)
                        .pocketIonFont(.caption1, maxPointSize: 14)
                        .fontWeight(.semibold)
                        .foregroundStyle(AntigravityTheme.inkLabel)
                        .padding(.horizontal, PocketIonSpacing.s8)
                        .padding(.vertical, PocketIonSpacing.s4)
                        .background(AntigravityTheme.surfaceWell, in: Capsule())
                        .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1))

                    Image(systemName: "chevron.right")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(AntigravityTheme.inkMuted)
                        .accessibilityHidden(true)
                }
                .padding(.horizontal, PocketIonSpacing.s16)
                .padding(.vertical, PocketIonSpacing.s12)
                .frame(minHeight: 56)
            }
            .background(AntigravityTheme.surfaceCard)
            .clipShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
            )
            .contentShape(RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
        .accessibilityLabel(lang.t("Open \(descriptor.title) design canvas", "打开 \(descriptor.title) 设计画布"))
        .accessibilityIdentifier("design-canvas-artifact-card")
        .task(id: descriptor.thumbnailPath) {
            await loadThumbnailIfAvailable()
        }
    }

    @ViewBuilder
    private var previewSurface: some View {
        ZStack(alignment: .topTrailing) {
            if let thumbnailImage {
                Image(uiImage: thumbnailImage)
                    .resizable()
                    .scaledToFill()
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                    .clipped()
            } else {
                nativeArtboardWireframePreview
            }

            HStack(spacing: PocketIonSpacing.s4) {
                Image(systemName: "hand.tap.fill")
                    .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                Text(PocketIonWords.open(lang))
                    .pocketIonFont(.caption2Bold)
            }
            .foregroundStyle(AntigravityTheme.inkReading)
            .padding(.horizontal, PocketIonSpacing.s8)
            .padding(.vertical, PocketIonSpacing.s4)
            .background(.ultraThinMaterial, in: Capsule())
            .overlay(Capsule().strokeBorder(AntigravityTheme.glassHairline, lineWidth: 0.75))
            .padding(PocketIonSpacing.s8)
            .accessibilityHidden(true)
        }
    }

    /// Crisp native SwiftUI multi-board preview shown whenever a snapshot JPEG is unavailable or offline.
    private var nativeArtboardWireframePreview: some View {
        ZStack {
            AntigravityTheme.surfaceWell

            HStack(spacing: PocketIonSpacing.s12) {
                miniArtboard(accentOpacity: 0.18, barFraction: 0.72)
                miniArtboard(accentOpacity: 0.12, barFraction: 0.56)
                miniArtboard(accentOpacity: 0.24, barFraction: 0.82)
            }
            .padding(.horizontal, PocketIonSpacing.s16)
            .padding(.vertical, PocketIonSpacing.s16)
        }
        .accessibilityHidden(true)
    }

    private func miniArtboard(accentOpacity: Double, barFraction: CGFloat) -> some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s6) {
            Capsule()
                .fill(AntigravityTheme.inkMuted.opacity(0.32))
                .frame(width: 28, height: 5)
            RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                .fill(PocketIonAccentSlot.ionBlue.glyphColor.opacity(accentOpacity))
                .frame(maxWidth: .infinity)
                .frame(height: 44)
            Capsule()
                .fill(AntigravityTheme.inkLabel.opacity(0.22))
                .frame(maxWidth: .infinity)
                .scaleEffect(x: barFraction, y: 1, anchor: .leading)
                .frame(height: 6)
            Spacer(minLength: 0)
            Capsule()
                .fill(PocketIonAccentSlot.ionBlue.glyphColor.opacity(0.75))
                .frame(maxWidth: .infinity)
                .frame(height: 14)
        }
        .padding(PocketIonSpacing.s8)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(
            AntigravityTheme.surfaceCard,
            in: RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
        )
        .overlay(
            RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
        )
    }

    private func loadThumbnailIfAvailable() async {
        guard thumbnailImage == nil,
              let path = descriptor.thumbnailPath,
              let store else { return }
        guard let resolved = await store.resolveEmbedResource(uri: path),
              let data = resolved.binaryData,
              !data.isEmpty else { return }
        let decoded: UIImage? = await Task.detached(priority: .utility) {
            UIImage(data: data)
        }.value
        guard !Task.isCancelled, let decoded else { return }
        thumbnailImage = decoded
    }
}
