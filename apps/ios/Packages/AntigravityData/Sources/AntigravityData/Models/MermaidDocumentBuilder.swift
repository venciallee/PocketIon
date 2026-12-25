import Foundation

/// Recognized Mermaid diagram families for compact card badges and fullscreen titles.
public enum MermaidDiagramKind: String, Sendable, Equatable {
    case flowchart
    case sequence
    case state
    case classDiagram
    case er
    case gantt
    case pie
    case xyChart
    case mindmap
    case timeline
    case diagram

    public func localizedLabel(isChinese: Bool) -> String {
        switch self {
        case .flowchart: return isChinese ? "流程图" : "Flowchart"
        case .sequence: return isChinese ? "时序图" : "Sequence"
        case .state: return isChinese ? "状态图" : "State"
        case .classDiagram: return isChinese ? "类图" : "Class"
        case .er: return isChinese ? "ER 图" : "ER Diagram"
        case .gantt: return isChinese ? "甘特图" : "Gantt"
        case .pie: return isChinese ? "饼图" : "Pie Chart"
        case .xyChart: return isChinese ? "折线/柱图" : "XY Chart"
        case .mindmap: return isChinese ? "思维导图" : "Mindmap"
        case .timeline: return isChinese ? "时间线" : "Timeline"
        case .diagram: return isChinese ? "图表" : "Diagram"
        }
    }
}

/// Lightweight static metadata parsed from Mermaid source without executing JS.
public struct MermaidDiagramMetadata: Sendable, Equatable {
    public let kind: MermaidDiagramKind
    public let subgraphCount: Int
    public let isHorizontalFlow: Bool

    public init(kind: MermaidDiagramKind, subgraphCount: Int, isHorizontalFlow: Bool) {
        self.kind = kind
        self.subgraphCount = subgraphCount
        self.isHorizontalFlow = isHorizontalFlow
    }

    public func compactBadge(isChinese: Bool) -> String {
        let kindText = kind.localizedLabel(isChinese: isChinese)
        if subgraphCount > 0 {
            return isChinese ? "\(kindText) · \(subgraphCount) 分组" : "\(kindText) · \(subgraphCount) groups"
        }
        return kindText
    }
}

/// Option A ("Readable Horizontal Pan") sizing result for inline chat Mermaid cards.
public struct MermaidInlineLayoutMetrics: Sendable, Equatable {
    public let scale: Double
    public let displayWidth: Int
    public let displayHeight: Int
    public let containerHeight: Int
    public let isHorizontallyScrollable: Bool

    public init(
        scale: Double,
        displayWidth: Int,
        displayHeight: Int,
        containerHeight: Int,
        isHorizontallyScrollable: Bool
    ) {
        self.scale = scale
        self.displayWidth = displayWidth
        self.displayHeight = displayHeight
        self.containerHeight = containerHeight
        self.isHorizontallyScrollable = isHorizontallyScrollable
    }
}

/// Presentation mode for the offline Mermaid HTML document.
public enum MermaidRenderMode: Sendable, Equatable {
    case inlineReadablePan
    case fullscreenInteractive
}

/// Pure Swift 6 parity implementation of `shared/core-markdown`'s `MermaidDocumentBuilder`
/// (extension-safe: zero UIKit/WebKit imports).
public enum MermaidDocumentBuilder {
    public static let defaultMinReadableScale: Double = 0.78
    public static let defaultMaxInlineHeight: Double = 360.0
    public static let defaultMinInlineHeight: Double = 148.0
    public static let defaultHorizontalPadding: Double = 24.0
    public static let defaultVerticalPadding: Double = 24.0

