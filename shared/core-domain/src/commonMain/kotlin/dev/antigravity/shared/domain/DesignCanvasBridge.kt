package dev.antigravity.shared.domain

import dev.antigravity.shared.model.DesignArtifactDetection
import dev.antigravity.shared.model.DesignArtifactKind
import dev.antigravity.shared.model.DesignBoardPayload
import dev.antigravity.shared.model.DesignBoardPlatform
import dev.antigravity.shared.model.DesignBoardStatus
import dev.antigravity.shared.model.DesignBoardSummary
import dev.antigravity.shared.model.DesignCameraState
import dev.antigravity.shared.model.DesignCanvasRpcRequest
import dev.antigravity.shared.model.DesignCanvasRpcResponse
import dev.antigravity.shared.model.DesignExportArtifact
import dev.antigravity.shared.model.DesignExportFormat
import dev.antigravity.shared.model.DesignFlowBranch
import dev.antigravity.shared.model.DesignFlowEdge
import dev.antigravity.shared.model.DesignPendingOp
import dev.antigravity.shared.model.DesignPendingOpStatus
import dev.antigravity.shared.model.DesignSnapshotPayload
import dev.antigravity.shared.model.DesignWorkspaceManifest
import dev.antigravity.shared.model.DesignWorkspaceSourceMode
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Host file transport backed by PocketIon's verified `LanguageServerService/ReadFile`
 * (and `GetArtifactSnapshots`) RPCs in `specs/upstream-rpc-catalog.json`.
 * Never invents unverified Protobuf method names or field numbers.
 */
public interface DesignWorkspaceFileReader {
    public suspend fun readTextFile(path: String): String?
    public suspend fun readBinaryFile(path: String): ByteArray? = null
}

/**
 * Optional host MCP tool transport hook (`LanguageServerService/CallMcpAppTool` is present
 * in `specs/upstream-rpc-catalog.json`; platforms wire this once a verified Protobuf descriptor
 * is available, otherwise mutations queue safely in [DesignCanvasBridge.pendingOps]).
 */
public interface DesignMcpToolExecutor {
    public suspend fun callTool(toolName: String, paramsJson: String): String?
}

/**
 * Bounded LRU cache for AGY Design manifests, board payloads, and snapshots.
 * Uses pure commonMain structures (no Android `LruCache` dependency) bounded by
 * both entry count and total byte budget, skipping single entries > [maxSingleEntryBytes].
 */
public class DesignCanvasOfflineCache(
    private val maxEntries: Int = 32,
    private val maxTotalBytes: Int = 8 * 1024 * 1024,
    private val maxSingleEntryBytes: Int = 2 * 1024 * 1024,
) {
    private data class CacheEntry(
        val key: String,
        val value: String,
        val byteSize: Int,
        val isPreload: Boolean,
    )

    private val entries = LinkedHashMap<String, CacheEntry>()
    private var totalBytes: Int = 0

    public fun keyFor(scopeKey: String, contentVersion: String, theme: String, itemId: String): String =
        "$scopeKey|$contentVersion|$theme|$itemId"

    public fun get(key: String): String? {
        val existing = entries.remove(key) ?: return null
        entries[key] = existing // refresh LRU recency
        return existing.value
    }

    public fun put(key: String, value: String, isPreload: Boolean = false) {
        val bytes = value.encodeToByteArray().size
        if (bytes > maxSingleEntryBytes) return
        val prev = entries.remove(key)
        if (prev != null) {
            totalBytes -= prev.byteSize
        }
        entries[key] = CacheEntry(key = key, value = value, byteSize = bytes, isPreload = isPreload)
        totalBytes += bytes
        evictIfNeeded()
    }

    public fun trimForMemoryPressure() {
        val preloadKeys = entries.values.filter { it.isPreload }.map { it.key }
        for (k in preloadKeys) {
            val removed = entries.remove(k) ?: continue
            totalBytes -= removed.byteSize
        }
        while (totalBytes > maxTotalBytes / 2 && entries.isNotEmpty()) {
            val oldest = entries.entries.first().key
            val removed = entries.remove(oldest) ?: break
            totalBytes -= removed.byteSize
        }
    }

    public fun clear() {
        entries.clear()
        totalBytes = 0
    }

    public fun size(): Int = entries.size
    public fun byteSize(): Int = totalBytes

    private fun evictIfNeeded() {
        while ((entries.size > maxEntries || totalBytes > maxTotalBytes) && entries.isNotEmpty()) {
            val preloadKey = entries.values.firstOrNull { it.isPreload }?.key
            val victimKey = preloadKey ?: entries.entries.first().key
            val removed = entries.remove(victimKey) ?: break
            totalBytes -= removed.byteSize
        }
    }
}

/**
 * Shared KMP controller bridging iOS (`WKScriptMessageHandler` `"agyDesign"`) and Android
 * (`@JavascriptInterface` `"AgyDesignAndroid"`) WebViews to AGY Design workspaces.
 *
 * Supported JSON-RPC methods:
 * - `design_app_get_manifest`
 * - `design_app_get_boards`
 * - `design_app_get_snapshots`
 * - `design_app_apply_ops`
 * - `design_app_poll_revision`
 * - `design_export`
 */
