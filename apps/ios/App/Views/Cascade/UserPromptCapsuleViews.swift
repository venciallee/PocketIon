import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Unified `/` Slash Command & `@` Mention Capsule Styling (iOS)

/// Semantic palette for `/` command and `@` context capsules across user bubbles and composer chips.
/// Strictly backed by Stage 1 PocketIon v2 tokens (Obsidian × Porcelain, 85/8/7 accent budget).
internal enum PromptCapsuleColors {
    static let slashFill: Color = PocketIonAccentSlot.ionBlue.softCarrierFill
    static let slashBorder: Color = PocketIonAccentSlot.ionBlue.swatchColor.opacity(0.30)
    static let slashForeground: Color = PocketIonAccentSlot.ionBlue.textColor

    static let mentionFill: Color = AntigravityTheme.attachmentChipFill
    static let mentionBorder: Color = AntigravityTheme.attachmentChipBorder
    static let mentionForeground: Color = AntigravityTheme.inkReading

    static func iconColor(for kind: PromptCapsuleKind) -> Color {
        switch kind {
        case .slashCommand, .skill:
            return PocketIonAccentSlot.ionBlue.glyphColor
        case .conversation, .rule, .plugin:
            return PocketIonAccentSlot.violet.glyphColor
        case .file, .folder, .terminal, .mention:
            return AntigravityTheme.inkSecondary
        }
    }

    #if canImport(UIKit)
    static func resolvedUIColors(for kind: PromptCapsuleKind, isDark: Bool) -> (
        fill: UIColor,
        border: UIColor,
        foreground: UIColor,
        icon: UIColor
    ) {
        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        if kind.isSlashStyle {
            return (
                fill: UIColor(slashFill).resolvedColor(with: traits),
                border: UIColor(slashBorder).resolvedColor(with: traits),
                foreground: UIColor(slashForeground).resolvedColor(with: traits),
                icon: UIColor(PocketIonAccentSlot.ionBlue.glyphColor).resolvedColor(with: traits)
            )
        } else {
            return (
                fill: UIColor(mentionFill).resolvedColor(with: traits),
                border: UIColor(mentionBorder).resolvedColor(with: traits),
                foreground: UIColor(mentionForeground).resolvedColor(with: traits),
                icon: UIColor(iconColor(for: kind)).resolvedColor(with: traits)
            )
        }
    }
    #endif
}

/// Standalone SwiftUI pill view used for remaining (non-inline) bubble context chips and composer chips.
/// Matches Board 002 / Board 041: `30pt` (`r=15`) glass-on-glass chip in composer with MIT Material Icon Theme
/// vectors for file/folder references and monospaced `12.5pt` file labels.
internal struct PromptCapsulePillView: View {
    let capsule: PromptCapsule
    var showRemoveIcon: Bool = false

    private var isFileOrFolder: Bool {
        capsule.kind == .file || capsule.kind == .folder
    }

    private var filePathCandidate: String {
        let raw = capsule.rawToken.trimmingCharacters(in: .whitespacesAndNewlines)
        if !raw.isEmpty {
            return raw.hasPrefix("@") ? String(raw.dropFirst()) : raw
        }
        return capsule.label
    }

