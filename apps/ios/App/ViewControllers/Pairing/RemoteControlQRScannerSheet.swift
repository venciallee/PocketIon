import SwiftUI
import AntigravityData
#if canImport(PhotosUI)
import PhotosUI
#endif
#if canImport(UIKit)
import UIKit
import AVFoundation
import CoreImage
#endif
#if canImport(Vision)
import Vision
#endif

/// Native camera + photo library + link-paste QR code scanner for pairing directly with
/// Antigravity Desktop's official Remote Control QR (`https://antigravity.google.com/r/<id>`).
/// Matches UE v2 Board `010_iOS_扫码配对` (`v2-ios-qr-scan.png`).
public struct RemoteControlQRScannerSheet: View {
    public var onScannedQR: (String) -> Void
    public var onDismiss: () -> Void

    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var manualLinkDraft: String = ""
    @State private var isManualLinkExpanded: Bool = false
    @State private var scannerErrorMessage: String? = nil
    @State private var selectedPhotoItem: PhotosPickerItem? = nil
    @State private var isCameraAvailable: Bool = true
    @State private var currentDisplayZoom: CGFloat = 1.0
    @State private var maxDisplayZoom: CGFloat = 2.0
    @State private var hasTorch: Bool = false
    @State private var isTorchEnabled: Bool = false
    @State private var requestedZoomTarget: CGFloat? = nil
    @State private var requestedZoomNonce: Int = 0
    @State private var requestedRefocusNonce: Int = 0

    public init(
        onScannedQR: @escaping (String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.onScannedQR = onScannedQR
        self.onDismiss = onDismiss
    }

    private var showsManualLinkInput: Bool {
        isManualLinkExpanded || !isCameraAvailable
    }

    public var body: some View {
        let viewfinderRadius: CGFloat = 28
        let viewfinderShape = RoundedRectangle(cornerRadius: viewfinderRadius, style: .continuous)
        let cameraInk = PocketIonPalette.inkDark.swiftUIColor

        VStack(spacing: PocketIonSpacing.s14) {
            // Board 010 Header: Centered "Pair via QR Code" + trailing circular 40pt glass Close button
            PocketIonSheetHeaderBar(
                title: lang.t("Pair via QR Code", "扫码配对"),
                closeAccessibilityLabel: lang.t("Close", "关闭"),
                closeAccessibilityIdentifier: "btn-qr-close",
                horizontalPadding: 0,
                onClose: onDismiss
            )

            // Camera Viewfinder Card (330pt, r28, dark backdrop, monochrome brackets + scanline, bottom Torch & Photos)
            ZStack {
                viewfinderShape
                    .fill(PocketIonPalette.codeDark.swiftUIColor)

                #if canImport(UIKit) && canImport(AVFoundation)
                if isCameraAvailable {
                    QRCameraPreviewRepresentable(
                        requestedTorchOn: isTorchEnabled,
                        requestedZoomDisplay: requestedZoomTarget,
                        requestedZoomNonce: requestedZoomNonce,
                        requestedRefocusNonce: requestedRefocusNonce,
                        onCodeDetected: { rawValue in
                            handleScannedCandidate(rawValue)
                        },
                        onCameraUnavailable: { reason in
                            isCameraAvailable = false
                            isTorchEnabled = false
                            hasTorch = false
                            scannerErrorMessage = reason
                        },
                        onCapabilitiesUpdated: { displayZoom, maxZoom, torchAvailable, torchActive in
                            currentDisplayZoom = displayZoom
                            maxDisplayZoom = maxZoom
                            hasTorch = torchAvailable
                            if isTorchEnabled != torchActive {
                                isTorchEnabled = torchActive
                            }
                        }
                    )
                    .clipShape(viewfinderShape)
                } else {
                    cameraFallbackPlaceholder
                }
                #else
                cameraFallbackPlaceholder
                #endif

                // Monochrome 4-Corner Viewfinder Brackets + Animated Scanline (Board 010)
                if isCameraAvailable {
                    ZStack {
                        QRViewfinderCornersShape(cornerLength: 38, cornerRadius: 16)
                            .stroke(
                                cameraInk,
                                style: StrokeStyle(lineWidth: 4, lineCap: .round, lineJoin: .round)
                            )

                        QRViewfinderScanlineView(
                            color: cameraInk,
                            reduceMotion: reduceMotion
                        )
                        .padding(.horizontal, 26)
                    }
                    .frame(width: 200, height: 200)
                    .allowsHitTesting(false)
                }

                // Bottom-Overlay Circular Liquid Glass Controls: Torch (Left) + Choose from Photos (Right)
                VStack {
                    Spacer()
                    HStack {
                        if isCameraAvailable {
                            Button {
                                guard hasTorch else { return }
                                AntigravityHaptics.selection()
                                isTorchEnabled.toggle()
                            } label: {
                                Image(systemName: isTorchEnabled ? "bolt.fill" : "bolt")
                                    .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
                                    .foregroundStyle(
                                        isTorchEnabled
                                            ? PocketIonPalette.canvasDark.swiftUIColor
                                            : cameraInk
                                    )
                                    .frame(width: 40, height: 40)
                                    .background {
                                        if isTorchEnabled {
                                            Circle().fill(cameraInk)
                                        } else {
                                            Circle()
                                                .fill(Color.clear)
                                                .antigravityLiquidGlass(in: Circle(), isInteractive: true)
                                        }
                                    }
                                    .frame(
                                        minWidth: PocketIonMetrics.minTouchTargetPt,
                                        minHeight: PocketIonMetrics.minTouchTargetPt,
                                        alignment: .leading
                                    )
                                    .contentShape(Rectangle())
                            }
                            .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92, pressedOpacity: 0.80))
                            .opacity(hasTorch ? 1.0 : 0.42)
                            .disabled(!hasTorch)
                            .accessibilityIdentifier("btn-qr-torch-toggle")
                            .accessibilityLabel(lang.t("Toggle flashlight", "开关手电筒"))
                        }

                        Spacer()

                        #if canImport(PhotosUI)
                        PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                            QRViewfinderPhotosIconLabel(color: cameraInk)
                        }
                        .buttonStyle(AntigravityTactileButtonStyle(pressedScale: 0.92, pressedOpacity: 0.80))
                        .accessibilityLabel(lang.t("Choose from Photos", "从相册选择"))
                        .accessibilityIdentifier("btn-qr-choose-photos")
                        .onChange(of: selectedPhotoItem) { _, newItem in
                            guard let newItem else { return }
                            Task {
                                await decodeQRFromPhotoItem(newItem)
                            }
                        }
                        #endif
                    }
                    .padding(.horizontal, PocketIonSpacing.s12)
                    .padding(.bottom, PocketIonSpacing.s12)
                }
            }
            .frame(height: isCameraAvailable ? 330 : 210)
            .clipShape(viewfinderShape)

