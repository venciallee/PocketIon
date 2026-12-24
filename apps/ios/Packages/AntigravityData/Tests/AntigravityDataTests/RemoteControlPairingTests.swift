import Foundation
import Testing
@testable import AntigravityData

/// Twin of `shared/core-model` `RemoteControlPairingTest`.
struct RemoteControlPairingTests {
    private let ours = "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555"
    private let lan = "pocketion://pair?url=https%3A%2F%2F192.0.2.10%3A42100&csrf=abc"
    private let foreign = "https://example.com/menu"

    @Test("Every sentence with the path in it takes it from the one constant")
    func everySentenceTakesThePathFromOneConstant() {
        #expect(RemoteControlPairingGuide.path == "Settings → Environments")
        #expect(RemoteControlPairingGuide.fullPath == "Antigravity → Settings → Environments")
        for language in [AppLanguage.english, .zhHans] {
            #expect(RemoteControlPairingGuide.welcome(language).contains(RemoteControlPairingGuide.fullPath))
            #expect(RemoteControlPairingGuide.steps(language)[0].text == RemoteControlPairingGuide.path)
        }
    }

    @Test("English")
    func english() {
        #expect(
            RemoteControlPairingGuide.welcome(.english)
                == "On your computer: Antigravity → Settings → Environments. Scan the code there."
        )
        #expect(RemoteControlPairingGuide.stepsTitle(.english) == "On your computer, in Antigravity")
        #expect(RemoteControlPairingGuide.steps(.english) == [
            .init(text: "Settings → Environments", name: "Environments"),
            .init(text: "Turn on Remote Control", name: "Remote Control"),
            .init(text: "Scan the code next to Device name", name: "Device name"),
        ])
        #expect(RemoteControlPairingGuide.linkHint(.english) == "From “copy link” next to the code")
        #expect(RemoteControlPairingGuide.endAccess(.english) == "Turn Remote Control off there to end the access.")
        #expect(RemoteControlPairingGuide.allowCamera(.english) == "Allow the camera in Settings")
    }

    @Test("Chinese keeps the names that are on the computer in English")
    func chinese() {
        #expect(
            RemoteControlPairingGuide.welcome(.zhHans)
                == "在电脑上打开 Antigravity → Settings → Environments，扫描那里的二维码。"
        )
        #expect(RemoteControlPairingGuide.stepsTitle(.zhHans) == "在电脑上的 Antigravity 里")
        #expect(RemoteControlPairingGuide.steps(.zhHans) == [
            .init(text: "Settings → Environments", name: "Environments"),
            .init(text: "打开 Remote Control", name: "Remote Control"),
            .init(text: "扫描 Device name 旁边的二维码", name: "Device name"),
        ])
        #expect(RemoteControlPairingGuide.linkHint(.zhHans) == "点二维码旁边的 copy link 复制")
        #expect(RemoteControlPairingGuide.endAccess(.zhHans) == "在电脑上关闭 Remote Control 即可停止访问。")
        #expect(RemoteControlPairingGuide.allowCamera(.zhHans) == "在系统设置里允许使用相机")
    }

    @Test("The name to look for is in its row, and no arrow is read aloud", arguments: [AppLanguage.english, .zhHans])
    func theNameIsInItsRow(language: AppLanguage) {
        for step in RemoteControlPairingGuide.steps(language) {
            #expect(step.text.contains(step.name))
            #expect(!step.spoken.contains("→"))
        }
    }

    @Test("Our code with a network connects")
    func ourCodeConnects() {
        for code in [ours, lan] {
            let scan = PairingScan().reading("  \(code)\n", isNetworkReachable: true)
            #expect(scan.codeToPair == code)
            #expect(scan.notice == nil)
        }
    }

    @Test("A code of another app says so, and the scanner goes on looking")
    func aForeignCodeSaysSo() {
        let scan = PairingScan().reading(foreign, isNetworkReachable: true)
        #expect(scan == PairingScan(notice: .foreignCode))
        #expect(scan.codeToPair == nil)
        #expect(PairingScan.Notice.foreignCode.text(.english) == "This isn’t an Antigravity code")
        #expect(PairingScan.Notice.foreignCode.text(.zhHans) == "这不是 Antigravity 的二维码")
        #expect(scan.reading(ours, isNetworkReachable: true).codeToPair == ours)
    }

    @Test("Without a network the code is kept, and Retry takes it from there")
    func withoutANetworkTheCodeIsKept() {
        let kept = PairingScan().reading(ours, isNetworkReachable: false)
        #expect(kept == PairingScan(code: ours, notice: .noNetwork))
        #expect(kept.codeToPair == nil)
        #expect(PairingScan.Notice.noNetwork.text(.english) == "No internet connection")
        #expect(PairingScan.Notice.noNetwork.text(.zhHans) == "无网络连接")
        #expect(kept.retrying(isNetworkReachable: false) == kept)
        #expect(kept.retrying(isNetworkReachable: true).codeToPair == ours)
    }

    @Test("A picture: ours first, or why there is none")
    func aPicture() {
        #expect(PairingScan().reading(codes: [foreign, ours], isNetworkReachable: true).codeToPair == ours)
        #expect(PairingScan().reading(codes: [foreign], isNetworkReachable: true).notice == .foreignCode)
        #expect(PairingScan().reading(codes: [" "], isNetworkReachable: true).notice == .pictureWithoutCode)
        #expect(PairingScan.Notice.pictureUnreadable.text(.english) == "Couldn’t read the picture")
        #expect(PairingScan.Notice.pictureUnreadable.text(.zhHans) == "无法读取图片")
    }

    @Test("Nothing typed changes nothing")
    func nothingTyped() {
        let scan = PairingScan(code: ours, notice: .noNetwork)
        #expect(scan.reading(" \n", isNetworkReachable: true) == scan)
        #expect(!PairingScan.isAntigravityCode("  "))
        #expect(PairingScan().retrying(isNetworkReachable: true) == PairingScan())
    }

    @Test("The picture gives way to large text, down to 200")
    func thePictureGivesWay() {
        #expect(RemoteControlPairingGuide.pictureHeight(textScale: 0.8) == 300)
        #expect(RemoteControlPairingGuide.pictureHeight(textScale: 1) == 300)
        #expect(RemoteControlPairingGuide.pictureHeight(textScale: 1.5) == 250)
        #expect(RemoteControlPairingGuide.pictureHeight(textScale: 2) == 200)
        #expect(RemoteControlPairingGuide.pictureHeight(textScale: 3.1) == 200)
    }

    @Test("Before the first computer the scanner can ask whether there is a network")
    @MainActor
    func theScannerCanAskForTheNetworkBeforePairing() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("pairing-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: directory) }
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: directory),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoNetworkMonitor(),
            powerStateProvider: StaticPowerStateProvider(),
            preferencesStore: InMemoryPreferencesStore()
        )
        #expect(!store.hasPairedBackend)
        #expect(store.isDeviceNetworkReachable)

        store.startNetworkPathMonitoringIfNeeded()
        for _ in 0..<100 where store.isDeviceNetworkReachable {
            try await Task.sleep(for: .milliseconds(10))
        }

        #expect(!store.isDeviceNetworkReachable)
        let scan = PairingScan().reading(ours, isNetworkReachable: store.isDeviceNetworkReachable)
        #expect(scan == PairingScan(code: ours, notice: .noNetwork))
    }
}

private struct NoNetworkMonitor: NetworkReachabilityMonitoring {
    func start(onChange: @escaping @Sendable (NetworkReachabilityStatus) -> Void) { onChange(.unsatisfied) }
    func stop() {}
}
