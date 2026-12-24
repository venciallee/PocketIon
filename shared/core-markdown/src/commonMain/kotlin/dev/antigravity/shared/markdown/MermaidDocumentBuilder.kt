package dev.antigravity.shared.markdown

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Recognized Mermaid diagram families for compact card badges and fullscreen titles.
 */
public enum class MermaidDiagramKind(
    public val englishLabel: String,
    public val chineseLabel: String,
) {
    FLOWCHART("Flowchart", "流程图"),
    SEQUENCE("Sequence", "时序图"),
    STATE("State", "状态图"),
    CLASS("Class", "类图"),
    ER("ER Diagram", "ER 图"),
    GANTT("Gantt", "甘特图"),
    PIE("Pie Chart", "饼图"),
    XYCHART("XY Chart", "折线/柱图"),
    MINDMAP("Mindmap", "思维导图"),
    TIMELINE("Timeline", "时间线"),
    DIAGRAM("Diagram", "图表");

    public fun localizedLabel(isChinese: Boolean): String =
        if (isChinese) chineseLabel else englishLabel
}

/**
 * Lightweight static metadata parsed from Mermaid source without executing JS.
 */
public data class MermaidDiagramMetadata(
    public val kind: MermaidDiagramKind,
    public val subgraphCount: Int,
    public val isHorizontalFlow: Boolean,
) {
    public fun compactBadge(isChinese: Boolean): String {
        val kindText = kind.localizedLabel(isChinese)
        return if (subgraphCount > 0) {
            if (isChinese) "$kindText · $subgraphCount 分组" else "$kindText · $subgraphCount groups"
        } else {
            kindText
        }
    }
}

/**
 * Option A ("Readable Horizontal Pan") sizing result for inline chat Mermaid cards.
 */
public data class MermaidInlineLayoutMetrics(
    public val scale: Double,
    public val displayWidth: Int,
    public val displayHeight: Int,
    public val containerHeight: Int,
    public val isHorizontallyScrollable: Boolean,
)

/**
 * Presentation mode for the offline Mermaid HTML document.
 */
public enum class MermaidRenderMode {
    INLINE_READABLE_PAN,
    FULLSCREEN_INTERACTIVE,
}

/**
 * Shared offline Mermaid metadata parser, readable-pan layout math, and HTML document builder.
 *
 * Keeps iOS (`WKWebView`) and Android (`WebView`) 1:1 aligned on:
 * - `securityLevel: 'strict'` (zero XSS / click-script execution, zero remote CDN requests)
 * - PocketIon Light / Obsidian Dark semantic palette (subgraph boxes, auto-wrapped nodes, pill edge labels)
 * - Option A readable horizontal pan sizing (preserves legibility on wide `flowchart LR` diagrams)
 */
public object MermaidDocumentBuilder {

    public const val DEFAULT_MIN_READABLE_SCALE: Double = 0.78
    public const val DEFAULT_MAX_INLINE_HEIGHT: Double = 360.0
    public const val DEFAULT_MIN_INLINE_HEIGHT: Double = 148.0
    public const val DEFAULT_HORIZONTAL_PADDING: Double = 24.0
    public const val DEFAULT_VERTICAL_PADDING: Double = 24.0