            // Left-Aligned Instruction Copy with Bold "Remote Control" (Board 010)
            instructionText
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, PocketIonSpacing.s4)

            if let scannerErrorMessage, !scannerErrorMessage.isEmpty {
                HStack(alignment: .top, spacing: PocketIonSpacing.s8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: PocketIonMetrics.IconSize.inline, weight: .semibold))
                        .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        .padding(.top, PocketIonSpacing.s2)
                        .accessibilityHidden(true)

                    Text(scannerErrorMessage)
                        .pocketIonFont(.footnote, maxPointSize: 15)
                        .foregroundStyle(PocketIonAccentSlot.amber.textColor)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .padding(.horizontal, PocketIonSpacing.s12)
                .padding(.vertical, PocketIonSpacing.s10)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    RoundedRectangle(cornerRadius: PocketIonSpacing.s14, style: .continuous)
                        .fill(PocketIonAccentSlot.amber.softCarrierFill)
                )
            }

            // Always-Visible "Paste link instead" Glass-Nested Card Row (Board 010 + Board 005 spacing)
            PocketIonSheetNestedCard(cornerRadius: PocketIonRadii.groupInSheet) {
                Button {
                    AntigravityHaptics.selection()
                    withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                        isManualLinkExpanded.toggle()
                    }
                } label: {
                    PocketIonListRow(
                        leading: .badge(systemName: "link", slot: .neutral),
                        title: lang.t("Paste link instead", "改为粘贴链接"),
                        subtitle: "antigravity.google/r/…",
                        showsChevron: !showsManualLinkInput,
                        minHeight: PocketIonSpacing.listRowHeightSubtitle
                    )
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("btn-qr-paste-link-toggle")

                if showsManualLinkInput {
                    PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16)

                    VStack(spacing: PocketIonSpacing.s10) {
                        HStack(spacing: PocketIonSpacing.s8) {
                            TextField(
                                lang.t("https://antigravity.google.com/r/…", "https://antigravity.google.com/r/…"),
                                text: $manualLinkDraft
                            )
                            .pocketIonFont(.mono, maxPointSize: 15)
                            .foregroundStyle(AntigravityTheme.inkReading)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .submitLabel(.go)
                            .onSubmit {
                                _ = handleScannedCandidate(manualLinkDraft)
                            }
                            .padding(.horizontal, PocketIonSpacing.s12)
                            .frame(minHeight: PocketIonMetrics.Button.regularHeight)
                            .background(
                                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                    .fill(AntigravityTheme.surfaceWell)
                            )
                            .overlay(
                                RoundedRectangle(cornerRadius: PocketIonRadii.codeBlock, style: .continuous)
                                    .strokeBorder(AntigravityTheme.glassHairline, lineWidth: 1)
                            )
                            .accessibilityIdentifier("input-qr-manual-link")

                            #if canImport(UIKit)
                            PocketIonCapsuleButton(
                                lang.t("Paste", "粘贴"),
                                role: .secondary,
                                size: .compact,
                                accessibilityIdentifier: "btn-qr-paste-clipboard"
                            ) {
                                // Only access UIPasteboard on explicit user tap (never unsolicited on appear)
                                if let pasted = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines),
                                   !pasted.isEmpty {
                                    manualLinkDraft = pasted
                                }
                            }
                            #endif
                        }

                        PocketIonCapsuleButton(
                            lang.t("Connect", "连接"),
                            role: .prominent,
                            size: .regular,
                            isFullWidth: true,
                            accessibilityIdentifier: "btn-qr-manual-connect"
                        ) {
                            _ = handleScannedCandidate(manualLinkDraft)
                        }
                        .disabled(manualLinkDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                    .padding(.horizontal, PocketIonSpacing.s16)
                    .padding(.vertical, PocketIonSpacing.s12)
                    .transition(.opacity)
                }
            }

            Spacer(minLength: PocketIonSpacing.s8)

            // Bottom Security Note (honest privacy copy per Board 010)
            Text(lang.t(
                "Pairing links this device to your Antigravity Remote Control. You can revoke access anytime from Remote Control.",
                "配对会将此设备连接到你的 Antigravity 远程控制。你可以随时在远程控制中撤销访问权限。"
            ))
            .pocketIonFont(.footnote, maxPointSize: 15)
            .foregroundStyle(AntigravityTheme.inkSecondary)
            .multilineTextAlignment(.center)
            .lineSpacing(PocketIonSpacing.s4)
            .padding(.horizontal, PocketIonSpacing.s4)
        }
        .padding(.horizontal, PocketIonSpacing.s14)
        .padding(.top, PocketIonSpacing.s10)
        .padding(.bottom, PocketIonSpacing.s16)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .pocketIonModalSheetPresentation(
            preset: .largeOnly,
            dragIndicator: .visible,
            disableDuoVerticalBar: true,
            duoPlacement: .centered
        )
    }

    private var instructionText: Text {
        if lang == .zhHans {
            let lead = Text("在电脑上打开 Antigravity → ")
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundColor(AntigravityTheme.textBody)
            let emphasis = Text("远程控制")
                .font(PocketIonTypography.Style.subheadSemibold.fixedFont)
                .fontWeight(.bold)
                .foregroundColor(AntigravityTheme.inkReading)
            let tail = Text("，将相机对准配对二维码。")
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundColor(AntigravityTheme.textBody)
            return Text("\(lead)\(emphasis)\(tail)")
        } else {
            let lead = Text("On your computer, open Antigravity → ")
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundColor(AntigravityTheme.textBody)
            let emphasis = Text("Remote Control")
                .font(PocketIonTypography.Style.subheadSemibold.fixedFont)
                .fontWeight(.bold)
                .foregroundColor(AntigravityTheme.inkReading)
            let tail = Text(" and point the camera at its QR code.")
                .font(PocketIonTypography.Style.subhead.fixedFont)
                .foregroundColor(AntigravityTheme.textBody)
            return Text("\(lead)\(emphasis)\(tail)")
        }
    }

    private var cameraFallbackPlaceholder: some View {
        VStack(spacing: PocketIonSpacing.s10) {
            Image(systemName: "qrcode.viewfinder")
                .font(.system(size: 42, weight: .light))
                .foregroundStyle(PocketIonPalette.inkDark.swiftUIColor.opacity(0.85))
            Text(lang.t("Camera Unavailable", "相机不可用"))
                .pocketIonFont(.calloutSemibold, maxPointSize: 18)
                .foregroundStyle(PocketIonPalette.inkDark.swiftUIColor)
            Text(lang.t(
                "Choose a QR screenshot from Photos or paste the link below.",
                "请从相册选择二维码截图，或在下方粘贴配对链接。"
            ))
            .pocketIonFont(.footnote, maxPointSize: 15)
            .foregroundStyle(PocketIonPalette.secondaryDark.swiftUIColor)
            .multilineTextAlignment(.center)
            .padding(.horizontal, PocketIonSpacing.s24)
        }
    }

    @discardableResult
    private func handleScannedCandidate(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return false }
        if RemoteHostInstance.parseRemoteControlTarget(trimmed) != nil
            || RemoteHostInstance.isDirectLANPairingURI(trimmed) {
            scannerErrorMessage = nil
            AntigravityHaptics.successNotification()
            onScannedQR(trimmed)
            return true
        } else {
            let singleLine = trimmed.replacingOccurrences(of: "\n", with: " ")
            let preview = singleLine.count <= 44 ? singleLine : "\(singleLine.prefix(41))..."
            scannerErrorMessage = lang.t(
                "Unrecognized QR content (\"\(preview)\"). Point at Antigravity Desktop's Remote Control QR or paste the link.",
                "无法识别二维码内容（\"\(preview)\"）。请对准 Antigravity 桌面端的远程控制二维码或粘贴链接。"
            )
            return false
        }
    }

    #if canImport(PhotosUI)
    private func decodeQRFromPhotoItem(_ item: PhotosPickerItem) async {
        guard let imageData = try? await item.loadTransferable(type: Data.self) else {
            scannerErrorMessage = lang.t("Could not load selected image.", "无法加载所选图片。")
            return
        }
        var payloads: [String] = []
        #if canImport(UIKit) && canImport(CoreImage)
        if let ciImage = CIImage(data: imageData, options: [.applyOrientationProperty: true]),
           let detector = CIDetector(
               ofType: CIDetectorTypeQRCode,
               context: nil,
               options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]
           ) {
            let features = detector.features(in: ciImage).compactMap { $0 as? CIQRCodeFeature }
            payloads.append(contentsOf: features.compactMap(\.messageString).filter { !$0.isEmpty })
        }
        #endif
        #if canImport(Vision)
        if payloads.isEmpty {
            let visionPayloads = await Task.detached(priority: .userInitiated) {
                Self.detectQRPayloadsWithVision(imageData: imageData)
            }.value
            payloads.append(contentsOf: visionPayloads)
        }
        #endif

        guard !payloads.isEmpty else {
            scannerErrorMessage = lang.t("No QR code found in the selected image.", "所选图片中未检测到二维码。")
            return
        }
        // Prefer the first recognized Antigravity QR if the screenshot contains multiple QR codes
        if let matching = payloads.first(where: {
            RemoteHostInstance.parseRemoteControlTarget($0) != nil || RemoteHostInstance.isDirectLANPairingURI($0)
        }) {
            _ = handleScannedCandidate(matching)
        } else {
            _ = handleScannedCandidate(payloads[0])
        }
    }

    #if canImport(Vision)
    private nonisolated static func detectQRPayloadsWithVision(imageData: Data) -> [String] {
        let request = VNDetectBarcodesRequest()
        request.symbologies = [.qr]
        let handler = VNImageRequestHandler(data: imageData, options: [:])
        do {
            try handler.perform([request])
            let observations = request.results ?? []
            return observations.compactMap(\.payloadStringValue).filter { !$0.isEmpty }
        } catch {
            return []
        }
    }
    #endif
    #endif
}

