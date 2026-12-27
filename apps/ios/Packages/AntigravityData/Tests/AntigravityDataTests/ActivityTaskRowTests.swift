import XCTest
@testable import AntigravityData

/// The same cases as `ActivityTaskRowTest.kt`.
final class ActivityTaskRowTests: XCTestCase {
    private let now = Date(timeIntervalSince1970: 1_773_135_000)
    private let utc = TimeZone(secondsFromGMT: 0)!

    private func task(
        _ status: CortexStepStatus,
        title: String = "Run the race tests",
        kind: ActivityTaskKind = .shell,
        command: String? = "go test ./... -race -count=20",
        exitCode: Int? = nil
    ) -> ConversationActivityTask {
        ConversationActivityTask(
            id: "cmd-1",
            kind: kind,
            title: title,
            status: status,
            commandText: command,
            exitCode: exitCode,
            startedAt: now.addingTimeInterval(-161),
            finishedAt: now.addingTimeInterval(-4 * 60)
        )
    }

    private func with(
        _ task: ConversationActivityTask,
        _ change: (inout ConversationActivityTask) -> Void
    ) -> ConversationActivityTask {
        var copy = task
        change(&copy)
        return copy
    }

    private func line(
        _ task: ConversationActivityTask,
        offline: Bool = false,
        _ language: AppLanguage = .english
    ) -> SheetRowLine? {
        task.rowLine(isOffline: offline, language)
    }

    private func time(
        _ task: ConversationActivityTask,
        offline: Bool = false,
        _ language: AppLanguage = .english
    ) -> String? {
        task.timeText(isOffline: offline, now: now, timeZone: utc, language)
    }

    private func voice(
        _ task: ConversationActivityTask,
        offline: Bool = false,
        _ language: AppLanguage = .english
    ) -> String {
        task.rowVoice(isOffline: offline, now: now, timeZone: utc, language)
    }

    func testARunningTaskShowsItsCommandAndCounts() {
        let task = task(.inProgress)
        XCTAssertEqual(task.mark(isOffline: false), .running)
        XCTAssertEqual(line(task), SheetRowLine("go test ./... -race -count=20", tone: .command))
        XCTAssertEqual(time(task), "2:41")
        XCTAssertEqual(time(task, .zhHans), "2:41")
    }

    func testOfflineWhatWasRunningOrWaitingIsNotLiveAndHasNoTime() {
        for status in [CortexStepStatus.inProgress, .pending, .waiting] {
            let task = task(status)
            XCTAssertEqual(task.mark(isOffline: true), .notLive)
            XCTAssertEqual(line(task, offline: true), SheetRowLine("Not live"))
            XCTAssertEqual(line(task, offline: true, .zhHans), SheetRowLine("未实时同步"))
            XCTAssertNil(time(task, offline: true))
        }
    }

    func testOfflineAFinishedTaskStaysAsItWas() {
        let task = task(.done, exitCode: 0)
        XCTAssertEqual(task.mark(isOffline: true), .done)
        XCTAssertEqual(line(task, offline: true), line(task))
        XCTAssertEqual(time(task, offline: true), "4m")
        XCTAssertEqual(time(task, offline: true, .zhHans), "4 分钟前")
    }

    func testAnExitCodeSaysFailedAlsoWhenTheStepItselfIsDone() {
        for status in [CortexStepStatus.done, .error] {
            let task = task(status, exitCode: 1)
            XCTAssertTrue(task.hasFailed)
            XCTAssertEqual(task.mark(isOffline: false), .failed)
            XCTAssertEqual(line(task), SheetRowLine("Failed · exit 1", tone: .failed))
            XCTAssertEqual(line(task, .zhHans), SheetRowLine("失败 · 退出码 1", tone: .failed))
        }
        XCTAssertEqual(line(task(.error))?.text, "Failed")
        XCTAssertEqual(line(task(.error, exitCode: 0))?.text, "Failed")
    }

    func testAStoppedTaskHasNotFailed() {
        let task = task(.cancelled, exitCode: 130)
        XCTAssertFalse(task.hasFailed)
        XCTAssertEqual(task.mark(isOffline: false), .done)
        XCTAssertEqual(line(task), SheetRowLine("Stopped"))
        XCTAssertEqual(line(task, .zhHans)?.text, "已停止")
    }

    func testAWaitingTaskSaysSoInAmberThenWhatItAsks() {
        let task = with(task(.waiting)) { $0.waitingApprovalTitle = "Allow running lintDebug?" }
        XCTAssertEqual(line(task)?.parts, [.init("Needs approval", tone: .needsYou), .init("Allow running lintDebug?")])
        XCTAssertEqual(line(task, .zhHans)?.text, "需要确认 · Allow running lintDebug?")
        XCTAssertNil(time(task))
        XCTAssertEqual(line(self.task(.waiting))?.text, "Needs approval")
    }

    func testTheSameThingIsNotSaidTwice() {
        XCTAssertNil(line(task(.done, title: "git status", command: "git status")))
        let long = "echo " + String(repeating: "a", count: 200)
        let cut = ConversationActivitySnapshot.formatCommandTitle(fallbackSummary: nil, commandLine: long)
        XCTAssertNil(line(task(.done, title: cut, command: long)))
        XCTAssertNil(line(task(.done, command: nil)))
    }

