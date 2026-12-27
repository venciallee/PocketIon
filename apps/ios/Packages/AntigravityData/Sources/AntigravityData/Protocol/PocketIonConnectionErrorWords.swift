import Foundation

/// Why there is no connection, for the screen. The note that connecting writes down is English, is compared by the app,
/// and carries codes and whole links.
///
/// Kotlin twin: `ConnectionErrorWords`.
public enum PocketIonConnectionErrorWords: Sendable {
    private static let foreignCode = #"^Invalid (endpoint( URL)?|Remote Control (QR )?link):"#
    private static let signInMissing = #"sign-in required|required to pair via cloud relay|missing google session"#
    private static let signInExpired = #"^google session unauthorized"#
    private static let refused = #"\b(401|403)\b|unauthorized|authentication rejected"#
    private static let offline = #"not registered|unregistered|tunnel|offline|no online|no reachable"#
    private static let relayIsDown = #"\b(502|503)\b"#
    private static let noAnswer =
        #"time[d-]?\s?out|\b504\b|not responding|connect|resolve|unreachable|network|socket|reset|refused|closed"#

    /// For a computer that is paired, and that is tried again by itself.
    public static func reason(
        _ note: String?,
        isDeviceNetworkReachable: Bool,
        requiresCloudSignIn: Bool,
        _ language: AppLanguage
    ) -> String {
        let said = note ?? ""
        if matches(foreignCode, said) { return PairingScan.Notice.foreignCode.text(language) }
        if said.contains("Cloud state sync failed") {
            return PocketIonWords.couldnt(language.t("refresh Cloud", "刷新云端"), language)
        }
        return ConnectionPowerPolicy.formatConciseOfflineReason(
            isDeviceNetworkReachable: isDeviceNetworkReachable,
            requiresCloudSignIn: requiresCloudSignIn,
            errorText: said,
            isChinese: language.isChinese
        )
    }

    /// For a first pairing that failed. Nothing tries it again, so it never speaks of a retry that is under way.
    public static func pairing(
        _ note: String?,
        computer: String?,
        isDeviceNetworkReachable: Bool,
        _ language: AppLanguage
    ) -> String {
        let said = note ?? ""
        if matches(foreignCode, said) { return PairingScan.Notice.foreignCode.text(language) }
        if matches(signInExpired, said) { return PocketIonWords.googleSignInExpired(language) }
        if isSignInMissing(note) { return PocketIonWords.signInToConnect(language) }
        let what = PocketIonComputerWords.fill(
            PocketIonWords.couldntConnectTo(PocketIonComputerWords.place, language),
            computer,
            language
        )
        let why = why(said, isDeviceNetworkReachable: isDeviceNetworkReachable, language)
        return why.map { "\(what) · \($0)" } ?? what
    }

    /// Nobody has signed in to Google on this phone yet, which is something else than a sign-in that ran out.
    public static func isSignInMissing(_ note: String?) -> Bool { matches(signInMissing, note ?? "") }

    private static func why(_ said: String, isDeviceNetworkReachable: Bool, _ language: AppLanguage) -> String? {
        if !isDeviceNetworkReachable { return PocketIonWords.noInternet(language) }
        if matches(refused, said) { return PocketIonWords.pairingRefused(language) }
        if matches(offline, said) { return PocketIonWords.pairingOffline(language) }
        if matches(relayIsDown, said) { return PocketIonWords.relayUnavailable(language) }
        return matches(noAnswer, said) ? PocketIonWords.pairingNoAnswer(language) : nil
    }

    private static func matches(_ pattern: String, _ text: String) -> Bool {
        text.range(of: pattern, options: [.regularExpression, .caseInsensitive]) != nil
    }
}
