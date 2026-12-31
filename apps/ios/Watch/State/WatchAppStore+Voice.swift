import AntigravityData
import Foundation
import os
#if canImport(WatchConnectivity) && os(watchOS)
import WatchConnectivity
#endif

// What was said, from the microphone until the conversation shows it. The sound carries its command: the iPhone writes it
// down and sends it by itself, so the wrist may go down as soon as the finger lifts.
extension WatchAppStore {
    private nonisolated static let logger = Logger(subsystem: "com.thousandtimes.pocketion", category: "WatchVoice")
    private static let notUnderstoodStays: Duration = .seconds(4)
    private static let sampleTranscription: Duration = .milliseconds(1200)

    /// The Watch speaks the language of the iPhone app.
    public var language: AppLanguage { snapshot.language }

    // MARK: - Whom you speak to

    /// A new task goes to the chosen computer, or to the last one that was online when all are shown.
    public var newTaskTarget: WatchVoiceTarget {
        .newTask(deviceId: snapshot.resolveNewVoiceTaskTargetDevice(lastUsedOnlineDeviceId: lastUsedOnlineDeviceId)?.id)
    }

    func wireVoice() {
        voice.isSample = isVerificationMode
        voice.usesDictation = { [weak self] in self.map { !$0.canPhoneHear } ?? false }
        voice.nameOf = { [weak self] target in self?.name(of: target) ?? "" }
        voice.onDictate = { [weak self] target in
            Task { @MainActor in
                switch await WatchSystemDictation.present() {
                case .said(let words): self?.send(words, to: target)
                case .closed: break
                case .couldntOpen: self?.showDictationProblem()
                }
            }
        }
        voice.onWords = { [weak self] target, words in
            let words = words.trimmingCharacters(in: .whitespacesAndNewlines)
            if !words.isEmpty { self?.send(words, to: target) }
        }
        voice.onSend = { [weak self] target, sound in self?.sendSpoken(sound, to: target) }
        voice.beforeRecording = { [weak self] in await self?.stopSayingStatus().value }
        voice.onProblem = { [weak self] _, problem in self?.showVoiceProblem(problem) }
    }

    private var canPhoneHear: Bool {
        if let verifyLinkStateOverride { return verifyLinkStateOverride != .phoneUnreachable }
        return isVerificationMode || isPhoneReachable
    }

    private func device(of target: WatchVoiceTarget) -> WatchDeviceSnapshot? {
        guard case .newTask(let deviceId) = target else { return nil }
        return snapshot.devices.first { $0.id == deviceId }
    }

    private func name(of target: WatchVoiceTarget) -> String {
        switch target {
        case .newTask: return device(of: target)?.name ?? snapshot.activeDeviceName
        case .reply(let cascadeId): return session(for: cascadeId)?.title ?? PocketIonWords.conversation(language)
        case .answer: return PocketIonWords.theQuestion(language)
        }
    }

    private func link(for target: WatchVoiceTarget) -> WatchLinkState {
        if let cascadeId = target.cascadeId { return linkState(for: session(for: cascadeId)) }
        if let verifyLinkStateOverride { return verifyLinkStateOverride }
        return WatchLinkState.resolve(
            isPhoneReachable: isVerificationMode || isPhoneReachable,
            phoneOnline: hasSyncedFromPhone ? snapshot.phoneOnline : true,
            hostOnline: device(of: target)?.isOnline ?? snapshot.activeDeviceOnline,
            hostName: name(of: target),
            needsSignIn: device(of: target).map { $0.needsSignIn == true } ?? snapshot.needsSignIn
        )
    }

    // MARK: - Starting without a finger

    /// From the watch face, the Action Button and Siri.
    public func openNewVoiceTask() {
        voice.cancel()
        navigationPath = []
        guard canStartVoiceTask else { return }
        startSpeaking(newTaskTarget)
    }

