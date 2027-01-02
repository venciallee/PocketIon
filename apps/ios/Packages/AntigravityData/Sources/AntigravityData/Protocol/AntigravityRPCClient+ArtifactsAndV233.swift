import Foundation

/// Artifacts, Plan/Diff review comments, Git VCS, Overview, Side Questions, Permissions, and Customizations RPCs.
extension AntigravityRPCClient {
    // MARK: - Artifacts & Turn Diff RPC (`UE11`, `UE12` + Git VCS)

    internal func recordStreamedArtifactSnapshots(cascadeId: String, snapshots: [ArtifactSnapshot]) {
        let bare = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let key = bare.isEmpty ? cascadeId.trimmingCharacters(in: .whitespacesAndNewlines) : bare
        guard !key.isEmpty else { return }
        streamedArtifactSnapshotsOrder.removeAll { $0 == key }
        streamedArtifactSnapshotsOrder.append(key)
        streamedArtifactSnapshotsByCascadeId[key] = snapshots
        while streamedArtifactSnapshotsOrder.count > 64 {
            let oldest = streamedArtifactSnapshotsOrder.removeFirst()
            streamedArtifactSnapshotsByCascadeId.removeValue(forKey: oldest)
        }
    }

    internal func cachedStreamedArtifactSnapshots(cascadeId: String) -> [ArtifactSnapshot]? {
        let bare = AntigravityCloudDetector.bareCascadeIdentifier(cascadeId)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        let key = bare.isEmpty ? cascadeId.trimmingCharacters(in: .whitespacesAndNewlines) : bare
        guard !key.isEmpty else { return nil }
        return streamedArtifactSnapshotsByCascadeId[key]
    }

    internal func directCloudUnaryError(
        detail: String?,
        defaultMessage: String,
        sawNotFound: Bool = false
    ) -> AntigravityRPCError {
        let trimmed = detail?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if trimmed.hasPrefix("auth-401") {
            return .unauthorized(trimmed)
        }
        if trimmed.hasPrefix("auth-403") {
            return .httpError(statusCode: 403, body: trimmed)
        }
        return .httpError(
            statusCode: sawNotFound ? 404 : 503,
            body: trimmed.isEmpty ? defaultMessage : trimmed
        )
    }

    public func getArtifactSnapshots(
        cascadeId: String,
        instanceUuidOverride: String? = nil,
        isCloudHint: Bool = false
    ) async throws -> [ArtifactSnapshot] {
        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isCloud = channel == .cloudRelay
            && !trimmedCid.isEmpty
            && isKnownCloudCascade(trimmedCid, isCloudHint: isCloudHint)
        if isCloud {
            if directOnePlatformCloudUnsupported {
                if let cached = cachedStreamedArtifactSnapshots(cascadeId: trimmedCid) {
                    return cached
                }
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud GetConversation unavailable")
            }
            let candidates = buildDirectCloudConversationCandidates(for: trimmedCid)
            var lastErrorDetail: String?
            var sawNotFound = false
            candidateLoop: for candidate in candidates {
                let reqBytes = ProtobufStepCodec.encodeGetConversationRequest(
                    conversationId: candidate,
                    pageToken: nil,
                    pageSize: 1
                )
                let directRes = try await callDirectOnePlatformUnary(
                    rpcMethod: "GetConversation",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                )
                switch directRes {
                case .ok(let data):
                    if !candidate.isEmpty {
                        recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                    }
                    let page = ProtobufStepCodec.decodeGetConversationResponse(data, cascadeId: trimmedCid)
                    if page.hasArtifactSnapshotsUpdate {
                        recordStreamedArtifactSnapshots(cascadeId: trimmedCid, snapshots: page.artifactSnapshots)
                        return page.artifactSnapshots
                    }
                    return cachedStreamedArtifactSnapshots(cascadeId: trimmedCid) ?? []
                case .notFound(let detail):
                    sawNotFound = true
                    lastErrorDetail = detail
                    continue
                case .unavailable(let detail):
                    lastErrorDetail = detail
                    break candidateLoop
                }
            }
            throw directCloudUnaryError(
                detail: lastErrorDetail,
                defaultMessage: "Cloud artifact snapshots unavailable",
                sawNotFound: sawNotFound
            )
        }
        let res = try await callUnaryJSON(
            method: "GetArtifactSnapshots",
            body: ["cascadeId": .string(cascadeId)],
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: 8.0
        )
        let arr = res["artifacts"]?.arrayValue
            ?? res["artifactSnapshots"]?.arrayValue
            ?? res["artifact_snapshots"]?.arrayValue
            ?? res["snapshots"]?.arrayValue
            ?? []
        return arr.compactMap { item -> ArtifactSnapshot? in
            guard let obj = item.objectValue else { return nil }
            let path = Self.nonEmptyString(obj["artifactAbsoluteUri"]?.stringValue)
                ?? Self.nonEmptyString(obj["artifactPath"]?.stringValue)
                ?? Self.nonEmptyString(obj["path"]?.stringValue)
                ?? Self.nonEmptyString(obj["fileUri"]?.stringValue)
                ?? Self.nonEmptyString(obj["uri"]?.stringValue)
                ?? Self.nonEmptyString(obj["artifactName"]?.stringValue)
            guard let path, !path.isEmpty else { return nil }
            let metadata = obj["artifactMetadata"]?.objectValue
            let urlPayload = obj["urlArtifactPayload"]?.objectValue
            let rawKindStr = Self.nonEmptyString(obj["kind"]?.stringValue)
            let resolvedKind = ArtifactSnapshot.inferKind(
                rawKindStr: rawKindStr,
                path: path,
                hasUrlPayload: urlPayload != nil
            )
            let content = obj["content"]?.stringValue
                ?? obj["textContent"]?.stringValue
                ?? obj["body"]?.stringValue
                ?? urlPayload?["url"]?.stringValue
                ?? ""
            let title = Self.nonEmptyString(obj["title"]?.stringValue)
                ?? Self.nonEmptyString(urlPayload?["title"]?.stringValue)
                ?? Self.nonEmptyString(obj["artifactName"]?.stringValue)
                ?? (path as NSString).lastPathComponent
            let summary = Self.nonEmptyString(obj["summary"]?.stringValue)
                ?? Self.nonEmptyString(metadata?["summary"]?.stringValue)
                ?? ""
            let requestFeedback = obj["requestFeedback"]?.boolValue
                ?? metadata?["requestFeedback"]?.boolValue
                ?? false
            let rawUserFacing = obj["userFacing"]?.boolValue
                ?? metadata?["userFacing"]?.boolValue
                ?? true
            let userFacing = rawUserFacing && !ArtifactSnapshot.isInternalOrUploadedPath(path)
            let version = obj["version"]?.intValue
                ?? metadata?["version"]?.intValue
                ?? 1
            return ArtifactSnapshot(
                artifactPath: path,
                title: title,
                summary: summary,
                kind: resolvedKind.kind,
                content: content,
                requestFeedback: requestFeedback,
                userFacing: userFacing,
                version: version,
                // Not part of the answer; `mergeUserVisible` takes it from the step that wrote the file.
                updatedAt: Date(timeIntervalSince1970: 0),
                rawKindName: resolvedKind.rawKindName
            )
        }
    }

    private static func isTextualEmbedMime(_ mime: String) -> Bool {
        let lower = mime.lowercased()
        return lower.hasPrefix("text/")
            || lower.contains("svg")
            || lower.contains("json")
            || lower.contains("javascript")
            // `application/xml` & `+xml`, but not Office `vnd.openxmlformats-*` binaries.
            || lower.hasSuffix("/xml")
            || lower.hasSuffix("+xml")
    }

    private struct ReadFileChunkResult {
        let data: Data
        let isTruncated: Bool
        let nextByteOffset: Int64?
    }

    private static func buildResolvedEmbedResource(
        uri: String,
        normalizedTarget: String,
        mime: String,
        bytes: Data,
        source: EmbedResourceSource,
        isTruncated: Bool = false,
        nextByteOffset: Int64? = nil
    ) -> ResolvedEmbedResource {
        let isTextual = isTextualEmbedMime(mime)
        let trimCount = (isTextual && isTruncated)
            ? ResolvedEmbedResource.trimIncompleteTrailingUTF8Count(bytes)
            : 0
        let cleanBytes: Data = (trimCount > 0 && trimCount < bytes.count)
            ? bytes.prefix(bytes.count - trimCount)
            : bytes
        let adjustedNextOffset: Int64? = (isTruncated && nextByteOffset != nil)
            ? max(0, nextByteOffset! - Int64(trimCount))
            : nextByteOffset
        let effectiveTruncated = isTruncated && (adjustedNextOffset ?? 0) > 0
        let text: String? = isTextual ? ResolvedEmbedResource.decodePreviewText(cleanBytes) : nil
        return ResolvedEmbedResource(
            uri: uri,
            normalizedPath: normalizedTarget,
            mimeType: mime,
            textContent: text,
            binaryData: cleanBytes,
            source: source,
            isTruncated: effectiveTruncated,
            nextByteOffset: effectiveTruncated ? adjustedNextOffset : nil
        )
    }

    /// One way to a file: nil if it failed, so the next one is tried. Being called off ends all of them.
    private func askForFile(
        method: String,
        body: [String: JSONValue],
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval,
        signIn: inout EmbedSignInEvidence
    ) async throws -> [String: JSONValue]? {
        do {
            let res = try await callUnaryJSON(
                method: method,
                body: body,
                instanceUuidOverride: instanceUuidOverride,
                timeoutInterval: timeoutInterval
            )
            signIn.accepted()
            return res
        } catch {
            try Task.checkCancellation()
            signIn.failed(error)
            return nil
        }
    }

    private func readDesktopFileViaReadFileRPC(
        fileUri: String,
        cascadeId: String,
        maxBytes: Int,
        instanceUuidOverride: String?,
        startOffset: Int64 = 0,
        signIn: inout EmbedSignInEvidence
    ) async throws -> ReadFileChunkResult? {
        var accumulated = Data()
        let baseOffset = max(0, startOffset)
        var offset: Int64 = baseOffset
        var lastTruncated = false
        for _ in 0..<16 {
            try Task.checkCancellation()
            var body: [String: JSONValue] = [
                "uri": .string(fileUri),
                "userInitiated": .bool(true)
            ]
            if !cascadeId.isEmpty {
                body["conversationId"] = .string(cascadeId)
            }
            if offset > 0 {
                body["offset"] = .int(Int(offset))
            }
            guard let res = try await askForFile(
                method: "ReadFile",
                body: body,
                instanceUuidOverride: instanceUuidOverride,
                timeoutInterval: 15.0,
                signIn: &signIn
            ) else {
                break
            }
            guard let rawContent = res["content"]?.stringValue, !rawContent.isEmpty else {
                break
            }
            let chunk: Data
            if let decoded = Data(base64Encoded: rawContent, options: .ignoreUnknownCharacters), !decoded.isEmpty {
                chunk = decoded
            } else if res["encoding"]?.stringValue?.lowercased() == "utf-8" {
                chunk = Data(rawContent.utf8)
            } else {
                break
            }
            accumulated.append(chunk)
            let truncated = res["truncated"]?.boolValue ?? false
            lastTruncated = truncated
            offset = baseOffset + Int64(accumulated.count)
            if !truncated || accumulated.count >= maxBytes {
                break
            }
        }
        guard !accumulated.isEmpty else { return nil }
        return ReadFileChunkResult(
            data: accumulated,
            isTruncated: lastTruncated,
            nextByteOffset: lastTruncated ? offset : nil
        )
    }

    private func readDirectCloudFileViaOnePlatform(
        fileUri: String,
        cascadeId: String,
        maxBytes: Int,
        startOffset: Int64 = 0,
        signIn: inout EmbedSignInEvidence
    ) async throws -> ReadFileChunkResult? {
        guard channel == .cloudRelay, !directOnePlatformCloudUnsupported else { return nil }
        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let candidates = trimmedCid.isEmpty ? [""] : buildDirectCloudConversationCandidates(for: trimmedCid)
        guard !candidates.isEmpty else { return nil }

        let baseOffset = max(0, startOffset)
        for candidate in candidates {
            var accumulated = Data()
            var offset: Int64 = baseOffset
            var foundMatch = false
            var lastTruncated = false
            for _ in 0..<16 {
                try Task.checkCancellation()
                let reqBytes = DirectOnePlatformCodec.encodeReadFileRequest(
                    uri: fileUri,
                    conversationId: candidate,
                    userInitiated: true,
                    offset: offset
                )
                guard let res = try? await callDirectOnePlatformUnary(
                    rpcMethod: "ReadFile",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                ) else {
                    try Task.checkCancellation()
                    break
                }
                signIn.answeredByCloud(res)
                switch res {
                case .ok(let data):
                    foundMatch = true
                    if !trimmedCid.isEmpty && !candidate.isEmpty {
                        recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                    }
                    let decoded = DirectOnePlatformCodec.decodeReadFileResponse(data)
                    if decoded.content.isEmpty {
                        return accumulated.isEmpty ? nil : ReadFileChunkResult(
                            data: accumulated,
                            isTruncated: lastTruncated,
                            nextByteOffset: lastTruncated ? offset : nil
                        )
                    }
                    accumulated.append(decoded.content)
                    lastTruncated = decoded.truncated
                    offset = baseOffset + Int64(accumulated.count)
                    if !decoded.truncated || accumulated.count >= maxBytes {
                        return ReadFileChunkResult(
                            data: accumulated,
                            isTruncated: lastTruncated,
                            nextByteOffset: lastTruncated ? offset : nil
                        )
                    }
                case .notFound:
                    break
                case .unavailable:
                    return accumulated.isEmpty ? nil : ReadFileChunkResult(
                        data: accumulated,
                        isTruncated: lastTruncated,
                        nextByteOffset: lastTruncated ? offset : nil
                    )
                }
                if !foundMatch { break }
            }
            if !accumulated.isEmpty {
                return ReadFileChunkResult(
                    data: accumulated,
                    isTruncated: lastTruncated,
                    nextByteOffset: lastTruncated ? offset : nil
                )
            }
        }
        return nil
    }

    /// Resolves a host-local `file:///...` artifact (HTML widget, SVG, image, video, PDF, or Markdown)
    /// through upstream `ReadFile` (Desktop `LanguageServerService` & Cloud Direct
    /// `JetskiRemoteAgentProxyService`), Companion Bridge `ReadArtifactFile`, `GetArtifactSnapshots`,
    /// or legacy `GetRevisionArtifact` across both Direct LAN and Cloud Relay channels.
    ///
    /// Returns nil if none of them has it. Throws `AntigravityRPCError.unauthorized` if none has it because the
    /// sign-in was refused.
    public func fetchRemoteArtifactResource(
        uri: String,
        cascadeId: String,
        instanceUuidOverride: String? = nil,
        startOffset: Int64 = 0,
        maxBytesOverride: Int? = nil
    ) async throws -> ResolvedEmbedResource? {
        let normalizedTarget = ResolvedEmbedResource.normalizePath(uri)
        let targetBaseName = (normalizedTarget as NSString).lastPathComponent.lowercased()
        guard !normalizedTarget.isEmpty else { return nil }
        let fileUri = ResolvedEmbedResource.toFileURIIfLocalPath(uri)
        let mime = ResolvedEmbedResource.inferredMimeType(for: uri)
        let maxBytes = max(1, maxBytesOverride ?? ResolvedEmbedResource.maxPreviewBytes(for: uri))
        let safeOffset = max(0, startOffset)
        let isKnownCloud = channel == .cloudRelay
            && !cascadeId.isEmpty
            && isKnownCloudCascade(cascadeId, isCloudHint: false)
        var signIn = EmbedSignInEvidence()

        // 1. Direct Cloud OnePlatform `JetskiRemoteAgentProxyService/ReadFile` for known Cloud conversations
        var triedDirectCloud = false
        if isKnownCloud {
            triedDirectCloud = true
            if let chunk = try await readDirectCloudFileViaOnePlatform(
                fileUri: fileUri,
                cascadeId: cascadeId,
                maxBytes: maxBytes,
                startOffset: safeOffset,
                signIn: &signIn
            ) {
                return Self.buildResolvedEmbedResource(
                    uri: uri,
                    normalizedTarget: normalizedTarget,
                    mime: mime,
                    bytes: chunk.data,
                    source: .remoteHost,
                    isTruncated: chunk.isTruncated,
                    nextByteOffset: chunk.nextByteOffset
                )
            }
        }

        // 2. Upstream `LanguageServerService/ReadFile` (works over Direct LAN & Official Cloud Relay!)
        if let chunk = try await readDesktopFileViaReadFileRPC(
            fileUri: fileUri,
            cascadeId: cascadeId,
            maxBytes: maxBytes,
            instanceUuidOverride: instanceUuidOverride,
            startOffset: safeOffset,
            signIn: &signIn
        ) {
            return Self.buildResolvedEmbedResource(
                uri: uri,
                normalizedTarget: normalizedTarget,
                mime: mime,
                bytes: chunk.data,
                source: .remoteHost,
                isTruncated: chunk.isTruncated,
                nextByteOffset: chunk.nextByteOffset
            )
        }

        // Offset-based continuation only works with `ReadFile`; never fall back to offset-unaware endpoints
        // that would duplicate the start of the file.
        if safeOffset > 0 {
            if channel == .cloudRelay && !triedDirectCloud && !cascadeId.isEmpty {
                if let chunk = try await readDirectCloudFileViaOnePlatform(
                    fileUri: fileUri,
                    cascadeId: cascadeId,
                    maxBytes: maxBytes,
                    startOffset: safeOffset,
                    signIn: &signIn
                ) {
                    return Self.buildResolvedEmbedResource(
                        uri: uri,
                        normalizedTarget: normalizedTarget,
                        mime: mime,
                        bytes: chunk.data,
                        source: .remoteHost,
                        isTruncated: chunk.isTruncated,
                        nextByteOffset: chunk.nextByteOffset
                    )
                }
            }
            try signIn.throwIfExpired()
            return nil
        }

        // 3. Companion Bridge / Direct LAN `ReadArtifactFile` fallback (older bridge versions)
        if channel == .directHost {
            if let res = try await askForFile(
                method: "ReadArtifactFile",
                body: [
                    "uri": .string(fileUri),
                    "path": .string(normalizedTarget),
                    "cascadeId": .string(cascadeId)
                ],
                timeoutInterval: 8.0,
                signIn: &signIn
            ), res["ok"]?.boolValue != false,
               let rawContent = res["content"]?.stringValue,
               !rawContent.isEmpty {
                let respMime = res["mimeType"]?.stringValue ?? mime
                let encoding = (res["encoding"]?.stringValue ?? "utf-8").lowercased()
                if encoding == "base64", let data = Data(base64Encoded: rawContent, options: .ignoreUnknownCharacters) {
                    return Self.buildResolvedEmbedResource(
                        uri: uri,
                        normalizedTarget: normalizedTarget,
                        mime: respMime,
                        bytes: data,
                        source: .remoteHost
                    )
                } else {
                    return ResolvedEmbedResource(
                        uri: uri,
                        normalizedPath: normalizedTarget,
                        mimeType: respMime,
                        textContent: rawContent,
                        binaryData: Data(rawContent.utf8),
                        source: .remoteHost
                    )
                }
            }
        }

        // 4. Upstream `LanguageServerService/GetArtifactSnapshots` (or Direct Cloud `GetConversation` for Cloud conversations)
        if !cascadeId.isEmpty {
            var snapshots: [ArtifactSnapshot] = []
            do {
                snapshots = try await getArtifactSnapshots(
                    cascadeId: cascadeId,
                    instanceUuidOverride: instanceUuidOverride,
                    isCloudHint: triedDirectCloud
                )
                signIn.accepted()
            } catch {
                try Task.checkCancellation()
                signIn.failed(error)
            }
            if let matched = snapshots.first(where: { snap in
                let snapNorm = ResolvedEmbedResource.normalizePath(snap.artifactPath)
                if snapNorm == normalizedTarget { return true }
                if !targetBaseName.isEmpty && (snapNorm as NSString).lastPathComponent.lowercased() == targetBaseName {
                    return true
                }
                return false
            }), !matched.content.isEmpty {
                return ResolvedEmbedResource(
                    uri: uri,
                    normalizedPath: normalizedTarget,
                    mimeType: mime,
                    textContent: matched.content,
                    binaryData: Data(matched.content.utf8),
                    source: .artifactSnapshot
                )
            }
        }

        // 5. Fallback Direct Cloud `ReadFile` if conversation may be hosted in Cloud Relay
        if channel == .cloudRelay && !triedDirectCloud && !cascadeId.isEmpty {
            if let chunk = try await readDirectCloudFileViaOnePlatform(
                fileUri: fileUri,
                cascadeId: cascadeId,
                maxBytes: maxBytes,
                startOffset: safeOffset,
                signIn: &signIn
            ) {
                return Self.buildResolvedEmbedResource(
                    uri: uri,
                    normalizedTarget: normalizedTarget,
                    mime: mime,
                    bytes: chunk.data,
                    source: .remoteHost,
                    isTruncated: chunk.isTruncated,
                    nextByteOffset: chunk.nextByteOffset
                )
            }
        }

        // 6. Legacy `LanguageServerService/GetRevisionArtifact` fallback
        if !cascadeId.isEmpty {
            let revBodies: [[String: JSONValue]] = [
                ["cascadeId": .string(cascadeId), "artifactPath": .string(normalizedTarget)],
                ["trajectoryId": .string(cascadeId), "fileUri": .string(fileUri)]
            ]
            for reqBody in revBodies {
                if let res = try await askForFile(
                    method: "GetRevisionArtifact",
                    body: reqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    timeoutInterval: 6.0,
                    signIn: &signIn
                ) {
                    let content = res["content"]?.stringValue
                        ?? res["artifact"]?.objectValue?["content"]?.stringValue
                        ?? res["text"]?.stringValue
                    if let content, !content.isEmpty {
                        return ResolvedEmbedResource(
                            uri: uri,
                            normalizedPath: normalizedTarget,
                            mimeType: mime,
                            textContent: content,
                            binaryData: Data(content.utf8),
                            source: .artifactSnapshot
                        )
                    }
                }
            }
        }

        try signIn.throwIfExpired()
        return nil
    }

