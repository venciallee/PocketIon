package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ComposerAttachmentChip
import dev.antigravity.shared.model.ComposerDraft
import dev.antigravity.shared.model.ComposerDraftPart
import dev.antigravity.shared.model.ComposerNameRef
import dev.antigravity.shared.model.ContextScopeKind
import dev.antigravity.shared.model.PromptCapsuleKind
import dev.antigravity.shared.model.SemanticIcon
import dev.antigravity.shared.model.SlashCommandCategory
import dev.antigravity.shared.model.SlashCommandItem
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class OrderedDraftPayloadEncoderTest {
    @Test
    fun compareAWithBThenXEmitsExactOrder() {
        val fileA = ComposerNameRef(
            kind = PromptCapsuleKind.FILE,
            label = "a",
            address = "file:///repo/a",
            scopeKind = ContextScopeKind.FILE,
        )
        val fileB = ComposerNameRef(
            kind = PromptCapsuleKind.FILE,
            label = "b",
            address = "file:///repo/b",
            scopeKind = ContextScopeKind.FILE,
        )
        val cmdX = ComposerNameRef(
            kind = PromptCapsuleKind.SLASH_COMMAND,
            label = "/x",
            address = "x",
            scopeKind = ContextScopeKind.SLASH_COMMAND,
        )
        val xItem = SlashCommandItem(
            command = "/x",
            title = "x",
            summary = "Run x",
            icon = SemanticIcon.COMMAND_WORKFLOW,
            category = SlashCommandCategory.APP_AND_CLI,
            wireName = "x",
        )
        val draft = ComposerDraft.of(
            listOf(
                ComposerDraftPart.Text("Compare "),
                ComposerDraftPart.Name(fileA),
                ComposerDraftPart.Text(" with "),
                ComposerDraftPart.Name(fileB),
                ComposerDraftPart.Text(", then "),
                ComposerDraftPart.Name(cmdX),
            ),
        )
        val photo = ComposerAttachmentChip(
            id = "img-1",
            kind = ComposerAttachmentChip.Kind.IMAGE_SCREENSHOT,
            label = "photo.jpg",
            targetUri = "attachment://photo/img-1/photo.jpg",
            mimeType = "image/jpeg",
            inlinePayload = "AAAA",
        )

        val encoded = AntigravityKmpRpcClient.encodeUserCascadeMessagePayloadItems(
            message = draft.plainText,
            attachments = listOf(photo),
            knownSlashCommands = listOf(xItem),
            draftParts = draft.parts,
        )

        assertEquals(6, encoded.items.size, "Expected [text, file, text, file, text, command], got: ${encoded.items}")
        assertEquals("Compare ", ((encoded.items[0] as JsonObject)["text"] as? JsonPrimitive)?.contentOrNull)
        val item1 = ((encoded.items[1] as JsonObject)["item"] as? JsonObject)?.get("file") as? JsonObject
        assertEquals("file:///repo/a", (item1?.get("absoluteUri") as? JsonPrimitive)?.contentOrNull)
        assertEquals(" with ", ((encoded.items[2] as JsonObject)["text"] as? JsonPrimitive)?.contentOrNull)
        val item3 = ((encoded.items[3] as JsonObject)["item"] as? JsonObject)?.get("file") as? JsonObject
        assertEquals("file:///repo/b", (item3?.get("absoluteUri") as? JsonPrimitive)?.contentOrNull)
        assertEquals(", then ", ((encoded.items[4] as JsonObject)["text"] as? JsonPrimitive)?.contentOrNull)
        val item5 = (((encoded.items[5] as JsonObject)["item"] as? JsonObject)?.get("slashCommand") as? JsonObject)
            ?.get("info") as? JsonObject
        assertNotNull(item5)
        assertEquals("x", (item5["name"] as? JsonPrimitive)?.contentOrNull)
        assertEquals(1, encoded.mediaEntries.size, "Picture stays behind the text in media")
    }
}
