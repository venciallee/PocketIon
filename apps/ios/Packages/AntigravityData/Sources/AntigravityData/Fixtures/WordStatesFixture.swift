import Foundation

/// States whose texts name a computer or say what went wrong. Everything in them is made up.
public enum WordStateScene: String, CaseIterable, Sendable {
    case pluginsOffline = "plugins-offline"
    case pluginsNotPaired = "plugins-not-paired"
    case pluginsCloud = "plugins-cloud"
    case pluginsSignIn = "plugins-sign-in"
    case pluginsNoInternet = "plugins-no-internet"
    case pluginsFailed = "plugins-failed"
    case pluginsUnsupported = "plugins-unsupported"
    case pluginsEmpty = "plugins-empty"
    case pluginsSearch = "plugins-search"
    case pluginsWaiting = "plugins-waiting"
    case automationsNotPaired = "automations-not-paired"
    case automationsWaiting = "automations-waiting"
    case automationsOffline = "automations-offline"
    case automationsFailed = "automations-failed"
    case automationRun = "automation-run"
    case changesOld = "changes-old"
    case changesNone = "changes-none"
    case planEmpty = "plan-empty"
    case planWithoutText = "plan-without-text"
    case artifactUnknown = "artifact-unknown"
    case artifactNotebook = "artifact-notebook"
    case pictureFailed = "picture-failed"
    case versions
    case versionGuide = "version-guide"
    case permissionsComputer = "permissions-computer"
    case permissionsConversation = "permissions-conversation"
    case permissionsCloud = "permissions-cloud"
    case automationCard = "automation-card"
    case sideQuestion = "side-question"
    case projectOffline = "project-offline"
    case projectComputer = "project-computer"
    case approvals
    case chatNotLoaded = "chat-not-loaded"
    case pairingFailed = "pairing-failed"
    case pairingWithoutSignIn = "pairing-without-sign-in"

    public static let artifactPath = "/Users/dev/code/ledger-svc/notes.bin"

    /// Two requests that can also be answered for the whole conversation. The computer refused the answer to the second.
    public static let approvalSteps = [7, 8].map { index in
        CascadeStep(
            cascadeId: "approvals",
            stepIndex: index,
            type: .listDirectory,
            status: .waiting,
            requestedInteraction: RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(
                    absolutePathUri: "file:///Users/dev/code/shared-config",
                    isDirectory: true
                )
            )
        )
    }
}

extension AntigravitySessionStore {
    /// `computer` is empty for a computer whose name isn't known. The scene has its own preferences, so it is told
    /// the language: without one it is in English.
    public static func makeWordStatesStore(
        _ scene: WordStateScene,
        computer: String,
        language: AppLanguage? = nil
    ) -> AntigravitySessionStore {
        let store = makeESDDVerificationStore()
        if let language { store.appearancePreferences.language = language }
        store.rpcClient = nil
        store.activeHost.hostname = computer
        store.hosts = [store.activeHost]
        store.selectedHostScope = .localHost(id: store.activeHost.instanceId, name: computer)
        if scene.rawValue.hasPrefix("plugins-") {
            store.showPluginState(scene, computer: computer)
        } else {
            store.showOtherState(scene, computer: computer)
        }
        return store
    }

    private func showPluginState(_ scene: WordStateScene, computer: String) {
        let language = appearancePreferences.language
        if scene == .pluginsSearch { return }
        customizations = .empty
        customizationsHostName = computer
        switch scene {
        case .pluginsOffline:
            customizationsLoadPhase = .disconnected
            customizationsErrorMessage = PocketIonPluginWords.computerOffline(language)
        case .pluginsNotPaired:
            customizationsLoadPhase = .disconnected
            customizationsHostName = nil
        case .pluginsCloud:
            customizationsLoadPhase = .disconnected
            customizationsHostName = "Cloud"
            customizationsErrorMessage = PocketIonPluginWords.cloudProject(language)
        case .pluginsSignIn:
            customizationsLoadPhase = .disconnected
            customizationsErrorMessage = PocketIonPluginWords.signInExpired(language)
            customizationsFailure = SheetListFailure(kind: .signIn, isHostRefusal: false)
        case .pluginsNoInternet:
            customizationsLoadPhase = .disconnected
            customizationsErrorMessage = PocketIonPluginWords.noInternet(language)
        case .pluginsFailed:
            customizationsLoadPhase = .error
        case .pluginsUnsupported:
            customizationsLoadPhase = .unsupported
        case .pluginsWaiting:
            customizationsLoadPhase = .loading
        default:
            customizationsLoadPhase = .loaded
        }
    }

