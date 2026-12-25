import Foundation

// MARK: - Files from the phone, picked in the app or shared from another one

extension AntigravitySessionStore {
    /// Adds files to the draft and returns the names of those that could not be added.
    public func attachFiles(_ files: [AttachmentSource], reservedLabels: Set<String> = []) async -> [String] {
        let newImages = files.filter { AttachmentImporter.kind(ofFileNamed: $0.name) == .imageScreenshot }.count
        let expectedTotalImages = max(1, composerAttachments.filter(\.isInlineImage).count + newImages)
        var failedNames: [String] = []
        for file in files {
            let chip = await AttachmentImporter.chip(
                from: file,
                takenLabels: reservedLabels.union(composerAttachments.map(\.label)),
                expectedTotalImages: expectedTotalImages
            )
            if let chip {
                composerAttachments.append(chip)
            } else {
                failedNames.append(file.name)
            }
        }
        await rebalanceAttachedImages()
        return failedNames
    }

    /// Keeps all pictures of the draft within what one message can carry.
    public func rebalanceAttachedImages() async {
        let smaller = await AttachmentImporter.rebalanced(composerAttachments)
        let byId = Dictionary(smaller.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        // An attachment removed meanwhile stays removed.
        composerAttachments = composerAttachments.map { byId[$0.id] ?? $0 }
    }

    /// Puts what the share sheet left for the app into the draft of a new conversation.
    /// Until a computer is paired, it stays where it is.
    @discardableResult
    public func consumePendingShares() async -> Bool {
        guard hasPairedBackend, !isVerificationMode else { return false }
        let bridge = shareBridge
        let payloads = await bridge.takeSharePayloads()
        guard !payloads.isEmpty else { return false }

        openHomeDraft()
        if let projectId = payloads.last(where: { $0.targetProjectId != nil })?.targetProjectId {
            selectSharedProject(projectId)
        }
        homeDraftText = ([homeDraftText] + payloads.map(\.draftText))
            .filter { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            .joined(separator: "\n")

        let files = payloads.flatMap(\.files)
        let sources = files.compactMap { file in
            bridge.fileInbox.url(for: file).map { AttachmentSource(url: $0, name: file.fileName) }
        }
        let failedNames = await attachFiles(sources)
        bridge.fileInbox.remove(files)
        bridge.fileInbox.removeExpired()
        if !failedNames.isEmpty {
            sharedFilesFailure = .failedAttachments(names: failedNames)
        }
        return true
    }

    /// Shows the new-conversation page. What was attached in an open conversation is left behind, as it is
    /// when another conversation is opened; what was already on that page stays.
    private func openHomeDraft() {
        cancelEditingQueuedMessage()
        switch activeRoute {
        case .cascadeChat, .planReview, .turnDiffReview:
            discardPendingDraftConversation()
            discardUnsentEmptyLocalDrafts()
            composerAttachments = []
        default:
            break
        }
        selectedTab = .agents
        activeRoute = .tabRoot
    }

    private func selectSharedProject(_ projectId: String) {
        guard let project = projects.first(where: { $0.id == projectId }) else {
            // Right after a cold start the projects may not be there yet; a choice made now is kept until they are.
            if projects.isEmpty { selectHomeProject(projectId) }
            return
        }
        if !projectMatchesHostScope(project) {
            if project.runtime == .cloud {
                selectHostScope(.antigravityCloud)
            } else if let hostId = project.originInstanceUuid, !hostId.isEmpty {
                selectHostScope(.localHost(id: hostId, name: project.hostName))
            }
        }
        selectHomeProject(project.id)
    }
}

extension PendingSharePayload {
    /// The words for the draft: the text, and the link if the text does not already contain it.
    fileprivate var draftText: String {
        let body = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let link = urlString, !link.isEmpty, !body.contains(link) else { return body }
        return body.isEmpty ? link : "\(body)\n\(link)"
    }
}
