import SwiftUI

/// Pre-baked MIT Material Icon Theme vector paths for PocketIon v2 (`004_v2_文件类型图标_Material_Icon_Theme_MIT`).
///
/// Attribution: `material-extensions/vscode-material-icon-theme` (MIT License).
/// Pure SwiftUI `Path` geometry — zero runtime SVG parsing overhead, 100% extension-safe
/// (compiled cleanly in App, Live Activity, and Share Extension targets with zero `UIApplication.shared`).
public enum PocketIonMaterialFileGlyph: String, Sendable, Equatable, Hashable, CaseIterable {
    case go
    case goMod
    case typescript
    case tsx
    case swift
    case kotlin
    case python
    case rust
    case yaml
    case json
    case markdown
    case shell
    case docker
    case protobuf
    case javascript
    case html
    case css
    case vue
    case git
    case sql
    case xml
    case folder
    case neutralDoc
}

/// Vector layer descriptor for a Material Icon Theme file glyph.
public struct PocketIonVectorLayer: Sendable {
    public enum FillStyle: Sendable {
        case solidRGB(UInt32)
        case kotlinGradient
        case neutralInk
    }

    public let fill: FillStyle
    public let useEvenOdd: Bool
    public let buildPath: @Sendable () -> Path

    public init(fill: FillStyle, useEvenOdd: Bool = false, buildPath: @escaping @Sendable () -> Path) {
        self.fill = fill
        self.useEvenOdd = useEvenOdd
        self.buildPath = buildPath
    }
}

/// Renders a single pre-baked MIT Material Icon Theme glyph with authentic library colors.
public struct PocketIonMaterialFileGlyphView: View {
    public let glyph: PocketIonMaterialFileGlyph
    public let size: CGFloat
    public let neutralColor: Color

    public init(
        glyph: PocketIonMaterialFileGlyph,
        size: CGFloat = PocketIonMetrics.FileIcon.glyphPt,
        neutralColor: Color = AntigravityTheme.inkSecondary
    ) {
        self.glyph = glyph
        self.size = size
        self.neutralColor = neutralColor
    }

    public var body: some View {
        let spec = glyph.vectorSpec
        Canvas { context, canvasSize in
            let vb = spec.viewBox
            guard vb.width > 0, vb.height > 0 else { return }
            let scale = min(canvasSize.width / vb.width, canvasSize.height / vb.height)
            let scaledW = vb.width * scale
            let scaledH = vb.height * scale
            let dx = (canvasSize.width - scaledW) * 0.5 - vb.minX * scale
            let dy = (canvasSize.height - scaledH) * 0.5 - vb.minY * scale
            let transform = CGAffineTransform(translationX: dx, y: dy).scaledBy(x: scale, y: scale)

            for layer in spec.layers {
                let path = layer.buildPath().applying(transform)
                let fillStyle = FillStyle(eoFill: layer.useEvenOdd)
                switch layer.fill {
                case .solidRGB(let hex):
                    context.fill(path, with: .color(AntigravityTheme.RGB(hex).swiftUIColor), style: fillStyle)
                case .kotlinGradient:
                    let gradient = Gradient(stops: [
                        .init(color: AntigravityTheme.RGB(0x7C4DFF).swiftUIColor, location: 0.0),
                        .init(color: AntigravityTheme.RGB(0xD500F9).swiftUIColor, location: 0.5),
                        .init(color: AntigravityTheme.RGB(0xEF5350).swiftUIColor, location: 1.0),
                    ])
                    let start = CGPoint(x: 2.975, y: 21.024).applying(transform)
                    let end = CGPoint(x: 21.025, y: 2.976).applying(transform)
                    context.fill(path, with: .linearGradient(gradient, startPoint: start, endPoint: end), style: fillStyle)
                case .neutralInk:
                    context.fill(path, with: .color(neutralColor), style: fillStyle)
                }
            }
        }
        .frame(width: glyph.opticalWidth(for: size), height: size)
        .accessibilityHidden(true)
    }
}

public struct PocketIonVectorSpec: Sendable {
    public let viewBox: CGRect
    public let layers: [PocketIonVectorLayer]
}

public extension PocketIonMaterialFileGlyph {
    /// Go's wide wordmark (`32×14`) is a third wider than the other icons (`24×10.5` in the `34×28` capsule),
    /// as on every board that draws it (`v2-ios-diff-review`, `v2-ios-mention`).
    func opticalWidth(for size: CGFloat) -> CGFloat {
        switch self {
        case .go, .goMod:
            return round(size * 4 / 3)
        default:
            return size
        }
    }

    var vectorSpec: PocketIonVectorSpec {
        switch self {
        case .go: return Self.goSpec
        case .goMod: return Self.goModSpec
        case .typescript: return Self.typescriptSpec
        case .tsx: return Self.tsxSpec
        case .swift: return Self.swiftSpec
        case .kotlin: return Self.kotlinSpec
        case .python: return Self.pythonSpec
        case .rust: return Self.rustSpec
        case .yaml: return Self.yamlSpec
        case .json: return Self.jsonSpec
        case .markdown: return Self.markdownSpec
        case .shell: return Self.shellSpec
        case .docker: return Self.dockerSpec
        case .protobuf: return Self.protobufSpec
        case .javascript: return Self.javascriptSpec
        case .html: return Self.htmlSpec
        case .css: return Self.cssSpec
        case .vue: return Self.vueSpec
        case .git: return Self.gitSpec
        case .sql: return Self.sqlSpec
        case .xml: return Self.xmlSpec
        case .folder: return Self.folderSpec
        case .neutralDoc: return Self.neutralDocSpec
        }
    }
}

