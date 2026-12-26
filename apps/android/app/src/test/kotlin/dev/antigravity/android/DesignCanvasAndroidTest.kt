package dev.antigravity.android

import dev.antigravity.android.ui.design.AndroidDesignCanvasSession
import dev.antigravity.android.ui.design.AndroidEmbedDesignFileReader
import dev.antigravity.android.ui.design.DesignCanvasHtmlBridgeHelper
import dev.antigravity.android.ui.design.DesignCanvasLoadPhase
import dev.antigravity.shared.model.DesignArtifactDetection
import dev.antigravity.shared.model.DesignArtifactDetector
import dev.antigravity.shared.model.DesignArtifactKind
import dev.antigravity.shared.model.DesignCameraState
import dev.antigravity.shared.model.DesignExportFormat
import dev.antigravity.shared.model.EmbedResourceSource
import dev.antigravity.shared.model.EmbedSignInException
import dev.antigravity.shared.model.ResolvedEmbedResource
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesignCanvasAndroidTest {

    private val sampleProjectJson = """
        {
          "name": "Sample Studio",
          "rev": 3,
          "activePacks": ["apple-hig"],
          "boards": [
            {
              "id": "b1",
              "label": "Home Screen",
              "file": "boards/home.html",
              "platform": "android",
              "status": "in-review",
              "x": 0,
              "y": 0,
              "w": 412,
              "h": 915
            },
            {
              "id": "b2",
              "label": "Detail View",
              "file": "boards/detail.html",
              "platform": "android",
              "status": "draft",
              "x": 460,
              "y": 0,
              "w": 412,
              "h": 915
            }
          ]
        }
    """.trimIndent()

    private val sampleHomeBoardHtml = """
        <!DOCTYPE html>
        <html>
        <body><main data-uid="hero"><h1>Sample Home</h1></main></body>
        </html>
    """.trimIndent()

    private val sampleDetailBoardHtml = """
        <!DOCTYPE html>
        <html>
        <body><main data-uid="detail"><h2>Sample Detail</h2></main></body>
        </html>
    """.trimIndent()

    @Test
    fun detectorRecognizesDesignWorkspacesAndStandaloneCanvases() {
        val workspace = DesignArtifactDetector.detectFromPath("/workspace/demo/.design/project.json")
        assertNotNull(workspace)
        assertEquals(DesignArtifactKind.DESIGN_WORKSPACE, workspace!!.kind)
        assertEquals("/workspace/demo", workspace.workspaceRoot)
        assertEquals("/workspace/demo/.design/snapshots/contact-sheet.jpg", workspace.thumbnailPath)

        val board = DesignArtifactDetector.detectFromPath("file:///workspace/demo/.design/boards/home.html")
        assertNotNull(board)
        assertEquals(DesignArtifactKind.DESIGN_WORKSPACE, board!!.kind)

        val claudeExport = DesignArtifactDetector.detectFromPath("/workspace/demo/.design/exports/claude-canvas-v1.html")
        assertNotNull(claudeExport)
        assertEquals(DesignArtifactKind.CLAUDE_CANVAS_HTML, claudeExport!!.kind)

        val unrelated = DesignArtifactDetector.detectFromPath("/workspace/demo/src/Main.kt")
        assertNull(unrelated)
    }

    @Test
    fun fileReaderPropagatesAuthRefusalWithoutSwallowing() = runBlocking {
        var capturedRefusal: EmbedSignInException? = null
        val reader = AndroidEmbedDesignFileReader(
            resolver = { throw EmbedSignInException(isHostRefusal = true) },
            onAuthRefusal = { capturedRefusal = it },
        )

        val text = reader.readTextFile("/workspace/demo/.design/project.json")
        assertNull(text)
        assertNotNull(capturedRefusal)
        assertTrue(capturedRefusal!!.isHostRefusal)
    }

    @Test
    fun sessionLoadsWorkspaceDispatchesJsonRpcAndRecoversCameraOnRetry() = runBlocking {
        val virtualFiles = mapOf(
            "/workspace/demo/.design/project.json" to ResolvedEmbedResource(
                uri = "/workspace/demo/.design/project.json",
                normalizedPath = "/workspace/demo/.design/project.json",
                mimeType = "application/json",
                source = EmbedResourceSource.REMOTE_HOST,
                textContent = sampleProjectJson,
            ),
            "/workspace/demo/.design/boards/home.html" to ResolvedEmbedResource(
                uri = "/workspace/demo/.design/boards/home.html",
                normalizedPath = "/workspace/demo/.design/boards/home.html",
                mimeType = "text/html",
                source = EmbedResourceSource.REMOTE_HOST,
                textContent = sampleHomeBoardHtml,
            ),
            "/workspace/demo/.design/boards/detail.html" to ResolvedEmbedResource(
                uri = "/workspace/demo/.design/boards/detail.html",
                normalizedPath = "/workspace/demo/.design/boards/detail.html",
                mimeType = "text/html",
                source = EmbedResourceSource.REMOTE_HOST,
                textContent = sampleDetailBoardHtml,
            ),
        )

        val detection = DesignArtifactDetection(
            kind = DesignArtifactKind.DESIGN_WORKSPACE,
            title = "Demo Project",
            workspaceRoot = "/workspace/demo",
            entryPath = "/workspace/demo/.design/project.json",
        )
        val session = AndroidDesignCanvasSession(
            detection = detection,
            resolver = { path -> virtualFiles[path] },
            scopeKey = "test-host",
            clockEpochMs = { 1_700_000_000_000L },
        )

        val loaded = session.load(isDark = true)
        assertEquals("Sample Studio", loaded.title)
        assertEquals(2, loaded.boardCount)
        assertEquals(3, loaded.revision)
        assertNotNull(loaded.canvasHtml)
        assertTrue(loaded.canvasHtml!!.contains("window.__AGY_NATIVE_BRIDGE__"))
        assertTrue(loaded.canvasHtml!!.contains("AgyDesignAndroid"))
        assertFalse(loaded.canvasHtml!!.contains("fonts.googleapis.com"))

        // Direct JSON-RPC: design_app_get_manifest
        val manifestResp = session.handleBridgeMessage(
            """{"id":"req-1","method":"design_app_get_manifest","params":{}}""",
        )
        assertTrue(manifestResp.contains("\"ok\":true"))
        assertTrue(manifestResp.contains("Sample Studio"))

        // Phase 1 MCP tools/call envelope: design_app_get_boards
        val mcpBoardsResp = session.handleBridgeMessage(
            """{"requestId":"nb_42","jsonrpc":"2.0","method":"tools/call","params":{"name":"design_app_get_boards","arguments":{"boardIds":["b1"]}}}""",
        )
        assertTrue(mcpBoardsResp.contains("\"requestId\":\"nb_42\""))
        assertTrue(mcpBoardsResp.contains("Sample Home"))

        // Submit comment & verify pending op tracking
        val quote = session.submitReviewComment("Increase card radius to 16dp", boardId = "b1")
        assertNotNull(quote)
        assertTrue(quote!!.contains("[b1]"))
        assertTrue(quote.contains("Increase card radius to 16dp"))
        assertEquals(1, session.uiState.pendingOpCount)

        // Simulate renderer crash & retry camera restoration
        session.updateCamera(DesignCameraState(tx = -120.0, ty = 85.5, z = 1.4))
        val failed = session.markFailed("WebView renderer terminated unexpectedly.")
        assertEquals(DesignCanvasLoadPhase.FAILED, failed.loadPhase)
        assertEquals(1.4, failed.savedCamera.z, 0.001)

        val restoredCamera = session.prepareRetry()
        assertEquals(-120.0, restoredCamera.tx, 0.001)
        assertEquals(85.5, restoredCamera.ty, 0.001)
        assertEquals(1.4, restoredCamera.z, 0.001)
        assertEquals(1, session.uiState.reloadGeneration)

        val restoreJs = DesignCanvasHtmlBridgeHelper.buildCameraRestoreScript(restoredCamera)
        assertNotNull(restoreJs)
        assertTrue(restoreJs!!.contains("__AGY_RESTORE_CAMERA__"))
        assertTrue(restoreJs.contains("1.4"))
    }

    @Test
    fun exportFormatsProduceNonEmptyShareablePayloads() = runBlocking {
        val detection = DesignArtifactDetection(
            kind = DesignArtifactKind.DESIGN_WORKSPACE,
            title = "Export Check",
            workspaceRoot = "/workspace/export",
            entryPath = "/workspace/export/.design/project.json",
        )
        val session = AndroidDesignCanvasSession(
            detection = detection,
            resolver = null,
            scopeKey = "export-test",
        )
        session.load(isDark = false)

        val formats = listOf(
            DesignExportFormat.PURE_SEMANTIC_HTML,
            DesignExportFormat.STANDALONE_HTML,
            DesignExportFormat.PNG,
            DesignExportFormat.PDF,
            DesignExportFormat.PPTX,
        )
        for (format in formats) {
            val exported = session.exportArtifact(format)
            val bytes = DesignCanvasHtmlBridgeHelper.resolveExportBytes(exported)
            assertNotNull("Expected bytes for $format", bytes)
            assertTrue("Expected non-empty bytes for $format", bytes!!.isNotEmpty())
            val safeName = DesignCanvasHtmlBridgeHelper.sanitizeFileName(exported.filename)
            assertFalse(safeName.contains('/'))
            assertFalse(safeName.contains(".."))
        }
    }

    @Test
    fun htmlBridgeHelperInjectsBeforeBodyScriptsAndEscapesSafely() {
        val baseHtml = "<!DOCTYPE html><html><head><title>Test</title></head><body><script>boot();</script></body></html>"
        val injected = DesignCanvasHtmlBridgeHelper.injectNativeBridgeScript(
            html = baseHtml,
            injectionScript = "window.__AGY_NATIVE_BRIDGE__ = { ok: true };",
        )
        val bridgePos = injected.indexOf("window.__AGY_NATIVE_BRIDGE__")
        val bootPos = injected.indexOf("boot();")
        assertTrue("Bridge script must be injected before body scripts", bridgePos in 0 until bootPos)

        val resolveJs = DesignCanvasHtmlBridgeHelper.buildBridgeResolveScript(
            """{"id":"1","html":"</script>\n\"ok\""}""",
        )
        assertTrue(resolveJs.startsWith("window.__AGY_NATIVE_BRIDGE_RESOLVE__"))
        assertFalse(resolveJs.contains("</script>"))
    }
}
