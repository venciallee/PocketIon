package dev.antigravity.shared.markdown

/**
 * Wraps agent-generated HTML/SVG payloads for mobile `WebView` / `WKWebView` rendering in two distinct modes:
 *
 * - **Inline card (`scaleToFitWidth = true`)**: Non-scrollable chat preview card with width fitting,
 *   rAF-coalesced `ResizeObserver` height reporting, and page background colour detection.
 * - **Full-screen viewer (`scaleToFitWidth = false`)**: Native root-document scrolling (never sets
 *   `html, body { overflow-x: auto }`), zero-specificity `:where(...)` fallback styles, mobile viewport
 *   adaptation for oversized fixed-width desktop pages, clipped scroll-trap unlocking, and zero
 *   continuous `ResizeObserver` / scroll-time JS work.
 */
public object EmbedHtmlWrapper {
    public const val BRIDGE_MARKER: String = "data-agy-theme-bridge"

    public enum class Platform {
        IOS,
        ANDROID,
    }

    private val HEAD_OPEN_REGEX = Regex("<head(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val HTML_OPEN_REGEX = Regex("<html(?:\\s[^>]*)?>", RegexOption.IGNORE_CASE)
    private val DOCTYPE_REGEX = Regex("<!doctype\\s+[^>]+>", RegexOption.IGNORE_CASE)
    private val VIEWPORT_META_REGEX = Regex(
        "<meta\\b[^>]*\\bname\\s*=\\s*(?:\"viewport\"|'viewport'|viewport)(?=[\\s/>])",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Bounded O(1) fingerprint for large HTML payloads so caches and UI view updates never scan
     * multi-megabyte base64-heavy documents byte-by-byte on the main thread.
     */
    public fun contentFingerprint(text: String?): String {
        if (text == null) return "null"
        val len = text.length
        if (len <= 2048) {
            return "$len:${fnv1a64(text, 0, len)}"
        }
        var h = -3750763034362895579L // 0xcbf29ce484222325
        val sliceLen = 256
        val slices = 9
        val maxStart = len - sliceLen
        for (i in 0 until slices) {
            val start = ((maxStart.toLong() * i) / (slices - 1)).toInt()
            h = fnv1a64Step(h, text, start, start + sliceLen)
        }
        return "$len:$h"
    }

    private fun fnv1a64(text: String, start: Int, end: Int): Long =
        fnv1a64Step(-3750763034362895579L, text, start, end)

    private fun fnv1a64Step(seed: Long, text: String, start: Int, end: Int): Long {
        var h = seed
        for (i in start until end) {
            h = (h xor text[i].code.toLong()) * 1099511628211L
        }
        return h
    }

    public fun wrapHtml(
        rawHtml: String,
        isDarkMode: Boolean,
        scaleToFitWidth: Boolean = false,
        platform: Platform = Platform.ANDROID,
    ): String {
        if (rawHtml.contains(BRIDGE_MARKER)) return rawHtml
        val hasViewport = VIEWPORT_META_REGEX.containsMatchIn(rawHtml)
        val injection = themeBridgeInjection(
            isDarkMode = isDarkMode,
            scaleToFitWidth = scaleToFitWidth,
            platform = platform,
            includeViewportMeta = !hasViewport,
        )
        return insertIntoDocument(rawHtml, injection)
    }

    public fun wrapSvg(
        rawSvg: String,
        isDarkMode: Boolean,
        scaleToFitWidth: Boolean = false,
        platform: Platform = Platform.ANDROID,
    ): String {
        val injection = themeBridgeInjection(
            isDarkMode = isDarkMode,
            scaleToFitWidth = scaleToFitWidth,
            platform = platform,
            includeViewportMeta = true,
        )
        val bodyStyle = if (scaleToFitWidth) {
            "display:flex;justify-content:center;align-items:center;padding:12px;box-sizing:border-box;"
        } else {
            "display:flex;justify-content:center;align-items:flex-start;min-height:100vh;padding:16px;box-sizing:border-box;"
        }
        return """
            <!doctype html>
            <html>
            <head><meta charset="utf-8">$injection</head>
            <body style="$bodyStyle">
              $rawSvg
            </body>
            </html>
        """.trimIndent()
    }

    /**
     * Inline card measurement + proportional width-scaling bridge with rAF coalescing.
     */
    public fun inlineLayoutBridgeScript(
        scaleToFitWidth: Boolean = true,
        platform: Platform = Platform.ANDROID,
    ): String {
        val fitFlag = if (scaleToFitWidth) "true" else "false"
        val postHeightJs = when (platform) {
            Platform.IOS -> """
                if (window.webkit && window.webkit.messageHandlers && window.webkit.messageHandlers.embedHeight) {
                  lastPosted = h;
                  window.webkit.messageHandlers.embedHeight.postMessage(h);
                }
            """.trimIndent()
            Platform.ANDROID -> """
                if (window.__agyEmbedBridge && typeof window.__agyEmbedBridge.postHeight === 'function') {
                  lastPosted = h;
                  window.__agyEmbedBridge.postHeight(h);
                  if (typeof window.__agyEmbedBridge.postPageColor === 'function') {
                    var none = /^(transparent|rgba\(.*, 0\))$/;
                    var paint = window.getComputedStyle(body).backgroundColor;
                    if (!paint || none.test(paint)) paint = window.getComputedStyle(root).backgroundColor;
                    if (paint && !none.test(paint)) window.__agyEmbedBridge.postPageColor(paint);
                  }
                }
            """.trimIndent()
        }

        return """
            (function() {
              if (window.__agyLayoutBridgeInstalled) return;
              window.__agyLayoutBridgeInstalled = true;
              var fitToWidth = $fitFlag;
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
                  if (h > 0 && (force || Math.abs(h - lastPosted) > 2)) {
                    $postHeightJs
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
        """.trimIndent()
    }

    /**
     * Lightweight one-shot mobile viewport & scroll-trap adapter for full-screen web views.
     *
     * Runs only on load and viewport dimension changes (never attaches a `ResizeObserver` and
     * performs zero work while scrolling):
     * 1. Ensures existing `<meta name="viewport">` allows zoom and `viewport-fit=cover`.
     * 2. Preserves an author's `html` background colour if they styled `html` rather than `body`.
     * 3. Proportionally fits oversized fixed-width desktop pages/mockups to the mobile width.
     * 4. Unlocks `overflow: hidden` / `height: 100%` scroll traps on `html`/`body` when content
     *    genuinely overflows the mobile viewport height, and rescues flex-centered tall content
     *    whose top edge was pushed into negative unreachable scroll coordinates.
     */
    public fun fullScreenMobileAdaptScript(): String = """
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
              .replace(/user-scalable\s*=\s*(?:no|0)\s*,?/gi, '')
              .replace(/maximum-scale\s*=\s*1(?:\.0+)?(?=\s*,|\s*$)/gi, 'maximum-scale=5.0');
            if (!/viewport-fit\s*=/i.test(updated)) {
              updated = updated.replace(/,\s*$/, '');
              updated = updated ? (updated + ', viewport-fit=cover') : 'width=device-width, initial-scale=1.0, viewport-fit=cover';
            }
            if (updated !== content) meta.setAttribute('content', updated);
          }
          function preserveRootBackground(root, body) {
            var isBare = function(s) {
              return s.backgroundImage === 'none' && /^(transparent|rgba\(.*, 0\))$/.test(s.backgroundColor);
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
    """.trimIndent()

    internal fun insertIntoDocument(rawHtml: String, injection: String): String {
        val headMatch = HEAD_OPEN_REGEX.find(rawHtml)
        if (headMatch != null) {
            val insertAt = headMatch.range.last + 1
            return rawHtml.substring(0, insertAt) + "\n" + injection + "\n" + rawHtml.substring(insertAt)
        }
        val htmlMatch = HTML_OPEN_REGEX.find(rawHtml)
        if (htmlMatch != null) {
            val insertAt = htmlMatch.range.last + 1
            return rawHtml.substring(0, insertAt) + "\n<head>\n" + injection + "\n</head>\n" + rawHtml.substring(insertAt)
        }
        val doctypeMatch = DOCTYPE_REGEX.find(rawHtml)
        if (doctypeMatch != null) {
            val insertAt = doctypeMatch.range.last + 1
            val rest = rawHtml.substring(insertAt)
            return rawHtml.substring(0, insertAt) + "\n<html><head><meta charset=\"utf-8\">\n$injection\n</head><body>$rest</body></html>"
        }
        return "<!doctype html><html><head><meta charset=\"utf-8\">$injection</head><body>$rawHtml</body></html>"
    }

    private fun themeBridgeInjection(
        isDarkMode: Boolean,
        scaleToFitWidth: Boolean,
        platform: Platform,
        includeViewportMeta: Boolean,
    ): String {
        val background = when (platform) {
            Platform.IOS -> if (isDarkMode) "#0E0F11" else "#F9FAFB"
            Platform.ANDROID -> if (isDarkMode) "#08090A" else "#F4F5F8"
        }
        val card = when (platform) {
            Platform.IOS -> if (isDarkMode) "#131416" else "#FFFFFF"
            Platform.ANDROID -> if (isDarkMode) "#1B1C1E" else "#FFFFFF"
        }
        val popover = when (platform) {
            Platform.IOS -> if (isDarkMode) "#1D1E20" else "#FFFFFF"
            Platform.ANDROID -> if (isDarkMode) "#222326" else "#FFFFFF"
        }
        val foreground = when (platform) {
            Platform.IOS -> if (isDarkMode) "#F4F5F6" else "#0C0D10"
            Platform.ANDROID -> if (isDarkMode) "#F0F1F4" else "#111318"
        }
        val primary = when (platform) {
            Platform.IOS -> if (isDarkMode) "#8EB4FF" else "#2563EB"
            Platform.ANDROID -> if (isDarkMode) "#6EA4FF" else "#2F66E8"
        }
        val primaryForeground = if (isDarkMode) "#08090A" else "#FFFFFF"
        val secondary = when (platform) {
            Platform.IOS -> if (isDarkMode) "#1D1E20" else "#EEF0F3"
            Platform.ANDROID -> if (isDarkMode) "#1D1E20" else "#E6E9F2"
        }
        val secondaryForeground = when (platform) {
            Platform.IOS -> if (isDarkMode) "#D4D6DA" else "#2A2C31"
            Platform.ANDROID -> if (isDarkMode) "#E0E2E8" else "#1E46A8"
        }
        val muted = when (platform) {
            Platform.IOS -> if (isDarkMode) "#1D1E20" else "#EEF0F3"
            Platform.ANDROID -> if (isDarkMode) "#1D1E20" else "#EEF0F6"
        }
        val mutedForeground = when (platform) {
            Platform.IOS -> if (isDarkMode) "#8B8D93" else "#55585F"
            Platform.ANDROID -> if (isDarkMode) "#969CA8" else "#5B6170"
        }
        val destructive = when (platform) {
            Platform.IOS -> if (isDarkMode) "#F07167" else "#DC2626"
            Platform.ANDROID -> if (isDarkMode) "#F87171" else "#CF372E"
        }
        val border = when (platform) {
            Platform.IOS -> if (isDarkMode) "rgba(255,255,255,0.09)" else "rgba(12,13,16,0.10)"
            Platform.ANDROID -> if (isDarkMode) "rgba(255,255,255,0.08)" else "rgba(0,0,0,0.08)"
        }
        val input = if (isDarkMode) "rgba(255,255,255,0.12)" else "rgba(12,13,16,0.12)"
        val colorSchemeCss = if (isDarkMode) "dark" else "light"
        val mermaidTheme = if (isDarkMode) "dark" else "default"
        val fontFamily = when (platform) {
            Platform.IOS -> "-apple-system, BlinkMacSystemFont, \"SF Pro Text\", sans-serif"
            Platform.ANDROID -> "-apple-system, BlinkMacSystemFont, Roboto, sans-serif"
        }

        val viewportTag = if (!includeViewportMeta) {
            ""
        } else if (scaleToFitWidth) {
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, maximum-scale=3.0\">\n"
        } else {
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0, minimum-scale=0.25, maximum-scale=5.0, viewport-fit=cover\">\n"
        }

        val layoutCss = if (scaleToFitWidth) {
            """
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
                font-family: $fontFamily;
                max-width: 100%;
                overflow-x: hidden;
              }
            """.trimIndent()
        } else {
            // Never set overflow-x: auto on html/body in full-screen mode: CSS Overflow 3 promotes
            // overflow-y to auto on both elements, creating nested scroll traps on iOS WKWebView
            // and defeating native root-scroll compositing on long documents.
            """
              :where(html) {
                -webkit-text-size-adjust: 100%;
                text-size-adjust: 100%;
              }
              :where(body) {
                margin: 0;
                background: var(--background);
                color: var(--foreground);
                font-family: $fontFamily;
              }
            """.trimIndent()
        }

        val pageColorJs = if (scaleToFitWidth && platform == Platform.IOS) {
            """
            window.__agyPostPageColor = function() {
              try {
                var root = getComputedStyle(document.documentElement);
                var isBare = function(s) { return s.backgroundImage === 'none' && /^(transparent|rgba\(.*, 0\))$/.test(s.backgroundColor); };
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
            """.trimIndent()
        } else {
            ""
        }

        val bridgeScript = if (scaleToFitWidth) {
            inlineLayoutBridgeScript(scaleToFitWidth = true, platform = platform)
        } else {
            fullScreenMobileAdaptScript()
        }

        return """
            $viewportTag<style $BRIDGE_MARKER="$colorSchemeCss">
              :root {
                --background: $background;
                --card: $card;
                --card-foreground: $foreground;
                --popover: $popover;
                --popover-foreground: $foreground;
                --foreground: $foreground;
                --primary: $primary;
                --primary-foreground: $primaryForeground;
                --secondary: $secondary;
                --secondary-foreground: $secondaryForeground;
                --muted: $muted;
                --muted-foreground: $mutedForeground;
                --accent: $secondary;
                --accent-foreground: $foreground;
                --destructive: $destructive;
                --border: $border;
                --input: $input;
                --ring: $primary;
                color-scheme: $colorSchemeCss;
              }
              $layoutCss
              :where(img, svg, canvas) { max-width: 100%; }
              :where(img) { height: auto; }
            </style>
            <script>
              window.__antigravityColorScheme = '$colorSchemeCss';
              window.__antigravityMermaidTheme = '$mermaidTheme';
              $pageColorJs
              $bridgeScript
            </script>
        """.trimIndent()
    }
}
