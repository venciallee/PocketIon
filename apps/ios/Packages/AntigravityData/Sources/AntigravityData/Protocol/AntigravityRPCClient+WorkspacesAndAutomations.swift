import Foundation

/// Workspace/Project operations and Antigravity 2.0 native Automations sidecar RPCs.
extension AntigravityRPCClient {
    // MARK: - Workspace & Project Operations (`UE01`, `UE05`)

    public func getWorkspaceInfos(
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> [WorkspaceInfo] {
        try await getWorkspaceInfosInternal(
            instanceUuidOverride: instanceUuidOverride,
            originHostName: originHostName,
            timeoutInterval: timeoutInterval,
            allowTimeoutPoolResetRetry: true
        )
    }

    internal func getWorkspaceInfosInternal(
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        timeoutInterval: TimeInterval? = nil,
        allowTimeoutPoolResetRetry: Bool = true
    ) async throws -> [WorkspaceInfo] {
        let res = try await callUnaryJSONInternal(
            method: "GetWorkspaceInfos",
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval,
            allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry
        )
        let items = res["workspaces"]?.arrayValue ?? res["workspaceInfos"]?.arrayValue ?? []
        return items.compactMap { item -> WorkspaceInfo? in
            guard let obj = item.objectValue else { return nil }
            guard let rawUri = obj["workspaceUri"]?.stringValue
                ?? obj["workspaceFolderAbsoluteUri"]?.stringValue else { return nil }
            if AntigravityCloudDetector.isGenericContainerURI(rawUri)
                || AntigravityCloudDetector.isPlaygroundScratchURI(rawUri) {
                return nil
            }
            let sourceHint = [obj["runtime"]?.stringValue, obj["source"]?.stringValue]
                .compactMap { $0 }
                .joined(separator: " ")
            let isCloud = (obj["isCloud"]?.boolValue ?? false)
                || AntigravityCloudDetector.isCloudWorkspaceURI(rawUri, sourceHint: sourceHint)
            let uri = AntigravityCloudDetector.normalizeWorkspaceURI(rawUri, isCloud: isCloud)
            guard !uri.isEmpty else { return nil }
            let fallbackName: String
            if uri.hasPrefix("cloud://") {
                let tail = uri.replacingOccurrences(of: "cloud://", with: "").trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                fallbackName = (tail as NSString).lastPathComponent.isEmpty ? tail : (tail as NSString).lastPathComponent
            } else if uri.contains("://"), let parsedURL = URL(string: uri), !parsedURL.lastPathComponent.isEmpty {
                fallbackName = parsedURL.lastPathComponent
            } else {
                fallbackName = (uri.replacingOccurrences(of: "file://", with: "") as NSString).lastPathComponent
            }
            let name = obj["displayName"]?.stringValue ?? fallbackName
            guard !AntigravityCloudDetector.isNoProjectSlug(name) else { return nil }
            let branch = obj["activeBranch"]?.stringValue ?? obj["gitBranch"]?.stringValue ?? ""
            let files = obj["indexedFiles"]?.arrayValue?.compactMap(\.stringValue) ?? []
            let rawLocalProjectId: String? = [
                obj["localProjectId"]?.stringValue,
                obj["projectId"]?.stringValue,
                obj["project_id"]?.stringValue
            ].compactMap(Self.nonEmptyString).first.flatMap { pid in
                pid.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) == .orderedSame ? nil : pid
            }
            return WorkspaceInfo(
                workspaceUri: uri,
                displayName: name,
                activeBranch: branch,
                indexedFiles: files,
                isCloud: isCloud,
                localProjectId: isCloud ? nil : rawLocalProjectId,
                originInstanceUuid: instanceUuidOverride ?? resolvedInstanceUuid,
                originHostName: isCloud ? "Antigravity" : originHostName
            )
        }
    }

    /// Fetches repository branch listings on demand via `exa.language_server_pb.LanguageServerService/GetRepoInfos`.
    public func getRepoInfos(
        repoUris: [String],
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> [RepoBranchesSnapshot] {
        var cleanUris: [String] = []
        var seen = Set<String>()
        for raw in repoUris {
            let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty,
                  !AntigravityCloudDetector.isCloudWorkspaceURI(trimmed),
                  seen.insert(trimmed).inserted else {
                continue
            }
            cleanUris.append(trimmed)
        }
        guard !cleanUris.isEmpty else { return [] }
        let res = try await callUnaryJSON(
            method: "GetRepoInfos",
            body: ["repoUris": .array(cleanUris.map { .string($0) })],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval
        )
        let fetchedAt = Date()
        let repos = res["repos"]?.arrayValue ?? []
        return repos.compactMap { item -> RepoBranchesSnapshot? in
            guard let obj = item.objectValue else { return nil }
            let rawRepoUri = (obj["repoUri"]?.stringValue
                ?? obj["repo_uri"]?.stringValue
                ?? cleanUris.first)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let repoPath = (obj["repoPath"]?.stringValue ?? obj["repo_path"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let normalizedUri: String
            if !rawRepoUri.isEmpty {
                normalizedUri = AntigravityCloudDetector.normalizeWorkspaceURI(rawRepoUri, isCloud: false)
            } else if !repoPath.isEmpty {
                normalizedUri = AntigravityCloudDetector.normalizeWorkspaceURI("file://\(repoPath)", isCloud: false)
            } else {
                return nil
            }
            let repoName = (obj["name"]?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let headCommit = [obj["headCommit"]?.stringValue, obj["head_commit"]?.stringValue]
                .compactMap(Self.nonEmptyString)
                .first
            let branchItems = obj["branches"]?.arrayValue ?? []
            let branches: [RepoBranchInfo] = branchItems.compactMap { branchVal -> RepoBranchInfo? in
                guard let bObj = branchVal.objectValue,
                      let name = bObj["name"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !name.isEmpty else {
                    return nil
                }
                let isCurrent = bObj["isCurrentBranch"]?.boolValue
                    ?? bObj["is_current_branch"]?.boolValue
                    ?? false
                let worktreePath = [bObj["worktreePath"]?.stringValue, bObj["worktree_path"]?.stringValue]
                    .compactMap(Self.nonEmptyString)
                    .first
                let ageLabel = [bObj["lastCommitAgeLabel"]?.stringValue, bObj["last_commit_age_label"]?.stringValue]
                    .compactMap(Self.nonEmptyString)
                    .first
                return RepoBranchInfo(
                    name: name,
                    isCurrentBranch: isCurrent,
                    worktreePath: worktreePath,
                    lastCommitAgeLabel: ageLabel
                )
            }
            return RepoBranchesSnapshot(
                repoUri: normalizedUri,
                repoPath: repoPath,
                repoName: repoName,
                branches: branches,
                headCommit: headCommit,
                fetchedAt: fetchedAt
            )
        }
    }

    /// Creates an isolated Git worktree from `baseBranchName` via `exa.language_server_pb.LanguageServerService/CreateWorktree`.
    public func createWorktree(
        repoUri: String,
        baseBranchName: String,
        repoPath: String? = nil,
        worktreeName: String? = nil,
        promptText: String? = nil,
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> CreateWorktreeResult {
        let cleanUri = repoUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanUri.isEmpty else {
            throw AntigravityRPCError.httpError(statusCode: 400, body: "Missing repository URI for CreateWorktree.")
        }
        let cleanBranch = baseBranchName.trimmingCharacters(in: .whitespacesAndNewlines)
        var body: [String: JSONValue] = [
            "repoUri": .string(cleanUri)
        ]
        let derivedPath: String? = {
            if let explicit = repoPath?.trimmingCharacters(in: .whitespacesAndNewlines), !explicit.isEmpty {
                return explicit
            }
            if cleanUri.hasPrefix("file://"), let url = URL(string: cleanUri), !url.path.isEmpty {
                return url.path
            }
            let stripped = cleanUri.replacingOccurrences(of: "file://", with: "")
            return stripped.isEmpty ? nil : stripped
        }()
        if let derivedPath {
            body["repoPath"] = .string(derivedPath)
        }
        if !cleanBranch.isEmpty {
            body["baseBranchName"] = .string(cleanBranch)
        }
        if let cleanWorktreeName = worktreeName?.trimmingCharacters(in: .whitespacesAndNewlines), !cleanWorktreeName.isEmpty {
            body["worktreeName"] = .string(cleanWorktreeName)
        }
        if let cleanPrompt = promptText?.trimmingCharacters(in: .whitespacesAndNewlines), !cleanPrompt.isEmpty {
            body["items"] = .array([.object(["text": .string(cleanPrompt)])])
        }
        let res = try await callUnaryJSON(
            method: "CreateWorktree",
            body: body,
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval,
            // Safety by default: never silently strip `baseBranchName` or `repoUri`.
            allowStripUnknownFields: false
        )
        let dirUri = [res["worktreeDirUri"]?.stringValue, res["worktree_dir_uri"]?.stringValue]
            .compactMap(Self.nonEmptyString)
            .first ?? ""
        guard !dirUri.isEmpty else {
            throw AntigravityRPCError.httpError(statusCode: 502, body: "The host did not return a worktree directory URI.")
        }
        let createdName = [res["worktreeName"]?.stringValue, res["worktree_name"]?.stringValue]
            .compactMap(Self.nonEmptyString)
            .first ?? ""
        return CreateWorktreeResult(
            worktreeDirUri: AntigravityCloudDetector.normalizeWorkspaceURI(dirUri, isCloud: false),
            worktreeName: createdName
        )
    }

    public func createProjectWorkspace(draft: NewProjectDraft) async throws -> ProjectWorkspace {
        let isCloud = draft.runsOn == .cloud
        let slug = draft.resolvedProjectName()
        let effectiveGithubRepo: GitHubRepoItem? = {
            guard isCloud else { return nil }
            if draft.source == .noResource || draft.source == .driveFolder { return nil }
            return draft.selectedRepo
        }()
        let effectiveDriveLinks: [String] = {
            guard isCloud else { return [] }
            if draft.source == .noResource { return [] }
            if draft.source == .githubRepo && draft.driveResourceLinks.isEmpty { return [] }
            return draft.driveResourceLinks
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
        }()
        let repoName = effectiveGithubRepo?.fullName ?? slug
        if channel == .cloudRelay && isCloud {
            let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
            let newProjectId = UUID().uuidString.lowercased()
            if !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("CreateProject") {
                let startTs = Date()
                let reqBytes = DirectOnePlatformCodec.encodeCreateProjectRequest(
                    projectId: newProjectId,
                    title: slug,
                    setupScript: draft.envSetupScript,
                    githubRepoFullName: effectiveGithubRepo?.fullName,
                    driveLinks: effectiveDriveLinks
                )
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "CreateProject",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0
                )
                switch res {
                case .ok(let payload):
                    let decoded = DirectOnePlatformCodec.decodeCreateProjectResponse(payload)
                    let finalId = decoded?.id ?? newProjectId
                    let finalName = decoded?.name ?? slug
                    let cloudUri = decoded?.workspaceUri ?? "cloud://\(repoName)"
                    let created = ProjectWorkspace(
                        id: finalId,
                        name: finalName,
                        pathDisplay: cloudUri,
                        workspaceUri: cloudUri,
                        runtime: .cloud,
                        hostName: "Antigravity",
                        activeBranch: decoded?.activeBranch ?? effectiveGithubRepo?.defaultBranch ?? "main",
                        cloudProjectId: finalId,
                        originInstanceUuid: nil
                    )
                    cachedCloudProjectsById[finalId] = created
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProject(directCloud) create OK id=\(String(finalId.prefix(24))) t=\(ms)ms")
                    return created
                case .notFound(let detail):
                    if !allowDesktopFallback {
                        throw makeDirectCloudRPCError(operation: "create project", reason: detail)
                    }
                case .unavailable(let reason):
                    if !allowDesktopFallback {
                        throw makeDirectCloudRPCError(
                            operation: "create project",
                            reason: reason,
                            timedOut: reason == "timeout"
                        )
                    }
                }
            } else if !allowDesktopFallback {
                throw makeDirectCloudRPCError(operation: "create project", reason: "disabled")
            }

            var projectObj: [String: JSONValue] = [
                "id": .string(newProjectId),
                "name": .string(slug),
                "backendType": .string("BACKEND_TYPE_REMOTE_AICODE")
            ]
            var resourceEntries: [JSONValue] = []
            if let repo = effectiveGithubRepo {
                resourceEntries.append(
                    .object([
                        "remoteResource": .object([
                            "type": .string("github"),
                            "name": .string(repo.fullName),
                            "displayName": .string(repo.fullName)
                        ])
                    ])
                )
            }
            for link in effectiveDriveLinks {
                resourceEntries.append(
                    .object([
                        "remoteResource": .object([
                            "type": .string("google_drive"),
                            "name": .string(link),
                            "displayName": .string(link)
                        ])
                    ])
                )
            }
            if !resourceEntries.isEmpty {
                projectObj["projectResources"] = .object(["resources": .array(resourceEntries)])
            }
            if !draft.envSetupScript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                projectObj["envSetupScript"] = .string(draft.envSetupScript)
            }
            let res = try await callUnaryJSON(
                method: "CreateProject",
                body: [
                    "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                    "project": .object(projectObj)
                ]
            )
            let returnedProj = res["project"]?.objectValue
            let finalId = Self.nonEmptyString(returnedProj?["id"]?.stringValue) ?? newProjectId
            let finalName = Self.nonEmptyString(returnedProj?["name"]?.stringValue) ?? slug
            let cloudUri = "cloud://\(repoName)"
            let created = ProjectWorkspace(
                id: finalId,
                name: finalName,
                pathDisplay: cloudUri,
                workspaceUri: cloudUri,
                runtime: .cloud,
                hostName: "Antigravity",
                activeBranch: effectiveGithubRepo?.defaultBranch ?? "main",
                cloudProjectId: finalId,
                originInstanceUuid: resolvedInstanceUuid
            )
            cachedCloudProjectsById[finalId] = created
            return created
        }

        let targetInstanceOverride: String? = isCloud
            ? nil
            : Self.nonEmptyString(draft.targetHostId)
        let resolvedHostName: String = {
            if isCloud { return "Antigravity" }
            let explicit = draft.targetHostName.trimmingCharacters(in: .whitespacesAndNewlines)
            return explicit.isEmpty ? (targetHostName.isEmpty ? initialHostName : targetHostName) : explicit
        }()
        let trimmedFolder = isCloud ? "" : draft.localFolderPath.trimmingCharacters(in: .whitespacesAndNewlines)
        let folderUri: String? = (!isCloud && !trimmedFolder.isEmpty)
            ? RemoteFolderPathUtils.pathToFileUri(trimmedFolder)
            : nil

        // Real Antigravity Desktop LanguageServerService uses `CreateProject` (`BACKEND_TYPE_LOCAL`).
        // Try it first and fall back to Companion Bridge `CreateProjectWorkspace` only on 404/501/unimplemented.
        if !isCloud {
            let newProjectId = UUID().uuidString.lowercased()
            var projectObj: [String: JSONValue] = [
                "id": .string(newProjectId),
                "name": .string(slug),
                "backendType": .string("BACKEND_TYPE_LOCAL")
            ]
            if let folderUri {
                projectObj["projectResources"] = .object([
                    "resources": .array([
                        .object(["folderUri": .string(folderUri)])
                    ])
                ])
            }
            do {
                let res = try await callUnaryJSON(
                    method: "CreateProject",
                    body: [
                        "backend": .string("BACKEND_TYPE_LOCAL"),
                        "project": .object(projectObj)
                    ],
                    instanceUuidOverride: targetInstanceOverride
                )
                let returnedProj = res["project"]?.objectValue
                let finalId = Self.nonEmptyString(returnedProj?["id"]?.stringValue) ?? newProjectId
                let finalName = Self.nonEmptyString(returnedProj?["name"]?.stringValue) ?? slug
                let resolvedUri = folderUri ?? draft.resolvedLocalWorkspaceURI(slug: slug)
                let resolvedPath = !trimmedFolder.isEmpty
                    ? RemoteFolderPathUtils.fileUriToPath(resolvedUri)
                    : draft.resolvedLocalPathDisplay(slug: slug)
                return ProjectWorkspace(
                    id: finalId,
                    name: finalName,
                    pathDisplay: resolvedPath,
                    workspaceUri: resolvedUri,
                    runtime: draft.runsOn,
                    hostName: resolvedHostName,
                    activeBranch: "main",
                    localProjectId: finalId,
                    originInstanceUuid: targetInstanceOverride ?? resolvedInstanceUuid
                )
            } catch {
                if !Self.isMethodUnimplementedError(error) {
                    throw error
                }
            }
        }

        var body: [String: JSONValue] = [
            "name": .string(slug),
            "runtime": .string(isCloud ? "cloud" : "local")
        ]
        if isCloud {
            body["source"] = .string(draft.source.rawValue)
            body["repository"] = .string(repoName)
            if !effectiveDriveLinks.isEmpty {
                body["googleDriveLinks"] = .array(effectiveDriveLinks.map(JSONValue.string))
            }
            if !draft.uploadedFilePaths.isEmpty {
                body["uploadedFilePaths"] = .array(draft.uploadedFilePaths.map(JSONValue.string))
            }
            if !draft.envSetupScript.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                body["envSetupScript"] = .string(draft.envSetupScript)
            }
        } else {
            if !trimmedFolder.isEmpty {
                body["folderPath"] = .string(trimmedFolder)
            }
        }
        let res = try await callUnaryJSON(
            method: "CreateProjectWorkspace",
            body: body,
            instanceUuidOverride: targetInstanceOverride
        )
        let workspaceUri = res["workspaceUri"]?.stringValue
            ?? (isCloud ? "cloud://\(repoName)" : (folderUri ?? draft.resolvedLocalWorkspaceURI(slug: slug)))
        return ProjectWorkspace(
            id: slug,
            name: slug,
            pathDisplay: isCloud ? "cloud://\(repoName)" : draft.resolvedLocalPathDisplay(slug: slug),
            workspaceUri: workspaceUri,
            runtime: draft.runsOn,
            hostName: resolvedHostName,
            activeBranch: effectiveGithubRepo?.defaultBranch ?? "main",
            originInstanceUuid: isCloud ? nil : (targetInstanceOverride ?? resolvedInstanceUuid)
        )
    }

    // MARK: - Remote Directory Browser RPCs (`GetLocalUserInfo`, `ReadDir`, `StatUri`, `CreateDirectory`)

    /// Queries the target desktop host's home directory via `LanguageServerService/GetLocalUserInfo`.
    /// Returns `nil` when unimplemented so callers can gracefully fall back to `/`.
    public func fetchRemoteHomeDirectory(instanceUuidOverride: String? = nil) async throws -> String? {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        do {
            let res = try await callUnaryJSON(
                method: "GetLocalUserInfo",
                body: [:],
                instanceUuidOverride: targetUuid,
                timeoutInterval: 8.0
            )
            let rawUri = Self.nonEmptyString(res["homeDirUri"]?.stringValue)
                ?? Self.nonEmptyString(res["home_dir_uri"]?.stringValue)
            return rawUri.map { RemoteFolderPathUtils.fileUriToPath($0) }
        } catch {
            if Self.isMethodUnimplementedError(error) {
                return nil
            }
            throw error
        }
    }

    /// Lists immediate subdirectories of `pathOrUri` on the target desktop host via `LanguageServerService/ReadDir`.
    /// Mirrors Antigravity Browser's `InteractiveFolderPicker` (directories only, excluding `.`, `..`, and self).
    public func readRemoteDirectory(
        pathOrUri: String,
        instanceUuidOverride: String? = nil
    ) async throws -> [RemoteDirectoryEntry] {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        let res = try await callUnaryJSON(
            method: "ReadDir",
            body: [
                "uri": .string(requestUri),
                "userInitiated": .bool(true)
            ],
            instanceUuidOverride: targetUuid,
            timeoutInterval: 10.0
        )
        let entries = res["entries"]?.arrayValue ?? []
        let mapped: [RemoteDirectoryEntry] = entries.compactMap { elem in
            guard let obj = elem.objectValue else { return nil }
            let rawType = obj["fileType"] ?? obj["file_type"]
            guard Self.isDirectoryFileType(rawType) else { return nil }
            guard let entryUri = Self.nonEmptyString(obj["uri"]?.stringValue) else { return nil }
            let entryPath = RemoteFolderPathUtils.fileUriToPath(entryUri)
            let entryName = RemoteFolderPathUtils.basename(of: entryUri)
            guard !entryName.isEmpty, entryName != ".", entryName != "..", entryPath != normalizedPath else {
                return nil
            }
            return RemoteDirectoryEntry(
                uri: entryUri,
                path: entryPath,
                name: entryName,
                isDirectory: true
            )
        }
        return mapped.sorted { lhs, rhs in
            if lhs.isHidden != rhs.isHidden {
                return !lhs.isHidden
            }
            return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
        }
    }

    /// Checks whether `pathOrUri` exists and is a directory on the target desktop host via `LanguageServerService/StatUri`.
    public func resolveRemotePathStat(
        pathOrUri: String,
        instanceUuidOverride: String? = nil
    ) async throws -> RemotePathStat {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        do {
            let res = try await callUnaryJSON(
                method: "StatUri",
                body: [
                    "uri": .string(requestUri),
                    "userInitiated": .bool(true)
                ],
                instanceUuidOverride: targetUuid,
                timeoutInterval: 8.0
            )
            let rawType = res["fileType"] ?? res["file_type"]
            let returnedUri = Self.nonEmptyString(res["normalizedUri"]?.stringValue)
                ?? Self.nonEmptyString(res["normalized_uri"]?.stringValue)
                ?? requestUri
            return RemotePathStat(
                exists: true,
                isDirectory: Self.isDirectoryFileType(rawType),
                normalizedUri: returnedUri,
                path: RemoteFolderPathUtils.fileUriToPath(returnedUri)
            )
        } catch {
            if Self.isMissingFilesystemPathError(error) {
                return RemotePathStat(
                    exists: false,
                    isDirectory: false,
                    normalizedUri: requestUri,
                    path: normalizedPath
                )
            }
            throw error
        }
    }

    /// Creates a new directory on the target desktop host via `LanguageServerService/CreateDirectory`.
    public func createRemoteDirectory(
        pathOrUri: String,
        instanceUuidOverride: String? = nil
    ) async throws -> String {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let normalizedPath = RemoteFolderPathUtils.fileUriToPath(pathOrUri)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(normalizedPath)
        _ = try await callUnaryJSON(
            method: "CreateDirectory",
            body: ["uri": .string(requestUri)],
            instanceUuidOverride: targetUuid,
            timeoutInterval: 10.0
        )
        return normalizedPath
    }

    internal static func isDirectoryFileType(_ value: JSONValue?) -> Bool {
        guard let value else { return false }
        if let intVal = value.intValue {
            return intVal == 2
        }
        if let strVal = value.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
            return strVal == "2" || strVal == "FILE_TYPE_DIRECTORY" || strVal == "DIRECTORY"
        }
        return false
    }

    internal static func isMissingFilesystemPathError(_ error: Error) -> Bool {
        if case let AntigravityRPCError.httpError(code, body) = error {
            if ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body) {
                return false
            }
            let lower = body.lowercased()
            return lower.contains("not_found")
                || lower.contains("no such file")
                || lower.contains("enoent")
                || lower.contains("does not exist")
                || lower.contains("cannot find the path")
                || lower.contains("cannot find the file")
        }
        let lower = error.localizedDescription.lowercased()
        if lower.contains("unimplemented") || lower.contains("unknown method") || lower.contains("method not found") {
            return false
        }
        return lower.contains("not_found")
            || lower.contains("no such file")
            || lower.contains("enoent")
            || lower.contains("does not exist")
            || lower.contains("cannot find the path")
            || lower.contains("cannot find the file")
    }

    public func openWorkspaceInFinder(workspaceUri: String) async throws {
        _ = try await callUnaryJSON(
            method: "OpenWorkspaceInFinder",
            body: ["workspaceUri": .string(workspaceUri)]
        )
    }


    // MARK: - Automations RPC (`UE06` — Native Antigravity 2.0 Sidecars)

    internal static func isMethodUnimplementedError(_ error: Error) -> Bool {
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        return ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body)
    }

