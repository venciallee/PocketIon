import SwiftUI
import AntigravityData
import os
#if canImport(PhotosUI)
import PhotosUI
#endif
#if canImport(UIKit)
import UIKit
import AVFoundation
#endif
#if canImport(Vision)
import Vision
#endif

/// Pairs with the QR code Antigravity shows on the computer (`https://antigravity.google.com/r/<id>`), from the
/// camera, a picture or a pasted link. The rows under the camera say where the code is
/// (`RemoteControlPairingGuide`), `PairingScan` decides what happens with what was read. UE `v2-ios-qr-scan`.
public struct RemoteControlQRScannerSheet: View {
    /// For pictures of the page and UI tests: the simulator has no camera and always has a network.
    struct Showcase {
        var scan = PairingScan()
        var hasCamera = true
    }

    private static let logger = Logger(subsystem: "com.thousandtimes.pocketion", category: "PairingScanner")
    /// Text at 200 %. Above that the names no longer fit in a row.
    private static let largestText: CGFloat = 2
    /// A row has one line at 100 %, up to this many with the largest text.
    static let linesOfLargeText = 3

    private let store: AntigravitySessionStore
    private let onScannedQR: (String) -> Void
    private let onDismiss: () -> Void
    private let showcase: Showcase?

    @Environment(\.appLanguage) private var lang
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @Environment(\.openURL) private var openURL
    @ScaledMetric(relativeTo: .callout) private var textScale: CGFloat = 1
    @State private var scan: PairingScan
    @State private var isCameraAvailable: Bool
    @State private var isLinkExpanded: Bool
    @State private var linkDraft = ""
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var hasTorch: Bool
    @State private var isTorchOn = false