/// Circular Liquid Glass Photos icon label for `PhotosPicker` (keeps `@MainActor` isolation clean in Swift 6).
private struct QRViewfinderPhotosIconLabel: View {
    let color: Color

    var body: some View {
        Image(systemName: "photo.fill")
            .font(.system(size: PocketIonMetrics.IconSize.row, weight: .medium))
            .foregroundStyle(color)
            .frame(width: 40, height: 40)
            .antigravityLiquidGlass(in: Circle(), isInteractive: true)
            .frame(
                minWidth: PocketIonMetrics.minTouchTargetPt,
                minHeight: PocketIonMetrics.minTouchTargetPt,
                alignment: .trailing
            )
            .contentShape(Rectangle())
    }
}

/// Subtle horizontal scanline inside the QR reticle (Board 010).
/// Smoothly oscillates vertically when active, and stays centered static under Reduce Motion.
private struct QRViewfinderScanlineView: View {
    let color: Color
    let reduceMotion: Bool

    @State private var atBottom: Bool = false

    var body: some View {
        Capsule()
            .fill(color)
            .frame(height: 2)
            .shadow(color: color.opacity(0.60), radius: 7, x: 0, y: 0)
            .offset(y: reduceMotion ? 0 : (atBottom ? 58 : -58))
            .onAppear {
                guard !reduceMotion else { return }
                atBottom = false
                withAnimation(.easeInOut(duration: 2.2).repeatForever(autoreverses: true)) {
                    atBottom = true
                }
            }
            .onDisappear {
                atBottom = false
            }
    }
}

private struct QRViewfinderCornersShape: Shape {
    let cornerLength: CGFloat
    let cornerRadius: CGFloat

    func path(in rect: CGRect) -> Path {
        var path = Path()
        let len = min(cornerLength, min(rect.width, rect.height) * 0.35)
        let r = min(cornerRadius, len * 0.75)

        // Top-left corner
        path.move(to: CGPoint(x: rect.minX, y: rect.minY + len))
        path.addLine(to: CGPoint(x: rect.minX, y: rect.minY + r))
        path.addQuadCurve(
            to: CGPoint(x: rect.minX + r, y: rect.minY),
            control: CGPoint(x: rect.minX, y: rect.minY)
        )
        path.addLine(to: CGPoint(x: rect.minX + len, y: rect.minY))

        // Top-right corner
        path.move(to: CGPoint(x: rect.maxX - len, y: rect.minY))
        path.addLine(to: CGPoint(x: rect.maxX - r, y: rect.minY))
        path.addQuadCurve(
            to: CGPoint(x: rect.maxX, y: rect.minY + r),
            control: CGPoint(x: rect.maxX, y: rect.minY)
        )
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.minY + len))

        // Bottom-right corner
        path.move(to: CGPoint(x: rect.maxX, y: rect.maxY - len))
        path.addLine(to: CGPoint(x: rect.maxX, y: rect.maxY - r))
        path.addQuadCurve(
            to: CGPoint(x: rect.maxX - r, y: rect.maxY),
            control: CGPoint(x: rect.maxX, y: rect.maxY)
        )
        path.addLine(to: CGPoint(x: rect.maxX - len, y: rect.maxY))

        // Bottom-left corner
        path.move(to: CGPoint(x: rect.minX + len, y: rect.maxY))
        path.addLine(to: CGPoint(x: rect.minX + r, y: rect.maxY))
        path.addQuadCurve(
            to: CGPoint(x: rect.minX, y: rect.maxY - r),
            control: CGPoint(x: rect.minX, y: rect.maxY)
        )
        path.addLine(to: CGPoint(x: rect.minX, y: rect.maxY - len))

        return path
    }
}