    public static func parseInt64Millis(_ value: JSONValue?) -> Int64? {
        guard let value else { return nil }
        switch value {
        case .int(let i):
            return Int64(i)
        case .double(let d):
            return Int64(d)
        case .string(let s):
            return Int64(s.trimmingCharacters(in: .whitespacesAndNewlines))
        default:
            return nil
        }
    }

    internal static func normalizeSidecarStatus(_ value: JSONValue?) -> String {
        guard let value else { return "UNSPECIFIED" }
        if let raw = value.stringValue?.uppercased() {
            if raw.contains("RUNNING") { return "RUNNING" }
            if raw.contains("STOPPED") { return "STOPPED" }
            if raw.contains("ERROR") { return "ERRORED" }
            if raw.contains("BACKOFF") { return "BACKOFF" }
            if raw.contains("STARTING") { return "STARTING" }
            return raw
        }
        if let code = value.intValue {
            switch code {
            case 1: return "RUNNING"
            case 2: return "STOPPED"
            case 3: return "ERRORED"
            case 4: return "BACKOFF"
            case 5: return "STARTING"
            default: return "UNSPECIFIED"
            }
        }
        return "UNSPECIFIED"
    }

    internal static func normalizeLocalWorkspaceUriKey(_ rawUri: String) -> String {
        let trimmed = rawUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return "" }
        let withScheme = trimmed.hasPrefix("/") ? "file://\(trimmed)" : trimmed
        if AntigravityCloudDetector.isCloudWorkspaceURI(withScheme)
            || AntigravityCloudDetector.isGenericContainerURI(withScheme)
            || AntigravityCloudDetector.isPlaygroundScratchURI(withScheme) {
            return ""
        }
        let decoded = (withScheme.removingPercentEncoding ?? withScheme)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        return decoded.lowercased()
    }

    internal static func extractLocalWorkspaceBasename(_ normalizedUri: String) -> String {
        let clean = normalizedUri
            .replacingOccurrences(of: "file://", with: "")
            .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        let base = (clean as NSString).lastPathComponent.trimmingCharacters(in: .whitespacesAndNewlines)
        return (!base.isEmpty && !AntigravityCloudDetector.isNoProjectSlug(base)) ? base : ""
    }

    internal static func extractLocalProjectFolderUri(from projObj: [String: JSONValue]) -> String? {
        if projObj["isCloud"]?.boolValue == true || projObj["cloud"]?.boolValue == true {
            return nil
        }
        for metaKey in ["runtime", "environment", "executionEnvironment", "hostType", "projectType", "target"] {
            let v = (projObj[metaKey]?.stringValue ?? "").lowercased()
            if !v.isEmpty && ["cloud", "remote", "jetski", "vm", "github"].contains(where: { v.contains($0) }) {
                return nil
            }
        }
        let resources: [JSONValue] = projObj["projectResources"]?.objectValue?["resources"]?.arrayValue
            ?? projObj["projectResources"]?.arrayValue
            ?? projObj["resources"]?.arrayValue
            ?? []
        for entry in resources {
            guard let resObj = entry.objectValue else { continue }
            guard let folderObj = resObj["gitFolder"]?.objectValue
                ?? resObj["localFolder"]?.objectValue
                ?? resObj["workspaceFolder"]?.objectValue else {
                continue
            }
            let candidate = [
                folderObj["folderUri"]?.stringValue,
                folderObj["workspaceUri"]?.stringValue,
                folderObj["path"]?.stringValue
            ].compactMap(Self.nonEmptyString).first
            if let candidate {
                let normalized = normalizeLocalWorkspaceUriKey(candidate)
                if !normalized.isEmpty {
                    return normalized
                }
            }
        }
        let topLevel = [
            projObj["folderUri"]?.stringValue,
            projObj["workspaceUri"]?.stringValue,
            projObj["path"]?.stringValue
        ].compactMap(Self.nonEmptyString).first
        if let topLevel {
            let normalized = normalizeLocalWorkspaceUriKey(topLevel)
            if !normalized.isEmpty {
                return normalized
            }
        }
        return nil
    }

    internal func recordObservedLocalProjects(
        workspaces: [WorkspaceInfo],
        summaries: [CascadeSummary],
        defaultInstanceUuid: String? = nil
    ) {
        for s in summaries where !s.isCloud {
            guard let pid = Self.nonEmptyString(s.localProjectId),
                  pid.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame else {
                continue
            }
            let normUri = Self.normalizeLocalWorkspaceUriKey(s.workspaceUri)
            guard !normUri.isEmpty else { continue }
            let hostKey = capabilityHostKey(for: s.originInstanceUuid ?? defaultInstanceUuid)
            let uriKey = "\(hostKey)|\(normUri)"
            if let prevDate = observedLocalProjectUpdatedAtByHostAndUri[uriKey], s.updatedAt < prevDate {
                continue
            }
            cachedLocalProjectIdByHostAndUri[uriKey] = pid
            observedLocalProjectUpdatedAtByHostAndUri[uriKey] = s.updatedAt
            let base = Self.extractLocalWorkspaceBasename(normUri)
            if !base.isEmpty {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] = pid
            }
        }
        for ws in workspaces where !ws.isCloud {
            guard let pid = Self.nonEmptyString(ws.localProjectId),
                  pid.caseInsensitiveCompare(DirectOnePlatformCodec.standaloneProjectId) != .orderedSame else {
                continue
            }
            let normUri = Self.normalizeLocalWorkspaceUriKey(ws.workspaceUri)
            guard !normUri.isEmpty else { continue }
            let hostKey = capabilityHostKey(for: ws.originInstanceUuid ?? defaultInstanceUuid)
            let uriKey = "\(hostKey)|\(normUri)"
            if cachedLocalProjectIdByHostAndUri[uriKey] == nil {
                cachedLocalProjectIdByHostAndUri[uriKey] = pid
            }
            let base = Self.extractLocalWorkspaceBasename(normUri)
            if !base.isEmpty && cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] == nil {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] = pid
            }
        }
    }

    internal func enrichLocalWorkspacesFromCache(
        _ workspaces: [WorkspaceInfo],
        defaultInstanceUuid: String? = nil
    ) -> [WorkspaceInfo] {
        workspaces.map { ws in
            guard !ws.isCloud, (ws.localProjectId ?? "").isEmpty else { return ws }
            let normUri = Self.normalizeLocalWorkspaceUriKey(ws.workspaceUri)
            guard !normUri.isEmpty else { return ws }
            let hostKey = capabilityHostKey(for: ws.originInstanceUuid ?? defaultInstanceUuid)
            let base = Self.extractLocalWorkspaceBasename(normUri)
            let lowerName = ws.displayName.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            let matched = cachedLocalProjectIdByHostAndUri["\(hostKey)|\(normUri)"]
                ?? (!base.isEmpty ? cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] : nil)
                ?? (!lowerName.isEmpty ? cachedLocalProjectIdByHostAndName["\(hostKey)|\(lowerName)"] : nil)
            guard let matched else { return ws }
            var copy = ws
            copy.localProjectId = matched
            return copy
        }
    }

    internal func evictLocalProjectId(_ projectId: String, instanceUuidOverride: String? = nil) {
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let prefix = "\(hostKey)|"
        cachedLocalProjectIdByHostAndUri = cachedLocalProjectIdByHostAndUri.filter { key, value in
            !(key.hasPrefix(prefix) && value == projectId)
        }
        cachedLocalProjectIdByHostAndName = cachedLocalProjectIdByHostAndName.filter { key, value in
            !(key.hasPrefix(prefix) && value == projectId)
        }
        lastLocalProjectFetchAtByHost.removeValue(forKey: hostKey)
    }

    internal func resolveLocalProjectIdForWorkspace(
        _ workspaceUri: String,
        instanceUuidOverride: String? = nil
    ) async -> String? {
        let normUri = Self.normalizeLocalWorkspaceUriKey(workspaceUri)
        guard !normUri.isEmpty else { return nil }
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let uriKey = "\(hostKey)|\(normUri)"
        let base = Self.extractLocalWorkspaceBasename(normUri)
        let nameKey = !base.isEmpty ? "\(hostKey)|\(base)" : nil

        let hasAuthoritativeIndex = lastLocalProjectFetchAtByHost[hostKey].map {
            Date().timeIntervalSince($0) < 30.0
        } ?? false
        if hasAuthoritativeIndex,
           let cachedExact = cachedLocalProjectIdByHostAndUri[uriKey],
           !cachedExact.isEmpty {
            return cachedExact
        }

        await ensureLocalProjectIndex(
            instanceUuidOverride: instanceUuidOverride,
            forceRefresh: false,
            timeoutInterval: 6.0
        )
        return cachedLocalProjectIdByHostAndUri[uriKey]
            ?? (nameKey.flatMap { cachedLocalProjectIdByHostAndName[$0] })
    }

    /// Refreshes local Antigravity Desktop `Project.id <-> Project.name <-> folderUri` mapping via
    /// `ListProjects({})` + bounded-parallel `ReadProject`.
    internal func ensureLocalProjectIndex(
        instanceUuidOverride: String? = nil,
        forceRefresh: Bool = false,
        timeoutInterval: TimeInterval = 6.0,
        applyBudgetCooldown: Bool = false
    ) async {
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        if let profile = capabilityProfilesByHost[hostKey],
           profile.isMethodKnownUnsupported("ListProjects") {
            return
        }
        let isRelayChannel = (channel == .cloudRelay)
        if isRelayChannel && applyBudgetCooldown && !forceRefresh && isWeakNetworkLink() {
            return
        }
        let hostFreshSeconds: TimeInterval = isRelayChannel ? 60.0 : 30.0
        if !forceRefresh,
           let lastHost = lastLocalProjectFetchAtByHost[hostKey],
           Date().timeIntervalSince(lastHost) < hostFreshSeconds {
            return
        }
        if !forceRefresh,
           applyBudgetCooldown,
           let lastAttempt = lastLocalProjectBudgetAttemptAtByHost[hostKey],
           Date().timeIntervalSince(lastAttempt) < (isRelayChannel ? 60.0 : 20.0) {
            return
        }
        if !forceRefresh,
           instanceUuidOverride == nil,
           let last = lastLocalProjectFetchAt,
           lastLocalProjectFetchAtByHost[hostKey] != nil,
           Date().timeIntervalSince(last) < hostFreshSeconds,
           !cachedLocalProjectNameById.isEmpty {
            return
        }
        if applyBudgetCooldown {
            lastLocalProjectBudgetAttemptAtByHost[hostKey] = Date()
        }
        let effectiveTimeout = isRelayChannel ? max(timeoutInterval, 5.0) : timeoutInterval
        guard let listResp = try? await callUnaryJSON(
            method: "ListProjects",
            body: [:],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: effectiveTimeout
        ) else {
            if applyBudgetCooldown {
                lastLocalProjectBudgetAttemptAtByHost[hostKey] = Date()
            }
            return
        }
        let ids = (listResp["projectIds"] ?? listResp["project_ids"])?.arrayValue?.compactMap(\.stringValue).filter({
            !$0.isEmpty && !AntigravityCloudDetector.isNoProjectSlug($0)
        }) ?? []
        guard !ids.isEmpty else {
            lastLocalProjectFetchAtByHost[hostKey] = Date()
            return
        }

        struct ResolvedLocalProject: Sendable {
            let id: String
            let name: String
            let normalizedFolderUri: String?
            let updatedAt: Date
        }

        let targetIds = Array(ids.prefix(64))
        let batchSize = isRelayChannel ? 2 : 4
        var idx = 0
        var resolvedEntries: [ResolvedLocalProject] = []
        while idx < targetIds.count {
            let batch = Array(targetIds[idx..<min(idx + batchSize, targetIds.count)])
            idx += batchSize
            let resolvedBatch: [ResolvedLocalProject] = await withTaskGroup(of: ResolvedLocalProject?.self) { group in
                for pid in batch {
                    group.addTask {
                        guard let readResp = try? await self.callUnaryJSON(
                            method: "ReadProject",
                            body: ["id": .string(pid)],
                            instanceUuidOverride: instanceUuidOverride,
                            timeoutInterval: effectiveTimeout
                        ),
                        let projObj = readResp["project"]?.objectValue else {
                            return nil
                        }
                        let resolvedId = Self.nonEmptyString(projObj["id"]?.stringValue) ?? pid
                        let name = Self.nonEmptyString(projObj["name"]?.stringValue) ?? resolvedId
                        let folderUri = Self.extractLocalProjectFolderUri(from: projObj)
                        let updatedAt = [
                            Self.parseProtoTimestamp(projObj["updatedTime"]),
                            Self.parseProtoTimestamp(projObj["lastModifiedTime"]),
                            Self.parseProtoTimestamp(projObj["createdTime"])
                        ].compactMap { $0 }.max() ?? .distantPast
                        return ResolvedLocalProject(
                            id: resolvedId,
                            name: name,
                            normalizedFolderUri: folderUri,
                            updatedAt: updatedAt
                        )
                    }
                }
                var out: [ResolvedLocalProject] = []
                for await item in group {
                    if let item { out.append(item) }
                }
                return out
            }
            if isRelayChannel && resolvedBatch.isEmpty {
                lastLocalProjectBudgetAttemptAtByHost[hostKey] = Date()
                break
            }
            resolvedEntries.append(contentsOf: resolvedBatch)
        }
        var bestReadByUri: [String: ResolvedLocalProject] = [:]
        var idsByNormUri: [String: Set<String>] = [:]
        for entry in resolvedEntries {
            cachedLocalProjectNameById[entry.id] = entry.name
            cachedLocalProjectIdByName[entry.name.lowercased()] = entry.id
            if let normUri = entry.normalizedFolderUri, !normUri.isEmpty {
                idsByNormUri[normUri, default: []].insert(entry.id)
                if let existing = bestReadByUri[normUri] {
                    if entry.updatedAt >= existing.updatedAt {
                        bestReadByUri[normUri] = entry
                    }
                } else {
                    bestReadByUri[normUri] = entry
                }
            }
        }
        for (normUri, entry) in bestReadByUri {
            let uriKey = "\(hostKey)|\(normUri)"
            let existingObservedId = cachedLocalProjectIdByHostAndUri[uriKey]
            let matchingIdsForUri = idsByNormUri[normUri] ?? []
            let hasActiveObserved = existingObservedId != nil
                && matchingIdsForUri.contains(existingObservedId!)
                && observedLocalProjectUpdatedAtByHostAndUri[uriKey] != nil
            let chosenId = hasActiveObserved ? existingObservedId! : entry.id
            cachedLocalProjectIdByHostAndUri[uriKey] = chosenId
            let base = Self.extractLocalWorkspaceBasename(normUri)
            if !base.isEmpty && (cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] == nil || !hasActiveObserved) {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(base)"] = chosenId
            }
            let lowerName = entry.name.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if !lowerName.isEmpty && (cachedLocalProjectIdByHostAndName["\(hostKey)|\(lowerName)"] == nil || !hasActiveObserved) {
                cachedLocalProjectIdByHostAndName["\(hostKey)|\(lowerName)"] = chosenId
            }
        }
        if !resolvedEntries.isEmpty {
            let now = Date()
            lastLocalProjectFetchAtByHost[hostKey] = now
            lastLocalProjectFetchAt = now
        }
    }

    /// Decodes a single `exa.cortex_pb.SidecarStatusInfo` JSON object into an `AutomationItem`.
    /// Returns `nil` for pure auxiliary Web UI panel sidecars (`hasWebUi: true`) or bundled non-schedule sidecars.
    public static func decodeSidecarStatusInfo(
        _ obj: [String: JSONValue],
        projectNameById: [String: String] = [:],
        originInstanceUuid: String? = nil,
        now: Date = Date()
    ) -> AutomationItem? {
        guard let sidecarId = nonEmptyString(obj["sidecarId"]?.stringValue)
            ?? nonEmptyString(obj["sidecar_id"]?.stringValue)
            ?? nonEmptyString(obj["id"]?.stringValue) else {
            return nil
        }

        let cfg = obj["config"]?.objectValue ?? [:]
        let uiCfg = obj["uiConfig"]?.objectValue ?? obj["ui_config"]?.objectValue
            ?? cfg["uiConfig"]?.objectValue ?? cfg["ui_config"]?.objectValue
        let uiViews = uiCfg?["views"]?.arrayValue ?? []
        let hasWebUI = (cfg["hasWebUi"]?.boolValue ?? cfg["has_web_ui"]?.boolValue ?? false) || !uiViews.isEmpty
        let isBundled = obj["isBundled"]?.boolValue ?? obj["is_bundled"]?.boolValue ?? false
        let pluginPath = (obj["pluginPath"]?.stringValue ?? obj["plugin_path"]?.stringValue ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)

        let builtin = (nonEmptyString(cfg["builtin"]?.stringValue) ?? nonEmptyString(obj["builtin"]?.stringValue) ?? "").lowercased()
        let command = nonEmptyString(cfg["command"]?.stringValue) ?? ""
        let args = cfg["args"]?.arrayValue?.compactMap(\.stringValue) ?? []
        let invokesAgentApi = args.count >= 3 && args.contains("agentapi") && args.contains("new-conversation")
        let isSchedule = (builtin == "schedule") || invokesAgentApi

        // Exclude Auxiliary Pane Web UI widgets, plugin sidecars, and internal bundled daemons unless scheduled.
        if !isSchedule && (hasWebUI || isBundled || !pluginPath.isEmpty) {
            return nil
        }

        let displayName = nonEmptyString(cfg["displayName"]?.stringValue)
            ?? nonEmptyString(cfg["display_name"]?.stringValue)
            ?? nonEmptyString(obj["name"]?.stringValue)
            ?? sidecarId
        let descriptionText = nonEmptyString(cfg["description"]?.stringValue)
            ?? nonEmptyString(obj["description"]?.stringValue)
            ?? ""

        let statusNorm = normalizeSidecarStatus(obj["status"])
        let lastError = nonEmptyString(obj["lastError"]?.stringValue) ?? nonEmptyString(obj["last_error"]?.stringValue)

        let userCfg = obj["userConfig"]?.objectValue ?? obj["user_config"]?.objectValue
        let userProjectId = nonEmptyString(userCfg?["projectId"]?.stringValue) ?? nonEmptyString(userCfg?["project_id"]?.stringValue)
        let allProjects = userCfg?["allProjects"]?.boolValue ?? userCfg?["all_projects"]?.boolValue ?? false
        let configDisabled = cfg["disabled"]?.boolValue ?? false

        // Proto3 JSON omits scalar `bool enabled = false`, so combine explicit `userConfig.enabled` with runtime `status`.
        let isEnabled: Bool = {
            if let explicitEnabled = userCfg?["enabled"]?.boolValue {
                return explicitEnabled
            }
            if configDisabled {
                return false
            }
            if statusNorm == "RUNNING" || statusNorm == "STARTING" {
                return true
            }
            if userCfg != nil {
                return false
            }
            return statusNorm != "STOPPED"
        }()

        let section: AutomationSectionKind = {
            if !isEnabled { return .paused }
            return isSchedule ? .scheduled : .alwaysOn
        }()

        let parsedArgs: (cron: String, prompt: String, modelLabel: String?) = isSchedule
            ? AutomationScheduleCodec.parseScheduleArgs(args)
            : (cron: "", prompt: "", modelLabel: nil)
        let cronExpr = parsedArgs.cron
        let promptText = parsedArgs.prompt.isEmpty ? (descriptionText.isEmpty ? displayName : descriptionText) : parsedArgs.prompt
        let modelBadge = parsedArgs.modelLabel ?? (isSchedule ? "Flash" : nil)

        // Resolve human-readable project label from `projectId`, `agentPermissions.workspaceUris`, or `allProjects`.
        let agentPerms = cfg["agentPermissions"]?.objectValue ?? cfg["agent_permissions"]?.objectValue
        let permWorkspaceUris = (agentPerms?["workspaceUris"] ?? agentPerms?["workspace_uris"])?.arrayValue?.compactMap(\.stringValue) ?? []
        let projectSlug: String = {
            if let pid = userProjectId, !pid.isEmpty,
               let resolved = projectNameById[pid], !resolved.isEmpty,
               resolved.caseInsensitiveCompare(sidecarId) != .orderedSame {
                return resolved
            }
            if let firstUri = permWorkspaceUris.first(where: { uri in
                let cleaned = uri.replacingOccurrences(of: "file://", with: "")
                let trimmedPath = cleaned.hasSuffix("/") ? String(cleaned.dropLast()) : cleaned
                let base = (trimmedPath as NSString).lastPathComponent
                return !base.isEmpty
                    && base != "/"
                    && base.caseInsensitiveCompare(sidecarId) != .orderedSame
                    && !trimmedPath.localizedCaseInsensitiveContains("/sidecars/\(sidecarId)")
            }) {
                let cleaned = firstUri.replacingOccurrences(of: "file://", with: "")
                let base = (cleaned as NSString).lastPathComponent
                if !base.isEmpty && base != "/" && base.caseInsensitiveCompare(sidecarId) != .orderedSame {
                    return base
                }
            }
            if let pid = userProjectId, !pid.isEmpty,
               pid.caseInsensitiveCompare(sidecarId) != .orderedSame,
               UUID(uuidString: pid) == nil,
               AntigravityCloudDetector.nonSentinelCloudProjectId(pid) != nil {
                return pid
            }
            return allProjects ? "All projects" : "This Computer"
        }()

        let humanSchedule = isSchedule
            ? AutomationScheduleCodec.humanReadableSchedule(from: cronExpr)
            : (command.isEmpty ? "Background listener" : (command as NSString).lastPathComponent)

        let scheduleSummary: String = {
            if isSchedule {
                return "\(projectSlug) · \(humanSchedule) · \(modelBadge ?? "Flash")"
            }
            return "\(projectSlug) · Always On · \(humanSchedule)"
        }()

        let nextRunText: String = {
            if section == .paused { return "Paused" }
            if isSchedule {
                return AutomationScheduleCodec.nextFireDescription(from: cronExpr, after: now)
            }
            switch statusNorm {
            case "RUNNING": return "Listening"
            case "STARTING": return "Starting..."
            case "ERRORED", "BACKOFF": return "Error"
            default: return "Active"
            }
        }()

        let hasRuntimeError = (statusNorm == "ERRORED" || statusNorm == "BACKOFF") || (lastError != nil)
        let startMs = parseInt64Millis(obj["startTimeMs"] ?? obj["start_time_ms"]) ?? 0
        let (lastRunText, lastRunAt): (String, Date?) = {
            if let lastError, !lastError.isEmpty {
                return ("Error · \(String(lastError.prefix(28)))", nil)
            }
            if statusNorm == "ERRORED" || statusNorm == "BACKOFF" {
                return (AutomationRunStatus.failed.rawValue, nil)
            }
            if section == .paused {
                return ("Paused", nil)
            }
            if isSchedule { return ("Scheduled · Ready", nil) }
            return startMs > 0 ? ("Running", Self.date(fromMillis: startMs)) : ("Active", nil)
        }()

        return AutomationItem(
            id: sidecarId,
            title: displayName,
            projectSlug: projectSlug,
            scheduleSummary: scheduleSummary,
            section: section,
            nextRunText: nextRunText,
            lastRunText: lastRunText,
            lastRunAt: lastRunAt,
            needsReview: hasRuntimeError,
            isRunningNow: false,
            descriptionText: descriptionText,
            prompt: promptText,
            cronExpression: cronExpr,
            projectId: userProjectId,
            allProjects: allProjects,
            modelLabel: modelBadge,
            lastRunCascadeId: nil,
            lastError: lastError,
            isEnabled: isEnabled,
            isScheduleBuiltin: isSchedule,
            originInstanceUuid: originInstanceUuid,
            repeatsLabel: isSchedule ? humanSchedule : "Always On",
            timeLabel: isSchedule ? AutomationScheduleCodec.extractTimeLabel(from: cronExpr) : "",
            timezoneLabel: isSchedule ? AutomationScheduleCodec.extractExplicitTimeZoneIdentifier(from: cronExpr) : "",
            recentRuns: [],
            modelArg: isSchedule ? AutomationScheduleCodec.modelArgument(in: args) : nil
        )
    }

    public static func decodeSidecarEvent(_ obj: [String: JSONValue]) -> SidecarRunEvent? {
        let ts = parseInt64Millis(obj["timestampMs"] ?? obj["timestamp_ms"])
            ?? parseInt64Millis(obj["commandInvocationTimestampMs"] ?? obj["command_invocation_timestamp_ms"])
            ?? 0
        let err = nonEmptyString(obj["error"]?.stringValue)
        let payload = obj["payload"]?.objectValue
        let newConv = payload?["newConversation"]?.objectValue ?? payload?["new_conversation"]?.objectValue
        let convId = nonEmptyString(newConv?["conversationId"]?.stringValue)
            ?? nonEmptyString(newConv?["conversation_id"]?.stringValue)
        let prompt = nonEmptyString(newConv?["prompt"]?.stringValue)
        guard ts > 0 || convId != nil || err != nil else { return nil }
        return SidecarRunEvent(
            timestampMs: ts,
            error: err,
            conversationId: convId,
            prompt: prompt
        )
    }

    /// `nil` for 0: the host sent no time.
    private static func date(fromMillis ms: Int64) -> Date? {
        ms > 0 ? Date(timeIntervalSince1970: TimeInterval(ms) / 1_000) : nil
    }

    public static func buildRecentRunRecords(
        sidecarId: String,
        events: [SidecarRunEvent],
        lastError: String? = nil,
        lastRunCascadeId: String? = nil,
        maxCount: Int = 10
    ) -> [AutomationRunRecord] {
        let sorted = events.sorted { $0.timestampMs > $1.timestampMs }
        if !sorted.isEmpty {
            return sorted.prefix(maxCount).enumerated().map { idx, event in
                let at = Self.date(fromMillis: event.timestampMs)
                if let err = event.error, !err.isEmpty {
                    return AutomationRunRecord(
                        id: "\(sidecarId)-ev-\(idx)-\(event.timestampMs)",
                        status: .failed,
                        at: at,
                        summaryText: err,
                        cascadeId: event.conversationId
                    )
                }
                let summary = event.prompt.map { String($0.prefix(80)) } ?? "Completed"
                return AutomationRunRecord(
                    id: "\(sidecarId)-ev-\(idx)-\(event.timestampMs)",
                    status: .succeeded,
                    at: at,
                    summaryText: summary,
                    cascadeId: event.conversationId
                )
            }
        }
        if let err = lastError, !err.isEmpty {
            return [
                AutomationRunRecord(
                    id: "\(sidecarId)-last-error",
                    status: .failed,
                    summaryText: err,
                    cascadeId: lastRunCascadeId
                )
            ]
        }
        return []
    }

    /// Builds a native `ManageSidecarRequest` (`SIDECAR_ACTION_CREATE` or `SIDECAR_ACTION_UPDATE`) JSON body.
    public static func buildManageSidecarConfigBody(
        sidecarId: String,
        action: SidecarManageAction,
        displayName: String,
        prompt: String,
        cronExpression: String,
        description: String = "",
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil
    ) -> [String: JSONValue] {
        let args = AutomationScheduleCodec.buildScheduleArgs(
            cron: cronExpression,
            prompt: prompt,
            modelArg: modelArg
        )
        var configObj: [String: JSONValue] = [
            "builtin": .string("schedule"),
            "restartPolicy": .string("always"),
            "displayName": .string(displayName),
            "args": .array(args.map { .string($0) })
        ]
        if !description.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            configObj["description"] = .string(description.trimmingCharacters(in: .whitespacesAndNewlines))
        }
        var body: [String: JSONValue] = [
            "sidecarId": .string(sidecarId),
            "action": .string(action.rawValue),
            "config": .object(configObj)
        ]
        if let projectId = nonEmptyString(projectId) {
            body["projectId"] = .string(projectId)
        } else if allProjects {
            body["allProjects"] = .bool(true)
        }
        return body
    }

    public func getSidecarEvents(
        sidecarId: String,
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval = 5.0
    ) async throws -> [SidecarRunEvent] {
        let res = try await callUnaryJSON(
            method: "GetSidecarEvents",
            body: ["sidecarId": .string(sidecarId)],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval
        )
        guard let arr = res["events"]?.arrayValue else { return [] }
        return arr.compactMap { entry -> SidecarRunEvent? in
            guard let obj = entry.objectValue else { return nil }
            return Self.decodeSidecarEvent(obj)
        }
        .sorted { $0.timestampMs > $1.timestampMs }
    }

    /// Whether a new automation was asked for on a computer. A computer and the cloud can have projects of the same name,
    /// so the picked computer or the ID of a project on one decides, and the name only when there is neither.
    private func isAutomationForComputer(
        projectSlug: String,
        projectId: String?,
        instanceUuidOverride: String?
    ) -> Bool {
        if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid { return false }
        if projectSlug.lowercased().hasPrefix("cloud:") { return false }
        if Self.nonEmptyString(instanceUuidOverride) != nil { return true }
        guard let projectId = Self.nonEmptyString(projectId) else { return false }
        return cachedLocalProjectNameById[projectId] != nil
            || (cachedCloudProjectsById[projectId] == nil && !projectId.hasPrefix("projects/"))
    }

    internal func resolveCloudProjectIdForAutomation(
        projectSlug: String,
        explicitProjectId: String? = nil
    ) -> String? {
        if let explicit = Self.nonEmptyString(explicitProjectId),
           cachedCloudProjectsById[explicit] != nil {
            return explicit
        }
        let normalized = projectSlug
            .replacingOccurrences(of: "cloud:", with: "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
        guard !normalized.isEmpty else { return nil }
        for (pid, proj) in cachedCloudProjectsById {
            if pid.lowercased() == normalized || proj.name.lowercased() == normalized {
                return pid
            }
        }
        return nil
    }

    internal func fetchDirectCloudTriggers(
        projectNameById: [String: String],
        timeoutInterval: TimeInterval
    ) async -> (items: [AutomationItem], succeeded: Bool) {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              !unsupportedDirectOnePlatformMethods.contains("ListTriggers") else {
            return ([], false)
        }
        let startTs = Date()
        let callTimeout = min(timeoutInterval, 8.0)
        var combined: [AutomationItem] = []
        var seenIds = Set<String>()
        var pageToken: String? = nil
        var succeeded = false
        var lastReason = ""

        for _ in 0..<2 {
            let reqBody = ProtobufStepCodec.encodeListTriggersRequest(pageSize: 50, pageToken: pageToken)
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListTriggers",
                    requestBody: reqBody,
                    timeoutInterval: callTimeout
                )
                switch res {
                case .ok(let payload):
                    let decoded = DirectOnePlatformCodec.decodeListTriggersResponse(
                        payload,
                        cloudProjectsById: cachedCloudProjectsById,
                        projectNameById: projectNameById
                    )
                    succeeded = true
                    for trigger in decoded.automations where seenIds.insert(trigger.id).inserted {
                        cachedDirectCloudTriggerIds.insert(trigger.id)
                        combined.append(trigger)
                    }
                    pageToken = decoded.nextPageToken.isEmpty ? nil : decoded.nextPageToken
                case .notFound(let detail):
                    lastReason = detail
                    pageToken = nil
                case .unavailable(let reason):
                    lastReason = reason
                    pageToken = nil
                }
            } catch is CancellationError {
                return (combined, succeeded)
            } catch {
                lastReason = String(error.localizedDescription.prefix(80))
                pageToken = nil
            }
            if pageToken == nil {
                break
            }
        }

        let ms = Int(Date().timeIntervalSince(startTs) * 1000)
        if succeeded {
            Self.logStepSyncDiagnostic("CloudTriggers(directCloud) OK count=\(combined.count) t=\(ms)ms")
            return (combined, true)
        }
        Self.logStepSyncDiagnostic("CloudTriggers(directCloud) fallback reason=\(lastReason) t=\(ms)ms")
        return ([], false)
    }

    private func canQueryDesktopForRemoteTriggers() -> Bool {
        channel != .cloudRelay
            || selectReachableRelayUuid(preferred: resolvedInstanceUuid, allowCrossHostFailover: true) != nil
    }

    /// Queries Cloud Automations (Remote Triggers) via Desktop `LanguageServerService/ListTriggers`
    /// (`backend = BACKEND_TYPE_REMOTE_AICODE`) when 1-hop Direct OnePlatform is unavailable,
    /// bypassed (Direct LAN), or returned 0 triggers while a Desktop host is online.
    internal func fetchDesktopRemoteTriggers(
        projectNameById: [String: String],
        timeoutInterval: TimeInterval
    ) async throws -> (items: [AutomationItem], succeeded: Bool) {
        guard canQueryDesktopForRemoteTriggers() else {
            return ([], false)
        }
        let startTs = Date()
        let callTimeout = min(timeoutInterval, 8.0)
        var combined: [AutomationItem] = []
        var seenIds = Set<String>()
        var pageToken: String? = nil
        var succeeded = false

        for _ in 0..<2 {
            var body: [String: JSONValue] = [
                "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                "pageSize": .int(50)
            ]
            if let pageToken, !pageToken.isEmpty {
                body["pageToken"] = .string(pageToken)
            }
            let res: [String: JSONValue]
            do {
                res = try await callUnaryJSON(
                    method: "ListTriggers",
                    body: body,
                    allowCrossHostFailover: true,
                    timeoutInterval: callTimeout
                )
            } catch is CancellationError {
                return (combined, succeeded)
            } catch {
                if case AntigravityRPCError.unauthorized = error {
                    throw error
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudTriggers(desktopFallback) err=\(String(error.localizedDescription.prefix(80))) t=\(ms)ms")
                break
            }
            succeeded = true
            let now = Date()
            if let rawTriggers = res["triggers"]?.arrayValue {
                for entry in rawTriggers {
                    guard let obj = entry.objectValue else { continue }
                    if let decoded = Self.decodeDesktopRemoteTriggerJSON(
                        obj,
                        cloudProjectsById: cachedCloudProjectsById,
                        projectNameById: projectNameById,
                        now: now
                    ), seenIds.insert(decoded.id).inserted {
                        cachedDirectCloudTriggerIds.insert(decoded.id)
                        combined.append(decoded)
                    }
                }
            }
            let nextToken = Self.nonEmptyString(res["nextPageToken"]?.stringValue)
                ?? Self.nonEmptyString(res["next_page_token"]?.stringValue)
            if let nextToken, nextToken != pageToken {
                pageToken = nextToken
            } else {
                break
            }
        }

        if succeeded {
            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
            Self.logStepSyncDiagnostic("CloudTriggers(desktopFallback) OK count=\(combined.count) t=\(ms)ms")
            return (combined, true)
        }
        return ([], false)
    }

    public static func decodeDesktopRemoteTriggerJSON(
        _ obj: [String: JSONValue],
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        projectNameById: [String: String] = [:],
        now: Date = Date()
    ) -> AutomationItem? {
        guard let triggerId = nonEmptyString(obj["triggerId"]?.stringValue)
            ?? nonEmptyString(obj["trigger_id"]?.stringValue)
            ?? nonEmptyString(obj["id"]?.stringValue) else {
            return nil
        }
        let state: Int = {
            if let num = obj["state"]?.intValue { return num }
            let raw = (obj["state"]?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if let parsed = Int(raw) { return parsed }
            switch raw.uppercased() {
            case "TRIGGER_STATE_ACTIVE", "ACTIVE": return 1
            case "TRIGGER_STATE_PAUSED", "PAUSED": return 2
            case "TRIGGER_STATE_EXPIRED", "EXPIRED": return 3
            case "TRIGGER_STATE_COMPLETED", "COMPLETED": return 4
            case "TRIGGER_STATE_ERROR", "ERROR": return 5
            default: return 0
            }
        }()
        let displayName = nonEmptyString(obj["displayName"]?.stringValue)
            ?? nonEmptyString(obj["display_name"]?.stringValue)
            ?? ""
        let prompt = nonEmptyString(obj["prompt"]?.stringValue) ?? ""
        let workspaceUris = (obj["workspaceUris"] ?? obj["workspace_uris"])?.arrayValue?.compactMap(\.stringValue) ?? []
        let workspaceUri = workspaceUris.first?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        let optionId = nonEmptyString(obj["optionId"]?.stringValue)
            ?? nonEmptyString(obj["option_id"]?.stringValue)
            ?? ""
        let summary = nonEmptyString(obj["summary"]?.stringValue) ?? ""
        let projectId = (obj["projectId"] ?? obj["project_id"])?.stringValue.flatMap {
            AntigravityCloudDetector.nonSentinelCloudProjectId($0)
        }
        let interactionId = nonEmptyString(obj["interactionId"]?.stringValue)
            ?? nonEmptyString(obj["interaction_id"]?.stringValue)
        let lastErrorCid = nonEmptyString(obj["lastErrorConversationId"]?.stringValue)
            ?? nonEmptyString(obj["last_error_conversation_id"]?.stringValue)
        let credentialExpirationMs = Self.parseProtoTimestamp(
            obj["credentialExpirationTime"] ?? obj["credential_expiration_time"]
        ).map { Int64($0.timeIntervalSince1970 * 1000.0) }
        let lastFired = Self.parseProtoTimestamp(obj["lastFiredTime"] ?? obj["last_fired_time"])
        let lastErrorCode: Int = {
            let val = obj["lastErrorCode"] ?? obj["last_error_code"]
            if let num = val?.intValue { return num }
            let raw = (val?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            if let parsed = Int(raw) { return parsed }
            switch raw.uppercased() {
            case "", "OK", "0": return 0
            default: return 1
            }
        }()
        let cfgObj = (obj["configOverrides"] ?? obj["config_overrides"])?.objectValue
        let modelLabel: String? = {
            if let mInt = cfgObj?["model"]?.intValue,
               let name = ProtobufStepCodec.modelEnumName(fromProtoInt: mInt) {
                return DirectOnePlatformCodec.shortModelBadge(name)
            }
            if let rawModel = nonEmptyString(cfgObj?["model"]?.stringValue) {
                if let mInt = Int(rawModel), let name = ProtobufStepCodec.modelEnumName(fromProtoInt: mInt) {
                    return DirectOnePlatformCodec.shortModelBadge(name)
                }
                if rawModel.caseInsensitiveCompare("MODEL_UNSPECIFIED") != .orderedSame {
                    return DirectOnePlatformCodec.shortModelBadge(rawModel)
                }
            }
            let tierVal = cfgObj?["modelTier"] ?? cfgObj?["model_tier"]
            let rawTier = tierVal?.stringValue ?? tierVal?.intValue.map(String.init) ?? ""
            switch rawTier.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
            case "1", "MODEL_TIER_FLASH_LITE", "FLASH_LITE": return "Flash Lite"
            case "2", "MODEL_TIER_FLASH", "FLASH": return "Flash"
            case "3", "MODEL_TIER_PRO", "PRO": return "Pro"
            default: return nil
            }
        }()
        var fieldsMap: [String: String] = [:]
        if let rawFields = obj["fields"]?.objectValue {
            for (k, v) in rawFields where !k.isEmpty {
                let firstVal: String? = {
                    if let subObj = v.objectValue {
                        return subObj["values"]?.arrayValue?.first?.stringValue
                    }
                    if let arr = v.arrayValue {
                        return arr.first?.stringValue
                    }
                    return v.stringValue
                }()
                if let trimmed = firstVal?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
                    fieldsMap[k] = trimmed
                }
            }
        }
        let rawRecentRuns: [DirectOnePlatformCodec.DecodedTriggerRunSummary] = ((obj["recentRuns"] ?? obj["recent_runs"])?.arrayValue ?? []).compactMap { el in
            guard let rObj = el.objectValue else { return nil }
            let runId = nonEmptyString(rObj["runId"]?.stringValue) ?? nonEmptyString(rObj["run_id"]?.stringValue) ?? ""
            let runStatus: Int = {
                if let n = rObj["status"]?.intValue { return n }
                let raw = (rObj["status"]?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
                if let parsed = Int(raw) { return parsed }
                switch raw.uppercased() {
                case "TRIGGER_RUN_STATUS_PENDING", "PENDING": return 1
                case "TRIGGER_RUN_STATUS_DELIVERED", "DELIVERED": return 2
                case "TRIGGER_RUN_STATUS_IGNORED", "IGNORED": return 3
                case "TRIGGER_RUN_STATUS_FAILED", "FAILED": return 4
                default: return 0
                }
            }()
            let startTime = Self.parseProtoTimestamp(rObj["startTime"] ?? rObj["start_time"])
            let finishTime = Self.parseProtoTimestamp(rObj["finishTime"] ?? rObj["finish_time"])
            let cid = nonEmptyString(rObj["conversationId"]?.stringValue) ?? nonEmptyString(rObj["conversation_id"]?.stringValue)
            guard !runId.isEmpty || cid != nil || startTime != nil || finishTime != nil else { return nil }
            return DirectOnePlatformCodec.DecodedTriggerRunSummary(
                runId: runId,
                status: runStatus,
                startTime: startTime,
                finishTime: finishTime,
                conversationId: cid
            )
        }

        return DirectOnePlatformCodec.buildRemoteTriggerAutomationItem(
            triggerId: triggerId,
            state: state,
            displayName: displayName,
            prompt: prompt,
            workspaceUri: workspaceUri,
            optionId: optionId,
            summary: summary,
            projectId: projectId,
            interactionId: interactionId,
            lastErrorCid: lastErrorCid,
            credentialExpirationMs: credentialExpirationMs,
            lastFired: lastFired,
            lastErrorCode: lastErrorCode,
            modelLabel: modelLabel,
            fieldsMap: fieldsMap,
            rawRecentRuns: rawRecentRuns,
            cloudProjectsById: cloudProjectsById,
            projectNameById: projectNameById,
            now: now
        )
    }

    private static func buildDesktopRemoteTriggerJSON(
        triggerId: String? = nil,
        state: String? = nil,
        displayName: String? = nil,
        prompt: String? = nil,
        optionId: String? = nil,
        cronExpression: String? = nil,
        timeZone: String? = nil,
        projectId: String? = nil
    ) -> [String: JSONValue] {
        var obj: [String: JSONValue] = [:]
        if let triggerId = nonEmptyString(triggerId) { obj["triggerId"] = .string(triggerId) }
        if let state = nonEmptyString(state) { obj["state"] = .string(state) }
        if let displayName = nonEmptyString(displayName) { obj["displayName"] = .string(displayName) }
        if let prompt = nonEmptyString(prompt) { obj["prompt"] = .string(prompt) }
        if let optionId = nonEmptyString(optionId) { obj["optionId"] = .string(optionId) }
        var fields: [String: JSONValue] = [:]
        if let cron = nonEmptyString(cronExpression) {
            fields["expression"] = .object(["values": .array([.string(cron)])])
        }
        if let tz = nonEmptyString(timeZone) {
            fields["time_zone"] = .object(["values": .array([.string(tz)])])
        }
        if !fields.isEmpty {
            obj["fields"] = .object(fields)
        }
        if let projectId = nonEmptyString(projectId) { obj["projectId"] = .string(projectId) }
        return obj
    }

    internal func resolveLocalProjectNamesByIds(
        _ projectIds: Set<String>,
        instanceUuidOverride: String?
    ) async -> [String: String] {
        let toFetch = Array(
            projectIds
                .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty && AntigravityCloudDetector.nonSentinelCloudProjectId($0) != nil }
                .prefix(8)
        )
        guard !toFetch.isEmpty else { return [:] }
        let resolved: [(String, String)] = await withTaskGroup(of: (String, String)?.self) { group in
            for pid in toFetch {
                group.addTask {
                    guard let readResp = try? await self.callUnaryJSON(
                        method: "ReadProject",
                        body: ["id": .string(pid)],
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: false,
                        timeoutInterval: 3.5
                    ),
                    let projObj = readResp["project"]?.objectValue,
                    let name = Self.nonEmptyString(projObj["name"]?.stringValue) else {
                        return nil
                    }
                    return (pid, name)
                }
            }
            var out: [(String, String)] = []
            for await pair in group {
                if let pair { out.append(pair) }
            }
            return out
        }
        var map: [String: String] = [:]
        for (pid, name) in resolved {
            map[pid] = name
            cachedLocalProjectNameById[pid] = name
            cachedLocalProjectIdByName[name.lowercased()] = pid
        }
        return map
    }

    public func listAutomations(
        timeoutInterval: TimeInterval? = nil,
        includeAllOnlineLocalHosts: Bool = false,
        targetInstanceUuid: String? = nil
    ) async throws -> [AutomationItem] {
        var initialProjectNames = cachedLocalProjectNameById
        for (pid, proj) in cachedCloudProjectsById where initialProjectNames[pid] == nil {
            initialProjectNames[pid] = proj.name
        }
        let snapshotProjectNames = initialProjectNames
        let effectiveTimeout = timeoutInterval ?? 10.0

        if channel == .cloudRelay && includeAllOnlineLocalHosts && cachedRelayInstances.isEmpty {
            do {
                let discovered = try await listRelayInstances(timeoutInterval: min(effectiveTimeout, 5.0))
                if !discovered.isEmpty && cachedRelayInstances.isEmpty {
                    cachedRelayInstances = discovered
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch let authErr as AntigravityRPCError where {
                if case .unauthorized = authErr { return true }
                return false
            }() {
                throw authErr
            } catch {
                // Best-effort cold-start roster discovery; fall back to active origin below.
            }
        }

        let activeOrigin = resolvedInstanceUuid
        let activeRelayInstance = currentActiveRelayInstance()
        let hasKnownRelayRoster = !cachedRelayInstances.isEmpty
        let explicitTargetUuid: String? = {
            guard let raw = targetInstanceUuid?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !raw.isEmpty, raw != "unpaired", raw != "auto" else { return nil }
            return raw
        }()
        let localTargetUuids: [String?] = {
            if channel != .cloudRelay {
                return [explicitTargetUuid ?? activeOrigin]
            }
            if includeAllOnlineLocalHosts && hasKnownRelayRoster {
                var seen = Set<String>()
                let reachable = cachedRelayInstances
                    .filter { $0.status.isReachable && !$0.uuid.isEmpty && seen.insert($0.uuid).inserted }
                    .sorted { lhs, rhs in
                        if lhs.uuid == activeOrigin && rhs.uuid != activeOrigin { return true }
                        if rhs.uuid == activeOrigin && lhs.uuid != activeOrigin { return false }
                        return lhs.name.localizedCaseInsensitiveCompare(rhs.name) == .orderedAscending
                    }
                    .map { Optional($0.uuid) }
                return reachable
            }
            if let explicitTargetUuid {
                if let knownInst = cachedRelayInstances.first(where: { $0.uuid == explicitTargetUuid }),
                   !knownInst.status.isReachable {
                    return []
                }
                return [explicitTargetUuid]
            }
            if let activeRelayInstance, activeRelayInstance.status.isReachable {
                return [activeRelayInstance.uuid]
            }
            if let activeOrigin, !hasKnownRelayRoster {
                return [activeOrigin]
            }
            return []
        }()

        // Kick off Cloud Automations (1-hop Direct OnePlatform `ListTriggers`, immediately chaining
        // Desktop `LanguageServerService/ListTriggers` fallback when empty) IN PARALLEL with local
        // `GetSidecars` + `GetSidecarEvents` so fallback never adds a serial RTT after local queries.
        let canQueryDesktopRemote = !localTargetUuids.isEmpty || canQueryDesktopForRemoteTriggers()
        async let cloudTriggersTask: [AutomationItem] = fetchCloudTriggersWithDesktopFallback(
            initialProjectNames: snapshotProjectNames,
            canQueryDesktopRemote: canQueryDesktopRemote,
            timeoutInterval: effectiveTimeout
        )

        func fetchLocalSidecars(for targetUuid: String?) async throws -> [AutomationItem] {
            let res = try await callUnaryJSON(
                method: "GetSidecars",
                body: [:],
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                timeoutInterval: effectiveTimeout
            )
            var projectNameById = cachedLocalProjectNameById
            for (pid, proj) in cachedCloudProjectsById where projectNameById[pid] == nil {
                projectNameById[pid] = proj.name
            }
            let resolvedOrigin = targetUuid ?? resolvedInstanceUuid
            let rawSidecars = res["sidecars"]?.arrayValue ?? []
            var hostItems: [AutomationItem] = rawSidecars.compactMap { entry in
                guard let obj = entry.objectValue else { return nil }
                return Self.decodeSidecarStatusInfo(
                    obj,
                    projectNameById: projectNameById,
                    originInstanceUuid: resolvedOrigin
                )
            }

            let missingProjectIds = Set(
                hostItems.compactMap { item -> String? in
                    guard let pid = item.projectId?.trimmingCharacters(in: .whitespacesAndNewlines),
                          !pid.isEmpty,
                          pid.caseInsensitiveCompare(item.id) != .orderedSame,
                          projectNameById[pid] == nil else { return nil }
                    return pid
                }
            )
            if !missingProjectIds.isEmpty {
                let fetchedNames = await resolveLocalProjectNamesByIds(missingProjectIds, instanceUuidOverride: targetUuid)
                if !fetchedNames.isEmpty {
                    for idx in hostItems.indices {
                        guard let pid = hostItems[idx].projectId,
                              let resolvedName = fetchedNames[pid],
                              !resolvedName.isEmpty,
                              resolvedName.caseInsensitiveCompare(hostItems[idx].id) != .orderedSame else { continue }
                        let humanSchedule = hostItems[idx].isScheduleBuiltin
                            ? AutomationScheduleCodec.humanReadableSchedule(from: hostItems[idx].cronExpression)
                            : hostItems[idx].repeatsLabel
                        hostItems[idx].projectSlug = resolvedName
                        hostItems[idx].scheduleSummary = hostItems[idx].isScheduleBuiltin
                            ? "\(resolvedName) · \(humanSchedule) · \(hostItems[idx].modelLabel ?? "Flash")"
                            : "\(resolvedName) · Always On · \(humanSchedule)"
                    }
                }
            }

            // Enrich top automations with real run history (`lastRunText`, `lastRunCascadeId`, `recentRuns`) via `GetSidecarEvents`.
            if !hostItems.isEmpty {
                let targetIds = hostItems.prefix(20).map(\.id)
                let eventsById: [String: [SidecarRunEvent]] = await withTaskGroup(of: (String, [SidecarRunEvent]).self) { group in
                    for sid in targetIds {
                        group.addTask {
                            let events = (try? await self.getSidecarEvents(
                                sidecarId: sid,
                                instanceUuidOverride: resolvedOrigin,
                                timeoutInterval: 4.5
                            )) ?? []
                            return (sid, events)
                        }
                    }
                    var map: [String: [SidecarRunEvent]] = [:]
                    for await (sid, events) in group {
                        map[sid] = events
                    }
                    return map
                }

                for idx in hostItems.indices {
                    let events = eventsById[hostItems[idx].id] ?? []
                    if let latest = events.first {
                        if let cid = latest.conversationId, !cid.isEmpty {
                            hostItems[idx].lastRunCascadeId = cid
                        }
                        let at = Self.date(fromMillis: latest.timestampMs)
                        if let err = latest.error, !err.isEmpty {
                            hostItems[idx].lastError = err
                            hostItems[idx].needsReview = true
                            hostItems[idx].lastRunText = "Failed"
                            hostItems[idx].lastRunAt = at
                        } else if hostItems[idx].lastError == nil {
                            hostItems[idx].lastRunText = "Succeeded"
                            hostItems[idx].lastRunAt = at
                        }
                    }
                    hostItems[idx].recentRuns = Self.buildRecentRunRecords(
                        sidecarId: hostItems[idx].id,
                        events: events,
                        lastError: hostItems[idx].lastError,
                        lastRunCascadeId: hostItems[idx].lastRunCascadeId
                    )
                }
            }
            return hostItems
        }

        var localItems: [AutomationItem] = []
        var localError: Error? = nil

        if localTargetUuids.count == 1 {
            do {
                localItems = try await fetchLocalSidecars(for: localTargetUuids[0])
            } catch {
                // Only fall back to legacy `ListAutomations` on direct LAN mock/sandbox servers that don't expose `GetSidecars`.
                if channel == .directHost && Self.isMethodUnimplementedError(error) {
                    return try await listLegacyCompanionAutomations()
                }
                localError = error
            }
        } else if localTargetUuids.count > 1 {
            let maxConcurrentHosts = 6
            let results: [Result<[AutomationItem], Error>] = await withTaskGroup(of: Result<[AutomationItem], Error>.self) { group in
                var collected: [Result<[AutomationItem], Error>] = []
                for (index, targetUuid) in localTargetUuids.enumerated() {
                    if index >= maxConcurrentHosts, let outcome = await group.next() {
                        collected.append(outcome)
                    }
                    group.addTask {
                        do {
                            return .success(try await fetchLocalSidecars(for: targetUuid))
                        } catch let firstErr {
                            let isNonRetryable: Bool = {
                                if firstErr is CancellationError { return true }
                                if case AntigravityRPCError.unauthorized = firstErr { return true }
                                if Self.isMethodUnimplementedError(firstErr) { return true }
                                if case .httpError(let code, let body)? = firstErr as? AntigravityRPCError,
                                   code == 503 && body.localizedCaseInsensitiveContains("Selected Antigravity Desktop host is offline") {
                                    return true
                                }
                                return false
                            }()
                            if isNonRetryable { return .failure(firstErr) }
                            try? await Task.sleep(nanoseconds: 350_000_000)
                            do {
                                return .success(try await fetchLocalSidecars(for: targetUuid))
                            } catch {
                                return .failure(error)
                            }
                        }
                    }
                }
                for await outcome in group {
                    collected.append(outcome)
                }
                return collected
            }
            for outcome in results {
                switch outcome {
                case .success(let items):
                    localItems.append(contentsOf: items)
                case .failure(let err):
                    if localError == nil {
                        localError = err
                    }
                }
            }
        }

        let cloudTriggerItems = try await cloudTriggersTask
        // Never swallow a real local Desktop `GetSidecars` failure into an empty `[]` list just because
        // Direct Cloud `ListTriggers` returned 0 cloud triggers (`succeeded == true`) or a peer host
        // returned 0 sidecars — doing so silently wipes cached local automations to empty state.
        // Only client-side known-offline fast-skip (`503 Selected Antigravity Desktop host is offline`)
        // may legitimately resolve to `cloudTriggerItems` (which can be empty).
        let isLocalOfflineShortCircuit: Bool = {
            if case .httpError(let code, let body)? = localError as? AntigravityRPCError {
                return code == 503 && body.localizedCaseInsensitiveContains("Selected Antigravity Desktop host is offline")
            }
            return false
        }()
        if localItems.isEmpty && cloudTriggerItems.isEmpty, let localError, !isLocalOfflineShortCircuit {
            throw localError
        }

        var seenKeys = Set<String>()
        var merged: [AutomationItem] = []
        for item in cloudTriggerItems where seenKeys.insert("cloud:\(item.id)").inserted {
            merged.append(item)
        }
        for item in localItems where seenKeys.insert("\(item.originInstanceUuid ?? ""):\(item.id)").inserted {
            merged.append(item)
        }

        merged.sort { lhs, rhs in
            if lhs.section != rhs.section {
                let rank: (AutomationSectionKind) -> Int = { s in
                    switch s {
                    case .scheduled: return 0
                    case .alwaysOn: return 1
                    case .paused: return 2
                    }
                }
                return rank(lhs.section) < rank(rhs.section)
            }
            return lhs.title.localizedCaseInsensitiveCompare(rhs.title) == .orderedAscending
        }
        return merged
    }

    private func fetchCloudTriggersWithDesktopFallback(
        initialProjectNames: [String: String],
        canQueryDesktopRemote: Bool,
        timeoutInterval: TimeInterval
    ) async throws -> [AutomationItem] {
        let direct = await fetchDirectCloudTriggers(
            projectNameById: initialProjectNames,
            timeoutInterval: timeoutInterval
        )
        if !direct.items.isEmpty {
            return direct.items
        }
        guard canQueryDesktopRemote else { return [] }
        var latestProjectNames = cachedLocalProjectNameById
        for (pid, proj) in cachedCloudProjectsById where latestProjectNames[pid] == nil {
            latestProjectNames[pid] = proj.name
        }
        return try await fetchDesktopRemoteTriggers(
            projectNameById: latestProjectNames,
            timeoutInterval: timeoutInterval
        ).items
    }

    internal func listLegacyCompanionAutomations() async throws -> [AutomationItem] {
        let res = try await callUnaryJSON(method: "ListAutomations")
        guard let arr = res["automations"]?.arrayValue else { return [] }
        return arr.compactMap { item -> AutomationItem? in
            guard let obj = item.objectValue,
                  let id = obj["id"]?.stringValue,
                  let title = obj["title"]?.stringValue else { return nil }
            let slug = obj["projectSlug"]?.stringValue ?? ""
            let summary = obj["scheduleSummary"]?.stringValue ?? (slug.isEmpty ? "Daily · Flash" : "\(slug) · Daily · Flash")
            let sectionRaw = (obj["section"]?.stringValue ?? AutomationSectionKind.scheduled.rawValue).uppercased()
            let section = AutomationSectionKind(rawValue: sectionRaw) ?? .scheduled
            return AutomationItem(
                id: id,
                title: title,
                projectSlug: slug,
                scheduleSummary: summary,
                section: section,
                nextRunText: obj["nextRunText"]?.stringValue ?? "Tonight, 02:00",
                lastRunText: obj["lastRunText"]?.stringValue ?? "Scheduled",
                needsReview: obj["needsReview"]?.boolValue ?? false,
                isRunningNow: obj["isRunningNow"]?.boolValue ?? false
            )
        }
    }

    public func createAutomation(prompt: String, projectSlug: String) async throws -> AutomationItem {
        let parsed = AutomationScheduleCodec.parseNaturalLanguagePrompt(prompt)
        return try await createAutomation(
            displayName: parsed.displayName,
            prompt: parsed.prompt,
            cronExpression: parsed.cronExpression,
            projectSlug: projectSlug,
            projectId: nil,
            allProjects: projectSlug.isEmpty || projectSlug == "All projects",
            modelArg: nil,
            description: "\(parsed.humanScheduleLabel): \(parsed.prompt)",
            enableImmediately: true
        )
    }

    internal static func isCreateSidecarResponseAlreadyEnabled(_ createResp: [String: JSONValue]) -> Bool {
        let sidecarObj = createResp["sidecar"]?.objectValue ?? createResp
        let userCfg = (sidecarObj["userConfig"] ?? sidecarObj["user_config"])?.objectValue
        if let enabled = userCfg?["enabled"]?.boolValue {
            return enabled
        }
        let statusNorm = normalizeSidecarStatus(sidecarObj["status"])
        return statusNorm == "RUNNING" || statusNorm == "STARTING"
    }

    internal func resolveLocalProjectIdIfNeeded(
        projectSlug: String,
        explicitProjectId: String? = nil,
        allProjects: Bool = false,
        instanceUuidOverride: String? = nil
    ) async -> String? {
        if let explicit = Self.nonEmptyString(explicitProjectId),
           cachedLocalProjectNameById[explicit] != nil || !explicit.hasPrefix("projects/") {
            return explicit
        }
        if allProjects {
            return nil
        }
        guard Self.namesLocalProject(projectSlug) else { return nil }
        let normalizedSlug = Self.normalizedProjectSlug(projectSlug)
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        if let hostMatch = cachedLocalProjectIdByHostAndName["\(hostKey)|\(normalizedSlug)"]
            ?? cachedLocalProjectIdByName[normalizedSlug],
           !hostMatch.isEmpty {
            return hostMatch
        }
        await ensureLocalProjectIndex(
            instanceUuidOverride: instanceUuidOverride,
            forceRefresh: false,
            timeoutInterval: 4.0,
            applyBudgetCooldown: true
        )
        return cachedLocalProjectIdByHostAndName["\(hostKey)|\(normalizedSlug)"]
            ?? cachedLocalProjectIdByName[normalizedSlug]
    }

    private static func normalizedProjectSlug(_ projectSlug: String) -> String {
        AntigravityCloudDetector.stripProjectScopePrefix(projectSlug)
            .trimmingCharacters(in: .whitespacesAndNewlines)
            .lowercased()
    }

    /// Whether `projectSlug` is one project, not "This Computer", "All projects" or a way to say none.
    private static func namesLocalProject(_ projectSlug: String) -> Bool {
        let normalized = normalizedProjectSlug(projectSlug)
        return !normalized.isEmpty
            && normalized != "this computer"
            && normalized != "all projects"
            && !AntigravityCloudDetector.isNoProjectSlug(projectSlug)
    }

    private static func projectNotFound(_ projectSlug: String) -> ProjectNotOnComputerError {
        ProjectNotOnComputerError(project: projectSlug)
    }

    /// Asks for one more change to a sidecar and returns why that failed, `nil` when it was done.
    private func sidecarActionFailure(
        sidecarId: String,
        action: SidecarManageAction,
        fields: [String: JSONValue] = [:],
        relayUuid: String?
    ) async throws -> Error? {
        var body = fields
        body["sidecarId"] = .string(sidecarId)
        body["action"] = .string(action.rawValue)
        do {
            _ = try await callUnaryJSON(
                method: "ManageSidecar",
                body: body,
                instanceUuidOverride: relayUuid,
                timeoutInterval: 10.0
            )
            return nil
        } catch {
            // Stopping the caller is not a failure of this request.
            try Task.checkCancellation()
            return error
        }
    }

    private static func automationSetupIssue(
        automationId: String,
        title: String,
        projectSlug: String,
        projectFailure: Error?,
        enableFailure: Error?
    ) -> AutomationSetupIssue? {
        let failures = [projectFailure, enableFailure].compactMap { $0 }
        guard !failures.isEmpty else { return nil }
        func details(_ language: AppLanguage) -> String {
            var lines: [String] = []
            for failure in failures {
                let line = PocketIonComputerFailureWords.sentence(failure, computer: PocketIonComputerWords.place, language: language)
                if !lines.contains(line) { lines.append(line) }
            }
            return lines.joined(separator: "\n")
        }
        return AutomationSetupIssue(
            automationId: automationId,
            title: title,
            missingProject: projectFailure == nil ? nil : projectSlug,
            isNotEnabled: enableFailure != nil,
            detail: details(.english),
            detailZh: details(.zhHans)
        )
    }

    public func createAutomation(
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        enableImmediately: Bool = true,
        instanceUuidOverride: String? = nil
    ) async throws -> AutomationItem {
        let isForComputer = isAutomationForComputer(
            projectSlug: projectSlug,
            projectId: projectId,
            instanceUuidOverride: instanceUuidOverride
        )
        let matchedCloudProjId = isForComputer
            ? nil
            : resolveCloudProjectIdForAutomation(projectSlug: projectSlug, explicitProjectId: projectId)
        let hasReachableLocal = channel != .cloudRelay || selectReachableRelayUuid(
            preferred: instanceUuidOverride ?? resolvedInstanceUuid,
            allowCrossHostFailover: true
        ) != nil
        let targetsCloud = instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid
            || projectSlug.lowercased().hasPrefix("cloud:")
            || projectSlug.caseInsensitiveCompare("Antigravity Cloud") == .orderedSame
            || matchedCloudProjId != nil
            || (!hasReachableLocal && !isForComputer)
        if targetsCloud {
            if channel == .cloudRelay && !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("CreateTrigger") {
                let startTs = Date()
                let reqBytes = DirectOnePlatformCodec.encodeCreateTriggerRequest(
                    displayName: displayName,
                    prompt: prompt,
                    cronExpression: cronExpression,
                    projectId: matchedCloudProjId,
                    timeZone: TimeZone.current.identifier,
                    enabled: enableImmediately
                )
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "CreateTrigger",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0
                )
                if case .ok(let payload) = res {
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    if let decoded = DirectOnePlatformCodec.decodeSingleTriggerResponse(
                        payload,
                        cloudProjectsById: cachedCloudProjectsById
                    ) {
                        cachedDirectCloudTriggerIds.insert(decoded.id)
                        Self.logStepSyncDiagnostic("CloudTrigger(directCloud) create OK id=\(String(decoded.id.prefix(24))) t=\(ms)ms")
                        return decoded
                    }
                    let fallbackId = UUID().uuidString.lowercased()
                    cachedDirectCloudTriggerIds.insert(fallbackId)
                    let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)
                    let slugLabel = matchedCloudProjId.flatMap { cachedCloudProjectsById[$0]?.name } ?? "Antigravity Cloud"
                    Self.logStepSyncDiagnostic("CloudTrigger(directCloud) create OK id=\(String(fallbackId.prefix(24))) t=\(ms)ms")
                    return AutomationItem(
                        id: fallbackId,
                        title: displayName,
                        projectSlug: slugLabel,
                        scheduleSummary: "\(slugLabel) · \(humanSched) · Flash",
                        section: enableImmediately ? .scheduled : .paused,
                        nextRunText: enableImmediately ? AutomationScheduleCodec.nextFireDescription(from: cronExpression) : "Paused",
                        lastRunText: enableImmediately ? "Created" : "Paused · New",
                        lastRunAt: enableImmediately ? Date() : nil,
                        descriptionText: description,
                        prompt: prompt,
                        cronExpression: cronExpression,
                        projectId: matchedCloudProjId,
                        allProjects: matchedCloudProjId == nil,
                        modelLabel: "Flash",
                        isEnabled: enableImmediately,
                        isScheduleBuiltin: true,
                        originInstanceUuid: DirectOnePlatformCodec.cloudTriggerOriginUuid
                    )
                }
            }
            if canQueryDesktopForRemoteTriggers() {
                let res = try await callUnaryJSON(
                    method: "CreateTrigger",
                    body: [
                        "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                        "trigger": .object(
                            Self.buildDesktopRemoteTriggerJSON(
                                state: enableImmediately ? "TRIGGER_STATE_ACTIVE" : "TRIGGER_STATE_PAUSED",
                                displayName: displayName,
                                prompt: prompt,
                                optionId: "cron",
                                cronExpression: cronExpression,
                                timeZone: TimeZone.current.identifier,
                                projectId: matchedCloudProjId
                            )
                        )
                    ],
                    allowCrossHostFailover: true,
                    timeoutInterval: 15.0
                )
                if let trigObj = res["trigger"]?.objectValue,
                   let decoded = Self.decodeDesktopRemoteTriggerJSON(
                       trigObj,
                       cloudProjectsById: cachedCloudProjectsById
                   ) {
                    cachedDirectCloudTriggerIds.insert(decoded.id)
                    return decoded
                }
                let fallbackId = UUID().uuidString.lowercased()
                cachedDirectCloudTriggerIds.insert(fallbackId)
                let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)
                let slugLabel = matchedCloudProjId.flatMap { cachedCloudProjectsById[$0]?.name } ?? "Antigravity Cloud"
                return AutomationItem(
                    id: fallbackId,
                    title: displayName,
                    projectSlug: slugLabel,
                    scheduleSummary: "\(slugLabel) · \(humanSched) · Flash",
                    section: enableImmediately ? .scheduled : .paused,
                    nextRunText: enableImmediately ? AutomationScheduleCodec.nextFireDescription(from: cronExpression) : "Paused",
                    lastRunText: enableImmediately ? "Created" : "Paused · New",
                    lastRunAt: enableImmediately ? Date() : nil,
                    descriptionText: description,
                    prompt: prompt,
                    cronExpression: cronExpression,
                    projectId: matchedCloudProjId,
                    allProjects: matchedCloudProjId == nil,
                    modelLabel: "Flash",
                    isEnabled: enableImmediately,
                    isScheduleBuiltin: true,
                    originInstanceUuid: DirectOnePlatformCodec.cloudTriggerOriginUuid
                )
            }
        }

        let relayUuid = instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride
        let resolvedLocalProjectId = await resolveLocalProjectIdIfNeeded(
            projectSlug: projectSlug,
            explicitProjectId: projectId,
            allProjects: allProjects,
            instanceUuidOverride: relayUuid
        )

        let sidecarId = AutomationScheduleCodec.makeSidecarId(from: displayName)
        let createBody = Self.buildManageSidecarConfigBody(
            sidecarId: sidecarId,
            action: .create,
            displayName: displayName,
            prompt: prompt,
            cronExpression: cronExpression,
            description: description,
            projectId: resolvedLocalProjectId,
            allProjects: resolvedLocalProjectId == nil && allProjects,
            modelArg: modelArg
        )

        do {
            let createResp = try await callUnaryJSON(
                method: "ManageSidecar",
                body: createBody,
                instanceUuidOverride: relayUuid,
                timeoutInterval: 15.0
            )
            let createdId = Self.nonEmptyString(createResp["sidecarId"]?.stringValue)
                ?? Self.nonEmptyString(createResp["sidecar_id"]?.stringValue)
                ?? sidecarId

            // Overlap optional project binding (`SET_PROJECT` / `SET_ALL_PROJECTS`) and `ENABLE` in
            // parallel (and skip `ENABLE` altogether when `CREATE` response already confirms enabled).
            let needsEnable = enableImmediately && !Self.isCreateSidecarResponseAlreadyEnabled(createResp)
            async let projectTask: Error? = {
                if let resolvedLocalProjectId {
                    return try await sidecarActionFailure(
                        sidecarId: createdId,
                        action: .setProject,
                        fields: ["projectId": .string(resolvedLocalProjectId)],
                        relayUuid: relayUuid
                    )
                }
                if allProjects {
                    return try await sidecarActionFailure(
                        sidecarId: createdId,
                        action: .setAllProjects,
                        fields: ["allProjects": .bool(true)],
                        relayUuid: relayUuid
                    )
                }
                return Self.namesLocalProject(projectSlug) ? Self.projectNotFound(projectSlug) : nil
            }()
            async let enableTask: Error? = needsEnable
                ? sidecarActionFailure(sidecarId: createdId, action: .enable, relayUuid: relayUuid)
                : nil
            let (projectFailure, enableFailure) = try await (projectTask, enableTask)

            // The item says what really became of the automation, not what was asked for.
            let isEnabled = enableImmediately && enableFailure == nil
            let hasProject = projectFailure == nil
            let humanSched = AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)
            let modelBadge = AutomationScheduleCodec.formatModelBadge(modelArg ?? "Flash")
            let slugLabel = projectSlug.isEmpty ? (allProjects ? "All projects" : "This Computer") : projectSlug
            let shownProject = hasProject ? slugLabel : "This Computer"
            return AutomationItem(
                id: createdId,
                title: displayName,
                projectSlug: shownProject,
                scheduleSummary: "\(shownProject) · \(humanSched) · \(modelBadge)",
                section: isEnabled ? .scheduled : .paused,
                nextRunText: isEnabled ? AutomationScheduleCodec.nextFireDescription(from: cronExpression) : "Paused",
                lastRunText: isEnabled ? "Created" : "Paused · New",
                lastRunAt: isEnabled ? Date() : nil,
                needsReview: false,
                isRunningNow: false,
                descriptionText: description,
                prompt: prompt,
                cronExpression: cronExpression,
                projectId: hasProject ? resolvedLocalProjectId : nil,
                allProjects: resolvedLocalProjectId == nil && allProjects && hasProject,
                modelLabel: modelBadge,
                isEnabled: isEnabled,
                isScheduleBuiltin: true,
                originInstanceUuid: relayUuid ?? resolvedInstanceUuid,
                modelArg: modelArg,
                setupIssue: Self.automationSetupIssue(
                    automationId: createdId,
                    title: displayName,
                    projectSlug: slugLabel,
                    projectFailure: projectFailure,
                    enableFailure: enableFailure
                )
            )
        } catch {
            if channel == .directHost && Self.isMethodUnimplementedError(error) {
                let res = try await callUnaryJSON(
                    method: "CreateAutomation",
                    body: [
                        "prompt": .string(prompt),
                        "projectSlug": .string(projectSlug)
                    ]
                )
                let id = res["id"]?.stringValue ?? sidecarId
                return AutomationItem(
                    id: id,
                    title: displayName,
                    projectSlug: projectSlug,
                    scheduleSummary: "\(projectSlug) · \(AutomationScheduleCodec.humanReadableSchedule(from: cronExpression)) · Flash",
                    section: .scheduled,
                    nextRunText: AutomationScheduleCodec.nextFireDescription(from: cronExpression),
                    lastRunText: "Created",
                    lastRunAt: Date(),
                    prompt: prompt,
                    cronExpression: cronExpression
                )
            }
            throw error
        }
    }

    public func updateAutomation(
        automationId: String,
        displayName: String,
        prompt: String,
        cronExpression: String,
        projectSlug: String,
        projectId: String? = nil,
        allProjects: Bool = false,
        movesProject: Bool = false,
        modelArg: String? = nil,
        description: String = "",
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if isCloudTrigger {
            let cloudProjId = resolveCloudProjectIdForAutomation(projectSlug: projectSlug, explicitProjectId: projectId)
            var notFoundDetail: String? = nil
            if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
                let startTs = Date()
                let reqBytes = DirectOnePlatformCodec.encodeUpdateTriggerRequest(
                    triggerId: automationId,
                    displayName: displayName,
                    prompt: prompt,
                    cronExpression: cronExpression.isEmpty ? nil : cronExpression,
                    timeZone: TimeZone.current.identifier,
                    projectId: cloudProjId
                )
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "UpdateTrigger",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0
                )
                switch res {
                case .ok:
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudTrigger(directCloud) update OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                    return
                case .notFound(let detail):
                    notFoundDetail = detail
                case .unavailable:
                    break
                }
            }
            if canQueryDesktopForRemoteTriggers() {
                let cleanId = DirectOnePlatformCodec.stripCloudTriggerPrefix(automationId)
                var mask: [String] = []
                if !displayName.isEmpty { mask.append("display_name") }
                if !prompt.isEmpty { mask.append("prompt") }
                if !cronExpression.isEmpty { mask.append("fields") }
                if cloudProjId != nil { mask.append("project_id") }
                _ = try await callUnaryJSON(
                    method: "UpdateTrigger",
                    body: [
                        "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                        "trigger": .object(
                            Self.buildDesktopRemoteTriggerJSON(
                                triggerId: cleanId,
                                displayName: displayName,
                                prompt: prompt,
                                optionId: cronExpression.isEmpty ? nil : "cron",
                                cronExpression: cronExpression.isEmpty ? nil : cronExpression,
                                timeZone: cronExpression.isEmpty ? nil : TimeZone.current.identifier,
                                projectId: cloudProjId
                            )
                        ),
                        "updateMask": .array(mask.map { .string($0) })
                    ],
                    allowCrossHostFailover: true,
                    timeoutInterval: 15.0
                )
                return
            }
            if let notFoundDetail {
                throw AntigravityRPCError.httpError(statusCode: 404, body: notFoundDetail)
            }
            if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud trigger update unavailable")
            }
        }

        let relayUuid = instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride
        let resolvedLocalProjectId = await resolveLocalProjectIdIfNeeded(
            projectSlug: projectSlug,
            explicitProjectId: projectId,
            allProjects: allProjects,
            instanceUuidOverride: relayUuid
        )
        // Looked up first: when the project is gone, nothing is saved.
        if movesProject, resolvedLocalProjectId == nil, !allProjects {
            throw Self.projectNotFound(projectSlug)
        }

        let body = Self.buildManageSidecarConfigBody(
            sidecarId: automationId,
            action: .update,
            displayName: displayName,
            prompt: prompt,
            cronExpression: cronExpression,
            description: description,
            projectId: resolvedLocalProjectId,
            allProjects: resolvedLocalProjectId == nil && allProjects,
            modelArg: modelArg
        )
        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: body,
            instanceUuidOverride: relayUuid,
            timeoutInterval: 15.0
        )
        guard movesProject else { return }
        // `UPDATE` leaves the project alone, so moving a local automation is a request of its own.
        var moveBody: [String: JSONValue] = ["sidecarId": .string(automationId)]
        if let resolvedLocalProjectId {
            moveBody["action"] = .string(SidecarManageAction.setProject.rawValue)
            moveBody["projectId"] = .string(resolvedLocalProjectId)
        } else {
            moveBody["action"] = .string(SidecarManageAction.setAllProjects.rawValue)
            moveBody["allProjects"] = .bool(true)
        }
        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: moveBody,
            instanceUuidOverride: relayUuid,
            timeoutInterval: 10.0
        )
    }

    public func triggerAutomationNow(
        automationId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if isCloudTrigger {
            var notFoundDetail: String? = nil
            if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
                let startTs = Date()
                let reqBody = ProtobufStepCodec.encodeRunTriggerRequest(triggerId: automationId)
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "RunTrigger",
                    requestBody: reqBody,
                    timeoutInterval: 10.0
                )
                switch res {
                case .ok:
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudTrigger(directCloud) run OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                    return
                case .notFound(let detail):
                    notFoundDetail = detail
                case .unavailable:
                    break
                }
            }
            if canQueryDesktopForRemoteTriggers() {
                _ = try await callUnaryJSON(
                    method: "RunTrigger",
                    body: [
                        "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                        "triggerId": .string(DirectOnePlatformCodec.stripCloudTriggerPrefix(automationId))
                    ],
                    allowCrossHostFailover: true,
                    timeoutInterval: 12.0
                )
                return
            }
            if let notFoundDetail {
                throw AntigravityRPCError.httpError(statusCode: 404, body: notFoundDetail)
            }
            if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud trigger run unavailable")
            }
        }

        do {
            _ = try await callUnaryJSON(
                method: "ManageSidecar",
                body: [
                    "sidecarId": .string(automationId),
                    "action": .string(SidecarManageAction.runNow.rawValue)
                ],
                instanceUuidOverride: instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride,
                timeoutInterval: 15.0
            )
        } catch {
            if channel == .directHost && Self.isMethodUnimplementedError(error) {
                _ = try await callUnaryJSON(
                    method: "TriggerAutomationNow",
                    body: ["automationId": .string(automationId)]
                )
                return
            }
            throw error
        }
    }

    public func setAutomationPaused(
        automationId: String,
        isPaused: Bool,
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if isCloudTrigger {
            var notFoundDetail: String? = nil
            if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
                let startTs = Date()
                let reqBytes = DirectOnePlatformCodec.encodeUpdateTriggerStateRequest(
                    triggerId: automationId,
                    paused: isPaused
                )
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "UpdateTrigger",
                    requestBody: reqBytes,
                    timeoutInterval: 12.0
                )
                switch res {
                case .ok:
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudTrigger(directCloud) state=\(isPaused ? "paused" : "active") OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                    return
                case .notFound(let detail):
                    notFoundDetail = detail
                case .unavailable:
                    break
                }
            }
            if canQueryDesktopForRemoteTriggers() {
                let cleanId = DirectOnePlatformCodec.stripCloudTriggerPrefix(automationId)
                _ = try await callUnaryJSON(
                    method: "UpdateTrigger",
                    body: [
                        "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                        "trigger": .object(
                            Self.buildDesktopRemoteTriggerJSON(
                                triggerId: cleanId,
                                state: isPaused ? "TRIGGER_STATE_PAUSED" : "TRIGGER_STATE_ACTIVE"
                            )
                        ),
                        "updateMask": .array([.string("state")])
                    ],
                    allowCrossHostFailover: true,
                    timeoutInterval: 12.0
                )
                return
            }
            if let notFoundDetail {
                throw AntigravityRPCError.httpError(statusCode: 404, body: notFoundDetail)
            }
            if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud trigger update unavailable")
            }
        }

        let action: SidecarManageAction = isPaused ? .disable : .enable
        do {
            _ = try await callUnaryJSON(
                method: "ManageSidecar",
                body: [
                    "sidecarId": .string(automationId),
                    "action": .string(action.rawValue)
                ],
                instanceUuidOverride: instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride,
                timeoutInterval: 12.0
            )
        } catch {
            if channel == .directHost && Self.isMethodUnimplementedError(error) {
                _ = try await callUnaryJSON(
                    method: "SetAutomationPaused",
                    body: [
                        "automationId": .string(automationId),
                        "isPaused": .bool(isPaused)
                    ]
                )
                return
            }
            throw error
        }
    }

    public func deleteAutomation(
        automationId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        let isCloudTrigger = DirectOnePlatformCodec.isCloudTriggerAutomationId(
            automationId,
            originInstanceUuid: instanceUuidOverride
        ) || cachedDirectCloudTriggerIds.contains(automationId)
        if isCloudTrigger {
            var notFoundDetail: String? = nil
            if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
                let startTs = Date()
                let reqBody = ProtobufStepCodec.encodeDeleteTriggerRequest(triggerId: automationId)
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "DeleteTrigger",
                    requestBody: reqBody,
                    timeoutInterval: 10.0
                )
                switch res {
                case .ok:
                    cachedDirectCloudTriggerIds.remove(automationId)
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudTrigger(directCloud) delete OK id=\(String(automationId.prefix(24))) t=\(ms)ms")
                    return
                case .notFound(let detail):
                    notFoundDetail = detail
                case .unavailable:
                    break
                }
            }
            if canQueryDesktopForRemoteTriggers() {
                _ = try await callUnaryJSON(
                    method: "DeleteTrigger",
                    body: [
                        "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                        "triggerId": .string(DirectOnePlatformCodec.stripCloudTriggerPrefix(automationId)),
                        "abortActiveRuns": .bool(true)
                    ],
                    allowCrossHostFailover: true,
                    timeoutInterval: 12.0
                )
                cachedDirectCloudTriggerIds.remove(automationId)
                return
            }
            if let notFoundDetail {
                throw AntigravityRPCError.httpError(statusCode: 404, body: notFoundDetail)
            }
            if instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud trigger delete unavailable")
            }
        }

        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: [
                "sidecarId": .string(automationId),
                "action": .string(SidecarManageAction.delete.rawValue)
            ],
            instanceUuidOverride: instanceUuidOverride == DirectOnePlatformCodec.cloudTriggerOriginUuid ? nil : instanceUuidOverride,
            timeoutInterval: 12.0
        )
    }

    public func restartAutomation(
        automationId: String,
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "ManageSidecar",
            body: [
                "sidecarId": .string(automationId),
                "action": .string(SidecarManageAction.restart.rawValue)
            ],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: 12.0
        )
    }

    /// Queries available Cloud Automation (Remote Trigger) options and offline Google OAuth consent state
    /// via 1-hop Direct OnePlatform `JetskiRemoteAgentProxyService/ListTriggerOptions` (with Desktop
    /// `LanguageServerService/ListTriggerOptions` fallback).
    ///
    /// Security: Never logs `oauthAuthorizeUri`.
    public func listCloudTriggerOptions(agentId: String? = nil) async throws -> CloudTriggerAuthState {
        let startTs = Date()
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("ListTriggerOptions") {
            let reqBytes = DirectOnePlatformCodec.encodeListTriggerOptionsRequest(agentId: agentId)
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "ListTriggerOptions",
                requestBody: reqBytes,
                timeoutInterval: 8.0
            )
            switch res {
            case .ok(let payload):
                let decoded = DirectOnePlatformCodec.decodeListTriggerOptionsResponse(payload)
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudTriggerOptions(directCloud) OK options=\(decoded.options.count) consentRequired=\(decoded.oauthConsentRequired) t=\(ms)ms"
                )
                if !decoded.options.isEmpty || decoded.oauthConsentRequired || !canQueryDesktopForRemoteTriggers() {
                    return decoded
                }
            case .notFound:
                unsupportedDirectOnePlatformMethods.insert("ListTriggerOptions")
            case .unavailable:
                break
            }
        }

        guard canQueryDesktopForRemoteTriggers() else {
            return CloudTriggerAuthState()
        }

        var body: [String: JSONValue] = [
            "backend": .string("BACKEND_TYPE_REMOTE_AICODE")
        ]
        if let trimmed = agentId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            body["agentId"] = .string(trimmed)
        }
        do {
            let res = try await callUnaryJSON(
                method: "ListTriggerOptions",
                body: body,
                allowCrossHostFailover: true,
                timeoutInterval: 8.0
            )
            return Self.decodeTriggerOptionsJSON(res)
        } catch {
            if case AntigravityRPCError.unauthorized = error {
                throw error
            }
            if Self.isMethodUnimplementedError(error) || ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                return CloudTriggerAuthState()
            }
            throw error
        }
    }

    /// Renews credentials for active Cloud Automations via 1-hop Direct OnePlatform
    /// `JetskiRemoteAgentProxyService/RenewTriggerCredentials` (with Desktop fallback).
    public func renewCloudTriggerCredentials(
        triggerIds: [String] = [],
        agentId: String? = nil
    ) async throws -> CloudTriggerRenewCredentialsResult {
        let startTs = Date()
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("RenewTriggerCredentials") {
            let reqBytes = DirectOnePlatformCodec.encodeRenewTriggerCredentialsRequest(
                triggerIds: triggerIds,
                agentId: agentId
            )
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "RenewTriggerCredentials",
                requestBody: reqBytes,
                timeoutInterval: 15.0
            )
            switch res {
            case .ok(let payload):
                let decoded = DirectOnePlatformCodec.decodeRenewTriggerCredentialsResponse(payload)
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic(
                    "CloudTriggerRenew(directCloud) OK renewed=\(decoded.renewedCount)/\(decoded.triggerCount) t=\(ms)ms"
                )
                return decoded
            case .notFound(let detail):
                throw AntigravityRPCError.httpError(statusCode: 404, body: detail)
            case .unavailable:
                break
            }
        }

        var body: [String: JSONValue] = [
            "backend": .string("BACKEND_TYPE_REMOTE_AICODE")
        ]
        if !triggerIds.isEmpty {
            let cleaned = triggerIds.map { DirectOnePlatformCodec.stripCloudTriggerPrefix($0).trimmingCharacters(in: .whitespacesAndNewlines) }
                .filter { !$0.isEmpty }
            if !cleaned.isEmpty {
                body["triggerIds"] = .array(cleaned.map { .string($0) })
            }
        }
        if let trimmed = agentId?.trimmingCharacters(in: .whitespacesAndNewlines), !trimmed.isEmpty {
            body["agentId"] = .string(trimmed)
        }
        let res = try await callUnaryJSON(
            method: "RenewTriggerCredentials",
            body: body,
            allowCrossHostFailover: true,
            timeoutInterval: 15.0
        )
        let renewed = res["renewedCount"]?.intValue ?? res["renewed_count"]?.intValue ?? 0
        let total = res["triggerCount"]?.intValue ?? res["trigger_count"]?.intValue ?? 0
        let refreshRequired = res["agentCredentialRefreshRequired"]?.boolValue
            ?? res["agent_credential_refresh_required"]?.boolValue
            ?? false
        return CloudTriggerRenewCredentialsResult(
            renewedCount: renewed,
            triggerCount: total,
            agentCredentialRefreshRequired: refreshRequired
        )
    }

    private static func decodeTriggerOptionsJSON(_ obj: [String: JSONValue]) -> CloudTriggerAuthState {
        let rawOptions = obj["options"]?.arrayValue
            ?? obj["triggerOptions"]?.arrayValue
            ?? obj["trigger_options"]?.arrayValue
            ?? []
        let options: [CloudTriggerOption] = rawOptions.compactMap { entry in
            guard let o = entry.objectValue,
                  let id = o["id"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !id.isEmpty else {
                return nil
            }
            let displayName = (o["displayName"]?.stringValue ?? o["display_name"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let description = (o["description"]?.stringValue ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let category: Int = {
                if let intVal = o["category"]?.intValue { return intVal }
                let strVal = o["category"]?.stringValue ?? ""
                return strVal.localizedCaseInsensitiveContains("EVENT") ? 2 : 1
            }()
            let optConsent = o["oauthConsentRequired"]?.boolValue ?? o["oauth_consent_required"]?.boolValue ?? false
            let optUri = (o["oauthAuthorizeUri"]?.stringValue ?? o["oauth_authorize_uri"]?.stringValue ?? "")
                .trimmingCharacters(in: .whitespacesAndNewlines)
            return CloudTriggerOption(
                id: id,
                displayName: displayName.isEmpty ? id : displayName,
                description: description,
                category: category,
                oauthConsentRequired: optConsent,
                oauthAuthorizeUri: optConsent && !optUri.isEmpty ? optUri : nil
            )
        }
        let consent = obj["oauthConsentRequired"]?.boolValue ?? obj["oauth_consent_required"]?.boolValue ?? false
        let uri = (obj["oauthAuthorizeUri"]?.stringValue ?? obj["oauth_authorize_uri"]?.stringValue ?? "")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        return CloudTriggerAuthState(
            options: options,
            oauthConsentRequired: consent,
            oauthAuthorizeUri: consent && !uri.isEmpty ? uri : nil
        )
    }

}
