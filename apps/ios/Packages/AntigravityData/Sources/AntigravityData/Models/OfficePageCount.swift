import Foundation

/// How many pages Word says a document has. It writes that beside the text, in `docProps/app.xml`; other documents don't
/// say. Only this one small entry is unpacked, never the document.
public enum OfficePageCount {
    private static let maxPackedBytes = 16 * 1024
    private static let maxPropertiesBytes = 64 * 1024
    private static let maxEntries = 4096

    public static func read(_ document: Data) -> Int? {
        guard let properties = entry(named: "docProps/app.xml", in: document),
              let text = String(data: properties.prefix(maxPropertiesBytes), encoding: .utf8),
              let opening = text.range(of: "<Pages>"),
              let closing = text.range(of: "</Pages>", range: opening.upperBound..<text.endIndex) else { return nil }
        let number = text[opening.upperBound..<closing.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines)
        guard number.count <= 6, let count = Int(number), count > 0 else { return nil }
        return count
    }

    /// Finds the entry in the table of contents at the end of the archive.
    private static func entry(named name: String, in archive: Data) -> Data? {
        let endLength = 22
        guard archive.count >= endLength else { return nil }
        // A comment of up to 64 KB can follow the end record.
        var end = archive.count - endLength
        let earliest = max(0, end - 0xFFFF)
        while archive.number(at: end, bytes: 4) != 0x0605_4B50 {
            guard end > earliest else { return nil }
            end -= 1
        }
        guard let entries = archive.number(at: end + 10, bytes: 2),
              var at = archive.number(at: end + 16, bytes: 4) else { return nil }
        let wanted = Data(name.utf8)
        for _ in 0..<min(entries, maxEntries) {
            guard archive.number(at: at, bytes: 4) == 0x0201_4B50,
                  let method = archive.number(at: at + 10, bytes: 2),
                  let packedLength = archive.number(at: at + 20, bytes: 4),
                  let length = archive.number(at: at + 24, bytes: 4),
                  let nameLength = archive.number(at: at + 28, bytes: 2),
                  let extraLength = archive.number(at: at + 30, bytes: 2),
                  let commentLength = archive.number(at: at + 32, bytes: 2),
                  let header = archive.number(at: at + 42, bytes: 4) else { return nil }
            if nameLength == wanted.count, archive.part(at: at + 46, bytes: nameLength) == wanted {
                guard packedLength <= maxPackedBytes, length <= maxPropertiesBytes,
                      archive.number(at: header, bytes: 4) == 0x0403_4B50,
                      let localNameLength = archive.number(at: header + 26, bytes: 2),
                      let localExtraLength = archive.number(at: header + 28, bytes: 2),
                      let packed = archive.part(at: header + 30 + localNameLength + localExtraLength, bytes: packedLength)
                else { return nil }
                switch method {
                case 0: return packed
                case 8: return inflated(packed)
                default: return nil
                }
            }
            at += 46 + nameLength + extraLength + commentLength
        }
        return nil
    }

    private static func inflated(_ packed: Data) -> Data? {
        #if canImport(Darwin)
        return try? (packed as NSData).decompressed(using: .zlib) as Data
        #else
        return nil
        #endif
    }
}

private extension Data {
    /// A little-endian number, nil if it isn't all there.
    func number(at offset: Int, bytes: Int) -> Int? {
        guard offset >= 0, offset <= count - bytes else { return nil }
        var value = 0
        for index in (0..<bytes).reversed() {
            value = value << 8 | Int(self[startIndex + offset + index])
        }
        return value
    }

    func part(at offset: Int, bytes: Int) -> Data? {
        guard offset >= 0, bytes >= 0, offset <= count - bytes else { return nil }
        return Data(self[(startIndex + offset)..<(startIndex + offset + bytes)])
    }
}