    public func sendPlanReviewComments(cascadeId: String, comments: [PlanInlineComment]) async throws {
        let encodedComments: [JSONValue] = comments.map { c in
            .object([
                "id": .string(c.id),
                "targetFilePath": .string(c.targetFilePath),
                "quotedSpan": .string(c.quotedSpan),
                "body": .string(c.body)
            ])
        }
        _ = try await callUnaryJSON(
            method: "SendPlanReviewComments",
            body: [
                "cascadeId": .string(cascadeId),
                "comments": .array(encodedComments)
            ]
        )
    }

    /// Fetches lightweight per-turn changed-file statistics via `GetTurnDiff(stats_only = true)`.
    ///
    /// Never calls `GetTrajectoryFileDiffs` and never synthesizes guesses from steps.
    /// Excludes all `is_artifact_file == true` entries.
    public func getTurnChanges(
        cascadeId: String,
        stepIndex: Int,
        instanceUuidOverride: String? = nil,
        isCloudHint: Bool = false
    ) async throws -> TurnChangesSummary {
        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isCloud = channel == .cloudRelay
            && !trimmedCid.isEmpty
            && isKnownCloudCascade(trimmedCid, isCloudHint: isCloudHint)

        // 1. Direct Cloud OnePlatform `JetskiRemoteAgentProxyService/GetTurnDiff` (`stats_only = true`)
        if isCloud {
            if directOnePlatformCloudUnsupported {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud GetTurnDiff unavailable")
            }
            let candidates = buildDirectCloudConversationCandidates(for: trimmedCid)
            var lastErrorDetail: String?
            var sawNotFound = false
            turnChangesLoop: for candidate in candidates {
                let reqBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
                    conversationId: candidate,
                    stepIndex: stepIndex,
                    statsOnly: true
                )
                let directRes = try await callDirectOnePlatformUnary(
                    rpcMethod: "GetTurnDiff",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                )
                switch directRes {
                case .ok(let data):
                    if !candidate.isEmpty {
                        recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                    }
                    let decoded = DirectOnePlatformCodec.decodeGetTurnDiffResponse(data)
                    let files = decoded.fileDiffs.compactMap { entry -> TurnChangeFileSummary? in
                        guard !entry.isArtifactFile,
                              !entry.uri.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return nil }
                        let add = max(0, entry.additions)
                        let del = max(0, entry.deletions)
                        return TurnChangeFileSummary(
                            uri: entry.uri,
                            additions: add,
                            deletions: del,
                            hasLineCounts: add > 0 || del > 0
                        )
                    }
                    return TurnChangesSummary(
                        cascadeId: trimmedCid,
                        requestStepIndex: stepIndex,
                        turnStartIndex: decoded.turnStartIndex > 0 ? decoded.turnStartIndex : stepIndex,
                        turnEndIndexExclusive: decoded.turnEndIndexExclusive,
                        files: files,
                        totalAdditions: files.reduce(0) { $0 + $1.additions },
                        totalDeletions: files.reduce(0) { $0 + $1.deletions }
                    )
                case .notFound(let detail):
                    sawNotFound = true
                    lastErrorDetail = detail
                    continue
                case .unavailable(let detail):
                    lastErrorDetail = detail
                    break turnChangesLoop
                }
            }
            throw directCloudUnaryError(
                detail: lastErrorDetail,
                defaultMessage: "Cloud GetTurnDiff unavailable",
                sawNotFound: sawNotFound
            )
        }

        // 2. Upstream Desktop `LanguageServerService/GetTurnDiff` (`statsOnly = true`, never `GetTrajectoryFileDiffs`)
        var body: [String: JSONValue] = [
            "conversationId": .string(trimmedCid),
            "statsOnly": .bool(true)
        ]
        if stepIndex >= 0 {
            body["stepIndex"] = .int(stepIndex)
        }
        let res = try await callUnaryJSON(
            method: "GetTurnDiff",
            body: body,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: false
        )
        return Self.parseTurnChangesSummary(
            from: res,
            cascadeId: trimmedCid,
            requestStepIndex: stepIndex
        )
    }

    public func getTurnDiff(
        cascadeId: String,
        turnNumber: Int?,
        compareMode: DiffCompareMode = .turn,
        instanceUuidOverride: String? = nil,
        stepIndex: Int? = nil,
        isCloudHint: Bool = false,
        fileUris: [String] = []
    ) async throws -> [FilePatchDiff] {
        let trimmedCid = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let cleanedFileUris = fileUris
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        let isCloud = channel == .cloudRelay
            && !trimmedCid.isEmpty
            && isKnownCloudCascade(trimmedCid, isCloudHint: isCloudHint)

        // 1. Direct Cloud OnePlatform for Cloud conversations (`GetTrajectoryFileDiffs` for full conversation,
        //    `GetTurnDiff` for per-turn or targeted files). Never fall back to Desktop `ProxyCommand`.
        if isCloud {
            if directOnePlatformCloudUnsupported {
                throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud GetTurnDiff unavailable")
            }
            let candidates = buildDirectCloudConversationCandidates(for: trimmedCid)
            var lastErrorDetail: String?
            var sawNotFound = false

            if stepIndex == nil && cleanedFileUris.isEmpty {
                var trajectoryUnavailable = false
                trajectoryDiffLoop: for candidate in candidates {
                    let reqBytes = DirectOnePlatformCodec.encodeGetTrajectoryFileDiffsRequest(
                        conversationId: candidate
                    )
                    let directRes = try await callDirectOnePlatformUnary(
                        rpcMethod: "GetTrajectoryFileDiffs",
                        requestBody: reqBytes,
                        timeoutInterval: 15.0,
                        allowNotFoundOn400: true
                    )
                    switch directRes {
                    case .ok(let data):
                        if !candidate.isEmpty {
                            recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                        }
                        let decoded = DirectOnePlatformCodec.decodeGetTrajectoryFileDiffsResponse(data)
                        return decoded.diffs.compactMap { entry -> FilePatchDiff? in
                            guard !entry.isArtifactFile, !entry.isKnowledgeFile, !entry.isNoop else { return nil }
                            guard !(entry.originalContent.isEmpty && entry.modifiedContent.isEmpty) else { return nil }
                            return Self.buildFilePatchDiffFromContents(
                                path: entry.uri,
                                originalContents: entry.originalContent,
                                modifiedContents: entry.modifiedContent,
                                defaultTurn: turnNumber ?? 1,
                                defaultScope: compareMode
                            )
                        }
                    case .notFound(let detail):
                        sawNotFound = true
                        lastErrorDetail = detail
                        continue
                    case .unavailable(let detail):
                        lastErrorDetail = detail
                        if detail.hasPrefix("auth-401") || detail.hasPrefix("auth-403") {
                            throw directCloudUnaryError(
                                detail: detail,
                                defaultMessage: "Cloud GetTrajectoryFileDiffs unauthorized"
                            )
                        }
                        trajectoryUnavailable = true
                        break trajectoryDiffLoop
                    }
                }
                if !trajectoryUnavailable {
                    throw directCloudUnaryError(
                        detail: lastErrorDetail,
                        defaultMessage: "Cloud GetTrajectoryFileDiffs unavailable",
                        sawNotFound: sawNotFound
                    )
                }
            }

            sawNotFound = false
            turnDiffLoop: for candidate in candidates {
                let reqBytes = DirectOnePlatformCodec.encodeGetTurnDiffRequest(
                    conversationId: candidate,
                    stepIndex: stepIndex,
                    statsOnly: false,
                    fileUris: cleanedFileUris
                )
                let directRes = try await callDirectOnePlatformUnary(
                    rpcMethod: "GetTurnDiff",
                    requestBody: reqBytes,
                    timeoutInterval: 15.0,
                    allowNotFoundOn400: true
                )
                switch directRes {
                case .ok(let data):
                    if !candidate.isEmpty {
                        recordDirectCloudConversationMatch(bareOrRawId: trimmedCid, matchedId: candidate)
                    }
                    let decoded = DirectOnePlatformCodec.decodeGetTurnDiffResponse(data)
                    return decoded.fileDiffs.compactMap { entry -> FilePatchDiff? in
                        guard !entry.isArtifactFile else { return nil }
                        return Self.buildFilePatchDiffFromContents(
                            path: entry.uri,
                            originalContents: entry.originalContents,
                            modifiedContents: entry.modifiedContents,
                            explicitAdditions: entry.additions,
                            explicitDeletions: entry.deletions,
                            defaultTurn: turnNumber ?? 1,
                            defaultScope: compareMode
                        )
                    }
                case .notFound(let detail):
                    sawNotFound = true
                    lastErrorDetail = detail
                    continue
                case .unavailable(let detail):
                    lastErrorDetail = detail
                    break turnDiffLoop
                }
            }
            throw directCloudUnaryError(
                detail: lastErrorDetail,
                defaultMessage: "Cloud GetTurnDiff unavailable",
                sawNotFound: sawNotFound
            )
        }

        // 2. Upstream Desktop `LanguageServerService/GetTrajectoryFileDiffs` for full-conversation changed files
        if stepIndex == nil && cleanedFileUris.isEmpty {
            do {
                let trajectoryRes = try await callUnaryJSON(
                    method: "GetTrajectoryFileDiffs",
                    body: ["conversationId": .string(trimmedCid)],
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false
                )
                return Self.parseFilePatchDiffs(
                    from: trajectoryRes,
                    defaultTurn: turnNumber ?? 1,
                    defaultScope: compareMode
                )
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                    throw error
                }
            }
        }

        // 3. Upstream `LanguageServerService/GetTurnDiff` (or Companion Bridge / older host fallback)
        //    Uses verified proto fields `conversationId`, optional `stepIndex`, and optional `fileUris`.
        var body: [String: JSONValue] = [
            "conversationId": .string(trimmedCid)
        ]
        if let stepIndex, stepIndex >= 0 {
            body["stepIndex"] = .int(stepIndex)
        }
        if !cleanedFileUris.isEmpty {
            body["fileUris"] = .array(cleanedFileUris.map { .string($0) })
        }
        let res = try await callUnaryJSON(
            method: "GetTurnDiff",
            body: body,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: false
        )
        return Self.parseFilePatchDiffs(from: res, defaultTurn: turnNumber ?? 1, defaultScope: compareMode)
    }

    internal static func parseTurnChangesSummary(
        from response: [String: JSONValue],
        cascadeId: String,
        requestStepIndex: Int
    ) -> TurnChangesSummary {
        let turnStartIndex = response["turnStartIndex"]?.intValue ?? requestStepIndex
        let turnEndIndexExclusive = response["turnEndIndexExclusive"]?.intValue ?? 0
        var files: [TurnChangeFileSummary] = []

        if let fileDiffsMap = response["fileDiffs"]?.objectValue {
            let sortedKeys = fileDiffsMap.keys.sorted()
            files = sortedKeys.compactMap { uriKey -> TurnChangeFileSummary? in
                guard let obj = fileDiffsMap[uriKey]?.objectValue else { return nil }
                if obj["isArtifactFile"]?.boolValue == true { return nil }
                guard let path = nonEmptyString(uriKey) else { return nil }
                let additions = max(0, obj["additions"]?.intValue ?? 0)
                let deletions = max(0, obj["deletions"]?.intValue ?? 0)
                return TurnChangeFileSummary(
                    uri: path,
                    additions: additions,
                    deletions: deletions,
                    hasLineCounts: additions > 0 || deletions > 0
                )
            }
        } else if let rawFiles = response["files"]?.arrayValue ?? response["diffs"]?.arrayValue {
            files = rawFiles.compactMap { entry -> TurnChangeFileSummary? in
                guard let obj = entry.objectValue else { return nil }
                if obj["isArtifactFile"]?.boolValue == true
                    || obj["isKnowledgeFile"]?.boolValue == true
                    || obj["isNoop"]?.boolValue == true {
                    return nil
                }
                guard let path = nonEmptyString(obj["filePath"]?.stringValue)
                    ?? nonEmptyString(obj["path"]?.stringValue)
                    ?? nonEmptyString(obj["uri"]?.stringValue) else { return nil }
                let additions = max(0, obj["additions"]?.intValue ?? 0)
                let deletions = max(0, obj["deletions"]?.intValue ?? 0)
                return TurnChangeFileSummary(
                    uri: path,
                    additions: additions,
                    deletions: deletions,
                    hasLineCounts: additions > 0 || deletions > 0
                )
            }
        }

        return TurnChangesSummary(
            cascadeId: cascadeId,
            requestStepIndex: requestStepIndex,
            turnStartIndex: turnStartIndex,
            turnEndIndexExclusive: turnEndIndexExclusive,
            files: files,
            totalAdditions: files.reduce(0) { $0 + $1.additions },
            totalDeletions: files.reduce(0) { $0 + $1.deletions }
        )
    }

    internal static func parseFilePatchDiffs(
        from response: [String: JSONValue],
        defaultTurn: Int = 1,
        defaultScope: DiffCompareMode = .turn
    ) -> [FilePatchDiff] {
        // 1. Upstream `GetTurnDiffResponse`: `fileDiffs` map (`{ "<uri>": FileDiffData }`)
        if let fileDiffsMap = response["fileDiffs"]?.objectValue {
            let sortedKeys = fileDiffsMap.keys.sorted()
            return sortedKeys.compactMap { uriKey -> FilePatchDiff? in
                guard let obj = fileDiffsMap[uriKey]?.objectValue else { return nil }
                if obj["isArtifactFile"]?.boolValue == true { return nil }
                guard let path = nonEmptyString(uriKey) else { return nil }
                return buildFilePatchDiffFromContents(
                    path: path,
                    originalContents: obj["originalContents"]?.stringValue ?? obj["originalContent"]?.stringValue ?? "",
                    modifiedContents: obj["modifiedContents"]?.stringValue ?? obj["modifiedContent"]?.stringValue ?? "",
                    explicitAdditions: obj["additions"]?.intValue,
                    explicitDeletions: obj["deletions"]?.intValue,
                    defaultTurn: defaultTurn,
                    defaultScope: defaultScope
                )
            }
        }

        // 2. Upstream `GetTrajectoryFileDiffsResponse` (`diffs[]` with `uri` + `originalContent`/`modifiedContent`)
        //    and Companion Bridge / legacy format (`files[]` or `diffs[]` with `filePath`/`path` + `lines`/`hunks`/`patch`)
        guard let rawFiles = response["files"]?.arrayValue ?? response["diffs"]?.arrayValue else {
            return []
        }
        return rawFiles.compactMap { entry -> FilePatchDiff? in
            guard let obj = entry.objectValue else { return nil }
            if obj["isArtifactFile"]?.boolValue == true
                || obj["isKnowledgeFile"]?.boolValue == true
                || obj["isNoop"]?.boolValue == true {
                return nil
            }
            guard let path = nonEmptyString(
                obj["filePath"]?.stringValue
                    ?? obj["path"]?.stringValue
                    ?? obj["uri"]?.stringValue
            ) else {
                return nil
            }
            let turn = obj["turnNumber"]?.intValue ?? defaultTurn
            let hasRawContents = obj["originalContent"] != nil
                || obj["modifiedContent"] != nil
                || obj["originalContents"] != nil
                || obj["modifiedContents"] != nil
            if obj["lines"]?.arrayValue == nil
                && obj["hunks"]?.arrayValue == nil
                && obj["patch"]?.stringValue == nil
                && obj["unifiedDiff"]?.stringValue == nil
                && hasRawContents {
                let orig = obj["originalContent"]?.stringValue ?? obj["originalContents"]?.stringValue ?? ""
                let mod = obj["modifiedContent"]?.stringValue ?? obj["modifiedContents"]?.stringValue ?? ""
                return buildFilePatchDiffFromContents(
                    path: path,
                    originalContents: orig,
                    modifiedContents: mod,
                    explicitAdditions: obj["additions"]?.intValue,
                    explicitDeletions: obj["deletions"]?.intValue,
                    defaultTurn: turn,
                    defaultScope: defaultScope
                )
            }

            let statusLetter = GitFileStatusLetter(
                rawValue: (obj["statusLetter"]?.stringValue ?? obj["status"]?.stringValue ?? "M").uppercased()
            ) ?? .modified
            let isStaged = obj["isStaged"]?.boolValue ?? false
            let isReviewed = obj["isReviewed"]?.boolValue ?? false
            let scope = DiffCompareMode(rawValue: obj["compareScope"]?.stringValue ?? "") ?? defaultScope
            let hunkHeader = obj["hunkHeader"]?.stringValue ?? "@@ -1,1 +1,1 @@"

            var parsedLines: [DiffLine] = []
            if let rawLines = obj["lines"]?.arrayValue {
                for (idx, lineVal) in rawLines.enumerated() {
                    guard let lObj = lineVal.objectValue else { continue }
                    let kindStr = (lObj["kind"]?.stringValue ?? "context").lowercased()
                    let lineKind: DiffLine.Kind
                    switch kindStr {
                    case "addition", "add", "+": lineKind = .addition
                    case "deletion", "del", "-": lineKind = .deletion
                    case "hunkheader", "hunk": lineKind = .hunkHeader
                    default: lineKind = .context
                    }
                    parsedLines.append(
                        DiffLine(
                            id: lObj["id"]?.intValue ?? idx,
                            kind: lineKind,
                            oldLineNumber: lObj["oldLineNumber"]?.intValue,
                            newLineNumber: lObj["newLineNumber"]?.intValue,
                            text: lObj["text"]?.stringValue ?? "",
                            wordHighlightRange: lObj["wordHighlightRange"]?.stringValue
                        )
                    )
                }
            } else if let rawHunks = obj["hunks"]?.arrayValue {
                var runningId = 0
                for hVal in rawHunks {
                    guard let hObj = hVal.objectValue else { continue }
                    if let hdr = nonEmptyString(hObj["header"]?.stringValue) {
                        parsedLines.append(DiffLine(id: runningId, kind: .hunkHeader, text: hdr))
                        runningId += 1
                    }
                    for lineVal in hObj["lines"]?.arrayValue ?? [] {
                        guard let lObj = lineVal.objectValue else { continue }
                        let kindStr = (lObj["kind"]?.stringValue ?? "context").lowercased()
                        let lineKind: DiffLine.Kind = (kindStr == "addition" || kindStr == "+")
                            ? .addition
                            : ((kindStr == "deletion" || kindStr == "-") ? .deletion : .context)
                        parsedLines.append(
                            DiffLine(
                                id: runningId,
                                kind: lineKind,
                                oldLineNumber: lObj["oldLineNumber"]?.intValue,
                                newLineNumber: lObj["newLineNumber"]?.intValue,
                                text: lObj["text"]?.stringValue ?? ""
                            )
                        )
                        runningId += 1
                    }
                }
            } else if let rawPatch = obj["patch"]?.stringValue ?? obj["unifiedDiff"]?.stringValue {
                parsedLines = parseUnifiedDiffText(rawPatch)
            }

            let additions = obj["additions"]?.intValue ?? parsedLines.filter { $0.kind == .addition }.count
            let deletions = obj["deletions"]?.intValue ?? parsedLines.filter { $0.kind == .deletion }.count

            return FilePatchDiff(
                turnNumber: turn,
                filePath: path,
                additions: additions,
                deletions: deletions,
                hunkHeader: hunkHeader,
                isReviewed: isReviewed,
                statusLetter: statusLetter,
                isStaged: isStaged,
                compareScope: scope,
                lines: parsedLines
            )
        }
    }

    internal static func buildFilePatchDiffFromContents(
        path: String,
        originalContents: String,
        modifiedContents: String,
        explicitAdditions: Int? = nil,
        explicitDeletions: Int? = nil,
        defaultTurn: Int = 1,
        defaultScope: DiffCompareMode = .turn
    ) -> FilePatchDiff? {
        let built = FilePatchDiff.buildDiffLinesFromContents(
            original: originalContents,
            modified: modifiedContents
        )
        let additions: Int
        if let exp = explicitAdditions, exp > 0 || built.additions == 0 {
            additions = exp
        } else {
            additions = built.additions
        }
        let deletions: Int
        if let exp = explicitDeletions, exp > 0 || built.deletions == 0 {
            deletions = exp
        } else {
            deletions = built.deletions
        }
        if built.lines.isEmpty && additions == 0 && deletions == 0 {
            return nil
        }
        return FilePatchDiff(
            turnNumber: defaultTurn,
            filePath: path,
            additions: additions,
            deletions: deletions,
            hunkHeader: built.firstHunkHeader.isEmpty ? "@@ -1,1 +1,1 @@" : built.firstHunkHeader,
            isReviewed: false,
            statusLetter: built.statusLetter,
            isStaged: false,
            compareScope: defaultScope,
            lines: built.lines
        )
    }

    internal static func parseUnifiedDiffText(_ unifiedDiff: String) -> [DiffLine] {
        FilePatchDiff.parseUnifiedDiffText(unifiedDiff)
    }

    public func revertDiffHunk(cascadeId: String, filePath: String, hunkHeader: String? = nil) async throws {
        var body: [String: JSONValue] = [
            "cascadeId": .string(cascadeId),
            "filePath": .string(filePath)
        ]
        if let hunkHeader {
            body["hunkHeader"] = .string(hunkHeader)
        }
        _ = try await callUnaryJSON(method: "RevertDiffHunk", body: body)
    }

    public func sendDiffReviewComments(cascadeId: String, comments: [DiffLineComment]) async throws {
        let encoded: [JSONValue] = comments.map { c in
            .object([
                "id": .string(c.id),
                "filePath": .string(c.filePath),
                "lineNumber": .int(c.lineNumber),
                "body": .string(c.body)
            ])
        }
        _ = try await callUnaryJSON(
            method: "SendDiffReviewComments",
            body: [
                "cascadeId": .string(cascadeId),
                "comments": .array(encoded)
            ]
        )
    }

    // MARK: - Antigravity 2.0 (v2.33) Git VCS, Overview, Side Question, Permissions & Customizations RPCs

    private static func toFileURIForGit(_ filePath: String) -> String {
        let trimmed = filePath.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.lowercased().hasPrefix("file://") { return trimmed }
        if trimmed.hasPrefix("/") { return "file://\(trimmed)" }
        return trimmed
    }

    public func gitStageFile(cascadeId: String, filePath: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "GitStage",
                body: [
                    "conversationId": .string(cascadeId),
                    "uris": .array([.string(Self.toFileURIForGit(filePath))])
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "GitStageFile",
            body: ["cascadeId": .string(cascadeId), "filePath": .string(filePath)]
        )
    }

    public func gitUnstageFile(cascadeId: String, filePath: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "GitUnstage",
                body: [
                    "conversationId": .string(cascadeId),
                    "uris": .array([.string(Self.toFileURIForGit(filePath))])
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "GitUnstageFile",
            body: ["cascadeId": .string(cascadeId), "filePath": .string(filePath)]
        )
    }

    public func gitDiscardFile(cascadeId: String, filePath: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "GitDiscard",
                body: [
                    "conversationId": .string(cascadeId),
                    "uris": .array([.string(Self.toFileURIForGit(filePath))])
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "GitDiscardFile",
            body: ["cascadeId": .string(cascadeId), "filePath": .string(filePath)]
        )
    }

    public func gitCommitChanges(cascadeId: String, draft: GitCommitDraft) async throws -> GitCommitResult {
        let res = try await callUnaryJSON(
            method: "GitCommit",
            body: [
                "conversationId": .string(cascadeId),
                "cascadeId": .string(cascadeId),
                "message": .string(draft.message),
                "includeUnstaged": .bool(draft.includeUnstaged),
                "amend": .bool(draft.amend)
            ]
        )
        return GitCommitResult(
            commitSha: Self.nonEmptyString(res["commitId"]?.stringValue)
                ?? Self.nonEmptyString(res["commit_id"]?.stringValue)
                ?? Self.nonEmptyString(res["commitSha"]?.stringValue)
                ?? String(UUID().uuidString.prefix(7)).lowercased(),
            commitMessage: res["commitMessage"]?.stringValue ?? draft.message,
            branchName: res["branchName"]?.stringValue ?? "main",
            pushed: res["pushed"]?.boolValue ?? false
        )
    }

    public func gitPushBranch(cascadeId: String, branchName: String) async throws -> Bool {
        let res = try await callUnaryJSON(
            method: "GitPush",
            body: [
                "conversationId": .string(cascadeId),
                "cascadeId": .string(cascadeId),
                "branchName": .string(branchName)
            ]
        )
        return res["pushed"]?.boolValue ?? res["ok"]?.boolValue ?? true
    }

    public func fetchConversationOverview(cascadeId: String) async throws -> ConversationOverviewSnapshot {
        let res = try await callUnaryJSON(
            method: "GetConversationOverview",
            body: ["cascadeId": .string(cascadeId)]
        )
        let subagents: [SubagentPayload] = (res["subagents"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue else { return nil }
            return SubagentPayload(
                subagentId: obj["subagentId"]?.stringValue ?? obj["id"]?.stringValue ?? UUID().uuidString,
                role: obj["role"]?.stringValue ?? "Subagent",
                typeName: obj["typeName"]?.stringValue ?? "self",
                modelLabel: obj["modelLabel"]?.stringValue ?? "Gemini 4 Hydrogen",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "IN_PROGRESS"),
                summary: obj["summary"]?.stringValue ?? "",
                waitingApprovalTitle: obj["waitingApprovalTitle"]?.stringValue
            )
        }
        let bgTasks: [BackgroundTaskItem] = (res["backgroundTasks"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue else { return nil }
            return BackgroundTaskItem(
                id: obj["id"]?.stringValue ?? UUID().uuidString,
                title: obj["title"]?.stringValue ?? "Background Task",
                commandSummary: obj["commandSummary"]?.stringValue ?? "",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "IN_PROGRESS"),
                elapsedLabel: obj["elapsedLabel"]?.stringValue ?? "running",
                canCancel: obj["canCancel"]?.boolValue ?? true
            )
        }
        let goals: [ConversationGoalItem] = (res["goals"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue else { return nil }
            return ConversationGoalItem(
                id: obj["id"]?.stringValue ?? UUID().uuidString,
                title: obj["title"]?.stringValue ?? "Goal",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "IN_PROGRESS"),
                progressText: obj["progressText"]?.stringValue ?? "Active"
            )
        }
        let prs: [GitHubPullRequestInfo] = (res["pullRequests"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue,
                  let repo = obj["ownerRepo"]?.stringValue,
                  let num = obj["number"]?.intValue else { return nil }
            let isMerged = (obj["merged"]?.boolValue == true)
                || !(obj["mergedAt"]?.stringValue ?? obj["merged_at"]?.stringValue ?? "").isEmpty
            let isDraft = obj["draft"]?.boolValue == true
            return GitHubPullRequestInfo(
                ownerRepo: repo,
                number: num,
                title: obj["title"]?.stringValue ?? "PR #\(num)",
                state: GitHubPullRequestInfo.PRState.normalized(
                    rawState: obj["state"]?.stringValue,
                    merged: isMerged,
                    draft: isDraft
                ),
                checksSummary: obj["checksSummary"]?.stringValue ?? "",
                url: obj["url"]?.stringValue ?? "https://github.com/\(repo)/pull/\(num)",
                additions: obj["additions"]?.intValue ?? 0,
                deletions: obj["deletions"]?.intValue ?? 0
            )
        }
        let modifiedFiles = (res["modifiedFiles"]?.arrayValue ?? []).compactMap(\.stringValue)
        let docLinks = (res["documentLinks"]?.arrayValue ?? []).compactMap(\.stringValue)

        return ConversationOverviewSnapshot(
            reviewAdditions: res["reviewAdditions"]?.intValue ?? 0,
            reviewDeletions: res["reviewDeletions"]?.intValue ?? 0,
            modifiedFiles: modifiedFiles,
            subagents: subagents,
            backgroundTasks: bgTasks,
            goals: goals,
            artifacts: [],
            documentLinks: docLinks,
            pullRequests: prs
        )
    }

    public func cancelBackgroundTask(cascadeId: String, taskId: String) async throws {
        _ = try await callUnaryJSON(
            method: "CancelBackgroundTask",
            body: ["cascadeId": .string(cascadeId), "taskId": .string(taskId)]
        )
    }

    public func stopSubagent(cascadeId: String, subagentId: String) async throws {
        let targetId = subagentId.trimmingCharacters(in: .whitespacesAndNewlines)
        do {
            _ = try await callUnaryJSON(
                method: "ForceStopCascadeTree",
                body: ["conversationId": .string(targetId.isEmpty ? cascadeId : targetId)]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "StopSubagent",
            body: ["cascadeId": .string(cascadeId), "subagentId": .string(subagentId)]
        )
    }

    /// Sends a read-only `/btw` side question beside an existing conversation.
    ///
    /// - Cloud sessions dispatch 1-hop Direct OnePlatform
    ///   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/AskSideQuestion`.
    /// - Desktop / Direct LAN sessions retain legacy `SendSideQuestion` compatibility fallback.
    public func sendSideQuestion(
        cascadeId: String,
        question: String,
        threadId: String,
        isCloud: Bool = false,
        modelId: String? = nil
    ) async throws -> SideQuestionMessage {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "ask the side question", reason: "disabled")
                }
            } else {
                let candidates = buildDirectCloudConversationCandidates(for: trimmed)
                if candidates.isEmpty && !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "ask the side question",
                        reason: "http-404:conversation-not-found"
                    )
                }
                let modelEnum: Int? = {
                    guard let raw = modelId?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty else {
                        return nil
                    }
                    let num = ProtobufStepCodec.modelEnumNumber(for: Self.normalizeProtoModelEnum(raw))
                    return num.flatMap { ProtobufStepCodec.isValidDirectOnePlatformModelEnum($0) ? $0 : nil }
                }()
                let startTs = Date()
                var lastReason = "not-found"
                for candidate in candidates {
                    if Task.isCancelled { throw CancellationError() }
                    let bodyData = DirectOnePlatformCodec.encodeAskSideQuestionRequest(
                        conversationId: candidate,
                        question: question,
                        modelEnumNumber: modelEnum
                    )
                    do {
                        let res = try await callDirectOnePlatformUnary(
                            rpcMethod: "AskSideQuestion",
                            requestBody: bodyData,
                            timeoutInterval: 45.0,
                            allowNotFoundOn400: true
                        )
                        switch res {
                        case .ok(let payload):
                            let answer = DirectOnePlatformCodec.decodeAskSideQuestionResponse(payload)
                                .trimmingCharacters(in: .whitespacesAndNewlines)
                            if answer.isEmpty {
                                throw AntigravityRPCError.httpError(
                                    statusCode: 502,
                                    body: "The server returned no answer for the side question."
                                )
                            }
                            recordDirectCloudConversationMatch(bareOrRawId: trimmed, matchedId: candidate)
                            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                            Self.logStepSyncDiagnostic("CloudSideQuestion(directCloud) OK cid=\(String(trimmed.prefix(28))) len=\(answer.count) t=\(ms)ms")
                            return SideQuestionMessage(isUser: false, text: answer)
                        case .notFound(let detail):
                            lastReason = detail
                            continue
                        case .unavailable(let reason):
                            lastReason = reason
                            break
                        }
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch let rpcErr as AntigravityRPCError {
                        throw rpcErr
                    } catch {
                        if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                            throw CancellationError()
                        }
                        lastReason = (error as? URLError)?.code == .timedOut
                            ? "timeout"
                            : String(error.localizedDescription.prefix(80))
                        break
                    }
                    if directOnePlatformCloudUnsupported {
                        break
                    }
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudSideQuestion(directCloud) failed cid=\(String(trimmed.prefix(28))) reason=\(lastReason) t=\(ms)ms")
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "ask the side question",
                        reason: lastReason,
                        timedOut: lastReason == "timeout"
                    )
                }
                let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                    && !cachedRelayInstances.contains(where: \.status.isReachable)
                if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Antigravity Cloud could not answer the side question (\(lastReason))."
                    )
                }
            }
        }

        let res = try await callUnaryJSON(
            method: "SendSideQuestion",
            body: [
                "cascadeId": .string(trimmed),
                "threadId": .string(threadId),
                "question": .string(question)
            ]
        )
        let answer = Self.nonEmptyString(res["answer"]?.stringValue)
            ?? Self.nonEmptyString(res["response"]?.stringValue)
            ?? "Read-only side answer for: \(question)"
        return SideQuestionMessage(isUser: false, text: answer)
    }

    /// Fetches the code-edit revert preview for rewinding a conversation to `stepIndex`
    /// (the last kept step index; pass `clickedUserStepIndex - 1` to undo a user message).
    ///
    /// - Cloud sessions derive affected files locally from `cachedSteps` (matching Antigravity
    ///   Browser `/remote`, since `JetskiRemoteAgentProxyService` has no `GetRevertPreview` RPC).
    /// - Desktop sessions call `LanguageServerService/GetRevertPreview` and gracefully fall back
    ///   to local step-derived previews when unavailable.
    public func getRevertPreview(
        cascadeId: String,
        stepIndex: Int,
        cachedSteps: [CascadeStep] = [],
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil
    ) async -> RevertPreviewResult {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        if channel == .cloudRelay && isRemoteCloud {
            return RevertPreviewResult(
                files: RevertPreviewResult.deriveLocally(from: cachedSteps, targetStepIndex: stepIndex),
                supportsConversationOnly: true,
                isDerivedLocally: true
            )
        }
        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: trimmed) ?? instanceUuidOverride)
            : instanceUuidOverride
        let profile = capabilityProfile(forHostKey: capabilityHostKey(for: effectiveInstanceUuid))
        let supportsConversationOnly = profile.parsedVersion.map {
            $0 >= AntigravitySemVer(major: 2, minor: 15, patch: 0)
        } ?? true
        do {
            let res = try await callUnaryJSON(
                method: "GetRevertPreview",
                body: [
                    "cascadeId": .string(trimmed),
                    "stepIndex": .int(stepIndex)
                ],
                instanceUuidOverride: effectiveInstanceUuid,
                timeoutInterval: 8.0
            )
            let rawPreviews = res["codeEditPreviews"]?.arrayValue ?? []
            let files: [RevertFilePreview] = rawPreviews.compactMap { elem in
                guard let obj = elem.objectValue,
                      let rawUri = obj["fileUri"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                      !rawUri.isEmpty else {
                    return nil
                }
                let action = RevertCodeActionType.fromRawOrWire(obj["actionType"]?.stringValue)
                var additions = 0
                var deletions = 0
                if let diffLines = obj["diff"]?.objectValue?["lines"]?.arrayValue {
                    for lineVal in diffLines {
                        guard let lineObj = lineVal.objectValue,
                              let lineType = lineObj["type"]?.stringValue?.uppercased() else {
                            continue
                        }
                        if lineType.contains("INSERT") || lineType.contains("ADD") || lineType == "1" {
                            additions += 1
                        } else if lineType.contains("DELETE") || lineType.contains("REMOVE") || lineType == "2" {
                            deletions += 1
                        }
                    }
                }
                let stripped = rawUri.hasPrefix("file://") ? String(rawUri.dropFirst(7)) : rawUri
                let display = (stripped as NSString).lastPathComponent
                return RevertFilePreview(
                    fileUri: rawUri,
                    displayPath: display.isEmpty ? rawUri : display,
                    actionType: action,
                    additions: additions,
                    deletions: deletions
                )
            }
            return RevertPreviewResult(
                files: files,
                supportsConversationOnly: supportsConversationOnly,
                isDerivedLocally: false
            )
        } catch {
            let localFallback = RevertPreviewResult.deriveLocally(from: cachedSteps, targetStepIndex: stepIndex)
            let errMsg = Self.formatRevertPreviewFallbackError(error, hasLocalFiles: !localFallback.isEmpty)
            return RevertPreviewResult(
                files: localFallback,
                errorMessage: errMsg,
                supportsConversationOnly: supportsConversationOnly,
                isDerivedLocally: true
            )
        }
    }

    private static func formatRevertPreviewFallbackError(
        _ error: Error,
        hasLocalFiles: Bool
    ) -> String? {
        if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
            return nil
        }
        let raw = ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
        let lower = raw.lowercased()
        if lower.contains("step_index out of bounds") || lower.contains("out of bounds") {
            return hasLocalFiles ? nil : "Preview unavailable while this turn is syncing."
        }
        var cleaned = raw
        if let errIdRegex = try? NSRegularExpression(pattern: #"\s*\(error ID:[^)]*\)"#, options: [.caseInsensitive]) {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = errIdRegex.stringByReplacingMatches(in: cleaned, range: range, withTemplate: "")
        }
        if let httpRegex = try? NSRegularExpression(pattern: #"^HTTP\s+\d+:\s*"#, options: [.caseInsensitive]) {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = httpRegex.stringByReplacingMatches(in: cleaned, range: range, withTemplate: "")
        }
        if let prefixRegex = try? NSRegularExpression(pattern: #"^failed to get revert preview:\s*"#, options: [.caseInsensitive]) {
            let range = NSRange(cleaned.startIndex..., in: cleaned)
            cleaned = prefixRegex.stringByReplacingMatches(in: cleaned, range: range, withTemplate: "")
        }
        cleaned = cleaned.trimmingCharacters(in: .whitespacesAndNewlines)
        return cleaned.isEmpty ? "Preview unavailable." : cleaned
    }

    /// Rewinds a conversation so `stepIndex` is the last kept step index (passing
    /// `clickedUserStepIndex - 1` removes the clicked user message and all subsequent steps,
    /// matching Antigravity Browser).
    ///
    /// - Cloud sessions dispatch 1-hop Direct OnePlatform
    ///   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/RevertCascadeToStep`.
    /// - Desktop sessions dispatch `exa.language_server_pb.LanguageServerService/RevertToCascadeStep`.
    ///   When `conversationOnly` is `true`, unknown-field stripping is disabled so older Desktop
    ///   hosts never silently strip `conversationOnly` and unexpectedly revert workspace files.
    public func revertConversationToStep(
        cascadeId: String,
        stepIndex: Int,
        conversationOnly: Bool = false,
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil
    ) async throws {
        let trimmed = cascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "revert conversation", reason: "disabled")
                }
            } else {
                let candidates = buildDirectCloudConversationCandidates(for: trimmed)
                if candidates.isEmpty && !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "revert conversation",
                        reason: "http-404:conversation-not-found"
                    )
                }
                let startTs = Date()
                let requestId = "revert-\(UUID().uuidString.lowercased())"
                var lastReason = "not-found"
                for candidate in candidates {
                    if Task.isCancelled { throw CancellationError() }
                    let bodyData = DirectOnePlatformCodec.encodeRevertCascadeToStepRequest(
                        conversationId: candidate,
                        stepIndex: stepIndex,
                        conversationOnly: conversationOnly,
                        requestId: requestId
                    )
                    do {
                        let res = try await callDirectOnePlatformUnary(
                            rpcMethod: "RevertCascadeToStep",
                            requestBody: bodyData,
                            timeoutInterval: 15.0,
                            allowNotFoundOn400: true
                        )
                        switch res {
                        case .ok:
                            recordDirectCloudConversationMatch(bareOrRawId: trimmed, matchedId: candidate)
                            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                            Self.logStepSyncDiagnostic("CloudRevert(directCloud) OK cid=\(String(trimmed.prefix(28))) step=\(stepIndex) convOnly=\(conversationOnly) t=\(ms)ms")
                            return
                        case .notFound(let detail):
                            lastReason = detail
                            continue
                        case .unavailable(let reason):
                            lastReason = reason
                            break
                        }
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                            throw CancellationError()
                        }
                        lastReason = (error as? URLError)?.code == .timedOut
                            ? "timeout"
                            : String(error.localizedDescription.prefix(80))
                        break
                    }
                    if directOnePlatformCloudUnsupported
                        || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                        break
                    }
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudRevert(directCloud) failed cid=\(String(trimmed.prefix(28))) reason=\(lastReason) t=\(ms)ms")
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "revert conversation",
                        reason: lastReason,
                        timedOut: lastReason == "timeout"
                    )
                }
                let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                    && !cachedRelayInstances.contains(where: \.status.isReachable)
                if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Antigravity Cloud could not revert conversation (\(lastReason))."
                    )
                }
            }
        }

        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: trimmed) ?? instanceUuidOverride)
            : instanceUuidOverride
        var body: [String: JSONValue] = [
            "cascadeId": .string(trimmed),
            "stepIndex": .int(stepIndex)
        ]
        if conversationOnly {
            body["conversationOnly"] = .bool(true)
        }
        do {
            _ = try await callUnaryJSON(
                method: "RevertToCascadeStep",
                body: body,
                instanceUuidOverride: effectiveInstanceUuid,
                // Safety by default: NEVER silently strip `conversationOnly=true` on older hosts,
                // which would unexpectedly revert workspace files when the user opted out!
                allowStripUnknownFields: !conversationOnly
            )
        } catch let AntigravityRPCError.httpError(statusCode, errBody) where conversationOnly {
            if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: errBody),
               unknownField.caseInsensitiveCompare("conversationOnly") == .orderedSame
                || unknownField.caseInsensitiveCompare("conversation_only") == .orderedSame {
                throw AntigravityRPCError.httpError(
                    statusCode: 400,
                    body: "This Antigravity Desktop version does not support conversation-only undo. Update Antigravity Desktop or enable 'Revert file changes'."
                )
            }
            throw AntigravityRPCError.httpError(statusCode: statusCode, body: errBody)
        }
    }

    /// Forks an existing conversation from `forkAtStepIndex` into a new independent conversation,
    /// matching Antigravity Browser 2.38.0 (`Yhd` / `ForkConversation`).
    ///
    /// - Cloud sessions dispatch 1-hop Direct OnePlatform
    ///   `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ForkConversation`.
    /// - Desktop / Relay sessions dispatch `exa.language_server_pb.LanguageServerService/ForkConversation`
    ///   with `allowStripUnknownFields: false` so older hosts never silently drop `targetForkWorkspace`
    ///   or `forkAtStepIndex`.
    public func forkConversation(
        sourceCascadeId: String,
        forkAtStepIndex: Int,
        target: ForkConversationTarget = .currentWorkspace,
        sourceWorkspaceUris: [String] = [],
        isCloud: Bool = false,
        instanceUuidOverride: String? = nil
    ) async throws -> ForkConversationResult {
        let trimmed = sourceCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
        let isRemoteCloud = isCloud || isKnownCloudCascade(trimmed, isCloudHint: isCloud)
        let allowDesktopFallback = shouldFallbackCloudToDesktopRelay()
        if channel == .cloudRelay && isRemoteCloud {
            if directOnePlatformCloudUnsupported {
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(operation: "fork conversation", reason: "disabled")
                }
            } else {
                let candidates = buildDirectCloudConversationCandidates(for: trimmed)
                if candidates.isEmpty && !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "fork conversation",
                        reason: "http-404:conversation-not-found"
                    )
                }
                let startTs = Date()
                var lastReason = "not-found"
                for candidate in candidates {
                    if Task.isCancelled { throw CancellationError() }
                    let bodyData = DirectOnePlatformCodec.encodeForkConversationRequest(
                        sourceConversationId: candidate,
                        target: target,
                        forkStepIndex: forkAtStepIndex >= 0 ? forkAtStepIndex : nil
                    )
                    do {
                        let res = try await callDirectOnePlatformUnary(
                            rpcMethod: "ForkConversation",
                            requestBody: bodyData,
                            timeoutInterval: 30.0,
                            allowNotFoundOn400: true
                        )
                        switch res {
                        case .ok(let data):
                            let decoded = DirectOnePlatformCodec.decodeForkConversationResponse(data)
                            let newId = decoded.newCascadeId.trimmingCharacters(in: .whitespacesAndNewlines)
                            if newId.isEmpty {
                                throw AntigravityRPCError.httpError(
                                    statusCode: 502,
                                    body: "The server returned no conversation to fork into."
                                )
                            }
                            recordDirectCloudConversationMatch(bareOrRawId: trimmed, matchedId: candidate)
                            let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                            Self.logStepSyncDiagnostic("CloudFork(directCloud) OK cid=\(String(trimmed.prefix(28))) -> \(String(newId.prefix(28))) step=\(forkAtStepIndex) target=\(target.rawValue) t=\(ms)ms")
                            return ForkConversationResult(
                                newCascadeId: newId,
                                newWorkspaceUri: decoded.newWorkspaceUri,
                                newWorkspaceName: decoded.newWorkspaceName,
                                forkedAtStepIndex: decoded.forkedAtStepIndex,
                                newProjectId: decoded.newProjectId,
                                newEnvironmentId: decoded.newEnvironmentId,
                                warnings: decoded.warnings
                            )
                        case .notFound(let detail):
                            lastReason = detail
                            continue
                        case .unavailable(let reason):
                            lastReason = reason
                            break
                        }
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch let rpcErr as AntigravityRPCError {
                        throw rpcErr
                    } catch {
                        if Task.isCancelled || (error as? URLError)?.code == .cancelled {
                            throw CancellationError()
                        }
                        lastReason = (error as? URLError)?.code == .timedOut
                            ? "timeout"
                            : String(error.localizedDescription.prefix(80))
                        break
                    }
                    if directOnePlatformCloudUnsupported
                        || (!lastReason.hasPrefix("http-404") && !lastReason.hasPrefix("http-400") && lastReason != "not-found") {
                        break
                    }
                }
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudFork(directCloud) failed cid=\(String(trimmed.prefix(28))) reason=\(lastReason) t=\(ms)ms")
                if !allowDesktopFallback {
                    throw makeDirectCloudRPCError(
                        operation: "fork conversation",
                        reason: lastReason,
                        timedOut: lastReason == "timeout"
                    )
                }
                let allKnownDesktopsOffline = !cachedRelayInstances.isEmpty
                    && !cachedRelayInstances.contains(where: \.status.isReachable)
                if allKnownDesktopsOffline && !directOnePlatformCloudUnsupported {
                    throw AntigravityRPCError.httpError(
                        statusCode: 502,
                        body: "Antigravity Cloud could not fork conversation (\(lastReason))."
                    )
                }
            }
        }

        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: trimmed) ?? instanceUuidOverride)
            : instanceUuidOverride
        var seenUris: Set<String> = []
        let cleanWorkspaceUris = sourceWorkspaceUris
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty && seenUris.insert($0).inserted }
        var body: [String: JSONValue] = [
            "sourceCascadeId": .string(trimmed)
        ]
        if forkAtStepIndex >= 0 {
            body["forkAtStepIndex"] = .int(forkAtStepIndex)
        }
        if target != .unspecified {
            body["targetForkWorkspace"] = .string(target.rawValue)
        }
        if !cleanWorkspaceUris.isEmpty {
            body["sourceWorkspaceUris"] = .array(cleanWorkspaceUris.map { .string($0) })
        }

        let res = try await callUnaryJSON(
            method: "ForkConversation",
            body: body,
            instanceUuidOverride: effectiveInstanceUuid,
            // Safety by default: NEVER silently strip `targetForkWorkspace` or `forkAtStepIndex`.
            allowStripUnknownFields: false
        )
        let newCascadeId = (
            res["newCascadeId"]?.stringValue
                ?? res["new_cascade_id"]?.stringValue
                ?? res["newConversationId"]?.stringValue
                ?? res["new_conversation_id"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        guard !newCascadeId.isEmpty else {
            throw AntigravityRPCError.httpError(
                statusCode: 502,
                body: "The server returned no conversation to fork into."
            )
        }
        let newWorkspaceUri = (
            res["newWorkspaceUri"]?.stringValue
                ?? res["new_workspace_uri"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let newWorkspaceName = (
            res["newWorkspaceName"]?.stringValue
                ?? res["new_workspace_name"]?.stringValue
                ?? res["newWorkspaceDisplayName"]?.stringValue
                ?? res["new_workspace_display_name"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let forkedAt = res["forkedAtStepIndex"]?.intValue
            ?? res["forked_at_step_index"]?.intValue
            ?? res["forkedStepIndex"]?.intValue
            ?? res["forked_step_index"]?.intValue
            ?? forkAtStepIndex
        let newProjectId = (
            res["newProjectId"]?.stringValue
                ?? res["new_project_id"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let newEnvironmentId = (
            res["newEnvironmentId"]?.stringValue
                ?? res["new_environment_id"]?.stringValue
                ?? ""
        ).trimmingCharacters(in: .whitespacesAndNewlines)
        let warnings = (res["warnings"]?.arrayValue ?? [])
            .compactMap { $0.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        return ForkConversationResult(
            newCascadeId: newCascadeId,
            newWorkspaceUri: newWorkspaceUri,
            newWorkspaceName: newWorkspaceName,
            forkedAtStepIndex: forkedAt,
            newProjectId: newProjectId,
            newEnvironmentId: newEnvironmentId,
            warnings: warnings
        )
    }

    /// Dispatches assistant message thumbs-up / thumbs-down feedback via
    /// `LanguageServerService/RecordAnalyticsEvent`, matching Antigravity Browser's
    /// `agent_response_feedback_submitted` telemetry payload.
    public func recordResponseFeedback(
        cascadeId: String,
        stepIndex: Int,
        feedback: MessageFeedbackKind,
        modelName: String = "",
        executionId: String = "",
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "RecordAnalyticsEvent",
            body: [
                "metadata": .object([
                    "ideName": .string("antigravity")
                ]),
                "eventName": .string("agent_response_feedback_submitted"),
                "extra": .object([
                    "feedbackKind": .string(feedback.rawValue),
                    "trajectoryId": .string(cascadeId),
                    "executionId": .string(executionId),
                    "modelName": .string(modelName),
                    "stepIndex": .string(stepIndex >= 0 ? String(stepIndex) : "")
                ])
            ],
            instanceUuidOverride: instanceUuidOverride
        )
    }

    /// Builds the 4 sequential single-field `JetboxWriteState` payloads matching Antigravity Web's
    /// `Settings > General > Permissions > This computer` preset write sequence.
    public static func buildJetboxUserSettingsPayloads(
        for preset: AgentPermissionPreset
    ) -> [(fieldName: String, body: [String: JSONValue])] {
        let resolved = preset.resolvedForRuntime(isRemote: false)
        let sandboxEnabled: Bool
        let autoExecEnum: Int
        let nonWorkspacePolicyEnum: Int
        let presetEnum: Int
        switch resolved {
        case .requestReview, .defaultPolicy, .inheritGlobal:
            // Consolidated Request Review preset (v2.39+): runs inside terminal sandbox when available
            // and asks before sensitive operations (or before every command when unsandboxed).
            sandboxEnabled = true
            autoExecEnum = 4 // CascadeCommandsAutoExecution.PROCEED_IN_SANDBOX
            nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
            presetEnum = 2 // AgentPermissionPreset.REQUEST_REVIEW
        case .auto:
            sandboxEnabled = true
            autoExecEnum = 2 // CascadeCommandsAutoExecution.AUTO
            nonWorkspacePolicyEnum = 2 // AgentSettingPolicy.ASK
            presetEnum = 6 // AgentPermissionPreset.AUTO
        case .turbo:
            sandboxEnabled = false
            autoExecEnum = 3 // CascadeCommandsAutoExecution.EAGER
            nonWorkspacePolicyEnum = 1 // AgentSettingPolicy.ALLOW
            presetEnum = 3 // AgentPermissionPreset.TURBO
        }
        func wrap(_ fieldName: String, _ value: JSONValue) -> (fieldName: String, body: [String: JSONValue]) {
            (
                fieldName: fieldName,
                body: [
                    "userConfig": .object([
                        "userSettings": .object([
                            fieldName: value
                        ])
                    ])
                ]
            )
        }
        return [
            wrap("enableTerminalSandbox", .bool(sandboxEnabled)),
            wrap("autoExecutionPolicy", .int(autoExecEnum)),
            wrap("nonWorkspaceFileAccessPolicy", .int(nonWorkspacePolicyEnum)),
            wrap("permissionPreset", .int(presetEnum))
        ]
    }

    private actor JetboxStateSnapshotBox {
        var resolvedPreset: AgentPermissionPreset?
        var finished = false
        var streamError: Error?

        func setPreset(_ preset: AgentPermissionPreset) {
            if resolvedPreset == nil {
                resolvedPreset = preset
            }
        }

        func markFinished(error: Error? = nil) {
            finished = true
            if streamError == nil {
                streamError = error
            }
        }

        func snapshot() -> (preset: AgentPermissionPreset?, finished: Bool, error: Error?) {
            (resolvedPreset, finished, streamError)
        }
    }

    /// Fetches synced global permission settings (`This Computer` + `Remote`) from the paired Desktop host.
    /// Never swallows `401`/`403` Unauthorized errors.
    public func fetchSyncedPermissionSettings(
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil
    ) async throws -> SyncedPermissionSettingsSnapshot {
        let effectiveUuid = instanceUuidOverride ?? resolvedInstanceUuid
        let effectiveHostName = (originHostName?.isEmpty == false) ? originHostName : initialHostName

        var localPreset: AgentPermissionPreset?
        var localSynced = false
        do {
            let resp = try await callUnaryJSON(
                method: "JetboxReadUserConfig",
                body: [:],
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 6.0
            )
            if let parsed = Self.decodeLocalPermissionPresetFromUserConfig(resp) {
                localPreset = parsed
                localSynced = true
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch let auth as AntigravityRPCError {
            if case .unauthorized = auth { throw auth }
        } catch {
            // Fall through to 1-frame JetboxSubscribeToState snapshot below.
        }

        if !localSynced {
            do {
                let stream = try subscribeEnvelopeStream(
                    method: "JetboxSubscribeToState",
                    requestPayload: [:],
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false
                )
                let box = JetboxStateSnapshotBox()
                let readerTask = Task {
                    do {
                        for try await event in stream {
                            if let parsed = Self.decodeLocalPermissionPresetFromUserConfig(event) {
                                await box.setPreset(parsed)
                                await box.markFinished()
                                break
                            }
                        }
                        await box.markFinished()
                    } catch {
                        await box.markFinished(error: error)
                    }
                }
                defer { readerTask.cancel() }

                let deadline = Date().addingTimeInterval(3.0)
                while Date() < deadline {
                    let st = await box.snapshot()
                    if let preset = st.preset {
                        localPreset = preset
                        localSynced = true
                        break
                    }
                    if st.finished {
                        if let err = st.error,
                           case AntigravityRPCError.unauthorized = err {
                            throw err
                        }
                        break
                    }
                    try? await Task.sleep(nanoseconds: 40_000_000)
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
            } catch {
                // Best-effort read; leave localSynced = false.
            }
        }

        var remotePreset: AgentPermissionPreset?
        var remoteSynced = false
        do {
            let remoteResp = try await callUnaryJSON(
                method: "GetPermissionSettings",
                body: [:],
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 6.0
            )
            remotePreset = Self.decodeRemotePermissionPresetFromSettings(remoteResp)
            remoteSynced = true
        } catch is CancellationError {
            throw CancellationError()
        } catch let auth as AntigravityRPCError {
            if case .unauthorized = auth { throw auth }
        } catch {
            // Older hosts without GetPermissionSettings leave remoteSynced = false.
        }

        return SyncedPermissionSettingsSnapshot(
            localPreset: localPreset,
            remotePreset: remotePreset,
            localSyncedFromHost: localSynced,
            remoteSyncedFromHost: remoteSynced,
            hostInstanceId: effectiveUuid,
            hostName: effectiveHostName
        )
    }

    /// Writes the paired Desktop (`This Computer`) global permission preset via sequential `JetboxWriteState` updates.
    public func writeLocalPermissionPreset(
        _ preset: AgentPermissionPreset,
        instanceUuidOverride: String? = nil
    ) async throws {
        let payloads = Self.buildJetboxUserSettingsPayloads(for: preset)
        let optionalNewFields: Set<String> = ["nonWorkspaceFileAccessPolicy", "permissionPreset"]
        var coreFieldsSucceeded = 0
        for item in payloads {
            do {
                _ = try await callUnaryJSON(
                    method: "JetboxWriteState",
                    body: item.body,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 10.0,
                    allowStripUnknownFields: false
                )
                if !optionalNewFields.contains(item.fieldName) {
                    coreFieldsSucceeded += 1
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch {
                let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: error.localizedDescription)
                if optionalNewFields.contains(item.fieldName),
                   coreFieldsSucceeded > 0,
                   let unknownField,
                   unknownField.caseInsensitiveCompare(item.fieldName) == .orderedSame {
                    continue
                }
                throw error
            }
        }
    }

    /// Writes the `Remote` global permission preset via `UpdatePermissionSettings({ "preset": <int> })`.
    public func writeRemotePermissionPreset(
        _ preset: AgentPermissionPreset,
        instanceUuidOverride: String? = nil
    ) async throws {
        let resolved = preset.resolvedForRuntime(isRemote: true)
        _ = try await callUnaryJSON(
            method: "UpdatePermissionSettings",
            body: ["preset": .int(resolved.protoEnumInt)],
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: false,
            timeoutInterval: 10.0,
            allowStripUnknownFields: false
        )
    }

    /// Updates a conversation's per-conversation `annotations.permissionPreset` via `UpdateConversationAnnotations`
    /// (`cascadeIds` + `mergeAnnotations: true`), falling back to singular `cascadeId` or legacy `SetPermissionPreset`.
    public func setConversationPermissionPresetAnnotation(
        cascadeId: String,
        preset: AgentPermissionPreset?,
        instanceUuidOverride: String? = nil
    ) async throws {
        let effectiveInstanceUuid = (channel == .cloudRelay)
            ? (pinnedInstance(for: cascadeId) ?? instanceUuidOverride)
            : instanceUuidOverride
        let presetEnumInt: Int = {
            switch preset {
            case .none, .inheritGlobal: return 0
            case .some(let concrete): return concrete.protoEnumInt
            }
        }()
        let bodyWithCascadeIds: [String: JSONValue] = [
            "cascadeIds": .array([.string(cascadeId)]),
            "annotations": .object(["permissionPreset": .int(presetEnumInt)]),
            "mergeAnnotations": .bool(true)
        ]
        do {
            _ = try await callUnaryJSON(
                method: "UpdateConversationAnnotations",
                body: bodyWithCascadeIds,
                instanceUuidOverride: effectiveInstanceUuid,
                allowStripUnknownFields: false
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: error.localizedDescription),
               unknownField.caseInsensitiveCompare("cascadeIds") == .orderedSame {
                _ = try await callUnaryJSON(
                    method: "UpdateConversationAnnotations",
                    body: [
                        "cascadeId": .string(cascadeId),
                        "annotations": .object(["permissionPreset": .int(presetEnumInt)]),
                        "mergeAnnotations": .bool(true)
                    ],
                    instanceUuidOverride: effectiveInstanceUuid,
                    allowStripUnknownFields: false
                )
                return
            }
            if ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                let fallbackPreset = preset ?? .inheritGlobal
                _ = try await callUnaryJSON(
                    method: "SetPermissionPreset",
                    body: [
                        "cascadeId": .string(cascadeId),
                        "preset": .string(fallbackPreset.wireValue),
                        "label": .string(fallbackPreset.rawValue)
                    ],
                    instanceUuidOverride: effectiveInstanceUuid
                )
                return
            }
            throw error
        }
    }

    public func setConversationPermissionPreset(
        cascadeId: String,
        preset: AgentPermissionPreset,
        instanceUuidOverride: String? = nil
    ) async throws {
        try await setConversationPermissionPresetAnnotation(
            cascadeId: cascadeId,
            preset: preset,
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func fetchCustomizationsCatalog(
        workspaceUris: [String] = [],
        instanceUuidOverride: String? = nil
    ) async throws -> CustomizationsCatalog {
        let cleanedWorkspaceUris = Array(
            Set(
                workspaceUris
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
            )
        ).sorted()

        let pluginsBody: [String: JSONValue] = cleanedWorkspaceUris.isEmpty
            ? [:]
            : ["workspaceUris": .array(cleanedWorkspaceUris.map { .string($0) })]

        var customAgents: [String] = []
        if let agentResp = try? await callUnaryJSON(
            method: "GetAllCustomAgentConfigs",
            body: [:],
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: false,
            timeoutInterval: 6.0
        ) {
            let rawAgents = agentResp["customAgentConfigs"]?.arrayValue
                ?? agentResp["agents"]?.arrayValue
                ?? agentResp["configs"]?.arrayValue
                ?? []
            for item in rawAgents {
                let candidate = Self.nonEmptyString(item.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["name"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["displayName"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["agent"]?.objectValue?["name"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["agent"]?.objectValue?["displayName"]?.stringValue)
                    ?? Self.nonEmptyString(item.objectValue?["id"]?.stringValue)
                if let candidate,
                   candidate.caseInsensitiveCompare("Default") != .orderedSame,
                   !customAgents.contains(candidate) {
                    customAgents.append(candidate)
                }
            }
        }

        async let standaloneSkillsResult: [SkillSummary] = {
            do {
                let resp = try await callUnaryJSON(
                    method: "GetAllSkills",
                    body: pluginsBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 15.0,
                    bypassMetadataShedding: true
                )
                return Self.parseGetAllSkillsResponse(resp).skills
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                return []
            } catch {
                return []
            }
        }()

        var getAllPluginsError: Error?
        do {
            let pluginsResp = try await callUnaryJSON(
                method: "GetAllPlugins",
                body: pluginsBody,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 12.0
            )
            var catalog = Self.parseGetAllPluginsResponse(pluginsResp, extraCustomAgents: customAgents)
            let standaloneSkills = try await standaloneSkillsResult
            if !standaloneSkills.isEmpty {
                catalog.skills = Self.mergeCatalogSkills(
                    standalone: standaloneSkills,
                    pluginSkills: catalog.skills
                )
            }
            return catalog
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) {
                throw error
            }
            getAllPluginsError = error
        }

        let legacyBody: [String: JSONValue] = cleanedWorkspaceUris.isEmpty
            ? [:]
            : [
                "workspaceUri": .string(cleanedWorkspaceUris[0]),
                "workspaceUris": .array(cleanedWorkspaceUris.map { .string($0) })
            ]
        do {
            let res = try await callUnaryJSON(
                method: "GetCustomizationsCatalog",
                body: legacyBody,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 10.0
            )
            var catalog = Self.parseCustomizationsCatalogResponse(res, extraCustomAgents: customAgents)
            let standaloneSkills = try await standaloneSkillsResult
            if !standaloneSkills.isEmpty {
                catalog.skills = Self.mergeCatalogSkills(
                    standalone: standaloneSkills,
                    pluginSkills: catalog.skills
                )
            }
            return catalog
        } catch {
            throw getAllPluginsError ?? error
        }
    }

    /// Fetches Cloud Remote Plugins directly via 1-hop Direct OnePlatform
    /// `google.gca.aicode.v1alpha.JetskiRemoteAgentProxyService/ListPlugins` and
    /// `ListInstalledPlugins`, merging connection status and installed state into a Cloud catalog.
    public func fetchCloudCustomizationsCatalog() async throws -> CustomizationsCatalog {
        guard channel == .cloudRelay else {
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud plugins require Google sign-in.")
        }
        let listReq = DirectOnePlatformCodec.encodeListPluginsRequest()
        let installedReq = DirectOnePlatformCodec.encodeListInstalledPluginsRequest()

        async let remoteTask: Result<DirectOnePlatformUnaryResult, Error> = {
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListPlugins",
                    requestBody: listReq,
                    timeoutInterval: 12.0
                )
                return .success(res)
            } catch is CancellationError {
                return .failure(CancellationError())
            } catch {
                return .failure(error)
            }
        }()
        async let installedTask: Result<DirectOnePlatformUnaryResult, Error> = {
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListInstalledPlugins",
                    requestBody: installedReq,
                    timeoutInterval: 12.0
                )
                return .success(res)
            } catch is CancellationError {
                return .failure(CancellationError())
            } catch {
                return .failure(error)
            }
        }()

        let remoteResult = await remoteTask
        let installedResult = await installedTask

        var remoteErr: Error?
        var installedErr: Error?
        if case .failure(let e) = remoteResult {
            if e is CancellationError { throw CancellationError() }
            remoteErr = e
        }
        if case .failure(let e) = installedResult {
            if e is CancellationError { throw CancellationError() }
            installedErr = e
        }

        // Never swallow 401/403 auth errors into an empty or partial catalog.
        for err in [remoteErr, installedErr].compactMap({ $0 }) {
            if let rpcErr = err as? AntigravityRPCError {
                switch rpcErr {
                case .unauthorized:
                    throw rpcErr
                case .httpError(let code, _) where code == 401 || code == 403:
                    throw rpcErr
                default:
                    break
                }
            }
        }
        for res in [remoteResult, installedResult] {
            if case .success(.unavailable(let reason)) = res,
               reason.hasPrefix("auth-401") || reason.hasPrefix("auth-403") || reason == "no-cookie" {
                throw AntigravityRPCError.unauthorized("Sign in to Google to load Cloud plugins (\(reason)).")
            }
        }

        let remoteOkData: Data? = {
            if case .success(.ok(let data)) = remoteResult { return data }
            return nil
        }()
        let installedOkData: Data? = {
            if case .success(.ok(let data)) = installedResult { return data }
            return nil
        }()

        if remoteOkData == nil && installedOkData == nil {
            if let remoteErr { throw remoteErr }
            if let installedErr { throw installedErr }
            let reason: String = {
                if case .success(.unavailable(let r)) = remoteResult { return r }
                if case .success(.unavailable(let r)) = installedResult { return r }
                return "unavailable"
            }()
            if reason == "timeout" {
                throw AntigravityRPCError.httpError(statusCode: 504, body: "Cloud plugins request timed out.")
            }
            if reason.hasPrefix("http-501") || reason == "route-404" {
                throw AntigravityRPCError.httpError(statusCode: 501, body: "Cloud plugins RPC unavailable (\(reason)).")
            }
            if reason.hasPrefix("http-") {
                let codeStr = reason.dropFirst(5).prefix { $0.isNumber }
                let code = Int(codeStr) ?? 503
                throw AntigravityRPCError.httpError(statusCode: code, body: "Cloud plugins request failed (\(reason)).")
            }
            throw AntigravityRPCError.httpError(statusCode: 503, body: "Cloud plugins RPC unavailable (\(reason)).")
        }

        let remotePlugins = remoteOkData.map { DirectOnePlatformCodec.decodeListPluginsResponse($0) } ?? []
        let installedPlugins = installedOkData.map { DirectOnePlatformCodec.decodeListInstalledPluginsResponse($0) } ?? []
        return DirectOnePlatformCodec.mergeCloudPluginCatalog(
            remotePlugins: remotePlugins,
            installedPlugins: installedPlugins
        )
    }

    public static func mergeCatalogSkills(
        standalone: [SkillSummary],
        pluginSkills: [SkillSummary]
    ) -> [SkillSummary] {
        var merged: [SkillSummary] = []
        var indexByLowerName: [String: Int] = [:]
        for skill in standalone + pluginSkills {
            let cleanName = skill.name.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !cleanName.isEmpty else { continue }
            let key = cleanName.lowercased()
            if let existingIdx = indexByLowerName[key] {
                let existing = merged[existingIdx]
                let existingHasPath = !(existing.path?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let incomingHasPath = !(skill.path?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                if !existingHasPath && incomingHasPath {
                    var upgraded = existing
                    upgraded.path = skill.path
                    if existing.description.isEmpty && !skill.description.isEmpty {
                        upgraded.description = skill.description
                    }
                    upgraded.disableSlashCommand = existing.disableSlashCommand || skill.disableSlashCommand
                    merged[existingIdx] = upgraded
                } else if !existing.disableSlashCommand && skill.disableSlashCommand {
                    var upgraded = existing
                    upgraded.disableSlashCommand = true
                    merged[existingIdx] = upgraded
                }
            } else {
                indexByLowerName[key] = merged.count
                merged.append(skill)
            }
        }
        return merged
    }

    private static func normalizedSkillScope(
        rawScope: String?,
        isBuiltin: Bool,
        pluginName: String?
    ) -> String {
        if pluginName != nil { return "Plugin" }
        if isBuiltin { return "Built-in" }
        if let raw = rawScope?.trimmingCharacters(in: .whitespacesAndNewlines), !raw.isEmpty {
            let upper = raw.uppercased()
            if upper.contains("GLOBAL") || upper.contains("USER") { return "Global" }
            if upper.contains("WORKSPACE") || upper.contains("PROJECT") { return "Workspace" }
            if upper.contains("BUILTIN") || upper.contains("BUILT_IN") { return "Built-in" }
            if upper.contains("PLUGIN") { return "Plugin" }
            if !upper.contains("UNSPECIFIED") { return raw }
        }
        return "Workspace"
    }

    /// Parses upstream `GetAllSkillsResponse { repeated WorkflowSpec skills }` into both
    /// `CustomizationsCatalog.skills` (`[SkillSummary]`) and `/` menu entries (`[SlashCommandItem]`,
    /// omitting entries with `disableSlashCommand == true`).
    public static func parseGetAllSkillsResponse(
        _ res: [String: JSONValue]
    ) -> (skills: [SkillSummary], slashCommands: [SlashCommandItem]) {
        guard let rawSkills = res["skills"]?.arrayValue else { return ([], []) }
        var skills: [SkillSummary] = []
        var skillIndexByLowerName: [String: Int] = [:]
        var slashCommands: [SlashCommandItem] = []
        var slashIndexByLowerCmd: [String: Int] = [:]

        for entry in rawSkills {
            guard let obj = entry.objectValue,
                  let rawName = nonEmptyString(obj["name"]?.stringValue) else { continue }
            let cleanName = rawName.hasPrefix("/")
                ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
                : rawName
            guard !cleanName.isEmpty else { continue }

            let path = nonEmptyString(obj["path"]?.stringValue)
                ?? nonEmptyString(obj["definitionPath"]?.stringValue)
                ?? nonEmptyString(obj["definition_path"]?.stringValue)
            let isBuiltin = (obj["isBuiltin"]?.boolValue
                ?? obj["is_builtin"]?.boolValue
                ?? obj["isBuiltIn"]?.boolValue
                ?? false)
                || (path?.localizedCaseInsensitiveContains("/builtin/") == true)
            let pluginName = nonEmptyString(obj["pluginName"]?.stringValue)
                ?? nonEmptyString(obj["plugin_name"]?.stringValue)
            let disableSlashCommand = obj["disableSlashCommand"]?.boolValue
                ?? obj["disable_slash_command"]?.boolValue
                ?? false
            let rawScope = nonEmptyString(obj["scope"]?.stringValue)
                ?? nonEmptyString(obj["customizationScope"]?.stringValue)
                ?? nonEmptyString(obj["customization_scope"]?.stringValue)
                ?? nonEmptyString(obj["discoveryCategory"]?.stringValue)
                ?? nonEmptyString(obj["discovery_category"]?.stringValue)
            let resolvedScope = normalizedSkillScope(
                rawScope: rawScope,
                isBuiltin: isBuiltin,
                pluginName: pluginName
            )
            let rawDesc = nonEmptyString(obj["description"]?.stringValue)
            let summaryObj = SkillSummary(
                name: cleanName,
                description: rawDesc ?? "",
                scope: resolvedScope,
                isEnabled: true,
                path: path,
                disableSlashCommand: disableSlashCommand
            )

            let lowerName = cleanName.lowercased()
            if let existingIdx = skillIndexByLowerName[lowerName] {
                let existingHasPath = !(skills[existingIdx].path?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let incomingHasPath = !(path?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                if !existingHasPath && incomingHasPath {
                    skills[existingIdx] = summaryObj
                }
            } else {
                skillIndexByLowerName[lowerName] = skills.count
                skills.append(summaryObj)
            }

            guard !disableSlashCommand else { continue }

            let cmd = "/\(cleanName)"
            let lowerCmd = cmd.lowercased()
            let known = knownSlashCommandsByLowercase[lowerCmd]
            let displayTitle = nonEmptyString(obj["displayName"]?.stringValue)
                ?? nonEmptyString(obj["display_name"]?.stringValue)
                ?? known?.title
                ?? cleanName
            let slashSummary = rawDesc ?? known?.summary ?? "Skill"
            let slashItem = SlashCommandItem(
                command: cmd,
                title: displayTitle,
                summary: slashSummary,
                icon: known?.icon ?? .commandCustomSkill,
                category: .customSkill,
                availableInRemoteAgent: known?.availableInRemoteAgent ?? true,
                requiresPaidPlan: known?.requiresPaidPlan ?? false,
                aliases: known?.aliases ?? [],
                executionKind: .promptPrefix,
                availableInNewConversation: known?.availableInNewConversation ?? true,
                scopeLabel: pluginName ?? resolvedScope,
                isBuiltInSkill: isBuiltin || (known?.isBuiltInSkill == true),
                slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
                definitionPath: path,
                modelFacingText: nil,
                wireName: cleanName
            )

            if let existingSlashIdx = slashIndexByLowerCmd[lowerCmd] {
                let existingHasPath = !(slashCommands[existingSlashIdx].definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                let incomingHasPath = !(path?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                if !existingHasPath && incomingHasPath {
                    slashCommands[existingSlashIdx] = slashItem
                }
            } else {
                slashIndexByLowerCmd[lowerCmd] = slashCommands.count
                slashCommands.append(slashItem)
            }
        }

        return (skills: skills, slashCommands: slashCommands)
    }

    public static func parseGetAllPluginsResponse(
        _ res: [String: JSONValue],
        extraCustomAgents: [String] = []
    ) -> CustomizationsCatalog {
        let rawPlugins = res["plugins"]?.arrayValue ?? []
        var plugins: [PluginCatalogItem] = []
        var skills: [SkillSummary] = []
        var rules: [RuleSummary] = []
        var mcpServers: [McpServerStatusItem] = []
        var hooks: [LifecycleHookItem] = []
        var customAgents: [String] = []
        var seenPluginIds: Set<String> = []
        var seenSkillNames: Set<String> = []
        var seenRuleNames: Set<String> = []
        var seenServerNames: Set<String> = []
        var seenAgentNames: Set<String> = []

        for val in rawPlugins {
            guard let obj = val.objectValue else { continue }
            let path = obj["path"]?.stringValue ?? ""
            let dirName = path
                .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                .split(separator: "/")
                .last
                .map(String.init)?
                .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
            let rawName = nonEmptyString(obj["name"]?.stringValue) ?? dirName
            let displayName = nonEmptyString(obj["displayName"]?.stringValue) ?? rawName
            let pluginId = nonEmptyString(obj["id"]?.stringValue) ?? (dirName.isEmpty ? rawName : dirName)
            guard !pluginId.isEmpty, !displayName.isEmpty, seenPluginIds.insert(pluginId).inserted else { continue }

            let disabled = obj["disabled"]?.boolValue ?? false
            let isEnabled = obj["isEnabled"]?.boolValue ?? !disabled
            let isBuiltIn = path.localizedCaseInsensitiveContains("/builtin/plugins/")
                || (obj["isBuiltIn"]?.boolValue == true)
                || (obj["isBuiltin"]?.boolValue == true)
            let isGlobal = obj["isGlobal"]?.boolValue ?? false
            let explicitScope = nonEmptyString(obj["scope"]?.stringValue)
            let scope = explicitScope ?? (isBuiltIn ? "Built-in" : (isGlobal ? "Global" : "Workspace"))

            let rawSkills = obj["skills"]?.arrayValue ?? []
            let rawRules = obj["rules"]?.arrayValue ?? []
            let rawAgents = obj["agents"]?.arrayValue ?? []
            let rawMcpServers = obj["mcpServers"]?.arrayValue ?? []
            let hasHooks = !(obj["hooksJson"]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                || !(obj["hooks"]?.arrayValue?.isEmpty ?? true)

            var firstMcpError = nonEmptyString(obj["mcpStartupError"]?.stringValue)
            for srvVal in rawMcpServers {
                guard let srvObj = srvVal.objectValue,
                      let srvName = nonEmptyString(srvObj["name"]?.stringValue) else { continue }
                let srvErr = nonEmptyString(srvObj["errorMessage"]?.stringValue)
                    ?? nonEmptyString(srvObj["error"]?.stringValue)
                if firstMcpError == nil, let srvErr {
                    firstMcpError = srvErr
                }
                if isEnabled, seenServerNames.insert(srvName).inserted {
                    let stateStr = (srvObj["state"]?.stringValue ?? (srvErr != nil ? "error" : "connected")).lowercased()
                    let state = McpServerStatusItem.ConnectionState(rawValue: stateStr)
                        ?? (srvErr != nil ? .error : .connected)
                    mcpServers.append(
                        McpServerStatusItem(
                            name: srvName,
                            transport: nonEmptyString(srvObj["transport"]?.stringValue) ?? "stdio",
                            state: state,
                            toolCount: srvObj["toolCount"]?.intValue ?? 0,
                            errorMessage: srvErr,
                            missingCommandHint: nonEmptyString(srvObj["missingCommandHint"]?.stringValue),
                            oauthConnected: srvObj["oauthConnected"]?.boolValue ?? true
                        )
                    )
                }
            }

            if isEnabled {
                for skillVal in rawSkills {
                    guard let skillObj = skillVal.objectValue,
                          let skillName = nonEmptyString(skillObj["name"]?.stringValue),
                          seenSkillNames.insert(skillName).inserted else { continue }
                    let firstLineDesc = nonEmptyString(skillObj["description"]?.stringValue)?
                        .components(separatedBy: .newlines)
                        .first?
                        .trimmingCharacters(in: .whitespacesAndNewlines)
                    let desc = firstLineDesc.map { String($0.prefix(140)) } ?? "From plugin \(displayName)"
                    let skillPath = nonEmptyString(skillObj["path"]?.stringValue)
                        ?? nonEmptyString(skillObj["definitionPath"]?.stringValue)
                        ?? nonEmptyString(skillObj["definition_path"]?.stringValue)
                    let disableSlash = skillObj["disableSlashCommand"]?.boolValue
                        ?? skillObj["disable_slash_command"]?.boolValue
                        ?? false
                    skills.append(
                        SkillSummary(
                            name: skillName,
                            description: desc,
                            scope: "Plugin",
                            isEnabled: true,
                            path: skillPath,
                            disableSlashCommand: disableSlash
                        )
                    )
                }

                for ruleVal in rawRules {
                    guard let ruleObj = ruleVal.objectValue else { continue }
                    let absPath = nonEmptyString(ruleObj["absolutePath"]?.stringValue)
                        ?? nonEmptyString(ruleObj["path"]?.stringValue)
                        ?? ""
                    let pathBasename = absPath
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                        .split(separator: "/")
                        .last
                        .map(String.init)
                    guard let ruleName = nonEmptyString(ruleObj["name"]?.stringValue) ?? nonEmptyString(pathBasename),
                          seenRuleNames.insert(ruleName).inserted else { continue }
                    let preview = nonEmptyString(ruleObj["description"]?.stringValue)
                        ?? nonEmptyString(ruleObj["preview"]?.stringValue)
                        ?? "From plugin \(displayName)"
                    rules.append(
                        RuleSummary(
                            name: ruleName,
                            scope: (isGlobal || isBuiltIn) ? "Global" : "Workspace",
                            preview: String(preview.prefix(160)),
                            isActive: true
                        )
                    )
                }

                for agentVal in rawAgents {
                    let agentName = nonEmptyString(agentVal.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["agent"]?.objectValue?["name"]?.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["agent"]?.objectValue?["displayName"]?.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["name"]?.stringValue)
                        ?? nonEmptyString(agentVal.objectValue?["displayName"]?.stringValue)
                    if let agentName, seenAgentNames.insert(agentName).inserted {
                        customAgents.append(agentName)
                    }
                }

                if hasHooks {
                    hooks.append(
                        LifecycleHookItem(
                            id: "hook-\(pluginId)",
                            eventName: "PluginHook",
                            command: displayName
                        )
                    )
                }
            }

            var parts: [String] = []
            if !rawSkills.isEmpty { parts.append("\(rawSkills.count) \(rawSkills.count == 1 ? "skill" : "skills")") }
            if !rawMcpServers.isEmpty { parts.append("\(rawMcpServers.count) \(rawMcpServers.count == 1 ? "MCP server" : "MCP servers")") }
            if !rawRules.isEmpty { parts.append("\(rawRules.count) \(rawRules.count == 1 ? "rule" : "rules")") }
            if !rawAgents.isEmpty { parts.append("\(rawAgents.count) \(rawAgents.count == 1 ? "agent" : "agents")") }
            if hasHooks { parts.append("hooks") }
            let componentSummary = parts.joined(separator: " · ")

            let manifestDesc = nonEmptyString(obj["description"]?.stringValue)?
                .components(separatedBy: .newlines)
                .first?
                .trimmingCharacters(in: .whitespacesAndNewlines)
            let summary = manifestDesc.map { String($0.prefix(160)) }
                ?? (componentSummary.isEmpty ? (isBuiltIn ? "Built-in plugin" : "Installed plugin") : componentSummary)

            let authorName = nonEmptyString(obj["author"]?.stringValue)
                ?? nonEmptyString(obj["author"]?.objectValue?["name"]?.stringValue)

            plugins.append(
                PluginCatalogItem(
                    id: pluginId,
                    name: displayName,
                    provider: authorName ?? nonEmptyString(obj["provider"]?.stringValue) ?? displayName,
                    description: summary,
                    scope: scope,
                    isInstalled: true,
                    isEnabled: isEnabled,
                    isFeaturedPartner: obj["isFeaturedPartner"]?.boolValue ?? false,
                    accountSignedIn: obj["accountSignedIn"]?.boolValue ?? false,
                    mcpStartupError: firstMcpError,
                    suggestedPrompts: Array((obj["suggestedPrompts"]?.arrayValue ?? []).compactMap(\.stringValue).prefix(3)),
                    directoryName: dirName,
                    isBuiltIn: isBuiltIn,
                    skillCount: rawSkills.count,
                    ruleCount: rawRules.count,
                    agentCount: rawAgents.count,
                    mcpServerCount: rawMcpServers.count,
                    hasHooks: hasHooks
                )
            )
        }

        for agent in extraCustomAgents {
            let cleaned = agent.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty,
               cleaned.caseInsensitiveCompare("Default") != .orderedSame,
               seenAgentNames.insert(cleaned).inserted {
                customAgents.append(cleaned)
            }
        }

        return CustomizationsCatalog(
            skills: skills,
            rules: rules,
            customAgents: customAgents,
            mcpServers: mcpServers,
            plugins: plugins,
            hooks: hooks,
            loadedTokensLabel: nonEmptyString(res["loadedTokensLabel"]?.stringValue) ?? "",
            supportsPluginToggle: res["supportsToggle"]?.boolValue == true
        )
    }

    public static func parseCustomizationsCatalogResponse(
        _ res: [String: JSONValue],
        extraCustomAgents: [String] = []
    ) -> CustomizationsCatalog {
        let skills: [SkillSummary] = (res["skills"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue, let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            let path = nonEmptyString(obj["path"]?.stringValue)
                ?? nonEmptyString(obj["definitionPath"]?.stringValue)
                ?? nonEmptyString(obj["definition_path"]?.stringValue)
            let disableSlash = obj["disableSlashCommand"]?.boolValue
                ?? obj["disable_slash_command"]?.boolValue
                ?? false
            return SkillSummary(
                name: name,
                description: obj["description"]?.stringValue ?? "",
                scope: nonEmptyString(obj["scope"]?.stringValue) ?? "Workspace",
                isEnabled: obj["isEnabled"]?.boolValue ?? true,
                path: path,
                disableSlashCommand: disableSlash
            )
        }
        let rules: [RuleSummary] = (res["rules"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue, let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            return RuleSummary(
                name: name,
                scope: nonEmptyString(obj["scope"]?.stringValue) ?? "Workspace",
                preview: obj["preview"]?.stringValue ?? "",
                isActive: obj["isActive"]?.boolValue ?? true
            )
        }
        var agents: [String] = []
        var seenAgents: Set<String> = []
        for candidate in (res["customAgents"]?.arrayValue ?? []).compactMap(\.stringValue) + extraCustomAgents {
            let cleaned = candidate.trimmingCharacters(in: .whitespacesAndNewlines)
            if !cleaned.isEmpty,
               cleaned.caseInsensitiveCompare("Default") != .orderedSame,
               seenAgents.insert(cleaned).inserted {
                agents.append(cleaned)
            }
        }
        let servers: [McpServerStatusItem] = (res["mcpServers"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue, let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            let state = McpServerStatusItem.ConnectionState(rawValue: (obj["state"]?.stringValue ?? "connected").lowercased()) ?? .connected
            return McpServerStatusItem(
                name: name,
                transport: nonEmptyString(obj["transport"]?.stringValue) ?? "stdio",
                state: state,
                toolCount: obj["toolCount"]?.intValue ?? 0,
                errorMessage: nonEmptyString(obj["errorMessage"]?.stringValue),
                missingCommandHint: nonEmptyString(obj["missingCommandHint"]?.stringValue),
                oauthConnected: obj["oauthConnected"]?.boolValue ?? true
            )
        }
        let plugins: [PluginCatalogItem] = (res["plugins"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue,
                  let id = nonEmptyString(obj["id"]?.stringValue),
                  let name = nonEmptyString(obj["name"]?.stringValue) else { return nil }
            let isBuiltIn = (obj["isBuiltIn"]?.boolValue == true) || (obj["isBuiltin"]?.boolValue == true)
            return PluginCatalogItem(
                id: id,
                name: name,
                provider: nonEmptyString(obj["provider"]?.stringValue) ?? name,
                description: obj["summary"]?.stringValue ?? obj["description"]?.stringValue ?? "",
                scope: nonEmptyString(obj["scope"]?.stringValue) ?? (isBuiltIn ? "Built-in" : "Global"),
                isInstalled: obj["isInstalled"]?.boolValue ?? true,
                isEnabled: obj["isEnabled"]?.boolValue ?? true,
                isFeaturedPartner: obj["isFeaturedPartner"]?.boolValue ?? false,
                accountSignedIn: obj["accountSignedIn"]?.boolValue ?? false,
                mcpStartupError: nonEmptyString(obj["mcpStartupError"]?.stringValue),
                suggestedPrompts: (obj["suggestedPrompts"]?.arrayValue ?? []).compactMap(\.stringValue),
                directoryName: nonEmptyString(obj["directoryName"]?.stringValue) ?? "",
                isBuiltIn: isBuiltIn
            )
        }
        let hooks: [LifecycleHookItem] = (res["hooks"]?.arrayValue ?? []).compactMap { val in
            guard let obj = val.objectValue,
                  let eventName = nonEmptyString(obj["eventName"]?.stringValue) ?? nonEmptyString(obj["event"]?.stringValue),
                  let cmd = nonEmptyString(obj["command"]?.stringValue) else { return nil }
            return LifecycleHookItem(
                id: nonEmptyString(obj["id"]?.stringValue) ?? UUID().uuidString,
                eventName: eventName,
                matcher: nonEmptyString(obj["matcher"]?.stringValue) ?? "*",
                command: cmd,
                timeoutSeconds: obj["timeoutSeconds"]?.intValue ?? 60,
                isValid: obj["isValid"]?.boolValue ?? true
            )
        }
        return CustomizationsCatalog(
            skills: skills,
            rules: rules,
            customAgents: agents,
            mcpServers: servers,
            plugins: plugins,
            hooks: hooks,
            loadedTokensLabel: nonEmptyString(res["loadedTokensLabel"]?.stringValue) ?? "",
            supportsPluginToggle: res["supportsToggle"]?.boolValue ?? true
        )
    }

    public func restartMcpServer(serverName: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "RefreshMcpServers",
                body: ["serverName": .string(serverName), "shallow": .bool(false)]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "RestartMcpServer",
            body: ["serverName": .string(serverName)]
        )
    }

    public func togglePlugin(
        pluginId: String,
        isEnabled: Bool,
        instanceUuidOverride: String? = nil
    ) async throws {
        _ = try await callUnaryJSON(
            method: "TogglePlugin",
            body: ["pluginId": .string(pluginId), "isEnabled": .bool(isEnabled)],
            instanceUuidOverride: instanceUuidOverride
        )
    }

    public func installMarketplacePlugin(pluginId: String) async throws {
        do {
            _ = try await callUnaryJSON(
                method: "InstallCascadePlugin",
                body: [
                    "metadata": .object(["ideName": .string("antigravity")]),
                    "pluginId": .string(pluginId)
                ]
            )
            return
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
        }
        _ = try await callUnaryJSON(
            method: "InstallPlugin",
            body: ["pluginId": .string(pluginId)]
        )
    }

    public func searchAllConversations(query: String) async throws -> [CascadeSummary] {
        let res: [String: JSONValue]
        do {
            res = try await callUnaryJSON(
                method: "SearchConversations",
                body: ["query": .string(query), "limit": .int(20)]
            )
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if !ProtocolCompatibilityEngine.isMethodUnimplementedError(error) { throw error }
            res = try await callUnaryJSON(
                method: "SearchAllConversations",
                body: ["query": .string(query)]
            )
        }
        guard let list = res["results"]?.arrayValue ?? res["trajectories"]?.arrayValue else {
            return []
        }
        return list.compactMap { item -> CascadeSummary? in
            guard let obj = item.objectValue,
                  let id = Self.nonEmptyString(obj["cascadeId"]?.stringValue) ?? Self.nonEmptyString(obj["cascade_id"]?.stringValue),
                  let title = Self.nonEmptyString(obj["title"]?.stringValue) else { return nil }
            return CascadeSummary(
                cascadeId: id,
                title: title,
                projectSlug: Self.nonEmptyString(obj["projectSlug"]?.stringValue)
                    ?? Self.nonEmptyString(obj["workspaceName"]?.stringValue)
                    ?? Self.nonEmptyString(obj["workspace_name"]?.stringValue)
                    ?? "workspace",
                workspaceUri: obj["workspaceUri"]?.stringValue ?? obj["workspace_uri"]?.stringValue ?? "",
                branchName: obj["branchName"]?.stringValue ?? "main",
                status: CortexStepStatus.from(jsonName: obj["status"]?.stringValue ?? "DONE"),
                stepCount: obj["stepCount"]?.intValue ?? 0,
                // A search result has no time of its own.
                updatedAt: Date(timeIntervalSince1970: 0),
                statusSubtitle: obj["snippet"]?.stringValue ?? obj["statusSubtitle"]?.stringValue ?? "",
                isArchived: obj["archived"]?.boolValue ?? false
            )
        }
    }

    private static let readDirIgnoredDirs: Set<String> = [
        ".git", "node_modules", ".build", ".gradle", "build", "deriveddata",
        ".venv", "__pycache__", "pods", "dist", "target", ".idea",
        ".swiftpm", ".next", ".nuxt", "out", "vendor", ".cache"
    ]

    /// Searches files in the active Desktop workspace via upstream `SearchFiles`, falling back to
    /// Companion Bridge `SearchWorkspaceFiles` and then upstream `LanguageServerService/ReadDir`
    /// (bounded 2-level BFS + 60s cache) when unavailable (including Google Cloud Relay's Boq HTTP
    /// 500 `[2,"Unknown Error."]` wrapper).
    public func searchWorkspaceFiles(
        query: String,
        workspaceUri: String? = nil,
        limit: Int = 20,
        instanceUuidOverride: String? = nil
    ) async -> WorkspaceFileSearchResult {
        let cleanedWorkspace = workspaceUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedWorkspace.hasPrefix("cloud://") {
            return .empty
        }
        let clampedLimit = max(1, min(limit, 50))
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let workspaceCacheKey = Self.workspaceFileSearchCacheKey(hostKey: hostKey, workspaceUri: cleanedWorkspace)
        let currentProfile = capabilityProfile(forHostKey: hostKey)
        if currentProfile.isMethodKnownUnsupported("SearchFiles")
            && currentProfile.isMethodKnownUnsupported("SearchWorkspaceFiles") {
            if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                query: query,
                workspaceUri: cleanedWorkspace,
                limit: clampedLimit,
                hostKey: hostKey,
                instanceUuidOverride: instanceUuidOverride
            ) {
                return WorkspaceFileSearchResult(files: fallbackItems)
            }
            return WorkspaceFileSearchResult(
                files: [],
                isHostUnsupported: true,
                unsupportedMessage: currentProfile.userFacingUnsupportedMessage(for: .workspaceFileSearch)
            )
        }
        if let workspaceCacheKey, isSearchFilesTimeoutCooldownActive(for: workspaceCacheKey) {
            if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                query: query,
                workspaceUri: cleanedWorkspace,
                limit: clampedLimit,
                hostKey: hostKey,
                instanceUuidOverride: instanceUuidOverride
            ) {
                return WorkspaceFileSearchResult(files: fallbackItems)
            }
            searchFilesTimeoutCooldownByWorkspaceKey.removeValue(forKey: workspaceCacheKey)
        }
        let trimmedQuery = query.trimmingCharacters(in: .whitespacesAndNewlines)
        let searchTimeout: TimeInterval = (trimmedQuery.isEmpty && !cleanedWorkspace.isEmpty) ? 6.0 : 8.0
        var searchFilesBody: [String: JSONValue] = [
            "query": .string(trimmedQuery),
            "maxResults": .int(clampedLimit),
            "includeDirectories": .bool(true)
        ]
        var legacyBody: [String: JSONValue] = [
            "query": .string(trimmedQuery),
            "limit": .int(clampedLimit)
        ]
        if !cleanedWorkspace.isEmpty {
            searchFilesBody["workspaceUri"] = .string(cleanedWorkspace)
            legacyBody["workspaceUri"] = .string(cleanedWorkspace)
        }
        do {
            let res: [String: JSONValue]
            if currentProfile.isMethodKnownUnsupported("SearchFiles") {
                res = try await callUnaryJSON(
                    method: "SearchWorkspaceFiles",
                    body: legacyBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: searchTimeout
                )
            } else {
                do {
                    res = try await callUnaryJSON(
                        method: "SearchFiles",
                        body: searchFilesBody,
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: false,
                        timeoutInterval: searchTimeout
                    )
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    let searchFilesUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
                        || (channel == .cloudRelay
                            && ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(error))
                    if !searchFilesUnsupported { throw error }
                    mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                        profile.recordMethodUnsupported("SearchFiles")
                    }
                    res = try await callUnaryJSON(
                        method: "SearchWorkspaceFiles",
                        body: legacyBody,
                        instanceUuidOverride: instanceUuidOverride,
                        allowCrossHostFailover: false,
                        timeoutInterval: searchTimeout
                    )
                }
            }
            let items = Self.parseSearchWorkspaceFilesResponse(res, workspaceUri: cleanedWorkspace)
            if items.isEmpty && trimmedQuery.isEmpty && !cleanedWorkspace.isEmpty {
                if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                    query: query,
                    workspaceUri: cleanedWorkspace,
                    limit: clampedLimit,
                    hostKey: hostKey,
                    instanceUuidOverride: instanceUuidOverride
                ), !fallbackItems.isEmpty {
                    return WorkspaceFileSearchResult(files: fallbackItems)
                }
            }
            return WorkspaceFileSearchResult(files: items)
        } catch {
            let isUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
                || (channel == .cloudRelay
                    && ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(error))
            if isUnsupported {
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    profile.recordMethodUnsupported("SearchFiles")
                    profile.recordMethodUnsupported("SearchWorkspaceFiles")
                }
                if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                    query: query,
                    workspaceUri: cleanedWorkspace,
                    limit: clampedLimit,
                    hostKey: hostKey,
                    instanceUuidOverride: instanceUuidOverride
                ) {
                    return WorkspaceFileSearchResult(files: fallbackItems)
                }
                let updatedProfile = capabilityProfile(forHostKey: hostKey)
                return WorkspaceFileSearchResult(
                    files: [],
                    isHostUnsupported: true,
                    unsupportedMessage: updatedProfile.userFacingUnsupportedMessage(for: .workspaceFileSearch)
                )
            }
            let isOfflineOrUnregistered: Bool = {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                    return true
                }
                if case let AntigravityRPCError.httpError(code, body) = error,
                   code == 503,
                   body.localizedCaseInsensitiveContains("host is offline") {
                    return true
                }
                return false
            }()
            let isTimeout: Bool = {
                guard !isOfflineOrUnregistered else { return false }
                if let urlErr = error as? URLError, urlErr.code == .timedOut {
                    return true
                }
                if case let AntigravityRPCError.httpError(code, body) = error {
                    if code == 408 || code == 504 { return true }
                    let lowerBody = body.lowercased()
                    if lowerBody.contains("timed out") || lowerBody.contains("timeout") { return true }
                }
                let lowerDesc = error.localizedDescription.lowercased()
                return lowerDesc.contains("timed out") || lowerDesc.contains("-1001")
            }()
            let isTransientRelayFailure: Bool = {
                guard !isOfflineOrUnregistered else { return false }
                if isTimeout { return true }
                if case let AntigravityRPCError.httpError(code, _) = error {
                    return code == 502 || code == 503 || code == 504
                }
                return false
            }()
            if isTransientRelayFailure {
                // Fall back to bounded ReadDir without permanently marking SearchFiles unsupported,
                // and cool down SearchFiles for 60s (matching ReadDir cache TTL) so subsequent
                // keystrokes filter cached workspace entries instantaneously instead of re-timing out.
                if let fallbackItems = await searchWorkspaceFilesViaReadDir(
                    query: query,
                    workspaceUri: cleanedWorkspace,
                    limit: clampedLimit,
                    hostKey: hostKey,
                    instanceUuidOverride: instanceUuidOverride
                ) {
                    if let workspaceCacheKey {
                        recordSearchFilesTimeoutCooldown(for: workspaceCacheKey)
                    }
                    return WorkspaceFileSearchResult(files: fallbackItems)
                }
            }
            let userMessage = isTimeout
                ? "Workspace search timed out. Check your connection or tap Retry."
                : ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            return WorkspaceFileSearchResult(
                files: [],
                isHostUnsupported: false,
                unsupportedMessage: nil,
                errorMessage: userMessage,
                failure: SheetListFailure.from(error, channel: channel)
            )
        }
    }

    private static func workspaceFileSearchCacheKey(hostKey: String, workspaceUri: String) -> String? {
        guard !workspaceUri.isEmpty, !workspaceUri.hasPrefix("cloud://") else { return nil }
        var path = RemoteFolderPathUtils.fileUriToPath(workspaceUri)
        while path.count > 1 && path.hasSuffix("/") { path.removeLast() }
        guard !path.isEmpty else { return nil }
        return "\(hostKey)|\(path.lowercased())"
    }

    private func isSearchFilesTimeoutCooldownActive(for cacheKey: String) -> Bool {
        guard let recordedAt = searchFilesTimeoutCooldownByWorkspaceKey[cacheKey] else { return false }
        let elapsed = Date().timeIntervalSince(recordedAt)
        if elapsed >= 0 && elapsed < 60.0 {
            return true
        }
        searchFilesTimeoutCooldownByWorkspaceKey.removeValue(forKey: cacheKey)
        return false
    }

    private func recordSearchFilesTimeoutCooldown(for cacheKey: String) {
        if searchFilesTimeoutCooldownByWorkspaceKey.count >= 24,
           searchFilesTimeoutCooldownByWorkspaceKey[cacheKey] == nil,
           let firstKey = searchFilesTimeoutCooldownByWorkspaceKey.keys.first {
            searchFilesTimeoutCooldownByWorkspaceKey.removeValue(forKey: firstKey)
        }
        searchFilesTimeoutCooldownByWorkspaceKey[cacheKey] = Date()
    }

    /// Browses immediate directories and files of `directoryPath` via `LanguageServerService/ReadDir`
    /// (cached 30s per host + directory + workspace root) so Workspace Files & Folders can navigate
    /// arbitrary subdirectory depths without truncating to top-level files.
    ///
    /// Returns `nil` when `ReadDir` is unavailable or returns no `entries` array (e.g. older hosts),
    /// allowing callers to fall back to flat `SearchFiles` / `SearchWorkspaceFiles`.
    public func browseWorkspaceDirectory(
        directoryPath: String,
        workspaceRootUri: String? = nil,
        instanceUuidOverride: String? = nil,
        forceRefresh: Bool = false
    ) async -> WorkspaceFileSearchResult? {
        let cleanedDir = directoryPath.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanedDir.isEmpty, !cleanedDir.hasPrefix("cloud://") else { return nil }
        let cleanedRoot = workspaceRootUri?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        if cleanedRoot.hasPrefix("cloud://") { return nil }

        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        let profile = capabilityProfile(forHostKey: hostKey)
        if profile.isMethodKnownUnsupported("ReadDir") {
            return nil
        }

        var dirPath = RemoteFolderPathUtils.fileUriToPath(cleanedDir)
        while dirPath.count > 1 && dirPath.hasSuffix("/") { dirPath.removeLast() }
        if dirPath.isEmpty { dirPath = "/" }

        var rootPath: String
        if !cleanedRoot.isEmpty {
            rootPath = RemoteFolderPathUtils.fileUriToPath(cleanedRoot)
            while rootPath.count > 1 && rootPath.hasSuffix("/") { rootPath.removeLast() }
            if rootPath.isEmpty { rootPath = "/" }
        } else {
            rootPath = dirPath
        }

        let cacheKey = "\(hostKey)|\(dirPath.lowercased())|\(rootPath.lowercased())"
        let now = Date()
        if !forceRefresh,
           let cached = readDirDirectoryCache[cacheKey],
           now.timeIntervalSince(cached.fetchedAt) < 120.0 {
            return WorkspaceFileSearchResult(files: cached.items)
        }

        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(dirPath)
        do {
            let res = try await callUnaryJSON(
                method: "ReadDir",
                body: [
                    "uri": .string(requestUri),
                    "userInitiated": .bool(true)
                ],
                instanceUuidOverride: targetUuid,
                allowCrossHostFailover: false,
                timeoutInterval: 8.0
            )
            guard let entries = res["entries"]?.arrayValue else {
                return nil
            }
            let mapped = Self.parseReadDirMentionEntries(
                entries,
                dirPath: dirPath,
                workspaceRootPath: rootPath
            )
            if readDirDirectoryCache.count >= 64,
               readDirDirectoryCache[cacheKey] == nil,
               let firstKey = readDirDirectoryCache.keys.first {
                readDirDirectoryCache.removeValue(forKey: firstKey)
            }
            readDirDirectoryCache[cacheKey] = ReadDirWorkspaceFileCacheEntry(items: mapped, fetchedAt: Date())
            return WorkspaceFileSearchResult(files: mapped)
        } catch is CancellationError {
            return nil
        } catch {
            let isUnsupported = ProtocolCompatibilityEngine.isMethodUnimplementedError(error)
                || (channel == .cloudRelay
                    && ProtocolCompatibilityEngine.isRelayUnknownMethodFallbackError(error))
            if isUnsupported {
                mutateCapabilityProfile(for: instanceUuidOverride) { profile in
                    profile.recordMethodUnsupported("ReadDir")
                }
                return nil
            }
            let isOfflineOrUnregistered: Bool = {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(error) {
                    return true
                }
                if case let AntigravityRPCError.httpError(code, body) = error,
                   code == 503,
                   body.localizedCaseInsensitiveContains("host is offline") {
                    return true
                }
                return false
            }()
            let isTimeout: Bool = {
                guard !isOfflineOrUnregistered else { return false }
                if let urlErr = error as? URLError, urlErr.code == .timedOut {
                    return true
                }
                if case let AntigravityRPCError.httpError(code, body) = error {
                    if code == 408 || code == 504 { return true }
                    let lowerBody = body.lowercased()
                    if lowerBody.contains("timed out") || lowerBody.contains("timeout") { return true }
                }
                let lowerDesc = error.localizedDescription.lowercased()
                return lowerDesc.contains("timed out") || lowerDesc.contains("-1001")
            }()
            let userMessage = isTimeout
                ? "Directory listing timed out. Check your connection or tap Retry."
                : ProtocolCompatibilityEngine.formatUserFacingRpcError(error)
            return WorkspaceFileSearchResult(
                files: [],
                isHostUnsupported: false,
                unsupportedMessage: nil,
                errorMessage: userMessage,
                failure: SheetListFailure.from(error, channel: channel)
            )
        }
    }

    /// Last listing of `directoryPath` loaded in the past 30 minutes, for showing content while it refreshes.
    public func lastKnownWorkspaceDirectory(
        directoryPath: String,
        workspaceRootUri: String?,
        instanceUuidOverride: String? = nil
    ) -> [WorkspaceFileSearchItem]? {
        func normalizedPath(_ uri: String) -> String {
            var path = RemoteFolderPathUtils.fileUriToPath(uri.trimmingCharacters(in: .whitespacesAndNewlines))
            while path.count > 1 && path.hasSuffix("/") { path.removeLast() }
            return path.lowercased()
        }
        let directory = normalizedPath(directoryPath)
        let root = workspaceRootUri.map(normalizedPath) ?? ""
        let hostKey = capabilityHostKey(for: instanceUuidOverride)
        guard !directory.isEmpty,
              let entry = readDirDirectoryCache["\(hostKey)|\(directory)|\(root.isEmpty ? directory : root)"],
              Date().timeIntervalSince(entry.fetchedAt) < 30 * 60 else {
            return nil
        }
        return entry.items
    }

    private func searchWorkspaceFilesViaReadDir(
        query: String,
        workspaceUri: String,
        limit: Int,
        hostKey: String,
        instanceUuidOverride: String?
    ) async -> [WorkspaceFileSearchItem]? {
        let cleanedWs = workspaceUri.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanedWs.isEmpty, !cleanedWs.hasPrefix("cloud://") else { return nil }
        let profile = capabilityProfile(forHostKey: hostKey)
        if profile.isMethodKnownUnsupported("ReadDir") {
            return nil
        }

        let workspacePath = RemoteFolderPathUtils.fileUriToPath(cleanedWs)
            .trimmingCharacters(in: CharacterSet(charactersIn: "/").inverted.union(.init(charactersIn: "")))
            .isEmpty ? "" : {
                var p = RemoteFolderPathUtils.fileUriToPath(cleanedWs)
                while p.count > 1 && p.hasSuffix("/") { p.removeLast() }
                return p
            }()
        guard !workspacePath.isEmpty else { return nil }

        let cacheKey = "\(hostKey)|\(workspacePath.lowercased())"
        let now = Date()
        let q = query.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let rootDirCacheKey = "\(hostKey)|\(workspacePath.lowercased())|\(workspacePath.lowercased())"
        let baseItems: [WorkspaceFileSearchItem]
        if let cached = readDirWorkspaceFileCache[cacheKey], now.timeIntervalSince(cached.fetchedAt) < 60.0 {
            baseItems = cached.items
        } else {
            let rootEntries: [WorkspaceFileSearchItem]
            if let cachedRoot = readDirDirectoryCache[rootDirCacheKey],
               now.timeIntervalSince(cachedRoot.fetchedAt) < 120.0 {
                rootEntries = cachedRoot.items
            } else {
                guard let fetchedRoot = await fetchReadDirMentionEntries(
                    dirPath: workspacePath,
                    workspaceRootPath: workspacePath,
                    instanceUuidOverride: instanceUuidOverride
                ) else {
                    return nil
                }
                if readDirDirectoryCache.count >= 64,
                   readDirDirectoryCache[rootDirCacheKey] == nil,
                   let firstKey = readDirDirectoryCache.keys.first {
                    readDirDirectoryCache.removeValue(forKey: firstKey)
                }
                readDirDirectoryCache[rootDirCacheKey] = ReadDirWorkspaceFileCacheEntry(items: fetchedRoot, fetchedAt: Date())
                rootEntries = fetchedRoot
            }
            var seen = Set<String>()
            var collected: [WorkspaceFileSearchItem] = []
            for item in rootEntries {
                if seen.insert(item.path.lowercased()).inserted {
                    collected.append(item)
                }
            }
            if !q.isEmpty && collected.count < 400 {
                let subdirs = rootEntries.filter { item in
                    let trimmedName = item.displayName.trimmingCharacters(in: CharacterSet(charactersIn: "/")).lowercased()
                    return item.isDirectory
                        && !item.displayName.hasPrefix(".")
                        && !Self.readDirIgnoredDirs.contains(trimmedName)
                }.prefix(6)
                if !subdirs.isEmpty {
                    let childBatches = await withTaskGroup(of: (String, [WorkspaceFileSearchItem]).self) { group in
                        for dir in subdirs {
                            var dirPath = RemoteFolderPathUtils.fileUriToPath(dir.uri)
                            while dirPath.count > 1 && dirPath.hasSuffix("/") { dirPath.removeLast() }
                            let childKey = "\(hostKey)|\(dirPath.lowercased())|\(workspacePath.lowercased())"
                            if let cachedChild = readDirDirectoryCache[childKey],
                               now.timeIntervalSince(cachedChild.fetchedAt) < 120.0 {
                                group.addTask { (childKey, cachedChild.items) }
                            } else {
                                group.addTask { [dirPath, childKey] in
                                    let fetched = await self.fetchReadDirMentionEntries(
                                        dirPath: dirPath,
                                        workspaceRootPath: workspacePath,
                                        instanceUuidOverride: instanceUuidOverride
                                    ) ?? []
                                    return (childKey, fetched)
                                }
                            }
                        }
                        var batches: [(String, [WorkspaceFileSearchItem])] = []
                        for await batch in group {
                            batches.append(batch)
                        }
                        return batches
                    }
                    for (childKey, batch) in childBatches {
                        if !batch.isEmpty {
                            if readDirDirectoryCache.count >= 64,
                               readDirDirectoryCache[childKey] == nil,
                               let firstKey = readDirDirectoryCache.keys.first {
                                readDirDirectoryCache.removeValue(forKey: firstKey)
                            }
                            readDirDirectoryCache[childKey] = ReadDirWorkspaceFileCacheEntry(items: batch, fetchedAt: Date())
                        }
                        for item in batch {
                            if collected.count >= 400 { break }
                            if seen.insert(item.path.lowercased()).inserted {
                                collected.append(item)
                            }
                        }
                    }
                }
            }
            if readDirWorkspaceFileCache.count >= 24, let firstKey = readDirWorkspaceFileCache.keys.first {
                readDirWorkspaceFileCache.removeValue(forKey: firstKey)
            }
            readDirWorkspaceFileCache[cacheKey] = ReadDirWorkspaceFileCacheEntry(items: collected, fetchedAt: Date())
            baseItems = collected
        }

        if q.isEmpty {
            return Array(baseItems.prefix(limit))
        }
        let hostPrefix = "\(hostKey)|"
        let rootSuffix = "|\(workspacePath.lowercased())"
        let extraBrowsedItems = readDirDirectoryCache.compactMap { key, entry -> [WorkspaceFileSearchItem]? in
            guard key.hasPrefix(hostPrefix), key.hasSuffix(rootSuffix),
                  now.timeIntervalSince(entry.fetchedAt) < 120.0 else { return nil }
            return entry.items
        }.flatMap { $0 }
        let allItems: [WorkspaceFileSearchItem]
        if extraBrowsedItems.isEmpty {
            allItems = baseItems
        } else {
            var seen = Set<String>()
            var merged: [WorkspaceFileSearchItem] = []
            for item in baseItems where seen.insert(item.path.lowercased()).inserted {
                merged.append(item)
            }
            for item in extraBrowsedItems where seen.insert(item.path.lowercased()).inserted {
                merged.append(item)
            }
            allItems = merged
        }
        let ranked: [(Int, WorkspaceFileSearchItem)] = allItems.compactMap { item in
            guard let rank = MentionAutocompleteEngine.matchRank(
                queryLower: q,
                title: item.displayName,
                subtitle: item.path
            ) else {
                return nil
            }
            return (rank, item)
        }
        let sorted = MentionAutocompleteEngine.withoutGuesses(ranked, rank: \.0).sorted { lhs, rhs in
            if lhs.0 != rhs.0 { return lhs.0 < rhs.0 }
            if lhs.1.path.count != rhs.1.path.count { return lhs.1.path.count < rhs.1.path.count }
            return lhs.1.path.localizedCaseInsensitiveCompare(rhs.1.path) == .orderedAscending
        }
        return Array(sorted.prefix(limit).map(\.1))
    }

    private func fetchReadDirMentionEntries(
        dirPath: String,
        workspaceRootPath: String,
        instanceUuidOverride: String?
    ) async -> [WorkspaceFileSearchItem]? {
        let targetUuid = Self.nonEmptyString(instanceUuidOverride)
        let requestUri = RemoteFolderPathUtils.pathToFileUri(dirPath)
        guard let res = try? await callUnaryJSON(
            method: "ReadDir",
            body: [
                "uri": .string(requestUri),
                "userInitiated": .bool(true)
            ],
            instanceUuidOverride: targetUuid,
            allowCrossHostFailover: false,
            timeoutInterval: 8.0
        ) else {
            return nil
        }
        guard let entries = res["entries"]?.arrayValue else {
            return nil
        }
        return Self.parseReadDirMentionEntries(
            entries,
            dirPath: dirPath,
            workspaceRootPath: workspaceRootPath
        )
    }

    private static func parseReadDirMentionEntries(
        _ entries: [JSONValue],
        dirPath: String,
        workspaceRootPath: String
    ) -> [WorkspaceFileSearchItem] {
        let rootPrefix = workspaceRootPath == "/" ? "/" : "\(workspaceRootPath)/"
        let mapped: [WorkspaceFileSearchItem] = entries.compactMap { elem in
            guard let obj = elem.objectValue,
                  let entryUri = Self.nonEmptyString(obj["uri"]?.stringValue) else {
                return nil
            }
            var entryPath = RemoteFolderPathUtils.fileUriToPath(entryUri)
            while entryPath.count > 1 && entryPath.hasSuffix("/") { entryPath.removeLast() }
            let entryName = RemoteFolderPathUtils.basename(of: entryUri)
            guard !entryName.isEmpty, entryName != ".", entryName != "..", entryPath != dirPath else {
                return nil
            }
            let isDir = Self.isDirectoryFileType(obj["fileType"] ?? obj["file_type"])
            if isDir && Self.readDirIgnoredDirs.contains(entryName.lowercased()) {
                return nil
            }
            let relBase = entryPath.hasPrefix(rootPrefix)
                ? String(entryPath.dropFirst(rootPrefix.count))
                : entryName
            let relPath = isDir ? "\(relBase)/" : relBase
            let displayName = isDir ? "\(entryName)/" : entryName
            return WorkspaceFileSearchItem(
                path: relPath,
                displayName: displayName,
                uri: entryUri,
                isDirectory: isDir,
                isRecent: false
            )
        }
        return mapped.sorted { lhs, rhs in
            let lHidden = lhs.displayName.hasPrefix(".")
            let rHidden = rhs.displayName.hasPrefix(".")
            if lHidden != rHidden { return !lHidden }
            if lhs.isDirectory != rhs.isDirectory { return lhs.isDirectory }
            return lhs.displayName.localizedCaseInsensitiveCompare(rhs.displayName) == .orderedAscending
        }
    }

    public static func parseSearchWorkspaceFilesResponse(
        _ resp: [String: JSONValue],
        workspaceUri: String = ""
    ) -> [WorkspaceFileSearchItem] {
        var out: [WorkspaceFileSearchItem] = []
        var seen = Set<String>()

        func resolveUri(for rawPath: String) -> String {
            if rawPath.hasPrefix("file://") || rawPath.hasPrefix("cloud://") || rawPath.hasPrefix("antigravity://") {
                return rawPath
            }
            if rawPath.hasPrefix("/") {
                return "file://\(rawPath)"
            }
            if !workspaceUri.isEmpty && !workspaceUri.hasPrefix("cloud://") {
                let base = workspaceUri
                    .replacingOccurrences(of: "file://", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                return "file:///\(base)/\(rawPath)"
            }
            return "antigravity://file/\(rawPath)"
        }

        func appendEntry(_ el: JSONValue, forceRecent: Bool) {
            if let rawStr = el.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines), !rawStr.isEmpty {
                guard seen.insert(rawStr.lowercased()).inserted else { return }
                let isDir = rawStr.hasSuffix("/")
                let trimmed = rawStr.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                let base = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
                let displayName = isDir ? "\(base)/" : base
                out.append(
                    WorkspaceFileSearchItem(
                        path: rawStr,
                        displayName: displayName.isEmpty ? rawStr : displayName,
                        uri: resolveUri(for: rawStr),
                        isDirectory: isDir,
                        isRecent: forceRecent
                    )
                )
                return
            }
            guard let obj = el.objectValue else { return }
            let relMap = obj["workspaceUrisToRelativePaths"]?.objectValue ?? obj["workspace_uris_to_relative_paths"]?.objectValue
            let mappedRelPath: String? = {
                guard let relMap else { return nil }
                if !workspaceUri.isEmpty, let matched = nonEmptyString(relMap[workspaceUri]?.stringValue) {
                    return matched
                }
                return relMap.values.compactMap { nonEmptyString($0.stringValue) }.first
            }()
            let absUri = nonEmptyString(obj["absoluteUri"]?.stringValue) ?? nonEmptyString(obj["absolute_uri"]?.stringValue)
            let absPath = nonEmptyString(obj["absolutePathMigrateMeToUri"]?.stringValue) ?? nonEmptyString(obj["absolute_path_migrate_me_to_uri"]?.stringValue)
            guard let rawPath = mappedRelPath
                ?? nonEmptyString(obj["path"]?.stringValue)
                ?? nonEmptyString(obj["relativePath"]?.stringValue)
                ?? nonEmptyString(obj["filePath"]?.stringValue)
                ?? nonEmptyString(obj["uri"]?.stringValue)
                ?? absPath
                ?? absUri.map({ $0.hasPrefix("file://") ? String($0.dropFirst(7)) : $0 }) else { return }
            guard seen.insert(rawPath.lowercased()).inserted else { return }
            let numFiles = obj["numFiles"]?.intValue ?? obj["num_files"]?.intValue ?? 0
            let isDir = obj["isDirectory"]?.boolValue ?? obj["isDir"]?.boolValue ?? (numFiles > 0 || rawPath.hasSuffix("/"))
            let isRecent = forceRecent || (obj["isRecent"]?.boolValue == true) || (obj["recentlyOpened"]?.boolValue == true)
            let trimmed = rawPath.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            let fallbackBase = trimmed.split(separator: "/").last.map(String.init) ?? trimmed
            let fallbackName = isDir ? "\(fallbackBase)/" : fallbackBase
            let displayName = nonEmptyString(obj["displayName"]?.stringValue)
                ?? nonEmptyString(obj["name"]?.stringValue)
                ?? (fallbackName.isEmpty ? rawPath : fallbackName)
            let uri = absUri
                ?? nonEmptyString(obj["uri"]?.stringValue)
                ?? resolveUri(for: rawPath)
            out.append(
                WorkspaceFileSearchItem(
                    path: rawPath,
                    displayName: displayName,
                    uri: uri,
                    isDirectory: isDir,
                    isRecent: isRecent
                )
            )
        }

        if let recentArr = resp["recentFiles"]?.arrayValue
            ?? resp["recentlyOpened"]?.arrayValue
            ?? resp["recent"]?.arrayValue {
            for el in recentArr {
                appendEntry(el, forceRecent: true)
            }
        }
        if let filesArr = resp["results"]?.arrayValue
            ?? resp["files"]?.arrayValue
            ?? resp["items"]?.arrayValue
            ?? resp["matches"]?.arrayValue {
            for el in filesArr {
                appendEntry(el, forceRecent: false)
            }
        }
        return out
    }

    // MARK: - Live Slash Commands (`GetSlashCommands`, `GetAllSkills`, `GetAllWorkflows`, `ListMcpPrompts`)

    private static let knownSlashCommandsByLowercase: [String: SlashCommandItem] = {
        Dictionary(uniqueKeysWithValues: SlashCommandItem.allCommands.map { ($0.command.lowercased(), $0) })
    }()

    /// Structured outcome for live Desktop slash-command & skill discovery.
    /// `hasPartialPrimaryFailure` is `true` when at least one result arrived while either
    /// `GetSlashCommands` or `GetAllSkills` failed, so callers can display what arrived immediately
    /// without permanently caching an incomplete catalog.
    public struct SlashCommandDiscoveryResult: Sendable {
        public let commands: [SlashCommandItem]?
        public let hasPartialPrimaryFailure: Bool

        public init(commands: [SlashCommandItem]?, hasPartialPrimaryFailure: Bool = false) {
            self.commands = commands
            self.hasPartialPrimaryFailure = hasPartialPrimaryFailure
        }
    }

    public static func skillSummariesToSlashCommands(_ skills: [SkillSummary]) -> [SlashCommandItem] {
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for skill in skills where skill.isEnabled && !skill.disableSlashCommand {
            let trimmed = skill.name.trimmingCharacters(in: .whitespacesAndNewlines)
            let cleanName = trimmed.hasPrefix("/")
                ? String(trimmed.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines)
                : trimmed
            guard !cleanName.isEmpty else { continue }
            let cmd = "/\(cleanName)"
            let lowerCmd = cmd.lowercased()
            guard seen.insert(lowerCmd).inserted else { continue }
            let known = knownSlashCommandsByLowercase[lowerCmd]
            let scope = skill.scope.trimmingCharacters(in: .whitespacesAndNewlines)
            let effectiveScope = scope.isEmpty ? "Workspace" : scope
            let cleanPath = nonEmptyString(skill.path)
            let isBuiltIn = effectiveScope.caseInsensitiveCompare("Built-in") == .orderedSame
                || (cleanPath?.localizedCaseInsensitiveContains("/builtin/") == true)
                || (known?.isBuiltInSkill == true)
            let summary = nonEmptyString(skill.description) ?? known?.summary ?? "\(effectiveScope) skill"
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: known?.title ?? cleanName,
                    summary: summary,
                    icon: known?.icon ?? .commandCustomSkill,
                    category: .customSkill,
                    availableInRemoteAgent: known?.availableInRemoteAgent ?? true,
                    requiresPaidPlan: known?.requiresPaidPlan ?? false,
                    aliases: known?.aliases ?? [],
                    executionKind: .promptPrefix,
                    availableInNewConversation: known?.availableInNewConversation ?? true,
                    scopeLabel: effectiveScope,
                    isBuiltInSkill: isBuiltIn,
                    slashCommandType: "SLASH_COMMAND_TYPE_SKILL",
                    definitionPath: cleanPath,
                    modelFacingText: nil,
                    wireName: cleanName
                )
            )
        }
        return out
    }

    /// Fetches live Desktop slash commands by merging upstream `GetSlashCommands`,
    /// `GetAllSkills`, `GetAllWorkflows`, and `ListMcpPrompts` (with `GetAllPlugins` skill fallback
    /// if `GetAllSkills` fails).
    /// Returns `nil` when all RPCs fail, or when the merged catalog is empty while either
    /// primary discovery RPC (`GetSlashCommands` or `GetAllSkills`) failed so callers never
    /// poison their cache with an empty array and can retry cleanly.
    public func fetchSlashCommands(
        workspaceUris: [String] = [],
        cascadeId: String? = nil,
        instanceUuidOverride: String? = nil,
        userInitiated: Bool = false
    ) async throws -> [SlashCommandItem]? {
        try await fetchSlashCommandsDetailed(
            workspaceUris: workspaceUris,
            cascadeId: cascadeId,
            instanceUuidOverride: instanceUuidOverride,
            userInitiated: userInitiated,
            onPartialCommands: nil
        ).commands
    }

    /// Progressive & diagnostic variant of `fetchSlashCommands` that streams merged results via
    /// `onPartialCommands` as each parallel discovery RPC resolves and reports partial primary failures.
    public func fetchSlashCommandsDetailed(
        workspaceUris: [String] = [],
        cascadeId: String? = nil,
        instanceUuidOverride: String? = nil,
        userInitiated: Bool = false,
        modelId: String? = nil,
        isModelAlias: Bool = false,
        onPartialCommands: (@Sendable ([SlashCommandItem]) -> Void)? = nil
    ) async throws -> SlashCommandDiscoveryResult {
        let startedAt = Date()
        let cleanedWorkspaceUris = Array(
            Set(
                workspaceUris
                    .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
                    .filter { !$0.isEmpty && !AntigravityCloudDetector.isCloudWorkspaceURI($0) }
            )
        ).sorted()
        let cleanCascadeId: String? = {
            guard let raw = cascadeId?.trimmingCharacters(in: .whitespacesAndNewlines),
                  !raw.isEmpty,
                  !raw.hasPrefix("cas-"),
                  !raw.hasPrefix("cascade-new-") else {
                return nil
            }
            return raw
        }()

        var plannerConfig: [String: JSONValue] = [
            "conversational": .object([
                "plannerMode": .string("CONVERSATIONAL_PLANNER_MODE_DEFAULT"),
                "agenticMode": .bool(true)
            ])
        ]
        if let modelId = modelId?.trimmingCharacters(in: .whitespacesAndNewlines), !modelId.isEmpty {
            // Without a model the computer answers with "plan model not specified".
            plannerConfig["requestedModel"] = Self.requestedModelJSON(modelId: modelId, isModelAlias: isModelAlias)
        }
        var slashReqBody: [String: JSONValue] = [
            "cascadeConfig": .object(["plannerConfig": .object(plannerConfig)])
        ]
        if let cleanCascadeId {
            slashReqBody["cascadeId"] = .string(cleanCascadeId)
        }
        if !cleanedWorkspaceUris.isEmpty {
            slashReqBody["workspaceUris"] = .array(cleanedWorkspaceUris.map { .string($0) })
        }
        let workspaceOnlyReqBody: [String: JSONValue] = cleanedWorkspaceUris.isEmpty
            ? [:]
            : ["workspaceUris": .array(cleanedWorkspaceUris.map { .string($0) })]

        final class PartialAccumulator: @unchecked Sendable {
            private let lock = NSLock()
            var slash: [SlashCommandItem]? = nil
            var skills: [SlashCommandItem]? = nil
            var workflows: [SlashCommandItem]? = nil
            var mcp: [SlashCommandItem]? = nil
            var pluginSkills: [SlashCommandItem]? = nil
            var slashDiag = "pending"
            var skillsDiag = "pending"
            var workflowsDiag = "pending"
            var mcpDiag = "pending"
            var pluginDiag = "skip"
            private var lastSig = ""

            func update(
                onPartial: (@Sendable ([SlashCommandItem]) -> Void)?,
                _ mutate: (PartialAccumulator) -> Void
            ) {
                let snapshot: [SlashCommandItem]? = lock.withLock {
                    mutate(self)
                    guard onPartial != nil else { return nil }
                    let merged = AntigravityRPCClient.mergeLiveSlashCommands(
                        slashCommands: slash ?? [],
                        skills: (skills ?? []) + (pluginSkills ?? []),
                        workflows: workflows ?? [],
                        mcpPrompts: mcp ?? []
                    )
                    guard !merged.isEmpty else { return nil }
                    let sig = "\(merged.count):\(merged.first?.command ?? ""):\(merged.last?.command ?? "")"
                    guard sig != lastSig else { return nil }
                    lastSig = sig
                    return merged
                }
                if let snapshot {
                    onPartial?(snapshot)
                }
            }

            func summary() -> (
                slash: [SlashCommandItem]?,
                skills: [SlashCommandItem]?,
                workflows: [SlashCommandItem]?,
                mcp: [SlashCommandItem]?,
                pluginSkills: [SlashCommandItem]?,
                diag: String
            ) {
                lock.withLock {
                    (
                        slash,
                        skills,
                        workflows,
                        mcp,
                        pluginSkills,
                        "slash=\(slashDiag) skills=\(skillsDiag) workflows=\(workflowsDiag) mcp=\(mcpDiag) plugins=\(pluginDiag)"
                    )
                }
            }
        }

        let acc = PartialAccumulator()

        // The light list has everything `/` shows. `GetAllSkills` also sends the full text of every skill, over ten
        // times as much, so it is only asked for when the computer has no usable light list.
        async let skillsResult: LightSlashList = {
            let light = try await loadLightSlashList(
                body: slashReqBody,
                instanceUuidOverride: instanceUuidOverride,
                userInitiated: userInitiated
            )
            acc.update(onPartial: onPartialCommands) {
                $0.slash = light.commands
                $0.slashDiag = light.diagnostic
                if light.commands != nil && !light.needsFullList {
                    $0.skills = []
                    $0.skillsDiag = "light"
                }
            }
            guard light.needsFullList else { return light }
            do {
                let resp = try await callUnaryJSON(
                    method: "GetAllSkills",
                    body: workspaceOnlyReqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 25.0,
                    bypassMetadataShedding: userInitiated
                )
                let parsed = Self.parseGetAllSkillsResponse(resp).slashCommands
                acc.update(onPartial: onPartialCommands) {
                    $0.skills = parsed
                    $0.skillsDiag = "ok(\(parsed.count))"
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                acc.update(onPartial: nil) { $0.skillsDiag = Self.slashDiagnosticTag(auth) }
            } catch {
                acc.update(onPartial: nil) { $0.skillsDiag = Self.slashDiagnosticTag(error) }
            }
            return light
        }()

        async let workflowsResult: [SlashCommandItem]? = {
            do {
                let resp = try await callUnaryJSON(
                    method: "GetAllWorkflows",
                    body: workspaceOnlyReqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 8.0,
                    bypassMetadataShedding: userInitiated
                )
                let parsed = Self.parseGetAllWorkflowsResponse(resp)
                acc.update(onPartial: onPartialCommands) {
                    $0.workflows = parsed
                    $0.workflowsDiag = "ok(\(parsed.count))"
                }
                return parsed
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                acc.update(onPartial: nil) { $0.workflowsDiag = Self.slashDiagnosticTag(auth) }
                return nil
            } catch {
                acc.update(onPartial: nil) { $0.workflowsDiag = Self.slashDiagnosticTag(error) }
                return nil
            }
        }()

        async let mcpResult: [SlashCommandItem]? = {
            do {
                let resp = try await callUnaryJSON(
                    method: "ListMcpPrompts",
                    body: [:],
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 8.0,
                    bypassMetadataShedding: userInitiated
                )
                let parsed = Self.parseListMcpPromptsResponse(resp)
                acc.update(onPartial: onPartialCommands) {
                    $0.mcp = parsed
                    $0.mcpDiag = "ok(\(parsed.count))"
                }
                return parsed
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                acc.update(onPartial: nil) { $0.mcpDiag = Self.slashDiagnosticTag(auth) }
                return nil
            } catch {
                acc.update(onPartial: nil) { $0.mcpDiag = Self.slashDiagnosticTag(error) }
                return nil
            }
        }()

        let (light, workflows, mcp) = try await (skillsResult, workflowsResult, mcpResult)
        let (slash, skills) = (acc.summary().slash, acc.summary().skills)

        var pluginFallbackSkills: [SlashCommandItem]? = nil
        let hasSkillFromPrimary = ((slash ?? []) + (skills ?? [])).contains(where: \.isSkillSection)
        let allowPluginFallback = userInitiated || !isMetadataSheddingActive()
        if light.needsFullList && skills == nil && !hasSkillFromPrimary && allowPluginFallback {
            do {
                let pluginsResp = try await callUnaryJSON(
                    method: "GetAllPlugins",
                    body: workspaceOnlyReqBody,
                    instanceUuidOverride: instanceUuidOverride,
                    allowCrossHostFailover: false,
                    timeoutInterval: 10.0,
                    bypassMetadataShedding: userInitiated
                )
                let pluginCatalog = Self.parseGetAllPluginsResponse(pluginsResp)
                let parsed = Self.skillSummariesToSlashCommands(pluginCatalog.skills)
                pluginFallbackSkills = parsed
                acc.update(onPartial: nil) {
                    $0.pluginSkills = parsed
                    $0.pluginDiag = "ok(\(parsed.count))"
                }
            } catch is CancellationError {
                throw CancellationError()
            } catch let auth as AntigravityRPCError {
                if case .unauthorized = auth { throw auth }
                acc.update(onPartial: nil) { $0.pluginDiag = Self.slashDiagnosticTag(auth) }
            } catch {
                acc.update(onPartial: nil) { $0.pluginDiag = Self.slashDiagnosticTag(error) }
            }
        }

        let elapsedMs = Int(max(0, Date().timeIntervalSince(startedAt) * 1000.0))
        let targetTag = String((instanceUuidOverride ?? resolvedInstanceUuid ?? targetInstanceIdentifier).prefix(8))
        let diag = acc.summary().diag
        if slash == nil && skills == nil && workflows == nil && mcp == nil && pluginFallbackSkills == nil {
            Self.logStepSyncDiagnostic(
                "SlashDiscovery target=\(targetTag) interactive=\(userInitiated) \(diag) merged=0 t=\(elapsedMs)ms"
            )
            return SlashCommandDiscoveryResult(commands: nil, hasPartialPrimaryFailure: true)
        }
        let merged = Self.mergeLiveSlashCommands(
            slashCommands: slash ?? [],
            skills: (skills ?? []) + (pluginFallbackSkills ?? []),
            workflows: workflows ?? [],
            mcpPrompts: mcp ?? []
        )
        let hasPartialPrimaryFailure = (slash == nil || skills == nil)
        Self.logStepSyncDiagnostic(
            "SlashDiscovery target=\(targetTag) interactive=\(userInitiated) \(diag) merged=\(merged.count) partial=\(hasPartialPrimaryFailure) t=\(elapsedMs)ms"
        )
        if merged.isEmpty && hasPartialPrimaryFailure {
            return SlashCommandDiscoveryResult(commands: nil, hasPartialPrimaryFailure: true)
        }
        return SlashCommandDiscoveryResult(
            commands: merged,
            hasPartialPrimaryFailure: hasPartialPrimaryFailure
        )
    }

    /// The answer to `GetSlashCommands`. `needsFullList`: the computer has no usable light list, so the big one is worth it.
    private struct LightSlashList: Sendable {
        let commands: [SlashCommandItem]?
        let needsFullList: Bool
        let diagnostic: String
    }

    private func loadLightSlashList(
        body: [String: JSONValue],
        instanceUuidOverride: String?,
        userInitiated: Bool
    ) async throws -> LightSlashList {
        do {
            let answer = try await callUnaryJSON(
                method: "GetSlashCommands",
                body: body,
                instanceUuidOverride: instanceUuidOverride,
                allowCrossHostFailover: false,
                timeoutInterval: 10.0,
                bypassMetadataShedding: userInitiated
            )
            let commands = Self.parseGetSlashCommandsResponse(answer)
            return LightSlashList(
                commands: commands,
                needsFullList: !commands.contains(where: \.isSkillSection),
                diagnostic: "ok(\(commands.count))"
            )
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            if case AntigravityRPCError.unauthorized = error { throw error }
            return LightSlashList(
                commands: nil,
                needsFullList: Self.isTurnedDownByHost(error),
                diagnostic: Self.slashDiagnosticTag(error)
            )
        }
    }

    /// The relay can report a connection that broke on the way to the computer as error 500 with one of these texts.
    private static let lostConnectionTexts = [
        "deadline exceeded", "deadline_exceeded", "connection reset", "broken pipe", "eof", "connection refused",
        "connection closed", "context canceled"
    ]

    /// True when the computer got the request and refused it. A lost or slow connection says nothing about that.
    private static func isTurnedDownByHost(_ error: Error) -> Bool {
        if case AntigravityRPCError.decodingError = error { return true }
        guard case let AntigravityRPCError.httpError(code, body) = error else { return false }
        let isConnectionProblem = OperationDeadlineBudget.isTunnelUnavailableError(error)
            || OperationDeadlineBudget.isCircuitOpenError(error)
            || OperationDeadlineBudget.isTimeoutLikeError(error)
            || lostConnectionTexts.contains { body.localizedCaseInsensitiveContains($0) }
        guard !isConnectionProblem else { return false }
        return ProtocolCompatibilityEngine.isMethodUnimplementedError(error) || code == 400 || code == 500
    }

    private static func slashDiagnosticTag(_ error: Error) -> String {
        guard let rpcError = error as? AntigravityRPCError else { return String(describing: type(of: error)) }
        switch rpcError {
        case .httpError(let code, _): return "http\(code)"
        case .decodingError: return "decode"
        case .unauthorized: return "unauth"
        default: return "rpcErr"
        }
    }

    public static func parseGetSlashCommandsResponse(_ res: [String: JSONValue]) -> [SlashCommandItem] {
        guard let rawCommands = res["commands"]?.arrayValue else { return [] }
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for entry in rawCommands {
            guard let obj = entry.objectValue else { continue }
            let info = obj["info"]?.objectValue ?? obj
            guard let rawName = nonEmptyString(info["name"]?.stringValue) ?? nonEmptyString(obj["name"]?.stringValue) else {
                continue
            }
            let cleanName = rawName.hasPrefix("/") ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) : rawName
            guard !cleanName.isEmpty else { continue }
            let cmd = "/\(cleanName)"
            guard seen.insert(cmd.lowercased()).inserted else { continue }

            let known = knownSlashCommandsByLowercase[cmd.lowercased()]
            let rawTypeStr = nonEmptyString(info["type"]?.stringValue)
            let typeUpper = (rawTypeStr ?? "").uppercased()
            let typeInt = info["type"]?.intValue
            let isSkill = typeUpper.contains("SKILL") || typeInt == 2
            let resolvedSlashCommandType: String? = {
                if let rawTypeStr { return rawTypeStr }
                if typeInt == 2 { return "SLASH_COMMAND_TYPE_SKILL" }
                if typeInt == 1 { return "SLASH_COMMAND_TYPE_SYSTEM" }
                return isSkill ? "SLASH_COMMAND_TYPE_SKILL" : "SLASH_COMMAND_TYPE_SYSTEM"
            }()
            let defPath = nonEmptyString(info["definitionPath"]?.stringValue)
                ?? nonEmptyString(info["definition_path"]?.stringValue)
            let modelFacingText = nonEmptyString(info["modelFacingText"]?.stringValue)
                ?? nonEmptyString(info["model_facing_text"]?.stringValue)
            let isBuiltInPath = defPath?.localizedCaseInsensitiveContains("/builtin/") == true
            let pluginObj = info["plugin"]?.objectValue
            let pluginName = nonEmptyString(pluginObj?["name"]?.stringValue)
                ?? nonEmptyString(pluginObj?["displayName"]?.stringValue)
                ?? nonEmptyString(pluginObj?["display_name"]?.stringValue)
            let displayTitle = nonEmptyString(info["displayName"]?.stringValue)
                ?? nonEmptyString(info["display_name"]?.stringValue)
                ?? nonEmptyString(obj["title"]?.stringValue)
                ?? known?.title
                ?? cleanName
            let summary = nonEmptyString(obj["description"]?.stringValue)
                ?? known?.summary
                ?? (isSkill ? "Skill" : "Slash command")
            let scopeLabel: String? = {
                if let pluginName { return pluginName }
                if isBuiltInPath { return "Built-in" }
                if isSkill { return known?.scopeLabel ?? "Skill" }
                return known?.scopeLabel
            }()
            let icon: SemanticIcon = known?.icon ?? (isSkill ? .commandCustomSkill : .commandWorkflow)
            let category: SlashCommandCategory = {
                if isSkill { return .customSkill }
                if let known { return known.category }
                return .appAndCLI
            }()
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: displayTitle,
                    summary: summary,
                    icon: icon,
                    category: category,
                    availableInRemoteAgent: known?.availableInRemoteAgent ?? true,
                    requiresPaidPlan: known?.requiresPaidPlan ?? false,
                    aliases: known?.aliases ?? [],
                    executionKind: known?.executionKind ?? .promptPrefix,
                    availableInNewConversation: known?.availableInNewConversation ?? true,
                    scopeLabel: scopeLabel,
                    isBuiltInSkill: isSkill && (isBuiltInPath || known?.isBuiltInSkill == true),
                    slashCommandType: resolvedSlashCommandType,
                    definitionPath: defPath,
                    modelFacingText: modelFacingText,
                    wireName: cleanName
                )
            )
        }
        return out
    }

    public static func parseGetAllWorkflowsResponse(_ res: [String: JSONValue]) -> [SlashCommandItem] {
        guard let rawWorkflows = res["workflows"]?.arrayValue else { return [] }
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for entry in rawWorkflows {
            guard let obj = entry.objectValue else { continue }
            let disabled = obj["disableSlashCommand"]?.boolValue ?? obj["disable_slash_command"]?.boolValue ?? false
            if disabled { continue }
            guard let rawName = nonEmptyString(obj["name"]?.stringValue) else { continue }
            let cleanName = rawName.hasPrefix("/") ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) : rawName
            guard !cleanName.isEmpty else { continue }
            let cmd = "/\(cleanName)"
            guard seen.insert(cmd.lowercased()).inserted else { continue }

            let known = knownSlashCommandsByLowercase[cmd.lowercased()]
            let isBuiltin = obj["isBuiltin"]?.boolValue ?? obj["is_builtin"]?.boolValue ?? false
            let pluginName = nonEmptyString(obj["pluginName"]?.stringValue) ?? nonEmptyString(obj["plugin_name"]?.stringValue)
            let defPath = nonEmptyString(obj["path"]?.stringValue)
                ?? nonEmptyString(obj["definitionPath"]?.stringValue)
                ?? nonEmptyString(obj["definition_path"]?.stringValue)
            let displayTitle = nonEmptyString(obj["displayName"]?.stringValue)
                ?? nonEmptyString(obj["display_name"]?.stringValue)
                ?? known?.title
                ?? cleanName
            let summary = nonEmptyString(obj["description"]?.stringValue)
                ?? known?.summary
                ?? "Workflow"
            let scopeLabel = pluginName ?? (isBuiltin ? "Built-in" : "Workflow")
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: displayTitle,
                    summary: summary,
                    icon: known?.icon ?? .commandWorkflow,
                    category: known?.category ?? .appAndCLI,
                    availableInRemoteAgent: known?.availableInRemoteAgent ?? true,
                    requiresPaidPlan: known?.requiresPaidPlan ?? false,
                    aliases: known?.aliases ?? [],
                    executionKind: .promptPrefix,
                    availableInNewConversation: known?.availableInNewConversation ?? true,
                    scopeLabel: scopeLabel,
                    isBuiltInSkill: false,
                    slashCommandType: nil,
                    definitionPath: defPath,
                    modelFacingText: nil,
                    wireName: cleanName
                )
            )
        }
        return out
    }

    public static func parseListMcpPromptsResponse(_ res: [String: JSONValue]) -> [SlashCommandItem] {
        guard let rawPrompts = res["prompts"]?.arrayValue else { return [] }
        var out: [SlashCommandItem] = []
        var seen = Set<String>()
        for entry in rawPrompts {
            guard let obj = entry.objectValue,
                  let rawName = nonEmptyString(obj["name"]?.stringValue) else { continue }
            let cleanName = rawName.hasPrefix("/") ? String(rawName.dropFirst()).trimmingCharacters(in: .whitespacesAndNewlines) : rawName
            guard !cleanName.isEmpty else { continue }
            let serverName = nonEmptyString(obj["serverName"]?.stringValue)
                ?? nonEmptyString(obj["server_name"]?.stringValue)
                ?? ""
            let primaryCmd = "/\(cleanName)"
            let cmd: String
            let wireName: String
            if seen.insert(primaryCmd.lowercased()).inserted {
                cmd = primaryCmd
                wireName = cleanName
            } else if !serverName.isEmpty && seen.insert("/\(serverName):\(cleanName)".lowercased()).inserted {
                cmd = "/\(serverName):\(cleanName)"
                wireName = "\(serverName):\(cleanName)"
            } else {
                continue
            }
            let displayTitle = nonEmptyString(obj["title"]?.stringValue) ?? cleanName
            let summary = nonEmptyString(obj["description"]?.stringValue)
                ?? (serverName.isEmpty ? "MCP prompt" : "MCP prompt from \(serverName)")
            out.append(
                SlashCommandItem(
                    command: cmd,
                    title: displayTitle,
                    summary: summary,
                    icon: .commandPlugin,
                    category: .appAndCLI,
                    availableInRemoteAgent: true,
                    executionKind: .promptPrefix,
                    availableInNewConversation: true,
                    scopeLabel: serverName.isEmpty ? "MCP" : serverName,
                    isBuiltInSkill: false,
                    slashCommandType: nil,
                    definitionPath: nil,
                    modelFacingText: nil,
                    wireName: wireName
                )
            )
        }
        return out
    }

    public static func mergeLiveSlashCommands(
        slashCommands: [SlashCommandItem],
        skills: [SlashCommandItem] = [],
        workflows: [SlashCommandItem],
        mcpPrompts: [SlashCommandItem]
    ) -> [SlashCommandItem] {
        var merged: [SlashCommandItem] = []
        var indexByLowerCmd: [String: Int] = [:]
        for item in slashCommands + skills + workflows + mcpPrompts {
            let key = item.command.lowercased()
            if let existingIdx = indexByLowerCmd[key] {
                var existing = merged[existingIdx]
                var didUpdate = false
                if (existing.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                   let incomingPath = item.definitionPath?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !incomingPath.isEmpty {
                    existing.definitionPath = incomingPath
                    didUpdate = true
                }
                if (existing.modelFacingText?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                   let incomingMft = item.modelFacingText?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !incomingMft.isEmpty {
                    existing.modelFacingText = incomingMft
                    didUpdate = true
                }
                if (existing.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                   let incomingType = item.slashCommandType?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !incomingType.isEmpty {
                    existing.slashCommandType = incomingType
                    didUpdate = true
                }
                if (existing.wireName?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true),
                   let incomingWire = item.wireName?.trimmingCharacters(in: .whitespacesAndNewlines),
                   !incomingWire.isEmpty {
                    existing.wireName = incomingWire
                    didUpdate = true
                }
                if didUpdate {
                    merged[existingIdx] = existing
                }
            } else {
                indexByLowerCmd[key] = merged.count
                merged.append(item)
            }
        }
        return merged
    }

}