public class DesignCanvasBridge(
    private val fileReader: DesignWorkspaceFileReader? = null,
    private val mcpToolExecutor: DesignMcpToolExecutor? = null,
    private val cache: DesignCanvasOfflineCache = DesignCanvasOfflineCache(),
    private val clockEpochMs: () -> Long = { 0L },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = true
    }

    private val mutex = Mutex()
    private var currentManifest: DesignWorkspaceManifest = DesignCanvasDemoFixtures.defaultManifest()
    private var currentScopeKey: String = "default"
    private var currentTheme: String = "light"
    private val boardHtmlOverrides = LinkedHashMap<String, String>()
    private val pendingOpQueue = mutableListOf<DesignPendingOp>()
    private var opCounter: Int = 0
    private var lastCamera: DesignCameraState = DesignCameraState()

    public fun activeManifest(): DesignWorkspaceManifest = currentManifest

    public fun cameraState(): DesignCameraState = lastCamera

    public fun updateCameraState(camera: DesignCameraState) {
        lastCamera = camera
    }

    public fun pendingOps(): List<DesignPendingOp> = pendingOpQueue.toList()

    /**
     * Loads a detected AGY Design workspace or standalone HTML artifact using verified `ReadFile`
     * reads, falling back cleanly to the bounded offline cache or built-in demo fixture.
     */
    public suspend fun loadWorkspace(
        detection: DesignArtifactDetection,
        scopeKey: String = "default",
        theme: String = "light",
    ): DesignWorkspaceManifest = mutex.withLock {
        currentScopeKey = scopeKey
        currentTheme = theme
        boardHtmlOverrides.clear()

        val cacheKey = cache.keyFor(scopeKey, detection.entryPath, theme, "manifest")
        val loaded: DesignWorkspaceManifest? = when (detection.kind) {
            DesignArtifactKind.DESIGN_WORKSPACE -> loadWorkspaceFromFiles(detection)
            DesignArtifactKind.STANDALONE_CANVAS_HTML,
            DesignArtifactKind.CLAUDE_CANVAS_HTML,
            -> loadStandaloneHtmlArtifact(detection)
        }

        if (loaded != null) {
            currentManifest = loaded
            lastCamera = loaded.defaultCamera
            cache.put(cacheKey, json.encodeToString(loaded), isPreload = false)
            return@withLock loaded
        }

        val cachedJson = cache.get(cacheKey)
        if (cachedJson != null) {
            val restored = runCatching { json.decodeFromString<DesignWorkspaceManifest>(cachedJson) }.getOrNull()
            if (restored != null) {
                currentManifest = restored.copy(sourceMode = DesignWorkspaceSourceMode.OFFLINE_CACHE)
                lastCamera = currentManifest.defaultCamera
                return@withLock currentManifest
            }
        }

        val demo = DesignCanvasDemoFixtures.defaultManifest(
            projectName = detection.title.ifBlank { "AGY Design Preview" },
            workspaceRoot = detection.workspaceRoot,
        )
        currentManifest = demo
        lastCamera = demo.defaultCamera
        demo
    }

    /**
     * Dispatches a single JSON-RPC bridge message from the embedded WebView and returns a
     * serialized JSON response string.
     *
     * Supports BOTH:
     * 1. Phase 1 AGY Design `NativeBridgeTransport` envelopes:
     *    `{ "requestId": "nb_1", "jsonrpc": "2.0", "method": "tools/call", "params": { "name": "...", "arguments": {...} } }`
     *    -> responds with `{ "requestId", "result": { "content": [...], "structuredContent": {...} } }` (or `"error"`).
     * 2. Direct bridge calls:
     *    `{ "id": "nb-1", "method": "design_app_get_manifest", "params": {...} }`
     *    -> responds with [DesignCanvasRpcResponse] (`{ "id", "ok", "resultJson", ... }`).
     */
    public suspend fun handleJsonRpc(rawRequestJson: String): String {
        val parsed = runCatching { json.parseToJsonElement(rawRequestJson).jsonObject }.getOrNull()
            ?: return encodeError("unknown", "ERR_INVALID_JSON", "Malformed JSON-RPC request", isMcpToolsCall = false)

        val rawMethod = parsed["method"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val isMcpToolsCall = rawMethod == "tools/call"
        val id = parsed["requestId"]?.jsonPrimitive?.contentOrNull
            ?: parsed["id"]?.jsonPrimitive?.contentOrNull
            ?: "req-0"
        val rawParamsObj = parsed["params"]?.let { el ->
            when (el) {
                is JsonObject -> el
                is JsonPrimitive -> runCatching { json.parseToJsonElement(el.content).jsonObject }.getOrNull()
                else -> null
            }
        } ?: buildJsonObject { }

        val method: String
        val paramsObj: JsonObject
        if (isMcpToolsCall) {
            method = rawParamsObj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            paramsObj = rawParamsObj["arguments"]?.let { el ->
                when (el) {
                    is JsonObject -> el
                    is JsonPrimitive -> runCatching { json.parseToJsonElement(el.content).jsonObject }.getOrNull()
                    else -> null
                }
            } ?: buildJsonObject { }
        } else {
            method = rawMethod
            paramsObj = rawParamsObj
        }

        return try {
            when (method) {
                "design_app_get_manifest", "design_open_canvas" -> handleGetManifest(id, isMcpToolsCall)
                "design_app_get_boards" -> handleGetBoards(id, paramsObj, isMcpToolsCall)
                "design_app_get_snapshots" -> handleGetSnapshots(id, paramsObj, isMcpToolsCall)
                "design_app_apply_ops" -> handleApplyOps(id, paramsObj, isMcpToolsCall)
                "design_app_poll_revision" -> handlePollRevision(id, isMcpToolsCall)
                "design_app_prompt_agent" -> handlePromptAgent(id, paramsObj, isMcpToolsCall)
                "design_export" -> handleExport(id, paramsObj, isMcpToolsCall)
                else -> encodeError(id, "ERR_UNKNOWN_METHOD", "Unsupported bridge method: $method", isMcpToolsCall)
            }
        } catch (t: Throwable) {
            encodeError(id, "ERR_BRIDGE_EXEC", t.message ?: "Bridge execution failed", isMcpToolsCall)
        }
    }

    /**
     * Exports the active workspace into a native-shareable artifact (pure semantic HTML,
     * standalone canvas HTML, or structured descriptor for PNG/PDF/PPTX).
     */
    public suspend fun exportArtifact(
        format: DesignExportFormat,
        boardIds: List<String> = emptyList(),
    ): DesignExportArtifact = mutex.withLock {
        val manifest = currentManifest
        val selected = if (boardIds.isEmpty()) {
            manifest.boards
        } else {
            val wanted = boardIds.toSet()
            manifest.boards.filter { it.id in wanted }
        }
        val slug = manifest.projectName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "design" }

        when (format) {
            DesignExportFormat.PURE_SEMANTIC_HTML,
            DesignExportFormat.STANDALONE_HTML,
            -> {
                val boardsWithHtml = selected.map { board ->
                    val html = resolveBoardHtmlUnlocked(board)
                    board to html
                }
                val htmlDoc = buildShareableStandaloneHtml(manifest, boardsWithHtml)
                DesignExportArtifact(
                    format = format,
                    filename = "$slug-${format.wireValue()}.html",
                    mimeType = "text/html",
                    textContent = htmlDoc,
                )
            }
            DesignExportFormat.PNG -> {
                val first = selected.firstOrNull()
                val snap = first?.let { resolveSnapshotUnlocked(it) }
                DesignExportArtifact(
                    format = DesignExportFormat.PNG,
                    filename = "$slug-${first?.id ?: "preview"}.svg",
                    mimeType = snap?.mimeType ?: "image/svg+xml",
                    base64Data = snap?.base64Data,
                )
            }
            DesignExportFormat.PDF,
            DesignExportFormat.PPTX,
            -> {
                val ext = if (format == DesignExportFormat.PDF) "pdf" else "pptx"
                val boardsWithHtml = selected.map { it to resolveBoardHtmlUnlocked(it) }
                DesignExportArtifact(
                    format = format,
                    filename = "$slug.$ext",
                    mimeType = if (format == DesignExportFormat.PDF) "application/pdf" else "application/vnd.openxmlformats-officedocument.presentationml.presentation",
                    textContent = buildShareableStandaloneHtml(manifest, boardsWithHtml),
                )
            }
        }
    }

    /**
     * Builds a concise follow-up summary of queued mobile edits/comments so users can
     * sync offline/mobile review feedback directly back into the Antigravity chat session.
     */
    public fun drainPendingOpsSummary(): String {
        if (pendingOpQueue.isEmpty()) return ""
        val lines = buildList {
            add("Apply these mobile design canvas updates to `${currentManifest.projectName}` (rev ${currentManifest.rev}):")
            pendingOpQueue.forEachIndexed { idx, op ->
                val target = op.boardId?.let { " on board `$it`" } ?: ""
                add("${idx + 1}. `${op.method}`$target — `${op.paramsJson}`")
            }
        }
        return lines.joinToString("\n")
    }

    /**
     * Generates the injected JS bridge script (`WKUserScript` at documentStart on iOS,
     * injected script on Android) exposing `window.__AGY_NATIVE_BRIDGE__` compatible with
     * both AGY Design's Phase 1 `NativeBridgeTransport` (`invoke`/`callTool`/`postMessage`)
     * and the lightweight fallback canvas (`call`).
     */
    public fun buildNativeBridgeInjectionScript(
        platform: String,
        channelName: String = if (platform.equals("ios", ignoreCase = true)) "agyDesign" else "AgyDesignAndroid",
        theme: String = currentTheme,
    ): String {
        val dispatchExpr = if (platform.equals("ios", ignoreCase = true)) {
            "window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.$channelName && window.webkit.messageHandlers.$channelName.postMessage(payload)"
        } else {
            "window.$channelName && window.$channelName.postMessage(payload)"
        }
        val safeTheme = if (theme.equals("dark", ignoreCase = true)) "dark" else "light"

        return """
        (function() {
          if (window.__AGY_NATIVE_BRIDGE__) return;
          var seq = 0;
          var pending = Object.create(null);
          function sendToHost(payloadObj) {
            var payload = typeof payloadObj === 'string' ? payloadObj : JSON.stringify(payloadObj);
            var ok = $dispatchExpr;
            if (ok === undefined) { /* postMessage returns void */ }
          }
          window.__AGY_NATIVE_BRIDGE_RESOLVE__ = function(rawOrId, resultArg, errorArg) {
            try {
              var res = typeof rawOrId === 'string' && rawOrId.trim().charAt(0) === '{'
                ? JSON.parse(rawOrId)
                : (typeof rawOrId === 'object' && rawOrId !== null
                  ? rawOrId
                  : { id: rawOrId, requestId: rawOrId, ok: !errorArg, result: resultArg, error: errorArg });
              var key = (res && (res.id || res.requestId)) ? String(res.id || res.requestId) : null;
              var entry = key ? pending[key] : null;
              if (!entry) return;
              delete pending[key];
              if (res.ok === false || res.error) {
                var errMsg = typeof res.error === 'string'
                  ? res.error
                  : ((res.errorCode || 'ERR_BRIDGE') + ': ' + (res.errorMessage || (res.error && res.error.message) || 'Unknown error'));
                entry.reject(new Error(errMsg));
              } else if (res.resultJson) {
                entry.resolve(JSON.parse(res.resultJson));
              } else {
                entry.resolve(res.result !== undefined ? res.result : {});
              }
            } catch (e) {}
          };
          window.__AGY_NATIVE_BRIDGE__ = {
            platform: '$platform',
            hostContext: { theme: '$safeTheme', platform: '$platform', displayMode: 'fullscreen' },
            hostCapabilities: { serverTools: true, message: true, updateModelContext: true },
            postMessage: function(payloadObj) {
              sendToHost(payloadObj);
            },
            invoke: function(payloadObj) {
              sendToHost(payloadObj);
            },
            callTool: function(name, args, requestId) {
              sendToHost({
                requestId: requestId || ('nb-' + (++seq)),
                jsonrpc: '2.0',
                method: 'tools/call',
                params: { name: name, arguments: args || {} }
              });
            },
            call: function(method, params) {
              return new Promise(function(resolve, reject) {
                var id = 'nb-' + (++seq);
                pending[id] = { resolve: resolve, reject: reject };
                try {
                  sendToHost({ id: id, method: method, params: params || {} });
                } catch (err) {
                  delete pending[id];
                  reject(err);
                }
              });
            }
          };
        })();
        """.trimIndent()
    }

    /**
     * Zero-CDN, mobile-responsive fallback HTML canvas host used when bundled `canvas.html`
     * is unavailable or offline. Renders overview thumbnails (never blank white boxes),
     * tap-to-open `1/N` live board pager, tap-to-select property pill, and 7-tool bottom dock.
     */
    public fun buildResponsiveFallbackCanvasHtml(manifest: DesignWorkspaceManifest = currentManifest): String {
        val manifestJson = json.encodeToString(manifest).replace("</script>", "<\\/script>")
        return """
        <!DOCTYPE html>
        <html lang="en">
        <head>
        <meta charset="utf-8"/>
        <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=4,viewport-fit=cover"/>
        <title>${escapeHtml(manifest.projectName)}</title>
        <style>
          :root { --bg:#0E0F11; --surface:#16181C; --border:rgba(255,255,255,0.12); --ink:#F4F5F6; --muted:#9CA3AF; --accent:#2F80ED; }
          @media (prefers-color-scheme: light) {
            :root { --bg:#F5F6F8; --surface:#FFFFFF; --border:rgba(15,23,42,0.10); --ink:#0F172A; --muted:#64748B; --accent:#0071E3; }
          }
          * { box-sizing:border-box; -webkit-tap-highlight-color:transparent; }
          html, body { margin:0; padding:0; height:100%; background:var(--bg); color:var(--ink); font-family:-apple-system,BlinkMacSystemFont,Roboto,system-ui,sans-serif; overflow:hidden; }
          .shell { height:100dvh; display:flex; flex-direction:column; padding-top:64px; padding-bottom:84px; }
          .overview { flex:1; overflow-y:auto; padding:12px 16px; display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); gap:12px; align-content:start; }
          .card { background:var(--surface); border:1px solid var(--border); border-radius:16px; overflow:hidden; display:flex; flex-direction:column; cursor:pointer; }
          .thumb { aspect-ratio:3/4; background:#1C1C1E; overflow:hidden; position:relative; }
          .thumb img { width:100%; height:100%; object-fit:cover; display:block; }
          .meta { padding:10px 12px; display:flex; justify-content:space-between; align-items:center; gap:6px; font-size:12px; font-weight:600; }
          .meta span.sub { font-weight:500; color:var(--muted); font-size:11px; }
          .pager { flex:1; display:none; flex-direction:column; align-items:center; justify-content:center; padding:12px 16px; position:relative; overflow:auto; }
          .pager.active { display:flex; }
          .overview.hidden { display:none; }
          .stage-frame { width:100%; max-width:393px; min-height:480px; background:#FFFFFF; color:#111113; border-radius:24px; border:1px solid var(--border); overflow:hidden; box-shadow:0 16px 40px rgba(0,0,0,0.28); position:relative; }
          .pager-bar { display:flex; align-items:center; gap:10px; margin-bottom:10px; font-size:13px; font-weight:600; }
          .pill-btn { min-height:36px; padding:0 14px; border-radius:9999px; border:1px solid var(--border); background:var(--surface); color:var(--ink); font:600 12px/1 inherit; cursor:pointer; }
          .sel-outline { outline:2px solid var(--accent) !important; outline-offset:2px; }
          .prop-pill { position:fixed; left:50%; bottom:92px; transform:translateX(-50%); display:none; align-items:center; gap:8px; padding:6px 12px; border-radius:9999px; background:var(--surface); border:1px solid var(--border); box-shadow:0 8px 24px rgba(0,0,0,0.28); z-index:30; font-size:12px; }
          .prop-pill.open { display:flex; }
          .dock { position:fixed; left:12px; right:12px; bottom:16px; height:56px; border-radius:9999px; background:var(--surface); border:1px solid var(--border); display:grid; grid-template-columns:repeat(7,1fr); align-items:center; padding:0 6px; box-shadow:0 10px 28px rgba(0,0,0,0.24); z-index:40; }
          .dock button { min-height:44px; border:0; background:transparent; color:var(--ink); font-size:11px; font-weight:600; border-radius:9999px; cursor:pointer; }
          .dock button.on { background:var(--accent); color:#FFFFFF; }
        </style>
        </head>
        <body>
          <div class="shell">
            <div id="overview" class="overview"></div>
            <div id="pager" class="pager">
              <div class="pager-bar">
                <button id="btn-grid" class="pill-btn" type="button">Overview</button>
                <button id="btn-prev" class="pill-btn" type="button">Prev</button>
                <span id="pager-count">1 / 1</span>
                <button id="btn-next" class="pill-btn" type="button">Next</button>
              </div>
              <div id="stage" class="stage-frame"></div>
            </div>
          </div>
          <div id="prop-pill" class="prop-pill">
            <span id="prop-label">Body 15</span>
            <button id="prop-color" class="pill-btn" type="button">Accent</button>
            <button id="prop-lock" class="pill-btn" type="button">Lock</button>
          </div>
          <nav class="dock" aria-label="Canvas tools">
            <button type="button" data-tool="select" class="on">Select</button>
            <button type="button" data-tool="hand">Pan</button>
            <button type="button" data-tool="frame">Frame</button>
            <button type="button" data-tool="text">Text</button>
            <button type="button" data-tool="rect">Box</button>
            <button type="button" data-tool="comment">Pin</button>
            <button type="button" data-tool="tweaks">Tweak</button>
          </nav>
          <script>
          (function() {
            var manifest = $manifestJson;
            var activeIdx = 0;
            var activeTool = 'select';
            var selectedEl = null;
            var overviewEl = document.getElementById('overview');
            var pagerEl = document.getElementById('pager');
            var stageEl = document.getElementById('stage');
            var countEl = document.getElementById('pager-count');
            var propPill = document.getElementById('prop-pill');
            var propLabel = document.getElementById('prop-label');

            function bridgeCall(method, params) {
              if (window.__AGY_NATIVE_BRIDGE__) {
                return window.__AGY_NATIVE_BRIDGE__.call(method, params);
              }
              return Promise.resolve({});
            }

            async function renderOverview() {
              var boards = manifest.boards || [];
              var snaps = await bridgeCall('design_app_get_snapshots', { boardIds: boards.map(function(b){return b.id;}) });
              var byId = {};
              ((snaps && snaps.snapshots) || []).forEach(function(s){ byId[s.boardId] = s; });
              overviewEl.textContent = '';
              boards.forEach(function(b, idx) {
                var card = document.createElement('div');
                card.className = 'card';
                card.setAttribute('data-board-id', b.id);
                var snap = byId[b.id];
                var src = snap ? ('data:' + snap.mimeType + ';base64,' + snap.base64Data) : '';
                card.innerHTML = '<div class="thumb">' + (src ? '<img alt="' + b.label + '" src="' + src + '"/>' : '') + '</div>' +
                  '<div class="meta"><span>' + b.label + '</span><span class="sub">' + Math.round(b.w) + '×' + Math.round(b.h) + '</span></div>';
                card.addEventListener('click', function(){ openBoard(idx); });
                overviewEl.appendChild(card);
              });
            }

            async function openBoard(idx) {
              var boards = manifest.boards || [];
              if (!boards.length) return;
              activeIdx = (idx + boards.length) % boards.length;
              var board = boards[activeIdx];
              overviewEl.classList.add('hidden');
              pagerEl.classList.add('active');
              countEl.textContent = (activeIdx + 1) + ' / ' + boards.length;
              var res = await bridgeCall('design_app_get_boards', { boardIds: [board.id] });
              var loaded = (res && res.boards && res.boards[0]) ? res.boards[0] : null;
              stageEl.innerHTML = loaded ? loaded.html : '<div style="padding:24px;">' + board.label + '</div>';
              selectedEl = null;
              propPill.classList.remove('open');
            }

            stageEl.addEventListener('click', function(ev) {
              var target = ev.target.closest('[data-ue-id]') || ev.target;
              if (activeTool === 'text' || activeTool === 'rect') {
                var node = document.createElement(activeTool === 'text' ? 'p' : 'div');
                var newId = 'mob-' + Date.now();
                node.setAttribute('data-ue-id', newId);
                if (activeTool === 'text') {
                  node.textContent = 'New mobile label';
                  node.style.cssText = 'margin:12px 16px;font-size:15px;font-weight:600;color:#111113;';
                } else {
                  node.style.cssText = 'margin:12px 16px;height:64px;border-radius:14px;background:rgba(0,113,227,0.12);border:1px solid #0071E3;';
                }
                stageEl.appendChild(node);
                var b = manifest.boards[activeIdx];
                if (b) bridgeCall('design_app_apply_ops', { boardId: b.id, op: 'insert', ueId: newId, html: stageEl.innerHTML });
                return;
              }
              if (selectedEl) selectedEl.classList.remove('sel-outline');
              selectedEl = target;
              if (selectedEl && selectedEl !== stageEl) {
                selectedEl.classList.add('sel-outline');
                var cs = getComputedStyle(selectedEl);
                propLabel.textContent = 'Body ' + Math.round(parseFloat(cs.fontSize) || 15) + ' ▾';
                propPill.classList.add('open');
              } else {
                propPill.classList.remove('open');
              }
            });

            document.getElementById('btn-grid').addEventListener('click', function() {
              pagerEl.classList.remove('active');
              overviewEl.classList.remove('hidden');
              propPill.classList.remove('open');
            });
            document.getElementById('btn-prev').addEventListener('click', function(){ openBoard(activeIdx - 1); });
            document.getElementById('btn-next').addEventListener('click', function(){ openBoard(activeIdx + 1); });
            document.getElementById('prop-color').addEventListener('click', function() {
              if (!selectedEl) return;
              selectedEl.style.color = '#0071E3';
              var b = manifest.boards[activeIdx];
              if (b) bridgeCall('design_app_apply_ops', { boardId: b.id, op: 'style', ueId: selectedEl.getAttribute('data-ue-id') || 'root', html: stageEl.innerHTML });
            });
            document.querySelectorAll('.dock button').forEach(function(btn) {
              btn.addEventListener('click', function() {
                document.querySelectorAll('.dock button').forEach(function(x){ x.classList.remove('on'); });
                btn.classList.add('on');
                activeTool = btn.getAttribute('data-tool') || 'select';
              });
            });

            renderOverview();
          })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    // ---- Internal RPC Handlers ----

    private suspend fun handleGetManifest(id: String, isMcpToolsCall: Boolean): String = mutex.withLock {
        if (!isMcpToolsCall) {
            val resultJson = json.encodeToString(currentManifest)
            return@withLock encodeSuccess(id, resultJson, isMcpToolsCall = false)
        }
        val boardsMap = buildJsonObject {
            for (board in currentManifest.boards) {
                put(
                    board.id,
                    buildJsonObject {
                        put("id", board.id)
                        if (board.uid != null) put("uid", board.uid)
                        put("label", board.label)
                        put("file", board.file)
                        put("platform", board.platform.wireValue())
                        put("status", board.status.wireValue())
                        put("x", board.x)
                        put("y", board.y)
                        put("w", board.w)
                        put("h", board.h)
                        put("contentHash", board.contentHash)
                        if (board.snapshotPath != null) put("snapshotPath", board.snapshotPath)
                        if (board.dominantBg != null) put("dominantBg", board.dominantBg)
                        put("locked", board.locked)
                    },
                )
            }
        }
        val edgesMap = buildJsonObject {
            for (edge in currentManifest.flows) {
                put(
                    edge.id,
                    buildJsonObject {
                        put("id", edge.id)
                        put("sourceBoardId", edge.fromBoard)
                        put("fromBoard", edge.fromBoard)
                        if (edge.triggerUeId != null) {
                            put("sourceUeId", edge.triggerUeId)
                            put("triggerUeId", edge.triggerUeId)
                        }
                        if (edge.toBoard != null) {
                            put("targetBoardId", edge.toBoard)
                            put("toBoard", edge.toBoard)
                        }
                        put(
                            "branches",
                            buildJsonArray {
                                for (branch in edge.branches) {
                                    add(
                                        buildJsonObject {
                                            if (branch.condition != null) put("condition", branch.condition)
                                            put("targetBoardId", branch.toBoard)
                                            put("toBoard", branch.toBoard)
                                            if (branch.transition != null) put("transition", branch.transition)
                                        },
                                    )
                                }
                            },
                        )
                    },
                )
            }
        }
        val parsedTweaks: JsonElement = runCatching { json.parseToJsonElement(currentManifest.tweaksJson) }
            .getOrElse { buildJsonObject { } }
        val parsedComments: JsonElement = runCatching { json.parseToJsonElement(currentManifest.commentsJson) }
            .getOrElse { buildJsonObject { put("threads", buildJsonObject { }) } }
        val mcpManifest = buildJsonObject {
            put("title", currentManifest.projectName)
            put("projectName", currentManifest.projectName)
            put("workspaceRoot", currentManifest.workspaceRoot)
            put("rev", currentManifest.rev)
            put(
                "activePacks",
                buildJsonArray { currentManifest.activePacks.forEach { add(JsonPrimitive(it)) } },
            )
            put("boards", boardsMap)
            put("edges", edgesMap)
            put(
                "defaultCamera",
                buildJsonObject {
                    put("tx", lastCamera.tx)
                    put("ty", lastCamera.ty)
                    put("z", lastCamera.z)
                },
            )
            put("tokensCss", currentManifest.tokensCss)
            put("tweaks", parsedTweaks)
            put("comments", parsedComments)
            put("sourceMode", currentManifest.sourceMode.name)
        }
        encodeSuccess(id, mcpManifest.toString(), isMcpToolsCall = true)
    }

    private suspend fun handleGetBoards(id: String, params: JsonObject, isMcpToolsCall: Boolean): String = mutex.withLock {
        val requestedIds = params["boardIds"]?.let { el ->
            runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
        } ?: currentManifest.boards.map { it.id }

        val payloads = requestedIds.mapNotNull { bid ->
            val board = currentManifest.boards.firstOrNull { it.id == bid } ?: return@mapNotNull null
            val html = resolveBoardHtmlUnlocked(board)
            DesignBoardPayload(
                boardId = board.id,
                html = html,
                css = currentManifest.tokensCss,
                contentHash = board.contentHash,
            )
        }
        val payloadObj = buildJsonObject {
            put("rev", currentManifest.rev)
            if (isMcpToolsCall) {
                put(
                    "boards",
                    buildJsonObject {
                        for (p in payloads) {
                            put(
                                p.boardId,
                                json.encodeToJsonElement(DesignBoardPayload.serializer(), p),
                            )
                        }
                    },
                )
            } else {
                put(
                    "boards",
                    json.encodeToJsonElement(
                        kotlinx.serialization.builtins.ListSerializer(DesignBoardPayload.serializer()),
                        payloads,
                    ),
                )
            }
        }
        encodeSuccess(id, payloadObj.toString(), isMcpToolsCall)
    }

    private suspend fun handleGetSnapshots(id: String, params: JsonObject, isMcpToolsCall: Boolean): String = mutex.withLock {
        val requestedIds = params["boardIds"]?.let { el ->
            runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
        } ?: currentManifest.boards.map { it.id }

        val snapshots = requestedIds.mapNotNull { bid ->
            val board = currentManifest.boards.firstOrNull { it.id == bid } ?: return@mapNotNull null
            resolveSnapshotUnlocked(board)
        }
        val payloadObj = buildJsonObject {
            put("snapshots", json.encodeToJsonElement(kotlinx.serialization.builtins.ListSerializer(DesignSnapshotPayload.serializer()), snapshots))
        }
        encodeSuccess(id, payloadObj.toString(), isMcpToolsCall)
    }

    private suspend fun handleApplyOps(id: String, params: JsonObject, isMcpToolsCall: Boolean): String = mutex.withLock {
        var resolvedBoardId = params["boardId"]?.jsonPrimitive?.contentOrNull
        val updatedHtml = params["html"]?.jsonPrimitive?.contentOrNull
        val topCamObj = params["camera"]?.let { runCatching { it.jsonObject }.getOrNull() }

        if (topCamObj != null) {
            lastCamera = DesignCameraState(
                tx = topCamObj["tx"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.tx,
                ty = topCamObj["ty"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.ty,
                z = topCamObj["z"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.z,
            )
        }

        if (resolvedBoardId != null && updatedHtml != null) {
            boardHtmlOverrides[resolvedBoardId] = updatedHtml
        }

        // Also inspect batched `ops: [{ type, boardId?, camera?, html? }]` sent by Phase 1 `canvas.html`.
        val opsArray = params["ops"]?.let { runCatching { it.jsonArray }.getOrNull() }
        if (opsArray != null) {
            for (entry in opsArray) {
                val opObj = runCatching { entry.jsonObject }.getOrNull() ?: continue
                val opType = opObj["type"]?.jsonPrimitive?.contentOrNull
                val opBoardId = opObj["boardId"]?.jsonPrimitive?.contentOrNull
                if (resolvedBoardId == null && opBoardId != null) {
                    resolvedBoardId = opBoardId
                }
                val opHtml = opObj["html"]?.jsonPrimitive?.contentOrNull
                if (opBoardId != null && opHtml != null) {
                    boardHtmlOverrides[opBoardId] = opHtml
                }
                val opCam = opObj["camera"]?.let { runCatching { it.jsonObject }.getOrNull() }
                if (opCam != null) {
                    lastCamera = DesignCameraState(
                        tx = opCam["tx"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.tx,
                        ty = opCam["ty"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.ty,
                        z = opCam["z"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.z,
                    )
                } else if (opType == "camera.set") {
                    lastCamera = DesignCameraState(
                        tx = opObj["tx"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.tx,
                        ty = opObj["ty"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.ty,
                        z = opObj["z"]?.jsonPrimitive?.doubleOrNull ?: lastCamera.z,
                    )
                }
            }
        }

        val nextRev = currentManifest.rev + 1
        val opId = "mob-op-${++opCounter}"
        var status = DesignPendingOpStatus.QUEUED

        val executor = mcpToolExecutor
        if (executor != null) {
            val remoteResult = runCatching {
                executor.callTool("design_app_apply_ops", params.toString())
            }.getOrNull()
            if (remoteResult != null) {
                status = DesignPendingOpStatus.SYNCED
            }
        }

        val op = DesignPendingOp(
            clientOpId = opId,
            method = "design_app_apply_ops",
            boardId = resolvedBoardId,
            paramsJson = params.toString(),
            baseRev = currentManifest.rev,
            createdAtEpochMs = clockEpochMs(),
            status = status,
        )
        if (status != DesignPendingOpStatus.SYNCED) {
            pendingOpQueue.add(op)
        }
        currentManifest = currentManifest.copy(rev = nextRev)

        val result = buildJsonObject {
            put("ok", true)
            put("rev", nextRev)
            put("clientOpId", opId)
            put("synced", status == DesignPendingOpStatus.SYNCED)
            put("pendingOpCount", pendingOpQueue.size)
        }
        encodeSuccess(id, result.toString(), isMcpToolsCall)
    }

    private suspend fun handlePollRevision(id: String, isMcpToolsCall: Boolean): String = mutex.withLock {
        val result = buildJsonObject {
            put("rev", currentManifest.rev)
            put("pendingOpCount", pendingOpQueue.size)
            put("dirty", pendingOpQueue.isNotEmpty())
        }
        encodeSuccess(id, result.toString(), isMcpToolsCall)
    }

    private suspend fun handlePromptAgent(id: String, params: JsonObject, isMcpToolsCall: Boolean): String = mutex.withLock {
        val prompt = params["prompt"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val opId = "mob-op-${++opCounter}"
        if (prompt.isNotEmpty()) {
            pendingOpQueue.add(
                DesignPendingOp(
                    clientOpId = opId,
                    method = "design_app_prompt_agent",
                    boardId = params["boardId"]?.jsonPrimitive?.contentOrNull,
                    paramsJson = params.toString(),
                    baseRev = currentManifest.rev,
                    createdAtEpochMs = clockEpochMs(),
                    status = DesignPendingOpStatus.QUEUED,
                ),
            )
        }
        val result = buildJsonObject {
            put("dispatched", prompt.isNotEmpty())
            put("mode", "mobile_queue")
            put("prompt", prompt)
            put("clientOpId", opId)
        }
        encodeSuccess(id, result.toString(), isMcpToolsCall)
    }

    private suspend fun handleExport(id: String, params: JsonObject, isMcpToolsCall: Boolean): String {
        val format = DesignExportFormat.fromWire(params["format"]?.jsonPrimitive?.contentOrNull)
        val boardIds = params["boardIds"]?.let { el ->
            runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
        } ?: emptyList()
        val exported = exportArtifact(format, boardIds)
        return encodeSuccess(id, json.encodeToString(exported), isMcpToolsCall)
    }

    // ---- Internal Workspace Loaders ----

    private suspend fun loadWorkspaceFromFiles(detection: DesignArtifactDetection): DesignWorkspaceManifest? {
        val reader = fileReader ?: return null
        val root = detection.workspaceRoot
        val designDir = "$root/.design"

        val manifestRaw = reader.readTextFile("$designDir/project.json")
            ?: reader.readTextFile("$designDir/canvas.json")
            ?: return null

        val rootObj = runCatching { json.parseToJsonElement(manifestRaw).jsonObject }.getOrNull() ?: return null
        val projectObj = rootObj["project"]?.let { runCatching { it.jsonObject }.getOrNull() }
        val projectName = rootObj["title"]?.jsonPrimitive?.contentOrNull
            ?: projectObj?.get("name")?.jsonPrimitive?.contentOrNull
            ?: rootObj["name"]?.jsonPrimitive?.contentOrNull
            ?: detection.title
        val rev = rootObj["rev"]?.jsonPrimitive?.intOrNull ?: 1
        val activePacks = rootObj["activePacks"]?.let { el ->
            runCatching { el.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
        } ?: emptyList()

        val boards = parseBoardsFromManifest(rootObj)
        val flows = parseFlowsFromManifest(rootObj)
        val tokensCss = reader.readTextFile("$designDir/tokens.css").orEmpty()
        val tweaksJson = reader.readTextFile("$designDir/tweaks.json") ?: "{}"
        val commentsJson = reader.readTextFile("$designDir/comments.json") ?: "{\"threads\":{}}"

        return DesignWorkspaceManifest(
            projectName = projectName,
            workspaceRoot = root,
            rev = rev,
            activePacks = activePacks,
            boards = boards,
            flows = flows,
            tokensCss = tokensCss,
            tweaksJson = tweaksJson,
            commentsJson = commentsJson,
            sourceMode = DesignWorkspaceSourceMode.LIVE_HOST,
        )
    }

    private suspend fun loadStandaloneHtmlArtifact(detection: DesignArtifactDetection): DesignWorkspaceManifest? {
        val reader = fileReader ?: return null
        val html = reader.readTextFile(detection.entryPath) ?: return null
        val boardId = detection.entryPath.substringAfterLast('/').removeSuffix(".html").ifBlank { "board-1" }
        boardHtmlOverrides[boardId] = html
        val board = DesignBoardSummary(
            id = boardId,
            label = detection.title,
            file = detection.entryPath,
            platform = if (html.contains("data-platform=\"ios\"", ignoreCase = true)) {
                DesignBoardPlatform.IOS
            } else {
                DesignBoardPlatform.WEB
            },
            w = 393.0,
            h = 852.0,
        )
        return DesignWorkspaceManifest(
            projectName = detection.title,
            workspaceRoot = detection.workspaceRoot,
            rev = 1,
            boards = listOf(board),
            sourceMode = DesignWorkspaceSourceMode.STANDALONE_HTML,
        )
    }

    private fun parseBoardsFromManifest(rootObj: JsonObject): List<DesignBoardSummary> {
        val rawBoards = rootObj["boards"] ?: return emptyList()
        val list = mutableListOf<Pair<String, JsonObject>>()
        when (rawBoards) {
            is JsonArray -> {
                rawBoards.forEachIndexed { idx, el ->
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: return@forEachIndexed
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: "board-$idx"
                    list.add(id to obj)
                }
            }
            is JsonObject -> {
                for ((k, el) in rawBoards.entries) {
                    val obj = runCatching { el.jsonObject }.getOrNull() ?: continue
                    val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: k
                    list.add(id to obj)
                }
            }
            else -> Unit
        }
        return list.mapIndexed { idx, (id, obj) ->
            val w = obj["w"]?.jsonPrimitive?.doubleOrNull ?: obj["width"]?.jsonPrimitive?.doubleOrNull ?: 393.0
            val h = obj["h"]?.jsonPrimitive?.doubleOrNull ?: obj["height"]?.jsonPrimitive?.doubleOrNull ?: 852.0
            val x = obj["x"]?.jsonPrimitive?.doubleOrNull ?: (idx * (w + 64.0))
            val y = obj["y"]?.jsonPrimitive?.doubleOrNull ?: 0.0
            val snapObj = obj["snapshot"]?.let { runCatching { it.jsonObject }.getOrNull() }
            val snapHash = snapObj?.get("hash")?.jsonPrimitive?.contentOrNull
            val snapFmt = snapObj?.get("format")?.jsonPrimitive?.contentOrNull ?: "jpg"
            val snapPath = if (!snapHash.isNullOrBlank()) ".design/snapshots/$id.$snapHash.$snapFmt" else ".design/snapshots/$id.jpg"

            DesignBoardSummary(
                id = id,
                uid = obj["uid"]?.jsonPrimitive?.contentOrNull,
                label = obj["label"]?.jsonPrimitive?.contentOrNull ?: obj["title"]?.jsonPrimitive?.contentOrNull ?: id,
                file = obj["file"]?.jsonPrimitive?.contentOrNull ?: "boards/$id.html",
                platform = DesignBoardPlatform.fromWire(obj["platform"]?.jsonPrimitive?.contentOrNull),
                status = DesignBoardStatus.fromWire(obj["status"]?.jsonPrimitive?.contentOrNull),
                x = x,
                y = y,
                w = w,
                h = h,
                contentHash = obj["contentHash"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                snapshotPath = snapPath,
                dominantBg = obj["dominantBg"]?.jsonPrimitive?.contentOrNull,
                locked = obj["locked"]?.jsonPrimitive?.contentOrNull == "true",
            )
        }
    }

    private fun parseFlowsFromManifest(rootObj: JsonObject): List<DesignFlowEdge> {
        val rawEdges = rootObj["edges"] ?: rootObj["flows"] ?: return emptyList()
        val entries: List<Pair<String, JsonObject>> = when (rawEdges) {
            is JsonArray -> rawEdges.mapIndexedNotNull { idx, el ->
                runCatching { el.jsonObject }.getOrNull()?.let { "edge-$idx" to it }
            }
            is JsonObject -> rawEdges.entries.mapNotNull { (k, el) ->
                runCatching { el.jsonObject }.getOrNull()?.let { k to it }
            }
            else -> emptyList()
        }
        return entries.mapNotNull { (fallbackId, obj) ->
            val from = obj["sourceBoardId"]?.jsonPrimitive?.contentOrNull
                ?: obj["fromBoard"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val branches = obj["branches"]?.let { el ->
                runCatching {
                    el.jsonArray.mapNotNull { br ->
                        val bo = br.jsonObject
                        val target = bo["targetBoardId"]?.jsonPrimitive?.contentOrNull
                            ?: bo["toBoard"]?.jsonPrimitive?.contentOrNull
                            ?: return@mapNotNull null
                        DesignFlowBranch(
                            condition = bo["condition"]?.jsonPrimitive?.contentOrNull,
                            toBoard = target,
                            transition = bo["transition"]?.jsonPrimitive?.contentOrNull,
                        )
                    }
                }.getOrNull()
            } ?: emptyList()

            DesignFlowEdge(
                id = obj["id"]?.jsonPrimitive?.contentOrNull ?: fallbackId,
                fromBoard = from,
                triggerUeId = obj["sourceUeId"]?.jsonPrimitive?.contentOrNull
                    ?: obj["triggerUeId"]?.jsonPrimitive?.contentOrNull,
                toBoard = obj["targetBoardId"]?.jsonPrimitive?.contentOrNull
                    ?: obj["toBoard"]?.jsonPrimitive?.contentOrNull
                    ?: branches.firstOrNull()?.toBoard,
                branches = branches,
            )
        }
    }

    private suspend fun resolveBoardHtmlUnlocked(board: DesignBoardSummary): String {
        boardHtmlOverrides[board.id]?.let { return it }

        val cacheKey = cache.keyFor(currentScopeKey, board.contentHash.ifBlank { "${currentManifest.rev}" }, currentTheme, "board:${board.id}")
        cache.get(cacheKey)?.let { return it }

        if (fileReader != null && currentManifest.workspaceRoot.isNotBlank()) {
            val fullPath = if (board.file.startsWith("/")) {
                board.file
            } else {
                "${currentManifest.workspaceRoot}/.design/${board.file}"
            }
            val remoteHtml = fileReader.readTextFile(fullPath)
            if (remoteHtml != null) {
                cache.put(cacheKey, remoteHtml, isPreload = false)
                return remoteHtml
            }
        }

        return DesignCanvasDemoFixtures.boardHtml(board)
    }

    @OptIn(ExperimentalEncodingApi::class)
    private suspend fun resolveSnapshotUnlocked(board: DesignBoardSummary): DesignSnapshotPayload {
        val snapCacheKey = cache.keyFor(currentScopeKey, board.contentHash.ifBlank { "${currentManifest.rev}" }, currentTheme, "snap:${board.id}")
        cache.get(snapCacheKey)?.let { cachedB64 ->
            return DesignSnapshotPayload(
                boardId = board.id,
                hash = board.contentHash.ifBlank { "cached" },
                mimeType = "image/jpeg",
                base64Data = cachedB64,
                width = board.w.toInt(),
                height = board.h.toInt(),
            )
        }

        if (fileReader != null && currentManifest.workspaceRoot.isNotBlank() && !board.snapshotPath.isNullOrBlank()) {
            val fullSnap = "${currentManifest.workspaceRoot}/${board.snapshotPath}"
            val bytes = fileReader.readBinaryFile(fullSnap)
            if (bytes != null && bytes.isNotEmpty()) {
                val b64 = Base64.encode(bytes)
                cache.put(snapCacheKey, b64, isPreload = true)
                val mime = if (fullSnap.endsWith(".png", ignoreCase = true)) "image/png"
                else if (fullSnap.endsWith(".webp", ignoreCase = true)) "image/webp"
                else "image/jpeg"
                return DesignSnapshotPayload(
                    boardId = board.id,
                    hash = board.contentHash.ifBlank { "live" },
                    mimeType = mime,
                    base64Data = b64,
                    width = board.w.toInt(),
                    height = board.h.toInt(),
                )
            }
        }

        // Deterministic real SVG thumbnail so overview cards NEVER render blank white boxes
        val bg = board.dominantBg ?: if (currentTheme == "dark") "#1C1C1E" else "#F2F2F7"
        val fg = if (currentTheme == "dark" || bg.startsWith("#0") || bg.startsWith("#1")) "#F5F5F7" else "#1D1D1F"
        val accent = "#0071E3"
        val svg = """
            <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 300 400">
              <rect width="300" height="400" rx="20" fill="$bg"/>
              <rect x="20" y="24" width="110" height="14" rx="7" fill="$fg" fill-opacity="0.20"/>
              <text x="20" y="72" font-family="-apple-system,system-ui,sans-serif" font-size="20" font-weight="700" fill="$fg">${escapeXml(board.label.take(22))}</text>
              <rect x="20" y="96" width="260" height="108" rx="16" fill="$accent" fill-opacity="0.14"/>
              <rect x="36" y="116" width="120" height="12" rx="6" fill="$accent"/>
              <rect x="36" y="140" width="180" height="10" rx="5" fill="$fg" fill-opacity="0.28"/>
              <rect x="20" y="222" width="124" height="86" rx="14" fill="$fg" fill-opacity="0.08"/>
              <rect x="156" y="222" width="124" height="86" rx="14" fill="$fg" fill-opacity="0.08"/>
              <rect x="20" y="332" width="260" height="44" rx="22" fill="$accent"/>
            </svg>
        """.trimIndent()
        return DesignSnapshotPayload(
            boardId = board.id,
            hash = board.contentHash.ifBlank { "svg-preview" },
            mimeType = "image/svg+xml",
            base64Data = Base64.encode(svg.encodeToByteArray()),
            source = "svg-preview",
            width = 300,
            height = 400,
        )
    }

    private fun buildShareableStandaloneHtml(
        manifest: DesignWorkspaceManifest,
        boards: List<Pair<DesignBoardSummary, String>>,
    ): String {
        val sections = boards.mapIndexed { idx, (board, html) ->
            val label = "${(idx + 1).toString().padStart(2, '0')} ${board.label}"
            """<section data-agy-board="${escapeHtml(board.id)}" data-screen-label="${escapeHtml(label)}" style="width:${board.w.toInt()}px;min-height:${board.h.toInt()}px;background:#FFFFFF;border-radius:16px;overflow:hidden;border:1px solid rgba(0,0,0,0.08);">$html</section>"""
        }.joinToString("\n")
        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
            <meta charset="utf-8"/>
            <meta name="viewport" content="width=device-width,initial-scale=1"/>
            <title>${escapeHtml(manifest.projectName)}</title>
            <style>
            ${manifest.tokensCss}
            body{margin:0;padding:24px;background:#F2F2F7;color:#1D1D1F;font-family:-apple-system,BlinkMacSystemFont,system-ui,sans-serif;display:flex;flex-wrap:wrap;gap:24px;align-items:flex-start;}
            </style>
            </head>
            <body>
            $sections
            </body>
            </html>
        """.trimIndent()
    }

    private fun encodeSuccess(id: String, resultJson: String, isMcpToolsCall: Boolean): String {
        if (!isMcpToolsCall) {
            return json.encodeToString(DesignCanvasRpcResponse(id = id, ok = true, resultJson = resultJson))
        }
        val structured = runCatching { json.parseToJsonElement(resultJson) }.getOrElse { JsonPrimitive(resultJson) }
        val envelope = buildJsonObject {
            put("requestId", id)
            put("id", id)
            put("ok", true)
            put("resultJson", resultJson)
            put(
                "result",
                buildJsonObject {
                    put(
                        "content",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "text")
                                    put("text", resultJson)
                                },
                            )
                        },
                    )
                    put("structuredContent", structured)
                },
            )
        }
        return envelope.toString()
    }

    private fun encodeError(id: String, code: String, message: String, isMcpToolsCall: Boolean): String {
        if (!isMcpToolsCall) {
            return json.encodeToString(DesignCanvasRpcResponse(id = id, ok = false, errorCode = code, errorMessage = message))
        }
        val envelope = buildJsonObject {
            put("requestId", id)
            put("id", id)
            put("ok", false)
            put("errorCode", code)
            put("errorMessage", message)
            put(
                "error",
                buildJsonObject {
                    put("code", -32000)
                    put("message", "$code: $message")
                },
            )
        }
        return envelope.toString()
    }

    private fun escapeHtml(raw: String): String = raw
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escapeXml(raw: String): String = escapeHtml(raw).replace("'", "&apos;")
}

