import Foundation

extension AntigravitySessionStore {

    /// Runs AI distillation in a separate hidden agent conversation so the user's current conversation
    /// stays untouched (`v2-ds-notebooklm`: "written by the agent in a conversation of its own").
    public func runIsolatedNotebookLmDistill(
        prompt: String,
        workspaceUri: String
    ) async -> String? {
        guard let client = rpcClient else { return nil }
        let isCloud = activeHost.channel == .cloudRelay
        let chosenModel = selectedModelConfig.modelId.trimmingCharacters(in: .whitespacesAndNewlines)
        let effectiveModelId = chosenModel.isEmpty ? "MODEL_PLACEHOLDER_M37" : chosenModel

        let tempCascadeId: String
        do {
            tempCascadeId = try await client.startCascade(
                workspaceUri: workspaceUri,
                initialPrompt: prompt,
                modelId: effectiveModelId,
                isCloud: isCloud
            )
        } catch {
            return nil
        }
        guard !tempCascadeId.isEmpty else { return nil }

        defer {
            Task {
                do {
                    try await client.archiveCascade(cascadeId: tempCascadeId, isArchived: true)
                } catch {
                    // Best-effort cleanup of temporary distillation conversation.
                }
            }
        }

        // Desktop StartCascade allocates an empty trajectory; dispatch the distill prompt explicitly.
        if !isCloud || !tempCascadeId.contains("/") {
            do {
                try await client.sendUserCascadeMessage(
                    cascadeId: tempCascadeId,
                    message: prompt,
                    modelId: effectiveModelId,
                    isCloud: isCloud
                )
            } catch {
                return nil
            }
        }

        let deadline = Date().addingTimeInterval(120)
        while Date() < deadline {
            if Task.isCancelled { return nil }
            try? await Task.sleep(for: .seconds(2))
            guard let steps = try? await client.fetchAllTrajectorySteps(
                cascadeId: tempCascadeId,
                isCloud: isCloud,
                preferTailOnly: false,
                allowFullHistory: true
            ) else {
                continue
            }
            let replyStep = steps.last { step in
                (step.type == .plannerResponse || step.type == .notifyUser) &&
                    !(step.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
            }
            let isStillRunning = steps.contains { $0.status == .inProgress }
            if let reply = replyStep?.plannerResponse?.response.trimmingCharacters(in: .whitespacesAndNewlines),
               !reply.isEmpty,
               !isStillRunning {
                return reply
            }
        }
        return nil
    }
}
