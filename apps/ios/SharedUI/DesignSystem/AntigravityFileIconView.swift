import AntigravityData
import SwiftUI

/// Presentation style for `AntigravityFileIconView` aligned with Board 004 & Board 005.
public enum AntigravityFileIconStyle: Sendable, Equatable {
    /// Bare authentic MIT Material Icon Theme vector at `size` pt (inline mentions, attachment chips, headers).
    case bare
    /// `18pt` MIT Material Icon Theme icon centered in a `34×28pt` neutral well capsule (`1pt` hairline border).
    /// Never tints the capsule background with language color, preserving visual separation from the 7 accent slots.
    case neutralCapsule
}

/// MIT Material Icon Theme file-type icon view shared across all iOS surfaces
/// (tool call lists, diff review, file pickers, mention autocomplete, composer chips, and artifact sheets).
///
/// Rules (`004_v2_文件类型图标_Material_Icon_Theme_MIT` & `005_v2_行间距规范`):
/// - Renders authentic MIT `material-extensions/vscode-material-icon-theme` original colors (never recolored or gradient-filled).
/// - When `.neutralCapsule` is selected, centers the icon in a `34×28pt` neutral `surfaceWell` capsule with `1pt` `glassHairline` rim.
/// - Distinguishes `go.mod` / `go.sum` / `go.work` (pink `#EC407A` Go Mod icon) from `*.go` (cyan `#00ACC1` Go icon).
/// - Falls back to the neutral `F.doc` document glyph for unknown types.
/// - Extension-safe (zero `UIApplication.shared` usage) so it compiles cleanly in `PocketIon`, `PocketIonLiveActivity`, and `PocketIonShare`.
public struct AntigravityFileIconView: View {
    public let kind: FileTypeIconKind
    public let size: CGFloat
    public let style: AntigravityFileIconStyle
    private let isGoModuleManifest: Bool

    @Environment(\.colorScheme) private var colorScheme

    public init(
        kind: FileTypeIconKind,
        size: CGFloat = PocketIonMetrics.FileIcon.glyphPt,
        style: AntigravityFileIconStyle = .bare
    ) {
        self.kind = kind
        self.size = size
        self.style = style
        self.isGoModuleManifest = false
    }

    public init(
        path: String,
        isDirectory: Bool = false,
        size: CGFloat = PocketIonMetrics.FileIcon.glyphPt,
        style: AntigravityFileIconStyle = .bare
    ) {
        self.kind = FileTypeIconResolver.resolve(path, isDirectory: isDirectory)
        self.size = size
        self.style = style
        self.isGoModuleManifest = !isDirectory && Self.matchesGoModuleFile(path)
    }

    public var body: some View {
        switch style {
        case .bare:
            iconGlyph(pointSize: size)
        case .neutralCapsule:
            ZStack {
                Capsule()
                    .fill(AntigravityTheme.surfaceWell)
                Capsule()
                    .strokeBorder(
                        AntigravityTheme.glassHairline,
                        lineWidth: PocketIonMetrics.FileIcon.capsuleBorderWidth
                    )
                iconGlyph(pointSize: size)
            }
            .frame(
                width: PocketIonMetrics.FileIcon.capsuleWidth,
                height: PocketIonMetrics.FileIcon.capsuleHeight
            )
            .accessibilityHidden(true)
        }
    }

    @ViewBuilder
    private func iconGlyph(pointSize: CGFloat) -> some View {
        if let materialGlyph = resolvedMaterialGlyph {
            PocketIonMaterialFileGlyphView(
                glyph: materialGlyph,
                size: pointSize,
                neutralColor: AntigravityTheme.inkSecondary
            )
        } else {
            fallbackGlyph(pointSize: pointSize)
        }
    }

    private var resolvedMaterialGlyph: PocketIonMaterialFileGlyph? {
        if isGoModuleManifest {
            return .goMod
        }
        switch kind {
        case .go: return .go
        case .typescript: return .typescript
        case .tsx, .jsx: return .tsx
        case .javascript: return .javascript
        case .swift: return .swift
        case .kotlin: return .kotlin
        case .python: return .python
        case .rust: return .rust
        case .yaml: return .yaml
        case .json: return .json
        case .markdown: return .markdown
        case .shell: return .shell
        case .docker: return .docker
        case .protobuf: return .protobuf
        case .html: return .html
        case .css: return .css
        case .vue: return .vue
        case .git: return .git
        case .sql: return .sql
        case .xml: return .xml
        case .folder: return .folder
        case .generic: return .neutralDoc
        default: return nil
        }
    }

