import AntigravityData
import Foundation
import UIKit
import UniformTypeIdentifiers

/// What the other app shared, with files already copied to where PocketIon can read them.
struct SharedItems: Sendable {
    var text = ""
    var urlString: String?
    var files: [PendingSharedFile] = []
    /// Names of what could not be copied, to tell the user.
    var failedNames: [String] = []

    var isEmpty: Bool { text.isEmpty && urlString == nil && files.isEmpty }
}

/// Reads the items one after another, so only one file is in work at a time.
@MainActor
enum SharedItemLoader {
    static func load(from items: [NSExtensionItem], into inbox: SharedFileInbox) async -> SharedItems {
        var result = SharedItems()
        for item in items {
            if result.text.isEmpty, let words = item.attributedContentText?.string {
                result.text = words
            }
            for provider in item.attachments ?? [] {
                await add(provider, to: &result, inbox: inbox)
            }
        }
        return result
    }

    private static func add(_ provider: NSItemProvider, to result: inout SharedItems, inbox: SharedFileInbox) async {
        switch SharedItemKind(typeIdentifiers: provider.registeredTypeIdentifiers) {
        case .file(let typeIdentifier):
            switch await copyFile(from: provider, typeIdentifier: typeIdentifier, inbox: inbox) {
            case .copied(let file): result.files.append(file)
            case .failed(let name): result.failedNames.append(name)
            }
        case .link:
            if result.urlString == nil {
                result.urlString = await string(from: provider, typeIdentifier: UTType.url.identifier)
            }
        case .text:
            if let words = await string(from: provider, typeIdentifier: UTType.plainText.identifier) {
                result.text = words
            }
        case .unsupported:
            result.failedNames.append(displayName(of: provider, typeIdentifier: UTType.data.identifier))
        }
    }

    private static func displayName(of provider: NSItemProvider, typeIdentifier: String) -> String {
        let fileExtension = UTType(typeIdentifier)?.preferredFilenameExtension
        return SharedFileInbox.safeName(
            suggested: provider.suggestedName,
            original: fileExtension.map { "file.\($0)" } ?? "file"
        )
    }

    private static func string(from provider: NSItemProvider, typeIdentifier: String) async -> String? {
        await withCheckedContinuation { continuation in
            provider.loadItem(forTypeIdentifier: typeIdentifier, options: nil) { item, _ in
                switch item {
                case let url as URL: continuation.resume(returning: url.absoluteString)
                case let words as String: continuation.resume(returning: words)
                case let data as Data: continuation.resume(returning: String(data: data, encoding: .utf8))
                default: continuation.resume(returning: nil)
                }
            }
        }
    }

    /// The copy, or the name to show for a file that could not be copied.
    private enum Outcome: Sendable {
        case copied(PendingSharedFile)
        case failed(name: String)
    }

    /// The copy is made inside the callback: the other app deletes its file as soon as that returns.
    private static func copyFile(
        from provider: NSItemProvider,
        typeIdentifier: String,
        inbox: SharedFileInbox
    ) async -> Outcome {
        let suggestedName = provider.suggestedName
        if typeIdentifier != UTType.fileURL.identifier {
            let outcome: Outcome? = await withCheckedContinuation { continuation in
                _ = provider.loadFileRepresentation(forTypeIdentifier: typeIdentifier) { url, _ in
                    continuation.resume(returning: url.map { copy($0, suggestedName: suggestedName, into: inbox) })
                }
            }
            if let outcome { return outcome }
        }
        return await copyItem(from: provider, typeIdentifier: typeIdentifier, inbox: inbox)
    }

    /// For apps that hand over the file's address, its bytes, or a picture in memory, like the screenshot editor.
    private static func copyItem(
        from provider: NSItemProvider,
        typeIdentifier: String,
        inbox: SharedFileInbox
    ) async -> Outcome {
        let name = displayName(of: provider, typeIdentifier: typeIdentifier)
        let suggestedName = provider.suggestedName
        return await withCheckedContinuation { continuation in
            provider.loadItem(forTypeIdentifier: typeIdentifier, options: nil) { item, _ in
                let outcome: Outcome = switch item {
                case let url as URL where url.isFileURL: copy(url, suggestedName: suggestedName, into: inbox)
                case let data as Data: copy(data, name: name, into: inbox)
                case let picture as UIImage:
                    copy(
                        picture.pngData() ?? Data(),
                        name: SharedFileInbox.safeName(suggested: suggestedName, original: "picture.png"),
                        into: inbox
                    )
                default: .failed(name: name)
                }
                continuation.resume(returning: outcome)
            }
        }
    }

    private nonisolated static func copy(_ url: URL, suggestedName: String?, into inbox: SharedFileInbox) -> Outcome {
        do {
            return .copied(try inbox.add(contentsOf: url, suggestedName: suggestedName))
        } catch {
            return .failed(name: SharedFileInbox.safeName(suggested: suggestedName, original: url.lastPathComponent))
        }
    }

    private nonisolated static func copy(_ data: Data, name: String, into inbox: SharedFileInbox) -> Outcome {
        do {
            return .copied(try inbox.add(data, name: name))
        } catch {
            return .failed(name: SharedFileInbox.safeName(suggested: name, original: name))
        }
    }
}
