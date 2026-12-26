import Foundation
import Testing
@testable import AntigravityData

@Suite("Words of an option")
struct QuestionOptionTextTests {
    @Test("The remark and the explanation leave the title, the answer stays as the agent wrote it")
    func splitsOption() {
        let option = QuestionOptionText("1,000 a second (Recommended) — as in production")
        #expect(option.raw == "1,000 a second (Recommended) — as in production")
        #expect(option.title == "1,000 a second")
        #expect(option.subtitle == "as in production")
        #expect(option.isRecommended)

        let chinese = QuestionOptionText("每秒一千次（推荐）")
        #expect(chinese.title == "每秒一千次")
        #expect(chinese.isRecommended)

        let plain = QuestionOptionText("No limit")
        #expect(plain.title == "No limit")
        #expect(plain.subtitle == nil)
        #expect(!plain.isRecommended)
    }

    @Test("An option that is only a remark keeps its words")
    func keepsBareRemark() {
        #expect(QuestionOptionText("(Recommended)").title == "(Recommended)")
        #expect(QuestionOptionText("- on -").title == "- on -")
    }

    @Test("What the agent would take comes first, the rest keeps its order")
    func ordersOptions() {
        let ordered = QuestionOptionText.recommendedFirst(["a", "b (Recommended)", "c"])
        #expect(ordered.map(\.raw) == ["b (Recommended)", "a", "c"])
    }
}

@MainActor
@Suite("Questions on the Watch")
struct WatchQuestionTests {
    private func session(
        _ steps: @escaping (String) -> [CascadeStep],
        status: CortexStepStatus = .waiting
    ) async throws -> WatchSessionSnapshot {
        let fixture = await WatchSyncFixture(steps: steps, status: status, loadsStepsOnPhone: true)
        return try #require(WatchCompanionProjector.project(from: fixture.store).sessions.first)
    }

    @Test("A question is a question, not an approval with an Allow that answers nothing")
    func questionIsNoApproval() async throws {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingQuestion(), status: .waiting, loadsStepsOnPhone: true
        )
        let snapshot = WatchCompanionProjector.project(from: fixture.store)
        let session = try #require(snapshot.sessions.first)

