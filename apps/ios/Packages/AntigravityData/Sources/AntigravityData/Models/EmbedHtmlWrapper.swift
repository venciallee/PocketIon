import Foundation

/// Wraps agent-generated HTML/SVG payloads for mobile `WKWebView` rendering in two distinct modes
/// (1:1 parity with KMP `EmbedHtmlWrapper` in `shared/core-markdown`):
///
/// - **Inline card (`scaleToFitWidth = true`)**: Non-scrollable chat preview card with width fitting,
///   rAF-coalesced `ResizeObserver` height reporting, and page background colour detection.
/// - **Full-screen viewer (`scaleToFitWidth = false`)**: Native root-document scrolling (never sets
///   `html, body { overflow-x: auto }`), zero-specificity `:where(...)` fallback styles, mobile viewport
///   adaptation for oversized fixed-width desktop pages, clipped scroll-trap unlocking, and zero
///   continuous `ResizeObserver` / scroll-time JS work.
public enum EmbedHtmlWrapper {
    public static let bridgeMarker = "data-agy-theme-bridge"

    private static let headOpenRegex = try! NSRegularExpression(pattern: #"<head(?:\s[^>]*)?>"#, options: [.caseInsensitive])
    private static let htmlOpenRegex = try! NSRegularExpression(pattern: #"<html(?:\s[^>]*)?>"#, options: [.caseInsensitive])
    private static let doctypeRegex = try! NSRegularExpression(pattern: #"<!doctype\s+[^>]+>"#, options: [.caseInsensitive])
    private static let viewportMetaRegex = try! NSRegularExpression(
        pattern: #"<meta\b[^>]*\bname\s*=\s*(?:"viewport"|'viewport'|viewport)(?=[\s/>])"#,
        options: [.caseInsensitive]
    )

    /// Bounded O(1) fingerprint for large HTML payloads so caches and SwiftUI `updateUIView` never
    /// compare multi-megabyte base64-heavy documents byte-by-byte on the main thread.
    public static func contentFingerprint(_ text: String?) -> String {
        guard let text else { return "null" }
        let utf8 = text.utf8
        let count = utf8.count
        if count <= 2048 {
            return "\(count):\(fnv1a64(utf8))"
        }
        var h: UInt64 = 0xcbf29ce484222325
        let sliceLen = 256
        let slices = 9
        let maxStart = count - sliceLen
        for i in 0..<slices {
            let offset = (maxStart * i) / (slices - 1)
            let start = utf8.index(utf8.startIndex, offsetBy: offset)
            let end = utf8.index(start, offsetBy: sliceLen)
            for byte in utf8[start..<end] {
                h = (h ^ UInt64(byte)) &* 0x100000001b3
            }
        }
        return "\(count):\(Int64(bitPattern: h))"
    }

    private static func fnv1a64(_ utf8: String.UTF8View) -> Int64 {
        var h: UInt64 = 0xcbf29ce484222325
        for byte in utf8 {
            h = (h ^ UInt64(byte)) &* 0x100000001b3
        }
        return Int64(bitPattern: h)
    }

    public static func wrapHTML(_ rawHTML: String, isDarkMode: Bool = true, scaleToFitWidth: Bool = false) -> String {
        if rawHTML.contains(bridgeMarker) {
            return rawHTML
        }
        let fullRange = NSRange(rawHTML.startIndex..<rawHTML.endIndex, in: rawHTML)
        let hasViewport = viewportMetaRegex.firstMatch(in: rawHTML, options: [], range: fullRange) != nil
        let injection = themeBridgeInjection(
            isDarkMode: isDarkMode,
            scaleToFitWidth: scaleToFitWidth,
            includeViewportMeta: !hasViewport
        )
        return insertIntoDocument(rawHTML, injection: injection)
    }

    public static func wrapSVG(_ rawSVG: String, isDarkMode: Bool = true, scaleToFitWidth: Bool = false) -> String {
        let injection = themeBridgeInjection(
            isDarkMode: isDarkMode,
            scaleToFitWidth: scaleToFitWidth,
            includeViewportMeta: true
        )
        let bodyStyle = scaleToFitWidth
            ? "display:flex;justify-content:center;align-items:center;padding:12px;box-sizing:border-box;"
            : "display:flex;justify-content:center;align-items:flex-start;min-height:100vh;padding:16px;box-sizing:border-box;"
        return """
        <!doctype html>
        <html>
        <head><meta charset="utf-8">\(injection)</head>
        <body style="\(bodyStyle)">
          \(rawSVG)
        </body>
        </html>
        """
    }

    /// Inline card measurement + proportional width-scaling bridge with rAF coalescing.
    public static func inlineLayoutBridgeScript(scaleToFitWidth: Bool = true) -> String {
        let fitFlag = scaleToFitWidth ? "true" : "false"
        return """
        (function() {
          if (window.__agyLayoutBridgeInstalled) return;
          window.__agyLayoutBridgeInstalled = true;
          var fitToWidth = \(fitFlag);
          var lastPosted = -1;
          var lastAppliedScale = 1;
          var measuring = false;
          var rafId = 0;
          var pendingForce = false;
          function measureContentSize(root, body, vw) {
            var cw = Math.max(root.scrollWidth || 0, body.scrollWidth || 0);
            if (fitToWidth && vw > 0) {
              var minLeft = 0;
              var maxRight = cw;
              var queue = [body];
              var visited = 0;
              while (queue.length > 0 && visited < 400) {
                var el = queue.shift();
                visited++;
                var cs = window.getComputedStyle(el);
                if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
                var ox = cs.overflowX;
                if (el !== body && (ox === 'auto' || ox === 'scroll' || cs.position === 'fixed')) continue;
                if (el !== body) {
                  var r = el.getBoundingClientRect();
                  if (r.width > 2 && r.height > 2 && r.left >= -vw && r.right <= vw * 4) {
                    if (r.left < minLeft) minLeft = r.left;
                    if (r.right > maxRight) maxRight = r.right;
                  }
                }
                var kids = el.children;
                if (kids) {
                  for (var i = 0; i < kids.length; i++) queue.push(kids[i]);
                }
              }
              cw = Math.max(cw, Math.ceil(maxRight - Math.min(0, minLeft)));
            }
            var bodyRect = body.getBoundingClientRect();
            var bodyStyle = window.getComputedStyle(body);
            var mt = parseFloat(bodyStyle.marginTop) || 0;
            var mb = parseFloat(bodyStyle.marginBottom) || 0;
            var pb = parseFloat(bodyStyle.paddingBottom) || 0;
            var sy = window.scrollY || 0;
            var ch = Math.max(bodyRect.height + mt + mb, body.offsetHeight + mt + mb);
            var bKids = body.children;
            for (var j = 0; j < bKids.length; j++) {
              var kr = bKids[j].getBoundingClientRect();
              if (kr.height > 0) {
                var kcs = window.getComputedStyle(bKids[j]);
                var kb = kr.bottom + sy + (parseFloat(kcs.marginBottom) || 0) + pb;
                if (kb > ch) ch = kb;
              }
            }
            if (ch <= 0) {
              ch = Math.max(root.scrollHeight || 0, body.scrollHeight || 0);
            }
            return { cw: cw, ch: ch };
          }
          function postHeight(force) {
            if (measuring) return;
            measuring = true;
            try {
              var root = document.documentElement;
              var body = document.body;
              if (!root || !body) return;
              if (fitToWidth && lastAppliedScale !== 1) {
                body.style.zoom = '';
                lastAppliedScale = 1;
              }
              var vw = root.clientWidth || window.innerWidth || 0;
              var size = measureContentSize(root, body, vw);
              var scale = 1;
              if (fitToWidth && vw > 0 && size.cw > vw + 2) {
                scale = Math.max(0.35, Math.min(1, vw / size.cw));
                if (scale < 0.99) {
                  body.style.zoom = String(scale);
                  lastAppliedScale = scale;
                }
              }
              var h = Math.ceil(size.ch * scale);
              if (h > 0 && (force || Math.abs(h - lastPosted) > 2) && window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.embedHeight) {
                lastPosted = h;
                window.webkit.messageHandlers.embedHeight.postMessage(h);
              }
            } catch (e) {} finally {
              measuring = false;
            }
          }
          function schedulePost(force) {
            if (force) pendingForce = true;
            if (rafId) return;
            var run = function() {
              rafId = 0;
              var f = pendingForce;
              pendingForce = false;
              postHeight(f);
            };
            if (typeof requestAnimationFrame === 'function') {
              rafId = requestAnimationFrame(run);
            } else {
              run();
            }
          }
          window.__agyPostHeight = function() { postHeight(true); };
          window.addEventListener('load', function() { schedulePost(false); });
          window.addEventListener('resize', function() { schedulePost(false); });
          window.addEventListener('orientationchange', function() { schedulePost(false); });
          if (typeof ResizeObserver !== 'undefined') {
            var ro = new ResizeObserver(function() { schedulePost(false); });
            if (document.body) {
              ro.observe(document.body);
              schedulePost(false);
            } else {
              document.addEventListener('DOMContentLoaded', function() {
                if (document.body) ro.observe(document.body);
                schedulePost(false);
              });
            }
          } else if (document.readyState !== 'loading') {
            schedulePost(false);
          }
          setTimeout(function() { schedulePost(false); }, 120);
          setTimeout(function() { schedulePost(false); }, 450);
        })();
        """
    }

    /// Lightweight one-shot mobile viewport & scroll-trap adapter for full-screen web views.
    /// Runs only on load and viewport size changes — zero `ResizeObserver` and zero work on scroll.
    public static func fullScreenMobileAdaptScript() -> String {
        """
        (function() {
          if (window.__agyFullScreenAdaptInstalled) return;
          window.__agyFullScreenAdaptInstalled = true;
          var lastScale = 1;
          var lastVw = 0;
          var lastVh = 0;
          var rafId = 0;
          function ensureViewportMeta() {
            var meta = document.querySelector('meta[name="viewport" i]');
            if (!meta) return;
            var content = meta.getAttribute('content') || '';
            var updated = content
              .replace(/user-scalable\\s*=\\s*(?:no|0)\\s*,?/gi, '')
              .replace(/maximum-scale\\s*=\\s*1(?:\\.0+)?(?=\\s*,|\\s*$)/gi, 'maximum-scale=5.0');
            if (!/viewport-fit\\s*=/i.test(updated)) {
              updated = updated.replace(/,\\s*$/, '');
              updated = updated ? (updated + ', viewport-fit=cover') : 'width=device-width, initial-scale=1.0, viewport-fit=cover';
            }
            if (updated !== content) meta.setAttribute('content', updated);
          }
          function preserveRootBackground(root, body) {
            var isBare = function(s) {
              return s.backgroundImage === 'none' && /^(transparent|rgba\\(.*, 0\\))$/.test(s.backgroundColor);
            };
            var rootCS = window.getComputedStyle(root);
            if (!rootCS || isBare(rootCS)) return;
            var probe = document.createElement('div');
            probe.style.background = 'var(--background)';
            body.appendChild(probe);
            if (window.getComputedStyle(body).backgroundColor === window.getComputedStyle(probe).backgroundColor) {
              body.style.background = 'transparent';
            }
            probe.remove();
          }
          function measureHorizontalExtent(root, body, vw) {
            var cw = Math.max(root.scrollWidth || 0, body.scrollWidth || 0);
            if (vw <= 0) return cw;
            var minLeft = 0;
            var maxRight = cw;
            var queue = [body];
            var visited = 0;
            while (queue.length > 0 && visited < 400) {
              var el = queue.shift();
              visited++;
              var cs = window.getComputedStyle(el);
              if (!cs || cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') continue;
              var ox = cs.overflowX;
              if (el !== body && (ox === 'auto' || ox === 'scroll' || cs.position === 'fixed')) continue;
              if (el !== body) {
                var r = el.getBoundingClientRect();
                if (r.width > 2 && r.height > 2 && r.left >= -vw && r.right <= vw * 4) {
                  if (r.left < minLeft) minLeft = r.left;
                  if (r.right > maxRight) maxRight = r.right;
                }
              }
              var kids = el.children;
              if (kids) {
                for (var i = 0; i < kids.length; i++) queue.push(kids[i]);
              }
            }
            return Math.max(cw, Math.ceil(maxRight - Math.min(0, minLeft)));
          }
          function adaptForMobile() {
            try {
              var root = document.documentElement;
              var body = document.body;
              if (!root || !body) return;
              ensureViewportMeta();
              preserveRootBackground(root, body);
              if (lastScale !== 1) {
                body.style.zoom = '';
                lastScale = 1;
              }
              var vw = root.clientWidth || window.innerWidth || 0;
              var vh = window.innerHeight || root.clientHeight || 0;
              lastVw = vw;
              lastVh = vh;
              if (vw <= 0 || vh <= 0) return;

              var cw = measureHorizontalExtent(root, body, vw);
              var scale = 1;
              if (cw > vw + 4) {
                scale = Math.max(0.35, Math.min(1, vw / cw));
                if (scale < 0.99) {
                  body.style.zoom = String(scale);
                  lastScale = scale;
                }
              }

              var sy = window.scrollY || 0;
              var minTop = 0;
              var maxBottom = Math.max((body.scrollHeight || 0) * scale, (root.scrollHeight || 0) * scale);
              var kids = body.children;
              for (var j = 0; j < kids.length; j++) {
                var kcs = window.getComputedStyle(kids[j]);
                if (!kcs || kcs.display === 'none' || kcs.position === 'fixed') continue;
                var kr = kids[j].getBoundingClientRect();
                if (kr.height <= 0) continue;
                var kt = kr.top + sy;
                var kb = kr.bottom + sy;
                if (kt < minTop) minTop = kt;
                if (kb > maxBottom) maxBottom = kb;
              }

              if (maxBottom > vh + 4 || minTop < -4) {
                var rootCS = window.getComputedStyle(root);
                var bodyCS = window.getComputedStyle(body);
                if (rootCS && (rootCS.overflowY === 'hidden' || rootCS.overflowY === 'clip' ||
                    (rootCS.overflowY === 'auto' && root.clientHeight <= vh + 2 && root.scrollHeight > root.clientHeight + 4))) {
                  root.style.setProperty('overflow-y', 'visible', 'important');
                  root.style.setProperty('height', 'auto', 'important');
                }
                if (bodyCS && (bodyCS.overflowY === 'hidden' || bodyCS.overflowY === 'clip' ||
                    (bodyCS.overflowY === 'auto' && body.clientHeight <= vh + 2 && body.scrollHeight > body.clientHeight + 4))) {
                  body.style.setProperty('overflow-y', 'visible', 'important');
                  body.style.setProperty('height', 'auto', 'important');
                }
                if (minTop < -4 && bodyCS && (bodyCS.display.indexOf('flex') >= 0 || bodyCS.display.indexOf('grid') >= 0)) {
                  if (bodyCS.flexDirection === 'column' && bodyCS.justifyContent === 'center') {
                    body.style.setProperty('justify-content', 'flex-start', 'important');
                  } else if (bodyCS.alignItems === 'center') {
                    body.style.setProperty('align-items', 'flex-start', 'important');
                  }
                }
              }
            } catch (e) {}
          }
          function scheduleAdapt() {
            if (rafId) return;
            var run = function() {
              rafId = 0;
              adaptForMobile();
            };
            if (typeof requestAnimationFrame === 'function') {
              rafId = requestAnimationFrame(run);
            } else {
              run();
            }
          }
          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', scheduleAdapt, { once: true });
          } else {
            scheduleAdapt();
          }
          window.addEventListener('load', scheduleAdapt, { once: true });
          window.addEventListener('orientationchange', scheduleAdapt);
          window.addEventListener('resize', function() {
            var vw = (document.documentElement && document.documentElement.clientWidth) || window.innerWidth || 0;
            var vh = window.innerHeight || 0;
            if (Math.abs(vw - lastVw) > 1 || Math.abs(vh - lastVh) > 1) {
              scheduleAdapt();
            }
          });
        })();
        """
    }

    public static let pageColorScript = """
    window.__agyPostPageColor = function() {
      try {
        var root = getComputedStyle(document.documentElement);
        var isBare = function(s) { return s.backgroundImage === 'none' && /^(transparent|rgba\\(.*, 0\\))$/.test(s.backgroundColor); };
        if (!isBare(root)) {
          var probe = document.createElement('div');
          probe.style.background = 'var(--background)';
          document.body.appendChild(probe);
          if (getComputedStyle(document.body).backgroundColor === getComputedStyle(probe).backgroundColor) {
            document.body.style.background = 'transparent';
          }
          probe.remove();
        }
        var shown = isBare(root) ? getComputedStyle(document.body) : root;
        if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.embedHeight) {
          window.webkit.messageHandlers.embedHeight.postMessage(shown.backgroundColor);
        }
      } catch (e) {}
    };
    document.addEventListener('DOMContentLoaded', window.__agyPostPageColor);
    """

    static func insertIntoDocument(_ rawHTML: String, injection: String) -> String {
        let fullRange = NSRange(rawHTML.startIndex..<rawHTML.endIndex, in: rawHTML)
        if let headMatch = headOpenRegex.firstMatch(in: rawHTML, options: [], range: fullRange),
           let range = Range(headMatch.range, in: rawHTML) {
            var out = rawHTML
            out.insert(contentsOf: "\n" + injection + "\n", at: range.upperBound)
            return out
        }
        if let htmlMatch = htmlOpenRegex.firstMatch(in: rawHTML, options: [], range: fullRange),
           let range = Range(htmlMatch.range, in: rawHTML) {
            var out = rawHTML
            out.insert(contentsOf: "\n<head>\n" + injection + "\n</head>\n", at: range.upperBound)
            return out
        }
        if let doctypeMatch = doctypeRegex.firstMatch(in: rawHTML, options: [], range: fullRange),
           let range = Range(doctypeMatch.range, in: rawHTML) {
            let prefix = rawHTML[..<range.upperBound]
            let rest = rawHTML[range.upperBound...]
            return "\(prefix)\n<html><head><meta charset=\"utf-8\">\n\(injection)\n</head><body>\(rest)</body></html>"
        }
        return """
        <!doctype html>
        <html>
        <head><meta charset="utf-8">\(injection)</head>
        <body>\(rawHTML)</body>
        </html>
        """
    }

    private static func themeBridgeInjection(
        isDarkMode: Bool,
        scaleToFitWidth: Bool,
        includeViewportMeta: Bool
    ) -> String {
        let background = isDarkMode ? "#0E0F11" : "#F9FAFB"
        let card = isDarkMode ? "#131416" : "#FFFFFF"
        let popover = isDarkMode ? "#1D1E20" : "#FFFFFF"
        let foreground = isDarkMode ? "#F4F5F6" : "#0C0D10"
        let primary = isDarkMode ? "#8EB4FF" : "#2563EB"
        let primaryForeground = isDarkMode ? "#08090A" : "#FFFFFF"
        let secondary = isDarkMode ? "#1D1E20" : "#EEF0F3"
        let secondaryForeground = isDarkMode ? "#D4D6DA" : "#2A2C31"
        let muted = isDarkMode ? "#1D1E20" : "#EEF0F3"
        let mutedForeground = isDarkMode ? "#8B8D93" : "#55585F"
        let destructive = isDarkMode ? "#F07167" : "#DC2626"
        let border = isDarkMode ? "rgba(255,255,255,0.09)" : "rgba(12,13,16,0.10)"
        let input = isDarkMode ? "rgba(255,255,255,0.12)" : "rgba(12,13,16,0.12)"
        let colorSchemeCSS = isDarkMode ? "dark" : "light"
        let mermaidTheme = isDarkMode ? "dark" : "default"

        let viewportTag: String
        if !includeViewportMeta {
            viewportTag = ""
        } else if scaleToFitWidth {
            viewportTag = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=3.0\">\n"
        } else {
            viewportTag = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, minimum-scale=0.25, maximum-scale=5.0, viewport-fit=cover\">\n"
        }

        let layoutCSS: String
        if scaleToFitWidth {
            layoutCSS = """
              :where(html) {
                -webkit-text-size-adjust: 100%;
                text-size-adjust: 100%;
                overflow-x: hidden;
              }
              :where(body) {
                margin: 0;
                padding: 0;
                background: var(--background);
                color: var(--foreground);
                font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", sans-serif;
                max-width: 100%;
                overflow-x: hidden;
              }
            """
        } else {
            // Never set overflow-x: auto on html/body in full-screen mode: CSS Overflow 3 promotes
            // overflow-y to auto on both elements, creating nested scroll traps on iOS WKWebView
            // and defeating native root-scroll compositing on long documents.
            layoutCSS = """
              :where(html) {
                -webkit-text-size-adjust: 100%;
                text-size-adjust: 100%;
              }
              :where(body) {
                margin: 0;
                background: var(--background);
                color: var(--foreground);
                font-family: -apple-system, BlinkMacSystemFont, "SF Pro Text", sans-serif;
              }
            """
        }

        let pageColorJS = scaleToFitWidth ? pageColorScript : ""
        let bridgeScript = scaleToFitWidth
            ? inlineLayoutBridgeScript(scaleToFitWidth: true)
            : fullScreenMobileAdaptScript()

        return """
        \(viewportTag)<style \(bridgeMarker)="\(colorSchemeCSS)">
          :root {
            --background: \(background);
            --card: \(card);
            --card-foreground: \(foreground);
            --popover: \(popover);
            --popover-foreground: \(foreground);
            --foreground: \(foreground);
            --primary: \(primary);
            --primary-foreground: \(primaryForeground);
            --secondary: \(secondary);
            --secondary-foreground: \(secondaryForeground);
            --muted: \(muted);
            --muted-foreground: \(mutedForeground);
            --accent: \(secondary);
            --accent-foreground: \(foreground);
            --destructive: \(destructive);
            --border: \(border);
            --input: \(input);
            --ring: \(primary);
            color-scheme: \(colorSchemeCSS);
          }
          \(layoutCSS)
          :where(img, svg, canvas) { max-width: 100%; }
          :where(img) { height: auto; }
        </style>
        <script>
          window.__antigravityColorScheme = '\(colorSchemeCSS)';
          window.__antigravityMermaidTheme = '\(mermaidTheme)';
          \(pageColorJS)
          \(bridgeScript)
        </script>
        """
    }
}
