import Foundation

/// Forward-compatible `String`-backed `Codable` enumeration protocol.
///
/// Any domain or wire enumeration conforming to `ResilientStringEnum` automatically decodes
/// unrecognized future raw values (from newer Antigravity Desktop / Cloud Relay payloads or
/// newer persisted snapshots) to `unknownFallback` instead of throwing `DecodingError.dataCorrupted`.
///
/// Enforced mechanically by `verification/verify_compat_guardrails.py` across all `String, Codable`
/// enumerations in `Packages/AntigravityData/Sources/AntigravityData/Models/`.
public protocol ResilientStringEnum: RawRepresentable, Codable, Sendable where RawValue == String {
    static var unknownFallback: Self { get }
}

private func normalizeResilientEnumToken(_ raw: String) -> String {
    var result = String()
    result.reserveCapacity(raw.count)
    for scalar in raw.unicodeScalars where CharacterSet.alphanumerics.contains(scalar) {
        result.append(Character(scalar).lowercased())
    }
    return result
}

public extension ResilientStringEnum {
    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        guard let raw = try? container.decode(String.self) else {
            self = Self.unknownFallback
            return
        }
        self = Self(rawValue: raw) ?? Self.unknownFallback
    }
}

public extension ResilientStringEnum where Self: CaseIterable {
    /// Parity with KMP `decodeResilientEnumOrDefault`:
    /// 1. Exact `rawValue` match
    /// 2. Trimmed case-insensitive match against `rawValue`
    /// 3. Alphanumeric-normalized match bridging `camelCase`, `UPPER_SNAKE_CASE`, `snake_case`, and `kebab-case`
    /// Falls back safely to `unknownFallback` on unrecognized or non-string tokens.
    init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        guard let raw = try? container.decode(String.self) else {
            self = Self.unknownFallback
            return
        }
        if let exact = Self(rawValue: raw) {
            self = exact
            return
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            self = Self.unknownFallback
            return
        }
        if let caseInsensitive = Self.allCases.first(where: { $0.rawValue.caseInsensitiveCompare(trimmed) == .orderedSame }) {
            self = caseInsensitive
            return
        }
        let normalized = normalizeResilientEnumToken(trimmed)
        if !normalized.isEmpty,
           let matched = Self.allCases.first(where: { normalizeResilientEnumToken($0.rawValue) == normalized }) {
            self = matched
            return
        }
        self = Self.unknownFallback
    }
}
