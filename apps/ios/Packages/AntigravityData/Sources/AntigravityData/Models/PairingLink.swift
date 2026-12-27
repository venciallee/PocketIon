import Foundation

/// What a direct pairing link says. It is read here only, so the address that a question shows is the one that gets
/// connected, also when the link has two of them.
///
/// Kotlin twin: `PairingLink.kt`.
public struct DirectPairingLink: Equatable, Sendable {
    public let endpointURLString: String
    public let csrfToken: String
    public let certSHA256: String?
    /// What the link calls the computer. Anybody can write one, so it proves nothing.
    public let name: String?

    public init?(_ rawURI: String) {
        let trimmed = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        guard RemoteHostInstance.isDirectLANPairingURI(trimmed),
              let said = URLComponents(string: trimmed)?.queryItems else { return nil }
        func first(_ key: String) -> String? {
            guard let value = said.first(where: { $0.name == key })?.value,
                  !value.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
            return value
        }
        endpointURLString = (first("url") ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        csrfToken = first("csrf") ?? ""
        certSHA256 = first("sha256")
        name = first("name")
    }
}

/// The question before a pairing link connects that was opened outside the app: any page or message can hold one, and the
/// messages and files of the person go to its address.
///
/// Kotlin twin: `PairingLink.kt`.
public struct PairingLinkQuestion: Equatable, Sendable {
    public let link: String
    /// Where the link really leads, with nothing of what it says about itself.
    public let address: String
    public let name: String?

    public func title(_ language: AppLanguage) -> String { PocketIonWords.connectToAddress(address, language) }

    public func message(_ language: AppLanguage) -> String {
        guard let name else { return PocketIonWords.linkAsksToConnect(language) }
        return PocketIonWords.linkAsksToConnectNamed(name, language)
    }

    /// `nil` when it can't be said for certain where the link leads. Such a link connects to nothing.
    public init?(_ rawURI: String) {
        let link = rawURI.trimmingCharacters(in: .whitespacesAndNewlines)
        self.link = link
        if let direct = DirectPairingLink(link) {
            guard let address = Self.address(of: direct.endpointURLString) else { return nil }
            self.address = address
            name = Self.cleaned(direct.name)
            return
        }
        guard let target = RemoteHostInstance.parseRemoteControlTarget(link) else { return nil }
        name = nil
        if target.instanceId.isEmpty {
            guard let address = Self.address(of: target.originalURLString ?? target.relayOrigin) else { return nil }
            self.address = address
        } else {
            guard target.instanceId.range(of: Self.instance, options: .regularExpression) != nil,
                  let origin = Self.address(of: target.relayOrigin) else { return nil }
            address = "\(origin)/r/\(target.instanceId)"
        }
    }

    /// Whether a link leads to a computer of the relay that is here already, so there is nothing to ask.
    public static func isForAKnownComputer(_ rawURI: String, among known: [RemoteHostInstance]) -> Bool {
        guard let target = RemoteHostInstance.parseRemoteControlTarget(rawURI), !target.instanceId.isEmpty,
              let origin = address(of: target.relayOrigin) else { return false }
        return known.contains {
            $0.channel == .cloudRelay && $0.instanceId == target.instanceId
                && address(of: $0.endpointURL.absoluteString) == origin
        }
    }

    /// Host and port of a web address. `nil` for anything that two readers could understand differently.
    static func address(of url: String) -> String? {
        let lower = url.lowercased()
        guard let scheme = ["https://", "http://"].first(where: lower.hasPrefix),
              !url.contains(where: { $0.isWhitespace || $0 == "\\" }) else { return nil }
        let authority = String(lower.dropFirst(scheme.count).prefix { !"/?#".contains($0) })
        guard authority.count <= longestAddress,
              authority.range(of: hostAndPort, options: .regularExpression) != nil else { return nil }
        return authority
    }

    /// Without what can't be seen or turns the words around it.
    private static func cleaned(_ name: String?) -> String? {
        let seen = (name ?? "").unicodeScalars.compactMap { scalar -> Character? in
            if scalar.properties.generalCategory == .format || scalar == "“" || scalar == "”" { return nil }
            return scalar.properties.generalCategory == .control ? " " : Character(scalar)
        }
        let words = String(seen).split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(longestName)
        return words.isEmpty ? nil : String(words)
    }

    /// A longer host would lose its end, and the end says whose it is.
    private static let longestAddress = 80
    private static let longestName = 40
    private static let hostAndPort = #"^(\[[0-9a-f:.]+\]|[a-z0-9._-]+)(:[0-9]{1,5})?$"#
    private static let instance = #"^[A-Za-z0-9._-]{1,128}$"#
}
