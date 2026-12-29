import Foundation
import Testing
@testable import AntigravityData

/// A computer that turns the iPhone away is neither offline nor empty.
@MainActor
@Suite("A refused sign-in on the Watch")
struct WatchSignInTests {
    private func refusedFixture() async -> WatchSyncFixture {
        let fixture = await WatchSyncFixture(steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true)
        let store = fixture.store
        var mac = store.activeHost
        mac.channel = .directHost
        mac.isOnline = false
        store.hosts = [mac]
        store.activeHost = mac
        store.isLiveBackendConnected = false
        store.signInRefusedHostId = mac.instanceId
        return fixture
    }

    @Test("It is a state of its own, between the network and the computer")
    func link() {
        func resolve(phone: Bool = true, network: Bool = true, host: Bool = false) -> WatchLinkState {
            .resolve(isPhoneReachable: phone, phoneOnline: network, hostOnline: host, hostName: "MacBook Pro", needsSignIn: true)
        }
        #expect(resolve() == .signInNeeded)
        #expect(resolve(phone: false) == .phoneUnreachable)
        #expect(resolve(network: false) == .phoneNoNetwork)
        #expect(resolve(host: true) == .ok)
        #expect(resolve().isBlockedForApproval && !resolve().isPhoneLevelBreak)
        #expect(resolve().blockedWords(.english) == "Sign in on iPhone")
        #expect(resolve().queuedReason(.english) == "Sign in needed")
    }

    @Test("dockWords names what is missing for all five link states, in both languages")
    func dockWordsAllStates() {
        #expect(WatchLinkState.ok.dockWords(.english) == nil)
        #expect(WatchLinkState.ok.dockWords(.zhHans) == nil)
        #expect(WatchLinkState.phoneUnreachable.dockWords(.english) == "No iPhone")
        #expect(WatchLinkState.phoneUnreachable.dockWords(.zhHans) == "无 iPhone")
        #expect(WatchLinkState.phoneNoNetwork.dockWords(.english) == "No Network")
        #expect(WatchLinkState.phoneNoNetwork.dockWords(.zhHans) == "无网络")
        #expect(WatchLinkState.hostOffline(hostName: "MacBook Pro").dockWords(.english) == "MacBook Pro offline")
        #expect(WatchLinkState.hostOffline(hostName: "MacBook Pro").dockWords(.zhHans) == "MacBook Pro 离线")
        #expect(WatchLinkState.signInNeeded.dockWords(.english) == "Sign in on iPhone")
        #expect(WatchLinkState.signInNeeded.dockWords(.zhHans) == "在 iPhone 上登录")
    }

    @Test("The iPhone tells which computer it is, and refuses an approval with that reason")
    func snapshot() async throws {
        let fixture = await refusedFixture()
        let snapshot = WatchCompanionProjector.project(from: fixture.store)
        let mac = try #require(snapshot.concreteDevices.first { $0.name == "MacBook Pro" })
        #expect(mac.needsSignIn == true && !mac.isOnline)
        #expect(snapshot.needsSignIn)

        let command = WatchRemoteCommand(kind: .denyCommand, cascadeId: fixture.cascadeId, stepIndex: 3, approvalRequestId: fixture.requestId())
        #expect(WatchApprovalCommandValidator.validate(command, in: fixture.store).refusal == .signIn)

        fixture.store.signInRefusedHostId = nil
        #expect(!WatchCompanionProjector.project(from: fixture.store).needsSignIn)
        #expect(WatchApprovalCommandValidator.validate(command, in: fixture.store).refusal == .offline(name: "MacBook Pro"))
    }

    @Test("Another computer is not blamed for it")
    func otherComputer() async {
        let store = await refusedFixture().store
        #expect(store.isSignInRefused(by: .localHost(id: "mac-1", name: "MacBook Pro")))
        #expect(!store.isSignInRefused(by: .localHost(id: "mac-2", name: "Mac mini")))
    }

    @Test("The news goes out at once, and an older iPhone says nothing about it")
    func wire() throws {
        let known = WatchVerificationFixtures.sample(["add"], on: "macbook-pro", now: Date())
        var refused = known
        let index = try #require(refused.devices.firstIndex { $0.id == refused.activeDeviceId })
        refused.devices[index].needsSignIn = true
        #expect(!refused.contentEquals(known))
        #expect(!refused.backgroundContextEquals(known))
        #expect(refused.needsSignIn && !known.needsSignIn)

        let older = try JSONEncoder().encode(known.devices[index])
        #expect(!String(decoding: older, as: UTF8.self).contains("needsSignIn"))
        #expect(try JSONDecoder().decode(WatchDeviceSnapshot.self, from: older).needsSignIn == nil)
    }

    @Test("An iPhone app that has just been started has nothing to say yet")
    func readiness() async {
        let store = await refusedFixture().store
        store.isLaunchDataReady = false
        store.isInitialSessionCheckComplete = false
        #expect(!store.isReadyForWatch)
        store.isLaunchDataReady = true
        #expect(!store.isReadyForWatch)
        store.isInitialSessionCheckComplete = true
        store.isConnectingToBackend = true
        #expect(!store.isReadyForWatch)
        store.isConnectingToBackend = false
        #expect(store.isReadyForWatch)
    }
}