    public func openVoiceInput(for cascadeId: String? = nil) {
        guard let cascadeId else { return openNewVoiceTask() }
        voice.cancel()
        if focusedCascadeId != cascadeId { navigationPath = [.chat(cascadeId: cascadeId)] }
        let question = session(for: cascadeId)?.question
        startSpeaking(question.map { .answer(cascadeId: cascadeId, requestId: $0.requestId) } ?? .reply(cascadeId: cascadeId))
    }

    /// The microphone starts only while the app is in front.
    private func startSpeaking(_ target: WatchVoiceTarget) {
        if isSceneActive || isVerificationMode {
            voice.activate(target)
        } else {
            waitingVoiceTarget = target
        }
    }

    func startWaitingVoice() {
        guard let target = waitingVoiceTarget else { return }
        waitingVoiceTarget = nil
        voice.activate(target)
    }

    private func showDictationProblem() {
        WatchHaptics.failure()
        showToast(PocketIonWords.couldntDictate(language))
    }

    private func showVoiceProblem(_ problem: WatchVoiceEngine.Problem) {
        WatchHaptics.failure()
        switch problem {
        case .notAllowed:
            showToast("\(PocketIonWords.microphoneOff(language)). \(PocketIonWords.turnOnMicrophone(language))")
        case .unavailable:
            showToast(PocketIonWords.couldntRecord(language))
        }
    }

    // MARK: - Sending

    func sendSpoken(_ sound: URL?, to target: WatchVoiceTarget) {
        var message = newMessage(for: target, stage: .transcribing)
        guard !isVerificationMode else { return sendSample(message) }
        do {
            guard let sound else { return showVoiceProblem(.unavailable) }
            let name = "\(message.id).\(sound.pathExtension)"
            try FileManager.default.createDirectory(at: Self.soundFolder, withIntermediateDirectories: true)
            try FileManager.default.moveItem(at: sound, to: Self.soundFolder.appending(path: name))
            message.soundName = name
        } catch {
            Self.logger.error("A recording could not be kept: \(error.localizedDescription, privacy: .public)")
            return showVoiceProblem(.unavailable)
        }
        deliver(message)
    }

    /// Words that need no writing down: from the system's dictation page, or a second try.
    func send(_ words: String, to target: WatchVoiceTarget) {
        deliver(newMessage(for: target, stage: .starting).saying(words, stage: .starting))
    }

    /// Not sent · Send again
    public func retryQueuedMessage(commandId: String) {
        guard let message = queuedMessages.first(where: { $0.commandId == commandId }) else { return }
        let again = message.again()
        keepMessages(queuedMessages.map { $0.id == commandId ? again : $0 })
        if isVerificationMode, message.text.isEmpty { sendSample(again, isRetry: true) } else { deliver(again) }
    }

    /// Sound the iPhone couldn't write down without a network.
    func sendWaitingSound() {
        for message in queuedMessages where message.stage == .queued && message.soundName != nil && !soundsOnTheWay.contains(message.id) {
            deliver(message)
        }
    }

    private func newMessage(for target: WatchVoiceTarget, stage: WatchOutgoingStage) -> WatchLocalQueuedMessage {
        let id = UUID().uuidString
        var message = WatchLocalQueuedMessage(
            commandId: id,
            cascadeId: target.cascadeId ?? WatchLocalQueuedMessage.standInId(for: id),
            isNewTask: target.isNewTask,
            title: target.isNewTask ? "" : name(of: target),
            text: "",
            stage: stage
        )
        switch target {
        case .newTask(let deviceId): message.deviceId = deviceId
        case .answer(let cascadeId, let requestId):
            message.questionId = requestId
            message.deviceId = session(for: cascadeId)?.hostId
        case .reply(let cascadeId):
            message.deviceId = session(for: cascadeId)?.hostId
            message.lastStepIndex = lastStepIndex(of: cascadeId)
        }
        return message
    }

