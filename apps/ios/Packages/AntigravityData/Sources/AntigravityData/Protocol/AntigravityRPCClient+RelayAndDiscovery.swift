import Foundation

/// Cloud Relay instance discovery, handshake/probe, federated summaries, model catalog, and Cloud projects.
extension AntigravityRPCClient {
    // MARK: - Cloud Relay `ApiService/ListInstances` & Instance Resolution

    /// Queries `POST /$rpc/devtools_jetski_boq_api_proto.ApiService/ListInstances` for a given `X-Goog-AuthUser`.
    public func listRelayInstances(
        authUserOverride: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> [RelayInstanceInfo] {
        let activeAuthUser = authUserOverride ?? authUser
        let timeout = max(0.05, timeoutInterval ?? 8.5)
        let key = ReadRequestKey(
            accountContextHash: ReadRequestKey.hashAccountContext(
                accountId: relayOriginURL.absoluteString, authUser: activeAuthUser,
                credentialFingerprintSeed: sessionCookie
            ),
            channel: "relay", targetHostId: "relay-control",
            method: ReadRequestPolicy.relayListInstancesMethod,
            connectionGeneration: Int64(unaryPoolResetCount)
        )
        do {
            let result = try await relayDiscoveryReads.executeWithOutcome(
                key: key,
                options: ReadExecutionOptions(
                    priority: .p2EssentialSync, waiterDeadlineMs: Int64(timeout * 1000), graceMs: 0
                )
            ) { _ in
                try await self.listRelayInstancesUncoalesced(
                    activeAuthUser: activeAuthUser, timeoutInterval: max(8.5, timeout)
                )
            }
            if result.hitKind == .inFlightCoalesced { coalescedReadHitCount += 1 }
            return result.value
        } catch is ReadWaiterTimeoutError {
            throw AntigravityRPCError.httpError(statusCode: 504, body: "ListInstances client timeout after \(Int(timeout * 1000))ms")
        } catch let error as URLError where error.code != .cancelled {
            let code = error.code == .timedOut ? 504 : -1
            throw AntigravityRPCError.httpError(statusCode: code, body: "ListInstances transport failure (\(error.errorCode))")
        }
    }

    private func listRelayInstancesUncoalesced(
        activeAuthUser: String,
        timeoutInterval: TimeInterval?
    ) async throws -> [RelayInstanceInfo] {
        let isPreWarmLeader = await acquirePostResetPreWarmLeader()
        defer { releasePostResetPreWarmLeader(isPreWarmLeader) }
        let urlString = "\(SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString))\(SAPISIDHashGenerator.apiServicePrefix)/ListInstances"
        guard let url = URL(string: urlString) else {
            throw AntigravityRPCError.invalidEndpoint
        }
        let listStart = Date()
        let primaryTimeout = timeoutInterval ?? 8.5
        func performRequest(apiKey: String?, attemptTimeout: TimeInterval = primaryTimeout) async throws -> (Data, HTTPURLResponse) {
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.cachePolicy = .reloadIgnoringLocalCacheData
            request.timeoutInterval = attemptTimeout
            #if os(iOS) || os(macOS)
            request.assumesHTTP3Capable = false
            #endif
            SAPISIDHashGenerator.applyApiServiceHeaders(
                to: &request,
                cookieHeader: sessionCookie ?? "",
                origin: relayOriginURL.absoluteString,
                authUser: activeAuthUser,
                apiKey: apiKey
            )
            request.httpBody = CloudRelayJSPBCodec.encodeListInstancesRequest()

            let (data, response) = try await Self.fetchDataWithWallClockTimeout(
                session: urlSession,
                request: request,
                timeoutSeconds: attemptTimeout + 0.5
            )
            guard let http = response as? HTTPURLResponse else {
                throw AntigravityRPCError.invalidEndpoint
            }
            self.recordPhoneToGoogleHttpResponse()
            await self.recordResponseSetCookies(from: http, originURL: self.relayOriginURL)
            return (data, http)
        }

        var activeApiKey = await resolveRelayApiKey()
        var triedKeys = Set<String>([activeApiKey ?? ""])
        let effectivePrimaryTimeout = remainingHandshakeBudget(min: 1.5, max: primaryTimeout)
        handshakeDiagBox.record("list(u=\(activeAuthUser)):req")
        var (data, http): (Data, HTTPURLResponse)
        do {
            (data, http) = try await performRequest(apiKey: activeApiKey, attemptTimeout: effectivePrimaryTimeout)
        } catch is CancellationError {
            throw CancellationError()
        } catch let urlErr as URLError where urlErr.code != .cancelled {
            // Timeouts and valid HTTP responses are not proof of a broken shared socket.
            guard urlErr.code != .timedOut, hasHandshakeBudgetAtLeast(2.5) else {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):err_noBudget(\(urlErr.code.rawValue))")
                self.recordCoreRelayTransportFailure()
                throw urlErr
            }
            let retryTimeout = remainingHandshakeBudget(min: 1.5, max: primaryTimeout)
            handshakeDiagBox.record("list(u=\(activeAuthUser)):err_retry(\(urlErr.code.rawValue))")
            if !isPhoneToGoogleHttpSocketRecentlyHealthy() {
                resetTransportConnectionPool(
                    reason: "list_instances_transport_retry",
                    includeStreaming: false,
                    triggeringError: urlErr
                )
            }
            if !hasCustomURLSessionOverride {
                try await Task.sleep(nanoseconds: 250_000_000)
            }
            do {
                (data, http) = try await performRequest(apiKey: activeApiKey, attemptTimeout: retryTimeout)
            } catch {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):err")
                if !(error is CancellationError) {
                    self.recordCoreRelayTransportFailure()
                }
                throw error
            }
        } catch {
            handshakeDiagBox.record("list(u=\(activeAuthUser)):err")
            if !(error is CancellationError) {
                self.recordCoreRelayTransportFailure()
            }
            throw error
        }
        handshakeDiagBox.record("list(u=\(activeAuthUser)):http\(http.statusCode)")

        // Retry transient server-side 429/500/502/503 blips on this idempotent read (up to 2 times,
        // bounded by handshake budget). Server-returned 504 intentionally fails fast.
        var transientRetry = 0
        while (http.statusCode == 429 || http.statusCode == 500 || http.statusCode == 502 || http.statusCode == 503),
              transientRetry < 2,
              hasHandshakeBudgetAtLeast(2.5) {
            transientRetry += 1
            handshakeDiagBox.record("list(u=\(activeAuthUser)):srv\(http.statusCode)_retry\(transientRetry)")
            let retryAfterSec: TimeInterval? = (http.statusCode == 429 || http.statusCode == 503)
                ? Self.extractRetryAfterDelaySeconds(from: http)
                : nil
            if let retryAfterSec {
                self.recordRateLimitOrOverloadHint(retryAfterSeconds: retryAfterSec)
            }
            if !hasCustomURLSessionOverride {
                let defaultSec: TimeInterval = transientRetry == 1 ? 0.35 : 0.80
                let sleepSec: TimeInterval = {
                    if let retryAfterSec {
                        return remainingHandshakeBudget(min: 0.25, max: retryAfterSec)
                    }
                    return defaultSec
                }()
                try await Task.sleep(nanoseconds: UInt64(sleepSec * 1_000_000_000))
            }
            let retryTimeout = remainingHandshakeBudget(min: 1.5, max: min(primaryTimeout, 5.5))
            (data, http) = try await performRequest(apiKey: activeApiKey, attemptTimeout: retryTimeout)
            handshakeDiagBox.record("list(u=\(activeAuthUser)):srvRetry\(transientRetry)_http\(http.statusCode)")
        }