    public fun inspect(rawSource: String): MermaidDiagramMetadata {
        val normalized = rawSource.replace("\r\n", "\n").replace('\r', '\n')
        val rawLines = normalized.split('\n')

        var index = 0
        // Skip optional YAML frontmatter (`--- ... ---`)
        if (rawLines.firstOrNull()?.trim() == "---") {
            index = 1
            while (index < rawLines.size && rawLines[index].trim() != "---") {
                index++
            }
            if (index < rawLines.size) index++
        }

        var headerLine = ""
        var subgraphCount = 0
        var inInitDirective = false

        for (i in index until rawLines.size) {
            val trimmed = rawLines[i].trim()
            if (trimmed.isEmpty()) continue
            if (inInitDirective) {
                if (trimmed.contains("}%%")) inInitDirective = false
                continue
            }
            if (trimmed.startsWith("%%{")) {
                if (!trimmed.contains("}%%")) inInitDirective = true
                continue
            }
            if (trimmed.startsWith("%%")) continue

            if (headerLine.isEmpty()) {
                headerLine = trimmed
            }
            val lower = trimmed.lowercase()
            if (lower == "subgraph" || lower.startsWith("subgraph ") || lower.startsWith("subgraph\t")) {
                subgraphCount++
            }
        }

        val lowerHeader = headerLine.lowercase()
        val kind = when {
            lowerHeader.startsWith("flowchart") || lowerHeader.startsWith("graph") -> MermaidDiagramKind.FLOWCHART
            lowerHeader.startsWith("sequencediagram") -> MermaidDiagramKind.SEQUENCE
            lowerHeader.startsWith("statediagram") -> MermaidDiagramKind.STATE
            lowerHeader.startsWith("classdiagram") -> MermaidDiagramKind.CLASS
            lowerHeader.startsWith("erdiagram") -> MermaidDiagramKind.ER
            lowerHeader.startsWith("gantt") -> MermaidDiagramKind.GANTT
            lowerHeader.startsWith("pie") -> MermaidDiagramKind.PIE
            lowerHeader.startsWith("xychart") -> MermaidDiagramKind.XYCHART
            lowerHeader.startsWith("mindmap") -> MermaidDiagramKind.MINDMAP
            lowerHeader.startsWith("timeline") -> MermaidDiagramKind.TIMELINE
            else -> MermaidDiagramKind.DIAGRAM
        }

        val headerTokens = lowerHeader.split(Regex("\\s+"))
        val direction = headerTokens.getOrNull(1).orEmpty()
        val isHorizontalFlow = kind == MermaidDiagramKind.FLOWCHART && (direction == "lr" || direction == "rl")

        return MermaidDiagramMetadata(
            kind = kind,
            subgraphCount = subgraphCount,
            isHorizontalFlow = isHorizontalFlow,
        )
    }

    /**
     * Computes readable inline dimensions for Option A:
     * - Narrow diagrams fit comfortably inside the card width with zero horizontal scrolling.
     * - Wide diagrams preserve a readable scale floor (`minReadableScale`) and enable smooth
     *   horizontal panning inside the card while capping vertical height to avoid nested vertical scroll.
     */
    public fun computeInlineMetrics(
        naturalWidth: Double,
        naturalHeight: Double,
        viewportWidth: Double,
        minReadableScale: Double = DEFAULT_MIN_READABLE_SCALE,
        maxInlineHeight: Double = DEFAULT_MAX_INLINE_HEIGHT,
        minInlineHeight: Double = DEFAULT_MIN_INLINE_HEIGHT,
        horizontalPadding: Double = DEFAULT_HORIZONTAL_PADDING,
        verticalPadding: Double = DEFAULT_VERTICAL_PADDING,
    ): MermaidInlineLayoutMetrics {
        if (!naturalWidth.isFinite() || !naturalHeight.isFinite() || naturalWidth <= 0.0 || naturalHeight <= 0.0) {
            val safeViewport = if (viewportWidth.isFinite() && viewportWidth > 0.0) viewportWidth.toInt() else 320
            return MermaidInlineLayoutMetrics(
                scale = 1.0,
                displayWidth = safeViewport,
                displayHeight = 200,
                containerHeight = 224,
                isHorizontallyScrollable = false,
            )
        }

        val effectiveViewport = if (viewportWidth.isFinite() && viewportWidth > 120.0) viewportWidth else 340.0
        val availableWidth = max(120.0, effectiveViewport - horizontalPadding)
        val fitWidthScale = availableWidth / naturalWidth

        var scale = if (fitWidthScale >= minReadableScale) {
            min(1.0, fitWidthScale)
        } else {
            minReadableScale
        }

        val maxSvgHeight = max(140.0, maxInlineHeight - verticalPadding)
        if (naturalHeight * scale > maxSvgHeight) {
            val heightFitScale = maxSvgHeight / naturalHeight
            val heightScaleFloor = if (fitWidthScale < minReadableScale) 0.62 else 0.55
            scale = min(scale, max(heightScaleFloor, heightFitScale))
        }

        val displayW = max(1, ceil(naturalWidth * scale).toInt())
        val displayH = max(1, ceil(naturalHeight * scale).toInt())
        val containerH = min(
            maxInlineHeight.toInt(),
            max(minInlineHeight.toInt(), displayH + verticalPadding.toInt()),
        )
        val scrollable = displayW > (availableWidth + 4.0)

        return MermaidInlineLayoutMetrics(
            scale = scale,
            displayWidth = displayW,
            displayHeight = displayH,
            containerHeight = containerH,
            isHorizontallyScrollable = scrollable,
        )
    }