/**
 * Clean built-in fallback preview workspace when inspecting AGY Design offline or without
 * a paired host workspace. Uses generic Acme placeholders only.
 */
public object DesignCanvasDemoFixtures {
    public fun defaultManifest(
        projectName: String = "Acme Mobile Flow",
        workspaceRoot: String = "/demo/acme-design",
    ): DesignWorkspaceManifest = DesignWorkspaceManifest(
        projectName = projectName,
        workspaceRoot = workspaceRoot,
        rev = 1,
        activePacks = listOf("apple-ios@26-liquid-glass"),
        boards = listOf(
            DesignBoardSummary(
                id = "01-home",
                uid = "brd_demo0001",
                label = "Home Overview",
                file = "boards/01-home.html",
                platform = DesignBoardPlatform.IOS,
                status = DesignBoardStatus.DRAFT,
                x = 0.0,
                y = 0.0,
                w = 393.0,
                h = 852.0,
                dominantBg = "#F2F2F7",
            ),
            DesignBoardSummary(
                id = "02-detail",
                uid = "brd_demo0002",
                label = "Item Detail",
                file = "boards/02-detail.html",
                platform = DesignBoardPlatform.IOS,
                status = DesignBoardStatus.IN_REVIEW,
                x = 460.0,
                y = 0.0,
                w = 393.0,
                h = 852.0,
                dominantBg = "#FFFFFF",
            ),
            DesignBoardSummary(
                id = "03-sheet",
                uid = "brd_demo0003",
                label = "Action Sheet",
                file = "boards/03-sheet.html",
                platform = DesignBoardPlatform.IOS,
                status = DesignBoardStatus.APPROVED,
                x = 920.0,
                y = 0.0,
                w = 393.0,
                h = 852.0,
                dominantBg = "#1C1C1E",
            ),
            DesignBoardSummary(
                id = "04-settings",
                uid = "brd_demo0004",
                label = "Preferences",
                file = "boards/04-settings.html",
                platform = DesignBoardPlatform.IOS,
                status = DesignBoardStatus.DRAFT,
                x = 1380.0,
                y = 0.0,
                w = 393.0,
                h = 852.0,
                dominantBg = "#F2F2F7",
            ),
        ),
        flows = listOf(
            DesignFlowEdge(id = "edge-1", fromBoard = "01-home", triggerUeId = "cta-primary", toBoard = "02-detail"),
            DesignFlowEdge(id = "edge-2", fromBoard = "02-detail", triggerUeId = "cta-sheet", toBoard = "03-sheet"),
        ),
        sourceMode = DesignWorkspaceSourceMode.DEMO_FALLBACK,
    )