    func testOnlyTheFirstRealLineOfAScriptIsShown() {
        let task = task(.done, command: "\n# build it\n  ./gradlew assembleDebug\n./gradlew test")
        XCTAssertEqual(line(task)?.text, "./gradlew assembleDebug")
    }

    func testASubagentAndAWorkflowSayWhatPeopleCanRead() {
        let subagent = with(
            task(.inProgress, kind: .subagent, command: "invoke_subagent(type=\"self\", role=\"Verifier\")")
        ) { $0.modelLabel = "Gemini 4 Flash" }
        XCTAssertEqual(line(subagent), SheetRowLine("Gemini 4 Flash"))
        XCTAssertEqual(
            line(with(subagent) { $0.outputText = "Checks the build\nand more" }),
            SheetRowLine("Checks the build")
        )

        let workflow = with(task(.inProgress, kind: .workflow, command: "print(1)")) { $0.durationLabel = "3/5" }
        XCTAssertEqual(line(workflow), SheetRowLine("3/5 agents"))
        XCTAssertEqual(line(workflow, .zhHans)?.text, "3/5 个 Agent")
        XCTAssertNil(time(with(workflow) { $0.startedAt = nil }))
    }

    func testATimeNobodyKnowsIsNotShown() {
        let running = task(.inProgress)
        func started(_ date: Date?, says label: String? = nil) -> String? {
            time(with(running) {
                $0.startedAt = date
                $0.durationLabel = label
            })
        }
        XCTAssertNil(started(nil))
        XCTAssertEqual(started(nil, says: "2m 41s"), "2m 41s")
        XCTAssertNil(started(nil, says: "running"))
        XCTAssertNil(started(now.addingTimeInterval(3_600)))
        XCTAssertEqual(started(now.addingTimeInterval(5)), "0:00")
        XCTAssertNil(time(with(task(.done)) { $0.finishedAt = nil }))
    }

    func testReadAloudItHasTheKindAndTheStateInWords() {
        let running = task(.inProgress)
        XCTAssertEqual(voice(running), "Run the race tests, Shell, Running, go test ./... -race -count=20, 2 minutes")
        XCTAssertEqual(voice(running, offline: true), "Run the race tests, Shell, Not live")
        let failed = task(.done, exitCode: 1)
        XCTAssertEqual(voice(failed), "Run the race tests, Shell, Failed · exit 1, 4 minutes ago")
        XCTAssertEqual(voice(failed, .zhHans), "Run the race tests，Shell，失败 · 退出码 1，4 分钟前")
        XCTAssertEqual(voice(task(.cancelled)), "Run the race tests, Shell, Stopped, 4 minutes ago")
        XCTAssertEqual(voice(task(.done)), "Run the race tests, Shell, Done, go test ./... -race -count=20, 4 minutes ago")
        XCTAssertEqual(voice(task(.done), .zhHans), "Run the race tests，Shell，已完成，go test ./... -race -count=20，4 分钟前")
    }

    func testSectionTitles() {
        let counts = zip(ActivityTaskSection.allCases, [1, 1, 5])
        XCTAssertEqual(counts.map { $0.title($1, .english) }, ["Needs you · 1", "Running · 1", "Finished · 5"])
        XCTAssertEqual(counts.map { $0.title($1, .zhHans) }, ["需要确认 · 1", "运行中 · 1", "已完成 · 5"])
    }

    func testTheListKnowsWhenAStepBeganAndEnded() {
        func step(_ index: Int, began: Date? = nil, completedAt: Date?, durationMs: Int?) -> CascadeStep {
            CascadeStep(
                cascadeId: "cas-1",
                stepIndex: index,
                type: .runCommand,
                status: .done,
                createdAt: began ?? now.addingTimeInterval(-60),
                runCommand: RunCommandPayload(
                    commandId: "c\(index)",
                    commandLine: "make \(index)",
                    cwd: "/tmp",
                    exitCode: 0,
                    durationMs: durationMs
                ),
                completedAt: completedAt
            )
        }
        let tasks = ConversationActivitySnapshot.build(steps: [
            step(1, completedAt: now.addingTimeInterval(-1), durationMs: 4_000),
            step(2, completedAt: nil, durationMs: 4_000),
            step(3, completedAt: nil, durationMs: nil),
            step(4, began: Date(timeIntervalSince1970: 0), completedAt: nil, durationMs: 4_000),
        ]).tasks
        func task(_ id: String) -> ConversationActivityTask? { tasks.first { $0.id == id } }
        XCTAssertEqual(task("cmd-c1")?.startedAt, now.addingTimeInterval(-60))
        XCTAssertEqual(task("cmd-c1")?.finishedAt, now.addingTimeInterval(-1))
        XCTAssertEqual(task("cmd-c2")?.finishedAt, now.addingTimeInterval(-56))
        XCTAssertNotNil(task("cmd-c3"))
        XCTAssertNil(task("cmd-c3")?.finishedAt)
        XCTAssertNotNil(task("cmd-c4"))
        XCTAssertNil(task("cmd-c4")?.startedAt, "A step without a time has 0 in it")
        XCTAssertNil(task("cmd-c4")?.finishedAt)
    }
}