        #expect(session.pendingApproval == nil)
        #expect(snapshot.activeApproval == nil)
        #expect(session.status == .waitingApproval)
        #expect(session.need?.kind == .question)
        let question = try #require(session.question)
        #expect(question.requestId == fixture.requestId(WatchSyncFixture.waitingQuestion()))
        #expect(question.text == "Which limit for staging?")
        #expect(question.options.map(\.title) == ["1,000 a second", "200 a second", "No limit"])
        #expect(question.options.first?.answer == "1,000 a second (Recommended)")
        #expect(question.isAnsweredOnWatch)
    }

    @Test("Several answers, several questions or a long list are for the iPhone, and send no options")
    func bigQuestionsAreForPhone() async throws {
        let big = [
            AskQuestionInteractionSpec(question: "Which services?", options: ["a", "b"], isMultiSelect: true),
            AskQuestionInteractionSpec(question: "Which limit?", options: ["a", "b"], questionCount: 3),
            AskQuestionInteractionSpec(question: "Which region?", options: ["a", "b", "c", "d", "e"]),
        ]
        for spec in big {
            let question = try #require(try await session(WatchSyncFixture.waitingQuestion(at: 3, spec)).question)
            #expect(!question.isAnsweredOnWatch)
            #expect(question.options.isEmpty)
            #expect(question.optionCount == spec.options.count)
            #expect(question.questionCount == spec.questionCount)
        }
    }

    @Test("A question without choices is answered by voice")
    func openQuestion() async throws {
        let spec = AskQuestionInteractionSpec(question: "What should the error say?", options: [])
        let question = try #require(try await session(WatchSyncFixture.waitingQuestion(at: 3, spec)).question)
        #expect(question.isAnsweredOnWatch)
        #expect(question.options.isEmpty)
    }

    @Test("The first line names what it waits for")
    func namesNeed() async throws {
        #expect(try await session(WatchSyncFixture.waitingCommand()).need?.kind == .approval)
        #expect(try await session(WatchSyncFixture.waitingPlan()).need?.kind == .plan)

        let blocked: (String) -> [CascadeStep] = { cascadeId in
            WatchSyncFixture.waitingCommand()(cascadeId).map {
                var step = $0
                step.subagentRole = "reviewer"
                step.sourceCascadeId = "child"
                return step
            }
        }
        let subagents = try #require(try await session(blocked).need)
        #expect(subagents.kind == .subagents)
        #expect(subagents.count == 1)

        let unknown: (String) -> [CascadeStep] = { cascadeId in
            var request = RequestedInteraction(kind: .approvalInteraction)
            request.isUnrecognizedWireMember = true
            return [CascadeStep(
                cascadeId: cascadeId, stepIndex: 3, type: .generic, status: .waiting, requestedInteraction: request
            )]
        }
        #expect(try await session(unknown).need?.kind == .onComputer)
        #expect(try await session(WatchSyncFixture.turns(4), status: .done).need == nil)
    }

    @Test("A time nobody knows is left out")
    func leavesOutUnknownTime() async throws {
        let steps: (String) -> [CascadeStep] = { cascadeId in
            WatchSyncFixture.waitingCommand()(cascadeId).map {
                var step = $0
                step.createdAt = Date(timeIntervalSince1970: 0)
                return step
            }
        }
        let session = try await session(steps)
        #expect(session.need?.since == nil)
        #expect(session.pendingApproval?.askedAt == nil)
        #expect(session.updatedAt != nil)
    }

    private func answer(
        _ fixture: WatchSyncFixture,
        _ answers: [String],
        ownWords: String? = nil,
        requestId: String? = nil
    ) async -> WatchApprovalOutcome {
        await fixture.store.answerQuestionFromWatch(
            fixture.cascadeId,
            requestId: requestId ?? fixture.requestId(WatchSyncFixture.waitingQuestion()),
            answers: answers, ownWords: ownWords, settleDelay: .zero
        )
    }

    @Test("A tapped option goes to the computer in the exact words of the agent", arguments: [false, true])
    func sendsOption(phoneInBackground: Bool) async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingQuestion(), status: .waiting,
            loadsStepsOnPhone: true, phoneInBackground: phoneInBackground
        )
        #expect(await answer(fixture, ["1,000 a second (Recommended)"]) == .resolved)
        #expect(await fixture.engine.decisions == [
            .answerQuestion(selectedOptions: ["1,000 a second (Recommended)"], customWriteIn: nil),
        ])
    }

    @Test("Own words go out as own words")
    func sendsOwnWords() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingQuestion(), status: .waiting, loadsStepsOnPhone: true
        )
        #expect(await answer(fixture, [], ownWords: " Half of it ") == .resolved)
        #expect(await fixture.engine.decisions == [
            .answerQuestion(selectedOptions: [], customWriteIn: "Half of it"),
        ])
    }

    @Test("Nothing goes out for an option that isn't there, no answer, or a request without a name")
    func refusesWrongAnswers() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingQuestion(), status: .waiting, loadsStepsOnPhone: true
        )
        #expect(await answer(fixture, ["1,000 a second"]) == .notSent)
        #expect(await answer(fixture, []) == .notSent)
        #expect(await answer(fixture, ["No limit", "200 a second"]) == .notSent)
        #expect(await answer(fixture, ["No limit"], requestId: "nonsense") == .notSent)
        #expect(await fixture.engine.approvalWrites == 0)
    }

    @Test("One of several questions is never answered alone")
    func refusesPartOfSeveral() async {
        let steps = WatchSyncFixture.waitingQuestion(
            at: 3, AskQuestionInteractionSpec(question: "Which limit?", options: ["a", "b"], questionCount: 3)
        )
        let fixture = await WatchSyncFixture(steps: steps, status: .waiting, loadsStepsOnPhone: true)
        #expect(await answer(fixture, ["a"], requestId: fixture.requestId(steps)) == .notSent)
        #expect(await fixture.engine.approvalWrites == 0)
    }

    @Test("An answer never allows a command, and Allow never answers a question")
    func answerAllowsNothing() async {
        let command = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingCommand(), status: .waiting, loadsStepsOnPhone: true
        )
        #expect(await answer(command, ["npm test"], requestId: command.requestId()) == .notSent)
        #expect(!(await command.store.resolveShownApproval(
            command.cascadeId, requestId: command.requestId(), allow: true,
            decisionOverride: .answerQuestion(selectedOptions: ["npm test"], customWriteIn: nil)
        )))
        #expect(await command.engine.approvalWrites == 0)

        let question = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingQuestion(), status: .waiting, loadsStepsOnPhone: true
        )
        let outcome = await question.store.resolveApprovalFromWatch(
            question.cascadeId, requestId: question.requestId(WatchSyncFixture.waitingQuestion()), allow: true,
            decision: .allowWithFaceID, settleDelay: .zero
        )
        #expect(outcome == .notSent)
        #expect(await question.engine.approvalWrites == 0)
    }

    @Test("An answer whose reply was lost is read back, not sent again")
    func neverAnswersTwice() async {
        let fixture = await WatchSyncFixture(
            steps: WatchSyncFixture.waitingQuestion(), status: .waiting, loadsStepsOnPhone: true
        )
        await fixture.engine.failNextApprovalWrite(landing: true)
        #expect(await answer(fixture, ["No limit"]) == .alreadySettled)
        #expect(await fixture.engine.approvalWrites == 1)
    }

    @Test("An answer needs the live path and no wrist, and is never queued")
    func commandRules() {
        let kind = WatchRemoteCommandKind.answerQuestion
        #expect(kind.requiresLivePathOnly)
        #expect(!kind.requiresWristUnlockApproval)
        #expect(!kind.allowsOfflineQueueing)
        let old = WatchRemoteCommand(kind: kind, createdAt: Date(timeIntervalSinceNow: -31))
        #expect(old.isApprovalExpired())
    }

    @Test("An iPhone that doesn't know answers accepts the command without naming the question")
    func olderPhoneNamesNoQuestion() throws {
        let command = WatchRemoteCommand(kind: .answerQuestion, cascadeId: "c", approvalRequestId: "r", answers: ["a"])
        let data = try #require(WatchConnectivityCodec.encodeCommand(command))
        #expect(WatchConnectivityCodec.decodeCommand(from: data) == command
            || WatchConnectivityCodec.decodeCommand(from: data)?.answers == ["a"])

        let answered = WatchCommandAck(accepted: true, answeredRequestId: "r")
        #expect(roundTrip(answered).answeredRequestId == "r")
        #expect(roundTrip(WatchCommandAck(accepted: true)).answeredRequestId == nil)
    }

    private func roundTrip(_ ack: WatchCommandAck) -> WatchCommandAck {
        WatchConnectivityCodec.decodeCommandAckPayload(WatchConnectivityCodec.encodeCommandAckPayload(ack))
    }
}