    private func deliver(_ message: WatchLocalQueuedMessage) {
        let link = link(for: message.target)
        guard link.isOk || message.target.mayWait else {
            keep(message.moved(to: .notSent))
            WatchHaptics.failure()
            return showToast(link.blockedAnswerWords(language) ?? PocketIonWords.notSent(language))
        }
        if message.soundName != nil {
            keep(message.moved(to: link.isOk ? .transcribing : .queued, waitingFor: link.queuedReason(language)))
            deliverSound(message)
        } else {
            deliverWords(message, link)
        }
    }

    private func deliverWords(_ message: WatchLocalQueuedMessage, _ link: WatchLinkState) {
        let command = message.target.command(id: message.id, text: message.text, createdAt: message.createdAt)
        guard message.target.mayWait else {
            keep(message.moved(to: .starting))
            Task { [weak self] in
                guard let self else { return }
                let ack = await self.sendLiveCommandWithReply(command)
                self.settle(message, with: ack)
            }
            return
        }
        if link.isOk {
            show(message)
        } else {
            keep(message.moved(to: .queued, waitingFor: link.queuedReason(language)))
        }
        sendQueuedMessageCommand(command)
    }

    /// The iPhone has the words, or is about to get them.
    private func show(_ message: WatchLocalQueuedMessage) {
        guard !message.isNewTask else { return keep(message.moved(to: .starting)) }
        keepMessages(queuedMessages.removing(message.id))
        echo(WatchChatBubbleItem(id: "sent-\(message.id)", isUser: true, isVoiceInput: true, text: message.text), in: message.cascadeId)
    }

    // MARK: - The iPhone's answer

    func receive(_ response: WatchVoiceTranscriptResponse) {
        let cameAsMessage = messagesOnTheWay.remove(response.sessionId) != nil
        soundsOnTheWay.remove(response.sessionId)
        let inFlightMeta = inFlightVoiceTargets.removeValue(forKey: response.sessionId)
        let words = response.committedText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let message = queuedMessages.first(where: { $0.commandId == response.sessionId }) else {
            // If a live snapshot already settled the transcribing row before the reply arrived,
            // still echo the transcribed words if the open conversation doesn't show them yet.
            if let inFlightMeta,
               !inFlightMeta.target.isNewTask,
               response.commandAck?.accepted == true,
               !words.isEmpty {
                let alreadyShown = session(for: inFlightMeta.cascadeId).map { existing in
                    displayedMessages(for: existing).contains {
                        $0.isUser && $0.text.trimmingCharacters(in: .whitespacesAndNewlines) == words
                    }
                } ?? false
                if !alreadyShown {
                    echo(
                        WatchChatBubbleItem(
                            id: "sent-\(response.sessionId)",
                            isUser: true,
                            isVoiceInput: true,
                            text: words
                        ),
                        in: inFlightMeta.cascadeId
                    )
                }
                WatchHaptics.success()
            }
            return
        }
        if let ack = response.commandAck {
            guard ack.accepted || !words.isEmpty else { return notHeard(message, response.failure ?? .notUnderstood) }
            settle(message.saying(words, stage: .starting).withoutSound(), with: ack)
        } else if cameAsMessage {
            // An older iPhone takes the packed sound for something else. It can read it as a file.
            sendFile(message)
        } else if words.isEmpty {
            notHeard(message, response.failure ?? .notUnderstood)
        } else {
            deliver(message.saying(words, stage: .starting).withoutSound())
        }
    }

    private func settle(_ message: WatchLocalQueuedMessage, with ack: WatchCommandAck) {
        if ack.accepted {
            let link = link(for: message.target)
            if link.isOk { show(message) } else { keep(message.moved(to: .queued, waitingFor: link.queuedReason(language))) }
            WatchHaptics.success()
            if link.isOk { say(WatchSpokenStatus.sentence(name(of: message.target), PocketIonWords.sent(language), language)) }
        } else {
            keep(message.moved(to: .notSent))
            WatchHaptics.failure()
            showToast(ack.reason ?? PocketIonWords.notSent(language))
        }
        if let updated = ack.updatedSnapshot { applyReceivedSnapshot(updated) }
    }