    private func showOtherState(_ scene: WordStateScene, computer: String) {
        switch scene {
        case .automationsNotPaired:
            isVerificationMode = false
            automations = []
        case .automationsWaiting:
            showNoAutomations()
            isConnectingToBackend = true
        case .automationsOffline:
            showNoAutomations()
            lastAutomationsSyncAt = Date()
            unavailableAutomationHosts = [
                UnavailableAutomationHost(instanceUuid: activeHost.instanceId, name: computer, isOffline: true)
            ]
        case .automationsFailed:
            showNoAutomations()
            automationsErrorText = failureSentence(URLError(.timedOut), capability: .sidecarAutomations)
        case .automationRun:
            guard !automations.isEmpty else { return }
            automations[0].nextRunText = ""
            automations[0].lastRunText = AutomationItem.awaitingRunReportText
            automations[0].originInstanceUuid = activeHost.instanceId
            automations[0].recentRuns = [
                AutomationRunRecord(
                    id: "run-starting",
                    status: .starting,
                    at: Date(),
                    summaryText: "Waiting for host to record this run…"
                )
            ]
        case .permissionsCloud:
            remotePermissionPreset = .turbo
        case .automationCard:
            guard !automations.isEmpty else { return }
            automations[0].isRunningNow = false
            automations[0].lastError = PocketIonComputerFailureWords.sentence(
                AntigravityRPCError.unauthorized(""),
                computer: computer,
                language: appearancePreferences.language
            )
        case .approvals:
            guard let refused = WordStateScene.approvalSteps.last else { return }
            activeHost.channel = .directHost
            approvalFailureByKey[Self.approvalStateKey(cascadeId: refused.cascadeId, step: refused)] = "HTTP 403: forbidden"
        case .chatNotLoaded:
            stepLoadErrorText = PocketIonAppNotes.stepsNotLoaded
        case .pairingFailed:
            showWelcome("Connection failed: Could not connect to the server.")
        case .pairingWithoutSignIn:
            showWelcome("Google Sign-In required: sign in once to pair with \(computer).")
        case .planEmpty:
            showArtifacts([])
        case .planWithoutText:
            showArtifacts([madeUpArtifact(.implementationPlan, content: "")])
        case .artifactUnknown:
            showArtifacts([madeUpArtifact(.unsupportedAsset, content: "")])
        case .artifactNotebook:
            showArtifacts([madeUpArtifact(.jupyterNotebook, content: "{")])
        case .sideQuestion, .projectOffline:
            isVerificationMode = false
            activeCascadeId = ""
        default:
            break
        }
    }

    private func showNoAutomations() {
        isVerificationMode = false
        hasPairedBackend = true
        automations = []
    }

    private func showWelcome(_ note: String) {
        isVerificationMode = false
        hasPairedBackend = false
        isInitialSessionCheckComplete = true
        lastScannedRelayURL = "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555"
        connectionErrorText = note
    }

    private func showArtifacts(_ artifacts: [ArtifactSnapshot]) {
        isVerificationMode = false
        activeCascadeId = ""
        activeArtifacts = artifacts
    }

    private func madeUpArtifact(_ kind: ArtifactKind, content: String) -> ArtifactSnapshot {
        ArtifactSnapshot(
            artifactPath: WordStateScene.artifactPath,
            title: "Rate limiter notes",
            summary: "",
            kind: kind,
            content: content
        )
    }
}
