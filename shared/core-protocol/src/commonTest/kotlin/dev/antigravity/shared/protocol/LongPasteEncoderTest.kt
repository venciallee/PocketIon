package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.LongText
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LongPasteEncoderTest {

    private fun buildLongText(prefix: String, lines: Int = 25): String =
        (1..lines).joinToString("\n") { "$prefix line $it" }

    private fun pictureChip(): ComposerAttachmentChip =
        ComposerAttachmentChip(
            id = "img-1",
            kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "sample.png",
            mimeType = "image/png",
            inlinePayload = "iVBORw0KGgo=",
        )

    @Test
    fun rpcClientEncodesCardPlusWordsTwoCardsOnlyCardSlashCardAndCardWithPicture() {
        val cardA = buildLongText("Synthetic log A")
        val cardB = buildLongText("Synthetic log B")
        val slashCard = "/plan\n" + buildLongText("Do not execute as slash")
        val chipA = ComposerAttachmentChip.pastedText(id = "p-a", text = cardA)
        val chipB = ComposerAttachmentChip.pastedText(id = "p-b", text = cardB)
        val slashChip = ComposerAttachmentChip.pastedText(id = "p-slash", text = slashCard)
        val img = pictureChip()

        // 1. Card + words
        val cardAndWords = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = "Please summarize",
            attachments = listOf(chipA),
        )
        assertEquals(2, cardAndWords.items.size)
        assertEquals("$cardA\n\n", cardAndWords.items[0].jsonObject["text"]?.jsonPrimitive?.content)
        assertEquals("Please summarize", cardAndWords.items[1].jsonObject["text"]?.jsonPrimitive?.content)
        assertTrue(cardAndWords.mediaEntries.isEmpty())

        // 2. Two cards
        val twoCards = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = "",
            attachments = listOf(chipA, chipB),
        )
        assertEquals(2, twoCards.items.size)
        assertEquals("$cardA\n\n", twoCards.items[0].jsonObject["text"]?.jsonPrimitive?.content)
        assertEquals(cardB, twoCards.items[1].jsonObject["text"]?.jsonPrimitive?.content)
        assertTrue(twoCards.mediaEntries.isEmpty())

        // 3. Only a card — never produces "Inspect attached context"
        val onlyCard = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = "",
            attachments = listOf(chipA),
        )
        assertEquals(1, onlyCard.items.size)
        assertEquals(cardA, onlyCard.items[0].jsonObject["text"]?.jsonPrimitive?.content)
        assertFalse(
            onlyCard.items.any {
                it.jsonObject["text"]?.jsonPrimitive?.content?.contains("Inspect attached context", ignoreCase = true) == true
            },
        )
        assertTrue(onlyCard.mediaEntries.isEmpty())

        // 4. Card containing `/plan` must emit raw text item (NOT slash command item)
        val slashEncoded = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = "",
            attachments = listOf(slashChip),
        )
        assertEquals(1, slashEncoded.items.size)
        assertEquals(slashCard, slashEncoded.items[0].jsonObject["text"]?.jsonPrimitive?.content)
        assertEquals(null, slashEncoded.items[0].jsonObject["item"])
        assertTrue(slashEncoded.mediaEntries.isEmpty())

        // 5. Card + picture — zero media entry for pasted card, one media entry for picture
        val cardAndPicture = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = "Compare with screenshot",
            attachments = listOf(chipA, img),
        )
        assertEquals(2, cardAndPicture.items.size)
        assertEquals("$cardA\n\n", cardAndPicture.items[0].jsonObject["text"]?.jsonPrimitive?.content)
        assertEquals("Compare with screenshot", cardAndPicture.items[1].jsonObject["text"]?.jsonPrimitive?.content)
        assertEquals(1, cardAndPicture.mediaEntries.size)
        assertEquals("image/png", cardAndPicture.mediaEntries[0]["mimeType"]?.jsonPrimitive?.content)
    }

    @Test
    fun directOnePlatformCodecEncodesPastedTextAsTextItemsAndNeverAsMedia() {
        val cardA = buildLongText("Direct cloud log A")
        val cardB = buildLongText("Direct cloud log B")
        val slashCard = "/plan\n" + buildLongText("Direct slash text")
        val chipA = ComposerAttachmentChip.pastedText(id = "dp-a", text = cardA)
        val chipB = ComposerAttachmentChip.pastedText(id = "dp-b", text = cardB)
        val slashChip = ComposerAttachmentChip.pastedText(id = "dp-slash", text = slashCard)
        val img = pictureChip()

        // Card + words
        val cardWordsBytes = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId = "cas-1",
            messageText = "Check errors",
            attachments = listOf(chipA),
        )
        val cardWordsText = cardWordsBytes.decodeToString()
        assertTrue(cardWordsText.contains("Direct cloud log A line 1"))
        assertTrue(cardWordsText.contains("Check errors"))
        assertFalse(cardWordsText.contains("Inspect attached context"))

        // Two cards
        val twoCardsText = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId = "cas-1",
            messageText = "",
            attachments = listOf(chipA, chipB),
        ).decodeToString()
        assertTrue(twoCardsText.contains("Direct cloud log A line 1"))
        assertTrue(twoCardsText.contains("Direct cloud log B line 1"))
        assertFalse(twoCardsText.contains("text/plain"))

        // Only a card
        val onlyCardText = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId = "cas-1",
            messageText = "",
            attachments = listOf(chipA),
        ).decodeToString()
        assertTrue(onlyCardText.contains("Direct cloud log A line 1"))
        assertFalse(onlyCardText.contains("Inspect attached context"))
        assertFalse(onlyCardText.contains("text/plain"))

        // Card containing `/plan` must NOT encode slash command item
        val slashBytes = DirectOnePlatformCodec.encodeSendUserCascadeMessageRequest(
            cascadeId = "cas-1",
            messageText = "",
            attachments = listOf(slashChip),
        )
        val slashText = slashBytes.decodeToString()
        assertTrue(slashText.contains("/plan"))
        assertTrue(slashText.contains("Direct slash text line 1"))
        assertFalse(slashText.contains("text/plain"))

        // Card + picture: image/png media present, text/plain media absent
        val cardPictureText = DirectOnePlatformCodec.encodeStartCascadeRequest(
            initialPrompt = "Explain both",
            attachments = listOf(chipA, img),
        ).decodeToString()
        assertTrue(cardPictureText.contains("Direct cloud log A line 1"))
        assertTrue(cardPictureText.contains("Explain both"))
        assertTrue(cardPictureText.contains("image/png"))
        assertFalse(cardPictureText.contains("text/plain"))
        assertFalse(cardPictureText.contains("Inspect attached context"))
    }
}
