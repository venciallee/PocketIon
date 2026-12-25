import Foundation
import SwiftUI
import AntigravityData
#if canImport(UniformTypeIdentifiers)
import UniformTypeIdentifiers
#endif
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Lightweight App Group Destination Reader (Zero LiveActivity Target Coupling)

/// Mirrors the credential-free destination fields persisted by `LiveActivityCoordinator`
/// into `pocketion.ios.widget_snapshot.v2` so `PocketIonShare` stays decoupled and `< 30 MB`.
private struct ShareAppGroupSnapshotMirror: Decodable, Sendable {
    struct Destination: Decodable, Sendable, Equatable, Identifiable {
        let id: String
        let workspaceName: String
        let hostName: String
        let isCloud: Bool
    }

    let activeHostName: String
    let destinations: [Destination]
    let preferredLanguageCode: String?
}

private enum ShareDestinationReader {
    static let snapshotKey = "pocketion.ios.widget_snapshot.v2"

    static func load(
        suiteName: String = SharedAppGroupBridge.appGroupSuiteName
    ) -> ShareAppGroupSnapshotMirror? {
        if let groupURL = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: suiteName) {
            let fileURL = groupURL.appendingPathComponent("\(snapshotKey).json")
            if let data = try? Data(contentsOf: fileURL),
               let decoded = try? JSONDecoder().decode(ShareAppGroupSnapshotMirror.self, from: data) {
                return decoded
            }
        }
        if let suiteDefaults = UserDefaults(suiteName: suiteName),
           let data = suiteDefaults.data(forKey: snapshotKey),
           let decoded = try? JSONDecoder().decode(ShareAppGroupSnapshotMirror.self, from: data) {
            return decoded
        }
        if let data = UserDefaults.standard.data(forKey: snapshotKey),
           let decoded = try? JSONDecoder().decode(ShareAppGroupSnapshotMirror.self, from: data) {
            return decoded
        }
        return nil
    }
}

public struct PocketIonShareTargetOption: Sendable, Equatable, Identifiable {
    public let id: String
    public let workspaceName: String
    public let hostName: String
    public let isCloud: Bool

    public init(id: String, workspaceName: String, hostName: String, isCloud: Bool = false) {
        self.id = id
        self.workspaceName = workspaceName
        self.hostName = hostName
        self.isCloud = isCloud
    }
}

// MARK: - v2 Share Sheet View (`v2-ios-share.dc.html` / `ios/v2-ios-share.png`)

