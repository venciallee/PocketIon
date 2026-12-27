import Foundation

/// Two computers can have an automation with the same id, for example from a copied configuration. So whoever shows one
/// says which computer's it is: empty is the active one, `nil` takes the first with this id.
extension AntigravitySessionStore {
    public func automation(_ automationId: String, originInstanceUuid: String?) -> AutomationItem? {
        automationIndex(automationId, originInstanceUuid: originInstanceUuid).map { automations[$0] }
    }

    public func automationIndex(_ automationId: String, originInstanceUuid: String?) -> Int? {
        let computer = originInstanceUuid.map(automationComputerId)
        return automations.firstIndex {
            $0.id == automationId && (computer == nil || automationComputerId($0.originInstanceUuid) == computer)
        }
    }

    /// The automation of a page that knows its id only: the one that was opened, never the same one of another computer.
    public func openedAutomation(_ automationId: String) -> AutomationItem? {
        automation(automationId, originInstanceUuid: automationId == selectedAutomationId ? selectedAutomationOrigin : nil)
    }

    // MARK: - The one that is on the page

    public func triggerAutomationNow(_ item: AutomationItem) {
        triggerAutomationNow(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    public func pauseAutomation(_ item: AutomationItem) {
        pauseAutomation(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    public func resumeAutomation(_ item: AutomationItem) {
        resumeAutomation(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    public func restartAutomation(_ item: AutomationItem) {
        restartAutomation(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    public func deleteAutomation(_ item: AutomationItem) {
        deleteAutomation(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    public func openAutomationDetail(_ item: AutomationItem) {
        openAutomationDetail(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    public func openAutomationEdit(_ item: AutomationItem) {
        openAutomationEdit(item.id, originInstanceUuid: item.originInstanceUuid ?? "")
    }

    func automationComputerId(_ originInstanceUuid: String?) -> String {
        let id = originInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return id.isEmpty ? activeHost.instanceId : id
    }
}
