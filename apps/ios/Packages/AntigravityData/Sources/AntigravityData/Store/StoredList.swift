import Foundation
import os

/// Reads stored messages one by one when the whole list cannot be read, so that a single unreadable message
/// never takes the others with it. Counterpart of the shared Kotlin `StoredOutbox`.
enum StoredList {
    private static let logger = Logger(subsystem: "dev.antigravity.data", category: "StoredList")

    /// Where the copy of a damaged file is kept, because the next write replaces the file itself.
    static func damagedCopy(of file: URL) -> URL {
        file.appendingPathExtension("damaged")
    }

    static func read<Element: Decodable>(_ type: Element.Type, from file: URL) -> [Element] {
        guard let data = try? Data(contentsOf: file), !data.isEmpty else { return [] }
        if let all = try? JSONDecoder().decode([Element].self, from: data) { return all }
        logger.error("Some entries in \(file.lastPathComponent, privacy: .public) could not be read")
        do {
            try data.write(to: damagedCopy(of: file), options: .atomic)
        } catch {
            logger.error("The damaged file could not be copied: \(error.localizedDescription, privacy: .public)")
        }
        let readable = try? JSONDecoder().decode([Readable<Element>].self, from: data)
        return readable?.compactMap(\.value) ?? []
    }

    private struct Readable<Value: Decodable>: Decodable {
        let value: Value?

        init(from decoder: Decoder) throws {
            value = try? Value(from: decoder)
        }
    }
}
