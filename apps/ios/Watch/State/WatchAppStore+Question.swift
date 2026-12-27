import AntigravityData
import Foundation

// A tap on a choice. The iPhone passes it on while the Watch waits, and only its word that this very question was
// answered counts: an older iPhone accepts anything.
extension WatchAppStore {
    private static let sampleAnswerDelay: Duration = .milliseconds(300)

    func answerQuestion(_ question: WatchQuestion, with option: WatchQuestionOption, in cascadeId: String) {
        guard session(for: cascadeId)?.question?.requestId == question.requestId,
              questionAnswers[cascadeId]?.question.requestId != question.requestId else { return }
        let link = linkState(for: session(for: cascadeId))
        guard link.isOk else {
            WatchHaptics.failure()
            return showToast(link.blockedAnswerWords(language) ?? PocketIonWords.notSent(language))
        }
        questionAnswers[cascadeId] = WatchQuestionAnswer(question: question, option: option)
        let command = WatchRemoteCommand(
            kind: .answerQuestion,
            cascadeId: cascadeId,
            stepIndex: question.stepIndex,
            approvalRequestId: question.requestId,
            answers: [option.answer]
        )
        Task { [weak self] in
            guard let self else { return }
            settle(await send(answer: command), of: question, in: cascadeId)
        }
    }

    private func send(answer command: WatchRemoteCommand) async -> WatchCommandAck {
        guard isVerificationMode else { return await sendLiveCommandWithReply(command) }
        try? await Task.sleep(for: Self.sampleAnswerDelay)
        if let delay = Self.launchArgument(Self.sampleAnswerDelayArgument).flatMap(Double.init) {
            // The iPhone's lists often come before its answer, and there nothing is asked anymore.
            if let index = snapshot.sessions.firstIndex(where: { $0.cascadeId == command.cascadeId }) {
                snapshot.sessions[index].status = .running
                snapshot.sessions[index].question = nil
                snapshot.sessions[index].need = nil
            }
            try? await Task.sleep(for: .seconds(delay))
        }
        return WatchCommandAck(accepted: true, answeredRequestId: command.approvalRequestId)
    }

    private func settle(_ ack: WatchCommandAck, of question: WatchQuestion, in cascadeId: String) {
        if ack.accepted, ack.answeredRequestId == question.requestId {
            questionAnswers[cascadeId]?.isAnswered = true
            WatchHaptics.success()
        } else {
            questionAnswers[cascadeId] = nil
            WatchHaptics.failure()
            // Accepted without a word about the question: this iPhone app is too old for answers from the Watch.
            showToast(ack.accepted ? PocketIonWords.updatePocketIon(language) : ack.reason ?? PocketIonWords.notSent(language))
        }
        if let updated = ack.updatedSnapshot { applyReceivedSnapshot(updated) }
    }
}
