import Foundation
import UniformTypeIdentifiers

/// A file copied from another app by the share sheet, waiting for the app to put it into a draft.
public struct PendingSharedFile: Codable, Sendable, Equatable, Identifiable {
    public let id: String
    public let fileName: String
    public let byteSize: Int

    public init(id: String = UUID().uuidString, fileName: String, byteSize: Int) {
        self.id = id
        self.fileName = fileName
        self.byteSize = byteSize
    }
}

/// What one item from another app is, told from the types it offers.
public enum SharedItemKind: Sendable, Equatable {
    case file(typeIdentifier: String)
    case link
    case text
    case unsupported

    private static let plainTextTypes: Set<String> = [
        UTType.text.identifier, UTType.plainText.identifier, UTType.utf8PlainText.identifier,
    ]

    public init(typeIdentifiers: [String]) {
        let types = typeIdentifiers.compactMap { UTType($0) }
        if let picture = types.first(where: { $0.conforms(to: .image) }) {
            self = .file(typeIdentifier: picture.identifier)
        } else if types.contains(.fileURL) {
            let content = types.first { !$0.conforms(to: .url) && $0.conforms(to: .data) }
            self = .file(typeIdentifier: (content ?? .fileURL).identifier)
        } else if types.contains(where: { $0.conforms(to: .url) }) {
            self = .link
        } else if types.contains(where: { Self.plainTextTypes.contains($0.identifier) }) {
            self = .text
        } else if let content = types.first(where: { $0.conforms(to: .data) }) {
            self = .file(typeIdentifier: content.identifier)
        } else {
            self = .unsupported
        }
    }
}

/// The folder both the share sheet and the app can read. Files are copied as they are, never opened here,
/// so a large picture does not use up the little memory a share sheet has.
public struct SharedFileInbox: Sendable {
    public enum Refusal: Error, Equatable {
        case tooLarge
        case unreadable
    }

    public static let maxFileBytes = AttachmentImporter.maxFileBytes
    public static let keepFor: TimeInterval = 7 * 24 * 60 * 60
    private static let maxNameLength = 120

    public let directory: URL

    public init(directory: URL) {
        self.directory = directory
    }

    /// Call this before the other app takes its file back: the copy is finished when it returns.
    public func add(contentsOf source: URL, suggestedName: String?) throws -> PendingSharedFile {
        let accessed = source.startAccessingSecurityScopedResource()
        defer {
            if accessed { source.stopAccessingSecurityScopedResource() }
        }
        let name = Self.safeName(suggested: suggestedName, original: source.lastPathComponent)
        let values = try? source.resourceValues(forKeys: [.isRegularFileKey, .fileSizeKey])
        guard values?.isRegularFile == true, let size = values?.fileSize else { throw Refusal.unreadable }
        try Self.check(size: size, name: name)
        return try keep(name: name, size: size) { target in
            try FileManager.default.copyItem(at: source, to: target)
        }
    }

    public func add(_ data: Data, name: String) throws -> PendingSharedFile {
        let name = Self.safeName(suggested: name, original: name)
        try Self.check(size: data.count, name: name)
        return try keep(name: name, size: data.count) { target in
            try data.write(to: target)
        }
    }

    /// `nil` for an id that this folder did not hand out.
    public func url(for file: PendingSharedFile) -> URL? {
        guard UUID(uuidString: file.id) != nil else { return nil }
        return directory.appendingPathComponent(file.id, isDirectory: false)
    }

    public func remove(_ files: [PendingSharedFile]) {
        for url in files.compactMap({ url(for: $0) }) {
            try? FileManager.default.removeItem(at: url)
        }
    }

    public func removeAll() {
        try? FileManager.default.removeItem(at: directory)
    }

    /// Deletes files nobody came for, for example after the share sheet was stopped by the system.
    public func removeExpired(now: Date = Date()) {
        let files = (try? FileManager.default.contentsOfDirectory(
            at: directory,
            includingPropertiesForKeys: [.contentModificationDateKey]
        )) ?? []
        for file in files {
            let added = (try? file.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
            if let added, now.timeIntervalSince(added) <= Self.keepFor { continue }
            try? FileManager.default.removeItem(at: file)
        }
    }

    private static func check(size: Int, name: String) throws {
        guard size > 0 else { throw Refusal.unreadable }
        guard size <= AttachmentImporter.maxBytes(forFileNamed: name) else { throw Refusal.tooLarge }
    }

    private func keep(name: String, size: Int, write: (URL) throws -> Void) throws -> PendingSharedFile {
        let file = PendingSharedFile(fileName: name, byteSize: size)
        guard let target = url(for: file) else { throw Refusal.unreadable }
        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            var folder = directory
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try? folder.setResourceValues(values)
            try write(target)
            // A copy keeps the date of the original, and an old photo would be deleted at once.
            var attributes: [FileAttributeKey: Any] = [.modificationDate: Date()]
            #if os(iOS)
            attributes[.protectionKey] = FileProtectionType.complete
            #endif
            try FileManager.default.setAttributes(attributes, ofItemAtPath: target.path)
        } catch {
            try? FileManager.default.removeItem(at: target)
            throw Refusal.unreadable
        }
        return file
    }

    /// The last part of the name only, without control characters, and with the file's own extension.
    public static func safeName(suggested: String?, original: String) -> String {
        let originalExtension = (original as NSString).pathExtension
        let cleaned = [suggested, original]
            .compactMap { $0 }
            .map { name in
                let last = name.split(whereSeparator: { $0 == "/" || $0 == "\\" }).last.map(String.init) ?? ""
                let visible = last.unicodeScalars.filter {
                    !CharacterSet.controlCharacters.contains($0) && !CharacterSet.newlines.contains($0)
                }
                return String(String.UnicodeScalarView(visible)).trimmingCharacters(in: .whitespaces)
            }
            .first { !$0.isEmpty && $0 != "." && $0 != ".." } ?? "file"
        let ownExtension = (cleaned as NSString).pathExtension
        let hasSameType = ownExtension.lowercased() == originalExtension.lowercased()
            || (!ownExtension.isEmpty && UTType(filenameExtension: ownExtension) == UTType(filenameExtension: originalExtension))
        let fileExtension = hasSameType ? ownExtension : originalExtension
        let stem = hasSameType && !ownExtension.isEmpty ? (cleaned as NSString).deletingPathExtension : cleaned
        let shortStem = String(stem.prefix(maxNameLength))
        return fileExtension.isEmpty ? shortStem : "\(shortStem).\(fileExtension)"
    }
}
