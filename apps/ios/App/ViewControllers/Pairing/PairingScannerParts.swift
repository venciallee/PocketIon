import SwiftUI
import AntigravityData

/// The three rows that say where the code is on the computer.
struct PairingStepsSection: View {
    let lang: AppLanguage

    var body: some View {
        PocketIonPageSection(RemoteControlPairingGuide.stepsTitle(lang)) {
            PocketIonSheetNestedCard {
                let steps = Array(RemoteControlPairingGuide.steps(lang).enumerated())
                ForEach(steps, id: \.offset) { index, step in
                    PairingStepRow(number: index + 1, step: step)
                    PocketIonInsetDivider(isHidden: index == steps.count - 1)
                }
            }
        }
    }
}

private struct PairingStepRow: View {
    let number: Int
    let step: RemoteControlPairingGuide.Step

    @Environment(\.pocketIonLargestText) private var largestText

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: PocketIonSpec.Distance.iconGap) {
            Text(verbatim: "\(number)")
                .pocketIonFont(.calloutSemibold, maxPointSize: largestSize)
                .foregroundStyle(AntigravityTheme.inkSecondary)
                .frame(width: PocketIonSpec.Row.slot)
            text
                .pocketIonFont(.callout, maxPointSize: largestSize)
                .foregroundStyle(AntigravityTheme.inkReading)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .padding(.vertical, PocketIonSpacing.s8)
        .frame(minHeight: PocketIonSpec.Scanner.step)
        // VoiceOver's frame goes around the row, not only around its text.
        .contentShape(.accessibility, Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(number). \(step.spoken)")
        .accessibilityIdentifier("qr-step-\(number)")
    }

    private var largestSize: CGFloat {
        PocketIonTypography.Style.callout.largestPointSize(largestText, otherwise: 20)
    }

    /// The sentence with the name to look for in semibold.
    private var text: Text {
        guard let name = step.text.range(of: step.name) else { return Text(verbatim: step.text) }
        let before = Text(verbatim: String(step.text[..<name.lowerBound]))
        let bold = Text(verbatim: step.name).fontWeight(.semibold)
        let after = Text(verbatim: String(step.text[name.upperBound...]))
        return Text("\(before)\(bold)\(after)")
    }
}

/// Why a code was not taken, in one line. Without a network there is a code to try again with.
struct PairingNoticeRow: View {
    let notice: PairingScan.Notice
    let lang: AppLanguage
    let onRetry: () -> Void

    @Environment(\.pocketIonLargestText) private var largestText

    var body: some View {
        HStack(spacing: PocketIonSpec.Distance.iconGap) {
            Text(notice.text(lang))
                .pocketIonFont(
                    .footnote,
                    maxPointSize: PocketIonTypography.Style.footnote.largestPointSize(largestText, otherwise: PocketIonRowText.subtitle)
                )
                .foregroundStyle(notice == .noNetwork ? AntigravityTheme.inkReading : PocketIonAccentSlot.coral.textColor)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier("qr-notice")
            if notice == .noNetwork {
                PocketIonCapsuleButton(
                    PocketIonWords.retry(lang),
                    role: .secondary,
                    size: .regular,
                    accessibilityIdentifier: "btn-qr-retry",
                    action: onRetry
                )
            }
        }
    }
}

/// Four corners and a line that goes up and down while the camera looks.
struct QRFinder: View {
    let side: CGFloat
    let isLooking: Bool

    private let ink = PocketIonPalette.inkDark.swiftUIColor

    var body: some View {
        ZStack {
            QRFinderCorners(arm: 38, bend: 16)
                .stroke(
                    ink,
                    style: StrokeStyle(lineWidth: PocketIonSpec.Scanner.finderLine, lineCap: .round, lineJoin: .round)
                )
            QRFinderLine(color: ink, isMoving: isLooking)
                .frame(width: side * 0.74)
                .id(isLooking)
        }
        .frame(width: side, height: side)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private struct QRFinderLine: View {
    let color: Color
    let isMoving: Bool

    @State private var isAtBottom = false

    var body: some View {
        Capsule()
            .fill(color)
            .frame(height: 2)
            .shadow(color: color.opacity(0.60), radius: 7, x: 0, y: 0)
            .offset(y: isMoving ? (isAtBottom ? 58 : -58) : 0)
            .onAppear {
                guard isMoving else { return }
                withAnimation(.easeInOut(duration: 2.2).repeatForever(autoreverses: true)) {
                    isAtBottom = true
                }
            }
    }
}

private struct QRFinderCorners: Shape {
    let arm: CGFloat
    let bend: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        for (x, y, toRight, toBottom) in [
            (rect.minX, rect.minY, 1.0, 1.0),
            (rect.maxX, rect.minY, -1.0, 1.0),
            (rect.maxX, rect.maxY, -1.0, -1.0),
            (rect.minX, rect.maxY, 1.0, -1.0),
        ] {
            path.move(to: CGPoint(x: x, y: y + arm * toBottom))
            path.addLine(to: CGPoint(x: x, y: y + bend * toBottom))
            path.addQuadCurve(to: CGPoint(x: x + bend * toRight, y: y), control: CGPoint(x: x, y: y))
            path.addLine(to: CGPoint(x: x + arm * toRight, y: y))
        }
        return path
    }
}

/// A round glass button on the camera's picture. Its own view, so that `PhotosPicker` can use it as a label.
struct QRPictureButtonLabel: View {
    let systemImage: String
    let isOn: Bool

    private let ink = PocketIonPalette.inkDark.swiftUIColor

    var body: some View {
        Image(systemName: systemImage)
            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
            .foregroundStyle(isOn ? PocketIonPalette.canvasDark.swiftUIColor : ink)
            .frame(width: PocketIonSpec.Button.bar, height: PocketIonSpec.Button.bar)
            .background {
                if isOn {
                    Circle().fill(ink)
                } else {
                    Circle().fill(Color.clear).antigravityLiquidGlass(in: Circle(), isInteractive: true)
                }
            }
            .contentShape(Circle())
    }
}

/// The same way in without a camera: a row under the link.
struct PairingPhotosRowLabel: View {
    let title: String

    var body: some View {
        PocketIonListRow(
            leading: .badge(systemName: "photo", slot: .neutral),
            title: title,
            titleLines: RemoteControlQRScannerSheet.linesOfLargeText,
            showsChevron: true
        )
    }
}