    /**
     * Escapes arbitrary Mermaid text as a safe JS string literal that cannot break out of `<script>`.
     */
    public fun escapeForJsStringLiteral(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        sb.append('"')
        for (ch in raw) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '<' -> sb.append("\\u003C")
                '>' -> sb.append("\\u003E")
                '&' -> sb.append("\\u0026")
                '\u2028' -> sb.append("\\u2028")
                '\u2029' -> sb.append("\\u2029")
                else -> sb.append(ch)
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /**
     * Builds the offline HTML document that renders [source] with bundled `mermaid.min.js`
     * (or mounts [cachedSvg] directly without invoking Mermaid JS).
     *
     * @param scriptSrc Optional relative script URL (e.g. `"mermaid.min.js"` on Android assets).
     *                  Pass `null` on iOS when `mermaid.min.js` is injected via `WKUserScript`.
     */
    public fun buildHtmlDocument(
        source: String,
        isDarkMode: Boolean,
        mode: MermaidRenderMode,
        cachedSvg: String? = null,
        cachedNaturalWidth: Double = 0.0,
        cachedNaturalHeight: Double = 0.0,
        scriptSrc: String? = null,
    ): String {
        // In the conversation the diagram sits on the card fill, on its own screen on the canvas.
        val bg = if (mode == MermaidRenderMode.FULLSCREEN_INTERACTIVE) {
            if (isDarkMode) "#0D0E12" else "#FBFCFE"
        } else {
            if (isDarkMode) "#1B1C1E" else "#ECEEF1"
        }
        val text = if (isDarkMode) "#F3F5F9" else "#111827"
        val muted = if (isDarkMode) "#9CA5B8" else "#475569"
        val nodeBg = if (isDarkMode) "#181B24" else "#FFFFFF"
        val nodeBorder = if (isDarkMode) "#6D8FD6" else "#94A8D8"
        val lineColor = if (isDarkMode) "#7A9CE8" else "#4F77D6"
        val subBg = if (isDarkMode) "rgba(255,255,255,0.035)" else "#F4F6FA"
        val subBorder = if (isDarkMode) "rgba(142,180,255,0.28)" else "#CBD5E1"
        val edgePillBg = if (isDarkMode) "#171A23" else "#FFFFFF"
        val edgePillBorder = if (isDarkMode) "rgba(142,180,255,0.30)" else "#D5DDF0"
        val edgePillText = if (isDarkMode) "#DCE6FF" else "#334155"
        val secondaryBg = if (isDarkMode) "#1E2230" else "#F4F6FA"
        val tertiaryBg = if (isDarkMode) "#161922" else "#F8FAFC"
        val actorLine = if (isDarkMode) "rgba(255,255,255,0.18)" else "rgba(15,23,42,0.18)"
        val noteBg = if (isDarkMode) "#222634" else "#F8FAFC"
        val colorScheme = if (isDarkMode) "dark" else "light"
        val isFullscreen = mode == MermaidRenderMode.FULLSCREEN_INTERACTIVE
        // Always lock browser viewport scaling; fullscreen uses our unified crisp-vector pinch + toolbar engine
        // so two-finger pinch, double-tap, and toolbar buttons stay 100% in sync without fighting each other.
        val viewportMeta = "width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no, shrink-to-fit=no"

        val scriptTag = if (cachedSvg == null && !scriptSrc.isNullOrBlank()) {
            """<script src="$scriptSrc"></script>"""
        } else {
            ""
        }

        val sourceLiteral = escapeForJsStringLiteral(source.trim())
        val hasCachedSvg = !cachedSvg.isNullOrBlank()
        val initialSvgHtml = cachedSvg.orEmpty()

        return """<!doctype html>
<html>
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="$viewportMeta">
  $scriptTag
  <style>
    :root { color-scheme: $colorScheme; }
    * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
    html, body {
      margin: 0;
      padding: 0;
      width: 100%;
      background: $bg;
      color: $text;
      font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Noto Sans CJK SC", Roboto, sans-serif;
      -webkit-text-size-adjust: 100%;
    }
    /* Not on the body too: it would scroll by itself, and the page, which the script follows, never would. */
    html {
      overflow-x: ${if (isFullscreen) "auto" else "auto"};
      overflow-y: ${if (isFullscreen) "auto" else "hidden"};
      -webkit-overflow-scrolling: touch;
    }
    /* A diagram cut to the card's height ends there. `hidden` alone leaves the rest within reach of a finger on iOS,
       and a drag then moves the page in the card instead of the conversation. */
    body {
      ${if (isFullscreen) "" else "height: 100vh; overflow-y: clip;"}
    }
    #stage {
      ${if (isFullscreen) "min-width: 100%; width: max-content; min-height: 100vh; display: flex; justify-content: center; align-items: center; padding: 24px 24px 88px 24px;" else "width: 100%; padding: 12px; display: flex; justify-content: flex-start; align-items: center;"}
    }
    #stage.centered {
      justify-content: center;
    }
    #diagram {
      display: inline-block;
      line-height: 1;
      transform-origin: top left;
    }
    #diagram svg {
      display: block;
      max-width: none !important;
      height: auto;
      overflow: visible;
    }
    /* Polish Mermaid SVG clusters, nodes & pill-backed edge labels */
    #diagram svg .cluster rect {
      rx: 10px;
      ry: 10px;
      fill: $subBg !important;
      stroke: $subBorder !important;
      stroke-width: 1.2px !important;
    }
    #diagram svg .cluster-label span,
    #diagram svg .cluster-label text,
    #diagram svg .cluster-label p {
      color: $muted !important;
      fill: $muted !important;
      font-weight: 600 !important;
      font-size: 12px !important;
    }
    #diagram svg .node rect,
    #diagram svg .node polygon,
    #diagram svg .node circle,
    #diagram svg .node ellipse {
      rx: 9px;
      ry: 9px;
      stroke-width: 1.3px;
    }
    #diagram svg .nodeLabel,
    #diagram svg .nodeLabel p {
      font-size: 12.5px !important;
      line-height: 1.35 !important;
      font-weight: 500;
    }
    #diagram svg .edgeLabel {
      background-color: $edgePillBg !important;
      color: $edgePillText !important;
      border: 1px solid $edgePillBorder;
      border-radius: 999px;
      padding: 2px 8px !important;
      font-size: 11.5px !important;
      line-height: 1.3 !important;
      box-shadow: 0 1px 2px rgba(0, 0, 0, ${if (isDarkMode) "0.24" else "0.05"});
    }
    #diagram svg .edgeLabel p,
    #diagram svg .edgeLabel span,
    #diagram svg .edgeLabel rect {
      background-color: transparent !important;
      color: $edgePillText !important;
      fill: $edgePillBg !important;
      margin: 0 !important;
    }
    /* The pill is wider than the text Mermaid measured: center it there and let it reach out. */
    #diagram svg .edgeLabel foreignObject {
      overflow: visible;
    }
    #diagram svg .edgeLabel .labelBkg {
      display: block !important;
      background-color: transparent !important;
    }
    #diagram svg .edgeLabel span.edgeLabel {
      display: inline-block;
      margin: 0 -9px !important;
      border-radius: 11px;
      background-color: $edgePillBg !important;
    }
    #diagram svg .edgeLabel span.edgeLabel:empty {
      display: none;
    }
    #diagram svg .flowchart-link,
    #diagram svg path.path {
      stroke-width: 1.6px !important;
    }
  </style>
</head>
<body>
  <div id="stage"><div id="diagram">$initialSvgHtml</div></div>
  <script>
    (function() {
      var IS_FULLSCREEN = ${if (isFullscreen) "true" else "false"};
      var IS_DARK = ${if (isDarkMode) "true" else "false"};
      var HAS_CACHED_SVG = ${if (hasCachedSvg) "true" else "false"};
      var CACHED_W = $cachedNaturalWidth;
      var CACHED_H = $cachedNaturalHeight;
      var SOURCE = $sourceLiteral;
      var naturalW = CACHED_W || 0;
      var naturalH = CACHED_H || 0;
      var lastScrollState = '';
      var currentZoom = 1.0;
      var committedZoom = 1.0;

      function emit(payload) {
        try {
          if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.mermaidBridge) {
            window.webkit.messageHandlers.mermaidBridge.postMessage(payload);
          } else if (window.AntigravityMermaidBridge && typeof window.AntigravityMermaidBridge.onEvent === 'function') {
            window.AntigravityMermaidBridge.onEvent(JSON.stringify(payload));
          }
        } catch (e) {}
      }

      function measureNaturalSize(svg) {
        var w = 0, h = 0;
        var vb = svg.getAttribute('viewBox');
        if (vb) {
          var parts = vb.trim().split(/[\s,]+/).map(Number);
          if (parts.length === 4 && parts[2] > 0 && parts[3] > 0) {
            w = parts[2];
            h = parts[3];
          }
        }
        if ((!w || !h) && svg.getBBox) {
          try {
            var bb = svg.getBBox();
            if (bb.width > 0 && bb.height > 0) {
              w = bb.width + 16;
              h = bb.height + 16;
            }
          } catch (e) {}
        }
        if (!w || !h) {
          var rect = svg.getBoundingClientRect();
          w = rect.width || 320;
          h = rect.height || 180;
        }
        return { w: Math.ceil(w), h: Math.ceil(h) };
      }

      function computeInlineLayout(natW, natH) {
        var vw = document.documentElement.clientWidth || window.innerWidth || 340;
        var availW = Math.max(120, vw - 24);
        var minReadable = $DEFAULT_MIN_READABLE_SCALE;
        var maxContainerH = $DEFAULT_MAX_INLINE_HEIGHT;
        var minContainerH = $DEFAULT_MIN_INLINE_HEIGHT;
        var fitW = availW / natW;
        var scale = fitW >= minReadable ? Math.min(1.0, fitW) : minReadable;
        var maxSvgH = Math.max(140, maxContainerH - 24);
        if (natH * scale > maxSvgH) {
          var floor = fitW < minReadable ? 0.62 : 0.55;
          scale = Math.min(scale, Math.max(floor, maxSvgH / natH));
        }
        var dispW = Math.max(1, Math.ceil(natW * scale));
        var dispH = Math.max(1, Math.ceil(natH * scale));
        var containerH = Math.min(maxContainerH, Math.max(minContainerH, dispH + 24));
        var canScrollX = dispW > (availW + 4);
        return { scale: scale, dispW: dispW, dispH: dispH, containerH: containerH, canScrollX: canScrollX };
      }

      function reportScrollEdge() {
        if (IS_FULLSCREEN) return;
        var maxScroll = Math.max(0, document.documentElement.scrollWidth - document.documentElement.clientWidth);
        var scrollLeft = window.scrollX || document.documentElement.scrollLeft || 0;
        var canScrollX = maxScroll > 4;
        var atRightEdge = !canScrollX || (scrollLeft >= maxScroll - 10);
        var key = (canScrollX ? '1' : '0') + ':' + (atRightEdge ? '1' : '0');
        if (key !== lastScrollState) {
          lastScrollState = key;
          emit({ type: 'scroll', canScrollX: canScrollX, atRightEdge: atRightEdge });
        }
      }

      function applyLayout(svg, sendSvgMarkup) {
        if (!svg) return;
        var measured = (naturalW > 0 && naturalH > 0) ? { w: naturalW, h: naturalH } : measureNaturalSize(svg);
        naturalW = measured.w;
        naturalH = measured.h;
        if (!svg.getAttribute('viewBox')) {
          svg.setAttribute('viewBox', '0 0 ' + naturalW + ' ' + naturalH);
        }
        var stage = document.getElementById('stage');
        if (IS_FULLSCREEN) {
          svg.setAttribute('width', String(naturalW));
          svg.setAttribute('height', String(naturalH));
          svg.style.width = naturalW + 'px';
          svg.style.height = naturalH + 'px';
          stage.classList.add('centered');
          applyFullscreenZoom(computeFitZoom());
          emit({
            type: 'ready',
            naturalWidth: naturalW,
            naturalHeight: naturalH,
            containerHeight: naturalH + 48,
            canScrollX: true,
            atRightEdge: false,
            zoom: currentZoom,
            svg: sendSvgMarkup ? svg.outerHTML : ''
          });
          return;
        }

        var metrics = computeInlineLayout(naturalW, naturalH);
        svg.setAttribute('width', String(metrics.dispW));
        svg.setAttribute('height', String(metrics.dispH));
        svg.style.width = metrics.dispW + 'px';
        svg.style.height = metrics.dispH + 'px';
        if (metrics.canScrollX) {
          stage.classList.remove('centered');
        } else {
          stage.classList.add('centered');
        }
        emit({
          type: 'ready',
          naturalWidth: naturalW,
          naturalHeight: naturalH,
          containerHeight: metrics.containerH,
          canScrollX: metrics.canScrollX,
          atRightEdge: !metrics.canScrollX,
          svg: sendSvgMarkup ? svg.outerHTML : ''
        });
        setTimeout(reportScrollEdge, 60);
      }

      function computeFitZoom() {
        var vw = Math.max(200, (document.documentElement.clientWidth || window.innerWidth || 360) - 48);
        var vh = Math.max(200, (document.documentElement.clientHeight || window.innerHeight || 560) - 132);
        if (naturalW <= 0 || naturalH <= 0) return 1.0;
        return Math.max(0.35, Math.min(1.0, Math.min(vw / naturalW, vh / naturalH)));
      }

      function applyFullscreenZoom(scale, focusX, focusY) {
        if (!IS_FULLSCREEN) return;
        var diagram = document.getElementById('diagram');
        var svg = diagram ? diagram.querySelector('svg') : null;
        if (!svg || naturalW <= 0 || naturalH <= 0) return;
        var vw = document.documentElement.clientWidth || window.innerWidth || 360;
        var vh = document.documentElement.clientHeight || window.innerHeight || 560;
        var fx = (typeof focusX === 'number' && isFinite(focusX)) ? focusX : (vw / 2);
        var fy = (typeof focusY === 'number' && isFinite(focusY)) ? focusY : (vh / 2);
        var prevRect = diagram.getBoundingClientRect();
        var relX = prevRect.width > 1 ? (fx - prevRect.left) / prevRect.width : 0.5;
        var relY = prevRect.height > 1 ? (fy - prevRect.top) / prevRect.height : 0.5;

        var clamped = Math.max(0.35, Math.min(4.0, scale));
        currentZoom = clamped;
        committedZoom = clamped;
        diagram.style.transform = '';
        var w = Math.ceil(naturalW * clamped);
        var h = Math.ceil(naturalH * clamped);
        svg.style.width = w + 'px';
        svg.style.height = h + 'px';
        svg.setAttribute('width', String(w));
        svg.setAttribute('height', String(h));

        var nextRect = diagram.getBoundingClientRect();
        var dx = (nextRect.left + relX * nextRect.width) - fx;
        var dy = (nextRect.top + relY * nextRect.height) - fy;
        if (isFinite(dx) && isFinite(dy) && (Math.abs(dx) > 1 || Math.abs(dy) > 1)) {
          window.scrollBy(dx, dy);
        }
        emit({ type: 'zoom', zoom: clamped });
      }

      window.__agyMermaidZoom = {
        set: function(scale) { applyFullscreenZoom(scale); },
        step: function(delta) { applyFullscreenZoom(currentZoom + delta); },
        fit: function() {
          applyFullscreenZoom(computeFitZoom());
          window.scrollTo(0, 0);
        },
        reset100: function() { applyFullscreenZoom(1.0); },
        toggleFitOr100: function(focusX, focusY) {
          var fit = computeFitZoom();
          if (Math.abs(currentZoom - fit) < 0.08) {
            var target = fit >= 0.9 ? Math.min(2.0, fit * 1.75) : 1.0;
            applyFullscreenZoom(target, focusX, focusY);
          } else {
            applyFullscreenZoom(fit, focusX, focusY);
            window.scrollTo(0, 0);
          }
        }
      };

      // Unified touch engine:
      // - Inline: single tap (<8px move) opens fullscreen; horizontal drag pans smoothly.
      // - Fullscreen: 2-finger pinch (120fps preview + crisp Retina vector commit) + double-tap toggle.
      var tapStartX = 0, tapStartY = 0, tapStartTime = 0, tapMoved = false;
      var lastTapTime = 0, lastTapX = 0, lastTapY = 0;
      var pinchActive = false, pinchStartDist = 0, pinchStartZoom = 1.0;
      var pinchStartMidX = 0, pinchStartMidY = 0, pinchLastMidX = 0, pinchLastMidY = 0;
      var pinchStartRectLeft = 0, pinchStartRectTop = 0, lastZoomEmitMs = 0;

      function touchDistance(t1, t2) {
        var dx = t1.clientX - t2.clientX;
        var dy = t1.clientY - t2.clientY;
        return Math.sqrt(dx * dx + dy * dy);
      }

      document.addEventListener('touchstart', function(ev) {
        if (IS_FULLSCREEN && ev.touches && ev.touches.length === 2) {
          var diagram = document.getElementById('diagram');
          if (!diagram) return;
          pinchActive = true;
          tapMoved = true;
          var t1 = ev.touches[0], t2 = ev.touches[1];
          pinchStartDist = Math.max(10, touchDistance(t1, t2));
          pinchStartZoom = committedZoom;
          pinchStartMidX = (t1.clientX + t2.clientX) / 2;
          pinchStartMidY = (t1.clientY + t2.clientY) / 2;
          pinchLastMidX = pinchStartMidX;
          pinchLastMidY = pinchStartMidY;
          var rect = diagram.getBoundingClientRect();
          pinchStartRectLeft = rect.left;
          pinchStartRectTop = rect.top;
          return;
        }
        if (ev.touches && ev.touches.length === 1) {
          tapStartX = ev.touches[0].clientX;
          tapStartY = ev.touches[0].clientY;
          tapStartTime = Date.now();
          tapMoved = false;
        } else {
          tapMoved = true;
        }
      }, { passive: true });

      document.addEventListener('touchmove', function(ev) {
        if (IS_FULLSCREEN && pinchActive && ev.touches && ev.touches.length === 2) {
          ev.preventDefault();
          var diagram = document.getElementById('diagram');
          if (!diagram) return;
          var t1 = ev.touches[0], t2 = ev.touches[1];
          var dist = touchDistance(t1, t2);
          var curMidX = (t1.clientX + t2.clientX) / 2;
          var curMidY = (t1.clientY + t2.clientY) / 2;
          pinchLastMidX = curMidX;
          pinchLastMidY = curMidY;
          var nextZoom = Math.max(0.35, Math.min(4.0, pinchStartZoom * (dist / pinchStartDist)));
          currentZoom = nextZoom;
          var ratio = nextZoom / Math.max(0.01, committedZoom);
          var localX = pinchStartMidX - pinchStartRectLeft;
          var localY = pinchStartMidY - pinchStartRectTop;
          var tx = (curMidX - pinchStartMidX) + localX * (1 - ratio);
          var ty = (curMidY - pinchStartMidY) + localY * (1 - ratio);
          diagram.style.transform = 'translate3d(' + tx.toFixed(1) + 'px,' + ty.toFixed(1) + 'px,0) scale(' + ratio.toFixed(4) + ')';
          var now = Date.now();
          if (now - lastZoomEmitMs >= 60) {
            lastZoomEmitMs = now;
            emit({ type: 'zoom', zoom: nextZoom });
          }
          return;
        }
        if (!tapMoved && ev.touches && ev.touches.length === 1) {
          var dx = ev.touches[0].clientX - tapStartX;
          var dy = ev.touches[0].clientY - tapStartY;
          if (dx * dx + dy * dy > 64) {
            tapMoved = true;
          }
        }
      // Only full screen pinches. In the conversation a drag must not wait for this script's answer to scroll.
      }, { passive: !IS_FULLSCREEN });

      function finishPinchIfNeeded(ev) {
        if (!pinchActive) return false;
        if (ev.touches && ev.touches.length >= 2) return true;
        pinchActive = false;
        applyFullscreenZoom(currentZoom, pinchLastMidX, pinchLastMidY);
        return true;
      }

      document.addEventListener('touchend', function(ev) {
        if (finishPinchIfNeeded(ev)) return;
        if (ev.touches && ev.touches.length > 0) return;
        var elapsed = Date.now() - tapStartTime;
        if (tapMoved || elapsed > 300) return;
        if (!IS_FULLSCREEN) {
          emit({ type: 'requestFullscreen' });
          return;
        }
        var now = Date.now();
        var distSq = (tapStartX - lastTapX) * (tapStartX - lastTapX) + (tapStartY - lastTapY) * (tapStartY - lastTapY);
        if (now - lastTapTime < 320 && now - lastTapTime > 30 && distSq < 1600) {
          lastTapTime = 0;
          window.__agyMermaidZoom.toggleFitOr100(tapStartX, tapStartY);
        } else {
          lastTapTime = now;
          lastTapX = tapStartX;
          lastTapY = tapStartY;
        }
      }, { passive: true });

      document.addEventListener('touchcancel', function(ev) {
        finishPinchIfNeeded(ev);
        tapMoved = true;
      }, { passive: true });

      window.addEventListener('scroll', reportScrollEdge, { passive: true });
      window.addEventListener('resize', function() {
        var svg = document.querySelector('#diagram svg');
        if (svg) applyLayout(svg, false);
      });

      function renderDiagram() {
        var container = document.getElementById('diagram');
        if (HAS_CACHED_SVG) {
          var cachedEl = container.querySelector('svg');
          if (cachedEl) {
            applyLayout(cachedEl, false);
            return;
          }
        }
        if (typeof window.mermaid === 'undefined') {
          emit({ type: 'error', message: 'Mermaid runtime unavailable' });
          return;
        }
        try {
          window.mermaid.initialize({
            startOnLoad: false,
            securityLevel: 'strict',
            theme: 'base',
            themeVariables: {
              darkMode: IS_DARK,
              background: '$bg',
              fontFamily: '-apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", "Noto Sans CJK SC", Roboto, sans-serif',
              fontSize: '13px',
              primaryColor: '$nodeBg',
              primaryTextColor: '$text',
              primaryBorderColor: '$nodeBorder',
              lineColor: '$lineColor',
              secondaryColor: '$secondaryBg',
              tertiaryColor: '$tertiaryBg',
              clusterBkg: '$subBg',
              clusterBorder: '$subBorder',
              edgeLabelBackground: '$edgePillBg',
              nodeTextColor: '$text',
              titleColor: '$muted',
              actorBkg: '$nodeBg',
              actorBorder: '$nodeBorder',
              actorTextColor: '$text',
              actorLineColor: '$actorLine',
              signalColor: '$lineColor',
              signalTextColor: '$edgePillText',
              labelBoxBkgColor: '$edgePillBg',
              labelBoxBorderColor: '$edgePillBorder',
              labelTextColor: '$edgePillText',
              noteBkgColor: '$noteBg',
              noteTextColor: '$text',
              noteBorderColor: '$subBorder'
            },
            flowchart: {
              htmlLabels: true,
              curve: 'basis',
              padding: 14,
              nodeSpacing: 34,
              rankSpacing: 52,
              subGraphTitleMargin: { top: 8, bottom: 10 },
              wrappingWidth: 240,
              useMaxWidth: false
            },
            sequence: { useMaxWidth: false, wrap: true },
            state: { useMaxWidth: false },
            er: { useMaxWidth: false },
            class: { useMaxWidth: false },
            gantt: { useMaxWidth: false }
          });

          var renderId = 'agy-mmd-' + Math.random().toString(36).slice(2, 10);
          Promise.resolve(window.mermaid.render(renderId, SOURCE))
            .then(function(result) {
              var svgMarkup = (typeof result === 'string') ? result : (result && result.svg ? result.svg : '');
              if (!svgMarkup) {
                emit({ type: 'error', message: 'Empty Mermaid SVG output' });
                return;
              }
              container.innerHTML = svgMarkup;
              var svgEl = container.querySelector('svg');
              if (!svgEl) {
                emit({ type: 'error', message: 'Rendered SVG element missing' });
                return;
              }
              applyLayout(svgEl, true);
            })
            .catch(function(err) {
              emit({ type: 'error', message: String(err && err.message ? err.message : err) });
            });
        } catch (err) {
          emit({ type: 'error', message: String(err && err.message ? err.message : err) });
        }
      }

      if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', renderDiagram);
      } else {
        renderDiagram();
      }
    })();
  </script>
</body>
</html>"""
    }
}
