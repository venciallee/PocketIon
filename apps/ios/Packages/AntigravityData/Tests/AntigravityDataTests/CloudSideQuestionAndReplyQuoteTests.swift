import AntigravityData
import Foundation
import XCTest

final class CloudSideQuestionAndReplyQuoteTests: XCTestCase {

    private func encodeStringField1(_ value: String) -> Data {
        let utf8 = Array(value.utf8)
        var bytes: [UInt8] = [0x0A]
        var n = utf8.count
        while n >= 0x80 {
            bytes.append(UInt8((n & 0x7F) | 0x80))
            n >>= 7
        }
        bytes.append(UInt8(n))
        bytes.append(contentsOf: utf8)
        return Data(bytes)
    }

    func testAskSideQuestionCodecAndCapabilityMapping() {
        let req = DirectOnePlatformCodec.encodeAskSideQuestionRequest(
            conversationId: "v1/default/conv-123",
            question: "Why a token bucket?",
            modelEnumNumber: 1026
        )
        let raw = String(decoding: req, as: UTF8.self)
        XCTAssertTrue(raw.contains("v1/default/conv-123"))
        XCTAssertTrue(raw.contains("Why a token bucket?"))

        let answerBytes = encodeStringField1("It smooths bursts while bounding steady-state rate.")
        XCTAssertEqual(
            DirectOnePlatformCodec.decodeAskSideQuestionResponse(answerBytes),
            "It smooths bursts while bounding steady-state rate."
        )
        XCTAssertEqual(DirectOnePlatformCodec.decodeAskSideQuestionResponse(Data()), "")

        XCTAssertEqual(HostCapability.capability(forMethod: "SendSideQuestion"), .sideQuestion)
        XCTAssertNil(HostCapability.capability(forMethod: "AskSideQuestion"))
    }

    func testReplyQuoteChipFormattingAndWireEncoding() {
        let passage = "First line\r\n\r\nSecond line"
        let quoteChip = ComposerAttachmentChip.replyQuote(id: "q-1", text: passage)
        let pictureChip = ComposerAttachmentChip(
            id: "img-1",
            kind: .imageScreenshot,
            label: "shot.png",
            targetUri: "attachment://shot.png",
            mimeType: "image/png",
            inlineBase64Data: "iVBORw0KGgo="
        )

        XCTAssertTrue(quoteChip.isReplyQuote)
        XCTAssertTrue(quoteChip.isInlineTextCard)
        XCTAssertTrue(quoteChip.isAboveTextAttachment)
        XCTAssertFalse(quoteChip.isPastedText)
        XCTAssertEqual(quoteChip.decodedReplyQuote, passage)
        XCTAssertEqual(quoteChip.formattedReplyQuoteBlock, "> First line\n>\n> Second line")
        XCTAssertEqual(quoteChip.decodedPromptTextItem, "> First line\n>\n> Second line")
        XCTAssertNil(pictureChip.decodedPromptTextItem)

        let encoded = AntigravityRPCClient.buildUserCascadeMessagePayloadItems(
            message: "Can we simplify this?",
            attachments: [quoteChip, pictureChip]
        )
        XCTAssertEqual(encoded.items.count, 2)
        XCTAssertEqual(encoded.items[0].objectValue?["text"]?.stringValue, "> First line\n>\n> Second line\n\n")
        XCTAssertEqual(encoded.items[1].objectValue?["text"]?.stringValue, "Can we simplify this?")
        XCTAssertEqual(encoded.mediaItems.count, 1)
        XCTAssertEqual(encoded.mediaItems[0].objectValue?["mimeType"]?.stringValue, "image/png")

        let cloudData = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId: "cas-cloud-1",
            messageText: "Can we simplify this?",
            attachments: [quoteChip]
        )
        let cloudText = String(decoding: cloudData, as: UTF8.self)
        XCTAssertTrue(cloudText.contains("> First line\n>\n> Second line"))
        XCTAssertTrue(cloudText.contains("Can we simplify this?"))
        XCTAssertFalse(cloudText.contains("text/plain"))
    }

    @MainActor
    func testSessionStoreQuoteReplyDeduplicatesAndCloudSideQuestionSupport() {
        let host = RemoteHostInstance(
            instanceId: "test-host-quote",
            hostname: "Dev Mac",
            channel: .cloudRelay,
            endpointURL: URL(string: "https://example.invalid/r/test-host-quote")!,
            isOnline: true
        )
        let store = AntigravitySessionStore(activeHost: host, createInitialRPCClient: false)
        store.isVerificationMode = false
        store.quoteReplyToComposer("  Keep this invariant intact.  ")
        store.quoteReplyToComposer("Keep this invariant intact.")
        XCTAssertEqual(store.composerAttachments.count, 1)
        XCTAssertTrue(store.composerAttachments[0].isReplyQuote)
        XCTAssertEqual(store.composerAttachments[0].decodedReplyQuote, "Keep this invariant intact.")

        store.activeCascadeId = "cas-cloud-42"
        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-cloud-42",
                title: "Cloud Thread",
                workspaceUri: "file:///workspace",
                status: .done,
                stepCount: 2,
                isCloud: true
            )
        ]
        XCTAssertTrue(store.isSideQuestionSupportedForActiveConversation)

        store.summaries = [
            CascadeSummary(
                cascadeId: "cas-desktop-42",
                title: "Local Thread",
                workspaceUri: "file:///Users/demo/project",
                status: .done,
                stepCount: 2,
                isCloud: false
            )
        ]
        store.activeCascadeId = "cas-desktop-42"
        XCTAssertFalse(store.isSideQuestionSupportedForActiveConversation)
    }
}