    /// Clean, authentic-hue fallback glyph for secondary file types outside the 23 pre-baked Material vectors
    /// (zero colored square box — keeps visual weight identical to bare Material Icon Theme vectors).
    @ViewBuilder
    private func fallbackGlyph(pointSize: CGFloat) -> some View {
        let hue = fallbackBrandColor
        if let symbol = fallbackSFSymbol(for: kind) {
            Image(systemName: symbol)
                .font(.system(size: max(11, pointSize * 0.78), weight: .semibold))
                .foregroundStyle(hue)
                .frame(width: pointSize, height: pointSize)
                .dynamicTypeSize(.medium)
                .accessibilityHidden(true)
        } else if let label = kind.badgeLabel {
            Text(label)
                .font(.system(size: max(7.5, pointSize * (label.count >= 3 ? 0.44 : 0.56)), weight: .heavy, design: .rounded))
                .tracking(label.count >= 3 ? -0.4 : -0.1)
                .foregroundStyle(hue)
                .lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(width: pointSize, height: pointSize)
                .dynamicTypeSize(.medium)
                .accessibilityHidden(true)
        } else {
            PocketIonMaterialFileGlyphView(
                glyph: .neutralDoc,
                size: pointSize,
                neutralColor: AntigravityTheme.inkSecondary
            )
        }
    }

    private var fallbackBrandColor: Color {
        let hex = colorScheme == .dark ? kind.darkColorRgb : kind.lightColorRgb
        return AntigravityTheme.RGB(hex).swiftUIColor
    }

    private func fallbackSFSymbol(for kind: FileTypeIconKind) -> String? {
        switch kind {
        case .build: return "hammer.fill"
        case .env: return "key.fill"
        case .lockfile: return "lock.fill"
        case .config: return "gearshape.fill"
        case .csv: return "tablecells.fill"
        case .image: return "photo.fill"
        case .video: return "film.fill"
        case .audio: return "waveform"
        case .archive: return "archivebox.fill"
        case .diff: return "plus.forwardslash.minus"
        case .license: return "checkmark.seal.fill"
        case .pdf: return "doc.richtext.fill"
        default: return nil
        }
    }

    /// Detects Go module manifest files (`go.mod`, `go.sum`, `go.work`, `go.work.sum`) for Board 004's `#EC407A` icon.
    public static func matchesGoModuleFile(_ rawPath: String) -> Bool {
        var cleaned = rawPath.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix("@") {
            cleaned = String(cleaned.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        if let hash = cleaned.firstIndex(of: "#") {
            cleaned = String(cleaned[..<hash])
        }
        if let query = cleaned.firstIndex(of: "?") {
            cleaned = String(cleaned[..<query])
        }
        let fileName = cleaned
            .replacingOccurrences(of: "\\", with: "/")
            .split(separator: "/")
            .last
            .map { String($0).lowercased() } ?? cleaned.lowercased()
        return fileName == "go.mod" || fileName == "go.sum" || fileName == "go.work" || fileName == "go.work.sum"
    }
}

/// Convenience `34×28pt` neutral capsule file-icon carrier for Board 004 & Board 005 iOS list rows & stream cards.
public struct PocketIonFileIconCapsule: View {
    public let path: String?
    public let kind: FileTypeIconKind?
    public let isDirectory: Bool
    public let glyphSize: CGFloat

    public init(
        path: String,
        isDirectory: Bool = false,
        glyphSize: CGFloat = PocketIonMetrics.FileIcon.glyphPt
    ) {
        self.path = path
        self.kind = nil
        self.isDirectory = isDirectory
        self.glyphSize = glyphSize
    }

    public init(
        kind: FileTypeIconKind,
        glyphSize: CGFloat = PocketIonMetrics.FileIcon.glyphPt
    ) {
        self.path = nil
        self.kind = kind
        self.isDirectory = (kind == .folder)
        self.glyphSize = glyphSize
    }

    public var body: some View {
        if let path {
            AntigravityFileIconView(
                path: path,
                isDirectory: isDirectory,
                size: glyphSize,
                style: .neutralCapsule
            )
        } else {
            AntigravityFileIconView(
                kind: kind ?? .generic,
                size: glyphSize,
                style: .neutralCapsule
            )
        }
    }
}
