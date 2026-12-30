import Foundation
import SwiftUI
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif
#if canImport(AntigravityShared)
@preconcurrency import AntigravityShared
#endif

/// Prepared share artifact written into an isolated temporary directory cleaned up when the share sheet closes.
internal struct DesignCanvasPreparedShareFile: Identifiable, Sendable {
    let id = UUID()
    let fileURL: URL
    let directoryURL: URL
    let filename: String
}

/// Visual load status for the embedded AGY Design `WKWebView`.
internal enum DesignCanvasWebLoadState: Equatable, Sendable {
    case loading
    case ready
    case failed(String)
}

#if canImport(AntigravityShared)
/// Bridges KMP `DesignWorkspaceFileReader` to PocketIon's verified `LanguageServerService/ReadFile`
/// path exposed by `AntigravitySessionStore.loadEmbedResource(uri:)`.
/// Propagates `EmbedSignInRefusal` (401/403) via an explicit callback so auth errors are never swallowed.
final class KmpDesignWorkspaceFileReader: NSObject, AntigravityShared.DesignWorkspaceFileReader, @unchecked Sendable {
    private weak var store: AntigravitySessionStore?
    private let onAuthRefusal: @Sendable (EmbedSignInRefusal) -> Void

    init(
        store: AntigravitySessionStore?,
        onAuthRefusal: @escaping @Sendable (EmbedSignInRefusal) -> Void
    ) {
        self.store = store
        self.onAuthRefusal = onAuthRefusal
    }

    func __readTextFile(path: String) async throws -> String? {
        guard let store else { return nil }
        do {
            let resolved = try await store.loadEmbedResource(uri: path)
            if let text = resolved?.textContent, !text.isEmpty {
                return text
            }
            if let data = resolved?.binaryData, let decoded = String(data: data, encoding: .utf8) {
                return decoded
            }
            return nil
        } catch let refusal as EmbedSignInRefusal {
            onAuthRefusal(refusal)
            return nil
        } catch {
            return nil
        }
    }

    func __readBinaryFile(path: String) async throws -> KotlinByteArray? {
        guard let store else { return nil }
        do {
            let resolved = try await store.loadEmbedResource(uri: path)
            guard let data = resolved?.binaryData, !data.isEmpty else { return nil }
            return Self.toKotlinByteArray(data)
        } catch let refusal as EmbedSignInRefusal {
            onAuthRefusal(refusal)
            return nil
        } catch {
            return nil
        }
    }

    private static func toKotlinByteArray(_ data: Data) -> KotlinByteArray {
        let bytes = [UInt8](data)
        let array = KotlinByteArray(size: Int32(bytes.count))
        for (index, byte) in bytes.enumerated() {
            array.set(index: Int32(index), value: Int8(bitPattern: byte))
        }
        return array
    }
}
#endif

/// Logic & KMP bridge controller for a single full-screen AGY Design Viewer session.
/// Strictly separated from SwiftUI view chrome (`DesignCanvasModalView`) for high cohesion,
/// deterministic camera restoration, and clean memory lifecycle.
@MainActor
internal final class DesignCanvasSessionController: ObservableObject {
    let descriptor: DesignCanvasArtifactDescriptor
    weak var store: AntigravitySessionStore?

    @Published private(set) var title: String
    @Published private(set) var subtitle: String
    @Published private(set) var boardCount: Int
    @Published private(set) var revision: Int = 1
    @Published private(set) var pendingOpCount: Int = 0
    @Published private(set) var boards: [DesignCanvasBoardPreviewItem] = []
    @Published private(set) var canvasHTML: String?
    @Published private(set) var loadState: DesignCanvasWebLoadState = .loading
    @Published private(set) var authRefusal: EmbedSignInRefusal?
    @Published private(set) var reloadGeneration: Int = 0

    private var savedCamera: DesignCanvasCameraSnapshot = DesignCanvasCameraSnapshot()
    private var hasLoadedOnce: Bool = false

    #if canImport(AntigravityShared)
    private var kmpBridge: AntigravityShared.DesignCanvasBridge?
    #endif

    init(
        descriptor: DesignCanvasArtifactDescriptor,
        store: AntigravitySessionStore?,
        initialResolved: AntigravityData.ResolvedEmbedResource? = nil
    ) {
        self.descriptor = descriptor
        self.store = store
        self.title = descriptor.title
        self.subtitle = descriptor.subtitle
        self.boardCount = descriptor.boardCountHint ?? 0
        if let text = initialResolved?.textContent,
           descriptor.kind != .designWorkspace,
           text.localizedCaseInsensitiveContains("<html") {
            self.canvasHTML = text
        }
    }