#if canImport(UIKit) && canImport(AVFoundation)
private struct QRCameraPreviewRepresentable: UIViewControllerRepresentable {
    let requestedTorchOn: Bool
    let requestedZoomDisplay: CGFloat?
    let requestedZoomNonce: Int
    let requestedRefocusNonce: Int
    let onCodeDetected: (String) -> Bool
    let onCameraUnavailable: (String) -> Void
    let onCapabilitiesUpdated: (CGFloat, CGFloat, Bool, Bool) -> Void

    func makeUIViewController(context: Context) -> QRCameraScannerViewController {
        let vc = QRCameraScannerViewController()
        vc.onCodeDetected = onCodeDetected
        vc.onCameraUnavailable = onCameraUnavailable
        vc.onCapabilitiesUpdated = onCapabilitiesUpdated
        return vc
    }

    func updateUIViewController(_ uiViewController: QRCameraScannerViewController, context: Context) {
        uiViewController.onCodeDetected = onCodeDetected
        uiViewController.onCameraUnavailable = onCameraUnavailable
        uiViewController.onCapabilitiesUpdated = onCapabilitiesUpdated
        uiViewController.applyRequestedTorch(requestedTorchOn)
        if let requestedZoomDisplay {
            uiViewController.applyRequestedZoom(requestedZoomDisplay, nonce: requestedZoomNonce)
        }
        uiViewController.applyRequestedRefocus(nonce: requestedRefocusNonce)
    }
}

