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
        guard let sound else { return showVoiceProblem(.unavailable) }
        let name = "\(message.id).\(sound.pathExtension)"
        message.soundName = name
        let link = link(for: message.target)
        guard link.isOk || message.target.mayWait else {
            keep(message.moved(to: .notSent))
            WatchHaptics.failure()
            return showToast(link.blockedAnswerWords(language) ?? PocketIonWords.notSent(language))
        }
        let queued = message.moved(to: link.isOk ? .transcribing : .queued, waitingFor: link.queuedReason(language))
        keep(queued)
        soundsOnTheWay.insert(queued.id)
        let folder = Self.soundFolder
        let destination = folder.appending(path: name)
        Self.transportQueue.async { [weak self] in
            do {
                try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                try FileManager.default.moveItem(at: sound, to: destination)
            } catch {
                Self.logger.error("A recording could not be kept: \(error.localizedDescription, privacy: .public)")
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    self.soundsOnTheWay.remove(queued.id)
                    self.keepMessages(self.queuedMessages.removing(queued.id))
                    self.showVoiceProblem(.unavailable)
                }
                return
            }
            Task { @MainActor [weak self] in
                self?.deliverSound(queued)
            }
        }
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

    /// Re-dispatches any recording left in `.transcribing` across a Watch app restart when no
    /// matching `WCSession` file transfer is still in flight, preventing a 2-minute stuck spinner.
    func resumeOrphanedTranscriptions() {
        #if canImport(WatchConnectivity) && os(watchOS)
        guard !isVerificationMode, WCSession.isSupported() else { return }
        let orphans = queuedMessages.filter {
            $0.stage == .transcribing && $0.soundName != nil && !soundsOnTheWay.contains($0.id)
        }
        guard !orphans.isEmpty else { return }
        Self.transportQueue.async { [weak self] in
            let session = WCSession.default
            guard session.activationState == .activated else { return }
            let inFlightIds = Set(
                session.outstandingFileTransfers.compactMap { transfer in
                    transfer.file.metadata.flatMap(WatchVoiceFileNote.init)?.sessionId
                }
            )
            let missing = orphans.filter { !inFlightIds.contains($0.id) }
            guard !missing.isEmpty else { return }
            Task { @MainActor [weak self] in
                guard let self else { return }
                for message in missing where self.queuedMessages.contains(where: { $0.id == message.id && $0.stage == .transcribing }) {
                    self.sendFile(message)
                }
            }
        }
        #endif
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
        guard let message = queuedMessages.first(where: { $0.commandId == response.sessionId }) else { return }
        let cameAsMessage = messagesOnTheWay.remove(message.id) != nil
        soundsOnTheWay.remove(message.id)
        let words = response.committedText.trimmingCharacters(in: .whitespacesAndNewlines)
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
        guard !isVerificationMode else { return }
        let waiting = Set(queuedMessages.compactMap(\.soundName))
        let folder = Self.soundFolder
        Self.transportQueue.async {
            guard let names = try? FileManager.default.contentsOfDirectory(atPath: folder.path(percentEncoded: false)) else {
                return
            }
            for name in names where !waiting.contains(name) {
                do {
                    try FileManager.default.removeItem(at: folder.appending(path: name))
                } catch {
                    Self.logger.error("A recording could not be removed: \(error.localizedDescription, privacy: .public)")
                }
            }
        }
    }

    private func deliverSound(_ message: WatchLocalQueuedMessage) {
        #if canImport(WatchConnectivity) && os(watchOS)
        guard let url = soundURL(of: message) else {
            Self.logger.error("A recording is gone before it was sent")
            return notHeard(message, .other)
        }
        soundsOnTheWay.insert(message.id)
        let isPhoneReachableSnapshot = isPhoneReachable
        let localeHint = Locale.preferredLanguages.first
        let command = message.target.command(id: message.id, createdAt: message.createdAt)
        let telemetry = self.telemetry
        Self.transportQueue.async { [weak self] in
            let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchVoiceDeliver)
            guard let sound = try? Data(contentsOf: url) else {
                WatchPerfSignpost.end(WatchPerfSignpost.watchVoiceDeliver, signpost)
                Self.logger.error("A recording is gone before it was sent")
                Task { @MainActor [weak self] in
                    self?.soundsOnTheWay.remove(message.id)
                    self?.notHeard(message, .other)
                }
                return
            }
            let session = WCSession.default
            let isReachable = session.activationState == .activated && (session.isReachable || isPhoneReachableSnapshot)
            guard WatchVoiceDelivery.pick(byteCount: sound.count, isReachable: isReachable) == .message else {
                WatchPerfSignpost.end(WatchPerfSignpost.watchVoiceDeliver, signpost)
                Task { @MainActor [weak self] in self?.sendFile(message) }
                return
            }
            let request = WatchVoiceAudioRequest(
                sessionId: message.id,
                pcm16MonoData: sound,
                localeHint: localeHint,
                command: command,
                format: .aac
            )
            guard let payload = WatchConnectivityCodec.encodeVoiceAudioRequestPayload(request) else {
                WatchPerfSignpost.end(WatchPerfSignpost.watchVoiceDeliver, signpost)
                Task { @MainActor [weak self] in self?.sendFile(message) }
                return
            }
            telemetry.recordVoiceSent(asFile: false)
            Task { @MainActor [weak self] in
                self?.messagesOnTheWay.insert(message.id)
            }
            session.sendMessageNonisolated(
                payload,
                replyHandler: { [weak self] reply in
                    WatchPerfSignpost.end(WatchPerfSignpost.watchVoiceDeliver, signpost)
                    let response = WatchConnectivityCodec.decodeVoiceTranscriptResponsePayload(reply)
                    Task { @MainActor [weak self] in
                        self?.recordLivePhoneContact()
                        self?.receive(response ?? WatchVoiceTranscriptResponse(
                            sessionId: message.id, committedText: "", commandAck: WatchCommandAck(accepted: false), failure: .other
                        ))
                    }
                },
                errorHandler: { [weak self] error in
                    WatchPerfSignpost.end(WatchPerfSignpost.watchVoiceDeliver, signpost)
                    telemetry.recordCommandFailed()
                    Self.logger.info("The recording goes as a file: \(error.localizedDescription, privacy: .public)")
                    Task { @MainActor [weak self] in self?.sendFile(message) }
                }
            )
        }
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
        let telemetry = self.telemetry
        Self.transportQueue.async {
            let signpost = WatchPerfSignpost.begin(WatchPerfSignpost.watchVoiceDeliver)
            let metadata = note.metadata
            WCSession.default.transferFile(url, metadata: metadata)
            telemetry.recordVoiceSent(asFile: true)
            WatchPerfSignpost.end(WatchPerfSignpost.watchVoiceDeliver, signpost)
        }
        #endif
    }

    /// watchOS gave up on a file.
    func fileFailed(_ id: String) {
        soundsOnTheWay.remove(id)
        guard let message = queuedMessages.first(where: { $0.id == id }), message.stage != .notSent else { return }
        notHeard(message, .other)
    }

    func cancelTransfers(of commandId: String) {
        soundsOnTheWay.remove(commandId)
        messagesOnTheWay.remove(commandId)
        #if canImport(WatchConnectivity) && os(watchOS)
        guard !isVerificationMode else { return }
        Self.transportQueue.async {
            let session = WCSession.default
            guard session.activationState == .activated else { return }
            for transfer in session.outstandingUserInfoTransfers
            where WatchConnectivityCodec.decodeCommandPayload(transfer.userInfo)?.id == commandId {
                transfer.cancel()
            }
            for transfer in session.outstandingFileTransfers
            where transfer.file.metadata.flatMap(WatchVoiceFileNote.init)?.sessionId == commandId {
                transfer.cancel()
            }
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