        if http.statusCode == 400 || http.statusCode == 403 {
            let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
            let text = String(data: unwrapped, encoding: .utf8)
                ?? String(data: data, encoding: .utf8)
                ?? ""
            let isExplicitKeyError = SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: text)
            let originStr = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
            if isExplicitKeyError {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):keyErr")
                if let rejected = activeApiKey?.trimmingCharacters(in: .whitespacesAndNewlines), !rejected.isEmpty {
                    rejectedRelayApiKeys.insert(rejected)
                    if relayApiKey == rejected {
                        relayApiKey = nil
                    }
                    if !SAPISIDHashGenerator.isLoopbackOrigin(originStr) {
                        await KeychainStore.shared.clearRelayWebApiKey(forOrigin: originStr)
                    }
                }
            }
            let shouldRotate = (activeApiKey?.isEmpty != false) || isExplicitKeyError
            if shouldRotate {
                let hadPriorDiscovery = didRunOriginApiKeyDiscovery
                var candidates = await discoverRelayWebApiKeysFromOrigin(originStr: originStr, forceRefresh: false)
                let hasUntried = candidates.contains { !$0.isEmpty && !triedKeys.contains($0) && !rejectedRelayApiKeys.contains($0) }
                if hadPriorDiscovery && !hasUntried && isExplicitKeyError && !didForceRefreshInvalidApiKey {
                    didForceRefreshInvalidApiKey = true
                    candidates = await discoverRelayWebApiKeysFromOrigin(originStr: originStr, forceRefresh: true)
                }
                var rotationAttempts = 0
                for candidateKey in candidates {
                    if rotationAttempts >= 3 { break }
                    if rotationAttempts > 0 && Date().timeIntervalSince(listStart) >= 16.0 { break }
                    if activeHandshakeDeadline != nil && !hasHandshakeBudgetAtLeast(1.5) { break }
                    guard !candidateKey.isEmpty,
                          !rejectedRelayApiKeys.contains(candidateKey),
                          triedKeys.insert(candidateKey).inserted else { continue }
                    rotationAttempts += 1
                    handshakeDiagBox.record("list(u=\(activeAuthUser)):rot\(rotationAttempts)")
                    let rotTimeout = remainingHandshakeBudget(min: 1.5, max: min(primaryTimeout, 4.5))
                    let retry = try await performRequest(apiKey: candidateKey, attemptTimeout: rotTimeout)
                    data = retry.0
                    http = retry.1
                    activeApiKey = candidateKey
                    handshakeDiagBox.record("list(u=\(activeAuthUser)):rot\(rotationAttempts)_http\(http.statusCode)")
                    if (200..<300).contains(http.statusCode) {
                        relayApiKey = candidateKey
                        handshakeDiagBox.setKeySource("rotated(len=\(candidateKey.count))")
                        if !SAPISIDHashGenerator.isLoopbackOrigin(originStr) {
                            await KeychainStore.shared.saveRelayWebApiKey(candidateKey, forOrigin: originStr)
                        }
                        break
                    }
                    if http.statusCode == 400 || http.statusCode == 403 {
                        let retryUnwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
                        let retryText = String(data: retryUnwrapped, encoding: .utf8)
                            ?? String(data: data, encoding: .utf8)
                            ?? ""
                        if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: retryText) {
                            rejectedRelayApiKeys.insert(candidateKey)
                            if relayApiKey == candidateKey {
                                relayApiKey = nil
                            }
                        }
                    }
                    if http.statusCode != 400 && http.statusCode != 403 {
                        break
                    }
                }
            }
        }

        let isKeyRecoveryNeeded: Bool = {
            guard http.statusCode == 400 || http.statusCode == 403 else { return false }
            if activeApiKey?.isEmpty != false { return true }
            let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
            let text = String(data: unwrapped, encoding: .utf8) ?? String(data: data, encoding: .utf8) ?? ""
            return SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: text)
        }()
        if http.statusCode == 401 || http.statusCode == 403 || isKeyRecoveryNeeded {
            if suppressSilentRenewalForHandshake && !isKeyRecoveryNeeded {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):skipRenewFresh")
            } else if !hasHandshakeBudgetAtLeast(4.0) {
                handshakeDiagBox.record("list(u=\(activeAuthUser)):skipRenewBudget")
            } else if await self.attemptSilentSessionRenewal(
                reason: isKeyRecoveryNeeded ? "http-\(http.statusCode)-apiKey-ListInstances" : "http-\(http.statusCode)-ListInstances",
                allowDuringFreshHandshake: isKeyRecoveryNeeded
            ) {
                let renewedKey = self.relayApiKey ?? activeApiKey
                let renewRetryTimeout = remainingHandshakeBudget(min: 2.0, max: primaryTimeout)
                let retry = try await performRequest(apiKey: renewedKey, attemptTimeout: renewRetryTimeout)
                data = retry.0
                http = retry.1
                activeApiKey = renewedKey
                handshakeDiagBox.record("list(u=\(activeAuthUser)):renew_http\(http.statusCode)")
            }
        }

        if http.statusCode == 401 || http.statusCode == 403 {
            let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
            let text = String(data: unwrapped, encoding: .utf8)
                ?? String(data: data, encoding: .utf8)
                ?? "Google session expired or unauthorized"
            let keyLen = activeApiKey?.isEmpty == false ? "len:\(activeApiKey!.count)" : "none"
            let ck = SAPISIDHashGenerator.summarizeCookieNames(sessionCookie ?? "")
            throw AntigravityRPCError.unauthorized("HTTP \(http.statusCode) [ListInstances u=\(activeAuthUser) key=\(keyLen) ck=\(ck)]: \(text)")
        }
        guard (200..<300).contains(http.statusCode) else {
            if http.statusCode == 429 || http.statusCode == 503,
               let retryAfterSec = Self.extractRetryAfterDelaySeconds(from: http) {
                self.recordRateLimitOrOverloadHint(retryAfterSeconds: retryAfterSec)
            }
            if http.statusCode == 429 || http.statusCode == 502 || http.statusCode == 503 || http.statusCode == 504 {
                self.recordCoreRelayTransportFailure()
            }
            if http.statusCode == 408 || (500...599).contains(http.statusCode) {
                throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: "ListInstances server HTTP \(http.statusCode)")
            }
            let text = String(data: data, encoding: .utf8) ?? ""
            throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: text)
        }
        self.recordCoreRelayTransportSuccess(elapsedSeconds: max(0, Date().timeIntervalSince(listStart)))
        let decodedInstances = try CloudRelayJSPBCodec.decodeListInstancesResponse(
            data,
            responseHeaders: http.allHeaderFields
        )
        for inst in decodedInstances {
            mutateCapabilityProfile(for: inst.uuid) { profile in
                if !inst.version.isEmpty {
                    profile.updateReportedVersion(inst.version)
                }
                profile.recordPassiveSignal(.streamChunking, state: inst.supportsChunking ? .supported : .unsupported)
            }
        }
        return decodedInstances
    }

    /// Permanently deletes a registered desktop instance from Google Cloud Relay via
    /// `POST /$rpc/devtools_jetski_boq_api_proto.ApiService/DeleteInstance` (`["<instanceUuid>"]`).
    ///
    /// Treats HTTP 404 / gRPC `NOT_FOUND` (code 5) as idempotent success; propagates auth and server errors.
    public func deleteRelayInstance(
        instanceUuid: String,
        timeoutInterval: TimeInterval = 10.0
    ) async throws {
        let cleanUuid = instanceUuid.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !cleanUuid.isEmpty else {
            throw AntigravityRPCError.invalidEndpoint
        }
        let activeAuthUser = authUser
        let urlString = "\(SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString))\(SAPISIDHashGenerator.apiServicePrefix)/DeleteInstance"
        guard let url = URL(string: urlString) else {
            throw AntigravityRPCError.invalidEndpoint
        }
        let bodyData = try CloudRelayJSPBCodec.encodeDeleteInstanceRequest(instanceUuid: cleanUuid)
        let effectiveTimeout = max(1.5, timeoutInterval)

        func performRequest(apiKey: String?) async throws -> (Data, HTTPURLResponse) {
            var request = URLRequest(url: url)
            request.httpMethod = "POST"
            request.cachePolicy = .reloadIgnoringLocalCacheData
            request.timeoutInterval = effectiveTimeout
            #if os(iOS) || os(macOS)
            request.assumesHTTP3Capable = false
            #endif
            SAPISIDHashGenerator.applyApiServiceHeaders(
                to: &request,
                cookieHeader: sessionCookie ?? "",
                origin: relayOriginURL.absoluteString,
                authUser: activeAuthUser,
                apiKey: apiKey
            )
            request.httpBody = bodyData
            let (data, response) = try await Self.fetchDataWithWallClockTimeout(
                session: urlSession,
                request: request,
                timeoutSeconds: effectiveTimeout + 0.5
            )
            guard let http = response as? HTTPURLResponse else {
                throw AntigravityRPCError.invalidEndpoint
            }
            self.recordPhoneToGoogleHttpResponse()
            await self.recordResponseSetCookies(from: http, originURL: self.relayOriginURL)
            return (data, http)
        }

        var activeApiKey = await resolveRelayApiKey()
        var triedKeys = Set<String>([activeApiKey ?? ""])
        var (data, http) = try await performRequest(apiKey: activeApiKey)

        if http.statusCode == 400 || http.statusCode == 403 {
            let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
            let errText = String(data: unwrapped, encoding: .utf8) ?? String(data: data, encoding: .utf8) ?? ""
            let isExplicitKeyError = SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: http.statusCode, responseBody: errText)
            let originStr = SAPISIDHashGenerator.normalizeOrigin(relayOriginURL.absoluteString)
            if isExplicitKeyError, let key = activeApiKey, !key.isEmpty {
                rejectedRelayApiKeys.insert(key)
                if relayApiKey == key { relayApiKey = nil }
            }
            if activeApiKey == nil || activeApiKey?.isEmpty == true || isExplicitKeyError {
                let candidates = await discoverRelayWebApiKeysFromOrigin(originStr: originStr, forceRefresh: isExplicitKeyError)
                var attempts = 0
                for candidate in candidates where attempts < 2 {
                    guard !candidate.isEmpty,
                          !rejectedRelayApiKeys.contains(candidate),
                          triedKeys.insert(candidate).inserted else {
                        continue
                    }
                    attempts += 1
                    let retry = try await performRequest(apiKey: candidate)
                    data = retry.0
                    http = retry.1
                    activeApiKey = candidate
                    if (200..<300).contains(http.statusCode) {
                        relayApiKey = candidate
                        break
                    }
                }
            }
        }

        if http.statusCode == 401 || http.statusCode == 403 {
            if await attemptSilentSessionRenewal(reason: "http-\(http.statusCode)-DeleteInstance") {
                let renewedKey = relayApiKey ?? activeApiKey
                let retry = try await performRequest(apiKey: renewedKey)
                data = retry.0
                http = retry.1
                activeApiKey = renewedKey
            }
        }

        let unwrapped = CloudRelayJSPBCodec.unwrapGoogleRPCBody(data, responseHeaders: http.allHeaderFields)
        let responseText = String(data: unwrapped, encoding: .utf8) ?? String(data: data, encoding: .utf8) ?? ""
        if http.statusCode == 401 || http.statusCode == 403 {
            let keyLen = activeApiKey?.isEmpty == false ? "len:\(activeApiKey!.count)" : "none"
            let ck = SAPISIDHashGenerator.summarizeCookieNames(sessionCookie ?? "")
            throw AntigravityRPCError.unauthorized("HTTP \(http.statusCode) [DeleteInstance u=\(activeAuthUser) key=\(keyLen) ck=\(ck)]: \(responseText)")
        }
        if !(200..<300).contains(http.statusCode)
            && !CloudRelayJSPBCodec.isInstanceAlreadyDeletedError(statusCode: http.statusCode, bodyText: responseText) {
            if http.statusCode == 408 || (500...599).contains(http.statusCode) {
                throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: "DeleteInstance server HTTP \(http.statusCode)")
            }
            throw AntigravityRPCError.httpError(statusCode: http.statusCode, body: responseText)
        }

        cachedRelayInstances.removeAll { $0.uuid == cleanUuid }
        lastEndToEndVerifiedAtByUuid.removeValue(forKey: cleanUuid)
        deadInstanceUntilByUuid.removeValue(forKey: cleanUuid)
        timedOutInstanceUntilByUuid.removeValue(forKey: cleanUuid)
        consecutiveTransientProbeFailuresByUuid.removeValue(forKey: cleanUuid)
    }

    /// Returns the currently active reachable Cloud Relay instance, if resolved.
    public func currentActiveRelayInstance() -> RelayInstanceInfo? {
        if let resUuid = resolvedInstanceUuid,
           let matched = cachedRelayInstances.first(where: { $0.uuid == resUuid && $0.status.isReachable }) {
            return matched
        }
        if !Self.isWildcardRelayIdentifier(targetInstanceIdentifier),
           let matched = cachedRelayInstances.first(where: { $0.matches(identifier: targetInstanceIdentifier) && $0.status.isReachable }) {
            return matched
        }
        return nil
    }

    /// Looks up a cached Cloud Relay instance by UUID or hostname slug (including offline instances).
    public func relayInstance(matching identifier: String) -> RelayInstanceInfo? {
        let trimmed = identifier.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        return cachedRelayInstances.first(where: { $0.uuid == trimmed || $0.matches(identifier: trimmed) })
    }

    /// Rebinds this Cloud Relay client's preferred target device without discarding auth cookies or cached instances.
    public func setTargetRelayInstance(uuid: String, name: String) {
        let trimmedUuid = uuid.trimmingCharacters(in: .whitespacesAndNewlines)
        let trimmedName = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if !trimmedName.isEmpty && !Self.isWildcardRelayIdentifier(trimmedName) {
            self.targetHostName = trimmedName
        }
        if !trimmedUuid.isEmpty && !Self.isWildcardRelayIdentifier(trimmedUuid) {
            self.resolvedInstanceUuid = trimmedUuid
            self.targetInstanceIdentifier = trimmedUuid
            self.deadInstanceUntilByUuid.removeValue(forKey: trimmedUuid)
            self.deadInstanceStrikesByUuid.removeValue(forKey: trimmedUuid)
            self.lastDeadStrikeAtByUuid.removeValue(forKey: trimmedUuid)
            self.deadInstanceObservedUpdatedAtByUuid.removeValue(forKey: trimmedUuid)
            self.timedOutInstanceUntilByUuid.removeValue(forKey: trimmedUuid)
        } else if !trimmedName.isEmpty {
            self.targetInstanceIdentifier = trimmedName
        }
    }

    internal static func isWildcardRelayIdentifier(_ raw: String) -> Bool {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        return trimmed.isEmpty
            || trimmed == "r"
            || trimmed == "auto"
            || trimmed == "unpaired"
            || trimmed == "antigravity-cloud"
            || trimmed == "macbook-pro-local"
    }

    internal static func isTransportOrTimeoutFailure(_ error: Error) -> Bool {
        if error is URLError {
            return true
        }
        if case let AntigravityRPCError.httpError(code, _) = error {
            return code == 504 || code == -1
        }
        return !(error is AntigravityRPCError)
    }

    /// Returns the latest Cloud Relay instance list observed from `ApiService/ListInstances`.
    public func currentCachedRelayInstances() -> [RelayInstanceInfo] {
        cachedRelayInstances
    }

    /// Returns the latest cached `ListInstances` snapshot together with the active reachable instance.
    public func currentRelayInstancesSnapshot() -> (instances: [RelayInstanceInfo], active: RelayInstanceInfo?) {
        (cachedRelayInstances, currentActiveRelayInstance())
    }

    /// Resolves a scanned Remote Control device slug (`mac09x8y7z-golden-star`) or UUID (`a1b2c3d4-...-v2`)
    /// to a `RelayInstanceInfo`. When `allowCrossHostFallback == false`, an offline explicit target returns
    /// its own offline `RelayInstanceInfo` instead of silently hijacking a different online Mac.
    public func resolveCloudRelayInstance(
        preferredIdentifier: String? = nil,
        allowCrossHostFallback: Bool = true,
        timeoutInterval: TimeInterval? = nil
    ) async throws -> (selected: RelayInstanceInfo, allInstances: [RelayInstanceInfo], matchedAuthUser: String) {
        let rawTarget = (preferredIdentifier ?? targetInstanceIdentifier).trimmingCharacters(in: .whitespacesAndNewlines)
        let isWildcardTarget = Self.isWildcardRelayIdentifier(rawTarget)
        let fallbackFamilyName: String? = {
            let trimmed = (targetHostName.isEmpty ? initialHostName : targetHostName)
                .trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty,
                  trimmed.caseInsensitiveCompare("Antigravity Desktop") != .orderedSame,
                  trimmed.caseInsensitiveCompare("MacBook Pro") != .orderedSame,
                  trimmed.caseInsensitiveCompare("Desktop") != .orderedSame,
                  !Self.isWildcardRelayIdentifier(trimmed),
                  trimmed.caseInsensitiveCompare(rawTarget) != .orderedSame else {
                return nil
            }
            return trimmed
        }()

        // Avoid parallel `authUser = 1..4` 403 bursts: probe primary slot first, stop immediately whenever
        // instances are returned (even if offline) or primary auth fails, and only step sequentially through
        // contiguous multi-login slots (`1`, `2`) when `u=0` returned an empty HTTP 200 (`[[], 5]`).
        var candidateAuthUsers: [String] = []
        if let explicitAuthUser, !explicitAuthUser.isEmpty {
            candidateAuthUsers.append(explicitAuthUser)
            if !candidateAuthUsers.contains("0") {
                candidateAuthUsers.append("0")
            }
        } else {
            candidateAuthUsers = ["0", "1", "2"]
        }

        var firstNonEmptyResult: (instances: [RelayInstanceInfo], authUser: String)? = nil
        var bestReachableFallback: (selected: RelayInstanceInfo, instances: [RelayInstanceInfo], authUser: String)? = nil
        var bestOfflineMatch: (selected: RelayInstanceInfo, instances: [RelayInstanceInfo], authUser: String)? = nil
        var anySucceededCall = false
        var primaryError: Error? = nil
        var lastError: Error? = nil

        func evaluateCandidate(
            candidateUser: String,
            instances: [RelayInstanceInfo]
        ) -> (selected: RelayInstanceInfo, allInstances: [RelayInstanceInfo], matchedAuthUser: String)? {
            anySucceededCall = true
            if instances.isEmpty { return nil }
            if firstNonEmptyResult == nil {
                firstNonEmptyResult = (instances, candidateUser)
            }
            if !isWildcardTarget {
                if let exactOnline = instances.first(where: { $0.matches(identifier: rawTarget) && $0.status.isReachable }) {
                    self.authUser = candidateUser
                    self.resolvedInstanceUuid = exactOnline.uuid
                    self.cachedRelayInstances = instances
                    return (exactOnline, instances, candidateUser)
                }
                if let familyOnline = instances.first(where: { $0.sameHostFamily(as: rawTarget) && $0.status.isReachable }) {
                    self.authUser = candidateUser
                    self.resolvedInstanceUuid = familyOnline.uuid
                    self.cachedRelayInstances = instances
                    return (familyOnline, instances, candidateUser)
                }
                if let fallbackFamilyName,
                   let hostFamilyOnline = instances.first(where: { $0.sameHostFamily(as: fallbackFamilyName) && $0.status.isReachable }) {
                    self.authUser = candidateUser
                    self.resolvedInstanceUuid = hostFamilyOnline.uuid
                    self.cachedRelayInstances = instances
                    return (hostFamilyOnline, instances, candidateUser)
                }
                let exactTargetMatch = instances.first(where: { $0.matches(identifier: rawTarget) })
                let familyOfflineMatch = instances.first(where: { $0.sameHostFamily(as: rawTarget) })
                    ?? fallbackFamilyName.flatMap { fam in instances.first(where: { $0.sameHostFamily(as: fam) }) }
                if bestOfflineMatch == nil,
                   let offlineMatch = exactTargetMatch ?? familyOfflineMatch {
                    bestOfflineMatch = (offlineMatch, instances, candidateUser)
                }
                if bestReachableFallback == nil,
                   let anyOnline = instances.first(where: \.status.isReachable) {
                    bestReachableFallback = (anyOnline, instances, candidateUser)
                }
            } else if let online = instances.first(where: \.status.isReachable) {
                self.authUser = candidateUser
                self.resolvedInstanceUuid = online.uuid
                self.cachedRelayInstances = instances
                return (online, instances, candidateUser)
            }
            return nil
        }

        // 1. Probe primary authUser first (fastest single-RTT happy path + primes API key discovery once).
        let primaryUser = candidateAuthUsers[0]
        var stopFallbacks = false
        do {
            let primaryTimeout = min(timeoutInterval ?? 8.5, 8.5)
            let primaryInstances = try await listRelayInstances(
                authUserOverride: primaryUser,
                timeoutInterval: primaryTimeout
            )
            if let matched = evaluateCandidate(candidateUser: primaryUser, instances: primaryInstances) {
                handshakeDiagBox.record("resolve:ok(u=\(primaryUser),n=\(primaryInstances.count))")
                return matched
            }
            if !primaryInstances.isEmpty {
                stopFallbacks = true
            }
        } catch is CancellationError {
            throw CancellationError()
        } catch {
            primaryError = error
            lastError = error
            let isUnauthenticated401: Bool = {
                if case let AntigravityRPCError.unauthorized(msg) = error {
                    return msg.hasPrefix("HTTP 401")
                }
                return false
            }()
            if (explicitAuthUser?.isEmpty != false) || Self.isTransportOrTimeoutFailure(error) || isUnauthenticated401 {
                handshakeDiagBox.record("resolve:failFast(u=\(primaryUser))")
                stopFallbacks = true
            }
        }

        // 2. Sequential contiguous fallback (only when u=0 returned HTTP 200 empty `[]`, or explicit `/u/<N>/` got 403 -> u=0).
        let fallbackUsers = stopFallbacks ? [] : Array(candidateAuthUsers.dropFirst())
        if !fallbackUsers.isEmpty {
            handshakeDiagBox.record("resolve:fallback(\(fallbackUsers.joined(separator: ",")))")
            let fallbackTimeout = min(timeoutInterval ?? 3.5, 3.5)
            for candidateUser in fallbackUsers {
                if activeHandshakeDeadline != nil && !hasHandshakeBudgetAtLeast(1.5) {
                    handshakeDiagBox.record("resolve:fallbackSkipBudget")
                    break
                }
                let boundedFallbackTimeout = remainingHandshakeBudget(min: 1.2, max: fallbackTimeout)
                do {
                    let instances = try await listRelayInstances(
                        authUserOverride: candidateUser,
                        timeoutInterval: boundedFallbackTimeout
                    )
                    if let matched = evaluateCandidate(candidateUser: candidateUser, instances: instances) {
                        handshakeDiagBox.record("resolve:ok(u=\(candidateUser),n=\(instances.count))")
                        return matched
                    }
                    if !instances.isEmpty {
                        break
                    }
                } catch is CancellationError {
                    throw CancellationError()
                } catch {
                    if !anySucceededCall {
                        if primaryError == nil { primaryError = error }
                        lastError = error
                    }
                    break
                }
            }
        }

        if !allowCrossHostFallback, let offline = bestOfflineMatch {
            self.authUser = offline.authUser
            self.resolvedInstanceUuid = offline.selected.uuid
            self.cachedRelayInstances = offline.instances
            handshakeDiagBox.record("resolve:offlineMatch(u=\(offline.authUser))")
            return (offline.selected, offline.instances, offline.authUser)
        }

        if allowCrossHostFallback, let reachable = bestReachableFallback {
            self.authUser = reachable.authUser
            self.resolvedInstanceUuid = reachable.selected.uuid
            self.cachedRelayInstances = reachable.instances
            handshakeDiagBox.record("resolve:crossHost(u=\(reachable.authUser))")
            return (reachable.selected, reachable.instances, reachable.authUser)
        }

        if let offline = bestOfflineMatch {
            self.authUser = offline.authUser
            self.resolvedInstanceUuid = offline.selected.uuid
            self.cachedRelayInstances = offline.instances
            handshakeDiagBox.record("resolve:offline(u=\(offline.authUser))")
            return (offline.selected, offline.instances, offline.authUser)
        }

        if !allowCrossHostFallback && !isWildcardTarget, let existing = firstNonEmptyResult {
            let syntheticOffline = RelayInstanceInfo(
                uuid: rawTarget,
                name: fallbackFamilyName ?? rawTarget,
                version: "",
                status: .disconnected
            )
            self.authUser = existing.authUser
            self.resolvedInstanceUuid = rawTarget
            self.cachedRelayInstances = existing.instances
            handshakeDiagBox.record("resolve:targetOffline")
            return (syntheticOffline, existing.instances, existing.authUser)
        }

        if let fallback = firstNonEmptyResult,
           let chosen = fallback.instances.first(where: \.status.isReachable) ?? fallback.instances.first {
            self.authUser = fallback.authUser
            self.resolvedInstanceUuid = chosen.uuid
            self.cachedRelayInstances = fallback.instances
            handshakeDiagBox.record("resolve:firstNonEmpty(u=\(fallback.authUser))")
            return (chosen, fallback.instances, fallback.authUser)
        }

        // Only allow direct-UUID fallback when ListInstances genuinely succeeded (HTTP 200) with empty results,
        // AND prove liveness via a ProxyCommand probe so an unregistered/offline host is never fabricated as `.connected`.
        if anySucceededCall && lastError == nil && firstNonEmptyResult == nil && !isWildcardTarget && (rawTarget.hasSuffix("-v2") || rawTarget.count >= 32) {
            let probeOutcome = try await probeRelayInstanceLiveness(
                instanceUuid: rawTarget,
                timeoutInterval: Self.livenessProbeTimeoutSeconds
            )
            let isAlive = (probeOutcome == .alive)
            let directInfo = RelayInstanceInfo(
                uuid: rawTarget,
                name: fallbackFamilyName ?? rawTarget,
                version: "",
                status: isAlive ? .connected : .disconnected
            )
            self.resolvedInstanceUuid = rawTarget
            self.cachedRelayInstances = [directInfo]
            handshakeDiagBox.record(isAlive ? "resolve:directUuid:live" : "resolve:directUuid:offline")
            return (directInfo, [directInfo], authUser)
        }

        if anySucceededCall && primaryError == nil && lastError == nil {
            handshakeDiagBox.record("resolve:empty200")
            throw AntigravityRPCError.httpError(
                statusCode: 404,
                body: "Signed in to Google, but no online Antigravity Desktop instances were found on this account. Enable Remote Control in Antigravity Desktop and verify both devices use the same Google account."
            )
        }

        handshakeDiagBox.record("resolve:failed")
        if let err = primaryError ?? lastError {
            throw err
        }
        throw AntigravityRPCError.unauthorized(
            "No online Antigravity Desktop instances found for this Google account. Ensure Remote Control is enabled on your Mac/PC."
        )
    }

    internal func setEndToEndFreshnessWindowForTesting(_ seconds: TimeInterval) {
        endToEndFreshnessWindowOverrideSeconds = seconds
    }

    internal func isRelayInstanceRecentlyVerified(_ uuid: String, now: Date = Date()) -> Bool {
        guard let verifiedAt = lastEndToEndVerifiedAtByUuid[uuid] else { return false }
        let elapsed = now.timeIntervalSince(verifiedAt)
        return elapsed >= 0 && elapsed < endToEndFreshnessWindowOverrideSeconds
    }

    internal func isRelayInstanceKnownLive(_ uuid: String, now: Date = Date()) -> Bool {
        lastEndToEndVerifiedAtByUuid[uuid] != nil && !isRelayInstanceInDeadCooldown(uuid, now: now)
    }

    internal func transientTunnelGraceRetryDelaysNanoseconds(allowSecondRetry: Bool) -> [UInt64] {
        let base = transientTunnelRetryDelayNanoseconds
        guard base > 0 else { return [] }
        guard allowSecondRetry else { return [base] }
        if base >= 1_000_000_000 {
            // Staggered 1.2s + 2.2s (~3.4s total) absorbs both normal ~1.2-1.5s Desktop WebChannel
            // reconnects and slower ~2-3.5s reconnects during heavy sends/image uploads or wakeups.
            return [1_200_000_000, 2_200_000_000]
        }
        return [base, base]
    }

    private static func extractLeadingBoqStatusCode(from body: String) -> Int? {
        var cleaned = body.trimmingCharacters(in: .whitespacesAndNewlines)
        if cleaned.hasPrefix(")]}'") {
            cleaned = String(cleaned.dropFirst(4)).trimmingCharacters(in: .whitespacesAndNewlines)
        }
        guard let data = cleaned.data(using: .utf8),
              let arr = (try? JSONSerialization.jsonObject(with: data)) as? [Any],
              let first = arr.first else {
            return nil
        }
        if let intVal = first as? Int {
            return intVal
        }
        if let num = first as? NSNumber {
            return num.intValue
        }
        return nil
    }

    internal func probeRelayInstanceLiveness(
        instanceUuid: String,
        timeoutInterval: TimeInterval = AntigravityRPCClient.livenessProbeTimeoutSeconds,
        invalidateVerificationOnOffline: Bool = true
    ) async throws -> RelayLivenessOutcome {
        do {
            _ = try await callCloudRelayProxyCommandWithTarget(
                method: "GetWorkspaceInfos",
                payload: Data("{}".utf8),
                contentType: "application/json",
                instanceUuidOverride: instanceUuid,
                allowCrossHostFailover: false,
                timeoutInterval: timeoutInterval,
                ignoreCachedOfflineStatus: true,
                allowTimeoutPoolResetRetry: false
            )
            lastEndToEndVerifiedAtByUuid[instanceUuid] = Date()
            consecutiveTransientProbeFailuresByUuid.removeValue(forKey: instanceUuid)
            return .alive
        } catch is CancellationError {
            throw CancellationError()
        } catch let urlErr as URLError where urlErr.code == .cancelled {
            throw CancellationError()
        } catch let err as AntigravityRPCError {
            if case .unauthorized = err {
                lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                throw err
            }
            if case .httpError(let code, let body) = err {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: code, body: body) {
                    if invalidateVerificationOnOffline {
                        lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                    }
                    return .definitelyOffline
                }
                if SAPISIDHashGenerator.isInvalidApiKeyError(statusCode: code, responseBody: body) {
                    return .transientFailure
                }
                if [404, 405, 415, 500, 501].contains(code) {
                    lastEndToEndVerifiedAtByUuid[instanceUuid] = Date()
                    consecutiveTransientProbeFailuresByUuid.removeValue(forKey: instanceUuid)
                    return .alive
                }
                if code == 400 {
                    let boqCode = Self.extractLeadingBoqStatusCode(from: body)
                    if boqCode == 9 {
                        let lower = body.lowercased()
                        let isTunnelOffline = lower.contains("instance")
                            || lower.contains("tunnel")
                            || lower.contains("offline")
                            || lower.contains("disconnect")
                            || lower.contains("register")
                        if isTunnelOffline {
                            if invalidateVerificationOnOffline {
                                lastEndToEndVerifiedAtByUuid.removeValue(forKey: instanceUuid)
                            }
                            return .definitelyOffline
                        }
                        return .transientFailure
                    }
                    if boqCode == 4 || boqCode == 14 {
                        return .transientFailure
                    }
                    lastEndToEndVerifiedAtByUuid[instanceUuid] = Date()
                    consecutiveTransientProbeFailuresByUuid.removeValue(forKey: instanceUuid)
                    return .alive
                }
            }
            return .transientFailure
        } catch {
            if Task.isCancelled {
                throw CancellationError()
            }
            return .transientFailure
        }
    }

    /// Non-fatal read-only probe against native upstream `GetUserStatus` on direct LAN hosts
    /// when neither `ListInstances` nor Companion Bridge headers supplied a version string.
    internal func probeDirectServerVersionIfNeeded(timeoutInterval: TimeInterval = 2.0) async {
        guard channel == .directHost else { return }
        if capabilityProfile().reportedVersion != nil {
            return
        }
        if let resp = try? await callUnaryJSON(
            method: "GetUserStatus",
            body: [:],
            timeoutInterval: timeoutInterval,
            respectNegativeCache: false
        ), let detected = ProtocolCompatibilityEngine.extractVersionFromHeadersOrBody(headers: [:], body: resp) {
            mutateCapabilityProfile(for: nil) { profile in
                profile.updateReportedVersion(detected)
            }
        }
    }

    /// Parses signed-in user identity (display name, email, plan tier) from an upstream `GetUserStatus` JSON payload.
    public static func parseUserProfileResponse(_ obj: [String: JSONValue]) -> LiveUserProfile? {
        let statusObj = obj["userStatus"]?.objectValue ?? obj["user_status"]?.objectValue
        var containers: [[String: JSONValue]] = []
        if let statusObj {
            containers.append(statusObj)
            if let u = statusObj["user"]?.objectValue { containers.append(u) }
            if let p = statusObj["profile"]?.objectValue { containers.append(p) }
            if let a = statusObj["account"]?.objectValue { containers.append(a) }
        }
        if let u = obj["user"]?.objectValue { containers.append(u) }
        if let p = obj["profile"]?.objectValue { containers.append(p) }
        if let a = obj["account"]?.objectValue { containers.append(a) }
        containers.append(obj)

        let givenNameKeys = ["givenName", "given_name", "firstName", "first_name"]
        let fullNameKeys = [
            "name",
            "displayName",
            "display_name",
            "fullName",
            "full_name",
            "userName",
            "user_name",
            "accountName",
            "account_name"
        ]
        let emailKeys = ["email", "userEmail", "user_email", "accountEmail", "account_email"]

        func firstString(_ keys: [String]) -> String? {
            for container in containers {
                for key in keys {
                    if let raw = container[key]?.stringValue?.trimmingCharacters(in: .whitespacesAndNewlines),
                       !raw.isEmpty {
                        return raw
                    }
                }
            }
            return nil
        }

        let rawName = firstString(givenNameKeys) ?? firstString(fullNameKeys)
        let rawEmail = firstString(emailKeys)
        let tierObj = statusObj?["userTier"]?.objectValue
            ?? statusObj?["user_tier"]?.objectValue
            ?? obj["userTier"]?.objectValue
        let planInfoObj = statusObj?["planStatus"]?.objectValue?["planInfo"]?.objectValue
            ?? statusObj?["plan_status"]?.objectValue?["plan_info"]?.objectValue
            ?? obj["planStatus"]?.objectValue?["planInfo"]?.objectValue
        let planDisplayName = Self.nonEmptyString(tierObj?["name"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["planName"]?.stringValue)
            ?? Self.nonEmptyString(planInfoObj?["plan_name"]?.stringValue)

        let displayName = UserGreetingFormatter.formatGreetingName(rawName, fallbackEmail: rawEmail)
        if displayName == nil && rawEmail == nil && planDisplayName == nil {
            return nil
        }
        return LiveUserProfile(
            displayName: displayName,
            email: rawEmail,
            planDisplayName: planDisplayName
        )
    }

    /// Queries upstream `GetUserStatus` (over Direct LAN or Cloud Relay `ProxyCommand`) for the
    /// real signed-in user's profile without blocking or failing the connection handshake.
    public func fetchUserProfile(
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval = 5.0
    ) async -> LiveUserProfile? {
        let metaReq: [String: JSONValue] = [
            "metadata": .object([
                "ideName": .string("antigravity"),
                "extensionName": .string("antigravity"),
                "locale": .string("en")
            ])
        ]
        guard let resp = try? await callUnaryJSON(
            method: "GetUserStatus",
            body: metaReq,
            instanceUuidOverride: instanceUuidOverride,
            timeoutInterval: timeoutInterval,
            respectNegativeCache: false
        ) else {
            return nil
        }
        return Self.parseUserProfileResponse(resp)
    }

    // MARK: - Handshake & Login Verification

    /// Verifies authentication (`SAPISIDHASH` + `ApiService/ListInstances` + `ProxyCommand`, or `x-codeium-csrf-token`)
    /// Probes Antigravity Cloud (`aicode.clients6.google.com` Direct OnePlatform) independently of
    /// local Desktop Cloud Relay instances. Propagates `unauthorized` on HTTP 401 so expired Google
    /// sessions still surface re-auth prompts instead of looking online.
    internal func probeDirectOnePlatformCloudLiveness(
        timeoutInterval: TimeInterval = 6.0
    ) async throws -> Bool {
        guard channel == .cloudRelay, !directOnePlatformCloudUnsupported else { return false }
        let res = try await callDirectOnePlatformUnary(
            rpcMethod: "ListProjects",
            requestBody: Data(),
            timeoutInterval: min(timeoutInterval, 6.0),
            maxRetries: 0
        )
        switch res {
        case .ok(let payload):
            let projects = ProtobufStepCodec.decodeListProjectsResponse(payload)
            for proj in projects {
                cachedCloudProjectsById[proj.id] = proj
            }
            return true
        case .unavailable(let reason):
            if reason.hasPrefix("auth-401") {
                throw AntigravityRPCError.unauthorized("Google Cloud session expired (\(reason)). Please sign in again.")
            }
            return false
        case .notFound:
            return false
        }
    }

    /// Performs a fast real RPC connectivity verification against either Cloud Relay or Direct LAN,
    /// and hydrates initial local + Antigravity Cloud workspaces & trajectories across reachable instances.
    public func verifyConnection(
        timeoutInterval: TimeInterval = 4.0,
        allowCrossHostFallback: Bool = true,
        onRelayResolved: (@Sendable (RelayInstanceInfo, [RelayInstanceInfo], String) async -> Void)? = nil
    ) async throws -> BackendHandshakeResult {
        handshakeDiagBox.reset()
        handshakeDiagBox.record("verify:start")
        let start = Date()
        if channel == .cloudRelay {
            activeHandshakeDeadline = start.addingTimeInterval(max(1.0, handshakeBudgetSeconds))
        }
        defer {
            activeHandshakeDeadline = nil
            suppressSilentRenewalForHandshake = false
        }
        let effectiveTimeout = (channel == .cloudRelay) ? max(timeoutInterval, 7.0) : timeoutInterval
        var resolvedName: String? = nil
        var selectedUuid: String? = resolvedInstanceUuid
        var isSelectedHostOnline = true
        var serverVersion = ""
        var allRelayInstances: [RelayInstanceInfo] = []
        var verifiedDirectCloudDuringResolve = false
        var controlPlaneRttMs: Int? = nil
        var targetLatencyMs: Int? = nil
        var targetVerified = false
        var targetVerificationSource: String? = nil
        var targetEvidenceAgeMs: Int? = nil

        var prewarmedCloudTask: Task<(
            projects: (projects: [ProjectWorkspace], warmingUp: Bool),
            summaries: (summaries: [CascadeSummary], succeeded: Bool)
        ), Never>? = nil

        if channel == .cloudRelay {
            let initialAuthUser = self.authUser
            let initialRelayApiKey = self.relayApiKey
            let canPrewarmDirectCloud = (self.relayApiKey?.isEmpty == false)
                && !(self.sessionCookie?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
                && !self.directOnePlatformCloudUnsupported
            if canPrewarmDirectCloud {
                prewarmedCloudTask = Task {
                    async let p = self.fetchCloudProjects(
                        candidateInstances: [],
                        timeoutInterval: 4.0,
                        allowApiKeyRefresh: false,
                        maxRetries: 0
                    )
                    async let s = self.fetchCloudSummariesAcrossInstances(
                        candidates: [],
                        timeoutInterval: 5.0,
                        includeJetboxSnapshot: false,
                        lightweightPoll: false,
                        allowApiKeyRefresh: false,
                        maxRetries: 0
                    )
                    return await (projects: p, summaries: s)
                }
            }
            let preferred = (resolvedInstanceUuid?.isEmpty == false) ? resolvedInstanceUuid : targetInstanceIdentifier
            let resolveStart = Date()
            let resolution: (selected: RelayInstanceInfo, allInstances: [RelayInstanceInfo], matchedAuthUser: String)
            do {
                resolution = try await resolveCloudRelayInstance(
                    preferredIdentifier: preferred,
                    allowCrossHostFallback: allowCrossHostFallback,
                    timeoutInterval: effectiveTimeout
                )
            } catch let err as AntigravityRPCError {
                if case let .httpError(statusCode, body) = err,
                   statusCode == 404,
                   body.lowercased().contains("no online antigravity desktop instances") {
                    do {
                        let cloudLive: Bool
                        if isDirectCloudRecentlyVerified() {
                            cloudLive = true
                        } else {
                            cloudLive = try await probeDirectOnePlatformCloudLiveness(timeoutInterval: min(effectiveTimeout, 6.0))
                        }
                        if cloudLive {
                            verifiedDirectCloudDuringResolve = true
                            resolution = (
                                selected: RelayInstanceInfo(
                                    uuid: "antigravity-cloud",
                                    name: "Antigravity Cloud",
                                    version: "",
                                    status: .disconnected
                                ),
                                allInstances: [],
                                matchedAuthUser: self.authUser
                            )
                        } else {
                            prewarmedCloudTask?.cancel()
                            throw err
                        }
                    } catch {
                        prewarmedCloudTask?.cancel()
                        throw error
                    }
                } else {
                    prewarmedCloudTask?.cancel()
                    throw err
                }
            } catch {
                prewarmedCloudTask?.cancel()
                throw error
            }
            controlPlaneRttMs = max(1, Int(Date().timeIntervalSince(resolveStart) * 1000.0))
            let normalizedInitialAuth = Self.nonEmptyString(initialAuthUser) ?? "0"
            let normalizedResolvedAuth = Self.nonEmptyString(self.authUser) ?? "0"
            if normalizedResolvedAuth != normalizedInitialAuth || self.relayApiKey != initialRelayApiKey {
                prewarmedCloudTask?.cancel()
                prewarmedCloudTask = nil
                self.cachedCloudProjectsById.removeAll()
                self.directCloudMissingCascadeIds.removeAll()
                self.streamedArtifactSnapshotsByCascadeId.removeAll()
                self.streamedArtifactSnapshotsOrder.removeAll()
                self.pendingCloudNextPageToken = nil
                self.knownViewTimeTrackedBuckets.removeAll()
                self.lastCloudListHadMorePages = false
            }
            resolvedName = resolution.selected.name
            selectedUuid = resolution.selected.uuid
            isSelectedHostOnline = resolution.selected.status.isReachable
            serverVersion = resolution.selected.version
            allRelayInstances = resolution.allInstances
            self.resolvedInstanceUuid = resolution.selected.uuid
            await onRelayResolved?(resolution.selected, resolution.allInstances, resolution.matchedAuthUser)
        }

        var initialSyncCompleted = false
        var authoritativeWorkspaceUuids: Set<String> = []
        let federated: (
            workspaces: [WorkspaceInfo],
            summaries: [CascadeSummary],
            cloudProjects: [ProjectWorkspace],
            cloudWarmingUp: Bool,
            availableRelayInstances: [RelayInstanceInfo],
            succeededInstanceUuids: Set<String>,
            authoritativeSummaryInstanceUuids: Set<String>,
            cloudSucceeded: Bool
        )
        if channel == .cloudRelay {
            let remainingForSync = activeHandshakeDeadline?.timeIntervalSinceNow ?? 4.0
            let skipInitialSyncForBudget = activeHandshakeDeadline != nil && remainingForSync < 1.5
            let primaryVerifyBudget: TimeInterval = activeHandshakeDeadline != nil
                ? min(4.0, max(1.0, remainingForSync - 0.25))
                : 4.0
            let capturedPrewarmTask = prewarmedCloudTask
            let targetUuid = (selectedUuid?.isEmpty == false && selectedUuid != "antigravity-cloud") ? selectedUuid : nil

            let freshEvidenceAgeMs: Int? = {
                guard let targetUuid, isSelectedHostOnline,
                      let verifiedAt = lastEndToEndVerifiedAtByUuid[targetUuid] else {
                    return nil
                }
                let age = Date().timeIntervalSince(verifiedAt)
                guard age >= 0, age < endToEndFreshnessWindowOverrideSeconds else { return nil }
                return Int(age * 1000.0)
            }()

            if skipInitialSyncForBudget {
                handshakeDiagBox.record("sync:skipBudget")
                capturedPrewarmTask?.cancel()
                if let freshEvidenceAgeMs, let targetUuid {
                    targetVerified = true
                    targetVerificationSource = "fresh_evidence"
                    targetEvidenceAgeMs = freshEvidenceAgeMs
                    federated = ([], [], [], false, allRelayInstances, [targetUuid], [], false)
                } else {
                    targetVerified = false
                    isSelectedHostOnline = false
                    targetVerificationSource = "unverified"
                    federated = ([], [], [], false, allRelayInstances, [], [], false)
                }
            } else if isSelectedHostOnline, let targetUuid {
                if let freshEvidenceAgeMs {
                    targetVerified = true
                    targetVerificationSource = "fresh_evidence"
                    targetEvidenceAgeMs = freshEvidenceAgeMs
                    targetLatencyMs = nil
                    handshakeDiagBox.record("target:freshEvidence(\(freshEvidenceAgeMs)ms)")
                    capturedPrewarmTask?.cancel()
                    federated = ([], [], [], false, allRelayInstances, [targetUuid], [], false)
                } else {
                    // Decoupled P0-1 Target Verification:
                    // Race ONLY primary-target credible E2E RPCs (GetWorkspaceInfos vs GetAllCascadeTrajectories).
                    // First credible response confirms target reachability immediately without waiting for slow
                    // siblings, local project index, peer hosts, or Direct Cloud prewarms.
                    handshakeDiagBox.record("target:verifyStart(\(Int(primaryVerifyBudget * 1000))ms)")
                    let displayHostName = resolvedName ?? initialHostName
                    enum TargetRaceEvent: Sendable {
                        case workspacesOk([WorkspaceInfo], Int)
                        case trajectoriesOk([CascadeSummary], Int)
                        case workspacesFail(Error)
                        case trajectoriesFail(Error)
                        case timeout
                    }

                    let wsTask = Task<TargetRaceEvent, Never> {
                        let t0 = Date()
                        do {
                            let list = try await self.getWorkspaceInfosInternal(
                                instanceUuidOverride: targetUuid,
                                originHostName: displayHostName,
                                timeoutInterval: primaryVerifyBudget,
                                allowTimeoutPoolResetRetry: false
                            )
                            return .workspacesOk(list, max(1, Int(Date().timeIntervalSince(t0) * 1000.0)))
                        } catch let err as AntigravityRPCError {
                            if case .httpError(let status, _) = err,
                               [404, 405, 415, 501].contains(status),
                               !ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err) {
                                return .workspacesOk([], max(1, Int(Date().timeIntervalSince(t0) * 1000.0)))
                            }
                            return .workspacesFail(err)
                        } catch {
                            return .workspacesFail(error)
                        }
                    }

                    let trajTask = Task<TargetRaceEvent, Never> {
                        let t0 = Date()
                        do {
                            let list = try await self.getAllCascadeTrajectoriesInternal(
                                instanceUuidOverride: targetUuid,
                                originHostName: displayHostName,
                                timeoutInterval: primaryVerifyBudget,
                                allowTimeoutPoolResetRetry: false
                            )
                            return .trajectoriesOk(list, max(1, Int(Date().timeIntervalSince(t0) * 1000.0)))
                        } catch {
                            return .trajectoriesFail(error)
                        }
                    }

                    var resultWorkspaces: [WorkspaceInfo] = []
                    var resultSummaries: [CascadeSummary] = []
                    var wsOk = false
                    var trajOk = false
                    var unauthorizedErr: AntigravityRPCError? = nil
                    var unregisteredSeen = false

                    let winnerSource: (source: String, latencyMs: Int)? = await withTaskGroup(of: TargetRaceEvent.self) { group in
                        group.addTask { await wsTask.value }
                        group.addTask { await trajTask.value }
                        group.addTask {
                            try? await Task.sleep(nanoseconds: UInt64((primaryVerifyBudget + 0.15) * 1_000_000_000))
                            return .timeout
                        }
                        var failures = 0
                        while let event = await group.next() {
                            switch event {
                            case .workspacesOk(let list, let ms):
                                wsOk = true
                                resultWorkspaces = list
                                group.cancelAll()
                                return ("target_rpc:GetWorkspaceInfos", ms)
                            case .trajectoriesOk(let list, let ms):
                                trajOk = true
                                resultSummaries = list
                                group.cancelAll()
                                return ("target_rpc:GetAllCascadeTrajectories", ms)
                            case .workspacesFail(let err):
                                if let rpcErr = err as? AntigravityRPCError {
                                    if case .unauthorized = rpcErr { unauthorizedErr = rpcErr }
                                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(rpcErr) { unregisteredSeen = true }
                                }
                                failures += 1
                                if failures >= 2 {
                                    group.cancelAll()
                                    return nil
                                }
                            case .trajectoriesFail(let err):
                                if let rpcErr = err as? AntigravityRPCError {
                                    if case .unauthorized = rpcErr { unauthorizedErr = rpcErr }
                                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(rpcErr) { unregisteredSeen = true }
                                }
                                failures += 1
                                if failures >= 2 {
                                    group.cancelAll()
                                    return nil
                                }
                            case .timeout:
                                group.cancelAll()
                                return nil
                            }
                        }
                        return nil
                    }

                    if let unauthorizedErr {
                        wsTask.cancel()
                        trajTask.cancel()
                        capturedPrewarmTask?.cancel()
                        throw unauthorizedErr
                    }

                    if let winnerSource {
                        // Opportunistically harvest the sibling ONLY if it completes within 25ms.
                        if !wsOk {
                            let sibling: TargetRaceEvent? = await withTaskGroup(of: TargetRaceEvent?.self) { g in
                                g.addTask { await wsTask.value }
                                g.addTask {
                                    try? await Task.sleep(nanoseconds: 25_000_000)
                                    return nil
                                }
                                let first = await g.next() ?? nil
                                g.cancelAll()
                                return first
                            }
                            if case .workspacesOk(let list, _) = sibling {
                                wsOk = true
                                resultWorkspaces = list
                            }
                        }
                        if !trajOk {
                            let sibling: TargetRaceEvent? = await withTaskGroup(of: TargetRaceEvent?.self) { g in
                                g.addTask { await trajTask.value }
                                g.addTask {
                                    try? await Task.sleep(nanoseconds: 25_000_000)
                                    return nil
                                }
                                let first = await g.next() ?? nil
                                g.cancelAll()
                                return first
                            }
                            if case .trajectoriesOk(let list, _) = sibling {
                                trajOk = true
                                resultSummaries = list
                            }
                        }

                        lastEndToEndVerifiedAtByUuid[targetUuid] = Date()
                        targetVerified = true
                        isSelectedHostOnline = true
                        targetVerificationSource = winnerSource.source
                        targetLatencyMs = winnerSource.latencyMs
                        targetEvidenceAgeMs = 0
                        if wsOk { authoritativeWorkspaceUuids.insert(targetUuid) }
                        let authSummaries: Set<String> = trajOk ? [targetUuid] : []
                        let peerReachableCount = allRelayInstances.filter { $0.uuid != targetUuid && $0.status.isReachable }.count
                        initialSyncCompleted = wsOk && trajOk && peerReachableCount == 0 && verifiedDirectCloudDuringResolve
                        handshakeDiagBox.record("target:ok(\(winnerSource.source),\(winnerSource.latencyMs)ms)")
                        capturedPrewarmTask?.cancel()
                        federated = (
                            resultWorkspaces,
                            resultSummaries,
                            [],
                            false,
                            allRelayInstances,
                            [targetUuid],
                            authSummaries,
                            false
                        )
                    } else {
                        wsTask.cancel()
                        trajTask.cancel()
                        targetVerified = false
                        isSelectedHostOnline = false
                        initialSyncCompleted = false
                        if unregisteredSeen {
                            targetVerificationSource = "unregistered"
                            self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                                inst.uuid == targetUuid ? inst.withStatus(.disconnected) : inst
                            }
                            allRelayInstances = allRelayInstances.map { inst in
                                inst.uuid == targetUuid ? inst.withStatus(.disconnected) : inst
                            }
                            handshakeDiagBox.record("sync:unregistered")
                        } else {
                            targetVerificationSource = "unverified"
                            handshakeDiagBox.record("sync:unverified(timeout=\(Int(primaryVerifyBudget * 1000))ms)")
                        }
                        var prewarmProjects: [ProjectWorkspace] = []
                        var prewarmSummaries: [CascadeSummary] = []
                        var prewarmWarmingUp = false
                        var prewarmSucceeded = false
                        if let capturedPrewarmTask {
                            let harvested: (
                                projects: (projects: [ProjectWorkspace], warmingUp: Bool),
                                summaries: (summaries: [CascadeSummary], succeeded: Bool)
                            )? = await withTaskGroup(of: Optional<(
                                projects: (projects: [ProjectWorkspace], warmingUp: Bool),
                                summaries: (summaries: [CascadeSummary], succeeded: Bool)
                            )>.self) { group in
                                group.addTask { await capturedPrewarmTask.value }
                                group.addTask {
                                    try? await Task.sleep(nanoseconds: 150_000_000)
                                    return nil
                                }
                                let first = await group.next() ?? nil
                                group.cancelAll()
                                return first
                            }
                            if let harvested {
                                prewarmProjects = harvested.projects.projects
                                prewarmWarmingUp = harvested.projects.warmingUp
                                prewarmSummaries = harvested.summaries.summaries
                                prewarmSucceeded = harvested.summaries.succeeded
                            }
                            capturedPrewarmTask.cancel()
                        }
                        federated = (
                            [],
                            prewarmSummaries,
                            prewarmProjects,
                            prewarmWarmingUp,
                            cachedRelayInstances.isEmpty ? allRelayInstances : cachedRelayInstances,
                            [],
                            [],
                            prewarmSucceeded
                        )
                    }
                }
            } else {
                // Selected host is offline or Cloud-only mode: verify Direct Cloud independently.
                targetVerified = false
                isSelectedHostOnline = false
                targetVerificationSource = (selectedUuid == "antigravity-cloud") ? "cloud_only" : "host_offline"
                var prewarmProjects: [ProjectWorkspace] = []
                var prewarmSummaries: [CascadeSummary] = []
                var prewarmWarmingUp = false
                var prewarmSucceeded = false
                if let capturedPrewarmTask {
                    let cloudWaitNs = UInt64(min(primaryVerifyBudget, 3.5) * 1_000_000_000)
                    let harvested: (
                        projects: (projects: [ProjectWorkspace], warmingUp: Bool),
                        summaries: (summaries: [CascadeSummary], succeeded: Bool)
                    )? = await withTaskGroup(of: Optional<(
                        projects: (projects: [ProjectWorkspace], warmingUp: Bool),
                        summaries: (summaries: [CascadeSummary], succeeded: Bool)
                    )>.self) { group in
                        group.addTask { await capturedPrewarmTask.value }
                        group.addTask {
                            try? await Task.sleep(nanoseconds: cloudWaitNs)
                            return nil
                        }
                        let first = await group.next() ?? nil
                        group.cancelAll()
                        return first
                    }
                    if let harvested {
                        prewarmProjects = harvested.projects.projects
                        prewarmWarmingUp = harvested.projects.warmingUp
                        prewarmSummaries = harvested.summaries.summaries
                        prewarmSucceeded = harvested.summaries.succeeded
                    }
                    capturedPrewarmTask.cancel()
                }
                initialSyncCompleted = prewarmSucceeded
                handshakeDiagBox.record("sync:cloudOnly(sum=\(prewarmSummaries.count),proj=\(prewarmProjects.count))")
                federated = (
                    [],
                    prewarmSummaries,
                    prewarmProjects,
                    prewarmWarmingUp,
                    allRelayInstances,
                    [],
                    [],
                    prewarmSucceeded
                )
            }
        } else {
            initialSyncCompleted = true
            federated = try await fetchFederatedWorkspacesAndSummaries(
                timeoutInterval: effectiveTimeout,
                skipRelayListRefresh: false,
                targetInstanceUuid: nil,
                includeLocal: true,
                includeCloud: true,
                includeJetboxSnapshot: true
            )
            targetVerified = true
            targetVerificationSource = "direct_host"
            targetLatencyMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            targetEvidenceAgeMs = 0
        }
        if let selectedUuid, channel == .cloudRelay {
            self.resolvedInstanceUuid = selectedUuid
        }
        if channel == .directHost {
            await probeDirectServerVersionIfNeeded(timeoutInterval: min(timeoutInterval, 2.0))
        }
        let latestInstances = federated.availableRelayInstances.isEmpty
            ? (cachedRelayInstances.isEmpty ? allRelayInstances : cachedRelayInstances)
            : federated.availableRelayInstances
        let latestActive = currentActiveRelayInstance()
        let effectiveUuid = latestActive?.uuid.isEmpty == false ? latestActive?.uuid : (selectedUuid ?? resolvedInstanceUuid)
        if channel == .cloudRelay,
           let effectiveUuid,
           let matchedInLatest = latestInstances.first(where: { $0.uuid == effectiveUuid }),
           !matchedInLatest.status.isReachable {
            isSelectedHostOnline = false
            targetVerified = false
        }
        let isCloudReachable: Bool
        if channel == .cloudRelay {
            var cloudOk = verifiedDirectCloudDuringResolve
                || federated.cloudSucceeded
                || !federated.cloudProjects.isEmpty
                || federated.summaries.contains(where: \.isCloud)
                || isDirectCloudRecentlyVerified()
                || (isSelectedHostOnline && targetVerified)
            if !cloudOk && hasHandshakeBudgetAtLeast(1.2) {
                do {
                    cloudOk = try await probeDirectOnePlatformCloudLiveness(
                        timeoutInterval: remainingHandshakeBudget(min: 1.0, max: 3.5)
                    )
                } catch is CancellationError {
                    throw CancellationError()
                } catch let err as AntigravityRPCError {
                    if case .unauthorized = err { throw err }
                    cloudOk = false
                } catch {
                    cloudOk = false
                }
            }
            isCloudReachable = cloudOk
        } else {
            isCloudReachable = isSelectedHostOnline
        }
        let activeProfile = capabilityProfile(forHostKey: effectiveUuid)
        let resolvedVersion: String = {
            if let v = latestActive?.version, !v.isEmpty { return v }
            if !serverVersion.isEmpty { return serverVersion }
            return activeProfile.reportedVersion ?? ""
        }()
        let totalHandshakeElapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
        let reportedLatencyMs: Int = {
            if let targetLatencyMs, targetLatencyMs > 0 { return targetLatencyMs }
            if channel != .cloudRelay { return totalHandshakeElapsedMs }
            if let controlPlaneRttMs, controlPlaneRttMs > 0 { return controlPlaneRttMs }
            return 0
        }()
        handshakeDiagBox.record("verify:done(local=\(isSelectedHostOnline),verified=\(targetVerified),cloud=\(isCloudReachable))")
        return BackendHandshakeResult(
            latencyMs: reportedLatencyMs,
            workspaces: federated.workspaces,
            summaries: federated.summaries,
            cloudProjects: federated.cloudProjects,
            serverVersion: resolvedVersion,
            resolvedHostname: latestActive?.name ?? resolvedName,
            resolvedInstanceUuid: effectiveUuid,
            resolvedAuthUser: channel == .cloudRelay ? authUser : nil,
            resolvedRelayApiKey: channel == .cloudRelay ? relayApiKey : nil,
            availableRelayInstances: latestInstances,
            isSelectedHostOnline: isSelectedHostOnline && targetVerified,
            isCloudReachable: isCloudReachable,
            hostCapabilities: activeProfile,
            succeededInstanceUuids: Array(federated.succeededInstanceUuids).sorted(),
            initialSyncCompleted: initialSyncCompleted,
            hasMoreCloudPages: federated.cloudSucceeded && hasMoreCloudPagesInLatestSync(),
            authoritativeSummaryInstanceUuids: Array(federated.authoritativeSummaryInstanceUuids).sorted(),
            cloudSummariesSucceeded: federated.cloudSucceeded,
            authoritativeWorkspaceInstanceUuids: Array(authoritativeWorkspaceUuids).sorted(),
            controlPlaneRttMs: controlPlaneRttMs,
            targetLatencyMs: targetLatencyMs,
            handshakeTotalMs: totalHandshakeElapsedMs,
            targetVerified: targetVerified,
            targetVerificationSource: targetVerificationSource,
            targetEvidenceAgeMs: targetEvidenceAgeMs,
            handshakeTraceSummary: currentHandshakeDiagnostic()
        )
    }

    /// Single-request lightweight reachability probe used by foreground idle heartbeats
    /// and exponential-backoff offline recovery so mobile radios avoid multi-RPC fan-out.
    /// - Cloud Relay (`verifyEndToEnd == false`): sends only `ApiService/ListInstances` (a few hundred bytes, zero `ProxyCommand` fan-out),
    ///   automatically escalating to a liveness probe if a previously disconnected/zombie instance reappears as CONNECTED
    ///   or if an instance has not proven ProxyCommand liveness within `endToEndFreshnessWindowSeconds`.
    ///   Only `definitelyOffline` (`INSTANCE_NOT_REGISTERED`) downgrades on strike 1; transient timeouts require 2 consecutive failures.
    /// - Cloud Relay (`verifyEndToEnd == true`, e.g. Settings refresh / offline recovery): verifies each `status.isReachable` Relay instance
    ///   end-to-end with `GetWorkspaceInfos` (`allowCrossHostFailover: false`), retrying once after a brief backoff on transient failures.
    /// - Direct LAN: sends a single short-timeout `GetWorkspaceInfos` probe (HTTP 404 still proves server + auth liveness).
    private func withProbeTimeoutOrNil<T: Sendable>(
        seconds: TimeInterval,
        operation: @escaping @Sendable () async throws -> T
    ) async throws -> T? {
        guard seconds > 0 else { return nil }
        let timeoutNs = UInt64(max(1.0, seconds * 1_000_000_000.0))
        return try await withThrowingTaskGroup(of: T?.self) { group in
            group.addTask {
                try await operation()
            }
            group.addTask {
                try await Task.sleep(nanoseconds: timeoutNs)
                return nil
            }
            let first = try await group.next() ?? nil
            group.cancelAll()
            return first
        }
    }

    public func probeHostReachability(
        timeoutInterval: TimeInterval? = nil,
        allowCrossHostFallback: Bool = false,
        verifyEndToEnd: Bool = false,
        preserveLiveCacheOnOffline: Bool = false
    ) async throws -> HostReachabilityProbeResult {
        let start = Date()
        let probeStartMonoMs = monotonicClockMs()
        let totalBudgetSeconds = max(
            0.5,
            timeoutInterval ?? (verifyEndToEnd ? explicitProbeBudgetSeconds : lightweightProbeBudgetSeconds)
        )
        let probeDeadlineMonoMs = probeStartMonoMs + Int64(totalBudgetSeconds * 1000.0)
        func remainingProbeBudgetSeconds() -> TimeInterval {
            let remMs = max(0, probeDeadlineMonoMs - monotonicClockMs())
            return TimeInterval(remMs) / 1000.0
        }

        if channel == .cloudRelay {
            let prevReachableByUuid = Dictionary(
                cachedRelayInstances.filter(\.status.isReachable).map { ($0.uuid, $0) },
                uniquingKeysWith: { first, _ in first }
            )
            let prevReachableIds = Set(prevReachableByUuid.keys)
            let prevDisconnectedIds = Set(cachedRelayInstances.filter { !$0.status.isReachable }.map(\.uuid))
            let prevNamesByUuid = Dictionary(
                cachedRelayInstances.map { ($0.uuid, $0.name) },
                uniquingKeysWith: { _, latest in latest }
            )
            let prevActiveUuid = resolvedInstanceUuid

            let listStageStartMonoMs = monotonicClockMs()
            let listStageCap = verifyEndToEnd ? min(3.5, totalBudgetSeconds * 0.55) : 2.5
            let listStageTimeout = max(0.25, min(remainingProbeBudgetSeconds(), listStageCap))
            guard var instances = try await withProbeTimeoutOrNil(seconds: listStageTimeout, operation: {
                try await self.listRelayInstances(timeoutInterval: listStageTimeout)
            }) else {
                throw AntigravityRPCError.httpError(
                    statusCode: 504,
                    body: "ListInstances client timeout after \(Int(listStageTimeout * 1000))ms (probe budget \(totalBudgetSeconds)s)"
                )
            }
            let controlRttSeconds = TimeInterval(max(1, monotonicClockMs() - listStageStartMonoMs)) / 1000.0
            let reachableNowIds = Set(instances.filter(\.status.isReachable).map(\.uuid))
            let retainedLiveIds = preserveLiveCacheOnOffline ? reachableNowIds.union(prevReachableIds) : reachableNowIds
            for key in Array(lastEndToEndVerifiedAtByUuid.keys) where !retainedLiveIds.contains(key) {
                lastEndToEndVerifiedAtByUuid.removeValue(forKey: key)
            }
            for key in Array(consecutiveTransientProbeFailuresByUuid.keys) where !retainedLiveIds.contains(key) {
                consecutiveTransientProbeFailuresByUuid.removeValue(forKey: key)
            }
            if verifyEndToEnd {
                for uuid in reachableNowIds {
                    deadInstanceUntilByUuid.removeValue(forKey: uuid)
                    timedOutInstanceUntilByUuid.removeValue(forKey: uuid)
                }
            }
            let recentlyVerifiedIds = Set(
                reachableNowIds.filter { isRelayInstanceRecentlyVerified($0, now: start) }
            )
            let knownLiveIds = Set(
                reachableNowIds.filter { lastEndToEndVerifiedAtByUuid[$0] != nil }
            )
            let instancesToVerify: [RelayInstanceInfo] = {
                guard !instances.isEmpty else { return [] }
                let candidateReachable = instances.filter(\.status.isReachable)
                if verifyEndToEnd {
                    return candidateReachable
                }
                return candidateReachable.filter { inst in
                    prevDisconnectedIds.contains(inst.uuid) || !recentlyVerifiedIds.contains(inst.uuid)
                }
            }()
            let selectedHostUuid: String? = {
                if let prevActiveUuid, instances.contains(where: { $0.uuid == prevActiveUuid }) {
                    return prevActiveUuid
                }
                if !Self.isWildcardRelayIdentifier(targetInstanceIdentifier),
                   let matched = instances.first(where: { $0.matches(identifier: targetInstanceIdentifier) }) {
                    return matched.uuid
                }
                return instances.first?.uuid
            }()
            var definitelyFailedUuids = Set<String>()
            var transientFailedOnlineCandidates = Set<String>()
            var liveVerifiedUuids = Set<String>()
            var unverifiedProbeUuids = Set<String>()
            if !instancesToVerify.isEmpty && remainingProbeBudgetSeconds() > 0 {
                let activeCandidateUuid: String? = {
                    if let prevActiveUuid, instancesToVerify.contains(where: { $0.uuid == prevActiveUuid }) {
                        return prevActiveUuid
                    }
                    if !Self.isWildcardRelayIdentifier(targetInstanceIdentifier),
                       let matched = instancesToVerify.first(where: { $0.matches(identifier: targetInstanceIdentifier) }) {
                        return matched.uuid
                    }
                    return instancesToVerify.first?.uuid
                }()
                let activeInst = activeCandidateUuid.flatMap { id in instancesToVerify.first(where: { $0.uuid == id }) }
                let peerInsts = instancesToVerify.filter { $0.uuid != activeInst?.uuid }
                let perAttemptCap: TimeInterval = verifyEndToEnd ? 3.5 : 2.5
                let minRetryBudget: TimeInterval = 0.6
                let isProductionProbeBudget = totalBudgetSeconds >= lightweightProbeBudgetSeconds
                let minTransientRetryBudget: TimeInterval = isProductionProbeBudget
                    ? max(2.5, min(perAttemptCap, controlRttSeconds + 1.0))
                    : minRetryBudget
                let fastJoinCap = probePeerFastJoinCapSeconds

                final class PeerOutcomesCollectorBox: @unchecked Sendable {
                    private let lock = NSLock()
                    private let expectedCount: Int
                    private var finalOutcomes: [String: RelayLivenessOutcome] = [:]
                    private var provisionalOutcomes: [String: RelayLivenessOutcome] = [:]
                    private var settledCount: Int = 0
                    private var unauthorizedError: Error?
                    private var waiters: [CheckedContinuation<Void, Never>] = []

                    init(expectedCount: Int) {
                        self.expectedCount = expectedCount
                    }

                    func recordProvisional(_ uuid: String, _ outcome: RelayLivenessOutcome) {
                        lock.lock()
                        provisionalOutcomes[uuid] = outcome
                        lock.unlock()
                    }

                    func record(_ outcome: (String, RelayLivenessOutcome)) {
                        let toResume: [CheckedContinuation<Void, Never>]
                        lock.lock()
                        finalOutcomes[outcome.0] = outcome.1
                        provisionalOutcomes.removeValue(forKey: outcome.0)
                        settledCount += 1
                        if settledCount >= expectedCount {
                            toResume = waiters
                            waiters.removeAll()
                        } else {
                            toResume = []
                        }
                        lock.unlock()
                        for waiter in toResume {
                            waiter.resume()
                        }
                    }

                    func recordUnauthorized(_ error: Error) {
                        let toResume: [CheckedContinuation<Void, Never>]
                        lock.lock()
                        if unauthorizedError == nil {
                            unauthorizedError = error
                        }
                        settledCount += 1
                        toResume = waiters
                        waiters.removeAll()
                        lock.unlock()
                        for waiter in toResume {
                            waiter.resume()
                        }
                    }

                    func markSettledWithoutOutcome() {
                        let toResume: [CheckedContinuation<Void, Never>]
                        lock.lock()
                        settledCount += 1
                        if settledCount >= expectedCount {
                            toResume = waiters
                            waiters.removeAll()
                        } else {
                            toResume = []
                        }
                        lock.unlock()
                        for waiter in toResume {
                            waiter.resume()
                        }
                    }

                    func takeUnauthorizedError() -> Error? {
                        lock.lock()
                        defer { lock.unlock() }
                        return unauthorizedError
                    }

                    func snapshot() -> [(String, RelayLivenessOutcome)] {
                        lock.lock()
                        defer { lock.unlock() }
                        var merged = provisionalOutcomes
                        for (uuid, outcome) in finalOutcomes {
                            merged[uuid] = outcome
                        }
                        return merged.map { ($0.key, $0.value) }
                    }

                    func waitUntilAllOrTimeout(seconds: TimeInterval) async {
                        guard expectedCount > 0, seconds > 0 else { return }
                        let alreadyDone: Bool = {
                            lock.lock()
                            defer { lock.unlock() }
                            return settledCount >= expectedCount || unauthorizedError != nil
                        }()
                        if alreadyDone { return }
                        let timeoutNs = UInt64(max(1.0, seconds * 1_000_000_000.0))
                        await withCheckedContinuation { (cont: CheckedContinuation<Void, Never>) in
                            let shouldResumeNow: Bool = {
                                lock.lock()
                                defer { lock.unlock() }
                                if settledCount >= expectedCount || unauthorizedError != nil {
                                    return true
                                }
                                waiters.append(cont)
                                return false
                            }()
                            if shouldResumeNow {
                                cont.resume()
                                return
                            }
                            Task { [weak self] in
                                try? await Task.sleep(nanoseconds: timeoutNs)
                                guard let self else { return }
                                let pending: [CheckedContinuation<Void, Never>] = {
                                    self.lock.lock()
                                    defer { self.lock.unlock() }
                                    let copy = self.waiters
                                    self.waiters.removeAll()
                                    return copy
                                }()
                                for w in pending {
                                    w.resume()
                                }
                            }
                        }
                    }
                }

                let peerBox = PeerOutcomesCollectorBox(expectedCount: peerInsts.count)

                let probeSingleHost: @Sendable (RelayInstanceInfo, Bool) async throws -> (String, RelayLivenessOutcome) = { inst, recordProvisional in
                    let isKnownLive = knownLiveIds.contains(inst.uuid)
                    let allowUnregisteredGraceRetry = isKnownLive
                        || (verifyEndToEnd && !prevDisconnectedIds.contains(inst.uuid))
                    let invalidateOnOffline = !preserveLiveCacheOnOffline || !prevReachableIds.contains(inst.uuid)
                    let graceDelays = await self.transientTunnelGraceRetryDelaysNanoseconds(allowSecondRetry: true)

                    let rem0 = await {
                        let nowMono = await self.monotonicClockMs()
                        return TimeInterval(max(0, probeDeadlineMonoMs - nowMono)) / 1000.0
                    }()
                    let firstTimeout = min(rem0, perAttemptCap)
                    if firstTimeout <= 0 {
                        return (inst.uuid, .transientFailure)
                    }
                    var outcome = try await self.withProbeTimeoutOrNil(seconds: firstTimeout) {
                        try await self.probeRelayInstanceLiveness(
                            instanceUuid: inst.uuid,
                            timeoutInterval: firstTimeout,
                            invalidateVerificationOnOffline: invalidateOnOffline
                        )
                    } ?? .transientFailure
                    if recordProvisional {
                        peerBox.recordProvisional(inst.uuid, outcome)
                    }

                    if outcome == .definitelyOffline && allowUnregisteredGraceRetry {
                        for retryDelayNs in graceDelays {
                            let delaySec = TimeInterval(retryDelayNs) / 1_000_000_000.0
                            let remBefore = TimeInterval(max(0, probeDeadlineMonoMs - (await self.monotonicClockMs()))) / 1000.0
                            if remBefore <= delaySec + minRetryBudget { break }
                            try await Task.sleep(nanoseconds: retryDelayNs)
                            let retryTimeout = min(
                                TimeInterval(max(0, probeDeadlineMonoMs - (await self.monotonicClockMs()))) / 1000.0,
                                perAttemptCap
                            )
                            if retryTimeout < minRetryBudget { break }
                            outcome = try await self.withProbeTimeoutOrNil(seconds: retryTimeout) {
                                try await self.probeRelayInstanceLiveness(
                                    instanceUuid: inst.uuid,
                                    timeoutInterval: retryTimeout,
                                    invalidateVerificationOnOffline: invalidateOnOffline
                                )
                            } ?? .transientFailure
                            if recordProvisional {
                                peerBox.recordProvisional(inst.uuid, outcome)
                            }
                            if outcome != .definitelyOffline { break }
                        }
                    } else if outcome == .transientFailure && verifyEndToEnd {
                        let delaySec = TimeInterval(Self.explicitVerifyRetryDelayNanoseconds) / 1_000_000_000.0
                        let remBefore = TimeInterval(max(0, probeDeadlineMonoMs - (await self.monotonicClockMs()))) / 1000.0
                        if remBefore > delaySec + minTransientRetryBudget {
                            try await Task.sleep(nanoseconds: Self.explicitVerifyRetryDelayNanoseconds)
                            let retryTimeout = min(
                                TimeInterval(max(0, probeDeadlineMonoMs - (await self.monotonicClockMs()))) / 1000.0,
                                perAttemptCap
                            )
                            if retryTimeout >= minTransientRetryBudget {
                                outcome = try await self.withProbeTimeoutOrNil(seconds: retryTimeout) {
                                    try await self.probeRelayInstanceLiveness(
                                        instanceUuid: inst.uuid,
                                        timeoutInterval: retryTimeout,
                                        invalidateVerificationOnOffline: invalidateOnOffline
                                    )
                                } ?? .transientFailure
                                if recordProvisional {
                                    peerBox.recordProvisional(inst.uuid, outcome)
                                }
                            }
                        }
                    }
                    return (inst.uuid, outcome)
                }

                var probeOutcomes: [(String, RelayLivenessOutcome)] = []
                let peerTasks: [Task<Void, Never>] = peerInsts.map { peer in
                    Task {
                        do {
                            let pair = try await probeSingleHost(peer, true)
                            peerBox.record(pair)
                        } catch let authErr as AntigravityRPCError {
                            if case .unauthorized = authErr {
                                peerBox.recordUnauthorized(authErr)
                            } else {
                                peerBox.markSettledWithoutOutcome()
                            }
                        } catch {
                            peerBox.markSettledWithoutOutcome()
                        }
                    }
                }

                if let activeInst {
                    let activeRem = remainingProbeBudgetSeconds()
                    let activePair: (String, RelayLivenessOutcome)
                    if activeRem > 0 {
                        activePair = try await withProbeTimeoutOrNil(seconds: activeRem) {
                            try await probeSingleHost(activeInst, false)
                        } ?? (activeInst.uuid, .transientFailure)
                    } else {
                        activePair = (activeInst.uuid, .transientFailure)
                    }
                    probeOutcomes.append(activePair)

                    if activePair.1 == .alive, let onResolved = onProbeActiveHostResolved {
                        let elapsedActiveMs = max(1, Int(monotonicClockMs() - probeStartMonoMs))
                        await onResolved(
                            HostReachabilityProbeResult(
                                latencyMs: elapsedActiveMs,
                                availableRelayInstances: instances,
                                activeRelayInstance: activeInst,
                                relayTopologyChanged: false,
                                relayMetadataChanged: false,
                                isSelectedHostOnline: true,
                                isCloudReachable: true
                            )
                        )
                    }

                    let peerJoinSeconds: TimeInterval = (activePair.1 == .alive || !allowCrossHostFallback)
                        ? min(remainingProbeBudgetSeconds(), fastJoinCap)
                        : remainingProbeBudgetSeconds()
                    await peerBox.waitUntilAllOrTimeout(seconds: peerJoinSeconds)
                    for task in peerTasks {
                        task.cancel()
                    }
                    if let authErr = peerBox.takeUnauthorizedError() {
                        throw authErr
                    }
                    probeOutcomes.append(contentsOf: peerBox.snapshot())
                } else if !peerTasks.isEmpty {
                    let peerBudget = verifyEndToEnd
                        ? remainingProbeBudgetSeconds()
                        : min(remainingProbeBudgetSeconds(), 1.5)
                    await peerBox.waitUntilAllOrTimeout(seconds: peerBudget)
                    for task in peerTasks {
                        task.cancel()
                    }
                    if let authErr = peerBox.takeUnauthorizedError() {
                        throw authErr
                    }
                    probeOutcomes.append(contentsOf: peerBox.snapshot())
                }

                var failedUuids = Set<String>()
                for (uuid, outcome) in probeOutcomes {
                    switch outcome {
                    case .alive:
                        consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                        liveVerifiedUuids.insert(uuid)
                    case .definitelyOffline:
                        consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                        if !preserveLiveCacheOnOffline || !prevReachableIds.contains(uuid) {
                            lastEndToEndVerifiedAtByUuid.removeValue(forKey: uuid)
                        }
                        failedUuids.insert(uuid)
                        definitelyFailedUuids.insert(uuid)
                        unverifiedProbeUuids.insert(uuid)
                    case .transientFailure:
                        unverifiedProbeUuids.insert(uuid)
                        if prevDisconnectedIds.contains(uuid) {
                            failedUuids.insert(uuid)
                        } else if verifyEndToEnd && !knownLiveIds.contains(uuid) {
                            // Explicit end-to-end verification of a never-verified host failed both initial probe and retry.
                            consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                            if !preserveLiveCacheOnOffline || !prevReachableIds.contains(uuid) {
                                lastEndToEndVerifiedAtByUuid.removeValue(forKey: uuid)
                            }
                            failedUuids.insert(uuid)
                            transientFailedOnlineCandidates.insert(uuid)
                        } else {
                            let nextCount = (consecutiveTransientProbeFailuresByUuid[uuid] ?? 0) + 1
                            if nextCount >= Self.transientProbeOfflineThreshold {
                                consecutiveTransientProbeFailuresByUuid.removeValue(forKey: uuid)
                                if !preserveLiveCacheOnOffline || !prevReachableIds.contains(uuid) {
                                    lastEndToEndVerifiedAtByUuid.removeValue(forKey: uuid)
                                }
                                failedUuids.insert(uuid)
                                transientFailedOnlineCandidates.insert(uuid)
                            } else {
                                consecutiveTransientProbeFailuresByUuid[uuid] = nextCount
                            }
                        }
                    }
                }
                if !failedUuids.isEmpty {
                    let downgradedAllFailed = instances.map { inst in
                        failedUuids.contains(inst.uuid) ? inst.withStatus(.disconnected) : inst
                    }
                    // If zero selectable reachable hosts remain ONLY because previously-online ListInstances
                    // candidates hit transient ProxyCommand timeouts (not definitelyOffline) — including when
                    // cross-host fallback is disabled and an unprobed peer remains CONNECTED in ListInstances —
                    // persist any confirmed-dead zombies without poisoning transiently-failed hosts to
                    // .disconnected, and surface a transient 504.
                    let anyPeerVerifiedAlive = liveVerifiedUuids.contains { $0 != selectedHostUuid }
                        || recentlyVerifiedIds.contains { $0 != selectedHostUuid }
                    let selectedFailedTransientlyWithoutFallback = !allowCrossHostFallback
                        && !anyPeerVerifiedAlive
                        && selectedHostUuid.map { transientFailedOnlineCandidates.contains($0) && !definitelyFailedUuids.contains($0) } == true
                    if (!downgradedAllFailed.contains(where: \.status.isReachable) || selectedFailedTransientlyWithoutFallback)
                        && !transientFailedOnlineCandidates.isEmpty {
                        if !definitelyFailedUuids.isEmpty && !preserveLiveCacheOnOffline {
                            let prunedConfirmedDead = instances.map { inst in
                                definitelyFailedUuids.contains(inst.uuid) ? inst.withStatus(.disconnected) : inst
                            }
                            self.cachedRelayInstances = prunedConfirmedDead
                        }
                        throw AntigravityRPCError.httpError(
                            statusCode: 504,
                            body: "Cloud Relay host probe timed out transiently"
                        )
                    }
                    instances = downgradedAllFailed
                }
            }

            if !instances.isEmpty {
                if preserveLiveCacheOnOffline && !prevReachableByUuid.isEmpty {
                    self.cachedRelayInstances = instances.map { inst in
                        if !inst.status.isReachable, let prevLive = prevReachableByUuid[inst.uuid] {
                            return prevLive
                        }
                        return inst
                    }
                } else {
                    self.cachedRelayInstances = instances
                }
            }

            let reachable = instances.filter(\.status.isReachable)
            if reachable.isEmpty {
                if instances.isEmpty,
                   let directUuid = resolvedInstanceUuid,
                   !directUuid.isEmpty,
                   !Self.isWildcardRelayIdentifier(directUuid),
                   remainingProbeBudgetSeconds() > 0.25 {
                    let directTimeout = min(remainingProbeBudgetSeconds(), 3.0)
                    let directOutcome = try await withProbeTimeoutOrNil(seconds: directTimeout) {
                        try await self.probeRelayInstanceLiveness(
                            instanceUuid: directUuid,
                            timeoutInterval: directTimeout
                        )
                    } ?? .transientFailure
                    if directOutcome == .alive {
                        let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                        return HostReachabilityProbeResult(
                            latencyMs: elapsedMs,
                            availableRelayInstances: cachedRelayInstances,
                            activeRelayInstance: currentActiveRelayInstance(),
                            relayTopologyChanged: false,
                            relayMetadataChanged: false,
                            isSelectedHostOnline: true,
                            isCloudReachable: true
                        )
                    }
                    if directOutcome == .definitelyOffline {
                        self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                            inst.uuid == directUuid ? inst.withStatus(.disconnected) : inst
                        }
                        self.lastEndToEndVerifiedAtByUuid.removeValue(forKey: directUuid)
                        self.consecutiveTransientProbeFailuresByUuid.removeValue(forKey: directUuid)
                    } else if directOutcome == .transientFailure {
                        throw AntigravityRPCError.httpError(
                            statusCode: 504,
                            body: "Cloud Relay host probe timed out transiently"
                        )
                    }
                }
                let cloudReachable: Bool
                if !verifyEndToEnd && isDirectCloudRecentlyVerified(now: start) {
                    cloudReachable = true
                } else if remainingProbeBudgetSeconds() >= 0.3 {
                    let cloudTimeout = min(remainingProbeBudgetSeconds(), 3.0)
                    do {
                        cloudReachable = try await withProbeTimeoutOrNil(seconds: cloudTimeout) {
                            try await self.probeDirectOnePlatformCloudLiveness(timeoutInterval: cloudTimeout)
                        } ?? false
                    } catch let authErr as AntigravityRPCError {
                        if case .unauthorized = authErr {
                            throw authErr
                        }
                        cloudReachable = false
                    } catch is CancellationError {
                        throw CancellationError()
                    } catch {
                        cloudReachable = false
                    }
                } else {
                    cloudReachable = false
                }
                if cloudReachable || preserveLiveCacheOnOffline {
                    let effectiveInstances = instances.isEmpty ? cachedRelayInstances : instances
                    let newNamesByUuid = Dictionary(
                        effectiveInstances.map { ($0.uuid, $0.name) },
                        uniquingKeysWith: { _, latest in latest }
                    )
                    let metadataChanged = (newNamesByUuid != prevNamesByUuid)
                    let offlineTarget = effectiveInstances.first(where: { $0.uuid == prevActiveUuid })
                        ?? effectiveInstances.first(where: { $0.matches(identifier: targetInstanceIdentifier) })
                        ?? effectiveInstances.first
                    let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                    return HostReachabilityProbeResult(
                        latencyMs: elapsedMs,
                        availableRelayInstances: effectiveInstances,
                        activeRelayInstance: offlineTarget,
                        relayTopologyChanged: !prevReachableIds.isEmpty,
                        relayMetadataChanged: metadataChanged,
                        isSelectedHostOnline: false,
                        isCloudReachable: cloudReachable
                    )
                }
                throw AntigravityRPCError.httpError(
                    statusCode: 503,
                    body: "No reachable Antigravity Desktop instances online"
                )
            }

            let newNamesByUuid = Dictionary(
                instances.map { ($0.uuid, $0.name) },
                uniquingKeysWith: { _, latest in latest }
            )
            let metadataChanged = (newNamesByUuid != prevNamesByUuid)

            let isWildcardTarget = Self.isWildcardRelayIdentifier(targetInstanceIdentifier)
            let prevActiveName = instances.first(where: { $0.uuid == prevActiveUuid })?.name
            let familySeed = prevActiveName ?? (isWildcardTarget ? "" : targetInstanceIdentifier)

            let onlineTargetMatch: RelayInstanceInfo? = {
                if let prevActiveUuid,
                   let stillOnline = reachable.first(where: { $0.uuid == prevActiveUuid }) {
                    return stillOnline
                }
                if !isWildcardTarget,
                   let exact = reachable.first(where: { $0.matches(identifier: targetInstanceIdentifier) }) {
                    return exact
                }
                if !familySeed.isEmpty,
                   let sameFamily = reachable.first(where: { $0.sameHostFamily(as: familySeed) }) {
                    return sameFamily
                }
                return nil
            }()

            let verificationStatus: (String) -> (Bool, String?) = { uuid in
                if liveVerifiedUuids.contains(uuid) {
                    return (true, "target_rpc:GetWorkspaceInfos")
                }
                if unverifiedProbeUuids.contains(uuid) {
                    return (false, "unverified")
                }
                if recentlyVerifiedIds.contains(uuid) {
                    return (true, "fresh_evidence")
                }
                return (false, "unverified")
            }

            if let chosen = onlineTargetMatch {
                self.resolvedInstanceUuid = chosen.uuid
                let newReachableIds = Set(reachable.map(\.uuid))
                let topologyChanged = (newReachableIds != prevReachableIds) || (chosen.uuid != prevActiveUuid)
                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                let (chosenVerified, chosenSource) = verificationStatus(chosen.uuid)
                return HostReachabilityProbeResult(
                    latencyMs: elapsedMs,
                    availableRelayInstances: instances,
                    activeRelayInstance: chosen,
                    relayTopologyChanged: topologyChanged,
                    relayMetadataChanged: metadataChanged,
                    isSelectedHostOnline: true,
                    isCloudReachable: true,
                    targetVerified: chosenVerified,
                    targetVerificationSource: chosenSource
                )
            }

            if allowCrossHostFallback || isWildcardTarget {
                let chosen = reachable[0]
                self.resolvedInstanceUuid = chosen.uuid
                let newReachableIds = Set(reachable.map(\.uuid))
                let topologyChanged = (newReachableIds != prevReachableIds) || (chosen.uuid != prevActiveUuid)
                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                let (chosenVerified, chosenSource) = verificationStatus(chosen.uuid)
                return HostReachabilityProbeResult(
                    latencyMs: elapsedMs,
                    availableRelayInstances: instances,
                    activeRelayInstance: chosen,
                    relayTopologyChanged: topologyChanged,
                    relayMetadataChanged: metadataChanged,
                    isSelectedHostOnline: true,
                    isCloudReachable: true,
                    targetVerified: chosenVerified,
                    targetVerificationSource: chosenSource
                )
            }

            // Explicit local device is offline while another Mac is online: report offline WITHOUT hijacking activeHost.
            let offlineTarget = instances.first(where: { $0.uuid == prevActiveUuid })
                ?? instances.first(where: { $0.matches(identifier: targetInstanceIdentifier) })
                ?? (!familySeed.isEmpty ? instances.first(where: { $0.sameHostFamily(as: familySeed) }) : nil)
            let newReachableIds = Set(reachable.map(\.uuid))
            let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            return HostReachabilityProbeResult(
                latencyMs: elapsedMs,
                availableRelayInstances: instances,
                activeRelayInstance: offlineTarget,
                relayTopologyChanged: newReachableIds != prevReachableIds,
                relayMetadataChanged: metadataChanged,
                isSelectedHostOnline: false,
                isCloudReachable: true
            )
        }

        let effectiveTimeout = timeoutInterval ?? 3.0
        _ = try await getWorkspaceInfosOptional(timeoutInterval: effectiveTimeout)
        let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
        return HostReachabilityProbeResult(latencyMs: elapsedMs, isSelectedHostOnline: true, isCloudReachable: true)
    }

    /// Returns all currently reachable Cloud Relay Desktop instances (falling back to the resolved instance).
    public func currentReachableRelayInstances() -> [RelayInstanceInfo] {
        guard channel == .cloudRelay else { return [] }
        let reachable = cachedRelayInstances.filter(\.status.isReachable)
        if !reachable.isEmpty {
            return reachable
        }
        if let uuid = resolvedInstanceUuid,
           !uuid.isEmpty,
           !Self.isWildcardRelayIdentifier(uuid),
           cachedRelayInstances.isEmpty {
            return [RelayInstanceInfo(uuid: uuid, name: targetInstanceIdentifier.isEmpty ? "Mac" : targetInstanceIdentifier, status: .connected)]
        }
        return []
    }

    /// Returns the reachable Cloud Relay instance that most recently served Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) RPCs.
    public func currentPreferredCloudInstanceUuid() -> String? {
        if let pref = preferredCloudInstanceUuid, !pref.isEmpty {
            if cachedRelayInstances.isEmpty
                || cachedRelayInstances.contains(where: { $0.uuid == pref && $0.status.isReachable }) {
                return pref
            }
        }
        return selectReachableRelayUuid(preferred: resolvedInstanceUuid, allowCrossHostFailover: true)
    }

    /// Refreshes `ListInstances` (when on `.cloudRelay`), queries either a specific targeted local host
    /// (`targetInstanceUuid`) or all reachable hosts (`targetInstanceUuid == nil`) in deterministic priority order,
    /// and optionally queries Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects & conversations.
    public func fetchFederatedWorkspacesAndSummaries(
        timeoutInterval: TimeInterval? = nil,
        lightweightPoll: Bool = false,
        skipRelayListRefresh: Bool = false,
        targetInstanceUuid: String? = nil,
        includeLocal: Bool = true,
        includeCloud: Bool = true,
        includeJetboxSnapshot: Bool = true,
        prewarmedCloudTask: Task<(
            projects: (projects: [ProjectWorkspace], warmingUp: Bool),
            summaries: (summaries: [CascadeSummary], succeeded: Bool)
        ), Never>? = nil,
        isInitialHandshake: Bool = false
    ) async throws -> (
        workspaces: [WorkspaceInfo],
        summaries: [CascadeSummary],
        cloudProjects: [ProjectWorkspace],
        cloudWarmingUp: Bool,
        availableRelayInstances: [RelayInstanceInfo],
        succeededInstanceUuids: Set<String>,
        authoritativeSummaryInstanceUuids: Set<String>,
        cloudSucceeded: Bool
    ) {
        if channel == .cloudRelay && !skipRelayListRefresh {
            if let refreshedRaw = try? await listRelayInstances(timeoutInterval: timeoutInterval), !refreshedRaw.isEmpty {
                let refreshed = self.applyHealthCooldowns(to: refreshedRaw, respectDeadCooldown: targetInstanceUuid == nil)
                self.cachedRelayInstances = refreshed
                if let currentUuid = resolvedInstanceUuid,
                   !refreshed.contains(where: { $0.uuid == currentUuid && $0.status.isReachable }) {
                    let familySeed = refreshed.first(where: { $0.uuid == currentUuid })?.name ?? targetInstanceIdentifier
                    if !Self.isWildcardRelayIdentifier(familySeed),
                       let sameFamilyOnline = refreshed.first(where: { $0.status.isReachable && $0.sameHostFamily(as: familySeed) }) {
                        self.resolvedInstanceUuid = sameFamilyOnline.uuid
                    } else if Self.isWildcardRelayIdentifier(targetInstanceIdentifier),
                              let fallback = refreshed.first(where: { $0.status.isReachable }) {
                        self.resolvedInstanceUuid = fallback.uuid
                    }
                }
            }
        }

        let preferredUuid = (targetInstanceUuid?.isEmpty == false) ? targetInstanceUuid : resolvedInstanceUuid

        let reachableInstances: [RelayInstanceInfo] = {
            guard channel == .cloudRelay else { return [] }
            let raw = currentReachableRelayInstances()
            let now = Date()
            return raw
                .filter { inst in
                    if let targetUuid = targetInstanceUuid, inst.uuid == targetUuid { return true }
                    if let preferredUuid, inst.uuid == preferredUuid { return !isRelayInstanceInDeadCooldown(inst.uuid, now: now) }
                    return !isRelayInstanceInDeadCooldown(inst.uuid, now: now)
                        && !isRelayInstanceInTimeoutCooldown(inst.uuid, now: now)
                }
                .sorted { lhs, rhs in
                    if let preferredUuid {
                        if lhs.uuid == preferredUuid && rhs.uuid != preferredUuid { return true }
                        if rhs.uuid == preferredUuid && lhs.uuid != preferredUuid { return false }
                    }
                    return lhs.uuid < rhs.uuid
                }
        }()

        let localInstancesToQuery: [RelayInstanceInfo] = {
            guard channel == .cloudRelay, includeLocal else { return [] }
            if let targetUuid = targetInstanceUuid, !targetUuid.isEmpty {
                if let exact = reachableInstances.first(where: { $0.uuid == targetUuid }) {
                    return [exact]
                }
                let familySeed = cachedRelayInstances.first(where: { $0.uuid == targetUuid })?.name ?? targetInstanceIdentifier
                if !Self.isWildcardRelayIdentifier(familySeed),
                   let sameFamily = reachableInstances.first(where: { $0.sameHostFamily(as: familySeed) }) {
                    return [sameFamily]
                }
                return []
            }
            return reachableInstances
        }()

        let boundedRelayCallTimeout: TimeInterval? = (channel == .cloudRelay)
            ? min(timeoutInterval ?? 8.0, 8.0)
            : timeoutInterval
        let secondaryPeerHandshakeTimeout: TimeInterval = min(boundedRelayCallTimeout ?? 2.5, 2.5)
        let boundedTrajectoriesTimeout: TimeInterval? = (channel == .cloudRelay)
            ? min(timeoutInterval ?? 9.0, 9.0)
            : timeoutInterval
        let cloudProjectsTimeout: TimeInterval? = isInitialHandshake
            ? min(boundedRelayCallTimeout ?? 3.5, 3.5)
            : boundedRelayCallTimeout
        let cloudSummariesTimeout: TimeInterval? = isInitialHandshake
            ? min(boundedRelayCallTimeout ?? 4.0, 4.0)
            : boundedRelayCallTimeout
        let cloudMaxRetries = isInitialHandshake ? 0 : 3
        let allowCloudDesktopFallback = shouldFallbackCloudToDesktopRelay()

        // 1. Kick off Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects fetch concurrently
        //    (reusing any `t=0` prewarmed Direct OnePlatform task launched alongside `ListInstances`).
        let cachedCloudValues = Array(cachedCloudProjectsById.values)
        let shouldQueryCloudProjects = includeCloud && !(lightweightPoll && !cachedCloudValues.isEmpty)
        async let cloudProjectsTask: (projects: [ProjectWorkspace], warmingUp: Bool) = {
            guard shouldQueryCloudProjects else { return (cachedCloudValues, false) }
            if let prewarmedCloudTask {
                let prewarmed = await prewarmedCloudTask.value
                if !prewarmed.projects.projects.isEmpty || reachableInstances.isEmpty || !allowCloudDesktopFallback {
                    return prewarmed.projects
                }
            }
            return await self.fetchCloudProjects(
                candidateInstances: reachableInstances,
                timeoutInterval: cloudProjectsTimeout,
                maxRetries: cloudMaxRetries
            )
        }()

        var mergedWorkspacesByKey: [String: WorkspaceInfo] = [:]
        var mergedSummariesById: [String: CascadeSummary] = [:]
        var succeededInstanceUuids = Set<String>()
        var authoritativeSummaryInstanceUuids = Set<String>()
        var trajectorySucceededInstanceUuids = Set<String>()
        var cloudSucceeded = false
        let cloudProjectOutcome: (projects: [ProjectWorkspace], warmingUp: Bool)

        if channel == .cloudRelay {
            var anyInstanceSucceeded = false

            // Order Cloud candidate instances with the instance that served Cloud projects first
            let preferredCloudUuid = self.preferredCloudInstanceUuid
            let orderedCloudCandidates: [RelayInstanceInfo] = {
                guard let preferredCloudUuid,
                      let prefInst = reachableInstances.first(where: { $0.uuid == preferredCloudUuid }) else {
                    return reachableInstances
                }
                return [prefInst] + reachableInstances.filter { $0.uuid != preferredCloudUuid }
            }()

            // Run Cloud (`BACKEND_TYPE_REMOTE_AICODE`) summary fetch concurrently when requested
            // (including when all Mac mini instances are offline, via 1-hop Direct OnePlatform `ListConversations`).
            let shouldFetchCloud = includeCloud && (!orderedCloudCandidates.isEmpty || !directOnePlatformCloudUnsupported)
            async let cloudOutcomeTask: (summaries: [CascadeSummary], succeeded: Bool) = {
                guard shouldFetchCloud else { return ([], false) }
                if let prewarmedCloudTask {
                    let prewarmed = await prewarmedCloudTask.value
                    if prewarmed.summaries.succeeded || orderedCloudCandidates.isEmpty || !allowCloudDesktopFallback {
                        return prewarmed.summaries
                    }
                }
                return await self.fetchCloudSummariesAcrossInstances(
                    candidates: orderedCloudCandidates,
                    timeoutInterval: cloudSummariesTimeout,
                    includeJetboxSnapshot: includeJetboxSnapshot,
                    lightweightPoll: lightweightPoll,
                    maxRetries: cloudMaxRetries
                )
            }()

            struct LocalFetchEntry: Sendable {
                let ok: Bool
                let trajOk: Bool
                let hasAuthoritativeSummaries: Bool
                let ws: [WorkspaceInfo]
                let mem: [CascadeSummary]
                let jb: [CascadeSummary]
                let isDefinitelyUnregistered: Bool
                let unauthorizedError: AntigravityRPCError?
            }

            let primaryLocalUuid = preferredUuid ?? localInstancesToQuery.first?.uuid
            var resultsByUuid: [String: LocalFetchEntry] = [:]
            if !localInstancesToQuery.isEmpty {
                await withTaskGroup(of: (String, LocalFetchEntry).self) { group in
                    for inst in localInstancesToQuery {
                        let isPrimaryTarget = (inst.uuid == primaryLocalUuid) || localInstancesToQuery.count <= 1
                        let instTimeout: TimeInterval? = (isInitialHandshake && !isPrimaryTarget)
                            ? secondaryPeerHandshakeTimeout
                            : boundedRelayCallTimeout
                        let instTrajectoriesTimeout: TimeInterval? = (isInitialHandshake && !isPrimaryTarget)
                            ? secondaryPeerHandshakeTimeout
                            : boundedTrajectoriesTimeout
                        let instJetboxTimeout: TimeInterval = max(3.0, min(instTrajectoriesTimeout ?? 5.0, 5.0))
                        let shouldFetchLocalJetbox = includeJetboxSnapshot
                        group.addTask {
                            async let wsOutcomeTask = self.fetchWorkspaceInfosOutcome(
                                instanceUuidOverride: inst.uuid,
                                originHostName: inst.name,
                                timeoutInterval: instTimeout,
                                allowTimeoutPoolResetRetry: !isInitialHandshake
                            )
                            async let memTask = self.fetchTrajectoriesResult(
                                instanceUuidOverride: inst.uuid,
                                originHostName: inst.name,
                                timeoutInterval: instTrajectoriesTimeout,
                                allowTimeoutPoolResetRetry: !isInitialHandshake
                            )
                            async let jbLocalTask: JetboxSnapshotOutcome = shouldFetchLocalJetbox
                                ? self.fetchJetboxSummariesSnapshotOutcome(
                                    cloud: false,
                                    instanceUuidOverride: inst.uuid,
                                    originHostName: inst.name,
                                    snapshotTimeout: instJetboxTimeout
                                )
                                : JetboxSnapshotOutcome(summaries: [], status: .skipped)

                            let wsOutcome = await wsOutcomeTask
                            let memOutcome = await memTask
                            let jbOutcome = await jbLocalTask
                            let jbLocal = jbOutcome.summaries
                            let memList: [CascadeSummary]
                            let memOk: Bool
                            let memUnregistered: Bool
                            let memAuthError: AntigravityRPCError?
                            switch memOutcome {
                            case .success(let list):
                                memList = list
                                memOk = true
                                memUnregistered = false
                                memAuthError = nil
                            case .failure(let err):
                                memList = []
                                memOk = false
                                memUnregistered = ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err)
                                if let rpcErr = err as? AntigravityRPCError, case .unauthorized = rpcErr {
                                    memAuthError = rpcErr
                                } else {
                                    memAuthError = nil
                                }
                            }
                            let hasAuthoritativeSummaries = Self.isAuthoritativeLocalSummarySync(
                                trajSucceeded: memOk,
                                trajIsEmpty: memList.isEmpty,
                                jbOutcome: jbOutcome
                            )
                            let instOk = wsOutcome.ok || memOk || !jbLocal.isEmpty
                            let entry = LocalFetchEntry(
                                ok: instOk,
                                trajOk: memOk,
                                hasAuthoritativeSummaries: hasAuthoritativeSummaries,
                                ws: wsOutcome.ws,
                                mem: memList,
                                jb: jbLocal,
                                isDefinitelyUnregistered: wsOutcome.isDefinitelyUnregistered || memUnregistered,
                                unauthorizedError: wsOutcome.unauthorizedError ?? memAuthError
                            )
                            return (inst.uuid, entry)
                        }
                    }

                    for await (instUuid, entry) in group {
                        resultsByUuid[instUuid] = entry
                    }
                }
            }

            cloudProjectOutcome = await cloudProjectsTask
            let cloudProjects = cloudProjectOutcome.projects
            if includeCloud {
                for cp in cloudProjects {
                    let wsKey = "cloud|\(cp.workspaceUri)"
                    mergedWorkspacesByKey[wsKey] = WorkspaceInfo(
                        workspaceUri: cp.workspaceUri,
                        displayName: cp.name,
                        activeBranch: cp.activeBranch,
                        isCloud: true,
                        originInstanceUuid: cp.originInstanceUuid,
                        originHostName: "Antigravity"
                    )
                }
            }

            let cloudOutcome = await cloudOutcomeTask
            let updatedCloudProjects = self.cachedCloudProjectsById

            var firstAuthError: AntigravityRPCError? = nil
            if !localInstancesToQuery.isEmpty {
                // Merge in deterministic priority order (`preferredUuid` first) so shared-disk windows on the same Mac
                // never randomly steal `originInstanceUuid` from the active host.
                var definitelyOfflineUuids = Set<String>()
                var transientFailedUuids = Set<String>()
                for inst in localInstancesToQuery {
                    guard let entry = resultsByUuid[inst.uuid] else { continue }
                    if firstAuthError == nil, let authErr = entry.unauthorizedError {
                        firstAuthError = authErr
                    }
                    if entry.ok {
                        anyInstanceSucceeded = true
                        succeededInstanceUuids.insert(inst.uuid)
                        if entry.trajOk || entry.hasAuthoritativeSummaries {
                            trajectorySucceededInstanceUuids.insert(inst.uuid)
                        }
                        if entry.hasAuthoritativeSummaries {
                            authoritativeSummaryInstanceUuids.insert(inst.uuid)
                        }
                    } else {
                        let alreadyMarkedOffline = self.cachedRelayInstances.contains {
                            $0.uuid == inst.uuid && !$0.status.isReachable
                        }
                        if entry.isDefinitelyUnregistered || alreadyMarkedOffline {
                            definitelyOfflineUuids.insert(inst.uuid)
                        } else {
                            transientFailedUuids.insert(inst.uuid)
                        }
                    }
                    for ws in entry.ws {
                        let wsKey = "\(ws.isCloud ? "cloud" : (ws.originInstanceUuid ?? inst.uuid))|\(ws.workspaceUri)"
                        if mergedWorkspacesByKey[wsKey] == nil {
                            mergedWorkspacesByKey[wsKey] = ws
                        }
                    }
                    for s in entry.mem + entry.jb {
                        Self.mergeSummaryEntry(
                            s,
                            into: &mergedSummariesById,
                            cloudProjectsById: updatedCloudProjects,
                            preferredInstanceUuid: preferredUuid
                        )
                    }
                }
                if !definitelyOfflineUuids.isEmpty {
                    for uuid in definitelyOfflineUuids {
                        self.markRelayInstanceDead(uuid, reasonIsUnregistered: true)
                    }
                }
                for uuid in transientFailedUuids {
                    self.markRelayInstanceDead(uuid, reasonIsUnregistered: false)
                }
            }

            if includeCloud && (cloudOutcome.succeeded || !cloudOutcome.summaries.isEmpty) {
                cloudSucceeded = true
                if !cloudOutcome.summaries.isEmpty {
                    anyInstanceSucceeded = true
                    for s in cloudOutcome.summaries {
                        Self.mergeSummaryEntry(
                            s,
                            into: &mergedSummariesById,
                            cloudProjectsById: updatedCloudProjects,
                            preferredInstanceUuid: preferredUuid
                        )
                    }
                }
            }

            if !anyInstanceSucceeded && cloudOutcome.summaries.isEmpty && cloudProjects.isEmpty, let firstAuthError {
                throw firstAuthError
            }

            if !isInitialHandshake && targetInstanceUuid == nil && includeLocal && !anyInstanceSucceeded && cloudProjects.isEmpty && !reachableInstances.isEmpty {
                let ws = try await getWorkspaceInfosOptional(timeoutInterval: timeoutInterval)
                let sums = try await getAllCascadeTrajectories(timeoutInterval: timeoutInterval)
                if let fallbackUuid = resolvedInstanceUuid {
                    succeededInstanceUuids.insert(fallbackUuid)
                    authoritativeSummaryInstanceUuids.insert(fallbackUuid)
                }
                for w in ws {
                    let wsKey = "\(w.isCloud ? "cloud" : (w.originInstanceUuid ?? "local"))|\(w.workspaceUri)"
                    mergedWorkspacesByKey[wsKey] = w
                }
                for s in sums {
                    Self.mergeSummaryEntry(
                        s,
                        into: &mergedSummariesById,
                        cloudProjectsById: updatedCloudProjects,
                        preferredInstanceUuid: preferredUuid
                    )
                }
            }
        } else {
            // Direct LAN / Companion / Mock server mode
            async let workspacesTask = getWorkspaceInfosOptional(timeoutInterval: timeoutInterval)
            async let summariesTask = getAllCascadeTrajectories(timeoutInterval: timeoutInterval)
            let directJetboxTimeout = max(2.5, min(timeoutInterval ?? 4.0, 4.0))
            async let localJetboxTask: JetboxSnapshotOutcome = includeJetboxSnapshot
                ? self.fetchJetboxSummariesSnapshotOutcome(
                    cloud: false,
                    snapshotTimeout: directJetboxTimeout
                )
                : JetboxSnapshotOutcome(summaries: [], status: .skipped)
            async let cloudSummariesTask: [CascadeSummary] = (includeCloud && includeJetboxSnapshot)
                ? self.fetchJetboxSummariesSnapshot(
                    cloud: true,
                    originHostName: "Antigravity",
                    snapshotTimeout: 1.5
                )
                : []
            let workspaces = try await workspacesTask
            let summaries = try await summariesTask
            let localJetboxOutcome = await localJetboxTask
            let directId = resolvedInstanceUuid ?? targetInstanceIdentifier
            let directAuthoritative = Self.isAuthoritativeLocalSummarySync(
                trajSucceeded: true,
                trajIsEmpty: summaries.isEmpty,
                jbOutcome: localJetboxOutcome
            )
            if !directId.isEmpty {
                succeededInstanceUuids.insert(directId)
                trajectorySucceededInstanceUuids.insert(directId)
                if directAuthoritative {
                    authoritativeSummaryInstanceUuids.insert(directId)
                }
            }
            cloudProjectOutcome = await cloudProjectsTask
            let cloudProjects = cloudProjectOutcome.projects
            if includeCloud {
                for cp in cloudProjects {
                    let wsKey = "cloud|\(cp.workspaceUri)"
                    mergedWorkspacesByKey[wsKey] = WorkspaceInfo(
                        workspaceUri: cp.workspaceUri,
                        displayName: cp.name,
                        activeBranch: cp.activeBranch,
                        isCloud: true,
                        originInstanceUuid: cp.originInstanceUuid,
                        originHostName: "Antigravity"
                    )
                }
            }
            let cloudSummaries = await cloudSummariesTask
            cloudSucceeded = includeCloud && (!cloudSummaries.isEmpty || summaries.contains(where: \.isCloud))
            let cloudProjectsSnapshot = self.cachedCloudProjectsById
            for w in workspaces {
                let wsKey = "\(w.isCloud ? "cloud" : "direct")|\(w.workspaceUri)"
                if mergedWorkspacesByKey[wsKey] == nil {
                    mergedWorkspacesByKey[wsKey] = w
                }
            }
            for s in summaries + localJetboxOutcome.summaries + cloudSummaries {
                Self.mergeSummaryEntry(
                    s,
                    into: &mergedSummariesById,
                    cloudProjectsById: cloudProjectsSnapshot,
                    preferredInstanceUuid: preferredUuid
                )
            }
        }
        self.lastTrajectorySucceededInstanceUuids = trajectorySucceededInstanceUuids
        let cloudProjects = cloudProjectOutcome.projects

        knownViewTimeTrackedBuckets = Self.reconcileBatchUnreadStates(
            &mergedSummariesById,
            knownTrackedBuckets: knownViewTimeTrackedBuckets
        )

        let sortedSummaries = mergedSummariesById.values.sorted { lhs, rhs in
            if lhs.updatedAt != rhs.updatedAt {
                return lhs.updatedAt > rhs.updatedAt
            }
            return lhs.cascadeId < rhs.cascadeId
        }
        let sortedWorkspaces = Array(mergedWorkspacesByKey.values).sorted { $0.displayName < $1.displayName }
        recordObservedLocalProjects(workspaces: sortedWorkspaces, summaries: sortedSummaries)
        let enrichedWorkspaces = enrichLocalWorkspacesFromCache(sortedWorkspaces)
        return (
            enrichedWorkspaces,
            sortedSummaries,
            cloudProjects,
            cloudProjectOutcome.warmingUp,
            cachedRelayInstances,
            succeededInstanceUuids,
            authoritativeSummaryInstanceUuids,
            cloudSucceeded
        )
    }

    private func fetchWorkspaceInfosOutcome(
        instanceUuidOverride: String?,
        originHostName: String?,
        timeoutInterval: TimeInterval?,
        allowTimeoutPoolResetRetry: Bool = true
    ) async -> (ok: Bool, ws: [WorkspaceInfo], isDefinitelyUnregistered: Bool, unauthorizedError: AntigravityRPCError?) {
        do {
            let ws = try await getWorkspaceInfosInternal(
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                timeoutInterval: timeoutInterval,
                allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry
            )
            return (true, ws, false, nil)
        } catch let err as AntigravityRPCError {
            if case .unauthorized = err {
                return (false, [], false, err)
            }
            if case .httpError(let code, let body) = err {
                if ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: code, body: body) {
                    return (false, [], true, nil)
                }
                if [404, 405, 415, 501].contains(code) {
                    return (true, [], false, nil)
                }
            }
            return (false, [], false, nil)
        } catch {
            return (false, [], false, nil)
        }
    }

    /// Refreshes workspaces & conversation summaries scoped to a single `AgentsHostFilterScope` target:
    /// - `.localHost(id, name)`: queries ONLY that specific Mac/PC (`allowCrossHostFailover: false`) and reconciles its live reachability.
    /// - `.antigravityCloud`: queries ONLY Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) projects & sessions.
    /// - `.allHosts`: runs full multi-host + Cloud federation and reports exactly which local hosts succeeded.
    public func fetchScopedWorkspacesAndSummaries(
        target: AgentsHostFilterScope,
        timeoutInterval: TimeInterval? = nil,
        lightweightPoll: Bool = false,
        skipRelayListRefresh: Bool = false
    ) async throws -> ScopedWorkspaceSyncResult {
        let start = Date()
        switch target {
        case .allHosts:
            let federated = try await fetchFederatedWorkspacesAndSummaries(
                timeoutInterval: timeoutInterval,
                lightweightPoll: lightweightPoll,
                skipRelayListRefresh: skipRelayListRefresh,
                targetInstanceUuid: nil,
                includeLocal: true,
                includeCloud: true
            )
            let refreshedNames = Set(
                federated.availableRelayInstances
                    .filter { federated.succeededInstanceUuids.contains($0.uuid) }
                    .map(\.name)
            )
            let authoritativeNames = Set(
                federated.availableRelayInstances
                    .filter { federated.authoritativeSummaryInstanceUuids.contains($0.uuid) }
                    .map(\.name)
            )
            let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            let anyTargetReachable = (channel != .cloudRelay)
                || !federated.succeededInstanceUuids.isEmpty
                || federated.cloudSucceeded
            return ScopedWorkspaceSyncResult(
                workspaces: federated.workspaces,
                summaries: federated.summaries,
                cloudProjects: federated.cloudProjects,
                cloudWarmingUp: federated.cloudWarmingUp,
                relayInstances: federated.availableRelayInstances,
                refreshedLocalHostUuids: federated.succeededInstanceUuids,
                refreshedLocalHostNames: refreshedNames,
                refreshedCloud: federated.cloudSucceeded,
                targetReachable: anyTargetReachable,
                latencyMs: elapsedMs,
                hasMoreCloudPages: federated.cloudSucceeded && hasMoreCloudPagesInLatestSync(),
                authoritativeSummaryLocalHostUuids: federated.authoritativeSummaryInstanceUuids,
                authoritativeSummaryLocalHostNames: authoritativeNames
            )

        case .antigravityCloud:
            let federated = try await fetchFederatedWorkspacesAndSummaries(
                timeoutInterval: timeoutInterval,
                lightweightPoll: lightweightPoll,
                skipRelayListRefresh: skipRelayListRefresh,
                targetInstanceUuid: nil,
                includeLocal: false,
                includeCloud: true
            )
            let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
            return ScopedWorkspaceSyncResult(
                workspaces: federated.workspaces,
                summaries: federated.summaries,
                cloudProjects: federated.cloudProjects,
                cloudWarmingUp: federated.cloudWarmingUp,
                relayInstances: federated.availableRelayInstances,
                refreshedLocalHostUuids: [],
                refreshedLocalHostNames: [],
                refreshedCloud: federated.cloudSucceeded,
                targetReachable: federated.cloudSucceeded,
                latencyMs: elapsedMs,
                hasMoreCloudPages: federated.cloudSucceeded && hasMoreCloudPagesInLatestSync()
            )

        case .localHost(let requestedId, let requestedName):
            if channel == .cloudRelay {
                if !skipRelayListRefresh {
                    if let refreshed = try? await listRelayInstances(timeoutInterval: min(timeoutInterval ?? 8.0, 8.0)),
                       !refreshed.isEmpty {
                        self.cachedRelayInstances = refreshed
                    }
                }
                let matchedInst = cachedRelayInstances.first(where: { $0.uuid == requestedId })
                    ?? cachedRelayInstances.first(where: { $0.name == requestedName })
                let resolvedUuid = matchedInst?.uuid ?? requestedId
                let resolvedName = matchedInst?.name ?? requestedName
                let perHostTimeout = min(timeoutInterval ?? 8.0, 8.0)

                var instOk = false
                var definitelyUnregistered = false
                var authError: AntigravityRPCError? = nil
                let wsList: [WorkspaceInfo]
                do {
                    wsList = try await getWorkspaceInfos(
                        instanceUuidOverride: resolvedUuid,
                        originHostName: resolvedName,
                        timeoutInterval: perHostTimeout
                    )
                    instOk = true
                } catch let err as AntigravityRPCError {
                    if case .unauthorized = err {
                        authError = err
                    } else if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err) {
                        definitelyUnregistered = true
                    } else if case .httpError(let code, _) = err, [404, 405, 415, 501].contains(code) {
                        instOk = true
                    }
                    wsList = []
                } catch {
                    wsList = []
                }

                if let authError {
                    throw authError
                }

                async let memTask = self.fetchTrajectoriesResult(
                    instanceUuidOverride: resolvedUuid,
                    originHostName: resolvedName,
                    timeoutInterval: perHostTimeout
                )
                async let jbLocalTask = self.fetchJetboxSummariesSnapshotOutcome(
                    cloud: false,
                    instanceUuidOverride: resolvedUuid,
                    originHostName: resolvedName,
                    snapshotTimeout: max(3.0, min(perHostTimeout, 5.0))
                )

                let memOutcome = await memTask
                let jbOutcome = await jbLocalTask
                let jbLocal = jbOutcome.summaries
                let memList: [CascadeSummary]
                let memOk: Bool
                switch memOutcome {
                case .success(let list):
                    memList = list
                    memOk = true
                    instOk = true
                case .failure(let err):
                    if case AntigravityRPCError.unauthorized = err {
                        throw err
                    }
                    if ProtocolCompatibilityEngine.isInstanceNotRegisteredError(err) {
                        definitelyUnregistered = true
                    }
                    memList = []
                    memOk = false
                }
                let hasAuthoritativeSummaries = Self.isAuthoritativeLocalSummarySync(
                    trajSucceeded: memOk,
                    trajIsEmpty: memList.isEmpty,
                    jbOutcome: jbOutcome
                )
                if !jbLocal.isEmpty {
                    instOk = true
                }

                if instOk {
                    self.consecutiveTransientProbeFailuresByUuid.removeValue(forKey: resolvedUuid)
                    if !cachedRelayInstances.isEmpty {
                        self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                            guard inst.uuid == resolvedUuid else { return inst }
                            return inst.status.isReachable ? inst : inst.withStatus(.connected)
                        }
                    }
                } else {
                    self.lastEndToEndVerifiedAtByUuid.removeValue(forKey: resolvedUuid)
                    if definitelyUnregistered {
                        self.consecutiveTransientProbeFailuresByUuid.removeValue(forKey: resolvedUuid)
                        if !cachedRelayInstances.isEmpty {
                            self.cachedRelayInstances = self.cachedRelayInstances.map { inst in
                                guard inst.uuid == resolvedUuid else { return inst }
                                return inst.status.isReachable ? inst.withStatus(.disconnected) : inst
                            }
                        }
                    }
                }

                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                guard instOk else {
                    return ScopedWorkspaceSyncResult(
                        workspaces: [],
                        summaries: [],
                        cloudProjects: [],
                        cloudWarmingUp: false,
                        relayInstances: cachedRelayInstances,
                        refreshedLocalHostUuids: [],
                        refreshedLocalHostNames: [],
                        refreshedCloud: false,
                        targetReachable: false,
                        latencyMs: elapsedMs
                    )
                }

                var mergedWorkspacesByKey: [String: WorkspaceInfo] = [:]
                for ws in wsList where !ws.isCloud {
                    let key = "\(ws.originInstanceUuid ?? resolvedUuid)|\(ws.workspaceUri)"
                    if mergedWorkspacesByKey[key] == nil {
                        mergedWorkspacesByKey[key] = ws
                    }
                }
                var mergedSummariesById: [String: CascadeSummary] = [:]
                let cloudProjectsSnapshot = self.cachedCloudProjectsById
                for s in (memList + jbLocal) where !s.isCloud {
                    Self.mergeSummaryEntry(
                        s,
                        into: &mergedSummariesById,
                        cloudProjectsById: cloudProjectsSnapshot,
                        preferredInstanceUuid: resolvedUuid
                    )
                }
                knownViewTimeTrackedBuckets = Self.reconcileBatchUnreadStates(
                    &mergedSummariesById,
                    knownTrackedBuckets: knownViewTimeTrackedBuckets
                )
                let sortedSummaries = mergedSummariesById.values.sorted { lhs, rhs in
                    if lhs.updatedAt != rhs.updatedAt { return lhs.updatedAt > rhs.updatedAt }
                    return lhs.cascadeId < rhs.cascadeId
                }
                let sortedWorkspaces = Array(mergedWorkspacesByKey.values).sorted { $0.displayName < $1.displayName }
                return ScopedWorkspaceSyncResult(
                    workspaces: sortedWorkspaces,
                    summaries: sortedSummaries,
                    cloudProjects: [],
                    cloudWarmingUp: false,
                    relayInstances: cachedRelayInstances,
                    refreshedLocalHostUuids: [resolvedUuid],
                    refreshedLocalHostNames: [resolvedName],
                    refreshedCloud: false,
                    targetReachable: true,
                    latencyMs: elapsedMs,
                    authoritativeSummaryLocalHostUuids: hasAuthoritativeSummaries ? [resolvedUuid] : [],
                    authoritativeSummaryLocalHostNames: hasAuthoritativeSummaries ? [resolvedName] : []
                )
            } else {
                let federated = try await fetchFederatedWorkspacesAndSummaries(
                    timeoutInterval: timeoutInterval,
                    lightweightPoll: lightweightPoll,
                    skipRelayListRefresh: true,
                    targetInstanceUuid: requestedId,
                    includeLocal: true,
                    includeCloud: false
                )
                let elapsedMs = max(1, Int(Date().timeIntervalSince(start) * 1000.0))
                return ScopedWorkspaceSyncResult(
                    workspaces: federated.workspaces.filter { !$0.isCloud },
                    summaries: federated.summaries.filter { !$0.isCloud },
                    cloudProjects: [],
                    cloudWarmingUp: false,
                    relayInstances: federated.availableRelayInstances,
                    refreshedLocalHostUuids: [requestedId],
                    refreshedLocalHostNames: [requestedName],
                    refreshedCloud: false,
                    targetReachable: true,
                    latencyMs: elapsedMs
                )
            }
        }
    }

    internal func fetchTrajectoriesResult(
        instanceUuidOverride: String?,
        originHostName: String?,
        timeoutInterval: TimeInterval?,
        allowTimeoutPoolResetRetry: Bool = true
    ) async -> Result<[CascadeSummary], Error> {
        do {
            let list = try await getAllCascadeTrajectoriesInternal(
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                timeoutInterval: timeoutInterval,
                allowTimeoutPoolResetRetry: allowTimeoutPoolResetRetry
            )
            return .success(list)
        } catch {
            return .failure(error)
        }
    }

    public func hasPendingCloudConversationsPage() -> Bool {
        pendingCloudNextPageToken?.isEmpty == false
    }

    public func hasMoreCloudPagesInLatestSync() -> Bool {
        hasPendingCloudConversationsPage() || lastCloudListHadMorePages
    }

    /// Asynchronously backfills the next page of Cloud conversations (`boq-jetski` `backfillWalk`)
    /// without blocking initial handshake or foreground pull-to-refresh.
    public func fetchNextCloudConversationsPageIfAvailable(pageSize: Int = 100) async -> [CascadeSummary] {
        guard channel == .cloudRelay,
              !directOnePlatformCloudUnsupported,
              let token = pendingCloudNextPageToken,
              !token.isEmpty else {
            return []
        }
        pendingCloudNextPageToken = nil
        let cloudProjectsSnapshot = self.cachedCloudProjectsById
        let reqBody = ProtobufStepCodec.encodeListConversationsRequest(
            pageSize: pageSize,
            pageToken: token
        )
        do {
            let res = try await callDirectOnePlatformUnary(
                rpcMethod: "ListConversations",
                requestBody: reqBody,
                timeoutInterval: 12.0
            )
            guard case let .ok(payload) = res else { return [] }
            let decoded = ProtobufStepCodec.decodeListConversationsResponse(
                payload,
                cloudProjectsById: cloudProjectsSnapshot
            )
            var combined: [String: CascadeSummary] = [:]
            for s in decoded.summaries {
                recordQualifiedCloudConversationId(s.cascadeId)
                Self.mergeSummaryEntry(s, into: &combined, cloudProjectsById: cloudProjectsSnapshot)
            }
            pendingCloudNextPageToken = decoded.nextPageToken.isEmpty ? nil : decoded.nextPageToken
            lastCloudListHadMorePages = !decoded.nextPageToken.isEmpty
            knownViewTimeTrackedBuckets = Self.reconcileBatchUnreadStates(
                &combined,
                knownTrackedBuckets: knownViewTimeTrackedBuckets
            )
            return Array(combined.values)
        } catch {
            return []
        }
    }

    internal func fetchCloudSummariesAcrossInstances(
        candidates: [RelayInstanceInfo],
        timeoutInterval: TimeInterval?,
        includeJetboxSnapshot: Bool = true,
        lightweightPoll: Bool = false,
        allowApiKeyRefresh: Bool = true,
        maxRetries: Int = 3
    ) async -> (summaries: [CascadeSummary], succeeded: Bool) {
        let cloudProjectsSnapshot = self.cachedCloudProjectsById

        // Direct OnePlatform 1-hop `ListConversations` (`aicode.clients6.google.com`, `_.sVb` parity):
        // fetches 1 single page (`pageSize = 50` initial / `20` poll) for ~1.8s first paint and saves
        // `nextPageToken` for non-blocking background backfill, working even when all Desktop Macs are offline.
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let callTimeout = timeoutInterval ?? 20.0
            let pageSize = lightweightPoll ? 20 : 50
            var combined: [String: CascadeSummary] = [:]
            var succeededDirect = false
            var fallbackReason = ""
            var hasMorePages = false

            let reqBody = ProtobufStepCodec.encodeListConversationsRequest(
                pageSize: pageSize,
                pageToken: nil
            )
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListConversations",
                    requestBody: reqBody,
                    timeoutInterval: callTimeout,
                    maxRetries: maxRetries,
                    allowApiKeyRefresh: allowApiKeyRefresh
                )
                switch res {
                case .ok(let payload):
                    let decoded = ProtobufStepCodec.decodeListConversationsResponse(
                        payload,
                        cloudProjectsById: cloudProjectsSnapshot
                    )
                    succeededDirect = true
                    hasMorePages = !decoded.nextPageToken.isEmpty
                    lastCloudListHadMorePages = hasMorePages
                    if !lightweightPoll {
                        pendingCloudNextPageToken = decoded.nextPageToken.isEmpty ? nil : decoded.nextPageToken
                    }
                    for s in decoded.summaries {
                        recordQualifiedCloudConversationId(s.cascadeId, fromDirectCloud: true)
                        Self.mergeSummaryEntry(s, into: &combined, cloudProjectsById: cloudProjectsSnapshot)
                    }
                case .notFound(let detail):
                    fallbackReason = detail
                case .unavailable(let reason):
                    fallbackReason = reason
                }
            } catch is CancellationError {
                fallbackReason = "cancelled"
            } catch {
                fallbackReason = String(error.localizedDescription.prefix(80))
            }

            if succeededDirect {
                knownViewTimeTrackedBuckets = Self.reconcileBatchUnreadStates(
                    &combined,
                    knownTrackedBuckets: knownViewTimeTrackedBuckets
                )
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                let unreadSummaries = combined.values.filter(\.isUnread)
                let unreadSample: String = {
                    guard !unreadSummaries.isEmpty else { return "" }
                    let parts = unreadSummaries.prefix(3).map { s -> String in
                        let shortId = String((s.cascadeId.split(separator: "/").last ?? Substring(s.cascadeId)).prefix(8))
                        let modSec = Int64(s.updatedAt.timeIntervalSince1970)
                        let viewStr = s.lastUserViewTime.map { String(Int64($0.timeIntervalSince1970)) } ?? "nil"
                        return "\(shortId):m=\(modSec),v=\(viewStr),mu=\(s.isMarkedAsUnread ? 1 : 0),st=\(s.stepCount)"
                    }
                    return " sample=[\(parts.joined(separator: ", "))]"
                }()
                Self.logStepSyncDiagnostic("CloudList(directCloud) OK count=\(combined.count) unread=\(unreadSummaries.count) pages=1 more=\(hasMorePages) t=\(ms)ms\(unreadSample)")
                return (Array(combined.values), true)
            } else if !fallbackReason.isEmpty && fallbackReason != "cancelled" {
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudList(directCloud) failed reason=\(fallbackReason) t=\(ms)ms")
            }
        }

        guard shouldFallbackCloudToDesktopRelay() else {
            return ([], false)
        }

        for inst in candidates {
            async let jbTask: [CascadeSummary] = includeJetboxSnapshot
                ? fetchJetboxSummariesSnapshot(
                    cloud: true,
                    instanceUuidOverride: inst.uuid,
                    originHostName: "Antigravity",
                    snapshotTimeout: 2.5
                )
                : []
            async let unaryTask = getAllCascadeTrajectoriesCloud(
                instanceUuidOverride: inst.uuid,
                timeoutInterval: timeoutInterval ?? 8.0
            )
            let jbCloud = await jbTask
            let unaryCloud = await unaryTask
            var combined: [String: CascadeSummary] = [:]
            for s in unaryCloud + jbCloud {
                recordQualifiedCloudConversationId(s.cascadeId, fromDirectCloud: false)
                Self.mergeSummaryEntry(s, into: &combined, cloudProjectsById: cloudProjectsSnapshot)
            }
            if !combined.isEmpty {
                self.preferredCloudInstanceUuid = inst.uuid
                knownViewTimeTrackedBuckets = Self.reconcileBatchUnreadStates(
                    &combined,
                    knownTrackedBuckets: knownViewTimeTrackedBuckets
                )
                return (Array(combined.values), true)
            }
        }
        return ([], false)
    }

    /// Resolves the canonical Antigravity Cloud `ProjectWorkspace` matching `summary` by:
    /// 1. Exact or `projects/`-normalized `cloudProjectId`,
    /// 2. Case-insensitive `workspaceUri` (`cloud://owner/repo`),
    /// 3. Normalized Cloud location label (`owner/repo`), or
    /// 4. Unique repo short-name suffix when `summary.isCloud == true`.
    internal static func matchCloudProject(
        for summary: CascadeSummary,
        cloudProjects: [ProjectWorkspace]
    ) -> ProjectWorkspace? {
        let namedCloudProjects = cloudProjects.filter { !$0.isNoProject }
        guard !namedCloudProjects.isEmpty else { return nil }

        func normalizeProjectId(_ raw: String) -> String {
            var trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
            if trimmed.hasPrefix("projects/") {
                trimmed = String(trimmed.dropFirst("projects/".count))
            }
            return trimmed
        }

        if let rawCpid = AntigravityCloudDetector.nonSentinelCloudProjectId(summary.cloudProjectId) {
            let normCpid = normalizeProjectId(rawCpid)
            if let exact = namedCloudProjects.first(where: { cp in
                let cpId = cp.cloudProjectId ?? cp.id
                return cpId == rawCpid || cp.id == rawCpid
                    || normalizeProjectId(cpId) == normCpid
                    || normalizeProjectId(cp.id) == normCpid
            }) {
                return exact
            }
        }

        if !summary.workspaceUri.isEmpty && !AntigravityCloudDetector.isGenericContainerURI(summary.workspaceUri) {
            if let byUri = namedCloudProjects.first(where: {
                !$0.workspaceUri.isEmpty
                    && $0.workspaceUri.caseInsensitiveCompare(summary.workspaceUri) == .orderedSame
            }) {
                return byUri
            }
            if let summaryLabel = AntigravityCloudDetector.extractCloudLocationLabel(summary.workspaceUri) {
                if let byLabel = namedCloudProjects.first(where: { cp in
                    if let cpLabel = AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri),
                       cpLabel.caseInsensitiveCompare(summaryLabel) == .orderedSame {
                        return true
                    }
                    return cp.name.caseInsensitiveCompare(summaryLabel) == .orderedSame
                }) {
                    return byLabel
                }
            }
        }

        if summary.isCloud && !AntigravityCloudDetector.isNoProjectSlug(summary.projectSlug) {
            let cleanSlug = AntigravityCloudDetector.stripProjectScopePrefix(summary.projectSlug)
            if let exactName = namedCloudProjects.first(where: {
                $0.name.caseInsensitiveCompare(cleanSlug) == .orderedSame
            }) {
                return exactName
            }
            let suffixMatches = namedCloudProjects.filter { cp in
                let repoFromName = cp.name.split(separator: "/").last.map(String.init) ?? cp.name
                let repoFromUri = AntigravityCloudDetector.extractCloudLocationLabel(cp.workspaceUri)?
                    .split(separator: "/").last.map(String.init)
                return repoFromName.caseInsensitiveCompare(cleanSlug) == .orderedSame
                    || (repoFromUri?.caseInsensitiveCompare(cleanSlug) == .orderedSame)
            }
            if suffixMatches.count == 1 {
                return suffixMatches[0]
            }
        }

        return nil
    }

    internal static func summaryStatusPriority(_ status: CortexStepStatus) -> Int {
        switch status {
        case .waiting, .blocked: return 4
        case .inProgress, .pending: return 3
        case .error, .cancelled: return 2
        case .done: return 1
        case .unspecified: return 0
        }
    }

    internal static func mergeSummaryEntry(
        _ incoming: CascadeSummary,
        into map: inout [String: CascadeSummary],
        cloudProjectsById: [String: ProjectWorkspace],
        preferredInstanceUuid: String? = nil
    ) {
        let allCloudProjects = Array(cloudProjectsById.values).filter { !$0.isNoProject }
        var resolved = incoming
        resolved.cloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(resolved.cloudProjectId)
        if let cp = matchCloudProject(for: resolved, cloudProjects: allCloudProjects) {
            resolved.isCloud = true
            resolved.cloudProjectId = cp.cloudProjectId ?? cp.id
            resolved.projectSlug = cp.name
            resolved.workspaceUri = cp.workspaceUri
            resolved.originHostName = "Antigravity"
        }

        // Deduplicate bare UUID vs qualified OnePlatform Cloud ID (`v1/default/jetski_remote_agents_3p*/<uuid>`):
        // prefer the qualified ID when both exist so direct OnePlatform RPCs skip prefix probing.
        var existingKey = resolved.cascadeId
        var existing = map[existingKey]
        if existing == nil && resolved.isCloud {
            let incomingTail = resolved.cascadeId.split(separator: "/").last.map(String.init) ?? resolved.cascadeId
            if !incomingTail.isEmpty {
                if resolved.cascadeId.contains("/"), let bareExisting = map[incomingTail], bareExisting.isCloud {
                    existing = bareExisting
                    map.removeValue(forKey: incomingTail)
                    existingKey = resolved.cascadeId
                } else if !resolved.cascadeId.contains("/"),
                          let qualifiedMatch = map.first(where: { (k, v) in
                              v.isCloud && k.contains("/") && k.hasSuffix("/\(incomingTail)")
                          }) {
                    existing = qualifiedMatch.value
                    existingKey = qualifiedMatch.key
                    resolved.cascadeId = qualifiedMatch.key
                }
            }
        }

        guard let existing else {
            map[existingKey] = resolved
            return
        }
        // A row without a time is as new as the moment it came. That only decides which one wins, it is never shown.
        let arrivedAt = Date()
        let incomingAt = resolved.hasKnownTime ? resolved.updatedAt : arrivedAt
        let existingAt = existing.hasKnownTime ? existing.updatedAt : arrivedAt
        resolved.keepTime(of: existing)

        var merged = resolved.stepCount >= existing.stepCount && incomingAt >= existingAt
            ? resolved
            : existing
        merged.cascadeId = existingKey

        // 1. Title: never let an unresolved placeholder overwrite a real/hydrated title
        if existing.hasResolvedTitle && !resolved.hasResolvedTitle {
            merged.title = existing.title
            merged.hasResolvedTitle = true
        } else if resolved.hasResolvedTitle && !existing.hasResolvedTitle {
            merged.title = resolved.title
            merged.hasResolvedTitle = true
        } else if resolved.hasResolvedTitle && incomingAt >= existingAt {
            merged.title = resolved.title
            merged.hasResolvedTitle = true
        } else {
            merged.title = existing.title
            merged.hasResolvedTitle = existing.hasResolvedTitle || resolved.hasResolvedTitle
        }

        // 2. Cloud identity & canonical project binding
        merged.isCloud = existing.isCloud || resolved.isCloud
        merged.cloudProjectId = AntigravityCloudDetector.nonSentinelCloudProjectId(resolved.cloudProjectId)
            ?? AntigravityCloudDetector.nonSentinelCloudProjectId(existing.cloudProjectId)
        merged.localProjectId = nonEmptyString(resolved.localProjectId) ?? nonEmptyString(existing.localProjectId)
        if merged.isCloud {
            merged.originHostName = "Antigravity"
        }
        if !AntigravityCloudDetector.isNoProjectSlug(existing.projectSlug)
            && AntigravityCloudDetector.isNoProjectSlug(merged.projectSlug) {
            merged.projectSlug = existing.projectSlug
            if merged.workspaceUri.isEmpty {
                merged.workspaceUri = existing.workspaceUri
            }
        }
        if !AntigravityCloudDetector.isNoProjectSlug(resolved.projectSlug)
            && AntigravityCloudDetector.isNoProjectSlug(merged.projectSlug) {
            merged.projectSlug = resolved.projectSlug
            if merged.workspaceUri.isEmpty {
                merged.workspaceUri = resolved.workspaceUri
            }
        }
        if let cp = matchCloudProject(for: merged, cloudProjects: allCloudProjects) {
            merged.isCloud = true
            merged.cloudProjectId = cp.cloudProjectId ?? cp.id
            merged.projectSlug = cp.name
            merged.workspaceUri = cp.workspaceUri
            merged.originHostName = "Antigravity"
        }

        // 3. Step count & timestamps
        merged.stepCount = max(existing.stepCount, resolved.stepCount)
        merged.currentStepIndex = max(1, merged.stepCount)
        merged.totalSteps = max(1, merged.stepCount)
        merged.updatedAt = max(resolved.updatedAt, existing.updatedAt)

        // 4. Status: prioritize live RUNNING / WAITING over stale IDLE across multi-window & Jetbox merges,
        //    and preserve existing status when a partial delta omits the `status` field.
        let chosenStatus: CortexStepStatus
        if !resolved.hasExplicitStatus && existing.hasExplicitStatus {
            chosenStatus = existing.status
        } else if resolved.hasExplicitStatus && !existing.hasExplicitStatus {
            chosenStatus = resolved.status
        } else if resolved.stepCount > existing.stepCount {
            if resolved.status == .unspecified
                && (existing.status == .waiting || existing.status == .blocked)
                && incomingAt <= existingAt {
                chosenStatus = existing.status
            } else {
                chosenStatus = resolved.status
            }
        } else if existing.stepCount > resolved.stepCount {
            if existing.status == .unspecified
                && (resolved.status == .waiting || resolved.status == .blocked)
                && incomingAt >= existingAt {
                chosenStatus = resolved.status
            } else {
                chosenStatus = existing.status
            }
        } else {
            let pResolved = summaryStatusPriority(resolved.status)
            let pExisting = summaryStatusPriority(existing.status)
            if pResolved > pExisting {
                if (resolved.status == .inProgress || resolved.status == .pending)
                    && existingAt > incomingAt.addingTimeInterval(2.0) {
                    chosenStatus = existing.status
                } else {
                    chosenStatus = resolved.status
                }
            } else if pExisting > pResolved {
                if (existing.status == .waiting || existing.status == .blocked
                    || existing.status == .inProgress || existing.status == .pending)
                    && incomingAt <= existingAt.addingTimeInterval(2.0) {
                    chosenStatus = existing.status
                } else {
                    chosenStatus = incomingAt >= existingAt ? resolved.status : existing.status
                }
            } else {
                chosenStatus = incomingAt >= existingAt ? resolved.status : existing.status
            }
        }
        merged.status = chosenStatus

        // 5. Route origin instance to whichever peer owns the active run or higher step count,
        //    preserving `preferredInstanceUuid` when two windows on the same Mac report equal state.
        if !merged.isCloud {
            let resolvedIsMoreActive = summaryStatusPriority(resolved.status) > summaryStatusPriority(existing.status)
                || resolved.stepCount > existing.stepCount
            let existingIsMoreActive = summaryStatusPriority(existing.status) > summaryStatusPriority(resolved.status)
                || existing.stepCount > resolved.stepCount
            if resolvedIsMoreActive, let rUuid = resolved.originInstanceUuid, !rUuid.isEmpty {
                merged.originInstanceUuid = rUuid
                merged.originHostName = resolved.originHostName ?? existing.originHostName
            } else if existingIsMoreActive, let eUuid = existing.originInstanceUuid, !eUuid.isEmpty {
                merged.originInstanceUuid = eUuid
                merged.originHostName = existing.originHostName ?? resolved.originHostName
            } else if let pref = preferredInstanceUuid, !pref.isEmpty, existing.originInstanceUuid == pref {
                merged.originInstanceUuid = existing.originInstanceUuid
                merged.originHostName = existing.originHostName ?? resolved.originHostName
            } else if let pref = preferredInstanceUuid, !pref.isEmpty, resolved.originInstanceUuid == pref {
                merged.originInstanceUuid = resolved.originInstanceUuid
                merged.originHostName = resolved.originHostName ?? existing.originHostName
            } else if let eUuid = existing.originInstanceUuid, !eUuid.isEmpty {
                merged.originInstanceUuid = eUuid
                merged.originHostName = existing.originHostName ?? resolved.originHostName
            } else {
                merged.originInstanceUuid = resolved.originInstanceUuid ?? existing.originInstanceUuid
                merged.originHostName = resolved.originHostName ?? existing.originHostName
            }
        } else {
            merged.originInstanceUuid = resolved.originInstanceUuid ?? existing.originInstanceUuid
            merged.originHostName = "Antigravity"
        }

        // 6. Annotations (`isPinned`, `isArchived`, `permissionPreset`, `lastUserViewTime`, `isUnread`)
        if resolved.hasAuthoritativeAnnotations && !existing.hasAuthoritativeAnnotations {
            merged.isPinned = resolved.isPinned
            merged.isArchived = resolved.isArchived
            merged.permissionPreset = resolved.permissionPreset
        } else if existing.hasAuthoritativeAnnotations && !resolved.hasAuthoritativeAnnotations {
            merged.isPinned = existing.isPinned
            merged.isArchived = existing.isArchived
            merged.permissionPreset = existing.permissionPreset
        } else if resolved.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations {
            let preferResolved = resolved.stepCount >= existing.stepCount && incomingAt >= existingAt
            merged.isPinned = preferResolved ? resolved.isPinned : existing.isPinned
            merged.isArchived = preferResolved ? resolved.isArchived : existing.isArchived
            merged.permissionPreset = preferResolved ? resolved.permissionPreset : existing.permissionPreset
        } else {
            merged.isPinned = existing.isPinned || resolved.isPinned
            merged.isArchived = existing.isArchived || resolved.isArchived
            merged.permissionPreset = resolved.permissionPreset ?? existing.permissionPreset
        }
        merged.hasAuthoritativeAnnotations = existing.hasAuthoritativeAnnotations || resolved.hasAuthoritativeAnnotations
        merged.hasExplicitStatus = existing.hasExplicitStatus || resolved.hasExplicitStatus
        let preferResolvedAnnotations: Bool = {
            if resolved.hasAuthoritativeAnnotations && !existing.hasAuthoritativeAnnotations {
                return true
            }
            if !resolved.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations {
                return false
            }
            if resolved.hasAuthoritativeAnnotations && existing.hasAuthoritativeAnnotations {
                return resolved.stepCount >= existing.stepCount && incomingAt >= existingAt
            }
            return incomingAt >= existingAt
        }()
        let latestViewed: Date? = (resolved.hasAuthoritativeAnnotations || existing.hasAuthoritativeAnnotations)
            ? (preferResolvedAnnotations ? resolved.lastUserViewTime : existing.lastUserViewTime)
            : [existing.lastUserViewTime, resolved.lastUserViewTime].compactMap { $0 }.max()
        merged.lastUserViewTime = latestViewed

        let chosenIsTerminalErrorOrCancel = merged.status == .error || merged.status == .cancelled
        merged.hasAuthoritativeActivityState = existing.hasAuthoritativeActivityState || resolved.hasAuthoritativeActivityState
        let takeIncomingActivity: Bool
        if chosenIsTerminalErrorOrCancel {
            takeIncomingActivity = false
        } else if resolved.hasAuthoritativeActivityState && !existing.hasAuthoritativeActivityState {
            takeIncomingActivity = true
        } else if !resolved.hasAuthoritativeActivityState && existing.hasAuthoritativeActivityState {
            takeIncomingActivity = false
        } else {
            takeIncomingActivity = incomingAt >= existingAt
        }
        if chosenIsTerminalErrorOrCancel {
            merged.notFullyIdle = false
            merged.hasActivity = false
            merged.hasRunningSubagents = false
            merged.backgroundTaskCount = 0
        } else if takeIncomingActivity {
            merged.notFullyIdle = resolved.notFullyIdle
            merged.hasActivity = resolved.hasActivity
            merged.hasRunningSubagents = resolved.hasRunningSubagents
            merged.backgroundTaskCount = resolved.backgroundTaskCount
        } else {
            merged.notFullyIdle = existing.notFullyIdle
            merged.hasActivity = existing.hasActivity
            merged.hasRunningSubagents = existing.hasRunningSubagents
            merged.backgroundTaskCount = existing.backgroundTaskCount
        }

        if merged.isArchived {
            merged.isUnread = false
        } else if merged.status == .inProgress
            || merged.status == .pending
            || merged.notFullyIdle
            || merged.hasRunningSubagents
            || merged.backgroundTaskCount > 0 {
            merged.isUnread = false
        } else if merged.status == .waiting || merged.status == .blocked {
            merged.isUnread = true
        } else if resolved.hasAuthoritativeAnnotations || existing.hasAuthoritativeAnnotations {
            merged.isUnread = preferResolvedAnnotations ? resolved.isUnread : existing.isUnread
        } else if let latestViewed, merged.hasKnownTime {
            merged.isUnread = merged.updatedAt.timeIntervalSince(latestViewed) > 0.5
        } else {
            merged.isUnread = existing.isUnread || resolved.isUnread
        }
        if !merged.isUnread {
            merged.isMarkedAsUnread = false
        } else if resolved.hasAuthoritativeAnnotations || existing.hasAuthoritativeAnnotations {
            merged.isMarkedAsUnread = preferResolvedAnnotations ? resolved.isMarkedAsUnread : existing.isMarkedAsUnread
        } else {
            merged.isMarkedAsUnread = existing.isMarkedAsUnread || resolved.isMarkedAsUnread
        }

        merged.statusSubtitle = Self.buildLiveStatusSubtitle(
            status: merged.status,
            stepCount: merged.stepCount,
            isUnread: merged.isUnread,
            isBackgroundWorking: merged.isBackgroundWorking,
            backgroundTaskCount: merged.backgroundTaskCount,
            hasRunningSubagents: merged.hasRunningSubagents
        )
        map[existingKey] = merged
    }

    /// Reconciles unread flags per host/cloud bucket when Desktop or Cloud emits `lastUserViewTime` on viewed
    /// conversations and omits `lastUserViewTime` on newly completed conversations never opened yet.
    @discardableResult
    internal static func reconcileBatchUnreadStates(
        _ map: inout [String: CascadeSummary],
        now: Date = Date(),
        knownTrackedBuckets: Set<String> = []
    ) -> Set<String> {
        var buckets: [String: [String]] = [:]
        for (cid, summary) in map {
            let bucketKey = summary.isCloud ? "__cloud__" : (summary.originInstanceUuid ?? "__local__")
            buckets[bucketKey, default: []].append(cid)
        }
        var trackedBuckets = knownTrackedBuckets
        let maxInferredUnreadAgeSeconds: TimeInterval = 7 * 86_400
        for (bucketKey, cids) in buckets {
            let bucketTracksViewTime = trackedBuckets.contains(bucketKey)
                || cids.contains { map[$0]?.lastUserViewTime != nil }
            guard bucketTracksViewTime else { continue }
            trackedBuckets.insert(bucketKey)
            for cid in cids {
                guard var s = map[cid] else { continue }
                guard s.lastUserViewTime == nil,
                      !s.isUnread,
                      !s.isArchived,
                      s.stepCount > 0,
                      s.hasKnownTime,
                      s.status != .inProgress,
                      s.status != .pending,
                      s.status != .cancelled,
                      !s.notFullyIdle,
                      !s.hasRunningSubagents,
                      s.backgroundTaskCount == 0,
                      now.timeIntervalSince(s.updatedAt) <= maxInferredUnreadAgeSeconds else {
                    continue
                }
                s.isUnread = true
                s.statusSubtitle = Self.buildLiveStatusSubtitle(
                    status: s.status,
                    stepCount: s.stepCount,
                    isUnread: true,
                    isBackgroundWorking: s.isBackgroundWorking,
                    backgroundTaskCount: s.backgroundTaskCount,
                    hasRunningSubagents: s.hasRunningSubagents
                )
                map[cid] = s
            }
        }
        return trackedBuckets
    }

    internal func getWorkspaceInfosOptional(timeoutInterval: TimeInterval?) async throws -> [WorkspaceInfo] {
        do {
            return try await getWorkspaceInfos(timeoutInterval: timeoutInterval)
        } catch let AntigravityRPCError.httpError(statusCode, _) where statusCode == 404 {
            return []
        } catch {
            if channel == .cloudRelay {
                return []
            }
            throw error
        }
    }


    // MARK: - Antigravity Cloud (`BACKEND_TYPE_REMOTE_AICODE`) Projects & Summaries

    /// Lists and reads Antigravity Cloud ("Remote Agents") projects via 1-hop Direct OnePlatform
    /// `ListProjects` (`aicode.clients6.google.com`) with fallback to Relay `ListProjects` + `ReadProject`.
    public func fetchCloudProjects(
        candidateInstances: [RelayInstanceInfo] = [],
        timeoutInterval: TimeInterval? = nil,
        allowApiKeyRefresh: Bool = true,
        maxRetries: Int = 3
    ) async -> (projects: [ProjectWorkspace], warmingUp: Bool) {
        if channel == .cloudRelay && !directOnePlatformCloudUnsupported {
            let startTs = Date()
            let callTimeout = min(timeoutInterval ?? 8.0, 8.0)
            do {
                let res = try await callDirectOnePlatformUnary(
                    rpcMethod: "ListProjects",
                    requestBody: Data(),
                    timeoutInterval: callTimeout,
                    maxRetries: maxRetries,
                    allowApiKeyRefresh: allowApiKeyRefresh
                )
                switch res {
                case .ok(let payload):
                    let projects = ProtobufStepCodec.decodeListProjectsResponse(payload)
                    for proj in projects {
                        cachedCloudProjectsById[proj.id] = proj
                    }
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProjects(directCloud) OK count=\(projects.count) t=\(ms)ms")
                    return (projects, false)
                case .notFound(let detail):
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProjects(directCloud) failed reason=\(detail) t=\(ms)ms")
                case .unavailable(let reason):
                    let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                    Self.logStepSyncDiagnostic("CloudProjects(directCloud) failed reason=\(reason) t=\(ms)ms")
                }
            } catch is CancellationError {
                return ([], false)
            } catch {
                let ms = Int(Date().timeIntervalSince(startTs) * 1000)
                Self.logStepSyncDiagnostic("CloudProjects(directCloud) failed err=\(String(error.localizedDescription.prefix(80))) t=\(ms)ms")
            }
        }

        guard shouldFallbackCloudToDesktopRelay() else {
            return (Array(cachedCloudProjectsById.values), false)
        }

        if channel == .cloudRelay && candidateInstances.isEmpty && resolvedInstanceUuid == nil {
            return ([], false)
        }

        let targetUuids: [String?] = {
            if channel == .cloudRelay && !candidateInstances.isEmpty {
                if let pref = preferredCloudInstanceUuid,
                   candidateInstances.contains(where: { $0.uuid == pref }) {
                    let rest = candidateInstances.filter { $0.uuid != pref }.map { Optional($0.uuid) }
                    return [Optional(pref)] + rest
                }
                return candidateInstances.map { Optional($0.uuid) }
            }
            return [nil]
        }()

        var sawWarmingUp = false
        for targetUuid in targetUuids {
            do {
                let listResp = try await callUnaryJSON(
                    method: "ListProjects",
                    body: ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")],
                    instanceUuidOverride: targetUuid,
                    timeoutInterval: timeoutInterval ?? 8.0
                )
                let ids = listResp["projectIds"]?.arrayValue?
                    .compactMap(\.stringValue)
                    .filter { !$0.isEmpty && !AntigravityCloudDetector.isNoProjectSlug($0) } ?? []
                guard !ids.isEmpty else { continue }

                var loadedByIndex: [Int: ProjectWorkspace] = [:]
                let readTimeout = timeoutInterval ?? 8.0
                await withTaskGroup(of: (Int, ProjectWorkspace?).self) { group in
                    for (idx, pid) in ids.enumerated() {
                        group.addTask {
                            guard let readResp = try? await self.callUnaryJSON(
                                method: "ReadProject",
                                body: ["id": .string(pid)],
                                instanceUuidOverride: targetUuid,
                                timeoutInterval: readTimeout
                            ),
                            let projObj = readResp["project"]?.objectValue else {
                                return (idx, nil)
                            }
                            let parsed = Self.decodeCloudProjectObject(
                                projObj,
                                fallbackId: pid,
                                originInstanceUuid: targetUuid
                            )
                            return (idx, parsed?.isNoProject == false ? parsed : nil)
                        }
                    }
                    for await (idx, parsed) in group {
                        if let parsed, !parsed.isNoProject {
                            loadedByIndex[idx] = parsed
                        }
                    }
                }
                var loaded: [ProjectWorkspace] = []
                for idx in ids.indices {
                    if let parsed = loadedByIndex[idx] {
                        cachedCloudProjectsById[parsed.id] = parsed
                        loaded.append(parsed)
                    }
                }
                if !loaded.isEmpty {
                    if let effectiveUuid = targetUuid ?? resolvedInstanceUuid, !effectiveUuid.isEmpty {
                        self.preferredCloudInstanceUuid = effectiveUuid
                    }
                    return (loaded, false)
                }
            } catch let AntigravityRPCError.httpError(_, body) {
                let lower = body.lowercased()
                if lower.contains("failed_precondition") || lower.contains("not enabled") || lower.contains("precondition") {
                    sawWarmingUp = true
                }
            } catch {
                continue
            }
        }
        return ([], sawWarmingUp)
    }

    internal static func decodeCloudProjectObject(
        _ projObj: [String: JSONValue],
        fallbackId: String,
        originInstanceUuid: String?
    ) -> ProjectWorkspace? {
        let pid = nonEmptyString(projObj["id"]?.stringValue) ?? fallbackId
        guard !pid.isEmpty, !AntigravityCloudDetector.isNoProjectSlug(pid) else { return nil }
        let name = nonEmptyString(projObj["name"]?.stringValue) ?? "Antigravity Cloud"
        let resources = projObj["projectResources"]?.objectValue?["resources"]?.arrayValue ?? []
        var repoDisplay: String? = nil
        for resEntry in resources {
            guard let resObj = resEntry.objectValue else { continue }
            let nestedCandidates: [[String: JSONValue]?] = [
                resObj["remoteResource"]?.objectValue,
                resObj["githubRepo"]?.objectValue,
                resObj["githubRepository"]?.objectValue,
                resObj["gitFolder"]?.objectValue
            ]
            if let rr = nestedCandidates.compactMap({ $0 }).first {
                let displayNameCandidates: [String?] = [
                    rr["displayName"]?.stringValue,
                    rr["fullName"]?.stringValue,
                    rr["name"]?.stringValue,
                    rr["uri"]?.stringValue,
                    rr["folderUri"]?.stringValue
                ]
                if let dn = displayNameCandidates.compactMap(nonEmptyString).first {
                    var normalized = dn
                        .replacingOccurrences(of: "https://github.com/", with: "")
                        .replacingOccurrences(of: "http://github.com/", with: "")
                        .replacingOccurrences(of: "cloud://", with: "")
                        .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
                    if normalized.hasSuffix(".git") {
                        normalized = String(normalized.dropLast(4))
                    }
                    if !normalized.isEmpty {
                        repoDisplay = normalized
                        break
                    }
                }
            }
        }
        if repoDisplay == nil {
            if let fallbackRepo = nonEmptyString(projObj["repository"]?.stringValue)
                ?? nonEmptyString(projObj["repo"]?.stringValue) {
                repoDisplay = fallbackRepo
                    .replacingOccurrences(of: "https://github.com/", with: "")
                    .trimmingCharacters(in: CharacterSet(charactersIn: "/"))
            }
        }
        if (repoDisplay?.isEmpty ?? true) && AntigravityCloudDetector.isNoProjectSlug(name) {
            return nil
        }
        let cloudSlug = repoDisplay ?? name
        let workspaceUri = "cloud://\(cloudSlug)"
        return ProjectWorkspace(
            id: pid,
            name: name,
            pathDisplay: workspaceUri,
            workspaceUri: workspaceUri,
            runtime: .cloud,
            hostName: "Antigravity",
            activeBranch: "main",
            cloudProjectId: pid,
            originInstanceUuid: originInstanceUuid
        )
    }

    /// Queries connected GitHub repositories available to Antigravity Cloud (`ListAvailableResources`)
    /// via 1-hop Direct OnePlatform first, falling back to Mac mini Relay when unavailable.
    public func fetchCloudGitHubRepos() async -> [GitHubRepoItem] {
        if channel == .cloudRelay {
            if !directOnePlatformCloudUnsupported && !unsupportedDirectOnePlatformMethods.contains("ListAvailableResources") {
                let reqBytes = DirectOnePlatformCodec.encodeListAvailableResourcesRequest(resourceType: "github")
                if let res = try? await callDirectOnePlatformUnary(
                    rpcMethod: "ListAvailableResources",
                    requestBody: reqBytes,
                    timeoutInterval: 8.0
                ), case .ok(let payload) = res {
                    return DirectOnePlatformCodec.decodeListAvailableResourcesResponse(payload)
                }
            }
            if !shouldFallbackCloudToDesktopRelay() {
                return []
            }
        }

        guard let resp = try? await callUnaryJSON(
            method: "ListAvailableResources",
            body: [
                "backend": .string("BACKEND_TYPE_REMOTE_AICODE"),
                "type": .string("github")
            ],
            timeoutInterval: 8.0
        ),
        let resources = resp["resources"]?.arrayValue else {
            return []
        }
        return resources.compactMap { entry -> GitHubRepoItem? in
            guard let obj = entry.objectValue else { return nil }
            guard let fullName = Self.nonEmptyString(obj["displayName"]?.stringValue)
                ?? Self.nonEmptyString(obj["name"]?.stringValue) else {
                return nil
            }
            let branch = Self.nonEmptyString(obj["defaultBranch"]?.stringValue) ?? "main"
            return GitHubRepoItem(
                id: "repo-\(fullName)",
                fullName: fullName,
                visibilityLabel: obj["isPrivate"]?.boolValue == true ? "Private" : "GitHub",
                defaultBranch: branch
            )
        }
    }

    internal enum JetboxSnapshotStatus: Sendable {
        case complete
        case methodUnsupported
        case partialOrFailed
        case skipped
    }

    internal struct JetboxSnapshotOutcome: Sendable {
        let summaries: [CascadeSummary]
        let status: JetboxSnapshotStatus
    }

    internal static func isAuthoritativeLocalSummarySync(
        trajSucceeded: Bool,
        trajIsEmpty: Bool,
        jbOutcome: JetboxSnapshotOutcome
    ) -> Bool {
        switch jbOutcome.status {
        case .complete:
            return !jbOutcome.summaries.isEmpty || (trajSucceeded && trajIsEmpty)
        case .methodUnsupported:
            return trajSucceeded
        case .partialOrFailed, .skipped:
            return false
        }
    }

    internal actor JetboxSnapshotAccumulator {
        private var byId: [String: CascadeSummary] = [:]
        private var receivedAnyFrame: Bool = false
        private var finished: Bool = false
        private var recordedError: Error? = nil
        private var lastFrameItemCount: Int = 0
        private var lastFrameAt: Date? = nil
        private var tailSettleDeadline: Date? = nil

        func merge(
            _ items: [CascadeSummary],
            rawEntryCount: Int? = nil,
            deletes: [String] = [],
            cloudProjectsById: [String: ProjectWorkspace],
            tailSettleWindow: TimeInterval = 0.35
        ) {
            let effectiveRawCount = rawEntryCount ?? items.count
            guard effectiveRawCount > 0 || !items.isEmpty || !deletes.isEmpty else { return }
            for item in items {
                AntigravityRPCClient.mergeSummaryEntry(item, into: &byId, cloudProjectsById: cloudProjectsById)
            }
            for delId in deletes where !delId.isEmpty {
                byId.removeValue(forKey: delId)
            }
            let now = Date()
            receivedAnyFrame = true
            lastFrameItemCount = effectiveRawCount
            lastFrameAt = now
            if effectiveRawCount >= 100 {
                tailSettleDeadline = nil
            } else {
                // Slide the tail settle window on every <100 raw-entry frame so multi-frame
                // snapshots with hidden/filtered entries or Relay jitter never truncate early.
                tailSettleDeadline = now.addingTimeInterval(tailSettleWindow)
            }
        }

        func markFinished(error: Error? = nil) {
            finished = true
            if let error, recordedError == nil {
                recordedError = error
            }
        }

        func status() -> (
            hasEntries: Bool,
            isFinished: Bool,
            error: Error?,
            lastFrameItemCount: Int,
            lastFrameAt: Date?,
            tailSettleDeadline: Date?
        ) {
            (receivedAnyFrame || !byId.isEmpty, finished, recordedError, lastFrameItemCount, lastFrameAt, tailSettleDeadline)
        }

        func values() -> [CascadeSummary] {
            Array(byId.values)
        }
    }

    /// Unary Cloud companion query (`GetAllCascadeTrajectories` with `BACKEND_TYPE_REMOTE_AICODE`).
    /// Never silently strips `backend` so local-only trajectories cannot leak into Cloud results.
    internal func getAllCascadeTrajectoriesCloud(
        instanceUuidOverride: String? = nil,
        timeoutInterval: TimeInterval? = nil
    ) async -> [CascadeSummary] {
        let candidatePayloads: [[String: JSONValue]] = [
            ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")],
            ["backendType": .string("BACKEND_TYPE_REMOTE_AICODE")]
        ]
        let cloudProjectsSnapshot = self.cachedCloudProjectsById
        let allCloudProjects = Array(cloudProjectsSnapshot.values)
        let effectiveUuid = instanceUuidOverride ?? resolvedInstanceUuid

        for (idx, payload) in candidatePayloads.enumerated() {
            do {
                let res: [String: JSONValue]
                if channel == .cloudRelay {
                    res = try await callCloudRelayUnaryJSON(
                        method: "GetAllCascadeTrajectories",
                        body: payload,
                        instanceUuidOverride: instanceUuidOverride,
                        timeoutInterval: timeoutInterval ?? 8.0,
                        allowStripUnknownFields: false
                    )
                } else {
                    res = try await callUnaryJSON(
                        method: "GetAllCascadeTrajectories",
                        body: payload,
                        instanceUuidOverride: instanceUuidOverride,
                        timeoutInterval: timeoutInterval ?? 4.0,
                        allowStripUnknownFields: false
                    )
                }
                let decoded = Self.decodeJetboxSummariesEvent(
                    res,
                    forceCloud: true,
                    originInstanceUuid: effectiveUuid,
                    originHostName: "Antigravity",
                    cloudProjectsById: cloudProjectsSnapshot,
                    authoritativeAnnotations: true
                ).upserts.map { item -> CascadeSummary in
                    var copy = item
                    if let cp = Self.matchCloudProject(for: copy, cloudProjects: allCloudProjects) {
                        copy.isCloud = true
                        copy.cloudProjectId = cp.cloudProjectId ?? cp.id
                        copy.projectSlug = cp.name
                        copy.workspaceUri = cp.workspaceUri
                        copy.originHostName = "Antigravity"
                    }
                    return copy
                }
                return decoded
            } catch let AntigravityRPCError.httpError(statusCode, body) {
                let unknownField = ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)
                if idx == 0 && (unknownField?.lowercased() == "backend" || statusCode == 400) {
                    continue
                }
                return []
            } catch {
                return []
            }
        }
        return []
    }

    internal func readJetboxSnapshotOnce(
        requestPayload: [String: JSONValue],
        cloud: Bool,
        instanceUuidOverride: String?,
        originHostName: String?,
        snapshotTimeout: TimeInterval,
        cloudProjectsSnapshot: [String: ProjectWorkspace]
    ) async throws -> JetboxSnapshotOutcome {
        let stream = try subscribeEnvelopeStream(
            method: "JetboxSubscribeToSummaries",
            requestPayload: requestPayload,
            instanceUuidOverride: instanceUuidOverride,
            allowCrossHostFailover: cloud
        )
        let accumulator = JetboxSnapshotAccumulator()
        let readerTask = Task {
            do {
                for try await event in stream {
                    let parsed = Self.decodeJetboxSummariesEventDetailed(
                        event,
                        forceCloud: cloud,
                        originInstanceUuid: instanceUuidOverride,
                        originHostName: originHostName,
                        cloudProjectsById: cloudProjectsSnapshot
                    )
                    if parsed.rawEntryCount > 0 || !parsed.upserts.isEmpty || !parsed.deletes.isEmpty {
                        await accumulator.merge(
                            parsed.upserts,
                            rawEntryCount: parsed.rawEntryCount,
                            deletes: parsed.deletes,
                            cloudProjectsById: cloudProjectsSnapshot
                        )
                    }
                }
                await accumulator.markFinished()
            } catch {
                await accumulator.markFinished(error: error)
            }
        }
        defer { readerTask.cancel() }

        let fullChunkSettle: TimeInterval = 0.80
        let startedAt = Date()
        let initialDeadline = startedAt.addingTimeInterval(max(0.5, snapshotTimeout))
        let streamingCeiling = startedAt.addingTimeInterval(
            max(max(0.5, snapshotTimeout), channel == .cloudRelay ? 12.0 : 8.0)
        )
        while true {
            let st = await accumulator.status()
            let now = Date()
            let activeDeadline = st.hasEntries ? streamingCeiling : initialDeadline
            if now >= activeDeadline {
                break
            }
            if st.isFinished {
                if let err = st.error {
                    if st.hasEntries {
                        return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .partialOrFailed)
                    }
                    throw err
                }
                return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .complete)
            }
            if st.hasEntries {
                if let tailDeadline = st.tailSettleDeadline, now >= tailDeadline {
                    return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .complete)
                }
                if st.tailSettleDeadline == nil,
                   let lastAt = st.lastFrameAt,
                   now.timeIntervalSince(lastAt) >= fullChunkSettle {
                    return JetboxSnapshotOutcome(summaries: await accumulator.values(), status: .complete)
                }
            }
            try? await Task.sleep(nanoseconds: 25_000_000)
        }
        let finalStatus = await accumulator.status()
        let items = await accumulator.values()
        let settledTail = finalStatus.hasEntries && finalStatus.lastFrameItemCount < 100
        return JetboxSnapshotOutcome(
            summaries: items,
            status: settledTail ? .complete : .partialOrFailed
        )
    }

    internal func fetchJetboxSummariesSnapshotOutcome(
        cloud: Bool,
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        snapshotTimeout: TimeInterval = 4.0
    ) async -> JetboxSnapshotOutcome {
        let cloudProjectsSnapshot = self.cachedCloudProjectsById
        let primaryPayload: [String: JSONValue] = cloud
            ? ["backend": .string("BACKEND_TYPE_REMOTE_AICODE")]
            : [:]
        do {
            let primary = try await readJetboxSnapshotOnce(
                requestPayload: primaryPayload,
                cloud: cloud,
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                snapshotTimeout: snapshotTimeout,
                cloudProjectsSnapshot: cloudProjectsSnapshot
            )
            return primary
        } catch let AntigravityRPCError.httpError(_, body)
            where cloud && ProtocolCompatibilityEngine.extractUnknownProtoFieldName(from: body)?.lowercased() == "backend" {
            if let fallback = try? await readJetboxSnapshotOnce(
                requestPayload: ["backendType": .string("BACKEND_TYPE_REMOTE_AICODE")],
                cloud: true,
                instanceUuidOverride: instanceUuidOverride,
                originHostName: originHostName,
                snapshotTimeout: snapshotTimeout,
                cloudProjectsSnapshot: cloudProjectsSnapshot
            ) {
                return fallback
            }
            return JetboxSnapshotOutcome(summaries: [], status: .partialOrFailed)
        } catch let AntigravityRPCError.httpError(code, body) {
            let isUnsupported = ([404, 405, 415, 501].contains(code)
                || ProtocolCompatibilityEngine.isMethodUnimplementedResponse(statusCode: code, body: body))
                && !ProtocolCompatibilityEngine.isInstanceNotRegisteredResponse(statusCode: code, body: body)
            return JetboxSnapshotOutcome(
                summaries: [],
                status: isUnsupported ? .methodUnsupported : .partialOrFailed
            )
        } catch {
            return JetboxSnapshotOutcome(summaries: [], status: .partialOrFailed)
        }
    }

    /// Reads the initial snapshot frame(s) emitted by `JetboxSubscribeToSummaries` (either local or `BACKEND_TYPE_REMOTE_AICODE` Cloud),
    /// skipping empty initial ack frames and retrying `backendType` if the server rejects `"backend"`, then closes the temporary stream.
    public func fetchJetboxSummariesSnapshot(
        cloud: Bool,
        instanceUuidOverride: String? = nil,
        originHostName: String? = nil,
        snapshotTimeout: TimeInterval = 4.0
    ) async -> [CascadeSummary] {
        await fetchJetboxSummariesSnapshotOutcome(
            cloud: cloud,
            instanceUuidOverride: instanceUuidOverride,
            originHostName: originHostName,
            snapshotTimeout: snapshotTimeout
        ).summaries
    }

    /// Decodes a `JetboxSubscribeToSummariesResponse` (`updates` map + `deletes` array, `trajectorySummaries` map, or mock `summaries` array).
    public static func decodeJetboxSummariesEvent(
        _ event: [String: JSONValue],
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil,
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        authoritativeAnnotations: Bool = false
    ) -> (upserts: [CascadeSummary], deletes: [String]) {
        let detailed = decodeJetboxSummariesEventDetailed(
            event,
            forceCloud: forceCloud,
            originInstanceUuid: originInstanceUuid,
            originHostName: originHostName,
            cloudProjectsById: cloudProjectsById,
            authoritativeAnnotations: authoritativeAnnotations
        )
        return (detailed.upserts, detailed.deletes)
    }

    internal static func decodeJetboxSummariesEventDetailed(
        _ event: [String: JSONValue],
        forceCloud: Bool = false,
        originInstanceUuid: String? = nil,
        originHostName: String? = nil,
        cloudProjectsById: [String: ProjectWorkspace] = [:],
        authoritativeAnnotations: Bool = false
    ) -> (upserts: [CascadeSummary], deletes: [String], rawEntryCount: Int) {
        var upserts: [CascadeSummary] = []
        var deletes: [String] = []
        var seenDeletes = Set<String>()
        func appendDelete(_ id: String) {
            guard !id.isEmpty, seenDeletes.insert(id).inserted else { return }
            deletes.append(id)
        }
        for id in (event["removedCascadeIds"]?.arrayValue ?? event["deletes"]?.arrayValue ?? []).compactMap(\.stringValue) {
            appendDelete(id)
        }
        var rawEntryCount = 0
        let allCloudProjects = Array(cloudProjectsById.values)

        // Local Jetbox mixes Desktop and CLI stores. Keep Cloud and actual trajectory reads independent.
        func shouldRemove(_ value: JSONValue) -> Bool {
            let source = value.objectValue?["source"]
            if !forceCloud, source?.intValue == 17 || source?.stringValue == "CORTEX_TRAJECTORY_SOURCE_CLI" {
                return true
            }
            return Self.isHiddenInternalSummaryValue(value)
        }

        func finalizeDecodedSummary(_ rawSummary: CascadeSummary) -> CascadeSummary? {
            var summary = rawSummary
            if forceCloud {
                // Ignore local `file://` workspaces echoed by older/mock servers that do not filter by `backend`,
                // while keeping Cloud `No Project` sessions (`summary.workspaceUri.isEmpty`).
                if !summary.workspaceUri.isEmpty
                    && !AntigravityCloudDetector.isPlaygroundScratchURI(summary.workspaceUri)
                    && !summary.isCloud
                    && (summary.cloudProjectId ?? "").isEmpty {
                    return nil
                }
                summary.isCloud = true
                summary.originHostName = "Antigravity"
            } else if !summary.isCloud {
                summary.originHostName = originHostName
            }
            summary.originInstanceUuid = originInstanceUuid
            if let cp = Self.matchCloudProject(for: summary, cloudProjects: allCloudProjects) {
                summary.isCloud = true
                summary.cloudProjectId = cp.cloudProjectId ?? cp.id
                summary.projectSlug = cp.name
                summary.workspaceUri = cp.workspaceUri
                summary.originHostName = "Antigravity"
            }
            return summary
        }

        if let updatesMap = event["updates"]?.objectValue ?? event["trajectorySummaries"]?.objectValue {
            rawEntryCount += updatesMap.count
            for (cid, val) in updatesMap {
                if let obj = val.objectValue,
                   obj["killed"]?.boolValue == true,
                   (obj["status"]?.stringValue ?? "").contains("UNSPECIFIED") {
                    appendDelete(cid)
                    continue
                }
                if shouldRemove(val) {
                    appendDelete(cid)
                    continue
                }
                if let decoded = Self.decodeTrajectorySummaryEntry(
                    cascadeId: cid,
                    value: val,
                    forceCloud: forceCloud,
                    authoritativeAnnotations: authoritativeAnnotations,
                    authoritativeActivityState: true
                ), let finalized = finalizeDecodedSummary(decoded) {
                    upserts.append(finalized)
                }
            }
        } else if let summariesArr = event["summaries"]?.arrayValue ?? event["trajectories"]?.arrayValue {
            rawEntryCount += summariesArr.count
            for val in summariesArr {
                guard let cid = val.objectValue?["cascadeId"]?.stringValue else { continue }
                if shouldRemove(val) {
                    appendDelete(cid)
                    continue
                }
                if let decoded = Self.decodeTrajectorySummaryEntry(
                    cascadeId: cid,
                    value: val,
                    forceCloud: forceCloud,
                    authoritativeAnnotations: authoritativeAnnotations,
                    authoritativeActivityState: true
                ), let finalized = finalizeDecodedSummary(decoded) {
                    upserts.append(finalized)
                }
            }
        }
        return (upserts, deletes, rawEntryCount)
    }

    internal static func extractUnknownProtoFieldName(from message: String) -> String? {
        guard let markerRange = message.range(of: "unknown field \"") else { return nil }
        let rest = message[markerRange.upperBound...]
        guard let endQuote = rest.firstIndex(of: "\"") else { return nil }
        return String(rest[..<endQuote])
    }

}
