package dev.antigravity.shared.protocol

import dev.antigravity.shared.model.ContextScopeKind
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class ContextScopeItemDecoderTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun encodeVarint(value: ULong): ByteArray {
        val out = mutableListOf<Byte>()
        var v = value
        while (v >= 0x80UL) {
            out.add(((v and 0x7FUL) or 0x80UL).toByte())
            v = v shr 7
        }
        out.add(v.toByte())
        return out.toByteArray()
    }

    private fun protoBytes(field: Int, bytes: ByteArray): ByteArray {
        val tag = encodeVarint(((field shl 3) or 2).toULong())
        val len = encodeVarint(bytes.size.toULong())
        return tag + len + bytes
    }

    private fun protoString(field: Int, value: String): ByteArray =
        protoBytes(field, value.encodeToByteArray())

    private fun protoVarint(field: Int, value: Int): ByteArray =
        encodeVarint(((field shl 3) or 0).toULong()) + encodeVarint(value.toULong())

    private fun wrapUserInputStep(itemsPayload: ByteArray): ByteArray {
        val step = protoVarint(1, 14) + protoVarint(4, 3) + protoBytes(19, itemsPayload)
        return protoBytes(1, step)
    }

    @Test
    fun decodesAll29ProtobufContextScopeItemsAndPreservesInlineOrder() {
        val linkUrl = "https" + "://" + listOf("github", "com").joinToString(".") + "/org/repo/pull/77"
        val mapEntryGarbage = protoString(1, "file:///Users/dev/ws") + protoString(2, "Main.kt")
        val scopeEntries: List<Pair<Int, ByteArray>> = listOf(
            // Include field 6 map entry on PathScopeItem to prove we never decode field 6 as UTF-8 label
            1 to (protoString(5, "file:///Users/dev/project/Main.kt") + protoBytes(6, mapEntryGarbage)),
            2 to (protoString(5, "file:///Users/dev/Downloads/sample-folder") + protoBytes(6, mapEntryGarbage)),
            3 to protoBytes(1, protoString(5, "org/pocket-ion") + protoString(7, "https://github.com")),
            4 to (protoString(3, "UserPromptCapsuleParser") + protoString(16, "file:///Users/dev/Parser.kt")),
            6 to protoBytes(1, protoString(3, "parse") + protoVarint(5, 10) + protoVarint(6, 20)),
            7 to (protoBytes(1, protoString(5, "org/pocket-ion")) + protoString(2, "shared/core-model")),
            8 to (protoString(3, "#dev-alerts") + protoString(6, "https://slack.example/C1")),
            9 to (protoString(3, "Fix inline tags") + protoString(6, linkUrl)),
            10 to (protoString(1, "file:///Users/dev/App.kt") + protoVarint(2, 5) + protoVarint(3, 18)),
            11 to (protoString(1, "quoted snippet") + protoString(3, "Quote")),
            12 to (protoString(1, "ENG-42") + protoString(3, "ENG-42 Align pills")),
            13 to (protoString(3, "Design Doc") + protoString(6, "https://docs.google.com/document/d/123")),
            14 to protoString(2, "localhost:3000"),
            15 to (protoString(1, "div") + protoString(3, "chat-bubble")),
            16 to (protoString(1, "btw") + protoString(2, "btw-workflow") + protoString(4, "LONG_SYSTEM_PROMPT") + protoString(5, "file:///Users/dev/wf.md")),
            17 to (protoString(3, "Architecture Guide") + protoString(6, "https://kb.example/arch")),
            18 to (protoString(1, "file:///Users/dev/.rules/coding-style.md") + protoString(2, "coding-style")),
            19 to (protoString(1, "mcp://docs") + protoString(2, "docs-resource") + protoString(4, "text/plain") + protoString(5, "srv")),
            20 to (protoString(1, "https://example.com/notes") + protoString(2, "Release Notes")),
            21 to (protoString(1, "https://example.com/code") + protoString(2, "snippet.ts")),
            22 to (protoString(1, "https://example.com/page") + protoString(2, "Page Excerpt")),
            23 to (protoString(1, "conv-99") + protoString(2, "Prior Thread")),
            24 to (protoString(1, "act-1") + protoString(2, "feat/inline-tags")),
            25 to (protoString(1, "pid-1") + protoString(2, "zsh-main")),
            26 to (protoString(1, "git-mcp") + protoString(2, "review-prompt") + protoString(3, "Long desc")),
            27 to protoBytes(1, protoString(1, "go-testing") + protoString(2, "LONG_MODEL_FACING_TEXT") + protoVarint(3, 2) + protoString(6, "Go Tests")),
            28 to (protoString(1, "Provider") + protoString(3, "Active Selection")),
            29 to (protoString(1, linkUrl) + protoString(3, "Long description")),
            30 to (protoString(1, "swarm") + protoString(2, "Swarm Plugin") + protoString(4, "logo-url")),
        )

        var userInputPayload = protoBytes(3, protoString(1, "Check "))
        for ((fieldNum, nested) in scopeEntries) {
            val scopeMsg = protoBytes(fieldNum, nested)
            userInputPayload += protoBytes(3, protoBytes(2, scopeMsg))
        }
        userInputPayload += protoBytes(3, protoString(1, " done"))

        val steps = ProtobufStepCodec.decodeStepsResponse(wrapUserInputStep(userInputPayload), cascadeId = "c-1")
        assertEquals(1, steps.size)
        val items = steps.single().userInputItems
        assertEquals(31, items.size)
        assertEquals("Check ", items.first().text)
        assertEquals(" done", items.last().text)

        val kinds = items.drop(1).dropLast(1).map { it.scopeKind }
        assertEquals(
            listOf(
                ContextScopeKind.FILE,
                ContextScopeKind.DIRECTORY,
                ContextScopeKind.REPOSITORY,
                ContextScopeKind.CODE_CONTEXT,
                ContextScopeKind.CCI_WITH_SUBRANGE,
                ContextScopeKind.REPOSITORY_PATH,
                ContextScopeKind.SLACK,
                ContextScopeKind.GITHUB,
                ContextScopeKind.FILE_LINE_RANGE,
                ContextScopeKind.QUOTE,
                ContextScopeKind.JIRA,
                ContextScopeKind.GOOGLE_DRIVE,
                ContextScopeKind.CONSOLE_LOG,
                ContextScopeKind.DOM_ELEMENT,
                ContextScopeKind.RECIPE,
                ContextScopeKind.KNOWLEDGE,
                ContextScopeKind.RULE,
                ContextScopeKind.MCP_RESOURCE,
                ContextScopeKind.BROWSER_PAGE,
                ContextScopeKind.BROWSER_CODE_BLOCK,
                ContextScopeKind.BROWSER_TEXT,
                ContextScopeKind.CONVERSATION,
                ContextScopeKind.USER_ACTIVITY,
                ContextScopeKind.TERMINAL,
                ContextScopeKind.MCP_PROMPT,
                ContextScopeKind.SKILL,
                ContextScopeKind.DYNAMIC_CONTEXT,
                ContextScopeKind.LINK,
                ContextScopeKind.PLUGIN,
            ),
            kinds,
        )
        assertEquals("Main.kt", items[1].label)
        assertEquals("sample-folder", items[2].label)
        assertEquals("pocket-ion", items[3].label)
        assertEquals("App.kt #L5-18", items[9].label)
        assertEquals("coding-style", items[17].label)
        assertEquals("srv/docs-resource", items[18].label)
        assertEquals("Release Notes", items[19].label)
        assertEquals("feat/inline-tags", items[23].label)
        assertEquals("mcp:git-mcp:review-prompt", items[25].label)
        assertEquals("go-testing", items[26].label)
        assertEquals("org/repo#77", items[28].label)
        assertEquals("Swarm Plugin", items[29].label)
    }

    @Test
    fun decodesJsonTextBlockSubFormsAndSlashCommandVsSkill() {
        val rawJson = """
            {
              "type": "CORTEX_STEP_TYPE_USER_INPUT",
              "userInput": {
                "items": [
                  {"text": "See "},
                  {"item": {"textBlock": {"label": "Quote", "content": "quoted text"}}},
                  {"item": {"textBlock": {"label": "Side question (conversation conv-7): Follow up"}}},
                  {"item": {"textBlock": {"label": "code_block", "fileUri": "file:///Users/dev/Foo.kt"}}},
                  {"item": {"textBlock": {"label": "MCP App: Linear"}}},
                  {"item": {"textBlock": {"fileUri": "file:///Users/dev/Bar.kt", "startLine": 3, "endLine": 9}}},
                  {"item": {"slashCommand": {"info": {"name": "browser", "displayName": "Browser Subagent", "source": "WORKFLOW"}}}},
                  {"item": {"slashCommand": {"info": {"name": "go-testing", "source": "SKILL"}}}}
                ]
              }
            }
        """.trimIndent()
        val step = JsonStepAndSummaryDecoder.decodeJsonStep(json.parseToJsonElement(rawJson), "c-json", 0)
        assertNotNull(step)
        val items = step.userInputItems
        assertEquals(8, items.size)
        assertEquals(ContextScopeKind.QUOTE, items[1].scopeKind)
        assertEquals(ContextScopeKind.SIDE_QUESTION, items[2].scopeKind)
        assertEquals("conversation://conv-7", items[2].targetUri)
        assertEquals("Follow up", items[2].label)
        assertEquals(ContextScopeKind.CODE_BLOCK, items[3].scopeKind)
        assertEquals("Foo.kt", items[3].label)
        assertEquals(ContextScopeKind.MCP_APP, items[4].scopeKind)
        assertEquals("Linear", items[4].label)
        assertEquals(ContextScopeKind.FILE_LINE_RANGE, items[5].scopeKind)
        assertEquals("Bar.kt #L3-9", items[5].label)
        assertEquals(ContextScopeKind.SLASH_COMMAND, items[6].scopeKind)
        assertEquals("/browser", items[6].label, "The name that was sent, not the title")
        assertEquals(ContextScopeKind.SKILL, items[7].scopeKind)
        assertEquals("go-testing", items[7].label)
    }
}