/// Credential-free Share Extension sheet (`PocketIonShare`) aligned 1:1 with `v2-ios-share.png`.
/// Writes shared URLs, text, images, or files into `SharedAppGroupBridge` and wakes the main
/// app via `pocketion://share/<id>` without touching any main-app UIApplication APIs.
public struct AntigravityShareSheetView: View {
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.accessibilityReduceTransparency) private var reduceTransparency

    public var sharedText: String
    public var sharedURLString: String?
    public var sharedFileName: String?
    public var targetHostName: String
    public var targetWorkspaceName: String
    public var availableTargets: [PocketIonShareTargetOption]
    public var preferredLanguageCode: String?
    public var statusNotice: String?
    public var onSelectTarget: (PocketIonShareTargetOption) -> Void
    public var onSend: () -> Void
    public var onCancel: () -> Void

    @State private var isTargetPickerExpanded: Bool = false

    public init(
        sharedText: String,
        sharedURLString: String? = nil,
        sharedFileName: String? = nil,
        targetHostName: String = "",
        targetWorkspaceName: String = "",
        availableTargets: [PocketIonShareTargetOption] = [],
        preferredLanguageCode: String? = nil,
        statusNotice: String? = nil,
        onSelectTarget: @escaping (PocketIonShareTargetOption) -> Void = { _ in },
        onSend: @escaping () -> Void = {},
        onCancel: @escaping () -> Void = {}
    ) {
        self.sharedText = sharedText
        self.sharedURLString = sharedURLString
        self.sharedFileName = sharedFileName
        self.targetHostName = targetHostName
        self.targetWorkspaceName = targetWorkspaceName
        self.availableTargets = availableTargets
        self.preferredLanguageCode = preferredLanguageCode
        self.statusNotice = statusNotice
        self.onSelectTarget = onSelectTarget
        self.onSend = onSend
        self.onCancel = onCancel
    }

    private var isZh: Bool {
        SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: preferredLanguageCode)
    }

    private func t(_ en: String, _ zh: String) -> String {
        isZh ? zh : en
    }

    public var body: some View {
        VStack(spacing: 0) {
            Spacer(minLength: 0)

            floatingGlassSheet
                .padding(.horizontal, PocketIonSpacing.floatingSheetOuterInset)
                .padding(.bottom, PocketIonSpacing.floatingSheetOuterInset)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .bottom)
        .background(Color.clear)
    }

    private var floatingGlassSheet: some View {
        VStack(alignment: .leading, spacing: PocketIonSpacing.s14) {
            // Centered grabber pill (`36×5pt r=3`)
            Capsule()
                .fill(colorScheme == .dark ? Color.white.opacity(0.28) : PocketIonPalette.inkLight.swiftUIColor.opacity(0.20))
                .frame(width: 36, height: 5)
                .frame(maxWidth: .infinity, alignment: .center)
                .accessibilityHidden(true)

            // Header (`28×28 r=8` PocketIon mark tile + `17pt` Semibold title)
            HStack(spacing: PocketIonSpacing.s10) {
                ZStack {
                    RoundedRectangle(cornerRadius: PocketIonSpacing.s8, style: .continuous)
                        .fill(colorScheme == .dark ? PocketIonPalette.inkLight.swiftUIColor : PocketIonPalette.cardLight.swiftUIColor)
                    AntigravityBrandMonochromeMark(
                        tint: colorScheme == .dark ? PocketIonPalette.inkDark.swiftUIColor : PocketIonPalette.inkLight.swiftUIColor,
                        size: 18
                    )
                }
                .frame(width: 28, height: 28)
                .overlay(
                    RoundedRectangle(cornerRadius: PocketIonSpacing.s8, style: .continuous)
                        .strokeBorder(AntigravityTheme.glassButtonBorder, lineWidth: 1)
                )

                Text(t("Send to PocketIon", "发送到 PocketIon"))
                    .pocketIonFont(.headline)
                    .foregroundStyle(AntigravityTheme.inkReading)

                Spacer(minLength: 0)
            }

            // Glass-nested target workspace/host selector (one-line row in a sheet box — Board 005 aligned)
            destinationSelectorRow

            if isTargetPickerExpanded && availableTargets.count > 1 {
                VStack(spacing: 0) {
                    ForEach(Array(availableTargets.enumerated()), id: \.element.id) { index, option in
                        if index > 0 {
                            PocketIonInsetDivider(leadingInset: PocketIonSpacing.s16)
                        }
                        Button {
                            AntigravityHaptics.selection()
                            onSelectTarget(option)
                            withAnimation(AntigravityMotion.disclosure()) {
                                isTargetPickerExpanded = false
                            }
                        } label: {
                            HStack(spacing: PocketIonSpacing.s10) {
                                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                                    Text(option.workspaceName)
                                        .pocketIonFont(.subheadSemibold)
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                        .lineLimit(1)
                                    Text(option.hostName)
                                        .pocketIonFont(.caption1)
                                        .foregroundStyle(AntigravityTheme.inkSecondary)
                                        .lineLimit(1)
                                }
                                Spacer(minLength: 0)
                                if option.workspaceName == targetWorkspaceName && option.hostName == targetHostName {
                                    Image(systemName: "checkmark")
                                        .font(.system(size: 14, weight: .semibold))
                                        .foregroundStyle(AntigravityTheme.inkReading)
                                }
                            }
                            .padding(.horizontal, PocketIonSpacing.s16)
                            .padding(.vertical, PocketIonSpacing.s10)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .pocketIonGlassNestedSurface(
                    .sheetNestedGroup,
                    in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
                )
            }

            // Shared URL row (`15pt` link glyph + `13pt` mono `#8EB4FF`, 1-line tail-truncated)
            if let urlStr = sharedURLString, !urlStr.isEmpty {
                HStack(spacing: PocketIonSpacing.s8) {
                    Image(systemName: "link")
                        .font(.system(size: PocketIonMetrics.IconSize.badge, weight: .medium))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                    Text(urlStr)
                        .font(.system(size: 13, weight: .regular, design: .monospaced))
                        .foregroundStyle(AntigravityTheme.accentPeriwinkle)
                        .lineLimit(1)
                        .truncationMode(.tail)
                }
            }

            // Shared file/image chip (`30pt` glass-on-glass chip w/ MIT Material file icon)
            if let fname = sharedFileName, !fname.isEmpty {
                PocketIonAttachmentChip(
                    label: fname,
                    filePath: fname,
                    isMonospaced: true
                )
            }

            // Glass-nested bounded scrollable preview box (`PocketIonRadii.card`, `15pt` Body ink)
            ScrollView(.vertical, showsIndicators: true) {
                Text(
                    sharedText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                        ? t("Shared attachment ready for PocketIon composer.", "共享内容已就绪，将在 PocketIon 输入框中打开。")
                        : sharedText
                )
                .pocketIonFont(.subhead)
                .lineSpacing(3)
                .foregroundStyle(AntigravityTheme.inkLabel)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .frame(minHeight: 68, maxHeight: 140)
            .padding(.horizontal, PocketIonSpacing.s14)
            .padding(.vertical, PocketIonSpacing.s12)
            .pocketIonGlassNestedSurface(
                .sheetNestedGroup,
                in: RoundedRectangle(cornerRadius: PocketIonRadii.card, style: .continuous)
            )

            if let statusNotice, !statusNotice.isEmpty {
                Text(statusNotice)
                    .pocketIonFont(.footnote)
                    .foregroundStyle(AntigravityTheme.statusDoneText)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            // Bottom CTA pair (`v2-ios-share.png` & `v2-ds-standard`: 120pt .glass Cancel + flex .glassProminent Open in PocketIon, 50pt high)
            HStack(spacing: PocketIonSpacing.s8) {
                Button {
                    AntigravityHaptics.lightImpact()
                    onCancel()
                } label: {
                    Text(t("Cancel", "取消"))
                        .pocketIonFont(.headline)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .frame(width: 120, height: PocketIonMetrics.Button.largeHeight)
                        .background(
                            Capsule()
                                .fill(AntigravityTheme.glassButtonFill)
                        )
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.glassButtonBorder, lineWidth: 1)
                        )
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)

                Button {
                    AntigravityHaptics.lightImpact()
                    onSend()
                } label: {
                    Text(t("Open in PocketIon", "在 PocketIon 中打开"))
                        .pocketIonFont(.headline)
                        .foregroundStyle(AntigravityTheme.monochromeCTAForeground)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .padding(.horizontal, PocketIonSpacing.s16)
                        .frame(maxWidth: .infinity, minHeight: PocketIonMetrics.Button.largeHeight, maxHeight: PocketIonMetrics.Button.largeHeight)
                        .background(
                            Capsule()
                                .fill(
                                    LinearGradient(
                                        colors: [AntigravityTheme.glassProminentTop, AntigravityTheme.glassProminentBottom],
                                        startPoint: .top,
                                        endPoint: .bottom
                                    )
                                )
                        )
                        .overlay(
                            Capsule()
                                .strokeBorder(AntigravityTheme.glassProminentBorder, lineWidth: 1)
                        )
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
            }
            .padding(.top, PocketIonSpacing.s2)
        }
        .padding(.top, PocketIonSpacing.s8)
        .padding(.horizontal, 18)
        .padding(.bottom, 22)
        .modifier(ShareFloatingGlassModifier(reduceTransparency: reduceTransparency, colorScheme: colorScheme))
    }

    private var destinationSelectorRow: some View {
        let canPickTarget = availableTargets.count > 1
        let displayHost = targetHostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? t("Desktop", "桌面端")
            : targetHostName
        let displayWorkspace = targetWorkspaceName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            ? t("No project", "无项目")
            : targetWorkspaceName
        let subtitle = "\(displayHost) · \(t("new conversation", "新会话"))"
        return Button {
            guard canPickTarget else { return }
            AntigravityHaptics.selection()
            withAnimation(AntigravityMotion.disclosure()) {
                isTargetPickerExpanded.toggle()
            }
        } label: {
            HStack(spacing: PocketIonSpacing.rowLeadToTextGap) {
                AntigravityIconBadge(systemName: "folder.fill", slot: .neutral)

                VStack(alignment: .leading, spacing: PocketIonSpacing.s2) {
                    Text(displayWorkspace)
                        .pocketIonFont(.rowTitle)
                        .foregroundStyle(AntigravityTheme.inkReading)
                        .lineLimit(1)
                    Text(subtitle)
                        .pocketIonFont(.footnote)
                        .foregroundStyle(AntigravityTheme.inkSecondary)
                        .lineLimit(1)
                }
                .frame(maxWidth: .infinity, alignment: .leading)

                Image(systemName: isTargetPickerExpanded ? "chevron.down" : "chevron.right")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(AntigravityTheme.inkMuted)
            }
            .padding(.leading, PocketIonSpacing.rowLeadingInset)
            .padding(.trailing, PocketIonSpacing.rowTrailingInset)
            .frame(minHeight: PocketIonSpacing.listRowHeightSingle)
            .pocketIonGlassNestedSurface(
                .sheetNestedGroup,
                in: RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous)
            )
            .contentShape(RoundedRectangle(cornerRadius: PocketIonRadii.groupInSheet, style: .continuous))
        }
        .buttonStyle(.plain)
        .disabled(!canPickTarget)
    }
}

private struct ShareFloatingGlassModifier: ViewModifier {
    let reduceTransparency: Bool
    let colorScheme: ColorScheme

    func body(content: Content) -> some View {
        let shape = RoundedRectangle(cornerRadius: PocketIonRadii.sheet, style: .continuous)
        #if compiler(>=6.2)
        if #available(iOS 26.0, *), !reduceTransparency {
            content
                .glassEffect(.regular, in: shape)
                .overlay(shape.strokeBorder(AntigravityTheme.glassButtonBorder, lineWidth: 1))
        } else {
            fallbackSurface(content: content, shape: shape)
        }
        #else
        fallbackSurface(content: content, shape: shape)
        #endif
    }

    @ViewBuilder
    private func fallbackSurface(content: Content, shape: RoundedRectangle) -> some View {
        if reduceTransparency {
            content
                .background(AntigravityTheme.surfaceFloatingSheet, in: shape)
                .overlay(shape.strokeBorder(AntigravityTheme.glassButtonBorder, lineWidth: 1))
        } else {
            content
                .background(.ultraThinMaterial, in: shape)
                .background(
                    LinearGradient(
                        colors: [
                            AntigravityTheme.surfaceFloatingSheet.opacity(colorScheme == .dark ? 0.66 : 0.85),
                            AntigravityTheme.surfaceSheet.opacity(colorScheme == .dark ? 0.82 : 0.94)
                        ],
                        startPoint: .top,
                        endPoint: .bottom
                    ),
                    in: shape
                )
                .overlay(shape.strokeBorder(AntigravityTheme.glassButtonBorder, lineWidth: 1))
        }
    }
}

