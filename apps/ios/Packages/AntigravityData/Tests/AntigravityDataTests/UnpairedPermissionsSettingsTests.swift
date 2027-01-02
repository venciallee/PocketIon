import Foundation
import XCTest
@testable import AntigravityData

final class UnpairedPermissionsSettingsTests: XCTestCase {

    @MainActor
    func testUpdateGlobalPermissionPresetRejectsUnpairedLiveWritesAndAllowsDemoAndVerificationModes() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-unpaired-perms-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let prefs = InMemoryPreferencesStore()
        let liveStore = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            preferencesStore: prefs
        )
        liveStore.appearancePreferences.language = .english

        // 1. Unpaired live mode rejects both local and remote global writes without mutating state
        XCTAssertFalse(liveStore.isVerificationMode)
        XCTAssertFalse(liveStore.isInteractiveDemoMode)
        XCTAssertFalse(liveStore.hasPairedBackend)
        XCTAssertFalse(liveStore.isLiveBackendConnected)

        let localRejected = await liveStore.updateGlobalPermissionPreset(.turbo, isRemote: false)
        XCTAssertFalse(localRejected)
        XCTAssertEqual(liveStore.localPermissionPreset, .requestReview)
        XCTAssertEqual(liveStore.activePermissionPreset, .requestReview)
        XCTAssertEqual(liveStore.appearancePreferences.globalPermissionPreset, .requestReview)
        XCTAssertEqual(
            liveStore.permissionSyncError,
            PocketIonWords.permissionsNeedPairing(.english)
        )
        XCTAssertEqual(
            liveStore.compatibilityNoticeText,
            PocketIonWords.permissionsNeedPairing(.english)
        )
        XCTAssertNil(prefs.string(forKey: AntigravitySessionStore.localPermissionDefaultsKey))

        let remoteRejected = await liveStore.updateGlobalPermissionPreset(.requestReview, isRemote: true)
        XCTAssertFalse(remoteRejected)
        XCTAssertEqual(liveStore.remotePermissionPreset, .turbo)
        XCTAssertEqual(
            liveStore.permissionSyncError,
            PocketIonWords.permissionsNeedPairing(.english)
        )
        XCTAssertNil(prefs.string(forKey: AntigravitySessionStore.remotePermissionDefaultsKey))

        // 2. Offline interactive demo mode stays interactive for both local and remote presets
        liveStore.enterInteractiveDemoMode()
        XCTAssertTrue(liveStore.isInteractiveDemoMode)
        let demoLocalOk = await liveStore.updateGlobalPermissionPreset(.auto, isRemote: false)
        XCTAssertTrue(demoLocalOk)
        XCTAssertEqual(liveStore.localPermissionPreset, .auto)
        XCTAssertNil(liveStore.permissionSyncError)

        let demoRemoteOk = await liveStore.updateGlobalPermissionPreset(.requestReview, isRemote: true)
        XCTAssertTrue(demoRemoteOk)
        XCTAssertEqual(liveStore.remotePermissionPreset, .requestReview)
        XCTAssertNil(liveStore.permissionSyncError)

        // Also ensure interactive demo mode remains allowed even if isVerificationMode is false
        liveStore.isVerificationMode = false
        liveStore.hasPairedBackend = false
        liveStore.isLiveBackendConnected = false
        let demoOnlyOk = await liveStore.updateGlobalPermissionPreset(.turbo, isRemote: false)
        XCTAssertTrue(demoOnlyOk)
        XCTAssertEqual(liveStore.localPermissionPreset, .turbo)

        // 3. Verification mode remains interactive
        let verificationStore = AntigravitySessionStore.makeESDDVerificationStore()
        XCTAssertTrue(verificationStore.isVerificationMode)
        let verifyLocalOk = await verificationStore.updateGlobalPermissionPreset(.turbo, isRemote: false)
        XCTAssertTrue(verifyLocalOk)
        XCTAssertEqual(verificationStore.localPermissionPreset, .turbo)
        XCTAssertNil(verificationStore.permissionSyncError)
    }

    @MainActor
    func testSignOutClearsInMemoryAndPersistedPermissionPresetsWithoutLeakingAcrossColdStart() async {
        let tempDir = FileManager.default.temporaryDirectory
            .appendingPathComponent("pocketion-signout-perms-\(UUID().uuidString)", isDirectory: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let prefs = InMemoryPreferencesStore()
        let projection = LocalProjectionStore(storageDirectory: tempDir)
        let store = AntigravitySessionStore.makeLiveStore(
            projectionStore: projection,
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            preferencesStore: prefs
        )
        store.setAppLanguage(.zhHans)
        store.hasPairedBackend = true
        store.isLiveBackendConnected = true
        store.applySyncedPermissionSnapshot(
            SyncedPermissionSettingsSnapshot(
                localPreset: .auto,
                remotePreset: .requestReview,
                localSyncedFromHost: true,
                remoteSyncedFromHost: true,
                hostName: "MacBook Pro"
            )
        )
        // Ensure appearance_prefs.json on disk captures the synced preset before sign-out
        await projection.saveAppearancePreferences(store.appearancePreferences)

        XCTAssertEqual(store.localPermissionPreset, .auto)
        XCTAssertEqual(store.remotePermissionPreset, .requestReview)
        XCTAssertEqual(store.activePermissionPreset, .auto)
        XCTAssertEqual(store.appearancePreferences.globalPermissionPreset, .auto)
        XCTAssertEqual(
            prefs.string(forKey: AntigravitySessionStore.localPermissionDefaultsKey),
            AgentPermissionPreset.auto.rawValue
        )
        XCTAssertEqual(
            prefs.string(forKey: AntigravitySessionStore.remotePermissionDefaultsKey),
            AgentPermissionPreset.requestReview.rawValue
        )

        // Sign out / disconnect clears cached in-memory and persisted permission presets while preserving language
        await store.disconnectBackendAndClearKeychain()

        XCTAssertFalse(store.hasPairedBackend)
        XCTAssertFalse(store.isLiveBackendConnected)
        XCTAssertEqual(store.localPermissionPreset, .requestReview)
        XCTAssertEqual(store.remotePermissionPreset, .turbo)
        XCTAssertEqual(store.activePermissionPreset, .requestReview)
        XCTAssertEqual(store.appearancePreferences.globalPermissionPreset, .requestReview)
        XCTAssertEqual(
            store.appearancePreferences.terminalSandboxEnabled,
            AgentPermissionPreset.requestReview.usesTerminalSandbox
        )
        XCTAssertEqual(store.appearancePreferences.language, .zhHans)
        XCTAssertFalse(store.localPermissionSyncedFromHost)
        XCTAssertFalse(store.remotePermissionSyncedFromHost)
        XCTAssertNil(store.syncedPermissionHostName)
        XCTAssertNil(store.permissionSyncError)
        XCTAssertNil(prefs.string(forKey: AntigravitySessionStore.localPermissionDefaultsKey))
        XCTAssertNil(prefs.string(forKey: AntigravitySessionStore.remotePermissionDefaultsKey))

        // Cold-start after sign-out must NOT resurrect prior account's permission presets from UserDefaults or appearance_prefs.json
        let coldStore = AntigravitySessionStore.makeLiveStore(
            projectionStore: LocalProjectionStore(storageDirectory: tempDir),
            secretStore: InMemorySecretStore(),
            networkMonitor: NoopNetworkReachabilityMonitor(),
            powerStateProvider: StaticPowerStateProvider(isLowPowerModeEnabled: false),
            preferencesStore: prefs
        )
        await coldStore.loadPersistedV233Preferences()

        XCTAssertEqual(coldStore.localPermissionPreset, .requestReview)
        XCTAssertEqual(coldStore.remotePermissionPreset, .turbo)
        XCTAssertEqual(coldStore.activePermissionPreset, .requestReview)
        XCTAssertEqual(coldStore.appearancePreferences.globalPermissionPreset, .requestReview)
        XCTAssertEqual(coldStore.appearancePreferences.language, .zhHans)
    }
}
