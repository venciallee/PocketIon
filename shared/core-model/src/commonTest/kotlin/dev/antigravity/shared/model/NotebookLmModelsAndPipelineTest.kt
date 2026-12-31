package dev.antigravity.shared.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotebookLmModelsAndPipelineTest {

    @Test
    fun artifactClassifierCoversEveryPocketIonTypeAndReason() {
        fun snap(path: String, kind: ArtifactKind = ArtifactKind.UNKNOWN, content: String = ""): ArtifactSnapshot =
            ArtifactSnapshot(artifactPath = path, title = path.substringAfterLast('/'), summary = "", kind = kind, content = content)

        val md = NotebookLmArtifactClassifier.classify(snap("/brain/kv-cache.md", ArtifactKind.WALKTHROUGH, "# KV"))
        assertEquals(NotebookLmArtifactDisposition.MARKDOWN_TEXT, md.disposition)
        assertTrue(md.defaultSelected)
        assertEquals("Merged into note", md.subtitle(AppLanguage.ENGLISH, NotebookLmMarkdownImageMode.MERGED_INTO_NOTE))
        assertEquals("Separate source", md.subtitle(AppLanguage.ENGLISH, NotebookLmMarkdownImageMode.SEPARATE_SOURCE))
        assertEquals("合并入笔记", md.subtitle(AppLanguage.ZH_HANS, NotebookLmMarkdownImageMode.MERGED_INTO_NOTE))

        val png = NotebookLmArtifactClassifier.classify(snap("/brain/architecture.png", ArtifactKind.IMAGE_ASSET))
        assertEquals(NotebookLmArtifactDisposition.IMAGE, png.disposition)
        assertTrue(png.defaultSelected)

        val pdf = NotebookLmArtifactClassifier.classify(snap("/brain/attention-survey.pdf", ArtifactKind.PDF_DOCUMENT), sizeBytes = 1_468_006L)
        assertEquals(NotebookLmArtifactDisposition.DIRECT_DOCUMENT, pdf.disposition)
        assertFalse(pdf.defaultSelected)
        assertEquals("PDF · 1.4 MB", pdf.subtitle(AppLanguage.ENGLISH, NotebookLmMarkdownImageMode.MERGED_INTO_NOTE))

        val audio = NotebookLmArtifactClassifier.classify(snap("/brain/lecture-3.m4a"))
        assertEquals(NotebookLmArtifactDisposition.AUDIO, audio.disposition)
        assertEquals("Audio · Auto-transcribed (speech only)", audio.subtitle(AppLanguage.ENGLISH, NotebookLmMarkdownImageMode.MERGED_INTO_NOTE))

        val publicBookmark = NotebookLmArtifactClassifier.classify(
            snap("/brain/ref.url.json", ArtifactKind.URL_BOOKMARK, """{"title":"Attention, explained","url":"https://example.com/attention"}"""),
        )
        assertEquals(NotebookLmArtifactDisposition.WEB_LINK, publicBookmark.disposition)
        assertEquals("Attention, explained", publicBookmark.displayName)
        assertEquals("https://example.com/attention", publicBookmark.urlTarget)

        val driveBookmark = NotebookLmArtifactClassifier.classify(
            snap("/brain/doc.url.json", ArtifactKind.URL_BOOKMARK, """{"title":"Notes","url":"https://docs.google.com/document/d/123"}"""),
        )
        assertEquals(NotebookLmArtifactDisposition.UNSUPPORTED_LINK, driveBookmark.disposition)
        assertFalse(driveBookmark.isSelectable)

        val localBookmark = NotebookLmArtifactClassifier.classify(
            snap("/brain/local.url.json", ArtifactKind.URL_BOOKMARK, """{"title":"Preview","url":"http://localhost:5173"}"""),
        )
        assertEquals(NotebookLmArtifactDisposition.UNSUPPORTED_LINK, localBookmark.disposition)
        assertFalse(localBookmark.isSelectable)

        val html = NotebookLmArtifactClassifier.classify(snap("/brain/latency.html", ArtifactKind.GENERATIVE_UI_HTML))
        assertEquals(NotebookLmArtifactDisposition.CONVERT_HTML_TO_PDF, html.disposition)
        assertTrue(html.defaultSelected)
        assertEquals("HTML · Converts to PDF", html.subtitle(AppLanguage.ENGLISH, NotebookLmMarkdownImageMode.MERGED_INTO_NOTE))

        val svg = NotebookLmArtifactClassifier.classify(snap("/brain/cache-flow.svg"))
        assertEquals(NotebookLmArtifactDisposition.CONVERT_SVG_TO_PNG, svg.disposition)
        assertEquals("SVG · Converts to PNG", svg.subtitle(AppLanguage.ENGLISH, NotebookLmMarkdownImageMode.MERGED_INTO_NOTE))

        val ipynb = NotebookLmArtifactClassifier.classify(snap("/brain/benchmark.ipynb", ArtifactKind.JUPYTER_NOTEBOOK))
        assertEquals(NotebookLmArtifactDisposition.CONVERT_NOTEBOOK_TO_MARKDOWN, ipynb.disposition)

        val json = NotebookLmArtifactClassifier.classify(snap("/brain/kv-config.json"))
        assertEquals(NotebookLmArtifactDisposition.CONVERT_CODE_TO_MARKDOWN, json.disposition)
        assertFalse(json.defaultSelected)

        val video = NotebookLmArtifactClassifier.classify(snap("/brain/demo.mp4", ArtifactKind.VIDEO_ASSET))
        assertEquals(NotebookLmArtifactDisposition.UNSUPPORTED_VIDEO, video.disposition)
        assertFalse(video.isSelectable)

        val xlsx = NotebookLmArtifactClassifier.classify(snap("/brain/results.xlsx"))
        assertEquals(NotebookLmArtifactDisposition.UNSUPPORTED_FORMAT, xlsx.disposition)
        assertFalse(xlsx.isSelectable)

        val huge = NotebookLmArtifactClassifier.classify(snap("/brain/traces.pdf", ArtifactKind.PDF_DOCUMENT), sizeBytes = 250_000_000L)
        assertEquals(NotebookLmArtifactDisposition.UNSUPPORTED_OVER_LIMIT, huge.disposition)
        assertFalse(huge.isSelectable)

        val secret = NotebookLmArtifactClassifier.classify(snap("/brain/.env"))
        assertEquals(NotebookLmArtifactDisposition.UNSUPPORTED_KIND, secret.disposition)
        assertFalse(secret.isSelectable)
    }

    @Test
    fun redactorStripsSecretsPathsAndComputerNames() {
        val raw = "On MacBook Pro I ran /Users/alex/src/app.kt with key AIzaSyD1234567890abcdefghijk and Bearer ya29.a0AfH6SMC1234567890."
        val clean = NotebookLmRedactor.redact(raw, computerNames = listOf("MacBook Pro"))
        assertFalse(clean.contains("MacBook Pro"))
        assertFalse(clean.contains("/Users/alex"))
        assertFalse(clean.contains("AIzaSy"))
        assertFalse(clean.contains("ya29."))
        assertTrue(clean.contains("app.kt"))
    }

    @Test
    fun noteMarkdownRoundTripAndEditorUndoRedo() {
        val md = """
            ## Abstract

            A KV cache keeps keys and values.

            ![Prefill fills the cache once.](architecture.png)

            ## Glossary

            - **Prefill**: first pass over the prompt
            - [x] Verify cache size

            ```
            size = 2 * L * H * D
            ```
        """.trimIndent()
        val doc = NotebookLmNoteDocument.fromMarkdown(
            title = "[2026-12-30] KV cache: study notes",
            markdown = md,
            figureLookup = mapOf("architecture.png" to "/brain/architecture.png"),
        )
        assertTrue(doc.hasEmbeddedPictures)
        assertEquals(NotebookLmNoteBlockKind.HEADING, doc.blocks[0].kind)
        assertEquals(NotebookLmNoteBlockKind.TEXT, doc.blocks[1].kind)
        assertEquals(NotebookLmNoteBlockKind.FIGURE, doc.blocks[2].kind)
        assertEquals("/brain/architecture.png", doc.blocks[2].imagePath)
        assertEquals(NotebookLmNoteBlockKind.CHECKLIST, doc.blocks[5].kind)
        assertTrue(doc.blocks[5].checked)
        assertEquals(NotebookLmNoteBlockKind.CODE_BLOCK, doc.blocks[6].kind)

        var history = NotebookLmNoteEditorHistory(doc, focusedBlockId = doc.blocks[1].id)
        history = history.turnBlockInto(doc.blocks[1].id, NotebookLmNoteBlockKind.BULLETED_LIST)
        assertEquals(NotebookLmNoteBlockKind.BULLETED_LIST, history.current.blocks[1].kind)
        assertTrue(history.canUndo)
        history = history.toggleBoldOnFocusedBlock()
        assertTrue(history.current.blocks[1].text.startsWith("**"))
        history = history.undo()
        assertFalse(history.current.blocks[1].text.startsWith("**"))
        assertTrue(history.canRedo)
        history = history.redo()
        assertTrue(history.current.blocks[1].text.startsWith("**"))
        history = history.deleteBlock(doc.blocks[2].id)
        assertFalse(history.current.hasEmbeddedPictures)
    }

    @Test
    fun quickCleanBuilderRespectsIncrementalScopeAndOmitsToolNoise() {
        val steps = listOf(
            CascadeStep(cascadeId = "c-1", stepIndex = 0, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "What is KV cache?"),
            CascadeStep(cascadeId = "c-1", stepIndex = 1, type = CortexStepType.RUN_COMMAND, status = CortexStepStatus.DONE, runCommand = RunCommandPayload(commandId = "cmd-1", commandLine = "pytest", cwd = "~")),
            CascadeStep(cascadeId = "c-1", stepIndex = 2, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(response = "It caches keys and values.")),
            CascadeStep(cascadeId = "c-1", stepIndex = 3, type = CortexStepType.USER_INPUT, status = CortexStepStatus.DONE, userInput = "How much memory?"),
            CascadeStep(cascadeId = "c-1", stepIndex = 4, type = CortexStepType.PLANNER_RESPONSE, status = CortexStepStatus.DONE, plannerResponse = PlannerResponsePayload(response = "512 KB per token at https://example.com/kv")),
        )
        val full = NotebookLmQuickCleanBuilder.build("KV cache", "2026-12-30", steps)
        assertTrue(full.toMarkdown().contains("What is KV cache?"))
        assertTrue(full.toMarkdown().contains("How much memory?"))
        assertFalse(full.toMarkdown().contains("pytest"))

        val incremental = NotebookLmQuickCleanBuilder.build("KV cache", "2026-12-30", steps, afterStepIndex = 2)
        assertFalse(incremental.toMarkdown().contains("What is KV cache?"))
        assertTrue(incremental.toMarkdown().contains("How much memory?"))
        assertEquals(1, NotebookLmQuickCleanBuilder.countConversationTurns(steps, afterStepIndex = 2))

        val links = NotebookLmWebLinkExtractor.extractFromSteps(steps)
        assertEquals(listOf("example.com" to "https://example.com/kv"), links)
    }

    @Test
    fun jupyterConverterAndOAuthHelpers() {
        val ipynb = """
            {
              "cells": [
                {"cell_type": "markdown", "source": ["# Benchmark\n", "KV cache run"]},
                {"cell_type": "code", "source": ["print(42)"], "outputs": [{"text": ["42\n"]}]}
              ]
            }
        """.trimIndent()
        val md = NotebookLmJupyterConverter.toMarkdown("benchmark.ipynb", ipynb)
        assertTrue(md.contains("# Benchmark"))
        assertTrue(md.contains("print(42)"))
        assertTrue(md.contains("42"))

        assertEquals(
            "com.googleusercontent.apps.123456-abc",
            NotebookLmOAuthProtocol.redirectScheme("123456-abc.apps.googleusercontent.com"),
        )
        assertEquals(
            "com.googleusercontent.apps.123456-abc:/oauth2redirect",
            NotebookLmOAuthProtocol.redirectUri("123456-abc.apps.googleusercontent.com"),
        )
        assertEquals("pocketion", NotebookLmOAuthProtocol.redirectScheme("client-123"))
        assertEquals("pocketion://oauth/notebooklm", NotebookLmOAuthProtocol.redirectUri("client-123"))

        val url = NotebookLmOAuthProtocol.buildAuthorizeUrl(
            clientId = "123456-abc.apps.googleusercontent.com",
            redirectUri = NotebookLmOAuthProtocol.redirectUri("123456-abc.apps.googleusercontent.com"),
            codeChallenge = "challenge-xyz",
            state = "st-99",
            forceSelectAccount = true,
        )
        assertTrue(url.contains("scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fnotebook"))
        assertTrue(url.contains("redirect_uri=com.googleusercontent.apps.123456-abc%3A%2Foauth2redirect"))
        assertTrue(url.contains("select_account"))

        val (code, err) = NotebookLmOAuthProtocol.parseRedirectCallback(
            "com.googleusercontent.apps.123456-abc:/oauth2redirect?code=abc123&state=st-99",
            expectedState = "st-99",
        )
        assertEquals("abc123", code)
        assertNull(err)

        val (badCode, badErr) = NotebookLmOAuthProtocol.parseRedirectCallback(
            "pocketion://oauth/notebooklm?code=abc123&state=wrong",
            expectedState = "st-99",
        )
        assertNull(badCode)
        assertEquals("state_mismatch", badErr)
    }
}