private extension PocketIonMaterialFileGlyph {
    static let goSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 9.5, width: 32, height: 14),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x00ACC1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2, y: 12))
                p.addLine(to: CGPoint(x: 6, y: 12))
                p.addLine(to: CGPoint(x: 6, y: 14))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.closeSubpath()
                p.move(to: CGPoint(x: 0, y: 16))
                p.addLine(to: CGPoint(x: 6, y: 16))
                p.addLine(to: CGPoint(x: 6, y: 18))
                p.addLine(to: CGPoint(x: 0, y: 18))
                p.closeSubpath()
                p.move(to: CGPoint(x: 4, y: 20))
                p.addLine(to: CGPoint(x: 6, y: 20))
                p.addLine(to: CGPoint(x: 6, y: 22))
                p.addLine(to: CGPoint(x: 4, y: 22))
                p.closeSubpath()
                p.move(to: CGPoint(x: 20.954, y: 15))
                p.addLine(to: CGPoint(x: 14, y: 15))
                p.addLine(to: CGPoint(x: 14, y: 18))
                p.addLine(to: CGPoint(x: 17.239, y: 18))
                p.addCurve(to: CGPoint(x: 13.708, y: 20), control1: CGPoint(x: 16.456, y: 19.2), control2: CGPoint(x: 15.14, y: 19.945))
                p.addCurve(to: CGPoint(x: 11.655, y: 19.142), control1: CGPoint(x: 12.931, y: 20.029), control2: CGPoint(x: 12.18, y: 19.715))
                p.addCurve(to: CGPoint(x: 11.027, y: 16.862), control1: CGPoint(x: 11.127, y: 18.508), control2: CGPoint(x: 10.898, y: 17.677))
                p.addCurve(to: CGPoint(x: 15.292, y: 13), control1: CGPoint(x: 11.338, y: 14.718), control2: CGPoint(x: 13.128, y: 13.097))
                p.addCurve(to: CGPoint(x: 17.041, y: 13.584), control1: CGPoint(x: 15.925, y: 12.986), control2: CGPoint(x: 16.543, y: 13.192))
                p.addLine(to: CGPoint(x: 20.003, y: 12.399))
                p.addCurve(to: CGPoint(x: 15.292, y: 10), control1: CGPoint(x: 18.933, y: 10.862), control2: CGPoint(x: 17.165, y: 9.961))
                p.addCurve(to: CGPoint(x: 8.049, y: 16.5), control1: CGPoint(x: 11.613, y: 10.104), control2: CGPoint(x: 8.549, y: 12.854))
                p.addCurve(to: CGPoint(x: 9.358, y: 21.074), control1: CGPoint(x: 7.786, y: 18.143), control2: CGPoint(x: 8.266, y: 19.818))
                p.addCurve(to: CGPoint(x: 13.708, y: 23), control1: CGPoint(x: 10.451, y: 22.329), control2: CGPoint(x: 12.044, y: 23.034))
                p.addCurve(to: CGPoint(x: 20.951, y: 16.5), control1: CGPoint(x: 17.387, y: 22.896), control2: CGPoint(x: 20.451, y: 20.146))
                p.addCurve(to: CGPoint(x: 20.954, y: 15), control1: CGPoint(x: 21.011, y: 16.002), control2: CGPoint(x: 21.012, y: 15.498))
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x00ACC1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 26.292, y: 10))
                p.addCurve(to: CGPoint(x: 19.049, y: 16.5), control1: CGPoint(x: 22.613, y: 10.104), control2: CGPoint(x: 19.549, y: 12.854))
                p.addCurve(to: CGPoint(x: 20.358, y: 21.074), control1: CGPoint(x: 18.786, y: 18.143), control2: CGPoint(x: 19.266, y: 19.818))
                p.addCurve(to: CGPoint(x: 24.708, y: 23), control1: CGPoint(x: 21.451, y: 22.329), control2: CGPoint(x: 23.044, y: 23.034))
                p.addCurve(to: CGPoint(x: 31.951, y: 16.5), control1: CGPoint(x: 28.387, y: 22.896), control2: CGPoint(x: 31.451, y: 20.146))
                p.addCurve(to: CGPoint(x: 30.642, y: 11.926), control1: CGPoint(x: 32.214, y: 14.857), control2: CGPoint(x: 31.734, y: 13.182))
                p.addCurve(to: CGPoint(x: 26.292, y: 10), control1: CGPoint(x: 29.549, y: 10.671), control2: CGPoint(x: 27.956, y: 9.966))
                p.move(to: CGPoint(x: 28.973, y: 16.137))
                p.addCurve(to: CGPoint(x: 24.708, y: 20), control1: CGPoint(x: 28.662, y: 18.281), control2: CGPoint(x: 26.872, y: 19.902))
                p.addCurve(to: CGPoint(x: 22.655, y: 19.142), control1: CGPoint(x: 23.931, y: 20.029), control2: CGPoint(x: 23.18, y: 19.715))
                p.addCurve(to: CGPoint(x: 22.027, y: 16.862), control1: CGPoint(x: 22.127, y: 18.508), control2: CGPoint(x: 21.898, y: 17.677))
                p.addCurve(to: CGPoint(x: 26.292, y: 13), control1: CGPoint(x: 22.338, y: 14.718), control2: CGPoint(x: 24.128, y: 13.097))
                p.addCurve(to: CGPoint(x: 28.345, y: 13.858), control1: CGPoint(x: 27.069, y: 12.971), control2: CGPoint(x: 27.82, y: 13.285))
                p.addCurve(to: CGPoint(x: 28.973, y: 16.138), control1: CGPoint(x: 28.873, y: 14.492), control2: CGPoint(x: 29.102, y: 15.323))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let goModSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 9.5, width: 32, height: 14),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xEC407A), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2, y: 12))
                p.addLine(to: CGPoint(x: 6, y: 12))
                p.addLine(to: CGPoint(x: 6, y: 14))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.closeSubpath()
                p.move(to: CGPoint(x: 0, y: 16))
                p.addLine(to: CGPoint(x: 6, y: 16))
                p.addLine(to: CGPoint(x: 6, y: 18))
                p.addLine(to: CGPoint(x: 0, y: 18))
                p.closeSubpath()
                p.move(to: CGPoint(x: 4, y: 20))
                p.addLine(to: CGPoint(x: 6, y: 20))
                p.addLine(to: CGPoint(x: 6, y: 22))
                p.addLine(to: CGPoint(x: 4, y: 22))
                p.closeSubpath()
                p.move(to: CGPoint(x: 20.954, y: 15))
                p.addLine(to: CGPoint(x: 14, y: 15))
                p.addLine(to: CGPoint(x: 14, y: 18))
                p.addLine(to: CGPoint(x: 17.239, y: 18))
                p.addCurve(to: CGPoint(x: 13.708, y: 20), control1: CGPoint(x: 16.456, y: 19.2), control2: CGPoint(x: 15.14, y: 19.945))
                p.addCurve(to: CGPoint(x: 11.655, y: 19.142), control1: CGPoint(x: 12.931, y: 20.029), control2: CGPoint(x: 12.18, y: 19.715))
                p.addCurve(to: CGPoint(x: 11.027, y: 16.862), control1: CGPoint(x: 11.127, y: 18.508), control2: CGPoint(x: 10.898, y: 17.677))
                p.addCurve(to: CGPoint(x: 15.292, y: 13), control1: CGPoint(x: 11.338, y: 14.718), control2: CGPoint(x: 13.128, y: 13.097))
                p.addCurve(to: CGPoint(x: 17.041, y: 13.584), control1: CGPoint(x: 15.925, y: 12.986), control2: CGPoint(x: 16.543, y: 13.192))
                p.addLine(to: CGPoint(x: 20.003, y: 12.399))
                p.addCurve(to: CGPoint(x: 15.292, y: 10), control1: CGPoint(x: 18.933, y: 10.862), control2: CGPoint(x: 17.165, y: 9.961))
                p.addCurve(to: CGPoint(x: 8.049, y: 16.5), control1: CGPoint(x: 11.613, y: 10.104), control2: CGPoint(x: 8.549, y: 12.854))
                p.addCurve(to: CGPoint(x: 9.358, y: 21.074), control1: CGPoint(x: 7.786, y: 18.143), control2: CGPoint(x: 8.266, y: 19.818))
                p.addCurve(to: CGPoint(x: 13.708, y: 23), control1: CGPoint(x: 10.451, y: 22.329), control2: CGPoint(x: 12.044, y: 23.034))
                p.addCurve(to: CGPoint(x: 20.951, y: 16.5), control1: CGPoint(x: 17.387, y: 22.896), control2: CGPoint(x: 20.451, y: 20.146))
                p.addCurve(to: CGPoint(x: 20.954, y: 15), control1: CGPoint(x: 21.011, y: 16.002), control2: CGPoint(x: 21.012, y: 15.498))
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0xEC407A), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 26.292, y: 10))
                p.addCurve(to: CGPoint(x: 19.049, y: 16.5), control1: CGPoint(x: 22.613, y: 10.104), control2: CGPoint(x: 19.549, y: 12.854))
                p.addCurve(to: CGPoint(x: 20.358, y: 21.074), control1: CGPoint(x: 18.786, y: 18.143), control2: CGPoint(x: 19.266, y: 19.818))
                p.addCurve(to: CGPoint(x: 24.708, y: 23), control1: CGPoint(x: 21.451, y: 22.329), control2: CGPoint(x: 23.044, y: 23.034))
                p.addCurve(to: CGPoint(x: 31.951, y: 16.5), control1: CGPoint(x: 28.387, y: 22.896), control2: CGPoint(x: 31.451, y: 20.146))
                p.addCurve(to: CGPoint(x: 30.642, y: 11.926), control1: CGPoint(x: 32.214, y: 14.857), control2: CGPoint(x: 31.734, y: 13.182))
                p.addCurve(to: CGPoint(x: 26.292, y: 10), control1: CGPoint(x: 29.549, y: 10.671), control2: CGPoint(x: 27.956, y: 9.966))
                p.move(to: CGPoint(x: 28.973, y: 16.137))
                p.addCurve(to: CGPoint(x: 24.708, y: 20), control1: CGPoint(x: 28.662, y: 18.281), control2: CGPoint(x: 26.872, y: 19.902))
                p.addCurve(to: CGPoint(x: 22.655, y: 19.142), control1: CGPoint(x: 23.931, y: 20.029), control2: CGPoint(x: 23.18, y: 19.715))
                p.addCurve(to: CGPoint(x: 22.027, y: 16.862), control1: CGPoint(x: 22.127, y: 18.508), control2: CGPoint(x: 21.898, y: 17.677))
                p.addCurve(to: CGPoint(x: 26.292, y: 13), control1: CGPoint(x: 22.338, y: 14.718), control2: CGPoint(x: 24.128, y: 13.097))
                p.addCurve(to: CGPoint(x: 28.345, y: 13.858), control1: CGPoint(x: 27.069, y: 12.971), control2: CGPoint(x: 27.82, y: 13.285))
                p.addCurve(to: CGPoint(x: 28.973, y: 16.138), control1: CGPoint(x: 28.873, y: 14.492), control2: CGPoint(x: 29.102, y: 15.323))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let typescriptSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 16, height: 16),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2, y: 2))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 2))
                p.closeSubpath()
                p.move(to: CGPoint(x: 6, y: 8))
                p.addLine(to: CGPoint(x: 9, y: 8))
                p.addLine(to: CGPoint(x: 9, y: 9))
                p.addLine(to: CGPoint(x: 8, y: 9))
                p.addLine(to: CGPoint(x: 8, y: 13))
                p.addLine(to: CGPoint(x: 7, y: 13))
                p.addLine(to: CGPoint(x: 7, y: 9))
                p.addLine(to: CGPoint(x: 6, y: 9))
                p.closeSubpath()
                p.move(to: CGPoint(x: 11, y: 8))
                p.addLine(to: CGPoint(x: 13, y: 8))
                p.addLine(to: CGPoint(x: 13, y: 9))
                p.addLine(to: CGPoint(x: 11, y: 9))
                p.addLine(to: CGPoint(x: 11, y: 10))
                p.addLine(to: CGPoint(x: 12, y: 10))
                p.addCurve(to: CGPoint(x: 13, y: 11), control1: CGPoint(x: 12.552, y: 10.002), control2: CGPoint(x: 12.998, y: 10.448))
                p.addLine(to: CGPoint(x: 13, y: 12))
                p.addCurve(to: CGPoint(x: 12, y: 13), control1: CGPoint(x: 12.998, y: 12.552), control2: CGPoint(x: 12.552, y: 12.998))
                p.addLine(to: CGPoint(x: 10, y: 13))
                p.addLine(to: CGPoint(x: 10, y: 12))
                p.addLine(to: CGPoint(x: 12, y: 12))
                p.addLine(to: CGPoint(x: 12, y: 11))
                p.addLine(to: CGPoint(x: 11, y: 11))
                p.addCurve(to: CGPoint(x: 10, y: 10), control1: CGPoint(x: 10.448, y: 10.998), control2: CGPoint(x: 10.002, y: 10.552))
                p.addLine(to: CGPoint(x: 10, y: 9))
                p.addCurve(to: CGPoint(x: 11, y: 8), control1: CGPoint(x: 10.002, y: 8.448), control2: CGPoint(x: 10.448, y: 8.002))
                return p
            },
        ]
    )

    static let tsxSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 32, height: 32),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 16, y: 12))
                p.addCurve(to: CGPoint(x: 28, y: 16), control1: CGPoint(x: 23.444, y: 12), control2: CGPoint(x: 28, y: 14.59))
                p.addCurve(to: CGPoint(x: 16, y: 20), control1: CGPoint(x: 28, y: 17.41), control2: CGPoint(x: 23.444, y: 20))
                p.addCurve(to: CGPoint(x: 4, y: 16), control1: CGPoint(x: 8.556, y: 20), control2: CGPoint(x: 4, y: 17.41))
                p.addCurve(to: CGPoint(x: 16, y: 12), control1: CGPoint(x: 4, y: 14.59), control2: CGPoint(x: 8.556, y: 12))
                p.move(to: CGPoint(x: 16, y: 10))
                p.addCurve(to: CGPoint(x: 2, y: 16), control1: CGPoint(x: 8.268, y: 10), control2: CGPoint(x: 2, y: 12.686))
                p.addCurve(to: CGPoint(x: 16, y: 22), control1: CGPoint(x: 2, y: 19.314), control2: CGPoint(x: 8.268, y: 22))
                p.addCurve(to: CGPoint(x: 30, y: 16), control1: CGPoint(x: 23.732, y: 22), control2: CGPoint(x: 30, y: 19.314))
                p.addCurve(to: CGPoint(x: 16, y: 10), control1: CGPoint(x: 30, y: 12.686), control2: CGPoint(x: 23.732, y: 10))
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 16, y: 14))
                p.addCurve(to: CGPoint(x: 14, y: 16), control1: CGPoint(x: 14.895, y: 14), control2: CGPoint(x: 14, y: 14.895))
                p.addCurve(to: CGPoint(x: 16, y: 18), control1: CGPoint(x: 14, y: 17.105), control2: CGPoint(x: 14.895, y: 18))
                p.addCurve(to: CGPoint(x: 18, y: 16), control1: CGPoint(x: 17.105, y: 18), control2: CGPoint(x: 18, y: 17.105))
                p.addCurve(to: CGPoint(x: 16, y: 14), control1: CGPoint(x: 18, y: 14.895), control2: CGPoint(x: 17.105, y: 14))
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 10.458, y: 5.507))
                p.addCurve(to: CGPoint(x: 19.464, y: 14), control1: CGPoint(x: 12.475, y: 5.507), control2: CGPoint(x: 16.395, y: 8.684))
                p.addCurve(to: CGPoint(x: 22, y: 26.392), control1: CGPoint(x: 23.186, y: 20.447), control2: CGPoint(x: 23.221, y: 25.687))
                p.addCurve(to: CGPoint(x: 21.543, y: 26.492), control1: CGPoint(x: 21.859, y: 26.465), control2: CGPoint(x: 21.701, y: 26.5))
                p.addCurve(to: CGPoint(x: 12.536, y: 18), control1: CGPoint(x: 19.526, y: 26.492), control2: CGPoint(x: 15.605, y: 23.316))
                p.addCurve(to: CGPoint(x: 10, y: 5.608), control1: CGPoint(x: 8.814, y: 11.553), control2: CGPoint(x: 8.779, y: 6.313))
                p.addCurve(to: CGPoint(x: 10.458, y: 5.508), control1: CGPoint(x: 10.141, y: 5.535), control2: CGPoint(x: 10.299, y: 5.5))
                p.move(to: CGPoint(x: 10.457, y: 3.508))
                p.addCurve(to: CGPoint(x: 9, y: 3.875), control1: CGPoint(x: 9.947, y: 3.499), control2: CGPoint(x: 9.444, y: 3.625))
                p.addCurve(to: CGPoint(x: 10.804, y: 19), control1: CGPoint(x: 6.13, y: 5.532), control2: CGPoint(x: 6.938, y: 12.304))
                p.addCurve(to: CGPoint(x: 21.544, y: 28.493), control1: CGPoint(x: 14.088, y: 24.69), control2: CGPoint(x: 18.524, y: 28.493))
                p.addCurve(to: CGPoint(x: 23, y: 28.124), control1: CGPoint(x: 22.053, y: 28.501), control2: CGPoint(x: 22.556, y: 28.374))
                p.addCurve(to: CGPoint(x: 21.196, y: 13), control1: CGPoint(x: 25.87, y: 26.468), control2: CGPoint(x: 25.062, y: 19.696))
                p.addCurve(to: CGPoint(x: 10.456, y: 3.507), control1: CGPoint(x: 17.912, y: 7.31), control2: CGPoint(x: 13.476, y: 3.507))
                p.closeSubpath()
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 21.543, y: 5.507))
                p.addCurve(to: CGPoint(x: 22, y: 5.607), control1: CGPoint(x: 21.701, y: 5.499), control2: CGPoint(x: 21.859, y: 5.534))
                p.addCurve(to: CGPoint(x: 19.464, y: 18), control1: CGPoint(x: 23.221, y: 6.313), control2: CGPoint(x: 23.186, y: 11.553))
                p.addCurve(to: CGPoint(x: 10.457, y: 26.493), control1: CGPoint(x: 16.394, y: 23.316), control2: CGPoint(x: 12.474, y: 26.493))
                p.addCurve(to: CGPoint(x: 10, y: 26.393), control1: CGPoint(x: 10.299, y: 26.501), control2: CGPoint(x: 10.141, y: 26.466))
                p.addCurve(to: CGPoint(x: 12.536, y: 14), control1: CGPoint(x: 8.779, y: 25.686), control2: CGPoint(x: 8.814, y: 20.446))
                p.addCurve(to: CGPoint(x: 21.543, y: 5.507), control1: CGPoint(x: 15.606, y: 8.684), control2: CGPoint(x: 19.526, y: 5.507))
                p.move(to: CGPoint(x: 21.543, y: 3.507))
                p.addCurve(to: CGPoint(x: 10.803, y: 13), control1: CGPoint(x: 18.523, y: 3.507), control2: CGPoint(x: 14.088, y: 7.311))
                p.addCurve(to: CGPoint(x: 9, y: 28.124), control1: CGPoint(x: 6.939, y: 19.696), control2: CGPoint(x: 6.13, y: 26.468))
                p.addCurve(to: CGPoint(x: 10.457, y: 28.493), control1: CGPoint(x: 9.444, y: 28.374), control2: CGPoint(x: 9.947, y: 28.502))
                p.addCurve(to: CGPoint(x: 21.197, y: 19), control1: CGPoint(x: 13.477, y: 28.493), control2: CGPoint(x: 17.912, y: 24.689))
                p.addCurve(to: CGPoint(x: 23, y: 3.876), control1: CGPoint(x: 25.061, y: 12.304), control2: CGPoint(x: 25.87, y: 5.532))
                p.addCurve(to: CGPoint(x: 21.543, y: 3.507), control1: CGPoint(x: 22.556, y: 3.626), control2: CGPoint(x: 22.053, y: 3.498))
                return p
            },
        ]
    )

    static let swiftSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xFF6E40), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 17.087, y: 19.721))
                p.addCurve(to: CGPoint(x: 8.227, y: 19.821), control1: CGPoint(x: 14.727, y: 21.081), control2: CGPoint(x: 11.497, y: 21.221))
                p.addCurve(to: CGPoint(x: 1.997, y: 14.501), control1: CGPoint(x: 5.66, y: 18.719), control2: CGPoint(x: 3.487, y: 16.864))
                p.addCurve(to: CGPoint(x: 4.297, y: 15.901), control1: CGPoint(x: 2.667, y: 15.051), control2: CGPoint(x: 3.457, y: 15.501))
                p.addCurve(to: CGPoint(x: 13.397, y: 15.901), control1: CGPoint(x: 7.667, y: 17.471), control2: CGPoint(x: 11.027, y: 17.361))
                p.addCurve(to: CGPoint(x: 5.027, y: 7.191), control1: CGPoint(x: 10.027, y: 13.311), control2: CGPoint(x: 7.157, y: 9.941))
                p.addCurve(to: CGPoint(x: 3.907, y: 5.681), control1: CGPoint(x: 4.577, y: 6.741), control2: CGPoint(x: 4.247, y: 6.181))
                p.addCurve(to: CGPoint(x: 6.317, y: 4.671), control1: CGPoint(x: 12.187, y: 11.731), control2: CGPoint(x: 11.827, y: 13.271))
                p.addCurve(to: CGPoint(x: 15.747, y: 12.411), control1: CGPoint(x: 11.207, y: 9.611), control2: CGPoint(x: 15.747, y: 12.411))
                p.addCurve(to: CGPoint(x: 16.107, y: 12.631), control1: CGPoint(x: 15.907, y: 12.501), control2: CGPoint(x: 15.997, y: 12.571))
                p.addCurve(to: CGPoint(x: 16.367, y: 11.851), control1: CGPoint(x: 16.207, y: 12.381), control2: CGPoint(x: 16.297, y: 12.121))
                p.addCurve(to: CGPoint(x: 14.287, y: 3.041), control1: CGPoint(x: 17.157, y: 9.001), control2: CGPoint(x: 16.257, y: 5.731))
                p.addCurve(to: CGPoint(x: 20.407, y: 15.281), control1: CGPoint(x: 18.837, y: 5.791), control2: CGPoint(x: 21.537, y: 10.951))
                p.addCurve(to: CGPoint(x: 20.357, y: 15.671), control1: CGPoint(x: 20.377, y: 15.391), control2: CGPoint(x: 20.347, y: 15.501))
                p.addCurve(to: CGPoint(x: 21.707, y: 20.891), control1: CGPoint(x: 22.597, y: 18.501), control2: CGPoint(x: 21.997, y: 21.451))
                p.addCurve(to: CGPoint(x: 17.087, y: 19.721), control1: CGPoint(x: 20.497, y: 18.501), control2: CGPoint(x: 18.227, y: 19.241))
                return p
            },
        ]
    )

    static let kotlinSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .kotlinGradient, useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2.975, y: 2.976))
                p.addLine(to: CGPoint(x: 2.975, y: 21.024))
                p.addLine(to: CGPoint(x: 21.025, y: 21.024))
                p.addLine(to: CGPoint(x: 21.025, y: 20.994))
                p.addLine(to: CGPoint(x: 16.547, y: 16.483))
                p.addLine(to: CGPoint(x: 12.067, y: 11.968))
                p.addLine(to: CGPoint(x: 16.547, y: 7.453))
                p.addLine(to: CGPoint(x: 20.99, y: 2.976))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let pythonSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 9.86, y: 2))
                p.addCurve(to: CGPoint(x: 7, y: 4.86), control1: CGPoint(x: 8.28, y: 2), control2: CGPoint(x: 7, y: 3.28))
                p.addLine(to: CGPoint(x: 7, y: 6.54))
                p.addLine(to: CGPoint(x: 11.29, y: 6.54))
                p.addCurve(to: CGPoint(x: 12, y: 7.5), control1: CGPoint(x: 11.68, y: 6.54), control2: CGPoint(x: 12, y: 7.11))
                p.addLine(to: CGPoint(x: 4.86, y: 7.5))
                p.addCurve(to: CGPoint(x: 2, y: 10.36), control1: CGPoint(x: 3.28, y: 7.5), control2: CGPoint(x: 2, y: 8.78))
                p.addLine(to: CGPoint(x: 2, y: 14.141))
                p.addCurve(to: CGPoint(x: 2.838, y: 16.163), control1: CGPoint(x: 2, y: 14.9), control2: CGPoint(x: 2.301, y: 15.627))
                p.addCurve(to: CGPoint(x: 4.86, y: 17.001), control1: CGPoint(x: 3.374, y: 16.7), control2: CGPoint(x: 4.101, y: 17.001))
                p.addLine(to: CGPoint(x: 6.04, y: 17.001))
                p.addLine(to: CGPoint(x: 6.04, y: 14.321))
                p.addCurve(to: CGPoint(x: 6.871, y: 12.299), control1: CGPoint(x: 6.037, y: 13.563), control2: CGPoint(x: 6.336, y: 12.836))
                p.addCurve(to: CGPoint(x: 8.89, y: 11.461), control1: CGPoint(x: 7.406, y: 11.763), control2: CGPoint(x: 8.132, y: 11.461))
                p.addLine(to: CGPoint(x: 14.14, y: 11.461))
                p.addCurve(to: CGPoint(x: 17, y: 8.61), control1: CGPoint(x: 15.72, y: 11.461), control2: CGPoint(x: 17, y: 10.19))
                p.addLine(to: CGPoint(x: 17, y: 4.86))
                p.addCurve(to: CGPoint(x: 14.14, y: 2), control1: CGPoint(x: 17, y: 3.28), control2: CGPoint(x: 15.72, y: 2))
                p.closeSubpath()
                p.move(to: CGPoint(x: 9.14, y: 3.61))
                p.addCurve(to: CGPoint(x: 9.86, y: 4.32), control1: CGPoint(x: 9.54, y: 3.61), control2: CGPoint(x: 9.86, y: 3.73))
                p.addCurve(to: CGPoint(x: 9.14, y: 5.211), control1: CGPoint(x: 9.86, y: 4.91), control2: CGPoint(x: 9.54, y: 5.211))
                p.addCurve(to: CGPoint(x: 8.43, y: 4.321), control1: CGPoint(x: 8.75, y: 5.211), control2: CGPoint(x: 8.43, y: 4.911))
                p.addCurve(to: CGPoint(x: 9.14, y: 3.61), control1: CGPoint(x: 8.43, y: 3.731), control2: CGPoint(x: 8.75, y: 3.61))
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0xFDD835), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 17.959, y: 7))
                p.addLine(to: CGPoint(x: 17.959, y: 9.68))
                p.addCurve(to: CGPoint(x: 17.127, y: 11.701), control1: CGPoint(x: 17.961, y: 10.437), control2: CGPoint(x: 17.662, y: 11.165))
                p.addCurve(to: CGPoint(x: 15.109, y: 12.539), control1: CGPoint(x: 16.593, y: 12.238), control2: CGPoint(x: 15.866, y: 12.539))
                p.addLine(to: CGPoint(x: 9.86, y: 12.539))
                p.addCurve(to: CGPoint(x: 7.838, y: 13.37), control1: CGPoint(x: 9.102, y: 12.536), control2: CGPoint(x: 8.375, y: 12.835))
                p.addCurve(to: CGPoint(x: 7, y: 15.389), control1: CGPoint(x: 7.302, y: 13.905), control2: CGPoint(x: 7, y: 14.631))
                p.addLine(to: CGPoint(x: 7, y: 19.139))
                p.addCurve(to: CGPoint(x: 9.86, y: 21.999), control1: CGPoint(x: 7, y: 20.719), control2: CGPoint(x: 8.28, y: 21.999))
                p.addLine(to: CGPoint(x: 14.14, y: 21.999))
                p.addCurve(to: CGPoint(x: 17, y: 19.14), control1: CGPoint(x: 15.719, y: 21.999), control2: CGPoint(x: 16.999, y: 20.719))
                p.addLine(to: CGPoint(x: 17, y: 17.46))
                p.addLine(to: CGPoint(x: 12.709, y: 17.46))
                p.addCurve(to: CGPoint(x: 12, y: 16.5), control1: CGPoint(x: 12.319, y: 17.46), control2: CGPoint(x: 12, y: 16.89))
                p.addLine(to: CGPoint(x: 19.14, y: 16.5))
                p.addCurve(to: CGPoint(x: 22, y: 13.64), control1: CGPoint(x: 20.72, y: 16.5), control2: CGPoint(x: 22, y: 15.22))
                p.addLine(to: CGPoint(x: 22, y: 9.86))
                p.addCurve(to: CGPoint(x: 19.14, y: 7), control1: CGPoint(x: 22, y: 8.28), control2: CGPoint(x: 20.72, y: 7))
                p.closeSubpath()
                p.move(to: CGPoint(x: 8.32, y: 11.513))
                p.addLine(to: CGPoint(x: 8.316, y: 11.517))
                p.addLine(to: CGPoint(x: 8.354, y: 11.513))
                p.closeSubpath()
                p.move(to: CGPoint(x: 14.86, y: 18.789))
                p.addCurve(to: CGPoint(x: 15.57, y: 19.679), control1: CGPoint(x: 15.25, y: 18.789), control2: CGPoint(x: 15.57, y: 19.089))
                p.addCurve(to: CGPoint(x: 15.362, y: 20.181), control1: CGPoint(x: 15.57, y: 19.867), control2: CGPoint(x: 15.495, y: 20.048))
                p.addCurve(to: CGPoint(x: 14.86, y: 20.389), control1: CGPoint(x: 15.229, y: 20.314), control2: CGPoint(x: 15.048, y: 20.389))
                p.addCurve(to: CGPoint(x: 14.14, y: 19.679), control1: CGPoint(x: 14.46, y: 20.389), control2: CGPoint(x: 14.14, y: 20.269))
                p.addCurve(to: CGPoint(x: 14.86, y: 18.789), control1: CGPoint(x: 14.14, y: 19.089), control2: CGPoint(x: 14.46, y: 18.789))
                return p
            },
        ]
    )

    static let rustSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 32, height: 32),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xFF7043), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 30, y: 12))
                p.addLine(to: CGPoint(x: 26, y: 10))
                p.addLine(to: CGPoint(x: 26, y: 6))
                p.addLine(to: CGPoint(x: 22, y: 6))
                p.addLine(to: CGPoint(x: 20, y: 2))
                p.addLine(to: CGPoint(x: 16, y: 4))
                p.addLine(to: CGPoint(x: 12, y: 2))
                p.addLine(to: CGPoint(x: 10, y: 6))
                p.addLine(to: CGPoint(x: 6, y: 6))
                p.addLine(to: CGPoint(x: 6, y: 10))
                p.addLine(to: CGPoint(x: 2, y: 12))
                p.addLine(to: CGPoint(x: 4, y: 16))
                p.addLine(to: CGPoint(x: 2, y: 20))
                p.addLine(to: CGPoint(x: 6, y: 22))
                p.addLine(to: CGPoint(x: 6, y: 26))
                p.addLine(to: CGPoint(x: 10, y: 26))
                p.addLine(to: CGPoint(x: 12, y: 30))
                p.addLine(to: CGPoint(x: 16, y: 28))
                p.addLine(to: CGPoint(x: 20, y: 30))
                p.addLine(to: CGPoint(x: 22, y: 26))
                p.addLine(to: CGPoint(x: 26, y: 26))
                p.addLine(to: CGPoint(x: 26, y: 22))
                p.addLine(to: CGPoint(x: 30, y: 20))
                p.addLine(to: CGPoint(x: 28, y: 16))
                p.closeSubpath()
                p.move(to: CGPoint(x: 6, y: 16))
                p.addCurve(to: CGPoint(x: 6.842, y: 12), control1: CGPoint(x: 5.999, y: 14.623), control2: CGPoint(x: 6.286, y: 13.26))
                p.addLine(to: CGPoint(x: 10, y: 12))
                p.addLine(to: CGPoint(x: 10, y: 20))
                p.addLine(to: CGPoint(x: 6.842, y: 20))
                p.addCurve(to: CGPoint(x: 6, y: 16), control1: CGPoint(x: 6.286, y: 18.74), control2: CGPoint(x: 5.999, y: 17.377))
                p.move(to: CGPoint(x: 16, y: 26))
                p.addCurve(to: CGPoint(x: 8.022, y: 22), control1: CGPoint(x: 12.859, y: 25.996), control2: CGPoint(x: 9.904, y: 24.514))
                p.addLine(to: CGPoint(x: 16, y: 22))
                p.addLine(to: CGPoint(x: 16, y: 20))
                p.addLine(to: CGPoint(x: 14, y: 20))
                p.addLine(to: CGPoint(x: 14, y: 18))
                p.addLine(to: CGPoint(x: 18, y: 18))
                p.addCurve(to: CGPoint(x: 19.179, y: 21.37), control1: CGPoint(x: 18.819, y: 18.819), control2: CGPoint(x: 18.297, y: 20.308))
                p.addCurve(to: CGPoint(x: 20.639, y: 22), control1: CGPoint(x: 19.549, y: 21.784), control2: CGPoint(x: 20.083, y: 22.015))
                p.addLine(to: CGPoint(x: 23.979, y: 22))
                p.addCurve(to: CGPoint(x: 16, y: 26), control1: CGPoint(x: 22.097, y: 24.515), control2: CGPoint(x: 19.141, y: 25.997))
                p.move(to: CGPoint(x: 14, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 12))
                p.addLine(to: CGPoint(x: 18, y: 12))
                p.addCurve(to: CGPoint(x: 19, y: 13), control1: CGPoint(x: 18.552, y: 12), control2: CGPoint(x: 19, y: 12.448))
                p.addCurve(to: CGPoint(x: 18, y: 14), control1: CGPoint(x: 19, y: 13.552), control2: CGPoint(x: 18.552, y: 14))
                p.closeSubpath()
                p.move(to: CGPoint(x: 25.158, y: 20))
                p.addLine(to: CGPoint(x: 24, y: 20))
                p.addCurve(to: CGPoint(x: 22, y: 18), control1: CGPoint(x: 22.897, y: 19.997), control2: CGPoint(x: 22.003, y: 19.103))
                p.addCurve(to: CGPoint(x: 20, y: 16), control1: CGPoint(x: 22, y: 16.895), control2: CGPoint(x: 21.105, y: 16))
                p.addCurve(to: CGPoint(x: 23, y: 13), control1: CGPoint(x: 21.657, y: 16), control2: CGPoint(x: 23, y: 14.657))
                p.addQuadCurve(to: CGPoint(x: 22.996, y: 12.839), control: CGPoint(x: 23, y: 12.92))
                p.addCurve(to: CGPoint(x: 19.83, y: 10), control1: CGPoint(x: 22.851, y: 11.207), control2: CGPoint(x: 21.468, y: 9.967))
                p.addLine(to: CGPoint(x: 8.022, y: 10))
                p.addCurve(to: CGPoint(x: 21.046, y: 7.364), control1: CGPoint(x: 11.064, y: 5.941), control2: CGPoint(x: 16.665, y: 4.807))
                p.addCurve(to: CGPoint(x: 25.158, y: 20), control1: CGPoint(x: 25.427, y: 9.92), control2: CGPoint(x: 27.196, y: 15.355))
                return p
            },
        ]
    )

    static let yamlSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xFF5252), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 13, y: 9))
                p.addLine(to: CGPoint(x: 18.5, y: 9))
                p.addLine(to: CGPoint(x: 13, y: 3.5))
                p.closeSubpath()
                p.move(to: CGPoint(x: 6, y: 2))
                p.addLine(to: CGPoint(x: 14, y: 2))
                p.addLine(to: CGPoint(x: 20, y: 8))
                p.addLine(to: CGPoint(x: 20, y: 20))
                p.addCurve(to: CGPoint(x: 18, y: 22), control1: CGPoint(x: 20, y: 21.1), control2: CGPoint(x: 19.1, y: 22))
                p.addLine(to: CGPoint(x: 6, y: 22))
                p.addCurve(to: CGPoint(x: 4, y: 20), control1: CGPoint(x: 4.9, y: 22), control2: CGPoint(x: 4, y: 21.1))
                p.addLine(to: CGPoint(x: 4, y: 4))
                p.addCurve(to: CGPoint(x: 6, y: 2), control1: CGPoint(x: 4, y: 2.9), control2: CGPoint(x: 4.9, y: 2))
                p.move(to: CGPoint(x: 18, y: 18))
                p.addLine(to: CGPoint(x: 18, y: 16))
                p.addLine(to: CGPoint(x: 9, y: 16))
                p.addLine(to: CGPoint(x: 9, y: 18))
                p.closeSubpath()
                p.move(to: CGPoint(x: 14, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 12))
                p.addLine(to: CGPoint(x: 6, y: 12))
                p.addLine(to: CGPoint(x: 6, y: 14))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let jsonSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: -960, width: 960, height: 960),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xF9A825), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 560, y: -160))
                p.addLine(to: CGPoint(x: 560, y: -240))
                p.addLine(to: CGPoint(x: 680, y: -240))
                p.addQuadCurve(to: CGPoint(x: 708.5, y: -251.5), control: CGPoint(x: 697, y: -240))
                p.addQuadCurve(to: CGPoint(x: 720, y: -280), control: CGPoint(x: 720, y: -263))
                p.addLine(to: CGPoint(x: 720, y: -360))
                p.addQuadCurve(to: CGPoint(x: 742, y: -429), control: CGPoint(x: 720, y: -398))
                p.addQuadCurve(to: CGPoint(x: 800, y: -473), control: CGPoint(x: 764, y: -460))
                p.addLine(to: CGPoint(x: 800, y: -487))
                p.addQuadCurve(to: CGPoint(x: 742, y: -531), control: CGPoint(x: 764, y: -500))
                p.addQuadCurve(to: CGPoint(x: 720, y: -600), control: CGPoint(x: 720, y: -562))
                p.addLine(to: CGPoint(x: 720, y: -680))
                p.addQuadCurve(to: CGPoint(x: 708.5, y: -708.5), control: CGPoint(x: 720, y: -697))
                p.addQuadCurve(to: CGPoint(x: 680, y: -720), control: CGPoint(x: 697, y: -720))
                p.addLine(to: CGPoint(x: 560, y: -720))
                p.addLine(to: CGPoint(x: 560, y: -800))
                p.addLine(to: CGPoint(x: 680, y: -800))
                p.addQuadCurve(to: CGPoint(x: 765, y: -765), control: CGPoint(x: 730, y: -800))
                p.addQuadCurve(to: CGPoint(x: 800, y: -680), control: CGPoint(x: 800, y: -730))
                p.addLine(to: CGPoint(x: 800, y: -600))
                p.addQuadCurve(to: CGPoint(x: 811.5, y: -571.5), control: CGPoint(x: 800, y: -583))
                p.addQuadCurve(to: CGPoint(x: 840, y: -560), control: CGPoint(x: 823, y: -560))
                p.addLine(to: CGPoint(x: 880, y: -560))
                p.addLine(to: CGPoint(x: 880, y: -400))
                p.addLine(to: CGPoint(x: 840, y: -400))
                p.addQuadCurve(to: CGPoint(x: 811.5, y: -388.5), control: CGPoint(x: 823, y: -400))
                p.addQuadCurve(to: CGPoint(x: 800, y: -360), control: CGPoint(x: 800, y: -377))
                p.addLine(to: CGPoint(x: 800, y: -280))
                p.addQuadCurve(to: CGPoint(x: 765, y: -195), control: CGPoint(x: 800, y: -230))
                p.addQuadCurve(to: CGPoint(x: 680, y: -160), control: CGPoint(x: 730, y: -160))
                p.closeSubpath()
                p.move(to: CGPoint(x: 280, y: -160))
                p.addQuadCurve(to: CGPoint(x: 195, y: -195), control: CGPoint(x: 230, y: -160))
                p.addQuadCurve(to: CGPoint(x: 160, y: -280), control: CGPoint(x: 160, y: -230))
                p.addLine(to: CGPoint(x: 160, y: -360))
                p.addQuadCurve(to: CGPoint(x: 148.5, y: -388.5), control: CGPoint(x: 160, y: -377))
                p.addQuadCurve(to: CGPoint(x: 120, y: -400), control: CGPoint(x: 137, y: -400))
                p.addLine(to: CGPoint(x: 80, y: -400))
                p.addLine(to: CGPoint(x: 80, y: -560))
                p.addLine(to: CGPoint(x: 120, y: -560))
                p.addQuadCurve(to: CGPoint(x: 148.5, y: -571.5), control: CGPoint(x: 137, y: -560))
                p.addQuadCurve(to: CGPoint(x: 160, y: -600), control: CGPoint(x: 160, y: -583))
                p.addLine(to: CGPoint(x: 160, y: -680))
                p.addQuadCurve(to: CGPoint(x: 195, y: -765), control: CGPoint(x: 160, y: -730))
                p.addQuadCurve(to: CGPoint(x: 280, y: -800), control: CGPoint(x: 230, y: -800))
                p.addLine(to: CGPoint(x: 400, y: -800))
                p.addLine(to: CGPoint(x: 400, y: -720))
                p.addLine(to: CGPoint(x: 280, y: -720))
                p.addQuadCurve(to: CGPoint(x: 251.5, y: -708.5), control: CGPoint(x: 263, y: -720))
                p.addQuadCurve(to: CGPoint(x: 240, y: -680), control: CGPoint(x: 240, y: -697))
                p.addLine(to: CGPoint(x: 240, y: -600))
                p.addQuadCurve(to: CGPoint(x: 218, y: -531), control: CGPoint(x: 240, y: -562))
                p.addQuadCurve(to: CGPoint(x: 160, y: -487), control: CGPoint(x: 196, y: -500))
                p.addLine(to: CGPoint(x: 160, y: -473))
                p.addQuadCurve(to: CGPoint(x: 218, y: -429), control: CGPoint(x: 196, y: -460))
                p.addQuadCurve(to: CGPoint(x: 240, y: -360), control: CGPoint(x: 240, y: -398))
                p.addLine(to: CGPoint(x: 240, y: -280))
                p.addQuadCurve(to: CGPoint(x: 251.5, y: -251.5), control: CGPoint(x: 240, y: -263))
                p.addQuadCurve(to: CGPoint(x: 280, y: -240), control: CGPoint(x: 263, y: -240))
                p.addLine(to: CGPoint(x: 400, y: -240))
                p.addLine(to: CGPoint(x: 400, y: -160))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let markdownSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 32, height: 32),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x42A5F5), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 14, y: 10))
                p.addLine(to: CGPoint(x: 10, y: 13.5))
                p.addLine(to: CGPoint(x: 6, y: 10))
                p.addLine(to: CGPoint(x: 4, y: 10))
                p.addLine(to: CGPoint(x: 4, y: 22))
                p.addLine(to: CGPoint(x: 8, y: 22))
                p.addLine(to: CGPoint(x: 8, y: 16))
                p.addLine(to: CGPoint(x: 10, y: 18))
                p.addLine(to: CGPoint(x: 12, y: 16))
                p.addLine(to: CGPoint(x: 12, y: 22))
                p.addLine(to: CGPoint(x: 16, y: 22))
                p.addLine(to: CGPoint(x: 16, y: 10))
                p.closeSubpath()
                p.move(to: CGPoint(x: 26, y: 16))
                p.addLine(to: CGPoint(x: 26, y: 10))
                p.addLine(to: CGPoint(x: 22, y: 10))
                p.addLine(to: CGPoint(x: 22, y: 16))
                p.addLine(to: CGPoint(x: 18, y: 16))
                p.addLine(to: CGPoint(x: 24, y: 24))
                p.addLine(to: CGPoint(x: 30, y: 16))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let shellSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 16, height: 16),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xFF7043), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2, y: 2))
                p.addCurve(to: CGPoint(x: 1, y: 3), control1: CGPoint(x: 1.448, y: 2), control2: CGPoint(x: 1, y: 2.448))
                p.addLine(to: CGPoint(x: 1, y: 13))
                p.addCurve(to: CGPoint(x: 2, y: 14), control1: CGPoint(x: 1, y: 13.554), control2: CGPoint(x: 1.446, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 14))
                p.addCurve(to: CGPoint(x: 15, y: 13), control1: CGPoint(x: 14.554, y: 14), control2: CGPoint(x: 15, y: 13.554))
                p.addLine(to: CGPoint(x: 15, y: 3))
                p.addCurve(to: CGPoint(x: 14, y: 2), control1: CGPoint(x: 15, y: 2.448), control2: CGPoint(x: 14.552, y: 2))
                p.closeSubpath()
                p.move(to: CGPoint(x: 2, y: 5))
                p.addLine(to: CGPoint(x: 14, y: 5))
                p.addLine(to: CGPoint(x: 14, y: 13))
                p.addLine(to: CGPoint(x: 2, y: 13))
                p.closeSubpath()
                p.move(to: CGPoint(x: 3, y: 7))
                p.addLine(to: CGPoint(x: 5, y: 9))
                p.addLine(to: CGPoint(x: 3, y: 11))
                p.addLine(to: CGPoint(x: 4, y: 12))
                p.addLine(to: CGPoint(x: 7, y: 9))
                p.addLine(to: CGPoint(x: 4, y: 6))
                p.closeSubpath()
                p.move(to: CGPoint(x: 8, y: 10.5))
                p.addLine(to: CGPoint(x: 8, y: 12))
                p.addLine(to: CGPoint(x: 13, y: 12))
                p.addLine(to: CGPoint(x: 13, y: 10.5))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let dockerSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x0288D1), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 21.81, y: 10.25))
                p.addCurve(to: CGPoint(x: 20.17, y: 9.82), control1: CGPoint(x: 21.75, y: 10.21), control2: CGPoint(x: 21.25, y: 9.82))
                p.addCurve(to: CGPoint(x: 19.33, y: 9.9), control1: CGPoint(x: 19.89, y: 9.82), control2: CGPoint(x: 19.61, y: 9.85))
                p.addCurve(to: CGPoint(x: 17.9, y: 7.76), control1: CGPoint(x: 19.12, y: 8.5), control2: CGPoint(x: 17.95, y: 7.79))
                p.addLine(to: CGPoint(x: 17.61, y: 7.59))
                p.addLine(to: CGPoint(x: 17.43, y: 7.86))
                p.addCurve(to: CGPoint(x: 16.92, y: 9.05), control1: CGPoint(x: 17.19, y: 8.22), control2: CGPoint(x: 17, y: 8.63))
                p.addCurve(to: CGPoint(x: 17.25, y: 11.26), control1: CGPoint(x: 16.72, y: 9.85), control2: CGPoint(x: 16.84, y: 10.61))
                p.addCurve(to: CGPoint(x: 15.79, y: 11.61), control1: CGPoint(x: 16.76, y: 11.54), control2: CGPoint(x: 15.96, y: 11.61))
                p.addLine(to: CGPoint(x: 2.62, y: 11.61))
                p.addCurve(to: CGPoint(x: 2, y: 12.24), control1: CGPoint(x: 2.28, y: 11.61), control2: CGPoint(x: 2, y: 11.89))
                p.addCurve(to: CGPoint(x: 2.58, y: 15.62), control1: CGPoint(x: 2, y: 13.39), control2: CGPoint(x: 2.18, y: 14.54))
                p.addCurve(to: CGPoint(x: 4.58, y: 18.23), control1: CGPoint(x: 3.03, y: 16.81), control2: CGPoint(x: 3.71, y: 17.69))
                p.addCurve(to: CGPoint(x: 9, y: 19.17), control1: CGPoint(x: 5.56, y: 18.83), control2: CGPoint(x: 7.17, y: 19.17))
                p.addCurve(to: CGPoint(x: 11.42, y: 18.95), control1: CGPoint(x: 9.79, y: 19.17), control2: CGPoint(x: 10.61, y: 19.1))
                p.addCurve(to: CGPoint(x: 14.61, y: 17.79), control1: CGPoint(x: 12.54, y: 18.75), control2: CGPoint(x: 13.62, y: 18.36))
                p.addCurve(to: CGPoint(x: 16.78, y: 16), control1: CGPoint(x: 15.43, y: 17.321), control2: CGPoint(x: 16.164, y: 16.716))
                p.addCurve(to: CGPoint(x: 18.9, y: 12.35), control1: CGPoint(x: 17.83, y: 14.83), control2: CGPoint(x: 18.45, y: 13.5))
                p.addLine(to: CGPoint(x: 19.09, y: 12.35))
                p.addCurve(to: CGPoint(x: 21.33, y: 11.5), control1: CGPoint(x: 20.23, y: 12.35), control2: CGPoint(x: 20.94, y: 11.89))
                p.addCurve(to: CGPoint(x: 21.92, y: 10.63), control1: CGPoint(x: 21.59, y: 11.26), control2: CGPoint(x: 21.78, y: 10.97))
                p.addLine(to: CGPoint(x: 22, y: 10.39))
                p.closeSubpath()
                p.move(to: CGPoint(x: 3.85, y: 11.24))
                p.addLine(to: CGPoint(x: 5.61, y: 11.24))
                p.addCurve(to: CGPoint(x: 5.77, y: 11.08), control1: CGPoint(x: 5.69, y: 11.24), control2: CGPoint(x: 5.77, y: 11.17))
                p.addLine(to: CGPoint(x: 5.77, y: 9.5))
                p.addCurve(to: CGPoint(x: 5.61, y: 9.34), control1: CGPoint(x: 5.77, y: 9.42), control2: CGPoint(x: 5.7, y: 9.34))
                p.addLine(to: CGPoint(x: 3.85, y: 9.34))
                p.addCurve(to: CGPoint(x: 3.69, y: 9.5), control1: CGPoint(x: 3.76, y: 9.34), control2: CGPoint(x: 3.69, y: 9.41))
                p.addLine(to: CGPoint(x: 3.69, y: 11.08))
                p.addCurve(to: CGPoint(x: 3.85, y: 11.24), control1: CGPoint(x: 3.7, y: 11.17), control2: CGPoint(x: 3.76, y: 11.24))
                p.move(to: CGPoint(x: 6.28, y: 11.24))
                p.addLine(to: CGPoint(x: 8.04, y: 11.24))
                p.addCurve(to: CGPoint(x: 8.2, y: 11.08), control1: CGPoint(x: 8.12, y: 11.24), control2: CGPoint(x: 8.2, y: 11.17))
                p.addLine(to: CGPoint(x: 8.2, y: 9.5))
                p.addCurve(to: CGPoint(x: 8.04, y: 9.34), control1: CGPoint(x: 8.2, y: 9.42), control2: CGPoint(x: 8.13, y: 9.34))
                p.addLine(to: CGPoint(x: 6.28, y: 9.34))
                p.addCurve(to: CGPoint(x: 6.12, y: 9.5), control1: CGPoint(x: 6.19, y: 9.34), control2: CGPoint(x: 6.12, y: 9.41))
                p.addLine(to: CGPoint(x: 6.12, y: 11.08))
                p.addCurve(to: CGPoint(x: 6.28, y: 11.24), control1: CGPoint(x: 6.13, y: 11.17), control2: CGPoint(x: 6.19, y: 11.24))
                p.move(to: CGPoint(x: 8.75, y: 11.24))
                p.addLine(to: CGPoint(x: 10.5, y: 11.24))
                p.addCurve(to: CGPoint(x: 10.67, y: 11.08), control1: CGPoint(x: 10.6, y: 11.24), control2: CGPoint(x: 10.67, y: 11.17))
                p.addLine(to: CGPoint(x: 10.67, y: 9.5))
                p.addCurve(to: CGPoint(x: 10.5, y: 9.34), control1: CGPoint(x: 10.67, y: 9.42), control2: CGPoint(x: 10.61, y: 9.34))
                p.addLine(to: CGPoint(x: 8.75, y: 9.34))
                p.addCurve(to: CGPoint(x: 8.6, y: 9.5), control1: CGPoint(x: 8.67, y: 9.34), control2: CGPoint(x: 8.6, y: 9.41))
                p.addLine(to: CGPoint(x: 8.6, y: 11.08))
                p.addCurve(to: CGPoint(x: 8.75, y: 11.24), control1: CGPoint(x: 8.6, y: 11.17), control2: CGPoint(x: 8.66, y: 11.24))
                p.move(to: CGPoint(x: 11.19, y: 11.24))
                p.addLine(to: CGPoint(x: 12.96, y: 11.24))
                p.addCurve(to: CGPoint(x: 13.11, y: 11.08), control1: CGPoint(x: 13.04, y: 11.24), control2: CGPoint(x: 13.11, y: 11.17))
                p.addLine(to: CGPoint(x: 13.11, y: 9.5))
                p.addCurve(to: CGPoint(x: 12.96, y: 9.34), control1: CGPoint(x: 13.11, y: 9.42), control2: CGPoint(x: 13.05, y: 9.34))
                p.addLine(to: CGPoint(x: 11.19, y: 9.34))
                p.addCurve(to: CGPoint(x: 11.04, y: 9.5), control1: CGPoint(x: 11.11, y: 9.34), control2: CGPoint(x: 11.04, y: 9.41))
                p.addLine(to: CGPoint(x: 11.04, y: 11.08))
                p.addCurve(to: CGPoint(x: 11.19, y: 11.24), control1: CGPoint(x: 11.04, y: 11.17), control2: CGPoint(x: 11.11, y: 11.24))
                p.move(to: CGPoint(x: 6.28, y: 9))
                p.addLine(to: CGPoint(x: 8.04, y: 9))
                p.addCurve(to: CGPoint(x: 8.2, y: 8.82), control1: CGPoint(x: 8.12, y: 9), control2: CGPoint(x: 8.2, y: 8.91))
                p.addLine(to: CGPoint(x: 8.2, y: 7.25))
                p.addCurve(to: CGPoint(x: 8.04, y: 7.09), control1: CGPoint(x: 8.2, y: 7.16), control2: CGPoint(x: 8.13, y: 7.09))
                p.addLine(to: CGPoint(x: 6.28, y: 7.09))
                p.addCurve(to: CGPoint(x: 6.12, y: 7.25), control1: CGPoint(x: 6.19, y: 7.09), control2: CGPoint(x: 6.12, y: 7.15))
                p.addLine(to: CGPoint(x: 6.12, y: 8.82))
                p.addCurve(to: CGPoint(x: 6.28, y: 9), control1: CGPoint(x: 6.13, y: 8.91), control2: CGPoint(x: 6.19, y: 9))
                p.move(to: CGPoint(x: 8.75, y: 9))
                p.addLine(to: CGPoint(x: 10.5, y: 9))
                p.addCurve(to: CGPoint(x: 10.67, y: 8.82), control1: CGPoint(x: 10.6, y: 9), control2: CGPoint(x: 10.67, y: 8.91))
                p.addLine(to: CGPoint(x: 10.67, y: 7.25))
                p.addCurve(to: CGPoint(x: 10.5, y: 7.09), control1: CGPoint(x: 10.67, y: 7.16), control2: CGPoint(x: 10.61, y: 7.09))
                p.addLine(to: CGPoint(x: 8.75, y: 7.09))
                p.addCurve(to: CGPoint(x: 8.6, y: 7.25), control1: CGPoint(x: 8.67, y: 7.09), control2: CGPoint(x: 8.6, y: 7.15))
                p.addLine(to: CGPoint(x: 8.6, y: 8.82))
                p.addCurve(to: CGPoint(x: 8.75, y: 9), control1: CGPoint(x: 8.6, y: 8.91), control2: CGPoint(x: 8.66, y: 9))
                p.move(to: CGPoint(x: 11.19, y: 9))
                p.addLine(to: CGPoint(x: 12.96, y: 9))
                p.addCurve(to: CGPoint(x: 13.11, y: 8.82), control1: CGPoint(x: 13.04, y: 9), control2: CGPoint(x: 13.11, y: 8.91))
                p.addLine(to: CGPoint(x: 13.11, y: 7.25))
                p.addCurve(to: CGPoint(x: 12.96, y: 7.09), control1: CGPoint(x: 13.11, y: 7.16), control2: CGPoint(x: 13.04, y: 7.09))
                p.addLine(to: CGPoint(x: 11.19, y: 7.09))
                p.addCurve(to: CGPoint(x: 11.04, y: 7.25), control1: CGPoint(x: 11.11, y: 7.09), control2: CGPoint(x: 11.04, y: 7.15))
                p.addLine(to: CGPoint(x: 11.04, y: 8.82))
                p.addCurve(to: CGPoint(x: 11.19, y: 9), control1: CGPoint(x: 11.04, y: 8.91), control2: CGPoint(x: 11.11, y: 9))
                p.move(to: CGPoint(x: 11.19, y: 6.72))
                p.addLine(to: CGPoint(x: 12.96, y: 6.72))
                p.addCurve(to: CGPoint(x: 13.11, y: 6.56), control1: CGPoint(x: 13.04, y: 6.72), control2: CGPoint(x: 13.11, y: 6.65))
                p.addLine(to: CGPoint(x: 13.11, y: 5))
                p.addCurve(to: CGPoint(x: 12.96, y: 4.83), control1: CGPoint(x: 13.11, y: 4.9), control2: CGPoint(x: 13.04, y: 4.83))
                p.addLine(to: CGPoint(x: 11.19, y: 4.83))
                p.addCurve(to: CGPoint(x: 11.04, y: 5), control1: CGPoint(x: 11.11, y: 4.83), control2: CGPoint(x: 11.04, y: 4.89))
                p.addLine(to: CGPoint(x: 11.04, y: 6.56))
                p.addCurve(to: CGPoint(x: 11.19, y: 6.72), control1: CGPoint(x: 11.04, y: 6.64), control2: CGPoint(x: 11.11, y: 6.72))
                p.move(to: CGPoint(x: 13.65, y: 11.24))
                p.addLine(to: CGPoint(x: 15.41, y: 11.24))
                p.addCurve(to: CGPoint(x: 15.57, y: 11.08), control1: CGPoint(x: 15.5, y: 11.24), control2: CGPoint(x: 15.57, y: 11.17))
                p.addLine(to: CGPoint(x: 15.57, y: 9.5))
                p.addCurve(to: CGPoint(x: 15.41, y: 9.34), control1: CGPoint(x: 15.57, y: 9.42), control2: CGPoint(x: 15.5, y: 9.34))
                p.addLine(to: CGPoint(x: 13.65, y: 9.34))
                p.addCurve(to: CGPoint(x: 13.5, y: 9.5), control1: CGPoint(x: 13.57, y: 9.34), control2: CGPoint(x: 13.5, y: 9.41))
                p.addLine(to: CGPoint(x: 13.5, y: 11.08))
                p.addCurve(to: CGPoint(x: 13.65, y: 11.24), control1: CGPoint(x: 13.5, y: 11.17), control2: CGPoint(x: 13.57, y: 11.24))
                return p
            },
        ]
    )

    static let protobufSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 32, height: 32),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x00BFA5), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 16, y: 27))
                p.addLine(to: CGPoint(x: 2, y: 19))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.addLine(to: CGPoint(x: 16, y: 22))
                p.closeSubpath()
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0xFFEB3B), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 30, y: 14))
                p.addLine(to: CGPoint(x: 16, y: 22))
                p.addLine(to: CGPoint(x: 16, y: 27))
                p.addLine(to: CGPoint(x: 30, y: 19))
                p.closeSubpath()
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0xFF5722), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 16, y: 6))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.addLine(to: CGPoint(x: 2, y: 19))
                p.addLine(to: CGPoint(x: 16, y: 11))
                p.closeSubpath()
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x00E676), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 30, y: 19))
                p.addLine(to: CGPoint(x: 16, y: 11))
                p.addLine(to: CGPoint(x: 16, y: 6))
                p.addLine(to: CGPoint(x: 30, y: 14))
                p.closeSubpath()
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x03A9F4), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 16, y: 27))
                p.addLine(to: CGPoint(x: 2, y: 19))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.addLine(to: CGPoint(x: 16, y: 22))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let javascriptSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 16, height: 16),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xFFCA28), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2, y: 2))
                p.addLine(to: CGPoint(x: 2, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 14))
                p.addLine(to: CGPoint(x: 14, y: 2))
                p.closeSubpath()
                p.move(to: CGPoint(x: 7.5, y: 8))
                p.addLine(to: CGPoint(x: 8.7, y: 8))
                p.addLine(to: CGPoint(x: 8.7, y: 11.6))
                p.addCurve(to: CGPoint(x: 6.75, y: 13.5), control1: CGPoint(x: 8.7, y: 12.9), control2: CGPoint(x: 7.95, y: 13.5))
                p.addCurve(to: CGPoint(x: 5, y: 12.55), control1: CGPoint(x: 5.95, y: 13.5), control2: CGPoint(x: 5.35, y: 13.15))
                p.addLine(to: CGPoint(x: 5.95, y: 11.97))
                p.addCurve(to: CGPoint(x: 6.73, y: 12.49), control1: CGPoint(x: 6.13, y: 12.29), control2: CGPoint(x: 6.37, y: 12.49))
                p.addCurve(to: CGPoint(x: 7.5, y: 11.57), control1: CGPoint(x: 7.19, y: 12.49), control2: CGPoint(x: 7.5, y: 12.25))
                p.closeSubpath()
                p.move(to: CGPoint(x: 9.7, y: 12.45))
                p.addLine(to: CGPoint(x: 10.65, y: 11.89))
                p.addCurve(to: CGPoint(x: 11.85, y: 12.61), control1: CGPoint(x: 10.9, y: 12.31), control2: CGPoint(x: 11.25, y: 12.61))
                p.addCurve(to: CGPoint(x: 12.67, y: 12.01), control1: CGPoint(x: 12.35, y: 12.61), control2: CGPoint(x: 12.67, y: 12.36))
                p.addCurve(to: CGPoint(x: 11.72, y: 11.17), control1: CGPoint(x: 12.67, y: 11.59), control2: CGPoint(x: 12.34, y: 11.44))
                p.addLine(to: CGPoint(x: 11.37, y: 11.02))
                p.addCurve(to: CGPoint(x: 9.67, y: 8.9), control1: CGPoint(x: 10.35, y: 10.59), control2: CGPoint(x: 9.67, y: 10.05))
                p.addCurve(to: CGPoint(x: 11.72, y: 7.05), control1: CGPoint(x: 9.67, y: 7.85), control2: CGPoint(x: 10.47, y: 7.05))
                p.addCurve(to: CGPoint(x: 13.72, y: 8.17), control1: CGPoint(x: 12.62, y: 7.05), control2: CGPoint(x: 13.26, y: 7.36))
                p.addLine(to: CGPoint(x: 12.8, y: 8.77))
                p.addCurve(to: CGPoint(x: 11.82, y: 8.19), control1: CGPoint(x: 12.58, y: 8.39), control2: CGPoint(x: 12.3, y: 8.19))
                p.addCurve(to: CGPoint(x: 11.08, y: 8.77), control1: CGPoint(x: 11.37, y: 8.19), control2: CGPoint(x: 11.08, y: 8.48))
                p.addCurve(to: CGPoint(x: 12, y: 9.59), control1: CGPoint(x: 11.08, y: 9.17), control2: CGPoint(x: 11.37, y: 9.33))
                p.addLine(to: CGPoint(x: 12.35, y: 9.74))
                p.addCurve(to: CGPoint(x: 14.2, y: 11.94), control1: CGPoint(x: 13.53, y: 10.24), control2: CGPoint(x: 14.2, y: 10.76))
                p.addCurve(to: CGPoint(x: 11.9, y: 13.9), control1: CGPoint(x: 14.2, y: 13.2), control2: CGPoint(x: 13.22, y: 13.9))
                p.addCurve(to: CGPoint(x: 9.65, y: 12.45), control1: CGPoint(x: 10.61, y: 13.9), control2: CGPoint(x: 9.83, y: 13.28))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let htmlSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xE44D26), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 8.4, y: 16.6))
                p.addLine(to: CGPoint(x: 3.8, y: 12))
                p.addLine(to: CGPoint(x: 8.4, y: 7.4))
                p.addLine(to: CGPoint(x: 7, y: 6))
                p.addLine(to: CGPoint(x: 1, y: 12))
                p.addLine(to: CGPoint(x: 7, y: 18))
                p.closeSubpath()
                p.move(to: CGPoint(x: 15.6, y: 16.6))
                p.addLine(to: CGPoint(x: 20.2, y: 12))
                p.addLine(to: CGPoint(x: 15.6, y: 7.4))
                p.addLine(to: CGPoint(x: 17, y: 6))
                p.addLine(to: CGPoint(x: 23, y: 12))
                p.addLine(to: CGPoint(x: 17, y: 18))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let cssSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x42A5F5), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 5, y: 3))
                p.addLine(to: CGPoint(x: 4.35, y: 6.34))
                p.addLine(to: CGPoint(x: 17.94, y: 6.34))
                p.addLine(to: CGPoint(x: 17.5, y: 8.5))
                p.addLine(to: CGPoint(x: 3.92, y: 8.5))
                p.addLine(to: CGPoint(x: 3.26, y: 11.83))
                p.addLine(to: CGPoint(x: 16.85, y: 11.83))
                p.addLine(to: CGPoint(x: 16.09, y: 15.64))
                p.addLine(to: CGPoint(x: 10.61, y: 17.45))
                p.addLine(to: CGPoint(x: 5.86, y: 15.64))
                p.addLine(to: CGPoint(x: 6.19, y: 14))
                p.addLine(to: CGPoint(x: 2.85, y: 14))
                p.addLine(to: CGPoint(x: 2.06, y: 18))
                p.addLine(to: CGPoint(x: 9.91, y: 21))
                p.addLine(to: CGPoint(x: 18.96, y: 18))
                p.addLine(to: CGPoint(x: 20.16, y: 11.97))
                p.addLine(to: CGPoint(x: 20.4, y: 10.76))
                p.addLine(to: CGPoint(x: 21.94, y: 3))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let vueSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x41B883), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 2, y: 4))
                p.addLine(to: CGPoint(x: 6, y: 4))
                p.addLine(to: CGPoint(x: 12, y: 14.4))
                p.addLine(to: CGPoint(x: 18, y: 4))
                p.addLine(to: CGPoint(x: 22, y: 4))
                p.addLine(to: CGPoint(x: 12, y: 21.3))
                p.closeSubpath()
                return p
            },
            PocketIonVectorLayer(fill: .solidRGB(0x35495E), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 6, y: 4))
                p.addLine(to: CGPoint(x: 9.7, y: 4))
                p.addLine(to: CGPoint(x: 12, y: 8))
                p.addLine(to: CGPoint(x: 14.3, y: 4))
                p.addLine(to: CGPoint(x: 18, y: 4))
                p.addLine(to: CGPoint(x: 12, y: 14.4))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let gitSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xE64A19), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 21.007, y: 10.993))
                p.addLine(to: CGPoint(x: 13.007, y: 2.993))
                p.addCurve(to: CGPoint(x: 10.993, y: 2.993), control1: CGPoint(x: 12.451, y: 2.437), control2: CGPoint(x: 11.549, y: 2.437))
                p.addLine(to: CGPoint(x: 9.331, y: 4.655))
                p.addLine(to: CGPoint(x: 11.439, y: 6.763))
                p.addCurve(to: CGPoint(x: 13.184, y: 7.171), control1: CGPoint(x: 12.051, y: 6.554), control2: CGPoint(x: 12.728, y: 6.713))
                p.addCurve(to: CGPoint(x: 13.581, y: 8.918), control1: CGPoint(x: 13.639, y: 7.629), control2: CGPoint(x: 13.793, y: 8.308))
                p.addLine(to: CGPoint(x: 15.613, y: 10.95))
                p.addCurve(to: CGPoint(x: 17.608, y: 11.676), control1: CGPoint(x: 16.366, y: 10.692), control2: CGPoint(x: 17.197, y: 10.995))
                p.addCurve(to: CGPoint(x: 17.319, y: 13.78), control1: CGPoint(x: 18.019, y: 12.358), control2: CGPoint(x: 17.898, y: 13.234))
                p.addCurve(to: CGPoint(x: 15.202, y: 13.94), control1: CGPoint(x: 16.739, y: 14.325), control2: CGPoint(x: 15.857, y: 14.392))
                p.addCurve(to: CGPoint(x: 14.598, y: 11.905), control1: CGPoint(x: 14.546, y: 13.489), control2: CGPoint(x: 14.295, y: 12.641))
                p.addLine(to: CGPoint(x: 12.703, y: 10.01))
                p.addLine(to: CGPoint(x: 12.703, y: 14.995))
                p.addCurve(to: CGPoint(x: 13.594, y: 16.923), control1: CGPoint(x: 13.417, y: 15.348), control2: CGPoint(x: 13.788, y: 16.151))
                p.addCurve(to: CGPoint(x: 11.897, y: 18.199), control1: CGPoint(x: 13.399, y: 17.695), control2: CGPoint(x: 12.692, y: 18.227))
                p.addCurve(to: CGPoint(x: 10.291, y: 16.809), control1: CGPoint(x: 11.101, y: 18.172), control2: CGPoint(x: 10.432, y: 17.593))
                p.addCurve(to: CGPoint(x: 11.313, y: 14.947), control1: CGPoint(x: 10.151, y: 16.025), control2: CGPoint(x: 10.576, y: 15.249))
                p.addLine(to: CGPoint(x: 11.313, y: 9.917))
                p.addCurve(to: CGPoint(x: 10.393, y: 9), control1: CGPoint(x: 10.896, y: 9.746), control2: CGPoint(x: 10.565, y: 9.416))
                p.addCurve(to: CGPoint(x: 10.395, y: 7.701), control1: CGPoint(x: 10.22, y: 8.584), control2: CGPoint(x: 10.221, y: 8.116))
                p.addLine(to: CGPoint(x: 8.316, y: 5.627))
                p.addLine(to: CGPoint(x: 2.993, y: 10.95))
                p.addCurve(to: CGPoint(x: 2.993, y: 12.964), control1: CGPoint(x: 2.437, y: 11.506), control2: CGPoint(x: 2.437, y: 12.408))
                p.addLine(to: CGPoint(x: 10.993, y: 20.964))
                p.addCurve(to: CGPoint(x: 13.007, y: 20.964), control1: CGPoint(x: 11.549, y: 21.52), control2: CGPoint(x: 12.451, y: 21.52))
                p.addLine(to: CGPoint(x: 21.007, y: 12.964))
                p.addCurve(to: CGPoint(x: 21.007, y: 10.95), control1: CGPoint(x: 21.563, y: 12.408), control2: CGPoint(x: 21.563, y: 11.506))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let sqlSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0xFFCA28), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 12, y: 3))
                p.addCurve(to: CGPoint(x: 4, y: 7), control1: CGPoint(x: 7.58, y: 3), control2: CGPoint(x: 4, y: 4.79))
                p.addCurve(to: CGPoint(x: 12, y: 11), control1: CGPoint(x: 4, y: 9.21), control2: CGPoint(x: 7.58, y: 11))
                p.addCurve(to: CGPoint(x: 20, y: 7), control1: CGPoint(x: 16.42, y: 11), control2: CGPoint(x: 20, y: 9.21))
                p.addCurve(to: CGPoint(x: 12, y: 3), control1: CGPoint(x: 20, y: 4.79), control2: CGPoint(x: 16.42, y: 3))
                p.move(to: CGPoint(x: 4, y: 9))
                p.addLine(to: CGPoint(x: 4, y: 12))
                p.addCurve(to: CGPoint(x: 12, y: 16), control1: CGPoint(x: 4, y: 14.21), control2: CGPoint(x: 7.58, y: 16))
                p.addCurve(to: CGPoint(x: 20, y: 12), control1: CGPoint(x: 16.42, y: 16), control2: CGPoint(x: 20, y: 14.21))
                p.addLine(to: CGPoint(x: 20, y: 9))
                p.addCurve(to: CGPoint(x: 12, y: 13), control1: CGPoint(x: 20, y: 11.21), control2: CGPoint(x: 16.42, y: 13))
                p.addCurve(to: CGPoint(x: 4, y: 9), control1: CGPoint(x: 7.58, y: 13), control2: CGPoint(x: 4, y: 11.21))
                p.move(to: CGPoint(x: 4, y: 14))
                p.addLine(to: CGPoint(x: 4, y: 17))
                p.addCurve(to: CGPoint(x: 12, y: 21), control1: CGPoint(x: 4, y: 19.21), control2: CGPoint(x: 7.58, y: 21))
                p.addCurve(to: CGPoint(x: 20, y: 17), control1: CGPoint(x: 16.42, y: 21), control2: CGPoint(x: 20, y: 19.21))
                p.addLine(to: CGPoint(x: 20, y: 14))
                p.addCurve(to: CGPoint(x: 12, y: 18), control1: CGPoint(x: 20, y: 16.21), control2: CGPoint(x: 16.42, y: 18))
                p.addCurve(to: CGPoint(x: 4, y: 14), control1: CGPoint(x: 7.58, y: 18), control2: CGPoint(x: 4, y: 16.21))
                return p
            },
        ]
    )

    static let xmlSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .solidRGB(0x42A5F5), useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 12.89, y: 3))
                p.addLine(to: CGPoint(x: 14.85, y: 3.4))
                p.addLine(to: CGPoint(x: 11.11, y: 21))
                p.addLine(to: CGPoint(x: 9.15, y: 20.6))
                p.closeSubpath()
                p.move(to: CGPoint(x: 19.59, y: 12))
                p.addLine(to: CGPoint(x: 16, y: 8.41))
                p.addLine(to: CGPoint(x: 16, y: 5.58))
                p.addLine(to: CGPoint(x: 22.42, y: 12))
                p.addLine(to: CGPoint(x: 16, y: 18.41))
                p.addLine(to: CGPoint(x: 16, y: 15.58))
                p.closeSubpath()
                p.move(to: CGPoint(x: 1.58, y: 12))
                p.addLine(to: CGPoint(x: 8, y: 5.58))
                p.addLine(to: CGPoint(x: 8, y: 8.41))
                p.addLine(to: CGPoint(x: 4.41, y: 12))
                p.addLine(to: CGPoint(x: 8, y: 15.58))
                p.addLine(to: CGPoint(x: 8, y: 18.41))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let folderSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .neutralInk, useEvenOdd: false) {
                var p = Path()
                p.move(to: CGPoint(x: 10, y: 4))
                p.addLine(to: CGPoint(x: 4, y: 4))
                p.addCurve(to: CGPoint(x: 2, y: 6), control1: CGPoint(x: 2.89, y: 4), control2: CGPoint(x: 2, y: 4.89))
                p.addLine(to: CGPoint(x: 2, y: 18))
                p.addCurve(to: CGPoint(x: 4, y: 20), control1: CGPoint(x: 2, y: 19.105), control2: CGPoint(x: 2.895, y: 20))
                p.addLine(to: CGPoint(x: 20, y: 20))
                p.addCurve(to: CGPoint(x: 22, y: 18), control1: CGPoint(x: 21.105, y: 20), control2: CGPoint(x: 22, y: 19.105))
                p.addLine(to: CGPoint(x: 22, y: 8))
                p.addCurve(to: CGPoint(x: 20, y: 6), control1: CGPoint(x: 22, y: 6.895), control2: CGPoint(x: 21.105, y: 6))
                p.addLine(to: CGPoint(x: 12, y: 6))
                p.closeSubpath()
                return p
            },
        ]
    )

    static let neutralDocSpec = PocketIonVectorSpec(
        viewBox: CGRect(x: 0, y: 0, width: 24, height: 24),
        layers: [
            PocketIonVectorLayer(fill: .neutralInk, useEvenOdd: true) {
                var p = Path()
                p.move(to: CGPoint(x: 6.5, y: 2.5))
                p.addLine(to: CGPoint(x: 14.3, y: 2.5))
                p.addLine(to: CGPoint(x: 19.5, y: 7.7))
                p.addLine(to: CGPoint(x: 19.5, y: 21.5))
                p.addLine(to: CGPoint(x: 6.5, y: 21.5))
                p.closeSubpath()
                p.move(to: CGPoint(x: 13.5, y: 3.6))
                p.addLine(to: CGPoint(x: 13.5, y: 8.5))
                p.addLine(to: CGPoint(x: 18.4, y: 8.5))
                p.closeSubpath()
                p.move(to: CGPoint(x: 9, y: 12.5))
                p.addLine(to: CGPoint(x: 9, y: 14.1))
                p.addLine(to: CGPoint(x: 15, y: 14.1))
                p.addLine(to: CGPoint(x: 15, y: 12.5))
                p.closeSubpath()
                p.move(to: CGPoint(x: 9, y: 15.8))
                p.addLine(to: CGPoint(x: 9, y: 17.4))
                p.addLine(to: CGPoint(x: 13.5, y: 17.4))
                p.addLine(to: CGPoint(x: 13.5, y: 15.8))
                p.closeSubpath()
                return p
            },
        ]
    )

}