    public init(
        store: AntigravitySessionStore,
        onScannedQR: @escaping (String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        self.init(store: store, showcase: nil, onScannedQR: onScannedQR, onDismiss: onDismiss)
    }

    init(
        store: AntigravitySessionStore,
        showcase: Showcase?,
        onScannedQR: @escaping (String) -> Void,
        onDismiss: @escaping () -> Void
    ) {
        let hasCamera = showcase?.hasCamera ?? QRCameraSessionController.mayLook
        self.store = store
        self.showcase = showcase
        self.onScannedQR = onScannedQR
        self.onDismiss = onDismiss
        _scan = State(initialValue: showcase?.scan ?? PairingScan())
        _isCameraAvailable = State(initialValue: hasCamera)
        _isLinkExpanded = State(initialValue: !hasCamera)
        _hasTorch = State(initialValue: showcase != nil)
    }

    public var body: some View {
        VStack(spacing: 0) {
            header
                .padding(PocketIonSpec.Distance.edge)
            ScrollView {
                VStack(alignment: .leading, spacing: PocketIonSpec.Distance.section) {
                    if isCameraAvailable {
                        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.underTitle) {
                            picture
                            if noticePlace == .underCamera { noticeRow }
                        }
                    }
                    PairingStepsSection(lang: lang)
                    if isCameraAvailable {
                        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.underTitle) {
                            linkCard
                            endAccessNote
                        }
                    } else {
                        linkCard
                        VStack(alignment: .leading, spacing: PocketIonSpec.Distance.underTitle) {
                            allowCameraCard
                            endAccessNote
                        }
                    }
                }
                .padding(.horizontal, PocketIonSpec.Distance.edge)
                .padding(.bottom, PocketIonSpec.Distance.edge)
            }
            .scrollBounceBehavior(.basedOnSize)
            .scrollDismissesKeyboard(.interactively)
        }
        .environment(\.pocketIonLargestText, Self.largestText)
        .antigravityLiquidGlassSheetSurface(isNativeSheet: true)
        .pocketIonModalSheetPresentation(
            preset: .largeOnly,
            dragIndicator: .hidden,
            disableDuoVerticalBar: true,
            duoPlacement: .centered
        )
        // Nothing is paired yet, so nothing else has asked whether there is a network.
        .onAppear { store.startNetworkPathMonitoringIfNeeded() }
        .onChange(of: selectedPhotoItem) { _, newItem in
            guard let newItem else { return }
            Task { await readPicture(newItem) }
        }
    }

    private var header: some View {
        PocketIonSheetHeaderBar(title: lang.t("Pair via QR code", "扫描二维码配对"), horizontalPadding: 0) {
            PocketIonSheetNestedIconButton(
                systemImage: "xmark",
                diameter: PocketIonSpec.Button.bar,
                accessibilityLabel: PocketIonWords.close(lang),
                accessibilityIdentifier: "btn-qr-close",
                action: onDismiss
            )
        } trailing: {
            EmptyView()
        }
    }

    // MARK: Camera

    private var picture: some View {
        let height = RemoteControlPairingGuide.pictureHeight(textScale: textScale)
        let shape = RoundedRectangle(cornerRadius: PocketIonSpec.Corner.box, style: .continuous)
        return ZStack {
            shape.fill(
                RadialGradient(
                    colors: [PocketIonPalette.cameraGround.swiftUIColor, PocketIonPalette.codeDark.swiftUIColor],
                    center: UnitPoint(x: 0.5, y: 0.4),
                    startRadius: 0,
                    endRadius: height
                )
            )
            if showcase == nil {
                cameraPreview.accessibilityHidden(true)
            }
            QRFinder(
                side: min(PocketIonSpec.Scanner.finder, height - 2 * PocketIonSpec.Distance.inset),
                isLooking: scan.code == nil && !reduceMotion
            )
        }
        .overlay(alignment: .bottom) {
            // The picture is dark in both themes, so the glass on it is too.
            pictureButtons.environment(\.colorScheme, .dark)
        }
        .frame(height: height)
        .clipShape(shape)
    }

    private var cameraPreview: some View {
        QRCameraPreviewRepresentable(
            isLooking: scan.code == nil,
            requestedTorchOn: isTorchOn,
            onCodeDetected: { raw in
                // Read already and waiting for the network, or on its way: the camera has nothing to add.
                if scan.code == nil {
                    take(scan.reading(raw, from: .camera, isNetworkReachable: store.isDeviceNetworkReachable), isAct: false)
                }
                return scan.code != nil
            },
            onCameraUnavailable: { reason in
                Self.logger.notice("No camera: \(reason, privacy: .public)")
                isCameraAvailable = false
                isLinkExpanded = true
                isTorchOn = false
                hasTorch = false
            },
            onCapabilitiesUpdated: { torchAvailable, torchActive in
                hasTorch = torchAvailable
                if isTorchOn != torchActive {
                    isTorchOn = torchActive
                }
            }
        )
    }

    private var pictureButtons: some View {
        HStack {
            Button {
                AntigravityHaptics.changed()
                isTorchOn.toggle()
            } label: {
                QRPictureButtonLabel(systemImage: isTorchOn ? "bolt.fill" : "bolt", isOn: isTorchOn)
            }
            .buttonStyle(AntigravityTactileButtonStyle())
            .opacity(hasTorch ? 1 : 0.42)
            .disabled(!hasTorch)
            .accessibilityLabel(lang.t("Flashlight", "手电筒"))
            .accessibilityValue(isTorchOn ? lang.t("On", "已开启") : lang.t("Off", "已关闭"))
            .accessibilityIdentifier("btn-qr-torch-toggle")

            Spacer()

            photosPicker { QRPictureButtonLabel(systemImage: "photo.fill", isOn: false) }
                .buttonStyle(AntigravityTactileButtonStyle())
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .padding(.bottom, PocketIonSpacing.s12)
    }

    private func photosPicker(@ViewBuilder label: () -> some View) -> some View {
        PhotosPicker(selection: $selectedPhotoItem, matching: .images, label: label)
            .accessibilityLabel(lang.t("Choose from Photos", "从相册选择"))
            .accessibilityIdentifier("btn-qr-choose-photos")
    }

    // MARK: What was read

    private var noticePlace: PairingScan.NoticePlace? {
        scan.noticePlace(hasCamera: isCameraAvailable, isLinkExpanded: isLinkExpanded)
    }

    @ViewBuilder
    private var noticeRow: some View {
        if let notice = scan.notice {
            PairingNoticeRow(notice: notice, lang: lang) {
                take(scan.retrying(isNetworkReachable: store.isDeviceNetworkReachable), isAct: true)
            }
        }
    }

    private func editLink(_ text: String) {
        guard text != linkDraft else { return }
        linkDraft = text
        scan = scan.editingLink()
    }

    private func connectWithLink() {
        guard !linkDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        take(scan.reading(linkDraft, from: .link, isNetworkReachable: store.isDeviceNetworkReachable), isAct: true)
    }

    /// - Parameter isAct: somebody asked for it with Retry, a link or a picture. The camera sees things by itself.
    private func take(_ next: PairingScan, isAct: Bool) {
        let isNew = next != scan
        scan = next
        if let code = next.codeToPair {
            // Nothing is connected yet: the page behind plays how that ends.
            onScannedQR(code)
        } else if let notice = next.notice, isAct || isNew {
            // Also when it is the same as before: without it a second try seems to do nothing.
            AccessibilityNotification.Announcement(notice.text(lang)).post()
            // Without a network it can't work now, which isn't a failure.
            if isAct, notice != .noNetwork { AntigravityHaptics.failed() }
        }
    }

    // MARK: Link

    private var linkCard: some View {
        PocketIonSheetNestedCard {
            Button {
                withAnimation(AntigravityMotion.disclosure(reduceMotion: reduceMotion)) {
                    isLinkExpanded.toggle()
                }
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "link", slot: .neutral),
                    title: lang.t("Paste link instead", "改为粘贴链接"),
                    titleLines: Self.linesOfLargeText,
                    subtitle: RemoteControlPairingGuide.linkHint(lang),
                    subtitleLineLimit: textScale > 1 ? Self.linesOfLargeText : 1,
                    showsChevron: !isLinkExpanded
                )
            }
            .buttonStyle(.plain)
            .accessibilityValue(isLinkExpanded ? lang.t("Expanded", "已展开") : lang.t("Collapsed", "已收起"))
            .accessibilityIdentifier("btn-qr-paste-link-toggle")

            if isLinkExpanded {
                PocketIonInsetDivider(leadingInset: PocketIonSpec.Distance.inset)
                linkInput
                    .transition(.opacity)
            }
            if !isCameraAvailable {
                PocketIonInsetDivider()
                photosPicker { PairingPhotosRowLabel(title: lang.t("Choose from Photos", "从相册选择")) }
                    .buttonStyle(.plain)
            }
            if noticePlace == .underPhotosRow {
                noticeRow
                    .padding(.horizontal, PocketIonSpec.Distance.inset)
                    .padding(.bottom, PocketIonSpacing.s12)
            }
        }
    }

    private var linkInput: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s8) {
            HStack(spacing: PocketIonSpec.Distance.inline) {
                let placeholder = "https://antigravity.google.com/r/…"
                TextField(
                    placeholder,
                    text: Binding(get: { linkDraft }, set: editLink),
                    prompt: Text(verbatim: placeholder).foregroundStyle(AntigravityTheme.inkMuted)
                )
                    .pocketIonFont(.monoRegular, maxPointSize: 15)
                    .foregroundStyle(AntigravityTheme.inkReading)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .submitLabel(.go)
                    .onSubmit { connectWithLink() }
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
                    .accessibilityLabel(lang.t("Link", "链接"))
                    .accessibilityIdentifier("input-qr-manual-link")

                PocketIonCapsuleButton(
                    lang.t("Paste", "粘贴"),
                    role: .secondary,
                    size: .compact,
                    accessibilityIdentifier: "btn-qr-paste-clipboard"
                ) {
                    // The clipboard is only read on a tap, never when the page opens.
                    if let pasted = UIPasteboard.general.string?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !pasted.isEmpty {
                        editLink(pasted)
                    }
                }
            }

            PocketIonCapsuleButton(
                PocketIonWords.connect(lang),
                role: .prominent,
                size: .regular,
                isFullWidth: true,
                accessibilityIdentifier: "btn-qr-manual-connect"
            ) {
                connectWithLink()
            }
            .disabled(linkDraft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)

            if noticePlace == .inLinkField { noticeRow }
        }
        .padding(.horizontal, PocketIonSpec.Distance.inset)
        .padding(.vertical, PocketIonSpacing.s12)
    }

    // MARK: No camera

    private var allowCameraCard: some View {
        PocketIonSheetNestedCard {
            Button {
                guard let settings = URL(string: UIApplication.openSettingsURLString) else { return }
                openURL(settings)
            } label: {
                PocketIonListRow(
                    leading: .badge(systemName: "camera", slot: .neutral),
                    title: RemoteControlPairingGuide.allowCamera(lang),
                    titleLines: Self.linesOfLargeText,
                    showsChevron: true
                )
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("btn-qr-allow-camera")
        }
    }

    private var endAccessNote: some View {
        PocketIonPageNote(RemoteControlPairingGuide.endAccess(lang))
    }

    // MARK: Picture from Photos

    private func readPicture(_ item: PhotosPickerItem) async {
        // Cleared so that the same picture can be picked again.
        defer { selectedPhotoItem = nil }
        do {
            guard let data = try await item.loadTransferable(type: Data.self) else {
                Self.logger.error("Photos gave no data for the picture")
                return takePicture(codes: nil)
            }
            takePicture(codes: try await QRPictureReader.codes(in: data))
        } catch {
            Self.logger.error("Picture not read: \(error.localizedDescription, privacy: .public)")
            takePicture(codes: nil)
        }
    }

    private func takePicture(codes: [String]?) {
        take(scan.reading(codes: codes, isNetworkReachable: store.isDeviceNetworkReachable), isAct: true)
    }
}