    /// Detects an AGY Design artifact using the KMP detector when linked, falling back to the 1:1 Swift mirror.
    static func detect(
        path: String,
        title: String? = nil,
        contentHint: String? = nil
    ) -> DesignCanvasArtifactDescriptor? {
        #if canImport(AntigravityShared)
        if let kmp = AntigravityShared.DesignArtifactDetector.shared.detectFromPath(
            rawPath: path,
            title: title,
            contentHint: contentHint
        ) {
            let kind: DesignCanvasArtifactKind
            switch kmp.kind {
            case .designWorkspace: kind = .designWorkspace
            case .claudeCanvasHtml: kind = .claudeCanvasHtml
            default: kind = .standaloneCanvasHtml
            }
            return DesignCanvasArtifactDescriptor(
                kind: kind,
                title: kmp.title,
                workspaceRoot: kmp.workspaceRoot,
                entryPath: kmp.entryPath,
                thumbnailPath: kmp.thumbnailPath,
                boardCountHint: kmp.boardCountHint?.intValue,
                subtitle: kmp.subtitle
            )
        }
        return nil
        #else
        return DesignCanvasArtifactDetectorSwift.detect(path: path, title: title, contentHint: contentHint)
        #endif
    }

    var bridgeInjectionScript: String {
        let theme = currentThemeString
        #if canImport(AntigravityShared)
        if let bridge = kmpBridge {
            return bridge.buildNativeBridgeInjectionScript(
                platform: "ios",
                channelName: "agyDesign",
                theme: theme
            )
        }
        #endif
        return Self.fallbackBridgeInjectionScript(theme: theme)
    }

    var externalBrowserURL: URL? {
        let raw = descriptor.entryPath
        if raw.lowercased().hasPrefix("https://") || raw.lowercased().hasPrefix("http://") {
            return URL(string: raw)
        }
        return nil
    }

    private var currentThemeString: String {
        #if canImport(UIKit)
        return UITraitCollection.current.userInterfaceStyle == .dark ? "dark" : "light"
        #else
        return "dark"
        #endif
    }

    /// Loads workspace manifest via verified `ReadFile` RPCs (through KMP `DesignCanvasBridge`),
    /// resolving the canvas host HTML without blocking the main thread.
    func load(colorScheme: ColorScheme, forceReload: Bool = false) async {
        if hasLoadedOnce && !forceReload { return }
        hasLoadedOnce = true
        authRefusal = nil
        loadState = .loading
        let theme = colorScheme == .dark ? "dark" : "light"

        #if canImport(AntigravityShared)
        let reader = KmpDesignWorkspaceFileReader(store: store) { [weak self] refusal in
            Task { @MainActor in
                self?.authRefusal = refusal
            }
        }
        let bridge = kmpBridge ?? AntigravityShared.DesignCanvasBridge(
            fileReader: reader,
            mcpToolExecutor: nil,
            cache: AntigravityShared.DesignCanvasOfflineCache(
                maxEntries: 32,
                maxTotalBytes: 8 * 1024 * 1024,
                maxSingleEntryBytes: 2 * 1024 * 1024
            ),
            clockEpochMs: { KotlinLong(value: Int64(Date().timeIntervalSince1970 * 1000)) }
        )
        kmpBridge = bridge

        let kmpKind: AntigravityShared.DesignArtifactKind
        switch descriptor.kind {
        case .designWorkspace: kmpKind = .designWorkspace
        case .claudeCanvasHtml: kmpKind = .claudeCanvasHtml
        case .standaloneCanvasHtml: kmpKind = .standaloneCanvasHtml
        }
        let kmpDetection = AntigravityShared.DesignArtifactDetection(
            kind: kmpKind,
            title: descriptor.title,
            workspaceRoot: descriptor.workspaceRoot,
            entryPath: descriptor.entryPath,
            thumbnailPath: descriptor.thumbnailPath,
            boardCountHint: descriptor.boardCountHint.map { KotlinInt(int: Int32($0)) },
            subtitle: descriptor.subtitle
        )
        let scopeKey = MarkdownHostNotice.computerName(store) ?? "default"
        do {
            let manifest = try await bridge.loadWorkspace(
                detection: kmpDetection,
                scopeKey: scopeKey,
                theme: theme
            )
            title = manifest.projectName
            revision = Int(manifest.rev)
            boardCount = manifest.boards.count
            boards = manifest.boards.map { board in
                DesignCanvasBoardPreviewItem(
                    id: board.id,
                    label: board.label,
                    platform: board.platform.wireValue(),
                    status: board.status.wireValue(),
                    width: board.w,
                    height: board.h,
                    dominantBg: board.dominantBg
                )
            }
            subtitle = "\(manifest.boards.count) boards · rev \(manifest.rev)"
            pendingOpCount = bridge.pendingOps().count

            // Prefer bundled full AGY Design responsive canvas.html if packaged, else standalone HTML, else KMP responsive fallback.
            if descriptor.kind != .designWorkspace,
               let resolved = await store?.resolveEmbedResource(uri: descriptor.entryPath),
               let standalone = resolved.textContent,
               standalone.localizedCaseInsensitiveContains("<html") {
                canvasHTML = standalone
            } else if let bundled = Self.loadBundledCanvasHTML() {
                canvasHTML = bundled
            } else {
                canvasHTML = bridge.buildResponsiveFallbackCanvasHtml(manifest: manifest)
            }
        } catch {
            loadState = .failed(error.localizedDescription)
            return
        }
        #else
        if descriptor.kind != .designWorkspace,
           let resolved = await store?.resolveEmbedResource(uri: descriptor.entryPath),
           let standalone = resolved.textContent,
           standalone.localizedCaseInsensitiveContains("<html") {
            canvasHTML = standalone
        } else if let bundled = Self.loadBundledCanvasHTML() {
            canvasHTML = bundled
        } else {
            canvasHTML = Self.minimalPureSwiftFallbackHTML(title: title)
        }
        #endif

        if forceReload {
            reloadGeneration += 1
        }
    }