    public static func inspect(_ rawSource: String) -> MermaidDiagramMetadata {
        let normalized = rawSource
            .replacingOccurrences(of: "\r\n", with: "\n")
            .replacingOccurrences(of: "\r", with: "\n")
        let rawLines = normalized.components(separatedBy: "\n")

        var index = 0
        if rawLines.first?.trimmingCharacters(in: .whitespaces) == "---" {
            index = 1
            while index < rawLines.count && rawLines[index].trimmingCharacters(in: .whitespaces) != "---" {
                index += 1
            }
            if index < rawLines.count { index += 1 }
        }

        var headerLine = ""
        var subgraphCount = 0
        var inInitDirective = false

        if index < rawLines.count {
            for i in index..<rawLines.count {
                let trimmed = rawLines[i].trimmingCharacters(in: .whitespaces)
                if trimmed.isEmpty { continue }
                if inInitDirective {
                    if trimmed.contains("}%%") { inInitDirective = false }
                    continue
                }
                if trimmed.hasPrefix("%%{") {
                    if !trimmed.contains("}%%") { inInitDirective = true }
                    continue
                }
                if trimmed.hasPrefix("%%") { continue }

                if headerLine.isEmpty {
                    headerLine = trimmed
                }
                let lower = trimmed.lowercased()
                if lower == "subgraph" || lower.hasPrefix("subgraph ") || lower.hasPrefix("subgraph\t") {
                    subgraphCount += 1
                }
            }
        }

        let lowerHeader = headerLine.lowercased()
        let kind: MermaidDiagramKind
        if lowerHeader.hasPrefix("flowchart") || lowerHeader.hasPrefix("graph") {
            kind = .flowchart
        } else if lowerHeader.hasPrefix("sequencediagram") {
            kind = .sequence
        } else if lowerHeader.hasPrefix("statediagram") {
            kind = .state
        } else if lowerHeader.hasPrefix("classdiagram") {
            kind = .classDiagram
        } else if lowerHeader.hasPrefix("erdiagram") {
            kind = .er
        } else if lowerHeader.hasPrefix("gantt") {
            kind = .gantt
        } else if lowerHeader.hasPrefix("pie") {
            kind = .pie
        } else if lowerHeader.hasPrefix("xychart") {
            kind = .xyChart
        } else if lowerHeader.hasPrefix("mindmap") {
            kind = .mindmap
        } else if lowerHeader.hasPrefix("timeline") {
            kind = .timeline
        } else {
            kind = .diagram
        }

        let tokens = lowerHeader.split(whereSeparator: { $0.isWhitespace })
        let direction = tokens.count > 1 ? String(tokens[1]) : ""
        let isHorizontal = kind == .flowchart && (direction == "lr" || direction == "rl")

        return MermaidDiagramMetadata(
            kind: kind,
            subgraphCount: subgraphCount,
            isHorizontalFlow: isHorizontal
        )
    }

    public static func computeInlineMetrics(
        naturalWidth: Double,
        naturalHeight: Double,
        viewportWidth: Double,
        minReadableScale: Double = defaultMinReadableScale,
        maxInlineHeight: Double = defaultMaxInlineHeight,
        minInlineHeight: Double = defaultMinInlineHeight,
        horizontalPadding: Double = defaultHorizontalPadding,
        verticalPadding: Double = defaultVerticalPadding
    ) -> MermaidInlineLayoutMetrics {
        guard naturalWidth.isFinite, naturalHeight.isFinite, naturalWidth > 0, naturalHeight > 0 else {
            let safeViewport = (viewportWidth.isFinite && viewportWidth > 0) ? Int(viewportWidth) : 320
            return MermaidInlineLayoutMetrics(
                scale: 1.0,
                displayWidth: safeViewport,
                displayHeight: 200,
                containerHeight: 224,
                isHorizontallyScrollable: false
            )
        }

        let effectiveViewport = (viewportWidth.isFinite && viewportWidth > 120.0) ? viewportWidth : 340.0
        let availableWidth = max(120.0, effectiveViewport - horizontalPadding)
        let fitWidthScale = availableWidth / naturalWidth

        var scale = fitWidthScale >= minReadableScale
            ? min(1.0, fitWidthScale)
            : minReadableScale

        let maxSvgHeight = max(140.0, maxInlineHeight - verticalPadding)
        if naturalHeight * scale > maxSvgHeight {
            let heightFitScale = maxSvgHeight / naturalHeight
            let floorScale = fitWidthScale < minReadableScale ? 0.62 : 0.55
            scale = min(scale, max(floorScale, heightFitScale))
        }

        let displayW = max(1, Int(ceil(naturalWidth * scale)))
        let displayH = max(1, Int(ceil(naturalHeight * scale)))
        let containerH = min(
            Int(maxInlineHeight),
            max(Int(minInlineHeight), displayH + Int(verticalPadding))
        )
        let scrollable = Double(displayW) > (availableWidth + 4.0)

        return MermaidInlineLayoutMetrics(
            scale: scale,
            displayWidth: displayW,
            displayHeight: displayH,
            containerHeight: containerH,
            isHorizontallyScrollable: scrollable
        )
    }