// MARK: - UIKit Share Extension Principal ViewController

#if canImport(UIKit)
public final class AntigravityShareExtensionViewController: UIViewController {
    private var extractedText: String = ""
    private var extractedURL: String? = nil
    private var extractedFileName: String? = nil
    private var targetHostName: String = ""
    private var targetWorkspaceName: String = ""
    private var availableTargets: [PocketIonShareTargetOption] = []
    private var preferredLanguageCode: String? = nil
    private var statusNotice: String? = nil
    private var hostingController: UIHostingController<AntigravityShareSheetView>?

    public override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.black.withAlphaComponent(0.54)
        hydrateAppGroupTargets()
        mountSheetView()
        extractSharedItemsFromContext()
    }

    private func hydrateAppGroupTargets() {
        preferredLanguageCode = SharedAppGroupLanguageStore.loadLanguageTag()
        guard let mirror = ShareDestinationReader.load() else { return }
        if let lang = mirror.preferredLanguageCode, !lang.isEmpty {
            preferredLanguageCode = lang
        }
        let mapped = mirror.destinations.map {
            PocketIonShareTargetOption(
                id: $0.id,
                workspaceName: $0.workspaceName,
                hostName: $0.hostName,
                isCloud: $0.isCloud
            )
        }
        availableTargets = mapped
        if let first = mapped.first {
            targetWorkspaceName = first.workspaceName
            targetHostName = first.hostName
        } else if !mirror.activeHostName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            targetHostName = mirror.activeHostName
        }
    }

    private func mountSheetView() {
        let root = AntigravityShareSheetView(
            sharedText: extractedText,
            sharedURLString: extractedURL,
            sharedFileName: extractedFileName,
            targetHostName: targetHostName,
            targetWorkspaceName: targetWorkspaceName,
            availableTargets: availableTargets,
            preferredLanguageCode: preferredLanguageCode,
            statusNotice: statusNotice,
            onSelectTarget: { [weak self] selected in
                guard let self else { return }
                self.targetWorkspaceName = selected.workspaceName
                self.targetHostName = selected.hostName
                self.mountSheetView()
            },
            onSend: { [weak self] in
                self?.persistAndWakeMainApp()
            },
            onCancel: { [weak self] in
                self?.extensionContext?.completeRequest(returningItems: nil)
            }
        )
        if let hostingController {
            hostingController.rootView = root
        } else {
            let host = UIHostingController(rootView: root)
            host.view.backgroundColor = .clear
            addChild(host)
            host.view.frame = view.bounds
            host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            view.addSubview(host.view)
            host.didMove(toParent: self)
            self.hostingController = host
        }
    }

    private func extractSharedItemsFromContext() {
        guard let items = extensionContext?.inputItems as? [NSExtensionItem] else { return }
        for item in items {
            if let attr = item.attributedContentText?.string, !attr.isEmpty, extractedText.isEmpty {
                extractedText = attr
            }
            for provider in item.attachments ?? [] {
                #if canImport(UniformTypeIdentifiers)
                if provider.hasItemConformingToTypeIdentifier(UTType.url.identifier) {
                    provider.loadItem(forTypeIdentifier: UTType.url.identifier, options: nil) { [weak self] data, _ in
                        let urlStr = (data as? URL)?.absoluteString ?? (data as? String)
                        Task { @MainActor [weak self] in
                            guard let self, let urlStr else { return }
                            self.extractedURL = urlStr
                            self.mountSheetView()
                        }
                    }
                } else if provider.hasItemConformingToTypeIdentifier(UTType.plainText.identifier) {
                    provider.loadItem(forTypeIdentifier: UTType.plainText.identifier, options: nil) { [weak self] data, _ in
                        let text = data as? String
                        Task { @MainActor [weak self] in
                            guard let self, let text else { return }
                            self.extractedText = text
                            self.mountSheetView()
                        }
                    }
                } else if provider.hasItemConformingToTypeIdentifier(UTType.image.identifier) {
                    // Preserve < 30 MB extension memory budget: read filename/suggestedName without decoding full-res bitmaps.
                    let suggested = provider.suggestedName
                    provider.loadItem(forTypeIdentifier: UTType.image.identifier, options: nil) { [weak self] data, _ in
                        let urlName = (data as? URL)?.lastPathComponent
                        let resolvedName = urlName ?? suggested.map { "\($0).png" } ?? "shared-image.png"
                        Task { @MainActor [weak self] in
                            guard let self else { return }
                            self.extractedFileName = resolvedName
                            self.mountSheetView()
                        }
                    }
                } else if provider.hasItemConformingToTypeIdentifier(UTType.item.identifier) {
                    let suggested = provider.suggestedName
                    provider.loadItem(forTypeIdentifier: UTType.item.identifier, options: nil) { [weak self] data, _ in
                        let fname = (data as? URL)?.lastPathComponent ?? suggested
                        Task { @MainActor [weak self] in
                            guard let self, let fname else { return }
                            self.extractedFileName = fname
                            self.mountSheetView()
                        }
                    }
                }
                #endif
            }
        }
        mountSheetView()
    }

    private func persistAndWakeMainApp() {
        let payload = PendingSharePayload(
            text: extractedText,
            urlString: extractedURL,
            fileName: extractedFileName
        )
        Task { @MainActor [weak self] in
            await SharedAppGroupBridge.shared.saveSharePayload(payload)
            guard let self else { return }
            var opened = false
            if let url = URL(string: "pocketion://share/\(payload.id)") {
                opened = (await self.extensionContext?.open(url)) ?? false
            }
            if !opened {
                let isZh = SharedAppGroupLanguageStore.resolveIsChinese(explicitLanguageTag: self.preferredLanguageCode)
                self.statusNotice = isZh
                    ? "已保存 — 打开 PocketIon 即可发送"
                    : "Saved — open PocketIon to send"
                self.mountSheetView()
                try? await Task.sleep(for: .milliseconds(700))
            }
            self.extensionContext?.completeRequest(returningItems: nil)
        }
    }
}
#endif
