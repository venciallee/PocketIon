import Foundation
import Testing
@testable import AntigravityData

/// Pictures and files shared from another app: from the share sheet, through the App Group, into the draft.
@MainActor
struct SharedFilesTests {

    private static let onePixelPNG = Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAEElEQVR4nGM4EWUDRwzEcQBB0hXhQfaA/wAAAABJRU5ErkJggg==")!

    private let folder = FileManager.default.temporaryDirectory
        .appendingPathComponent("shared-files-\(UUID().uuidString)", isDirectory: true)

    private var inbox: SharedFileInbox { SharedFileInbox(directory: folder.appendingPathComponent("inbox", isDirectory: true)) }

    private func makeBridge() -> SharedAppGroupBridge {
        SharedAppGroupBridge(suiteName: "group.test.\(UUID().uuidString)", storageDirectory: folder)
    }

    private func write(_ data: Data, as name: String) throws -> URL {
        let source = folder.appendingPathComponent("source-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: source, withIntermediateDirectories: true)
        let url = source.appendingPathComponent(name)
        try data.write(to: url)
        return url
    }

    /// A file that says it is `bytes` long without writing them.
    private func writeEmptyFile(ofSize bytes: Int, as name: String) throws -> URL {
        let url = try write(Data(), as: name)
        let handle = try FileHandle(forWritingTo: url)
        try handle.truncate(atOffset: UInt64(bytes))
        try handle.close()
        return url
    }

    private func filesInInbox() -> [String] {
        (try? FileManager.default.contentsOfDirectory(atPath: inbox.directory.path)) ?? []
    }

    private func makeStore(bridge: SharedAppGroupBridge, paired: Bool = true) -> AntigravitySessionStore {
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: folder.appendingPathComponent("projections")),
            secretStore: InMemorySecretStore(),
            preferencesStore: InMemoryPreferencesStore()
        )
        store.isVerificationMode = false
        store.hasPairedBackend = paired
        store.shareBridge = bridge
        store.projects = [project("alpha"), project("beta")]
        store.selectHomeProject("alpha")
        return store
    }

    private func project(_ name: String) -> ProjectWorkspace {
        ProjectWorkspace(
            id: name,
            name: name,
            pathDisplay: "/demo/\(name)",
            workspaceUri: "file:///demo/\(name)",
            runtime: .macBookPro,
            hostName: "demo-mac",
            activeBranch: "main"
        )
    }

    // MARK: - What was shared

    @Test("A file from Files is a file, not a link", arguments: [
        (["public.file-url", "com.adobe.pdf"], SharedItemKind.file(typeIdentifier: "com.adobe.pdf")),
        (["public.file-url"], .file(typeIdentifier: "public.file-url")),
        (["public.jpeg", "public.url"], .file(typeIdentifier: "public.jpeg")),
        (["com.apple.live-photo", "public.heic"], .file(typeIdentifier: "public.heic")),
        (["public.url"], .link),
        (["public.url", "public.plain-text"], .link),
        (["public.plain-text"], .text),
        (["public.zip-archive"], .file(typeIdentifier: "public.zip-archive")),
        ([], .unsupported),
    ] as [([String], SharedItemKind)])
    func kindOfSharedItem(typeIdentifiers: [String], expected: SharedItemKind) {
        #expect(SharedItemKind(typeIdentifiers: typeIdentifiers) == expected)
    }

    // MARK: - Copying into the App Group

    @Test("The bytes are copied, the original stays")
    func copiesBytes() throws {
        let source = try write(Self.onePixelPNG, as: "Screenshot.png")
        let file = try inbox.add(contentsOf: source, suggestedName: nil)

        #expect(file.fileName == "Screenshot.png")
        #expect(file.byteSize == Self.onePixelPNG.count)
        #expect(try Data(contentsOf: #require(inbox.url(for: file))) == Self.onePixelPNG)
        #expect(FileManager.default.fileExists(atPath: source.path))
    }

    @Test("A name from another app cannot leave the folder")
    func namesStayInside() throws {
        let source = try write(Self.onePixelPNG, as: "a.png")
        let file = try inbox.add(contentsOf: source, suggestedName: "../../../escape")

        #expect(file.fileName == "escape.png")
        let url = try #require(inbox.url(for: file))
        #expect(url.deletingLastPathComponent().standardizedFileURL == inbox.directory.standardizedFileURL)

        let forged = PendingSharedFile(id: "../../secret", fileName: "secret.png", byteSize: 1)
        #expect(inbox.url(for: forged) == nil)
    }

    @Test("The name shown for a file is its own, with its type", arguments: [
        (nil, "too-large.zip", "too-large.zip"),
        ("Holiday", "tmp-1234.heic", "Holiday.heic"),
        ("Holiday.png", "picture.png", "Holiday.png"),
        ("  ", "notes.pdf", "notes.pdf"),
        ("two\nlines", "a.txt", "twolines.txt"),
    ] as [(String?, String, String)])
    func nameShownForAFile(suggested: String?, original: String, expected: String) {
        #expect(SharedFileInbox.safeName(suggested: suggested, original: original) == expected)
    }

    @Test("Too large is refused, and nothing is left behind")
    func refusesTooLarge() throws {
        let archive = try writeEmptyFile(ofSize: SharedFileInbox.maxFileBytes + 1, as: "big.zip")
        #expect(throws: SharedFileInbox.Refusal.tooLarge) { try inbox.add(contentsOf: archive, suggestedName: nil) }

        // A photo may be larger than that: it is made smaller before it is sent.
        let photo = try writeEmptyFile(ofSize: SharedFileInbox.maxFileBytes + 1, as: "photo.heic")
        let kept = try inbox.add(contentsOf: photo, suggestedName: nil)
        inbox.remove([kept])

        let empty = try write(Data(), as: "empty.pdf")
        #expect(throws: SharedFileInbox.Refusal.unreadable) { try inbox.add(contentsOf: empty, suggestedName: nil) }
        #expect(filesInInbox().isEmpty)
    }

    @Test("Files nobody came for are deleted after a week")
    func removesOldFiles() throws {
        let source = try write(Self.onePixelPNG, as: "a.png")
        let file = try inbox.add(contentsOf: source, suggestedName: nil)
        inbox.removeExpired(now: Date().addingTimeInterval(SharedFileInbox.keepFor - 60))
        #expect(filesInInbox().count == 1)
        inbox.removeExpired(now: Date().addingTimeInterval(SharedFileInbox.keepFor + 60))
        #expect(filesInInbox().isEmpty)
        #expect(inbox.url(for: file).map { FileManager.default.fileExists(atPath: $0.path) } == false)
    }

    @Test("An old photo is not taken for a forgotten one")
    func keepsOldPhotos() throws {
        let source = try write(Self.onePixelPNG, as: "2019.png")
        try FileManager.default.setAttributes([.modificationDate: Date(timeIntervalSince1970: 0)], ofItemAtPath: source.path)
        let file = try inbox.add(contentsOf: source, suggestedName: nil)
        inbox.removeExpired()
        #expect(filesInInbox() == [file.id])
    }

    @Test("What an earlier version left behind can still be read")
    func readsOldPayloads() throws {
        let old = Data(#"{"id":"a","text":"Hello","fileName":"a.png","createdAt":0}"#.utf8)
        let payload = try JSONDecoder().decode(PendingSharePayload.self, from: old)
        #expect(payload.text == "Hello")
        #expect(payload.files.isEmpty)
    }

    // MARK: - Into the draft

    @Test("Shared pictures become pictures in a new conversation's draft, in the project picked in the sheet")
    func picturesReachTheDraft() async throws {
        let bridge = makeBridge()
        let source = try write(Self.onePixelPNG, as: "Screenshot.png")
        let files = try [
            bridge.fileInbox.add(contentsOf: source, suggestedName: nil),
            bridge.fileInbox.add(contentsOf: source, suggestedName: nil),
        ]
        await bridge.saveSharePayload(PendingSharePayload(text: "What is wrong here?", files: files, targetProjectId: "beta"))
        let store = makeStore(bridge: bridge)
        store.activeCascadeId = "open-chat"
        store.activeRoute = .cascadeChat("open-chat")

        #expect(await store.consumePendingShares())

        #expect(store.composerAttachments.map(\.kind) == [.imageScreenshot, .imageScreenshot])
        #expect(store.composerAttachments.map(\.label) == ["Screenshot.png", "Screenshot-1.png"])
        #expect(store.composerAttachments.allSatisfy { $0.mimeType == "image/png" })
        #expect(store.composerAttachments.first?.inlineBase64Data == Self.onePixelPNG.base64EncodedString())
        #expect(store.homeDraftText == "What is wrong here?")
        #expect(store.composerDraftText.isEmpty)
        #expect(store.selectedProjectId == "beta")
        #expect(store.activeRoute == .tabRoot)
        #expect(filesInInbox().isEmpty)
        #expect(await store.consumePendingShares() == false)
    }

    @Test("A PDF arrives with its bytes, a link as text")
    func pdfAndLink() async throws {
        let bridge = makeBridge()
        let pdf = Data("%PDF-1.4 demo".utf8)
        let file = try bridge.fileInbox.add(contentsOf: write(pdf, as: "Notes.pdf"), suggestedName: nil)
        await bridge.saveSharePayload(PendingSharePayload(text: "", files: [file]))
        await bridge.saveSharePayload(PendingSharePayload(text: "Read this", urlString: "https://example.com/a"))
        let store = makeStore(bridge: bridge)
        store.homeDraftText = "Already here"

        #expect(await store.consumePendingShares())

        #expect(store.composerAttachments.map(\.kind) == [.pdfDocument])
        #expect(store.composerAttachments.first?.mimeType == "application/pdf")
        #expect(store.composerAttachments.first?.inlineBase64Data == pdf.base64EncodedString())
        #expect(store.homeDraftText == "Already here\nRead this\nhttps://example.com/a")
        #expect(store.selectedProjectId == "alpha")
    }

    @Test("A picture that cannot be opened is said, and the rest still arrives")
    func unreadablePictureIsSaid() async throws {
        let bridge = makeBridge()
        let broken = try bridge.fileInbox.add(contentsOf: write(Data("not a picture".utf8), as: "broken.png"), suggestedName: nil)
        let good = try bridge.fileInbox.add(contentsOf: write(Self.onePixelPNG, as: "good.png"), suggestedName: nil)
        await bridge.saveSharePayload(PendingSharePayload(text: "", files: [broken, good]))
        let store = makeStore(bridge: bridge)

        #expect(await store.consumePendingShares())

        #expect(store.composerAttachments.map(\.label) == ["good.png"])
        #expect(store.sharedFilesFailure?.textEn.contains("broken.png") == true)
        #expect(filesInInbox().isEmpty)
    }

    @Test("Pictures already on the new-conversation page stay, those of an open conversation do not come along")
    func leavesTheOpenConversation() async throws {
        let bridge = makeBridge()
        let store = makeStore(bridge: bridge)
        let picked = ComposerAttachmentChip(
            kind: .imageScreenshot, label: "picked.png", targetUri: "attachment://photo/1/picked.png",
            mimeType: "image/png", inlineBase64Data: Self.onePixelPNG.base64EncodedString()
        )
        let source = try write(Self.onePixelPNG, as: "new.png")

        store.activeRoute = .tabRoot
        store.composerAttachments = [picked]
        await bridge.saveSharePayload(PendingSharePayload(text: "", files: [try bridge.fileInbox.add(contentsOf: source, suggestedName: nil)]))
        await store.consumePendingShares()
        #expect(store.composerAttachments.map(\.label) == ["picked.png", "new.png"])

        store.activeCascadeId = "open-chat"
        store.activeRoute = .cascadeChat("open-chat")
        store.composerAttachments = [picked]
        await bridge.saveSharePayload(PendingSharePayload(text: "", files: [try bridge.fileInbox.add(contentsOf: source, suggestedName: nil)]))
        await store.consumePendingShares()
        #expect(store.composerAttachments.map(\.label) == ["new.png"])
    }

    @Test("Before a computer is paired, a share waits")
    func waitsForPairing() async throws {
        let bridge = makeBridge()
        await bridge.saveSharePayload(PendingSharePayload(text: "Later"))
        let store = makeStore(bridge: bridge, paired: false)

        #expect(await store.consumePendingShares() == false)
        store.hasPairedBackend = true
        #expect(await store.consumePendingShares())
        #expect(store.homeDraftText == "Later")
    }

    @Test("Signing out deletes what was shared and not yet sent")
    func signOutClearsShares() async throws {
        let bridge = makeBridge()
        let file = try bridge.fileInbox.add(contentsOf: write(Self.onePixelPNG, as: "private.png"), suggestedName: nil)
        await bridge.saveSharePayload(PendingSharePayload(text: "private", files: [file]))
        let store = makeStore(bridge: bridge)

        await store.disconnectBackendAndClearKeychain()

        #expect(filesInInbox().isEmpty)
        #expect(await bridge.takeSharePayloads().isEmpty)
    }

    @Test("Connecting keeps pictures from the phone in the draft, and drops what belongs to a computer")
    func connectingKeepsPictures() async throws {
        let store = makeStore(bridge: makeBridge())
        store.activeRoute = .tabRoot
        store.composerAttachments = [
            ComposerAttachmentChip(
                kind: .imageScreenshot,
                label: "photo.png",
                targetUri: "attachment://photo/1/photo.png",
                mimeType: "image/png",
                inlineBase64Data: Self.onePixelPNG.base64EncodedString()
            ),
            ComposerAttachmentChip(kind: .fileMention, label: "@main.go", targetUri: "file:///demo/main.go"),
        ]
        let host = RemoteHostInstance(
            instanceId: "demo-host",
            hostname: "demo-mac",
            channel: .directHost,
            endpointURL: URL(string: "http://127.0.0.1:8787")!,
            isOnline: true
        )

        store.applyVerifiedLiveConnection(
            host: host,
            client: AntigravityRPCClient(host: host, csrfToken: "demo"),
            handshake: BackendHandshakeResult(latencyMs: 12, workspaces: [], summaries: [])
        )

        #expect(store.composerAttachments.map(\.label) == ["photo.png"])
    }
}