    var body: some View {
        let isSlash = capsule.kind.isSlashStyle
        let pillHeight: CGFloat = showRemoveIcon
            ? PocketIonMetrics.AttachmentChip.height
            : 26

        HStack(spacing: PocketIonMetrics.AttachmentChip.contentGap) {
            if isFileOrFolder {
                AntigravityFileIconView(
                    path: filePathCandidate,
                    isDirectory: capsule.kind == .folder,
                    size: PocketIonMetrics.FileIcon.compactGlyphPt,
                    style: .bare
                )
            } else if let symbol = capsule.kind.sfSymbolName {
                Image(systemName: symbol)
                    .font(.system(size: PocketIonMetrics.IconSize.inline - 0.5, weight: .semibold))
                    .foregroundStyle(PromptCapsuleColors.iconColor(for: capsule.kind))
                    .accessibilityHidden(true)
            }

            Text(capsule.label)
                .pocketIonFont(isFileOrFolder ? .monoSmall : .footnoteSemibold, maxPointSize: 15)
                .fontWeight(isSlash || isFileOrFolder ? .semibold : .medium)
                .foregroundStyle(isSlash ? PromptCapsuleColors.slashForeground : PromptCapsuleColors.mentionForeground)
                .lineLimit(1)

            if showRemoveIcon {
                Image(systemName: "xmark")
                    .font(.system(size: PocketIonMetrics.AttachmentChip.removeGlyphSize, weight: .bold))
                    .foregroundStyle(
                        isSlash
                            ? PromptCapsuleColors.slashForeground.opacity(0.75)
                            : AntigravityTheme.inkSecondary
                    )
                    .frame(
                        width: PocketIonMetrics.AttachmentChip.removeButtonSize,
                        height: PocketIonMetrics.AttachmentChip.removeButtonSize
                    )
                    .accessibilityHidden(true)
            }
        }
        .padding(.leading, (isFileOrFolder || capsule.kind.sfSymbolName != nil) ? PocketIonMetrics.AttachmentChip.leadingPadding : PocketIonSpacing.s10)
        .padding(.trailing, showRemoveIcon ? PocketIonMetrics.AttachmentChip.trailingPadding : PocketIonSpacing.s10)
        .frame(height: pillHeight)
        .modifier(PromptCapsuleSurfaceModifier(isSlash: isSlash))
        .fixedSize(horizontal: true, vertical: false)
    }
}

private struct PromptCapsuleSurfaceModifier: ViewModifier {
    let isSlash: Bool

    func body(content: Content) -> some View {
        if isSlash {
            content
                .background(PromptCapsuleColors.slashFill, in: Capsule())
                .overlay(
                    Capsule()
                        .strokeBorder(PromptCapsuleColors.slashBorder, lineWidth: 1)
                )
        } else {
            content
                .pocketIonGlassNestedSurface(.composerNestedChip, in: Capsule())
        }
    }
}

#if canImport(UIKit)
/// Thread-safe cache of crisp CoreGraphics-rendered inline capsule images for SwiftUI `Text` embedding.
private final class InlinePromptCapsuleImageCache: @unchecked Sendable {
    static let shared = InlinePromptCapsuleImageCache()

    struct RenderedCapsule {
        let image: UIImage
        let baselineOffset: CGFloat
    }

    private let cache = NSCache<NSString, CacheEntry>()

    private final class CacheEntry: NSObject {
        let rendered: RenderedCapsule
        init(_ rendered: RenderedCapsule) {
            self.rendered = rendered
        }
    }

    init() {
        cache.countLimit = 256
    }

