import Darwin
import Foundation
import UIKit
import XCTest

/// Embedded Connect-RPC HTTP server simulating a live Antigravity Desktop `language_server`
/// inside the `XCUITest` runner process so `PocketIon.app` exercises real network + real UI touch events.
final class EmbeddedDesktopMockServer: @unchecked Sendable {
    let port: UInt16
    private let listenFD: Int32
    private let lock = NSLock()
    private let handshakeCondition = NSCondition()
    private var handshakePaused = false
    private var isStopped = false
    private var simulatedOffline = false
    private var isConversationListFailing = false
    private var isModelListFailing = false
    private var isRefusingMessages = false
    private var trajectoriesByCascadeId: [String: [[String: Any]]] = [:]
    private var summariesMap: [String: [String: Any]] = [:]
    private var createdCounter = 0
    private var recordedFeedbackEvents: [[String: String]] = []
    private var automationsRefreshCount = 0
    /// Automations the app saved, in the shape `GetSidecars` lists them, and every `ManageSidecar` request.
    private var savedSidecars: [[String: Any]] = []
    private var manageSidecarRequests: [[String: Any]] = []
    private var searchWorkspaceFilesRequests: [[String: String]] = []
    private let cascadeIdRunToken = String(UUID().uuidString.prefix(8)).lowercased()
    /// Live mutations must move `lastModifiedTime` forward like a real Desktop. The fixed values
    /// used before went backwards (approval 09:07, then PC messages 09:05); in Batch #38 the turns
    /// injected after the approval never reached the chat, while the first PC message (time moving
    /// forward) did. Caller holds `lock`.
    private var liveModificationTick = 0
    private func nextLiveModifiedTime() -> String {
        liveModificationTick += 1
        let totalSeconds = 5 * 60 + liveModificationTick
        return String(format: "2026-11-11T09:%02d:%02d.000000000Z", totalSeconds / 60, totalSeconds % 60)
    }
    private var streamsGrowingReply = false
    private var stepsBeforeGrowingReply: [String: [[String: Any]]] = [:]
    /// Keeps `StreamAgentStateUpdates` open and pushes every 400 ms: the reply grows and the turn
    /// alternates between running and idle. Without it the stream ends after one snapshot.
    func startStreamingGrowingReply() {
        lock.lock()
        streamsGrowingReply = true
        lock.unlock()
    }
    private var streamsSummaryUpdates = false
    private var summaryPushes = 0
    private var stepRequests = 0
    /// Keeps `JetboxSubscribeToSummaries` open and pushes every 400 ms: one conversation alternates
    /// between running, one step further each time, and idle, so Home refreshes and the app reads the new steps.
    /// Without it the stream ends after one snapshot.
    func startStreamingSummaryUpdates() {
        lock.lock()
        streamsSummaryUpdates = true
        lock.unlock()
    }
    func summaryPushCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return summaryPushes
    }
    /// How often the app read the steps of a conversation.
    func stepRequestCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return stepRequests
    }
    private var searchWorkspaceFilesServerError = false
    private var searchWorkspaceFilesUnsupported = false
    private var recordedSentMessageBodies: [String] = []
    /// Ring buffer of recent requests for `[UITEST-DIAG]` output. Batch E2E only exposes the text
    /// log, so when a live-sync assertion fails this shows which RPCs the app actually made.
    private var requestLog: [String] = []
    private let requestLogStart = Date()
    /// Files on this computer that a reply can embed, by address.
    private var filesByUri: [String: Data] = [:]
    private var isRefusingFileReads = false
    /// Every way the app has to read a file. The sign-in only counts as refused if none of them is accepted.
    private static let fileReadMethods: Set<String> = [
        "ReadFile", "ReadArtifactFile", "GetArtifactSnapshots", "GetRevisionArtifact"
    ]

    func addFile(_ data: Data, uri: String) {
        lock.lock()
        filesByUri[uri] = data
        lock.unlock()
    }

    /// Answers 401 to every way of reading a file, as a computer does once the sign-in is no longer accepted.
    func setRefusesFileReads(_ refuses: Bool) {
        lock.lock()
        isRefusingFileReads = refuses
        lock.unlock()
    }

    private var artifacts: (status: Int, names: [String])?
    /// What the computer answers when it is asked for the artifacts of a conversation.
    func setArtifacts(_ names: [String], status: Int = 200) {
        lock.lock()
        artifacts = (status, names)
        lock.unlock()
    }

    /// Requests that are answered with a status of their own, late if wanted. By the start of the method's name.
    private var answers: [String: (status: Int, delay: TimeInterval)] = [:]
    func setAnswer(to methods: String..., status: Int, after delay: TimeInterval = 0) {
        lock.lock()
        for method in methods { answers[method] = (status, delay) }
        lock.unlock()
    }

    private func answerOfItsOwn(to method: String) -> (Int, String, Data)? {
        lock.lock()
        let answer = answers.first { method.hasPrefix($0.key) }?.value
        lock.unlock()
        guard let answer else { return nil }
        if answer.delay > 0 { Thread.sleep(forTimeInterval: answer.delay) }
        guard answer.status != 200 else { return nil }
        let code = answer.status == 401 ? "unauthenticated" : answer.status == 403 ? "permission_denied" : "internal"
        return (answer.status, "application/json", Data(#"{"code":"\#(code)","message":"\#(code)"}"#.utf8))
    }

    func fileReadCount(uri: String) -> Int {
        lock.lock()
        defer { lock.unlock() }
        return requestLog.filter { $0.contains(" ReadFile ") && $0.hasSuffix("uri=\(uri)") }.count
    }

    func requestLogSnapshot(matching filter: String? = nil, last count: Int = 40) -> String {
        lock.lock()
        defer { lock.unlock() }
        let rows = filter.map { needle in requestLog.filter { $0.contains(needle) } } ?? requestLog
        return rows.suffix(count).joined(separator: " | ")
    }

    private func recordRequest(path: String, bodyData: Data, statusCode: Int, responseBody: Data) {
        let method = path.split(separator: "/").last.map(String.init) ?? path
        let body = (try? JSONSerialization.jsonObject(with: bodyData) as? [String: Any]) ?? [:]
        var fields: [String] = []
        if method == "GetCascadeTrajectorySteps" { stepRequests += 1 }
        let interaction = body["interaction"] as? [String: Any]
        if let cid = (body["cascadeId"] as? String) ?? (interaction?["trajectoryId"] as? String) {
            fields.append("cid=\(cid)")
        }
        if method == "StreamAgentStateUpdates", bodyData.count > 5,
           let streamBody = try? JSONSerialization.jsonObject(with: bodyData.dropFirst(5)) as? [String: Any],
           let cid = streamBody["conversationId"] as? String {
            fields.append("cid=\(cid) bytes=\(responseBody.count)")
        }
        if let start = body["startIndex"] { fields.append("start=\(start)") }
        if let end = body["endIndex"] { fields.append("end=\(end)") }
        if let uris = body["workspaceUris"] { fields.append("ws=\(uris)") }
        if method == "ReadFile", let uri = body["uri"] as? String { fields.append("uri=\(uri)") }
        if method == "GetCascadeTrajectorySteps",
           let resp = try? JSONSerialization.jsonObject(with: responseBody) as? [String: Any],
           let steps = resp["steps"] as? [Any] {
            fields.append("got=\(steps.count)")
        }
        if method == "JetboxSubscribeToSummaries" || method == "GetAllCascadeTrajectories" {
            let counts = summariesMap.keys.sorted().compactMap { key -> String? in
                guard key.hasPrefix("cid-sample-review") || key.hasPrefix("cid-live-created") else { return nil }
                return "\(key)#\(summariesMap[key]?["stepCount"] ?? "?")"
            }
            fields.append("sum=\(counts.joined(separator: ","))")
        }
        let elapsed = String(format: "%.1f", Date().timeIntervalSince(requestLogStart))
        let row = "t+\(elapsed) \(method) \(statusCode)" + (fields.isEmpty ? "" : " " + fields.joined(separator: " "))
        requestLog.append(row)
        if requestLog.count > 400 { requestLog.removeFirst(requestLog.count - 400) }
    }

    func searchWorkspaceFilesCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return searchWorkspaceFilesRequests.count
    }

    func searchWorkspaceFilesRequestsSnapshot() -> [[String: String]] {
        lock.lock()
        defer { lock.unlock() }
        return searchWorkspaceFilesRequests
    }

    func setSearchWorkspaceFilesServerError(_ failed: Bool) {
        lock.lock()
        searchWorkspaceFilesServerError = failed
        lock.unlock()
    }

    func setSearchWorkspaceFilesUnsupported(_ unsupported: Bool) {
        lock.lock()
        searchWorkspaceFilesUnsupported = unsupported
        lock.unlock()
    }

    func sentMessageBodiesSnapshot() -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return recordedSentMessageBodies
    }

    func automationsRefreshRequestCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return automationsRefreshCount
    }

    /// The first argument (cron) and the last one (instructions) of each saved automation request.
    func manageSidecarRequestsSnapshot() -> [(action: String, name: String, cron: String, prompt: String)] {
        lock.lock()
        defer { lock.unlock() }
        return manageSidecarRequests.map { request in
            let config = request["config"] as? [String: Any] ?? [:]
            let args = config["args"] as? [String] ?? []
            return (
                action: request["action"] as? String ?? "",
                name: config["displayName"] as? String ?? "",
                cron: args.first ?? "",
                prompt: args.last ?? ""
            )
        }
    }

    private var isRefusingToEnableSidecars = false
    /// The computer still creates automations, but they stay off.
    func setRefusingToEnableSidecars(_ isRefusing: Bool) {
        lock.lock()
        isRefusingToEnableSidecars = isRefusing
        lock.unlock()
    }

    /// Keeps what a real host keeps: `CREATE` adds, `UPDATE` replaces the config, `ENABLE` turns on. Caller holds `lock`.
    private func applyManageSidecar(_ request: [String: Any], sidecarId: String) {
        manageSidecarRequests.append(request)
        let known = savedSidecars.first { $0["sidecarId"] as? String == sidecarId }
        guard let config = request["config"] as? [String: Any] ?? known?["config"] as? [String: Any] else { return }
        let saved: [String: Any] = [
            "sidecarId": sidecarId,
            "status": isRefusingToEnableSidecars ? "SIDECAR_STATUS_STOPPED" : "SIDECAR_STATUS_RUNNING",
            "config": config,
            "userConfig": ["enabled": !isRefusingToEnableSidecars]
        ]
        savedSidecars = savedSidecars.filter { $0["sidecarId"] as? String != sidecarId } + [saved]
    }

    func trajectoriesRefreshRequestCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return requestLog.filter { $0.contains(" GetAllCascadeTrajectories ") }.count
    }

    func feedbackEventsSnapshot() -> [[String: String]] {
        lock.lock()
        defer { lock.unlock() }
        return recordedFeedbackEvents
    }

    /// When this conversation changed, and that it was read since. nil: the computer doesn't say when.
    func setTime(_ date: Date?, cascadeId: String) {
        let format = ISO8601DateFormatter()
        lock.lock()
        summariesMap[cascadeId]?["lastModifiedTime"] = date.map(format.string)
        summariesMap[cascadeId]?["annotations"] = ["lastUserViewTime": format.string(from: Date())]
        lock.unlock()
    }

    /// The computer still answers everything else, as one does whose long list never gets through.
    func setConversationListFailing(_ isFailing: Bool) {
        lock.lock()
        isConversationListFailing = isFailing
        lock.unlock()
    }

    /// The branches of every repository. nil: it answers like a folder without one.
    private var branchNames: [String]?
    private var areBranchesFailing = false
    func setBranches(_ names: [String], areFailing: Bool = false) {
        lock.lock()
        branchNames = names
        areBranchesFailing = areFailing
        lock.unlock()
    }

    /// Everything else goes on working, also who is signed in.
    func setModelListFailing(_ isFailing: Bool) {
        lock.lock()
        isModelListFailing = isFailing
        lock.unlock()
    }

    /// The skills of the user on this computer. nil: it answers like a computer that can't list them.
    private var userSkills: [String]?
    func setUserSkills(_ names: [String]) {
        lock.lock()
        userSkills = names
        lock.unlock()
    }

    func setRefusingMessages(_ isRefusing: Bool) {
        lock.lock()
        isRefusingMessages = isRefusing
        lock.unlock()
    }

    /// The version that the computer reports. Set it before the app starts.
    var desktopVersion = "v2.33.0"

    func setSimulatedOffline(_ offline: Bool) {
        lock.lock()
        simulatedOffline = offline
        lock.unlock()
    }

    private var dropsAfterNextApproval = false
    private var approvalRequests = 0
    /// The next approval is carried out, but the host is gone before it can say so.
    func dropHostAfterNextApproval() {
        lock.lock()
        dropsAfterNextApproval = true
        lock.unlock()
    }

    func approvalRequestCount() -> Int {
        lock.lock()
        defer { lock.unlock() }
        return approvalRequests
    }

    func seedExtraUnreadCompletedSessions(count: Int) {
        lock.lock()
        defer { lock.unlock() }
        for idx in 1...max(1, count) {
            let cid = "cid-extra-unread-\(idx)"
            summariesMap[cid] = [
                "summary": "Extra Unread Task \(idx)",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": String(format: "2026-11-11T08:%02d:00.000000000Z", max(1, 45 - idx)),
                "annotations": [
                    "lastUserViewTime": "2026-11-11T08:00:00.000000Z"
                ],
                "workspaces": [
                    [
                        "workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ]
        }
    }

    /// Read and done, the newest first: "Pinned Task 1".
    func seedPinnedSessions(count: Int) {
        lock.lock()
        defer { lock.unlock() }
        for idx in 1...max(1, count) {
            let modified = String(format: "2026-11-10T08:%02d:00.000000000Z", max(1, 45 - idx))
            summariesMap["cid-pinned-\(idx)"] = [
                "summary": "Pinned Task \(idx)",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": modified,
                "annotations": ["pinned": true, "lastUserViewTime": "2026-11-11T08:00:00.000000Z"],
                "workspaces": [["workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai", "gitBranch": "main"]]
            ]
        }
    }

    /// A turn that began at `start` and still works, after an answered one from `earlier`.
    func seedRunningTurn(startedAt start: Date, afterTurnAt earlier: Date) {
        let cid = "cid-timed-turn"
        let format = ISO8601DateFormatter()
        func step(_ index: Int, _ type: String, _ status: String, at date: Date, _ content: [String: Any]) -> [String: Any] {
            [
                "stepIndex": index,
                "type": "CORTEX_STEP_TYPE_\(type)",
                "status": "CORTEX_STEP_STATUS_\(status)",
                "metadata": ["createdAt": format.string(from: date)]
            ].merging(content) { $1 }
        }
        lock.lock()
        defer { lock.unlock() }
        trajectoriesByCascadeId[cid] = [
            step(0, "USER_INPUT", "DONE", at: earlier, ["userInput": ["items": [["text": "Where is the retry limit?"]]]]),
            step(1, "PLANNER_RESPONSE", "DONE", at: earlier, ["plannerResponse": ["response": "In internal/retry."]]),
            step(2, "USER_INPUT", "DONE", at: start, ["userInput": ["items": [["text": "Raise it to five"]]]]),
            step(3, "VIEW_FILE", "IN_PROGRESS", at: start, [
                "viewFile": ["absolutePathUri": "file:///Users/dev/sample_app_ai/internal/retry.go", "startLine": 1, "endLine": 40]
            ])
        ]
        summariesMap[cid] = [
            "summary": "Raise the retry limit",
            "stepCount": 4,
            "status": "CASCADE_RUN_STATUS_RUNNING",
            "lastModifiedTime": format.string(from: Date()),
            "workspaces": [["workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai", "gitBranch": "main"]]
        ]
    }

    private var streamedTailByCascadeId: [String: Int] = [:]
    /// One turn that has run for 900 steps, with a to-do list. The live stream carries only the steps that were
    /// asked for, else its end, as a real Desktop does; the message that started it is far above.
    func seedLongRunningTurn() {
        let cid = "cid-long-turn"
        var steps: [[String: Any]] = [[
            "stepIndex": 0,
            "type": "CORTEX_STEP_TYPE_USER_INPUT",
            "status": "CORTEX_STEP_STATUS_DONE",
            "userInput": ["items": [["text": "Move the sample app to the new storage"]]]
        ]]
        for index in 1..<898 {
            steps.append([
                "stepIndex": index,
                "type": "CORTEX_STEP_TYPE_VIEW_FILE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "viewFile": [
                    "absolutePathUri": "file:///Users/dev/sample_app_ai/internal/tag/file\(index).go",
                    "startLine": 1,
                    "endLine": 40
                ]
            ])
        }
        steps.append([
            "stepIndex": 898,
            "type": "CORTEX_STEP_TYPE_GENERIC",
            "status": "CORTEX_STEP_STATUS_DONE",
            "generic": [
                "toolName": "update_steps",
                "args": ["steps": #"[{"status":"done","title":"Find the old calls"},{"status":"in_progress","title":"Move the calls"},{"status":"pending","title":"Run the checks"}]"#]
            ]
        ])
        steps.append([
            "stepIndex": 899,
            "type": "CORTEX_STEP_TYPE_VIEW_FILE",
            "status": "CORTEX_STEP_STATUS_IN_PROGRESS",
            "viewFile": [
                "absolutePathUri": "file:///Users/dev/sample_app_ai/internal/tag/last.go",
                "startLine": 1,
                "endLine": 40
            ]
        ])
        lock.lock()
        defer { lock.unlock() }
        trajectoriesByCascadeId[cid] = steps
        streamedTailByCascadeId[cid] = 30
        summariesMap[cid] = [
            "summary": "Long running turn",
            "stepCount": steps.count,
            "status": "CASCADE_RUN_STATUS_RUNNING",
            "lastModifiedTime": "2026-11-11T08:59:30.000000000Z",
            "workspaces": [
                [
                    "workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai",
                    "gitBranch": "main"
                ]
            ]
        ]
    }

    func setHandshakePaused(_ paused: Bool) {
        handshakeCondition.lock()
        handshakePaused = paused
        if !paused {
            handshakeCondition.broadcast()
        }
        handshakeCondition.unlock()
    }

    private func waitWhileHandshakePaused() {
        let deadline = Date().addingTimeInterval(18.0)
        handshakeCondition.lock()
        while handshakePaused && Date() < deadline {
            handshakeCondition.wait(until: deadline)
        }
        handshakeCondition.unlock()
    }

    init() throws {
        let fd = Darwin.socket(AF_INET, SOCK_STREAM, 0)
        guard fd >= 0 else {
            throw NSError(domain: "EmbeddedDesktopMockServer", code: 1, userInfo: [NSLocalizedDescriptionKey: "socket() failed"])
        }

        var yes: Int32 = 1
        _ = Darwin.setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &yes, socklen_t(MemoryLayout<Int32>.size))
        _ = Darwin.setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &yes, socklen_t(MemoryLayout<Int32>.size))

        var addr = sockaddr_in()
        addr.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
        addr.sin_family = sa_family_t(AF_INET)
        addr.sin_port = 0
        addr.sin_addr = in_addr(s_addr: inet_addr("127.0.0.1"))

        let bindResult = withUnsafePointer(to: &addr) { ptr in
            ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                Darwin.bind(fd, sockPtr, socklen_t(MemoryLayout<sockaddr_in>.size))
            }
        }
        guard bindResult == 0, Darwin.listen(fd, 128) == 0 else {
            Darwin.close(fd)
            throw NSError(domain: "EmbeddedDesktopMockServer", code: 2, userInfo: [NSLocalizedDescriptionKey: "bind/listen failed"])
        }

        var boundAddr = sockaddr_in()
        var boundLen = socklen_t(MemoryLayout<sockaddr_in>.size)
        _ = withUnsafeMutablePointer(to: &boundAddr) { ptr in
            ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                Darwin.getsockname(fd, sockPtr, &boundLen)
            }
        }

        self.listenFD = fd
        self.port = UInt16(bigEndian: boundAddr.sin_port)
        seedRealisticDesktopFixtures()

        DispatchQueue.global(qos: .userInteractive).async { [weak self] in
            self?.acceptLoop()
        }
    }

    func stop() {
        setHandshakePaused(false)
        lock.lock()
        let alreadyStopped = isStopped
        isStopped = true
        lock.unlock()
        if !alreadyStopped {
            Darwin.shutdown(listenFD, SHUT_RDWR)
            Darwin.close(listenFD)
        }
    }

    private func seedRealisticDesktopFixtures() {
        summariesMap = [
            // Blank 0-step Desktop tab placeholder that MUST be filtered out on iOS
            "cid-blank-placeholder": [
                "stepCount": 0,
                "status": "CASCADE_RUN_STATUS_IDLE",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai"]
                ]
            ],
            // Synthetic probe session that MUST be filtered out on iOS
            "cid-synthetic-probe": [
                "summary": "iOS Connect-RPC Handshake Confirmation",
                "stepCount": 1,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T08:59:00.000000000Z",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": "file:///Users/dev/iOSAntigravity"]
                ]
            ],
            // Running Cloud VM session (`iOSAntigravity` -> `Cloud · venciallee/iOSAntigravity · main` with 2x2 four-dot loading indicator)
            "cid-arch-research": [
                "summary": "Antigravity iOS App Architecture Research",
                "stepCount": 3,
                "status": "CASCADE_RUN_STATUS_RUNNING",
                "lastModifiedTime": "2026-11-11T08:58:00.000000000Z",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": "file:///home/antigravity"],
                    [
                        "workspaceFolderAbsoluteUri": "file:///home/antigravity/venciallee/iOSAntigravity",
                        "gitBranch": "main"
                    ]
                ]
            ],
            // Unread completed Desktop session
            "cid-sample-review": [
                "summary": "Sample Tag Code Review",
                "stepCount": 5,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T08:50:12.481920114Z",
                "annotations": [
                    "lastUserViewTime": "2026-11-11T08:30:00.000000Z"
                ],
                "workspaces": [
                    [
                        "workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ],
            // Previously viewed idle Desktop session
            "cid-sample-tracking": [
                "summary": "Sample App AI 事件梳理",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_IDLE",
                "lastModifiedTime": "2026-11-11T07:10:00.000000000Z",
                "annotations": [
                    "lastUserViewTime": "2026-11-11T07:25:00.000000Z"
                ],
                "workspaces": [
                    [
                        "workspaceFolderAbsoluteUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ],
            // Standalone conversations (`outside-of-project` and `No Project`) that MUST unify under `Conversations`
            "cid-standalone-outside": [
                "summary": "AI Providers Connection Issues",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T06:50:00.000000000Z",
                "projectId": "outside-of-project",
                "workspaces": []
            ],
            "cid-standalone-noproj": [
                "summary": "Autojump Installation And Zsh Configuration",
                "stepCount": 2,
                "status": "CASCADE_RUN_STATUS_DONE",
                "lastModifiedTime": "2026-11-11T06:40:00.000000000Z",
                "annotations": [
                    "lastUserViewTime": "2026-11-11T07:00:00.000000Z"
                ],
                "workspaces": []
            ]
        ]

        trajectoriesByCascadeId["cid-arch-research"] = [
            [
                "stepIndex": 0,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "items": [
                        ["text": "调研 Antigravity iOS App 与 PC language_server 的实时同步架构"]
                    ]
                ]
            ],
            [
                "stepIndex": 1,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_IN_PROGRESS",
                "plannerResponse": [
                    "response": "正在通过 JetboxSubscribeToSummaries 与 ProjectUpdatesStream 同步全部项目会话..."
                ]
            ]
        ]

        trajectoriesByCascadeId["cid-sample-review"] = [
            [
                "stepIndex": 0,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "userResponse": "",
                    "items": [
                        ["text": "请帮我 Review Sample Tag 核心代码逻辑"],
                        [
                            "item": [
                                "file": [
                                    "absoluteUri": "file:///Users/dev/sample_app_ai/internal/tag/manager.go"
                                ]
                            ]
                        ]
                    ]
                ]
            ],
            [
                "stepIndex": 1,
                "type": "CORTEX_STEP_TYPE_CHECKPOINT",
                "status": "CORTEX_STEP_STATUS_DONE"
            ],
            [
                "stepIndex": 2,
                "type": "CORTEX_STEP_TYPE_VIEW_FILE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "viewFile": [
                    "absolutePathUri": "file:///Users/dev/sample_app_ai/internal/tag/manager.go",
                    "startLine": 1,
                    "endLine": 88
                ]
            ],
            [
                "stepIndex": 3,
                "type": "CORTEX_STEP_TYPE_GREP_SEARCH",
                "status": "CORTEX_STEP_STATUS_DONE",
                "grepSearch": [
                    "query": "ValidateTagPayload",
                    "searchPath": "internal/tag"
                ]
            ],
            [
                "stepIndex": 4,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "plannerResponse": [
                    "modifiedResponse": "",
                    "response": "已完成 Sample Tag 模块审查：建议在 ValidateTagPayload 增加空值保护。",
                    "thinking": "Checked manager.go and validator chain.",
                    "thinkingDuration": "5.2s"
                ]
            ]
        ]

        trajectoriesByCascadeId["cid-sample-tracking"] = [
            [
                "stepIndex": 0,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "items": [
                        ["text": "梳理 Sample App AI 全链路事件上报时机"]
                    ]
                ]
            ],
            [
                "stepIndex": 1,
                "type": "CORTEX_STEP_TYPE_NOTIFY_USER",
                "status": "CORTEX_STEP_STATUS_DONE",
                "notifyUser": [
                    "notificationContent": "已整理完冷启动、会话切换与异常捕获三处核心埋点。"
                ]
            ]
        ]
    }

    /// Simulates a new message sent from Antigravity Desktop (PC) while iOS is viewing the conversation.
    func injectPCMessage(cascadeId: String, userText: String, assistantReply: String, files: [[String: Any]] = []) {
        lock.lock()
        defer { lock.unlock() }
        var steps = trajectoriesByCascadeId[cascadeId] ?? []
        let baseIdx = steps.count
        steps.append([
            "stepIndex": baseIdx,
            "type": "CORTEX_STEP_TYPE_USER_INPUT",
            "status": "CORTEX_STEP_STATUS_DONE",
            "attachedMedia": files,
            "userInput": [
                "items": [["text": userText]]
            ]
        ])
        steps.append([
            "stepIndex": baseIdx + 1,
            "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
            "status": "CORTEX_STEP_STATUS_DONE",
            "plannerResponse": [
                "modifiedResponse": "",
                "response": assistantReply
            ]
        ])
        trajectoriesByCascadeId[cascadeId] = steps
        if var summary = summariesMap[cascadeId] {
            summary["stepCount"] = steps.count
            summary["status"] = "CASCADE_RUN_STATUS_DONE"
            summary["lastModifiedTime"] = nextLiveModifiedTime()
            summariesMap[cascadeId] = summary
        }
    }

    /// Replaces what a conversation holds. `status` is the short name, e.g. "WAITING_FOR_USER".
    func setSteps(_ steps: [[String: Any]], status: String, cascadeId: String) {
        lock.lock()
        defer { lock.unlock() }
        let numbered = steps.enumerated().map { index, step in step.merging(["stepIndex": index]) { _, new in new } }
        trajectoriesByCascadeId[cascadeId] = numbered
        summariesMap[cascadeId]?.merge([
            "stepCount": numbered.count,
            "status": "CASCADE_RUN_STATUS_\(status)",
            "lastModifiedTime": nextLiveModifiedTime(),
        ]) { _, new in new }
    }

    /// Automations the computer already has.
    func setSidecars(_ sidecars: [[String: Any]]) {
        lock.lock()
        savedSidecars = sidecars
        lock.unlock()
    }

    /// Simulates an outside-workspace permission waiting gate (e.g. listDirectory + requestedInteraction.permission).
    func injectWaitingPermissionStep(cascadeId: String) -> Int {
        lock.lock()
        defer { lock.unlock() }
        var steps = trajectoriesByCascadeId[cascadeId] ?? []
        let waitingIdx = steps.count
        steps.append([
            "stepIndex": waitingIdx,
            "type": "CORTEX_STEP_TYPE_LIST_DIRECTORY",
            "status": "CORTEX_STEP_STATUS_WAITING",
            "listDirectory": [
                "directoryPathUri": "file:///Users/dev/external-workspace"
            ],
            "requestedInteraction": [
                "permission": [
                    "action": "list_dir",
                    "target": "/Users/dev/external-workspace",
                    "suggestedPersistPattern": "/Users/dev/external-workspace/*",
                    "reason": "Outside current workspace"
                ]
            ]
        ])
        trajectoriesByCascadeId[cascadeId] = steps
        if var summary = summariesMap[cascadeId] {
            summary["stepCount"] = steps.count
            summary["status"] = "CASCADE_RUN_STATUS_WAITING_FOR_USER"
            summary["lastModifiedTime"] = nextLiveModifiedTime()
            summariesMap[cascadeId] = summary
        }
        return waitingIdx
    }

    private func acceptLoop() {
        while true {
            var clientAddr = sockaddr_in()
            var clientLen = socklen_t(MemoryLayout<sockaddr_in>.size)
            let clientFD = withUnsafeMutablePointer(to: &clientAddr) { ptr in
                ptr.withMemoryRebound(to: sockaddr.self, capacity: 1) { sockPtr in
                    Darwin.accept(listenFD, sockPtr, &clientLen)
                }
            }
            if clientFD < 0 {
                lock.lock()
                let stopped = isStopped
                lock.unlock()
                if stopped { break }
                continue
            }
            var yes: Int32 = 1
            _ = Darwin.setsockopt(clientFD, SOL_SOCKET, SO_NOSIGPIPE, &yes, socklen_t(MemoryLayout<Int32>.size))
            var recvTimeout = timeval(tv_sec: 5, tv_usec: 0)
            _ = Darwin.setsockopt(clientFD, SOL_SOCKET, SO_RCVTIMEO, &recvTimeout, socklen_t(MemoryLayout<timeval>.size))
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                self?.handleClient(clientFD)
            }
        }
    }

    private func handleClient(_ fd: Int32) {
        defer { Darwin.close(fd) }

        var rawData = Data()
        var buffer = [UInt8](repeating: 0, count: 8192)
        let headerSeparator = Data("\r\n\r\n".utf8)
        var headerEndIndex: Int?
        var expectedBodyBytes = 0

        while true {
            let n = Darwin.recv(fd, &buffer, buffer.count, 0)
            if n <= 0 { break }
            rawData.append(contentsOf: buffer.prefix(n))

            if headerEndIndex == nil, let range = rawData.range(of: headerSeparator) {
                headerEndIndex = range.upperBound
                let headerString = String(decoding: rawData[..<range.lowerBound], as: UTF8.self)
                for line in headerString.split(separator: "\r\n") {
                    if line.lowercased().hasPrefix("content-length:") {
                        let val = line.dropFirst("content-length:".count).trimmingCharacters(in: .whitespaces)
                        expectedBodyBytes = Int(val) ?? 0
                    }
                }
            }

            if let endIdx = headerEndIndex, rawData.count >= endIdx + expectedBodyBytes {
                break
            }
        }

        guard let bodyStart = headerEndIndex else { return }
        let headerText = String(decoding: rawData[..<(bodyStart - 4)], as: UTF8.self)
        let firstLine = headerText.split(separator: "\r\n").first ?? ""
        let parts = firstLine.split(separator: " ")
        let path = parts.count >= 2 ? String(parts[1]) : "/"
        let bodyData = rawData.subdata(in: bodyStart..<min(rawData.count, bodyStart + expectedBodyBytes))

        lock.lock()
        let pushesGrowingReply = streamsGrowingReply
        let pushesSummaryUpdates = streamsSummaryUpdates
        lock.unlock()
        if pushesGrowingReply, path.hasSuffix("/StreamAgentStateUpdates") {
            pushGrowingReply(to: fd, bodyData: bodyData)
            return
        }
        if pushesSummaryUpdates, path.hasSuffix("/JetboxSubscribeToSummaries") {
            pushSummaryUpdates(to: fd)
            return
        }

        let (statusCode, contentType, responseBody) = routeRequest(path: path, bodyData: bodyData)
        lock.lock()
        recordRequest(path: path, bodyData: bodyData, statusCode: statusCode, responseBody: responseBody)
        lock.unlock()
        var headerLines = "HTTP/1.1 \(statusCode) OK\r\n"
        headerLines += "Content-Type: \(contentType)\r\n"
        headerLines += "Content-Length: \(responseBody.count)\r\n"
        headerLines += "Connection: close\r\n\r\n"

        var out = Data(headerLines.utf8)
        out.append(responseBody)
        sendAll(out, to: fd)
    }

    /// False once the client has closed the connection.
    @discardableResult
    private func sendAll(_ data: Data, to fd: Int32) -> Bool {
        data.withUnsafeBytes { rawBuf in
            guard let base = rawBuf.baseAddress else { return true }
            var sent = 0
            while sent < data.count {
                let written = Darwin.send(fd, base.advanced(by: sent), data.count - sent, 0)
                if written <= 0 { return false }
                sent += written
            }
            return true
        }
    }

    private func streamRequest(in bodyData: Data) -> [String: Any] {
        var requestJson = bodyData
        if requestJson.count >= 5, requestJson[requestJson.startIndex] <= 0x01 {
            requestJson = requestJson.dropFirst(5)
        }
        return (try? JSONSerialization.jsonObject(with: requestJson) as? [String: Any]) ?? [:]
    }

    private func streamConversationId(in bodyData: Data) -> String {
        let request = streamRequest(in: bodyData)
        return (request["conversationId"] as? String) ?? (request["cascadeId"] as? String) ?? ""
    }

    /// The steps a request asks for. A negative start counts from the end; without bounds only the last `tail` go out.
    private func requestedSteps(in bodyData: Data, count: Int, tail: Int) -> Range<Int> {
        let bounds = streamRequest(in: bodyData)["initialStepsPageBounds"] as? [String: Any]
        let start = (bounds?["startIndex"] as? Int) ?? -tail
        let lower = min(max(start < 0 ? count + start : start, 0), count)
        let upper = min((bounds?["endIndexExclusive"] as? Int) ?? count, count)
        return lower..<max(lower, upper)
    }

    private func agentStateFrame(
        cid: String,
        status: String,
        steps: [[String: Any]],
        range: Range<Int>? = nil
    ) -> Data {
        let sent = Array(range ?? steps.indices)
        let update: [String: Any] = [
            "update": [
                "conversationId": cid,
                "status": status,
                "mainTrajectoryUpdate": [
                    "stepsUpdate": [
                        "indices": sent,
                        "totalLength": steps.count,
                        "steps": sent.map { steps[$0] }
                    ]
                ]
            ]
        ]
        return connectFrame(update)
    }

    private func connectFrame(_ message: [String: Any]) -> Data {
        let jsonBytes = (try? JSONSerialization.data(withJSONObject: message)) ?? Data("{}".utf8)
        var frame = Data([0x00])
        var lenBE = UInt32(jsonBytes.count).bigEndian
        withUnsafeBytes(of: &lenBE) { frame.append(contentsOf: $0) }
        frame.append(jsonBytes)
        return frame
    }

    /// Both helpers return false once the client has closed the connection.
    private func openPushStream(to fd: Int32) -> Bool {
        let head = "HTTP/1.1 200 OK\r\nContent-Type: application/connect+json\r\n"
            + "Transfer-Encoding: chunked\r\nConnection: close\r\n\r\n"
        return sendAll(Data(head.utf8), to: fd)
    }

    private func push(_ frame: Data, to fd: Int32) -> Bool {
        var chunk = Data((String(frame.count, radix: 16) + "\r\n").utf8)
        chunk.append(frame)
        chunk.append(Data("\r\n".utf8))
        return sendAll(chunk, to: fd)
    }

    private func pushSummaryUpdates(to fd: Int32) {
        guard openPushStream(to: fd) else { return }
        let cid = "cid-sample-tracking"
        while true {
            lock.lock()
            let stopped = isStopped
            summaryPushes += 1
            let isRunning = summaryPushes % 2 == 1
            if var summary = summariesMap[cid] {
                if isRunning {
                    var steps = trajectoriesByCascadeId[cid] ?? []
                    steps.append([
                        "stepIndex": steps.count,
                        "type": "CORTEX_STEP_TYPE_VIEW_FILE",
                        "status": "CORTEX_STEP_STATUS_DONE",
                        "viewFile": ["absolutePathUri": "file:///Users/dev/sample_app_ai/file\(steps.count).go", "startLine": 1, "endLine": 40]
                    ])
                    trajectoriesByCascadeId[cid] = steps
                    summary["stepCount"] = steps.count
                }
                summary["status"] = isRunning ? "CASCADE_RUN_STATUS_RUNNING" : "CASCADE_RUN_STATUS_IDLE"
                summary["lastModifiedTime"] = nextLiveModifiedTime()
                summariesMap[cid] = summary
            }
            let frame = connectFrame(["updates": summariesMap, "deletes": []])
            lock.unlock()
            guard !stopped, push(frame, to: fd) else { return }
            usleep(400_000)
        }
    }

    private func pushGrowingReply(to fd: Int32, bodyData: Data) {
        let cid = streamConversationId(in: bodyData)
        guard openPushStream(to: fd) else { return }
        lock.lock()
        let settledSteps = stepsBeforeGrowingReply[cid] ?? trajectoriesByCascadeId[cid] ?? []
        stepsBeforeGrowingReply[cid] = settledSteps
        lock.unlock()
        var pushCount = 0
        while true {
            pushCount += 1
            let isRunning = pushCount % 2 == 1
            let status = isRunning ? "CASCADE_RUN_STATUS_RUNNING" : "CASCADE_RUN_STATUS_IDLE"
            let stepStatus = isRunning ? "CORTEX_STEP_STATUS_IN_PROGRESS" : "CORTEX_STEP_STATUS_DONE"
            let reply = "Streaming reply" + String(repeating: " word", count: pushCount % 60)
            var steps = settledSteps
            steps.append([
                "stepIndex": settledSteps.count,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": ["items": [["text": "Keep going"]]]
            ])
            steps.append([
                "stepIndex": settledSteps.count + 1,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": stepStatus,
                "plannerResponse": ["response": reply]
            ])
            lock.lock()
            let stopped = isStopped
            trajectoriesByCascadeId[cid] = steps
            if var summary = summariesMap[cid] {
                summary["stepCount"] = steps.count
                summary["status"] = status
                summary["lastModifiedTime"] = nextLiveModifiedTime()
                summariesMap[cid] = summary
            }
            lock.unlock()
            if stopped { return }
            guard push(agentStateFrame(cid: cid, status: status, steps: steps), to: fd) else { return }
            usleep(400_000)
        }
    }

    static let relayInstanceId = "a1b2c3d4-0001-4000-8000-000000000001"

    /// The same computer behind Google's relay: `ProxyCommand` carries each request, and a 401 of its own means that
    /// the Google sign-in is no longer accepted. Live updates and Antigravity Cloud aren't there (404).
    private func routeRelayRequest(path: String, bodyData: Data) -> (Int, String, Data) {
        let address = path.prefix { $0 != "?" }
        let answer: [Any]
        if address.hasSuffix(".ApiService/ListInstances") {
            let lastSeen = [Int(Date().timeIntervalSince1970), 0]
            answer = [[[Self.relayInstanceId, ["MacBook-Pro-Live", "2.38.0", 1], 1, lastSeen] as [Any]], 5]
        } else if address.hasSuffix(".ApiService/ProxyCommand") {
            guard let command = try? JSONSerialization.jsonObject(with: bodyData) as? [Any],
                  command.count > 2,
                  let innerPath = command[1] as? String else {
                return (400, "application/json", Data("{}".utf8))
            }
            let innerBody = (command[2] as? String).flatMap { Data(base64Encoded: $0) } ?? Data()
            let (statusCode, contentType, body) = routeRequest(path: innerPath, bodyData: innerBody)
            lock.lock()
            recordRequest(path: innerPath, bodyData: innerBody, statusCode: statusCode, responseBody: body)
            lock.unlock()
            if statusCode == 401 { return (statusCode, contentType, body) }
            answer = [body.base64EncodedString(), [["content-type", contentType]]]
        } else {
            lock.lock()
            let isRefusing = isRefusingFileReads && address.hasSuffix("/ReadFile")
            lock.unlock()
            return (isRefusing ? 401 : 404, "application/json", Data("{}".utf8))
        }
        let json = (try? JSONSerialization.data(withJSONObject: answer)) ?? Data("[]".utf8)
        return (200, "application/json+protobuf; charset=utf-8", Data(")]}'\n".utf8) + json)
    }

    private func routeRequest(path: String, bodyData: Data) -> (Int, String, Data) {
        if path.hasSuffix("/GetWorkspaceInfos") || path.hasSuffix("/GetAllCascadeTrajectories") {
            waitWhileHandshakePaused()
        }
        lock.lock()
        let isOffline = simulatedOffline
        let isListFailing = isConversationListFailing
        let areModelsFailing = isModelListFailing
        let areBranchesFailing = areBranchesFailing
        let branchNames = branchNames
        let isRefusingMessages = isRefusingMessages
        lock.unlock()
        if isOffline {
            return (503, "application/json", Data("{\"error\":\"Antigravity Desktop is offline\"}".utf8))
        }
        if let answer = answerOfItsOwn(to: path.split(separator: "/").last.map(String.init) ?? path) {
            return answer
        }
        if isRefusingMessages, path.hasSuffix("/SendUserCascadeMessage") {
            return (400, "application/json", Data("{\"error\":\"The message was refused\"}".utf8))
        }
        if isListFailing, path.hasSuffix("/GetAllCascadeTrajectories") || path.hasSuffix("/JetboxSubscribeToSummaries") {
            return (500, "application/json", Data("{\"error\":\"The conversation list is not available\"}".utf8))
        }
        let modelMethods = ["/GetCascadeModelConfigData", "/GetCascadeModelConfigs", "/GetAvailableModels"]
        if areModelsFailing, modelMethods.contains(where: path.hasSuffix) {
            return (500, "application/json", Data("{\"error\":\"The models are not available\"}".utf8))
        }
        if areBranchesFailing, path.hasSuffix("/GetRepoInfos") {
            return (500, "application/json", Data("{\"error\":\"The branches are not available\"}".utf8))
        }
        if path.hasPrefix("/$rpc/") {
            return routeRelayRequest(path: path, bodyData: bodyData)
        }

        // A real host has no such method (`specs/upstream-rpc-catalog.json`): it takes `ManageSidecar`.
        if path.hasSuffix("/CreateAutomation") {
            return (404, "application/json", Data("{\"code\":\"unimplemented\",\"message\":\"unknown method CreateAutomation\"}".utf8))
        }

        let jsonBody = (try? JSONSerialization.jsonObject(with: bodyData) as? [String: Any]) ?? [:]

        if let method = path.split(separator: "/").last.map(String.init), Self.fileReadMethods.contains(method) {
            lock.lock()
            let isRefusing = isRefusingFileReads
            let list = method == "GetArtifactSnapshots" ? artifacts : nil
            let file = method == "ReadFile" ? (jsonBody["uri"] as? String).flatMap { filesByUri[$0] } : nil
            lock.unlock()
            if isRefusing {
                return (401, "application/json", Data(#"{"code":"unauthenticated","message":"unauthenticated"}"#.utf8))
            }
            if let list {
                let snapshots = list.names.map { ["artifactName": $0, "artifactAbsoluteUri": "file:///demo/brain/\($0)"] }
                let answer = list.status == 200 ? ["artifactSnapshots": snapshots] : [:]
                return (list.status, "application/json", (try? JSONSerialization.data(withJSONObject: answer)) ?? Data())
            }
            if let file {
                let answer: [String: Any] = [
                    "content": file.base64EncodedString(), "encoding": "base64", "truncated": false
                ]
                return (200, "application/json", (try? JSONSerialization.data(withJSONObject: answer)) ?? Data())
            }
        }

        // The KMP client asks for steps as binary protobuf first. This mock only speaks JSON, so it
        // answers the way a JSON-only Desktop does: 415. The app then records proto as unsupported for
        // this host and retries with JSON. Answering 200 with an empty JSON body (Batch #40) decoded as
        // "no steps", so a long thread kept showing "Syncing latest messages..." forever.
        if path.hasSuffix("/GetCascadeTrajectorySteps"),
           !bodyData.isEmpty,
           (try? JSONSerialization.jsonObject(with: bodyData)) == nil {
            return (415, "text/plain", Data("unsupported media type: application/proto".utf8))
        }

        if path.hasSuffix("/JetboxSubscribeToSummaries") {
            lock.lock()
            let payloadDict: [String: Any] = ["updates": summariesMap, "deletes": []]
            lock.unlock()
            let jsonBytes = (try? JSONSerialization.data(withJSONObject: payloadDict)) ?? Data("{}".utf8)
            var frame = Data([0x00])
            var lenBE = UInt32(jsonBytes.count).bigEndian
            withUnsafeBytes(of: &lenBE) { frame.append(contentsOf: $0) }
            frame.append(jsonBytes)
            frame.append(contentsOf: [0x02, 0x00, 0x00, 0x00, 0x02])
            frame.append(contentsOf: "{}".utf8)
            return (200, "application/connect+json", frame)
        }

        // A real Desktop answers StreamAgentStateUpdates with a snapshot of the conversation's steps.
        // This mock used to answer `200 {"ok":true}`, which is not a Connect frame, so every stream
        // ended with nothing. After three such streams the app stopped streaming and, with the chat
        // idle, never fetched again: in Batch #43 the long-thread replies injected after approval
        // never arrived. Send one snapshot frame and end the stream, as Desktop does on open.
        if path.hasSuffix("/StreamAgentStateUpdates") {
            let cid = streamConversationId(in: bodyData)
            lock.lock()
            let steps = trajectoriesByCascadeId[cid] ?? []
            let runStatus = (summariesMap[cid]?["status"] as? String) ?? "CASCADE_RUN_STATUS_IDLE"
            let tail = streamedTailByCascadeId[cid]
            lock.unlock()
            let range = tail.map { requestedSteps(in: bodyData, count: steps.count, tail: $0) }
            var frame = cid.isEmpty ? Data() : agentStateFrame(cid: cid, status: runStatus, steps: steps, range: range)
            frame.append(contentsOf: [0x02, 0x00, 0x00, 0x00, 0x02])
            frame.append(contentsOf: "{}".utf8)
            return (200, "application/connect+json", frame)
        }

        lock.lock()
        defer { lock.unlock() }

        let responseDict: [String: Any]
        if path.hasSuffix("/GetWorkspaceInfos") {
            responseDict = [
                "workspaceInfos": [
                    [
                        "workspaceUri": "file:///Users/dev/iOSAntigravity",
                        "gitBranch": "main"
                    ],
                    [
                        "workspaceUri": "file:///Users/dev/sample_app_ai",
                        "gitBranch": "main"
                    ]
                ]
            ]
        } else if let branchNames, path.hasSuffix("/GetRepoInfos") {
            let uris = (jsonBody["repoUris"] as? [String]) ?? ["file:///Users/dev/sample_app_ai"]
            responseDict = [
                "repos": uris.map { uri in
                    ["repoUri": uri, "branches": branchNames.map { ["name": $0, "isCurrentBranch": $0 == "main"] }]
                }
            ]
        } else if path.hasSuffix("/GetUserStatus") {
            responseDict = [
                "serverInfo": ["version": desktopVersion],
                "userStatus": [
                    "name": "Vencial Lee",
                    "email": "venciallee@gmail.com",
                    "userTier": ["name": "Google AI Ultra"]
                ]
            ]
        } else if path.hasSuffix("/GetAllCascadeTrajectories") {
            responseDict = ["trajectorySummaries": summariesMap]
        } else if path.hasSuffix("/GetCascadeTrajectorySteps") {
            let cid = (jsonBody["cascadeId"] as? String) ?? ""
            let allSteps = trajectoriesByCascadeId[cid] ?? []
            let startIdx = max(0, (jsonBody["startIndex"] as? Int) ?? 0)
            let endIdx = min(allSteps.count, max(startIdx, (jsonBody["endIndex"] as? Int) ?? allSteps.count))
            let slice = startIdx < endIdx ? Array(allSteps[startIdx..<endIdx]) : []
            responseDict = ["steps": slice]
        } else if path.hasSuffix("/GetAllPlugins") {
            let errData = Data("{\"code\":\"unimplemented\",\"message\":\"GetAllPlugins not implemented\"}".utf8)
            return (404, "application/json", errData)
        } else if userSkills != nil, path.hasSuffix("/GetSlashCommands") {
            responseDict = ["commands": []]
        } else if let userSkills, path.hasSuffix("/GetAllSkills") {
            responseDict = [
                "skills": userSkills.map { name in
                    [
                        "name": name,
                        "description": "A skill of the user",
                        "path": "/Users/dev/.gemini/config/skills/\(name)/SKILL.md",
                        "customizationScope": "CUSTOMIZATION_SCOPE_GLOBAL"
                    ]
                }
            ]
        } else if path.hasSuffix("/GetCustomizationsCatalog") {
            responseDict = [
                "skills": [
                    [
                        "name": "go-testing",
                        "description": "Table-driven Go tests",
                        "scope": "Workspace",
                        "isEnabled": true
                    ],
                    [
                        "name": "hidden-skill",
                        "description": "Disabled skill",
                        "scope": "Workspace",
                        "isEnabled": false
                    ]
                ],
                "rules": [
                    [
                        "name": "AGENTS.md",
                        "scope": "Workspace",
                        "preview": "Simple and safe rules",
                        "isActive": true
                    ]
                ],
                "plugins": [
                    [
                        "id": "plugin-github",
                        "name": "GitHub",
                        "provider": "GitHub",
                        "description": "PRs & Issues",
                        "isInstalled": true,
                        "isEnabled": true
                    ]
                ]
            ]
        } else if path.hasSuffix("/SearchFiles") {
            let errData = Data("{\"code\":\"unimplemented\",\"message\":\"SearchFiles not implemented\"}".utf8)
            return (404, "application/json", errData)
        } else if path.hasSuffix("/SearchWorkspaceFiles") {
            let query = ((jsonBody["query"] as? String) ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let wsUri = ((jsonBody["workspaceUri"] as? String) ?? "file:///Users/dev/sample_app_ai").trimmingCharacters(in: .whitespacesAndNewlines)
            searchWorkspaceFilesRequests.append(["query": query, "workspaceUri": wsUri])
            if searchWorkspaceFilesServerError {
                let errData = Data("{\"code\":\"internal\",\"message\":\"workspace index unavailable\"}".utf8)
                return (500, "application/json", errData)
            }
            if searchWorkspaceFilesUnsupported {
                let errData = Data("{\"code\":\"unimplemented\",\"message\":\"SearchWorkspaceFiles not implemented\"}".utf8)
                return (404, "application/json", errData)
            }
            if wsUri.hasPrefix("cloud://") {
                responseDict = ["recentFiles": [], "files": []]
            } else {
                let baseWs = wsUri.isEmpty ? "file:///Users/dev/sample_app_ai" : wsUri.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                let allFiles: [[String: Any]] = [
                    [
                        "path": "internal/tag/manager.go",
                        "displayName": "manager.go",
                        "uri": "\(baseWs)/internal/tag/manager.go",
                        "isDirectory": false,
                        "isRecent": true
                    ],
                    [
                        "path": "README.md",
                        "displayName": "README.md",
                        "uri": "\(baseWs)/README.md",
                        "isDirectory": false,
                        "isRecent": false
                    ],
                    [
                        "path": "internal/tag/",
                        "displayName": "tag/",
                        "uri": "\(baseWs)/internal/tag/",
                        "isDirectory": true,
                        "isRecent": false
                    ]
                ]
                let qLower = query.lowercased()
                let matched = allFiles.filter { entry in
                    guard !qLower.isEmpty else { return true }
                    let p = (entry["path"] as? String ?? "").lowercased()
                    let d = (entry["displayName"] as? String ?? "").lowercased()
                    return p.contains(qLower) || d.contains(qLower)
                }
                responseDict = [
                    "recentFiles": matched.filter { ($0["isRecent"] as? Bool) == true },
                    "files": matched.filter { ($0["isRecent"] as? Bool) != true }
                ]
            }
        } else if path.hasSuffix("/ListAutomations") {
            automationsRefreshCount += 1
            responseDict = ["automations": []]
        } else if path.hasSuffix("/GetSidecars") {
            automationsRefreshCount += 1
            responseDict = ["sidecars": savedSidecars]
        } else if path.hasSuffix("/GetSidecarEvents") {
            responseDict = ["events": []]
        } else if path.hasSuffix("/ManageSidecar") {
            let sid = (jsonBody["sidecarId"] as? String) ?? "auto-mock"
            applyManageSidecar(jsonBody, sidecarId: sid)
            if isRefusingToEnableSidecars, jsonBody["action"] as? String == "SIDECAR_ACTION_ENABLE" {
                return (500, "application/json", Data(#"{"code":"internal","message":"sidecar is busy"}"#.utf8))
            }
            responseDict = ["sidecarId": sid, "ok": true]
        } else if path.hasSuffix("/StartCascade") {
            createdCounter += 1
            // Real Desktop cascade ids are UUIDs and never repeat. A per-server token keeps ids unique
            // across tests: the app's on-disk projection cache survives relaunches, and in Batch #38 the
            // `cid-live-created-1` that testComposeFAB made in the Cloud project was reused by the next
            // test's new local chat, which then rendered as a Cloud session (header iOSAntigravity,
            // no file search for `@read`).
            let newId = "cid-live-created-\(cascadeIdRunToken)-\(createdCounter)"
            let wsUris = (jsonBody["workspaceUris"] as? [String]) ?? ["file:///Users/dev/sample_app_ai"]
            let wsUri = wsUris.first ?? "file:///Users/dev/sample_app_ai"
            summariesMap[newId] = [
                "summary": "New Conversation",
                "stepCount": 0,
                "status": "CASCADE_RUN_STATUS_IDLE",
                "lastModifiedTime": "2026-11-11T09:00:00.000000000Z",
                "workspaces": [
                    ["workspaceFolderAbsoluteUri": wsUri, "gitBranch": "main"]
                ]
            ]
            trajectoriesByCascadeId[newId] = []
            responseDict = ["cascadeId": newId]
        } else if path.hasSuffix("/SendUserCascadeMessage") {
            let cid = (jsonBody["cascadeId"] as? String) ?? ""
            if let rawStr = String(data: bodyData, encoding: .utf8) {
                recordedSentMessageBodies.append(rawStr)
            }
            let incomingItems = (jsonBody["items"] as? [[String: Any]]) ?? []
            var promptText = (jsonBody["userResponse"] as? String) ?? ""
            if promptText.isEmpty,
               let firstText = incomingItems.first?["text"] as? String {
                promptText = firstText
            }
            let storedItems: [[String: Any]] = incomingItems.isEmpty ? [["text": promptText]] : incomingItems
            var steps = trajectoriesByCascadeId[cid] ?? []
            let baseIdx = steps.count
            steps.append([
                "stepIndex": baseIdx,
                "type": "CORTEX_STEP_TYPE_USER_INPUT",
                "status": "CORTEX_STEP_STATUS_DONE",
                "userInput": [
                    "userResponse": promptText,
                    "items": storedItems
                ]
            ])
            steps.append([
                "stepIndex": baseIdx + 1,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "plannerResponse": [
                    "modifiedResponse": "",
                    "response": "收到来自 iOS 真模拟器的实时指令，已同步至 Desktop。"
                ]
            ])
            trajectoriesByCascadeId[cid] = steps
            if var summary = summariesMap[cid] {
                summary["summary"] = String(promptText.prefix(40))
                summary["stepCount"] = steps.count
                summary["status"] = "CASCADE_RUN_STATUS_DONE"
                summariesMap[cid] = summary
            }
            responseDict = ["ok": true]
        } else if path.hasSuffix("/GetRevertPreview") {
            responseDict = [
                "codeEditPreviews": [
                    ["fileUri": "file:///Users/dev/sample_app_ai/manager.go", "actionType": "CODE_REVERT_ACTION_TYPE_MODIFY"]
                ]
            ]
        } else if path.hasSuffix("/RecordAnalyticsEvent") {
            let eventName = (jsonBody["eventName"] as? String) ?? ""
            let extra = (jsonBody["extra"] as? [String: String]) ?? [:]
            var entry = extra
            entry["eventName"] = eventName
            recordedFeedbackEvents.append(entry)
            responseDict = ["ok": true]
        } else if path.hasSuffix("/HandleCascadeUserInteraction") {
            let interaction = (jsonBody["interaction"] as? [String: Any]) ?? [:]
            let cid = (interaction["trajectoryId"] as? String) ?? ""
            let targetIdx = (interaction["stepIndex"] as? Int) ?? -1
            var steps = trajectoriesByCascadeId[cid] ?? []
            if targetIdx >= 0 && targetIdx < steps.count {
                steps[targetIdx]["status"] = "CORTEX_STEP_STATUS_DONE"
            }
            steps.append([
                "stepIndex": steps.count,
                "type": "CORTEX_STEP_TYPE_PLANNER_RESPONSE",
                "status": "CORTEX_STEP_STATUS_DONE",
                "plannerResponse": [
                    "response": "权限已批准，继续执行目录扫描。"
                ]
            ])
            trajectoriesByCascadeId[cid] = steps
            if var summary = summariesMap[cid] {
                summary["stepCount"] = steps.count
                summary["status"] = "CASCADE_RUN_STATUS_DONE"
                summary["lastModifiedTime"] = nextLiveModifiedTime()
                summariesMap[cid] = summary
            }
            approvalRequests += 1
            if dropsAfterNextApproval {
                dropsAfterNextApproval = false
                simulatedOffline = true
                return (503, "application/json", Data("{\"error\":\"Antigravity Desktop is offline\"}".utf8))
            }
            responseDict = ["accepted": true]
        } else {
            responseDict = ["ok": true]
        }

        let data = (try? JSONSerialization.data(withJSONObject: responseDict)) ?? Data("{}".utf8)
        return (200, "application/json", data)
    }
}

@MainActor
final class AntigravityInteractiveUITests: XCTestCase {

    /// CI diagnostics: Batch E2E only exposes the text log, so dump the foreground app's
    /// accessibility hierarchy once per test at the first recorded failure. This turns a bare
    /// "No matches found" into the identifiers that were actually on screen.
    /// `record(_:)` is nonisolated, so this flag is too; XCTest calls it on the main thread.
    /// Up to three dumps per test: later failures in the same test (with continueAfterFailure)
    /// often have a different cause than the first one.
    nonisolated(unsafe) private var hierarchyDumpsForCurrentTest = 0

    override func setUp() {
        super.setUp()
        hierarchyDumpsForCurrentTest = 0
    }

    override func record(_ issue: XCTIssue) {
        if hierarchyDumpsForCurrentTest < 3 {
            hierarchyDumpsForCurrentTest += 1
            // Only Sendable values cross into the main-actor closure (Swift 6 region isolation).
            let header = "=== [UITEST-HIERARCHY] \(name) — failure #\(hierarchyDumpsForCurrentTest): \(issue.compactDescription) ==="
            MainActor.assumeIsolated {
                Self.dumpForegroundHierarchy(header: header)
            }
        }
        super.record(issue)
    }

    private static func dumpForegroundHierarchy(header: String) {
        let app = XCUIApplication()
        guard app.state == .runningForeground else { return }
        print(header)
        print(app.debugDescription)
        print("=== [UITEST-HIERARCHY-END] ===")
    }

    func launchLiveApp(
        serverPort: UInt16,
        hostName: String = "MacBook-Pro-Live",
        environment: [String: String] = [:],
        arguments: [String] = []
    ) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += arguments
        app.launchEnvironment.merge(environment) { _, new in new }
        app.launchEnvironment["ANTIGRAVITY_BACKEND_URL"] = "http://127.0.0.1:\(serverPort)"
        app.launchEnvironment["ANTIGRAVITY_CSRF_TOKEN"] = "uitest-csrf-token"
        app.launchEnvironment["ANTIGRAVITY_HOST_NAME"] = hostName
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launchEnvironment["ANTIGRAVITY_UITEST_RESET_STATE"] = "1"
        app.launchEnvironment["NO_PROXY"] = "127.0.0.1,localhost,::1"
        app.launchEnvironment["no_proxy"] = "127.0.0.1,localhost,::1"
        app.launch()
        return app
    }

    private func switchHomeHostScope(
        in app: XCUIApplication,
        toMenuItemTitle menuTitle: String,
        expectedProjectScopeValue: String? = nil
    ) {
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(hostPill.waitForExistence(timeout: 6), "Home host-switcher-pill must exist")
        hostPill.tap()
        let option = app.buttons[menuTitle].firstMatch
        XCTAssertTrue(option.waitForExistence(timeout: 5), "Host switcher menu must expose '\(menuTitle)'")
        option.tap()
        if let expectedProjectScopeValue {
            let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
            XCTAssertTrue(
                waitUntilCondition(timeout: 6) {
                    (projectSelector.value as? String) == expectedProjectScopeValue
                },
                "Home project selector must settle to scope '\(expectedProjectScopeValue)' after selecting '\(menuTitle)'"
            )
        } else {
            RunLoop.current.run(until: Date().addingTimeInterval(0.45))
        }
    }

    func focusComposerInput(_ input: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<3 {
            input.tap()
            if waitUntilCondition(timeout: 1.5, predicate: {
                app.keyboards.firstMatch.exists && app.keyboards.firstMatch.frame.height > 40
            }) {
                return
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        }
    }

    func dismissSpringboardAlerts(
        maxRounds: Int = 3,
        firstAlertTimeout: TimeInterval = 10.0,
        subsequentTimeout: TimeInterval = 6.0
    ) {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for round in 0..<maxRounds {
            let timeout = round == 0 ? firstAlertTimeout : subsequentTimeout
            let alert = springboard.alerts.firstMatch
            guard alert.waitForExistence(timeout: timeout) else { break }
            let allowButton = alert.buttons["Allow"].firstMatch
            let okButton = alert.buttons["OK"].firstMatch
            if allowButton.exists {
                allowButton.tap()
            } else if okButton.exists {
                okButton.tap()
            } else if alert.buttons.count > 0 {
                alert.buttons.element(boundBy: alert.buttons.count - 1).tap()
            }
            // Wait until SpringBoard finishes dismissing the alert animation before continuing.
            let dismissDeadline = Date().addingTimeInterval(4.0)
            while alert.exists && Date() < dismissDeadline {
                RunLoop.current.run(until: Date().addingTimeInterval(0.2))
            }
        }
    }

    /// Domain: Agents Home (`UE01`) + Cascade Chat (`UE07`) + Real-Time PC Sync + Inline/Status Permission Gate.
    func testHomeCloudLocalBadgesAndChatRealtimeSyncAndApprovalGate() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        // 0. Verify cold launch enters the Conversations screen immediately with a single inline
        //    connecting indicator in the top host switcher pill (no duplicate connecting banner below it)
        //    instead of stalling on the Welcome screen.
        server.setHandshakePaused(true)
        defer { server.setHandshakePaused(false) }
        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(
            hostPill.waitForExistence(timeout: 6),
            "Cold launch must enter the Conversations screen immediately without blocking on the Welcome screen"
        )
        let connectingValuePredicate = NSPredicate(format: "value == %@", "Connecting")
        let connectingExpectation = XCTNSPredicateExpectation(predicate: connectingValuePredicate, object: hostPill)
        XCTAssertEqual(
            XCTWaiter.wait(for: [connectingExpectation], timeout: 6),
            .completed,
            "Host switcher pill must display the single inline connecting state while backend handshake is in progress (saw value: \(String(describing: hostPill.value)))"
        )
        XCTAssertFalse(
            app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Connecting to ")).firstMatch.exists,
            "Home screen must not display a duplicate 'Connecting to ...' pill while host switcher pill is already spinning"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["welcome-screen"].firstMatch.exists,
            "Launch/Welcome screen must not block the user while connecting"
        )
        server.setHandshakePaused(false)
        let onlineValuePredicate = NSPredicate(format: "value == %@", "Online")
        let onlineExpectation = XCTNSPredicateExpectation(predicate: onlineValuePredicate, object: hostPill)
        XCTAssertEqual(
            XCTWaiter.wait(for: [onlineExpectation], timeout: 10),
            .completed,
            "Host switcher pill must transition from Connecting to Online once handshake finishes (saw value: \(String(describing: hostPill.value)))"
        )

        // 1. Open Sidebar Drawer (`UE01B`) and verify live Desktop + Cloud sessions load, running indicator is present, and synthetic probe / 0-step placeholder are filtered out
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 8),
            "New Conversation Home must render left sidebar trigger btn-sidebar"
        )
        let heroGreeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "New Conversation Home must render hero greeting"
        )
        // v3 hero: the signed-in name moved to the eyebrow above the greeting ("Welcome back, <name>").
        let heroSubtitle = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroSubtitle].firstMatch
        XCTAssertTrue(heroSubtitle.waitForExistence(timeout: 5), "New Conversation Home must render hero eyebrow")
        let resolvedNamePredicate = NSPredicate(format: "label CONTAINS[c] %@", "Vencial")
        let resolvedNameExpectation = XCTNSPredicateExpectation(predicate: resolvedNamePredicate, object: heroSubtitle)
        XCTAssertEqual(
            XCTWaiter.wait(for: [resolvedNameExpectation], timeout: 10),
            .completed,
            "Live hero eyebrow must display the signed-in user name from GetUserStatus (saw: \(heroSubtitle.label))"
        )
        XCTAssertFalse(
            heroSubtitle.label.contains("Alex") || heroGreeting.label.contains("Alex"),
            "Live hero must never show hardcoded mock name 'Alex' (saw: \(heroSubtitle.label) / \(heroGreeting.label))"
        )
        attachScreenshot(named: "01_Live_Agents_Home")

        sidebarButton.tap()
        let reviewRow = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(
            reviewRow.waitForExistence(timeout: 12),
            "Live Desktop conversation row 'Sample Tag Code Review' must render inside Sidebar Drawer"
        )
        let archResearchRow = app.buttons["drawer-conv-cid-arch-research"]
        XCTAssertTrue(
            archResearchRow.waitForExistence(timeout: 6),
            "Cloud project conversation 'Antigravity iOS App Architecture Research' must render inside Sidebar Drawer"
        )
        let localProjectsSection = app.descendants(matching: .any)["sidebar-projects-section-local"].firstMatch
        let cloudProjectsSection = app.descendants(matching: .any)["sidebar-projects-section-cloud"].firstMatch
        // Default mode (`Group By: Project`) omits Local/Cloud headers and tags each project row with its runtime icon
        XCTAssertFalse(
            localProjectsSection.exists,
            "Default Sidebar Drawer (`Group By: Project`) must not display a 'Local' section header"
        )
        XCTAssertFalse(
            cloudProjectsSection.exists,
            "Default Sidebar Drawer (`Group By: Project`) must not display a 'Cloud' section header"
        )
        let sampleLocalHeader = app.buttons["project-header-sample_app_ai"]
        XCTAssertTrue(
            sampleLocalHeader.waitForExistence(timeout: 5),
            "Local project header 'sample_app_ai' must render inside Sidebar Drawer"
        )
        XCTAssertEqual(
            sampleLocalHeader.value as? String,
            "local",
            "Local project row must expose local runtime semantics"
        )
        let iosCloudHeader = app.buttons["project-header-iOSAntigravity"]
        XCTAssertTrue(
            iosCloudHeader.waitForExistence(timeout: 5),
            "Cloud VM project header 'iOSAntigravity' must render inside Sidebar Drawer"
        )
        XCTAssertEqual(
            iosCloudHeader.value as? String,
            "cloud",
            "Cloud project row must expose cloud runtime semantics"
        )

        // Switch `Group By` to `Local / Cloud` via Display Options and verify grouped headers + nested indentation
        let displayOptionsButton = app.buttons["btn-display-options"]
        XCTAssertTrue(displayOptionsButton.waitForExistence(timeout: 5))
        displayOptionsButton.tap()
        // v3 Display Options: `row-group-by` is an inline segmented control (Project / Host / None);
        // `Host` groups the drawer into Local (per device) and Cloud runtime sections.
        let groupByRow = app.descendants(matching: .any)[PocketIonAccessibilityID.DisplayOptions.groupByRow].firstMatch
        XCTAssertTrue(groupByRow.waitForExistence(timeout: 5), "Display Options must present inline Group by control")
        let groupByHostOption = app.buttons[PocketIonAccessibilityID.DisplayOptions.groupOption("host")]
        XCTAssertTrue(groupByHostOption.waitForExistence(timeout: 4), "Group by control must expose group-opt-host")
        groupByHostOption.tap()
        let doneButton = app.buttons["sheet-done-btn"]
        XCTAssertTrue(doneButton.waitForExistence(timeout: 5))
        doneButton.tap()

        XCTAssertTrue(
            localProjectsSection.waitForExistence(timeout: 5),
            "Grouped Sidebar Drawer (`Group By: Local / Cloud`) must display a 'Local' runtime section header"
        )
        XCTAssertTrue(
            cloudProjectsSection.waitForExistence(timeout: 5),
            "Grouped Sidebar Drawer (`Group By: Local / Cloud`) must display a 'Cloud' runtime section header"
        )
        XCTAssertLessThan(
            localProjectsSection.frame.minY,
            sampleLocalHeader.frame.minY,
            "Local section header must appear above local project rows"
        )
        XCTAssertLessThan(
            sampleLocalHeader.frame.minY,
            cloudProjectsSection.frame.minY,
            "Local project rows must appear above Cloud section header"
        )
        XCTAssertLessThan(
            cloudProjectsSection.frame.minY,
            iosCloudHeader.frame.minY,
            "Cloud section header must appear above Cloud project rows"
        )
        XCTAssertGreaterThan(
            sampleLocalHeader.frame.minX,
            localProjectsSection.frame.minX,
            "Local project row must be visually indented under the Local section header"
        )
        XCTAssertGreaterThan(
            iosCloudHeader.frame.minX,
            cloudProjectsSection.frame.minX,
            "Cloud project row must be visually indented under the Cloud section header"
        )

        // Reset Display Options back to default `Project` grouping before continuing
        displayOptionsButton.tap()
        let resetButton = app.buttons["sheet-reset-btn"]
        XCTAssertTrue(resetButton.waitForExistence(timeout: 5))
        resetButton.tap()
        XCTAssertTrue(doneButton.waitForExistence(timeout: 5))
        doneButton.tap()
        XCTAssertFalse(
            localProjectsSection.exists,
            "Resetting Display Options must return Sidebar Drawer to flat default project list"
        )
        let recentsHeader = app.buttons["project-header-Recents"]
        XCTAssertTrue(
            recentsHeader.waitForExistence(timeout: 5),
            "Standalone outside-of-project and No Project sessions must unify under 'Recents' section"
        )
        XCTAssertFalse(
            app.buttons["project-header-Conversations"].exists,
            "Legacy 'Conversations' project folder header must not appear in Sidebar Drawer"
        )
        XCTAssertFalse(
            app.buttons["project-header-outside-of-project"].exists,
            "Legacy 'outside-of-project' header must not appear in Sidebar Drawer"
        )
        XCTAssertFalse(
            app.buttons["project-header-No Project"].exists,
            "Legacy 'No Project' header must not appear in Sidebar Drawer"
        )
        let fourDotIndicator = app.descendants(matching: .any)["loading-four-dots-cid-arch-research"].firstMatch
        XCTAssertTrue(
            fourDotIndicator.waitForExistence(timeout: 5),
            "Running conversation row MUST render the active running indicator"
        )
        XCTAssertFalse(
            app.buttons["drawer-conv-cid-blank-placeholder"].exists,
            "Unused 0-step Desktop tab placeholders must not appear in Sidebar Drawer"
        )
        XCTAssertFalse(
            app.buttons["drawer-conv-cid-synthetic-probe"].exists,
            "Synthetic 'iOS Connect-RPC Handshake' probe sessions must be filtered out"
        )
        attachScreenshot(named: "01b_Live_Sidebar_Drawer")

        // 2. REAL TAP on conversation row -> MUST open CascadeChatViewController and load steps
        reviewRow.tap()

        let navTitle = app.descendants(matching: .any)["chat-nav-title"].firstMatch
        XCTAssertTrue(
            navTitle.waitForExistence(timeout: 6),
            "Tapping a conversation row in Sidebar Drawer MUST navigate to CascadeChatViewController"
        )
        XCTAssertTrue(navTitle.label.contains("Sample Tag Code Review"))
        let localHostInfoButton = app.buttons["btn-chat-header-host-info"]
        XCTAssertTrue(
            localHostInfoButton.waitForExistence(timeout: 5),
            "CascadeChatViewController must render tappable repo · branch subtitle trigger (btn-chat-header-host-info)"
        )
        XCTAssertTrue(
            localHostInfoButton.label.contains("sample_app_ai") || localHostInfoButton.label.contains("MacBook-Pro-Live"),
            "Local conversation header subtitle must advertise project/host context (got '\(localHostInfoButton.label)')"
        )
        let titleFrameBefore = navTitle.frame
        let hostInfoFrameBefore = localHostInfoButton.frame
        localHostInfoButton.tap()
        let whereItRuns = app.descendants(matching: .any)["chat-host-info-popover"].firstMatch
        XCTAssertTrue(whereItRuns.waitForExistence(timeout: 5), "A tap must open Where it runs")
        if navTitle.exists {
            XCTAssertEqual(navTitle.frame.minY, titleFrameBefore.minY, accuracy: 1, "Opening Where it runs must not shift the conversation title")
        }
        if localHostInfoButton.exists {
            XCTAssertEqual(localHostInfoButton.frame.minX, hostInfoFrameBefore.minX, accuracy: 1, "Opening Where it runs must not shift the project/branch subtitle horizontally")
            XCTAssertEqual(localHostInfoButton.frame.minY, hostInfoFrameBefore.minY, accuracy: 1, "Opening Where it runs must not shift the project/branch subtitle vertically")
            XCTAssertEqual(localHostInfoButton.frame.height, hostInfoFrameBefore.height, accuracy: 1, "Opening Where it runs must not resize the project/branch subtitle")
        }
        XCTAssertTrue(app.staticTexts["Where it runs"].exists)
        XCTAssertTrue(app.descendants(matching: .any)["chat-host-popover-hostname"].firstMatch.exists)
        app.buttons["btn-sheet-close"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(whereItRuns, timeout: 4), "Close must close Where it runs")
        XCTAssertEqual(navTitle.frame.minY, titleFrameBefore.minY, accuracy: 1, "Closing Where it runs must keep the conversation title in place")
        XCTAssertEqual(localHostInfoButton.frame.minX, hostInfoFrameBefore.minX, accuracy: 1, "Closing Where it runs must keep the project/branch subtitle in place")
        XCTAssertEqual(localHostInfoButton.frame.minY, hostInfoFrameBefore.minY, accuracy: 1, "Closing Where it runs must keep the project/branch subtitle vertically aligned")
        XCTAssertTrue(
            app.buttons["btn-back-sessions"].waitForExistence(timeout: 5),
            "CascadeChatViewController must render top-left back button (btn-back-sessions)"
        )
        XCTAssertFalse(
            app.buttons[PocketIonAccessibilityID.Home.sidebarButton].exists,
            "CascadeChatViewController must not render sidebar drawer button (btn-sidebar)"
        )

        XCTAssertTrue(
            waitForTextContaining("请帮我 Review Sample Tag 核心代码逻辑", in: app, timeout: 6),
            "Real Desktop userInput items[].text must render inside CascadeChatViewController"
        )
        XCTAssertTrue(
            waitForTextContaining("已完成 Sample Tag 模块审查", in: app, timeout: 6),
            "Real Desktop plannerResponse must render even when modifiedResponse is empty"
        )

        // 2b. Simulate PC sending a new message while iOS is viewing this conversation -> verify iOS auto-updates in real time!
        server.injectPCMessage(
            cascadeId: "cid-sample-review",
            userText: "PC 端新增的实时追问消息：请补充单元测试",
            assistantReply: "已为您补充 ValidateTagPayload 的边界单元测试。"
        )
        XCTAssertTrue(
            waitForTextContaining("PC 端新增的实时追问消息：请补充单元测试", in: app, timeout: 12),
            "New message added on PC must automatically appear on iOS within seconds without touching the screen"
        )
        XCTAssertTrue(
            waitForTextContaining("已为您补充 ValidateTagPayload 的边界单元测试", in: app, timeout: 6),
            "New assistant reply from PC must automatically appear on iOS"
        )

        // 2c. Inject outside-workspace `list_dir` permission gate -> verify a single docked Antigravity-Browser-style
        //     approval card appears above the composer (no duplicate status strip Approve button), then tap Submit!
        let waitingStepIdx = server.injectWaitingPermissionStep(cascadeId: "cid-sample-review")
        let inlineApproveButton = app.buttons["btn-step-approve-\(waitingStepIdx)"]
        XCTAssertTrue(
            inlineApproveButton.waitForExistence(timeout: 12),
            "Waiting permission step must render its docked Submit approval button above the composer"
        )
        XCTAssertTrue(
            app.buttons["btn-step-allow-chat-\(waitingStepIdx)"].waitForExistence(timeout: 3),
            "Permission step supporting wire scopes must surface one-tap Allow in this chat button"
        )
        XCTAssertFalse(
            app.buttons["btn-step-allow-always-\(waitingStepIdx)"].exists,
            "Permission step carrying a caution/risk note must omit Always allow"
        )
        XCTAssertTrue(
            app.descendants(matching: .any)["label-approval-remembers-\(waitingStepIdx)"].firstMatch.waitForExistence(timeout: 2),
            "Broader suggestedPersistPattern must display the Remembers pattern hint"
        )
        XCTAssertFalse(
            app.staticTexts["Waiting for your approval below"].exists,
            "Live approval must not render a duplicate 'Waiting for your approval below' divider"
        )
        inlineApproveButton.tap()
        XCTAssertTrue(
            waitForTextContaining("权限已批准，继续执行目录扫描", in: app, timeout: 10),
            "Tapping Allow Once must dispatch HandleCascadeUserInteraction and stream resumed steps"
        )

        // Verify the offline ESDD mock chip does not leak into live conversation view
        XCTAssertFalse(app.buttons["composer-chip-ratelimit"].exists, "Offline @ratelimit.go mock chip must not appear in live mode")
        attachScreenshot(named: "02_Opened_Live_Conversation_Detail")

        // 2d. Verify Codex-style Liquid Glass scroll-to-bottom button appears when scrolled up (content covered by composer) and hides after tapping
        for turn in 1...4 {
            server.injectPCMessage(
                cascadeId: "cid-sample-review",
                userText: "第 \(turn) 轮补充验证：检查滚动超出输入框区域后的液态玻璃回到底部按钮表现",
                assistantReply: "第 \(turn) 轮回复完成：已确认长对话内容足够超过一屏高度，向上滑动时下方内容会被输入框遮住并触发悬浮向下箭头。"
            )
        }
        let longThreadArrived = waitForTextContaining("第 4 轮回复完成", in: app, timeout: 12)
        if !longThreadArrived {
            // Tell "never streamed in" apart from "streamed but did not auto-scroll".
            let first = waitForTextContaining("第 1 轮", in: app, timeout: 1)
            let chatList = app.descendants(matching: .any)["chat-steps-list"].firstMatch
            if chatList.exists { chatList.swipeUp(velocity: .fast); chatList.swipeUp(velocity: .fast) }
            let afterManualScroll = waitForTextContaining("第 4 轮回复完成", in: app, timeout: 3)
            print("[UITEST-DIAG] long-thread miss: turn1Visible=\(first) foundAfterManualScroll=\(afterManualScroll) chatListExists=\(chatList.exists)")
            print("[UITEST-DIAG] long-thread requests: \(server.requestLogSnapshot(last: 80))")
        }
        XCTAssertTrue(
            longThreadArrived,
            "Injected long-thread replies must stream in and auto-scroll to the bottom"
        )
        let scrollToBottomButton = app.buttons["btn-scroll-to-bottom"]
        XCTAssertTrue(
            waitForNonExistence(scrollToBottomButton, timeout: 4),
            "Liquid Glass scroll-to-bottom button must remain hidden when already at the bottom"
        )

        // Drag finger downward in the middle of the chat ScrollView to scroll UP so newer messages slide beneath the composer
        let scrollStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        let scrollEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        for _ in 0..<2 {
            scrollStart.press(forDuration: 0.02, thenDragTo: scrollEnd)
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
            if scrollToBottomButton.exists { break }
        }
        XCTAssertTrue(
            scrollToBottomButton.waitForExistence(timeout: 5),
            "Scrolling up so content is covered by the composer MUST show btn-scroll-to-bottom"
        )
        attachScreenshot(named: "02b_LiquidGlass_ScrollToBottom")

        scrollToBottomButton.tap()
        XCTAssertTrue(
            waitForNonExistence(scrollToBottomButton, timeout: 5),
            "Tapping btn-scroll-to-bottom must scroll back to bottom and dismiss the floating button"
        )
        let latestReplyPredicate = NSPredicate(
            format: "label CONTAINS[c] %@ OR value CONTAINS[c] %@",
            "第 4 轮回复完成",
            "第 4 轮回复完成"
        )
        let latestReplyAfterTap = app.descendants(matching: .any)
            .matching(latestReplyPredicate)
            .firstMatch
        let existsAfterTap = latestReplyAfterTap.waitForExistence(timeout: 5)
        XCTAssertTrue(
            existsAfterTap,
            "Latest history reply MUST remain visibly rendered (no blank white screen) after tapping btn-scroll-to-bottom"
        )
        let replyFrame = existsAfterTap ? latestReplyAfterTap.frame : .zero
        XCTAssertTrue(
            existsAfterTap && replyFrame.height > 0 && replyFrame.maxY > 0 && replyFrame.minY < app.frame.height,
            "Latest reply must remain visibly rendered inside the viewport after scrolling to bottom (exists=\(existsAfterTap), got \(replyFrame))"
        )

        // Also reproduce scrolling up + tapping btn-scroll-to-bottom AND sending a message while scrolled up in history
        let composerInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        if composerInput.waitForExistence(timeout: 3) {
            composerInput.tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
            let kbScrollStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.22))
            let kbScrollEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.48))
            for _ in 0..<2 {
                kbScrollStart.press(forDuration: 0.02, thenDragTo: kbScrollEnd)
                RunLoop.current.run(until: Date().addingTimeInterval(0.25))
                if scrollToBottomButton.exists { break }
            }
            if scrollToBottomButton.waitForExistence(timeout: 3) {
                print("[UITEST-DIAG] scroll-to-bottom with keyboard: keyboardShown=\(app.keyboards.firstMatch.exists)")
                scrollToBottomButton.tap()
                XCTAssertTrue(
                    waitForNonExistence(scrollToBottomButton, timeout: 5),
                    "Tapping btn-scroll-to-bottom with keyboard up must dismiss the floating button"
                )
                XCTAssertTrue(
                    waitForTextContaining("第 4 轮回复完成", in: app, timeout: 5),
                    "Latest history reply MUST remain visibly rendered with keyboard up after tapping btn-scroll-to-bottom"
                )
            }

            // Scroll up in history again, send a follow-up prompt, and verify optimistic bubble renders + auto-scrolls to bottom
            for _ in 0..<2 {
                kbScrollStart.press(forDuration: 0.02, thenDragTo: kbScrollEnd)
                RunLoop.current.run(until: Date().addingTimeInterval(0.25))
                if scrollToBottomButton.exists { break }
            }
            // Interactive timeline scroll dismisses the keyboard; re-focus composer before typing.
            composerInput.tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.25))
            composerInput.typeText("历史会话追问自动滚底验证")
            let chatSendBtn = app.buttons[PocketIonAccessibilityID.Composer.send]
            if chatSendBtn.waitForExistence(timeout: 3), chatSendBtn.isEnabled {
                chatSendBtn.tap()
                XCTAssertTrue(
                    waitForTextContaining("历史会话追问自动滚底验证", in: app, timeout: 6),
                    "Newly sent message in historical chat must appear immediately without manual pull-to-refresh"
                )
                XCTAssertTrue(
                    waitForNonExistence(scrollToBottomButton, timeout: 5),
                    "Sending a message in historical chat must automatically scroll to bottom and hide btn-scroll-to-bottom"
                )
            }
        }

        // 2e. Inject a single waiting permission step, return to Home, and verify Approve all shows for 1 item and resolves it
        // before re-entering a long rich-Markdown historical conversation from Home.
        let homeWaitingStepIdx = server.injectWaitingPermissionStep(cascadeId: "cid-sample-review")
        XCTAssertTrue(
            app.buttons["btn-step-approve-\(homeWaitingStepIdx)"].waitForExistence(timeout: 12),
            "Injected waiting permission step must sync before returning to Agents Home"
        )
        let backToSessionsBtn = app.buttons["btn-back-sessions"]
        XCTAssertTrue(
            backToSessionsBtn.waitForExistence(timeout: 5),
            "Back button must be available to return to Agents Home before re-entering long conversation"
        )
        backToSessionsBtn.tap()
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 6),
            "Returning from chat must show Agents Home with btn-sidebar"
        )
        XCTAssertTrue(
            waitForNonExistence(app.keyboards.firstMatch, timeout: 4),
            "Exiting conversation back to Home must collapse the software keyboard"
        )
        let homeApproveAllButton = app.buttons["btn-approve-all-home"]
        XCTAssertTrue(
            homeApproveAllButton.waitForExistence(timeout: 10),
            "Agents Home must display Approve even when only 1 approvable item is waiting"
        )
        XCTAssertEqual(
            homeApproveAllButton.label,
            "Approve",
            "Single online ask must say 'Approve' without 'all'"
        )
        XCTAssertTrue(
            (homeApproveAllButton.value as? String ?? "").isEmpty,
            "Solid online Approve button must not carry an offline accessibility value"
        )
        homeApproveAllButton.tap()
        XCTAssertTrue(
            waitForNonExistence(homeApproveAllButton, timeout: 10),
            "Tapping Approve on Home for a single waiting approval must resolve it and hide the button"
        )
        XCTAssertFalse(
            app.otherElements["pocketion-action-toast"].exists,
            "Solid Approve tap must not show a toast when the row resolves"
        )

        let markdownTableTurnReply = """
        全部 6 个冲突 PR 已同步至最新提交 `8e4be30`（`./scripts/verify.py` 4/4 全绿，`0` 警告）。

        | 顺序 | PR | `main` Commit | 核心冲突解决说明 |
        | :--- | :--- | :--- | :--- |
        | 1 | #130 | `85371b5` | 在 `CascadeChatViewController` 与 `AntigravityInteractiveUITests` 中保留主机在线态同步与多行富文本行高收敛。 |
        | 2 | #135 | `1eeedae` | 保留 `ConversationSyncStore` 远端取消置顶收敛与 `AgentsHomeViewController` 排序一致性。 |
        | 3 | #136 | `8e4be30` | 在 `CascadeChatScreen.kt` 与 `CascadeChatDomainStore` 中保留历史会话乐观发送气泡与发送后自动滚底。 |

        最终冷进入滚底验证完成-END：`[Gate 3-5]` 已全部通过，进入会话页必须直接停在最底部且不显示悬浮向下箭头。
        """

        for turn in 1...8 {
            server.injectPCMessage(
                cascadeId: "cid-sample-review",
                userText: "冷进入长对话滚底回归测试第 \(turn) 轮：校验 `[Gate 1]`、`[Gate 2.5]` 与 `AntigravityShared.xcframework` 多行富文本行高展开。",
                assistantReply: turn == 8
                    ? markdownTableTurnReply
                    : "第 \(turn) 轮状态更新：`[Gate 1]` Swift 6 XCTest 与 `[Gate 2.5]` KMP XCFramework 均已通过，正在执行 `[Gate 3-5]` 模拟器端到端验证并生成截图报告。"
            )
        }

        sidebarButton.tap()
        let reviewRowReenter = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(
            reviewRowReenter.waitForExistence(timeout: 6),
            "Conversation row must appear in Sidebar Drawer for re-entry verification"
        )
        reviewRowReenter.tap()
        XCTAssertTrue(
            navTitle.waitForExistence(timeout: 6),
            "Re-entering long conversation must push CascadeChatViewController"
        )

        let finalReenterPredicate = NSPredicate(
            format: "label CONTAINS[c] %@ OR value CONTAINS[c] %@",
            "最终冷进入滚底验证完成-END",
            "最终冷进入滚底验证完成-END"
        )
        let finalReenterElement = app.descendants(matching: .any)
            .matching(finalReenterPredicate)
            .firstMatch
        let finalReenterExists = finalReenterElement.waitForExistence(timeout: 12)
        XCTAssertTrue(
            finalReenterExists,
            "Entering a long rich-Markdown conversation MUST automatically scroll down so the very last message is materialized and visible"
        )
        let finalReenterFrame = finalReenterExists ? finalReenterElement.frame : .zero
        XCTAssertTrue(
            finalReenterExists && finalReenterFrame.height > 0 && finalReenterFrame.maxY > 0 && finalReenterFrame.minY < app.frame.height,
            "Very last message must be rendered inside the visible viewport on conversation entry (exists=\(finalReenterExists), got \(finalReenterFrame))"
        )
        XCTAssertTrue(
            waitForNonExistence(scrollToBottomButton, timeout: 4),
            "btn-scroll-to-bottom MUST NOT remain visible after entering a long historical conversation"
        )

        // 2f. Verify multi-line Markdown table renders with true wrapped row heights and zero vertical row overlap!
        let tableCard = app.descendants(matching: .any)["markdown-table-card"].firstMatch
        let tableHeader = app.descendants(matching: .any)["markdown-table-header"].firstMatch
        let tableRow0 = app.descendants(matching: .any)["markdown-table-row-0"].firstMatch
        let tableRow1 = app.descendants(matching: .any)["markdown-table-row-1"].firstMatch
        let tableRow2 = app.descendants(matching: .any)["markdown-table-row-2"].firstMatch
        XCTAssertTrue(tableCard.waitForExistence(timeout: 6), "Rendered GFM Markdown table card must exist")
        XCTAssertTrue(tableHeader.waitForExistence(timeout: 4), "Rendered Markdown table header must exist")
        XCTAssertTrue(tableRow0.waitForExistence(timeout: 4), "Rendered Markdown table row 0 must exist")
        XCTAssertTrue(tableRow1.waitForExistence(timeout: 4), "Rendered Markdown table row 1 must exist")
        XCTAssertTrue(tableRow2.waitForExistence(timeout: 4), "Rendered Markdown table row 2 must exist")
        attachScreenshot(named: "02f_Live_Markdown_Table_NoOverlap")

        let cardFrame = tableCard.frame
        let headerFrame = tableHeader.frame
        let row0Frame = tableRow0.frame
        let row1Frame = tableRow1.frame
        let row2Frame = tableRow2.frame

        XCTAssertLessThanOrEqual(
            cardFrame.maxX,
            app.frame.width + 1.0,
            "Markdown table card (\(cardFrame)) must not overflow portrait viewport width (\(app.frame.width))"
        )
        XCTAssertLessThanOrEqual(
            headerFrame.maxY,
            row0Frame.minY + 1.5,
            "Markdown table header (\(headerFrame)) must not overlap body row 0 (\(row0Frame))"
        )
        XCTAssertLessThanOrEqual(
            row0Frame.maxY,
            row1Frame.minY + 1.5,
            "Markdown table row 0 (\(row0Frame)) must not overlap body row 1 (\(row1Frame))"
        )
        XCTAssertLessThanOrEqual(
            row1Frame.maxY,
            row2Frame.minY + 1.5,
            "Markdown table row 1 (\(row1Frame)) must not overlap body row 2 (\(row2Frame))"
        )
        XCTAssertGreaterThanOrEqual(
            row0Frame.height,
            52.0,
            "Multi-line description table row 0 must expand vertically to fit wrapped lines instead of collapsing to 1 line (got \(row0Frame))"
        )
        XCTAssertGreaterThanOrEqual(
            row1Frame.height,
            52.0,
            "Multi-line description table row 1 must expand vertically to fit wrapped lines (got \(row1Frame))"
        )
        XCTAssertGreaterThanOrEqual(
            row2Frame.height,
            52.0,
            "Multi-line description table row 2 must expand vertically to fit wrapped lines (got \(row2Frame))"
        )

        // 2g. Switch to a Cloud VM conversation -> verify header subtitle reflects Cloud host context
        backToSessionsBtn.tap()
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 6),
            "Returning from chat before Cloud header check must show Agents Home with btn-sidebar"
        )
        sidebarButton.tap()
        let cloudRowAfterBack = app.buttons["drawer-conv-cid-arch-research"]
        XCTAssertTrue(
            cloudRowAfterBack.waitForExistence(timeout: 6),
            "Cloud VM conversation row must appear in Sidebar Drawer"
        )
        cloudRowAfterBack.tap()
        XCTAssertTrue(
            navTitle.waitForExistence(timeout: 6),
            "Tapping Cloud conversation row must push CascadeChatViewController"
        )
        let cloudHostInfoButton = app.buttons["btn-chat-header-host-info"]
        XCTAssertTrue(
            cloudHostInfoButton.waitForExistence(timeout: 5),
            "Cloud conversation header must render tappable subtitle trigger (btn-chat-header-host-info)"
        )
        XCTAssertTrue(
            cloudHostInfoButton.label.localizedCaseInsensitiveContains("cloud"),
            "Cloud conversation header subtitle must advertise Cloud host context (got '\(cloudHostInfoButton.label)')"
        )
    }

    /// Domain: Sidebar Drawer Swipe Open/Close (`UE01B`) + Direct Project Collapse/Expand + Conversation Navigation & Left-Edge Swipe-Back.
    func testSidebarProjectCollapseAndConversationNavigationBack() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(
            serverPort: server.port,
            hostName: "devstation-mac-mini-local-swift-vapor"
        )

        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 10))
        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(hostPill.waitForExistence(timeout: 6))
        let searchButton = app.buttons["btn-global-search"]
        XCTAssertTrue(searchButton.waitForExistence(timeout: 6))
        let heroGreeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 6))

        // Verify a very long device hostname truncates inside the pill and never overlaps the top-left/top-right buttons
        XCTAssertTrue(sidebarButton.isHittable, "Left sidebar button must stay unhindered and tappable with a long host name")
        XCTAssertTrue(searchButton.isHittable, "Right global search button must stay unhindered and tappable with a long host name")
        XCTAssertLessThanOrEqual(
            sidebarButton.frame.maxX,
            hostPill.frame.minX + 1.0,
            "Host pill (\(hostPill.frame)) must not overlap left sidebar button (\(sidebarButton.frame))"
        )
        XCTAssertLessThanOrEqual(
            hostPill.frame.maxX,
            searchButton.frame.minX + 1.0,
            "Host pill (\(hostPill.frame)) must not overlap right search button (\(searchButton.frame))"
        )

        // Tap top-right global search trigger -> Liquid Glass search sheet opens & dismisses cleanly
        searchButton.tap()
        let globalSearchInput = app.descendants(matching: .any)["global-search-input"].firstMatch
        XCTAssertTrue(
            globalSearchInput.waitForExistence(timeout: 5),
            "Tapping btn-global-search must present the Liquid Glass Global Search sheet"
        )
        attachScreenshot(named: "01b_Live_Global_Search_Liquid_Glass")
        // At half the field has the whole row. Full, Close joins it.
        globalSearchInput.tap()
        let closeSearchButton = app.buttons["btn-close-global-search"].firstMatch
        XCTAssertTrue(
            closeSearchButton.waitForExistence(timeout: 5),
            "Global Search sheet must surface circular Liquid Glass close button"
        )
        closeSearchButton.tap()
        XCTAssertTrue(
            waitForNonExistence(globalSearchInput, timeout: 5),
            "Tapping Liquid Glass close button must dismiss the Global Search sheet cleanly"
        )

        // Tap top-left sidebar trigger -> must animate open Sidebar Drawer; tap scrim -> must close cleanly
        let drawerPanel = app.descendants(matching: .any)["sidebar-drawer-panel"].firstMatch
        sidebarButton.tap()
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Tapping btn-sidebar must open the Sidebar Drawer"
        )
        let scrim = app.descendants(matching: .any)["sidebar-drawer-scrim"].firstMatch
        if scrim.waitForExistence(timeout: 2) {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.94, dy: 0.5)).tap()
        } else {
            performSwipeCloseDrawer(in: app)
        }
        XCTAssertTrue(
            waitForNonExistence(drawerPanel, timeout: 5),
            "Tapping scrim must dismiss the Sidebar Drawer cleanly back to Home"
        )

        // 0. Swipe left-to-right from the left edge on Home -> must slide open Sidebar Drawer; swipe right-to-left -> must close it
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Swiping left-to-right from the left edge on Home must slide open the Sidebar Drawer"
        )
        let reviewRow = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 12))
        XCTAssertFalse(app.buttons["sidebar-section-pinned"].exists, "Nothing pinned: no title for it")

        performSwipeCloseDrawer(in: app)
        XCTAssertTrue(
            waitForNonExistence(drawerPanel, timeout: 5),
            "Swiping right-to-left on the open Sidebar Drawer must dismiss it back to Home"
        )

        // 1. Re-open Sidebar via edge swipe -> open Conversation -> verify top-left Back button & edge-swipe back return to Home
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 5))
        reviewRow.tap()
        let chatNavTitle = app.descendants(matching: .any)["chat-nav-title"].firstMatch
        XCTAssertTrue(chatNavTitle.waitForExistence(timeout: 6))
        let backToSessionsFromHomeChat = app.buttons["btn-back-sessions"]
        XCTAssertTrue(
            backToSessionsFromHomeChat.waitForExistence(timeout: 5),
            "Conversation page must display top-left Back button instead of drawer button"
        )
        XCTAssertFalse(
            sidebarButton.exists,
            "Conversation page must not display top-left drawer button"
        )
        backToSessionsFromHomeChat.tap()
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "Tapping top-left Back button on Conversation page must return to Home"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)[PocketIonAccessibilityID.Queued.inlineCaption].exists,
            "Home must never display the queued messages of a conversation"
        )

        sidebarButton.tap()
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 5))
        reviewRow.tap()
        XCTAssertTrue(backToSessionsFromHomeChat.waitForExistence(timeout: 5))
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "Swiping left-to-right from the left edge on Conversation page must pop back to Home"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)[PocketIonAccessibilityID.Queued.inlineCaption].exists,
            "Home must never display the queued messages of a conversation after swipe back"
        )

        sidebarButton.tap()
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Tapping btn-sidebar on Home must re-open the Sidebar Drawer"
        )

        // 2. Both the chevron toggle AND tapping the project header directly collapse/expand conversations (no Project Detail page)
        let projectToggle = app.buttons["btn-toggle-project-sample_app_ai"]
        XCTAssertTrue(
            projectToggle.waitForExistence(timeout: 5),
            "Non-empty project group in sidebar must expose collapse/expand toggle button"
        )
        projectToggle.tap()
        XCTAssertTrue(
            waitForNonExistence(reviewRow, timeout: 4),
            "Tapping project collapse toggle must hide project conversation rows"
        )
        let collapsedBadge = app.descendants(matching: .any)["project-collapsed-count-sample_app_ai"].firstMatch
        XCTAssertTrue(
            collapsedBadge.waitForExistence(timeout: 4),
            "Collapsed project header must display muted conversation count badge"
        )
        projectToggle.tap()
        XCTAssertTrue(
            reviewRow.waitForExistence(timeout: 4),
            "Tapping project collapse toggle a second time must expand project conversation rows back"
        )

        let projectHeader = app.buttons["project-header-sample_app_ai"]
        XCTAssertTrue(projectHeader.waitForExistence(timeout: 5))
        projectHeader.tap()
        XCTAssertTrue(
            waitForNonExistence(reviewRow, timeout: 4),
            "Tapping project header directly must collapse project conversation rows instead of opening a detail screen"
        )
        XCTAssertTrue(
            collapsedBadge.waitForExistence(timeout: 4),
            "Collapsed project header must show count badge after tapping project row"
        )
        XCTAssertTrue(
            drawerPanel.exists,
            "Sidebar drawer must stay open when collapsing/expanding a project row"
        )
        projectHeader.tap()
        XCTAssertTrue(
            reviewRow.waitForExistence(timeout: 4),
            "Tapping project header a second time must expand project conversation rows back"
        )

        // 3. Open tracking conversation from sidebar -> verify NOTIFY_USER content -> edge-swipe back to Home
        let trackingRow = app.buttons["drawer-conv-cid-sample-tracking"]
        XCTAssertTrue(trackingRow.waitForExistence(timeout: 5))
        trackingRow.tap()

        let backToSessionsButton = app.buttons["btn-back-sessions"]
        XCTAssertTrue(
            backToSessionsButton.waitForExistence(timeout: 5),
            "Tapping a conversation row in Sidebar must open CascadeChatViewController with back button"
        )
        XCTAssertTrue(app.descendants(matching: .any)["chat-nav-title"].firstMatch.label.contains("Sample App AI 事件梳理"))
        XCTAssertTrue(
            waitForTextContaining("已整理完冷启动", in: app, timeout: 5),
            "CORTEX_STEP_TYPE_NOTIFY_USER content must render in CascadeChatViewController"
        )
        attachScreenshot(named: "03_Opened_Live_Conversation_From_Sidebar")

        // 4. Verify chat nav exposes Artifacts inside `•••` menu
        // UE v4: the overflow button is `btn-chat-more-menu` and opens a native SwiftUI `Menu`
        // (`UIMenu` exposes each action row by its visible label rather than `.accessibilityIdentifier`).
        let chatMoreButton = app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton]
        XCTAssertTrue(
            chatMoreButton.waitForExistence(timeout: 5),
            "Chat header must expose top-right overflow menu button"
        )
        chatMoreButton.tap()
        let renameMenuItem = app.buttons["Rename"].firstMatch
        let pinButton = app.buttons["Pin"].firstMatch
        let unpinButton = app.buttons["Unpin"].firstMatch
        let archiveButton = app.buttons["Archive"].firstMatch
        let unarchiveButton = app.buttons["Unarchive"].firstMatch
        let copyIdMenuItem = app.buttons["Copy ID"].firstMatch
        let backgroundTasksMenuItem = app.buttons["Background tasks"].firstMatch
        let deleteMenuItem = app.buttons["Delete"].firstMatch
        XCTAssertTrue(
            renameMenuItem.waitForExistence(timeout: 4),
            "Chat overflow menu must include Rename"
        )
        XCTAssertTrue(pinButton.exists || unpinButton.exists, "Chat overflow menu must include Pin/Unpin")
        XCTAssertTrue(archiveButton.exists || unarchiveButton.exists, "Chat overflow menu must include Archive/Unarchive")
        XCTAssertTrue(copyIdMenuItem.exists, "Chat overflow menu must include concise single-line Copy ID")
        XCTAssertTrue(backgroundTasksMenuItem.exists, "Chat overflow menu must include Background tasks")
        XCTAssertTrue(deleteMenuItem.exists, "Chat overflow menu must include Delete")
        for removedTitle in [
            "Overview",
            "Export summary",
            "Sync latest messages",
            "Background Tasks & Swarm",
            "Conversation Overview",
            "Copy Conversation ID",
            "Start Voice Mode",
            "Open Implementation Plan",
            "Review Turn Changes",
            "Rules & Skills",
            "Permissions",
            "Refresh Trajectory Steps",
        ] {
            XCTAssertFalse(
                app.buttons[removedTitle].exists,
                "Unified chat overflow menu must not contain '\(removedTitle)'"
            )
        }
        // Toggle Pin -> reopen menu and verify it flips to Unpin, then open Artifacts (first row of `•••`) and close cleanly
        if pinButton.exists {
            pinButton.tap()
            XCTAssertTrue(waitForNonExistence(renameMenuItem, timeout: 3))
            chatMoreButton.tap()
            XCTAssertTrue(
                unpinButton.waitForExistence(timeout: 4),
                "Tapping Pin in chat overflow menu must flip the action to Unpin"
            )
        }
        let artifactsMenuItem = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Artifacts")).firstMatch
        XCTAssertTrue(
            artifactsMenuItem.waitForExistence(timeout: 4),
            "Artifacts entry must be the first row of the chat overflow menu"
        )
        artifactsMenuItem.tap()
        let overviewSheet = app.descendants(matching: .any)["sheet_conversation_overview"].firstMatch
        XCTAssertTrue(
            overviewSheet.waitForExistence(timeout: 5),
            "Opening Artifacts must present sheet_conversation_overview"
        )
        app.buttons["btn-close-overview"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(overviewSheet, timeout: 4))

        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            heroGreeting.waitForExistence(timeout: 5),
            "Edge-swipe back from Conversation must pop directly back to Home"
        )
    }

    /// Domain: Chat `•••` menu — one tap runs its action while the host keeps pushing updates.
    /// Every live update used to replace the open menu, so taps were lost and it stayed open. No
    /// retries here: a retry would hide that bug.
    func testChatMoreMenuTapsSurviveLiveUpdates() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.startStreamingGrowingReply()
        let app = launchLiveApp(serverPort: server.port)
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 15))
        sidebarButton.tap()
        let trackingRow = app.buttons["drawer-conv-cid-sample-tracking"]
        XCTAssertTrue(trackingRow.waitForExistence(timeout: 10))
        trackingRow.tap()
        XCTAssertTrue(
            waitForTextContaining("Streaming reply", in: app, timeout: 10),
            "The streamed reply must be on screen, or this test proves nothing"
        )

        let moreButton = app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton]
        let copyIdRow = app.buttons["Copy ID"].firstMatch
        for round in 1...5 {
            moreButton.tap()
            XCTAssertTrue(copyIdRow.waitForExistence(timeout: 4), "Round \(round): menu must open")
            RunLoop.current.run(until: Date().addingTimeInterval(0.6)) // At least one push lands while open.
            copyIdRow.tap()
            XCTAssertTrue(
                waitForNonExistence(copyIdRow, timeout: 3),
                "Round \(round): the tap was dropped and the menu stayed open"
            )
        }

        moreButton.tap()
        let renameRow = app.buttons["Rename"].firstMatch
        XCTAssertTrue(renameRow.waitForExistence(timeout: 4))
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))
        renameRow.tap()
        XCTAssertTrue(app.alerts.firstMatch.waitForExistence(timeout: 4), "Rename must open its alert")
    }

    /// Domain: Home's Project sheet and host menu — one tap selects a row while the host keeps pushing updates.
    /// Same bug as in the chat menu above, so again no retries. In the sheet the rows keep their place while it is open.
    func testHomeMenuTapsSurviveLiveUpdates() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.startStreamingSummaryUpdates()
        let app = launchLiveApp(serverPort: server.port)
        let projectSelector = app.buttons["home-project-selector"].firstMatch
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 15))

        func openAndTapOnce(_ opener: XCUIElement, _ row: XCUIElement, _ name: String, round: Int) {
            opener.tap()
            XCTAssertTrue(row.waitForExistence(timeout: 5), "Round \(round): the list with '\(name)' must open")
            let pushesBefore = server.summaryPushCount()
            XCTAssertTrue(
                waitUntilCondition(timeout: 4) { server.summaryPushCount() >= pushesBefore + 2 },
                "The host must push while the list is open, or this test proves nothing"
            )
            XCTAssertTrue(row.isHittable, "Round \(round): '\(name)' cannot be tapped while updates arrive")
            row.tap()
        }

        for round in 1...6 {
            let name = round % 2 == 1 ? "No project" : "sample_app_ai"
            openAndTapOnce(projectSelector, homeProjectOption(name, in: app), name, round: round)
            XCTAssertTrue(
                waitUntilCondition(timeout: 4) { projectSelector.label.contains(name) },
                "Round \(round): the tap on '\(name)' was dropped (selector shows '\(projectSelector.label)')"
            )
            XCTAssertTrue(
                waitForNonExistence(app.descendants(matching: .any)["home-project-sheet"].firstMatch, timeout: 4),
                "Round \(round): the tap must close the sheet"
            )
        }

        // From here on, background checks turn the host to Syncing and back, which must not reach the open menu.
        XCTAssertTrue(waitUntilCondition(timeout: 15) { (hostPill.value as? String) == "Online" })
        for round in 1...6 {
            let row = app.buttons["All computers"].firstMatch
            openAndTapOnce(hostPill, row, "All computers", round: round)
            // The pill can show the same name for both choices. A tap that arrives closes the menu.
            XCTAssertTrue(waitForNonExistence(row, timeout: 4), "Round \(round): the tap on All computers was dropped")
        }
    }

    /// Domain: Times — a row shows the time the computer gave and says it in full. Without one there is no text in its
    /// place: neither 1970 nor "now".
    func testConversationRowShowsATimeOnlyWhenItIsKnown() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setTime(Date(timeIntervalSinceNow: -3 * 86_400), cascadeId: "cid-sample-tracking")
        server.setTime(nil, cascadeId: "cid-standalone-noproj")

        let app = launchLiveApp(serverPort: server.port)
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 8), "Home must show the sidebar button")
        sidebarButton.tap()

        let timedRow = app.buttons["drawer-conv-cid-sample-tracking"].firstMatch
        let untimedRow = app.buttons["drawer-conv-cid-standalone-noproj"].firstMatch
        XCTAssertTrue(timedRow.waitForExistence(timeout: 8), "The sidebar must list the conversation with a time")
        XCTAssertTrue(untimedRow.waitForExistence(timeout: 4), "The sidebar must list the conversation without a time")

        let time = app.descendants(matching: .any)["row-time-cid-sample-tracking"].firstMatch
        XCTAssertTrue(time.waitForExistence(timeout: 4), "A known time must be in the row")
        XCTAssertEqual(time.label, "3 days ago", "VoiceOver says the time in full")
        XCTAssertFalse(
            app.descendants(matching: .any)["row-time-cid-standalone-noproj"].exists,
            "A row without a time must not have a time"
        )
        for invented in ["1970", "January 1", "now"] {
            XCTAssertFalse(untimedRow.label.contains(invented), "Invented time in '\(untimedRow.label)'")
        }
    }

    /// Domain: Times — an answer says how long ago it was. While a turn runs, its row on Home counts from the start of
    /// the turn, and VoiceOver hears how long that is instead of a clock that changes under the finger.
    func testAnswerSaysItsAgeAndRunningRowCountsFromTheStartOfItsTurn() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedRunningTurn(
            startedAt: Date(timeIntervalSinceNow: -3_849), afterTurnAt: Date(timeIntervalSinceNow: -3 * 86_400)
        )

        let app = launchLiveApp(serverPort: server.port)
        let row = app.buttons["home-running-cid-timed-turn"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 45), "The running conversation must be on Home")
        XCTAssertTrue(waitUntilResting(row))
        row.tap()
        XCTAssertTrue(app.staticTexts["chat-nav-title"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertTrue(waitForTextContaining("In internal/retry.", in: app, timeout: 15))
        XCTAssertTrue(app.staticTexts["3 days ago"].firstMatch.waitForExistence(timeout: 6), "The answer must say its age")
        attachScreenshot(named: "Answer_Age")

        app.buttons["btn-back-sessions"].firstMatch.tap()
        XCTAssertTrue(row.waitForExistence(timeout: 8))
        let clock = app.descendants(matching: .any)["row-time-cid-timed-turn"].firstMatch
        XCTAssertTrue(clock.waitForExistence(timeout: 8), "A running row must show how long its turn has run")
        XCTAssertTrue(clock.label.hasPrefix("1 hour"), "VoiceOver says '\(clock.label)'")
        attachScreenshot(named: "Running_Row_Clock")
    }

    /// Domain: Sidebar Drawer (`UE01B`) — Pinned section defaults expanded and collapses/expands via both chevron and header tap.
    func testSidebarPinnedSectionDefaultsExpandedAndSupportsCollapse() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE01B_SIDEBAR_DRAWER"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        let pinnedHeader = app.buttons["sidebar-section-pinned"]
        let pinnedToggle = app.buttons["btn-toggle-pinned"]
        let pinnedConvRow = app.buttons["drawer-conv-cas-release-checklist"]
        let pinnedCollapsedBadge = app.descendants(matching: .any)["sidebar-pinned-collapsed-count"].firstMatch

        XCTAssertTrue(pinnedHeader.waitForExistence(timeout: 8), "Pinned section header must exist in sidebar drawer")
        XCTAssertTrue(pinnedToggle.waitForExistence(timeout: 4), "Pinned section must expose collapse/expand chevron toggle")
        XCTAssertTrue(pinnedConvRow.waitForExistence(timeout: 4), "Pinned section must default to expanded")
        XCTAssertTrue(pinnedCollapsedBadge.exists, "The title keeps its number while Pinned is expanded")

        // Tap chevron toggle -> collapses Pinned section, the number stays
        pinnedToggle.tap()
        XCTAssertTrue(
            waitForNonExistence(pinnedConvRow, timeout: 4),
            "Tapping Pinned collapse toggle must hide pinned conversation rows"
        )
        XCTAssertTrue(
            pinnedCollapsedBadge.waitForExistence(timeout: 4),
            "Collapsed Pinned header must keep its number"
        )

        // Tap chevron toggle again -> expands Pinned section back
        pinnedToggle.tap()
        XCTAssertTrue(
            pinnedConvRow.waitForExistence(timeout: 4),
            "Tapping Pinned collapse toggle a second time must expand pinned conversation rows back"
        )
        XCTAssertTrue(pinnedCollapsedBadge.exists, "Expanding Pinned must keep the number of the title")

        // Tap Pinned section header directly -> also collapses and expands cleanly
        pinnedHeader.tap()
        XCTAssertTrue(
            waitForNonExistence(pinnedConvRow, timeout: 4),
            "Tapping Pinned section header directly must collapse pinned conversation rows"
        )
        XCTAssertTrue(
            pinnedCollapsedBadge.waitForExistence(timeout: 4),
            "Collapsed Pinned header must keep its number after tapping header"
        )

        pinnedHeader.tap()
        XCTAssertTrue(
            pinnedConvRow.waitForExistence(timeout: 4),
            "Tapping Pinned section header a second time must expand pinned conversation rows back"
        )
    }

    /// Domain: Sidebar Drawer (`UE01B`) — Collapsing projects surfaces right-aligned static status counts (waiting/running/done),
    /// while the drawer omits the global status summary bar and inline header syncing badge.
    func testSidebarCollapsedProjectShowsStatusSignalsWithoutSummaryBar() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE01B_SIDEBAR_DRAWER"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        // `web-console` has 1 running task (`cas-dark-mode-settings`, `.inProgress`) and 1 done task.
        let webToggle = app.buttons["btn-toggle-project-web-console"]
        let webCollapsedCount = app.descendants(matching: .any)["project-collapsed-count-web-console"].firstMatch
        let webRunningSignal = app.descendants(matching: .any)["project-collapsed-running-web-console"].firstMatch
        XCTAssertTrue(webToggle.waitForExistence(timeout: 8), "web-console toggle button must exist in sidebar")

        XCTAssertFalse(webRunningSignal.exists, "Collapsed running signal must be hidden while project is expanded")

        webToggle.tap()
        XCTAssertTrue(
            webCollapsedCount.waitForExistence(timeout: 4),
            "Collapsed web-console header must display total count badge"
        )
        XCTAssertTrue(
            webRunningSignal.waitForExistence(timeout: 4),
            "Collapsed web-console header must display right-aligned static running task indicator"
        )

        // `ledger-svc` has 1 waiting (`cas-rate-limiter`) + 1 unread done (`cas-flaky-settlement`) and 0 running.
        let ledgerToggle = app.buttons["btn-toggle-project-ledger-svc"]
        let ledgerWaitingSignal = app.descendants(matching: .any)["project-collapsed-waiting-ledger-svc"].firstMatch
        let ledgerDoneSignal = app.descendants(matching: .any)["project-collapsed-done-ledger-svc"].firstMatch
        let ledgerRunningSignal = app.descendants(matching: .any)["project-collapsed-running-ledger-svc"].firstMatch
        XCTAssertTrue(ledgerToggle.waitForExistence(timeout: 4))
        ledgerToggle.tap()
        XCTAssertTrue(
            ledgerWaitingSignal.waitForExistence(timeout: 4),
            "Collapsed ledger-svc header must display waiting confirmation indicator"
        )
        XCTAssertTrue(
            ledgerDoneSignal.waitForExistence(timeout: 4),
            "Collapsed ledger-svc header must display unread completed indicator"
        )
        XCTAssertFalse(
            ledgerRunningSignal.exists,
            "Collapsed project with zero running tasks must not show a running indicator"
        )
    }

    /// Domain: a host that drops right after an approval. The chat says so in the words of the header, and the
    /// approval settles once the host answers again: without a tap, and without being sent a second time.
    func testApprovalSettlesByItselfAfterShortHostDrop() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app), "The sample conversation must open from Home")

        let stepIndex = server.injectWaitingPermissionStep(cascadeId: "cid-sample-review")
        let approveButton = app.buttons["btn-step-approve-\(stepIndex)"].firstMatch
        XCTAssertTrue(approveButton.waitForExistence(timeout: 20), "The waiting step must show its approval buttons")

        server.dropHostAfterNextApproval()
        approveButton.tap()

        let checkButton = app.buttons["btn-chat-check-approval"].firstMatch
        XCTAssertTrue(
            checkButton.waitForExistence(timeout: 15),
            "An approval without an answer must not offer Allow again"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 20) { checkButton.exists && checkButton.label.hasPrefix("Reconnecting") },
            "The approval card must say that the host is being reconnected"
        )
        XCTAssertFalse(checkButton.isEnabled, "There is nothing to check while the host cannot be reached")
        attachScreenshot(named: "03c_Approval_While_Host_Reconnects")

        server.setSimulatedOffline(false)
        XCTAssertTrue(
            waitForTextContaining("权限已批准，继续执行目录扫描", in: app, timeout: 60),
            "The outcome must arrive by itself once the host answers again"
        )
        XCTAssertTrue(
            waitForNonExistence(checkButton, timeout: 10),
            "A settled approval must no longer ask for a check"
        )
        XCTAssertEqual(server.approvalRequestCount(), 1, "An unconfirmed approval must never be sent a second time")
    }

    /// Domain: Host Reachability / Offline Recovery + Settings (`UE15`) Copyright & Language.
    /// A newer desktop release stays Compatible online and offline (no false "Update app" prompt), and the sheet
    /// behind that row is as tall as its text.
    func testNewerHostStaysCompatibleOnlineAndOffline() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.desktopVersion = "v99.1.0-v2"

        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(waitForTextContaining("MacBook-Pro-Live", in: app, timeout: 12))
        XCTAssertTrue(
            app.textFields.matching(
                NSPredicate(format: "placeholderValue == %@", "Ask anything, @ files, / actions")
            ).firstMatch.waitForExistence(timeout: 5),
            "Home must say what @ and / do"
        )

        app.buttons[PocketIonAccessibilityID.Home.sidebarButton].tap()
        let settingsNav = app.buttons[PocketIonAccessibilityID.Home.drawerNavSettings]
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        let compatibleRow = app.buttons.matching(
            NSPredicate(
                format: "identifier == %@ AND label CONTAINS %@ AND label CONTAINS %@",
                "row-settings-versions", "Antigravity 99.1.0", "Compatible"
            )
        ).firstMatch
        XCTAssertTrue(compatibleRow.waitForExistence(timeout: 10), "A newer desktop release must stay Compatible without a false Update app warning")

        server.setSimulatedOffline(true)
        XCTAssertTrue(waitForTextContaining("MacBook-Pro-Live · Offline", in: app, timeout: 60), "Settings must say that the computer is offline")
        XCTAssertTrue(compatibleRow.exists, "An offline newer computer must stay Compatible")
        attachScreenshot(named: "Settings_Offline_Newer_Host")

        compatibleRow.tap()
        let close = app.buttons["btn-compat-sheet-done"]
        XCTAssertTrue(close.waitForExistence(timeout: 5))
        XCTAssertEqual(close.label, "Close")
        attachScreenshot(named: "Version_Sheet")
        let screen = app.windows.firstMatch.frame
        let advice = app.descendants(matching: .any)["compat-sheet-advice"].firstMatch
        XCTAssertTrue(advice.exists, "Nothing to update: the last thing in the sheet is what that means")
        XCTAssertLessThan(screen.maxY - advice.frame.maxY, 60, "The sheet must end below its last line, without empty room")
        close.tap()
        XCTAssertTrue(waitForNonExistence(close, timeout: 5))

        compatibleRow.tap()
        let checkAgain = app.buttons["btn-sheet-action"].firstMatch
        XCTAssertTrue(checkAgain.waitForExistence(timeout: 5))
        XCTAssertEqual(checkAgain.label, "Check again")
        checkAgain.tap()
        XCTAssertTrue(waitForNonExistence(close, timeout: 5), "Check again checks and closes")
    }

    func testOfflineHostRecoveryAndSettingsAttribution() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(hostPill.waitForExistence(timeout: 12))
        XCTAssertTrue(
            waitForTextContaining("MacBook-Pro-Live", in: app, timeout: 6),
            "Initial online host pill must display MacBook-Pro-Live"
        )

        // 1. Simulate Desktop / Bridge going offline -> verify top pill shows Reconnecting, then Offline, then auto-recover!
        // The label is the name in every state, the value says how the computer is.
        server.setSimulatedOffline(true)
        XCTAssertTrue(
            waitUntilCondition(timeout: 18) { (hostPill.value as? String) == "Reconnecting" },
            "Top host switcher pill must say Reconnecting while the app checks a host that dropped"
        )
        XCTAssertEqual(hostPill.label, "MacBook-Pro-Live")
        XCTAssertTrue(
            // The check asks the host for 30 seconds at most before it calls it offline.
            waitUntilCondition(timeout: 45) { (hostPill.value as? String) == "Offline" },
            "Top host switcher pill must say Offline when Desktop stays unreachable"
        )
        XCTAssertEqual(hostPill.label, "MacBook-Pro-Live")
        attachScreenshot(named: "03b_Offline_Host_And_Cloud_Project")

        server.setSimulatedOffline(false)
        XCTAssertTrue(
            waitForTextContaining("MacBook-Pro-Live", in: app, timeout: 18),
            "App must automatically reconnect and restore online status when Desktop returns"
        )

        // 1b. Verify Host Switcher menu shows "All computers" and hides "Pair a computer" once paired
        hostPill.tap()
        let allHostsOption = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label == %@", "All computers"))
            .firstMatch
        XCTAssertTrue(
            allHostsOption.waitForExistence(timeout: 5),
            "Host switcher menu must display 'All computers'"
        )
        let pairingSettingsOption = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS[c] %@", "Pair a computer"))
            .firstMatch
        XCTAssertFalse(
            pairingSettingsOption.exists,
            "Host switcher menu must not display 'Pair a computer' once a backend is already paired"
        )
        allHostsOption.tap()
        _ = waitForNonExistence(allHostsOption, timeout: 3)
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))

        // 2. Open Sidebar -> Settings (`UE15`) -> verify Copyright / Trademark attribution & Language switcher
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 5))
        let settingsNav = app.buttons[PocketIonAccessibilityID.Home.drawerNavSettings]
        for _ in 0..<2 {
            sidebarButton.tap()
            if settingsNav.waitForExistence(timeout: 4) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        let languageRow = app.buttons["row-settings-language"].firstMatch
        XCTAssertTrue(languageRow.waitForExistence(timeout: 5), "Settings must render row-settings-language")
        languageRow.tap()
        let langZhButton = app.buttons["btn-lang-zh-Hans"]
        XCTAssertTrue(langZhButton.waitForExistence(timeout: 5), "Language subpage must render Simplified Chinese option")
        langZhButton.tap()
        app.buttons["btn-settings-subpage-back"].tap()
        XCTAssertTrue(
            waitForTextContaining("设置", in: app, timeout: 5),
            "Tapping 简体中文 must immediately update Settings title to 设置 without app restart"
        )
        XCTAssertTrue(
            waitForTextContaining("语言", in: app, timeout: 5),
            "Tapping 简体中文 must immediately update Language row label to 语言"
        )
        attachScreenshot(named: "03c_Settings_Chinese_Realtime")

        let aboutEntry = app.buttons["row-settings-about"].firstMatch
        scrollUntilHittable(aboutEntry, in: app, maxSwipes: 8)
        XCTAssertTrue(
            app.buttons["row-settings-versions"].waitForExistence(timeout: 3),
            "Settings System section must render row-settings-versions entry"
        )
        XCTAssertTrue(
            app.buttons["row-settings-feedback"].waitForExistence(timeout: 3),
            "Settings screen must render Feedback entry"
        )
        XCTAssertTrue(
            app.buttons["row-settings-rate"].waitForExistence(timeout: 3),
            "Settings screen must render Rate PocketIon entry"
        )
        XCTAssertTrue(
            aboutEntry.waitForExistence(timeout: 5),
            "Settings screen must render row-settings-about entry"
        )
        aboutEntry.tap()

        XCTAssertTrue(
            app.descendants(matching: .any)["screen-about-pocketion"].firstMatch.waitForExistence(timeout: 5),
            "Tapping row-settings-about must open About PocketIon screen"
        )
        XCTAssertTrue(app.buttons["btn-privacy-policy"].waitForExistence(timeout: 3), "About screen must render Privacy policy row")
        XCTAssertTrue(app.buttons["row-about-support"].waitForExistence(timeout: 3), "About screen must render Help & support row")
        XCTAssertTrue(app.buttons["row-about-features"].waitForExistence(timeout: 3), "About screen must render Features row")
        XCTAssertTrue(app.buttons["row-about-check-update"].waitForExistence(timeout: 3), "About screen must render Check for Updates row")

        app.buttons["btn-about-copy-version"].firstMatch.tap()
        // One look, because the toast is there for two seconds only.
        let copied = app.descendants(matching: .any)["pocketion-action-toast"].firstMatch
            .staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "PocketIon v")).firstMatch
        XCTAssertTrue(copied.waitForExistence(timeout: 4), "The app's own toast must say what was copied")

        let copyrightCard = app.descendants(matching: .any)["card-about-copyright"].firstMatch
        scrollUntilHittable(copyrightCard, in: app, maxSwipes: 4)
        XCTAssertTrue(
            copyrightCard.waitForExistence(timeout: 5),
            "About screen must render card-about-copyright"
        )
        XCTAssertTrue(
            waitForTextContaining("PocketIon", in: app, timeout: 5),
            "About screen must display PocketIon display name"
        )
        XCTAssertTrue(
            waitForTextContaining("Google LLC", in: app, timeout: 5),
            "About screen must display Google LLC trademark attribution"
        )

        app.buttons["row-about-features"].tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["screen-about-features"].firstMatch.waitForExistence(timeout: 5),
            "Tapping Features row must open AboutFeaturesView"
        )
        app.buttons["btn-features-back"].tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["screen-about-pocketion"].firstMatch.waitForExistence(timeout: 5),
            "Back from Features must return to About PocketIon"
        )
        app.buttons["btn-about-back"].tap()

        // Restore English so subsequent tests start cleanly in the default English locale
        XCTAssertTrue(app.buttons["row-settings-language"].waitForExistence(timeout: 5))
        app.buttons["row-settings-language"].tap()
        let langEnButton = app.buttons["btn-lang-en"]
        XCTAssertTrue(langEnButton.waitForExistence(timeout: 5), "Language subpage must render English option")
        langEnButton.tap()
        app.buttons["btn-settings-subpage-back"].tap()
        XCTAssertTrue(
            waitForTextContaining("Settings", in: app, timeout: 5),
            "Tapping English must immediately restore Settings title"
        )
        XCTAssertTrue(
            waitForTextContaining("Language", in: app, timeout: 5),
            "Tapping English must immediately restore Language label"
        )
    }

    /// Domain: Automations (`UE06`) — 'Create with Prompt' unsent draft flow & '+ New' entry points via Sidebar Drawer.
    func testAutomationsCreateWithPromptDraftFlow() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 12))
        sidebarButton.tap()

        let automationsNav = app.buttons["drawer-nav-automations"]
        XCTAssertTrue(automationsNav.waitForExistence(timeout: 5))
        automationsNav.tap()

        let createWithPromptCard = app.descendants(matching: .any)["btn-automations-create-with-prompt"].firstMatch
        XCTAssertTrue(
            createWithPromptCard.waitForExistence(timeout: 6),
            "Automations empty state must render inline 'Create with Prompt' card (btn-automations-create-with-prompt)"
        )
        let promptInput = app.textFields["automation-prompt-input"]
        XCTAssertTrue(
            promptInput.waitForExistence(timeout: 5),
            "Automations Create with Prompt card must render automation-prompt-input"
        )
        let newAutomationButton = app.buttons["btn-empty-new-automation"]
        XCTAssertTrue(
            newAutomationButton.waitForExistence(timeout: 5),
            "Automations empty state must render 'New Automation' primary CTA"
        )
        XCTAssertTrue(
            app.buttons["btn-automations-new"].waitForExistence(timeout: 5),
            "Automations top bar must render '+' New Automation button"
        )

        // Verify pull-to-refresh reloads automations even in the empty state.
        let refreshCountBeforePull = server.automationsRefreshRequestCount()
        let pullStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55))
        let pullEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.92))
        pullStart.press(forDuration: 0.05, thenDragTo: pullEnd)
        let pullDeadline = Date().addingTimeInterval(6.0)
        while server.automationsRefreshRequestCount() <= refreshCountBeforePull && Date() < pullDeadline {
            Thread.sleep(forTimeInterval: 0.15)
        }
        XCTAssertGreaterThan(
            server.automationsRefreshRequestCount(),
            refreshCountBeforePull,
            "Pull-to-refresh on Automations must reload automations from the host"
        )

        promptInput.tap()
        promptInput.typeText("Summarize daily commits")
        let createInlineButton = app.buttons["btn-create-automation-inline"]
        XCTAssertTrue(
            createInlineButton.waitForExistence(timeout: 5),
            "Typing a prompt into automation-prompt-input must reveal btn-create-automation-inline"
        )
        createInlineButton.tap()
        let draftInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) {
                ((draftInput.value as? String) ?? "").contains("/automation")
            },
            "Draft composer must display /automation inline inside the composer field"
        )
        let draftCard = app.descendants(matching: .any)["chat-pending-draft-card"].firstMatch
        XCTAssertTrue(
            draftCard.waitForExistence(timeout: 5),
            "Create with Prompt must show the unsent draft page rather than immediately sending /automation"
        )
        XCTAssertEqual(app.staticTexts["new-page-title"].firstMatch.label, "Say what should run, and when")
        XCTAssertEqual(app.staticTexts["chat-nav-title"].firstMatch.label, "New automation")
        XCTAssertFalse(app.buttons["btn-chat-header-host-info"].exists, "Nothing stands under the name until it was sent")
        XCTAssertFalse(app.buttons["btn-draft-recheck-host"].exists, "Nothing to retry while the computer is there")
        XCTAssertFalse(
            app.buttons[PocketIonAccessibilityID.Composer.stop].exists,
            "Create with Prompt must NOT immediately start streaming before user taps Send"
        )
        XCTAssertFalse(
            app.descendants(matching: .any)["chat-trailing-live-running-line"].firstMatch.exists,
            "Create with Prompt must NOT immediately start agent execution"
        )
        attachScreenshot(named: "03d_Automations_CreateWithPrompt_Draft")

        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            createWithPromptCard.waitForExistence(timeout: 5),
            "Navigating back from an unsent Create with Prompt draft must return cleanly to Automations"
        )
    }

    /// Domain: New Automation and Edit Automation pages -> `ManageSidecar` CREATE and UPDATE round-trip.
    func testAutomationNewAndEditPagesSaveToTheHost() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)

        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 12))
        sidebarButton.tap()
        let automationsNav = app.buttons["drawer-nav-automations"]
        XCTAssertTrue(automationsNav.waitForExistence(timeout: 5))
        automationsNav.tap()

        // New Automation: nothing to create until there are instructions.
        let newButton = app.buttons["btn-automations-new"]
        XCTAssertTrue(newButton.waitForExistence(timeout: 6))
        XCTAssertTrue(waitUntilCondition(timeout: 6) { newButton.isHittable })
        newButton.tap()
        let createButton = app.buttons["btn-automation-editor-submit"]
        XCTAssertTrue(createButton.waitForExistence(timeout: 6), "The New Automation page must open")
        XCTAssertFalse(createButton.isEnabled, "Create must stay off while the instructions are empty")
        let instructions = app.descendants(matching: .any)["field-automation-editor-prompt"].firstMatch
        XCTAssertTrue(instructions.waitForExistence(timeout: 5))
        instructions.tap()
        instructions.typeText("Summarize open reviews")
        XCTAssertTrue(waitUntilCondition(timeout: 5) { createButton.isEnabled }, "Instructions alone must be enough to create")

        // Once a week on Friday: the days appear only for a weekly run.
        XCTAssertFalse(app.buttons["Fri"].exists)
        app.buttons["picker-automation-editor-repeat"].tap()
        let weekly = app.buttons["Every week"]
        XCTAssertTrue(weekly.waitForExistence(timeout: 5))
        weekly.tap()
        let friday = app.buttons["Fri"]
        XCTAssertTrue(friday.waitForExistence(timeout: 5), "A weekly run must offer the days of the week")
        friday.tap()
        XCTAssertTrue(waitUntilCondition(timeout: 5) { friday.isSelected })
        attachScreenshot(named: "03e_New_Automation_Weekly")
        createButton.tap()

        XCTAssertTrue(waitForNonExistence(createButton, timeout: 10), "The page must close once the host has saved")
        let created = server.manageSidecarRequestsSnapshot().first { $0.action == "SIDECAR_ACTION_CREATE" }
        XCTAssertEqual(
            created?.prompt, "Summarize open reviews", "requests: \(server.requestLogSnapshot(last: 25))"
        )
        XCTAssertEqual(created?.name, "Summarize open reviews", "Without a name, the instructions name the automation")
        let createdCron = created?.cron ?? ""
        XCTAssertTrue(createdCron.hasPrefix("CRON_TZ=") && createdCron.hasSuffix(" 0 9 * * 5"), createdCron)

        // The new automation is in the list, and its Edit page changes the instructions only.
        let card = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH 'automation-card-'")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 8), "The saved automation must be in the list")
        card.tap()
        let editButton = app.buttons["btn-edit-automation"]
        XCTAssertTrue(editButton.waitForExistence(timeout: 6))
        editButton.tap()
        let saveButton = app.buttons["btn-save-automation-edit"]
        XCTAssertTrue(saveButton.waitForExistence(timeout: 6), "The Edit Automation page must open")
        let editInstructions = app.descendants(matching: .any)["field-automation-prompt"].firstMatch
        XCTAssertTrue(editInstructions.waitForExistence(timeout: 5))
        XCTAssertEqual(editInstructions.value as? String, "Summarize open reviews")
        XCTAssertTrue(app.buttons["Fri"].isSelected, "The saved day must be shown")
        editInstructions.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.2)).tap()
        editInstructions.typeText(" today")
        // On a busy Mac the last letters arrive after `typeText` is back, and Save takes what is there.
        XCTAssertTrue(waitUntilCondition(timeout: 10) {
            editInstructions.value as? String == "Summarize open reviews today"
        })
        attachScreenshot(named: "03f_Edit_Automation")
        saveButton.tap()

        XCTAssertTrue(waitForNonExistence(saveButton, timeout: 10), "The page must close once the host has saved")
        let requests = server.manageSidecarRequestsSnapshot()
        let updated = requests.first { $0.action == "SIDECAR_ACTION_UPDATE" }
        XCTAssertEqual(updated?.prompt, "Summarize open reviews today")
        XCTAssertEqual(updated?.cron, createdCron, "The schedule was not touched")
        XCTAssertFalse(
            requests.contains { $0.action.hasPrefix("SIDECAR_ACTION_SET_") },
            "No project was picked, so none may be moved: \(requests.map(\.action))"
        )
    }

    /// Domain: New Automation -> the computer creates it but refuses `ENABLE`. The list says so until Resume works.
    func testNewAutomationThatCannotBeTurnedOnSaysSo() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.setRefusingToEnableSidecars(true)
        let app = launchLiveApp(serverPort: server.port)

        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 12))
        sidebarButton.tap()
        let automationsNav = app.buttons["drawer-nav-automations"]
        XCTAssertTrue(automationsNav.waitForExistence(timeout: 5))
        automationsNav.tap()
        let newButton = app.buttons["btn-automations-new"]
        XCTAssertTrue(newButton.waitForExistence(timeout: 6))
        XCTAssertTrue(waitUntilCondition(timeout: 6) { newButton.isHittable })
        newButton.tap()
        let instructions = app.descendants(matching: .any)["field-automation-editor-prompt"].firstMatch
        XCTAssertTrue(instructions.waitForExistence(timeout: 6))
        instructions.tap()
        instructions.typeText("Summarize open reviews")
        let createButton = app.buttons["btn-automation-editor-submit"]
        XCTAssertTrue(waitUntilCondition(timeout: 5) { createButton.isEnabled })
        let readsBefore = server.automationsRefreshRequestCount()
        createButton.tap()

        // It exists, so the page closes. The list read that follows must not take the notice away.
        XCTAssertTrue(waitForNonExistence(createButton, timeout: 10), "The automation exists, so the page must close")
        let notice = app.descendants(matching: .any)["banner-automation-setup-issue"].firstMatch
        XCTAssertTrue(notice.waitForExistence(timeout: 8), "The list must say that it is not turned on")
        XCTAssertTrue(waitUntilCondition(timeout: 8) { server.automationsRefreshRequestCount() > readsBefore })
        let text = app.staticTexts.matching(NSPredicate(format: "label CONTAINS 'turn it on'")).firstMatch
        XCTAssertTrue(text.exists, "The notice must say what is missing")
        XCTAssertTrue(text.label.contains("sidecar is busy"), text.label)
        attachScreenshot(named: "03g_New_Automation_Not_Turned_On")

        // Resume turns it on, which settles the notice.
        server.setRefusingToEnableSidecars(false)
        let resume = app.buttons["Resume"].firstMatch
        XCTAssertTrue(resume.waitForExistence(timeout: 5), "It is listed as paused, with the way out of it")
        resume.tap()
        XCTAssertTrue(waitForNonExistence(notice, timeout: 8), "The notice must go once the automation is on")
        XCTAssertTrue(waitForNonExistence(resume, timeout: 8))
        XCTAssertEqual(server.manageSidecarRequestsSnapshot().filter { $0.action == "SIDECAR_ACTION_CREATE" }.count, 1)
    }

    /// What the share sheet left for the app: a picture is put into the draft and reaches the computer byte for byte,
    /// and one that cannot be opened is named instead of being left out silently.
    func testSharedPictureReachesTheComputerAndABrokenOneIsNamed() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let picture = UIGraphicsImageRenderer(size: CGSize(width: 60, height: 40)).pngData { context in
            UIColor.orange.setFill()
            context.fill(CGRect(x: 0, y: 0, width: 60, height: 40))
        }
        let shared = ["shared.png": picture, "broken.png": Data("not a picture".utf8)]

        let app = XCUIApplication()
        app.launchArguments = ["-antigravity.ios.appLanguage", "en"]
        app.launchEnvironment = [
            "ANTIGRAVITY_BACKEND_URL": "http://127.0.0.1:\(server.port)",
            "ANTIGRAVITY_CSRF_TOKEN": "uitest-csrf-token",
            "ANTIGRAVITY_HOST_NAME": "MacBook-Pro-Live",
            "ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT": "1",
            "ANTIGRAVITY_UITEST_RESET_STATE": "1",
            "ANTIGRAVITY_UITEST_SHARED_FILES": String(decoding: try JSONEncoder().encode(shared), as: UTF8.self),
            "NO_PROXY": "127.0.0.1,localhost,::1",
            "no_proxy": "127.0.0.1,localhost,::1",
        ]
        app.launch()

        let preview = app.descendants(matching: .any)["composer-image-chip-shared.png"].firstMatch
        XCTAssertTrue(preview.waitForExistence(timeout: 20), "A shared picture must wait in the draft of a new conversation")
        XCTAssertFalse(
            app.descendants(matching: .any)["composer-image-chip-broken.png"].exists,
            "A picture that cannot be opened must not be sent"
        )
        let problem = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Couldn’t add broken.png")).firstMatch
        XCTAssertTrue(problem.waitForExistence(timeout: 5), "The input box must name the picture it could not add")
        attachScreenshot(named: "Shared_Picture_In_Draft")

        let sendButton = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(sendButton.waitForExistence(timeout: 5) && sendButton.isEnabled, "A picture alone can be sent")
        sendButton.tap()

        XCTAssertTrue(
            waitUntilCondition(timeout: 15) { !server.sentMessageBodiesSnapshot().isEmpty },
            "Send must reach the computer"
        )
        let body = try XCTUnwrap(server.sentMessageBodiesSnapshot().first)
        let message = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(body.utf8)) as? [String: Any])
        let media = message["media"] as? [[String: Any]] ?? []
        XCTAssertEqual(
            media.map { ($0["inlineData"] as? String).flatMap { Data(base64Encoded: $0) } },
            [picture],
            "The computer must get exactly the shared picture"
        )
    }

    /// Domain: New Conversation Home (`UE01`) + Unified ChatComposerView (`UE07`) -> Live `StartCascade` + `SendUserCascadeMessage` round-trip.
    func testComposeFABStartCascadeAndStreamedReply() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let heroGreeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 12))

        // 1. Verify unified v2 3-part glass composer (`+`, input pill, `mic`/`↑`) with Model & Permission inside `+`
        let addContextButton = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(addContextButton.waitForExistence(timeout: 5))
        // Tap `+` to verify AddContextSheetView presents Model & Permission rows and dismisses cleanly
        addContextButton.tap()
        let closeAddContextButton = app.buttons[PocketIonAccessibilityID.AddContext.close].firstMatch
        XCTAssertTrue(
            closeAddContextButton.waitForExistence(timeout: 5),
            "Tapping composer '+' button must present AddContextSheetView responsively without freezing"
        )
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.permission].waitForExistence(timeout: 5), "AddContextSheetView must expose ctx-menu-permission")
        closeAddContextButton.tap()
        let micButton = app.buttons[PocketIonAccessibilityID.Composer.mic]
        XCTAssertTrue(micButton.waitForExistence(timeout: 5))
        // Tap composer mic button to exercise real VoiceInputManager (Speech/Mic TCC + AVAudioSession/AVAudioEngine)
        // and verify Swift 6 isolation & audio-format guards never crash on tap.
        defer {
            dismissSpringboardAlerts(maxRounds: 1, firstAlertTimeout: 0.5, subsequentTimeout: 0.5)
        }
        micButton.tap()
        dismissSpringboardAlerts(maxRounds: 2, firstAlertTimeout: 1.5, subsequentTimeout: 1.0)
        RunLoop.current.run(until: Date().addingTimeInterval(0.4))
        XCTAssertEqual(app.state, .runningForeground, "Tapping composer mic button must never crash PocketIon")
        let voiceStopButton = app.buttons[PocketIonAccessibilityID.Composer.voiceStop]
        let voiceCancelButton = app.buttons[PocketIonAccessibilityID.Composer.voiceCancel]
        XCTAssertTrue(
            micButton.waitForExistence(timeout: 5) || voiceStopButton.exists || voiceCancelButton.exists,
            "Composer voice controls must stay responsive after tapping voice"
        )
        if voiceCancelButton.exists {
            voiceCancelButton.tap()
            XCTAssertTrue(micButton.waitForExistence(timeout: 5), "Cancelling dictation must restore idle composer toolbar")
        } else if voiceStopButton.exists {
            voiceStopButton.tap()
            XCTAssertTrue(micButton.waitForExistence(timeout: 5), "Stopping dictation must restore idle composer toolbar")
        } else if micButton.label == "Stop dictation" {
            micButton.tap()
        }
        let voiceErrorBanner = app.descendants(matching: .any)["composer-voice-error"].firstMatch
        if voiceErrorBanner.exists {
            voiceErrorBanner.tap()
        }
        // Two-state composer (#517): an empty draft shows Mic in the trailing slot, and Send only appears once there is something to send.
        let sendButton = app.buttons[PocketIonAccessibilityID.Composer.send]
        XCTAssertTrue(micButton.waitForExistence(timeout: 5), "Empty Home draft must show composer-btn-mic in the trailing slot")
        XCTAssertFalse(sendButton.exists, "Send must not be offered while the draft is empty")

        // Initial cloud project (`venciallee/iOSAntigravity`) must open Remote Permissions via `+` -> Permission without local-only Auto mode
        addContextButton.tap()
        let homePermRow = app.buttons[PocketIonAccessibilityID.AddContext.permission]
        XCTAssertTrue(homePermRow.waitForExistence(timeout: 5))
        XCTAssertTrue(
            homePermRow.label.localizedCaseInsensitiveContains("Turbo"),
            "Initial cloud project AddContext Permission row must reflect Turbo preset (got '\(homePermRow.label)')"
        )
        homePermRow.tap()
        XCTAssertTrue(
            app.buttons["preset-option-turbo"].waitForExistence(timeout: 5),
            "Initial cloud project must display Remote Permissions presets"
        )
        XCTAssertFalse(
            app.buttons["preset-option-auto"].exists,
            "Cloud project Remote Permissions must not expose local-only Auto mode"
        )
        let backToAddContext = app.buttons["btn-add-context-back"].firstMatch
        XCTAssertTrue(backToAddContext.waitForExistence(timeout: 5), "Permission opens inside Add Context")
        backToAddContext.tap()
        XCTAssertTrue(closeAddContextButton.waitForExistence(timeout: 5))
        closeAddContextButton.tap()
        XCTAssertTrue(waitForNonExistence(closeAddContextButton, timeout: 4))

        // Switching to "No project" must hide branch selector, then switching to local project `sample_app_ai` restores it & exposes Auto permission mode
        let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 5))
        selectHomeProject("No project", selector: projectSelector, in: app)
        let homeBranchSelector = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        XCTAssertTrue(
            waitForNonExistence(homeBranchSelector, timeout: 4),
            "Selecting 'No project' must hide home-branch-selector"
        )

        selectHomeProject("sample_app_ai", selector: projectSelector, in: app)
        XCTAssertTrue(
            homeBranchSelector.waitForExistence(timeout: 4),
            "Selecting a named project must restore home-branch-selector"
        )

        addContextButton.tap()
        XCTAssertTrue(homePermRow.waitForExistence(timeout: 5))
        // v2 UE: the local default preset is titled "Request Review" (Settings marks it with a "Default" chip).
        XCTAssertTrue(
            homePermRow.label.localizedCaseInsensitiveContains("Request Review")
                || homePermRow.label.localizedCaseInsensitiveContains("Default"),
            "Switching to a local project must update AddContext Permission row to the local default preset (got '\(homePermRow.label)')"
        )
        homePermRow.tap()
        let homeAutoRow = app.buttons["preset-option-auto"]
        XCTAssertTrue(
            homeAutoRow.waitForExistence(timeout: 5),
            "Selecting a local project on Home must expose preset-option-auto in PermissionsSheetView"
        )
        homeAutoRow.tap()
        XCTAssertTrue(waitForNonExistence(homeAutoRow, timeout: 5), "A choice applies at once and closes the sheet")
        addContextButton.tap()
        XCTAssertTrue(homePermRow.waitForExistence(timeout: 5))
        XCTAssertTrue(
            homePermRow.label.localizedCaseInsensitiveContains("Auto"),
            "Selecting Auto in PermissionsSheetView must immediately update AddContext Permission row (got '\(homePermRow.label)')"
        )
        homePermRow.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(homeAutoRow, timeout: 5),
            "Tapping preset-option-auto on a local project must select Auto mode"
        )
        XCTAssertTrue(backToAddContext.waitForExistence(timeout: 5))
        backToAddContext.tap()

        // 2b. Verify v2 native Model bottom sheet & in-sheet Usage sub-page drill-down.
        // Since #517 the sheet opens from the expanded composer's inline model chip, not from `+`.
        let closeAddContextForModel = app.buttons[PocketIonAccessibilityID.AddContext.close].firstMatch
        if closeAddContextForModel.waitForExistence(timeout: 3) {
            closeAddContextForModel.tap()
        }
        let modelChipInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(modelChipInput.waitForExistence(timeout: 5))
        focusComposerInput(modelChipInput, in: app)
        let modelRow = app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch
        XCTAssertTrue(modelRow.waitForExistence(timeout: 5), "Focused Home composer must expand and show composer-btn-model")
        modelRow.tap()
        let modelSheet = app.descendants(matching: .any)["model-picker-sheet"].firstMatch
        XCTAssertTrue(
            modelSheet.waitForExistence(timeout: 5),
            "Tapping composer-btn-model must open the v2 native Model bottom sheet"
        )
        attachScreenshot(named: "04a1_Live_Model_Sheet_Claude_Style")
        XCTAssertEqual(app.buttons["btn-refresh-models"].firstMatch.label, "Refresh models")

        let viewUsageButton = app.buttons["btn-view-usage"].firstMatch
        XCTAssertTrue(viewUsageButton.waitForExistence(timeout: 5), "Model sheet must show View Usage trigger")
        scrollUntilHittable(viewUsageButton, in: app)
        // The swipe makes the sheet higher, and a tap while it moves is lost.
        XCTAssertTrue(waitUntilResting(viewUsageButton, for: 0.5))
        viewUsageButton.tap()
        let usagePage = app.descendants(matching: .any)["model-usage-page"].firstMatch
        XCTAssertTrue(
            usagePage.waitForExistence(timeout: 5),
            "Tapping View Usage must drill into the spacious in-sheet Usage page with Gemini and Claude/GPT pools"
        )
        XCTAssertTrue(app.descendants(matching: .any)["usage-gemini-weekly"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["usage-gemini-5h"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["usage-partner-weekly"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["usage-partner-5h"].firstMatch.waitForExistence(timeout: 4))
        attachScreenshot(named: "04a2_Live_Model_Usage_Subpage")

        let usageBackButton = app.buttons["btn-usage-back"].firstMatch
        XCTAssertTrue(usageBackButton.waitForExistence(timeout: 5))
        usageBackButton.tap()
        XCTAssertTrue(
            waitForNonExistence(usagePage, timeout: 4),
            "Tapping < Model must return cleanly from Usage sub-page to the Model list"
        )

        let highEffortChip = app.buttons["effort-chip-high"].firstMatch
        XCTAssertTrue(highEffortChip.waitForExistence(timeout: 5))
        highEffortChip.tap()

        // The tap has applied it. There is no Done.
        let closeModelButton = app.buttons["btn-close-model"].firstMatch
        XCTAssertTrue(closeModelButton.waitForExistence(timeout: 5))
        closeModelButton.tap()
        XCTAssertTrue(
            waitForNonExistence(modelSheet, timeout: 4),
            "Tapping Close on the Model sheet must dismiss it cleanly"
        )

        attachScreenshot(named: "04a_Live_Composer_Idle_Claude_Style")

        let composerInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(composerInput.waitForExistence(timeout: 5))
        composerInput.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))

        // 3. Typing enables Send button and dispatches StartCascade + SendUserCascadeMessage
        composerInput.typeText("Verify live Simulator tap and send")

        XCTAssertTrue(
            sendButton.waitForExistence(timeout: 5) && sendButton.isEnabled,
            "Typing into the composer must enable the Send button"
        )
        XCTAssertTrue(
            app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch.waitForExistence(timeout: 5),
            "Expanded composer (holding a draft) must expose the inline composer-btn-model chip"
        )
        attachScreenshot(named: "04b_Live_Composer_Typing_Send_Morph")
        sendButton.tap()

        XCTAssertTrue(
            waitForTextContaining("收到来自 iOS 真模拟器的实时指令", in: app, timeout: 20),
            "Sending a message in Composer must dispatch StartCascade + SendUserCascadeMessage and render streamed reply"
        )
        XCTAssertTrue(
            app.buttons["btn-assistant-copy-1"].waitForExistence(timeout: 5),
            "Latest completed assistant reply must render Copy footer action"
        )
        let thumbsUp = app.buttons["btn-assistant-thumbs-up-1"]
        let thumbsDown = app.buttons["btn-assistant-thumbs-down-1"]
        XCTAssertTrue(
            thumbsUp.waitForExistence(timeout: 5),
            "Completed assistant reply must render Remote Control Thumbs Up action"
        )
        XCTAssertTrue(
            thumbsDown.waitForExistence(timeout: 5),
            "Completed assistant reply must render Remote Control Thumbs Down action"
        )

        // Tap Thumbs Up -> selects positive, shows confirmation toast, dispatches RecordAnalyticsEvent
        thumbsUp.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["toast-assistant-feedback-1"].firstMatch.waitForExistence(timeout: 4),
            "Tapping Thumbs Up must show the confirmation toast"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) { (thumbsUp.value as? String) == "selected" },
            "Thumbs Up accessibility value must become selected"
        )
        let positiveDispatched = waitUntilCondition(timeout: 4.0) {
            server.feedbackEventsSnapshot().contains {
                $0["eventName"] == "agent_response_feedback_submitted" && $0["feedbackKind"] == "positive"
            }
        }
        XCTAssertTrue(positiveDispatched, "Thumbs Up must dispatch RecordAnalyticsEvent(feedbackKind: positive)")

        // Tap Thumbs Down -> switches selection & dispatches negative feedback.
        // The Thumbs Up toast grows the reply row and the pinned list re-settles, which can move the
        // buttons under a tap that lands in the same moment (Batch run on bc6e2075). Tap once more
        // after the row settles if the first tap changed nothing.
        let negativeSelected = {
            (thumbsDown.value as? String) == "selected" && (thumbsUp.value as? String) == "unselected"
        }
        thumbsDown.tap()
        if !waitUntilCondition(timeout: 2.0, predicate: negativeSelected), (thumbsUp.value as? String) == "selected" {
            RunLoop.current.run(until: Date().addingTimeInterval(0.6))
            thumbsDown.tap()
        }
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0, predicate: negativeSelected),
            "Tapping Thumbs Down must switch selection from positive to negative"
        )
        let negativeDispatched = waitUntilCondition(timeout: 4.0) {
            server.feedbackEventsSnapshot().contains {
                $0["eventName"] == "agent_response_feedback_submitted" && $0["feedbackKind"] == "negative"
            }
        }
        XCTAssertTrue(negativeDispatched, "Thumbs Down must dispatch RecordAnalyticsEvent(feedbackKind: negative)")

        // Tap Thumbs Down again -> clears selection
        thumbsDown.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) { (thumbsDown.value as? String) == "unselected" },
            "Re-tapping Thumbs Down must clear selection"
        )
        attachScreenshot(named: "04_Live_Composed_And_Streamed_Reply")

        // Verify long-pressing the user bubble exposes Rewind, which asks before it reverts
        // Target the bubble container: the nav title carries the same label as the prompt text.
        let sentUserBubble = app.descendants(matching: .any)["step-user-0"].firstMatch
        XCTAssertTrue(sentUserBubble.waitForExistence(timeout: 5))
        sentUserBubble.press(forDuration: 1.2)
        let rewindMenuBtn = app.buttons["Rewind"].firstMatch
        // A long press that starts while the reply is still scrolling in sometimes opens no menu
        // (scoped run 50227697967), so press once more before failing.
        if !rewindMenuBtn.waitForExistence(timeout: 3) {
            RunLoop.current.run(until: Date().addingTimeInterval(0.8))
            sentUserBubble.press(forDuration: 1.4)
        }
        XCTAssertTrue(
            rewindMenuBtn.waitForExistence(timeout: 5),
            "Long-pressing a user bubble must expose Rewind in the context menu"
        )
        // The menu item exists while the context menu is still springing in, and a tap in that window
        // is dropped: Batch #67 tapped Rewind, the menu stayed up and nothing was asked.
        // Wait for the item to stop moving, then tap. If the menu is still showing afterwards the tap
        // never reached it (a delivered tap closes the menu), so tap it once more.
        var lastRewindFrame = CGRect.null
        _ = waitUntilCondition(timeout: 2.0) {
            let frame = rewindMenuBtn.frame
            defer { lastRewindFrame = frame }
            return rewindMenuBtn.isHittable && frame == lastRewindFrame
        }
        rewindMenuBtn.tap()
        let revertAlert = app.alerts["Revert conversation to this message?"].firstMatch
        let revertConfirmBtn = revertAlert.buttons["Revert"].firstMatch
        if !revertConfirmBtn.waitForExistence(timeout: 3), rewindMenuBtn.exists {
            print("[UITEST-DIAG] Rewind tap left the context menu open; tapping again")
            RunLoop.current.run(until: Date().addingTimeInterval(0.5))
            rewindMenuBtn.tap()
        }
        XCTAssertTrue(
            revertConfirmBtn.waitForExistence(timeout: 5),
            "Rewind must ask with the system's alert, in the same words as every other place"
        )
        XCTAssertTrue(
            revertAlert.staticTexts.matching(NSPredicate(format: "label CONTAINS 'the changes to manager.go'")).firstMatch.exists,
            "The question must say which file changes back"
        )
        XCTAssertTrue(revertAlert.buttons["Conversation only"].exists, "The files can stay as they are")
        attachScreenshot(named: "04c_Live_Revert_Alert")
        revertAlert.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(revertAlert, timeout: 5), "Cancel must close the question")
    }

    /// Domain: Flattened Settings (`UE15`: Appearance `System`/`Dark`/`Light`, Default Permissions 4 presets,
    /// Notifications toggles), lightweight Chat Permissions sync, and Customizations (`UE14`).
    func testAppearanceModeSwitchingLightAndDarkInSettingsAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)

        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 12))

        // 1. Open Sidebar -> Settings (`UE15`) and verify Appearance Mode controls exist
        sidebarButton.tap()
        let settingsNav = app.buttons[PocketIonAccessibilityID.Home.drawerNavSettings]
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        // 1. Open Appearance subpage and verify Appearance Mode controls exist
        let appearanceRow = app.buttons["row-settings-appearance"].firstMatch
        XCTAssertTrue(appearanceRow.waitForExistence(timeout: 6), "Settings must render row-settings-appearance")
        appearanceRow.tap()

        let appearanceCard = app.descendants(matching: .any)[PocketIonAccessibilityID.Settings.appearanceCard].firstMatch
        XCTAssertTrue(
            appearanceCard.waitForExistence(timeout: 6),
            "Appearance subpage must render card-appearance-mode"
        )

        let systemButton = app.buttons[PocketIonAccessibilityID.Settings.appearanceSystem]
        let darkButton = app.buttons[PocketIonAccessibilityID.Settings.appearanceDark]
        let lightButton = app.buttons[PocketIonAccessibilityID.Settings.appearanceLight]
        XCTAssertTrue(systemButton.waitForExistence(timeout: 5), "appearance-mode-system must exist in Appearance")
        XCTAssertTrue(darkButton.waitForExistence(timeout: 5), "appearance-mode-dark must exist in Appearance")
        XCTAssertTrue(lightButton.waitForExistence(timeout: 5), "appearance-mode-light must exist in Appearance")

        // 2. Switch to Light Mode, Dark Mode, and back to Light Mode.
        // The first tap can land while the Settings push transition is still settling
        // (Batch #34 saw it dropped once, then pass on retry), so allow one re-tap.
        lightButton.tap()
        if !waitForAppearanceOptionSelected(lightButton, timeout: 2) {
            lightButton.tap()
        }
        XCTAssertTrue(
            waitForAppearanceOptionSelected(lightButton, timeout: 4),
            "Tapping appearance-mode-light must select Light Mode in Appearance"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06a_Settings_Light_Mode")

        darkButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(darkButton, timeout: 4),
            "Tapping appearance-mode-dark must select Dark Mode in Appearance"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06c_Settings_Dark_Mode")

        lightButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(lightButton, timeout: 4),
            "Tapping appearance-mode-light must switch back to Light Mode"
        )
        app.buttons["btn-settings-subpage-back"].tap()

        // 3. Open Permissions subpage (4 presets) and select Auto
        let permissionsRow = app.buttons["row-settings-permissions"].firstMatch
        XCTAssertTrue(permissionsRow.waitForExistence(timeout: 5), "Settings must render row-settings-permissions")
        permissionsRow.tap()
        let permissionsAutoButton = app.buttons[PocketIonAccessibilityID.Settings.permissionPreset("auto")]
        scrollUntilHittable(permissionsAutoButton, in: app, maxSwipes: 4, avoidBottomInset: 40)
        XCTAssertTrue(
            permissionsAutoButton.waitForExistence(timeout: 5),
            "Permissions subpage must render settings-permission-auto row"
        )
        permissionsAutoButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(permissionsAutoButton, timeout: 4),
            "Tapping settings-permission-auto must select Auto in Permissions"
        )
        app.buttons["btn-settings-subpage-back"].tap()

        // 4. Open Notifications subpage and verify both real switches
        let notificationsRow = app.buttons["row-settings-notifications"].firstMatch
        XCTAssertTrue(notificationsRow.waitForExistence(timeout: 5), "Settings must render row-settings-notifications")
        notificationsRow.tap()
        let notificationsToggle = app.descendants(matching: .any)["toggle-notifications-enabled"].firstMatch
        XCTAssertTrue(
            notificationsToggle.waitForExistence(timeout: 5),
            "Notifications subpage must render toggle-notifications-enabled"
        )
        XCTAssertTrue(
            app.descendants(matching: .any)["toggle-notifications-suppress-manual-stop"].firstMatch.waitForExistence(timeout: 4),
            "Notifications subpage must render toggle-notifications-suppress-manual-stop"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06b_Settings_Permissions_And_Notifications")
        app.buttons["btn-settings-subpage-back"].tap()

        // 6. Navigate back from Settings via top-left Liquid Glass Back button (never X close) -> Open Sidebar -> Open Cascade Chat in Light Mode and verify Permissions sync
        let settingsBackBtn = app.buttons["btn-settings-back"]
        XCTAssertTrue(
            settingsBackBtn.waitForExistence(timeout: 5),
            "Pushed Settings screen must render floating top-left Liquid Glass back button (btn-settings-back)"
        )
        XCTAssertTrue(
            settingsBackBtn.isHittable,
            "Pinned Liquid Glass back button in Settings must remain hittable without scrolling back to top"
        )
        settingsBackBtn.tap()

        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 5))
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06d_AgentsHome_Light_Mode")

        sidebarButton.tap()
        let reviewRow = app.buttons["drawer-conv-cid-sample-review"]
        XCTAssertTrue(reviewRow.waitForExistence(timeout: 6))
        reviewRow.tap()

        XCTAssertTrue(
            waitForTextContaining("已完成 Sample Tag 模块审查", in: app, timeout: 6),
            "Cascade Chat messages must render cleanly in Light Mode"
        )
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))
        attachScreenshot(named: "06e_CascadeChat_Light_Mode")

        // 7. Open Permissions sheet from composer '+' -> Permission and verify Auto synced from Settings, then switch to Turbo
        let chatAddContextBtn = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(chatAddContextBtn.waitForExistence(timeout: 5), "Cascade Chat must render composer-btn-add-context")
        chatAddContextBtn.tap()
        let chatPermRow = app.buttons[PocketIonAccessibilityID.AddContext.permission]
        XCTAssertTrue(chatPermRow.waitForExistence(timeout: 5), "Cascade Chat '+' sheet must render ctx-menu-permission")
        XCTAssertTrue(
            chatPermRow.label.localizedCaseInsensitiveContains("Auto"),
            "Cascade Chat AddContext Permission row must reflect Auto synced from Settings (got '\(chatPermRow.label)')"
        )
        chatPermRow.tap()

        let chatAutoRow = app.buttons["preset-option-auto"]
        XCTAssertTrue(
            chatAutoRow.waitForExistence(timeout: 5),
            "PermissionsSheetView must render preset-option-auto"
        )
        XCTAssertTrue(
            waitForAppearanceOptionSelected(chatAutoRow, timeout: 4),
            "Selecting Auto in Settings must sync directly to Chat PermissionsSheetView"
        )
        let chatTurboRow = app.buttons["preset-option-turbo"]
        XCTAssertTrue(chatTurboRow.waitForExistence(timeout: 5))
        chatTurboRow.tap()
        XCTAssertTrue(waitForNonExistence(chatTurboRow, timeout: 5), "A choice applies at once and closes the sheet")
        chatAddContextBtn.tap()
        XCTAssertTrue(chatPermRow.waitForExistence(timeout: 5))
        XCTAssertTrue(
            chatPermRow.label.localizedCaseInsensitiveContains("Turbo"),
            "Changing permissions to Turbo in Chat must immediately update AddContext Permission row (got '\(chatPermRow.label)')"
        )
        chatPermRow.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(chatTurboRow, timeout: 5),
            "Tapping preset-option-turbo in Chat must select Turbo mode"
        )
        let chatBackToAddContext = app.buttons["btn-add-context-back"].firstMatch
        XCTAssertTrue(chatBackToAddContext.waitForExistence(timeout: 5))
        chatBackToAddContext.tap()
        let chatCloseAddContextBtn = app.buttons[PocketIonAccessibilityID.AddContext.close].firstMatch
        if chatCloseAddContextBtn.waitForExistence(timeout: 3) {
            chatCloseAddContextBtn.tap()
        }

        // 8. Tap Back to return to Home -> open Sidebar -> Settings and restore Default permission & System appearance mode
        let chatBackButton = app.buttons["btn-back-sessions"]
        XCTAssertTrue(chatBackButton.waitForExistence(timeout: 5))
        chatBackButton.tap()
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 5))
        sidebarButton.tap()
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()

        XCTAssertTrue(app.buttons["row-settings-permissions"].waitForExistence(timeout: 5))
        app.buttons["row-settings-permissions"].tap()
        // v2/v3 UE: the local "Default" preset is Request Review (`AgentPermissionPreset.defaultPreset(isRemote: false)`);
        // the old `default` row no longer renders on the This Mac/PC tab.
        let permissionsDefaultButton = app.buttons[PocketIonAccessibilityID.Settings.permissionPreset("request_review")]
        scrollUntilHittable(permissionsDefaultButton, in: app, maxSwipes: 4, avoidBottomInset: 40)
        XCTAssertTrue(permissionsDefaultButton.waitForExistence(timeout: 5))
        permissionsDefaultButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(permissionsDefaultButton, timeout: 4),
            "Restoring the default permission must mark settings-permission-request_review as selected"
        )
        app.buttons["btn-settings-subpage-back"].tap()

        XCTAssertTrue(app.buttons["row-settings-appearance"].waitForExistence(timeout: 5))
        app.buttons["row-settings-appearance"].tap()
        XCTAssertTrue(systemButton.waitForExistence(timeout: 5))
        systemButton.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(systemButton, timeout: 4),
            "Restoring System appearance mode must mark appearance-mode-system as selected"
        )
        app.buttons["btn-settings-subpage-back"].tap()

        // 9. Verify native iOS left-edge AND content-area right-swipe pop pushed Settings back to Home
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 5),
            "Left-edge interactive swipe-back on pushed Settings must pop cleanly back to Agents Home"
        )

        sidebarButton.tap()
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5))
        settingsNav.tap()
        XCTAssertTrue(
            settingsBackBtn.waitForExistence(timeout: 5),
            "Re-opening Settings from Sidebar must display pushed Settings screen"
        )
        // Wait for both the NavigationStack push and sidebar drawer close settle (520ms)
        // to finish before synthesizing the interactive content-area right-swipe pop.
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))
        // A synthesized drag that starts on a row boundary is sometimes not recognized as a
        // content pop (Batch #35/#37), so try up to three heights before asserting.
        for dy in [0.5, 0.62, 0.38] where !sidebarButton.exists {
            performContentSwipeBack(in: app, dy: dy)
            if sidebarButton.waitForExistence(timeout: 2.5) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.6))
        }
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 5),
            "Content-area right-swipe on pushed Settings must pop cleanly back to Agents Home"
        )
    }

    /// Domain: Display Options (`UE02`) launched from Sidebar Drawer (`UE01B`) — Sort popover closed by default, dismissed on outside tap & option selection, and bound to live store state.
    func testDisplayOptionsPopoverDismissAndStoreSync() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(
            sidebarButton.waitForExistence(timeout: 12),
            "Live Agents Home must finish loading before opening Sidebar Drawer"
        )
        sidebarButton.tap()

        // 1. Open Display Options sheet from Sidebar Projects header -> Sort uses inline segmented control (no popover)
        let displayOptionsButton = app.buttons["btn-display-options"]
        XCTAssertTrue(displayOptionsButton.waitForExistence(timeout: 5))
        displayOptionsButton.tap()

        let sortRow = app.descendants(matching: .any)["row-sort-conversations"].firstMatch
        XCTAssertTrue(
            sortRow.waitForExistence(timeout: 6),
            "Display Options sheet must present inline segmented row-sort-conversations"
        )

        // 2. Tap 'Title' directly in the inline Sort segmented control -> updates store.displayOptions immediately
        let titleOption = app.buttons[PocketIonAccessibilityID.DisplayOptions.sortOption("title")]
        XCTAssertTrue(
            titleOption.waitForExistence(timeout: 4),
            "Display Options inline Sort control must expose sort-opt-title"
        )
        titleOption.tap()
        XCTAssertTrue(
            waitForAppearanceOptionSelected(titleOption, timeout: 4),
            "Selecting Title must mark sort-opt-title as selected in store.displayOptions"
        )

        // 5. Verify Mark All as Read uses live unread count (not hardcoded 3 unread) and drops to 0 unread
        let markAllReadButton = app.buttons["btn-mark-all-read"]
        XCTAssertTrue(markAllReadButton.waitForExistence(timeout: 4))
        // The fixture can genuinely have 3 unread conversations, so "label != 3 unread" was not a
        // binding check (it failed whenever the live count happened to be 3). The label must show a
        // live count, and Mark All as Read must drop it to 0, which a hardcoded value cannot do.
        XCTAssertNotNil(
            markAllReadButton.label.range(of: #"\d+ unread"#, options: .regularExpression),
            "Live Display Options must show the live store.unreadCount (got '\(markAllReadButton.label)')"
        )
        markAllReadButton.tap()
        XCTAssertTrue(
            waitForTextContaining("0 unread", in: app, timeout: 4),
            "Tapping Mark All as Read must drop live unread count to 0 unread"
        )

        // 6. Reset restores default 'Last Updated', and Close (still sheet-done-btn) dismisses the sheet
        let resetButton = app.buttons["sheet-reset-btn"]
        XCTAssertTrue(resetButton.waitForExistence(timeout: 4))
        resetButton.tap()
        // v3 Display Options shows the default sort as the segment `Updated` (`sort-opt-last-updated`).
        XCTAssertTrue(
            waitForAppearanceOptionSelected(app.buttons["sort-opt-last-updated"], timeout: 4),
            "Tapping Reset must restore default sort field 'Last Updated'"
        )

        let doneButton = app.buttons["sheet-done-btn"]
        XCTAssertTrue(doneButton.waitForExistence(timeout: 4))
        doneButton.tap()
        XCTAssertTrue(
            waitUntilElementDisappears(sortRow, timeout: 5),
            "Close must dismiss the Display options sheet back to Sidebar"
        )
    }

    /// Domain: Composer `/` Slash Commands & Skills + `@` Mention Context (Home, Chat, Cloud guard, Unsupported Host).
    func testComposerSlashAndMentionEndToEndOnHomeAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"]
        XCTAssertTrue(hostPill.waitForExistence(timeout: 8))
        let onlinePredicate = NSPredicate(format: "value == %@", "Online")
        let onlineExpectation = XCTNSPredicateExpectation(predicate: onlinePredicate, object: hostPill)
        XCTAssertEqual(XCTWaiter.wait(for: [onlineExpectation], timeout: 12), .completed)

        func clearComposerText(_ input: XCUIElement) {
            // Right after typing, the caret is already at the end: delete without the two taps below.
            if (input.value(forKey: "hasKeyboardFocus") as? Bool) == true {
                let typed = (input.value as? String) ?? ""
                if !typed.isEmpty, typed != input.placeholderValue {
                    input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: typed.count + 2))
                    let left = (input.value as? String) ?? ""
                    if left.isEmpty || left == input.placeholderValue { return }
                }
            }
            focusComposerInput(input, in: app)
            let placeholder = input.placeholderValue ?? ""
            for _ in 0..<3 {
                let current = (input.value as? String) ?? ""
                if current.isEmpty || current == placeholder {
                    return
                }
                input.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.5)).tap()
                let deleteCount = min(max(current.count + 6, 28), 96)
                let deleteSeq = String(repeating: XCUIKeyboardKey.delete.rawValue, count: deleteCount)
                input.typeText(deleteSeq)
                RunLoop.current.run(until: Date().addingTimeInterval(0.2))
                let after = (input.value as? String) ?? ""
                if after.isEmpty || after == placeholder {
                    return
                }
            }
        }

        let composerInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        let branchSelector = app.descendants(matching: .any)["home-branch-selector"].firstMatch
        let sendButton = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        let slashPopup = app.descendants(matching: .any)["composer-slash-popup"].firstMatch
        let mentionPopup = app.descendants(matching: .any)["composer-mention-popup"].firstMatch
        XCTAssertTrue(composerInput.waitForExistence(timeout: 6))
        XCTAssertTrue(branchSelector.waitForExistence(timeout: 6))

        // Wait for live GetCustomizationsCatalog hydration to populate workspace rules, skills & plugins
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))

        // 0. Select the local Desktop project. The Cloud limits of `@` are checked in a Cloud chat (step 5) and,
        //    without a simulator, by MentionAutocompleteEngineTests.
        let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 5))
        selectHomeProject("sample_app_ai", selector: projectSelector, in: app)

        // 1. Home bare `/` floats above branch selector, shows Actions + enabled custom Skill, hides disabled skill & /compact & /new
        focusComposerInput(composerInput, in: app)
        let softwareKeyboard = app.keyboards.firstMatch
        if softwareKeyboard.exists && softwareKeyboard.frame.height > 80 {
            XCTAssertLessThanOrEqual(
                composerInput.frame.maxY,
                softwareKeyboard.frame.minY + 4,
                "Home composer text input must stay visible above the software keyboard"
            )
            // Two-state composer (#517): with an empty draft the trailing slot is Mic, not Send.
            let trailingAction = app.buttons[PocketIonAccessibilityID.Composer.mic].firstMatch
            XCTAssertTrue(trailingAction.waitForExistence(timeout: 3), "Focused empty Home composer must show composer-btn-mic")
            XCTAssertLessThanOrEqual(
                trailingAction.frame.maxY,
                softwareKeyboard.frame.minY + 4,
                "Home composer toolbar must stay visible above the software keyboard"
            )
        }
        let composerMaxYBeforeSlash = composerInput.frame.maxY
        composerInput.typeText("/")
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 5), "Typing '/' on Home must open floating composer-slash-popup")
        XCTAssertTrue(app.descendants(matching: .any)["composer-slash-hint"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(waitForNonExistence(branchSelector, timeout: 3), "Project/branch chips must step aside while / list is open")
        RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        XCTAssertLessThanOrEqual(
            slashPopup.frame.maxY,
            composerInput.frame.minY + 14,
            "Floating / slash popup must anchor above composer"
        )
        XCTAssertLessThanOrEqual(
            abs(composerInput.frame.maxY - composerMaxYBeforeSlash),
            12,
            "Typing '/' must not shift composer vertically"
        )
        XCTAssertGreaterThanOrEqual(
            slashPopup.frame.minY,
            hostPill.frame.maxY - 4,
            "Floating / slash popup must stay below top nav bar"
        )
        XCTAssertTrue(app.buttons["composer-slash-item-plan"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["composer-slash-item-compact"].exists, "/compact must be hidden on Home new conversation")
        XCTAssertFalse(app.buttons["composer-slash-item-new"].exists, "/new must be hidden on Home new conversation")
        attachScreenshot(named: "07a_Live_Home_Slash_Popup")

        // Deleting '/' trigger closes slash popup cleanly and restores project/branch chips
        composerInput.typeText(XCUIKeyboardKey.delete.rawValue)
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4), "Deleting '/' trigger must close slash popup")
        XCTAssertTrue(branchSelector.waitForExistence(timeout: 4), "Project/branch chips must return once / list closes")

        // A live custom skill from GetCustomizationsCatalog reaches the popup. Which skills are hidden, and which
        // text triggers the popup (paths, emails, aliases), is covered by DesktopSkillsAndSlashCommandsTests,
        // AntigravityV233Tests and MentionAutocompleteEngineTests.
        clearComposerText(composerInput)
        composerInput.typeText("/go-t")
        XCTAssertTrue(app.buttons["composer-slash-item-go-testing"].waitForExistence(timeout: 4), "Live enabled custom skill /go-testing must appear in / popup")

        // 2. Home immediate client slash action: `/model` click. `/mode` + Send opening the same sheet is covered by
        // MentionAutocompleteEngineTests.
        clearComposerText(composerInput)
        composerInput.typeText("/mod")
        let modelSlashRow = app.buttons["composer-slash-item-model"].firstMatch
        XCTAssertTrue(modelSlashRow.waitForExistence(timeout: 4))
        modelSlashRow.tap()
        let modelSheet = app.descendants(matching: .any)["model-picker-sheet"].firstMatch
        XCTAssertTrue(modelSheet.waitForExistence(timeout: 5), "Selecting /model must open Model Picker sheet")
        app.buttons["btn-close-model"].firstMatch.tap()
        XCTAssertTrue(waitForNonExistence(modelSheet, timeout: 4))

        // 3. Composable `/` chaining + combined `@` mention selection (Rule, File, Conversation, Plugin) + chip removal + Send
        clearComposerText(composerInput)
        composerInput.typeText("/plan /gr")
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["composer-slash-item-plan"].exists, "Chained slash menu must hide already-selected /plan")
        XCTAssertFalse(app.buttons["composer-slash-item-model"].exists, "Chained slash menu must hide client actions")
        let grillRow = app.buttons["composer-slash-item-grill-me"].firstMatch
        XCTAssertTrue(grillRow.waitForExistence(timeout: 4))
        grillRow.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4), "Selecting /grill-me must append trailing space and close slash popup")

        // Now type `@` right after `/plan /grill-me ` -> opens floating Mention Context directly above composer
        XCTAssertTrue(branchSelector.waitForExistence(timeout: 4), "Project/branch chips must return once / list closes")
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        let composerMaxYBeforeMention = composerInput.frame.maxY
        composerInput.typeText("@")
        XCTAssertTrue(mentionPopup.waitForExistence(timeout: 5), "Typing '@' after '/plan /grill-me ' must open floating mention popup")
        XCTAssertTrue(app.descendants(matching: .any)["composer-mention-hint"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertTrue(waitForNonExistence(branchSelector, timeout: 3), "Project/branch chips must step aside while @ list is open")
        RunLoop.current.run(until: Date().addingTimeInterval(0.25))
        XCTAssertLessThanOrEqual(
            mentionPopup.frame.maxY,
            composerInput.frame.minY + 14,
            "Floating @ mention popup must anchor above composer"
        )
        XCTAssertLessThanOrEqual(
            abs(composerInput.frame.maxY - composerMaxYBeforeMention),
            12,
            "Typing '@' must not shift composer vertically"
        )
        XCTAssertGreaterThanOrEqual(
            mentionPopup.frame.minY,
            hostPill.frame.maxY - 4,
            "Floating @ mention popup must stay below top nav bar"
        )
        let fileRow = app.buttons["mention-row-file:internal/tag/manager.go"].firstMatch
        XCTAssertTrue(fileRow.waitForExistence(timeout: 6), "Bare '@' on Local Desktop must load Recently opened file via SearchWorkspaceFiles")
        attachScreenshot(named: "07b_Live_Home_Mention_Browse_And_Files")

        // Select workspace rule AGENTS.md directly from the unified flat list -> inserts inline rule name
        let ruleRow = app.buttons["mention-row-rule:AGENTS.md"].firstMatch
        XCTAssertTrue(ruleRow.waitForExistence(timeout: 4), "Unified mention list must display workspace rule AGENTS.md")
        ruleRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((composerInput.value as? String) ?? "").contains("AGENTS.md")
            },
            "Selecting rule must insert AGENTS.md inline in the composer"
        )

        // Insert Plugin via `@Git`, then Backspace over the trailing space + inline name to remove it
        composerInput.typeText("@Git")
        let pluginRow = app.buttons["mention-row-plugin:plugin-github"].firstMatch
        XCTAssertTrue(pluginRow.waitForExistence(timeout: 4))
        pluginRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((composerInput.value as? String) ?? "").contains("GitHub")
            },
            "Selecting plugin must insert GitHub inline"
        )
        composerInput.typeText(XCUIKeyboardKey.delete.rawValue + XCUIKeyboardKey.delete.rawValue)
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                !(((composerInput.value as? String) ?? "").contains("GitHub"))
            },
            "Backspace behind an inline name must remove the entire plugin name"
        )

        // Attach File via `@man`
        composerInput.tap()
        composerInput.typeText("@man")
        XCTAssertTrue(fileRow.waitForExistence(timeout: 6), "Typing '@man' must return manager.go via SearchWorkspaceFiles")
        fileRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((composerInput.value as? String) ?? "").contains("manager.go")
            },
            "Selecting file must insert manager.go inline"
        )

        // Attach Conversation via `@Sam`
        composerInput.typeText("@Sam")
        let convRow = app.buttons["mention-row-conv:cid-sample-review"].firstMatch
        XCTAssertTrue(convRow.waitForExistence(timeout: 4))
        convRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((composerInput.value as? String) ?? "").contains("Sample Tag Code Review")
            }
        )

        // Complete prompt & send -> verify server received ordered items with /plan, /grill-me, rules, file, conversation, and audit auth
        composerInput.typeText("audit auth")
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()

        XCTAssertTrue(
            waitForTextContaining("收到来自 iOS 真模拟器的实时指令", in: app, timeout: 15),
            "Sending combined / + @ prompt must start cascade and render streamed reply"
        )
        let sentComboVerified = waitUntilCondition(timeout: 6.0) {
            server.sentMessageBodiesSnapshot().contains { body in
                body.contains("plan")
                    && body.contains("grill-me")
                    && body.contains("audit auth")
                    && body.contains("manager.go")
                    && (body.contains("\"rule\"") || body.contains("rule_mention") || body.contains("ruleMention"))
                    && (body.contains("\"conversation\"") || body.contains("conversation_mention") || body.contains("conversationMention"))
                    && !(body.contains("\"plugin\"") || body.contains("plugin_mention") || body.contains("pluginMention"))
            }
        }
        XCTAssertTrue(
            sentComboVerified,
            "SendUserCascadeMessage must transmit exact chained slash prompt and all remaining typed @ mention items (sent: \(server.sentMessageBodiesSnapshot()))"
        )
        attachScreenshot(named: "07c_Live_Chat_Sent_Slash_And_Mentions")

        // 4. Active Chat `/` & `@` E2E: `/compact`, attachment-only send, and a folder mention.
        let chatInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))
        chatInput.tap()
        chatInput.typeText("/co")
        let compactRow = app.buttons["composer-slash-item-compact"].firstMatch
        XCTAssertTrue(compactRow.waitForExistence(timeout: 4), "Active Chat must expose /compact in floating slash popup")
        compactRow.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4))
        // A picked command lives inline: Backspace over the trailing space and the inline name takes all of it away.
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((chatInput.value as? String) ?? "").contains("/compact")
            },
            "/compact must appear inline in the field"
        )
        chatInput.typeText(XCUIKeyboardKey.delete.rawValue + XCUIKeyboardKey.delete.rawValue)
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                !(((chatInput.value as? String) ?? "").contains("/compact"))
            }
        )

        // Attachment-only send (empty text + `@README.md` chip)
        clearComposerText(chatInput)
        chatInput.typeText("@read")
        let readmeRow = app.buttons["mention-row-file:README.md"].firstMatch
        if !readmeRow.waitForExistence(timeout: 6) {
            clearComposerText(chatInput)
            focusComposerInput(chatInput, in: app)
            chatInput.typeText("@read")
        }
        if !readmeRow.waitForExistence(timeout: 6) {
            // Batch #37: the popup stayed open with no rows and no SearchWorkspaceFiles("read")
            // reached the host. Log it, then re-type the last character so the composer emits a
            // fresh text change, which is what a user would do.
            let missHeader = app.buttons["btn-chat-header-host-info"].firstMatch
            let missTitles = app.descendants(matching: .any).matching(identifier: "chat-nav-title")
                .allElementsBoundByIndex.map(\.label)
            print("[UITEST-DIAG] @read mention miss: header='\(missHeader.exists ? missHeader.label : "<none>")' navTitles=\(missTitles) searchReqs=\(server.searchWorkspaceFilesRequestsSnapshot()) requests=\(server.requestLogSnapshot(last: 30))")
            chatInput.typeText(XCUIKeyboardKey.delete.rawValue + "d")
        }
        let readmeFound = readmeRow.waitForExistence(timeout: 6)
        if !readmeFound {
            let inputVal = (chatInput.value as? String) ?? "<nil>"
            let hostErr = app.descendants(matching: .any)["mention-host-error-banner"].exists
            let hostUnsup = app.descendants(matching: .any)["mention-host-unsupported-banner"].exists
            let visibleMentionIds = app.buttons.allElementsBoundByIndex
                .map(\.identifier)
                .filter { $0.hasPrefix("mention-") }
            // Batch #43/#44: the new local chat's header read as the Cloud project. The host popover
            // shows the resolved host and workspace path, which says which project object the chat
            // resolved to (draft, summary or Home selection).
            let failHeader = app.buttons["btn-chat-header-host-info"].firstMatch
            if failHeader.exists {
                failHeader.tap()
                let hostPopover = app.descendants(matching: .any)["chat-host-info-popover"].firstMatch
                let popoverTexts = hostPopover.waitForExistence(timeout: 3)
                    ? hostPopover.staticTexts.allElementsBoundByIndex.map(\.label)
                    : []
                print("[UITEST-DIAG] @read miss host popover: \(popoverTexts)")
                if hostPopover.exists { app.buttons["btn-sheet-close"].firstMatch.tap() }
            }
            XCTFail(
                "Expected mention-row-file:README.md after typing '@read' in Active Chat "
                    + "(inputValue=\(inputVal), mentionPopupExists=\(mentionPopup.exists), "
                    + "hostError=\(hostErr), hostUnsupported=\(hostUnsup), "
                    + "visibleMentionButtons=\(visibleMentionIds), "
                    + "searchReqs=\(server.searchWorkspaceFilesRequestsSnapshot()))"
            )
        }
        readmeRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((chatInput.value as? String) ?? "").contains("README.md")
            }
        )
        let countBeforeAttachOnly = server.sentMessageBodiesSnapshot().count
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()
        let attachOnlySent = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            guard bodies.count > countBeforeAttachOnly else { return false }
            let latest = bodies.last ?? ""
            return latest.contains("README.md")
        }
        XCTAssertTrue(attachOnlySent, "Sending with only an inline @ mention must dispatch file item")

        // Folder mention (`@tag/` -> `Kind.folder`) inline insert + live send wire verification
        focusComposerInput(chatInput, in: app)
        chatInput.typeText("@tag/")
        let folderRow = app.buttons["mention-row-file:internal/tag/"].firstMatch
        XCTAssertTrue(folderRow.waitForExistence(timeout: 6), "Typing '@tag/' must list folder internal/tag/ via SearchWorkspaceFiles")
        folderRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((chatInput.value as? String) ?? "").contains("tag/")
            },
            "Selecting folder must insert tag/ inline"
        )
        chatInput.typeText("check folder")
        let countBeforeFolderSend = server.sentMessageBodiesSnapshot().count
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()
        let folderSent = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            guard bodies.count > countBeforeFolderSend else { return false }
            let latest = bodies.last ?? ""
            return latest.contains("check folder") && latest.contains("internal/tag/")
        }
        XCTAssertTrue(folderSent, "Sending with attached @tag/ folder chip must transmit folder URI on wire")

        // 5. Cloud Session `@` & `/` Strict Guard (open `cid-arch-research` Cloud conversation via Sidebar)
        let backToHome = app.buttons["btn-back-sessions"].firstMatch
        XCTAssertTrue(backToHome.waitForExistence(timeout: 5), "Chat screen must render btn-back-sessions")
        backToHome.tap()
        let sidebarBtn = app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 6))
        XCTAssertTrue(
            waitForNonExistence(app.keyboards.firstMatch, timeout: 4),
            "Exiting conversation back to Home after composer typing must collapse the software keyboard"
        )
        sidebarBtn.tap()
        let cloudConvRow = app.buttons["drawer-conv-cid-arch-research"].firstMatch
        XCTAssertTrue(cloudConvRow.waitForExistence(timeout: 6))
        cloudConvRow.tap()
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))

        let searchCountBeforeCloud = server.searchWorkspaceFilesCount()
        focusComposerInput(chatInput, in: app)
        chatInput.typeText("/")
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 4))
        XCTAssertTrue(app.buttons["composer-slash-item-plan"].waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["composer-slash-item-browser"].exists, "Cloud session must hide local-only /browser command")

        clearComposerText(chatInput)
        chatInput.typeText("@")
        XCTAssertTrue(mentionPopup.waitForExistence(timeout: 4))
        XCTAssertTrue(app.descendants(matching: .any)["composer-mention-hint"].firstMatch.waitForExistence(timeout: 4))
        XCTAssertFalse(app.buttons["mention-row-plugin:plugin-github"].exists, "Cloud session must hide Plugins")
        XCTAssertFalse(app.buttons["mention-row-file:internal/tag/manager.go"].exists, "Cloud session must never display host files")
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        XCTAssertEqual(
            server.searchWorkspaceFilesCount(),
            searchCountBeforeCloud,
            "Cloud session must make zero SearchWorkspaceFiles RPC calls"
        )
        attachScreenshot(named: "07d_Live_Cloud_Mention_Guard")

        // Cloud live compose with `@rule` + `@conv` chips while `cid-arch-research` is streaming ->
        // Send queues the follow-up as a bubble at the end of the chat, then Send now dispatches NEXT_INVOCATION + both chips
        let cloudRuleRow = app.buttons["mention-row-rule:AGENTS.md"].firstMatch
        XCTAssertTrue(cloudRuleRow.waitForExistence(timeout: 4), "Cloud mention popup must expose @rule:AGENTS.md")
        cloudRuleRow.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((chatInput.value as? String) ?? "").contains("AGENTS.md")
            }
        )

        chatInput.typeText("@Sam")
        let cloudConvRowItem = app.buttons["mention-row-conv:cid-sample-review"].firstMatch
        XCTAssertTrue(cloudConvRowItem.waitForExistence(timeout: 4), "Cloud mention popup must expose conversation mention")
        cloudConvRowItem.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4) {
                ((chatInput.value as? String) ?? "").contains("Sample Tag Code Review")
            }
        )

        chatInput.typeText("cloud steer")
        let countBeforeCloudQueue = server.sentMessageBodiesSnapshot().count
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()

        // UE v3 Simple: queued message appears inline at end of chat as a dimmed bubble with "Sends after this turn · Send now" caption
        let queuedBubble = app.descendants(matching: .any).matching(
            NSPredicate(format: "identifier BEGINSWITH %@ AND label CONTAINS %@", "queued-inline-bubble-", "cloud steer")
        ).firstMatch
        XCTAssertTrue(
            queuedBubble.waitForExistence(timeout: 6),
            "Mid-turn Send with default WHEN_IDLE must enqueue follow-up into inline dimmed queued bubble"
        )
        XCTAssertEqual(
            server.sentMessageBodiesSnapshot().count,
            countBeforeCloudQueue,
            "Queued mid-turn follow-up must not dispatch SendUserCascadeMessage before Send now"
        )
        // Dismiss software keyboard so caption Send now / queued bubble is unobstructed
        if app.keyboards.firstMatch.exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)).tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        let captionSendNowBtn = app.buttons[PocketIonAccessibilityID.Queued.inlineSendNow].firstMatch
        XCTAssertTrue(captionSendNowBtn.waitForExistence(timeout: 5), "The caption under the bubble must offer Send now")
        captionSendNowBtn.tap()

        let cloudSteeredVerified = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            guard bodies.count > countBeforeCloudQueue else { return false }
            let latest = bodies.last ?? ""
            return latest.contains("cloud steer")
                && (latest.contains("\"rule\"") || latest.contains("rule_mention") || latest.contains("ruleMention"))
                && (latest.contains("\"conversation\"") || latest.contains("conversation_mention") || latest.contains("conversationMention"))
                && latest.contains("MESSAGE_DELIVERY_STRATEGY_NEXT_INVOCATION")
        }
        XCTAssertTrue(
            cloudSteeredVerified,
            "Steering queued Cloud follow-up must transmit NEXT_INVOCATION + @rule + @conv mentions (sent: \(server.sentMessageBodiesSnapshot()))"
        )
        XCTAssertEqual(
            server.searchWorkspaceFilesCount(),
            searchCountBeforeCloud,
            "Cloud compose + queue + steer must still make zero SearchWorkspaceFiles RPC calls"
        )

        // 6. Local host `SearchWorkspaceFiles` error & unsupported degradation:
        // verify HTTP 500 (`mention-host-error-banner`) FIRST before 404 negative-cache (`mention-host-unsupported-banner`)
        server.setSearchWorkspaceFilesServerError(true)
        if backToHome.waitForExistence(timeout: 4) {
            backToHome.tap()
        }
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 6))
        sidebarBtn.tap()
        let localConvRow = app.buttons["drawer-conv-cid-sample-review"].firstMatch
        XCTAssertTrue(localConvRow.waitForExistence(timeout: 6))
        localConvRow.tap()
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))

        chatInput.tap()
        chatInput.typeText("@")
        let errorBanner = app.descendants(matching: .any)["mention-host-error-banner"].firstMatch
        XCTAssertTrue(
            errorBanner.waitForExistence(timeout: 6),
            "HTTP 500 on Desktop SearchWorkspaceFiles must display explicit mention-host-error-banner"
        )
        XCTAssertTrue(
            app.buttons["mention-row-rule:AGENTS.md"].waitForExistence(timeout: 4),
            "Rules must remain selectable when SearchWorkspaceFiles returns a transient HTTP 500"
        )
        attachScreenshot(named: "07e_Live_Mention_Host_Error_Banner")

        server.setSearchWorkspaceFilesServerError(false)
        server.setSearchWorkspaceFilesUnsupported(true)
        clearComposerText(chatInput)
        chatInput.typeText("@")
        let unsupportedBanner = app.descendants(matching: .any)["mention-host-unsupported-banner"].firstMatch
        XCTAssertTrue(
            unsupportedBanner.waitForExistence(timeout: 6),
            "Unsupported Desktop SearchWorkspaceFiles must display explicit mention-host-unsupported-banner"
        )
        XCTAssertTrue(
            app.descendants(matching: .any)["composer-mention-hint"].firstMatch.waitForExistence(timeout: 4),
            "Bare '@' on unsupported host must preserve hint line (input=\(String(describing: chatInput.value)))"
        )
        XCTAssertTrue(
            app.buttons["mention-row-rule:AGENTS.md"].waitForExistence(timeout: 4),
            "Rules must remain selectable even when SearchWorkspaceFiles is unsupported (input=\(String(describing: chatInput.value)))"
        )
        attachScreenshot(named: "07f_Live_Mention_Host_Unsupported_Banner")
    }

    // MARK: Pairing: each thing that can go wrong ends in its own words

    private func launchPairingShowcase(_ name: String, language: String = "en") -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", name, "--ui-appearance", "light", "--ui-language", language]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()
        return app
    }

    func testPairingScannerSaysWhereTheCodeIs() {
        let app = launchPairingShowcase("pair-qr")
        let close = app.buttons["btn-qr-close"]
        XCTAssertTrue(close.waitForExistence(timeout: 10))
        XCTAssertLessThan(close.frame.midX, app.frame.midX, "Close is on the left")
        XCTAssertTrue(app.staticTexts["On your computer, in Antigravity"].exists)
        let steps = ["1. Settings, Environments", "2. Turn on Remote Control", "3. Scan the code next to Device name"]
        for (index, spoken) in steps.enumerated() {
            let row = app.descendants(matching: .any)["qr-step-\(index + 1)"].firstMatch
            XCTAssertEqual(row.label, spoken)
            XCTAssertGreaterThanOrEqual(row.frame.height, 44)
            XCTAssertTrue(app.frame.contains(row.frame), "Row \(index + 1) is on the first screen")
        }
        XCTAssertTrue(app.staticTexts["Turn Remote Control off there to end the access."].exists)
        XCTAssertFalse(app.descendants(matching: .any)["qr-notice"].exists)
    }

    func testPairingWithoutACameraPutsTheRowsFirstAndRefusesAForeignLink() {
        let app = launchPairingShowcase("pair-qr-no-camera")
        let row = app.descendants(matching: .any)["qr-step-1"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        let link = app.buttons["btn-qr-paste-link-toggle"]
        let photos = app.buttons["btn-qr-choose-photos"]
        let camera = app.buttons["btn-qr-allow-camera"]
        XCTAssertTrue(camera.label.contains("Allow the camera in Settings"))
        XCTAssertLessThan(row.frame.maxY, link.frame.minY)
        XCTAssertLessThan(link.frame.maxY, camera.frame.minY)
        XCTAssertTrue(photos.exists, "A picture still works without a camera")
        XCTAssertFalse(app.buttons["btn-qr-torch-toggle"].exists)

        let input = app.textFields["input-qr-manual-link"]
        input.tap()
        input.typeText("https://example.com/menu\n")
        let notice = app.descendants(matching: .any)["qr-notice"].firstMatch
        XCTAssertTrue(notice.waitForExistence(timeout: 5))
        XCTAssertEqual(notice.label, "This isn’t an Antigravity code")
        XCTAssertFalse(app.buttons["btn-qr-retry"].exists)
        XCTAssertFalse(app.staticTexts["showcase-accepted-code"].exists)

        // Folding the field in must not take the reason with it.
        link.tap()
        XCTAssertTrue(input.waitForNonExistence(timeout: 3))
        XCTAssertTrue(notice.exists)
        XCTAssertGreaterThanOrEqual(notice.frame.minY, photos.frame.maxY)
    }

    func testPairingWithoutACameraShowsWhatIsWrongWithAPicture() {
        let app = launchPairingShowcase("pair-qr-no-camera-offline")
        let retry = app.buttons["btn-qr-retry"]
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        let notice = app.descendants(matching: .any)["qr-notice"].firstMatch
        let photos = app.buttons["btn-qr-choose-photos"]
        XCTAssertGreaterThanOrEqual(notice.frame.minY, photos.frame.maxY, "Under the row the picture came from")

        app.buttons["btn-qr-paste-link-toggle"].tap()
        XCTAssertTrue(app.textFields["input-qr-manual-link"].waitForNonExistence(timeout: 3))
        XCTAssertEqual(notice.label, "No internet connection")
        XCTAssertTrue(retry.isHittable)
        retry.tap()
        XCTAssertTrue(retry.waitForExistence(timeout: 3), "Still no network: the code stays")
    }

    func testPairingNoticeAboutALinkOutlivesItsFieldButNotItsText() {
        let app = launchPairingShowcase("pair-qr-offline")
        let toggle = app.buttons["btn-qr-paste-link-toggle"]
        XCTAssertTrue(toggle.waitForExistence(timeout: 10))
        toggle.tap()
        let input = app.textFields["input-qr-manual-link"]
        XCTAssertTrue(input.waitForExistence(timeout: 3))
        input.tap()
        input.typeText("https://antigravity.google.com/r/66666666-7777-8888-9999-000000000000\n")
        let notice = app.descendants(matching: .any)["qr-notice"].firstMatch
        let connect = app.buttons["btn-qr-manual-connect"]
        XCTAssertTrue(notice.waitForExistence(timeout: 5))
        XCTAssertGreaterThanOrEqual(notice.frame.minY, connect.frame.maxY, "At the field")

        toggle.tap()
        XCTAssertTrue(input.waitForNonExistence(timeout: 3))
        let firstStep = app.descendants(matching: .any)["qr-step-1"].firstMatch
        XCTAssertTrue(notice.waitForExistence(timeout: 3))
        XCTAssertLessThanOrEqual(notice.frame.maxY, firstStep.frame.minY, "Under the camera")
        XCTAssertTrue(app.buttons["btn-qr-retry"].exists)

        toggle.tap()
        XCTAssertTrue(input.waitForExistence(timeout: 3))
        input.tap()
        input.typeText("1")
        XCTAssertTrue(notice.waitForNonExistence(timeout: 3), "Another link: Retry must not connect with the old one")
        XCTAssertFalse(app.buttons["btn-qr-retry"].exists)
    }

    /// Passes with Reduce Motion on and off, and says the opposite in each: run it both ways.
    func testPairingFinderLineFollowsReduceMotion() {
        let app = launchPairingShowcase("pair-qr")
        XCTAssertTrue(app.buttons["btn-qr-close"].waitForExistence(timeout: 10))
        let torch = app.buttons["btn-qr-torch-toggle"]
        // The camera's picture above its buttons. The bar with the clock is not in it.
        let area = CGRect(x: 0, y: torch.frame.minY - 200, width: app.frame.width, height: 190)
        Thread.sleep(forTimeInterval: 2)
        let pictures = (0..<4).map { _ in
            Thread.sleep(forTimeInterval: 0.4)
            return pixels(of: app.screenshot().image, in: area)
        }
        let isMoving = Set(pictures).count > 1
        XCTAssertEqual(isMoving, !UIAccessibility.isReduceMotionEnabled)
    }

    private func pixels(of image: UIImage, in area: CGRect) -> Data {
        let format = UIGraphicsImageRendererFormat()
        format.scale = image.scale
        let cut = UIGraphicsImageRenderer(size: area.size, format: format).image { _ in
            image.draw(at: CGPoint(x: -area.minX, y: -area.minY))
        }
        return cut.pngData() ?? Data()
    }

    func testPairingWithoutANetworkKeepsTheCodeAndOffersRetry() {
        let app = launchPairingShowcase("pair-qr-offline")
        let retry = app.buttons["btn-qr-retry"]
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        let notice = app.descendants(matching: .any)["qr-notice"].firstMatch
        XCTAssertEqual(notice.label, "No internet connection")
        retry.tap()
        XCTAssertTrue(retry.waitForExistence(timeout: 3), "Still no network: the code stays")
        XCTAssertEqual(notice.label, "No internet connection")
        XCTAssertFalse(app.staticTexts["showcase-accepted-code"].exists)
    }

    func testPairingRetryConnectsOnceTheNetworkIsBack() {
        let app = launchPairingShowcase("pair-qr-back-online")
        let retry = app.buttons["btn-qr-retry"]
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        retry.tap()
        let accepted = app.staticTexts["showcase-accepted-code"]
        XCTAssertTrue(accepted.waitForExistence(timeout: 5))
        XCTAssertEqual(accepted.label, "https://antigravity.google.com/r/11111111-2222-3333-4444-555555555555")
    }

    func testExpiredLinkIsSaidOnWelcome() {
        let app = launchPairingShowcase("link-expired")
        let badge = app.descendants(matching: .any)["badge-welcome-session-expired"].firstMatch
        XCTAssertTrue(badge.waitForExistence(timeout: 10))
        XCTAssertTrue(badge.isHittable)
    }

    func testWelcomeSaysWhereTheCodeIsInChinese() {
        let app = launchPairingShowcase("connect-host", language: "zh-Hans")
        XCTAssertTrue(
            app.staticTexts["在电脑上打开 Antigravity, Settings, Environments，扫描那里的二维码。"].waitForExistence(timeout: 10),
            "VoiceOver reads the names without the arrows"
        )
    }

    /// Regression test: pairing via modal `.sheet` on `AntigravityWelcomeView` must defer the root
    /// `Welcome -> pairedShellView` transition until UIKit finishes dismissing the modal sheet,
    /// ensuring zero orphaned touch-blocking overlay on Agents Home after first-time onboarding.
    func testWelcomeSheetDismissAndPairingTransitionKeepsHomeInteractive() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 8), "Initial live launch must reach Agents Home")

        // 1. Disconnect cleanly to enter the unpaired Welcome screen deterministically
        let settingsNav = app.buttons[PocketIonAccessibilityID.Home.drawerNavSettings]
        for _ in 0..<2 {
            sidebarButton.tap()
            if settingsNav.waitForExistence(timeout: 4) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        XCTAssertTrue(settingsNav.waitForExistence(timeout: 5), "Sidebar must expose Settings nav")
        settingsNav.tap()

        let hostsRow = app.buttons["row-settings-hosts"].firstMatch
        scrollUntilHittable(hostsRow, in: app, maxSwipes: 6)
        XCTAssertTrue(hostsRow.waitForExistence(timeout: 6), "Settings must expose Hosts & Connection entry (row-settings-hosts)")
        hostsRow.tap()

        let disconnectButton = app.buttons["btn-disconnect-host"]
        scrollUntilHittable(disconnectButton, in: app, maxSwipes: 8)
        XCTAssertTrue(disconnectButton.waitForExistence(timeout: 6), "Hosts & Connection subpage must expose Sign Out & Disconnect")
        disconnectButton.tap()

        let getStartedButton = app.buttons["btn-welcome-get-started"]
        XCTAssertTrue(getStartedButton.waitForExistence(timeout: 8), "Disconnecting must present AntigravityWelcomeView")

        // 2. Open and dismiss the QR scanner modal sheet on Welcome to verify single `.sheet(item:)` lifecycle
        // Batch #38: right after Disconnect the Welcome screen was still in its entrance animation
        // (welcome-screen frame scaled to 562x994) and the first Get Started tap was dropped. Wait for
        // the layout to settle, then tap again once if the pairing options did not appear.
        let welcomeScreen = app.descendants(matching: .any)["welcome-screen"].firstMatch
        _ = waitUntilCondition(timeout: 3) {
            getStartedButton.isHittable
                && (!welcomeScreen.exists || welcomeScreen.frame.width <= app.windows.firstMatch.frame.width + 1)
        }
        let scanQRButton = app.buttons["btn-welcome-scan-qr"]
        getStartedButton.tap()
        if !scanQRButton.waitForExistence(timeout: 3), getStartedButton.exists {
            RunLoop.current.run(until: Date().addingTimeInterval(0.5))
            getStartedButton.tap()
        }
        XCTAssertTrue(scanQRButton.waitForExistence(timeout: 5), "Get Started must reveal Pair via QR Code")
        scanQRButton.tap()

        let qrCloseButton = app.buttons["btn-qr-close"]
        XCTAssertTrue(qrCloseButton.waitForExistence(timeout: 6), "Pair via QR Code must present QR scanner sheet")
        _ = waitUntilCondition(timeout: 3) { qrCloseButton.isHittable }
        for _ in 0..<2 {
            if !qrCloseButton.exists { break }
            qrCloseButton.tap()
            if waitForNonExistence(qrCloseButton, timeout: 3) { break }
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }
        XCTAssertTrue(waitForNonExistence(qrCloseButton, timeout: 5), "QR scanner sheet must dismiss cleanly")
        XCTAssertTrue(getStartedButton.waitForExistence(timeout: 5) && getStartedButton.isHittable)

        // 2b. Settings opens from Welcome, which has its own navigation stack, and the edge swipe returns to Welcome.
        let welcomeSettingsButton = app.buttons["btn-welcome-settings"]
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) { welcomeSettingsButton.exists && welcomeSettingsButton.isHittable },
            "Welcome screen must offer its Settings button once the QR sheet is gone"
        )
        welcomeSettingsButton.tap()
        let welcomeSettingsBack = app.buttons["btn-settings-back"]
        XCTAssertTrue(welcomeSettingsBack.waitForExistence(timeout: 5), "Tapping Welcome Settings button must push Settings screen")
        performEdgeSwipeBack(in: app)
        XCTAssertTrue(
            waitForNonExistence(welcomeSettingsBack, timeout: 5),
            "Left-edge swipe-back on Settings pushed from Welcome must pop it"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) { getStartedButton.isHittable },
            "Left-edge swipe-back on Settings pushed from Welcome must return to Welcome"
        )

        // 3. Pair through the QR scanner modal sheet and verify `Welcome -> pairedShellView` leaves Home fully hittable
        getStartedButton.tap()
        XCTAssertTrue(scanQRButton.waitForExistence(timeout: 5))
        scanQRButton.tap()

        let manualInput = app.textFields["input-qr-manual-link"]
        XCTAssertTrue(manualInput.waitForExistence(timeout: 8), "Simulator QR scanner must show manual pairing link input")
        manualInput.tap()
        manualInput.typeText("antigravity://pair?url=http://127.0.0.1:\(server.port)&csrf=uitest-csrf-token&name=WelcomeSheetHost")

        let connectButton = app.buttons["btn-qr-manual-connect"]
        XCTAssertTrue(connectButton.waitForExistence(timeout: 4) && connectButton.isEnabled)
        connectButton.tap()

        // 4. Verify Agents Home is completely interactive (no orphaned UIKit modal layer swallowing touches)
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 10), "Pairing via Welcome sheet must transition to Agents Home")
        XCTAssertTrue(
            waitUntilCondition(timeout: 6) { sidebarButton.isHittable },
            "Agents Home btn-sidebar must be hittable immediately after Welcome sheet dismissal"
        )
        sidebarButton.tap()
        let drawerPanel = app.descendants(matching: .any)["sidebar-drawer-panel"].firstMatch
        XCTAssertTrue(
            drawerPanel.waitForExistence(timeout: 5),
            "Tapping btn-sidebar after Welcome modal transition must open Sidebar Drawer (no touch freeze)"
        )
        let drawerScrim = app.descendants(matching: .any)["sidebar-drawer-scrim"].firstMatch
        if drawerScrim.waitForExistence(timeout: 3) && drawerScrim.isHittable {
            drawerScrim.tap()
        } else {
            performSwipeCloseDrawer(in: app)
        }
        XCTAssertTrue(waitForNonExistence(drawerPanel, timeout: 5))

        let searchButton = app.buttons["btn-global-search"]
        XCTAssertTrue(searchButton.waitForExistence(timeout: 5) && searchButton.isHittable)
        searchButton.tap()
        let searchInput = app.descendants(matching: .any)["global-search-input"].firstMatch
        XCTAssertTrue(
            searchInput.waitForExistence(timeout: 5),
            "Tapping btn-global-search after Welcome modal transition must open Global Search cleanly"
        )

        // 5. Verify offline host removal flow in Settings verification fixture (macbook-pro-local online, studio-pc-local offline)
        app.terminate()
        let verifyApp = XCUIApplication()
        verifyApp.launchArguments = ["--ui-verify", "settings", "--ui-appearance", "light"]
        verifyApp.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        verifyApp.launch()

        let verifyHostsRow = verifyApp.buttons["row-settings-hosts"].firstMatch
        scrollUntilHittable(verifyHostsRow, in: verifyApp, maxSwipes: 6)
        XCTAssertTrue(
            verifyHostsRow.waitForExistence(timeout: 8),
            "Verification Settings must expose Hosts & Connection entry (row-settings-hosts)"
        )
        verifyHostsRow.tap()

        XCTAssertTrue(
            verifyApp.buttons["settings-host-macbook-pro-local"].waitForExistence(timeout: 6),
            "Online host macbook-pro-local must be displayed in Hosts & Connection"
        )
        XCTAssertFalse(
            verifyApp.buttons["btn-delete-host-macbook-pro-local"].exists,
            "Online host must not expose a delete button"
        )
        let deleteOfflineHostButton = verifyApp.buttons["btn-delete-host-studio-pc-local"].firstMatch
        XCTAssertTrue(
            deleteOfflineHostButton.waitForExistence(timeout: 5),
            "Offline host studio-pc-local must expose a Remove button"
        )
        deleteOfflineHostButton.tap()
        let confirmRemoveButton = verifyApp.alerts.buttons["Remove"].firstMatch
        XCTAssertTrue(
            confirmRemoveButton.waitForExistence(timeout: 5),
            "Tapping remove on offline host must show confirmation alert"
        )
        confirmRemoveButton.tap()
        XCTAssertTrue(
            waitForNonExistence(verifyApp.buttons["settings-host-studio-pc-local"].firstMatch, timeout: 5),
            "Confirmed removal must remove offline host studio-pc-local from Hosts & Connection"
        )
    }

    func waitUntilCondition(timeout: TimeInterval = 4.0, predicate: () -> Bool) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if predicate() { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return predicate()
    }

    /// True once the element has kept its place for `rest` seconds.
    func waitUntilResting(_ element: XCUIElement, for rest: TimeInterval = 1.5, timeout: TimeInterval = 20) -> Bool {
        var place = CGRect.null
        var since = Date()
        return waitUntilCondition(timeout: timeout) {
            let now = element.exists ? element.frame : .null
            if now != place {
                place = now
                since = Date()
            }
            return !now.isEmpty && Date().timeIntervalSince(since) >= rest
        }
    }

    /// Opens the seeded conversation. On a fresh start Home's lists come one after the other, and with the second one
    /// the rows move up: a tap before that lands on another conversation.
    func openSampleReviewFromHome(in app: XCUIApplication) -> Bool {
        let row = app.buttons["home-unread-cid-sample-review"].firstMatch
        guard row.waitForExistence(timeout: 45) else { return false }
        _ = app.buttons["home-running-cid-arch-research"].firstMatch.waitForExistence(timeout: 10)
        guard waitUntilResting(row) else { return false }
        row.tap()
        let title = app.staticTexts["chat-nav-title"].firstMatch
        guard title.waitForExistence(timeout: 15) else { return false }
        XCTAssertEqual(title.label, "Sample Tag Code Review", "The tapped row must open its own conversation")
        return true
    }

    private func waitUntilElementDisappears(_ element: XCUIElement, timeout: TimeInterval = 4) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if !element.exists {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return !element.exists
    }

    private func isAppearanceOptionSelected(_ element: XCUIElement) -> Bool {
        if element.isSelected {
            return true
        }
        if let rawValue = element.value as? String, rawValue.lowercased() == "selected" {
            return true
        }
        return false
    }

    private func waitForAppearanceOptionSelected(_ element: XCUIElement, timeout: TimeInterval = 4) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.exists && isAppearanceOptionSelected(element) {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return element.exists && isAppearanceOptionSelected(element)
    }

    private func waitForAccessibilityValue(
        _ element: XCUIElement,
        equals expected: String,
        timeout: TimeInterval = 4
    ) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.exists && (element.value as? String) == expected {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return element.exists && (element.value as? String) == expected
    }

    /// Verifies that a single tap on blank space outside the composer immediately dismisses
    /// keyboard focus on both Home and Chat without interfering with navigation or controls.
    func testSingleTapBlankAreaDismissesKeyboardOnHomeAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(hostPill.waitForExistence(timeout: 8), "Home must appear on launch")

        func hasKeyboardFocus(_ element: XCUIElement) -> Bool {
            (element.value(forKey: "hasKeyboardFocus") as? Bool) ?? false
        }

        // 1. Home: focus composer, then single-tap the non-interactive greeting -> focus/keyboard dismisses immediately.
        // Tap the greeting itself, not a screen position: the Needs you / Unread / Running cards can cover any fixed point.
        let homeInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(homeInput.waitForExistence(timeout: 6), "Home composer input must exist")
        homeInput.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4.0) { hasKeyboardFocus(homeInput) || app.keyboards.count > 0 },
            "Tapping Home composer must focus text input"
        )
        let homeHadSoftwareKeyboard = app.keyboards.count > 0

        let homeGreeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        XCTAssertTrue(homeGreeting.waitForExistence(timeout: 4), "Home greeting must stay on screen while the keyboard is up")
        homeGreeting.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) {
                !hasKeyboardFocus(homeInput) && (!homeHadSoftwareKeyboard || app.keyboards.count == 0)
            },
            "A single tap on Home blank area must immediately dismiss keyboard focus"
        )

        // 2. Open a live conversation via Sidebar and verify single-tap dismissal in Chat
        let sidebarBtn = app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 5))
        sidebarBtn.tap()
        let convRow = app.buttons["drawer-conv-cid-arch-research"].firstMatch
        XCTAssertTrue(convRow.waitForExistence(timeout: 6), "Sidebar must list conversation row")
        convRow.tap()

        let chatInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6), "Chat composer input must exist")
        chatInput.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 4.0) { hasKeyboardFocus(chatInput) || app.keyboards.count > 0 },
            "Tapping Chat composer must focus text input"
        )
        let chatHadSoftwareKeyboard = app.keyboards.count > 0

        let chatBlankSpot = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        chatBlankSpot.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 3.0) {
                !hasKeyboardFocus(chatInput) && (!chatHadSoftwareKeyboard || app.keyboards.count == 0)
            },
            "A single tap on Chat blank transcript area must immediately dismiss keyboard focus"
        )

        // 3. Interactive controls in Chat remain immediately responsive on first tap
        let backBtn = app.buttons["btn-back-sessions"].firstMatch
        XCTAssertTrue(backBtn.waitForExistence(timeout: 4))
        backBtn.tap()
        XCTAssertTrue(hostPill.waitForExistence(timeout: 5), "Back button must navigate to Home on first tap")
    }

    func scrollUntilHittable(
        _ element: XCUIElement,
        in app: XCUIApplication,
        maxSwipes: Int = 6,
        avoidBottomInset: CGFloat = 0,
        allowReverseSwipe: Bool = true
    ) {
        let appFrame = app.frame
        func isComfortablyVisible() -> Bool {
            guard element.exists && element.isHittable else { return false }
            let frame = element.frame
            guard !frame.isEmpty else { return false }
            return frame.minY >= appFrame.minY + 72 && frame.maxY <= appFrame.maxY - avoidBottomInset
        }
        if isComfortablyVisible() { return }

        let dragUpStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        let dragUpEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.28))
        let dragDownStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        let dragDownEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.74))

        for _ in 0..<maxSwipes {
            if isComfortablyVisible() { return }
            let frame = element.exists ? element.frame : .zero
            if allowReverseSwipe && !frame.isEmpty && frame.minY < appFrame.minY + 72 {
                dragDownStart.press(forDuration: 0.02, thenDragTo: dragDownEnd)
            } else {
                dragUpStart.press(forDuration: 0.02, thenDragTo: dragUpEnd)
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        }

        if allowReverseSwipe && !isComfortablyVisible() {
            for _ in 0..<maxSwipes {
                if isComfortablyVisible() { return }
                dragDownStart.press(forDuration: 0.02, thenDragTo: dragDownEnd)
                RunLoop.current.run(until: Date().addingTimeInterval(0.2))
            }
        }
    }

    /// Taps `+` and waits for the Add Context menu. A tap that lands while Home is still settling
    /// after a host or project switch is sometimes dropped (Batch #40), so it retries a few times.
    @discardableResult
    func openAddContextMenu(_ button: XCUIElement, in app: XCUIApplication) -> Bool {
        let menu = app.descendants(matching: .any)[PocketIonAccessibilityID.AddContext.liveMenu].firstMatch
        for _ in 0..<3 {
            button.tap()
            if menu.waitForExistence(timeout: 3) { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.4))
        }
        return menu.exists
    }

    private func performEdgeSwipeBack(in app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.02, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.85, dy: 0.5))
        start.press(forDuration: 0.02, thenDragTo: end)
    }

    private func performContentSwipeBack(in app: XCUIApplication, dy: CGFloat = 0.5) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.28, dy: dy))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.88, dy: dy))
        start.press(forDuration: 0.02, thenDragTo: end)
    }

    private func waitForLabel(of element: XCUIElement, toEqual expected: String, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if element.exists && element.label == expected { return true }
            RunLoop.current.run(until: Date().addingTimeInterval(0.2))
        }
        return element.exists && element.label == expected
    }

    /// The row of a project in Home's Project sheet. Its identifier ends with the id, which the computer gives.
    func homeProjectOption(_ name: String, in app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(
            NSPredicate(format: "identifier BEGINSWITH 'home-project-option-' AND label BEGINSWITH %@", name)
        ).firstMatch
    }

    /// Picks a project in Home's Project sheet and waits until the chip shows it.
    func selectHomeProject(
        _ name: String,
        selector projectSelector: XCUIElement,
        in app: XCUIApplication,
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        let sheet = app.descendants(matching: .any)["home-project-sheet"].firstMatch
        let option = homeProjectOption(name, in: app)
        projectSelector.tap()
        XCTAssertTrue(
            option.waitForExistence(timeout: 15),
            "Project \(name) must be in Home's Project sheet, also when the computer answers after it opened",
            file: file, line: line
        )
        waitUntilStill(sheet)
        option.tap()
        XCTAssertTrue(waitForNonExistence(sheet, timeout: 4), "One tap picks \(name)", file: file, line: line)
        XCTAssertTrue(
            waitUntilCondition { projectSelector.label.contains(name) },
            "Home's chip must say \(name), not '\(projectSelector.label)'", file: file, line: line
        )
        // The composer settles after the sheet, so that the next tap gets a valid hit point.
        RunLoop.current.run(until: Date().addingTimeInterval(0.5))
    }

    private func performSwipeCloseDrawer(in app: XCUIApplication) {
        let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.72, dy: 0.5))
        let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.08, dy: 0.5))
        start.press(forDuration: 0.02, thenDragTo: end)
    }

    func waitForNonExistence(_ element: XCUIElement, timeout: TimeInterval) -> Bool {
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline {
            if !element.exists {
                return true
            }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        return !element.exists
    }

    func waitForTextContaining(_ substring: String, in app: XCUIApplication, timeout: TimeInterval) -> Bool {
        let predicate = NSPredicate(format: "label CONTAINS[c] %@ OR value CONTAINS[c] %@", substring, substring)
        return app.descendants(matching: .any).matching(predicate).firstMatch.waitForExistence(timeout: timeout)
    }

    /// VoiceOver reads the title and the line of a card in one go, so each is a whole part of one label.
    func said(_ words: String, in place: XCUIElement) -> XCUIElement {
        let pattern = "(?s)(.*[,\\n] ?)?\(NSRegularExpression.escapedPattern(for: words))([,\\n].*)?"
        return place.staticTexts.matching(NSPredicate(format: "label MATCHES %@", pattern)).firstMatch
    }

    func attachScreenshot(named name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    /// End-to-end simulator test verifying Antigravity-Web-aligned `+ Add Context` across
    /// Cloud (hides Files/Folder/Drive), Local Desktop Files (live `SearchWorkspaceFiles`), Folder,
    /// Mentions (`@` + Google Drive row), Actions (`/`), Browser (`/browser`), Drive (`Set up` ->
    /// Global Customizations), and real `SendUserCascadeMessage` wire payload.
    @MainActor
    func testLiveAddContextWebParityEndToEnd() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let heroGreeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 12))
        RunLoop.current.run(until: Date().addingTimeInterval(0.6))

        // 0. Switch Home to Cloud to verify Cloud Add Context shows
        //    Photos, Device Files, Mentions, Actions, Browser and HIDES Files/Folder/Drive.
        switchHomeHostScope(
            in: app,
            toMenuItemTitle: "Cloud",
            expectedProjectScopeValue: "cloud"
        )
        let addContextButton = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(addContextButton.waitForExistence(timeout: 5))
        XCTAssertTrue(openAddContextMenu(addContextButton, in: app), "Tapping + must open the Add Context menu")
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.pickPhotos].exists)
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.attachDeviceFile].exists)
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.mentions].exists)
        // #685 restored the Actions row in the iOS `+` menu (Android parity); it seeds `/` in the composer.
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.actions].exists, "iOS Add Context menu must show the Actions row")
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.browser].exists)
        XCTAssertFalse(app.buttons[PocketIonAccessibilityID.AddContext.files].exists, "Cloud Add Context must hide Desktop Files")
        XCTAssertFalse(app.buttons[PocketIonAccessibilityID.AddContext.folder].exists, "Cloud Add Context must hide Desktop Folder")
        XCTAssertFalse(app.buttons[PocketIonAccessibilityID.AddContext.drive].exists, "Cloud Add Context must hide Desktop Drive")
        let closeAddContext = app.buttons[PocketIonAccessibilityID.AddContext.close].firstMatch
        XCTAssertTrue(closeAddContext.waitForExistence(timeout: 4))
        closeAddContext.tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)[PocketIonAccessibilityID.AddContext.liveMenu].firstMatch, timeout: 4))

        // Switch Home back to All computers and select local Desktop project `sample_app_ai`
        switchHomeHostScope(in: app, toMenuItemTitle: "All computers")
        let projectSelector = app.descendants(matching: .any)["home-project-selector"].firstMatch
        XCTAssertTrue(projectSelector.waitForExistence(timeout: 5))
        selectHomeProject("sample_app_ai", selector: projectSelector, in: app)

        // 1. Open '+' Add Context live menu on Desktop and verify all Remote Control Web-parity items
        //    (Drive stays hidden while the Google Drive plugin is unconfigured on the host; PR #337)
        XCTAssertTrue(openAddContextMenu(addContextButton, in: app), "Tapping + must open the Add Context menu")
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.pickPhotos].exists)
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.attachDeviceFile].exists)
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.files].exists)
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.folder].exists)
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.mentions].exists)
        // #685 restored the Actions row in the iOS `+` menu (Android parity); it seeds `/` in the composer.
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.actions].exists, "iOS Add Context menu must show the Actions row")
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.browser].exists)
        XCTAssertFalse(
            app.buttons[PocketIonAccessibilityID.AddContext.drive].exists,
            "Desktop Add Context must hide unconfigured Google Drive row when plugin is not enabled"
        )

        // 2. Drill into Files -> live SearchWorkspaceFiles -> select manager.go -> Add to message
        app.buttons[PocketIonAccessibilityID.AddContext.files].tap()
        XCTAssertTrue(app.descendants(matching: .any)["add-context-workspace-picker"].waitForExistence(timeout: 5))
        let fileRow = app.buttons["ctx-row-file:internal/tag/manager.go"].firstMatch
        XCTAssertTrue(fileRow.waitForExistence(timeout: 6), "Live SearchWorkspaceFiles file row must appear in Files picker")
        fileRow.tap()
        app.buttons["btn-add-to-message"].tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)["add-context-workspace-picker"].firstMatch, timeout: 4))
        XCTAssertGreaterThanOrEqual(server.searchWorkspaceFilesCount(), 1)

        // 3. Drill into Folder -> select internal/tag/ -> Add to message
        XCTAssertTrue(openAddContextMenu(addContextButton, in: app))
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.folder].waitForExistence(timeout: 5))
        app.buttons[PocketIonAccessibilityID.AddContext.folder].tap()
        let folderRow = app.buttons["ctx-row-file:internal/tag/"].firstMatch
        XCTAssertTrue(folderRow.waitForExistence(timeout: 6), "Live SearchWorkspaceFiles directory row must appear in Folder picker")
        folderRow.tap()
        app.buttons["btn-add-to-message"].tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)["add-context-workspace-picker"].firstMatch, timeout: 4))

        // 4. Tap Mentions -> the list opens in the same sheet, without a Google Drive row -> pick a conversation and add it
        XCTAssertTrue(openAddContextMenu(addContextButton, in: app))
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.mentions].waitForExistence(timeout: 5))
        app.buttons[PocketIonAccessibilityID.AddContext.mentions].tap()
        let mentions = app.descendants(matching: .any)["add-context-mentions"].firstMatch
        XCTAssertTrue(mentions.waitForExistence(timeout: 6), "Mentions must open inside Add Context")
        XCTAssertFalse(
            app.buttons["mention-row-google-drive"].exists,
            "Mentions must hide an unconfigured Google Drive when the plugin is not enabled"
        )
        let addMentions = app.buttons["btn-add-to-message"].firstMatch
        XCTAssertTrue(addMentions.waitForExistence(timeout: 4))
        XCTAssertFalse(addMentions.isEnabled, "Nothing is picked yet")
        let convRow = app.buttons["mention-row-conv:cid-arch-research"].firstMatch
        XCTAssertTrue(convRow.waitForExistence(timeout: 5), "Mentions must list real conversation candidates")
        convRow.tap()
        XCTAssertEqual(addMentions.label, "Add 1 to message")
        addMentions.tap()
        XCTAssertTrue(waitForNonExistence(mentions, timeout: 4))

        // 4a. Tap Actions -> the commands open in the same sheet; Back leads to Add Context
        XCTAssertTrue(openAddContextMenu(addContextButton, in: app))
        app.buttons[PocketIonAccessibilityID.AddContext.actions].tap()
        XCTAssertTrue(app.descendants(matching: .any)["slash-menu-card"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["slash-item-plan"].firstMatch.waitForExistence(timeout: 4))
        app.buttons["btn-add-context-back"].firstMatch.tap()
        XCTAssertTrue(closeAddContext.waitForExistence(timeout: 4))
        closeAddContext.tap()
        XCTAssertTrue(waitForNonExistence(closeAddContext, timeout: 4))

        // 4b. Type `/` in the (still empty) composer -> floating composer-slash-popup -> select /plan.
        let liveComposerInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(liveComposerInput.waitForExistence(timeout: 5))
        focusComposerInput(liveComposerInput, in: app)
        liveComposerInput.typeText("/")
        let slashPopup = app.descendants(matching: .any)["composer-slash-popup"].firstMatch
        XCTAssertTrue(slashPopup.waitForExistence(timeout: 6), "Typing '/' must open live floating / slash command popup")
        let planItem = app.buttons["composer-slash-item-plan"].firstMatch
        XCTAssertTrue(planItem.waitForExistence(timeout: 4))
        planItem.tap()
        XCTAssertTrue(waitForNonExistence(slashPopup, timeout: 4))
        XCTAssertTrue(app.staticTexts["/plan, command"].waitForExistence(timeout: 4), "A picked command is a chip")

        // 5. Tap Browser -> a second chip beside /plan
        XCTAssertTrue(openAddContextMenu(addContextButton, in: app))
        XCTAssertTrue(app.buttons[PocketIonAccessibilityID.AddContext.browser].waitForExistence(timeout: 5))
        app.buttons[PocketIonAccessibilityID.AddContext.browser].tap()
        XCTAssertTrue(app.staticTexts["/browser, command"].waitForExistence(timeout: 5), "Tapping Browser must attach the chip /browser")

        // 6. Send message -> assert real SendUserCascadeMessage RPC received /browser + /plan + file + folder + conversation mention
        let sendButton = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(sendButton.waitForExistence(timeout: 5))
        sendButton.tap()

        let sentVerified = waitUntilCondition(timeout: 8.0) {
            server.sentMessageBodiesSnapshot().contains { body in
                body.contains("/browser")
                    && body.contains("/plan")
                    && body.contains("internal/tag/manager.go")
                    && body.contains("internal/tag/")
                    && body.contains("cid-arch-research")
                    && (body.contains("\"conversation\"")
                        || body.contains("conversation_mention")
                        || body.contains("conversationMention"))
            }
        }
        XCTAssertTrue(
            sentVerified,
            "Sending with Add Context chips must dispatch /browser + /plan + file + folder + conversation mention, got: \(server.sentMessageBodiesSnapshot())"
        )

        // 7. Inside Chat: Add Context live menu opens cleanly and keeps Drive hidden while unconfigured (PR #337)
        let chatAddContext = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(chatAddContext.waitForExistence(timeout: 6))
        chatAddContext.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)[PocketIonAccessibilityID.AddContext.liveMenu].waitForExistence(timeout: 5),
            "Tapping '+' in Chat must open Add Context live menu"
        )
        XCTAssertFalse(
            app.buttons[PocketIonAccessibilityID.AddContext.drive].exists,
            "Chat Add Context must keep Drive hidden while Google Drive plugin is unconfigured"
        )
        let closeChatAddContext = app.buttons[PocketIonAccessibilityID.AddContext.close].firstMatch
        XCTAssertTrue(closeChatAddContext.waitForExistence(timeout: 4))
        closeChatAddContext.tap()
        XCTAssertTrue(waitForNonExistence(app.descendants(matching: .any)[PocketIonAccessibilityID.AddContext.liveMenu].firstMatch, timeout: 4))
    }

    /// End-to-end iOS UI test for UE v3 Simple inline queued messages:
    /// 1. Messages sent while running render inline at the end of the chat as dimmed bubbles in FIFO order (no queue sheet, no "Clear all", no "Next" counter).
    /// 2. Caption "Send now" dispatches queued messages in order without opening a management sheet.
    @MainActor
    func testQueuedMessagesInlineBubblesAndSendNowOrder() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let heroGreeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        XCTAssertTrue(heroGreeting.waitForExistence(timeout: 12))

        // Open streaming conversation `cid-arch-research`
        let sidebarBtn = app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch
        XCTAssertTrue(sidebarBtn.waitForExistence(timeout: 6))
        sidebarBtn.tap()
        let streamingRow = app.buttons["drawer-conv-cid-arch-research"].firstMatch
        XCTAssertTrue(streamingRow.waitForExistence(timeout: 6))
        streamingRow.tap()

        let chatInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        let sendButton = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(chatInput.waitForExistence(timeout: 6))

        // 1. Enqueue 1st & 2nd messages while running -> both appear inline in order without any queue sheet
        let sentCountBefore = server.sentMessageBodiesSnapshot().count
        focusComposerInput(chatInput, in: app)
        chatInput.typeText("First queued task")
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()

        focusComposerInput(chatInput, in: app)
        chatInput.typeText("Second queued task")
        XCTAssertTrue(sendButton.waitForExistence(timeout: 4) && sendButton.isEnabled)
        sendButton.tap()

        if app.keyboards.firstMatch.exists {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25)).tap()
            RunLoop.current.run(until: Date().addingTimeInterval(0.35))
        }

        let bubbles = app.descendants(matching: .any).matching(
            NSPredicate(format: "identifier BEGINSWITH %@", "queued-inline-bubble-")
        )
        XCTAssertTrue(waitUntilCondition(timeout: 5) { bubbles.count >= 2 }, "Each queued message is a bubble of its own")
        XCTAssertFalse(
            app.descendants(matching: .any)["sheet-list"].firstMatch.exists,
            "Queued messages stand in the chat, no sheet opens for them"
        )
        XCTAssertTrue(
            waitForTextContaining("First queued task", in: app, timeout: 5),
            "First queued message must render inline as a dimmed bubble"
        )
        XCTAssertTrue(
            waitForTextContaining("Second queued task", in: app, timeout: 5),
            "Second queued message must render inline below the first bubble"
        )
        XCTAssertEqual(
            server.sentMessageBodiesSnapshot().count,
            sentCountBefore,
            "Queued messages must wait until turn ends or Send now is tapped"
        )

        // 2. Tap caption "Send now" and confirm queued messages dispatch in FIFO order
        // UE v3 inline queue caption (`queued-inline-caption`) exposes `btn-queued-inline-send-now`.
        let captionSendNow = app.buttons[PocketIonAccessibilityID.Queued.inlineSendNow].firstMatch
        XCTAssertTrue(captionSendNow.waitForExistence(timeout: 5), "Queued caption must expose btn-queued-inline-send-now")
        captionSendNow.tap()

        let dispatchedInOrder = waitUntilCondition(timeout: 8.0) {
            let bodies = server.sentMessageBodiesSnapshot()
            let newBodies = Array(bodies.dropFirst(sentCountBefore))
            guard let firstIdx = newBodies.firstIndex(where: { $0.contains("First queued task") }),
                  let secondIdx = newBodies.firstIndex(where: { $0.contains("Second queued task") }) else {
                return false
            }
            return firstIdx <= secondIdx
        }
        XCTAssertTrue(
            dispatchedInOrder,
            "Send now must dispatch queued messages in FIFO order (sent: \(server.sentMessageBodiesSnapshot()))"
        )
    }

    /// Domain: Composer Model Chip (`PR D`) — Expanding the composer toolbar gives `ComposerModelChipView`
    /// its full ideal width (no 220 pt cap or ~125 pt filler split) without overlapping `+` or the trailing action.
    func testExpandedComposerModelChipShowsFullNameWithoutClipping() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE01_AGENTS_HOME"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        let composerInput = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(composerInput.waitForExistence(timeout: 8), "Home composer input must exist")
        focusComposerInput(composerInput, in: app)

        let modelChip = app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch
        let addContextBtn = app.buttons[PocketIonAccessibilityID.Composer.addContext].firstMatch
        XCTAssertTrue(modelChip.waitForExistence(timeout: 5), "Expanded composer must show model chip")
        XCTAssertTrue(addContextBtn.waitForExistence(timeout: 5), "Expanded composer must show + button")

        let chipFrame = modelChip.frame
        let plusFrame = addContextBtn.frame
        XCTAssertGreaterThan(
            chipFrame.width,
            135,
            "Model chip must claim its ideal width instead of splitting to ~125 pt (got \(chipFrame.width) pt)"
        )
        XCTAssertLessThanOrEqual(
            plusFrame.maxX,
            chipFrame.minX + 2,
            "Model chip must not overlap the leading + button"
        )
        XCTAssertTrue(
            modelChip.label.contains("Gemini 4 Neon"),
            "Model chip accessibility label must preserve full model name (got: \(modelChip.label))"
        )
    }

    /// Domain: Composer (`v2-ds-composer-model`) — A tap on the input box brings the keyboard and a second line. The + and
    /// the one button keep their place in the box: the text goes up a line, the model takes its place, and everything
    /// comes back when the keyboard goes. The page keeps its colour beside the round corners of the keyboard.
    func testInputBoxKeepsPlusAndActionInPlaceWhenItOpensOnHomeAndChat() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(app.buttons["host-switcher-pill"].firstMatch.waitForExistence(timeout: 12), "Home must appear on launch")

        let greeting = app.descendants(matching: .any)[PocketIonAccessibilityID.Home.heroGreeting].firstMatch
        try checkInputBoxOpensInPlace(in: app, page: "Home") { greeting.tap() }

        XCTAssertTrue(openSampleReviewFromHome(in: app), "Expected seeded conversation row on Home")
        try checkInputBoxOpensInPlace(in: app, page: "Conversation") {
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30)).tap()
        }
    }

    private func checkInputBoxOpensInPlace(in app: XCUIApplication, page: String, close: () -> Void) throws {
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        let plus = app.buttons[PocketIonAccessibilityID.Composer.addContext].firstMatch
        let mic = app.buttons[PocketIonAccessibilityID.Composer.mic].firstMatch
        let send = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        let model = app.buttons[PocketIonAccessibilityID.Composer.model].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 8), "\(page): the input box must exist")
        XCTAssertTrue(mic.waitForExistence(timeout: 4), "\(page): an empty input box must offer the microphone")

        let closedPlus = plus.frame
        let closedMic = mic.frame
        XCTAssertFalse(model.exists, "\(page): one line has no room for the model")
        XCTAssertEqual(input.frame.midY, closedPlus.midY, accuracy: 3, "\(page): closed, the text is beside the +")
        XCTAssertGreaterThanOrEqual(input.frame.minX, closedPlus.maxX - 2, "\(page): the text must not run under the +")
        XCTAssertLessThanOrEqual(input.frame.maxX, closedMic.minX + 2, "\(page): the text must not run under the microphone")

        input.tap()
        XCTAssertTrue(model.waitForExistence(timeout: 5), "\(page): the open input box must show the model")
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) { input.frame.maxY <= plus.frame.minY + 2 },
            "\(page): open, the text must be a line above the + (text \(input.frame), + \(plus.frame))"
        )
        XCTAssertEqual(plus.frame.midX, closedPlus.midX, accuracy: 1, "\(page): the + must not move sideways")
        XCTAssertEqual(mic.frame.midX, closedMic.midX, accuracy: 1, "\(page): the microphone must not move sideways")
        XCTAssertEqual(plus.frame.midY, mic.frame.midY, accuracy: 1, "\(page): the + and the microphone share one row")
        XCTAssertGreaterThanOrEqual(model.frame.minX, plus.frame.maxX - 1, "\(page): the model must not cover the +")
        XCTAssertLessThanOrEqual(model.frame.maxX, mic.frame.minX + 1, "\(page): the model must not cover the microphone")
        let keyboard = app.keyboards.firstMatch
        if keyboard.exists {
            XCTAssertLessThan(plus.frame.maxY, keyboard.frame.minY, "\(page): the input box must be above the keyboard")
        }

        input.typeText("Retry budget")
        XCTAssertTrue(send.waitForExistence(timeout: 5), "\(page): a draft must offer Send")
        XCTAssertEqual(send.frame.midX, closedMic.midX, accuracy: 1, "\(page): Send must be where the microphone was")
        input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: "Retry budget".count))
        XCTAssertTrue(
            mic.waitForExistence(timeout: 5),
            "\(page): without a draft the microphone must come back (left in the box: \(String(describing: input.value)))"
        )

        if keyboard.exists {
            // At the edge of the screen: the page beside the box, then down past the top corners of the keyboard.
            for x in [1, app.frame.width - 3] {
                let beside = CGRect(x: x, y: plus.frame.minY - 60, width: 2, height: 60 + plus.frame.height)
                let below = CGRect(x: x, y: plus.frame.maxY, width: 2, height: 60)
                let pageGrey = try XCTUnwrap(greysOnScreen(in: beside, of: app).max())
                let greys = try greysOnScreen(in: below, of: app)
                let lighter = greys.filter { Int($0) > Int(pageGrey) + 4 }.count
                XCTAssertLessThan(
                    Double(lighter) / Double(greys.count),
                    0.1,
                    "\(page): the page must keep its colour (\(pageGrey)) by the keyboard at x \(x), found \(greys.max() ?? 0)"
                )
            }
        }

        close()
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) {
                !model.exists && abs(input.frame.midY - plus.frame.midY) <= 3 && abs(plus.frame.midY - closedPlus.midY) <= 2
            },
            "\(page): the closed input box must come back to one line (text \(input.frame), + \(plus.frame), before \(closedPlus))"
        )
    }

    /// Domain: Turn Diff Review (`UE12`) — Diff lines are read-only; tapping a line must not reveal an inline
    /// comment composer or "Send to agent" action, and the footer tap-line hint is removed.
    func testTurnDiffReviewDisablesInlineLineCommentAndSendToAgent() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE12_TURN_DIFF_REVIEW"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        let summaryPill = app.buttons["diff-summary-pill"].firstMatch
        let firstHeader = app.descendants(matching: .any)["diff-file-header-0"].firstMatch
        let line29 = app.descendants(matching: .any)["diff-line-29"].firstMatch
        XCTAssertTrue(summaryPill.waitForExistence(timeout: 8), "Go to file pill must exist on TurnDiffReview")
        XCTAssertTrue(firstHeader.waitForExistence(timeout: 5), "First diff file header must exist")
        XCTAssertTrue(line29.waitForExistence(timeout: 5), "Line 29 must be visible in the expanded first file")

        XCTAssertEqual(app.textFields.count, 0, "Diff review must not render an inline comment input")
        XCTAssertEqual(app.textViews.count, 0, "Diff review must not render an inline comment editor")
        XCTAssertFalse(app.buttons["Send to agent"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["Tap any line to comment and send to agent"].firstMatch.exists)

        line29.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.3))

        XCTAssertEqual(
            app.textFields.count + app.textViews.count,
            0,
            "Tapping a diff line must not open an inline comment composer"
        )
        XCTAssertFalse(
            app.buttons["Send to agent"].firstMatch.exists,
            "Diff review must not expose a Send to agent button"
        )

        summaryPill.tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["diff-file-switcher"].firstMatch.waitForExistence(timeout: 5),
            "Go to file sheet must still open from the top-bar pill"
        )
    }

    /// Domain: Turn Diff Review (`UE12`) — the file picked under Go to file stops under the bar, not behind it.
    func testGoToFileStopsUnderTheBar() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE12_TURN_DIFF_REVIEW"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        let goToFile = app.buttons["diff-summary-pill"].firstMatch
        XCTAssertTrue(goToFile.waitForExistence(timeout: 10), "Changes in several files must offer Go to file")
        let firstHead = app.descendants(matching: .any)["diff-file-header-0"].firstMatch
        XCTAssertTrue(waitUntilResting(firstHead, for: 1), "The list must come to rest")
        XCTAssertGreaterThanOrEqual(
            firstHead.frame.minY,
            goToFile.frame.maxY + 16,
            "The page must open at the top of the list, not with its first rows under the bar"
        )

        // The files below have to be open, or the list is too short to bring the second one up to the bar.
        for index in [3, 2] {
            let head = app.descendants(matching: .any)["diff-file-header-\(index)"].firstMatch
            XCTAssertTrue(head.exists, "The list must show file \(index)")
            head.tap()
        }
        goToFile.tap()
        let row = app.descendants(matching: .any)["diff-file-row-1"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "Go to file must list the second file")
        row.tap()
        XCTAssertTrue(
            waitForNonExistence(app.descendants(matching: .any)["diff-file-switcher"].firstMatch, timeout: 5),
            "Picking a file must close the list"
        )

        let head = app.descendants(matching: .any)["diff-file-header-1"].firstMatch
        XCTAssertTrue(waitUntilResting(head, for: 1), "The picked file must come to rest")
        XCTAssertEqual(
            head.frame.minY,
            goToFile.frame.maxY + 16,
            accuracy: 2,
            "The head of the picked file must stop right under the bar, fully visible"
        )
    }

    // MARK: - The one top bar (`UE18_TOP_BAR`)

    private static let topBarEdge: CGFloat = 16
    private static let topBarGap: CGFloat = 12
    private static let topBarButton: CGFloat = 44
    private static let topBarUnderButtons: CGFloat = 16

    /// Domain: Top bar (`UE18`) — every kind of bar, light and dark, at the usual and at very large text.
    func testTopBarLooksRightAtNormalAndLargeText() throws {
        for appearance in ["light", "dark"] {
            for (category, percent) in [
                ("UICTContentSizeCategoryL", 100),
                ("UICTContentSizeCategoryAccessibilityL", 200),
            ] {
                let app = XCUIApplication()
                app.launchArguments = [
                    "--ui-showcase", "UE18_TOP_BAR",
                    "--ui-appearance", appearance,
                    "-UIPreferredContentSizeCategoryName", category,
                ]
                app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
                app.launch()

                let first = app.descendants(matching: .any)["top-bar-sample-1"].firstMatch
                XCTAssertTrue(first.waitForExistence(timeout: 10), "The scene must show its bars")
                attachScreenshot(named: "UE18_TOP_BAR_\(appearance.uppercased())_\(percent)")

                for number in 1...8 {
                    checkTopBarSample(number, isLargeText: percent == 200, in: app)
                }
                if percent == 100 {
                    checkTopBarTitleGetsSmallerBeforeItIsCut(in: app)
                } else {
                    // The bars of the conversation are below the first screen.
                    let last = app.descendants(matching: .any)["top-bar-sample-8"].firstMatch
                    for _ in 0..<6 where last.frame.maxY > app.frame.maxY { app.swipeUp() }
                    XCTAssertTrue(waitUntilResting(last, for: 0.6), "The scene must come to rest")
                    XCTAssertLessThanOrEqual(last.frame.maxY, app.frame.maxY, "The scene must show its last bar")
                    attachScreenshot(named: "UE18_TOP_BAR_\(appearance.uppercased())_\(percent)_END")
                }
                app.terminate()
            }
        }
    }

    /// Bar 1 has room for its title. That of bar 2 is too long even at the smallest size.
    private func checkTopBarTitleGetsSmallerBeforeItIsCut(in app: XCUIApplication) {
        let heights = [1, 2].map { number in
            app.descendants(matching: .any)["top-bar-sample-\(number)"].firstMatch
                .staticTexts["page-bar-title"].firstMatch.frame.height
        }
        XCTAssertGreaterThan(heights[0], 0)
        XCTAssertEqual(heights[1] / heights[0], 0.8, accuracy: 0.03, "A long title is 80% of a short one: \(heights)")
    }

    private func checkTopBarSample(_ number: Int, isLargeText: Bool, in app: XCUIApplication) {
        let sample = app.descendants(matching: .any)["top-bar-sample-\(number)"].firstMatch
        let name = "Bar \(number), \(isLargeText ? "large" : "usual") text"
        XCTAssertTrue(sample.exists, "\(name) must be there")
        let buttons = sample.buttons.allElementsBoundByIndex.map(\.frame).sorted { $0.minX < $1.minX }
        guard let left = buttons.first, let right = buttons.last else {
            return XCTFail("\(name) must have a button")
        }
        for button in buttons {
            XCTAssertEqual(button.width, Self.topBarButton, accuracy: 1, "\(name): width of a button")
            XCTAssertEqual(button.height, Self.topBarButton, accuracy: 1, "\(name): height of a button")
        }
        XCTAssertEqual(left.minX, Self.topBarEdge, accuracy: 1, "\(name): the first button's edge")
        if buttons.count > 1 {
            XCTAssertEqual(right.maxX, app.frame.maxX - Self.topBarEdge, accuracy: 1, "\(name): the last button's edge")
        }

        let titles = sample.staticTexts.matching(identifier: "page-bar-title")
        // Bar 5 has no title, bar 6 the computer's capsule in its place.
        guard number != 5, number != 6 else {
            return XCTAssertEqual(titles.count, 0, "\(name) has no title")
        }
        XCTAssertEqual(titles.count, 1, "\(name) must have its title once")
        let title = titles.firstMatch.frame
        if isLargeText {
            XCTAssertGreaterThanOrEqual(title.minY, left.maxY, "\(name): the title goes under the buttons")
            XCTAssertEqual(title.minX, Self.topBarEdge, accuracy: 1, "\(name): the title's edge")
            XCTAssertLessThanOrEqual(title.maxX, app.frame.maxX - Self.topBarEdge + 1, "\(name): the title stays on the page")
        } else {
            XCTAssertEqual(title.minX, left.maxX + Self.topBarGap, accuracy: 1, "\(name): the title starts beside the button")
            if buttons.count > 1 {
                XCTAssertLessThanOrEqual(title.maxX, buttons[1].minX, "\(name): the title ends before the buttons")
            }
        }
    }

    /// Domain: Top bar (`UE18`) — going from page to page, the button at the left never moves, and what a page shows
    /// first is always as far under it.
    func testEveryPageHasTheSameTopBar() throws {
        let app = XCUIApplication()
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        var places: [(page: String, frame: CGRect)] = []

        func open(_ scene: String, as kind: String = "--ui-verify", with more: [String] = []) {
            app.terminate()
            app.launchArguments = [kind, scene, "--ui-appearance", "light"] + more
            app.launch()
        }
        func checkStart(of first: XCUIElement, under button: CGRect, on page: String) {
            XCTAssertTrue(first.waitForExistence(timeout: 10), "\(page) must show what comes first")
            XCTAssertTrue(waitUntilResting(first, for: 0.6), "\(page) must come to rest")
            XCTAssertEqual(first.frame.minY - button.maxY, Self.topBarUnderButtons, accuracy: 1, "\(page): its first thing")
        }
        func place(of identifier: String, on page: String) -> CGRect {
            let button = app.buttons[identifier].firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 10), "\(page) must have \(identifier)")
            XCTAssertTrue(waitUntilResting(button, for: 0.6), "\(page) must come to rest")
            return button.frame
        }
        func note(_ page: String, _ identifier: String) {
            places.append((page, place(of: identifier, on: page)))
        }

        open("settings")
        note("Settings", "btn-settings-back")
        let appearanceRow = app.buttons["row-settings-appearance"].firstMatch
        scrollUntilHittable(appearanceRow, in: app)
        appearanceRow.tap()
        note("Appearance", "btn-settings-subpage-back")
        app.buttons["btn-settings-subpage-back"].tap()

        let aboutRow = app.buttons["row-settings-about"].firstMatch
        XCTAssertTrue(aboutRow.waitForExistence(timeout: 5))
        scrollUntilHittable(aboutRow, in: app)
        aboutRow.tap()
        note("About", "btn-about-back")
        for (page, row, back) in [
            ("Features & What's New", "row-about-features", "btn-features-back"),
            ("Acknowledgements", "row-about-acknowledgements", "btn-licenses-back"),
        ] {
            let element = app.buttons[row].firstMatch
            XCTAssertTrue(element.waitForExistence(timeout: 5), "About must have \(row)")
            scrollUntilHittable(element, in: app)
            element.tap()
            note(page, back)
            app.buttons[back].tap()
        }

        for (page, scene, back) in [
            ("Home", "agents-home", "btn-sidebar"),
            ("Automations", "automations", "btn-sidebar"),
            ("One automation", "automation-detail", "btn-back-automations"),
            ("Plugins", "rules-and-skills", "btn-back"),
            ("Plan", "plan-review", "btn-back-from-plan"),
            ("Changes", "turn-diff-review", "btn-back-from-diff"),
            ("Conversation", "chat-and-composer", "btn-back-sessions"),
        ] {
            open(scene)
            note(page, back)
            if page == "Home" {
                // The lists make the greeting small. Its text is as high as the mark beside it.
                let greeting = app.staticTexts[PocketIonAccessibilityID.Home.heroSubtitle].firstMatch
                checkStart(of: greeting, under: try XCTUnwrap(places.last).frame, on: page)
            }
        }

        // The frame of tables, diagrams and long texts, which cover the app.
        open("popups", as: "--ui-showcase", with: ["--ui-popup", "long-text"])
        note("Long text", "btn-long-text-close")

        // A document has the same frame in a sheet: its button is as far from the sheet's edge as in every other sheet.
        open("ue20-form", as: "--ui-showcase")
        let form = place(of: "btn-sheet-cancel", on: "Form")
        open("UE18B_ARTIFACT_PAGE", as: "--ui-showcase")
        let document = place(of: "btn-artifact-viewer-close", on: "Artifact")
        XCTAssertEqual(document.minX, form.minX, accuracy: 1, "Artifact: left edge")
        XCTAssertEqual(document.minY, form.minY, accuracy: 1, "Artifact: top edge")
        XCTAssertEqual(document.height, Self.topBarButton, accuracy: 1, "Artifact: height")
        checkStart(of: app.webViews.firstMatch, under: document, on: "Artifact")

        let first = try XCTUnwrap(places.first).frame
        XCTAssertEqual(first.width, Self.topBarButton, accuracy: 1)
        XCTAssertEqual(first.height, Self.topBarButton, accuracy: 1)
        XCTAssertEqual(first.minX, Self.topBarEdge, accuracy: 1)
        for (page, frame) in places {
            XCTAssertEqual(frame.minX, first.minX, accuracy: 1, "\(page): left edge")
            XCTAssertEqual(frame.minY, first.minY, accuracy: 1, "\(page): top edge")
            XCTAssertEqual(frame.width, first.width, accuracy: 1, "\(page): width")
            XCTAssertEqual(frame.height, first.height, accuracy: 1, "\(page): height")
        }
    }

    /// Domain: Steps v4 Rail (`UE07E`..`UE07H`) — Verifies the hairline rail across running (collapsed by default),
    /// folded done, expanded inline command detail, and waiting (standalone amber ask + expandable skipped row + single docked approval) states.
    func testStepsV4RailRunningDoneOpenAndWaiting() throws {
        // 1. Running rail: starts collapsed with live single-line header; tapping expands newest 3 steps + earlier steps
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "steps-rail-running", "--ui-appearance", "dark"]
        app.launchEnvironment["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT"] = "1"
        app.launch()

        let runningHeader = app.descendants(matching: .any)["row-running-step-steps-rail-running-group-2"].firstMatch
        XCTAssertTrue(
            runningHeader.waitForExistence(timeout: 10),
            "Running turn must start collapsed on a single live header row"
        )
        XCTAssertTrue(
            waitForTextContaining("Reading", in: app, timeout: 5),
            "Collapsed running header must display the active progressive -ing step"
        )
        XCTAssertFalse(
            app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] %@", "earlier steps")).firstMatch.exists,
            "Running turn must stay collapsed by default until the user taps the live header"
        )
        runningHeader.tap()
        let runningEarlierRow = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] %@", "earlier steps")).firstMatch
        XCTAssertTrue(
            runningEarlierRow.waitForExistence(timeout: 6),
            "Tapping the running header must open the rail and show earlier steps"
        )
        runningEarlierRow.tap()
        XCTAssertTrue(
            waitForTextContaining("failed", in: app, timeout: 5),
            "Failed command on rail must display coral failed suffix"
        )
        XCTAssertTrue(
            waitForTextContaining("bucket.go", in: app, timeout: 5),
            "Edited file row must display short file name instead of raw workspace path"
        )
        XCTAssertTrue(
            waitForTextContaining("Reading", in: app, timeout: 5),
            "Live tail row must use progressive -ing tense"
        )
        XCTAssertFalse(
            app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] %@", "/Users/dev/")).firstMatch.exists,
            "Steps v4 rail rows must never expose raw filesystem paths"
        )

        // 2. Done folded -> tap Worked for -> opens rail with top-2 counts & inline command detail
        app.terminate()
        app.launchArguments = ["--ui-showcase", "steps-rail-done", "--ui-appearance", "light"]
        app.launch()

        let workedForRow = app.descendants(matching: .any)["row-worked-for-steps-rail-done-group-1"].firstMatch
        XCTAssertTrue(
            workedForRow.waitForExistence(timeout: 10),
            "Finished turn must fold into a single Worked for summary row"
        )
        XCTAssertTrue(
            waitForTextContaining("6 edits, 12 commands", in: app, timeout: 5),
            "Folded summary must surface top-2 work counts"
        )
        XCTAssertTrue(
            waitForTextContaining("All checks on PR #42 passed", in: app, timeout: 5),
            "Final assistant reply must sit outside the fold"
        )
        XCTAssertFalse(
            workedForRow.label.localizedCaseInsensitiveContains("failed"),
            "The work line must not count failed steps (saw: \(workedForRow.label))"
        )
        let finalReply = app.staticTexts
            .matching(NSPredicate(format: "label CONTAINS %@", "All checks on PR #42 passed")).firstMatch
        let replyTopBeforeTap = finalReply.frame.minY
        workedForRow.tap()
        XCTAssertTrue(
            waitForTextContaining("79 earlier steps", in: app, timeout: 6),
            "Tapping Worked for must open the rail and show earlier steps"
        )
        XCTAssertEqual(
            finalReply.frame.minY,
            replyTopBeforeTap,
            accuracy: 1,
            "A short conversation sits above the input box: the steps open upwards and the reply stays where it is"
        )
        XCTAssertTrue(
            waitForTextContaining("Opened PR #42 on GitHub", in: app, timeout: 5),
            "Complete plain-language command summaries must render without double-prefixing Ran"
        )

        // 3. Waiting turn: collapsed by default with standalone amber Waiting for you row + approval card; tap header to inspect skipped row
        app.terminate()
        app.launchArguments = ["--ui-showcase", "steps-rail-waiting", "--ui-appearance", "light"]
        app.launch()

        XCTAssertTrue(
            waitForTextContaining("Waiting for you", in: app, timeout: 10),
            "Waiting turn must show the amber Waiting for you row even while steps are collapsed"
        )
        XCTAssertTrue(
            waitForTextContaining("Run this command?", in: app, timeout: 5),
            "Waiting turn must surface the approval panel"
        )
        let waitingHeader = app.descendants(matching: .any)["row-worked-for-steps-rail-waiting-group-2"].firstMatch
        XCTAssertTrue(
            waitingHeader.waitForExistence(timeout: 6),
            "Waiting turn prior steps must stay collapsed behind its Worked for header"
        )
        waitingHeader.tap()
        XCTAssertTrue(
            waitForTextContaining("Benchmark the old limiter", in: app, timeout: 5),
            "Expanding the waiting rail must reveal the skipped row"
        )
    }

    /// Regression test: top Host Switcher menu must stay horizontally centered and never jump
    /// left/right when host sync/connection state changes while the menu is open.
    func testTopHostSwitcherMenuHorizontalStability() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port, hostName: "Mac")
        let screenMidX = app.frame.midX
        let sidebarButton = app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        let searchButton = app.buttons["btn-global-search"].firstMatch
        XCTAssertTrue(sidebarButton.waitForExistence(timeout: 8))
        XCTAssertTrue(hostPill.waitForExistence(timeout: 8))
        XCTAssertTrue(searchButton.waitForExistence(timeout: 8))

        XCTAssertTrue(
            waitUntilCondition(timeout: 10) { (hostPill.value as? String) == "Online" },
            "Host switcher pill must be Online before opening menu (value=\(String(describing: hostPill.value)))"
        )
        XCTAssertEqual(hostPill.label, "Mac")
        XCTAssertLessThanOrEqual(
            sidebarButton.frame.maxX,
            hostPill.frame.minX + 1.0,
            "Host pill anchor must not overlap left sidebar button"
        )
        XCTAssertLessThanOrEqual(
            hostPill.frame.maxX,
            searchButton.frame.minX + 1.0,
            "Host pill anchor must not overlap right search button"
        )

        hostPill.tap()

        let allHostsOption = app.buttons["All computers"].firstMatch
        XCTAssertTrue(allHostsOption.waitForExistence(timeout: 5), "Host switcher menu must open")
        let initialFrame = allHostsOption.frame
        XCTAssertLessThanOrEqual(
            abs(initialFrame.midX - screenMidX),
            4.0,
            "Opened host switcher menu must start centered (initial=\(initialFrame), screenMidX=\(screenMidX))"
        )

        // 1. Transition Online -> Offline while the menu remains open: the capsule gets a word and is wider.
        server.setSimulatedOffline(true)
        XCTAssertTrue(
            // The pill says Reconnecting first, while the app checks the host for 30 seconds at most.
            waitUntilCondition(timeout: 60) { (hostPill.value as? String) == "Offline" },
            "Host switcher pill must update to Offline while menu is open"
        )
        XCTAssertEqual(hostPill.label, "Mac", "The name is the name in every state")
        // Wait for UIKit's post-layout menu pass (previously shifted by -ΔW/2 = -29.67pt).
        let reconnectOption = app.buttons["Reconnect Mac"].firstMatch
        XCTAssertTrue(reconnectOption.waitForExistence(timeout: 5), "Menu must switch to Reconnect action when offline")
        let offlineFrame = allHostsOption.frame
        XCTAssertLessThanOrEqual(
            abs(offlineFrame.midX - initialFrame.midX),
            2.0,
            "Host switcher menu must not shift horizontally on Offline update (initial=\(initialFrame), offline=\(offlineFrame))"
        )
        XCTAssertLessThanOrEqual(
            abs(offlineFrame.midX - screenMidX),
            4.0,
            "Host switcher menu must stay centered on Offline update (offline=\(offlineFrame), screenMidX=\(screenMidX))"
        )

        // 2. Transition Offline -> Online while the menu remains open.
        server.setSimulatedOffline(false)
        XCTAssertTrue(
            // Reconnect waits on the offline probe backoff; this test asserts menu anchoring, not recovery latency.
            waitUntilCondition(timeout: 30) { (hostPill.value as? String) == "Online" },
            "Host switcher pill must recover to Online while menu is open (value=\(String(describing: hostPill.value)))"
        )
        let recoveredFrame = allHostsOption.frame
        XCTAssertLessThanOrEqual(
            abs(recoveredFrame.midX - initialFrame.midX),
            2.0,
            "Host switcher menu must not shift horizontally on Online recovery (initial=\(initialFrame), recovered=\(recoveredFrame))"
        )
        XCTAssertLessThanOrEqual(
            abs(recoveredFrame.midX - screenMidX),
            4.0,
            "Host switcher menu must stay centered on Online recovery (recovered=\(recoveredFrame), screenMidX=\(screenMidX))"
        )
    }

    /// While a conversation runs, checks in the background find the computer behind for a moment every few seconds.
    /// For a minute the capsule shows nothing of that.
    func testCapsuleStaysCalmForAMinuteWhileAConversationRuns() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.startStreamingSummaryUpdates()

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(
            waitUntilCondition(timeout: 60) { hostPill.exists && (hostPill.value as? String) == "Online" },
            "The computer must be online before the minute starts"
        )
        let pushesBefore = server.summaryPushCount()
        let readsBefore = server.stepRequestCount()
        var changes: [String] = []
        let end = Date().addingTimeInterval(60)
        while Date() < end {
            let now = "\(hostPill.label), \(hostPill.value as? String ?? "")"
            if changes.last != now { changes.append(now) }
            RunLoop.current.run(until: Date().addingTimeInterval(0.1))
        }
        XCTAssertEqual(changes, ["MacBook-Pro-Live, Online"])
        XCTAssertGreaterThan(server.summaryPushCount(), pushesBefore + 10, "Without news from the computer this proves nothing")
        XCTAssertGreaterThan(server.stepRequestCount(), readsBefore + 5, "Without checks behind the capsule this proves nothing")
    }

    /// After 10 s of failed checks the computer is Delayed; its menu stays free of Retry and pulling recovers it.
    func testDelayedComputerHidesRetryInMenuAndRecoversOnPull() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(
            waitUntilCondition(timeout: 60) { hostPill.exists && (hostPill.value as? String) == "Online" },
            "The computer must be online before its checks start to fail"
        )
        server.setConversationListFailing(true)
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.78)))
        XCTAssertTrue(
            waitUntilCondition(timeout: 60) { (hostPill.value as? String) == "Delayed" },
            "Checks that keep failing must end in Delayed (value=\(String(describing: hostPill.value)))"
        )
        attachScreenshot(named: "Host_Delayed")

        let allComputers = app.buttons["All computers"].firstMatch
        // On a busy Mac the simulator can miss the end of the pull above. The first tap then only ends the pull.
        hostPill.tap()
        if !allComputers.waitForExistence(timeout: 5) { hostPill.tap() }
        XCTAssertTrue(allComputers.waitForExistence(timeout: 5), "The host switcher menu must open")
        let menuRetry = app.buttons.matching(
            NSPredicate(format: "label == %@ AND identifier != %@", "Retry", "pocketion-action-toast-button")
        ).firstMatch
        XCTAssertFalse(menuRetry.exists, "The menu of a delayed computer must not show Retry")
        attachScreenshot(named: "Host_Delayed_Menu")
        allComputers.tap()
        XCTAssertTrue(waitForNonExistence(allComputers, timeout: 4), "The menu must close")

        server.setConversationListFailing(false)
        let requestsBeforePull = server.trajectoriesRefreshRequestCount()
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
            .press(forDuration: 0.05, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.78)))
        XCTAssertTrue(
            waitUntilCondition(timeout: 10) { server.trajectoriesRefreshRequestCount() > requestsBeforePull },
            "Pulling down must ask the computer again"
        )
        XCTAssertTrue(
            waitUntilCondition(timeout: 30) { (hostPill.value as? String) == "Online" },
            "A check that works must take the word away (value=\(String(describing: hostPill.value)))"
        )
    }

    /// Every state of the capsule at once, with made-up data.
    func testCapsuleKeepsItsHeightAndIsAsWideForSyncingAsForDelayed() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-showcase", "host-status", "--ui-appearance", "light", "-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        app.launch()

        func capsule(_ id: String, says value: String) -> CGRect {
            let capsule = app.descendants(matching: .any)["showcase-host-status-\(id)"].firstMatch
            XCTAssertTrue(capsule.waitForExistence(timeout: 8), id)
            XCTAssertEqual(capsule.value as? String, value, id)
            return capsule.frame
        }
        let online = capsule("online", says: "Online")
        let syncing = capsule("syncing", says: "Syncing")
        let delayed = capsule("delayed", says: "Delayed")
        let connecting = capsule("trying", says: "Connecting")
        let catchingUp = capsule("catching-up", says: "Syncing")
        for frame in [online, catchingUp, syncing, delayed, connecting, capsule("offline", says: "Offline"), capsule("no-network", says: "No Network")] {
            XCTAssertEqual(frame.height, 44, accuracy: 0.5, "As high as the buttons beside it")
        }
        XCTAssertEqual(syncing.width, delayed.width, accuracy: 0.5)
        XCTAssertGreaterThan(syncing.width, online.width)
        XCTAssertEqual(connecting.width, online.width, accuracy: 0.5, "A ring is as wide as a dot")
        XCTAssertEqual(catchingUp.width, online.width, accuracy: 0.5, "A halo takes no room")
        XCTAssertLessThanOrEqual(capsule("long-name", says: "Delayed").width, 254.5, "A long name gets shorter")
        attachScreenshot(named: "Host_Status_Capsules")
    }

    /// Whether that part of the screen shows only one colour.
    private func isBlankOnScreen(_ rect: CGRect, of app: XCUIApplication) throws -> Bool {
        let greys = try greysOnScreen(in: rect, of: app)
        let darkest = try XCTUnwrap(greys.min())
        let lightest = try XCTUnwrap(greys.max())
        return lightest - darkest < 16
    }

    /// How light each pixel of that part of the screen is, 0 to 255.
    func greysOnScreen(in rect: CGRect, of app: XCUIApplication) throws -> [UInt8] {
        let screen = try XCTUnwrap(XCUIScreen.main.screenshot().image.cgImage)
        let scale = CGFloat(screen.width) / app.frame.width
        let part = try XCTUnwrap(
            screen.cropping(to: rect.applying(CGAffineTransform(scaleX: scale, y: scale)).integral)
        )
        var greys = [UInt8](repeating: 0, count: part.width * part.height)
        try greys.withUnsafeMutableBytes { buffer in
            let context = try XCTUnwrap(
                CGContext(
                    data: buffer.baseAddress,
                    width: part.width,
                    height: part.height,
                    bitsPerComponent: 8,
                    bytesPerRow: part.width,
                    space: CGColorSpaceCreateDeviceGray(),
                    bitmapInfo: CGImageAlphaInfo.none.rawValue
                )
            )
            context.draw(part, in: CGRect(x: 0, y: 0, width: part.width, height: part.height))
        }
        return greys
    }

    /// Verifies that the online Home top Host Switcher menu omits "Sync ... Now"
    /// and that native pull-to-refresh on Home triggers a live host sync.
    func testHomeHostMenuHidesSyncNowAndPullToRefreshSyncsHome() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(hostPill.waitForExistence(timeout: 8), "Home host-switcher-pill must appear on launch")

        // 1. Online top host menu omits "Sync ... Now" while keeping host scope choices.
        hostPill.tap()
        let allHostsOption = app.buttons["All computers"].firstMatch
        XCTAssertTrue(allHostsOption.waitForExistence(timeout: 5), "Host switcher menu must expose All computers")
        let syncNowPredicate = NSPredicate(format: "label CONTAINS[c] %@ OR label CONTAINS %@", "Sync ", "立即同步")
        XCTAssertFalse(
            app.buttons.matching(syncNowPredicate).firstMatch.exists,
            "Online Host Switcher menu must not show a Sync Now button"
        )
        allHostsOption.tap()
        RunLoop.current.run(until: Date().addingTimeInterval(0.35))

        // 2. Platform-native pull-to-refresh on Home triggers a live trajectories sync.
        let countBeforePull = server.trajectoriesRefreshRequestCount()
        let pullStart = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
        let pullEnd = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.78))
        pullStart.press(forDuration: 0.05, thenDragTo: pullEnd)
        XCTAssertTrue(
            waitUntilCondition(timeout: 6.0) {
                server.trajectoriesRefreshRequestCount() > countBeforePull
            },
            "Pull-to-refresh on Home must trigger a live GetAllCascadeTrajectories sync"
        )

        // 3. While the computer takes its time, the spinner rests between the bar and the greeting with its badge.
        //    After a gesture XCTest waits until the app it was sent to is still, which here is the end of the
        //    refresh. So this pull is sent to SpringBoard: it lands on the app in front all the same.
        let spinner = app.descendants(matching: .any)["antigravity-pull-refresh-orb"].firstMatch
        XCTAssertTrue(waitUntilCondition(timeout: 20) { !spinner.exists }, "The first refresh must end")
        server.setHandshakePaused(true)
        defer { server.setHandshakePaused(false) }
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.30))
            .press(
                forDuration: 0.05,
                thenDragTo: springboard.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.78))
            )
        XCTAssertTrue(spinner.waitForExistence(timeout: 5), "The spinner must stay while the refresh runs")
        XCTAssertTrue(waitUntilResting(spinner, for: 0.6, timeout: 6), "The spinner must come to rest")
        attachScreenshot(named: "Home_Refresh_Spinner")
        // Looked up on the screen itself: while a refresh runs, SwiftUI reports the frames of its texts without the
        // room the refresh opened above them. The badge and the greeting stand to the left of the spinner.
        let orb = spinner.frame
        let left = CGRect(x: 16, y: 0, width: orb.minX - 40, height: 0)
        let besideSpinner = CGRect(x: left.minX, y: orb.minY - 4, width: left.width, height: orb.height + 8)
        let underSpinner = CGRect(x: left.minX, y: orb.maxY + 12, width: left.width, height: 44)
        XCTAssertTrue(
            try isBlankOnScreen(besideSpinner, of: app),
            "The spinner must not cover the greeting (spinner=\(orb))"
        )
        XCTAssertFalse(
            try isBlankOnScreen(underSpinner, of: app),
            "The greeting must stand under the spinner (spinner=\(orb))"
        )
        XCTAssertGreaterThanOrEqual(
            spinner.frame.minY,
            hostPill.frame.maxY - 1,
            "The spinner must rest below the bar (spinner=\(spinner.frame), bar=\(hostPill.frame))"
        )
        server.setHandshakePaused(false)
        XCTAssertTrue(waitUntilCondition(timeout: 20) { !spinner.exists }, "The spinner must leave with the refresh")
    }

    /// A turn that has run for hundreds of steps: the history status stays at the top and settles into an offer to
    /// load more, and the to-do list is under the steps, not beside them.
    func testLongRunningTurnKeepsStatusAtTheTopAndToDoUnderTheSteps() throws {
        let server = try EmbeddedDesktopMockServer()
        server.seedLongRunningTurn()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let row = app.buttons["home-running-cid-long-turn"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 45), "The running conversation must be on Home")
        XCTAssertTrue(waitUntilResting(row))
        row.tap()
        let title = app.staticTexts["chat-nav-title"].firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 15))
        XCTAssertEqual(title.label, "Long running turn", "The tapped row must open its own conversation")

        // The search for the first message ends by itself. More is loaded by hand.
        let loadEarlier = app.buttons
            .matching(NSPredicate(format: "identifier == %@ AND label CONTAINS %@", "btn-load-earlier-server-history", "Earlier messages"))
            .firstMatch
        XCTAssertTrue(
            loadEarlier.waitForExistence(timeout: 30),
            "Loading must end in an offer to load more (\(server.requestLogSnapshot(last: 12)))"
        )
        XCTAssertTrue(waitUntilResting(loadEarlier, for: 2), "The status must not come and go while the turn runs")
        XCTAssertLessThan(
            loadEarlier.frame.minY,
            title.frame.maxY + 90,
            "The status must be at the top of the conversation (status=\(loadEarlier.frame), title=\(title.frame))"
        )

        let runningLine = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH %@", "row-running-step-")).firstMatch
        XCTAssertTrue(runningLine.waitForExistence(timeout: 10), "The running turn must have its live line")
        let toDoList = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier BEGINSWITH %@", "card-step-plan-")).firstMatch
        XCTAssertFalse(toDoList.exists, "The to-do list must not stand outside the steps")
        attachScreenshot(named: "Long_Turn_Closed")

        runningLine.tap()
        XCTAssertTrue(toDoList.waitForExistence(timeout: 6), "The to-do list must open with the steps")
        XCTAssertTrue(waitForTextContaining("Run the checks", in: app, timeout: 4))
        XCTAssertTrue(waitUntilResting(toDoList, for: 0.6, timeout: 6))
        XCTAssertGreaterThan(
            toDoList.frame.minY,
            runningLine.frame.minY,
            "The to-do list must be under the line (list=\(toDoList.frame), line=\(runningLine.frame))"
        )
        attachScreenshot(named: "Long_Turn_Open")
    }

    /// A computer that is online but whose conversation list does not load stays quiet (no redundant red banner;
    /// pull-to-refresh handles manual retry), keeps loaded conversations readable, and
    /// pulls the list again in the background once it answers.
    func testFailedConversationListStaysQuietAndRecoversInBackground() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        let hostPill = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(
            waitUntilCondition(timeout: 20) { hostPill.exists && (hostPill.value as? String) == "Online" },
            "The computer must be online before its list starts to fail"
        )
        let noticeText = app.staticTexts["Couldn't load conversations"].firstMatch

        // Opening the sidebar refreshes the list, which now fails.
        let requestsBeforeFailure = server.trajectoriesRefreshRequestCount()
        server.setConversationListFailing(true)
        app.buttons[PocketIonAccessibilityID.Home.sidebarButton].firstMatch.tap()
        XCTAssertTrue(app.buttons["drawer-conv-cid-sample-review"].waitForExistence(timeout: 12))
        XCTAssertTrue(
            waitUntilCondition(timeout: 15) { server.trajectoriesRefreshRequestCount() > requestsBeforeFailure },
            "Opening the sidebar must trigger a list refresh"
        )
        XCTAssertFalse(
            noticeText.exists,
            "Home and sidebar must not show a redundant red missing-conversation-list banner"
        )
        XCTAssertTrue(
            app.buttons["drawer-conv-cid-sample-review"].exists,
            "Conversations loaded earlier must stay readable"
        )

        let requestsBeforeRecovery = server.trajectoriesRefreshRequestCount()
        server.setConversationListFailing(false)
        XCTAssertTrue(
            waitUntilCondition(timeout: 45) { server.trajectoriesRefreshRequestCount() > requestsBeforeRecovery },
            "The app must pull the list again by itself once the computer recovers (\(server.requestLogSnapshot(last: 12)))"
        )
        XCTAssertFalse(noticeText.exists)
    }

    /// Every other test starts the app without its launch motion. Here the starts are the ones people have: with a computer
    /// and stored data, and none of the flags of a test. The ring opens Home, nothing stays over it, and every mark an ion
    /// turned into looks as after a start without a launch, also when another page or leaving the app cuts it off.
    func testLaunchOpensIntoHomeAndLeavesNothingOverIt() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedExtraUnreadCompletedSessions(count: 2)

        let first = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(
            first.descendants(matching: .any)["home-unread-count"].firstMatch.waitForExistence(timeout: 12),
            "The first start must store Home's lists"
        )
        let project = first.descendants(matching: .any)["home-project-selector"].firstMatch.label
        // The lists are written a moment after they came.
        RunLoop.current.run(until: Date().addingTimeInterval(1.5))
        first.terminate()

        let plain = startWithStoredData(["ANTIGRAVITY_UITEST_SKIP_TCC_PROMPT": "1"])
        let state = try settledHostState(in: plain)
        let marks = try marksOnHome(in: plain)
        plain.terminate()

        var app = plain
        for (launch, end) in [("page", "cut"), ("background", "cut"), ("whole", "opened")] {
            var seen = ""
            // On a busy Mac the launch can be over before it is cut off.
            for _ in 0..<3 where seen.isEmpty || seen == "too late" {
                app.terminate()
                app = startWithStoredData(["ANTIGRAVITY_UITEST_LAUNCH": launch])
                let witness = app.descendants(matching: .any)["launch-witness"].firstMatch
                XCTAssertTrue(witness.waitForExistence(timeout: 10), "\(launch): the launch must end")
                seen = witness.label
            }
            XCTAssertEqual(seen, end, "\(launch): the ring must open Home")
            let overlay = app.descendants(matching: .any)["launch-overlay"].firstMatch
            XCTAssertTrue(overlay.waitForNonExistence(timeout: 5), "\(launch): the launch picture must leave the tree")
            let unread = app.descendants(matching: .any)["home-unread-count"].firstMatch
            XCTAssertTrue(unread.waitForExistence(timeout: 5), "\(launch): Home must have the lists the phone has stored")
            XCTAssertEqual(try settledHostState(in: app), state, launch)
            for (name, mark) in try marksOnHome(in: app) {
                let plainMark = try XCTUnwrap(marks[name])
                XCTAssertEqual(mark.count, plainMark.count, "\(launch): \(name) must have its place")
                let difference = zip(mark, plainMark).map { abs(Int($0) - Int($1)) }.max() ?? 0
                XCTAssertLessThan(difference, 48, "\(launch): the mark of \(name) must look as without a launch")
            }
            attachScreenshot(named: "Launch_Home_At_Rest_\(launch)")
        }

        XCTAssertEqual(
            app.descendants(matching: .any)["home-project-selector"].firstMatch.label, project,
            "Home must come with its project, not with No Project"
        )
        let sidebar = app.buttons[PocketIonAccessibilityID.Home.sidebarButton]
        XCTAssertTrue(
            waitUntilCondition(timeout: 5) { sidebar.exists && sidebar.isHittable },
            "Nothing may stay over Home after the launch"
        )
        app.buttons["btn-global-search"].tap()
        XCTAssertTrue(
            app.descendants(matching: .any)["global-search-input"].firstMatch.waitForExistence(timeout: 5),
            "Home must take the finger after the launch"
        )
    }

    /// A start with what the last one has stored, and not with the address of a computer.
    private func startWithStoredData(_ environment: [String: String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchEnvironment = environment.merging(
            ["NO_PROXY": "127.0.0.1,localhost,::1", "no_proxy": "127.0.0.1,localhost,::1"],
            uniquingKeysWith: { own, _ in own }
        )
        app.launch()
        return app
    }

    /// What the capsule says about the computer when it no longer tries it: until then its mark turns.
    private func settledHostState(in app: XCUIApplication) throws -> String {
        let capsule = app.buttons["host-switcher-pill"].firstMatch
        XCTAssertTrue(capsule.waitForExistence(timeout: 8), "Home must have the capsule of its computer")
        XCTAssertTrue(
            waitUntilCondition(timeout: 15) { !["Connecting", "Syncing"].contains(capsule.value as? String ?? "") },
            "The computer must have answered"
        )
        return try XCTUnwrap(capsule.value as? String)
    }

    /// The marks the ions of the launch turn into, as they are on the screen.
    private func marksOnHome(in app: XCUIApplication) throws -> [String: [UInt8]] {
        // The dot may still swell once.
        RunLoop.current.run(until: Date().addingTimeInterval(1))
        var marks: [String: [UInt8]] = [:]
        for name in ["host-switcher-pill", "home-unread-cid-extra-unread-1", "home-unread-cid-extra-unread-2"] {
            let element = app.buttons[name].firstMatch
            XCTAssertTrue(element.waitForExistence(timeout: 5), name)
            let frame = element.frame
            let greys = try greysOnScreen(in: CGRect(x: frame.minX, y: frame.minY + 8, width: 32, height: frame.height - 16), of: app)
            let range = Int(greys.max() ?? 0) - Int(greys.min() ?? 0)
            XCTAssertGreaterThan(range, 48, "\(name) must show its mark")
            marks[name] = greys
        }
        return marks
    }

    /// Verifies that Agents Home displays the Unread section (`Unread N` + `Mark all read`),
    /// opens the overflow sheet without duplicating `Mark all read`, collapses the section when
    /// Home's `Mark all read` is tapped with an Undo toast, and restores it when `Undo` is tapped.
    func testHomeUnreadSectionMarkAllReadAndUndo() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }
        server.seedExtraUnreadCompletedSessions(count: 4)

        let app = launchLiveApp(serverPort: server.port)
        let unreadHeader = app.descendants(matching: .any)["home-unread-count"].firstMatch
        let markAllReadButton = app.buttons["btn-mark-all-read-home"].firstMatch
        XCTAssertTrue(
            unreadHeader.waitForExistence(timeout: 12),
            "Agents Home must show Unread section header when unread completed conversations exist"
        )
        XCTAssertTrue(
            unreadHeader.label.hasPrefix("Unread, "),
            "The Unread head must read title and count as one heading (saw: \(unreadHeader.label))"
        )
        XCTAssertTrue(
            markAllReadButton.waitForExistence(timeout: 5),
            "Agents Home Unread section must expose btn-mark-all-read-home"
        )

        let overflowRow = app.descendants(matching: .any)["home-unread-overflow"].firstMatch
        XCTAssertTrue(
            overflowRow.waitForExistence(timeout: 5),
            "Agents Home Unread section must show overflow disclosure when more than 3 unread items exist"
        )
        overflowRow.tap()

        let unreadSheet = app.descendants(matching: .any)["home-unread-sheet"].firstMatch
        XCTAssertTrue(
            unreadSheet.waitForExistence(timeout: 5),
            "Tapping home-unread-overflow must open home-unread-sheet"
        )
        assertHomeListFrame(unreadSheet, in: app)
        XCTAssertTrue(
            unreadSheet.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Unread · ")).firstMatch.exists,
            "The title says how many"
        )
        let sheetTime = unreadSheet.descendants(matching: .any)["row-time-cid-extra-unread-4"].firstMatch
        XCTAssertTrue(sheetTime.waitForExistence(timeout: 5), "A row in the sheet must show its time, as on Home")
        XCTAssertFalse(sheetTime.label.isEmpty)
        attachScreenshot(named: "Unread_Sheet_Times")
        XCTAssertFalse(
            unreadSheet.buttons["Mark all read"].exists,
            "Unread overflow sheet must not duplicate Home's Mark all read action"
        )

        let closeSheetButton = app.buttons["btn-close-unread-sheet"].firstMatch
        XCTAssertTrue(
            closeSheetButton.waitForExistence(timeout: 5),
            "Unread overflow sheet must expose btn-close-unread-sheet"
        )
        closeSheetButton.tap()
        XCTAssertTrue(
            waitForNonExistence(unreadSheet, timeout: 5),
            "Tapping btn-close-unread-sheet must dismiss home-unread-sheet"
        )

        // The toast is there for 3 seconds, and a busy simulator needs most of them for one look at the screen.
        // So Undo comes first, and what Mark all read leaves behind is looked at in a second round.
        markAllReadButton.tap()
        app.buttons["Undo"].firstMatch.tap()
        XCTAssertTrue(
            unreadHeader.waitForExistence(timeout: 5),
            "Tapping Undo on the Mark all read toast must restore the Home Unread section"
        )

        XCTAssertTrue(
            markAllReadButton.waitForExistence(timeout: 5),
            "The restored Home Unread section must offer Mark all read again"
        )
        markAllReadButton.tap()
        XCTAssertTrue(
            waitForNonExistence(unreadHeader, timeout: 5),
            "Tapping Mark all read must immediately collapse the Home Unread section"
        )
    }

    /// Domain: Cascade Chat — Long User Message Card + Dedicated Reading Page + Scroll Preservation.
    func testLongTextMessageCardOpenCopyAndPreserveScroll() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let syntheticLines: [String] = ["Synthetic Rollout Incident Log"] + (2...214).map { idx in
            let mm = String(format: "%02d", idx / 60)
            let ss = String(format: "%02d", idx % 60)
            return "2026-12-22T09:\(mm):\(ss)Z worker-\(idx) processed batch shard-\(idx) status=ok"
        }
        let longMessage = syntheticLines.joined(separator: "\n")

        // Seed surrounding turns so the conversation is scrollable, plus the 214-line user message.
        for turn in 1...4 {
            server.injectPCMessage(
                cascadeId: "cid-sample-review",
                userText: "Synthetic context turn \(turn) before long message",
                assistantReply: "Acknowledged synthetic context turn \(turn) with sufficient height to make the chat scrollable."
            )
        }
        server.injectPCMessage(
            cascadeId: "cid-sample-review",
            userText: longMessage,
            assistantReply: "Reviewed all 214 synthetic incident log lines."
        )

        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app), "Expected seeded conversation row on Home")

        let cardPredicate = NSPredicate(format: "identifier BEGINSWITH %@", "card-long-text-")
        let card = app.buttons.matching(cardPredicate).firstMatch
        XCTAssertTrue(
            card.waitForExistence(timeout: 10),
            "214-line user message must render as a compact long-text card"
        )

        // 1. Card/bubble area must stay compact (< 120pt tall).
        XCTAssertLessThan(
            card.frame.height,
            120.0,
            "Long-text card height must stay under 120pt, got \(card.frame.height)"
        )
        let minYBeforeOpen = card.frame.minY

        // 2. Tapping the card opens the dedicated reading page.
        card.tap()
        let viewer = app.descendants(matching: .any)["sheet-long-text-viewer"].firstMatch
        XCTAssertTrue(
            viewer.waitForExistence(timeout: 6),
            "Tapping a long-text card must open the dedicated reading page"
        )
        XCTAssertTrue(
            app.staticTexts["Text · 214 lines"].waitForExistence(timeout: 4),
            "Dedicated reading page must display 'Text · 214 lines'"
        )

        // 3. Copy the message (step 5 checks what was copied).
        let copyButton = app.buttons["btn-long-text-copy"].firstMatch
        XCTAssertTrue(copyButton.waitForExistence(timeout: 4), "Reading page must expose Copy button")
        copyButton.tap()

        // 4. Closing dismisses the reading page and preserves the exact chat scroll position.
        let closeButton = app.buttons["btn-long-text-close"].firstMatch
        XCTAssertTrue(closeButton.waitForExistence(timeout: 4), "Reading page must expose Close button")
        closeButton.tap()
        XCTAssertTrue(
            waitForNonExistence(viewer, timeout: 6),
            "Tapping Close must dismiss the long-text reading page"
        )
        XCTAssertTrue(card.waitForExistence(timeout: 4), "Long-text card must remain visible after closing")
        XCTAssertEqual(
            card.frame.minY,
            minYBeforeOpen,
            accuracy: 2.0,
            "Closing the long-text reading page must preserve exact chat scroll position"
        )

        // 5. Copy put the exact 214-line message on the pasteboard. iOS does not let the test runner
        //    read another app's pasteboard, so paste it back into the app and compare the full text.
        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        input.tap()
        input.press(forDuration: 1.0)
        let pasteMenu = app.menuItems["Paste"].firstMatch
        XCTAssertTrue(pasteMenu.waitForExistence(timeout: 4), "Copied text must be available to paste")
        pasteMenu.tap()
        let pastedCard = app.buttons
            .matching(NSPredicate(format: "identifier BEGINSWITH %@", "composer-pasted-text-card-"))
            .firstMatch
        XCTAssertTrue(pastedCard.waitForExistence(timeout: 6), "Pasting the copied text must create a card")
        pastedCard.tap()
        let editButton = app.buttons["btn-long-text-edit"].firstMatch
        XCTAssertTrue(editButton.waitForExistence(timeout: 6), "Composer reading page must expose Edit button")
        editButton.tap()
        XCTAssertTrue(
            waitUntilCondition(timeout: 6.0) { input.value as? String == longMessage },
            "Copy on the long-text reading page must copy the exact 214-line text"
        )
    }

    /// Domain: Cascade Chat (`UE07`) offline demo — the inline approval card opens fully visible,
    /// with no scroll-to-bottom arrow over Deny / Allow.
    @MainActor
    func testDemoChatOpensWithApprovalButtonsUncovered() throws {
        let app = XCUIApplication()
        app.launchArguments = ["--ui-verify", "UE07_CHAT_AND_COMPOSER", "--ui-appearance", "dark"]
        app.launch()

        let allow = app.buttons["btn-command-allow-faceid"].firstMatch
        XCTAssertTrue(allow.waitForExistence(timeout: 10), "Demo chat must show the inline Allow button")
        XCTAssertTrue(waitUntilCondition(timeout: 4.0) { allow.isHittable }, "Allow must be uncovered on open")
        XCTAssertFalse(
            app.buttons["btn-scroll-to-bottom"].exists,
            "Demo chat opens at the bottom, so the scroll arrow must not cover Deny / Allow"
        )
    }

    /// Domain: Cascade Chat Composer — Long Paste Becomes Card, Remove, Edit Back to Field, and Send as Card.
    func testLongPasteBecomesComposerCardEditRemoveAndSend() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let syntheticLines: [String] = ["Synthetic Deployment Checklist"] + (2...214).map { idx in
            "Step \(idx): verify shard-\(idx) synthetic checksum ok"
        }
        let longPaste = syntheticLines.joined(separator: "\n")

        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app), "Expected seeded conversation row on Home")

        let input = app.descendants(matching: .any)[PocketIonAccessibilityID.Composer.textInput].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10), "Expected composer text input in chat")

        // 1. Paste 214 lines -> composer pasted-text card appears, field stays empty, Send is enabled.
        UIPasteboard.general.string = longPaste
        input.tap()
        input.press(forDuration: 1.0)
        let pasteMenu = app.menuItems["Paste"].firstMatch
        if pasteMenu.waitForExistence(timeout: 3) {
            pasteMenu.tap()
        } else {
            input.typeText(longPaste)
        }

        let composerCardPredicate = NSPredicate(format: "identifier BEGINSWITH %@", "composer-pasted-text-card-")
        let composerCard = app.buttons.matching(composerCardPredicate).firstMatch
        XCTAssertTrue(
            composerCard.waitForExistence(timeout: 6),
            "Pasting 214 lines must turn into a pasted-text card in the composer strip"
        )
        let sendButton = app.buttons[PocketIonAccessibilityID.Composer.send].firstMatch
        XCTAssertTrue(sendButton.exists && sendButton.isEnabled, "Send must be enabled with only a pasted-text card")

        // 2. Tap × removes the card.
        let removePredicate = NSPredicate(format: "identifier BEGINSWITH %@", "composer-pasted-text-remove-")
        let removeButton = app.buttons.matching(removePredicate).firstMatch
        XCTAssertTrue(removeButton.waitForExistence(timeout: 4), "Expected × button on pasted-text card")
        removeButton.tap()
        XCTAssertTrue(waitForNonExistence(composerCard, timeout: 4), "Tapping × must remove the pasted-text card")

        // 3. Paste again -> tap card -> tap Edit -> brings text back into field as plain text.
        UIPasteboard.general.string = longPaste
        input.tap()
        input.press(forDuration: 1.0)
        if pasteMenu.waitForExistence(timeout: 3) {
            pasteMenu.tap()
        } else {
            input.typeText(longPaste)
        }
        XCTAssertTrue(composerCard.waitForExistence(timeout: 6), "Second long paste must create a card")
        composerCard.tap()

        let viewer = app.descendants(matching: .any)["sheet-long-text-viewer"].firstMatch
        XCTAssertTrue(viewer.waitForExistence(timeout: 6), "Tapping composer card must open reading page")
        let editButton = app.buttons["btn-long-text-edit"].firstMatch
        XCTAssertTrue(editButton.waitForExistence(timeout: 4), "Composer reading page must expose Edit button")
        editButton.tap()
        XCTAssertTrue(waitForNonExistence(viewer, timeout: 6), "Tapping Edit must dismiss the reading page")
        XCTAssertTrue(waitForNonExistence(composerCard, timeout: 4), "Edit must remove the card from the composer strip")

        // 4. Send -> card appears in the conversation.
        XCTAssertTrue(sendButton.isEnabled, "Send must remain enabled after Edit moves text back to field")
        sendButton.tap()
        let bubbleCardPredicate = NSPredicate(format: "identifier BEGINSWITH %@", "card-long-text-")
        let bubbleCard = app.buttons.matching(bubbleCardPredicate).firstMatch
        XCTAssertTrue(
            bubbleCard.waitForExistence(timeout: 8),
            "Sending a 214-line message must display a long-text card in the conversation"
        )
    }

    /// Domain: Sync to NotebookLM — Conversation overflow menu opens the Connect sheet with PDF fallback.
    func testSyncToNotebookLmMenuAndConnectSheet() throws {
        let server = try EmbeddedDesktopMockServer()
        defer { server.stop() }

        let app = launchLiveApp(serverPort: server.port)
        XCTAssertTrue(openSampleReviewFromHome(in: app), "Expected seeded conversation row on Home")

        let moreButton = app.buttons[PocketIonAccessibilityID.ChatMenu.moreButton].firstMatch
        XCTAssertTrue(moreButton.waitForExistence(timeout: 8), "Expected conversation overflow menu button")
        moreButton.tap()

        let syncMenuItem = app.buttons["NotebookLM"].firstMatch
        XCTAssertTrue(syncMenuItem.waitForExistence(timeout: 5), "Expected NotebookLM in overflow menu")
        syncMenuItem.tap()

        let connectButton = app.buttons["btn-notebooklm-connect"].firstMatch
        XCTAssertTrue(connectButton.waitForExistence(timeout: 8), "Expected Connect Google primary CTA on first-time sheet")
        let sharePdfButton = app.buttons["btn-notebooklm-share-pdf"].firstMatch
        XCTAssertTrue(sharePdfButton.waitForExistence(timeout: 4), "Expected Share as PDF instead fallback action")

        connectButton.tap()
        let errorPrimaryButton = app.buttons["btn-notebooklm-error-primary"].firstMatch
        XCTAssertTrue(
            errorPrimaryButton.waitForExistence(timeout: 5),
            "Expected clean unavailable state with Share as PDF primary action when OAuth Client ID is not built in"
        )
        let errorSecondaryButton = app.buttons["btn-notebooklm-error-secondary"].firstMatch
        XCTAssertTrue(
            errorSecondaryButton.waitForExistence(timeout: 4),
            "Expected Close secondary action on unavailable state"
        )
    }
}
