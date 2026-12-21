import Foundation
import Security
import Observation
import AntigravityData
#if canImport(UIKit)
import UIKit
#endif

/// Manages GitHub Device Flow sign-in and public issue creation for `/feedback` (`v2-ds-feedback`).
///
/// Security & privacy invariants:
/// - No client secret is ever shipped in the app binary (GitHub App Device Flow uses `client_id` only).
/// - User OAuth token is stored in the iOS Keychain (`kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly`).
/// - Disconnect immediately deletes both Keychain token and cached `@handle`.
@MainActor
@Observable
public final class GitHubFeedbackService {
    public static let shared = GitHubFeedbackService()

    private static let keychainService = "com.thousandtimes.pocketion.github-feedback"
    private static let keychainTokenAccount = "oauth_access_token"
    private static let handleDefaultsKey = "pocketion.feedback.github_handle.v1"

    public private(set) var connectedHandle: String? = nil

    public var isConnected: Bool {
        !(connectedHandle?.isEmpty ?? true) && readAccessToken() != nil
    }

    /// Reads the configured GitHub App Client ID from `Info.plist` (`POCKETION_GITHUB_FEEDBACK_CLIENT_ID`).
    public var configuredClientId: String {
        let raw = (Bundle.main.infoDictionary?["POCKETION_GITHUB_FEEDBACK_CLIENT_ID"] as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if raw.isEmpty || raw.hasPrefix("$(") {
            return ""
        }
        return raw
    }

    /// True when this build has a GitHub App Client ID configured for in-app Device Flow posting.
    public var isDeviceFlowConfigured: Bool {
        !configuredClientId.isEmpty
    }

    public static func currentEnvironmentSnapshot(for store: AntigravitySessionStore) -> FeedbackEnvironmentSnapshot {
        #if canImport(UIKit)
        let deviceName = UIDevice.current.model
        let osVer = "iOS \(UIDevice.current.systemVersion)"
        #else
        let deviceName = "iPhone"
        let osVer = "iOS"
        #endif
        let appVersion = (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0.0.1"
        let appBuild = (Bundle.main.infoDictionary?["CFBundleVersion"] as? String) ?? "1"
        let connLabel: String = {
            if !store.hasPairedBackend { return "Offline" }
            switch store.activeHost.channel {
            case .cloudRelay: return "Cloud relay"
            case .directHost: return "LAN"
            }
        }()
        let relTime: String? = store.lastRecordedErrorTimestamp.map { ts in
            let sec = max(0, Int(Date().timeIntervalSince(ts)))
            if sec < 60 { return "\(sec)s ago" }
            if sec < 3600 { return "\(sec / 60)m ago" }
            return "\(sec / 3600)h ago"
        }
        return FeedbackEnvironmentSnapshot(
            deviceModel: deviceName,
            osVersion: osVer,
            appVersion: appVersion,
            appBuild: appBuild,
            desktopVersion: store.activeHost.version,
            connectionLabel: connLabel,
            lastErrorCode: store.lastRecordedErrorCode,
            lastErrorRelativeTime: relTime
        )
    }

    private init() {
        refreshConnectionState()
    }

    public func refreshConnectionState() {
        let savedHandle = UserDefaults.standard.string(forKey: Self.handleDefaultsKey)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if let savedHandle, !savedHandle.isEmpty, readAccessToken() != nil {
            connectedHandle = savedHandle
        } else {
            connectedHandle = nil
        }
    }

    public func disconnect() {
        deleteAccessToken()
        UserDefaults.standard.removeObject(forKey: Self.handleDefaultsKey)
        connectedHandle = nil
    }

    /// Starts GitHub Device Flow (`POST https://github.com/login/device/code`).
    public func startDeviceFlow() async throws -> FeedbackDeviceFlowCode {
        let clientId = configuredClientId
        guard !clientId.isEmpty else {
            throw FeedbackGitHubError.clientNotConfigured
        }

        var request = URLRequest(url: URL(string: "https://github.com/login/device/code")!)
        request.httpMethod = "POST"
        request.timeoutInterval = 20
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.httpBody = "client_id=\(percentEncode(clientId))".data(using: .utf8)

        let (data, response) = try await performRequest(request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
            let status = (response as? HTTPURLResponse)?.statusCode
            throw FeedbackGitHubError.offlineOrServer(statusCode: status)
        }
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let deviceCode = json["device_code"] as? String,
              let userCode = json["user_code"] as? String,
              let verificationUri = json["verification_uri"] as? String else {
            throw FeedbackGitHubError.unknown("Unexpected response from GitHub device login.")
        }
        let expiresIn = (json["expires_in"] as? Int) ?? 900
        let interval = max(5, (json["interval"] as? Int) ?? 5)
        return FeedbackDeviceFlowCode(
            deviceCode: deviceCode,
            userCode: userCode,
            verificationUri: verificationUri,
            expiresInSeconds: expiresIn,
            intervalSeconds: interval
        )
    }

    /// Polls `POST https://github.com/login/oauth/access_token` until approved, canceled, or expired.
    public func pollForAuthorization(deviceFlow: FeedbackDeviceFlowCode) async throws -> String {
        let clientId = configuredClientId
        guard !clientId.isEmpty else {
            throw FeedbackGitHubError.clientNotConfigured
        }

        var pollInterval = max(5, deviceFlow.intervalSeconds)
        let deadline = Date().addingTimeInterval(TimeInterval(max(30, deviceFlow.expiresInSeconds)))

        while Date() < deadline {
            try Task.checkCancellation()
            try await Task.sleep(for: .seconds(pollInterval))
            try Task.checkCancellation()

            var request = URLRequest(url: URL(string: "https://github.com/login/oauth/access_token")!)
            request.httpMethod = "POST"
            request.timeoutInterval = 20
            request.setValue("application/json", forHTTPHeaderField: "Accept")
            request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            request.httpBody = "client_id=\(percentEncode(clientId))&device_code=\(percentEncode(deviceFlow.deviceCode))&grant_type=urn:ietf:params:oauth:grant-type:device_code"
                .data(using: .utf8)

            let (data, response) = try await performRequest(request)
            guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode) else {
                let status = (response as? HTTPURLResponse)?.statusCode
                throw FeedbackGitHubError.offlineOrServer(statusCode: status)
            }
            guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else {
                continue
            }
            if let token = json["access_token"] as? String, !token.isEmpty {
                saveAccessToken(token)
                let handle = (try? await fetchAuthenticatedHandle(token: token)) ?? "github-user"
                UserDefaults.standard.set(handle, forKey: Self.handleDefaultsKey)
                connectedHandle = handle
                return handle
            }
            if let errorCode = json["error"] as? String {
                switch errorCode {
                case "authorization_pending":
                    continue
                case "slow_down":
                    pollInterval += 5
                    continue
                case "expired_token":
                    throw FeedbackGitHubError.deviceCodeExpired
                case "access_denied":
                    throw FeedbackGitHubError.accessDenied
                default:
                    throw FeedbackGitHubError.unknown(errorCode)
                }
            }
        }
        throw FeedbackGitHubError.deviceCodeExpired
    }

    /// Posts a public issue to `venciallee/PocketIon` (`title` + `body` only; no labels).
    public func postIssue(
        draft: FeedbackDraft,
        environment: FeedbackEnvironmentSnapshot
    ) async throws -> FeedbackPostedIssue {
        guard let token = readAccessToken(), !token.isEmpty else {
            throw FeedbackGitHubError.unauthorized
        }

        let title = FeedbackMarkdownBuilder.issueTitle(for: draft)
        let body = FeedbackMarkdownBuilder.issueBody(for: draft, environment: environment)

        let url = URL(string: "https://api.github.com/repos/\(PocketIonAppMetadata.githubOwner)/\(PocketIonAppMetadata.githubRepo)/issues")!
        var request = URLRequest(url: url)
        request.httpMethod = "POST"
        request.timeoutInterval = 25
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("PocketIon-iOS", forHTTPHeaderField: "User-Agent")

        let payload: [String: String] = ["title": title, "body": body]
        request.httpBody = try JSONSerialization.data(withJSONObject: payload)

        let (data, response) = try await performRequest(request)
        guard let http = response as? HTTPURLResponse else {
            throw FeedbackGitHubError.offlineOrServer(statusCode: nil)
        }
        if http.statusCode == 401 {
            disconnect()
            throw FeedbackGitHubError.unauthorized
        }
        guard (200...299).contains(http.statusCode) else {
            let retryAfter = http.value(forHTTPHeaderField: "Retry-After").flatMap(Int.init)
            throw FeedbackMarkdownBuilder.mapHTTPStatus(http.statusCode, retryAfterSeconds: retryAfter)
        }
        guard let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let number = json["number"] as? Int,
              let htmlURL = json["html_url"] as? String else {
            throw FeedbackGitHubError.unknown("Issue created, but response payload was unreadable.")
        }
        let postedTitle = (json["title"] as? String) ?? title
        return FeedbackPostedIssue(number: number, htmlURL: htmlURL, title: postedTitle)
    }

    private func fetchAuthenticatedHandle(token: String) async throws -> String {
        var request = URLRequest(url: URL(string: "https://api.github.com/user")!)
        request.httpMethod = "GET"
        request.timeoutInterval = 15
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        request.setValue("PocketIon-iOS", forHTTPHeaderField: "User-Agent")
        let (data, response) = try await performRequest(request)
        guard let http = response as? HTTPURLResponse, (200...299).contains(http.statusCode),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let login = json["login"] as? String, !login.isEmpty else {
            throw FeedbackGitHubError.unauthorized
        }
        return login
    }

    private func performRequest(_ request: URLRequest) async throws -> (Data, URLResponse) {
        do {
            return try await URLSession.shared.data(for: request)
        } catch let urlError as URLError {
            if urlError.code == .timedOut {
                throw FeedbackGitHubError.timedOut
            }
            throw FeedbackGitHubError.offlineOrServer(statusCode: nil)
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            throw FeedbackGitHubError.offlineOrServer(statusCode: nil)
        }
    }

    private func percentEncode(_ raw: String) -> String {
        raw.addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? raw
    }

    // MARK: - Keychain Storage

    private func saveAccessToken(_ token: String) {
        guard let data = token.data(using: .utf8) else { return }
        deleteAccessToken()
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: Self.keychainService,
            kSecAttrAccount: Self.keychainTokenAccount,
            kSecValueData: data,
            kSecAttrAccessible: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        ]
        SecItemAdd(query as CFDictionary, nil)
    }

    private func readAccessToken() -> String? {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: Self.keychainService,
            kSecAttrAccount: Self.keychainTokenAccount,
            kSecReturnData: true,
            kSecMatchLimit: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        guard status == errSecSuccess, let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    private func deleteAccessToken() {
        let query: [CFString: Any] = [
            kSecClass: kSecClassGenericPassword,
            kSecAttrService: Self.keychainService,
            kSecAttrAccount: Self.keychainTokenAccount
        ]
        SecItemDelete(query as CFDictionary)
    }
}