    private func notHeard(_ message: WatchLocalQueuedMessage, _ failure: WatchVoiceFailure) {
        WatchHaptics.failure()
        switch failure {
        case .notUnderstood:
            keep(message.withoutSound().moved(to: .notUnderstood))
            Task { [weak self] in
                try? await Task.sleep(for: Self.notUnderstoodStays)
                guard let self else { return }
                self.keepMessages(self.queuedMessages.removing(message.id))
            }
        case .noNetwork where message.target.mayWait:
            keep(message.moved(to: .queued, waitingFor: PocketIonWords.noNetwork(language)))
        case .noNetwork, .speechOff, .signIn, .other:
            keep(message.moved(to: .notSent))
            showToast(failure.words(language))
        }
    }

    // MARK: - The recording

    private static var soundFolder: URL { URL.applicationSupportDirectory.appending(path: "Voice") }

    private func soundURL(of message: WatchLocalQueuedMessage) -> URL? {
        message.soundName.map { Self.soundFolder.appending(path: $0) }
    }

    /// Recordings nothing waits for anymore.
    func removeOldSounds() {
        guard !isVerificationMode,
              let names = try? FileManager.default.contentsOfDirectory(atPath: Self.soundFolder.path(percentEncoded: false))
        else { return }
        let waiting = Set(queuedMessages.compactMap(\.soundName))
        for name in names where !waiting.contains(name) {
            do {
                try FileManager.default.removeItem(at: Self.soundFolder.appending(path: name))
            } catch {
                Self.logger.error("A recording could not be removed: \(error.localizedDescription, privacy: .public)")
            }
        }
    }

    private func deliverSound(_ message: WatchLocalQueuedMessage) {
        #if canImport(WatchConnectivity) && os(watchOS)
        guard let url = soundURL(of: message), let sound = try? Data(contentsOf: url) else {
            Self.logger.error("A recording is gone before it was sent")
            return notHeard(message, .other)
        }
        let session = WCSession.default
        let isReachable = session.activationState == .activated && session.isReachable
        guard WatchVoiceDelivery.pick(byteCount: sound.count, isReachable: isReachable) == .message else {
            return sendFile(message)
        }
        let request = WatchVoiceAudioRequest(
            sessionId: message.id,
            pcm16MonoData: sound,
            localeHint: Locale.preferredLanguages.first,
            command: message.target.command(id: message.id, createdAt: message.createdAt),
            format: .aac
        )
        guard let payload = WatchConnectivityCodec.encodeVoiceAudioRequestPayload(request) else { return sendFile(message) }
        soundsOnTheWay.insert(message.id)
        messagesOnTheWay.insert(message.id)
        inFlightVoiceTargets[message.id] = (target: message.target, cascadeId: message.cascadeId)
        session.sendMessageNonisolated(
            payload,
            replyHandler: { [weak self] reply in
                let response = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(reply)
                Task { @MainActor [weak self] in
                    self?.receive(response ?? WatchVoiceTranscriptResponse(
                        sessionId: message.id, committedText: "", commandAck: WatchCommandAck(accepted: false), failure: .other
                    ))
                }
            },
            errorHandler: { [weak self] error in
                Self.logger.info("The recording goes as a file: \(error.localizedDescription, privacy: .public)")
                Task { @MainActor [weak self] in self?.sendFile(message) }
            }
        )
        #endif
    }

    /// The iPhone acts on it once, also when the message before did arrive.
    private func sendFile(_ message: WatchLocalQueuedMessage) {
        #if canImport(WatchConnectivity) && os(watchOS)
        messagesOnTheWay.remove(message.id)
        guard queuedMessages.contains(where: { $0.id == message.id }) else { return }
        guard let url = soundURL(of: message), WCSession.default.activationState == .activated else {
            return notHeard(message, .other)
        }
        // A file may arrive late, and an answer may not. So for an answer the words come back, and the Watch sends them.
        let command = message.target.mayWait ? message.target.command(id: message.id, createdAt: message.createdAt) : nil
        let note = WatchVoiceFileNote(sessionId: message.id, localeHint: Locale.preferredLanguages.first, command: command)
        soundsOnTheWay.insert(message.id)
        inFlightVoiceTargets[message.id] = (target: message.target, cascadeId: message.cascadeId)
        WCSession.default.transferFile(url, metadata: note.metadata)
        #endif
    }

