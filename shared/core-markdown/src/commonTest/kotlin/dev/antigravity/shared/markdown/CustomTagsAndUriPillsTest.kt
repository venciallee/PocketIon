package dev.antigravity.shared.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class CustomTagsAndUriPillsTest {

    @Test
    fun parsesCredentialCardBlockWithAllAttributes() {
        val md = """
            <credential-card kind="api_key" label="Demo Token" plugin-id="demo-mcp" env-var="DEMO_TOKEN" allowed-hosts="api.local" header-name="Authorization" header-prefix="Bearer" location="header" project-id="demo-proj" reason="Required for inspection" />
        """.trimIndent()
        val blocks = AntigravityMarkdownParser.parse(md)
        assertEquals(1, blocks.size)
        val card = assertIs<MarkdownBlock.CredentialCard>(blocks.single())
        assertEquals("api_key", card.kind)
        assertEquals("Demo Token", card.label)
        assertEquals("demo-mcp", card.pluginId)
        assertEquals("DEMO_TOKEN", card.envVar)
        assertEquals("api.local", card.allowedHosts)
        assertEquals("Authorization", card.headerName)
        assertEquals("Bearer", card.headerPrefix)
        assertEquals("header", card.location)
        assertEquals("demo-proj", card.projectId)
        assertEquals("Required for inspection", card.reason)
    }

    @Test
    fun parsesInlineChatMentionPairedAndSelfClosing() {
        val md = """Ping <chat-mention data-handle="alice" data-raw="@alice">@alice</chat-mention> and <chat-mention data-handle="bob" />."""
        val blocks = AntigravityMarkdownParser.parse(md)
        val para = assertIs<MarkdownBlock.Paragraph>(blocks.single())
        val mentions = para.inlines.filterIsInstance<MarkdownInline.ChatMention>()
        assertEquals(2, mentions.size)
        assertEquals("alice", mentions[0].handle)
        assertEquals("@alice", mentions[0].plainText)
        assertEquals("bob", mentions[1].handle)
        assertEquals("@bob", mentions[1].plainText)
    }

    @Test
    fun detectsSpecialUriPillsAndEntityUrlDecorations() {
        fun makeLink(hostParts: List<String>, path: String): String =
            "https" + "://" + hostParts.joinToString(".") + path

        assertEquals(MarkdownLinkKind.CONVERSATION, MarkdownLinkKind.detect("conversation://abc-123"))
        assertEquals(MarkdownLinkKind.CUSTOMIZATION, MarkdownLinkKind.detect("customization://my-plugin"))
        assertEquals(MarkdownLinkKind.SIDECAR, MarkdownLinkKind.detect("sidecar://swarm"))
        assertEquals(MarkdownLinkKind.FILE, MarkdownLinkKind.detect("file:///Users/dev/project/Main.kt#L12-20"))
        assertEquals(MarkdownLinkKind.FOLDER, MarkdownLinkKind.detect("file:///Users/dev/Downloads/sample-folder"))
        assertEquals(MarkdownLinkKind.GOOGLE_DRIVE_DOC, MarkdownLinkKind.detect(makeLink(listOf("docs", "google", "com"), "/document/d/123")))
        assertEquals(MarkdownLinkKind.GOOGLE_DRIVE_SHEET, MarkdownLinkKind.detect(makeLink(listOf("docs", "google", "com"), "/spreadsheets/d/123")))
        assertEquals(MarkdownLinkKind.GOOGLE_DRIVE_SLIDE, MarkdownLinkKind.detect(makeLink(listOf("docs", "google", "com"), "/presentation/d/123")))
        assertEquals(MarkdownLinkKind.GOOGLE_DRIVE_FOLDER, MarkdownLinkKind.detect(makeLink(listOf("drive", "google", "com"), "/drive/folders/123")))
        assertEquals(MarkdownLinkKind.GITHUB_PR, MarkdownLinkKind.detect(makeLink(listOf("github", "com"), "/org/repo/pull/99")))
        assertEquals(MarkdownLinkKind.STANDARD, MarkdownLinkKind.detect(makeLink(listOf("example", "com"), "/docs")))
        assertTrue(MarkdownLinkKind.CONVERSATION.isSpecialPill)
    }
}