    /// Dispatches a JSON-RPC request posted from `WKWebView` via `window.webkit.messageHandlers.agyDesign`.
    func handleBridgeMessage(_ rawRequestJson: String) async -> String {
        #if canImport(AntigravityShared)
        guard let bridge = kmpBridge else {
            return #"{"id":"unknown","ok":false,"errorCode":"ERR_NOT_READY","errorMessage":"Design bridge not initialized"}"#
        }
        do {
            let responseJson = try await bridge.handleJsonRpc(rawRequestJson: rawRequestJson)
            let manifest = bridge.activeManifest()
            revision = Int(manifest.rev)
            boardCount = manifest.boards.count
            pendingOpCount = bridge.pendingOps().count
            let cam = bridge.cameraState()
            savedCamera = DesignCanvasCameraSnapshot(tx: cam.tx, ty: cam.ty, z: cam.z)
            return responseJson
        } catch {
            return #"{"id":"unknown","ok":false,"errorCode":"ERR_BRIDGE","errorMessage":"Bridge error"}"#
        }
        #else
        return #"{"id":"unknown","ok":false,"errorCode":"ERR_SWIFT_ONLY","errorMessage":"KMP bridge unavailable"}"#
        #endif
    }

    func markWebViewReady() {
        loadState = .ready
    }

    func markWebViewFailed(reason: String) {
        #if canImport(AntigravityShared)
        if let cam = kmpBridge?.cameraState() {
            savedCamera = DesignCanvasCameraSnapshot(tx: cam.tx, ty: cam.ty, z: cam.z)
        }
        #endif
        loadState = .failed(reason)
    }

    /// Retries loading after a WebKit process crash or load error while restoring the saved camera state.
    func retryAfterFailure(colorScheme: ColorScheme) {
        #if canImport(AntigravityShared)
        kmpBridge?.updateCameraState(
            camera: AntigravityShared.DesignCameraState(
                tx: savedCamera.tx,
                ty: savedCamera.ty,
                z: savedCamera.z
            )
        )
        #endif
        loadState = .loading
        reloadGeneration += 1
        Task {
            await load(colorScheme: colorScheme, forceReload: true)
        }
    }

    /// JavaScript snippet injected on load finish to restore camera state after crash/retry.
    var cameraRestoreJavaScript: String? {
        guard savedCamera.tx != 0 || savedCamera.ty != 0 || savedCamera.z != 1 else { return nil }
        return "window.__AGY_RESTORE_CAMERA__ && window.__AGY_RESTORE_CAMERA__({tx:\(savedCamera.tx),ty:\(savedCamera.ty),z:\(savedCamera.z)});"
    }

    /// Queues a mobile review comment and quotes it directly into the Antigravity chat composer.
    func submitReviewComment(_ comment: String, boardId: String?) async {
        let trimmed = comment.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }

        #if canImport(AntigravityShared)
        if let bridge = kmpBridge {
            let escapedPrompt = DesignCanvasBridgeJavaScript.escapeForJSStringLiteral(trimmed)
            let boardClause = boardId.map { #","boardId":"\#(DesignCanvasBridgeJavaScript.escapeForJSStringLiteral($0))""# } ?? ""
            let rpc = #"{"id":"comment-\#(UUID().uuidString)","method":"design_app_prompt_agent","params":{"prompt":"\#(escapedPrompt)"\#(boardClause)}}"#
            _ = try? await bridge.handleJsonRpc(rawRequestJson: rpc)
            pendingOpCount = bridge.pendingOps().count
        }
        #endif

        let boardPrefix = boardId.map { "[\($0)] " } ?? ""
        store?.quoteDiffLinesToComposer(
            filePath: descriptor.entryPath,
            startLine: 1,
            endLine: 1,
            snippet: "\(boardPrefix)\(trimmed)"
        )
    }

