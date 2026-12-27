import Foundation

extension AntigravitySessionStore {
    /// Where `automation` runs, for a sentence made by `PocketIonComputerWords`.
    public func automationComputerName(_ automation: AutomationItem) -> String {
        automationComputerName(originInstanceUuid: automation.originInstanceUuid)
    }

    /// The same by its id. No id is the connected computer. One that isn't known has no name, because the connected one's
    /// would be wrong.
    func automationComputerName(originInstanceUuid: String?) -> String {
        let origin = originInstanceUuid ?? ""
        if origin.isEmpty { return activeHost.hostname }
        if origin == DirectOnePlatformCodec.cloudTriggerOriginUuid { return PocketIonWords.cloud(appearancePreferences.language) }
        return automationHostName(originInstanceUuid: origin) ?? ""
    }

    /// The computer with `originInstanceUuid`, or `nil` when it isn't one of the known ones.
    public func automationHostName(originInstanceUuid: String) -> String? {
        let relayName = availableRelayInstances.first { $0.uuid == originInstanceUuid }?.name
        let pairedName = pairedLocalHosts.first { $0.instanceId == originInstanceUuid }?.hostname
        let activeName = activeHost.instanceId == originInstanceUuid ? activeHost.hostname : nil
        return [relayName, pairedName, activeName].compactMap { $0 }.first { !$0.isEmpty }
    }
}
