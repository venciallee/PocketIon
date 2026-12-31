import Foundation

/// JSON step decoders and desktop trajectory summary / timestamp normalization helpers.
extension AntigravityRPCClient {
    // MARK: - JSON Step Decoder (`language_server` + Companion Schema)

    internal static func nonEmptyString(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? nil : raw
    }

    internal static func resolveStepType(_ typeName: String) -> CortexStepType {
        if let exact = CortexStepType.allCases.first(where: { $0.jsonName == typeName }) {
            return exact
        }
        let upper = typeName.uppercased()
        if upper.contains("USER_INPUT") { return .userInput }
        if upper.contains("PLANNER_RESPONSE") { return .plannerResponse }
        if upper.contains("NOTIFY_USER") { return .notifyUser }
        if upper.contains("TASK_BOUNDARY") { return .taskBoundary }
        if upper.contains("SEND_COMMAND_INPUT") { return .sendCommandInput }
        if upper.contains("COMMAND_STATUS") { return .commandStatus }
        if upper.contains("RUN_COMMAND") || upper.contains("SHELL_EXEC") { return .runCommand }
        if upper.contains("VIEW_CONTENT_CHUNK") { return .viewContentChunk }
        if upper.contains("VIEW_FILE") || upper.contains("VIEW_CODE") { return .viewFile }
        if upper.contains("GREP_SEARCH") || upper.contains("FIND_BY_NAME") || upper.contains("SEARCH") { return .search }
        if upper.contains("LIST_DIRECTORY") { return .listDirectory }
        if upper.contains("READ_URL_CONTENT") { return .readUrlContent }
        if upper.contains("BROWSER_SUBAGENT") || upper.contains("BROWSER_") || upper.contains("EXECUTE_URL") {
            return .browserSubagent
        }
        if upper.contains("SUBAGENT") { return .subagentInvocation }
        if upper.contains("WORKFLOW") { return .dynamicWorkflow }
        if upper.contains("SWARM") { return .swarmBoard }
        if upper.contains("MCP") { return .mcpToolCall }
        if upper.contains("ERROR_MESSAGE") { return .errorMessage }
        if upper.contains("CHECKPOINT") { return .checkpoint }
        if upper.contains("EPHEMERAL_MESSAGE")
            || upper.contains("SYSTEM_MESSAGE")
            || upper.contains("SYSTEM_PROMPT")
            || upper.contains("INTERNAL_MESSAGE")
            || upper.contains("UPDATE_FOCUS")
            || upper.contains("UPDATE_STEPS") {
            return .ephemeralMessage
        }
        if upper.contains("CONVERSATION_HISTORY") { return .conversationHistory }
        if upper.contains("CODE_ACKNOWLEDGEMENT") { return .codeAcknowledgement }
        if upper.contains("KNOWLEDGE_ARTIFACTS") { return .knowledgeArtifacts }
        if upper.contains("CODE_ACTION")
            || upper.contains("REPLACE_FILE")
            || upper.contains("MULTI_REPLACE_FILE")
            || upper.contains("WRITE_TO_FILE")
            || upper.contains("FILE_CHANGE")
            || upper.contains("PROPOSE_CODE") {
            return .codeAction
        }
        if CascadeStep.isGenericRawTypeName(upper) { return .generic }
        return .unspecified
    }

    internal static func extractReadableSummary(from value: JSONValue?, maxDepth: Int = 3) -> String? {
        guard let value else { return nil }
        if let s = nonEmptyString(value.stringValue) {
            return s.count > 240 ? String(s.prefix(240)) : s
        }
        guard let obj = value.objectValue else { return nil }
        let preferredKeys = [
            "userErrorMessage", "user_error_message",
            "shortError", "short_error",
            "toolSummary", "tool_summary",
            "displayText", "display_text",
            "displayName", "display_name",
            "CommandLine", "proposedCommandLine", "commandLine", "command", "input",
            "absolutePathUri", "fileUri", "filePath", "targetFileUri", "Path", "path", "target",
            "url", "Url", "domain", "question", "title", "reason", "Description", "description",
            "message", "action", "summary", "Query", "query", "Prompt", "prompt", "Role", "role",
            "focus", "toolName", "serverName",
            "fullError", "full_error"
        ]
        for key in preferredKeys {
            if let s = nonEmptyString(obj[key]?.stringValue) {
                return s.count > 240 ? String(s.prefix(240)) : s
            }
        }
        if maxDepth > 0 {
            for nestedKey in ["args", "arguments", "input", "parameters", "params"] {
                if let nested = obj[nestedKey], nested.objectValue != nil,
                   let found = extractReadableSummary(from: nested, maxDepth: maxDepth - 1) {
                    return found
                }
            }
        }
        let ignoredPrimitiveKeys: Set<String> = [
            "type", "status", "cascadeId", "stepIndex", "id", "callId", "toolCallId", "tool_call_id",
            "WaitMsBeforeAsync", "BypassSandbox", "IsDaemon", "NotificationTimeoutSeconds",
            "StartLine", "EndLine", "ByteOffset", "Overwrite", "Append"
        ]
        for key in obj.keys.sorted() where !ignoredPrimitiveKeys.contains(key) {
            if let s = nonEmptyString(obj[key]?.stringValue) {
                return s.count > 240 ? String(s.prefix(240)) : s
            }
        }
        if maxDepth > 0 {
            let ignoredNestedKeys: Set<String> = ["metadata", "requestedInteraction"]
            for key in obj.keys.sorted() where !ignoredNestedKeys.contains(key) {
                if let nested = obj[key], nested.objectValue != nil,
                   let found = extractReadableSummary(from: nested, maxDepth: maxDepth - 1) {
                    return found
                }
            }
        }
        return nil
    }

    internal static func extractErrorMessagePayload(from value: JSONValue?) -> ErrorMessagePayload {
        guard let value else { return ErrorMessagePayload() }
        if let direct = nonEmptyString(value.stringValue) {
            return ErrorMessagePayload(message: direct)
        }
        guard let errObj = value.objectValue else {
            return ErrorMessagePayload()
        }
        let nestedErr = errObj["error"]?.objectValue
            ?? errObj["errorDetails"]?.objectValue
            ?? errObj["error_details"]?.objectValue
            ?? errObj["details"]?.objectValue
            ?? errObj["cortexError"]?.objectValue
            ?? errObj["cortex_error"]?.objectValue
        let scopes: [[String: JSONValue]] = [nestedErr, errObj].compactMap { $0 }

        func firstString(_ keys: [String]) -> String? {
            for scope in scopes {
                for key in keys {
                    if let s = nonEmptyString(scope[key]?.stringValue) {
                        return s
                    }
                }
            }
            return nil
        }

        func firstErrorCode() -> String? {
            let codeKeys = [
                "httpStatusCode", "http_status_code",
                "errorCode", "error_code",
                "statusCode", "status_code",
                "grpcCode", "grpc_code",
                "code"
            ]
            for scope in scopes {
                for key in codeKeys {
                    guard let val = scope[key] else { continue }
                    let raw: String?
                    if let s = nonEmptyString(val.stringValue) {
                        raw = s
                    } else if let n = val.intValue, n != 0 {
                        raw = String(n)
                    } else {
                        raw = nil
                    }
                    guard let raw else { continue }
                    let upper = raw.uppercased()
                    if raw == "0" || upper == "OK" || upper.hasSuffix("_UNSPECIFIED") { continue }
                    if key.lowercased().contains("http"), raw.allSatisfy(\.isNumber) {
                        return "HTTP \(raw)"
                    }
                    return raw
                }
            }
            return nil
        }

        let userMsg = firstString(["userErrorMessage", "user_error_message"])
        let shortErr = firstString(["shortError", "short_error"])
        let plainMsg = firstString([
            "message", "errorMessage", "error_message",
            "text", "reason", "description", "summary", "error"
        ])
        let fullErr = firstString([
            "fullError", "full_error", "details", "rawError", "raw_error", "stackTrace", "stack_trace"
        ])
        let code = firstErrorCode()

        let primary = userMsg
            ?? shortErr
            ?? plainMsg
            ?? fullErr
            ?? extractReadableSummary(from: value, maxDepth: 3)
            ?? ""

        let detail: String? = {
            if let fullErr, fullErr != primary {
                if let shortErr,
                   shortErr != primary,
                   userMsg != nil,
                   shortErr.contains(" "),
                   !fullErr.localizedCaseInsensitiveContains(shortErr) {
                    return "\(shortErr)\n\n\(fullErr)"
                }
                return fullErr
            }
            if let shortErr, shortErr != primary, userMsg != nil { return shortErr }
            return nil
        }()

        return ErrorMessagePayload(
            message: primary,
            detail: detail,
            errorCode: code
        )
    }

    internal static func decodePersistSuggestionType(_ value: JSONValue?) -> PersistSuggestionType {
        if let raw = value?.intValue, let parsed = PersistSuggestionType(rawValue: raw) {
            return parsed
        }
        if let str = value?.stringValue?.uppercased() {
            if str.contains("BLOCKED") { return .blocked }
            if str.contains("SUGGESTED") { return .suggested }
            if str.contains("UNSPECIFIED") { return .unspecified }
        }
        return .suggested
    }

