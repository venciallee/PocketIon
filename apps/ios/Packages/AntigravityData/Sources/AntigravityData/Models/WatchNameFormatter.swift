import Foundation

/// Names on the Watch: the last part of a path, never the path.
enum WatchNameFormatter {
    /// limiter.go:42, ratelimit/. `nil` for anything that only looks a little like a path, such as application/json.
    static func shortName(ofPath text: String) -> String? {
        guard text.contains("/"), !text.contains(where: \.isWhitespace), !text.contains("://") || isFileAddress(text) else {
            return nil
        }
        let line = lineSuffix(of: text)
        let path = isFileAddress(text) ? String(text.prefix { $0 != "#" }) : text
        let parts = path.split(separator: "/")
        guard let last = parts.last else { return nil }
        if path.hasSuffix("/") { return parts.count > 1 || path.hasPrefix("/") ? "\(last)/" : nil }
        guard isFileAddress(text) || startsAtRoot(path) || (parts.count > 1 || path.hasPrefix(".")) && hasEnding(last) else {
            return nil
        }
        let name = StepDisplayPathFormatter.shortDisplayName(path)
        return name.isEmpty ? nil : name + (name.contains(":") ? "" : line)
    }

    /// `:42` for an address that ends in `#L42`.
    static func lineSuffix(of address: String) -> String {
        guard let mark = address.range(of: "#L", options: [.caseInsensitive, .backwards]) else { return "" }
        let number = address[mark.upperBound...].prefix(while: \.isNumber)
        return number.isEmpty ? "" : ":\(number)"
    }

    static func shorteningPaths(in words: String) -> String {
        guard words.contains("/") else { return words }
        var result = ""
        var token = ""
        func flush() {
            result += shortened(token)
            token = ""
        }
        for character in words {
            if character.isWhitespace {
                flush()
                result.append(character)
            } else {
                token.append(character)
            }
        }
        flush()
        return result
    }

    /// At most `characters`, ending before a word where the language has any.
    static func prefix(of words: String, characters: Int) -> String {
        guard words.count > characters else { return words }
        let cut = words.prefix(max(0, characters))
        let next = words[cut.endIndex]
        guard !next.isWhitespace, let space = cut.lastIndex(where: \.isWhitespace),
              cut.distance(from: space, to: cut.endIndex) < 24 else {
            return String(cut).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        return String(cut[..<space]).trimmingCharacters(in: .whitespacesAndNewlines)
    }

    private static let brackets = CharacterSet(charactersIn: "()[]{}\"'“”‘’,;!?。，、；：！？（）「」")

    private static func shortened(_ token: String) -> String {
        guard token.contains("/") else { return token }
        let scalars = token.unicodeScalars
        guard let start = scalars.firstIndex(where: { !brackets.contains($0) }) else { return token }
        var end = scalars.endIndex
        while end > start, brackets.contains(scalars[scalars.index(before: end)]) || scalars[scalars.index(before: end)] == "." {
            end = scalars.index(before: end)
        }
        guard let name = shortName(ofPath: String(scalars[start..<end])) else { return token }
        return String(scalars[..<start]) + name + String(scalars[end...])
    }

    private static func isFileAddress(_ text: String) -> Bool { text.lowercased().hasPrefix("file://") }

    private static func startsAtRoot(_ path: String) -> Bool {
        ["~/", "/Users/", "/home/", "/tmp/", "/private/", "/var/", "/etc/", "/opt/", "/usr/"].contains(where: path.hasPrefix)
    }

    /// batch.go, batch.go:42
    private static func hasEnding(_ name: Substring) -> Bool {
        let file = name.prefix { $0 != ":" }
        guard let dot = file.lastIndex(of: "."), dot > file.startIndex else { return false }
        let ending = file[file.index(after: dot)...]
        return (1...8).contains(ending.count) && ending.contains(where: \.isLetter)
            && ending.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber) }
    }
}
