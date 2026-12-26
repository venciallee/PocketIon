package dev.antigravity.shared.domain

import dev.antigravity.shared.model.DesignArtifactDetector
import dev.antigravity.shared.model.DesignArtifactKind
import dev.antigravity.shared.model.DesignExportFormat
import dev.antigravity.shared.model.DesignWorkspaceSourceMode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesignCanvasBridgeTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun detectorRecognizesDesignWorkspaceAndCanvasExportsOnly() {
        val ws = DesignArtifactDetector.detectFromPath("file:///workspace/acme-app/.design/project.json")
        assertNotNull(ws)
        assertEquals(DesignArtifactKind.DESIGN_WORKSPACE, ws.kind)
        assertEquals("/workspace/acme-app", ws.workspaceRoot)

        val claude = DesignArtifactDetector.detectFromPath("/workspace/acme-app/.design/exports/claude-canvas-acme.html")
        assertNotNull(claude)
        assertEquals(DesignArtifactKind.CLAUDE_CANVAS_HTML, claude.kind)

        val standalone = DesignArtifactDetector.detectFromPath("/tmp/preview/canvas.html")
        assertNotNull(standalone)
        assertEquals(DesignArtifactKind.STANDALONE_CANVAS_HTML, standalone.kind)

        assertNull(DesignArtifactDetector.detectFromPath("/workspace/acme-app/README.md"))

        val fromMsg = DesignArtifactDetector.detectFromMessage(
            """Here is the design: <agent-embed src="file:///workspace/acme-app/.design/boards/01-home.html"></agent-embed>""",
        )
        assertEquals(1, fromMsg.size)
        assertEquals("/workspace/acme-app", fromMsg.first().workspaceRoot)
    }

    @Test
    fun bridgeLoadsLiveWorkspaceAndDispatchesAllSixJsonRpcMethods() = runTest {
        val fakeFiles = mapOf(
            "/workspace/acme/.design/project.json" to """
                {
                  "title": "Acme Finance",
                  "rev": 3,
                  "activePacks": ["apple-ios@26-liquid-glass"],
                  "boards": {
                    "01-home": { "id": "01-home", "label": "Home", "platform": "ios", "w": 393, "h": 852, "file": "boards/01-home.html", "contentHash": "abc123" }
                  },
                  "edges": {
                    "e1": { "id": "e1", "sourceBoardId": "01-home", "targetBoardId": "02-detail" }
                  }
                }
            """.trimIndent(),
            "/workspace/acme/.design/tokens.css" to ":root { --accent: #0071E3; }",
            "/workspace/acme/.design/boards/01-home.html" to "<main><h1 data-ue-id=\"h1\">Balance</h1></main>",
        )
        val reader = object : DesignWorkspaceFileReader {
            override suspend fun readTextFile(path: String): String? = fakeFiles[path]
        }
        val bridge = DesignCanvasBridge(fileReader = reader, clockEpochMs = { 1700000000000L })
        val detected = requireNotNull(DesignArtifactDetector.detectFromPath("/workspace/acme/.design/project.json"))

        val manifest = bridge.loadWorkspace(detected, scopeKey = "host-1", theme = "dark")
        assertEquals("Acme Finance", manifest.projectName)
        assertEquals(DesignWorkspaceSourceMode.LIVE_HOST, manifest.sourceMode)
        assertEquals(1, manifest.boards.size)
        assertEquals(3, manifest.rev)

        // 1. design_app_get_manifest
        val mRes = json.parseToJsonElement(
            bridge.handleJsonRpc("""{"id":"1","method":"design_app_get_manifest"}"""),
        ).jsonObject
        assertTrue(mRes["ok"]!!.jsonPrimitive.boolean)

        // 2. design_app_get_boards
        val bRes = json.parseToJsonElement(
            bridge.handleJsonRpc("""{"id":"2","method":"design_app_get_boards","params":{"boardIds":["01-home"]}}"""),
        ).jsonObject
        assertTrue(bRes["ok"]!!.jsonPrimitive.boolean)
        val bPayload = json.parseToJsonElement(bRes["resultJson"]!!.jsonPrimitive.content).jsonObject
        assertTrue(bPayload["boards"]!!.jsonArray.first().jsonObject["html"]!!.jsonPrimitive.content.contains("Balance"))

        // 3. design_app_get_snapshots (returns non-blank SVG preview when no jpg exists)
        val sRes = json.parseToJsonElement(
            bridge.handleJsonRpc("""{"id":"3","method":"design_app_get_snapshots","params":{"boardIds":["01-home"]}}"""),
        ).jsonObject
        assertTrue(sRes["ok"]!!.jsonPrimitive.boolean)
        val sPayload = json.parseToJsonElement(sRes["resultJson"]!!.jsonPrimitive.content).jsonObject
        assertTrue(sPayload["snapshots"]!!.jsonArray.first().jsonObject["base64Data"]!!.jsonPrimitive.content.isNotBlank())

        // 4. design_app_apply_ops (optimistic rev bump + offline op queue)
        val opRes = json.parseToJsonElement(
            bridge.handleJsonRpc("""{"id":"4","method":"design_app_apply_ops","params":{"boardId":"01-home","html":"<main><h1>Edited</h1></main>"}}"""),
        ).jsonObject
        assertTrue(opRes["ok"]!!.jsonPrimitive.boolean)
        val opPayload = json.parseToJsonElement(opRes["resultJson"]!!.jsonPrimitive.content).jsonObject
        assertEquals(4, opPayload["rev"]!!.jsonPrimitive.int)
        assertEquals(1, bridge.pendingOps().size)
        assertTrue(bridge.drainPendingOpsSummary().contains("01-home"))

        // 5. design_app_poll_revision
        val pRes = json.parseToJsonElement(
            bridge.handleJsonRpc("""{"id":"5","method":"design_app_poll_revision"}"""),
        ).jsonObject
        val pPayload = json.parseToJsonElement(pRes["resultJson"]!!.jsonPrimitive.content).jsonObject
        assertEquals(4, pPayload["rev"]!!.jsonPrimitive.int)
        assertTrue(pPayload["dirty"]!!.jsonPrimitive.boolean)

        // 6. design_export
        val exp = bridge.exportArtifact(DesignExportFormat.PURE_SEMANTIC_HTML)
        assertEquals("text/html", exp.mimeType)
        assertTrue(exp.textContent.orEmpty().contains("Edited"))
    }

    @Test
    fun offlineCacheEvictsPreloadEntriesBeforeActiveAndRespectsMemoryTrim() {
        val cache = DesignCanvasOfflineCache(maxEntries = 3, maxTotalBytes = 1024, maxSingleEntryBytes = 512)
        cache.put("preload-1", "a".repeat(200), isPreload = true)
        cache.put("active-1", "b".repeat(200), isPreload = false)
        cache.put("active-2", "c".repeat(200), isPreload = false)
        cache.put("active-3", "d".repeat(200), isPreload = false)

        assertNull(cache.get("preload-1"), "Preload entry must be evicted first")
        assertNotNull(cache.get("active-1"))
        assertEquals(3, cache.size())

        cache.put("too-big", "x".repeat(600), isPreload = false)
        assertNull(cache.get("too-big"), "Oversized entries must be skipped")

        cache.trimForMemoryPressure()
        assertTrue(cache.byteSize() <= 512)
    }

    @Test
    fun bridgeScriptMatchesPlatformChannelNames() {
        val bridge = DesignCanvasBridge()
        val iosJs = bridge.buildNativeBridgeInjectionScript(platform = "ios")
        assertTrue(iosJs.contains("window.webkit.messageHandlers.agyDesign.postMessage"))
        assertFalse(iosJs.contains("AgyDesignAndroid"))

        val androidJs = bridge.buildNativeBridgeInjectionScript(platform = "android")
        assertTrue(androidJs.contains("window.AgyDesignAndroid.postMessage"))
        assertFalse(androidJs.contains("messageHandlers.agyDesign"))
        assertTrue(androidJs.contains("callTool"))
        assertTrue(androidJs.contains("invoke"))
    }

    @Test
    fun bridgeInteroperatesWithPhase1McpToolsCallEnvelope() = runTest {
        val bridge = DesignCanvasBridge(clockEpochMs = { 1700000000000L })
        val rawReq = """
            {
              "requestId": "nb_1_abc",
              "jsonrpc": "2.0",
              "method": "tools/call",
              "params": {
                "name": "design_app_get_snapshots",
                "arguments": { "boardIds": ["01-home"] }
              }
            }
        """.trimIndent()
        val rawRes = bridge.handleJsonRpc(rawReq)
        val obj = json.parseToJsonElement(rawRes).jsonObject
        assertEquals("nb_1_abc", obj["requestId"]!!.jsonPrimitive.content)
        val resultObj = obj["result"]!!.jsonObject
        val structured = resultObj["structuredContent"]!!.jsonObject
        val firstSnap = structured["snapshots"]!!.jsonArray.first().jsonObject
        assertTrue(firstSnap["dataUri"]!!.jsonPrimitive.content.startsWith("data:image/svg+xml;base64,"))
        assertEquals("svg-preview", firstSnap["source"]!!.jsonPrimitive.content)

        val promptRes = json.parseToJsonElement(
            bridge.handleJsonRpc(
                """{"requestId":"nb_2","jsonrpc":"2.0","method":"tools/call","params":{"name":"design_app_prompt_agent","arguments":{"prompt":"Tighten card padding on 01-home","boardId":"01-home"}}}""",
            ),
        ).jsonObject
        val promptSc = promptRes["result"]!!.jsonObject["structuredContent"]!!.jsonObject
        assertTrue(promptSc["dispatched"]!!.jsonPrimitive.boolean)
        assertEquals(1, bridge.pendingOps().size)

        // Verify manifest wire contract: boards & edges as keyed JsonObjects + parsed tweaks/comments
        val manifestRes = json.parseToJsonElement(
            bridge.handleJsonRpc(
                """{"requestId":"nb_3","jsonrpc":"2.0","method":"tools/call","params":{"name":"design_app_get_manifest","arguments":{}}}""",
            ),
        ).jsonObject
        val manifestSc = manifestRes["result"]!!.jsonObject["structuredContent"]!!.jsonObject
        assertNotNull(manifestSc["boards"]!!.jsonObject["01-home"])
        assertNotNull(manifestSc["edges"]!!.jsonObject["edge-1"])
        assertNotNull(manifestSc["tweaks"]!!.jsonObject)
        assertNotNull(manifestSc["comments"]!!.jsonObject["threads"])

        // Verify get_boards wire contract: boards as Record<boardId, BoardPayload> for tools/call
        val boardsRes = json.parseToJsonElement(
            bridge.handleJsonRpc(
                """{"requestId":"nb_4","jsonrpc":"2.0","method":"tools/call","params":{"name":"design_app_get_boards","arguments":{"boardIds":["01-home"]}}}""",
            ),
        ).jsonObject
        val boardsSc = boardsRes["result"]!!.jsonObject["structuredContent"]!!.jsonObject
        val homeBoardObj = boardsSc["boards"]!!.jsonObject["01-home"]!!.jsonObject
        assertEquals("01-home", homeBoardObj["boardId"]!!.jsonPrimitive.content)

        // Verify batched `ops` array updates lastCamera and records boardId in pendingOps
        bridge.handleJsonRpc(
            """{"requestId":"nb_5","jsonrpc":"2.0","method":"tools/call","params":{"name":"design_app_apply_ops","arguments":{"expectedRev":1,"ops":[{"type":"camera.set","camera":{"tx":120.5,"ty":-44.0,"z":0.75}},{"type":"el.insert","boardId":"02-detail","elementKind":"text","text":"Hi"}]}}}""",
        )
        assertEquals(120.5, bridge.cameraState().tx)
        assertEquals(-44.0, bridge.cameraState().ty)
        assertEquals(0.75, bridge.cameraState().z)
        assertEquals("02-detail", bridge.pendingOps().last().boardId)
    }
}
