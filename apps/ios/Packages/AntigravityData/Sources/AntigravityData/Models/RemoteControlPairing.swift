import CoreGraphics
import Foundation

/// Where Antigravity on the computer shows its QR code, and the sentences that say so.
///
/// The names on the computer stay in English in Chinese too: people look for the word they see there.
/// Kept in step with the Kotlin copy (`shared/core-model` `RemoteControlPairingGuide`).
public enum RemoteControlPairingGuide {
    /// It has moved once. When it moves again, this is the only line to change.
    public static let path = "Settings → Environments"

    /// The same from the start, for a line that doesn't name the app before it.
    public static let fullPath = "Antigravity → \(path)"

    private static let remoteControl = "Remote Control"
    private static let deviceName = "Device name"

    /// One row of the scanner. `name` is the part of `text` to look for on the computer.
    public struct Step: Equatable, Sendable {
        public let text: String
        public let name: String

        /// For VoiceOver: an arrow is read as "right arrow".
        public var spoken: String { text.replacingOccurrences(of: " → ", with: ", ") }
    }

    public static func welcome(_ language: AppLanguage) -> String {
        language.t(
            "On your computer: \(fullPath). Scan the code there.",
            "在电脑上打开 \(fullPath)，扫描那里的二维码。"
        )
    }

    public static func stepsTitle(_ language: AppLanguage) -> String {
        language.t("On your computer, in Antigravity", "在电脑上的 Antigravity 里")
    }

    public static func steps(_ language: AppLanguage) -> [Step] {
        [
            Step(text: path, name: path.components(separatedBy: "→ ").last ?? path),
            Step(text: language.t("Turn on \(remoteControl)", "打开 \(remoteControl)"), name: remoteControl),
            Step(
                text: language.t("Scan the code next to \(deviceName)", "扫描 \(deviceName) 旁边的二维码"),
                name: deviceName
            ),
        ]
    }

    /// Second line of "Paste link instead".
    public static func linkHint(_ language: AppLanguage) -> String {
        language.t("From “copy link” next to the code", "点二维码旁边的 copy link 复制")
    }

    public static func endAccess(_ language: AppLanguage) -> String {
        language.t("Turn \(remoteControl) off there to end the access.", "在电脑上关闭 \(remoteControl) 即可停止访问。")
    }

    public static func allowCamera(_ language: AppLanguage) -> String {
        language.t("Allow the camera in Settings", "在系统设置里允许使用相机")
    }

    /// How high the camera's picture is. Large text takes its room from the picture first.
    public static func pictureHeight(textScale: CGFloat) -> CGFloat {
        let room = PocketIonSpec.Scanner.picture - PocketIonSpec.Scanner.pictureLeast
        return PocketIonSpec.Scanner.picture - room * min(max(textScale - 1, 0), 1)
    }
}

/// What the scanner has read so far. Nothing is thrown away without a word: a code of ours is kept until there
/// is a network, anything else says why it was not taken.
public struct PairingScan: Equatable, Sendable {
    public enum Notice: CaseIterable, Sendable {
        case foreignCode
        case noNetwork
        case pictureUnreadable
        case pictureWithoutCode

        public func text(_ language: AppLanguage) -> String {
            switch self {
            case .foreignCode: return language.t("This isn’t an Antigravity code", "这不是 Antigravity 的二维码")
            case .noNetwork: return language.t("No internet connection", "无网络连接")
            case .pictureUnreadable: return PocketIonWords.couldnt(language.t("read the picture", "读取图片"), language)
            case .pictureWithoutCode: return language.t("No QR code in the picture", "图片里没有二维码")
            }
        }
    }

    /// One of ours. While it is kept the camera stops looking.
    public let code: String?
    public let notice: Notice?

    public init(code: String? = nil, notice: Notice? = nil) {
        self.code = code
        self.notice = notice
    }

    /// The code to connect with now. nil: go on looking, or wait for the network.
    public var codeToPair: String? { notice == nil ? code : nil }

    /// From the camera, a picture or a pasted link.
    public func reading(_ raw: String, isNetworkReachable: Bool) -> PairingScan {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return self }
        guard Self.isAntigravityCode(trimmed) else { return PairingScan(notice: .foreignCode) }
        return PairingScan(code: trimmed, notice: isNetworkReachable ? nil : .noNetwork)
    }

    /// From a picture with one or more codes in it: ours first.
    public func reading(codes: [String], isNetworkReachable: Bool) -> PairingScan {
        let found = codes.filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
        guard let pick = found.first(where: Self.isAntigravityCode) ?? found.first else {
            return PairingScan(notice: .pictureWithoutCode)
        }
        return reading(pick, isNetworkReachable: isNetworkReachable)
    }

    /// Retry, with the code that was kept.
    public func retrying(isNetworkReachable: Bool) -> PairingScan {
        guard let code else { return self }
        return reading(code, isNetworkReachable: isNetworkReachable)
    }

    public static func isAntigravityCode(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return RemoteHostInstance.parseRemoteControlTarget(trimmed) != nil
            || RemoteHostInstance.isDirectLANPairingURI(trimmed)
    }
}