    func render(
        capsule: PromptCapsule,
        bodyFontSize: CGFloat,
        isDark: Bool,
        displayScale: CGFloat,
        maxPillWidth: CGFloat = 236
    ) -> RenderedCapsule {
        let scale = max(displayScale, 2.0)
        let key = "\(capsule.kind.rawValue)|\(capsule.label)|\(Int(bodyFontSize * 10))|\(isDark ? 1 : 0)|\(Int(scale))|\(Int(maxPillWidth))" as NSString
        if let hit = cache.object(forKey: key) {
            return hit.rendered
        }

        let palette = PromptCapsuleColors.resolvedUIColors(for: capsule.kind, isDark: isDark)
        let pillFontSize = max(11.5, bodyFontSize - 2.0)
        let pillFont = UIFont.systemFont(
            ofSize: pillFontSize,
            weight: capsule.kind.isSlashStyle ? .semibold : .medium
        )
        let attrs: [NSAttributedString.Key: Any] = [
            .font: pillFont,
            .foregroundColor: palette.foreground,
        ]

        let symbolImage: UIImage? = capsule.kind.sfSymbolName.flatMap { name in
            let cfg = UIImage.SymbolConfiguration(pointSize: max(10.5, pillFontSize - 1.5), weight: .semibold)
            return UIImage(systemName: name, withConfiguration: cfg)?.withTintColor(palette.icon, renderingMode: .alwaysOriginal)
        }

        let leftPad: CGFloat = symbolImage != nil ? 7.0 : 8.5
        let rightPad: CGFloat = 8.5
        let iconGap: CGFloat = symbolImage != nil ? 4.5 : 0.0
        let outerHorizontalInset: CGFloat = 2.0
        let outerVerticalInset: CGFloat = 1.5
        let iconSize = symbolImage?.size ?? .zero
        let maxTextWidth = max(44.0, maxPillWidth - leftPad - rightPad - iconSize.width - iconGap)

        let rawTextSize = (capsule.label as NSString).size(withAttributes: attrs)
        let textWidth = min(ceil(rawTextSize.width), maxTextWidth)
        let pillHeight = ceil(max(pillFont.lineHeight + 5.5, iconSize.height + 6.5))
        let pillWidth = ceil(leftPad + iconSize.width + iconGap + textWidth + rightPad)
        let canvasSize = CGSize(
            width: pillWidth + outerHorizontalInset * 2.0,
            height: pillHeight + outerVerticalInset * 2.0
        )

        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = false

        let image = UIGraphicsImageRenderer(size: canvasSize, format: format).image { _ in
            let strokeInset: CGFloat = 0.5
            let pillRect = CGRect(
                x: outerHorizontalInset + strokeInset,
                y: outerVerticalInset + strokeInset,
                width: pillWidth - strokeInset * 2.0,
                height: pillHeight - strokeInset * 2.0
            )
            let path = UIBezierPath(roundedRect: pillRect, cornerRadius: pillRect.height / 2.0)

            palette.fill.setFill()
            path.fill()

            palette.border.setStroke()
            path.lineWidth = 0.85
            path.stroke()

            var cursorX = outerHorizontalInset + leftPad
            if let symbolImage {
                let iconY = outerVerticalInset + (pillHeight - iconSize.height) / 2.0
                symbolImage.draw(in: CGRect(x: cursorX, y: iconY, width: iconSize.width, height: iconSize.height))
                cursorX += iconSize.width + iconGap
            }

            let textY = outerVerticalInset + (pillHeight - pillFont.lineHeight) / 2.0
            let textRect = CGRect(x: cursorX, y: textY, width: textWidth, height: pillFont.lineHeight)
            let paragraph = NSMutableParagraphStyle()
            paragraph.lineBreakMode = .byTruncatingTail
            var drawAttrs = attrs
            drawAttrs[.paragraphStyle] = paragraph
            (capsule.label as NSString).draw(
                with: textRect,
                options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine],
                attributes: drawAttrs,
                context: nil
            )
        }

        // Align the pill text's baseline exactly with the surrounding body text baseline.
        let textY = outerVerticalInset + (pillHeight - pillFont.lineHeight) / 2.0
        let baselineFromTop = textY + pillFont.ascender
        let baselineFromBottom = canvasSize.height - baselineFromTop
        let rendered = RenderedCapsule(image: image, baselineOffset: -baselineFromBottom)
        cache.setObject(CacheEntry(rendered), forKey: key)
        return rendered
    }
}
#endif

/// Renders a user prompt containing inline `/` slash command and `@` mention capsules seamlessly
/// inside wrapping multi-line SwiftUI `Text`.
internal struct UserPromptInlineTextView: View {
    let parsed: ParsedUserPrompt
    var fontSize: CGFloat = 15.0
    var lineSpacing: CGFloat = 5.5

    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.displayScale) private var displayScale

    var body: some View {
        composedText
            .lineSpacing(lineSpacing)
            .fixedSize(horizontal: false, vertical: true)
            .textSelection(.enabled)
            .accessibilityLabel(parsed.accessibilityText)
    }

    private var composedText: Text {
        let isDark = colorScheme == .dark
        var combined = Text("")
        for segment in parsed.segments {
            switch segment {
            case .text(let value):
                let chunk = Text(value)
                    .font(.system(size: fontSize))
                    .foregroundStyle(AntigravityTheme.inkReading)
                combined = Text("\(combined)\(chunk)")
            case .capsule(let capsule):
                #if canImport(UIKit)
                let rendered = InlinePromptCapsuleImageCache.shared.render(
                    capsule: capsule,
                    bodyFontSize: fontSize,
                    isDark: isDark,
                    displayScale: displayScale
                )
                let pill = Text(Image(uiImage: rendered.image))
                    .baselineOffset(rendered.baselineOffset)
                combined = Text("\(combined)\(pill)")
                #else
                let pill = Text(capsule.kind == .slashCommand ? capsule.label : "@\(capsule.label)")
                    .font(.system(size: fontSize - 1, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                combined = Text("\(combined)\(pill)")
                #endif
            }
        }
        return combined
    }
}