/// Queue-isolated AVFoundation + Vision camera controller supporting multi-cam macro auto-switching,
/// fast continuous full-range autofocus, automatic zoom for small/distant QR codes, tap-to-focus/expose,
/// pinch-to-zoom, torch, and decoupled hardware ISP + Vision QR decoding.
private final class QRCameraSessionController: NSObject, @unchecked Sendable,
    AVCaptureMetadataOutputObjectsDelegate,
    AVCaptureVideoDataOutputSampleBufferDelegate
{
    let captureSession = AVCaptureSession()

    private let sessionQueue = DispatchQueue(
        label: "com.thousandtimes.pocketion.qr.session",
        qos: .userInitiated
    )
    private let metadataQueue = DispatchQueue(
        label: "com.thousandtimes.pocketion.qr.metadata",
        qos: .userInitiated
    )
    private let visionQueue = DispatchQueue(
        label: "com.thousandtimes.pocketion.qr.vision",
        qos: .userInitiated
    )
    private let detectionLock = NSLock()
    private var isDetectionPaused = false
    private var lastVisionScanTimestamp: TimeInterval = 0

    // Accessed strictly on `sessionQueue`
    private var videoDevice: AVCaptureDevice?
    private var base1xZoomFactor: CGFloat = 1.0
    private var currentDisplayZoom: CGFloat = 1.0
    private var maxDisplayZoom: CGFloat = 2.0
    private var isConfigured = false
    private var userManuallyAdjustedZoom = false
    private var lastAutoZoomTimestamp: TimeInterval = 0
    private var subjectAreaObserver: NSObjectProtocol?
    private var restoreContinuousAFWorkItem: DispatchWorkItem?
    private let rotationAngleLock = NSLock()
    private var currentCaptureRotationAngle: CGFloat = 90.0

    struct UncheckedSendableCaptureDevice: @unchecked Sendable {
        let device: AVCaptureDevice
    }

    var onDetectedPayloads: (@Sendable ([String]) -> Void)?
    var onCameraUnavailable: (@Sendable (String) -> Void)?
    var onCapabilitiesChanged: (@Sendable (_ displayZoom: CGFloat, _ maxDisplayZoom: CGFloat, _ hasTorch: Bool, _ isTorchOn: Bool) -> Void)?
    var onVideoDeviceConfigured: (@Sendable (UncheckedSendableCaptureDevice) -> Void)?

    func updateCaptureRotationAngle(_ angle: CGFloat) {
        rotationAngleLock.lock()
        currentCaptureRotationAngle = angle
        rotationAngleLock.unlock()
    }

    private func currentVisionImageOrientation() -> CGImagePropertyOrientation {
        rotationAngleLock.lock()
        let angle = currentCaptureRotationAngle
        rotationAngleLock.unlock()
        let normalized = Int(angle.rounded()) % 360
        switch normalized {
        case 0: return .up
        case 180: return .down
        case 270: return .left
        default: return .right
        }
    }

    deinit {
        if let subjectAreaObserver {
            NotificationCenter.default.removeObserver(subjectAreaObserver)
        }
        restoreContinuousAFWorkItem?.cancel()
    }

    func setDetectionPaused(_ paused: Bool) {
        detectionLock.lock()
        isDetectionPaused = paused
        detectionLock.unlock()
    }

    private func readDetectionPaused() -> Bool {
        detectionLock.lock()
        let paused = isDetectionPaused
        detectionLock.unlock()
        return paused
    }

    func configureAndStart() {
        sessionQueue.async { [weak self] in
            self?.configureAndStartOnSessionQueue()
        }
    }

    func resumeIfConfigured() {
        sessionQueue.async { [weak self] in
            guard let self, self.isConfigured, !self.readDetectionPaused() else { return }
            if !self.captureSession.isRunning {
                self.captureSession.startRunning()
            }
            if let device = self.videoDevice {
                self.configureContinuousAutofocus(on: device)
            }
        }
    }

    func stopRunning() {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            self.restoreContinuousAFWorkItem?.cancel()
            self.restoreContinuousAFWorkItem = nil
            if let device = self.videoDevice, device.hasTorch, device.torchMode != .off {
                do {
                    try device.lockForConfiguration()
                    device.torchMode = .off
                    device.unlockForConfiguration()
                } catch {}
            }
            if self.captureSession.isRunning {
                self.captureSession.stopRunning()
            }
        }
    }

    func setTorchEnabled(_ enabled: Bool) {
        sessionQueue.async { [weak self] in
            guard let self, let device = self.videoDevice, device.hasTorch, device.isTorchAvailable else {
                return
            }
            let targetMode: AVCaptureDevice.TorchMode = enabled ? .on : .off
            guard device.torchMode != targetMode else { return }
            do {
                try device.lockForConfiguration()
                if enabled, device.isTorchModeSupported(.on) {
                    try device.setTorchModeOn(level: AVCaptureDevice.maxAvailableTorchLevel)
                } else {
                    device.torchMode = .off
                }
                device.unlockForConfiguration()
            } catch {}
            self.publishCapabilities(for: device)
        }
    }

    func setDisplayZoom(_ requestedDisplayZoom: CGFloat, animated: Bool = true, isUserInitiated: Bool = true) {
        sessionQueue.async { [weak self] in
            guard let self else { return }
            if isUserInitiated {
                self.userManuallyAdjustedZoom = true
            }
            self.applyDisplayZoomOnSessionQueue(requestedDisplayZoom, animated: animated)
        }
    }

    private func applyDisplayZoomOnSessionQueue(_ requestedDisplayZoom: CGFloat, animated: Bool) {
        guard let device = self.videoDevice else { return }
        let clampedDisplay = max(1.0, min(self.maxDisplayZoom, requestedDisplayZoom))
        let rawZoom = max(
            device.minAvailableVideoZoomFactor,
            min(device.activeFormat.videoMaxZoomFactor, self.base1xZoomFactor * clampedDisplay)
        )
        do {
            try device.lockForConfiguration()
            if animated {
                device.ramp(toVideoZoomFactor: rawZoom, withRate: 6.0)
            } else {
                device.cancelVideoZoomRamp()
                device.videoZoomFactor = rawZoom
            }
            if device.isAutoFocusRangeRestrictionSupported {
                device.autoFocusRangeRestriction = .none
            }
            device.unlockForConfiguration()
            self.currentDisplayZoom = rawZoom / max(self.base1xZoomFactor, 0.01)
            self.publishCapabilities(for: device)
        } catch {}
    }

    func currentDisplayZoomSnapshot() -> CGFloat {
        sessionQueue.sync { currentDisplayZoom }
    }

    func focusAndExpose(at devicePoint: CGPoint) {
        sessionQueue.async { [weak self] in
            guard let self, let device = self.videoDevice else { return }
            self.restoreContinuousAFWorkItem?.cancel()

            let clampedPoint = CGPoint(
                x: max(0.0, min(1.0, devicePoint.x)),
                y: max(0.0, min(1.0, devicePoint.y))
            )

            do {
                try device.lockForConfiguration()
                if device.isAutoFocusRangeRestrictionSupported {
                    device.autoFocusRangeRestriction = .none
                }
                if device.isSmoothAutoFocusSupported {
                    device.isSmoothAutoFocusEnabled = false
                }
                if device.isFocusPointOfInterestSupported {
                    device.focusPointOfInterest = clampedPoint
                }
                if device.isFocusModeSupported(.autoFocus) {
                    device.focusMode = .autoFocus
                } else if device.isFocusModeSupported(.continuousAutoFocus) {
                    device.focusMode = .continuousAutoFocus
                }
                if device.isExposurePointOfInterestSupported {
                    device.exposurePointOfInterest = clampedPoint
                }
                if device.isExposureModeSupported(.autoExpose) {
                    device.exposureMode = .autoExpose
                } else if device.isExposureModeSupported(.continuousAutoExposure) {
                    device.exposureMode = .continuousAutoExposure
                }
                device.isSubjectAreaChangeMonitoringEnabled = true
                device.unlockForConfiguration()
            } catch {}

            // Quickly resume continuous AF/AE after tap-to-focus so moving the phone never feels stuck.
            let restoreWork = DispatchWorkItem { [weak self] in
                guard let self, let activeDevice = self.videoDevice else { return }
                self.configureContinuousAutofocus(
                    on: activeDevice,
                    centerPoint: clampedPoint
                )
            }
            self.restoreContinuousAFWorkItem = restoreWork
            self.sessionQueue.asyncAfter(deadline: .now() + 1.2, execute: restoreWork)
        }
    }

    func triggerCenterRefocus() {
        focusAndExpose(at: CGPoint(x: 0.5, y: 0.5))
    }

    private func maybeAutoZoom(forNormalizedCodeMaxSide maxSide: CGFloat) {
        sessionQueue.async { [weak self] in
            guard let self,
                  !self.userManuallyAdjustedZoom,
                  !self.readDetectionPaused(),
                  self.captureSession.isRunning else {
                return
            }
            let now = ProcessInfo.processInfo.systemUptime
            guard now - self.lastAutoZoomTimestamp >= 0.9 else { return }
            guard let targetZoom = Self.computeAutoZoomDisplayTarget(
                currentDisplayZoom: self.currentDisplayZoom,
                maxDisplayZoom: self.maxDisplayZoom,
                normalizedCodeMaxSide: maxSide
            ) else {
                return
            }
            self.lastAutoZoomTimestamp = now
            self.applyDisplayZoomOnSessionQueue(targetZoom, animated: true)
        }
    }

    static func computeAutoZoomDisplayTarget(
        currentDisplayZoom: CGFloat,
        maxDisplayZoom: CGFloat,
        normalizedCodeMaxSide: CGFloat
    ) -> CGFloat? {
        guard normalizedCodeMaxSide > 0.01, normalizedCodeMaxSide < 0.24 else {
            return nil
        }
        let maxAutoZoom = min(2.5, maxDisplayZoom)
        guard maxAutoZoom > currentDisplayZoom + 0.15 else {
            return nil
        }
        let desiredScale = min(1.8, 0.30 / normalizedCodeMaxSide)
        let candidate = min(maxAutoZoom, currentDisplayZoom * desiredScale)
        guard candidate - currentDisplayZoom >= 0.15 else {
            return nil
        }
        return candidate
    }

    private func configureAndStartOnSessionQueue() {
        if isConfigured {
            if !captureSession.isRunning, !readDetectionPaused() {
                captureSession.startRunning()
            }
            return
        }

        guard let videoDevice = Self.selectOptimalBackCamera(),
              let videoInput = try? AVCaptureDeviceInput(device: videoDevice) else {
            onCameraUnavailable?("No physical camera available on this device.")
            return
        }

        captureSession.beginConfiguration()
        if captureSession.canSetSessionPreset(.hd1920x1080) {
            captureSession.sessionPreset = .hd1920x1080
        } else if captureSession.canSetSessionPreset(.high) {
            captureSession.sessionPreset = .high
        }

        guard captureSession.canAddInput(videoInput) else {
            captureSession.commitConfiguration()
            onCameraUnavailable?("Unable to attach camera input.")
            return
        }
        captureSession.addInput(videoInput)

        let metadataOutput = AVCaptureMetadataOutput()
        guard captureSession.canAddOutput(metadataOutput) else {
            captureSession.commitConfiguration()
            onCameraUnavailable?("Unable to attach QR metadata scanner.")
            return
        }
        captureSession.addOutput(metadataOutput)
        // Dedicated queue keeps hardware ISP QR detection completely unblocked by Vision frames.
        metadataOutput.setMetadataObjectsDelegate(self, queue: metadataQueue)
        if metadataOutput.availableMetadataObjectTypes.contains(.qr) {
            metadataOutput.metadataObjectTypes = [.qr]
        }

        #if canImport(Vision)
        let videoDataOutput = AVCaptureVideoDataOutput()
        videoDataOutput.alwaysDiscardsLateVideoFrames = true
        videoDataOutput.videoSettings = [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarFullRange
        ]
        if captureSession.canAddOutput(videoDataOutput) {
            captureSession.addOutput(videoDataOutput)
            videoDataOutput.setSampleBufferDelegate(self, queue: visionQueue)
        }
        #endif

        captureSession.commitConfiguration()

        self.videoDevice = videoDevice
        self.userManuallyAdjustedZoom = false
        self.lastAutoZoomTimestamp = 0
        configureInitialOptics(on: videoDevice)
        observeSubjectAreaChanges(for: videoDevice)
        isConfigured = true
        publishCapabilities(for: videoDevice)
        onVideoDeviceConfigured?(UncheckedSendableCaptureDevice(device: videoDevice))

        if !readDetectionPaused() {
            captureSession.startRunning()
        }
    }

    /// True when the device has any video capture device. The Simulator and some Macs running
    /// the iPad app have none; asking for camera permission there only shows an alert that can
    /// never lead to a working scanner.
    static var hasAnyVideoCaptureDevice: Bool {
        selectOptimalBackCamera() != nil
    }

    /// Prefer virtual multi-camera devices (`.builtInTripleCamera` / `.builtInDualWideCamera`)
    /// so iPhone Pro & iPhone 16+ models automatically switch to Ultra-Wide Macro at close range,
    /// with an `.unspecified` position fallback for foldable iPhone Duo postures.
    private static func selectOptimalBackCamera() -> AVCaptureDevice? {
        let preferredTypes: [AVCaptureDevice.DeviceType] = [
            .builtInTripleCamera,
            .builtInDualWideCamera,
            .builtInDualCamera,
            .builtInWideAngleCamera
        ]
        let backDiscovery = AVCaptureDevice.DiscoverySession(
            deviceTypes: preferredTypes,
            mediaType: .video,
            position: .back
        )
        if let backCamera = backDiscovery.devices.first {
            return backCamera
        }
        let anyDiscovery = AVCaptureDevice.DiscoverySession(
            deviceTypes: preferredTypes,
            mediaType: .video,
            position: .unspecified
        )
        return anyDiscovery.devices.first ?? AVCaptureDevice.default(for: .video)
    }

    private func configureInitialOptics(on device: AVCaptureDevice) {
        let startsOnUltraWide = device.constituentDevices.first?.deviceType == .builtInUltraWideCamera
        let switchOverToWide: CGFloat = startsOnUltraWide
            ? CGFloat(device.virtualDeviceSwitchOverVideoZoomFactors.first?.doubleValue ?? 2.0)
            : 1.0
        let safeBase1x = max(
            device.minAvailableVideoZoomFactor,
            min(device.activeFormat.videoMaxZoomFactor, switchOverToWide)
        )
        base1xZoomFactor = safeBase1x
        maxDisplayZoom = min(4.0, max(1.0, device.activeFormat.videoMaxZoomFactor / max(safeBase1x, 0.01)))

        // Determine if an autofocus-capable ultra-wide macro lens is available inside the virtual device.
        let hasMacroUltraWide = device.constituentDevices.contains { constituent in
            constituent.deviceType == .builtInUltraWideCamera
                && (constituent.isFocusModeSupported(.continuousAutoFocus) || constituent.isFocusModeSupported(.autoFocus))
        }
        let wideConstituent = device.constituentDevices.first { $0.deviceType == .builtInWideAngleCamera } ?? device
        let wideMinFocusMm = wideConstituent.minimumFocusDistance

        // WWDC21 barcode optics rule: if the phone lacks macro ultra-wide AND the Wide lens has a long
        // minimum focus distance (>140mm), start slightly zoomed in (1.5x) so users naturally hold the phone
        // at a sharp focusable distance while keeping the QR code large enough for instant decoding.
        let recommendedDisplayZoom: CGFloat = (!hasMacroUltraWide && wideMinFocusMm > 140)
            ? min(1.5, maxDisplayZoom)
            : 1.0
        let initialRawZoom = max(
            device.minAvailableVideoZoomFactor,
            min(device.activeFormat.videoMaxZoomFactor, safeBase1x * recommendedDisplayZoom)
        )

        do {
            try device.lockForConfiguration()
            if device.isVirtualDevice,
               device.primaryConstituentDeviceSwitchingBehavior != .unsupported {
                device.setPrimaryConstituentDeviceSwitchingBehavior(
                    .auto,
                    restrictedSwitchingBehaviorConditions: []
                )
            }
            device.videoZoomFactor = initialRawZoom
            device.unlockForConfiguration()
        } catch {}

        currentDisplayZoom = initialRawZoom / max(safeBase1x, 0.01)
        configureContinuousAutofocus(on: device)
    }

    private func configureContinuousAutofocus(
        on device: AVCaptureDevice,
        centerPoint: CGPoint = CGPoint(x: 0.5, y: 0.5)
    ) {
        do {
            try device.lockForConfiguration()
            defer { device.unlockForConfiguration() }

            if device.isFocusPointOfInterestSupported {
                device.focusPointOfInterest = centerPoint
            }
            if device.isFocusModeSupported(.continuousAutoFocus) {
                device.focusMode = .continuousAutoFocus
            } else if device.isFocusModeSupported(.autoFocus) {
                device.focusMode = .autoFocus
            }
            if device.isAutoFocusRangeRestrictionSupported {
                // Keep full range unlocked so desktop monitors at 30-70cm focus as cleanly as close-ups.
                device.autoFocusRangeRestriction = .none
            }
            if device.isSmoothAutoFocusSupported {
                // Disable slow video smooth-AF so the focus motor snaps immediately for QR scanning.
                device.isSmoothAutoFocusEnabled = false
            }
            if device.isExposurePointOfInterestSupported {
                device.exposurePointOfInterest = centerPoint
            }
            if device.isExposureModeSupported(.continuousAutoExposure) {
                device.exposureMode = .continuousAutoExposure
            }
            if device.isLowLightBoostSupported {
                device.automaticallyEnablesLowLightBoostWhenAvailable = true
            }
            device.isSubjectAreaChangeMonitoringEnabled = true
        } catch {}
    }

    private func observeSubjectAreaChanges(for device: AVCaptureDevice) {
        if let existing = subjectAreaObserver {
            NotificationCenter.default.removeObserver(existing)
        }
        subjectAreaObserver = NotificationCenter.default.addObserver(
            forName: AVCaptureDevice.subjectAreaDidChangeNotification,
            object: device,
            queue: nil
        ) { [weak self] _ in
            guard let self else { return }
            self.sessionQueue.async { [weak self] in
                guard let self, let activeDevice = self.videoDevice else { return }
                // Only unlock back to continuous AF/AE when currently locked by a manual tap-to-focus.
                guard activeDevice.focusMode != .continuousAutoFocus
                    || activeDevice.exposureMode != .continuousAutoExposure else {
                    return
                }
                self.restoreContinuousAFWorkItem?.cancel()
                self.restoreContinuousAFWorkItem = nil
                self.configureContinuousAutofocus(
                    on: activeDevice,
                    centerPoint: CGPoint(x: 0.5, y: 0.5)
                )
            }
        }
    }

    private func publishCapabilities(for device: AVCaptureDevice) {
        let zoom = currentDisplayZoom
        let maxZoom = maxDisplayZoom
        let hasTorch = device.hasTorch && device.isTorchAvailable
        let isTorchOn = device.hasTorch && device.torchMode == .on
        onCapabilitiesChanged?(zoom, maxZoom, hasTorch, isTorchOn)
    }

    // MARK: - AVCaptureMetadataOutputObjectsDelegate (Hardware ISP QR path)

    func metadataOutput(
        _ output: AVCaptureMetadataOutput,
        didOutput metadataObjects: [AVMetadataObject],
        from connection: AVCaptureConnection
    ) {
        guard !readDetectionPaused() else { return }
        var payloads: [String] = []
        var largestUndecodedSide: CGFloat = 0
        for obj in metadataObjects {
            guard let readable = obj as? AVMetadataMachineReadableCodeObject,
                  readable.type == .qr else {
                continue
            }
            if let stringValue = readable.stringValue, !stringValue.isEmpty {
                payloads.append(stringValue)
            } else {
                let side = max(readable.bounds.width, readable.bounds.height)
                largestUndecodedSide = max(largestUndecodedSide, side)
            }
        }
        if !payloads.isEmpty {
            onDetectedPayloads?(payloads)
        } else if largestUndecodedSide > 0 {
            maybeAutoZoom(forNormalizedCodeMaxSide: largestUndecodedSide)
        }
    }

    // MARK: - AVCaptureVideoDataOutputSampleBufferDelegate (Vision fallback + auto-zoom hint)

    #if canImport(Vision)
    func captureOutput(
        _ output: AVCaptureOutput,
        didOutput sampleBuffer: CMSampleBuffer,
        from connection: AVCaptureConnection
    ) {
        guard !readDetectionPaused() else { return }
        let now = ProcessInfo.processInfo.systemUptime
        guard now - lastVisionScanTimestamp >= 0.25 else { return }
        lastVisionScanTimestamp = now

        guard let pixelBuffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let request = VNDetectBarcodesRequest()
        request.symbologies = [.qr]
        let handler = VNImageRequestHandler(cvPixelBuffer: pixelBuffer, orientation: currentVisionImageOrientation(), options: [:])
        do {
            try handler.perform([request])
            let observations = request.results ?? []
            let payloads = observations
                .compactMap(\.payloadStringValue)
                .filter { !$0.isEmpty }
            if !payloads.isEmpty {
                onDetectedPayloads?(payloads)
            } else if let largestSide = observations
                .map({ max($0.boundingBox.width, $0.boundingBox.height) })
                .max(),
                largestSide > 0 {
                maybeAutoZoom(forNormalizedCodeMaxSide: largestSide)
            }
        } catch {
            // Ignore transient Vision frame decode failures
        }
    }
    #endif
}