    /// Drains all queued mobile edits into the Antigravity chat composer so desktop picks them up.
    func syncPendingOpsToChat() -> Bool {
        #if canImport(AntigravityShared)
        guard let bridge = kmpBridge else { return false }
        let summary = bridge.drainPendingOpsSummary()
        guard !summary.isEmpty else { return false }
        store?.quoteDiffLinesToComposer(
            filePath: descriptor.entryPath,
            startLine: 1,
            endLine: 1,
            snippet: summary
        )
        return true
        #else
        return false
        #endif
    }

    /// Exports the workspace via `DesignCanvasBridge.exportArtifact` into a protected temporary file for `UIActivityViewController`.
    func prepareShareExport(format: DesignCanvasExportFormatChoice) async -> DesignCanvasPreparedShareFile? {
        var filename = "design-export.html"
        var payloadData: Data?

        #if canImport(AntigravityShared)
        if let bridge = kmpBridge {
            let kmpFormat: AntigravityShared.DesignExportFormat
            switch format {
            case .pureSemanticHtml: kmpFormat = .pureSemanticHtml
            case .standaloneHtml: kmpFormat = .standaloneHtml
            case .png: kmpFormat = .png
            case .pdf: kmpFormat = .pdf
            case .pptx: kmpFormat = .pptx
            }
            if let exported = try? await bridge.exportArtifact(format: kmpFormat, boardIds: []) {
                filename = exported.filename
                if let b64 = exported.base64Data, let decoded = Data(base64Encoded: b64) {
                    payloadData = decoded
                } else if let text = exported.textContent {
                    payloadData = Data(text.utf8)
                }
            }
        }
        #endif

        if payloadData == nil, let html = canvasHTML {
            filename = "\(title.replacingOccurrences(of: " ", with: "-").lowercased()).html"
            payloadData = Data(html.utf8)
        }
        guard let data = payloadData else { return nil }

        let safeName = filename.replacingOccurrences(of: "/", with: "_")
        return await Task.detached(priority: .userInitiated) {
            let dir = FileManager.default.temporaryDirectory
                .appendingPathComponent("agy-design-share-\(UUID().uuidString)", isDirectory: true)
            let fileURL = dir.appendingPathComponent(safeName.isEmpty ? "design.html" : safeName)
            do {
                try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
                try data.write(to: fileURL, options: [.atomic, .completeFileProtection])
                return DesignCanvasPreparedShareFile(fileURL: fileURL, directoryURL: dir, filename: safeName)
            } catch {
                try? FileManager.default.removeItem(at: dir)
                return nil
            }
        }.value
    }

    private static func loadBundledCanvasHTML() -> String? {
        guard let url = Bundle.main.url(forResource: "agy-design-canvas", withExtension: "html") else {
            return nil
        }
        return try? String(contentsOf: url, encoding: .utf8)
    }

    private static func fallbackBridgeInjectionScript(theme: String) -> String {
        """
        (function() {
          if (window.__AGY_NATIVE_BRIDGE__) return;
          window.__AGY_NATIVE_BRIDGE__ = {
            platform: 'ios',
            hostContext: { theme: '\(theme)', platform: 'ios', displayMode: 'fullscreen' },
            hostCapabilities: { serverTools: true, message: true },
            postMessage: function(p) {
              var s = typeof p === 'string' ? p : JSON.stringify(p);
              window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.agyDesign && window.webkit.messageHandlers.agyDesign.postMessage(s);
            }
          };
        })();
        """
    }

    private static func minimalPureSwiftFallbackHTML(title: String) -> String {
        let escaped = title
            .replacingOccurrences(of: "&", with: "&amp;")
            .replacingOccurrences(of: "<", with: "&lt;")
            .replacingOccurrences(of: ">", with: "&gt;")
        return """
        <!DOCTYPE html>
        <html lang="en">
        <head><meta charset="utf-8"/><meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover"/></head>
        <body style="margin:0;padding:88px 20px 40px;font-family:-apple-system,system-ui,sans-serif;background:#0E0F11;color:#F4F5F6;">
          <h2 style="margin:0 0 8px;">\(escaped)</h2>
          <p style="color:#9CA3AF;font-size:14px;">Connect to your workspace host to load live artboards.</p>
        </body>
        </html>
        """
    }
}