    /// watchOS gave up on a file.
    func fileFailed(_ id: String) {
        soundsOnTheWay.remove(id)
        inFlightVoiceTargets.removeValue(forKey: id)
        guard let message = queuedMessages.first(where: { $0.id == id }), message.stage != .notSent else { return }
        notHeard(message, .other)
    }

    func cancelTransfers(of commandId: String) {
        soundsOnTheWay.remove(commandId)
        messagesOnTheWay.remove(commandId)
        inFlightVoiceTargets.removeValue(forKey: commandId)
        #if canImport(WatchConnectivity) && os(watchOS)
        guard !isVerificationMode, WCSession.default.activationState == .activated else { return }
        for transfer in WCSession.default.outstandingUserInfoTransfers
        where WatchConnectivityCodec.decodeCommandPayload(transfer.userInfo)?.id == commandId {
            transfer.cancel()
        }
        for transfer in WCSession.default.outstandingFileTransfers
        where transfer.file.metadata.flatMap(WatchVoiceFileNote.init)?.sessionId == commandId {
            transfer.cancel()
        }
        #endif
    }

    // MARK: - What waits

    private func keep(_ message: WatchLocalQueuedMessage) {
        keepMessages(queuedMessages.replacing(message))
    }

    func keepMessages(_ messages: [WatchLocalQueuedMessage]) {
        guard messages != queuedMessages else { return }
        queuedMessages = messages
        persistQueuedMessages()
        scheduleQueueExpiryCheckIfNeeded()
        removeOldSounds()
    }

    // MARK: - Samples

    /// What becomes of a recording in samples: `--watch-voice-outcome nothing` or `lost`. The second try always arrives.
    private static var sampleOutcome: String? { launchArgument("--watch-voice-outcome") }

    private func sendSample(_ message: WatchLocalQueuedMessage, isRetry: Bool = false) {
        let link = link(for: message.target)
        guard link.isOk else { return keep(message.moved(to: .queued, waitingFor: link.queuedReason(language))) }
        keep(message.moved(to: .transcribing))
        Task { [weak self] in
            try? await Task.sleep(for: Self.sampleTranscription)
            guard let self, self.queuedMessages.contains(where: { $0.id == message.id }) else { return }
            switch isRetry ? nil : Self.sampleOutcome {
            case "nothing": self.notHeard(message, .notUnderstood)
            case "lost": self.notHeard(message, .other)
            default:
                let words = message.isNewTask
                    ? WatchVerificationFixtures.sampleNewTaskWords
                    : WatchVerificationFixtures.sampleReplyWords
                self.settle(message.saying(words, stage: .starting), with: WatchCommandAck(accepted: true))
            }
        }
    }
}

extension WatchLocalQueuedMessage {
    fileprivate func withoutSound() -> WatchLocalQueuedMessage {
        var copy = self
        copy.soundName = nil
        return copy
    }

    /// As the conversation shows it.
    func bubble(_ language: AppLanguage) -> WatchChatBubbleItem {
        let words: String
        switch stage {
        case _ where !text.isEmpty: words = text
        case .transcribing: words = PocketIonWords.transcribing(language)
        case .notUnderstood: words = PocketIonWords.didntCatchThat(language)
        case .starting, .queued, .notSent: words = PocketIonWords.voiceMessage(language)
        }
        let isWaiting = stage == .queued || stage == .notSent
        return WatchChatBubbleItem(
            id: isWaiting ? "queued-\(commandId)" : "spoken-\(commandId)",
            isUser: true,
            isVoiceInput: true,
            text: words,
            deliveryState: isWaiting ? state : nil,
            queuedReason: bubbleReason,
            commandId: commandId,
            queuedAt: createdAt
        )
    }
}