#if canImport(UIKit) && canImport(AVFoundation)
private struct QRCameraPreviewRepresentable: UIViewControllerRepresentable {
    let isLooking: Bool
    let requestedTorchOn: Bool
    let onCodeDetected: (String) -> Bool
    let onCameraUnavailable: (String) -> Void
    let onCapabilitiesUpdated: (_ hasTorch: Bool, _ isTorchOn: Bool) -> Void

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
        if isLooking { uiViewController.lookAgainIfStopped() }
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
    private let zoomSnapshotLock = NSLock()
    private var lockedDisplayZoomSnapshot: CGFloat = 1.0
    private var lastVisionScanTimestamp: TimeInterval = 0
    private var lastCenterROIVisionTimestamp: TimeInterval = 0

    // Accessed strictly on `sessionQueue`
    private var videoDevice: AVCaptureDevice?
    private var base1xZoomFactor: CGFloat = 1.0
    private var baselineDisplayZoom: CGFloat = 1.0
    private var currentDisplayZoom: CGFloat = 1.0
    private var maxDisplayZoom: CGFloat = 2.0
    private var isConfigured = false
    private var userManuallyAdjustedZoom = false
    private var lastAutoZoomTimestamp: TimeInterval = 0
    private var lastCodeObservationTimestamp: TimeInterval = 0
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
            self.setCurrentDisplayZoom(rawZoom / max(self.base1xZoomFactor, 0.01))
            self.publishCapabilities(for: device)
        } catch {}
    }

    private func setCurrentDisplayZoom(_ zoom: CGFloat) {
        currentDisplayZoom = zoom
        zoomSnapshotLock.lock()
        lockedDisplayZoomSnapshot = zoom
        zoomSnapshotLock.unlock()
    }

    func currentDisplayZoomSnapshot() -> CGFloat {
        zoomSnapshotLock.lock()
        let zoom = lockedDisplayZoomSnapshot
        zoomSnapshotLock.unlock()
        return zoom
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

    private func maybeAutoZoom(forNormalizedCodeMaxSide maxSide: CGFloat) {
        sessionQueue.async { [weak self] in
            guard let self,
                  !self.readDetectionPaused(),
                  self.captureSession.isRunning else {
                return
            }
            let now = ProcessInfo.processInfo.systemUptime
            self.lastCodeObservationTimestamp = now
            guard !self.userManuallyAdjustedZoom else { return }
            guard now - self.lastAutoZoomTimestamp >= 0.9 else { return }
            guard let targetZoom = Self.computeAutoZoomDisplayTarget(
                currentDisplayZoom: self.currentDisplayZoom,
                baselineDisplayZoom: self.baselineDisplayZoom,
                maxDisplayZoom: self.maxDisplayZoom,
                normalizedCodeMaxSide: maxSide
            ) else {
                return
            }
            self.lastAutoZoomTimestamp = now
            self.applyDisplayZoomOnSessionQueue(targetZoom, animated: true)
        }
    }

    private func maybeResetAutoZoomAfterNoCode(at now: TimeInterval) {
        sessionQueue.async { [weak self] in
            guard let self,
                  !self.userManuallyAdjustedZoom,
                  !self.readDetectionPaused(),
                  self.captureSession.isRunning else {
                return
            }
            guard now - self.lastAutoZoomTimestamp >= 0.9 else { return }
            let elapsed = now - self.lastCodeObservationTimestamp
            guard let resetZoom = QRScannerCameraPolicy.computeNoCodeResetZoomTarget(
                currentDisplayZoom: self.currentDisplayZoom,
                baselineDisplayZoom: self.baselineDisplayZoom,
                maxDisplayZoom: self.maxDisplayZoom,
                secondsSinceLastCodeObservation: elapsed
            ) else {
                return
            }
            self.lastAutoZoomTimestamp = now
            self.applyDisplayZoomOnSessionQueue(resetZoom, animated: true)
        }
    }

    static func computeAutoZoomDisplayTarget(
        currentDisplayZoom: CGFloat,
        baselineDisplayZoom: CGFloat = 1.0,
        maxDisplayZoom: CGFloat,
        normalizedCodeMaxSide: CGFloat
    ) -> CGFloat? {
        QRScannerCameraPolicy.computeAutoZoomDisplayTarget(
            currentDisplayZoom: currentDisplayZoom,
            baselineDisplayZoom: baselineDisplayZoom,
            maxDisplayZoom: maxDisplayZoom,
            normalizedCodeMaxSide: normalizedCodeMaxSide
        )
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
        self.lastCodeObservationTimestamp = 0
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
    static let hasAnyVideoCaptureDevice = selectOptimalBackCamera() != nil

    /// There is a camera, and nobody has said no yet.
    static var mayLook: Bool {
        let status = AVCaptureDevice.authorizationStatus(for: .video)
        return hasAnyVideoCaptureDevice && status != .denied && status != .restricted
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

        let initialDisplayZoom = initialRawZoom / max(safeBase1x, 0.01)
        baselineDisplayZoom = initialDisplayZoom
        setCurrentDisplayZoom(initialDisplayZoom)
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
                // Recenter AF/AE to (0.5, 0.5) when subject moves if locked by a tap or still metered off-center.
                let focusPOI = activeDevice.isFocusPointOfInterestSupported
                    ? activeDevice.focusPointOfInterest
                    : nil
                let exposurePOI = activeDevice.isExposurePointOfInterestSupported
                    ? activeDevice.exposurePointOfInterest
                    : nil
                guard QRScannerCameraPolicy.shouldRecenterMeteringOnSubjectAreaChange(
                    isContinuousFocus: activeDevice.focusMode == .continuousAutoFocus,
                    isContinuousExposure: activeDevice.exposureMode == .continuousAutoExposure,
                    focusPointOfInterest: focusPOI,
                    exposurePointOfInterest: exposurePOI
                ) else {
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
        let fullRequest = VNDetectBarcodesRequest()
        fullRequest.symbologies = [.qr]
        let handler = VNImageRequestHandler(cvPixelBuffer: pixelBuffer, orientation: currentVisionImageOrientation(), options: [:])
        do {
            try handler.perform([fullRequest])
            var observations = fullRequest.results ?? []
            var payloads = observations
                .compactMap(\.payloadStringValue)
                .filter { !$0.isEmpty }

            // Throttled zero-copy center-ROI fallback improves detection of small desktop-monitor QRs.
            if payloads.isEmpty,
               !readDetectionPaused(),
               now - lastCenterROIVisionTimestamp >= QRScannerCameraPolicy.centerROIFallbackThrottleSeconds {
                lastCenterROIVisionTimestamp = now
                let centerRequest = VNDetectBarcodesRequest()
                centerRequest.symbologies = [.qr]
                centerRequest.regionOfInterest = QRScannerCameraPolicy.centerVisionRegionOfInterest
                try handler.perform([centerRequest])
                let centerObservations = centerRequest.results ?? []
                let centerPayloads = centerObservations
                    .compactMap(\.payloadStringValue)
                    .filter { !$0.isEmpty }
                if !centerPayloads.isEmpty {
                    payloads = centerPayloads
                } else if observations.isEmpty {
                    observations = centerObservations
                }
            }

            if !payloads.isEmpty {
                onDetectedPayloads?(payloads)
            } else if let largestSide = observations
                .map({ max($0.boundingBox.width, $0.boundingBox.height) })
                .max(),
                largestSide > 0 {
                maybeAutoZoom(forNormalizedCodeMaxSide: largestSide)
            } else {
                maybeResetAutoZoomAfterNoCode(at: now)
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
    var onCapabilitiesUpdated: ((Bool, Bool) -> Void)?

    private let sessionController = QRCameraSessionController()
    private var previewLayer: AVCaptureVideoPreviewLayer?
    private var rotationCoordinator: AVCaptureDevice.RotationCoordinator?
    private var previewRotationObservation: NSKeyValueObservation?
    private var captureRotationObservation: NSKeyValueObservation?
    private var focusRingView: UIView?
    private var didEmitCode = false
    private var lastRejectedValue: String?
    private var lastRejectedAt: Date = .distantPast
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

    /// The code that was kept is gone: a picture or a link was read after it and is not one of ours.
    func lookAgainIfStopped() {
        guard didEmitCode else { return }
        didEmitCode = false
        sessionController.setDetectionPaused(false)
        sessionController.resumeIfConfigured()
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
        sessionController.onCapabilitiesChanged = { [weak self] _, _, hasTorch, isTorchOn in
            Task { @MainActor [weak self] in
                self?.onCapabilitiesUpdated?(hasTorch, isTorchOn)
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
                    self?.onCameraUnavailable?("Camera permission denied.")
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