    public fun boardHtml(board: DesignBoardSummary): String = """
        <div style="padding:20px;font-family:-apple-system,BlinkMacSystemFont,system-ui,sans-serif;background:${board.dominantBg ?: "#F2F2F7"};min-height:460px;color:#1D1D1F;">
          <p data-ue-id="eyebrow-${board.id}" style="margin:0 0 6px;font-size:12px;font-weight:600;color:#6E6E73;text-transform:uppercase;">${board.platform.wireValue()}</p>
          <h1 data-ue-id="title-${board.id}" style="margin:0 0 16px;font-size:28px;font-weight:700;letter-spacing:-0.02em;">${board.label}</h1>
          <div data-ue-id="card-${board.id}" style="background:#FFFFFF;border-radius:20px;padding:16px;margin-bottom:16px;">
            <div data-ue-id="metric-${board.id}" style="font-size:24px;font-weight:700;font-variant-numeric:tabular-nums;">99.4%</div>
            <div data-ue-id="sub-${board.id}" style="font-size:14px;color:#6E6E73;margin-top:4px;">Interactive mobile artboard ready to inspect</div>
          </div>
          <button data-ue-id="cta-primary" type="button" style="width:100%;min-height:48px;border:0;border-radius:9999px;background:#0071E3;color:#FFFFFF;font-size:16px;font-weight:600;">Continue</button>
        </div>
    """.trimIndent()
}