    internal static func decodeJSONRequestedInteraction(
        _ reqInt: [String: JSONValue],
        fallbackCommandLine: String?,
        fallbackCwd: String?
    ) -> RequestedInteraction? {
        if let rcInt = (reqInt["runCommand"] ?? reqInt["run_command"])?.objectValue {
            let cmd = nonEmptyString(rcInt["proposedCommandLine"]?.stringValue)
                ?? nonEmptyString(rcInt["commandLine"]?.stringValue)
                ?? nonEmptyString(rcInt["command"]?.stringValue)
                ?? fallbackCommandLine
                ?? ""
            let cwd = nonEmptyString(rcInt["cwd"]?.stringValue)
                ?? fallbackCwd
                ?? "~"
            return RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: cmd,
                    cwd: cwd,
                    isDaemon: rcInt["isDaemon"]?.boolValue ?? false
                ),
                rawMemberKey: "runCommand"
            )
        }
        if let permInt = reqInt["permission"]?.objectValue {
            let resourceObj = permInt["resource"]?.objectValue
            let action = nonEmptyString(resourceObj?["action"]?.stringValue)
                ?? nonEmptyString(permInt["action"]?.stringValue)
                ?? nonEmptyString(permInt["toolName"]?.stringValue)
                ?? nonEmptyString(permInt["permissionType"]?.stringValue)
                ?? "tool"
            let pattern = nonEmptyString(permInt["suggestedPersistPattern"]?.stringValue)
                ?? nonEmptyString(permInt["suggested_persist_pattern"]?.stringValue)
                ?? nonEmptyString(permInt["persistPattern"]?.stringValue)
            let targetKeys = ["target", "resource", "path", "absolutePathUri", "command"]
            var resolvedTarget: String? = nonEmptyString(resourceObj?["target"]?.stringValue)
            if resolvedTarget == nil {
                for key in targetKeys {
                    if let candidate = nonEmptyString(permInt[key]?.stringValue) {
                        resolvedTarget = candidate
                        break
                    }
                }
            }
            let target = resolvedTarget ?? pattern ?? "*"
            let reason = nonEmptyString(permInt["reason"]?.stringValue)
                ?? nonEmptyString(permInt["description"]?.stringValue)
                ?? nonEmptyString(permInt["message"]?.stringValue)
            let actionDesc = nonEmptyString(permInt["actionDescription"]?.stringValue)
                ?? nonEmptyString(permInt["action_description"]?.stringValue)
            let shellName = nonEmptyString(permInt["shellName"]?.stringValue)
                ?? nonEmptyString(permInt["shell_name"]?.stringValue)
            let plugin = nonEmptyString(permInt["pluginName"]?.stringValue)
                ?? nonEmptyString(permInt["serverName"]?.stringValue)
            let persistType = decodePersistSuggestionType(
                permInt["persistSuggestionType"] ?? permInt["persist_suggestion_type"]
            )
            return RequestedInteraction(
                kind: .permission,
                permission: PermissionInteractionSpec(
                    action: action,
                    target: target,
                    suggestedPersistPattern: pattern,
                    persistSuggestionType: persistType,
                    reason: reason,
                    pluginName: plugin,
                    toolIconName: nonEmptyString(permInt["toolIconName"]?.stringValue),
                    actionDescription: actionDesc,
                    shellName: shellName
                ),
                pluginName: plugin,
                rawMemberKey: "permission",
                rawSummary: actionDesc ?? reason ?? "\(action)(\(target))"
            )
        }
        if let fpInt = (reqInt["filePermission"] ?? reqInt["file_permission"])?.objectValue {
            let uri = nonEmptyString(fpInt["absolutePathUri"]?.stringValue)
                ?? nonEmptyString(fpInt["absolute_path_uri"]?.stringValue)
                ?? nonEmptyString(fpInt["fileUri"]?.stringValue)
                ?? nonEmptyString(fpInt["absolutePath"]?.stringValue)
                ?? nonEmptyString(fpInt["path"]?.stringValue)
                ?? ""
            let rawBlockReason = fpInt["blockReason"] ?? fpInt["block_reason"]
            let blockReason: String? = {
                if let str = nonEmptyString(rawBlockReason?.stringValue) {
                    let upper = str.uppercased()
                    if upper.contains("OUTSIDE_WORKSPACE") { return "Outside workspace" }
                    if upper.contains("GITIGNORED") { return "Gitignored path" }
                    if upper.contains("UNSPECIFIED") { return nil }
                    return str
                }
                if let num = rawBlockReason?.intValue {
                    switch num {
                    case 1: return "Outside workspace"
                    case 2: return "Gitignored path"
                    default: return nil
                    }
                }
                return nonEmptyString(fpInt["reason"]?.stringValue)
            }()
            return RequestedInteraction(
                kind: .filePermission,
                filePermission: FilePermissionInteractionSpec(
                    absolutePathUri: uri,
                    isDirectory: fpInt["isDirectory"]?.boolValue ?? fpInt["is_directory"]?.boolValue ?? false,
                    blockReason: blockReason
                ),
                rawMemberKey: "filePermission",
                rawSummary: uri.isEmpty ? nil : uri
            )
        }
        if let qaInt = (reqInt["askQuestion"] ?? reqInt["ask_question"] ?? reqInt["elicitation"])?.objectValue {
            let isElicitation = (reqInt["askQuestion"] == nil && reqInt["ask_question"] == nil && reqInt["elicitation"] != nil)
            let primaryQ = qaInt["questions"]?.arrayValue?.first?.objectValue ?? qaInt
            let rawOptions = primaryQ["options"]?.arrayValue ?? []
            var options: [String] = []
            var optIdByLabel: [String: String] = [:]
            for item in rawOptions {
                if let s = nonEmptyString(item.stringValue) {
                    options.append(s)
                } else if let o = item.objectValue {
                    let optId = nonEmptyString(o["id"]?.stringValue) ?? nonEmptyString(o["value"]?.stringValue)
                    let optText = nonEmptyString(o["label"]?.stringValue)
                        ?? nonEmptyString(o["text"]?.stringValue)
                        ?? nonEmptyString(o["title"]?.stringValue)
                    guard let label = optText ?? optId else { continue }
                    options.append(label)
                    if let optId {
                        optIdByLabel[label] = optId
                    }
                }
            }
            let questionText = nonEmptyString(primaryQ["question"]?.stringValue)
                ?? nonEmptyString(qaInt["question"]?.stringValue)
                ?? nonEmptyString(qaInt["prompt"]?.stringValue)
                ?? nonEmptyString(qaInt["message"]?.stringValue)
                ?? "Input required"
            return RequestedInteraction(
                kind: isElicitation ? .elicitation : .askQuestion,
                askQuestion: AskQuestionInteractionSpec(
                    question: questionText,
                    options: options,
                    isMultiSelect: primaryQ["isMultiSelect"]?.boolValue ?? qaInt["isMultiSelect"]?.boolValue ?? false,
                    optionIdByLabel: optIdByLabel,
                    questionCount: qaInt["questions"]?.arrayValue?.count ?? 1
                ),
                rawMemberKey: isElicitation ? "elicitation" : "askQuestion",
                rawSummary: questionText
            )
        }
        if let mcpInt = reqInt["mcp"]?.objectValue {
            let server = nonEmptyString(mcpInt["serverName"]?.stringValue)
                ?? nonEmptyString(mcpInt["mcpServerName"]?.stringValue)
                ?? "mcp-server"
            let tool = nonEmptyString(mcpInt["toolName"]?.stringValue)
                ?? nonEmptyString(mcpInt["mcpToolName"]?.stringValue)
                ?? "invoke_tool"
            let plugin = nonEmptyString(mcpInt["pluginName"]?.stringValue)
            return RequestedInteraction(
                kind: .mcp,
                mcpServerName: server,
                mcpToolName: tool,
                pluginName: plugin,
                rawMemberKey: "mcp",
                rawSummary: "\(server): \(tool)"
            )
        }
        if let sciInt = (reqInt["sendCommandInput"] ?? reqInt["send_command_input"])?.objectValue {
            let summary = nonEmptyString(sciInt["input"]?.stringValue)
                ?? nonEmptyString(sciInt["commandLine"]?.stringValue)
                ?? nonEmptyString(sciInt["commandId"]?.stringValue)
            return RequestedInteraction(
                kind: .sendCommandInput,
                rawMemberKey: "sendCommandInput",
                rawSummary: summary
            )
        }
        if let dlInt = (reqInt["downloadUrl"] ?? reqInt["download_url"])?.objectValue {
            let url = nonEmptyString(dlInt["url"]?.stringValue) ?? ""
            let origin = nonEmptyString(dlInt["origin"]?.stringValue) ?? (URL(string: url)?.host ?? "external")
            let fileName = nonEmptyString(dlInt["fileName"]?.stringValue) ?? (URL(string: url)?.lastPathComponent ?? "download")
            return RequestedInteraction(
                kind: .downloadUrl,
                downloadUrl: DownloadUrlInteractionSpec(
                    url: url,
                    origin: origin,
                    fileName: fileName,
                    mimeType: nonEmptyString(dlInt["mimeType"]?.stringValue) ?? "application/octet-stream",
                    destinationFolder: nonEmptyString(dlInt["destinationFolder"]?.stringValue) ?? "~/Downloads"
                ),
                rawMemberKey: "downloadUrl"
            )
        }
        if let upInt = (reqInt["browserUpload"] ?? reqInt["browser_upload"])?.objectValue {
            let origin = nonEmptyString(upInt["origin"]?.stringValue) ?? "external site"
            let files = upInt["fileNames"]?.arrayValue?.compactMap(\.stringValue) ?? []
            return RequestedInteraction(
                kind: .browserUpload,
                browserUpload: BrowserUploadInteractionSpec(origin: origin, fileNames: files),
                rawMemberKey: "browserUpload"
            )
        }
        if let wfInt = (reqInt["workflowScript"] ?? reqInt["workflow_script"])?.objectValue {
            return RequestedInteraction(
                kind: .workflowScript,
                workflowScript: WorkflowScriptInteractionSpec(
                    title: nonEmptyString(wfInt["title"]?.stringValue) ?? "Dynamic Workflow",
                    pythonScript: nonEmptyString(wfInt["pythonScript"]?.stringValue) ?? "",
                    phaseNames: wfInt["phaseNames"]?.arrayValue?.compactMap(\.stringValue) ?? []
                ),
                rawMemberKey: "workflowScript"
            )
        }
        let browserMembers: [(String, RequestedInteraction.MemberKind)] = [
            ("executeUrl", .executeUrl),
            ("openBrowserUrl", .openBrowserUrl),
            ("browserAction", .browserAction),
            ("executeBrowserJavascript", .executeBrowserJavascript),
            ("captureBrowserScreenshot", .captureBrowserScreenshot),
            ("clickBrowserPixel", .clickBrowserPixel),
            ("openBrowserSetup", .openBrowserSetup),
            ("confirmBrowserSetup", .confirmBrowserSetup)
        ]
        for (key, kind) in browserMembers {
            if let bObj = reqInt[key]?.objectValue {
                let url = nonEmptyString(bObj["url"]?.stringValue) ?? ""
                let domain = nonEmptyString(bObj["domain"]?.stringValue)
                    ?? URL(string: url)?.host
                    ?? (url.isEmpty ? nil : url)
                return RequestedInteraction(
                    kind: kind,
                    executeUrl: url.isEmpty ? nil : ExecuteUrlInteractionSpec(
                        url: url,
                        domain: domain ?? "external site",
                        isRedirect: bObj["isRedirect"]?.boolValue ?? false
                    ),
                    rawMemberKey: key,
                    rawSummary: extractReadableSummary(from: .object(bObj))
                )
            }
        }
        if let readUrlObj = reqInt["readUrlContent"]?.objectValue {
            return RequestedInteraction(
                kind: .readUrlContent,
                rawMemberKey: "readUrlContent",
                rawSummary: nonEmptyString(readUrlObj["url"]?.stringValue)
                    ?? extractReadableSummary(from: .object(readUrlObj))
            )
        }
        if let deployVal = reqInt["deploy"] {
            return RequestedInteraction(
                kind: .deploy,
                rawMemberKey: "deploy",
                rawSummary: extractReadableSummary(from: deployVal)
            )
        }
        if let extVal = reqInt["runExtensionCode"] {
            return RequestedInteraction(
                kind: .runExtensionCode,
                rawMemberKey: "runExtensionCode",
                rawSummary: extractReadableSummary(from: extVal)
            )
        }
        if let appVal = reqInt["approvalInteraction"] {
            return RequestedInteraction(
                kind: .approvalInteraction,
                rawMemberKey: "approvalInteraction",
                rawSummary: extractReadableSummary(from: appVal)
            )
        }
        // Preserve any unrecognized future server interaction oneof key verbatim
        let ignoredMetaKeys: Set<String> = ["trajectoryId", "stepIndex", "id", "metadata"]
        if let unknownKey = reqInt.keys.sorted().first(where: { !ignoredMetaKeys.contains($0) }) {
            let memberVal = reqInt[unknownKey]
            return RequestedInteraction(
                kind: .approvalInteraction,
                rawMemberKey: unknownKey,
                rawSummary: extractReadableSummary(from: memberVal)
            )
        }
        return nil
    }

    internal static func parseDurationSeconds(_ value: JSONValue?) -> Double? {
        guard let value else { return nil }
        if let d = value.doubleValue { return d }
        if let obj = value.objectValue {
            let secs = obj["seconds"]?.doubleValue ?? Double(obj["seconds"]?.stringValue ?? "") ?? 0
            let nanos = obj["nanos"]?.doubleValue ?? Double(obj["nanos"]?.stringValue ?? "") ?? 0
            let total = secs + (nanos / 1_000_000_000.0)
            return total > 0 ? total : nil
        }
        if let str = value.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) {
            let numeric = str.hasSuffix("s") ? String(str.dropLast()) : str
            return Double(numeric)
        }
        return nil
    }

    public static func decodeJSONStep(
        _ value: JSONValue,
        cascadeId: String,
        fallbackIndex: Int
    ) -> CascadeStep? {
        guard let obj = value.objectValue else { return nil }
        let stepIndex = obj["stepIndex"]?.intValue ?? fallbackIndex
        let rawTypeInputString = nonEmptyString(obj["type"]?.stringValue)
        let rawTypeInputInt = obj["type"]?.intValue
        var stepType: CortexStepType = {
            if let typeName = rawTypeInputString {
                return resolveStepType(typeName)
            }
            if let typeInt = rawTypeInputInt {
                return ProtobufStepCodec.decodeStepType(typeInt)
            }
            return .unspecified
        }()
        var stepStatus: CortexStepStatus = {
            if let statusName = obj["status"]?.stringValue, !statusName.isEmpty {
                return CortexStepStatus.from(jsonName: statusName)
            }
            if let statusInt = obj["status"]?.intValue {
                return ProtobufStepCodec.decodeStepStatus(statusInt)
            }
            return .done
        }()

        // Decode userInput (string or nested object `{"userResponse": ...}` / `{"items": [{"text": ...}]}`)
        var userText: String? = nonEmptyString(obj["userInput"]?.stringValue)
            ?? nonEmptyString(obj["user_input"]?.stringValue)
        var mentions: [String] = (obj["attachedMentions"]?.arrayValue ?? obj["attached_mentions"]?.arrayValue)?
            .compactMap(\.stringValue) ?? []
        var attachedMedia: [StepMediaAttachment] = []
        func appendDecodedMediaObject(_ mediaObj: [String: JSONValue], idx: Int, defaultPrefix: String = "media") {
            let inlineData = nonEmptyString(mediaObj["inlineData"]?.stringValue)
                ?? nonEmptyString(mediaObj["inline_data"]?.stringValue)
                ?? nonEmptyString(mediaObj["inlineBase64Data"]?.stringValue)
                ?? nonEmptyString(mediaObj["inline_base64_data"]?.stringValue)
                ?? nonEmptyString(mediaObj["base64Data"]?.stringValue)
                ?? nonEmptyString(mediaObj["base64_data"]?.stringValue)
            let thumbnailData = nonEmptyString(mediaObj["thumbnail"]?.stringValue)
                ?? nonEmptyString(mediaObj["thumbnailBase64Data"]?.stringValue)
                ?? nonEmptyString(mediaObj["thumbnail_base64_data"]?.stringValue)
            let uri = nonEmptyString(mediaObj["uri"]?.stringValue)
                ?? nonEmptyString(mediaObj["sourceUri"]?.stringValue)
                ?? nonEmptyString(mediaObj["source_uri"]?.stringValue)
                ?? nonEmptyString(mediaObj["fileUri"]?.stringValue)
                ?? nonEmptyString(mediaObj["file_uri"]?.stringValue)
                ?? nonEmptyString(mediaObj["url"]?.stringValue)
            let rawLabel = nonEmptyString(mediaObj["displayName"]?.stringValue)
                ?? nonEmptyString(mediaObj["display_name"]?.stringValue)
                ?? nonEmptyString(mediaObj["description"]?.stringValue)
                ?? nonEmptyString(mediaObj["caption"]?.stringValue)
                ?? nonEmptyString(mediaObj["label"]?.stringValue)
                ?? uri.flatMap { raw -> String? in
                    let clean = raw.split(separator: "?", maxSplits: 1).first.map(String.init) ?? raw
                    let last = (clean as NSString).lastPathComponent
                    return last.isEmpty ? nil : last
                }
            let mime = nonEmptyString(mediaObj["mimeType"]?.stringValue)
                ?? nonEmptyString(mediaObj["mime_type"]?.stringValue)
                ?? StepMediaAttachment.inferMimeTypeFromPath(uri)
                ?? StepMediaAttachment.inferMimeTypeFromPath(rawLabel)
                ?? "image/jpeg"
            let label = rawLabel
                ?? ((mime.lowercased().hasPrefix("image/") || defaultPrefix == "image") ? "image-\(idx + 1)" : "media-\(idx + 1)")
            if !label.isEmpty && !mentions.contains(label) {
                mentions.append(label)
            }
            let id = nonEmptyString(mediaObj["id"]?.stringValue) ?? "\(defaultPrefix)-\(stepIndex)-\(idx)-\(label)"
            if !attachedMedia.contains(where: { $0.id == id || ($0.label == label && $0.uri == uri && $0.inlineBase64Data == inlineData) }) {
                attachedMedia.append(
                    StepMediaAttachment(
                        id: id,
                        label: label,
                        mimeType: mime,
                        inlineBase64Data: inlineData,
                        thumbnailBase64Data: thumbnailData,
                        uri: uri
                    )
                )
            }
        }
        if let topMediaArr = obj["attachedMedia"]?.arrayValue ?? obj["attached_media"]?.arrayValue {
            for (idx, mediaVal) in topMediaArr.enumerated() {
                guard let mediaObj = mediaVal.objectValue else { continue }
                appendDecodedMediaObject(mediaObj, idx: idx)
            }
        }
        var userInputItems: [UserInputItem] = []
        var recordedMode: CascadeExecutionMode?
        var recordedModelId: String?
        var decodedClientMessageId: String? = nonEmptyString(obj["clientMessageId"]?.stringValue)
            ?? nonEmptyString(obj["client_message_id"]?.stringValue)
        var decodedServerMessageId: String? = nonEmptyString(obj["serverMessageId"]?.stringValue)
            ?? nonEmptyString(obj["server_message_id"]?.stringValue)
            ?? nonEmptyString(obj["messageId"]?.stringValue)
            ?? nonEmptyString(obj["message_id"]?.stringValue)

        if let uiObj = (obj["userInput"] ?? obj["user_input"])?.objectValue {
            if decodedClientMessageId == nil {
                decodedClientMessageId = nonEmptyString(uiObj["clientMessageId"]?.stringValue)
                    ?? nonEmptyString(uiObj["client_message_id"]?.stringValue)
            }
            if decodedServerMessageId == nil {
                decodedServerMessageId = nonEmptyString(uiObj["serverMessageId"]?.stringValue)
                    ?? nonEmptyString(uiObj["server_message_id"]?.stringValue)
                    ?? nonEmptyString(uiObj["messageId"]?.stringValue)
                    ?? nonEmptyString(uiObj["message_id"]?.stringValue)
            }
            let itemsJoined = uiObj["items"]?.arrayValue?
                .compactMap { el -> String? in
                    guard let itemObj = el.objectValue else { return nil }
                    return nonEmptyString(itemObj["text"]?.stringValue)
                        ?? nonEmptyString(itemObj["item"]?.objectValue?["text"]?.stringValue)
                        ?? nonEmptyString(itemObj["chunk"]?.objectValue?["text"]?.stringValue)
                }
                .joined(separator: "\n")
            userText = nonEmptyString(uiObj["userResponse"]?.stringValue)
                ?? nonEmptyString(uiObj["user_response"]?.stringValue)
                ?? nonEmptyString(uiObj["query"]?.stringValue)
                ?? nonEmptyString(uiObj["text"]?.stringValue)
                ?? nonEmptyString(uiObj["prompt"]?.stringValue)
                ?? nonEmptyString(uiObj["message"]?.stringValue)
                ?? nonEmptyString(itemsJoined)
            if let itemArr = uiObj["items"]?.arrayValue {
                for item in itemArr {
                    guard let itemObj = item.objectValue else { continue }
                    if let rawText = itemObj["text"]?.stringValue ?? itemObj["chunk"]?.objectValue?["text"]?.stringValue,
                       !rawText.isEmpty {
                        userInputItems.append(.text(rawText))
                    }
                    if let innerItem = itemObj["item"]?.objectValue,
                       let scopeItem = Self.decodeJSONContextScopeItem(innerItem) {
                        userInputItems.append(scopeItem)
                        let chip = Self.formatJSONScopeMentionChip(scopeItem)
                        if !chip.isEmpty && !mentions.contains(chip) {
                            mentions.append(chip)
                        }
                    }
                }
            }
            if let mediaArr = uiObj["media"]?.arrayValue {
                for (idx, mediaVal) in mediaArr.enumerated() {
                    guard let mediaObj = mediaVal.objectValue else { continue }
                    appendDecodedMediaObject(mediaObj, idx: idx, defaultPrefix: "media")
                }
            }
            if let imagesArr = uiObj["images"]?.arrayValue {
                for (idx, imageVal) in imagesArr.enumerated() {
                    guard let imageObj = imageVal.objectValue else { continue }
                    appendDecodedMediaObject(imageObj, idx: idx, defaultPrefix: "image")
                }
            }
            if let userCfg = (uiObj["userConfig"] ?? uiObj["user_config"] ?? uiObj["lastUserConfig"] ?? uiObj["last_user_config"])?.objectValue,
               let plannerCfg = (userCfg["plannerConfig"] ?? userCfg["planner_config"])?.objectValue {
                if let convObj = plannerCfg["conversational"]?.objectValue {
                    if let agentic = convObj["agenticMode"]?.boolValue ?? convObj["agentic_mode"]?.boolValue {
                        recordedMode = agentic ? .planning : .fast
                    }
                }
                let reqModelObj = (plannerCfg["requestedModel"] ?? plannerCfg["requested_model"])?.objectValue
                recordedModelId = nonEmptyString(reqModelObj?["model"]?.stringValue)
                    ?? nonEmptyString(reqModelObj?["alias"]?.stringValue)
                    ?? nonEmptyString(plannerCfg["planModel"]?.stringValue)
                    ?? nonEmptyString(plannerCfg["plan_model"]?.stringValue)
                if recordedModelId == "MODEL_UNSPECIFIED" {
                    recordedModelId = nil
                }
            }
            if stepType == .unspecified && (userText != nil || !userInputItems.isEmpty || !mentions.isEmpty || !attachedMedia.isEmpty) {
                stepType = .userInput
            }
        }

        // Decode plannerResponse & notifyUser
        var plannerPayload: PlannerResponsePayload?
        if let pr = (obj["plannerResponse"] ?? obj["planner_response"])?.objectValue {
            let text = nonEmptyString(pr["modifiedResponse"]?.stringValue)
                ?? nonEmptyString(pr["modified_response"]?.stringValue)
                ?? nonEmptyString(pr["response"]?.stringValue)
                ?? nonEmptyString(pr["text"]?.stringValue)
                ?? nonEmptyString(pr["content"]?.stringValue)
                ?? nonEmptyString(pr["message"]?.stringValue)
                ?? ""
            let thinking = nonEmptyString(pr["thinking"]?.stringValue)
                ?? nonEmptyString(pr["thought"]?.stringValue)
            let duration = parseDurationSeconds(
                pr["thinkingDurationSeconds"]
                    ?? pr["thinking_duration_seconds"]
                    ?? pr["thinkingDuration"]
                    ?? pr["thinking_duration"]
            )
            if !text.isEmpty || thinking != nil || stepStatus == .inProgress || stepStatus == .pending {
                plannerPayload = PlannerResponsePayload(
                    response: text,
                    thinking: thinking,
                    thinkingDurationSeconds: duration
                )
                if stepType == .unspecified {
                    stepType = .plannerResponse
                }
            }
        } else if let nu = (obj["notifyUser"] ?? obj["notify_user"])?.objectValue {
            let notifyText = nonEmptyString(nu["notificationContent"]?.stringValue)
                ?? nonEmptyString(nu["notification_content"]?.stringValue)
                ?? nonEmptyString(nu["message"]?.stringValue)
                ?? nonEmptyString(nu["reviewContent"]?.stringValue)
                ?? nonEmptyString(nu["review_content"]?.stringValue)
            let paths = (nu["pathsToReview"]?.arrayValue
                ?? nu["paths_to_review"]?.arrayValue
                ?? nu["reviewAbsoluteUris"]?.arrayValue
                ?? nu["review_absolute_uris"]?.arrayValue)?
                .compactMap(\.stringValue) ?? []
            if notifyText != nil || !paths.isEmpty {
                plannerPayload = PlannerResponsePayload(
                    response: notifyText ?? "Ready for your review.",
                    referencedFiles: paths
                )
                stepType = .notifyUser
            }
        }

        // Extract optional toolSummary / tool_summary from step metadata.toolCall.argumentsJson
        let metadataToolSummary: String? = {
            guard let meta = obj["metadata"]?.objectValue else { return nil }
            if let summary = nonEmptyString((meta["toolSummary"] ?? meta["tool_summary"])?.stringValue) { return summary }
            guard let toolCall = (meta["toolCall"] ?? meta["tool_call"])?.objectValue else {
                return nil
            }
            if let argsObj = (toolCall["arguments"] ?? toolCall["args"])?.objectValue {
                if let hit = nonEmptyString(argsObj["toolSummary"]?.stringValue)
                    ?? nonEmptyString(argsObj["tool_summary"]?.stringValue) {
                    return hit
                }
            }
            if let argsJsonStr = nonEmptyString(toolCall["argumentsJson"]?.stringValue)
                ?? nonEmptyString(toolCall["arguments_json"]?.stringValue),
               let data = argsJsonStr.data(using: .utf8),
               let parsed = try? JSONDecoder().decode(JSONValue.self, from: data),
               let argsObj = parsed.objectValue {
                return nonEmptyString(argsObj["toolSummary"]?.stringValue)
                    ?? nonEmptyString(argsObj["tool_summary"]?.stringValue)
            }
            return nil
        }()

        // Decode runCommand / shellExec + sendCommandInput + requestedInteraction
        var runCmdPayload: RunCommandPayload?
        var interaction: RequestedInteraction?
        if let rc = (obj["runCommand"] ?? obj["shellExec"])?.objectValue {
            let cmdLine = nonEmptyString(rc["commandLine"]?.stringValue)
                ?? nonEmptyString(rc["proposedCommandLine"]?.stringValue)
                ?? nonEmptyString(rc["command"]?.stringValue)
                ?? nonEmptyString(rc["CommandLine"]?.stringValue)
                ?? ""
            let cwd = nonEmptyString(rc["cwd"]?.stringValue)
                ?? nonEmptyString(rc["Cwd"]?.stringValue)
                ?? "~"
            let rcSummary = nonEmptyString(rc["toolSummary"]?.stringValue)
                ?? nonEmptyString(rc["tool_summary"]?.stringValue)
                ?? metadataToolSummary
            if !cmdLine.isEmpty {
                runCmdPayload = RunCommandPayload(
                    commandId: rc["commandId"]?.stringValue ?? "cmd-\(stepIndex)",
                    commandLine: cmdLine,
                    proposedCommandLine: nonEmptyString(rc["proposedCommandLine"]?.stringValue) ?? cmdLine,
                    cwd: cwd,
                    exitCode: rc["exitCode"]?.intValue,
                    outputPreview: nonEmptyString(rc["combinedOutput"]?.objectValue?["full"]?.stringValue)
                        ?? nonEmptyString(rc["outputPreview"]?.stringValue)
                        ?? nonEmptyString(rc["output"]?.stringValue),
                    summary: rcSummary
                )
                if stepType == .unspecified {
                    stepType = .runCommand
                }
            }
        } else if let sci = obj["sendCommandInput"]?.objectValue {
            let inputText = nonEmptyString(sci["input"]?.stringValue)
                ?? nonEmptyString(sci["commandLine"]?.stringValue)
                ?? ""
            if !inputText.isEmpty {
                runCmdPayload = RunCommandPayload(
                    commandId: sci["commandId"]?.stringValue ?? "stdin-\(stepIndex)",
                    commandLine: inputText,
                    proposedCommandLine: inputText,
                    cwd: "~"
                )
            }
            if stepType == .unspecified {
                stepType = .sendCommandInput
            }
        }

        if let reqInt = obj["requestedInteraction"]?.objectValue {
            interaction = decodeJSONRequestedInteraction(
                reqInt,
                fallbackCommandLine: runCmdPayload?.proposedCommandLine ?? runCmdPayload?.commandLine,
                fallbackCwd: runCmdPayload?.cwd
            )
            if interaction?.kind == .runCommand, let spec = interaction?.runCommand {
                if runCmdPayload == nil {
                    runCmdPayload = RunCommandPayload(
                        commandId: "cmd-\(stepIndex)",
                        commandLine: spec.proposedCommandLine,
                        proposedCommandLine: spec.proposedCommandLine,
                        cwd: spec.cwd
                    )
                } else if runCmdPayload?.commandLine.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty == true,
                          !spec.proposedCommandLine.isEmpty {
                    runCmdPayload?.commandLine = spec.proposedCommandLine
                    runCmdPayload?.proposedCommandLine = spec.proposedCommandLine
                }
            }
        }

        if interaction == nil && (stepStatus == .waiting || stepStatus == .blocked),
           let rc = runCmdPayload,
           stepType == .runCommand {
            interaction = RequestedInteraction(
                kind: .runCommand,
                runCommand: RunCommandInteractionSpec(
                    proposedCommandLine: rc.proposedCommandLine ?? rc.commandLine,
                    cwd: rc.cwd
                ),
                rawMemberKey: "runCommand"
            )
        }

        var viewFilePayload: ViewFilePayload?
        let vfCandidate = obj["viewFile"]?.objectValue
            ?? obj["viewFileOutline"]?.objectValue
            ?? obj["viewCodeItem"]?.objectValue
        if let vf = vfCandidate,
           let uri = nonEmptyString(vf["fileUri"]?.stringValue)
            ?? nonEmptyString(vf["absolutePathUri"]?.stringValue)
            ?? nonEmptyString(vf["absolutePath"]?.stringValue)
            ?? nonEmptyString(vf["path"]?.stringValue) {
            var capturedViewContent: String? = nil
            if ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri),
               let rawContent = nonEmptyString(vf["content"]?.stringValue),
               rawContent.utf8.count <= 524_288 {
                capturedViewContent = rawContent
            }
            viewFilePayload = ViewFilePayload(
                fileUri: uri,
                startLine: vf["startLine"]?.intValue ?? 1,
                endLine: vf["endLine"]?.intValue ?? 120,
                fileContent: capturedViewContent
            )
            if stepType == .unspecified { stepType = .viewFile }
        } else if let ld = obj["listDirectory"]?.objectValue,
                  let uri = nonEmptyString(ld["directoryPathUri"]?.stringValue)
                    ?? nonEmptyString(ld["directoryPath"]?.stringValue)
                    ?? nonEmptyString(ld["absolutePathUri"]?.stringValue)
                    ?? nonEmptyString(ld["path"]?.stringValue) {
            viewFilePayload = ViewFilePayload(fileUri: uri, startLine: 1, endLine: 1)
            if stepType == .unspecified { stepType = .listDirectory }
        }

        var searchPayload: SearchPayload?
        let webSearchCandidate = obj["searchWeb"]?.objectValue
            ?? obj["search_web"]?.objectValue
            ?? obj["webSearch"]?.objectValue
            ?? obj["web_search"]?.objectValue
        let searchCandidate = obj["grepSearch"]?.objectValue
            ?? obj["findByName"]?.objectValue
            ?? webSearchCandidate
            ?? obj["search"]?.objectValue
        if let sc = searchCandidate {
            let query = nonEmptyString(sc["query"]?.stringValue)
                ?? nonEmptyString(sc["pattern"]?.stringValue)
                ?? "workspace"
            let scope = nonEmptyString(sc["domain"]?.stringValue)
                ?? nonEmptyString(sc["searchPath"]?.stringValue)
                ?? nonEmptyString(sc["searchDirectory"]?.stringValue)
                ?? nonEmptyString(sc["searchPathUri"]?.stringValue)
                ?? (webSearchCandidate != nil ? "web" : ".")
            let count = sc["results"]?.arrayValue?.count ?? sc["matchCount"]?.intValue ?? 0
            searchPayload = SearchPayload(query: query, scopeDirectory: scope, matchCount: count)
            if stepType == .unspecified || stepType == .generic { stepType = .search }
        }

        var codeActionPayload: CodeActionPayload?
        let caCandidate: [String: JSONValue]? = [
            obj["codeAction"],
            obj["replaceFileContent"],
            obj["multiReplaceFileContent"],
            obj["writeToFile"],
            obj["fileChange"]
        ].compactMap { $0?.objectValue }.first
        if let ca = caCandidate {
            let actionSpec = ca["actionSpec"]?.objectValue
            let createFileSpec = actionSpec?["createFile"]?.objectValue
            let directUriKeys = [
                "targetFileUri", "fileUri", "targetFile", "TargetFile",
                "absoluteUri", "absolutePathUri", "absolutePath", "filePath", "path"
            ]
            var uri: String? = nil
            for key in directUriKeys {
                if let candidate = nonEmptyString(ca[key]?.stringValue) {
                    uri = candidate
                    break
                }
            }
            if uri == nil {
                let specObjects: [[String: JSONValue]?] = [
                    createFileSpec,
                    actionSpec?["insertBlock"]?.objectValue,
                    actionSpec?["editFile"]?.objectValue,
                    actionSpec?["replaceFileContent"]?.objectValue
                ]
                for spec in specObjects {
                    if let candidate = nonEmptyString(spec?["path"]?.objectValue?["absoluteUri"]?.stringValue) {
                        uri = candidate
                        break
                    }
                }
            }
            if let uri {
                let lowerUri = uri.lowercased()
                let artifactMetaObj = ca["artifactMetadata"]?.objectValue ?? ca["ArtifactMetadata"]?.objectValue
                let isUserFacingArtifact: Bool? = ca["userFacing"]?.boolValue
                    ?? ca["UserFacing"]?.boolValue
                    ?? artifactMetaObj?["userFacing"]?.boolValue
                    ?? artifactMetaObj?["UserFacing"]?.boolValue
                let isArtifact = (artifactMetaObj != nil)
                    || (ca["isArtifactFile"]?.boolValue == true)
                    || lowerUri.hasSuffix(".url.json")
                    || lowerUri.contains("/.gemini/")
                    || lowerUri.contains("/brain/")
                let maxContentBytes = (isArtifact || ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri)) ? 524_288 : 262_144
                var capturedContent: String? = nil
                let directCandidates: [String?] = [
                    ca["codeContent"]?.stringValue,
                    ca["CodeContent"]?.stringValue,
                    ca["content"]?.stringValue,
                    ca["fileContent"]?.stringValue,
                    createFileSpec?["codeContent"]?.stringValue,
                    createFileSpec?["content"]?.stringValue,
                    createFileSpec?["fileContent"]?.stringValue,
                    createFileSpec?["instruction"]?.stringValue
                ]
                for cand in directCandidates {
                    if let c = nonEmptyString(cand), c.utf8.count <= maxContentBytes {
                        capturedContent = c
                        break
                    }
                }

                let diffPreviewLines = Self.extractCodeActionDiffLines(ca: ca, actionSpec: actionSpec)

                // Fallback: reconstruct newly created artifact content from unified diff lines
                if capturedContent == nil,
                   (isArtifact || ResolvedEmbedResource.isEmbeddableTextArtifactPath(uri)),
                   !diffPreviewLines.isEmpty {
                    let hasRemoved = diffPreviewLines.contains { $0.hasPrefix("-") && !$0.hasPrefix("---") }
                    if !hasRemoved {
                        let addedLines = diffPreviewLines
                            .filter { $0.hasPrefix("+") && !$0.hasPrefix("+++") }
                            .map { String($0.dropFirst()) }
                        if !addedLines.isEmpty {
                            let joined = addedLines.joined(separator: "\n")
                            if joined.utf8.count <= 524_288 {
                                capturedContent = joined
                            }
                        }
                    }
                }

                let explicitAdds = ca["additions"]?.intValue ?? 0
                let explicitDels = ca["deletions"]?.intValue ?? 0
                let computedAdds: Int
                let computedDels: Int
                if explicitAdds > 0 || explicitDels > 0 {
                    computedAdds = explicitAdds
                    computedDels = explicitDels
                } else if !diffPreviewLines.isEmpty {
                    computedAdds = diffPreviewLines.filter { $0.hasPrefix("+") && !$0.hasPrefix("+++") }.count
                    computedDels = diffPreviewLines.filter { $0.hasPrefix("-") && !$0.hasPrefix("---") }.count
                } else if let content = capturedContent, !content.isEmpty, createFileSpec != nil {
                    computedAdds = content.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n").count
                    computedDels = 0
                } else {
                    computedAdds = 0
                    computedDels = 0
                }
                let startLine = ca["startLine"]?.intValue
                    ?? actionSpec?["replaceFileContent"]?.objectValue?["startLine"]?.intValue
                    ?? actionSpec?["editFile"]?.objectValue?["startLine"]?.intValue
                let endLine = ca["endLine"]?.intValue
                    ?? actionSpec?["replaceFileContent"]?.objectValue?["endLine"]?.intValue
                    ?? actionSpec?["editFile"]?.objectValue?["endLine"]?.intValue

                codeActionPayload = CodeActionPayload(
                    targetFileUri: uri,
                    description: nonEmptyString(ca["description"]?.stringValue)
                        ?? nonEmptyString(ca["instruction"]?.stringValue)
                        ?? "Updated file",
                    additions: computedAdds,
                    deletions: computedDels,
                    isArtifactFile: isArtifact,
                    startLine: startLine,
                    endLine: endLine,
                    diffPreviewLines: diffPreviewLines,
                    fileContent: capturedContent,
                    isUserFacingArtifact: isUserFacingArtifact
                )
                if stepType == .unspecified { stepType = .codeAction }
            }
        }

        // Decode generateImage / readUrlContent / browserSubagent into lightweight display payloads
        if plannerPayload == nil {
            if let genImg = obj["generateImage"]?.objectValue {
                let imgPath = nonEmptyString(genImg["imagePath"]?.stringValue)
                    ?? nonEmptyString(genImg["outputPath"]?.stringValue)
                    ?? nonEmptyString(genImg["savedPath"]?.stringValue)
                    ?? nonEmptyString(genImg["artifactUri"]?.stringValue)
                let prompt = nonEmptyString(genImg["prompt"]?.stringValue) ?? "Generated image"
                if let imgPath {
                    let fileURI = imgPath.contains("://") ? imgPath : "file://\(imgPath)"
                    plannerPayload = PlannerResponsePayload(
                        response: "![\(prompt)](\(fileURI))",
                        referencedFiles: [fileURI]
                    )
                    stepType = .generateImage
                }
            } else if let readUrl = obj["readUrlContent"]?.objectValue {
                let targetUrl = nonEmptyString(readUrl["url"]?.stringValue) ?? nonEmptyString(readUrl["uri"]?.stringValue)
                if let targetUrl {
                    plannerPayload = PlannerResponsePayload(response: targetUrl)
                    stepType = .readUrlContent
                }
            } else if let browser = obj["browserSubagent"]?.objectValue {
                let taskSummary = nonEmptyString(browser["taskName"]?.stringValue)
                    ?? nonEmptyString(browser["task"]?.stringValue)
                    ?? "Browser automation task"
                plannerPayload = PlannerResponsePayload(response: taskSummary)
                stepType = .browserSubagent
            } else if let executeUrl = (obj["executeUrl"] ?? obj["browserAction"])?.objectValue {
                let target = nonEmptyString(executeUrl["domain"]?.stringValue)
                    ?? nonEmptyString(executeUrl["url"]?.stringValue)
                    ?? nonEmptyString(executeUrl["target"]?.stringValue)
                let action = nonEmptyString(executeUrl["action"]?.stringValue) ?? "execute_url"
                let parts = [action, target].compactMap { $0 }
                var seen: Set<String> = []
                let summary = parts.filter { seen.insert($0).inserted }.joined(separator: " · ")
                if !summary.isEmpty {
                    plannerPayload = PlannerResponsePayload(response: summary)
                    stepType = .browserSubagent
                }
            }
        }

        var taskBoundaryPayload: TaskBoundaryPayload?
        if let tb = obj["taskBoundary"]?.objectValue {
            taskBoundaryPayload = TaskBoundaryPayload(
                taskName: nonEmptyString(tb["taskName"]?.stringValue) ?? "Task",
                taskStatus: nonEmptyString(tb["taskStatus"]?.stringValue) ?? "",
                taskSummary: nonEmptyString(tb["taskSummary"]?.stringValue) ?? "",
                completedCount: tb["completedCount"]?.intValue ?? 0,
                totalCount: tb["totalCount"]?.intValue ?? 0,
                elapsedLabel: nonEmptyString(tb["elapsedLabel"]?.stringValue) ?? ""
            )
            if stepType == .unspecified { stepType = .taskBoundary }
        }

        var subagentPayload: SubagentPayload?
        if let sub = (obj["subagentInvocation"]
            ?? obj["subagent"]
            ?? obj["invokeSubagent"]
            ?? obj["invoke_subagent"])?.objectValue {
            let subSpec = (sub["subagentSpec"] ?? sub["subagent_spec"])?.objectValue
            let subTypeName = nonEmptyString(sub["typeName"]?.stringValue)
                ?? nonEmptyString(sub["type_name"]?.stringValue)
                ?? nonEmptyString(subSpec?["typeName"]?.stringValue)
                ?? nonEmptyString(subSpec?["type_name"]?.stringValue)
                ?? "self"
            let subRole = nonEmptyString(sub["role"]?.stringValue)
                ?? nonEmptyString(subSpec?["role"]?.stringValue)
                ?? nonEmptyString(sub["typeName"]?.stringValue)
                ?? nonEmptyString(sub["type_name"]?.stringValue)
                ?? "Subagent"
            let subId = nonEmptyString(sub["subagentId"]?.stringValue)
                ?? nonEmptyString(sub["subagent_id"]?.stringValue)
                ?? nonEmptyString(sub["conversationId"]?.stringValue)
                ?? nonEmptyString(sub["conversation_id"]?.stringValue)
                ?? nonEmptyString(sub["trajectoryId"]?.stringValue)
                ?? nonEmptyString(sub["trajectory_id"]?.stringValue)
                ?? nonEmptyString(sub["cascadeId"]?.stringValue)
                ?? nonEmptyString(sub["cascade_id"]?.stringValue)
                ?? "sub-\(stepIndex)"
            let fallbackPromptSummary = (nonEmptyString(sub["prompt"]?.stringValue)
                ?? nonEmptyString(sub["task"]?.stringValue)
                ?? nonEmptyString(sub["description"]?.stringValue)).map { String($0.prefix(240)) }
            let subSummary = nonEmptyString(sub["summary"]?.stringValue) ?? fallbackPromptSummary ?? ""
            subagentPayload = SubagentPayload(
                subagentId: subId,
                role: subRole,
                typeName: subTypeName,
                modelLabel: nonEmptyString(sub["modelLabel"]?.stringValue)
                    ?? nonEmptyString(sub["model_label"]?.stringValue)
                    ?? nonEmptyString(sub["model"]?.stringValue)
                    ?? "Gemini 4 Hydrogen",
                status: stepStatus,
                summary: subSummary,
                waitingApprovalTitle: nonEmptyString(sub["waitingApprovalTitle"]?.stringValue)
                    ?? nonEmptyString(sub["waiting_approval_title"]?.stringValue)
            )
            if stepType == .unspecified { stepType = .subagentInvocation }
        }

        var dynamicWorkflowPayload: DynamicWorkflowPayload?
        if let wf = obj["dynamicWorkflow"]?.objectValue {
            let phaseNames = wf["phaseNames"]?.arrayValue?.compactMap(\.stringValue) ?? []
            let phases = phaseNames.enumerated().map { idx, name in
                WorkflowPhaseItem(id: "phase-\(idx)", name: name, isCompleted: false)
            }
            dynamicWorkflowPayload = DynamicWorkflowPayload(
                workflowId: nonEmptyString(wf["workflowId"]?.stringValue) ?? "wf-\(stepIndex)",
                description: nonEmptyString(wf["description"]?.stringValue) ?? "Dynamic Workflow",
                pythonScript: nonEmptyString(wf["pythonScript"]?.stringValue) ?? "",
                currentPhase: nonEmptyString(wf["currentPhase"]?.stringValue) ?? phaseNames.first ?? "Phase 1",
                completedAgents: wf["completedAgents"]?.intValue ?? 0,
                totalAgents: wf["totalAgents"]?.intValue ?? max(1, phases.count),
                phases: phases,
                requiresScriptApproval: stepStatus == .waiting || stepStatus == .blocked
            )
            if stepType == .unspecified { stepType = .dynamicWorkflow }
        }

        var swarmBoardPayload: SwarmBoardPayload?
        if let sw = obj["swarmBoard"]?.objectValue {
            let memberNames = sw["memberNames"]?.arrayValue?.compactMap(\.stringValue) ?? []
            let members = memberNames.map { SwarmMemberItem(name: $0, role: "Specialist", status: stepStatus) }
            swarmBoardPayload = SwarmBoardPayload(
                swarmId: nonEmptyString(sw["swarmId"]?.stringValue) ?? "swarm-\(stepIndex)",
                title: nonEmptyString(sw["title"]?.stringValue) ?? "Swarm Team",
                status: stepStatus,
                members: members,
                posts: []
            )
            if stepType == .unspecified { stepType = .swarmBoard }
        }

        var mcpToolCallPayload: McpToolCallPayload?
        if let mcp = (obj["mcpToolCall"] ?? obj["mcp"])?.objectValue {
            let rawServer = nonEmptyString(mcp["serverName"]?.stringValue)
            let rawTool = nonEmptyString(mcp["toolName"]?.stringValue)
            let rawPlugin = nonEmptyString(mcp["pluginName"]?.stringValue)
            let rawArgs = nonEmptyString(mcp["argumentsPreview"]?.stringValue)
            let rawResult = nonEmptyString(mcp["resultPreview"]?.stringValue)
            let hasMeaningfulArgs = rawArgs != nil && rawArgs?.trimmingCharacters(in: .whitespacesAndNewlines) != "{}"
            let hasRealMetadata = rawServer != nil || rawTool != nil || rawPlugin != nil || hasMeaningfulArgs || rawResult != nil
            if hasRealMetadata {
                mcpToolCallPayload = McpToolCallPayload(
                    serverName: rawServer ?? "mcp",
                    toolName: rawTool ?? "tool",
                    pluginName: rawPlugin,
                    argumentsPreview: rawArgs ?? "{}",
                    resultPreview: rawResult,
                    isError: stepStatus == .error
                )
                if stepType == .unspecified { stepType = .mcpToolCall }
            }
        }

        var errorMessagePayload: ErrorMessagePayload?
        let errVal = obj["errorMessage"] ?? obj["error_message"]
        if errVal != nil || stepType == .errorMessage {
            errorMessagePayload = extractErrorMessagePayload(from: errVal)
            if stepType == .unspecified && errVal != nil {
                stepType = .errorMessage
            }
        }
        if stepType == .errorMessage {
            if errorMessagePayload == nil {
                errorMessagePayload = ErrorMessagePayload()
            }
            if stepStatus == .done || stepStatus == .unspecified {
                stepStatus = .error
            }
        }

        let genericObj = obj["generic"]?.objectValue
            ?? obj["genericStep"]?.objectValue
            ?? obj["generic_step"]?.objectValue
            ?? obj["genericTool"]?.objectValue
            ?? obj["generic_tool"]?.objectValue
        if genericObj != nil && stepType == .unspecified {
            stepType = .generic
        }
        let topLevelFocusObj = obj["updateFocus"]?.objectValue ?? obj["update_focus"]?.objectValue
        let topLevelStepsObj = obj["updateSteps"]?.objectValue ?? obj["update_steps"]?.objectValue
        let topLevelUiControl = topLevelFocusObj ?? topLevelStepsObj
        var focusUpdateText: String? = topLevelFocusObj.flatMap { nonEmptyString($0["focus"]?.stringValue) }
        var stepPlanPayload: StepPlanPayload? = topLevelStepsObj.flatMap { decodeStepPlanFromJSONValue($0["steps"]) }
        if topLevelUiControl != nil && interaction == nil && stepStatus != .waiting && stepStatus != .blocked {
            stepType = .ephemeralMessage
        }
        let metadataObj = obj["metadata"]?.objectValue
        let metadataToolCallObj = (metadataObj?["toolCall"] ?? metadataObj?["tool_call"])?.objectValue
        let metadataToolName: String? = nonEmptyString(metadataToolCallObj?["name"]?.stringValue).map { raw in
            let stripped = raw.hasPrefix("default_api:")
                ? String(raw.dropFirst("default_api:".count))
                : raw
            return stripped.lowercased()
        }
        let renderInfoObj: [String: JSONValue]? = {
            guard let result = genericObj?["result"]?.objectValue else { return nil }
            return (result["stepRenderInfo"] ?? result["step_render_info"])?.objectValue
        }()
        let renderHidden = renderInfoObj?["hidden"]?.boolValue == true
        let renderMarkdown = nonEmptyString(renderInfoObj?["markdown"]?.stringValue)
        let renderTitle: String? = {
            guard let info = renderInfoObj else { return nil }
            let parts = (info["titleParts"] ?? info["title_parts"])?.arrayValue
            let text = parts?.compactMap { $0.objectValue?["text"]?.stringValue }.joined()
            guard let title = nonEmptyString(info["title"]?.stringValue) ?? nonEmptyString(text) else { return nil }
            let prefix = nonEmptyString((info["titlePrefix"] ?? info["title_prefix"])?.stringValue) ?? ""
            return prefix.isEmpty || title.hasPrefix(prefix) ? title : prefix + " " + title
        }()
        if let genericObj, stepType != .ephemeralMessage {
            let rawToolName = nonEmptyString(genericObj["toolName"]?.stringValue)
                ?? nonEmptyString(genericObj["tool_name"]?.stringValue)
                ?? nonEmptyString(genericObj["name"]?.stringValue)
                ?? nonEmptyString(genericObj["tool"]?.stringValue)
                ?? metadataToolName
            let genericToolName = rawToolName.map { raw -> String in
                let stripped = raw.hasPrefix("default_api:")
                    ? String(raw.dropFirst("default_api:".count))
                    : raw
                return stripped.lowercased()
            }
            let genericArgs = genericObj["args"]?.objectValue
                ?? genericObj["arguments"]?.objectValue
                ?? genericObj["input"]?.objectValue
                ?? genericObj["parameters"]?.objectValue
                ?? genericObj["params"]?.objectValue
            let argSrc = genericArgs ?? genericObj
            let genericCmdLine = nonEmptyString(argSrc["CommandLine"]?.stringValue)
                ?? nonEmptyString(argSrc["commandLine"]?.stringValue)
                ?? nonEmptyString(argSrc["proposedCommandLine"]?.stringValue)
                ?? nonEmptyString(argSrc["command"]?.stringValue)
            let genericPath = nonEmptyString(argSrc["Path"]?.stringValue)
                ?? nonEmptyString(argSrc["path"]?.stringValue)
                ?? nonEmptyString(argSrc["filePath"]?.stringValue)
                ?? nonEmptyString(argSrc["fileUri"]?.stringValue)
            let genericQuery = nonEmptyString(argSrc["query"]?.stringValue)
                ?? nonEmptyString(argSrc["Query"]?.stringValue)
                ?? nonEmptyString(argSrc["pattern"]?.stringValue)

            let parsedFocusArg = nonEmptyString(argSrc["focus"]?.stringValue)
            let hasFocusOnly = parsedFocusArg != nil
                && genericCmdLine == nil && genericPath == nil && genericQuery == nil
            let isUpdateStepsTool = genericToolName == "update_steps" || genericToolName == "updatesteps"
            let isUpdateFocusTool = genericToolName == "update_focus" || genericToolName == "updatefocus"
            let parsedStepsPlan: StepPlanPayload? = (genericCmdLine == nil && genericPath == nil && genericQuery == nil)
                ? (decodeStepPlanFromJSONValue(argSrc["steps"])
                    ?? ((isUpdateStepsTool || renderHidden) ? StepPlanPayload.parseFromMarkdown(renderMarkdown) : nil))
                : nil
            let hasStepsChecklist: Bool = {
                guard let stepsVal = argSrc["steps"],
                      genericCmdLine == nil && genericPath == nil && genericQuery == nil else {
                    return false
                }
                if let arr = stepsVal.arrayValue {
                    return arr.isEmpty || arr.contains(where: { item in
                        guard let itemObj = item.objectValue else { return false }
                        return itemObj["title"] != nil || itemObj["status"] != nil
                    })
                }
                if let s = stepsVal.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) {
                    return s.hasPrefix("[") && (s.contains("\"status\"") || s.contains("\"title\""))
                }
                return false
            }()
            let isHiddenHousekeepingGeneric = renderHidden
                && genericCmdLine == nil && genericPath == nil && genericQuery == nil
                && runCmdPayload == nil && searchPayload == nil && codeActionPayload == nil && viewFilePayload == nil
                && subagentPayload == nil && dynamicWorkflowPayload == nil && swarmBoardPayload == nil && mcpToolCallPayload == nil

            if interaction == nil && stepStatus != .waiting && stepStatus != .blocked
                && stepStatus != .error && errorMessagePayload == nil
                && (isUpdateStepsTool
                    || isUpdateFocusTool
                    || hasFocusOnly
                    || hasStepsChecklist
                    || isHiddenHousekeepingGeneric) {
                stepType = .ephemeralMessage
                let resolvedFocus = parsedFocusArg ?? (isUpdateFocusTool ? renderTitle : nil)
                if focusUpdateText == nil, let resolvedFocus { focusUpdateText = resolvedFocus }
                if stepPlanPayload == nil, let parsedStepsPlan { stepPlanPayload = parsedStepsPlan }
            } else if runCmdPayload == nil,
                      let genericCmdLine,
                      genericToolName == nil || genericToolName == "run_command" || genericToolName == "shell_exec" {
                let cwd = nonEmptyString(argSrc["Cwd"]?.stringValue) ?? nonEmptyString(argSrc["cwd"]?.stringValue) ?? "~"
                let cmdSummary = nonEmptyString(argSrc["toolSummary"]?.stringValue)
                    ?? nonEmptyString(argSrc["tool_summary"]?.stringValue)
                    ?? nonEmptyString(genericObj["toolSummary"]?.stringValue)
                    ?? nonEmptyString(genericObj["tool_summary"]?.stringValue)
                    ?? metadataToolSummary
                runCmdPayload = RunCommandPayload(
                    commandId: genericObj["commandId"]?.stringValue ?? "cmd-\(stepIndex)",
                    commandLine: genericCmdLine,
                    proposedCommandLine: genericCmdLine,
                    cwd: cwd,
                    exitCode: genericObj["exitCode"]?.intValue,
                    summary: cmdSummary
                )
                if stepType == .unspecified || stepType == .generic {
                    stepType = .runCommand
                }
            } else if searchPayload == nil {
                let nestedWebSearch = genericObj["searchWeb"]?.objectValue
                    ?? genericObj["search_web"]?.objectValue
                    ?? genericObj["webSearch"]?.objectValue
                    ?? genericObj["web_search"]?.objectValue
                let nestedSearch = nestedWebSearch
                    ?? genericObj["grepSearch"]?.objectValue
                    ?? genericObj["findByName"]?.objectValue
                let isSearchTool = nestedSearch != nil || (
                    genericToolName == "search_web"
                        || genericToolName == "web_search"
                        || genericToolName == "grep_search"
                        || genericToolName == "find_by_name"
                        || genericToolName == "code_search"
                )
                if isSearchTool {
                    let src = nestedSearch ?? genericArgs ?? genericObj
                    if let query = nonEmptyString(src["query"]?.stringValue)
                        ?? nonEmptyString(src["pattern"]?.stringValue)
                        ?? nonEmptyString(genericObj["query"]?.stringValue)
                        ?? nonEmptyString(genericObj["summary"]?.stringValue) {
                        let isWeb = nestedWebSearch != nil
                            || genericToolName == "search_web"
                            || genericToolName == "web_search"
                        let scope = nonEmptyString(src["domain"]?.stringValue)
                            ?? nonEmptyString(src["searchPath"]?.stringValue)
                            ?? nonEmptyString(src["searchDirectory"]?.stringValue)
                            ?? nonEmptyString(src["searchPathUri"]?.stringValue)
                            ?? (isWeb ? "web" : ".")
                        let count = src["results"]?.arrayValue?.count ?? src["matchCount"]?.intValue ?? 0
                        searchPayload = SearchPayload(query: query, scopeDirectory: scope, matchCount: count)
                        if stepType == .unspecified || stepType == .generic {
                            stepType = .search
                        }
                    }
                }
            }
        }

        if (stepType == .plannerResponse || stepType == .notifyUser)
            && plannerPayload == nil
            && (stepStatus == .inProgress || stepStatus == .pending) {
            plannerPayload = PlannerResponsePayload(response: "")
        }

        let effectiveRenderTitle: String? = (renderHidden || stepType == .ephemeralMessage) ? nil : renderTitle
        let taskMeta = (obj["taskDetails"] ?? obj["task_details"])?.objectValue
        let createdDate = Self.parseProtoTimestamp(metadataObj?["createdAt"] ?? metadataObj?["created_at"] ?? obj["createdAt"]) ?? Date(timeIntervalSince1970: 0)
        let srcInfoObj = (metadataObj?["sourceTrajectoryStepInfo"] ?? metadataObj?["source_trajectory_step_info"])?.objectValue
        let sourceTrajectoryId = nonEmptyString(srcInfoObj?["trajectoryId"]?.stringValue)
            ?? nonEmptyString(srcInfoObj?["trajectory_id"]?.stringValue)
        let sourceStepIndex = srcInfoObj?["stepIndex"]?.intValue
            ?? srcInfoObj?["step_index"]?.intValue
        let sourceCascadeId = nonEmptyString(srcInfoObj?["cascadeId"]?.stringValue)
            ?? nonEmptyString(srcInfoObj?["cascade_id"]?.stringValue)

        // Forward compatibility: if a newer Desktop host emits a step type we don't recognize yet,
        // preserve its raw type name & extract a readable fallback summary from any unknown sub-object.
        // Also extract a concise human-readable summary for unified `CORTEX_STEP_TYPE_GENERIC` tool steps.
        var rawTypeName: String? = nil
        var fallbackSummary: String? = nil
        if stepType == .generic {
            if let genericObj, let summary = extractReadableSummary(from: .object(genericObj)) {
                fallbackSummary = summary
            } else {
                let ignoredStepKeys: Set<String> = [
                    "type", "status", "stepIndex", "metadata", "createdAt",
                    "requestedInteraction", "id", "cascadeId", "trajectoryId"
                ]
                for key in obj.keys.sorted() where !ignoredStepKeys.contains(key) {
                    if let summary = extractReadableSummary(from: obj[key]) {
                        fallbackSummary = summary
                        break
                    }
                }
            }
        } else if stepType == .unspecified {
            let ignoredHousekeeping: Set<String> = [
                "CORTEX_STEP_TYPE_UNSPECIFIED",
                "UNSPECIFIED"
            ]
            if let rawStr = rawTypeInputString,
               !ignoredHousekeeping.contains(rawStr.uppercased()),
               !CascadeStep.isInternalHousekeepingRawTypeName(rawStr) {
                rawTypeName = rawStr
            } else if let rawInt = rawTypeInputInt, rawInt > 0 {
                rawTypeName = "STEP_TYPE_\(rawInt)"
            }
            if plannerPayload == nil {
                let ignoredStepKeys: Set<String> = [
                    "type", "status", "stepIndex", "metadata", "createdAt",
                    "requestedInteraction", "id", "cascadeId", "trajectoryId"
                ]
                for key in obj.keys.sorted() where !ignoredStepKeys.contains(key) {
                    if let summary = extractReadableSummary(from: obj[key]) {
                        fallbackSummary = summary
                        if rawTypeName == nil {
                            rawTypeName = key
                        }
                        break
                    }
                }
            }
        }

        return CascadeStep(
            cascadeId: cascadeId,
            stepIndex: stepIndex,
            type: stepType,
            status: stepStatus,
            createdAt: createdDate,
            userInput: userText,
            userInputItems: userInputItems,
            attachedMentions: mentions,
            attachedMedia: attachedMedia,
            plannerResponse: plannerPayload,
            taskBoundary: taskBoundaryPayload,
            runCommand: runCmdPayload,
            codeAction: codeActionPayload,
            viewFile: viewFilePayload,
            search: searchPayload,
            errorMessage: errorMessagePayload,
            errorIsBenign: obj["error"]?.objectValue?["isBenign"]?.boolValue
                ?? obj["error"]?.objectValue?["is_benign"]?.boolValue ?? false,
            executionId: nonEmptyString((metadataObj?["executionId"] ?? metadataObj?["execution_id"])?.stringValue),
            completedAt: Self.parseProtoTimestamp(metadataObj?["completedAt"] ?? metadataObj?["completed_at"]),
            movedToBackgroundAt: Self.parseProtoTimestamp(taskMeta?["movedToBackgroundAt"] ?? taskMeta?["moved_to_background_at"]),
            toolSummary: nonEmptyString((metadataObj?["toolSummary"] ?? metadataObj?["tool_summary"])?.stringValue) ?? effectiveRenderTitle,
            toolAction: nonEmptyString((metadataObj?["toolAction"] ?? metadataObj?["tool_action"])?.stringValue),
            requestedInteraction: interaction,
            recordedExecutionMode: recordedMode,
            recordedModelId: recordedModelId,
            subagent: subagentPayload,
            dynamicWorkflow: dynamicWorkflowPayload,
            swarmBoard: swarmBoardPayload,
            mcpToolCall: mcpToolCallPayload,
            rawTypeName: rawTypeName,
            fallbackSummary: fallbackSummary,
            sourceTrajectoryId: sourceTrajectoryId,
            sourceStepIndex: sourceStepIndex,
            sourceCascadeId: sourceCascadeId,
            focusUpdate: focusUpdateText,
            stepPlan: stepPlanPayload,
            clientMessageId: decodedClientMessageId,
            serverMessageId: decodedServerMessageId
        )
    }

    private static func decodeStepPlanFromJSONValue(_ value: JSONValue?) -> StepPlanPayload? {
        guard let value else { return nil }
        if let str = value.stringValue {
            return StepPlanPayload.parseFromJSONString(str)
        }
        guard let arr = value.arrayValue else { return nil }
        let items: [StepPlanItem] = arr.compactMap { entry in
            guard let itemObj = entry.objectValue else { return nil }
            guard let title = nonEmptyString(itemObj["title"]?.stringValue)
                ?? nonEmptyString(itemObj["text"]?.stringValue)
                ?? nonEmptyString(itemObj["label"]?.stringValue) else {
                return nil
            }
            let status = StepPlanStatus.fromWireValue(itemObj["status"]?.stringValue)
            return StepPlanItem(title: title, status: status)
        }
        return items.isEmpty ? nil : StepPlanPayload(steps: items)
    }

    // MARK: - Live Desktop Summary & Timestamp Helpers

    private static func isHiddenInternalConversationSummary(
        obj: [String: JSONValue],
        annotations: [String: JSONValue]?,
        trajMeta: [String: JSONValue]?,
        sourceMetadata: [String: JSONValue]?
    ) -> Bool {
        let nestedSourceMetadata = trajMeta?["sourceMetadata"]?.objectValue ?? trajMeta?["source_metadata"]?.objectValue
        let containers: [[String: JSONValue]] = [obj, sourceMetadata, nestedSourceMetadata, annotations, trajMeta].compactMap { $0 }
        let hasParentConversation = containers.contains { container in
            nonEmptyString(container["parentConversationId"]?.stringValue) != nil
                || nonEmptyString(container["parent_conversation_id"]?.stringValue) != nil
                || nonEmptyString(container["parentCascadeId"]?.stringValue) != nil
                || nonEmptyString(container["parent_cascade_id"]?.stringValue) != nil
        }
        if hasParentConversation { return true }

        let hasSubagentSpec = trajMeta?["subagentSpec"]?.objectValue != nil
            || trajMeta?["subagent_spec"]?.objectValue != nil
            || obj["subagentSpec"]?.objectValue != nil
            || obj["subagent_spec"]?.objectValue != nil
        if hasSubagentSpec { return true }

        let isBattleModeFork = containers.contains { container in
            container["isBattleModeFork"]?.boolValue == true
                || container["is_battle_mode_fork"]?.boolValue == true
        }
        if isBattleModeFork { return true }

        let hideFromList = containers.contains { container in
            container["hideFromConversationList"]?.boolValue == true
                || container["hide_from_conversation_list"]?.boolValue == true
        }
        if hideFromList { return true }

        let isSoftDeleted = containers.contains { container in
            container["deleted"]?.boolValue == true
                || container["isDeleted"]?.boolValue == true
                || container["is_deleted"]?.boolValue == true
        }
        if isSoftDeleted { return true }

        let isNonInteractive = containers.contains { container in
            if let intMode = container["interactionMode"]?.intValue ?? container["interaction_mode"]?.intValue {
                return intMode == 2
            }
            if let rawMode = (container["interactionMode"]?.stringValue ?? container["interaction_mode"]?.stringValue)?
                .trimmingCharacters(in: .whitespacesAndNewlines)
                .uppercased() {
                return rawMode == "INTERACTION_MODE_NON_INTERACTIVE" || rawMode == "NON_INTERACTIVE"
            }
            return false
        }
        if isNonInteractive { return true }

        let numericSource = obj["source"]?.intValue ?? trajMeta?["source"]?.intValue
        if numericSource == 16 { return true } // CORTEX_TRAJECTORY_SOURCE_SUBAGENT

        let numericTrajectoryType = obj["trajectoryType"]?.intValue ?? obj["trajectory_type"]?.intValue
        if numericTrajectoryType == 22 || numericTrajectoryType == 23 { return true } // SIDE_QUESTION / COMMIT_MESSAGE_GENERATION

        let sourceTokens: [String] = containers.flatMap { container in
            [
                container["source"]?.stringValue,
                container["conversationSource"]?.stringValue,
                container["conversation_source"]?.stringValue,
                container["trajectoryType"]?.stringValue,
                container["trajectory_type"]?.stringValue,
                container["kind"]?.stringValue,
                container["type"]?.stringValue
            ].compactMap { $0 }
        }
        return sourceTokens.contains { token in
            let upper = token.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
            return upper == "SUBAGENT"
                || upper == "CORTEX_TRAJECTORY_SOURCE_SUBAGENT"
                || upper.contains("SIDE_QUESTION")
                || upper.contains("COMMIT_MESSAGE_GENERATION")
        }
    }

    internal static func isHiddenInternalSummaryValue(_ value: JSONValue) -> Bool {
        guard let obj = value.objectValue else { return false }
        let annotations = obj["annotations"]?.objectValue ?? obj["conversationAnnotations"]?.objectValue
        let trajMeta = obj["trajectoryMetadata"]?.objectValue ?? obj["trajectory_metadata"]?.objectValue
        let sourceMetadata = obj["sourceMetadata"]?.objectValue ?? obj["source_metadata"]?.objectValue
        return Self.isHiddenInternalConversationSummary(
            obj: obj,
            annotations: annotations,
            trajMeta: trajMeta,
            sourceMetadata: sourceMetadata
        )
    }

    /// Decodes a single entry from `GetAllCascadeTrajectories.trajectorySummaries` or `JetboxSubscribeToSummaries.updates`,
    /// filtering out blank 0-step unused Desktop tabs and hidden/internal trajectories, and computing accurate Cloud/local/`No Project`/unread/status fields.
    public static func decodeTrajectorySummaryEntry(
        cascadeId: String,
        value: JSONValue,
        forceCloud: Bool = false,
        authoritativeAnnotations: Bool = false,
        authoritativeActivityState: Bool = false
    ) -> CascadeSummary? {
        guard let obj = value.objectValue else { return nil }
        let annotations = obj["annotations"]?.objectValue ?? obj["conversationAnnotations"]?.objectValue
        let trajMeta = obj["trajectoryMetadata"]?.objectValue ?? obj["trajectory_metadata"]?.objectValue
        let sourceMetadata = obj["sourceMetadata"]?.objectValue ?? obj["source_metadata"]?.objectValue

        // Align 1:1 with Antigravity Web Remote Control (`Fo`): exclude subagent/child
        // trajectories, battle-mode forks, hidden system entries, side questions, and
        // commit-message generation cascades from user-facing conversation lists.
        if Self.isHiddenInternalConversationSummary(
            obj: obj,
            annotations: annotations,
            trajMeta: trajMeta,
            sourceMetadata: sourceMetadata
        ) {
            return nil
        }

        let nestedUserTitle = Self.extractSummaryStepUserPrompt(obj["firstUserInputStep"]?.objectValue)
            ?? Self.extractSummaryStepUserPrompt(obj["latestUserInputStep"]?.objectValue)
        let nestedTaskName = obj["latestTaskBoundaryStep"]?.objectValue?["step"]?.objectValue?["taskBoundary"]?.objectValue?["taskName"]?.stringValue

        let isCoordinator = annotations?["coordinator"]?.boolValue == true || obj["coordinator"]?.boolValue == true
        let candidateTitles: [String?] = [
            annotations?["title"]?.stringValue,
            annotations?["customTitle"]?.stringValue,
            annotations?["name"]?.stringValue,
            annotations?["summary"]?.stringValue,
            obj["summary"]?.stringValue,
            obj["title"]?.stringValue,
            obj["displayName"]?.stringValue,
            obj["name"]?.stringValue,
            obj["conversationTitle"]?.stringValue,
            obj["sessionTitle"]?.stringValue,
            trajMeta?["title"]?.stringValue,
            trajMeta?["summary"]?.stringValue,
            trajMeta?["name"]?.stringValue,
            obj["firstUserInput"]?.stringValue,
            obj["query"]?.stringValue,
            obj["prompt"]?.stringValue,
            nestedUserTitle,
            nestedTaskName
        ]
        let resolvedTitle = candidateTitles
            .compactMap { CascadeSummaryTitleResolver.cleanSingleLine($0) }
            .first(where: { !CascadeSummaryTitleResolver.isPlaceholderTitle($0) })
            ?? (isCoordinator ? "Coordinator" : nil)

        let stepCount = obj["stepCount"]?.intValue
            ?? Int(obj["stepCount"]?.stringValue ?? "")
            ?? 0

        let projectIdCandidates: [String?] = [
            trajMeta?["projectId"]?.stringValue,
            trajMeta?["project_id"]?.stringValue,
            obj["projectId"]?.stringValue,
            obj["project_id"]?.stringValue,
            annotations?["projectId"]?.stringValue,
            obj["projectEnvConfig"]?.objectValue?["projectId"]?.stringValue,
            obj["metadata"]?.objectValue?["projectId"]?.stringValue
        ]
        let rawProjectId = projectIdCandidates
            .compactMap(Self.nonEmptyString)
            .compactMap(AntigravityCloudDetector.nonSentinelCloudProjectId)
            .first
        let explicitCloudBool = (obj["cloud"]?.boolValue == true)
            || (obj["isCloud"]?.boolValue == true)
            || (trajMeta?["isCloud"]?.boolValue == true)

        let statusValue = obj["status"] ?? obj["runStatus"] ?? obj["cascadeRunStatus"]
        let terminationReason = (
            obj["latestExecutorTerminationReason"]?.stringValue
                ?? obj["latest_executor_termination_reason"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
        let isUserCanceledTermination = terminationReason.contains("USER_CANCELED")
            || terminationReason.contains("USER_CANCELLED")
        let hasRawStatusField: Bool = {
            if isUserCanceledTermination { return true }
            guard let statusValue else { return false }
            if case .null = statusValue { return false }
            return true
        }()
        let statusRaw = statusValue?.stringValue ?? "CASCADE_RUN_STATUS_IDLE"
        var status: CortexStepStatus
        if let statusCode = statusValue?.intValue {
            status = CortexStepStatus.from(cascadeRunStatusCode: statusCode)
        } else {
            status = CortexStepStatus.from(jsonName: statusRaw)
        }
        let waitingStepEntry: [String: JSONValue]? = {
            if let arr = obj["waitingSteps"]?.arrayValue ?? obj["waiting_steps"]?.arrayValue,
               let firstObj = arr.compactMap(\.objectValue).first {
                return firstObj
            }
            return obj["waitingStep"]?.objectValue
                ?? obj["waiting_step"]?.objectValue
                ?? obj["latestWaitingStep"]?.objectValue
                ?? obj["latest_waiting_step"]?.objectValue
        }()
        let hasWaitingStepCollection: Bool = {
            if let arr = obj["waitingSteps"]?.arrayValue ?? obj["waiting_steps"]?.arrayValue, !arr.isEmpty {
                return true
            }
            if let arr = obj["requestedInteractions"]?.arrayValue ?? obj["requested_interactions"]?.arrayValue, !arr.isEmpty {
                return true
            }
            if waitingStepEntry != nil {
                return true
            }
            if let count = obj["waitingStepCount"]?.intValue ?? obj["waiting_step_count"]?.intValue, count > 0 {
                return true
            }
            return false
        }()
        let rawRequestedInteractionObj: [String: JSONValue]? = {
            if let direct = obj["requestedInteraction"]?.objectValue { return direct }
            if let snake = obj["requested_interaction"]?.objectValue { return snake }
            if let arr = obj["requestedInteractions"]?.arrayValue ?? obj["requested_interactions"]?.arrayValue,
               let first = arr.compactMap(\.objectValue).first {
                return first
            }
            if let nested = waitingStepEntry?["requestedInteraction"]?.objectValue { return nested }
            if let nestedSnake = waitingStepEntry?["requested_interaction"]?.objectValue { return nestedSnake }
            if let stepObj = waitingStepEntry?["step"]?.objectValue {
                if let inner = stepObj["requestedInteraction"]?.objectValue { return inner }
                if let innerSnake = stepObj["requested_interaction"]?.objectValue { return innerSnake }
            }
            return nil
        }()
        let summaryRequestedInteraction: RequestedInteraction? = rawRequestedInteractionObj.flatMap {
            Self.decodeJSONRequestedInteraction($0, fallbackCommandLine: nil, fallbackCwd: nil)
        }
        let hasExplicitWaitingFlag: Bool = {
            if obj["waitingForUser"]?.boolValue == true { return true }
            if obj["waiting_for_user"]?.boolValue == true { return true }
            if obj["hasPendingInteraction"]?.boolValue == true { return true }
            if obj["has_pending_interaction"]?.boolValue == true { return true }
            if obj["needsUserAction"]?.boolValue == true { return true }
            if obj["needs_user_action"]?.boolValue == true { return true }
            if obj["needsInput"]?.boolValue == true { return true }
            if obj["needs_input"]?.boolValue == true { return true }
            if obj["waitingForUserInput"]?.boolValue == true { return true }
            if obj["waiting_for_user_input"]?.boolValue == true { return true }
            return hasWaitingStepCollection || summaryRequestedInteraction != nil
        }()
        if hasExplicitWaitingFlag
            && status != .error
            && status != .cancelled
            && status != .blocked {
            status = .waiting
        } else if status == .unspecified
            && (obj["isRunning"]?.boolValue == true || obj["running"]?.boolValue == true) {
            status = .inProgress
        }
        let isActiveRun = status == .inProgress || status == .pending || status == .waiting

        // Antigravity Desktop keeps unused 0-step local New Chat placeholders in `trajectorySummaries`
        // without a title/summary and hides them in its sidebar. Filter them out cleanly (unless Cloud or active).
        if resolvedTitle == nil && stepCount == 0 && !explicitCloudBool && !forceCloud && !isActiveRun {
            return nil
        }
        let hasResolvedTitle = (resolvedTitle != nil)
        let title = resolvedTitle.map { CascadeSummaryTitleResolver.truncateTitle($0, maxLength: 96) }
            ?? CascadeSummaryTitleResolver.placeholderTitle
        let lowerTitle = title.lowercased()
        if lowerTitle.contains("ios connect-rpc handshake")
            || lowerTitle.contains("reply in one short sentence confirming ios connect-rpc handshake") {
            return nil
        }

        let workspaceObjects = (obj["workspaces"]?.arrayValue ?? []).compactMap(\.objectValue)
        let allMetaUris = trajMeta?["workspaceUris"]?.arrayValue?.compactMap(\.stringValue) ?? []
        let directWsUri = obj["workspaceUri"]?.stringValue
        let allCandidateUris: [String] = workspaceObjects.compactMap {
            $0["workspaceFolderAbsoluteUri"]?.stringValue ?? $0["workspaceUri"]?.stringValue
        } + allMetaUris + [directWsUri].compactMap { $0 }
        let hasCloudWorkspaceEntry = allCandidateUris.contains { AntigravityCloudDetector.isCloudWorkspaceURI($0) }

        let selectedWorkspace = Self.selectPrimaryWorkspaceObject(from: workspaceObjects)
        let metaWorkspaceUri = allMetaUris.first {
            !AntigravityCloudDetector.isGenericContainerURI($0)
        }
        let primaryWsUri: String? = selectedWorkspace?["workspaceFolderAbsoluteUri"]?.stringValue
            ?? selectedWorkspace?["workspaceUri"]?.stringValue
        let rawUri: String = [primaryWsUri, metaWorkspaceUri, directWsUri]
            .compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first(where: { !$0.isEmpty && !AntigravityCloudDetector.isGenericContainerURI($0) })
            ?? ""

        let sourceHint = [
            obj["source"]?.stringValue,
            obj["runtime"]?.stringValue,
            obj["backend"]?.stringValue,
            trajMeta?["runtime"]?.stringValue,
            trajMeta?["environment"]?.stringValue,
            trajMeta?["executionEnvironment"]?.stringValue,
            trajMeta?["source"]?.stringValue
        ]
            .compactMap { $0 }
            .joined(separator: " ")

        let isForceCloudContainerPath: Bool = {
            guard forceCloud else { return false }
            let lowerRaw = (rawUri.removingPercentEncoding ?? rawUri).lowercased()
            return lowerRaw.hasPrefix("file:///workspace/")
                || lowerRaw.hasPrefix("file:///workspaces/")
                || lowerRaw.hasPrefix("file:///root/")
        }()

        let isCloud = explicitCloudBool
            || hasCloudWorkspaceEntry
            || isForceCloudContainerPath
            || AntigravityCloudDetector.isCloudWorkspaceURI(rawUri, cascadeId: cascadeId, sourceHint: sourceHint)

        let isScratchPlayground = AntigravityCloudDetector.isPlaygroundScratchURI(rawUri)
        let isCloudProjectContext = isCloud || (forceCloud && (rawUri.isEmpty || isScratchPlayground))
        let cloudProjectId = isCloudProjectContext ? rawProjectId : nil
        let localProjectId = (!isCloudProjectContext && !isCloud) ? rawProjectId : nil
        let isUnassigned = (cloudProjectId ?? "").isEmpty && (localProjectId ?? "").isEmpty && (rawUri.isEmpty || isScratchPlayground)

        let uri: String
        if isUnassigned {
            uri = isScratchPlayground ? rawUri : ""
        } else if rawUri.isEmpty, let cpid = cloudProjectId, !cpid.isEmpty {
            uri = AntigravityCloudDetector.isStandardHyphenatedUuid(cpid) ? "" : "cloud://\(cpid)"
        } else if rawUri.isEmpty {
            uri = ""
        } else {
            let normalized = AntigravityCloudDetector.normalizeWorkspaceURI(rawUri, isCloud: isCloud)
            uri = (isCloud && AntigravityCloudDetector.isSyntheticUuidCloudUri(normalized)) ? "" : normalized
        }

        let explicitSlug = (obj["projectSlug"]?.stringValue ?? obj["project"]?.stringValue)?
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let nonUuidCloudProjectId = cloudProjectId.flatMap {
            AntigravityCloudDetector.isStandardHyphenatedUuid($0) ? nil : $0
        }
        let slug: String
        if let explicitSlug,
           !explicitSlug.isEmpty,
           !AntigravityCloudDetector.isNoProjectSlug(explicitSlug),
           !AntigravityCloudDetector.isStandardHyphenatedUuid(explicitSlug) {
            slug = explicitSlug
        } else if isUnassigned {
            slug = AntigravityCloudDetector.noProjectDisplayName
        } else if rawUri.isEmpty, let cpid = cloudProjectId, !cpid.isEmpty {
            slug = AntigravityCloudDetector.isStandardHyphenatedUuid(cpid)
                ? AntigravityCloudDetector.noProjectDisplayName
                : cpid
        } else if rawUri.isEmpty {
            slug = AntigravityCloudDetector.noProjectDisplayName
        } else if rawUri.hasPrefix("cloud://") {
            let trimmedCloud = rawUri.replacingOccurrences(of: "cloud://", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            slug = trimmedCloud.isEmpty
                || AntigravityCloudDetector.isNoProjectSlug(trimmedCloud)
                || AntigravityCloudDetector.isStandardHyphenatedUuid(trimmedCloud)
                ? (nonUuidCloudProjectId ?? AntigravityCloudDetector.noProjectDisplayName)
                : trimmedCloud
        } else if rawUri.hasPrefix("https://github.com/") {
            let trimmedGH = rawUri.replacingOccurrences(of: "https://github.com/", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            slug = trimmedGH.isEmpty ? AntigravityCloudDetector.noProjectDisplayName : trimmedGH
        } else if rawUri.contains("://") && !rawUri.hasPrefix("file://") {
            let decodedRaw = rawUri.removingPercentEncoding ?? rawUri
            let lastComp = ((URL(string: decodedRaw)?.path ?? decodedRaw) as NSString).lastPathComponent
            slug = lastComp.isEmpty
                || AntigravityCloudDetector.isNoProjectSlug(lastComp)
                || (isCloud && AntigravityCloudDetector.isStandardHyphenatedUuid(lastComp))
                ? (nonUuidCloudProjectId ?? AntigravityCloudDetector.noProjectDisplayName)
                : lastComp
        } else {
            let cleanPath = (rawUri.removingPercentEncoding ?? rawUri)
                .replacingOccurrences(of: "file://", with: "")
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let lastComp = (cleanPath as NSString).lastPathComponent
            if !lastComp.isEmpty
                && !AntigravityCloudDetector.isNoProjectSlug(lastComp)
                && !(isCloud && AntigravityCloudDetector.isStandardHyphenatedUuid(lastComp)) {
                slug = lastComp
            } else {
                slug = nonUuidCloudProjectId ?? AntigravityCloudDetector.noProjectDisplayName
            }
        }

        let branch: String
        if isUnassigned || (rawUri.isEmpty && (cloudProjectId ?? "").isEmpty) {
            branch = ""
        } else {
            branch = selectedWorkspace?["gitBranch"]?.stringValue
                ?? selectedWorkspace?["branchName"]?.stringValue
                ?? obj["branchName"]?.stringValue
                ?? ""
        }

        let candidateUpdateDates: [Date] = [
            Self.parseProtoTimestamp(obj["lastModifiedTime"]),
            Self.parseProtoTimestamp(obj["updatedAt"]),
            Self.parseProtoTimestamp(obj["lastStepTime"]),
            Self.parseProtoTimestamp(obj["lastAgentReplyTime"]),
            Self.parseProtoTimestamp(
                obj["latestNotifyUserStep"]?.objectValue?["step"]?.objectValue?["metadata"]?.objectValue?["createdAt"]
            ),
            Self.parseProtoTimestamp(
                obj["latestTaskBoundaryStep"]?.objectValue?["step"]?.objectValue?["metadata"]?.objectValue?["createdAt"]
            )
        ].compactMap { $0 }
        let updatedDate = candidateUpdateDates.max() ?? Self.parseProtoTimestamp(obj["createdTime"])
        let lastViewedCandidates: [JSONValue?] = [
            annotations?["lastUserViewTime"],
            annotations?["last_user_view_time"],
            annotations?["lastViewedTime"],
            annotations?["lastReadTime"],
            obj["lastUserViewTime"],
            obj["last_user_view_time"],
            obj["lastViewedTime"],
            trajMeta?["lastUserViewTime"]
        ]
        let lastViewedDate = lastViewedCandidates.compactMap { Self.parseProtoTimestamp($0) }.first
        // Not sent: 1970, so the lists show no time. Now would be a time that is not true.
        let updatedAt = updatedDate ?? Date(timeIntervalSince1970: 0)

        let offlineRemoteControlCache = obj["offlineRemoteControlCache"]?.boolValue == true
            || obj["offline_remote_control_cache"]?.boolValue == true
        let annotTags = annotations?["tags"]?.arrayValue?
            .compactMap { $0.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty } ?? []
        let isProactiveExcluded = annotTags.contains("proactive_chat")
            || (annotTags.contains("proactive") && !annotTags.contains("proactive_acted"))

        // Matching live Antigravity (`ko(a)` / `_.rBc(a)`): only `markedAsUnread == true` forces
        // unread; `markedAsUnread == false` (written whenever a chat was previously marked read)
        // MUST fall through to `lastModifiedTime > lastUserViewTime` so subsequent replies surface.
        let explicitMarkedAsUnread = obj["markedAsUnread"]?.boolValue == true
            || obj["marked_as_unread"]?.boolValue == true
            || annotations?["markedAsUnread"]?.boolValue == true
            || annotations?["marked_as_unread"]?.boolValue == true
            || trajMeta?["markedAsUnread"]?.boolValue == true
        let unreadCandidates: [Bool?] = [
            obj["isUnread"]?.boolValue,
            obj["unread"]?.boolValue,
            obj["hasUnread"]?.boolValue,
            obj["hasUnreadMessages"]?.boolValue,
            obj["hasUnseenUpdates"]?.boolValue,
            obj["unseen"]?.boolValue,
            annotations?["isUnread"]?.boolValue,
            annotations?["unread"]?.boolValue,
            annotations?["hasUnread"]?.boolValue,
            trajMeta?["unread"]?.boolValue,
            trajMeta?["isUnread"]?.boolValue
        ]
        let explicitUnread: Bool? = unreadCandidates.compactMap { $0 }.first

        let isKilled = obj["killed"]?.boolValue == true
        let notFullyIdle = !isKilled && (
            obj["notFullyIdle"]?.boolValue == true || obj["not_fully_idle"]?.boolValue == true
        )
        let hasActivity = !isKilled && (
            obj["hasActivity"]?.boolValue == true || obj["has_activity"]?.boolValue == true
        )
        let hasRunningSubagents = !isKilled && (
            obj["hasRunningSubagents"]?.boolValue == true || obj["has_running_subagents"]?.boolValue == true
        )
        let backgroundTaskCount = isKilled
            ? 0
            : max(0, obj["backgroundTaskCount"]?.intValue ?? obj["background_task_count"]?.intValue ?? 0)
        let hasExplicitActivityField = obj["notFullyIdle"] != nil
            || obj["not_fully_idle"] != nil
            || obj["hasActivity"] != nil
            || obj["has_activity"] != nil
            || obj["hasRunningSubagents"] != nil
            || obj["has_running_subagents"] != nil
            || obj["backgroundTaskCount"] != nil
            || obj["background_task_count"] != nil
        let isBackgroundWorking = (status == .done || status == .unspecified)
            && !hasRunningSubagents
            && (notFullyIdle || backgroundTaskCount > 0)
        if isUserCanceledTermination
            && (status == .unspecified || status == .done)
            && !hasExplicitWaitingFlag
            && !hasRunningSubagents
            && !isBackgroundWorking {
            status = .cancelled
        }

        let isPinned = obj["isPinned"]?.boolValue
            ?? annotations?["pinned"]?.boolValue
            ?? annotations?["isPinned"]?.boolValue
            ?? false
        let isArchived = obj["isArchived"]?.boolValue
            ?? annotations?["archived"]?.boolValue
            ?? annotations?["isArchived"]?.boolValue
            ?? false

        let lastModifiedDate = Self.parseProtoTimestamp(obj["lastModifiedTime"])
        let isUnread: Bool
        if isArchived || offlineRemoteControlCache || isProactiveExcluded {
            isUnread = false
        } else if status == .inProgress || status == .pending || notFullyIdle || hasRunningSubagents || backgroundTaskCount > 0 {
            isUnread = false
        } else if explicitMarkedAsUnread {
            isUnread = true
        } else if let explicitUnread {
            isUnread = explicitUnread
        } else if isCloud, let lastModifiedDate, floor(lastModifiedDate.timeIntervalSince1970) > 0 {
            let viewedSec = lastViewedDate?.timeIntervalSince1970 ?? 0
            isUnread = floor(lastModifiedDate.timeIntervalSince1970) > viewedSec || status == .waiting
        } else if let updatedDate, let lastViewedDate {
            isUnread = updatedDate.timeIntervalSince(lastViewedDate) > 0.5
                || status == .waiting
        } else {
            isUnread = statusRaw.uppercased() == "CASCADE_RUN_STATUS_DONE" || status == .waiting
        }
        let permissionPreset = Self.parseAgentPermissionPreset(
            annotations?["permissionPreset"]
                ?? annotations?["permission_preset"]
                ?? obj["permissionPreset"]
                ?? obj["permission_preset"]
        )

        let explicitSubtitle = obj["statusSubtitle"]?.stringValue
        let subtitle = Self.buildLiveStatusSubtitle(
            status: status,
            stepCount: stepCount,
            isUnread: isUnread,
            explicitSubtitle: explicitSubtitle,
            isBackgroundWorking: isBackgroundWorking,
            backgroundTaskCount: backgroundTaskCount,
            hasRunningSubagents: hasRunningSubagents
        )

        let hasAuthoritativeAnnotations = authoritativeAnnotations
            || annotations != nil
            || obj["isPinned"] != nil
            || obj["isArchived"] != nil

        let trajectoryId = nonEmptyString(obj["trajectoryId"]?.stringValue)
            ?? nonEmptyString(obj["trajectory_id"]?.stringValue)
            ?? nonEmptyString(trajMeta?["trajectoryId"]?.stringValue)
        let pendingInteractionTitle: String? = {
            if let direct = Self.nonEmptyString(obj["pendingInteractionTitle"]?.stringValue) {
                return direct
            }
            if let cmd = Self.nonEmptyString(obj["pendingCommand"]?.stringValue) {
                return cmd
            }
            guard let req = summaryRequestedInteraction else { return nil }
            if let cmd = Self.nonEmptyString(req.runCommand?.proposedCommandLine) {
                return cmd
            }
            if let question = Self.nonEmptyString(req.askQuestion?.question) {
                return question
            }
            if let perm = req.permission {
                return "\(perm.action)(\(perm.target))"
            }
            if let uri = Self.nonEmptyString(req.filePermission?.absolutePathUri) {
                return uri
            }
            if let mcp = Self.nonEmptyString(req.mcpToolName) {
                return mcp
            }
            return Self.nonEmptyString(req.rawSummary)
        }()

        let summaryPreview: String? = {
            let notifyObj = obj["latestNotifyUserStep"]?.objectValue?["step"]?.objectValue?["notifyUser"]?.objectValue
                ?? obj["latestNotifyUserStep"]?.objectValue?["step"]?.objectValue?["notify_user"]?.objectValue
            let raw = Self.nonEmptyString(obj["lastMessagePreview"]?.stringValue)
                ?? Self.nonEmptyString(obj["last_message_preview"]?.stringValue)
                ?? Self.nonEmptyString(notifyObj?["notificationContent"]?.stringValue)
                ?? Self.nonEmptyString(notifyObj?["notification_content"]?.stringValue)
                ?? Self.nonEmptyString(notifyObj?["message"]?.stringValue)
                ?? Self.nonEmptyString(notifyObj?["reviewContent"]?.stringValue)
                ?? Self.nonEmptyString(notifyObj?["review_content"]?.stringValue)
            return CascadeSummaryTitleResolver.cleanPreviewFirstLine(raw, maxLength: 140)
        }()

        return CascadeSummary(
            cascadeId: cascadeId,
            title: title,
            projectSlug: slug.isEmpty ? AntigravityCloudDetector.noProjectDisplayName : slug,
            workspaceUri: uri,
            branchName: branch,
            status: status,
            stepCount: stepCount,
            currentStepIndex: max(1, stepCount),
            totalSteps: max(1, stepCount),
            updatedAt: updatedAt,
            statusSubtitle: subtitle,
            isPinned: isPinned,
            isArchived: isArchived,
            isUnread: isUnread,
            pendingInteractionTitle: pendingInteractionTitle,
            lastMessagePreview: summaryPreview,
            isCloud: isCloud,
            cloudProjectId: cloudProjectId,
            localProjectId: localProjectId,
            originHostName: isCloud ? "Antigravity" : nil,
            lastUserViewTime: lastViewedDate,
            permissionPreset: permissionPreset,
            hasResolvedTitle: hasResolvedTitle,
            trajectoryId: trajectoryId,
            notFullyIdle: notFullyIdle,
            hasActivity: hasActivity,
            hasRunningSubagents: hasRunningSubagents,
            backgroundTaskCount: backgroundTaskCount,
            hasAuthoritativeAnnotations: hasAuthoritativeAnnotations,
            hasExplicitStatus: hasRawStatusField || status != .unspecified,
            hasAuthoritativeActivityState: authoritativeActivityState || hasExplicitActivityField
        )
    }

    private static func extractSummaryStepUserPrompt(_ wrapper: [String: JSONValue]?) -> String? {
        guard let wrapper else { return nil }
        let stepObj = wrapper["step"]?.objectValue ?? wrapper
        guard let userInput = stepObj["userInput"]?.objectValue else { return nil }
        let direct = userInput["userResponse"]?.stringValue
            ?? userInput["query"]?.stringValue
            ?? userInput["text"]?.stringValue
        if let direct, !direct.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return direct
        }
        guard let items = userInput["items"]?.arrayValue else { return nil }
        for item in items {
            if let text = item.objectValue?["text"]?.stringValue,
               !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                return text
            }
        }
        return nil
    }

    internal static func selectPrimaryWorkspaceObject(
        from workspaces: [[String: JSONValue]]
    ) -> [String: JSONValue]? {
        guard !workspaces.isEmpty else { return nil }
        for entry in workspaces {
            let raw = (entry["workspaceFolderAbsoluteUri"]?.stringValue ?? entry["workspaceUri"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !AntigravityCloudDetector.isGenericContainerURI(raw) else { continue }
            let lower = raw.lowercased()
            if lower.hasPrefix("cloud://")
                || lower.hasPrefix("vscode-remote://")
                || lower.hasPrefix("vscode-vfs://")
                || lower.hasPrefix("https://github.com/") {
                return entry
            }
        }
        for entry in workspaces {
            let raw = (entry["workspaceFolderAbsoluteUri"]?.stringValue ?? entry["workspaceUri"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !raw.isEmpty, !AntigravityCloudDetector.isGenericContainerURI(raw) else { continue }
            return entry
        }
        return nil
    }

    /// Parses Protobuf `google.protobuf.Timestamp` values encoded either as RFC3339 strings
    /// (including 1–9 fractional nanosecond digits) or `{"seconds": ..., "nanos": ...}` objects.
    public static func parseProtoTimestamp(_ value: JSONValue?) -> Date? {
        guard let value else { return nil }

        if let tsObj = value.objectValue {
            let secs: Double? = tsObj["seconds"]?.doubleValue
                ?? Double(tsObj["seconds"]?.stringValue ?? "")
            if let secs {
                let nanos = tsObj["nanos"]?.doubleValue
                    ?? Double(tsObj["nanos"]?.stringValue ?? "")
                    ?? 0
                return Date(timeIntervalSince1970: secs + (nanos / 1_000_000_000.0))
            }
            return nil
        }

        guard let rawString = value.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
              !rawString.isEmpty else {
            return nil
        }

        if let dotIdx = rawString.firstIndex(of: ".") {
            let fracStart = rawString.index(after: dotIdx)
            var fracEnd = fracStart
            while fracEnd < rawString.endIndex && rawString[fracEnd].isNumber {
                fracEnd = rawString.index(after: fracEnd)
            }
            let digits = rawString[fracStart..<fracEnd]
            if !digits.isEmpty {
                let millis = String(digits.prefix(3)).padding(toLength: 3, withPad: "0", startingAt: 0)
                let normalized = "\(rawString[..<dotIdx]).\(millis)\(rawString[fracEnd...])"
                let fracFormatter = ISO8601DateFormatter()
                fracFormatter.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
                if let parsed = fracFormatter.date(from: normalized) {
                    return parsed
                }
            }
        }

        let plainFormatter = ISO8601DateFormatter()
        plainFormatter.formatOptions = [.withInternetDateTime]
        return plainFormatter.date(from: rawString)
    }

    public static func buildLiveStatusSubtitle(
        status: CortexStepStatus,
        stepCount: Int,
        isUnread: Bool,
        explicitSubtitle: String? = nil,
        isBackgroundWorking: Bool = false,
        backgroundTaskCount: Int = 0,
        hasRunningSubagents: Bool = false
    ) -> String {
        if let explicitSubtitle, !explicitSubtitle.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            return explicitSubtitle
        }
        switch status {
        case .inProgress:
            return stepCount > 0 ? "Running · Step \(stepCount)" : "Running..."
        case .pending:
            return "Queued · Waiting to start"
        case .waiting, .blocked:
            return "Needs review · Waiting on you"
        case .error:
            return stepCount > 0 ? "Error · Step \(stepCount)" : "Error"
        case .cancelled:
            return stepCount > 0 ? "Stopped · \(stepCount) steps" : "Stopped"
        case .done:
            if hasRunningSubagents {
                return stepCount > 0 ? "Running · Step \(stepCount)" : "Running..."
            }
            if isBackgroundWorking {
                let count = max(backgroundTaskCount, 1)
                return count == 1 ? "1 task running" : "\(count) tasks running"
            }
            if isUnread {
                return stepCount > 0 ? "Done · New reply · \(stepCount) steps" : "Done · New reply"
            }
            return stepCount > 0 ? "Done · \(stepCount) steps" : "Done"
        case .unspecified:
            if hasRunningSubagents {
                return stepCount > 0 ? "Running · Step \(stepCount)" : "Running..."
            }
            if isBackgroundWorking {
                let count = max(backgroundTaskCount, 1)
                return count == 1 ? "1 task running" : "\(count) tasks running"
            }
            if isUnread {
                return stepCount > 0 ? "New reply · \(stepCount) steps" : "New reply"
            }
            return stepCount > 0 ? "Idle · \(stepCount) steps" : "Idle"
        }
    }

    public struct AgentStateStepsUpdate: Sendable {
        public let steps: [CascadeStep]
        public let totalLength: Int?
        public let hasMainTrajectoryUpdate: Bool
        public let runStatus: String?
        public let mainWaitingSteps: [CascadeStep]
        public let hasMainWaitingStepsField: Bool
        public let subtrajectoryWaitingStepsByKey: [String: [CascadeStep]]
        public let hasSubtrajectoryUpdates: Bool

        public init(
            steps: [CascadeStep] = [],
            totalLength: Int? = nil,
            hasMainTrajectoryUpdate: Bool = false,
            runStatus: String? = nil,
            mainWaitingSteps: [CascadeStep] = [],
            hasMainWaitingStepsField: Bool = false,
            subtrajectoryWaitingStepsByKey: [String: [CascadeStep]] = [:],
            hasSubtrajectoryUpdates: Bool = false
        ) {
            self.steps = steps
            self.totalLength = totalLength
            self.hasMainTrajectoryUpdate = hasMainTrajectoryUpdate
            self.runStatus = runStatus
            self.mainWaitingSteps = mainWaitingSteps
            self.hasMainWaitingStepsField = hasMainWaitingStepsField
            self.subtrajectoryWaitingStepsByKey = subtrajectoryWaitingStepsByKey
            self.hasSubtrajectoryUpdates = hasSubtrajectoryUpdates
        }
    }

    public static func decodeWaitingStepsArray(
        _ arr: [JSONValue]?,
        ownerCascadeId: String,
        targetCascadeId: String?,
        defaultTrajectoryId: String?,
        subagentRole: String? = nil,
        subagentTypeName: String? = nil
    ) -> [CascadeStep] {
        guard let arr, !arr.isEmpty else { return [] }
        var out: [CascadeStep] = []
        out.reserveCapacity(arr.count)
        for (idx, el) in arr.enumerated() {
            guard let wrapper = el.objectValue else { continue }
            let stepObj = wrapper["step"]?.objectValue ?? wrapper
            let explicitIdx = wrapper["stepIndex"]?.intValue
                ?? wrapper["step_index"]?.intValue
                ?? stepObj["stepIndex"]?.intValue
                ?? stepObj["step_index"]?.intValue
                ?? idx
            guard var step = decodeJSONStep(.object(stepObj), cascadeId: ownerCascadeId, fallbackIndex: explicitIdx) else {
                continue
            }
            step.cascadeId = ownerCascadeId
            step.stepIndex = explicitIdx
            if !step.isWaitingForUser {
                step.status = .waiting
            }
            if step.sourceCascadeId?.isEmpty != false {
                step.sourceCascadeId = targetCascadeId
            }
            if step.sourceTrajectoryId?.isEmpty != false {
                step.sourceTrajectoryId = defaultTrajectoryId
            }
            if step.sourceStepIndex == nil {
                step.sourceStepIndex = explicitIdx
            }
            if step.subagentRole?.isEmpty != false {
                step.subagentRole = subagentRole
            }
            if step.subagentTypeName?.isEmpty != false {
                step.subagentTypeName = subagentTypeName
            }
            out.append(step)
        }
        return out
    }

    /// Decodes a `StreamAgentStateUpdatesResponse` frame (`update.mainTrajectoryUpdate.stepsUpdate`
    /// with sparse `indices`, `steps`, and `totalLength`, plus defensive fallback layouts).
    public static func decodeAgentStateStepsUpdate(
        _ event: [String: JSONValue],
        cascadeId: String,
        requestedStartIndex: Int? = nil
    ) -> AgentStateStepsUpdate {
        let updateObj = event["update"]?.objectValue
            ?? event["agentStateUpdate"]?.objectValue
            ?? event["agent_state_update"]?.objectValue
            ?? event["stateUpdate"]?.objectValue
            ?? event["state_update"]?.objectValue
            ?? event
        let runStatus = nonEmptyString(updateObj["status"]?.stringValue)
            ?? nonEmptyString(updateObj["executableStatus"]?.stringValue)
            ?? nonEmptyString(updateObj["executable_status"]?.stringValue)

        let mainTraj = updateObj["mainTrajectoryUpdate"]?.objectValue
            ?? updateObj["main_trajectory_update"]?.objectValue
            ?? updateObj["mainTrajectory"]?.objectValue
            ?? updateObj["main_trajectory"]?.objectValue
        let stepsUpdate = mainTraj?["stepsUpdate"]?.objectValue
            ?? mainTraj?["steps_update"]?.objectValue
            ?? updateObj["stepsUpdate"]?.objectValue
            ?? updateObj["steps_update"]?.objectValue
        let nestedTraj = mainTraj?["trajectory"]?.objectValue ?? updateObj["trajectory"]?.objectValue

        let hasMainTrajectoryUpdate = mainTraj != nil
            || stepsUpdate != nil
            || nestedTraj != nil
            || updateObj["steps"]?.arrayValue != nil

        let rawSteps = stepsUpdate?["steps"]?.arrayValue
            ?? stepsUpdate?["stepUpdates"]?.arrayValue
            ?? stepsUpdate?["step_updates"]?.arrayValue
            ?? nestedTraj?["steps"]?.arrayValue
            ?? mainTraj?["steps"]?.arrayValue
            ?? updateObj["steps"]?.arrayValue
            ?? []

        let indices: [Int] = (stepsUpdate?["indices"]?.arrayValue ?? []).compactMap { val in
            if let i = val.intValue { return i }
            if let s = val.stringValue { return Int(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
            return nil
        }

        func parseIntValue(_ value: JSONValue?) -> Int? {
            if let i = value?.intValue { return i }
            if let s = value?.stringValue { return Int(s.trimmingCharacters(in: .whitespacesAndNewlines)) }
            return nil
        }

        let pageBounds = stepsUpdate?["pageBounds"]?.objectValue ?? stepsUpdate?["page_bounds"]?.objectValue
        let explicitBaseOffset = parseIntValue(stepsUpdate?["offset"])
            ?? parseIntValue(stepsUpdate?["startIndex"])
            ?? parseIntValue(stepsUpdate?["start_index"])
            ?? parseIntValue(stepsUpdate?["stepOffset"])
            ?? parseIntValue(stepsUpdate?["step_offset"])
            ?? parseIntValue(pageBounds?["startIndex"])
            ?? parseIntValue(pageBounds?["start_index"])

        let totalLength = parseIntValue(stepsUpdate?["totalLength"])
            ?? parseIntValue(stepsUpdate?["total_length"])
            ?? parseIntValue(mainTraj?["totalLength"])
            ?? parseIntValue(mainTraj?["total_length"])
            ?? parseIntValue(nestedTraj?["totalLength"])
            ?? parseIntValue(nestedTraj?["total_length"])
            ?? parseIntValue(updateObj["totalLength"])
            ?? parseIntValue(updateObj["total_length"])

        let useExplicitIndices = !indices.isEmpty && indices.count == rawSteps.count
        let resolvedBaseOffset: Int? = {
            if useExplicitIndices { return 0 }
            if let explicitBaseOffset { return explicitBaseOffset }
            if let reqStart = requestedStartIndex, reqStart > 0 {
                if let totalLength, rawSteps.count == totalLength {
                    return 0
                }
                if totalLength == nil || reqStart + rawSteps.count <= (totalLength ?? 0) {
                    return reqStart
                }
                return nil
            }
            if let reqStart = requestedStartIndex, reqStart < 0 {
                if let totalLength, rawSteps.count == totalLength {
                    return 0
                }
                if let totalLength {
                    return max(0, totalLength - rawSteps.count)
                }
                return nil
            }
            return 0
        }()

        var decoded: [CascadeStep] = []
        if let resolvedBaseOffset {
            decoded.reserveCapacity(rawSteps.count)
            for (idx, stepVal) in rawSteps.enumerated() {
                let targetIdx = useExplicitIndices ? indices[idx] : (resolvedBaseOffset + idx)
                if var step = decodeJSONStep(stepVal, cascadeId: cascadeId, fallbackIndex: targetIdx) {
                    if useExplicitIndices && step.stepIndex != targetIdx {
                        step.stepIndex = targetIdx
                    }
                    decoded.append(step)
                }
            }
        }

        let mainTrajectoryId = nonEmptyString(updateObj["trajectoryId"]?.stringValue)
            ?? nonEmptyString(updateObj["trajectory_id"]?.stringValue)
        let mainWaitingArr = mainTraj?["waitingSteps"]?.arrayValue
            ?? mainTraj?["waiting_steps"]?.arrayValue
            ?? updateObj["waitingSteps"]?.arrayValue
            ?? updateObj["waiting_steps"]?.arrayValue
        let hasMainWaitingStepsField = mainWaitingArr != nil
            || mainTraj?["waitingSteps"] != nil
            || mainTraj?["waiting_steps"] != nil
        let mainWaitingSteps = decodeWaitingStepsArray(
            mainWaitingArr,
            ownerCascadeId: cascadeId,
            targetCascadeId: cascadeId,
            defaultTrajectoryId: mainTrajectoryId
        )

        var subtrajWaitingByKey: [String: [CascadeStep]] = [:]
        let subtrajMap = updateObj["subtrajectoryUpdates"]?.objectValue
            ?? updateObj["subtrajectory_updates"]?.objectValue
        if let subtrajMap {
            for (subKey, subVal) in subtrajMap {
                guard let subObj = subVal.objectValue else { continue }
                let subMeta = subObj["metadata"]?.objectValue
                let subSpec = subMeta?["subagentSpec"]?.objectValue ?? subMeta?["subagent_spec"]?.objectValue
                let subTypeName = nonEmptyString(subSpec?["typeName"]?.stringValue)
                    ?? nonEmptyString(subSpec?["type_name"]?.stringValue)
                let subRole = nonEmptyString(subSpec?["role"]?.stringValue) ?? subTypeName
                let subParentId = nonEmptyString(subMeta?["parentConversationId"]?.stringValue)
                    ?? nonEmptyString(subMeta?["parent_conversation_id"]?.stringValue)
                    ?? nonEmptyString(subMeta?["rootConversationId"]?.stringValue)
                    ?? nonEmptyString(subMeta?["root_conversation_id"]?.stringValue)
                let subTargetCascadeId = subParentId != nil ? subKey : nil
                let effectiveSubTypeName = subTypeName ?? ((subRole == nil && subTargetCascadeId == nil) ? "subagent" : nil)
                let subStatusRaw = nonEmptyString(subObj["status"]?.stringValue)
                let subStatus = subStatusRaw.map { CortexStepStatus.from(jsonName: $0) }
                let subTerminal = (subObj["killed"]?.boolValue == true)
                    || (subObj["fullyIdle"]?.boolValue == true)
                    || (subObj["fully_idle"]?.boolValue == true)
                    || subStatus == .done
                    || subStatus == .cancelled
                    || subStatus == .error
                if subTerminal {
                    subtrajWaitingByKey[subKey] = []
                    continue
                }
                let explicitSubWaiting = decodeWaitingStepsArray(
                    subObj["waitingSteps"]?.arrayValue ?? subObj["waiting_steps"]?.arrayValue,
                    ownerCascadeId: cascadeId,
                    targetCascadeId: subTargetCascadeId,
                    defaultTrajectoryId: subKey,
                    subagentRole: subRole,
                    subagentTypeName: effectiveSubTypeName
                )
                if !explicitSubWaiting.isEmpty {
                    subtrajWaitingByKey[subKey] = explicitSubWaiting
                } else if subObj["waitingSteps"] != nil || subObj["waiting_steps"] != nil {
                    subtrajWaitingByKey[subKey] = []
                }
            }
        }

        return AgentStateStepsUpdate(
            steps: decoded,
            totalLength: totalLength,
            hasMainTrajectoryUpdate: hasMainTrajectoryUpdate,
            runStatus: runStatus,
            mainWaitingSteps: mainWaitingSteps,
            hasMainWaitingStepsField: hasMainWaitingStepsField,
            subtrajectoryWaitingStepsByKey: subtrajWaitingByKey,
            hasSubtrajectoryUpdates: subtrajMap != nil && !subtrajWaitingByKey.isEmpty
        )
    }

    private static func extractCodeActionDiffLines(
        ca: [String: JSONValue],
        actionSpec: [String: JSONValue]?
    ) -> [String] {
        let maxLines = 1200
        let maxBytes = 262_144
        var result: [String] = []
        var totalBytes = 0

        @discardableResult
        func appendLine(_ line: String) -> Bool {
            guard result.count < maxLines else { return false }
            let lineBytes = line.utf8.count + 1
            guard totalBytes + lineBytes <= maxBytes else { return false }
            result.append(line)
            totalBytes += lineBytes
            return true
        }

        // 1. Structured unified diff line arrays (`actionResult.edit.diff.unifiedDiff.lines`, etc.)
        let lineArrays: [[JSONValue]] = [
            ca["actionResult"]?.objectValue?["edit"]?.objectValue?["diff"]?.objectValue?["unifiedDiff"]?.objectValue?["lines"]?.arrayValue,
            ca["diff"]?.objectValue?["unifiedDiff"]?.objectValue?["lines"]?.arrayValue,
            ca["unifiedDiff"]?.objectValue?["lines"]?.arrayValue,
            ca["diffPreviewLines"]?.arrayValue
        ].compactMap { $0 }

        for arr in lineArrays where !arr.isEmpty {
            for item in arr {
                let formatted: String?
                if let lineObj = item.objectValue {
                    let lineText = lineObj["text"]?.stringValue ?? ""
                    let kind = (lineObj["type"]?.stringValue ?? "").uppercased()
                    if kind.contains("DELETE") || kind.contains("REMOVE") {
                        formatted = "-\(lineText)"
                    } else if kind.contains("INSERT") || kind.contains("ADD") {
                        formatted = "+\(lineText)"
                    } else if kind.contains("HUNK") || kind.contains("HEADER") {
                        formatted = lineText
                    } else {
                        formatted = " \(lineText)"
                    }
                } else if let rawLine = item.stringValue {
                    formatted = rawLine
                } else {
                    formatted = nil
                }
                if let formatted, !appendLine(formatted) {
                    break
                }
            }
            if !result.isEmpty { return result }
        }

        // 2. Raw unified diff text strings (`unifiedDiff`, `patch`, `diff`)
        let rawPatches: [String] = [
            ca["actionResult"]?.objectValue?["edit"]?.objectValue?["diff"]?.objectValue?["unifiedDiff"]?.stringValue,
            ca["unifiedDiff"]?.stringValue,
            ca["patch"]?.stringValue,
            ca["diff"]?.stringValue
        ].compactMap { value in
            guard let trimmed = value?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty else {
                return nil
            }
            return value
        }
        for rawPatch in rawPatches {
            for line in rawPatch.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n") {
                if !appendLine(line) { break }
            }
            if !result.isEmpty { return result }
        }

        // 3. `replacementChunks` or direct `targetContent` -> `replacementContent`
        let chunks = ca["replacementChunks"]?.arrayValue
            ?? ca["ReplacementChunks"]?.arrayValue
            ?? actionSpec?["replaceFileContent"]?.objectValue?["replacementChunks"]?.arrayValue
            ?? actionSpec?["editFile"]?.objectValue?["replacementChunks"]?.arrayValue
        if let chunks, !chunks.isEmpty {
            for chunkVal in chunks {
                guard let chunk = chunkVal.objectValue else { continue }
                if let startLine = chunk["startLine"]?.intValue ?? chunk["StartLine"]?.intValue, startLine > 0 {
                    if !appendLine("@@ -\(startLine) +\(startLine) @@") { break }
                }
                if let target = chunk["targetContent"]?.stringValue ?? chunk["TargetContent"]?.stringValue, !target.isEmpty {
                    for line in target.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n") {
                        if !appendLine("-\(line)") { break }
                    }
                }
                if let replacement = chunk["replacementContent"]?.stringValue ?? chunk["ReplacementContent"]?.stringValue, !replacement.isEmpty {
                    for line in replacement.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n") {
                        if !appendLine("+\(line)") { break }
                    }
                }
            }
            if !result.isEmpty { return result }
        }

        let directTarget = ca["targetContent"]?.stringValue
            ?? ca["TargetContent"]?.stringValue
            ?? actionSpec?["replaceFileContent"]?.objectValue?["targetContent"]?.stringValue
        let directReplacement = ca["replacementContent"]?.stringValue
            ?? ca["ReplacementContent"]?.stringValue
            ?? actionSpec?["replaceFileContent"]?.objectValue?["replacementContent"]?.stringValue
        if (directTarget?.isEmpty == false) || (directReplacement?.isEmpty == false) {
            if let startLine = ca["startLine"]?.intValue
                ?? ca["StartLine"]?.intValue
                ?? actionSpec?["replaceFileContent"]?.objectValue?["startLine"]?.intValue,
               startLine > 0 {
                appendLine("@@ -\(startLine) +\(startLine) @@")
            }
            if let directTarget, !directTarget.isEmpty {
                for line in directTarget.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n") {
                    if !appendLine("-\(line)") { break }
                }
            }
            if let directReplacement, !directReplacement.isEmpty {
                for line in directReplacement.replacingOccurrences(of: "\r\n", with: "\n").components(separatedBy: "\n") {
                    if !appendLine("+\(line)") { break }
                }
            }
        }

        return result
    }

    // MARK: - Synced Permissions Decoding (`JetboxReadUserConfig` / `JetboxSubscribeToState` / `GetPermissionSettings`)

    /// Parses `.exa.codeium_common_pb.AgentPermissionPreset` from a protojson `JSONValue` (int or string).
    public static func parseAgentPermissionPreset(_ value: JSONValue?) -> AgentPermissionPreset? {
        guard let value else { return nil }
        if let intVal = value.intValue {
            return AgentPermissionPreset.fromProtoValue(rawInt: intVal)
        }
        if let strVal = value.stringValue {
            return AgentPermissionPreset.fromProtoValue(rawString: strVal)
        }
        return nil
    }

    /// Resolves the paired Desktop (`This Computer`) global permission preset from a
    /// `JetboxReadUserConfig` or `JetboxSubscribeToState` payload (`userConfig.userSettings`).
    public static func decodeLocalPermissionPresetFromUserConfig(_ root: [String: JSONValue]) -> AgentPermissionPreset? {
        let stateObj = root["state"]?.objectValue
        let userConfig = root["userConfig"]?.objectValue
            ?? root["user_config"]?.objectValue
            ?? stateObj?["userConfig"]?.objectValue
            ?? stateObj?["user_config"]?.objectValue
        guard let userSettings = userConfig?["userSettings"]?.objectValue
            ?? userConfig?["user_settings"]?.objectValue
            ?? root["userSettings"]?.objectValue
            ?? root["user_settings"]?.objectValue else {
            return nil
        }

        if let explicitPreset = parseAgentPermissionPreset(
            userSettings["permissionPreset"] ?? userSettings["permission_preset"]
        ) {
            return explicitPreset.resolvedForRuntime(isRemote: false)
        }

        let autoExecVal = userSettings["autoExecutionPolicy"] ?? userSettings["auto_execution_policy"]
        let autoExecInt = autoExecVal?.intValue ?? autoExecVal?.stringValue.flatMap { Int($0.trimmingCharacters(in: .whitespacesAndNewlines)) }
        let autoExecStr = (autoExecVal?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines).uppercased()

        if autoExecInt == 3 || autoExecStr == "EAGER" || autoExecStr.hasSuffix("_EAGER") {
            return .turbo
        }
        if autoExecInt == 2 || autoExecStr == "AUTO" || autoExecStr.hasSuffix("_AUTO") {
            return .auto
        }
        if autoExecInt == 4 || autoExecStr == "PROCEED_IN_SANDBOX" || autoExecStr.hasSuffix("_PROCEED_IN_SANDBOX") {
            return .requestReview
        }
        if autoExecInt == 1 || autoExecStr == "OFF" || autoExecStr.hasSuffix("_OFF") {
            return .requestReview
        }
        return .requestReview
    }

    /// Resolves the `Remote` global permission preset from a `GetPermissionSettings` response.
    public static func decodeRemotePermissionPresetFromSettings(_ root: [String: JSONValue]) -> AgentPermissionPreset {
        let rawVal = root["globalPreset"] ?? root["global_preset"] ?? root["preset"]
        let parsed = parseAgentPermissionPreset(rawVal)
        switch parsed {
        case .requestReview, .defaultPolicy, .auto:
            return .requestReview
        case .turbo, .inheritGlobal, .none:
            return .turbo
        }
    }

    private static func formatJSONScopeMentionChip(_ item: UserInputItem) -> String {
        guard let label = item.label?.trimmingCharacters(in: .whitespacesAndNewlines), !label.isEmpty else {
            return ""
        }
        switch item.scopeKind {
        case .slashCommand:
            return label.hasPrefix("/") ? label : "/\(label)"
        case .directory:
            let base = label.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            guard !base.isEmpty else { return "" }
            return base.hasPrefix("@") ? "\(base)/" : "@\(base)/"
        case .fileLineRange, .quote, .textBlock:
            return label
        default:
            return (label.hasPrefix("@") || label.hasPrefix("/")) ? label : "@\(label)"
        }
    }

    private static func jsonBasenameFromUri(_ uri: String) -> String {
        let stripped = uri.replacingOccurrences(of: "file://", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let last = (stripped as NSString).lastPathComponent
        return last.isEmpty ? stripped : last
    }

    private static func jsonFormatLineRangeLabel(_ base: String, startLine: Int?, endLine: Int?) -> String {
        if let start = startLine, let end = endLine, end > start {
            return "\(base) #L\(start)-\(end)"
        }
        if let start = startLine, start > 0 {
            return "\(base) #L\(start)"
        }
        return base
    }

    private static func jsonSideQuestionMatch(_ text: String) -> (convId: String, title: String)? {
        let pattern = #"^Side question\s*\(conversation\s+([^)]+)\)\s*:\s*(.*)$"#
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]),
              let match = regex.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
              match.numberOfRanges >= 3,
              let idRange = Range(match.range(at: 1), in: text),
              let titleRange = Range(match.range(at: 2), in: text) else {
            return nil
        }
        let convId = String(text[idRange]).trimmingCharacters(in: .whitespacesAndNewlines)
        let rawTitle = String(text[titleRange]).trimmingCharacters(in: .whitespacesAndNewlines)
        return (convId, rawTitle.isEmpty ? "Side question" : rawTitle)
    }

    private static func classifyJSONTextBlockScope(
        label: String?,
        content: String?,
        fileUri: String?,
        startLine: Int?,
        endLine: Int?
    ) -> UserInputItem {
        let trimmedLabel = label?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let lower = trimmedLabel.lowercased()
        if lower == "quote" || lower.hasPrefix("quote") {
            let preview = content?.trimmingCharacters(in: .whitespacesAndNewlines)
                .components(separatedBy: .newlines).first.map { String($0.prefix(80)) }
            return .scope(.quote, label: "Quote", secondaryLabel: preview)
        }
        if let match = jsonSideQuestionMatch(trimmedLabel) {
            return .scope(.sideQuestion, label: match.title, targetUri: "conversation://\(match.convId)")
        }
        if lower == "code_block" || lower.hasPrefix("code_block") {
            let display = (fileUri?.isEmpty == false) ? jsonBasenameFromUri(fileUri!) : "Code block"
            return .scope(.codeBlock, label: display, targetUri: fileUri)
        }
        if lower.hasPrefix("mcp app:") {
            let appName = trimmedLabel.split(separator: ":", maxSplits: 1).dropFirst().first
                .map { String($0).trimmingCharacters(in: .whitespacesAndNewlines) } ?? ""
            return .scope(.mcpApp, label: appName.isEmpty ? "MCP App" : appName)
        }
        if let uri = fileUri, !uri.isEmpty {
            let base = jsonBasenameFromUri(uri)
            let rangeLabel = jsonFormatLineRangeLabel(base, startLine: startLine, endLine: endLine)
            let kind: ContextScopeKind = (startLine ?? 0) > 0 ? .fileLineRange : .textBlock
            return .scope(kind, label: rangeLabel, targetUri: uri)
        }
        if trimmedLabel.hasPrefix("file://") || (trimmedLabel.hasPrefix("/") && trimmedLabel.dropFirst().contains("/")) {
            let cleaned = trimmedLabel.components(separatedBy: "#").first?.components(separatedBy: ":").first ?? trimmedLabel
            let base = jsonBasenameFromUri(cleaned)
            let rangeLabel = jsonFormatLineRangeLabel(base, startLine: startLine, endLine: endLine)
            return .scope(.fileLineRange, label: rangeLabel, targetUri: trimmedLabel)
        }
        let fallback: String
        if !trimmedLabel.isEmpty {
            fallback = trimmedLabel
        } else if let firstLine = content?.trimmingCharacters(in: .whitespacesAndNewlines).components(separatedBy: .newlines).first, !firstLine.isEmpty {
            fallback = String(firstLine.prefix(40))
        } else {
            fallback = "Text block"
        }
        return .scope(.textBlock, label: fallback)
    }

    private static func decodeJSONContextScopeItem(_ innerItem: [String: JSONValue]) -> UserInputItem? {
        if let o = innerItem["file"]?.objectValue {
            let uri = nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue) ?? nonEmptyString(o["relativePath"]?.stringValue) ?? nonEmptyString(o["relative_path"]?.stringValue)
            let label = nonEmptyString(o["label"]?.stringValue) ?? uri.map(jsonBasenameFromUri) ?? "File"
            return .scope(.file, label: label, targetUri: uri)
        }
        if let o = innerItem["directory"]?.objectValue {
            let uri = nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue) ?? nonEmptyString(o["relativePath"]?.stringValue) ?? nonEmptyString(o["relative_path"]?.stringValue)
            let label = nonEmptyString(o["label"]?.stringValue) ?? uri.map(jsonBasenameFromUri) ?? "Folder"
            return .scope(.directory, label: label, targetUri: uri)
        }
        if let o = innerItem["repository"]?.objectValue {
            let repoInfo = (o["repoInfo"] ?? o["repo_info"])?.objectValue
            let repoName = nonEmptyString(repoInfo?["repoName"]?.stringValue) ?? nonEmptyString(repoInfo?["repo_name"]?.stringValue) ?? nonEmptyString(repoInfo?["name"]?.stringValue)
                ?? nonEmptyString(o["repoName"]?.stringValue) ?? nonEmptyString(o["repo_name"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue)
            let baseUrl = nonEmptyString(repoInfo?["baseGitUrl"]?.stringValue) ?? nonEmptyString(repoInfo?["base_git_url"]?.stringValue)
            let derivedUri: String? = (baseUrl != nil && repoName != nil) ? "\(baseUrl!.trimmingCharacters(in: CharacterSet(charactersIn: "/")))/\(repoName!)" : baseUrl
            let uri = derivedUri ?? nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue) ?? nonEmptyString(o["path"]?.stringValue)
            let label = repoName.map { ($0 as NSString).lastPathComponent }.flatMap { $0.isEmpty ? repoName : $0 } ?? uri.map(jsonBasenameFromUri) ?? "Repository"
            return .scope(.repository, label: label, targetUri: uri)
        }
        if let o = (innerItem["codeContext"] ?? innerItem["code_context"])?.objectValue {
            let uri = nonEmptyString(o["fileUri"]?.stringValue) ?? nonEmptyString(o["file_uri"]?.stringValue) ?? nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue)
            let label = nonEmptyString(o["nodeName"]?.stringValue) ?? nonEmptyString(o["node_name"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? uri.map(jsonBasenameFromUri) ?? "Code context"
            return .scope(.codeContext, label: label, targetUri: uri)
        }
        if let o = (innerItem["cciWithSubrange"] ?? innerItem["cci_with_subrange"])?.objectValue {
            let cci = o["cci"]?.objectValue
            let name = nonEmptyString(cci?["nodeName"]?.stringValue) ?? nonEmptyString(cci?["node_name"]?.stringValue) ?? nonEmptyString(cci?["name"]?.stringValue)
                ?? nonEmptyString(o["nodeName"]?.stringValue) ?? nonEmptyString(o["node_name"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? "Code range"
            let startLine = o["startLine"]?.intValue ?? o["start_line"]?.intValue
            let endLine = o["endLine"]?.intValue ?? o["end_line"]?.intValue
            return .scope(.cciWithSubrange, label: jsonFormatLineRangeLabel(name, startLine: startLine, endLine: endLine))
        }
        if let o = (innerItem["repositoryPath"] ?? innerItem["repository_path"])?.objectValue {
            let path = nonEmptyString(o["relativePath"]?.stringValue) ?? nonEmptyString(o["relative_path"]?.stringValue) ?? nonEmptyString(o["path"]?.stringValue) ?? nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue)
            return .scope(.repositoryPath, label: path.map(jsonBasenameFromUri) ?? "Repository path", targetUri: path)
        }
        if let o = innerItem["slack"]?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue) ?? nonEmptyString(o["permalink"]?.stringValue)
            let label = nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? nonEmptyString(o["channelName"]?.stringValue) ?? nonEmptyString(o["channel_name"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? "Slack"
            return .scope(.slack, label: label, targetUri: url)
        }
        if let o = innerItem["github"]?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue)
            let label = nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? url.map { UserPromptCapsuleParser.formatLinkDisplayLabel($0) } ?? "GitHub"
            return .scope(.github, label: label, targetUri: url)
        }
        if let o = (innerItem["fileLineRange"] ?? innerItem["file_line_range"])?.objectValue {
            let uri = nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue)
            let startLine = o["startLine"]?.intValue ?? o["start_line"]?.intValue
            let endLine = o["endLine"]?.intValue ?? o["end_line"]?.intValue
            let base = uri.map(jsonBasenameFromUri) ?? nonEmptyString(o["label"]?.stringValue) ?? "File"
            let label = jsonFormatLineRangeLabel(base, startLine: startLine, endLine: endLine)
            var target = uri
            if let u = uri, let s = startLine, s > 0, !u.contains("#L") {
                if let e = endLine, e > s { target = "\(u)#L\(s)-\(e)" } else { target = "\(u)#L\(s)" }
            }
            return .scope(.fileLineRange, label: label, targetUri: target)
        }
        if let o = (innerItem["textBlock"] ?? innerItem["text_block"])?.objectValue {
            let label = nonEmptyString(o["label"]?.stringValue)
            let displayLabel = nonEmptyString(o["displayLabel"]?.stringValue) ?? nonEmptyString(o["display_label"]?.stringValue)
            let content = nonEmptyString(o["content"]?.stringValue) ?? nonEmptyString(o["text"]?.stringValue)
            let rangeObj = (o["fileLineRange"] ?? o["file_line_range"])?.objectValue
            let fileUri = nonEmptyString(rangeObj?["absoluteUri"]?.stringValue) ?? nonEmptyString(rangeObj?["absolute_uri"]?.stringValue)
                ?? nonEmptyString(o["fileUri"]?.stringValue) ?? nonEmptyString(o["file_uri"]?.stringValue) ?? nonEmptyString(o["absoluteUri"]?.stringValue) ?? nonEmptyString(o["absolute_uri"]?.stringValue)
            let startLine = rangeObj?["startLine"]?.intValue ?? rangeObj?["start_line"]?.intValue ?? o["startLine"]?.intValue ?? o["start_line"]?.intValue
            let endLine = rangeObj?["endLine"]?.intValue ?? rangeObj?["end_line"]?.intValue ?? o["endLine"]?.intValue ?? o["end_line"]?.intValue
            let resolved = classifyJSONTextBlockScope(label: label, content: content, fileUri: fileUri, startLine: startLine, endLine: endLine)
            if let displayLabel, resolved.scopeKind == .mcpApp {
                return .scope(.mcpApp, label: displayLabel, targetUri: resolved.targetUri, secondaryLabel: resolved.secondaryLabel)
            }
            return resolved
        }
        if let o = innerItem["jira"]?.objectValue {
            let key = nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? nonEmptyString(o["key"]?.stringValue) ?? nonEmptyString(o["issueKey"]?.stringValue) ?? nonEmptyString(o["issue_key"]?.stringValue)
            let title = nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["summary"]?.stringValue)
            let url = nonEmptyString(o["url"]?.stringValue)
            return .scope(.jira, label: key ?? title ?? "Jira", targetUri: url, secondaryLabel: (key != nil && title != key) ? title : nil)
        }
        if let o = (innerItem["googleDrive"] ?? innerItem["google_drive"])?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue)
            let label = nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? url.map { UserPromptCapsuleParser.formatLinkDisplayLabel($0) } ?? "Google Drive"
            return .scope(.googleDrive, label: label, targetUri: url)
        }
        if let o = (innerItem["consoleLog"] ?? innerItem["console_log"])?.objectValue {
            let label = nonEmptyString(o["label"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? "Console log"
            return .scope(.consoleLog, label: label)
        }
        if let o = (innerItem["domElement"] ?? innerItem["dom_element"])?.objectValue {
            let label = nonEmptyString(o["label"]?.stringValue) ?? nonEmptyString(o["selector"]?.stringValue) ?? nonEmptyString(o["tagName"]?.stringValue) ?? nonEmptyString(o["tag_name"]?.stringValue) ?? "DOM element"
            return .scope(.domElement, label: label)
        }
        if let o = innerItem["recipe"]?.objectValue {
            let label = nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? nonEmptyString(o["id"]?.stringValue) ?? "Workflow"
            return .scope(.recipe, label: label, targetUri: nonEmptyString(o["uri"]?.stringValue))
        }
        if let o = innerItem["knowledge"]?.objectValue {
            let label = nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? nonEmptyString(o["documentId"]?.stringValue) ?? nonEmptyString(o["id"]?.stringValue) ?? "Knowledge"
            return .scope(.knowledge, label: label, targetUri: nonEmptyString(o["url"]?.stringValue) ?? nonEmptyString(o["uri"]?.stringValue))
        }
        if let o = innerItem["rule"]?.objectValue {
            let path = nonEmptyString(o["rulePath"]?.stringValue) ?? nonEmptyString(o["rule_path"]?.stringValue) ?? nonEmptyString(o["path"]?.stringValue)
            let label = nonEmptyString(o["ruleName"]?.stringValue) ?? nonEmptyString(o["rule_name"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? path.map(jsonBasenameFromUri) ?? "Rule"
            return .scope(.rule, label: label, targetUri: nonEmptyString(o["uri"]?.stringValue) ?? path)
        }
        if let o = (innerItem["mcpResource"] ?? innerItem["mcp_resource"])?.objectValue {
            let uri = nonEmptyString(o["uri"]?.stringValue)
            let label = nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? uri ?? "MCP resource"
            return .scope(.mcpResource, label: label, targetUri: uri)
        }
        if let o = (innerItem["browserPage"] ?? innerItem["browser_page"])?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue)
            let label = nonEmptyString(o["title"]?.stringValue) ?? url.map { UserPromptCapsuleParser.formatLinkDisplayLabel($0) } ?? "Browser page"
            return .scope(.browserPage, label: label, targetUri: url)
        }
        if let o = (innerItem["browserCodeBlock"] ?? innerItem["browser_code_block"])?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue)
            let label = nonEmptyString(o["label"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? "Browser code"
            return .scope(.browserCodeBlock, label: label, targetUri: url)
        }
        if let o = (innerItem["browserText"] ?? innerItem["browser_text"])?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue)
            let label = nonEmptyString(o["label"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? "Browser text"
            return .scope(.browserText, label: label, targetUri: url)
        }
        if let o = innerItem["conversation"]?.objectValue {
            let id = nonEmptyString(o["id"]?.stringValue) ?? nonEmptyString(o["cascadeId"]?.stringValue) ?? nonEmptyString(o["cascade_id"]?.stringValue)
            let title = nonEmptyString(o["title"]?.stringValue)
            return .scope(.conversation, label: title ?? id ?? "Conversation", targetUri: id.map { "conversation://\($0)" })
        }
        if let o = (innerItem["userActivity"] ?? innerItem["user_activity"])?.objectValue {
            let commit = nonEmptyString(o["commitHash"]?.stringValue) ?? nonEmptyString(o["commit_hash"]?.stringValue)
            let label = nonEmptyString(o["branch"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["label"]?.stringValue) ?? commit.map { String($0.prefix(7)) } ?? "current"
            return .scope(.userActivity, label: label, targetUri: nonEmptyString(o["id"]?.stringValue))
        }
        if let o = innerItem["terminal"]?.objectValue {
            let label = nonEmptyString(o["name"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["processId"]?.stringValue) ?? nonEmptyString(o["process_id"]?.stringValue) ?? "terminal"
            return .scope(.terminal, label: label)
        }
        if let o = (innerItem["mcpPrompt"] ?? innerItem["mcp_prompt"])?.objectValue {
            let server = nonEmptyString(o["serverName"]?.stringValue) ?? nonEmptyString(o["server_name"]?.stringValue)
            let name = nonEmptyString(o["name"]?.stringValue)
            let combined = (server != nil && name != nil) ? "mcp:\(server!):\(name!)" : name
            let label = nonEmptyString(o["title"]?.stringValue) ?? combined ?? "MCP prompt"
            return .scope(.mcpPrompt, label: label)
        }
        if let o = (innerItem["slashCommand"] ?? innerItem["slash_command"])?.objectValue {
            let info = o["info"]?.objectValue
            // The name comes first: it is what was picked and sent. The title may be other words.
            let name = nonEmptyString(info?["name"]?.stringValue) ?? nonEmptyString(info?["displayName"]?.stringValue) ?? nonEmptyString(info?["display_name"]?.stringValue)
                ?? nonEmptyString(o["name"]?.stringValue) ?? nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? "command"
            let sourceStr = nonEmptyString(info?["source"]?.stringValue) ?? nonEmptyString(info?["type"]?.stringValue) ?? nonEmptyString(info?["kind"]?.stringValue)
                ?? nonEmptyString(o["source"]?.stringValue) ?? nonEmptyString(o["type"]?.stringValue)
            let isSkill = (sourceStr?.localizedCaseInsensitiveContains("SKILL") == true)
                || info?["type"]?.intValue == 2
                || info?["isSkill"]?.boolValue == true || info?["is_skill"]?.boolValue == true
            let kind: ContextScopeKind = isSkill ? .skill : .slashCommand
            let display = isSkill
                ? (name.hasPrefix("/") ? String(name.dropFirst()) : name)
                : (name.hasPrefix("/") ? name : "/\(name)")
            let uri = nonEmptyString(info?["definitionPath"]?.stringValue) ?? nonEmptyString(info?["definition_path"]?.stringValue) ?? nonEmptyString(info?["uri"]?.stringValue) ?? nonEmptyString(o["uri"]?.stringValue)
            return .scope(kind, label: display, targetUri: uri)
        }
        if let o = (innerItem["dynamicContext"] ?? innerItem["dynamic_context"])?.objectValue {
            let rawLabel = nonEmptyString(o["itemLabel"]?.stringValue) ?? nonEmptyString(o["item_label"]?.stringValue) ?? nonEmptyString(o["itemValue"]?.stringValue) ?? nonEmptyString(o["item_value"]?.stringValue) ?? nonEmptyString(o["providerLabel"]?.stringValue) ?? nonEmptyString(o["provider_label"]?.stringValue)
                ?? nonEmptyString(o["label"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? "Context"
            let firstLine = rawLabel.components(separatedBy: .newlines).first?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            return .scope(.dynamicContext, label: firstLine.isEmpty ? "Context" : firstLine, targetUri: nonEmptyString(o["uri"]?.stringValue))
        }
        if let o = innerItem["link"]?.objectValue {
            let url = nonEmptyString(o["url"]?.stringValue)
            let label = nonEmptyString(o["displayLabel"]?.stringValue) ?? nonEmptyString(o["display_label"]?.stringValue) ?? nonEmptyString(o["label"]?.stringValue) ?? nonEmptyString(o["title"]?.stringValue) ?? url.map { UserPromptCapsuleParser.formatLinkDisplayLabel($0) } ?? "Link"
            return .scope(.link, label: label, targetUri: url)
        }
        if let o = innerItem["plugin"]?.objectValue {
            let id = nonEmptyString(o["id"]?.stringValue)
            let path = nonEmptyString(o["path"]?.stringValue)
            let label = nonEmptyString(o["displayName"]?.stringValue) ?? nonEmptyString(o["display_name"]?.stringValue) ?? nonEmptyString(o["name"]?.stringValue) ?? path.map(jsonBasenameFromUri) ?? id ?? "Plugin"
            return .scope(.plugin, label: label, targetUri: id.map { "customization://\($0)" } ?? path)
        }
        if let o = innerItem["mention"]?.objectValue {
            let uri = nonEmptyString(o["targetUri"]?.stringValue) ?? nonEmptyString(o["target_uri"]?.stringValue)
            guard let label = nonEmptyString(o["label"]?.stringValue) ?? uri.map(jsonBasenameFromUri) else { return nil }
            return .scope(.unknown, label: label, targetUri: uri)
        }
        if let o = (innerItem["codeQuote"] ?? innerItem["code_quote"])?.objectValue {
            let uri = nonEmptyString(o["uri"]?.stringValue)
            let label = nonEmptyString(o["label"]?.stringValue) ?? uri.map(jsonBasenameFromUri) ?? "Quote"
            return .scope(.quote, label: label, targetUri: uri)
        }
        return nil
    }
}