private final class QRCameraScannerViewController: UIViewController {
    var onCodeDetected: ((String) -> Bool)?
    var onCameraUnavailable: ((String) -> Void)?
    var onCapabilitiesUpdated: ((CGFloat, CGFloat, Bool, Bool) -> Void)?

    private let sessionController = QRCameraSessionController()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
    private var previewRotationObservation: NSKeyValueObservation?
    private var captureRotationObservation: NSKeyValueObservation?
    private var focusRingView: UIView?
    private var didEmitCode = false
    private var lastRejectedValue: String?
    private var lastRejectedAt: Date = .distantPast
    private var lastHandledZoomNonce: Int = 0
    private var lastHandledRefocusNonce: Int = 0
    private var pinchStartDisplayZoom: CGFloat = 1.0

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .clear
        setupPreviewLayerAndGestures()
        wireSessionCallbacks()
        checkPermissionAndConfigure()
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        if !didEmitCode {
            sessionController.resumeIfConfigured()
        }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        previewLayer?.frame = view.bounds
        updatePreviewRotation()
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        sessionController.stopRunning()
    }

    func applyRequestedTorch(_ enabled: Bool) {
        sessionController.setTorchEnabled(enabled)
    }

    func applyRequestedZoom(_ displayZoom: CGFloat, nonce: Int) {
        guard nonce != lastHandledZoomNonce else { return }
        lastHandledZoomNonce = nonce
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        sessionController.setDisplayZoom(displayZoom, animated: true)
    }

    func applyRequestedRefocus(nonce: Int) {
        guard nonce != lastHandledRefocusNonce else { return }
        lastHandledRefocusNonce = nonce
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        let center = CGPoint(x: view.bounds.midX, y: view.bounds.midY)
        animateFocusRing(at: center)
        sessionController.triggerCenterRefocus()
    }

    private func setupPreviewLayerAndGestures() {
        let layer = AVCaptureVideoPreviewLayer(session: sessionController.captureSession)
        layer.videoGravity = .resizeAspectFill
        layer.frame = view.bounds
        view.layer.addSublayer(layer)
        self.previewLayer = layer

        let ring = UIView(frame: CGRect(x: 0, y: 0, width: 68, height: 68))
        ring.backgroundColor = .clear
        ring.layer.borderWidth = 2.0
        ring.layer.borderColor = PocketIonPalette.ionBlueDark.uiColor.withAlphaComponent(0.95).cgColor
        ring.layer.cornerRadius = 14
        ring.alpha = 0
        ring.isUserInteractionEnabled = false
        view.addSubview(ring)
        self.focusRingView = ring

        let tapGesture = UITapGestureRecognizer(target: self, action: #selector(handleTapToFocus(_:)))
        view.addGestureRecognizer(tapGesture)

        let pinchGesture = UIPinchGestureRecognizer(target: self, action: #selector(handlePinchToZoom(_:)))
        view.addGestureRecognizer(pinchGesture)
    }

    private func wireSessionCallbacks() {
        sessionController.onDetectedPayloads = { [weak self] payloads in
            Task { @MainActor [weak self] in
                guard let self else { return }
                for payload in payloads {
                    if self.didEmitCode { break }
                    self.handleDetectedString(payload)
                }
            }
        }
        sessionController.onCameraUnavailable = { [weak self] reason in
            Task { @MainActor [weak self] in
                self?.onCameraUnavailable?(reason)
            }
        }
        sessionController.onCapabilitiesChanged = { [weak self] displayZoom, maxZoom, hasTorch, isTorchOn in
            Task { @MainActor [weak self] in
                self?.onCapabilitiesUpdated?(displayZoom, maxZoom, hasTorch, isTorchOn)
            }
        }
        sessionController.onVideoDeviceConfigured = { [weak self] deviceBox in
            Task { @MainActor [weak self] in
                self?.configureRotationCoordinator(for: deviceBox.device)
            }
        }
    }

    /// Uses `AVCaptureDevice.RotationCoordinator` so preview and Vision QR orientation stay
    /// horizon-level across folded/unfolded/landscape postures on iPhone Duo and standard iPhones.
    private func configureRotationCoordinator(for device: AVCaptureDevice) {
        guard let previewLayer else { return }
        previewRotationObservation?.invalidate()
        captureRotationObservation?.invalidate()
        let coordinator = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: previewLayer)
        self.rotationCoordinator = coordinator
        let controller = self.sessionController
        applyPreviewRotationAngle(coordinator.videoRotationAngleForHorizonLevelPreview)
        controller.updateCaptureRotationAngle(coordinator.videoRotationAngleForHorizonLevelCapture)
        previewRotationObservation = coordinator.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.new]) { [weak self] _, change in
            guard let angle = change.newValue else { return }
            Task { @MainActor [weak self] in
                self?.applyPreviewRotationAngle(angle)
            }
        }
        captureRotationObservation = coordinator.observe(\.videoRotationAngleForHorizonLevelCapture, options: [.new]) { _, change in
            guard let angle = change.newValue else { return }
            controller.updateCaptureRotationAngle(angle)
        }
    }

    private func applyPreviewRotationAngle(_ angle: CGFloat) {
        guard let connection = previewLayer?.connection else { return }
        if connection.isVideoRotationAngleSupported(angle) {
            connection.videoRotationAngle = angle
        }
    }

    private func updatePreviewRotation() {
        if let coordinator = rotationCoordinator {
            applyPreviewRotationAngle(coordinator.videoRotationAngleForHorizonLevelPreview)
            sessionController.updateCaptureRotationAngle(coordinator.videoRotationAngleForHorizonLevelCapture)
            return
        }
        let angle: CGFloat
        switch view.window?.windowScene?.interfaceOrientation {
        case .landscapeLeft:
            angle = 180
        case .landscapeRight:
            angle = 0
        case .portraitUpsideDown:
            angle = 270
        default:
            angle = 90
        }
        applyPreviewRotationAngle(angle)
        sessionController.updateCaptureRotationAngle(angle)
    }

    @objc private func handleTapToFocus(_ recognizer: UITapGestureRecognizer) {
        guard let previewLayer else { return }
        let locationInView = recognizer.location(in: view)
        let devicePoint = previewLayer.captureDevicePointConverted(fromLayerPoint: locationInView)
        UIImpactFeedbackGenerator(style: .light).impactOccurred()
        animateFocusRing(at: locationInView)
        sessionController.focusAndExpose(at: devicePoint)
    }

    @objc private func handlePinchToZoom(_ recognizer: UIPinchGestureRecognizer) {
        switch recognizer.state {
        case .began:
            pinchStartDisplayZoom = sessionController.currentDisplayZoomSnapshot()
        case .changed:
            let nextZoom = pinchStartDisplayZoom * recognizer.scale
            sessionController.setDisplayZoom(nextZoom, animated: false)
        default:
            break
        }
    }

    private func animateFocusRing(at point: CGPoint) {
        guard let focusRingView else { return }
        focusRingView.layer.removeAllAnimations()
        focusRingView.center = point
        focusRingView.transform = CGAffineTransform(scaleX: 1.35, y: 1.35)
        focusRingView.alpha = 1.0

        UIView.animate(
            withDuration: 0.22,
            delay: 0,
            options: [.curveEaseOut, .beginFromCurrentState]
        ) {
            focusRingView.transform = .identity
        } completion: { _ in
            UIView.animate(
                withDuration: 0.35,
                delay: 0.75,
                options: [.curveEaseIn, .beginFromCurrentState]
            ) {
                focusRingView.alpha = 0
            }
        }
    }

    private func checkPermissionAndConfigure() {
        // No camera hardware (Simulator): go straight to the manual-link fallback instead of
        // raising the system Camera permission alert, which would sit over the sheet with
        // nothing to scan afterwards. Batch #61: that alert swallowed the QR sheet's Close tap.
        guard QRCameraSessionController.hasAnyVideoCaptureDevice else {
            // Hop to the next main-actor turn like the session controller's own callback, so
            // SwiftUI state is not changed while the representable is being made.
            Task { @MainActor [weak self] in
                self?.onCameraUnavailable?("No physical camera available on this device.")
            }
            return
        }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized:
            sessionController.configureAndStart()
        case .notDetermined:
            Task { @MainActor [weak self] in
                let granted = await AVCaptureDevice.requestAccess(for: .video)
                if granted {
                    self?.sessionController.configureAndStart()
                } else {
                    self?.onCameraUnavailable?("Camera permission denied. Enable Camera in iOS Settings or scan a screenshot.")
                }
            }
        default:
            onCameraUnavailable?("Camera access is disabled in iOS Settings.")
        }
    }

    private func handleDetectedString(_ stringValue: String) {
        guard !didEmitCode else { return }
        if let lastRejectedValue,
           lastRejectedValue == stringValue,
           Date().timeIntervalSince(lastRejectedAt) < 1.5 {
            return
        }
        let accepted = onCodeDetected?(stringValue) ?? false
        if accepted {
            didEmitCode = true
            sessionController.setDetectionPaused(true)
            sessionController.stopRunning()
        } else {
            lastRejectedValue = stringValue
            lastRejectedAt = Date()
        }
    }
}
#endif