    public static func escapeForJsStringLiteral(_ raw: String) -> String {
        var out = "\""
        out.reserveCapacity(raw.utf8.count + 16)
        for scalar in raw.unicodeScalars {
            switch scalar {
            case "\\": out += "\\\\"
            case "\"": out += "\\\""
            case "\n": out += "\\n"
            case "\r": out += "\\r"
            case "\t": out += "\\t"
            case "<": out += "\\u003C"
            case ">": out += "\\u003E"
            case "&": out += "\\u0026"
            case "\u{2028}": out += "\\u2028"
            case "\u{2029}": out += "\\u2029"
            default: out.unicodeScalars.append(scalar)
            }
        }
        out += "\""
        return out
    }

    public static func buildHtmlDocument(
        source: String,
        isDarkMode: Bool,
        mode: MermaidRenderMode,
        cachedSvg: String? = nil,
        cachedNaturalWidth: Double = 0,
        cachedNaturalHeight: Double = 0
    ) -> String {
        // In the conversation the diagram sits on the card fill, on its own screen on the canvas.
        let bg = mode == .fullscreenInteractive
            ? (isDarkMode ? "#08090A" : "#F4F5F7")
            : (isDarkMode ? "#131416" : "#FFFFFF")
        let text = isDarkMode ? "#F3F5F9" : "#111827"
        let muted = isDarkMode ? "#9CA5B8" : "#475569"
        let nodeBg = isDarkMode ? "#181B24" : "#FFFFFF"
        let nodeBorder = isDarkMode ? "#6D8FD6" : "#94A8D8"
        let lineColor = isDarkMode ? "#7A9CE8" : "#4F77D6"
        let subBg = isDarkMode ? "rgba(255,255,255,0.035)" : "#F4F6FA"
        let subBorder = isDarkMode ? "rgba(142,180,255,0.28)" : "#CBD5E1"
        let edgePillBg = isDarkMode ? "#171A23" : "#FFFFFF"
        let edgePillBorder = isDarkMode ? "rgba(142,180,255,0.30)" : "#D5DDF0"
        let edgePillText = isDarkMode ? "#DCE6FF" : "#334155"
        let secondaryBg = isDarkMode ? "#1E2230" : "#F4F6FA"
        let tertiaryBg = isDarkMode ? "#161922" : "#F8FAFC"
        let actorLine = isDarkMode ? "rgba(255,255,255,0.18)" : "rgba(15,23,42,0.18)"
        let noteBg = isDarkMode ? "#222634" : "#F8FAFC"
        let colorScheme = isDarkMode ? "dark" : "light"
        let isFullscreen = mode == .fullscreenInteractive
        // Always lock browser viewport scaling; fullscreen uses our unified crisp-vector pinch + toolbar engine
        // so two-finger pinch, double-tap, and toolbar buttons stay 100% in sync without fighting each other.
        let viewportMeta = "width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no, shrink-to-fit=no"

        let sourceLiteral = escapeForJsStringLiteral(source.trimmingCharacters(in: .whitespacesAndNewlines))
        let hasCachedSvg = !(cachedSvg?.isEmpty ?? true)
        let initialSvgHtml = cachedSvg ?? ""

        return """
        <!doctype html>
        <html>
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="\(viewportMeta)">
          <style>
            :root { color-scheme: \(colorScheme); }
            * { box-sizing: border-box; -webkit-tap-highlight-color: transparent; }
            html, body {
              margin: 0;
              padding: 0;
              width: 100%;
              background: \(bg);
              color: \(text);
              font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", sans-serif;
              -webkit-text-size-adjust: 100%;
            }
            /* Not on the body too: it would scroll by itself, and the page, which the script follows, never would. */
            html {
              overflow-x: auto;
              overflow-y: \(isFullscreen ? "auto" : "hidden");
              -webkit-overflow-scrolling: touch;
            }
            /* A diagram cut to the card's height ends there. `hidden` alone leaves the rest within reach of a finger on iOS,
               and a drag then moves the page in the card instead of the conversation. */
            body {
              \(isFullscreen ? "" : "height: 100vh; overflow-y: clip;")
            }
            #stage {
              \(isFullscreen
                ? "min-width: 100%; width: max-content; min-height: 100vh; display: flex; justify-content: center; align-items: center; padding: 24px 24px 88px 24px;"
                : "width: 100%; padding: 12px; display: flex; justify-content: flex-start; align-items: center;")
            }
            #stage.centered { justify-content: center; }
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
            #diagram svg .cluster rect {
              rx: 10px;
              ry: 10px;
              fill: \(subBg) !important;
              stroke: \(subBorder) !important;
              stroke-width: 1.2px !important;
            }
            #diagram svg .cluster-label span,
            #diagram svg .cluster-label text,
            #diagram svg .cluster-label p {
              color: \(muted) !important;
              fill: \(muted) !important;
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
              background-color: \(edgePillBg) !important;
              color: \(edgePillText) !important;
              border: 1px solid \(edgePillBorder);
              border-radius: 999px;
              padding: 2px 8px !important;
              font-size: 11.5px !important;
              line-height: 1.3 !important;
              box-shadow: 0 1px 2px rgba(0, 0, 0, \(isDarkMode ? "0.24" : "0.05"));
            }
            #diagram svg .edgeLabel p,
            #diagram svg .edgeLabel span,
            #diagram svg .edgeLabel rect {
              background-color: transparent !important;
              color: \(edgePillText) !important;
              fill: \(edgePillBg) !important;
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
              background-color: \(edgePillBg) !important;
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
          <div id="stage"><div id="diagram">\(initialSvgHtml)</div></div>
          <script>
            (function() {
              var IS_FULLSCREEN = \(isFullscreen ? "true" : "false");
              var IS_DARK = \(isDarkMode ? "true" : "false");
              var HAS_CACHED_SVG = \(hasCachedSvg ? "true" : "false");
              var naturalW = \(cachedNaturalWidth);
              var naturalH = \(cachedNaturalHeight);
              var SOURCE = \(sourceLiteral);
              var lastScrollState = '';
              var currentZoom = 1.0;
              var committedZoom = 1.0;

              function emit(payload) {
                try {
                  if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.mermaidBridge) {
                    window.webkit.messageHandlers.mermaidBridge.postMessage(payload);
                  }
                } catch (e) {}
              }

              function measureNaturalSize(svg) {
                var w = 0, h = 0;
                var vb = svg.getAttribute('viewBox');
                if (vb) {
                  var parts = vb.trim().split(/[\\s,]+/).map(Number);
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
                var minReadable = \(defaultMinReadableScale);
                var maxContainerH = \(defaultMaxInlineHeight);
                var minContainerH = \(defaultMinInlineHeight);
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
                      background: '\(bg)',
                      fontFamily: '-apple-system, BlinkMacSystemFont, "SF Pro Text", "PingFang SC", sans-serif',
                      fontSize: '13px',
                      primaryColor: '\(nodeBg)',
                      primaryTextColor: '\(text)',
                      primaryBorderColor: '\(nodeBorder)',
                      lineColor: '\(lineColor)',
                      secondaryColor: '\(secondaryBg)',
                      tertiaryColor: '\(tertiaryBg)',
                      clusterBkg: '\(subBg)',
                      clusterBorder: '\(subBorder)',
                      edgeLabelBackground: '\(edgePillBg)',
                      nodeTextColor: '\(text)',
                      titleColor: '\(muted)',
                      actorBkg: '\(nodeBg)',
                      actorBorder: '\(nodeBorder)',
                      actorTextColor: '\(text)',
                      actorLineColor: '\(actorLine)',
                      signalColor: '\(lineColor)',
                      signalTextColor: '\(edgePillText)',
                      labelBoxBkgColor: '\(edgePillBg)',
                      labelBoxBorderColor: '\(edgePillBorder)',
                      labelTextColor: '\(edgePillText)',
                      noteBkgColor: '\(noteBg)',
                      noteTextColor: '\(text)',
                      noteBorderColor: '\(subBorder)'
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
        </html>
        """
    }
}
